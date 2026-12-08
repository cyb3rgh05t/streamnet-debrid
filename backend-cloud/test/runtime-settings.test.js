import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { registerServerSettingsRoutes } from "../src/admin-server-settings-routes.js";
import { decryptSecret } from "../src/secret-box.js";
import { createRuntimeSettings, saveServerSettings, testKey, validSender } from "../src/runtime-settings.js";

const jwtKey = new TextEncoder().encode("test-secret-test-secret-test-secret");
const TMDB = "tmdbkey1234567890";
const RESEND = "re_resendkey123456";

function fakePool() {
  const store = { row: null, audits: [], sql: [] };
  return {
    store,
    async query(sql, params = []) {
      const text = sql.trim();
      store.sql.push(text);
      if (text.startsWith("select tmdb_api_key_enc")) return { rows: store.row ? [store.row] : [] };
      if (text.startsWith("insert into server_settings")) {
        const columns = /\(id, (.*), updated_at\)/.exec(text)[1].split(", ");
        store.row = { tmdb_api_key_enc: null, resend_api_key_enc: null, email_from: null, ...store.row };
        columns.forEach((column, index) => { store.row[column] = params[index]; });
        return { rows: [] };
      }
      if (text.startsWith("insert into admin_audit_logs")) { store.audits.push({ operation: params[2], details: params[4] }); return { rows: [] }; }
      return { rows: [] };
    },
  };
}

const json = (body, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });

test("the sender must be a plain address, optionally with a name, and cannot carry line breaks", () => {
  for (const good of ["noreply@streamnet.live", "StreamNet Cloud <noreply@streamnet.live>"]) assert.ok(validSender(good), good);
  for (const bad of ["", "no-at-sign", "a@b", "x <y@z.de>\r\nBcc: evil@z.de", "\"Name\" <a@b.de>", "a@b.de, c@d.de", "<a@b.de>"]) assert.ok(!validSender(bad), bad);
});

test("keys are stored encrypted, kept when left empty, and removed on request", async () => {
  const pool = fakePool();
  const saved = await saveServerSettings(pool, jwtKey, { tmdbApiKey: TMDB, resendApiKey: RESEND, emailFrom: "StreamNet <noreply@streamnet.live>" });
  assert.deepEqual(saved.changes, { tmdbApiKey: "changed", resendApiKey: "changed", emailFrom: "StreamNet <noreply@streamnet.live>" });
  assert.ok(!JSON.stringify(pool.store.row).includes(TMDB) && !JSON.stringify(pool.store.row).includes(RESEND));
  assert.equal(decryptSecret(pool.store.row.tmdb_api_key_enc, jwtKey), TMDB);
  const keptKey = pool.store.row.resend_api_key_enc;
  const again = await saveServerSettings(pool, jwtKey, { emailFrom: "other@streamnet.live" });
  assert.deepEqual(again.changes, { emailFrom: "other@streamnet.live" });
  assert.equal(pool.store.row.resend_api_key_enc, keptKey);
  const cleared = await saveServerSettings(pool, jwtKey, { clear: ["tmdbApiKey", "emailFrom"] });
  assert.deepEqual(cleared.changes, { tmdbApiKey: "cleared", emailFrom: "cleared" });
  assert.equal(pool.store.row.tmdb_api_key_enc, null);
  assert.equal(pool.store.row.email_from, null);
  assert.deepEqual((await saveServerSettings(pool, jwtKey, {})).changes, {});
});

test("bad keys and senders are refused without touching the database", async () => {
  const pool = fakePool();
  for (const input of [{ tmdbApiKey: "kurz" }, { resendApiKey: "has space in it" }, { tmdbApiKey: "../../etc/passwd" }, { emailFrom: "kein-absender" }]) {
    assert.ok((await saveServerSettings(pool, jwtKey, input)).error, JSON.stringify(input));
  }
  assert.equal(pool.store.sql.length, 0);
});

test("a value saved in the panel wins over the .env, and the .env applies without one", async () => {
  const pool = fakePool();
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: { tmdbApiKey: "envtmdbkey123", resendApiKey: "", emailFrom: "Env <env@x.de>", emailFromSource: "env" } });
  let settings = await runtime.get();
  assert.deepEqual([settings.tmdbApiKey.source, settings.resendApiKey.source, settings.emailFrom.source], ["env", "none", "env"]);
  await saveServerSettings(pool, jwtKey, { tmdbApiKey: TMDB, emailFrom: "Panel <panel@x.de>" });
  assert.equal((await runtime.get()).tmdbApiKey.value, "envtmdbkey123", "cached until invalidated");
  runtime.invalidate();
  settings = await runtime.get();
  assert.deepEqual([settings.tmdbApiKey.value, settings.tmdbApiKey.source, settings.emailFrom.value], [TMDB, "panel", "Panel <panel@x.de>"]);
});

test("the TMDB lookup follows the key and is missing without one", async () => {
  const pool = fakePool();
  const runtime = createRuntimeSettings({ pool, jwtKey });
  assert.equal(await runtime.tmdbLookup(), null);
  await saveServerSettings(pool, jwtKey, { tmdbApiKey: TMDB });
  runtime.invalidate();
  const first = await runtime.tmdbLookup();
  assert.ok(first && typeof first.lookupMany === "function");
  assert.equal(await runtime.tmdbLookup(), first, "same key, same lookup (keeps its cache)");
  await saveServerSettings(pool, jwtKey, { tmdbApiKey: "anotherkey123456" });
  runtime.invalidate();
  assert.notEqual(await runtime.tmdbLookup(), first);
});

test("a missing table or a database error falls back to the .env instead of failing", async () => {
  const broken = { query: async () => { throw Object.assign(new Error("boom"), { code: "XX000" }); } };
  const runtime = createRuntimeSettings({ pool: broken, jwtKey, fallback: { resendApiKey: "envresend123", emailFrom: "e@x.de" } });
  assert.equal((await runtime.get()).resendApiKey.value, "envresend123");
  const missing = { query: async () => { throw Object.assign(new Error("no table"), { code: "42P01" }); } };
  assert.equal((await createRuntimeSettings({ pool: missing, jwtKey, fallback: { emailFrom: "e@x.de" } }).get()).emailFrom.value, "e@x.de");
});

test("the key test reports the answer of TMDB and Resend and leaks nothing", async () => {
  const seen = [];
  const answer = (status, body = {}) => async (url, options) => { seen.push({ url: String(url), headers: options.headers }); return json(body, status); };
  assert.equal((await testKey("tmdb", TMDB, answer(200))).ok, true);
  assert.equal(new URL(seen[0].url).searchParams.get("api_key"), TMDB);
  assert.equal((await testKey("tmdb", "eyJabc.def.ghi", answer(200))).ok, true);
  assert.equal(seen[1].headers.authorization, "Bearer eyJabc.def.ghi");
  assert.ok(!new URL(seen[1].url).searchParams.has("api_key"));
  const refused = await testKey("tmdb", TMDB, answer(401));
  assert.deepEqual([refused.ok, refused.message], [false, "TMDB lehnt den Schlüssel ab."]);
  assert.equal((await testKey("resend", RESEND, answer(200))).ok, true);
  assert.equal((await testKey("resend", RESEND, answer(401, { name: "restricted_api_key" }))).ok, true);
  assert.equal((await testKey("resend", RESEND, answer(401, { name: "invalid_api_key" }))).ok, false);
  const down = await testKey("tmdb", TMDB, async () => { throw new Error(`failed ${TMDB}`); });
  assert.equal(down.ok, false);
  assert.ok(!JSON.stringify(down).includes(TMDB));
  assert.equal((await testKey("tmdb", "", answer(200))).ok, false);
});

function routeFixture(t, fetchImpl) {
  const pool = fakePool();
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: { emailFrom: "StreamNet Cloud <noreply@example.com>", emailFromSource: "default" } });
  const app = Fastify();
  registerServerSettingsRoutes(app, {
    pool, jwtKey, runtime, fetchImpl,
    authenticateAdmin: async (request) => {
      if (request.headers.authorization !== "Bearer admin") throw Object.assign(new Error("no"), { statusCode: 401 });
      return { id: "admin-1" };
    },
  });
  t.after(() => app.close());
  const headers = { authorization: "Bearer admin" };
  return { pool, send: (method, url, payload) => app.inject({ method, url, headers, payload }), app };
}

test("the server settings routes need an admin", async (t) => {
  const { app, pool } = routeFixture(t, async () => json({}));
  for (const [method, url] of [["GET", "/admin-api/settings/server"], ["PUT", "/admin-api/settings/server"], ["POST", "/admin-api/settings/server/test"]]) {
    assert.equal((await app.inject({ method, url, payload: method === "GET" ? undefined : {} })).statusCode, 401, url);
  }
  assert.equal(pool.store.sql.length, 0);
});

test("saving returns only where the values come from, and the audit log never holds a key", async (t) => {
  const { send, pool } = routeFixture(t, async () => json({}));
  const before = (await send("GET", "/admin-api/settings/server")).json();
  const keysAndSender = ({ tmdb, resend, emailFrom, unreadable }) => ({ tmdb, resend, emailFrom, unreadable });
  assert.deepEqual(keysAndSender(before), { tmdb: { source: "none", hint: null }, resend: { source: "none", hint: null }, emailFrom: { source: "default", value: "StreamNet Cloud <noreply@example.com>" }, unreadable: false });
  const saved = await send("PUT", "/admin-api/settings/server", { tmdbApiKey: TMDB, resendApiKey: RESEND, emailFrom: "Panel <panel@streamnet.live>" });
  assert.equal(saved.statusCode, 200);
  assert.deepEqual(keysAndSender(saved.json()), { tmdb: { source: "panel", hint: "7890" }, resend: { source: "panel", hint: "3456" }, emailFrom: { source: "panel", value: "Panel <panel@streamnet.live>" }, unreadable: false });
  const everything = JSON.stringify([saved.json(), pool.store.audits]);
  assert.ok(!everything.includes(TMDB) && !everything.includes(RESEND));
  assert.deepEqual(pool.store.audits.map((audit) => audit.operation), ["catalog_server_settings_save"]);
  const removed = await send("PUT", "/admin-api/settings/server", { clear: ["tmdbApiKey"] });
  assert.equal(removed.json().tmdb.source, "none");
  assert.equal((await send("PUT", "/admin-api/settings/server", { tmdbApiKey: "x" })).statusCode, 400);
  assert.equal(pool.store.audits.length, 2, "a refused change is not audited");
});

test("the test route uses a typed key first and the saved one otherwise", async (t) => {
  const used = [];
  const { send } = routeFixture(t, async (url) => { used.push(new URL(url).searchParams.get("api_key")); return json({}); });
  assert.deepEqual((await send("POST", "/admin-api/settings/server/test", { service: "tmdb" })).json().ok, false);
  await send("PUT", "/admin-api/settings/server", { tmdbApiKey: TMDB });
  assert.equal((await send("POST", "/admin-api/settings/server/test", { service: "tmdb" })).json().ok, true);
  assert.equal((await send("POST", "/admin-api/settings/server/test", { service: "tmdb", apiKey: "typedkey123456" })).json().ok, true);
  assert.deepEqual(used, [TMDB, "typedkey123456"]);
  assert.equal((await send("POST", "/admin-api/settings/server/test", { service: "other" })).statusCode, 400);
});
