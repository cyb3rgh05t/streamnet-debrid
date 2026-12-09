import assert from "node:assert/strict";
import test from "node:test";
import { deleteAccountData } from "../src/account-deletion.js";

test("deletes all account-linked and email-linked data", async () => {
  const queries = [];
  const client = {
    async query(text, values) {
      queries.push({ text, values });
      return text.includes("returning id")
        ? { rows: [{ id: "account-1" }] }
        : { rows: [] };
    },
  };

  await deleteAccountData(client, {
    id: "account-1",
    email_normalized: "owner@example.com",
  });

  assert.deepEqual(queries, [
    {
      text: "delete from tv_device_auth_sessions where account_id = $1",
      values: ["account-1"],
    },
    {
      text: "delete from app_usage_events where account_id = $1 or lower(email) = $2",
      values: ["account-1", "owner@example.com"],
    },
    {
      text: "select to_regclass('public.mail_events') is not null as events, to_regclass('public.password_reset_log') is not null as resets",
      values: undefined,
    },
    {
      text: "delete from accounts where id = $1 returning id",
      values: ["account-1"],
    },
  ]);
});

test("the mail history of the address goes with the account when its tables exist", async () => {
  const queries = [];
  const client = {
    async query(text, values) {
      queries.push({ text, values });
      if (text.includes("to_regclass")) return { rows: [{ events: true, resets: true }] };
      return text.includes("returning id") ? { rows: [{ id: "account-1" }] } : { rows: [] };
    },
  };

  await deleteAccountData(client, { id: "account-1", email_normalized: "owner@example.com" });

  assert.deepEqual(
    queries.filter((query) => /mail_events|password_reset_log/.test(query.text) && !query.text.includes("to_regclass")),
    [
      { text: "delete from mail_events where recipient = $1", values: ["owner@example.com"] },
      { text: "delete from password_reset_log where email_normalized = $1", values: ["owner@example.com"] },
    ],
  );
});

test("fails instead of reporting success when no account was deleted", async () => {
  const client = { query: async () => ({ rows: [] }) };

  await assert.rejects(
    deleteAccountData(client, {
      id: "missing-account",
      email_normalized: "missing@example.com",
    }),
    /did not remove the account/,
  );
});
