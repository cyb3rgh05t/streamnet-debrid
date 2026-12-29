const assert = require("node:assert/strict");
const test = require("node:test");
const { pathToFileURL } = require("node:url");
const path = require("node:path");

const session = (refreshToken, expiresAt) => ({ accessToken: `access-${refreshToken}`, refreshToken, userId: "u1", email: "a@example.test", expiresAt });

async function setup(t, { stored, refreshStatus }) {
  const store = new Map([["streamnet.web.session", JSON.stringify(stored)]]);
  globalThis.window = { localStorage: { getItem: (key) => store.get(key) ?? null, setItem: (key, value) => store.set(key, value), removeItem: (key) => store.delete(key) } };
  const calls = [];
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    calls.push(JSON.parse(init.body).refresh_token);
    return new Response(JSON.stringify({ error: "Invalid refresh token" }), { status: refreshStatus });
  };
  t.after(() => { delete globalThis.window; globalThis.fetch = realFetch; });
  const { AuthClient } = await import(pathToFileURL(path.resolve(__dirname, "../lib/auth.ts")).href);
  return { auth: new AuthClient(), store, calls };
}

test("a tab that lost the refresh race takes over the login another tab stored instead of signing everyone out", async (t) => {
  const { auth, store } = await setup(t, { stored: session("old", 0), refreshStatus: 401 });
  // The other tab renewed the shared login after this tab loaded it.
  store.set("streamnet.web.session", JSON.stringify(session("new", Date.now() + 900_000)));
  await auth.refresh();
  assert.equal(auth.session.refreshToken, "new");
  assert.ok(store.has("streamnet.web.session"));
});

test("a tab asks the server only when nobody else renewed, and signs out when the server refuses", async (t) => {
  const { auth, store, calls } = await setup(t, { stored: session("old", 0), refreshStatus: 401 });
  await assert.rejects(auth.refresh(), (error) => error.status === 401);
  assert.deepEqual(calls, ["old"]);
  assert.equal(auth.session, null);
  assert.ok(!store.has("streamnet.web.session"));
});

test("a refused refresh that another tab answered in the meantime keeps the new login", async (t) => {
  const { auth, store, calls } = await setup(t, { stored: session("old", 0), refreshStatus: 401 });
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (url, init) => {
    store.set("streamnet.web.session", JSON.stringify(session("new", Date.now() + 900_000)));
    return realFetch(url, init);
  };
  await auth.refresh();
  assert.deepEqual(calls, ["old"]);
  assert.equal(auth.session.refreshToken, "new");
  assert.ok(store.has("streamnet.web.session"));
});
