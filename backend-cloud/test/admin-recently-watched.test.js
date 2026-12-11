import assert from "node:assert/strict";
import test from "node:test";
import Fastify from "fastify";
import { SignJWT } from "jose";
import { registerAdminRoutes } from "../src/admin-routes.js";
import { parseChangeMap, recentlyWatched } from "../src/admin-watched.js";
import { createTmdbLookup } from "../src/tmdb-lookup.js";

const accountId = "c359e606-48d3-4f16-924c-243178cbcc01";

const payload = {
  localWatchedMoviesByProfile: { main: [11, 22, 33, 0], kids: [44] },
  localWatchedMovieChangesByProfile: { main: "11,1000|22,3000|bad|33,2000" },
  localWatchedEpisodesByProfile: {
    main: ["show_tmdb:5:1:1", "show_tmdb:5:1:2", "show_tmdb:6:2:9", "show_tmdb:0:1:1", "junk"],
  },
  localWatchedEpisodeChangesByProfile: { main: "show_tmdb:5:1:1,500|show_tmdb:5:1:2,900|show_tmdb:6:2:9,700" },
};

test("change maps parse the app's key,time|key,time format and skip broken entries", () => {
  const map = parseChangeMap("a,1|b:c,2|nonsense|d,x");
  assert.deepEqual([...map], [["a", 1], ["b:c", 2]]);
  assert.equal(parseChangeMap(undefined).size, 0);
});

test("recently watched is newest first, one entry per series, and drops invalid ids", () => {
  const { movies, series } = recentlyWatched(payload, { limit: 10 });
  assert.deepEqual(movies.map((m) => [m.profile_id, m.tmdb_id, m.changed_at]), [
    ["main", 22, 3000], ["main", 33, 2000], ["main", 11, 1000], ["kids", 44, null],
  ]);
  assert.deepEqual(series, [
    { profile_id: "main", tmdb_id: 5, season: 1, episode: 2, episodes: 2, changed_at: 900 },
    { profile_id: "main", tmdb_id: 6, season: 2, episode: 9, episodes: 1, changed_at: 700 },
  ]);
});

test("recently watched honors the profile filter and the limit; unstamped entries keep stored order", () => {
  const only = recentlyWatched(payload, { profileId: "kids" });
  assert.deepEqual(only.movies.map((m) => m.tmdb_id), [44]);
  assert.deepEqual(only.series, []);
  const limited = recentlyWatched({ localWatchedMoviesByProfile: { p: [1, 2, 3] } }, { limit: 2 });
  assert.deepEqual(limited.movies.map((m) => m.tmdb_id), [3, 2]);
});

test("tmdb lookup is off without a key, caches results and tolerates failures", async () => {
  assert.equal(createTmdbLookup({ apiKey: "" }), null);
  const calls = [];
  const fetchImpl = async (url, options) => {
    calls.push({ url: String(url), auth: options.headers.authorization });
    if (String(url).includes("/movie/2?")) return { ok: false, status: 404, json: async () => ({}) };
    return {
      ok: true,
      json: async () => (String(url).includes("/tv/")
        ? { name: "Serie", first_air_date: "2011-04-17", poster_path: "/s.jpg" }
        : { title: "Film", release_date: "2001-07-18", poster_path: "/f.jpg" }),
    };
  };
  const lookup = createTmdbLookup({ apiKey: "v3key", fetchImpl });
  const items = [{ type: "movie", id: 1 }, { type: "tv", id: 5 }, { type: "movie", id: 2 }, { type: "movie", id: 1 }];
  const first = await lookup.lookupMany(items);
  assert.deepEqual(first.get("movie:1"), { title: "Film", release_date: "2001-07-18", poster_path: "/f.jpg" });
  assert.equal(first.get("tv:5").title, "Serie");
  assert.equal(first.get("movie:2"), null);
  assert.equal(calls.length, 3);
  assert.match(calls[0].url, /api_key=v3key/);
  assert.equal(calls[0].auth, undefined);
  await lookup.lookupMany(items);
  assert.equal(calls.length, 3, "second call is served from the cache");
  const bearer = createTmdbLookup({ apiKey: "eyJtoken", fetchImpl: async (url, options) => {
    calls.push({ url: String(url), auth: options.headers.authorization });
    return { ok: true, json: async () => ({ title: "X" }) };
  } });
  await bearer.lookupMany([{ type: "movie", id: 9 }]);
  assert.equal(calls.at(-1).auth, "Bearer eyJtoken");
  assert.doesNotMatch(calls.at(-1).url, /api_key/);
});

test("tmdb lookup counts the films of a collection and remembers a failure", async () => {
  let requests = 0;
  const lookup = createTmdbLookup({
    apiKey: "v3key",
    fetchImpl: async (url) => {
      requests += 1;
      if (String(url).includes("/collection/404")) return { ok: false, status: 404, json: async () => ({}) };
      return { ok: true, json: async () => ({ parts: [{ id: 1 }, { id: 2 }, { id: 3 }] }) };
    },
  });
  assert.deepEqual(await lookup.lookupCollection(10), { movies: 3 });
  assert.equal(await lookup.lookupCollection(404), null);
  await lookup.lookupCollection(10);
  await lookup.lookupCollection(404);
  assert.equal(requests, 2, "both answers come from the cache the second time");
});

async function routeFixture(t, tmdbLookup) {
  const key = new TextEncoder().encode("test-admin-recent-key");
  const app = Fastify();
  const queries = [];
  registerAdminRoutes(app, {
    publicDirectory: "", jwtKey: key, tmdbLookup,
    pool: {
      async query(sql, params) {
        queries.push({ sql, params });
        if (sql.includes("from admin_accounts")) return { rows: [{ id: "admin" }] };
        if (sql.includes("from account_sync_snapshots")) return { rows: [{ payload }] };
        return { rows: [] };
      },
    },
  });
  t.after(() => app.close());
  const token = await new SignJWT({ purpose: "admin" })
    .setProtectedHeader({ alg: "HS256" }).setSubject("admin").setExpirationTime("5m").sign(key);
  return { app, queries, headers: { authorization: `Bearer ${token}` } };
}

test("recently-watched route returns ids without a TMDB key", async (t) => {
  const { app, headers } = await routeFixture(t, null);
  const response = await app.inject({ url: `/admin-api/accounts/${accountId}/recently-watched?profile_id=kids`, headers });
  assert.equal(response.statusCode, 200);
  const body = response.json();
  assert.equal(body.tmdb_available, false);
  assert.deepEqual(body.movies, [{ profile_id: "kids", tmdb_id: 44, changed_at: null }]);
});

test("recently-watched route merges TMDB details and requires an admin token", async (t) => {
  const lookup = { async lookupMany(items) {
    return new Map(items.map((item) => [`${item.type}:${item.id}`, { title: `T${item.id}`, release_date: "2020-01-01", poster_path: "/p.jpg" }]));
  } };
  const { app, headers } = await routeFixture(t, lookup);
  const body = (await app.inject({ url: `/admin-api/accounts/${accountId}/recently-watched?limit=1`, headers })).json();
  assert.equal(body.tmdb_available, true);
  assert.equal(body.movies[0].title, "T22");
  assert.equal(body.series[0].title, "T5");
  assert.equal(body.series[0].episodes, 2);
  assert.equal((await app.inject({ url: `/admin-api/accounts/${accountId}/recently-watched` })).statusCode, 401);
});
