// Automatic housekeeping for rows that can never be used again. Which kinds of rows it handles is chosen on the
// maintenance page of the admin panel (a switch and a period per kind). Every kind is matched by a condition that is
// false for anything still alive:
//   - logins that were revoked or have expired, once they have been dead for a while
//   - TV pairing codes, Discord logins and password reset tokens that expired more than a day ago
//   - optional: devices that have been silent for long, devices replaced by a newer one of the same kind, and old
//     app-start events (only the newest per device stays)
// Valid logins, snapshots and accounts are never touched here, and neither is the data of deleted profiles: those
// need a conscious run on the maintenance page or scripts/db-cleanup.js.
// The conditions are shared with that script so both always agree on what "dead" means.
import { cleanupDefaults, runCleanup } from "./db-cleanup.js";
import {
  deadLoginCondition,
  deadLoginGraceDays,
  expiredPairingCondition,
  maintenanceLockKey,
} from "./cleanup-conditions.js";

export { deadLoginCondition, deadLoginGraceDays, expiredPairingCondition, maintenanceLockKey };
const advisoryLockKey = maintenanceLockKey;

/** The kinds of rows the automatic run can handle. Order is the order of the runs. */
export const automaticSteps = [
  {
    key: "sessions",
    label: "Tote Logins",
    description: "Logins, die widerrufen oder abgelaufen sind. Jede Erneuerung eines Logins hinterlässt eine solche Zeile. Gültige Logins bleiben immer.",
    param: "sessionDays",
    paramLabel: "Tage tot",
    defaultOn: true,
    defaultDays: deadLoginGraceDays,
  },
  {
    key: "pairing",
    label: "Abgelaufene Einmal-Codes",
    description:
      "TV-Kopplungscodes (10 Minuten gültig), Discord-Logins, Passwort-Reset-Tokens und nie bestätigte Registrierungen, die seit mehr als einem Tag abgelaufen sind. Das ist nicht die Anmeldung eines Fernsehers: die steht bei den Logins und bleibt unberührt.",
    param: null,
    paramLabel: null,
    defaultOn: true,
    defaultDays: null,
  },
  {
    key: "devices",
    label: "Lange stille Geräte",
    description: "Geräte, die sich lange nicht gemeldet haben, samt Live-Status und App-Start-Ereignissen. Sie erscheinen beim nächsten Start der App neu.",
    param: "deviceDays",
    paramLabel: "Tage still",
    defaultOn: false,
    defaultDays: cleanupDefaults.deviceDays,
  },
  {
    key: "superseded",
    label: "Ersetzte Geräte",
    description:
      "Geräte, die sich seit der Frist nicht gemeldet haben, obwohl ein neueres Gerät derselben Art (Account, Plattform, Gerätetyp) aktiv ist. Typisch nach einer Neuinstallation. Sie erscheinen beim nächsten Start der App neu.",
    param: "supersededDays",
    paramLabel: "Tage still",
    defaultOn: false,
    defaultDays: cleanupDefaults.supersededDays,
  },
  {
    key: "events",
    label: "Alte App-Start-Ereignisse",
    description: "Ereignisse, die älter als die Frist sind. Je Gerät bleibt das neueste.",
    param: "eventDays",
    paramLabel: "Tage alt",
    defaultOn: false,
    defaultDays: cleanupDefaults.eventDays,
  },
];
const maxDays = 3650;

const defaultSteps = () =>
  Object.fromEntries(automaticSteps.map((step) => [step.key, { on: step.defaultOn, ...(step.param ? { days: step.defaultDays } : {}) }]));

/** Complete, valid settings for every kind; anything missing or wrong falls back to `base` (the defaults). */
export function normalizeAutomaticSteps(raw, base = defaultSteps()) {
  const result = {};
  for (const step of automaticSteps) {
    const given = raw && typeof raw === "object" ? raw[step.key] : null;
    const current = base[step.key];
    const entry = { on: typeof given?.on === "boolean" ? given.on : current.on };
    if (step.param) {
      const days = Number(given?.days);
      entry.days = Number.isInteger(days) && days >= 1 && days <= maxDays ? days : current.days;
    }
    result[step.key] = entry;
  }
  return result;
}

const badRequest = (message) => Object.assign(new Error(message), { statusCode: 400 });

/** Throws a 400 for anything in `raw` that is not a known kind or not a sensible value (used for what the admin sends). */
export function validateAutomaticSteps(raw) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) throw badRequest("steps muss ein Objekt sein");
  for (const [key, entry] of Object.entries(raw)) {
    const step = automaticSteps.find((candidate) => candidate.key === key);
    if (!step) throw badRequest(`Unbekannter Schritt: ${key.slice(0, 40)}`);
    if (!entry || typeof entry !== "object" || Array.isArray(entry)) throw badRequest(`${step.label}: Angabe fehlt`);
    if (entry.on !== undefined && typeof entry.on !== "boolean") throw badRequest(`${step.label}: on muss true oder false sein`);
    if (entry.days !== undefined) {
      const days = Number(entry.days);
      if (!step.param || !Number.isInteger(days) || days < 1 || days > maxDays) {
        throw badRequest(`${step.label}: Tage müssen eine ganze Zahl von 1 bis ${maxDays} sein`);
      }
    }
  }
}

// What the admin panel shows about the automatic runs. It lives in memory, so it starts empty after a restart.
const status = { enabled: false, intervalMs: 0, nextRunAt: null, lastRun: null, steps: defaultSteps() };
let nextTickAt = null;

/** The switch of the admin panel. The timers keep running, a run only does something while this is on. */
export function setMaintenanceEnabled(enabled) {
  status.enabled = enabled === true;
  status.nextRunAt = status.enabled ? nextTickAt : null;
}

/** Applies the given changes on top of the current choice and returns the complete result. */
export function setAutomaticSteps(raw) {
  status.steps = normalizeAutomaticSteps(raw, status.steps);
  return status.steps;
}

// Kept in the central catalog_config table, so no migration is needed. No row = MAINTENANCE_ENABLED decides and the
// defaults apply.
export const maintenanceSettingId = "maintenance-automatic";

export async function readMaintenanceSettings(pool) {
  try {
    const row = (await pool.query("select payload from catalog_config where id = $1", [maintenanceSettingId])).rows[0];
    return {
      enabled: typeof row?.payload?.enabled === "boolean" ? row.payload.enabled : null,
      steps: normalizeAutomaticSteps(row?.payload?.steps),
    };
  } catch {
    return { enabled: null, steps: defaultSteps() };
  }
}

export async function saveMaintenanceSettings(pool, { enabled, steps }) {
  await pool.query(
    `insert into catalog_config (id, payload, revision, updated_at) values ($1, $2::jsonb, 1, now())
     on conflict (id) do update
       set payload = excluded.payload, revision = catalog_config.revision + 1, updated_at = now()`,
    [maintenanceSettingId, JSON.stringify({ enabled: enabled === true, steps: normalizeAutomaticSteps(steps) })],
  );
}

export function getMaintenanceStatus() {
  return {
    ...status,
    steps: structuredClone(status.steps),
    lastRun: status.lastRun && { ...status.lastRun, removed: { ...status.lastRun.removed } },
  };
}

// The batched kinds: dead logins and the one-time codes.
function batchedTasks(steps) {
  const tasks = [];
  if (steps.sessions.on) tasks.push({ key: "logins", table: "account_sessions", condition: deadLoginCondition, params: [steps.sessions.days] });
  if (steps.pairing.on) {
    tasks.push(
      { key: "tvPairings", table: "tv_device_auth_sessions", condition: expiredPairingCondition, params: [] },
      { key: "discordLogins", table: "discord_auth_sessions", condition: expiredPairingCondition, params: [] },
      { key: "passwordResets", table: "password_reset_tokens", condition: expiredPairingCondition, params: [] },
      // Sign-ups whose confirmation link nobody opened. The table exists from migration 025 on.
      { key: "pendingSignups", table: "pending_signups", condition: expiredPairingCondition, params: [], optional: true },
    );
  }
  return tasks;
}

// Deletes in small batches, each its own statement, so a table with tens of thousands of dead rows never holds locks
// for long. The condition is repeated on the delete itself: a row that changed in between is left alone.
function batchSql({ table, condition, params }) {
  const limit = `$${params.length + 1}`;
  return `delete from ${table}
           where ctid = any (array(select ctid from ${table} where ${condition} limit ${limit}))
             and ${condition}`;
}

async function removeBatched(pool, steps, removed, { batchSize, maxBatches }) {
  const tasks = batchedTasks(steps);
  if (!tasks.length) return { skipped: false };
  let client;
  let locked = false;
  try {
    client = await pool.connect();
    // Only one run at a time, even if the backend is ever started twice.
    locked = (await client.query("select pg_try_advisory_lock($1) as locked", [advisoryLockKey])).rows[0]?.locked === true;
    if (!locked) return { skipped: true };
    for (const task of tasks) {
      removed[task.key] = 0;
      try {
        for (let batch = 0; batch < maxBatches; batch += 1) {
          const result = await client.query(batchSql(task), [...task.params, batchSize]);
          removed[task.key] += result.rowCount;
          if (result.rowCount < batchSize) break;
        }
      } catch (error) {
        // A table of a newer migration that has not run yet: nothing to clean, the rest goes on.
        if (!(task.optional && error?.code === "42P01")) throw error;
      }
    }
    return { skipped: false };
  } finally {
    if (client) {
      if (locked) await client.query("select pg_advisory_unlock($1)", [advisoryLockKey]).catch(() => {});
      client.release();
    }
  }
}

// The kinds that db-cleanup.js knows: one transaction, with the same lock.
const cleanupKinds = [
  { key: "devices", removedKey: "devices", count: "presence" },
  { key: "superseded", removedKey: "supersededDevices", count: "presence" },
  { key: "events", removedKey: "events", count: "rows" },
];

async function removeWithCleanup(pool, steps, removed) {
  const chosen = cleanupKinds.filter((kind) => steps[kind.key].on);
  if (!chosen.length) return { skipped: false };
  let outcome;
  try {
    outcome = await runCleanup(pool, {
      steps: chosen.map((kind) => kind.key),
      params: { deviceDays: steps.devices.days, supersededDays: steps.superseded.days, eventDays: steps.events.days },
      apply: true,
      actor: { userAgent: "automatic-maintenance" },
    });
  } catch (error) {
    if (error?.statusCode === 409) return { skipped: true };
    throw error;
  }
  for (const result of outcome.results) {
    const kind = chosen.find((candidate) => candidate.key === result.key);
    if (!result.ok) throw new Error(`${result.key}: ${result.error}`);
    removed[kind.removedKey] = Number(result.counts[kind.count] ?? 0);
  }
  return { skipped: false };
}

export async function runMaintenance(pool, log, { batchSize = 2000, maxBatches = 50, steps = status.steps } = {}) {
  const removed = {};
  try {
    if ((await removeBatched(pool, steps, removed, { batchSize, maxBatches })).skipped) return { skipped: true, removed };
    if ((await removeWithCleanup(pool, steps, removed)).skipped) return { skipped: true, removed };
    const total = Object.values(removed).reduce((sum, count) => sum + count, 0);
    if (total > 0) log?.info({ removed }, "Maintenance removed dead rows");
    status.lastRun = { at: new Date().toISOString(), removed, error: null };
    return { skipped: false, removed };
  } catch (error) {
    log?.warn({ err: error }, "Maintenance run failed; it will try again later");
    status.lastRun = { at: new Date().toISOString(), removed, error: String(error?.message || error) };
    return { skipped: false, removed, error };
  }
}

/** Runs once shortly after start and then every few hours. Returns a function that stops it. */
export function startMaintenance(pool, log, { enabled = true, steps, firstDelayMs = 5 * 60_000, intervalMs = 6 * 3_600_000 } = {}) {
  status.intervalMs = intervalMs;
  nextTickAt = new Date(Date.now() + firstDelayMs).toISOString();
  if (steps) setAutomaticSteps(steps);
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
