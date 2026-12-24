import assert from "node:assert/strict";
import test from "node:test";
import {
  dropRedundantLegacyCatalogs,
  changedTopLevelKeys,
  keepProfilesMissingFromPush,
  mergePushPayloadByFieldTimestamps,
  payloadMetrics,
  payloadsEquivalent,
  payloadUpdatedAtMillis,
} from "../src/snapshots.js";

test("a push that only restamps updatedAt is equivalent to the stored snapshot", () => {
  const current = {
    updatedAt: 1000,
    profiles: [{ id: "p1", name: "A" }],
    settings: { subtitles: "de", autoplay: true },
    fieldUpdatedAt: { "g:settings": 500 },
  };
  const incoming = {
    fieldUpdatedAt: { "g:settings": 500 },
    settings: { autoplay: true, subtitles: "de" },
    profiles: [{ name: "A", id: "p1" }],
    updatedAt: 99_000,
  };
  const merged = mergePushPayloadByFieldTimestamps(incoming, current);
  assert.equal(payloadsEquivalent(merged, current), true);
});

test("a changed field or a missing section is not equivalent", () => {
  const current = { updatedAt: 1, settings: { autoplay: true }, fieldUpdatedAt: { "g:settings": 5 } };
  const changed = mergePushPayloadByFieldTimestamps(
    { updatedAt: 2, settings: { autoplay: false }, fieldUpdatedAt: { "g:settings": 9 } },
    current,
  );
  assert.equal(payloadsEquivalent(changed, current), false);
  assert.equal(payloadsEquivalent({ updatedAt: 2, settings: current.settings }, current), false);
  assert.equal(payloadsEquivalent(null, current), false);
});

test("the legacy catalogs list is dropped only when every profile has its own catalogs entry", () => {
  const complete = { profiles: [{ id: "a" }, { id: "b" }], catalogs: [{ id: "x" }], catalogsByProfile: { a: [], b: [{ id: "x" }] } };
  assert.equal(dropRedundantLegacyCatalogs(complete), true);
  assert.equal(Object.hasOwn(complete, "catalogs"), false);
  assert.deepEqual(complete.catalogsByProfile.b, [{ id: "x" }]);

  for (const kept of [
    { profiles: [{ id: "a" }, { id: "b" }], catalogs: [{ id: "x" }], catalogsByProfile: { a: [] } },
    { profiles: [{ id: "a" }], catalogs: [{ id: "x" }] },
    { profiles: [], catalogs: [{ id: "x" }], catalogsByProfile: {} },
    { profiles: [{ id: "a" }], catalogsByProfile: { a: [] } },
  ]) {
    const before = JSON.stringify(kept);
    assert.equal(dropRedundantLegacyCatalogs(kept), false);
    assert.equal(JSON.stringify(kept), before);
  }
});

test("ranks a populated multi-profile snapshot above a partial payload", () => {
  const metrics = payloadMetrics({
    profiles: [{ id: "one" }, { id: "two" }],
    profileSettingsById: { one: {}, two: {} },
  });
  assert.equal(metrics.restoreRank, 80);
  assert.equal(metrics.profileCount, 2);
  assert.equal(metrics.scopedCoverage, 2);
});

test("normalizes valid payload timestamps for PostgreSQL", () => {
  assert.equal(
    payloadUpdatedAtMillis({ updatedAt: 1787557021000 }),
    1787557021000,
  );
  assert.equal(payloadUpdatedAtMillis({ updatedAt: 0 }), null);
  assert.equal(payloadUpdatedAtMillis({ updatedAt: "invalid" }), null);
});

test("server-side push merge keeps newer admin profile fields", () => {
  const current = {
    updatedAt: 2000,
    profiles: [{ id: "kids" }],
    profileSettingsById: { kids: { liveTvLayoutMode: "classic" } },
    iptvByProfile: { kids: { sortOrder: "name" } },
    fieldUpdatedAt: {
      "p:kids:liveTvLayoutMode": 2000,
      "i:kids:sortOrder": 2000,
    },
  };
  const incoming = {
    updatedAt: 2100,
    profiles: [{ id: "kids" }],
    profileSettingsById: { kids: { liveTvLayoutMode: "streamnet" } },
    iptvByProfile: { kids: { sortOrder: "provider" } },
    fieldUpdatedAt: {
      "p:kids:liveTvLayoutMode": 1000,
      "i:kids:sortOrder": 1000,
    },
  };

  const merged = mergePushPayloadByFieldTimestamps(incoming, current);

  assert.equal(merged.profileSettingsById.kids.liveTvLayoutMode, "classic");
  assert.equal(merged.iptvByProfile.kids.sortOrder, "name");
  assert.equal(merged.fieldUpdatedAt["p:kids:liveTvLayoutMode"], 2000);
  assert.equal(merged.fieldUpdatedAt["i:kids:sortOrder"], 2000);
});

test("server-side push merge keeps newer admin addon state", () => {
  const current = {
    addons: [{ id: "opensubtitles", isEnabled: true }],
    addonsByProfile: {
      kids: [{ id: "opensubtitles", isEnabled: true }],
    },
    addonsUpdatedAt: 2000,
  };
  const incoming = {
    addons: [{ id: "opensubtitles", isEnabled: false }],
    addonsByProfile: {
      kids: [{ id: "opensubtitles", isEnabled: false }],
    },
    addonsUpdatedAt: 1000,
  };

  const merged = mergePushPayloadByFieldTimestamps(incoming, current);

  assert.equal(merged.addons[0].isEnabled, true);
  assert.equal(merged.addonsByProfile.kids[0].isEnabled, true);
  assert.equal(merged.addonsUpdatedAt, 2000);
});

test("server-side push merge keeps newer incoming profile fields", () => {
  const current = {
    profileSettingsById: { kids: { liveTvLayoutMode: "classic" } },
    fieldUpdatedAt: { "p:kids:liveTvLayoutMode": 1000 },
  };
  const incoming = {
    profileSettingsById: { kids: { liveTvLayoutMode: "streamnet" } },
    fieldUpdatedAt: { "p:kids:liveTvLayoutMode": 2000 },
  };

  const merged = mergePushPayloadByFieldTimestamps(incoming, current);

  assert.equal(merged.profileSettingsById.kids.liveTvLayoutMode, "streamnet");
  assert.equal(merged.fieldUpdatedAt["p:kids:liveTvLayoutMode"], 2000);
});

test("server-side push merge preserves Android Continue Watching omitted by web", () => {
  const current = {
    localContinueWatchingByProfile: {
      ivory: [
        {
          id: 123,
          mediaType: "MOVIE",
          progress: 24,
          updatedAtMs: 3000,
        },
      ],
    },
  };
  const incoming = {
    profileSettingsById: { ivory: { accentColor: "Orange" } },
  };

  const merged = mergePushPayloadByFieldTimestamps(incoming, current);

  assert.equal(merged.localContinueWatchingByProfile.ivory[0].id, 123);
  assert.equal(merged.localContinueWatchingByProfile.ivory[0].progress, 24);
});

test("server-side push merge keeps the newest Continue Watching item and tombstones", () => {
  const current = {
    localContinueWatchingByProfile: {
      ivory: [{ id: 123, mediaType: "MOVIE", progress: 20, updatedAtMs: 3000 }],
    },
    dismissedContinueWatchingByProfile: {
      ivory: "movie:456,3000",
    },
  };
  const incoming = {
    localContinueWatchingByProfile: {
      ivory: [{ id: 123, mediaType: "MOVIE", progress: 40, updatedAtMs: 4000 }],
    },
    dismissedContinueWatchingByProfile: {
      ivory: "movie:789,4000",
    },
  };

  const merged = mergePushPayloadByFieldTimestamps(incoming, current);

  assert.equal(merged.localContinueWatchingByProfile.ivory[0].progress, 40);
  assert.match(
    merged.dismissedContinueWatchingByProfile.ivory,
    /movie:456,3000/,
  );
  assert.match(
    merged.dismissedContinueWatchingByProfile.ivory,
    /movie:789,4000/,
  );
});

const twoProfiles = () => ({
  updatedAt: 200,
  profiles: [{ id: "p1", name: "A" }, { id: "p2", name: "B" }],
  iptvByProfile: { p1: { hiddenGroups: ["a"] }, p2: { hiddenGroups: ["x"], groupOrder: ["g1"] } },
  catalogsByProfile: { p1: [{ id: "c1" }], p2: [{ id: "c2" }] },
  hiddenCustomByProfile: { p2: ["z"] },
  fieldUpdatedAt: { "i:p2:hiddenGroups": 150, "i:p1:hiddenGroups": 100 },
});
const staleCopy = () => ({
  updatedAt: 120,
  profiles: [{ id: "p1", name: "A" }],
  iptvByProfile: { p1: { hiddenGroups: ["a"] } },
  catalogsByProfile: { p1: [{ id: "c1" }] },
  fieldUpdatedAt: { "i:p1:hiddenGroups": 100 },
});

test("a push without a revision check cannot drop a profile it does not know, nor that profile's data", () => {
  const merged = mergePushPayloadByFieldTimestamps(staleCopy(), twoProfiles(), { keepMissingProfiles: true });
  assert.deepEqual(merged.profiles.map((profile) => profile.id), ["p1", "p2"]);
  assert.deepEqual(merged.iptvByProfile.p2, { hiddenGroups: ["x"], groupOrder: ["g1"] });
  assert.deepEqual(merged.catalogsByProfile.p2, [{ id: "c2" }]);
  assert.deepEqual(merged.hiddenCustomByProfile.p2, ["z"]);
});

test("a deliberate deletion, marked in either snapshot, still goes through", () => {
  const marked = { ...staleCopy(), profileDeletedAtById: { p2: 130 } };
  assert.deepEqual(mergePushPayloadByFieldTimestamps(marked, twoProfiles(), { keepMissingProfiles: true }).profiles.map((p) => p.id), ["p1"]);
  const storedMarked = { ...twoProfiles(), profileDeletedAtById: { p2: 130 } };
  assert.deepEqual(mergePushPayloadByFieldTimestamps(staleCopy(), storedMarked, { keepMissingProfiles: true }).profiles.map((p) => p.id), ["p1"]);
});

test("a push that checked the revision is authoritative and may remove a profile", () => {
  const merged = mergePushPayloadByFieldTimestamps(staleCopy(), twoProfiles());
  assert.deepEqual(merged.profiles.map((profile) => profile.id), ["p1"]);
  assert.equal(keepProfilesMissingFromPush(staleCopy(), null), false);
});

test("server-side push merge drops Continue Watching entries that were finished or dismissed after their last update", () => {
  const current = {
    localContinueWatchingByProfile: {
      ivory: [
        { id: 1, mediaType: "MOVIE", progress: 86, updatedAtMs: 1000 },
        { id: 2, mediaType: "MOVIE", progress: 30, updatedAtMs: 1000 },
        { id: 3, mediaType: "TV", season: 4, episode: 1, progress: 83, updatedAtMs: 1000 },
        { id: 3, mediaType: "TV", season: 4, episode: 2, progress: 3, updatedAtMs: 3000 },
        { id: 4, mediaType: "TV", season: 1, episode: 1, progress: 50, updatedAtMs: 1000 },
      ],
    },
  };
  // The app that finished the film no longer sends it, and writes the dismissal.
  const incoming = {
    localContinueWatchingByProfile: { ivory: [] },
    dismissedContinueWatchingByProfile: {
      ivory: "movie:1,2000|movie:2,500|tv:3:4:1,2000|tv:4,2000",
    },
  };

  const merged = mergePushPayloadByFieldTimestamps(incoming, current);
  const kept = merged.localContinueWatchingByProfile.ivory.map((item) => `${item.mediaType}:${item.id}:${item.season ?? ""}:${item.episode ?? ""}`);

  assert.deepEqual(kept, ["TV:3:4:2", "MOVIE:2::"]);
  assert.match(merged.dismissedContinueWatchingByProfile.ivory, /movie:1,2000/, "the dismissal itself is kept");
});

test("a title watched again after it was dismissed comes back", () => {
  const merged = mergePushPayloadByFieldTimestamps(
    {
      localContinueWatchingByProfile: { ivory: [{ id: 1, mediaType: "MOVIE", progress: 10, updatedAtMs: 5000 }] },
      dismissedContinueWatchingByProfile: { ivory: "movie:1,2000" },
    },
    { localContinueWatchingByProfile: { ivory: [{ id: 1, mediaType: "MOVIE", progress: 86, updatedAtMs: 1000 }] } },
  );
  assert.deepEqual(merged.localContinueWatchingByProfile.ivory.map((item) => item.progress), [10]);
});

test("finished titles do not use up the 50 slots and push valid older entries out", () => {
  // 60 finished titles (newer, all dismissed) and 20 valid older ones: all 20 must stay.
  const finished = Array.from({ length: 60 }, (_, index) => ({ id: 1000 + index, mediaType: "MOVIE", progress: 90, updatedAtMs: 5000 + index }));
  const valid = Array.from({ length: 20 }, (_, index) => ({ id: 2000 + index, mediaType: "MOVIE", progress: 30, updatedAtMs: 1000 + index }));
  const dismissed = finished.map((item) => `movie:${item.id},${item.updatedAtMs + 1}`).join("|");
  const merged = mergePushPayloadByFieldTimestamps(
    { localContinueWatchingByProfile: { ivory: valid }, dismissedContinueWatchingByProfile: { ivory: dismissed } },
    { localContinueWatchingByProfile: { ivory: finished } },
  );
  assert.deepEqual(merged.localContinueWatchingByProfile.ivory.map((item) => item.id).sort(), valid.map((item) => item.id).sort());
});

test("manual IPTV VOD links of all devices are kept; a newer link for the same playlist replaces the older one", () => {
  const link = (itemId, savedAtMs, extra = {}) => ({ sourceId: "xtream", isSeries: false, itemId, name: `Entry ${itemId}`, savedAtMs, ...extra });
  const current = {
    iptvManualVodLinksByProfile: {
      main: { "movie|tmdb:1": [link(10, 100)], "movie|tmdb:2": [link(20, 100)] },
      kids: { "movie|tmdb:9": [link(90, 100)] },
    },
  };
  const incoming = {
    iptvManualVodLinksByProfile: {
      main: {
        // Replaces the older link of the same playlist, next to a link of another playlist.
        "movie|tmdb:1": [link(11, 200), link(12, 150, { sourceId: "other" })],
        // Not valid: no item id.
        "movie|tmdb:3": [{ sourceId: "xtream", isSeries: false, itemId: 0, savedAtMs: 1 }],
      },
    },
  };
  const merged = mergePushPayloadByFieldTimestamps(incoming, current).iptvManualVodLinksByProfile;
  assert.deepEqual(merged.main["movie|tmdb:1"].map((entry) => entry.itemId), [11, 12]);
  // What a device did not send stays, also for a profile it does not know.
  assert.equal(merged.main["movie|tmdb:2"][0].itemId, 20);
  assert.equal(merged.kids["movie|tmdb:9"][0].itemId, 90);
  assert.equal(merged.main["movie|tmdb:3"], undefined);
  // An older link does not replace a newer one, and a movie and a series link of one playlist coexist.
  const older = mergePushPayloadByFieldTimestamps(
    { iptvManualVodLinksByProfile: { main: { "movie|tmdb:1": [link(5, 50)], "tv|tmdb:1": [link(7, 60, { isSeries: true })] } } },
    merged ? { iptvManualVodLinksByProfile: merged } : null,
  ).iptvManualVodLinksByProfile.main;
  assert.equal(older["movie|tmdb:1"][0].itemId, 11);
  assert.equal(older["tv|tmdb:1"][0].itemId, 7);
});

test("manual IPTV VOD links stay out of the push when neither side has any", () => {
  const merged = mergePushPayloadByFieldTimestamps({ updatedAt: 2, a: 1 }, { updatedAt: 1, a: 1 });
  assert.equal("iptvManualVodLinksByProfile" in merged, false);
});

test("changedTopLevelKeys also names the changed fields inside per-profile sections, never their values", () => {
  const before = { updatedAt: 1, iptvByProfile: { a: { tvSession: { x: 1 }, sortOrder: "p" }, b: { tvSession: { x: 1 } } } };
  const after = { updatedAt: 2, iptvByProfile: { a: { tvSession: { x: 2 }, sortOrder: "p" }, b: { tvSession: { x: 2 } } } };
  assert.deepEqual(changedTopLevelKeys(before, after), ["iptvByProfile", "iptvByProfile.tvSession"]);
  // Key order inside a field does not count as a change.
  assert.deepEqual(changedTopLevelKeys({ iptvByProfile: { a: { s: { x: 1, y: 2 } } } }, { iptvByProfile: { a: { s: { y: 2, x: 1 } } } }), []);
  assert.deepEqual(changedTopLevelKeys({ iptvByProfile: { a: {} } }, { iptvByProfile: { a: {}, b: { s: 1 } } }), ["iptvByProfile", "iptvByProfile.*"]);
});

test("changedTopLevelKeys names the sections that differ and ignores the update time", () => {
  assert.deepEqual(
    changedTopLevelKeys({ updatedAt: 1, a: 1, b: { x: 1 }, c: [1] }, { updatedAt: 2, a: 1, b: { x: 2 }, c: [1], d: 0 }),
    ["b", "d"],
  );
  assert.deepEqual(changedTopLevelKeys({ updatedAt: 1, a: 1 }, { updatedAt: 9, a: 1 }), []);
  assert.deepEqual(changedTopLevelKeys(null, { a: 1 }), []);
  assert.equal(changedTopLevelKeys({}, Object.fromEntries(Array.from({ length: 20 }, (_, i) => [`k${i}`, i]))).length, 16);
});