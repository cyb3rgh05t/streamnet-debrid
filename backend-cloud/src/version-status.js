// Which devices of which accounts are not on the current app or web version, for the admin dashboard. The
// version of a device is whatever it last reported in its live-status heartbeat (device_presence); nothing is
// stored here. "Current" is the published APK release (Android) and the deployed web player (Web).
// A device that a newer one of the same kind has replaced (a reinstall creates a new device id, the old entry stays
// behind silent) is left out, otherwise the same TV would count twice, once with its old version.
import { supersededDefaultDays, supersededDeviceCondition } from "./cleanup-conditions.js";

export const versionStatusWindowDays = 30;
export { supersededDefaultDays as versionStatusSupersededDays };
const maxAccountRows = 100;
const maxSpreadVersions = 8;

const versionPattern = /^(\d+)\.(\d+)\.(\d+)(?:[-+](.+))?$/;

/** "2.6.042" or "2.6.042-debug" -> { parts: [2, 6, 42], suffix: "debug" }; anything else -> null. */
export function parseVersion(value) {
  const match = versionPattern.exec(String(value ?? "").trim());
  if (!match) return null;
  return { parts: [Number(match[1]), Number(match[2]), Number(match[3])], suffix: match[4] ?? null };
}

export function compareVersions(a, b) {
  for (let index = 0; index < 3; index += 1) {
    if (a.parts[index] !== b.parts[index]) return a.parts[index] < b.parts[index] ? -1 : 1;
  }
  return 0;
}

const latestKeyByPlatform = { android: "android", web: "web" };

/**
 * status: current | outdated | ahead (newer than the published release, e.g. a development build) | unknown
 * (no usable version, or the current version of that platform could not be looked up).
 * behind: how many builds the device lags when only the last number differs, otherwise null.
 */
export function classifyDevice(platform, appVersion, latest) {
  const device = parseVersion(appVersion);
  const current = parseVersion(latest?.[latestKeyByPlatform[platform]]);
  if (!device || !current) return { status: "unknown", behind: null, suffix: device?.suffix ?? null };
  const order = compareVersions(device, current);
  const sameLine = device.parts[0] === current.parts[0] && device.parts[1] === current.parts[1];
  return {
    status: order === 0 ? "current" : order < 0 ? "outdated" : "ahead",
    behind: order < 0 && sameLine ? current.parts[2] - device.parts[2] : null,
    suffix: device.suffix,
  };
}

const devicesSql = `
  select presence.account_id, accounts.email, presence.install_id, presence.platform, presence.device_type,
         presence.app_version, presence.distribution, presence.last_seen
    from device_presence presence
    join accounts on accounts.id = presence.account_id
   where presence.last_seen > now() - interval '${versionStatusWindowDays} days'
     and not (${supersededDeviceCondition("presence", "$1")})
   order by presence.last_seen desc`;

const supersededSql = `
  select count(*)::int as hidden
    from device_presence presence
   where presence.last_seen > now() - interval '${versionStatusWindowDays} days'
     and ${supersededDeviceCondition("presence", "$1")}`;

const staleSql = `
  select count(*)::int as devices
    from device_presence
   where last_seen <= now() - interval '${versionStatusWindowDays} days'`;

const withoutDeviceSql = `
  select accounts.id as account_id, accounts.email, snapshots.updated_at as last_sync, count(*) over()::int as total
    from accounts
    left join account_sync_snapshots snapshots on snapshots.account_id = accounts.id
   where not exists (select 1 from device_presence presence where presence.account_id = accounts.id)
   order by snapshots.updated_at desc nulls last
   limit ${maxAccountRows}`;

const accountsTotalSql = "select count(*)::int as accounts from accounts";

const emptyCounts = () => ({ devices: 0, current: 0, outdated: 0, ahead: 0, unknown: 0 });

export async function readVersionStatus(pool, latest) {
  let devices;
  let stale;
  let superseded;
  let withoutDevice;
  let accountsTotal;
  try {
    [devices, stale, superseded, withoutDevice, accountsTotal] = await Promise.all([
      pool.query(devicesSql, [supersededDefaultDays]),
      pool.query(staleSql),
      pool.query(supersededSql, [supersededDefaultDays]),
      pool.query(withoutDeviceSql),
      pool.query(accountsTotalSql),
    ]);
  } catch (error) {
    if (error?.code === "42P01") return { available: false, windowDays: versionStatusWindowDays };
    throw error;
  }

  const totals = emptyCounts();
  const byPlatform = new Map();
  const spread = new Map();
  const accounts = new Map();
  for (const row of devices.rows) {
    const verdict = classifyDevice(row.platform, row.app_version, latest);
    totals.devices += 1;
    totals[verdict.status] += 1;
    const platformCounts = byPlatform.get(row.platform) ?? emptyCounts();
    platformCounts.devices += 1;
    platformCounts[verdict.status] += 1;
    byPlatform.set(row.platform, platformCounts);
    const spreadKey = `${row.platform}|${row.app_version || ""}`;
    spread.set(spreadKey, (spread.get(spreadKey) ?? 0) + 1);

    const account = accounts.get(row.account_id) ?? {
      accountId: row.account_id,
      email: row.email,
      lastSeen: row.last_seen,
      devices: [],
      outdated: 0,
    };
    // Rows arrive newest first, so the first one seen is the account's latest activity.
    if (verdict.status === "outdated") {
      account.outdated += 1;
      account.devices.push({
        platform: row.platform,
        deviceType: row.device_type,
        version: row.app_version,
        distribution: row.distribution || null,
        lastSeen: row.last_seen,
        behind: verdict.behind,
      });
    }
    accounts.set(row.account_id, account);
  }

  const outdatedAccounts = [...accounts.values()]
    .filter((account) => account.outdated > 0)
    .sort((a, b) => b.outdated - a.outdated || new Date(b.lastSeen) - new Date(a.lastSeen));

  const versions = [...spread]
    .map(([key, count]) => {
      const [platform, version] = key.split("|");
      return { platform, version, devices: count, ...classifyDevice(platform, version, latest) };
    })
    .sort((a, b) => b.devices - a.devices);
  const spreadByPlatform = {};
  for (const entry of versions) {
    (spreadByPlatform[entry.platform] ??= []).push(entry);
  }
  for (const platform of Object.keys(spreadByPlatform)) {
    // Newest versions first inside a platform; the long tail of old versions is cut off.
    spreadByPlatform[platform] = spreadByPlatform[platform]
      .sort((a, b) => {
        const left = parseVersion(a.version);
        const right = parseVersion(b.version);
        if (left && right) return compareVersions(right, left);
        return left ? -1 : right ? 1 : 0;
      })
      .slice(0, maxSpreadVersions)
      .map(({ version, devices: count, status }) => ({ version: version || null, devices: count, status }));
  }

  return {
    available: true,
    windowDays: versionStatusWindowDays,
    supersededDays: supersededDefaultDays,
    latest,
    totals: {
      ...totals,
      accountsTotal: Number(accountsTotal.rows[0]?.accounts ?? 0),
      accounts: accounts.size,
      accountsOutdated: outdatedAccounts.length,
      staleDevices: Number(stale.rows[0]?.devices ?? 0),
      supersededDevices: Number(superseded.rows[0]?.hidden ?? 0),
      accountsWithoutDevice: Number(withoutDevice.rows[0]?.total ?? 0),
    },
    platforms: Object.fromEntries(byPlatform),
    spread: spreadByPlatform,
    accounts: outdatedAccounts.slice(0, maxAccountRows),
    accountsTruncated: outdatedAccounts.length > maxAccountRows,
    withoutDevice: withoutDevice.rows.map((row) => ({
      accountId: row.account_id,
      email: row.email,
      lastSync: row.last_sync,
    })),
  };
}
