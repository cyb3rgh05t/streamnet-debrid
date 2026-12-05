import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import pg from "pg";
import {
  getMaintenanceStatus,
  readMaintenanceSetting,
  runMaintenance,
  saveMaintenanceSetting,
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

test("maintenance deletes from exactly four tables and repeats the guard on the delete itself", async () => {
  const { pool, statements } = mockPool();
  await runMaintenance(pool, null);
  const tables = deletes(statements).map(({ sql }) => /^delete from (\w+)/.exec(sql.trimStart())[1]);
  assert.deepEqual(tables, ["account_sessions", "tv_device_auth_sessions", "discord_auth_sessions", "password_reset_tokens"]);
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
  assert.equal(deletes(batches.statements).length, 3 + 3);
  assert.equal(result.removed.logins, 24);

  const capped = mockPool({ rowsPerStatement: [10] });
  const cappedResult = await runMaintenance(capped.pool, null, { batchSize: 10, maxBatches: 3 });
  assert.equal(cappedResult.removed.logins, 30);
  assert.equal(deletes(capped.statements).length, 3 * 4);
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
  assert.equal(afterFirst, 4);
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
  assert.equal(deletes(mock.statements).length, 4);

  setMaintenanceEnabled(false);
  t.mock.timers.tick(5000);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(deletes(mock.statements).length, 4);
  stop();
});

test("the saved switch is read and written in catalog_config, and a missing table leaves it undecided", async () => {
  assert.equal(await readMaintenanceSetting({ query: async () => ({ rows: [{ payload: { enabled: false } }] }) }), false);
  assert.equal(await readMaintenanceSetting({ query: async () => ({ rows: [{ payload: { enabled: true } }] }) }), true);
  assert.equal(await readMaintenanceSetting({ query: async () => ({ rows: [] }) }), null);
  assert.equal(await readMaintenanceSetting({ query: async () => ({ rows: [{ payload: { enabled: "no" } }] }) }), null);
  const missing = { query: async () => { throw Object.assign(new Error("no table"), { code: "42P01" }); } };
  assert.equal(await readMaintenanceSetting(missing), null);

  const calls = [];
  await saveMaintenanceSetting({ query: async (sql, params) => { calls.push({ sql, params }); return {}; } }, true);
  assert.match(calls[0].sql, /insert into catalog_config/);
  assert.deepEqual(calls[0].params, ["maintenance-automatic", JSON.stringify({ enabled: true })]);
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
  assert.deepEqual(again.removed, { logins: 0, tvPairings: 0, discordLogins: 0, passwordResets: 0 });
});
