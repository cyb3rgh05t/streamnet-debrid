import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { registerAppPolicyRoutes } from "../src/admin-app-policy-routes.js";
import {
  affectedBy, appVersionFromAgent, blockFor, createAppPolicy, parseVersion, registerAppVersionGate, validatePolicyInput,
} from "../src/app-policy.js";

function fakePool(devices = []) {
  const store = { row: null, audits: [] };
  return {
    store,
    async query(sql, params = []) {
      const text = sql.trim();
      if (text.startsWith("select min_android_version")) return { rows: store.row ? [store.row] : [] };
      if (text.startsWith("insert into app_policy")) {
        store.row = { min_android_version: params[0], block_message: params[1] };
        return { rows: [] };
      }
      if (text.startsWith("insert into admin_audit_logs")) { store.audits.push({ operation: params[2], details: JSON.parse(params[4]) }); return { rows: [] }; }
      if (text.startsWith("select account_id, app_version")) return { rows: devices };
      return { rows: [] };
    },
  };
}

test("the version is read from the app's User-Agent, other clients have none", () => {
  assert.deepEqual(appVersionFromAgent("StreamNet/2.6.029 (Android TV)"), [2, 6, 29]);
  assert.deepEqual(appVersionFromAgent("StreamNet/2.6.050-debug (Android TV)"), [2, 6, 50]);
  for (const other of ["Mozilla/5.0 (X11; Linux)", "StreamNet/2.6.029", "TiviMate/5.0 (Android)", "", undefined]) {
    assert.equal(appVersionFromAgent(other), null, String(other));
  }
});

test("only an app below the minimum is blocked, with the stored text or a default", () => {
  const policy = { minVersion: "2.6.031", message: "Neu laden: Downloader-Code 1234" };
  assert.equal(blockFor("StreamNet/2.6.029 (Android TV)", policy).error, "Neu laden: Downloader-Code 1234");
  assert.equal(blockFor("StreamNet/2.6.030 (Android TV)", policy).code, "app_update_required");
  assert.match(blockFor("StreamNet/2.6.030 (Android TV)", { minVersion: "2.6.031" }).error, /2\.6\.030/);
  for (const allowed of ["StreamNet/2.6.031 (Android TV)", "StreamNet/2.6.050 (Android TV)", "StreamNet/2.7.001 (Android TV)", "Mozilla/5.0"]) {
    assert.equal(blockFor(allowed, policy), null, allowed);
  }
  assert.equal(blockFor("StreamNet/2.6.029 (Android TV)", { minVersion: null }), null);
});

test("a minimum version and the text are validated", () => {
  assert.deepEqual(validatePolicyInput({ minVersion: " 2.6.031 ", message: " Hallo " }), { minVersion: "2.6.031", message: "Hallo" });
  assert.deepEqual(validatePolicyInput({ minVersion: "", message: "" }), { minVersion: null, message: null });
  for (const bad of [{ minVersion: "2.6" }, { minVersion: "latest" }, { minVersion: "2.6.031.1" }, { message: "x".repeat(301) }, { message: "a\u0000b" }]) {
    assert.ok(validatePolicyInput(bad).error, JSON.stringify(bad).slice(0, 40));
  }
  assert.equal(parseVersion("2.6.031").join("."), "2.6.31");
});

test("sign-in and refresh of an old app are refused, everything else and newer apps are not", async () => {
  const pool = fakePool();
  pool.store.row = { min_android_version: "2.6.031", block_message: "Bitte updaten" };
  const app = Fastify();
  registerAppVersionGate(app, createAppPolicy({ pool, ttlMs: 0 }));
  for (const path of ["/auth-login", "/auth-refresh", "/cloud-auth-email", "/account-sync-push"]) {
    app.post(path, async () => ({ ok: true }));
  }
  const post = (url, agent) => app.inject({ method: "POST", url, headers: { "user-agent": agent }, payload: {} });
  const old = "StreamNet/2.6.029 (Android TV)";
  for (const path of ["/auth-login", "/auth-refresh", "/cloud-auth-email"]) {
    const reply = await post(path, old);
    assert.equal(reply.statusCode, 403, path);
    assert.deepEqual(reply.json(), { error: "Bitte updaten", code: "app_update_required", appVersion: "2.6.029" });
  }
  assert.equal((await post("/account-sync-push", old)).statusCode, 200);
  assert.equal((await post("/auth-login?x=1", old)).statusCode, 403);
  assert.equal((await post("/auth-login", "StreamNet/2.6.050 (Android TV)")).statusCode, 200);
  assert.equal((await post("/auth-login", "Mozilla/5.0 Chrome")).statusCode, 200);
  pool.store.row = null;
  assert.equal((await post("/auth-login", old)).statusCode, 200);
  await app.close();
});

test("a database error never blocks anyone", async () => {
  const pool = { async query() { throw new Error("down"); } };
  const policy = createAppPolicy({ pool, ttlMs: 0 });
  assert.deepEqual(await policy.get(), { minVersion: null, message: null });
});

test("affected devices are the apps that identify themselves (2.6.052 on) and lie below the minimum", async () => {
  const pool = fakePool([
    { account_id: "a", app_version: "2.6.052" }, { account_id: "a", app_version: "2.6.055" },
    { account_id: "b", app_version: "2.6.060" }, { account_id: "c", app_version: "2.6.053-debug" },
    { account_id: "d", app_version: "2.6.030" }, { account_id: "e", app_version: "garbage" },
  ]);
  // 2.6.030 is below the minimum too, but sends a browser User-Agent and cannot be recognised, so it is not counted.
  assert.deepEqual(await affectedBy(pool, "2.6.060"), { devices: 3, accounts: 2 });
  assert.deepEqual(await affectedBy(pool, "2.6.031"), { devices: 0, accounts: 0 });
  assert.deepEqual(await affectedBy(pool, ""), { devices: 0, accounts: 0 });
});

test("admin routes save the policy, log it, and show who is affected", async () => {
  const pool = fakePool([{ account_id: "a", app_version: "2.6.052" }]);
  const app = Fastify();
  const appPolicy = createAppPolicy({ pool, ttlMs: 0 });
  registerAppPolicyRoutes(app, { pool, appPolicy, authenticateAdmin: async () => ({ id: "admin-1" }) });
  const saved = await app.inject({ method: "PUT", url: "/admin-api/settings/app-policy", payload: { minVersion: "2.6.060", message: "Code 1234" } });
  assert.equal(saved.statusCode, 200);
  assert.deepEqual(saved.json(), { minVersion: "2.6.060", message: "Code 1234", affected: { devices: 1, accounts: 1 }, identifiesFrom: "2.6.052" });
  assert.equal(pool.store.audits[0].operation, "catalog_app_policy_save");
  assert.deepEqual(pool.store.audits[0].details, { from: null, to: "2.6.060", messageChanged: true });
  assert.equal((await app.inject({ method: "PUT", url: "/admin-api/settings/app-policy", payload: { minVersion: "nope" } })).statusCode, 400);
  assert.deepEqual((await app.inject({ url: "/admin-api/settings/app-policy/preview?version=2.6.060" })).json(), { devices: 1, accounts: 1 });
  assert.deepEqual((await app.inject({ url: "/admin-api/settings/app-policy/preview?version=abc" })).json(), { devices: 0, accounts: 0 });
  await app.close();
});
