import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { SignJWT } from "jose";
import { registerAdminRoutes } from "../src/admin-routes.js";
import {
  classifyDevice,
  compareVersions,
  parseVersion,
  readVersionStatus,
} from "../src/version-status.js";

const latest = { android: "2.6.042", web: "1.0.099" };
const hoursAgo = (hours) => new Date(Date.now() - hours * 3_600_000).toISOString();

test("versions are read from their numbers and a build suffix does not change the order", () => {
  assert.deepEqual(parseVersion("2.6.042"), { parts: [2, 6, 42], suffix: null });
  assert.deepEqual(parseVersion("2.6.042-debug"), { parts: [2, 6, 42], suffix: "debug" });
  assert.equal(parseVersion(""), null);
  assert.equal(parseVersion(null), null);
  assert.equal(parseVersion("abc"), null);
  assert.equal(compareVersions(parseVersion("2.6.9"), parseVersion("2.6.10")), -1);
  assert.equal(compareVersions(parseVersion("2.10.0"), parseVersion("2.9.99")), 1);
  assert.equal(compareVersions(parseVersion("2.6.042-debug"), parseVersion("2.6.042")), 0);
});

test("a device is judged against the current version of its own platform", () => {
  assert.deepEqual(classifyDevice("android", "2.6.042", latest), { status: "current", behind: null, suffix: null });
  assert.deepEqual(classifyDevice("android", "2.6.031", latest), { status: "outdated", behind: 11, suffix: null });
  assert.equal(classifyDevice("android", "2.5.097", latest).status, "outdated");
  assert.equal(classifyDevice("android", "2.5.097", latest).behind, null);
  assert.equal(classifyDevice("android", "2.6.043", latest).status, "ahead");
  assert.equal(classifyDevice("android", "2.6.042-debug", latest).status, "current");
  // The web version number must not be compared with the Android one.
  assert.equal(classifyDevice("web", "1.0.099", latest).status, "current");
  assert.equal(classifyDevice("web", "1.0.097", latest).status, "outdated");
});

test("devices without a usable version, or with no known current version, count as unknown", () => {
  assert.equal(classifyDevice("android", null, latest).status, "unknown");
  assert.equal(classifyDevice("android", "dev", latest).status, "unknown");
  assert.equal(classifyDevice("android", "2.6.001", { web: "1.0.099" }).status, "unknown");
  assert.equal(classifyDevice("ios", "1.0.0", latest).status, "unknown");
});

function statusPool({ failWith } = {}) {
  return {
    async query(sql) {
      if (sql.includes("from admin_accounts")) return { rows: [{ id: "admin-a" }] };
      if (failWith) throw Object.assign(new Error("failed"), { code: failWith });
      if (sql.includes("from device_presence presence") && sql.includes("join accounts")) {
        return {
          rows: [
            { account_id: "acc-1", email: "one@example.test", install_id: "tv", platform: "android", device_type: "tv", app_version: "2.6.031", distribution: "sideload", last_seen: hoursAgo(1) },
            { account_id: "acc-1", email: "one@example.test", install_id: "ph", platform: "android", device_type: "phone", app_version: "2.6.042", distribution: "sideload", last_seen: hoursAgo(2) },
            { account_id: "acc-2", email: "two@example.test", install_id: "ph2", platform: "android", device_type: "phone", app_version: "2.6.042", distribution: "sideload", last_seen: hoursAgo(4) },
            { account_id: "acc-3", email: "three@example.test", install_id: "old", platform: "android", device_type: "tv", app_version: null, distribution: null, last_seen: hoursAgo(5) },
          ],
        };
      }
      if (sql.includes("from device_activity_daily")) return { rows: [{ today: 3, week: 9, month: 20, accounts: 15 }] };
      if (sql.includes("group by app_version")) return { rows: [{ app_version: "1.0.097", profiles: 2 }, { app_version: "1.0.099", profiles: 5 }, { app_version: "1.0.100", profiles: 1 }] };
      if (sql.includes("presence.platform = 'web'")) return { rows: [{ accounts: 6 }] };
      if (sql.includes("count(*)::int as hidden")) return { rows: [{ hidden: 3 }] };
      if (sql.includes("count(*)::int as devices")) return { rows: [{ devices: 7 }] };
      if (sql.includes("count(*)::int as accounts")) return { rows: [{ accounts: 12 }] };
      if (sql.includes("not exists")) {
        return { rows: [{ account_id: "acc-9", email: "silent@example.test", last_sync: hoursAgo(30), total: 4 }] };
      }
      throw new Error(`Unexpected query: ${sql}`);
    },
  };
}

test("version status lists only accounts with outdated devices and counts the rest", async () => {
  const status = await readVersionStatus(statusPool(), latest);
  assert.equal(status.available, true);
  assert.deepEqual(status.totals, {
    devices: 4, current: 2, outdated: 1, ahead: 0, unknown: 1,
    accounts: 3, accountsOutdated: 1, staleDevices: 7, supersededDevices: 3, accountsWithoutDevice: 4, accountsWebOnly: 6, accountsTotal: 12,
  });
  assert.equal(status.accounts.length, 1);
  const [account] = status.accounts;
  assert.equal(account.email, "one@example.test");
  assert.equal(account.outdated, 1);
  assert.deepEqual(account.devices.map((device) => [device.platform, device.version, device.behind]), [
    ["android", "2.6.031", 11],
  ]);
  assert.deepEqual(status.spread.android.map((entry) => [entry.version, entry.devices, entry.status]), [
    ["2.6.042", 2, "current"],
    ["2.6.031", 1, "outdated"],
    [null, 1, "unknown"],
  ]);
  assert.deepEqual(status.withoutDevice, [{ accountId: "acc-9", email: "silent@example.test", lastSync: status.withoutDevice[0].lastSync }]);
});

test("the web player is reported as a whole: browser profiles per period and their versions, newest first", async () => {
  const { web } = await readVersionStatus(statusPool(), latest);
  assert.deepEqual(
    { today: web.activeToday, week: web.active7Days, month: web.active30Days, accounts: web.accounts30Days },
    { today: 3, week: 9, month: 20, accounts: 15 },
  );
  assert.deepEqual(web.versions.map((entry) => [entry.version, entry.profiles, entry.status]), [
    ["1.0.100", 1, "ahead"],
    ["1.0.099", 5, "current"],
    ["1.0.097", 2, "outdated"],
  ]);
});

test("the version lists never contain the web player: the queries leave it out", async () => {
  const seen = [];
  const pool = { query: async (sql, params) => { seen.push(sql); return statusPool().query(sql, params); } };
  await readVersionStatus(pool, latest);
  const lists = seen.filter((sql) => sql.includes("from device_presence presence") && (sql.includes("join accounts") || sql.includes("as hidden")));
  assert.equal(lists.length, 2);
  for (const sql of lists) assert.match(sql, /presence\.platform <> 'web'/);
});

test("version status says so when the device list does not exist yet", async () => {
  const status = await readVersionStatus(statusPool({ failWith: "42P01" }), latest);
  assert.equal(status.available, false);
});

test("the version status route is admin-only and reports lookups that failed", async (t) => {
  const key = new TextEncoder().encode("test-version-status-key-not-for-production");
  const app = Fastify();
  registerAdminRoutes(app, { pool: statusPool(), jwtKey: key, publicDirectory: "" });
  t.after(() => app.close());
  t.mock.method(globalThis, "fetch", async (url) => {
    if (String(url).includes("web.streamnet.live")) return { ok: false, status: 502, json: async () => ({}) };
    return {
      ok: true,
      json: async () => ({
        tag_name: "2.6.042",
        draft: false,
        prerelease: false,
        published_at: "2026-12-01T07:03:18Z",
        assets: [{ name: "StreamNet-Debrid-2.6.042.apk" }],
      }),
    };
  });
  assert.equal((await app.inject({ url: "/admin-api/version-status" })).statusCode, 401);
  const token = await new SignJWT({ purpose: "admin" })
    .setProtectedHeader({ alg: "HS256" })
    .setSubject("admin-a")
    .setExpirationTime("5m")
    .sign(key);
  const response = await app.inject({ url: "/admin-api/version-status", headers: { authorization: `Bearer ${token}` } });
  assert.equal(response.statusCode, 200);
  assert.equal(response.headers["cache-control"], "no-store");
  const body = response.json();
  assert.deepEqual(body.latest, { android: "2.6.042" });
  assert.match(body.lookupErrors.web, /Webplayer HTTP 502/);
  // Without a known web version the web device cannot be called outdated.
  assert.equal(body.totals.outdated, 1);
  assert.equal(body.totals.unknown, 1);
  assert.equal(body.web.versions.every((entry) => entry.status === "unknown"), true, "without a known web version nothing is judged");
});
