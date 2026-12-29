import assert from "node:assert/strict";
import test from "node:test";
import { createRuntimeSettings, logLevels, parseOrigins, publicView, saveServerSettings } from "../src/runtime-settings.js";

const jwtKey = new TextEncoder().encode("test-secret-test-secret-test-secret");

// A fake server_settings table that knows all columns, or only the old three (before migration 024).
function fakePool({ oldSchema = false } = {}) {
  const store = { row: null, sql: [] };
  return {
    store,
    async query(sql, params = []) {
      const text = sql.trim();
      store.sql.push(text);
      if (text.startsWith("select tmdb_api_key_enc")) {
        if (oldSchema && text.includes("cors_allowed_origins")) throw Object.assign(new Error("no column"), { code: "42703" });
        return { rows: store.row ? [store.row] : [] };
      }
      if (text.startsWith("insert into server_settings")) {
        const columns = /\(id, (.*), updated_at\)/.exec(text)[1].split(", ");
        store.row = { ...store.row };
        columns.forEach((column, index) => { store.row[column] = params[index]; });
        return { rows: [] };
      }
      return { rows: [] };
    },
  };
}

const fallback = () => ({
  corsAllowedOrigins: { value: "https://web.example.com,http://localhost:3000", source: "env" },
  accessTokenTtlSeconds: { value: 900, source: "default" },
  refreshTokenTtlDays: { value: 30, source: "default" },
  passwordResetTtlMinutes: { value: 30, source: "default" },
  refreshReuseGraceSeconds: { value: 120, source: "default" },
  logLevel: { value: "info", source: "env" },
});

test("origins are checked: scheme, host and port only, no path, no wildcard, no duplicates", () => {
  assert.deepEqual(parseOrigins("https://web.example.com, http://localhost:3000\nhttps://web.example.com").origins, ["https://web.example.com", "http://localhost:3000"]);
  assert.deepEqual(parseOrigins("").origins, []);
  for (const bad of ["*", "web.example.com", "https://web.example.com/", "https://web.example.com/app", "ftp://x.example.com", "https://", "null", "javascript:alert(1)", "https://a.example.com;https://b.example.com"]) {
    assert.ok(parseOrigins(bad).error, bad);
  }
  assert.ok(parseOrigins(Array.from({ length: 21 }, (_, i) => `https://h${i}.example.com`).join(",")).error);
  assert.ok(parseOrigins("https://x.example.com ".repeat(200)).error);
});

test("numbers must be whole and inside their range, the log level must be a known one", async () => {
  const pool = fakePool();
  for (const input of [
    { accessTokenTtlSeconds: "5" }, { accessTokenTtlSeconds: "100000" }, { accessTokenTtlSeconds: "abc" }, { accessTokenTtlSeconds: "1.5" },
    { refreshTokenTtlDays: "0" }, { refreshTokenTtlDays: "366" }, { refreshReuseGraceSeconds: "601" }, { refreshReuseGraceSeconds: "-1" }, { passwordResetTtlMinutes: "4" }, { logLevel: "verbose" }, { corsAllowedOrigins: "*" },
  ]) {
    assert.ok((await saveServerSettings(pool, jwtKey, input)).error, JSON.stringify(input));
  }
  assert.equal(pool.store.sql.length, 0, "nothing reached the database");
  const saved = await saveServerSettings(pool, jwtKey, { accessTokenTtlSeconds: " 1800 ", refreshTokenTtlDays: "90", passwordResetTtlMinutes: 15, logLevel: "DEBUG", corsAllowedOrigins: "https://a.example.com\nhttps://b.example.com" });
  assert.deepEqual(saved.changes, { accessTokenTtlSeconds: 1800, refreshTokenTtlDays: 90, passwordResetTtlMinutes: 15, logLevel: "debug", corsAllowedOrigins: "https://a.example.com,https://b.example.com" });
  assert.deepEqual(
    [pool.store.row.access_token_ttl_seconds, pool.store.row.refresh_token_ttl_days, pool.store.row.password_reset_ttl_minutes, pool.store.row.log_level, pool.store.row.cors_allowed_origins],
    [1800, 90, 15, "debug", "https://a.example.com,https://b.example.com"],
  );
});

test("a value of the panel wins, clearing it brings the .env or the default back, and untouched values stay", async () => {
  const pool = fakePool();
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: fallback() });
  let settings = await runtime.get();
  assert.deepEqual([settings.accessTokenTtlSeconds.value, settings.accessTokenTtlSeconds.source, settings.logLevel.source], [900, "default", "env"]);
  assert.deepEqual([...(await runtime.corsOrigins())], ["https://web.example.com", "http://localhost:3000"]);

  await saveServerSettings(pool, jwtKey, { accessTokenTtlSeconds: "1800", corsAllowedOrigins: "https://other.example.com" });
  runtime.invalidate();
  settings = await runtime.get();
  assert.deepEqual([settings.accessTokenTtlSeconds.value, settings.accessTokenTtlSeconds.source], [1800, "panel"]);
  assert.deepEqual([...(await runtime.corsOrigins())], ["https://other.example.com"]);

  await saveServerSettings(pool, jwtKey, { logLevel: "warn" });
  runtime.invalidate();
  settings = await runtime.get();
  assert.equal(settings.accessTokenTtlSeconds.value, 1800, "an earlier value is kept when another one is saved");
  assert.deepEqual([settings.logLevel.value, settings.logLevel.source], ["warn", "panel"]);

  const cleared = await saveServerSettings(pool, jwtKey, { clear: ["accessTokenTtlSeconds", "corsAllowedOrigins"] });
  assert.deepEqual(cleared.changes, { accessTokenTtlSeconds: "cleared", corsAllowedOrigins: "cleared" });
  runtime.invalidate();
  settings = await runtime.get();
  assert.deepEqual([settings.accessTokenTtlSeconds.value, settings.accessTokenTtlSeconds.source], [900, "default"]);
  assert.deepEqual([...(await runtime.corsOrigins())], ["https://web.example.com", "http://localhost:3000"]);
});

test("onChange runs when the settings are read afresh, so the log level follows the panel", async () => {
  const pool = fakePool();
  const seen = [];
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: fallback(), onChange: (settings) => seen.push(settings.logLevel.value) });
  await runtime.get();
  await runtime.get();
  assert.deepEqual(seen, ["info"], "cached reads do not call it again");
  await saveServerSettings(pool, jwtKey, { logLevel: "debug" });
  runtime.invalidate();
  await runtime.get();
  assert.deepEqual(seen, ["info", "debug"]);
  const failing = createRuntimeSettings({ pool, jwtKey, fallback: fallback(), onChange: () => { throw new Error("boom"); } });
  assert.equal((await failing.get()).logLevel.value, "debug", "a failing callback does not break reading");
});

test("before migration 024 the keys and the sender saved earlier keep working", async () => {
  const pool = fakePool({ oldSchema: true });
  pool.store.row = { tmdb_api_key_enc: null, resend_api_key_enc: null, email_from: "Panel <panel@example.com>" };
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: fallback() });
  const settings = await runtime.get();
  assert.deepEqual([settings.emailFrom.value, settings.emailFrom.source], ["Panel <panel@example.com>", "panel"]);
  assert.deepEqual([settings.accessTokenTtlSeconds.value, settings.accessTokenTtlSeconds.source], [900, "default"]);
});

test("the public view tells where each value comes from and the allowed ranges", async () => {
  const pool = fakePool();
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: fallback() });
  await saveServerSettings(pool, jwtKey, { refreshTokenTtlDays: "60" });
  runtime.invalidate();
  const view = await publicView(pool, jwtKey, runtime);
  assert.deepEqual(view.refreshTokenTtlDays, { source: "panel", value: 60 });
  assert.deepEqual(view.logLevel, { source: "env", value: "info" });
  assert.deepEqual(view.refreshReuseGraceSeconds, { source: "default", value: 120 });
  assert.deepEqual(view.limits.refreshReuseGraceSeconds, { min: 0, max: 600, unit: "Sekunden" });
  assert.deepEqual(view.limits.accessTokenTtlSeconds, { min: 60, max: 86_400, unit: "Sekunden" });
  assert.deepEqual(view.logLevels, logLevels);
});
test("the grace period can be set to 0 (off) and is read back as a panel value", async () => {
  const pool = fakePool();
  const runtime = createRuntimeSettings({ pool, jwtKey, fallback: fallback() });
  assert.deepEqual((await saveServerSettings(pool, jwtKey, { refreshReuseGraceSeconds: "0" })).changes, { refreshReuseGraceSeconds: 0 });
  runtime.invalidate();
  assert.deepEqual((await runtime.get()).refreshReuseGraceSeconds, { value: 0, source: "panel" });
});
