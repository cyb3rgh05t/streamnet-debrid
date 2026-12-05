// Automatic housekeeping for rows that can never be used again. It deliberately knows only four kinds of rows, each
// matched by a condition that is false for anything still alive:
//   - logins that were revoked or have expired (a refresh needs "not revoked and not expired"; the admin panel only
//     counts and lists live ones), once they have been dead for a week
//   - TV pairing codes, Discord logins and password reset tokens that expired more than a day ago (every reader asks
//     for "expires_at > now()", and a missing row gets the same "expired" answer as an expired one)
// Devices, events, snapshots and accounts are never touched here; scripts/db-cleanup.js handles those on request.
// The conditions below are shared with that script so both always agree on what "dead" means.

export const deadLoginCondition = `(revoked_at is not null or expires_at <= now())
  and coalesce(revoked_at, expires_at) < now() - make_interval(days => $1)`;
export const expiredPairingCondition = `expires_at < now() - interval '1 day'`;

export const deadLoginGraceDays = 7;
// One lock for everything that cleans up: the automatic run, db-cleanup.js and the maintenance page of the admin
// panel never overlap.
export const maintenanceLockKey = 7_203_041;
const advisoryLockKey = maintenanceLockKey;

// What the admin panel shows about the automatic runs. It lives in memory, so it starts empty after a restart.
const status = { enabled: false, intervalMs: 0, nextRunAt: null, lastRun: null, deadLoginDays: deadLoginGraceDays, expiredCodeHours: 24 };
let nextTickAt = null;

/** The switch of the admin panel. The timers keep running, a run only does something while this is on. */
export function setMaintenanceEnabled(enabled) {
  status.enabled = enabled === true;
  status.nextRunAt = status.enabled ? nextTickAt : null;
}

// Kept in the central catalog_config table, so no migration is needed. No row = MAINTENANCE_ENABLED decides.
export const maintenanceSettingId = "maintenance-automatic";

export async function readMaintenanceSetting(pool) {
  try {
    const row = (await pool.query("select payload from catalog_config where id = $1", [maintenanceSettingId])).rows[0];
    return typeof row?.payload?.enabled === "boolean" ? row.payload.enabled : null;
  } catch {
    return null;
  }
}

export async function saveMaintenanceSetting(pool, enabled) {
  await pool.query(
    `insert into catalog_config (id, payload, revision, updated_at) values ($1, $2::jsonb, 1, now())
     on conflict (id) do update
       set payload = excluded.payload, revision = catalog_config.revision + 1, updated_at = now()`,
    [maintenanceSettingId, JSON.stringify({ enabled: enabled === true })],
  );
}

export function getMaintenanceStatus() {
  return { ...status, lastRun: status.lastRun && { ...status.lastRun, removed: { ...status.lastRun.removed } } };
}

const tasks = [
  { key: "logins", table: "account_sessions", condition: deadLoginCondition, params: [deadLoginGraceDays] },
  { key: "tvPairings", table: "tv_device_auth_sessions", condition: expiredPairingCondition, params: [] },
  { key: "discordLogins", table: "discord_auth_sessions", condition: expiredPairingCondition, params: [] },
  { key: "passwordResets", table: "password_reset_tokens", condition: expiredPairingCondition, params: [] },
];

// Deletes in small batches, each its own statement, so a table with tens of thousands of dead rows never holds locks
// for long. The condition is repeated on the delete itself: a row that changed in between is left alone.
function batchSql({ table, condition, params }) {
  const limit = `$${params.length + 1}`;
  return `delete from ${table}
           where ctid = any (array(select ctid from ${table} where ${condition} limit ${limit}))
             and ${condition}`;
}

export async function runMaintenance(pool, log, { batchSize = 2000, maxBatches = 50 } = {}) {
  let client;
  let locked = false;
  const removed = {};
  try {
    client = await pool.connect();
    // Only one run at a time, even if the backend is ever started twice.
    locked = (await client.query("select pg_try_advisory_lock($1) as locked", [advisoryLockKey])).rows[0]?.locked === true;
    if (!locked) return { skipped: true, removed };
    for (const task of tasks) {
      removed[task.key] = 0;
      for (let batch = 0; batch < maxBatches; batch += 1) {
        const result = await client.query(batchSql(task), [...task.params, batchSize]);
        removed[task.key] += result.rowCount;
        if (result.rowCount < batchSize) break;
      }
    }
    const total = Object.values(removed).reduce((sum, count) => sum + count, 0);
    if (total > 0) log?.info({ removed }, "Maintenance removed dead rows");
    status.lastRun = { at: new Date().toISOString(), removed, error: null };
    return { skipped: false, removed };
  } catch (error) {
    log?.warn({ err: error }, "Maintenance run failed; it will try again later");
    status.lastRun = { at: new Date().toISOString(), removed, error: String(error?.message || error) };
    return { skipped: false, removed, error };
  } finally {
    if (client) {
      if (locked) await client.query("select pg_advisory_unlock($1)", [advisoryLockKey]).catch(() => {});
      client.release();
    }
  }
}

/** Runs once shortly after start and then every few hours. Returns a function that stops it. */
export function startMaintenance(pool, log, { enabled = true, firstDelayMs = 5 * 60_000, intervalMs = 6 * 3_600_000 } = {}) {
  status.intervalMs = intervalMs;
  nextTickAt = new Date(Date.now() + firstDelayMs).toISOString();
  setMaintenanceEnabled(enabled);
  if (!enabled) log?.info("Automatic maintenance is switched off");
  let running = false;
  const run = async () => {
    if (running) return;
    running = true;
    try {
      if (status.enabled) await runMaintenance(pool, log);
    } finally {
      running = false;
      nextTickAt = new Date(Date.now() + intervalMs).toISOString();
      status.nextRunAt = status.enabled ? nextTickAt : null;
    }
  };
  const first = setTimeout(run, firstDelayMs);
  const repeat = setInterval(run, intervalMs);
  // A pending run must never keep the process from shutting down.
  first.unref();
  repeat.unref();
  return () => {
    clearTimeout(first);
    clearInterval(repeat);
  };
}
