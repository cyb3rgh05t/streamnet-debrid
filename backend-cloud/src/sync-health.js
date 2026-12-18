// Cloud sync traffic of the last day for the admin dashboard: how many snapshot pushes there were, which accounts
// push the most and from which app versions. Reads the push log (migrations 015/016); nothing is stored here.
import { supersededDefaultDays, supersededDeviceCondition } from "./cleanup-conditions.js";
import { compareVersions, parseVersion } from "./version-status.js";

export const syncHealthWindowHours = 24;

// Android apps before this version upload the Live-TV state (last channel) after every channel change, up to once every
// 21 seconds; since 2.6.040 at most every 5 minutes. Only an update of the app fixes that.
export const liveTvPushFixVersion = "2.6.040";

export function hasLiveTvPushLoop(rows) {
  const fixed = parseVersion(liveTvPushFixVersion);
  return rows.some((row) => {
    const version = row.platform === "android" ? parseVersion(row.app_version) : null;
    return version !== null && compareVersions(version, fixed) < 0;
  });
}

// Rule-of-thumb levels for the busiest hour of an account. An account that is just in use pushes a few times an
// hour; 40 is one push every 90 seconds, 120 one every 30 seconds. They flag accounts worth a look, they do not
// prove a fault. "high" needs `sustainedHours` such hours within the window, so one busy hour (someone trying out a
// setting) does not count; a flood is flagged even within a single hour.
export const pushRateLevels = Object.freeze({ high: 40, flood: 120, sustainedHours: 2 });

export function classifyPushRate(peakPerHour, busyHours = pushRateLevels.sustainedHours) {
  if (peakPerHour >= pushRateLevels.flood) return "flood";
  if (peakPerHour >= pushRateLevels.high && busyHours >= pushRateLevels.sustainedHours) return "high";
  return "ok";
}

const recentDeviceDays = 14;
const maxAppVersions = 4;

/** Devices an account used lately as {platform, deviceType, version}, newest first, without repeats. */
export function summarizeDevices(rows) {
  const cutoff = Date.now() - recentDeviceDays * 86_400_000;
  const devices = [];
  const seen = new Set();
  for (const row of [...rows].sort((a, b) => new Date(b.last_seen) - new Date(a.last_seen))) {
    if (!(new Date(row.last_seen).getTime() >= cutoff)) continue;
    // The web player is listed too (a push without it would show no device at all), but only once per version:
    // a browser profile is not a device (see version-status.js), so its device type is not told apart.
    const isWeb = row.platform === "web";
    const device = { platform: row.platform || "", deviceType: isWeb ? "web" : row.device_type || "", version: row.app_version || "" };
    const key = `${device.platform}|${device.deviceType}|${device.version}`;
    if (seen.has(key)) continue;
    seen.add(key);
    devices.push(device);
  }
  return devices.slice(0, maxAppVersions);
}

const totalsSql = `
  select count(*)::int as pushes,
         count(*) filter (where outcome = 'accepted')::int as accepted,
         count(*) filter (where outcome = 'unchanged')::int as unchanged,
         count(*) filter (where outcome = 'conflict')::int as conflicts,
         coalesce(sum(payload_bytes), 0)::bigint as bytes,
         count(distinct account_id)::int as accounts
    from sync_push_log
   where created_at > now() - interval '${syncHealthWindowHours} hours'`;

const topSql = `
  with per_hour as (
    select account_id, date_trunc('hour', created_at) as hour, count(*)::int as pushes
      from sync_push_log
     where created_at > now() - interval '${syncHealthWindowHours} hours'
     group by 1, 2
  ), per_account as (
    select account_id,
           count(*)::int as pushes,
           count(*) filter (where outcome = 'unchanged')::int as unchanged,
           count(*) filter (where outcome = 'conflict')::int as conflicts,
           coalesce(sum(payload_bytes), 0)::bigint as bytes,
           count(distinct source_device_id)::int as devices,
           count(*) filter (where source_device_id is null)::int as without_device
      from sync_push_log
     where created_at > now() - interval '${syncHealthWindowHours} hours'
     group by account_id
  )
  select per_account.*, accounts.email,
         (select max(pushes) from per_hour where per_hour.account_id = per_account.account_id) as peak_hour,
         (select count(*)::int from per_hour
           where per_hour.account_id = per_account.account_id and pushes >= ${pushRateLevels.high}) as busy_hours
    from per_account
    join accounts on accounts.id = per_account.account_id
   order by per_account.pushes desc
   limit 10`;

const devicesSql = `
  select presence.account_id, presence.platform, presence.device_type, presence.app_version, presence.last_seen
    from device_presence presence
   where presence.account_id = any($1::uuid[])
     and not (${supersededDeviceCondition("presence", "$2")})`;

// What the accepted pushes of the busiest accounts changed (names of top-level sections), most frequent first.
const changedSql = `
  select account_id, key, count(*)::int as pushes
    from sync_push_log, unnest(string_to_array(changed_keys, ',')) as key
   where created_at > now() - interval '${syncHealthWindowHours} hours'
     and changed_keys is not null and account_id = any($1::uuid[])
   group by 1, 2
   order by 3 desc`;

export async function readSyncHealth(pool) {
  let totals;
  let top;
  try {
    [totals, top] = await Promise.all([pool.query(totalsSql), pool.query(topSql)]);
  } catch (error) {
    // 42P01: no push log yet (migration 015); 42703: no device column yet (migration 016).
    if (error?.code === "42P01" || error?.code === "42703") {
      return { available: false, windowHours: syncHealthWindowHours };
    }
    throw error;
  }
  const devices = top.rows.length
    ? await pool.query(devicesSql, [top.rows.map((row) => row.account_id), supersededDefaultDays])
    : { rows: [] };
  // Optional: the column exists from migration 022 on.
  const changed = top.rows.length
    ? await pool.query(changedSql, [top.rows.map((row) => row.account_id)]).catch((error) => {
        if (error?.code === "42703") return { rows: [] };
        throw error;
      })
    : { rows: [] };
  const summary = totals.rows[0] ?? {};
  const number = (value) => Number(value ?? 0);
  const accounts = top.rows.map((row) => {
    const peakPerHour = number(row.peak_hour);
    const busyHours = number(row.busy_hours);
    const accountDevices = devices.rows.filter((device) => device.account_id === row.account_id);
    return {
      accountId: row.account_id,
      email: row.email,
      pushes: number(row.pushes),
      peakPerHour,
      busyHours,
      unchanged: number(row.unchanged),
      conflicts: number(row.conflicts),
      bytes: number(row.bytes),
      devices: number(row.devices),
      withoutDevice: number(row.without_device),
      appVersions: summarizeDevices(accountDevices),
      liveTvPushLoop: hasLiveTvPushLoop(accountDevices),
      changedSections: changed.rows
        .filter((item) => item.account_id === row.account_id)
        .slice(0, 6)
        .map((item) => ({ name: item.key, pushes: number(item.pushes) })),
      level: classifyPushRate(peakPerHour, busyHours),
    };
  });
  const totalPushes = number(summary.pushes);
  const topPushes = accounts.reduce((sum, account) => sum + account.pushes, 0);
  return {
    available: true,
    windowHours: syncHealthWindowHours,
    thresholds: pushRateLevels,
    totals: {
      pushes: totalPushes,
      accepted: number(summary.accepted),
      unchanged: number(summary.unchanged),
      conflicts: number(summary.conflicts),
      bytes: number(summary.bytes),
      accounts: number(summary.accounts),
      topShare: totalPushes ? topPushes / totalPushes : 0,
    },
    accounts,
  };
}
