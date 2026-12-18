import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { SignJWT } from "jose";
import { registerAdminRoutes } from "../src/admin-routes.js";
import {
  classifyPushRate,
  pushRateLevels,
  readSyncHealth,
  hasLiveTvPushLoop,
  summarizeDevices,
} from "../src/sync-health.js";

const daysAgo = (days) => new Date(Date.now() - days * 86_400_000).toISOString();

function healthPool({ failWith } = {}) {
  const queries = [];
  return {
    queries,
    async query(sql, params) {
      queries.push({ sql, params });
      if (sql.includes("from admin_accounts")) return { rows: [{ id: "admin-a" }] };
      if (failWith) throw Object.assign(new Error("failed"), { code: failWith });
      if (sql.includes("with per_hour")) {
        return {
          rows: [
            { account_id: "acc-1", email: "busy@example.test", pushes: "600", unchanged: "5", conflicts: "1", bytes: "120000000", devices: "0", without_device: "600", peak_hour: "300", busy_hours: "5" },
            { account_id: "acc-2", email: "calm@example.test", pushes: "20", unchanged: "10", conflicts: "0", bytes: "4000000", devices: "2", without_device: "0", peak_hour: "6" },
          ],
        };
      }
      if (sql.includes("from device_presence")) {
        return {
          rows: [
            { account_id: "acc-1", platform: "android", device_type: "phone", app_version: "2.6.043", last_seen: daysAgo(1) },
            { account_id: "acc-2", platform: "android", device_type: "tv", app_version: "2.6.031", last_seen: daysAgo(2) },
          ],
        };
      }
      if (sql.includes("changed_keys")) {
        return { rows: [{ account_id: "acc-1", key: "catalogsByProfile", pushes: "40" }, { account_id: "acc-1", key: "iptvByProfile", pushes: "12" }, { account_id: "acc-2", key: "settings", pushes: "3" }] };
      }
      if (sql.includes("from sync_push_log")) {
        return { rows: [{ pushes: "1000", accepted: "900", unchanged: "90", conflicts: "10", bytes: "300000000", accounts: "40" }] };
      }
      throw new Error(`Unexpected query: ${sql}`);
    },
  };
}

test("an account's busiest hour decides how conspicuous it is", () => {
  assert.equal(classifyPushRate(0), "ok");
  assert.equal(classifyPushRate(pushRateLevels.high - 1), "ok");
  assert.equal(classifyPushRate(pushRateLevels.high), "high");
  assert.equal(classifyPushRate(pushRateLevels.flood - 1), "high");
  assert.equal(classifyPushRate(pushRateLevels.flood), "flood");
  // One busy hour alone (someone trying out a setting) is not "high"; two are. A flood counts even in one hour.
  assert.equal(classifyPushRate(61, 1), "ok");
  assert.equal(classifyPushRate(61, 2), "high");
  assert.equal(classifyPushRate(150, 1), "flood");
});

test("devices are summarised newest first, without repeats, and old installs are left out", () => {
  const rows = [
    { platform: "android", device_type: "tv", app_version: "2.6.029", last_seen: daysAgo(3) },
    { platform: "android", device_type: "tv", app_version: "2.6.029", last_seen: daysAgo(5) },
    { platform: "web", device_type: "web", app_version: "1.0.097", last_seen: daysAgo(1) },
    { platform: "android", device_type: "phone", app_version: null, last_seen: daysAgo(2) },
    { platform: "android", device_type: "tv", app_version: "2.5.092", last_seen: daysAgo(60) },
  ];
  const tv = { platform: "android", deviceType: "tv", version: "2.6.029" };
  // The web player is listed as "web", once per version, whatever the browser profile calls its device type.
  assert.deepEqual(summarizeDevices([...rows, { platform: "web", device_type: "phone", app_version: "1.0.097", last_seen: daysAgo(2) }]), [
    { platform: "web", deviceType: "web", version: "1.0.097" },
    { platform: "android", deviceType: "phone", version: "" },
    tv,
  ]);
});

test("sync health reports totals, the busiest accounts and their app versions", async () => {
  const health = await readSyncHealth(healthPool());
  assert.equal(health.available, true);
  assert.deepEqual(
    { ...health.totals, topShare: Math.round(health.totals.topShare * 1000) / 1000 },
    { pushes: 1000, accepted: 900, unchanged: 90, conflicts: 10, bytes: 300000000, accounts: 40, topShare: 0.62 },
  );
  const [busy, calm] = health.accounts;
  assert.equal(busy.email, "busy@example.test");
  assert.equal(busy.peakPerHour, 300);
  assert.equal(busy.busyHours, 5);
  assert.equal(busy.level, "flood");
  assert.equal(busy.withoutDevice, 600);
  assert.deepEqual(busy.appVersions, [{ platform: "android", deviceType: "phone", version: "2.6.043" }]);
  assert.deepEqual(busy.changedSections, [{ name: "catalogsByProfile", pushes: 40 }, { name: "iptvByProfile", pushes: 12 }]);
  assert.equal(calm.level, "ok");
  assert.deepEqual(calm.appVersions, [{ platform: "android", deviceType: "tv", version: "2.6.031" }]);
  assert.equal(busy.liveTvPushLoop, false);
  assert.equal(calm.liveTvPushLoop, true);
});

test("sync health says so when the push log or its device column is missing", async () => {
  for (const code of ["42P01", "42703"]) {
    const health = await readSyncHealth(healthPool({ failWith: code }));
    assert.equal(health.available, false);
  }
  await assert.rejects(readSyncHealth(healthPool({ failWith: "XX000" })));
});

test("sync health is admin-only, uncached and returns the evaluation", async (t) => {
  const key = new TextEncoder().encode("test-sync-health-key-not-for-production");
  const pool = healthPool();
  const app = Fastify();
  registerAdminRoutes(app, { pool, jwtKey: key, publicDirectory: "" });
  t.after(() => app.close());
  assert.equal((await app.inject({ url: "/admin-api/sync-health" })).statusCode, 401);
  assert.equal(pool.queries.length, 0);
  const token = await new SignJWT({ purpose: "admin" })
    .setProtectedHeader({ alg: "HS256" })
    .setSubject("admin-a")
    .setExpirationTime("5m")
    .sign(key);
  const response = await app.inject({ url: "/admin-api/sync-health", headers: { authorization: `Bearer ${token}` } });
  assert.equal(response.statusCode, 200);
  assert.equal(response.headers["cache-control"], "no-store");
  assert.equal(response.json().accounts.length, 2);
});

test("only Android apps before 2.6.040 count as pushing the Live-TV state in a loop", () => {
  const android = (app_version) => ({ platform: "android", app_version });
  assert.equal(hasLiveTvPushLoop([android("2.6.039")]), true);
  assert.equal(hasLiveTvPushLoop([android("2.5.098")]), true);
  assert.equal(hasLiveTvPushLoop([android("2.6.040"), android("2.6.043")]), false);
  assert.equal(hasLiveTvPushLoop([android("2.6.043"), android("2.6.031")]), true);
  assert.equal(hasLiveTvPushLoop([{ platform: "web", app_version: "1.0.097" }, android(null), android("kaputt")]), false);
});