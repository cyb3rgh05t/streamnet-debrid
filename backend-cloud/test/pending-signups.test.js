import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import Fastify from "fastify";
import pg from "pg";
import {
  confirmPendingSignup,
  confirmationPage,
  findPendingSignup,
  registerConfirmationRoute,
  renewPendingSignup,
  savePendingSignup,
} from "../src/pending-signups.js";
import { hashToken } from "../src/passwords.js";
import { automaticSteps } from "../src/maintenance.js";

const missingTable = () => Object.assign(new Error('relation "pending_signups" does not exist'), { code: "42P01" });

test("without the table (migration not run) nothing is reported as pending and a link is never valid", async () => {
  const pool = { query: async () => { throw missingTable(); } };
  assert.equal(await savePendingSignup(pool, { email: "a@x.de", emailNormalized: "a@x.de", passwordHash: "h", tokenHash: "t" }), false);
  assert.equal(await findPendingSignup(pool, "a@x.de"), null);
  assert.equal(await confirmPendingSignup(pool, "t"), "invalid");
});

test("any other database error is not swallowed", async () => {
  const pool = { query: async () => { throw Object.assign(new Error("boom"), { code: "XX000" }); } };
  await assert.rejects(savePendingSignup(pool, { email: "a@x.de", emailNormalized: "a@x.de", passwordHash: "h", tokenHash: "t" }), /boom/);
  await assert.rejects(confirmPendingSignup(pool, "t"), /boom/);
});

test("the confirmation link shows a page per outcome, echoes nothing and is never cached", async () => {
  const results = { good: "confirmed", old: "expired", bad: "invalid" };
  const app = Fastify();
  registerConfirmationRoute(app, { pool: { query: async (_sql, [hash]) => ({ rows: [{ pending: hash === hashToken("good") ? 1 : 0, created: 1 }], rowCount: hash === hashToken("old") ? 1 : 0 }) }, hashToken });
  for (const [token, outcome] of Object.entries(results)) {
    const reply = await app.inject({ url: `/verify-email?token=${token}` });
    assert.equal(reply.statusCode, outcome === "confirmed" ? 200 : 400, token);
    assert.equal(reply.headers["cache-control"], "no-store");
    assert.match(reply.headers["content-type"], /text\/html/);
    assert.ok(!reply.body.includes("token"), "nothing of the request comes back");
  }
  assert.match((await app.inject({ url: "/verify-email?token=good" })).body, /E-Mail bestätigt/);
  assert.equal((await app.inject({ url: "/verify-email" })).statusCode, 400);
  assert.equal((await app.inject({ url: `/verify-email?token=${"x".repeat(300)}` })).statusCode, 400);
  await app.close();
});

test("the pages are bilingual and each outcome has its own text", () => {
  for (const outcome of ["confirmed", "expired", "invalid", "unknown"]) {
    const page = confirmationPage(outcome);
    assert.match(page.html, /<h2[^>]*>/);
    assert.ok(page.html.includes("Email confirmed") || page.html.includes("Link expired") || page.html.includes("Link not valid"), outcome);
  }
  assert.equal(confirmationPage("confirmed").status, 200);
  assert.equal(confirmationPage("unknown").status, 400);
});

test("the page has a language switch, German is shown first and each language has its own buttons", () => {
  const html = confirmationPage("confirmed").html;
  assert.match(html, /data-set-lang="de"/);
  assert.match(html, /data-set-lang="en"/);
  // German block visible, English block hidden until the switch (or a stored "en") turns it on.
  assert.match(html, /<div data-lang="de" lang="de">/);
  assert.match(html, /<div data-lang="en" lang="en" hidden>/);
  assert.match(html, />Web-Player öffnen</);
  assert.match(html, />Open web player</);
  assert.match(html, /localStorage\.getItem\("streamnet:lang"\)==="en"/);
});

test("the cloud logo is on every page, the web player and app links only after a confirmation", () => {
  for (const outcome of ["confirmed", "expired", "invalid"]) {
    assert.match(confirmationPage(outcome).html, /<img src="\/assets\/streamnet-cloud-logo\.svg"/, outcome);
  }
  const confirmed = confirmationPage("confirmed").html;
  assert.match(confirmed, /href="https:\/\/web\.streamnet\.live\/"/);
  assert.match(confirmed, /href="https:\/\/github\.com\/cyb3rgh05t\/streamnet-debrid\/releases\/latest"/);
  for (const outcome of ["expired", "invalid"]) {
    assert.ok(!confirmationPage(outcome).html.includes("<a href"), `${outcome}: nothing to open yet`);
  }
});

test("the cleanup of the one-time codes also removes sign-ups nobody confirmed", () => {
  const step = automaticSteps.find((entry) => entry.key === "pairing");
  assert.match(step.description, /Registrierungen/);
});

// The real check: a PostgreSQL with the migrations applied. Run with TEST_DATABASE_URL=postgres://... npm test
const databaseUrl = process.env.TEST_DATABASE_URL;
test("against a real database: a link creates the account once, replaces earlier attempts and expires", { skip: !databaseUrl && "TEST_DATABASE_URL is not set" }, async (t) => {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const email = `pending-${tag}@example.com`;
  t.after(async () => {
    await pool.query("delete from accounts where email_normalized = $1", [email]);
    await pool.query("delete from pending_signups where email_normalized = $1", [email]);
    await pool.end();
  });
  const save = (password, token, hours) => savePendingSignup(pool, { email, emailNormalized: email, passwordHash: `scrypt:${password}`, tokenHash: hashToken(token), hours });
  const accounts = async () => (await pool.query("select password_hash from accounts where email_normalized = $1", [email])).rows;

  assert.equal(await save("first", "t1"), true);
  assert.equal((await accounts()).length, 0, "a sign-up alone creates no account");
  assert.equal((await findPendingSignup(pool, email)).password_hash, "scrypt:first");

  // signing up again replaces the earlier attempt: the old link no longer works, only the new one
  assert.equal(await save("second", "t2"), true);
  assert.equal(await confirmPendingSignup(pool, hashToken("t1")), "invalid");
  assert.equal((await accounts()).length, 0);
  assert.equal(await confirmPendingSignup(pool, hashToken("t2")), "confirmed");
  assert.deepEqual(await accounts(), [{ password_hash: "scrypt:second" }]);
  assert.equal(await findPendingSignup(pool, email), null, "the pending row is gone");
  assert.equal(await confirmPendingSignup(pool, hashToken("t2")), "invalid", "a link works once");

  // an existing account is never overwritten by a late link
  assert.equal(await save("third", "t3"), true);
  assert.equal(await confirmPendingSignup(pool, hashToken("t3")), "confirmed");
  assert.deepEqual(await accounts(), [{ password_hash: "scrypt:second" }]);

  // an expired link is reported as expired, not as confirmed, and creates nothing
  await pool.query("delete from accounts where email_normalized = $1", [email]);
  assert.equal(await save("old", "t4", -1), true);
  assert.equal(await confirmPendingSignup(pool, hashToken("t4")), "expired");
  assert.equal((await accounts()).length, 0);
});

test("against a real database: a new link is only issued once a minute and replaces the old one", { skip: !databaseUrl && "TEST_DATABASE_URL is not set" }, async (t) => {
  const pool = new pg.Pool({ connectionString: databaseUrl });
  const tag = crypto.randomUUID().slice(0, 8);
  const email = `renew-${tag}@example.com`;
  t.after(async () => {
    await pool.query("delete from pending_signups where email_normalized = $1", [email]);
    await pool.end();
  });
  await savePendingSignup(pool, { email, emailNormalized: email, passwordHash: "scrypt:x", tokenHash: hashToken("a") });
  const { id } = await findPendingSignup(pool, email);
  assert.equal(await renewPendingSignup(pool, id, hashToken("b")), false, "just sent a moment ago");
  await pool.query("update pending_signups set last_sent_at = now() - interval '2 minutes' where id = $1", [id]);
  assert.equal(await renewPendingSignup(pool, id, hashToken("b")), true);
  assert.equal(await confirmPendingSignup(pool, hashToken("a")), "invalid", "the earlier link is replaced");
  assert.equal(await confirmPendingSignup(pool, hashToken("b")), "confirmed");
  await pool.query("delete from accounts where email_normalized = $1", [email]);
});
