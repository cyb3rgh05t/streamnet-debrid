import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { registerSettingsRoutes } from "../src/admin-settings-routes.js";
import { describeEnvironment } from "../src/server-settings.js";

test("secrets are only reported as set, everything else shows its value or the default", () => {
  const env = {
    JWT_SECRET: "super-geheim",
    DATABASE_URL: "postgres://user:passwort@db/x",
    TMDB_API_KEY: "tmdb-geheim",
    RESEND_API_KEY: "  ",
    PORT: "8080",
  };
  const list = describeEnvironment(env);
  const byKey = Object.fromEntries(list.map((entry) => [entry.key, entry]));
  for (const key of ["JWT_SECRET", "DATABASE_URL", "TMDB_API_KEY", "RESEND_API_KEY"]) {
    assert.equal(byKey[key].secret, true, key);
    assert.equal(byKey[key].value, null, key);
  }
  assert.equal(byKey.JWT_SECRET.isSet, true);
  assert.equal(byKey.RESEND_API_KEY.isSet, false);
  assert.equal(byKey.PORT.value, "8080");
  assert.equal(byKey.LOG_LEVEL.isSet, false);
  assert.equal(byKey.LOG_LEVEL.fallback, "info");
  assert.ok(!JSON.stringify(list).match(/super-geheim|passwort|tmdb-geheim/));
  assert.equal(byKey.MAINTENANCE_ENABLED.where, "ui");
  assert.equal(byKey.MAINTENANCE_ENABLED.view, "maintenance");
  assert.ok(list.every((entry) => ["ui", "possible", "env"].includes(entry.where)));
});

test("the settings overview needs an admin", async (t) => {
  const app = Fastify();
  registerSettingsRoutes(app, {
    env: { JWT_SECRET: "x" },
    authenticateAdmin: async (request) => {
      if (request.headers.authorization !== "Bearer admin") throw Object.assign(new Error("no"), { statusCode: 401 });
      return { id: "a" };
    },
  });
  t.after(() => app.close());
  assert.equal((await app.inject({ url: "/admin-api/settings/overview" })).statusCode, 401);
  const response = await app.inject({ url: "/admin-api/settings/overview", headers: { authorization: "Bearer admin" } });
  assert.equal(response.statusCode, 200);
  assert.equal(response.headers["cache-control"], "no-store");
  assert.ok(response.json().environment.some((entry) => entry.key === "JWT_SECRET" && entry.isSet && entry.value === null));
});
