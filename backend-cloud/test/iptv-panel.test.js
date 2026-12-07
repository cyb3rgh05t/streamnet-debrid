import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { registerIptvPanelRoutes } from "../src/admin-iptv-routes.js";
import {
  PanelError,
  classifyUserAgent,
  decryptSecret,
  encryptSecret,
  normalizePanelUrl,
  readConnections,
  summarizeConnections,
  testPanel,
} from "../src/iptv-panel.js";

// Made-up credentials: the real panel key must never appear in the repository.
const jwtKey = new TextEncoder().encode("test-secret-test-secret-test-secret");
const credentials = { url: "https://panel.example.test", accessCode: "ACCESSCODE1", apiKey: "KEYKEYKEY1234" };

const row = (type, userAgent, extra = {}) => ({ type: String(type), user_agent: userAgent, user_id: "1", stream_display_name: "Kanal", ...extra });
const json = (body, status = 200) => new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });

test("secrets round-trip, differ on every encryption and are unreadable with another key", () => {
  const first = encryptSecret("geheim", jwtKey);
  assert.notEqual(first, encryptSecret("geheim", jwtKey));
  assert.ok(!first.includes("geheim"));
  assert.equal(decryptSecret(first, jwtKey), "geheim");
  assert.equal(decryptSecret(first, new TextEncoder().encode("another-secret-another-secret-12")), null);
  assert.equal(decryptSecret("kaputt", jwtKey), null);
  assert.equal(decryptSecret(null, jwtKey), null);
});

test("the panel address is reduced to its origin and only http(s) without logins is accepted", () => {
  assert.equal(normalizePanelUrl("nimbus.example.test"), "https://nimbus.example.test");
  assert.equal(normalizePanelUrl(" https://nimbus.example.test/abc/?x=1 "), "https://nimbus.example.test");
  assert.equal(normalizePanelUrl("http://10.0.0.5:8080/"), "http://10.0.0.5:8080");
  assert.equal(normalizePanelUrl(""), "");
  assert.equal(normalizePanelUrl("ftp://nimbus.example.test"), null);
  assert.equal(normalizePanelUrl("https://user:pw@nimbus.example.test"), null);
});

test("the app is recognised by its User-Agent, the web player by the bare VLC name", () => {
  assert.deepEqual(classifyUserAgent("StreamNet/2.6.046 VLC/3.0.20 LibVLC/3.0.20"), { kind: "app", version: "2.6.046" });
  assert.deepEqual(classifyUserAgent("VLC/3.0.20 LibVLC/3.0.20"), { kind: "web", version: null });
  for (const other of ["TiviMate/5.0", "Mozilla/5.0 (X11)", "Lavf/60", "", null, "Foo StreamNet/1.0"]) assert.equal(classifyUserAgent(other).kind, "other", String(other));
});

test("connections are counted by kind and by client, and only counts and stream names remain", () => {
  const app = "StreamNet/2.6.046 VLC/3.0.20 LibVLC/3.0.20";
  const summary = summarizeConnections([
    row(1, app, { user_id: "7", username: "geheim", user_ip: "203.0.113.9" }),
    row(1, app, { user_id: "7" }),
    row(2, app, { user_id: "8", stream_display_name: "Film" }),
    row(5, "VLC/3.0.20 LibVLC/3.0.20"),
    row(1, "TiviMate/5.0"),
    row(4, "TiviMate/5.0"),
    row(1, ""),
  ]);
  assert.deepEqual(summary.total, { live: 5, movies: 1, series: 1, all: 7 });
  assert.deepEqual(summary.app, { live: 2, movies: 1, series: 0, all: 3, lines: 2 });
  assert.equal(summary.web, 1);
  assert.equal(summary.other, 3);
  assert.deepEqual(summary.appVersions, [{ version: "2.6.046", connections: 3 }]);
  assert.deepEqual(summary.otherClients[0], { name: "TiviMate", connections: 2 });
  assert.deepEqual(summary.topStreams[0], { name: "Kanal", connections: 5, app: 2 });
  assert.deepEqual(summary.watchingMovies, [{ name: "Film", connections: 1, app: 1 }]);
  assert.deepEqual(summary.watchingSeries, [{ name: "Kanal", connections: 1, app: 0, episodes: [] }]);
  const text = JSON.stringify(summary);
  assert.ok(!text.includes("geheim") && !text.includes("203.0.113.9"));
});

test("movies and series are listed apart, and episodes count for their show", () => {
  const app = "StreamNet/2.6.046 VLC/3.0.20 LibVLC/3.0.20";
  const summary = summarizeConnections([
    row(5, app, { stream_display_name: "Dexter - S01E02 - Der Tod" }),
    row(5, "TiviMate/5.0", { stream_display_name: "Dexter - S01E01 - Anfang" }),
    row(5, "TiviMate/5.0", { stream_display_name: "Dexter - S01E01 - Anfang" }),
    row(5, "TiviMate/5.0", { stream_display_name: "Grimm - S03E09" }),
    row(2, "TiviMate/5.0", { stream_display_name: "Mamma Mia!" }),
    row(1, "TiviMate/5.0", { stream_display_name: "RTL" }),
  ]);
  assert.deepEqual(summary.watchingSeries, [
    { name: "Dexter", connections: 3, app: 1, episodes: ["S01E01", "S01E02"] },
    { name: "Grimm", connections: 1, app: 0, episodes: ["S03E09"] },
  ]);
  assert.deepEqual(summary.watchingMovies.map((entry) => entry.name), ["Mamma Mia!"]);
  assert.deepEqual(summary.topStreams.map((entry) => entry.name), ["RTL"]);
});

test("all pages are read and the request carries the key and access code only in the address", async () => {
  const calls = [];
  const page = (count) => Array.from({ length: count }, () => row(1, "x"));
  const fetchImpl = async (address, options) => {
    calls.push({ address: String(address), options });
    const start = Number(new URL(address).searchParams.get("start"));
    return json({ status: "STATUS_SUCCESS", recordsTotal: "1500", data: start === 0 ? page(1000) : page(500) });
  };
  const { rows, truncated } = await readConnections(credentials, fetchImpl);
  assert.equal(rows.length, 1500);
  assert.equal(truncated, false);
  assert.equal(calls.length, 2);
  const first = new URL(calls[0].address);
  assert.equal(first.pathname, "/ACCESSCODE1/");
  assert.equal(first.searchParams.get("action"), "live_connections");
  assert.equal(first.searchParams.get("api_key"), credentials.apiKey);
  assert.equal(calls[0].options.redirect, "error");
});

test("panel errors are explained without leaking the address, the access code or the key", async () => {
  const cases = [
    [async () => { throw Object.assign(new Error(`connect ECONNREFUSED ${credentials.url}/ACCESSCODE1/?api_key=KEYKEYKEY1234`), { cause: new Error("x") }); }, /nicht erreichbar/],
    [async () => { throw Object.assign(new Error("timed out"), { name: "TimeoutError" }); }, /Zeitüberschreitung/],
    [async () => json({}, 429), /Rate-Limit/],
    [async () => json({}, 403), /lehnt den Zugang ab/],
    [async () => json({}, 404), /nicht gefunden/],
    [async () => new Response("<html>", { status: 200 }), /keine gültige Antwort/],
    [async () => json({ status: "STATUS_FAILURE", error: "api_key=KEYKEYKEY1234" }), /STATUS_FAILURE/],
  ];
  for (const [fetchImpl, pattern] of cases) {
    const error = await testPanel(credentials, fetchImpl).then(() => null, (thrown) => thrown);
    assert.ok(error instanceof PanelError, String(pattern));
    assert.match(error.message, pattern);
    for (const secret of ["KEYKEYKEY1234", "ACCESSCODE1", "panel.example.test"]) assert.ok(!error.message.includes(secret), `${pattern} leaks ${secret}`);
  }
});

function fixture(t, fetchImpl) {
  const store = { row: null, samples: [], audits: [], peaks: [], sql: [] };
  const pool = {
    async query(sql, params = []) {
      const text = sql.trim();
      store.sql.push(text);
      if (text.startsWith("insert into iptv_panel_peaks")) { store.peaks.push(params); return { rows: [] }; }
      if (text.startsWith("select url, enabled")) return { rows: store.row ? [store.row] : [] };
      if (text.startsWith("insert into iptv_panel_settings")) {
        const [url, enabled, code, key] = params;
        store.row = { url, enabled, access_code_enc: code ?? store.row?.access_code_enc ?? null, api_key_enc: key ?? store.row?.api_key_enc ?? null, updated_at: new Date() };
        return { rows: [] };
      }
      if (text.startsWith("delete from iptv_panel_settings")) { store.row = null; return { rows: [] }; }
      if (text.startsWith("insert into iptv_panel_samples")) { store.samples.push(params); return { rows: [] }; }
      if (text.startsWith("insert into admin_audit_logs")) { store.audits.push({ operation: params[2], details: params[4] }); return { rows: [] }; }
      if (text.startsWith("select max(live")) return { rows: [{ total: null, app: null }] };
      return { rows: [] };
    },
  };
  const app = Fastify();
  registerIptvPanelRoutes(app, {
    pool,
    jwtKey,
    fetchImpl,
    authenticateAdmin: async (request) => {
      if (request.headers.authorization !== "Bearer admin") throw Object.assign(new Error("Missing admin token"), { statusCode: 401 });
      return { id: "admin-1", email: "admin@example.test" };
    },
  });
  t.after(() => app.close());
  const headers = { authorization: "Bearer admin" };
  return { app, store, headers, send: (method, url, payload) => app.inject({ method, url, headers, payload }) };
}

const goodPanel = async () => json({ status: "STATUS_SUCCESS", recordsTotal: "2", data: [row(1, "StreamNet/2.6.046 VLC/3.0.20 LibVLC/3.0.20"), row(2, "TiviMate/5.0")] });

test("every IPTV route needs an admin", async (t) => {
  const { app, store } = fixture(t, goodPanel);
  for (const [method, url] of [["GET", "/admin-api/iptv-panel"], ["POST", "/admin-api/iptv-panel/refresh"], ["PUT", "/admin-api/iptv-panel/settings"], ["POST", "/admin-api/iptv-panel/clear"], ["POST", "/admin-api/iptv-panel/test"]]) {
    assert.equal((await app.inject({ method, url, payload: method === "GET" ? undefined : {} })).statusCode, 401, url);
  }
  assert.equal(store.row, null);
});

test("the secrets are stored encrypted, never sent back and never written to the audit log", async (t) => {
  const { send, store } = fixture(t, goodPanel);
  const saved = await send("PUT", "/admin-api/iptv-panel/settings", { ...credentials, url: "panel.example.test/", enabled: true });
  assert.equal(saved.statusCode, 200);
  assert.equal(store.row.url, "https://panel.example.test");
  assert.ok(store.row.api_key_enc.startsWith("v1:") && store.row.access_code_enc.startsWith("v1:"));
  assert.equal(decryptSecret(store.row.api_key_enc, jwtKey), credentials.apiKey);
  const body = saved.json();
  assert.deepEqual(body.settings, { url: "https://panel.example.test", enabled: true, hasAccessCode: true, hasApiKey: true, apiKeyHint: "1234", unreadable: false, updatedAt: body.settings.updatedAt });
  assert.equal(body.live.total.all, 2);
  assert.equal(body.live.app.all, 1);
  assert.equal(store.samples.length, 1);
  assert.deepEqual(store.peaks, [[2, 1, 1]], "total, app and VOD (movies + series) of the sample");
  const everything = JSON.stringify([body, (await send("GET", "/admin-api/iptv-panel")).json(), store.audits]);
  for (const secret of [credentials.apiKey, credentials.accessCode]) assert.ok(!everything.includes(secret), `${secret} leaked`);
  assert.deepEqual(store.audits.map((audit) => audit.operation), ["catalog_iptv_panel_save"]);
  assert.deepEqual(JSON.parse(store.audits[0].details), { urlChanged: true, enabled: true, accessCodeChanged: true, apiKeyChanged: true });
});

test("saving again without secrets keeps them, and enabling without them is refused", async (t) => {
  const { send, store } = fixture(t, goodPanel);
  const refused = await send("PUT", "/admin-api/iptv-panel/settings", { url: "panel.example.test", enabled: true });
  assert.equal(refused.statusCode, 400);
  assert.equal(store.row, null);
  await send("PUT", "/admin-api/iptv-panel/settings", { ...credentials, enabled: false });
  const keptKey = store.row.api_key_enc;
  const again = await send("PUT", "/admin-api/iptv-panel/settings", { url: "panel.example.test", enabled: true });
  assert.equal(again.statusCode, 200);
  assert.equal(store.row.api_key_enc, keptKey);
  assert.equal(again.json().settings.enabled, true);
  assert.equal((await send("PUT", "/admin-api/iptv-panel/settings", { ...credentials, accessCode: "../etc", enabled: false })).statusCode, 400);
  assert.equal((await send("PUT", "/admin-api/iptv-panel/settings", { url: "ftp://x", enabled: false })).statusCode, 400);
});

test("a failing panel shows up as a readable error and as nothing stored", async (t) => {
  const { send, store } = fixture(t, async () => json({}, 403));
  const saved = await send("PUT", "/admin-api/iptv-panel/settings", { ...credentials, enabled: true });
  assert.equal(saved.statusCode, 200);
  assert.match(saved.json().error, /lehnt den Zugang ab/);
  assert.equal(saved.json().live, null);
  assert.equal(store.samples.length, 0);
});

test("the test button uses typed values first and reports failure without details", async (t) => {
  const seen = [];
  const { send } = fixture(t, async (address) => { seen.push(new URL(address).searchParams.get("api_key")); return seen.length === 1 ? json({ status: "STATUS_SUCCESS", data: {} }) : json({}, 403); });
  const ok = await send("POST", "/admin-api/iptv-panel/test", credentials);
  assert.deepEqual(ok.json(), { ok: true });
  const bad = await send("POST", "/admin-api/iptv-panel/test", credentials);
  assert.equal(bad.statusCode, 200);
  assert.equal(bad.json().ok, false);
  assert.equal((await send("POST", "/admin-api/iptv-panel/test", {})).statusCode, 400);
  assert.deepEqual(seen, [credentials.apiKey, credentials.apiKey]);
});

test("removing the access keeps the measurements and records, and is audited", async (t) => {
  const { send, store } = fixture(t, goodPanel);
  await send("PUT", "/admin-api/iptv-panel/settings", { ...credentials, enabled: true });
  const cleared = await send("POST", "/admin-api/iptv-panel/clear", {});
  assert.equal(cleared.statusCode, 200);
  assert.equal(store.row, null);
  assert.equal(cleared.json().settings.hasApiKey, false);
  assert.equal(cleared.json().live, null);
  assert.equal(store.samples.length, 1);
  assert.ok(!store.sql.some((text) => /^delete from iptv_panel_(samples|peaks)\s*$/.test(text)));
  assert.deepEqual(store.audits.map((audit) => audit.operation), ["catalog_iptv_panel_save", "catalog_iptv_panel_clear"]);
});
