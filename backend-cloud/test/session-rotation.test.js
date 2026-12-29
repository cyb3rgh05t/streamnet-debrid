import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import pg from "pg";
import { rotateSession } from "../src/session-rotation.js";

const databaseUrl = process.env.TEST_DATABASE_URL;
const skip = !databaseUrl && "TEST_DATABASE_URL is not set";

async function fixture(t) {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const accountId = (await pool.query(
    "insert into accounts (email, email_normalized) values ($1, $1) returning id",
    [`rotation-${tag}@example.test`],
  )).rows[0].id;
  t.after(async () => {
    await pool.query("delete from accounts where id = $1", [accountId]);
    await pool.end();
  });
  const add = async (name, { expiresDays = 30 } = {}) => {
    const hash = `${name}-${tag}`;
    const id = (await pool.query(
      `insert into account_sessions (account_id, refresh_token_hash, client_type, device_type, expires_at)
       values ($1, $2, 'tv_pairing', 'tv', now() + make_interval(days => $3)) returning id`,
      [accountId, hash, expiresDays],
    )).rows[0].id;
    return { hash, id };
  };
  const refresh = async (hash, nextName, options = {}) => {
    const client = await pool.connect();
    try {
      await client.query("begin");
      const result = await rotateSession(client, {
        tokenHash: hash,
        ...options,
        insertSession: (id, current) => client.query(
          `insert into account_sessions (id, account_id, refresh_token_hash, client_type, device_type, expires_at)
           values ($1, $2, $3, $4, $5, now() + interval '30 days')`,
          [id, current.accountId, `${nextName}-${tag}`, current.clientType, current.deviceType],
        ),
      });
      await client.query(result.rejected ? "rollback" : "commit");
      return result;
    } finally {
      client.release();
    }
  };
  const row = async (id) => (await pool.query("select revoked_at, replaced_by, client_type from account_sessions where id = $1", [id])).rows[0];
  const valid = async () => (await pool.query(
    "select id from account_sessions where account_id = $1 and revoked_at is null and expires_at > now()", [accountId],
  )).rows.map((entry) => entry.id);
  return { pool, add, refresh, row, valid, accountId };
}

test("a refresh revokes the login, links it to the next one and keeps the client type", { skip }, async (t) => {
  const { add, refresh, row, valid } = await fixture(t);
  const a = await add("a");
  const result = await refresh(a.hash, "b");
  assert.equal(result.reused, false);
  assert.equal(result.clientType, "tv_pairing");
  const old = await row(a.id);
  assert.ok(old.revoked_at);
  assert.equal(old.replaced_by, result.sessionId);
  assert.deepEqual(await valid(), [result.sessionId]);
});

test("a token whose answer was lost works again for a short time and hands out the next login", { skip }, async (t) => {
  const { add, refresh, valid } = await fixture(t);
  const a = await add("a");
  const first = await refresh(a.hash, "b");
  const again = await refresh(a.hash, "c");
  assert.equal(again.reused, true);
  assert.notEqual(again.sessionId, first.sessionId);
  assert.deepEqual(await valid(), [again.sessionId]);
  const third = await refresh("b-" + a.hash.split("-")[1], "d");
  assert.equal(third.reused, true);
  assert.deepEqual(await valid(), [third.sessionId]);
});

test("after the grace period a replaced token is refused", { skip }, async (t) => {
  const { add, refresh, pool } = await fixture(t);
  const a = await add("a");
  await refresh(a.hash, "b");
  await pool.query("update account_sessions set revoked_at = now() - interval '5 minutes' where id = $1", [a.id]);
  assert.deepEqual(await refresh(a.hash, "c"), { rejected: "rotated" });
  assert.deepEqual(await refresh(a.hash, "c", { graceSeconds: 600 }).then((result) => result.rejected), undefined);
});

test("logins revoked by an admin or a password reset never come back, not even through an older token", { skip }, async (t) => {
  const { add, refresh, pool, valid } = await fixture(t);
  const a = await add("a");
  const b = await refresh(a.hash, "b");
  await pool.query("update account_sessions set revoked_at = now() where id = $1", [b.sessionId]);
  assert.deepEqual(await refresh(a.hash, "c"), { rejected: "revoked" });
  const direct = await add("x");
  await pool.query("update account_sessions set revoked_at = now() where id = $1", [direct.id]);
  assert.deepEqual(await refresh(direct.hash, "y"), { rejected: "revoked" });
  assert.deepEqual(await valid(), []);
});

test("unknown and expired tokens are refused", { skip }, async (t) => {
  const { add, refresh } = await fixture(t);
  assert.deepEqual(await refresh("nobody", "z"), { rejected: "unknown" });
  const old = await add("old", { expiresDays: -1 });
  assert.deepEqual(await refresh(old.hash, "z"), { rejected: "expired" });
});
