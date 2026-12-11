// Looks up titles and posters at TMDB for the admin panel's "recently watched" lists. Only exists when a TMDB key is
// configured; results are cached in memory so a list refresh does not hit TMDB again.

const API_BASE = "https://api.themoviedb.org/3";

export function createTmdbLookup({
  apiKey,
  fetchImpl = fetch,
  language = "de-DE",
  ttlMs = 7 * 24 * 3600 * 1000,
  failureTtlMs = 10 * 60 * 1000,
  concurrency = 5,
  timeoutMs = 6000,
  maxEntries = 5000,
  now = Date.now,
} = {}) {
  const key = String(apiKey || "").trim();
  if (!key) return null;
  // A v4 "read access token" is a JWT and goes into the header, a v3 key into the query string.
  const bearer = key.startsWith("eyJ");
  const cache = new Map();

  async function fetchOne(type, id) {
    const url = new URL(`${API_BASE}/${type}/${id}`);
    url.searchParams.set("language", language);
    if (!bearer) url.searchParams.set("api_key", key);
    const response = await fetchImpl(url, {
      headers: { accept: "application/json", ...(bearer ? { authorization: `Bearer ${key}` } : {}) },
      signal: AbortSignal.timeout(timeoutMs),
    });
    if (!response.ok) throw new Error(`TMDB ${response.status}`);
    const body = await response.json();
    return {
      title: String(body.title ?? body.name ?? "").slice(0, 300) || null,
      release_date: String(body.release_date ?? body.first_air_date ?? "").slice(0, 10) || null,
      poster_path: typeof body.poster_path === "string" ? body.poster_path : null,
    };
  }

  async function lookupOne(type, id) {
    const cacheKey = `${type}:${id}`;
    const cached = cache.get(cacheKey);
    if (cached && cached.until > now()) return cached.value;
    let value = null;
    let until = now() + ttlMs;
    try {
      value = await fetchOne(type, id);
    } catch {
      until = now() + failureTtlMs;
    }
    if (cache.size >= maxEntries) cache.delete(cache.keys().next().value);
    cache.set(cacheKey, { value, until });
    return value;
  }

  return {
    // The number of films in a TMDB collection (a film series), or null when TMDB cannot be read.
    async lookupCollection(id) {
      const cacheKey = `collection:${id}`;
      const cached = cache.get(cacheKey);
      if (cached && cached.until > now()) return cached.value;
      let value = null;
      let until = now() + ttlMs;
      try {
        const url = new URL(`${API_BASE}/collection/${id}`);
        url.searchParams.set("language", language);
        if (!bearer) url.searchParams.set("api_key", key);
        const response = await fetchImpl(url, {
          headers: { accept: "application/json", ...(bearer ? { authorization: `Bearer ${key}` } : {}) },
          signal: AbortSignal.timeout(timeoutMs),
        });
        if (!response.ok) throw new Error(`TMDB ${response.status}`);
        const body = await response.json();
        value = { movies: Array.isArray(body.parts) ? body.parts.length : 0 };
      } catch {
        until = now() + failureTtlMs;
      }
      if (cache.size >= maxEntries) cache.delete(cache.keys().next().value);
      cache.set(cacheKey, { value, until });
      return value;
    },

    // items: [{ type: "movie" | "tv", id }] -> Map("movie:1" -> { title, release_date, poster_path } | null)
    async lookupMany(items) {
      const unique = [...new Map(items.map((item) => [`${item.type}:${item.id}`, item])).values()];
      const results = new Map();
      let next = 0;
      const worker = async () => {
        while (next < unique.length) {
          const item = unique[next++];
          results.set(`${item.type}:${item.id}`, await lookupOne(item.type, item.id));
        }
      };
      await Promise.all(Array.from({ length: Math.min(concurrency, unique.length) }, worker));
      return results;
    },
  };
}
