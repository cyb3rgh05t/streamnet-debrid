import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import pg from "pg";
import {
  getMaintenanceStatus,
  readMaintenanceSettings,
  runMaintenance,
  saveMaintenanceSettings,
  setAutomaticSteps,
  setMaintenanceEnabled,
  startMaintenance,
} from "../src/maintenance.js";

function mockPool({ lock = true, rowsPerStatement = [0], failOn = null } = {}) {
  const statements = [];
  const calls = { released: 0 };
  let deleteIndex = 0;
  const client = {
    async query(sql, params) {
      statements.push({ sql, params });
      if (sql.includes("pg_try_advisory_lock")) return { rows: [{ locked: lock }] };
      if (sql.includes("pg_advisory_unlock")) return { rows: [] };
      if (failOn && sql.includes(failOn)) throw new Error("database unavailable");
      const rowCount = rowsPerStatement[Math.min(deleteIndex, rowsPerStatement.length - 1)];
      deleteIndex += 1;
      return { rowCount, rows: [] };
    },
    release() {
      calls.released += 1;
    },
  };
  return { statements, calls, pool: { connect: async () => client } };
}

const deletes = (statements) => statements.filter(({ sql }) => sql.trimStart().startsWith("delete from"));

test("maintenance deletes from exactly five tables and repeats the guard on the delete itself", async () => {
  const { pool, statements } = mockPool();
  await runMaintenance(pool, null);
  const tables = deletes(statements).map(({ sql }) => /^delete from (\w+)/.exec(sql.trimStart())[1]);
  assert.deepEqual(tables, ["account_sessions", "tv_device_auth_sessions", "discord_auth_sessions", "password_reset_tokens", "pending_signups"]);
  for (const { sql } of deletes(statements)) {
    // The condition appears in the inner select and again on the delete, so a row that changed in between survives.
    assert.equal(sql.split(sql.includes("revoked_at") ? "expires_at <= now()" : "interval '1 day'").length, 3);
  }
  const logins = deletes(statements)[0].sql;
  assert.match(logins, /revoked_at is not null or expires_at <= now\(\)/);
  assert.match(logins, /coalesce\(revoked_at, expires_at\) < now\(\) - make_interval/);
});

test("a table with many dead rows is emptied in batches, up to a cap per run", async (t) => {
  const batches = mockPool({ rowsPerStatement: [10, 10, 4] });
  const result = await runMaintenance(batches.pool, null, { batchSize: 10 });
  assert.equal(deletes(batches.statements).length, 3 + 4);
  assert.equal(result.removed.logins, 24);

  const capped = mockPool({ rowsPerStatement: [10] });
  const cappedResult = await runMaintenance(capped.pool, null, { batchSize: 10, maxBatches: 3 });
  assert.equal(cappedResult.removed.logins, 30);
  assert.equal(deletes(capped.statements).length, 3 * 5);
  t.diagnostic("the cap keeps one run short; the next scheduled run carries on");
});

test("only one run happens at a time and the lock is always released", async () => {
  const busy = mockPool({ lock: false });
  const skipped = await runMaintenance(busy.pool, null);
  assert.equal(skipped.skipped, true);
  assert.equal(deletes(busy.statements).length, 0);
  assert.equal(busy.calls.released, 1);

  const failing = mockPool({ failOn: "delete from tv_device_auth_sessions" });
  const warnings = [];
  const result = await runMaintenance(failing.pool, { warn: (...args) => warnings.push(args), info() {} });
  assert.ok(result.error);
  assert.equal(warnings.length, 1);
  assert.ok(failing.statements.some(({ sql }) => sql.includes("pg_advisory_unlock")));
  assert.equal(failing.calls.released, 1);
});

test("a failing run never throws into the server", async () => {
  const pool = { connect: async () => { throw new Error("no connection"); } };
  const result = await runMaintenance(pool, { warn() {}, info() {} });
  assert.ok(result.error);
});

test("scheduling: switched off does nothing, otherwise a first run and a repeat, never overlapping", async (t) => {
  t.mock.timers.enable({ apis: ["setTimeout", "setInterval"] });
  const off = mockPool();
  startMaintenance(off.pool, null, { enabled: false })();
  t.mock.timers.tick(10 * 3_600_000);
  assert.equal(off.statements.length, 0);

  const on = mockPool();
  const stop = startMaintenance(on.pool, null, { firstDelayMs: 1000, intervalMs: 5000 });
  t.mock.timers.tick(999);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(on.statements.length, 0);
  t.mock.timers.tick(1);
  await new Promise((resolve) => setImmediate(resolve));
  const afterFirst = deletes(on.statements).length;
  assert.equal(afterFirst, 5);
  stop();
  t.mock.timers.tick(20_000);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(deletes(on.statements).length, afterFirst);
});

test("the switch can be turned on and off while the timers keep running", async (t) => {
  t.mock.timers.enable({ apis: ["setTimeout", "setInterval"] });
  const mock = mockPool();
  const stop = startMaintenance(mock.pool, null, { enabled: false, firstDelayMs: 1000, intervalMs: 5000 });
  assert.equal(getMaintenanceStatus().enabled, false);
  assert.equal(getMaintenanceStatus().nextRunAt, null);
  t.mock.timers.tick(1000);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(mock.statements.length, 0);

  setMaintenanceEnabled(true);
  assert.ok(getMaintenanceStatus().nextRunAt);
  t.mock.timers.tick(5000);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(deletes(mock.statements).length, 5);

  setMaintenanceEnabled(false);
  t.mock.timers.tick(5000);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(deletes(mock.statements).length, 5);
  stop();
});

test("the saved settings are read and written in catalog_config, and a missing table leaves everything at the defaults", async () => {
  const read = (payload) => readMaintenanceSettings({ query: async () => ({ rows: payload === undefined ? [] : [{ payload }] }) });
  assert.equal((await read({ enabled: false })).enabled, false);
  assert.equal((await read({ enabled: true })).enabled, true);
  assert.equal((await read(undefined)).enabled, null);
  assert.equal((await read({ enabled: "no" })).enabled, null);
  const defaults = { sessions: { on: true, days: 7 }, pairing: { on: true }, devices: { on: false, days: 30 }, superseded: { on: false, days: 3 }, events: { on: false, days: 7 } };
  assert.deepEqual((await read({ enabled: true })).steps, defaults, "an older row without choices keeps today's behaviour");
  assert.deepEqual((await read({ steps: { devices: { on: true, days: -3 }, events: { on: "x" }, bogus: { on: true } } })).steps.devices, { on: true, days: 30 }, "a wrong period falls back");
  const missing = { query: async () => { throw Object.assign(new Error("no table"), { code: "42P01" }); } };
  assert.deepEqual(await readMaintenanceSettings(missing), { enabled: null, steps: defaults });

  const calls = [];
  await saveMaintenanceSettings({ query: async (sql, params) => { calls.push({ sql, params }); return {}; } }, { enabled: true, steps: { devices: { on: true, days: 20 } } });
  assert.match(calls[0].sql, /insert into catalog_config/);
  assert.deepEqual(JSON.parse(calls[0].params[1]), { enabled: true, steps: { ...defaults, devices: { on: true, days: 20 } } });
});

test("the automatic run only does the kinds that are switched on", async () => {
  const none = mockPool();
  setAutomaticSteps({ sessions: { on: false }, pairing: { on: false } });
  const result = await runMaintenance(none.pool, null);
  assert.equal(none.statements.length, 0, "nothing chosen: not even a connection is used");
  assert.deepEqual(result.removed, {});

  const onlyLogins = mockPool();
  setAutomaticSteps({ sessions: { on: true, days: 21 } });
  await runMaintenance(onlyLogins.pool, null);
  const logins = deletes(onlyLogins.statements);
  assert.equal(logins.length, 1);
  assert.deepEqual(logins[0].params, [21, 2000]);

  const withPairing = mockPool();
  setAutomaticSteps({ pairing: { on: true } });
  await runMaintenance(withPairing.pool, null);
  assert.equal(deletes(withPairing.statements).length, 5);
  setAutomaticSteps({ sessions: { on: true, days: 7 } });
});

test("devices and events go through the clean-up steps, under the same lock, and are counted", async () => {
  const statements = [];
  const client = {
    async query(sql, params) {
      statements.push({ sql: sql.trim(), params });
      if (sql.includes("pg_try_advisory_xact_lock")) return { rows: [{ locked: true }] };
      return { rowCount: 3, rows: [] };
    },
    release() {},
  };
  setAutomaticSteps({ sessions: { on: false }, pairing: { on: false }, devices: { on: true, days: 40 }, superseded: { on: true, days: 9 }, events: { on: true, days: 5 } });
  const result = await runMaintenance({ connect: async () => client }, null);
  assert.deepEqual(result.removed, { devices: 3, supersededDevices: 3, events: 3 });
  assert.equal(statements.at(-1).sql, "commit");
  assert.ok(statements.some(({ params }) => params?.[0] === 40) && statements.some(({ params }) => params?.[0] === 9) && statements.some(({ params }) => params?.[0] === 5));
  assert.ok(!statements.some(({ sql }) => /account_sync_snapshots|account_sessions/.test(sql)), "never touches snapshots or logins");

  const busy = { connect: async () => ({ query: async (sql) => (sql.includes("pg_try_advisory_xact_lock") ? { rows: [{ locked: false }] } : { rows: [] }), release() {} }) };
  assert.equal((await runMaintenance(busy, null)).skipped, true);
  setAutomaticSteps({ sessions: { on: true, days: 7 }, pairing: { on: true }, devices: { on: false }, superseded: { on: false }, events: { on: false } });
});
// The real check: a PostgreSQL with the migrations applied. Run with TEST_DATABASE_URL=postgres://... npm test
const databaseUrl = process.env.TEST_DATABASE_URL;
test("against a real database only dead rows go and everything else stays", { skip: !databaseUrl && "TEST_DATABASE_URL is not set" }, async (t) => {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const accountId = (await pool.query(
    "insert into accounts (email, email_normalized) values ($1, $1) returning id",
    [`maintenance-${tag}@example.test`],
  )).rows[0].id;
  t.after(async () => {
    await pool.query("delete from accounts where id = $1", [accountId]);
    await pool.query("delete from pending_signups where token_hash like $1", [`mt-${tag}-%`]);
    await pool.query("delete from tv_device_auth_sessions where device_code like $1", [`mt-${tag}-%`]);
    await pool.query("delete from discord_auth_sessions where device_code like $1", [`mt-${tag}-%`]);
    await pool.end();
  });
  const day = (offset) => `now() + interval '${offset} days'`;
  const addSession = (name, revokedDays, expiresDays) =>
    pool.query(
      `insert into account_sessions (account_id, refresh_token_hash, revoked_at, expires_at)
       values ($1, $2, ${revokedDays === null ? "null" : day(revokedDays)}, ${day(expiresDays)})`,
      [accountId, `mt-${tag}-${name}`],
    );
  // revoked / expires are given in days relative to now (negative = in the past)
  const sessions = {
    valid: [null, 20],
    validLastingLong: [null, 400],
    revokedYesterdayStillValidDate: [-1, 20],
    revokedLongAgoStillValidDate: [-8, 20],
    expiredSixDaysAgo: [null, -6],
    expiredEightDaysAgo: [null, -8],
    revokedAndExpiredEightDaysAgo: [-8, -8],
    revokedRecentlyExpiredLongAgo: [-2, -30],
  };
  for (const [name, [revoked, expires]] of Object.entries(sessions)) await addSession(name, revoked, expires);
  const shouldGo = new Set(["revokedLongAgoStillValidDate", "expiredEightDaysAgo", "revokedAndExpiredEightDaysAgo"]);

  const addPairing = (table, name, expiresDays) =>
    table === "tv"
      ? pool.query(
          `insert into tv_device_auth_sessions (device_code, user_code, expires_at, status, access_token, refresh_token)
           values ($1, $2, ${day(expiresDays)}, 'approved', 'a', 'r')`,
          [`mt-${tag}-${name}`, `MT${tag}${name}`.toUpperCase().slice(0, 20)],
        )
      : pool.query(
          `insert into discord_auth_sessions (device_code, client_id, code_challenge, expires_at)
           values ($1, 'c', 'x', ${day(expiresDays)})`,
          [`mt-${tag}-${name}`],
        );
  const pairings = { expiredTwoDaysAgo: -2, expiredHalfADayAgo: -0.5, stillOpen: 0.5 };
  for (const [name, days] of Object.entries(pairings)) {
    await addPairing("tv", name, days);
    await addPairing("discord", name, days);
  }
  const addReset = (name, usedAt, expiresDays) =>
    pool.query(
      `insert into password_reset_tokens (account_id, token_hash, used_at, expires_at)
       values ($1, $2, ${usedAt ? "now()" : "null"}, ${day(expiresDays)})`,
      [accountId, `mt-${tag}-${name}`],
    );
  await addReset("resetExpiredUnused", false, -2);
  await addReset("resetExpiredUsed", true, -2);
  await addReset("resetOpenUnused", false, 0.5);
  await addReset("resetOpenUsed", true, 0.5);
  const addSignup = (name, expiresDays) =>
    pool.query(
      `insert into pending_signups (email, email_normalized, password_hash, token_hash, expires_at)
       values ($1, $1, 'scrypt:x', $2, ${day(expiresDays)})`,
      [`mt-${tag}-${name}@example.com`, `mt-${tag}-${name}`],
    );
  await addSignup("signupExpiredTwoDaysAgo", -2);
  await addSignup("signupExpiredHalfADayAgo", -0.5);
  await addSignup("signupOpen", 0.5);
  // Things the maintenance must never touch, however old they are.
  await pool.query(
    `insert into device_presence (account_id, install_id, platform, device_type, last_seen)
     values ($1, 'old-device', 'android', 'tv', now() - interval '400 days')`,
    [accountId],
  );
  await pool.query(
    `insert into app_usage_events (event_name, install_id, account_id, created_at)
     values ('app_open', 'old-device', $1, now() - interval '400 days')`,
    [accountId],
  );
  await pool.query(
    `insert into account_sync_snapshots (account_id, payload, revision) values ($1, '{"profiles":[]}', 3)`,
    [accountId],
  );

  const result = await runMaintenance(pool, null, { batchSize: 2 });
  assert.equal(result.error, undefined);

  const remaining = async (table, column) =>
    new Set((await pool.query(`select ${column} as k from ${table} where ${column} like $1`, [`mt-${tag}-%`])).rows
      .map((row) => row.k.replace(`mt-${tag}-`, "")));
  const sessionsLeft = await remaining("account_sessions", "refresh_token_hash");
  for (const name of Object.keys(sessions)) {
    assert.equal(sessionsLeft.has(name), !shouldGo.has(name), `session ${name}`);
  }
  for (const table of ["tv_device_auth_sessions", "discord_auth_sessions"]) {
    const left = await remaining(table, "device_code");
    assert.deepEqual([...left].sort(), ["expiredHalfADayAgo", "stillOpen"], table);
  }
  const signupsLeft = await remaining("pending_signups", "token_hash");
  assert.deepEqual([...signupsLeft].sort(), ["signupExpiredHalfADayAgo", "signupOpen"]);
  const resetsLeft = await remaining("password_reset_tokens", "token_hash");
  assert.deepEqual([...resetsLeft].sort(), ["resetOpenUnused", "resetOpenUsed"]);

  const untouched = await pool.query(
    `select (select count(*) from device_presence where account_id = $1)::int as presence,
            (select count(*) from app_usage_events where account_id = $1)::int as events,
            (select revision from account_sync_snapshots where account_id = $1)::int as revision,
            (select count(*) from accounts where id = $1)::int as accounts`,
    [accountId],
  );
  assert.deepEqual(untouched.rows[0], { presence: 1, events: 1, revision: 3, accounts: 1 });

  const again = await runMaintenance(pool, null);
  assert.deepEqual(again.removed, { logins: 0, tvPairings: 0, discordLogins: 0, passwordResets: 0, pendingSignups: 0 });
});
