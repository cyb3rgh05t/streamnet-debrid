const assert = require("node:assert/strict");
const test = require("node:test");
const { pathToFileURL } = require("node:url");
const path = require("node:path");

const lockUrl = pathToFileURL(path.resolve(__dirname, "../lib/cloudLock.ts")).href;
const eventsUrl = pathToFileURL(
  path.resolve(__dirname, "../lib/cloudSyncEvents.ts"),
).href;

test("the lock shows no cloud account, connecting, connected or failed", async () => {
  const { cloudLockState } = await import(lockUrl);
  assert.equal(cloudLockState(false, "connected"), "none");
  assert.equal(cloudLockState(false, "failed"), "none");
  assert.equal(cloudLockState(true, "connecting"), "connecting");
  assert.equal(cloudLockState(true, "connected"), "connected");
  assert.equal(cloudLockState(true, "failed"), "offline");
});

test("the live status turns failed only after three reconnects in a row and recovers on open", async () => {
  const { subscribeCloudSyncEvents } = await import(eventsUrl);
  const sources = [];
  class FakeEventSource {
    constructor(url) {
      this.url = url;
      sources.push(this);
    }
    close() {}
  }
  const timers = [];
  const realEventSource = globalThis.EventSource;
  const realSetTimeout = globalThis.setTimeout;
  globalThis.EventSource = FakeEventSource;
  globalThis.setTimeout = (fn) => {
    timers.push(fn);
    return timers.length;
  };
  try {
    const statuses = [];
    const stop = subscribeCloudSyncEvents(
      { session: { userId: "u" }, accessToken: async () => "tok" },
      () => {},
      (status) => statuses.push(status),
    );
    const flush = () => new Promise((resolve) => setImmediate(resolve));
    await flush();
    assert.equal(sources.length, 1);

    sources[0].onopen();
    sources[0].onerror();
    timers.shift()();
    await flush();
    sources[1].onerror();
    timers.shift()();
    await flush();
    sources[2].onerror();
    assert.deepEqual(statuses, ["connected", "connecting", "connecting", "failed"]);

    timers.shift()();
    await flush();
    sources[3].onopen();
    assert.equal(statuses.at(-1), "connected");
    stop();
  } finally {
    globalThis.EventSource = realEventSource;
    globalThis.setTimeout = realSetTimeout;
  }
});
