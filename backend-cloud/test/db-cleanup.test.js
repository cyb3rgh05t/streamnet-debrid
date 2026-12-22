import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import pg from "pg";
import { cleanupSteps, minAccountDays, parseCleanupDays, requiredConfirmation, runCleanup } from "../src/db-cleanup.js";
import { readVersionStatus } from "../src/version-status.js";

function mockPool({ lock = true, rowCounts = {}, rows = {}, failOn = null } = {}) {
  const statements = [];
  const state = { released: 0 };
  const client = {
    async query(sql, params) {
      const text = sql.trim();
      statements.push({ sql: text, params });
      if (text.includes("pg_try_advisory_xact_lock")) return { rows: [{ locked: lock }] };
      if (failOn && text.includes(failOn)) throw new Error("database unavailable");
      const match = Object.entries(rowCounts).find(([needle]) => text.includes(needle));
      const selected = Object.entries(rows).find(([needle]) => text.includes(needle));
      return { rowCount: match ? match[1] : 0, rows: selected ? selected[1] : [] };
    },
    release() {
      state.released += 1;
    },
  };
  return { statements, state, pool: { connect: async () => client } };
}

const sqlOf = (statements) => statements.map(({ sql }) => sql);
const deletes = (statements) => statements.filter(({ sql }) => /^delete from \w+/.test(sql)).map(({ sql }) => /^delete from (\w+)/.exec(sql)[1]);

test("a dry run is rolled back and not logged; applying commits and logs the run with the admin", async () => {
  const dry = mockPool({ rowCounts: { "delete from account_sessions": 33 } });
  const dryResult = await runCleanup(dry.pool, { steps: ["sessions"], actor: { adminId: "admin-1" } });
  assert.equal(dryResult.apply, false);
  assert.equal(dryResult.results[0].facts[0].value, 33);
  assert.equal(sqlOf(dry.statements).at(-1), "rollback");
  assert.ok(!sqlOf(dry.statements).includes("commit"));
  assert.ok(!sqlOf(dry.statements).some((sql) => sql.startsWith("insert into admin_audit_logs")));
  assert.equal(dry.state.released, 1);

  const real = mockPool({ rowCounts: { "delete from account_sessions": 33 } });
  await runCleanup(real.pool, {
    steps: ["sessions"], params: { sessionDays: 9, deviceDays: 99 }, apply: true, reason: "Test",
    actor: { adminId: "admin-1", userAgent: "admin-panel", requestIp: "10.0.0.1" },
  });
  assert.equal(sqlOf(real.statements).at(-1), "commit");
  const audit = real.statements.find(({ sql }) => sql.startsWith("insert into admin_audit_logs"));
  assert.equal(audit.params[1], "admin-1");
  assert.equal(audit.params[3], "maintenance_run");
  assert.equal(audit.params[4], "Test");
  assert.deepEqual(JSON.parse(audit.params[5]), { steps: ["sessions"], params: { sessionDays: 9 }, results: { sessions: { rows: 33 } } });
  assert.deepEqual(audit.params.slice(8), ["10.0.0.1", "admin-panel"]);
});

test("the script (no admin) logs nothing for the run itself", async () => {
  const { pool, statements } = mockPool();
  await runCleanup(pool, { steps: ["events"], apply: true });
  assert.ok(!sqlOf(statements).some((sql) => sql.startsWith("insert into admin_audit_logs")));
  assert.equal(sqlOf(statements).at(-1), "commit");
});

test("only the chosen steps run, always in the same order, with the given periods", async () => {
  const { pool, statements } = mockPool();
  await runCleanup(pool, { steps: ["events", "sessions"], params: { sessionDays: 3, eventDays: 5 } });
  assert.deepEqual(deletes(statements), ["account_sessions"]);
  const sessions = statements.find(({ sql }) => sql.startsWith("delete from account_sessions"));
  assert.deepEqual(sessions.params, [3]);
  const events = statements.find(({ sql }) => sql.includes("delete from app_usage_events"));
  assert.deepEqual(events.params, [5]);
  assert.ok(sqlOf(statements).indexOf(sessions.sql) < sqlOf(statements).indexOf(events.sql));
  assert.ok(!sqlOf(statements).some((sql) => sql.includes("tv_device_auth_sessions") || sql.includes("device_presence")));
});

test("a busy lock stops the run before any step and rolls back", async () => {
  const { pool, statements, state } = mockPool({ lock: false });
  await assert.rejects(runCleanup(pool, { steps: ["sessions"], apply: true }), (error) => error.statusCode === 409);
  assert.deepEqual(deletes(statements), []);
  assert.equal(sqlOf(statements).at(-1), "rollback");
  assert.equal(state.released, 1);
});

test("a failing step is undone on its own while the others carry on and are still saved", async () => {
  const { pool, statements } = mockPool({ failOn: "delete from tv_device_auth_sessions", rowCounts: { "delete from account_sessions": 4 } });
  const outcome = await runCleanup(pool, { steps: ["sessions", "pairing", "events"], apply: true, actor: { adminId: "a" } });
  assert.equal(outcome.failed, true);
  assert.deepEqual(outcome.results.map((result) => [result.key, result.ok]), [["sessions", true], ["pairing", false], ["events", true]]);
  assert.match(outcome.results[1].error, /database unavailable/);
  assert.ok(sqlOf(statements).includes("rollback to savepoint step"));
  assert.equal(sqlOf(statements).at(-1), "commit");
  const audit = JSON.parse(statements.find(({ sql }) => sql.startsWith("insert into admin_audit_logs")).params[5]);
  assert.deepEqual(audit.results.pairing, { error: "database unavailable" });
});

test("periods are whole numbers from 1 to 3650", () => {
  assert.equal(parseCleanupDays(undefined, 30, "x"), 30);
  assert.equal(parseCleanupDays("", 30, "x"), 30);
  assert.equal(parseCleanupDays("7", 30, "x"), 7);
  assert.equal(parseCleanupDays(3650, 30, "x"), 3650);
  for (const bad of [0, -1, 1.5, 3651, "abc", NaN]) {
    assert.throws(() => parseCleanupDays(bad, 30, "--device-days"), (error) => error.statusCode === 400 && error.message.startsWith("--device-days"));
  }
  assert.equal(parseCleanupDays(30, 90, "x", minAccountDays), 30);
  assert.throws(() => parseCleanupDays(10, 90, "x", minAccountDays), (error) => error.statusCode === 400 && /30 bis 3650/.test(error.message));
});

test("accounts are never deleted below the minimum period, and the preview names each account by email", async () => {
  const inactive = [{ id: "a1b2c3d4-0000-0000-0000-000000000000", email: "alt@example.test", created_at: new Date("2026-01-02"), revision: 3, last_sync: null }];
  const tooShort = mockPool({ rows: { "from accounts a": inactive } });
  const refused = await runCleanup(tooShort.pool, { steps: ["accounts"], params: { accountDays: 10 }, apply: true, actor: { adminId: "a" } });
  assert.equal(refused.results[0].ok, false);
  assert.match(refused.results[0].error, /mindestens|ab 30 Tagen/);
  assert.ok(!sqlOf(tooShort.statements).some((sql) => sql.includes("from accounts a") || sql.startsWith("delete from")));

  const dry = mockPool({ rows: { "from accounts a": inactive } });
  const preview = await runCleanup(dry.pool, { steps: ["accounts"], params: { accountDays: 30 } });
  assert.equal(preview.results[0].counts.inactive, 1);
  assert.match(preview.results[0].notes[0], /^alt@example\.test {2}angelegt 2026-01-02 {2}letzter Sync nie$/);
});

test("only deleting accounts needs a typed confirmation and is never on by default", () => {
  assert.equal(requiredConfirmation(["sessions", "pairing", "devices", "events", "orphans"]), null);
  assert.equal(requiredConfirmation(["accounts"]), "ACCOUNTS LÖSCHEN");
  assert.equal(requiredConfirmation(["accounts", "sessions"]), "ACCOUNTS LÖSCHEN");
  assert.deepEqual(cleanupSteps.filter((step) => step.danger).map((step) => step.key), ["accounts"]);
  assert.ok(cleanupSteps.filter((step) => step.danger).every((step) => step.defaultOn === false));
  // Removing profile data is the one other step that must be asked for.
  assert.deepEqual(cleanupSteps.filter((step) => !step.defaultOn).map((step) => step.key), ["orphans", "accounts"]);
});

test("no step can log a device out: logins are only ever removed once they are dead", () => {
  // A device holds exactly one valid login and renews it by rotation, so two valid logins with the same client, browser id and
  // IP cannot be told apart from two real devices. Such a step once logged out real users; it must not come back.
  assert.deepEqual(cleanupSteps.map((step) => step.key), ["sessions", "pairing", "devices", "superseded", "events", "orphans", "accounts"]);
  assert.ok(!cleanupSteps.some((step) => /logins? (ab|revok)/i.test(step.label + step.description)));
});

const databaseUrl = process.env.TEST_DATABASE_URL;
test("against a real database every step leaves all valid logins alone, however alike they look", { skip: !databaseUrl && "TEST_DATABASE_URL is not set" }, async (t) => {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const accountId = (await pool.query(
    "insert into accounts (email, email_normalized) values ($1, $1) returning id",
    [`cleanup-${tag}@example.test`],
  )).rows[0].id;
  t.after(async () => {
    await pool.query("delete from accounts where id = $1", [accountId]);
    await pool.end();
  });
  const add = (name, { revokedDays = null, expiresDays = 20 }) =>
    pool.query(
      `insert into account_sessions (account_id, refresh_token_hash, client_type, device_type, user_agent, request_ip, created_at, revoked_at, expires_at)
       values ($1, $2, 'web', 'phone', 'same-ua', '1.1.1.1', now() - interval '40 days',
               ${revokedDays === null ? "null" : `now() - interval '${revokedDays} days'`}, now() + interval '${expiresDays} days')`,
      [accountId, `cl-${tag}-${name}`],
    );
  // Three valid logins that look exactly alike (same client, browser id and IP), one of them unused for weeks, plus dead ones.
  await add("validA", {});
  await add("validB", {});
  await add("validIdleForWeeks", {});
  await add("revokedLongAgo", { revokedDays: 10 });
  await add("expiredLongAgo", { expiresDays: -10 });
  const left = async () =>
    Object.fromEntries((await pool.query("select refresh_token_hash as k, revoked_at is not null as revoked from account_sessions where account_id = $1", [accountId]))
      .rows.map((row) => [row.k.replace(`cl-${tag}-`, ""), row.revoked]));

  const outcome = await runCleanup(pool, { steps: ["sessions", "pairing", "devices", "events"], apply: true });
  assert.equal(outcome.failed, false);
  assert.deepEqual(await left(), { validA: false, validB: false, validIdleForWeeks: false });
});

test("against a real database the orphan step only removes profiles deleted on purpose long ago", { skip: !databaseUrl && "TEST_DATABASE_URL is not set" }, async (t) => {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const day = 86_400_000;
  const now = Date.now();
  const accountId = (await pool.query("insert into accounts (email, email_normalized) values ($1, $1) returning id", [`orphans-${tag}@example.test`])).rows[0].id;
  const adminId = (await pool.query("insert into admin_accounts (email, email_normalized, password_hash) values ($1, $1, 'x') returning id", [`admin-${tag}@example.test`])).rows[0].id;
  t.after(async () => {
    await pool.query("delete from admin_audit_logs where admin_id = $1", [adminId]);
    await pool.query("delete from admin_accounts where id = $1", [adminId]);
    await pool.query("delete from accounts where id = $1", [accountId]);
    await pool.end();
  });
  const snapshot = {
    profiles: [{ id: "main" }],
    iptvByProfile: { main: { m3uUrl: "keep" }, old: { m3uUrl: "x" }, recent: { m3uUrl: "x" }, unmarked: { m3uUrl: "x" } },
    profileDeletedAtById: { old: now - 40 * day, recent: now - 2 * day },
    fieldUpdatedAt: { "i:main:m3uUrl": now, "i:old:m3uUrl": now - 41 * day },
  };
  await pool.query("insert into account_sync_snapshots (account_id, payload, revision) values ($1, $2::jsonb, 7)", [accountId, JSON.stringify(snapshot)]);
  const stored = async () => (await pool.query("select payload, revision from account_sync_snapshots where account_id = $1", [accountId])).rows[0];

  const dry = await runCleanup(pool, { steps: ["orphans"], params: { orphanDays: 30 }, actor: { adminId } });
  assert.equal(dry.failed, false);
  assert.equal(dry.results[0].counts.profiles, 1);
  assert.deepEqual(Object.keys((await stored()).payload.iptvByProfile).sort(), ["main", "old", "recent", "unmarked"], "a dry run changes nothing");

  const real = await runCleanup(pool, { steps: ["orphans"], params: { orphanDays: 30 }, apply: true, actor: { adminId } });
  assert.equal(real.failed, false);
  assert.ok(real.results[0].notes.some((note) => note.startsWith("2 Profile bleiben unberührt")));
  const after = await stored();
  assert.deepEqual(Object.keys(after.payload.iptvByProfile).sort(), ["main", "recent", "unmarked"]);
  assert.equal(after.payload.iptvByProfile.main.m3uUrl, "keep");
  assert.equal(Number(after.revision), 8);
});

test("against a real database a device is only replaced by a newer one of the same kind, and the statistics agree", { skip: !databaseUrl && "TEST_DATABASE_URL is not set" }, async (t) => {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const account = async (name) => (await pool.query("insert into accounts (email, email_normalized) values ($1, $1) returning id", [`${name}-${tag}@example.test`])).rows[0].id;
  const accountA = await account("a");
  const accountB = await account("b");
  t.after(async () => {
    await pool.query("delete from accounts where id = any($1::uuid[])", [[accountA, accountB]]);
    await pool.end();
  });
  const device = (accountId, install, { type = "tv", distribution = "sideload", version = "2.6.043", daysAgo = 0 }) =>
    pool.query(
      `insert into device_presence (account_id, install_id, platform, device_type, app_version, distribution, last_seen)
       values ($1, $2, 'android', $3, $4, $5, now() - make_interval(days => $6))`,
      [accountId, `${tag}-${install}`, type, version, distribution, daysAgo],
    );
  // Account A: the TV was reinstalled (old id silent for 10 days, new id active), plus things that must stay.
  await device(accountA, "tv-old", { daysAgo: 10, version: "2.6.031" });
  await device(accountA, "tv-new", { daysAgo: 0, version: "2.6.046" });
  await device(accountA, "tv-recent", { daysAgo: 2, version: "2.6.040" });
  await device(accountA, "phone-only", { type: "phone", daysAgo: 10 });
  await device(accountA, "tv-play", { distribution: "play", daysAgo: 10 });
  // A browser profile of account A: reported by the web player, never part of the device lists.
  await pool.query(
    `insert into device_presence (account_id, install_id, platform, device_type, app_version, distribution, last_seen)
     values ($1, $2, 'web', 'web', '1.0.050', 'web', now())`,
    [accountA, `${tag}-browser`],
  );
  await pool.query("insert into device_activity_daily (activity_date, account_id, install_id, platform, device_type) values (current_date, $1, $2, 'web', 'web')", [accountA, `${tag}-browser`]);
  // Account B: the only TV, silent for 10 days. Nothing newer, so nothing replaces it.
  await device(accountB, "tv-alone", { daysAgo: 10 });
  await pool.query("insert into app_usage_events (event_name, install_id, account_id, created_at) values ('app_start', $1, $2, now() - interval '10 days')", [`${tag}-tv-old`, accountA]);

  const ids = async (accountId) => (await pool.query("select install_id from device_presence where account_id = $1 order by install_id", [accountId])).rows.map((row) => row.install_id.replace(`${tag}-`, ""));
  const latest = { android: "2.6.046", web: "1.0.099" };
  const mine = (status) => status.accounts.filter((entry) => [accountA, accountB].includes(entry.accountId));
  const before = await readVersionStatus(pool, latest);
  const outdatedBefore = mine(before).find((entry) => entry.accountId === accountA).devices.map((entry) => entry.version);
  assert.ok(!outdatedBefore.includes("2.6.031"), "the statistics already leave the replaced TV out");
  assert.ok(before.totals.supersededDevices >= 1);
  assert.ok(!mine(before).some((entry) => entry.devices.some((item) => item.platform === "web")), "the web player is not in the lists");
  assert.ok(before.web.activeToday >= 1 && before.web.active30Days >= 1);
  assert.ok(before.web.versions.some((entry) => entry.version === "1.0.050" && entry.status === "outdated"));

  const dry = await runCleanup(pool, { steps: ["superseded"], params: { supersededDays: 7 } });
  assert.equal(dry.failed, false);
  assert.deepEqual(await ids(accountA), ["browser", "phone-only", "tv-new", "tv-old", "tv-play", "tv-recent"], "a dry run changes nothing");

  const real = await runCleanup(pool, { steps: ["superseded"], params: { supersededDays: 7 }, apply: true });
  assert.equal(real.failed, false);
  assert.deepEqual(await ids(accountA), ["browser", "phone-only", "tv-new", "tv-play", "tv-recent"]);
  assert.deepEqual(await ids(accountB), ["tv-alone"]);
  assert.equal((await pool.query("select count(*)::int as n from app_usage_events where install_id = $1", [`${tag}-tv-old`])).rows[0].n, 0, "its events go with it");
  const again = await runCleanup(pool, { steps: ["superseded"], params: { supersededDays: 7 }, apply: true });
  assert.equal(again.results[0].counts.presence, 0);
});