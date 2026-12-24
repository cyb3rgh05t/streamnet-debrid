const assert = require("node:assert/strict");
const test = require("node:test");
const { pathToFileURL } = require("node:url");
const path = require("node:path");

const moduleUrl = pathToFileURL(path.resolve(__dirname, "../lib/vodLinks.ts")).href;
const normalize = (value) => value.toLowerCase().normalize("NFD").replace(/\p{M}+/gu, "").replace(/[^a-z0-9]+/g, " ").trim();

const link = (sourceId, itemId, savedAtMs, extra = {}) => ({ sourceId, isSeries: false, itemId, name: `Entry ${itemId}`, savedAtMs, ...extra });

test("a link is stored under the TMDB id first, then the IMDb id, and never under a title alone", async () => {
  const { vodLinkTitleKey } = await import(moduleUrl);

  assert.equal(vodLinkTitleKey(false, 42, "tt123"), "movie|tmdb:42");
  assert.equal(vodLinkTitleKey(true, null, "TT123"), "tv|imdb:tt123");
  assert.equal(vodLinkTitleKey(false, 0, ""), null);
  assert.equal(vodLinkTitleKey(false, null, "notanid"), null);
});

test("links of two devices are united and the newer link per playlist wins", async () => {
  const { mergeVodLinks, mergeVodLinkTitles } = await import(moduleUrl);

  const merged = mergeVodLinks(
    [link("xtream", 1, 100), link("other", 2, 90)],
    [link("xtream", 3, 200), link("xtream", 4, 50, { isSeries: true }), { sourceId: "", itemId: 5 }, link("x", 0, 1), "junk"],
  );
  assert.deepEqual(merged.map((entry) => entry.itemId), [3, 2, 4]);
  // An older link never replaces a newer one, whichever side it comes from.
  assert.deepEqual(mergeVodLinks([link("xtream", 3, 200)], [link("xtream", 1, 100)]).map((entry) => entry.itemId), [3]);

  const titles = mergeVodLinkTitles({ "movie|tmdb:1": [link("xtream", 1, 1)] }, { "movie|tmdb:2": [link("xtream", 2, 1)], "movie|tmdb:3": [] });
  assert.deepEqual(Object.keys(titles).sort(), ["movie|tmdb:1", "movie|tmdb:2"]);
});

test("at most eight links are kept per title, the newest ones", async () => {
  const { mergeVodLinks } = await import(moduleUrl);

  const many = Array.from({ length: 12 }, (_, index) => link(`p${index}`, index + 1, index + 1));
  const merged = mergeVodLinks(many, []);
  assert.equal(merged.length, 8);
  assert.equal(merged[0].itemId, 12);
});

test("the links of one profile are read from the cloud snapshot and malformed ones are skipped", async () => {
  const { vodLinksFromPayload } = await import(moduleUrl);

  const root = {
    iptvManualVodLinksByProfile: {
      main: { "movie|tmdb:1": [link("xtream", 11, 5), { sourceId: "xtream", itemId: -1 }], "movie|tmdb:2": "oops", "movie|tmdb:3": [] },
      kids: { "movie|tmdb:9": [link("xtream", 90, 5)] },
    },
  };
  assert.deepEqual(Object.keys(vodLinksFromPayload(root, "main")), ["movie|tmdb:1"]);
  assert.equal(vodLinksFromPayload(root, "main")["movie|tmdb:1"][0].itemId, 11);
  assert.deepEqual(vodLinksFromPayload(root, "nobody"), {});
  assert.deepEqual(vodLinksFromPayload({}, "main"), {});
});

test("the playlist search finds entries the automatic match misses, best first", async () => {
  const { rankVodSearch } = await import(moduleUrl);

  const catalogue = [
    "FR - Le Fabuleux Destin d'Amélie Poulain (2001) 4K",
    "Amelie from Montmartre",
    "Amélie",
    "Some Other Film",
  ];
  const hits = rankVodSearch("amelie", catalogue, (name) => name, normalize);
  assert.equal(hits[0], "Amélie");
  assert.ok(hits.includes("FR - Le Fabuleux Destin d'Amélie Poulain (2001) 4K"));
  assert.ok(!hits.includes("Some Other Film"));
  // Every query word has to be in the name.
  assert.deepEqual(rankVodSearch("fabuleux destin", ["Le Fabuleux Destin d'Amélie", "Destin final", "Fabuleux"], (name) => name, normalize), ["Le Fabuleux Destin d'Amélie"]);
  assert.deepEqual(rankVodSearch(" ", ["A"], (name) => name, normalize), []);
  assert.equal(rankVodSearch("film", Array.from({ length: 200 }, (_, index) => `Film ${index}`), (name) => name, normalize).length, 80);
});

test("saving a link adds it to the cloud snapshot next to the links other devices saved", async (t) => {
  const store = new Map();
  globalThis.window = {
    localStorage: {
      getItem: (key) => (store.has(key) ? store.get(key) : null),
      setItem: (key, value) => void store.set(key, String(value)),
      removeItem: (key) => void store.delete(key),
    },
  };
  const { saveCloudVodLink, pullCloudVodLinks, invalidateRawPayloadCache } = await import(
    pathToFileURL(path.resolve(__dirname, "../lib/cloud.ts")).href
  );
  invalidateRawPayloadCache();
  let pushed = null;
  t.mock.method(globalThis, "fetch", async (url, init) => {
    if (String(url).includes("account-sync-push")) {
      pushed = JSON.parse(init.body).payload;
      return Response.json({ accepted: true, revision: 2 });
    }
    return Response.json({
      revision: 1,
      payload: {
        profiles: [{ id: "main" }],
        iptvManualVodLinksByProfile: {
          main: { "movie|tmdb:1": [link("xtream", 10, 100)], "movie|tmdb:2": [link("xtream", 20, 100)] },
          kids: { "movie|tmdb:9": [link("xtream", 90, 100)] },
        },
      },
    });
  });
  const auth = {
    session: { userId: "vod-links-user", accessToken: "test-token" },
    accessToken: async () => "test-token",
  };

  const before = await pullCloudVodLinks(auth, "main");
  assert.equal(before["movie|tmdb:1"][0].itemId, 10);

  invalidateRawPayloadCache();
  await saveCloudVodLink(auth, "main", "movie|tmdb:1", link("xtream", 11, 200));
  const links = pushed.iptvManualVodLinksByProfile;
  // The newer link replaces the older one of the same playlist; everything else of every profile stays.
  assert.deepEqual(links.main["movie|tmdb:1"].map((entry) => entry.itemId), [11]);
  assert.equal(links.main["movie|tmdb:2"][0].itemId, 20);
  assert.equal(links.kids["movie|tmdb:9"][0].itemId, 90);
  assert.deepEqual(pushed.profiles, [{ id: "main" }]);
  delete globalThis.window;
});

test("a link saved in the browser is merged with the cloud's links for the same title", async () => {
  const store = new Map();
  globalThis.window = {
    localStorage: {
      getItem: (key) => (store.has(key) ? store.get(key) : null),
      setItem: (key, value) => void store.set(key, String(value)),
      removeItem: (key) => void store.delete(key),
    },
  };
  const { rememberLocalVodLink, loadLocalVodLinks, storeLocalVodLinks } = await import(moduleUrl);

  rememberLocalVodLink("main", "movie|tmdb:1", link("xtream", 1, 100));
  assert.equal(loadLocalVodLinks("main")["movie|tmdb:1"][0].itemId, 1);
  // What the cloud holds (an app or another browser) joins the local copy; the newer link wins.
  storeLocalVodLinks("main", { "movie|tmdb:1": [link("xtream", 2, 200)], "movie|tmdb:2": [link("xtream", 3, 50)] });
  const local = loadLocalVodLinks("main");
  assert.equal(local["movie|tmdb:1"][0].itemId, 2);
  assert.equal(local["movie|tmdb:2"][0].itemId, 3);
  // Another profile has its own links.
  assert.deepEqual(loadLocalVodLinks("kids"), {});
  assert.deepEqual(loadLocalVodLinks(null), {});
  delete globalThis.window;
});
