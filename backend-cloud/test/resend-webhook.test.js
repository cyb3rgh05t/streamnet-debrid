import assert from "node:assert/strict";
import crypto from "node:crypto";
import test from "node:test";
import Fastify from "fastify";
import { decryptSecret } from "../src/secret-box.js";
import {
  parseEvent, registerResendWebhookAdminRoutes, registerResendWebhookReceiver, subscribedEvents, verifySignature,
} from "../src/resend-webhook.js";

const jwtKey = new TextEncoder().encode("a-test-secret-with-enough-length-0123456789");
const secret = `whsec_${Buffer.from("signing-key-for-the-test").toString("base64")}`;
const sign = (id, timestamp, body, key = secret) =>
  `v1,${crypto.createHmac("sha256", Buffer.from(key.replace(/^whsec_/, ""), "base64")).update(`${id}.${timestamp}.${body}`).digest("base64")}`;

test("a signature is accepted only for the exact body, secret and a fresh timestamp", () => {
  const now = () => 1_800_000_000_000;
  const timestamp = "1800000000";
  const body = '{"type":"email.sent"}';
  const good = { secret, id: "msg_1", timestamp, signature: sign("msg_1", timestamp, body), body, now };
  assert.equal(verifySignature(good), true);
  assert.equal(verifySignature({ ...good, signature: `v1,AAAA ${good.signature}` }), true, "one of several signatures is enough");
  assert.equal(verifySignature({ ...good, body: `${body} ` }), false);
  assert.equal(verifySignature({ ...good, id: "msg_2" }), false);
  assert.equal(verifySignature({ ...good, secret: `whsec_${Buffer.from("other").toString("base64")}` }), false);
  assert.equal(verifySignature({ ...good, timestamp: "1799999000", signature: sign("msg_1", "1799999000", body) }), false, "older than five minutes");
  assert.equal(verifySignature({ ...good, signature: good.signature.replace("v1,", "v2,") }), false);
  assert.equal(verifySignature({ ...good, secret: null }), false);
});

test("an event is reduced to what the panel shows", () => {
  const bounce = parseEvent(JSON.stringify({
    type: "email.bounced",
    created_at: "2026-12-09T10:00:00.000Z",
    data: { email_id: "e1", to: ["Ada <Ada@Example.org>"], subject: "Hi", bounce: { type: "Permanent", subType: "General", message: "mailbox does not exist" } },
  }));
  assert.equal(bounce.type, "email.bounced");
  assert.equal(bounce.recipient, "ada@example.org");
  assert.equal(bounce.detail, "Permanent/General: mailbox does not exist");
  assert.equal(bounce.occurredAt.toISOString(), "2026-12-09T10:00:00.000Z");
  assert.equal(parseEvent("not json"), null);
  assert.equal(parseEvent(JSON.stringify({ type: "<script>" })), null);
  assert.equal(parseEvent(JSON.stringify({ data: {} })), null);
  assert.equal(parseEvent(JSON.stringify({ type: "email.sent", data: { to: "x@y.de" } })).recipient, "x@y.de");
});

function fakePool(state) {
  return {
    async query(sql, params = []) {
      state.sql.push(sql);
      if (/insert into resend_webhook/.test(sql)) {
        state.row = { webhook_id: params[0], signing_secret_enc: params[1], endpoint: params[2], events: params[3], created_at: new Date() };
        return { rows: [] };
      }
      if (/delete from resend_webhook/.test(sql)) {
        state.row = null;
        return { rows: [] };
      }
      if (/from resend_webhook/.test(sql)) return { rows: state.row ? [state.row] : [] };
      if (/insert into mail_events/.test(sql)) {
        if (!state.events.some((event) => event[0] === params[0])) state.events.push(params);
        return { rows: [] };
      }
      if (/max\(received_at\)/.test(sql)) return { rows: [{ at: null }] };
      if (/group by event_type/.test(sql)) return { rows: [{ event_type: "email.delivered", count: 3 }] };
      if (/from mail_events/.test(sql)) return { rows: [{ event_type: "email.bounced", recipient: "a@b.de", subject: "S", detail: "d", occurred_at: new Date() }] };
      return { rows: [] };
    },
  };
}

test("the receiver stores signed events once and refuses everything else", async () => {
  const { encryptSecret } = await import("../src/secret-box.js");
  const state = { row: { webhook_id: "w1", signing_secret_enc: encryptSecret(secret, jwtKey), endpoint: "x", events: [] }, events: [], sql: [] };
  const app = Fastify();
  registerResendWebhookReceiver(app, { pool: fakePool(state), jwtKey });
  const body = JSON.stringify({ type: "email.delivered", created_at: new Date().toISOString(), data: { email_id: "e1", to: ["a@b.de"] } });
  const send = (headers, payload = body) =>
    app.inject({ method: "POST", url: "/webhooks/resend", headers: { "content-type": "application/json", ...headers }, payload });
  const timestamp = String(Math.floor(Date.now() / 1000));
  const signed = { "svix-id": "msg_9", "svix-timestamp": timestamp, "svix-signature": sign("msg_9", timestamp, body) };

  assert.equal((await send(signed)).statusCode, 200);
  assert.equal((await send(signed)).statusCode, 200, "a retry is answered the same way");
  assert.equal(state.events.length, 1, "and stored once");
  assert.equal(state.events[0][1], "email.delivered");
  assert.equal((await send({ ...signed, "svix-signature": "v1,AAAA" })).statusCode, 401);
  assert.equal((await send({})).statusCode, 401);
  assert.equal((await send(signed, `${body} `)).statusCode, 401, "the signature covers the exact bytes");
  assert.equal(state.events.length, 1);

  const none = { row: null, events: [], sql: [] };
  const lonely = Fastify();
  registerResendWebhookReceiver(lonely, { pool: fakePool(none), jwtKey });
  const unsigned = await lonely.inject({ method: "POST", url: "/webhooks/resend", headers: { "content-type": "application/json", ...signed }, payload: body });
  assert.equal(unsigned.statusCode, 401, "without a webhook there is no secret to check against");
});

test("the panel creates the webhook at Resend, keeps the secret encrypted and removes it again", async () => {
  const state = { row: null, events: [], sql: [] };
  const calls = [];
  let deleteStatus = 200;
  const fetchImpl = async (url, options) => {
    calls.push({ url: String(url), method: options.method, body: options.body ? JSON.parse(options.body) : null, auth: options.headers.Authorization });
    if (options.method === "POST") return Response.json({ object: "webhook", id: "wh_1", signing_secret: "whsec_c2VjcmV0" });
    if (options.method === "DELETE") return Response.json({ deleted: true }, { status: deleteStatus });
    return Response.json({ status: "enabled", endpoint: "https://cloud.test/webhooks/resend" });
  };
  const runtime = { get: async () => ({ resendApiKey: { value: "re_key12345" } }) };
  const build = (baseUrl) => {
    const app = Fastify();
    registerResendWebhookAdminRoutes(app, { pool: fakePool(state), jwtKey, runtime, baseUrl, fetchImpl, authenticateAdmin: async () => ({ id: "admin-1" }) });
    return app;
  };
  const app = build("https://cloud.test");

  const created = await app.inject({ method: "POST", url: "/admin-api/mail/webhook/create" });
  assert.equal(created.statusCode, 200, created.body);
  assert.deepEqual(calls[0], {
    url: "https://api.resend.com/webhooks", method: "POST", auth: "Bearer re_key12345",
    body: { endpoint: "https://cloud.test/webhooks/resend", events: subscribedEvents },
  });
  assert.equal(created.json().configured, true);
  assert.equal(created.json().counts["email.delivered"], 3);
  assert.equal(created.json().problems[0].recipient, "a@b.de");
  assert.ok(!created.body.includes("whsec_") && !created.body.includes("c2VjcmV0"), "the secret never leaves the server");
  assert.equal(decryptSecret(state.row.signing_secret_enc, jwtKey), "whsec_c2VjcmV0");
  assert.notEqual(state.row.signing_secret_enc, "whsec_c2VjcmV0");

  assert.equal((await app.inject({ method: "POST", url: "/admin-api/mail/webhook/create" })).statusCode, 409);
  const check = await app.inject({ method: "POST", url: "/admin-api/mail/webhook/check" });
  assert.equal(check.json().ok, true);

  deleteStatus = 404;
  const removed = await app.inject({ method: "DELETE", url: "/admin-api/mail/webhook" });
  assert.equal(removed.statusCode, 200, "already gone at Resend counts as removed");
  assert.equal(removed.json().configured, false);
  assert.equal(calls.at(-1).url, "https://api.resend.com/webhooks/wh_1");
  assert.equal(state.row, null);

  const insecure = await build("http://cloud.test").inject({ method: "POST", url: "/admin-api/mail/webhook/create" });
  assert.equal(insecure.statusCode, 400);
  assert.match(insecure.json().error, /https/);
  assert.equal(state.row, null);
});

test("a refused key or an unreachable Resend leaves nothing behind", async () => {
  const state = { row: null, events: [], sql: [] };
  const runtime = { get: async () => ({ resendApiKey: { value: "re_key12345" } }) };
  const app = Fastify();
  registerResendWebhookAdminRoutes(app, {
    pool: fakePool(state), jwtKey, runtime, baseUrl: "https://cloud.test", authenticateAdmin: async () => ({ id: "a" }),
    fetchImpl: async () => Response.json({ name: "restricted_api_key", message: "no" }, { status: 401 }),
  });
  const refused = await app.inject({ method: "POST", url: "/admin-api/mail/webhook/create" });
  assert.equal(refused.statusCode, 502);
  assert.match(refused.json().error, /volle Rechte/);
  assert.equal(state.row, null);

  const down = Fastify();
  registerResendWebhookAdminRoutes(down, {
    pool: fakePool(state), jwtKey, runtime, baseUrl: "https://cloud.test", authenticateAdmin: async () => ({ id: "a" }),
    fetchImpl: async () => { throw new Error("offline"); },
  });
  const unreachable = await down.inject({ method: "POST", url: "/admin-api/mail/webhook/create" });
  assert.equal(unreachable.statusCode, 502);
  assert.match(unreachable.json().error, /nicht erreichbar/);
});

test("received events stay until an admin clears them", async () => {
  const state = { row: null, events: [{}], sql: [] };
  const pool = {
    async query(sql, params) {
      state.sql.push(sql);
      if (/delete from mail_events/.test(sql)) return { rowCount: 4, rows: [] };
      return fakePool(state).query(sql, params);
    },
  };
  const app = Fastify();
  registerResendWebhookAdminRoutes(app, { pool, jwtKey, runtime: { get: async () => ({ resendApiKey: { value: "re_key12345" } }) }, baseUrl: "https://cloud.test", authenticateAdmin: async () => ({ id: "a" }) });
  await app.inject({ url: "/admin-api/mail/webhook" });
  assert.ok(!state.sql.some((sql) => /delete from mail_events/.test(sql)), "reading deletes nothing");
  assert.equal((await app.inject({ method: "DELETE", url: "/admin-api/mail/webhook/events" })).statusCode, 200);
  assert.ok(state.sql.some((sql) => /delete from mail_events/.test(sql)));
});

test("the sent-mails list passes filter, search and paging as parameters and survives a missing table", async () => {
  const calls = [];
  const pool = { async query(sql, params) { calls.push({ sql, params }); return /count\(\*\)::int as total/.test(sql) ? { rows: [{ total: 7, ok: 4, problem: 2, pending: 1 }] } : { rows: [] }; } };
  const app = Fastify();
  registerResendWebhookAdminRoutes(app, { pool, jwtKey, runtime: { get: async () => ({ resendApiKey: { value: "k" } }) }, baseUrl: "https://c.test", authenticateAdmin: async () => ({ id: "a" }) });
  const body = (await app.inject({ url: "/admin-api/mail/sent?filter=problem&q=%25%27%20Or&limit=999&offset=-4" })).json();
  assert.equal(body.total, 2, "the total follows the chosen filter");
  assert.equal(body.limit, 100, "page size is capped");
  assert.equal(body.offset, 0);
  assert.ok(calls.every(({ sql }) => !sql.includes("Or")), "the search text never reaches the SQL text");
  assert.deepEqual(calls[0].params, ["%' or", "problem", 100, 0]);
  assert.equal((await app.inject({ url: "/admin-api/mail/sent?filter=evil" })).json().total, 7, "an unknown filter is ignored");

  const old = Fastify();
  registerResendWebhookAdminRoutes(old, { pool: { query: async () => { throw Object.assign(new Error("x"), { code: "42P01" }); } }, jwtKey, runtime: { get: async () => ({ resendApiKey: { value: "k" } }) }, baseUrl: "https://c.test", authenticateAdmin: async () => ({ id: "a" }) });
  assert.equal((await old.inject({ url: "/admin-api/mail/sent" })).json().missing, true);
});