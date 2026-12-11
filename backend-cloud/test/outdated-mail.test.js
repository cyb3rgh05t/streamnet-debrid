import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { registerOutdatedMailRoutes } from "../src/admin-outdated-mail-routes.js";
import { defaultSubject, defaultText, outdatedRecipients, sendMessages, summarize, validateMailInput } from "../src/outdated-mail.js";

const devices = [
  { account_id: "a", email: "a@example.com", app_version: "2.6.029" },
  { account_id: "a", email: "a@example.com", app_version: "2.6.030" },
  { account_id: "b", email: "b@example.com", app_version: "2.6.030-debug" },
  { account_id: "c", email: "c@example.com", app_version: "2.6.031" },
  { account_id: "d", email: "not-an-address", app_version: "2.6.029" },
  { account_id: "e", email: "e@example.com", app_version: "garbage" },
];

function fakePool(rows = devices) {
  const store = { audits: [] };
  return {
    store,
    async query(sql, params = []) {
      const text = sql.trim();
      if (text.startsWith("select presence.account_id")) return { rows };
      if (text.startsWith("insert into admin_audit_logs")) { store.audits.push({ operation: params[2], details: JSON.parse(params[4]) }); return { rows: [] }; }
      return { rows: [] };
    },
  };
}

const settings = (value = { resendApiKey: { value: "re_key_1234567890" }, emailFrom: { value: "StreamNet <noreply@example.com>" } }) => ({ async get() { return value; } });
const goodText = "Hallo,\n\nbitte Downloader öffnen und den Code 12345 eingeben.";

test("recipients are the accounts with a device below the version and a real address", async () => {
  const recipients = await outdatedRecipients(fakePool(), "2.6.031");
  assert.deepEqual(recipients.map((entry) => [entry.accountId, entry.devices, entry.versions]), [
    ["a", 2, ["2.6.029", "2.6.030"]],
    ["b", 1, ["2.6.030"]],
  ]);
  assert.deepEqual(summarize(recipients), { accounts: 2, devices: 3, versions: { "2.6.029": 1, "2.6.030": 2 } });
  assert.deepEqual(await outdatedRecipients(fakePool(), "2.6.029"), []);
  assert.deepEqual(await outdatedRecipients(fakePool(), "nope"), []);
});

test("the mail is validated: version, subject, text, and no leftover placeholder", () => {
  assert.equal(validateMailInput({ version: "2.6.031", subject: " Hallo\nWelt ", text: goodText }).subject, "Hallo Welt");
  for (const bad of [
    { version: "2.6", subject: "x", text: "y" }, { version: "2.6.031", subject: "", text: "y" }, { version: "2.6.031", subject: "x", text: "" },
    { version: "2.6.031", subject: "x".repeat(151), text: "y" }, { version: "2.6.031", subject: "x", text: "y".repeat(2001) },
    { version: "2.6.031", subject: "x", text: defaultText }, { version: "2.6.031", subject: "x", text: "a\u0000b" },
  ]) assert.ok(validateMailInput(bad).error, JSON.stringify(bad).slice(0, 50));
  assert.equal(validateMailInput({ version: "2.6.031" }, { requireText: false }).error, undefined);
});

test("messages go out in batches, one address each, and failures are counted without the provider's answer", async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, body: JSON.parse(init.body), auth: init.headers.Authorization });
    return new Response("secret provider text", { status: calls.length === 2 ? 500 : 200 });
  };
  const messages = Array.from({ length: 120 }, (_, index) => ({ to: `u${index}@example.com`, subject: "S", text: "T" }));
  const result = await sendMessages({ fetchImpl, apiKey: "re_key_1234567890", from: "F <f@example.com>", messages });
  assert.deepEqual(result, { sent: 70, failed: 50 });
  assert.deepEqual(calls.map((call) => call.body.length), [50, 50, 20]);
  assert.ok(calls.every((call) => call.url === "https://api.resend.com/emails/batch" && call.auth === "Bearer re_key_1234567890"));
  assert.ok(calls[0].body.every((mail) => mail.to.length === 1 && mail.from === "F <f@example.com>"));
});

test("routes: preview, test mail, and send with a confirmed count, cooldown and audit without addresses", async () => {
  const pool = fakePool();
  const sent = [];
  const fetchImpl = async (_url, init) => { sent.push(...JSON.parse(init.body)); return new Response("{}", { status: 200 }); };
  let clock = 1_000_000;
  const app = Fastify();
  registerOutdatedMailRoutes(app, { pool, runtime: settings(), fetchImpl, now: () => clock, authenticateAdmin: async () => ({ id: "admin-1" }) });
  const body = { version: "2.6.031", subject: "Update", text: goodText };

  assert.deepEqual((await app.inject({ url: "/admin-api/mail/outdated/preview?version=2.6.031" })).json(), {
    accounts: 2, devices: 3, versions: { "2.6.029": 1, "2.6.030": 2 },
    recipients: [{ email: "a@example.com", devices: 2, versions: ["2.6.029", "2.6.030"] }, { email: "b@example.com", devices: 1, versions: ["2.6.030"] }],
  });
  assert.equal((await app.inject({ url: "/admin-api/mail/outdated/preview?version=x" })).statusCode, 400);

  assert.equal((await app.inject({ method: "POST", url: "/admin-api/mail/outdated/test", payload: { ...body, to: "me@example.com" } })).statusCode, 200);
  assert.equal(sent[0].subject, "[Test] Update");
  assert.deepEqual(sent[0].to, ["me@example.com"]);
  assert.equal((await app.inject({ method: "POST", url: "/admin-api/mail/outdated/test", payload: { ...body, to: "no" } })).statusCode, 400);

  sent.length = 0;
  assert.equal((await app.inject({ method: "POST", url: "/admin-api/mail/outdated/send", payload: { ...body, expectedAccounts: 5 } })).statusCode, 409);
  assert.equal(sent.length, 0);
  const ok = await app.inject({ method: "POST", url: "/admin-api/mail/outdated/send", payload: { ...body, expectedAccounts: 2 } });
  assert.deepEqual(ok.json(), { total: 2, sent: 2, failed: 0 });
  assert.deepEqual(sent.map((mail) => mail.to[0]), ["a@example.com", "b@example.com"]);
  assert.ok(sent[0].text.includes(goodText) && !sent[0].text.includes("unter 2.6.031"));
  assert.equal((await app.inject({ method: "POST", url: "/admin-api/mail/outdated/send", payload: { ...body, expectedAccounts: 2 } })).statusCode, 429);
  clock += 61_000;
  assert.equal((await app.inject({ method: "POST", url: "/admin-api/mail/outdated/send", payload: { ...body, expectedAccounts: 2 } })).statusCode, 200);

  const audit = pool.store.audits.find((entry) => entry.operation === "catalog_outdated_mail_send");
  assert.deepEqual(audit.details, { version: "2.6.031", recipients: 2, sent: 2, failed: 0 });
  assert.ok(!JSON.stringify(pool.store.audits).includes("example.com"));
  await app.close();
});

test("without a mail key and sender nothing is sent", async () => {
  const app = Fastify();
  registerOutdatedMailRoutes(app, { pool: fakePool(), runtime: settings({ resendApiKey: { value: "" }, emailFrom: { value: "x@example.com" } }), fetchImpl: async () => { throw new Error("must not be called"); }, authenticateAdmin: async () => ({ id: "a" }) });
  const reply = await app.inject({ method: "POST", url: "/admin-api/mail/outdated/send", payload: { version: "2.6.031", subject: "S", text: goodText, expectedAccounts: 2 } });
  assert.equal(reply.statusCode, 400);
  assert.match(reply.json().error, /nicht eingerichtet/);
  await app.close();
});

test("the draft is stored while typing, comes back on the next visit and is dropped by the reset", async () => {
  let stored = null;
  const pool = {
    async query(sql, params = []) {
      if (sql.includes("insert into catalog_config")) { stored = JSON.parse(params[1]); return { rows: [] }; }
      if (sql.includes("select payload from catalog_config")) return { rows: stored ? [{ payload: stored }] : [] };
      if (sql.includes("delete from catalog_config")) { stored = null; return { rows: [] }; }
      return { rows: [] };
    },
  };
  const app = Fastify();
  registerOutdatedMailRoutes(app, { pool, runtime: settings(), fetchImpl: async () => { throw new Error("nothing is sent"); }, authenticateAdmin: async () => ({ id: "a" }) });
  const first = (await app.inject({ url: "/admin-api/mail/outdated/defaults" })).json();
  assert.equal(first.saved, false);
  assert.equal(first.text, defaultText);

  // The code placeholder is fine in a draft: only a send refuses it.
  const put = await app.inject({ method: "PUT", url: "/admin-api/mail/outdated/draft", payload: { version: "2.6.040", subject: "  Mein   Betreff ", text: "Hallo\r\n[CODE HIER EINTRAGEN]" } });
  assert.equal(put.statusCode, 200);
  const again = (await app.inject({ url: "/admin-api/mail/outdated/defaults" })).json();
  assert.deepEqual({ saved: again.saved, version: again.version, subject: again.subject, text: again.text }, { saved: true, version: "2.6.040", subject: "Mein Betreff", text: "Hallo\n[CODE HIER EINTRAGEN]" });

  await app.inject({ method: "PUT", url: "/admin-api/mail/outdated/draft", payload: { version: "kaputt", subject: "", text: "" } });
  const odd = (await app.inject({ url: "/admin-api/mail/outdated/defaults" })).json();
  assert.equal(odd.version, null, "an invalid version is not kept");
  assert.equal(odd.subject, defaultSubject, "an empty field falls back to the built-in text");

  const reset = (await app.inject({ method: "DELETE", url: "/admin-api/mail/outdated/draft" })).json();
  assert.equal(reset.saved, false);
  assert.equal((await app.inject({ url: "/admin-api/mail/outdated/defaults" })).json().saved, false);
});