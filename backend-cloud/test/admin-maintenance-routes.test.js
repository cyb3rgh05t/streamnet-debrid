import assert from "node:assert/strict";
import { writeFileSync, mkdtempSync, rmSync } from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import Fastify from "fastify";
import { registerMaintenanceRoutes } from "../src/admin-maintenance-routes.js";

function fixture(t, { tables = [{ name: "account_sessions", size_bytes: "2048", rows: "10" }], lock = true, version = "pg_dump (PostgreSQL) 16.16", backup = null } = {}) {
  const statements = [];
  const state = { released: 0, backupCleaned: 0, connects: 0 };
  const run = async (sql, params) => {
    const text = sql.trim();
    statements.push({ sql: text, params });
    if (text.includes("pg_database_size")) return { rows: [{ size_bytes: "4096" }] };
    if (text.includes("from pg_stat_user_tables")) return { rows: tables };
    if (text.includes("from admin_audit_logs")) return { rows: [{ id: "run-1", operation: "maintenance_run", admin_email: "admin@example.test" }] };
    if (text.includes("pg_try_advisory_xact_lock") || text.includes("pg_try_advisory_lock")) return { rows: [{ locked: lock }] };
    return { rowCount: 0, rows: [] };
  };
  const client = { query: run, release() { state.released += 1; } };
  const pool = { query: run, async connect() { state.connects += 1; return client; } };
  const directory = mkdtempSync(path.join(os.tmpdir(), "route-test-"));
  t.after(() => rmSync(directory, { recursive: true, force: true }));
  const defaultBackup = async () => {
    const file = path.join(directory, "b.dump");
    writeFileSync(file, "PGDMP-data");
    return { path: file, size: 10, cleanup: async () => { state.backupCleaned += 1; } };
  };
  const app = Fastify();
  registerMaintenanceRoutes(app, {
    pool,
    authenticateAdmin: async (request) => {
      if (request.headers.authorization !== "Bearer admin") throw Object.assign(new Error("Missing admin token"), { statusCode: 401 });
      return { id: "admin-1", email: "admin@example.test" };
    },
    databaseUrl: "postgres://u:p@db/x",
    createBackup: backup ?? defaultBackup,
    pgDumpVersion: async () => version,
  });
  t.after(() => app.close());
  const headers = { authorization: "Bearer admin" };
  const post = (url, payload) => app.inject({ method: "POST", url, headers, payload });
  return { app, statements, state, headers, post };
}

const audits = (statements) => statements.filter(({ sql }) => sql.startsWith("insert into admin_audit_logs"));

test("every maintenance route needs an admin and touches nothing without one", async (t) => {
  const { app, statements } = fixture(t);
  for (const [method, url] of [["GET", "/admin-api/maintenance"], ["POST", "/admin-api/maintenance/run"], ["POST", "/admin-api/maintenance/vacuum"], ["POST", "/admin-api/maintenance/backup"]]) {
    assert.equal((await app.inject({ method, url, payload: method === "POST" ? {} : undefined })).statusCode, 401, url);
  }
  assert.equal(statements.length, 0);
});

test("the page data lists sizes, steps with their confirmation words, past runs and the backup tool", async (t) => {
  const { app, headers, statements } = fixture(t);
  const response = await app.inject({ url: "/admin-api/maintenance", headers });
  assert.equal(response.statusCode, 200);
  assert.equal(response.headers["cache-control"], "no-store");
  const body = response.json();
  assert.deepEqual(body.database, { sizeBytes: 4096, tables: [{ name: "account_sessions", sizeBytes: 2048, rows: 10 }] });
  assert.deepEqual(body.steps.map((step) => [step.key, step.danger, step.confirmation]), [
    ["sessions", false, null], ["pairing", false, null], ["devices", false, null], ["superseded", false, null], ["events", false, null],
    ["orphans", false, null], ["accounts", true, "ACCOUNTS LÖSCHEN"],
  ]);
  assert.deepEqual(body.defaults, { sessionDays: 7, deviceDays: 30, supersededDays: 3, eventDays: 7, orphanDays: 30, accountDays: 90 });
  assert.equal(body.runs[0].admin_email, "admin@example.test");
  assert.deepEqual(body.backup, { available: true, version: "pg_dump (PostgreSQL) 16.16" });
  assert.equal(typeof body.automatic.enabled, "boolean");
  assert.deepEqual(body.automatic.kinds.map((kind) => kind.key), ["sessions", "pairing", "devices", "superseded", "events"]);
  assert.deepEqual(body.automatic.steps.sessions, { on: true, days: 7 });
  const runsQuery = statements.find(({ sql }) => sql.includes("from admin_audit_logs"));
  assert.deepEqual(runsQuery.params, [["maintenance_run", "maintenance_vacuum", "maintenance_backup", "maintenance_automatic"]]);
});

test("the automatic maintenance can be switched from the panel; it is saved, audited and needs an admin", async (t) => {
  const { app, post, statements } = fixture(t);
  assert.equal((await app.inject({ method: "POST", url: "/admin-api/maintenance/automatic", payload: { enabled: false } })).statusCode, 401);
  assert.equal(statements.length, 0);

  for (const payload of [{}, { enabled: "yes" }, { enabled: 1 }]) {
    assert.equal((await post("/admin-api/maintenance/automatic", payload)).statusCode, 400, JSON.stringify(payload));
  }
  assert.equal(statements.length, 0);

  const off = await post("/admin-api/maintenance/automatic", { enabled: false });
  assert.equal(off.statusCode, 200);
  assert.equal(off.json().automatic.enabled, false);
  assert.equal(off.json().automatic.nextRunAt, null);
  const saved = statements.find(({ sql }) => sql.includes("insert into catalog_config"));
  assert.equal(JSON.parse(saved.params[1]).enabled, false);
  assert.equal(audits(statements).length, 1);
  assert.equal(audits(statements)[0].params[2], "maintenance_automatic");

  const on = await post("/admin-api/maintenance/automatic", { enabled: true });
  assert.equal(on.json().automatic.enabled, true);
});

test("the automatic maintenance takes a switch and a period per kind, keeps what is not sent and rejects nonsense", async (t) => {
  const { post, statements } = fixture(t);
  const bad = [
    { steps: [] },
    { steps: { drop_everything: { on: true } } },
    { steps: { orphans: { on: true } } },
    { steps: { devices: { days: 0 } } },
    { steps: { devices: { days: "x" } } },
    { steps: { pairing: { days: 5 } } },
    { steps: { sessions: { on: "yes" } } },
    { steps: { sessions: null } },
  ];
  for (const payload of bad) assert.equal((await post("/admin-api/maintenance/automatic", payload)).statusCode, 400, JSON.stringify(payload));
  assert.equal(statements.length, 0);

  const changed = await post("/admin-api/maintenance/automatic", { steps: { devices: { on: true, days: 45 }, sessions: { days: 14 } } });
  assert.equal(changed.statusCode, 200);
  const { steps } = changed.json().automatic;
  assert.deepEqual(steps.devices, { on: true, days: 45 });
  assert.deepEqual(steps.sessions, { on: true, days: 14 });
  assert.deepEqual(steps.pairing, { on: true });
  assert.deepEqual(steps.events, { on: false, days: 7 });
  assert.deepEqual(steps.superseded, { on: false, days: 3 });
  const saved = JSON.parse(statements.find(({ sql }) => sql.includes("insert into catalog_config")).params[1]);
  assert.deepEqual(saved.steps.devices, { on: true, days: 45 });
  const [entry] = audits(statements);
  assert.equal(entry.params[3], "Automatische Wartung: Auswahl geändert");

  // A later change that only sends one kind leaves the earlier choices alone.
  const next = await post("/admin-api/maintenance/automatic", { steps: { events: { on: true } } });
  assert.deepEqual(next.json().automatic.steps.devices, { on: true, days: 45 });
  assert.deepEqual(next.json().automatic.steps.events, { on: true, days: 7 });
});
test("a run needs steps that exist and sensible periods, and says what is wrong", async (t) => {
  const { post, state } = fixture(t);
  const cases = [
    [{}, /mindestens einen Schritt/],
    [{ steps: [] }, /mindestens einen Schritt/],
    [{ steps: ["sessions", "drop_everything"] }, /Unbekannter Schritt: drop_everything/],
    [{ steps: ["sessions"], params: { sessionDays: 0 } }, /ganze Zahl von 1 bis 3650/],
    [{ steps: ["devices"], params: { deviceDays: "x" } }, /Tage für stille Geräte/],
  ];
  for (const [payload, pattern] of cases) {
    const response = await post("/admin-api/maintenance/run", payload);
    assert.equal(response.statusCode, 400, JSON.stringify(payload));
    assert.match(response.json().error, pattern);
  }
  assert.equal(state.connects, 0);
});

test("a dry run never needs a confirmation, applying the dangerous step does", async (t) => {
  const { post, state, statements } = fixture(t);
  const dry = await post("/admin-api/maintenance/run", { steps: ["accounts"] });
  assert.equal(dry.statusCode, 200);
  assert.equal(dry.json().apply, false);
  assert.deepEqual(dry.json().steps, ["accounts"]);
  assert.equal(audits(statements).length, 0);

  const connectsBefore = state.connects;
  for (const confirmation of [undefined, "", "ja", "LOGINS ABMELDEN"]) {
    const response = await post("/admin-api/maintenance/run", { steps: ["sessions", "accounts"], apply: true, confirmation });
    assert.equal(response.statusCode, 400, String(confirmation));
    assert.match(response.json().error, /ACCOUNTS LÖSCHEN/);
  }
  assert.equal(state.connects, connectsBefore);

  const ok = await post("/admin-api/maintenance/run", { steps: ["accounts"], apply: true, confirmation: "ACCOUNTS LÖSCHEN", reason: "Aufräumen" });
  assert.equal(ok.statusCode, 200);
  assert.equal(ok.json().apply, true);
  const [audit] = audits(statements);
  assert.equal(audit.params[1], "admin-1");
  assert.equal(audit.params[3], "maintenance_run");
  assert.equal(audit.params[4], "Aufräumen");
});

test("a period for inactive accounts below the minimum is refused before anything runs", async (t) => {
  const { post, state } = fixture(t);
  for (const apply of [false, true]) {
    const response = await post("/admin-api/maintenance/run", { steps: ["accounts"], params: { accountDays: 10 }, apply, confirmation: "ACCOUNTS LÖSCHEN" });
    assert.equal(response.statusCode, 400);
    assert.match(response.json().error, /30 bis 3650/);
  }
  assert.equal(state.connects, 0);
  assert.equal((await post("/admin-api/maintenance/run", { steps: ["accounts"], params: { accountDays: 30 } })).statusCode, 200);
});
test("the removed step for duplicate logins is gone, not merely hidden", async (t) => {
  const { post } = fixture(t);
  const response = await post("/admin-api/maintenance/run", { steps: ["duplicates"], apply: true, confirmation: "LOGINS ABMELDEN" });
  assert.equal(response.statusCode, 400);
  assert.match(response.json().error, /Unbekannter Schritt: duplicates/);
});

test("the ordinary steps can be applied without a typed word", async (t) => {
  const { post, statements } = fixture(t);
  const response = await post("/admin-api/maintenance/run", { steps: ["sessions", "pairing", "devices", "events", "orphans"], apply: true });
  assert.equal(response.statusCode, 200);
  assert.equal(response.json().results.length, 5);
  assert.equal(audits(statements).length, 1);
});

test("the sync measurement is admin-only, read-only, validated and one at a time", async (t) => {
  const { app, statements, headers, post } = fixture(t);
  assert.equal((await app.inject({ method: "POST", url: "/admin-api/maintenance/measure", payload: { sections: ["tables"] } })).statusCode, 401);
  assert.equal(statements.length, 0);

  assert.equal((await post("/admin-api/maintenance/measure", {})).statusCode, 400);
  assert.equal((await post("/admin-api/maintenance/measure", { sections: [] })).statusCode, 400);
  const unknown = await post("/admin-api/maintenance/measure", { sections: ["tables", "drop_all"] });
  assert.equal(unknown.statusCode, 400);
  assert.match(unknown.json().error, /Unbekannte Messung: drop_all/);
  assert.equal(statements.length, 0);

  const ok = await post("/admin-api/maintenance/measure", { sections: ["sections", "sections"] });
  assert.equal(ok.statusCode, 200);
  assert.equal(ok.headers["cache-control"], "no-store");
  assert.deepEqual(ok.json().results.map((result) => result.key), ["sections"]);
  assert.ok(ok.json().generatedAt);
  assert.ok(statements.every(({ sql }) => /^(select|with)\b/i.test(sql)));
  assert.equal(audits(statements).length, 0);

  const page = (await app.inject({ url: "/admin-api/maintenance", headers })).json();
  assert.deepEqual(page.measurements.map((entry) => entry.key), ["snapshots", "sections", "compression", "tables", "pushes"]);
});

test("a run while another maintenance is busy answers 409", async (t) => {
  const { post } = fixture(t, { lock: false });
  const response = await post("/admin-api/maintenance/run", { steps: ["sessions"], apply: true });
  assert.equal(response.statusCode, 409);
  assert.match(response.json().error, /andere Wartung/);
});

test("VACUUM FULL only runs for a table that exists and is logged with before and after sizes", async (t) => {
  const { post, statements, state } = fixture(t, { tables: [{ name: 'we"ird', size_bytes: "100", rows: "1" }] });
  const unknown = await post("/admin-api/maintenance/vacuum", { table: "accounts; drop table accounts" });
  assert.equal(unknown.statusCode, 400);
  assert.ok(!statements.some(({ sql }) => sql.startsWith("vacuum")));

  const ok = await post("/admin-api/maintenance/vacuum", { table: 'we"ird' });
  assert.equal(ok.statusCode, 200);
  assert.deepEqual(ok.json(), { accepted: true, table: 'we"ird', mode: "full", sizeBefore: 100, sizeAfter: 100 });
  assert.ok(statements.some(({ sql }) => sql === 'vacuum full "we""ird"'));
  const [audit] = audits(statements);
  assert.equal(audit.params[2], "maintenance_vacuum");
  assert.deepEqual(JSON.parse(audit.params[4]), { table: 'we"ird', mode: "full", sizeBefore: 100, sizeAfter: 100 });
  assert.ok(statements.some(({ sql }) => sql.includes("pg_advisory_unlock")));
  assert.equal(state.released, 1);
});

test("VACUUM without a table covers the whole database, in plain or full mode, and says what it did", async (t) => {
  const { post, statements } = fixture(t);
  const plain = await post("/admin-api/maintenance/vacuum", { mode: "plain" });
  assert.equal(plain.statusCode, 200);
  assert.deepEqual(plain.json(), { accepted: true, table: null, mode: "plain", sizeBefore: 4096, sizeAfter: 4096 });
  assert.ok(statements.some(({ sql }) => sql === "vacuum (analyze)"));

  const full = await post("/admin-api/maintenance/vacuum", { table: null, mode: "full" });
  assert.equal(full.statusCode, 200);
  assert.ok(statements.some(({ sql }) => sql === "vacuum full"));
  const logged = audits(statements).map((audit) => [audit.params[2], audit.params[3], JSON.parse(audit.params[4]).table]);
  assert.deepEqual(logged, [["maintenance_vacuum", "VACUUM (ANALYZE) (ganze Datenbank)", null], ["maintenance_vacuum", "VACUUM FULL (ganze Datenbank)", null]]);

  const onTable = await post("/admin-api/maintenance/vacuum", { table: "account_sessions", mode: "plain" });
  assert.equal(onTable.statusCode, 200);
  assert.ok(statements.some(({ sql }) => sql === 'vacuum (analyze) "account_sessions"'));
});

test("VACUUM rejects unknown modes before touching anything", async (t) => {
  const { post, state, statements } = fixture(t);
  for (const mode of ["analyze", "FULL", "", 1, {}]) {
    const response = await post("/admin-api/maintenance/vacuum", { mode });
    assert.equal(response.statusCode, 400, JSON.stringify(mode));
  }
  assert.equal(state.connects, 0);
  assert.ok(!statements.some(({ sql }) => sql.startsWith("vacuum")));
});
test("VACUUM FULL waits its turn while another maintenance holds the lock", async (t) => {
  const { post, statements } = fixture(t, { lock: false });
  const response = await post("/admin-api/maintenance/vacuum", { table: "account_sessions" });
  assert.equal(response.statusCode, 409);
  assert.ok(!statements.some(({ sql }) => sql.startsWith("vacuum")));
});

test("the backup is sent as a file, logged, and the temporary copy is removed", async (t) => {
  const { post, statements, state } = fixture(t);
  const response = await post("/admin-api/maintenance/backup", {});
  assert.equal(response.statusCode, 200);
  assert.equal(response.headers["content-type"], "application/octet-stream");
  assert.equal(response.headers["content-length"], "10");
  assert.match(response.headers["content-disposition"], /^attachment; filename="streamnet-\d{8}-\d{6}\.dump"$/);
  assert.equal(response.headers["cache-control"], "no-store");
  assert.equal(response.body, "PGDMP-data");
  const [audit] = audits(statements);
  assert.equal(audit.params[2], "maintenance_backup");
  assert.deepEqual(JSON.parse(audit.params[4]), { sizeBytes: 10 });
  await new Promise((resolve) => setTimeout(resolve, 50));
  assert.equal(state.backupCleaned, 1);
});

test("without pg_dump the backup says so, and a failing dump is an error that frees the next attempt", async (t) => {
  const missing = fixture(t, { version: null });
  const none = await missing.post("/admin-api/maintenance/backup", {});
  assert.equal(none.statusCode, 501);
  assert.match(none.json().error, /pg_dump/);

  let attempts = 0;
  const failing = fixture(t, {
    backup: async () => {
      attempts += 1;
      throw new Error("pg_dump ist fehlgeschlagen: password authentication failed");
    },
  });
  for (let index = 0; index < 2; index += 1) {
    const response = await failing.post("/admin-api/maintenance/backup", {});
    assert.equal(response.statusCode, 500);
    assert.match(response.json().error, /password authentication failed/);
  }
  assert.equal(attempts, 2);
  assert.equal(audits(failing.statements).length, 0);
});

test("only one backup is made at a time", async (t) => {
  let release;
  const gate = new Promise((resolve) => { release = resolve; });
  const file = path.join(os.tmpdir(), `route-gate-${process.pid}.dump`);
  writeFileSync(file, "x");
  t.after(() => rmSync(file, { force: true }));
  const { post } = fixture(t, { backup: async () => { await gate; return { path: file, size: 1, cleanup: async () => {} }; } });
  const first = post("/admin-api/maintenance/backup", {});
  await new Promise((resolve) => setTimeout(resolve, 20));
  const second = await post("/admin-api/maintenance/backup", {});
  assert.equal(second.statusCode, 409);
  release();
  assert.equal((await first).statusCode, 200);
});
