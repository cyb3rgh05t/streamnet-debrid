import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { markResetCompleted, recordReset, registerPasswordResetLogRoutes } from "../src/password-reset-log.js";

const missing = Object.assign(new Error("relation does not exist"), { code: "42P01" });

test("logging a reset never breaks the reset itself", async () => {
  const warnings = [];
  const log = { warn: (...args) => warnings.push(args) };
  await recordReset({ query: async () => { throw missing; } }, { email: "a@b.de", outcome: "sent", log });
  await markResetCompleted({ query: async () => { throw missing; } }, "t1", log);
  assert.deepEqual(warnings, [], "a table that is not migrated yet is silent");
  await recordReset({ query: async () => { throw new Error("down"); } }, { email: "a@b.de", outcome: "sent", log });
  await markResetCompleted({ query: async () => { throw new Error("down"); } }, "t1", log);
  assert.equal(warnings.length, 2, "other problems are logged, not thrown");
});

test("a request is stored with its outcome, and the link's use marks it completed", async () => {
  const calls = [];
  const pool = { query: async (sql, params) => { calls.push({ sql, params }); return { rows: [] }; } };
  await recordReset(pool, { accountId: "acc", email: "a@b.de", outcome: "sent", tokenId: "tok", expiresAt: "2026-12-09T10:00:00Z" });
  await recordReset(pool, { email: "typo@gmial.com", outcome: "unknown_account" });
  assert.deepEqual(calls[0].params, ["acc", "a@b.de", "sent", "tok", "2026-12-09T10:00:00Z"]);
  assert.deepEqual(calls[1].params, [null, "typo@gmial.com", "unknown_account", null, null]);
  await markResetCompleted(pool, "tok");
  assert.match(calls[2].sql, /update password_reset_log set completed_at = now\(\) where token_id = \$1 and completed_at is null/);
  assert.deepEqual(calls[2].params, ["tok"]);
});

test("the panel reads the log and clears it only on request, with an audit entry", async () => {
  const statements = [];
  const pool = {
    async query(sql, params) {
      statements.push({ sql, params });
      if (/delete from password_reset_log/.test(sql)) return { rowCount: 7, rows: [] };
      if (/count\(\*\)::int as total/.test(sql)) return { rows: [{ total: 3, last24h: 1, last7d: 2, completed: 1, open: 1, expired: 0, unknown: 1, mailFailed: 0 }] };
      if (/from password_reset_log order by/.test(sql)) return { rows: [{ id: "r1", email: "a@b.de", status: "open", requestedAt: new Date(), completedAt: null }] };
      return { rows: [] };
    },
  };
  const app = Fastify();
  registerPasswordResetLogRoutes(app, { pool, authenticateAdmin: async () => ({ id: "admin-1" }) });

  const listed = (await app.inject({ url: "/admin-api/mail/password-resets" })).json();
  assert.equal(listed.counts.total, 3);
  assert.equal(listed.rows[0].status, "open");
  assert.ok(!statements.some((statement) => /delete from/.test(statement.sql)), "reading deletes nothing");

  const cleared = await app.inject({ method: "DELETE", url: "/admin-api/mail/password-resets" });
  assert.equal(cleared.statusCode, 200);
  const audit = statements.find((statement) => /admin_audit_logs/.test(statement.sql));
  assert.equal(audit.params[2], "catalog_password_reset_log_clear");
  assert.deepEqual(JSON.parse(audit.params[4]), { removed: 7 });

  const old = Fastify();
  registerPasswordResetLogRoutes(old, { pool: { query: async () => { throw missing; } }, authenticateAdmin: async () => ({ id: "a" }) });
  assert.equal((await old.inject({ url: "/admin-api/mail/password-resets" })).json().missing, true);
  const refused = await old.inject({ method: "DELETE", url: "/admin-api/mail/password-resets" });
  assert.equal(refused.statusCode, 400);
  assert.match(refused.json().error, /027_password_reset_log/);
});
