import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { SignJWT } from "jose";
import { readFile } from "node:fs/promises";
import { registerAdminRoutes } from "../src/admin-routes.js";

const accountId = "c359e606-48d3-4f16-924c-243178cbcc01";
async function fixture(t, custom = () => null) {
  const queries = [];
  const key = new TextEncoder().encode("test-admin-presence-key");
  const app = Fastify();
  registerAdminRoutes(app, {
    publicDirectory: "", jwtKey: key,
    pool: {
      async query(sql, params) {
        queries.push({ sql, params });
        const answer = custom(sql, params);
        if (answer) return answer;
        if (sql.includes("from admin_accounts")) return { rows: [{ id: "admin" }] };
        if (sql.includes("presence_supported")) return { rows: [
          { install_id: "live", online: true, presence_supported: true },
          { install_id: "expired", online: false, presence_supported: true },
          { install_id: "legacy", online: false, presence_supported: false },
        ] };
        if (sql.includes("snapshots.payload,")) return { rows: [{ id: accountId }] };
        if (sql.includes("from account_sessions")) return { rows: [] };
        if (sql.includes("removed_devices")) return { rows: [{ removed_devices: 1, removed_events: 0 }] };
        if (sql.includes("as total")) return { rows: [{ total: 0 }] };
        return { rows: [] };
      },
    },
  });
  t.after(() => app.close());
  const token = await new SignJWT({ purpose: "admin" })
    .setProtectedHeader({ alg: "HS256" }).setSubject("admin").setExpirationTime("5m").sign(key);
  return { app, queries, headers: { authorization: `Bearer ${token}` } };
}

test("account counts and online-only pagination use authenticated presence with the same 90-second cutoff", async t => {
  const { app, headers, queries } = await fixture(t);
  const response = await app.inject({ url: "/admin-api/accounts?online_only=1", headers });
  assert.equal(response.statusCode, 200);
  const countQueries = queries.filter(({ sql }) => sql.includes("from device_presence"));
  assert.equal(countQueries.length, 2);
  for (const { sql, params } of countQueries) {
    assert.match(sql, /account_id = accounts.id/);
    assert.match(sql, /last_seen >= now\(\) - interval '90 seconds'/);
    assert.doesNotMatch(sql, /app_usage_events/);
    assert.equal(params.at(-1), true);
  }
});

test("device details distinguish live, expired and unsupported clients; analytics cannot prove online", async t => {
  const { app, headers, queries } = await fixture(t);
  const response = await app.inject({ url: `/admin-api/accounts/${accountId}`, headers });
  assert.equal(response.statusCode, 200);
  assert.deepEqual(response.json().account.devices.map(d => [d.install_id, d.online, d.status_label]), [
    ["live", true, "Online"], ["expired", false, "Offline"], ["legacy", false, "Kein Live-Status"],
  ]);
  const { sql, params } = queries.find(({ sql }) => sql.includes("presence_supported"));
  assert.deepEqual(params, [accountId]);
  assert.match(sql, /presence_supported and last_seen >= now\(\) - interval '90 seconds' as online/);
  assert.match(sql, /false as presence_supported/);
  assert.match(sql, /presence.account_id = \$1/);
  assert.match(sql, /presence.install_id = app_usage_events.install_id/);
});

test("account details carry the remote settings catalog the settings tab renders from", async t => {
  const { app, headers } = await fixture(t);
  const response = await app.inject({ url: `/admin-api/accounts/${accountId}`, headers });
  assert.equal(response.statusCode, 200);
  const catalog = response.json().settingsCatalog;
  assert.ok(Array.isArray(catalog) && catalog.length > 0);
  const fields = catalog.flatMap(group => group.settings.map(setting => setting.field));
  assert.ok(fields.includes("autoPlayNext") && fields.includes("subtitleSize"));
});

test("removal deletes presence and analytics, while offline cleanup excludes recent heartbeats", async t => {
  const { app, headers, queries } = await fixture(t);
  for (const suffix of ["offline", "install-a"]) {
    const response = await app.inject({ method: "DELETE", url: `/admin-api/accounts/${accountId}/devices/${suffix}`, headers });
    assert.equal(response.statusCode, 200);
    assert.equal(response.json().removed_devices, 1);
    assert.equal(response.json().removed_events, 0);
  }
  const removals = queries.filter(({ sql }) => sql.includes("delete from device_presence"));
  assert.equal(removals.length, 2);
  assert.match(removals[0].sql, /last_seen < now\(\) - interval '90 seconds'/);
  assert.match(removals[0].sql, /presence.last_seen >= now\(\) - interval '90 seconds'/);
  assert.match(removals[0].sql, /not exists/);
  assert.deepEqual(removals[0].params, [accountId]);
  assert.deepEqual(removals[1].params, [accountId, ["install-a"]]);
  for (const { sql } of removals) assert.match(sql, /delete from app_usage_events/);
});

test("presence is bounded per account and installation and cascades on account deletion", async () => {
  const sql = await readFile(new URL("../migrations/012_device_presence.sql", import.meta.url), "utf8");
  assert.match(sql, /references accounts\(id\) on delete cascade/);
  assert.match(sql, /primary key \(account_id, install_id\)/);
});

test("several devices can be removed at once; it is checked, bounded and logged without the full device ids", async t => {
  const { app, headers, queries } = await fixture(t, (sql) =>
    sql.includes("select install_id, platform, device_type, app_version from device_presence")
      ? { rows: [{ install_id: "abcdef12-1111", platform: "android", device_type: "tv", app_version: "2.6.031" }] }
      : null);
  const url = `/admin-api/accounts/${accountId}/devices/remove`;
  assert.equal((await app.inject({ method: "POST", url, payload: { install_ids: ["a"] } })).statusCode, 401);
  for (const payload of [{}, { install_ids: [] }, { install_ids: ["", "  "] }, { install_ids: Array.from({ length: 201 }, (_, index) => `id-${index}`) }]) {
    assert.equal((await app.inject({ method: "POST", url, headers, payload })).statusCode, 400, JSON.stringify(payload).slice(0, 40));
  }
  assert.equal(queries.filter(({ sql }) => sql.includes("delete from device_presence")).length, 0);

  const response = await app.inject({ method: "POST", url, headers, payload: { install_ids: ["abcdef12-1111", "abcdef12-1111", "other"] } });
  assert.equal(response.statusCode, 200);
  assert.equal(response.json().removed_devices, 1);
  const removal = queries.find(({ sql }) => sql.includes("delete from device_presence"));
  assert.deepEqual(removal.params, [accountId, ["abcdef12-1111", "other"]], "duplicates are dropped, nothing but the given ids");
  const audit = queries.find(({ sql }) => sql.includes("insert into admin_audit_logs"));
  assert.equal(audit.params[3], "remove_devices");
  const details = JSON.parse(audit.params[5]);
  assert.deepEqual(details.devices, [{ id: "abcdef12", platform: "android", deviceType: "tv", version: "2.6.031" }]);
});

test("replaced devices of one account can be previewed and then removed, with the number of days checked", async t => {
  const candidate = { install_id: "old-device-1", platform: "android", device_type: "tv", app_version: "2.6.031", last_seen: "2026-12-01T00:00:00.000Z" };
  const { app, headers, queries } = await fixture(t, (sql) => (sql.includes("from device_presence d") ? { rows: [candidate] } : null));
  const url = `/admin-api/accounts/${accountId}/devices/superseded`;
  assert.equal((await app.inject({ method: "POST", url, headers, payload: { days: 0 } })).statusCode, 400);

  const preview = await app.inject({ method: "POST", url, headers, payload: { dry_run: true } });
  assert.equal(preview.statusCode, 200);
  assert.equal(preview.json().days, 3);
  assert.deepEqual(preview.json().devices.map((device) => device.install_id), ["old-device-1"]);
  assert.equal(queries.filter(({ sql }) => sql.includes("delete from device_presence")).length, 0, "a preview deletes nothing");
  const selection = queries.find(({ sql }) => sql.includes("from device_presence d"));
  assert.deepEqual(selection.params, [accountId, 3]);
  assert.match(selection.sql, /newer\.last_seen > d\.last_seen/);

  const real = await app.inject({ method: "POST", url, headers, payload: { days: 5 } });
  assert.equal(real.statusCode, 200);
  assert.equal(real.json().removed_devices, 1);
  assert.deepEqual(queries.find(({ sql }) => sql.includes("delete from device_presence")).params, [accountId, ["old-device-1"]]);
  const audit = queries.filter(({ sql }) => sql.includes("insert into admin_audit_logs")).at(-1);
  assert.equal(audit.params[3], "remove_superseded_devices");
  assert.equal(JSON.parse(audit.params[5]).days, 5);
});

test("every device removal of the account page is written to the audit log", async t => {
  const { app, headers, queries } = await fixture(t);
  await app.inject({ method: "DELETE", url: `/admin-api/accounts/${accountId}/devices/offline`, headers });
  await app.inject({ method: "DELETE", url: `/admin-api/accounts/${accountId}/devices/install-a`, headers });
  await app.inject({ method: "POST", url: `/admin-api/accounts/${accountId}/devices/cleanup`, headers, payload: {} });
  const operations = queries.filter(({ sql }) => sql.includes("insert into admin_audit_logs")).map(({ params }) => params[3]);
  assert.deepEqual(operations, ["remove_offline_devices", "remove_devices", "cleanup_device_events"]);
});

test("the account stats count every account with the same 90-second cutoff and leave out tables of later migrations", async t => {
  const missing = Object.assign(new Error("no table"), { code: "42P01" });
  const { app, headers, queries } = await fixture(t, (sql) => {
    if (sql.includes("never_synced")) return { rows: [{ total: 141, new24h: 1, new7d: 4, never_synced: 6, online: 3, active24h: 40, active7d: 90 }] };
    if (sql.includes("from pending_signups")) return { rows: [{ count: 2 }] };
    if (sql.includes("from password_reset_log")) throw missing;
    return null;
  });
  assert.equal((await app.inject({ url: "/admin-api/account-stats" })).statusCode, 401);
  const response = await app.inject({ url: "/admin-api/account-stats", headers });
  assert.equal(response.statusCode, 200);
  assert.deepEqual(response.json(), {
    total: 141, new24h: 1, new7d: 4, neverSynced: 6, online: 3, active24h: 40, active7d: 90, pendingSignups: 2, passwordResets7d: null,
  });
  const totals = queries.find(({ sql }) => sql.includes("never_synced")).sql;
  assert.match(totals, /last_seen >= now\(\) - interval '90 seconds'/);
  assert.match(queries.find(({ sql }) => sql.includes("from pending_signups")).sql, /expires_at > now\(\)/);
});