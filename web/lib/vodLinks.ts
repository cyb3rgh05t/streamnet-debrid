import { loadStored, saveStored } from "./storage";

// Manual IPTV VOD links: when a title is named differently in the Xtream playlist than on TMDB, the user searches the
// playlist by hand and links the right entry to the title. The link is kept per profile and title, in the browser and
// in the cloud snapshot (`iptvManualVodLinksByProfile`, the same shape the Android app and the backend use), so it
// applies on every device.

export type IptvManualVodLink = {
  sourceId: string;
  isSeries: boolean;
  itemId: number;
  name: string;
  containerExtension?: string | null;
  savedAtMs: number;
};

/** One entry of the playlist's movie or series catalogue that a manual search found. */
export type IptvVodSearchHit = {
  sourceId: string;
  providerName: string;
  isSeries: boolean;
  itemId: number;
  name: string;
  year?: string | null;
  containerExtension?: string | null;
};

/** The single Xtream playlist of the web player and the app. */
export const MANUAL_VOD_SOURCE_ID = "xtream";
export const MAX_VOD_LINKS_PER_TITLE = 8;
export const MAX_VOD_SEARCH_RESULTS = 80;

export type VodLinksByTitle = Record<string, IptvManualVodLink[]>;

/** "movie|tmdb:42" or "tv|imdb:tt123": TMDB id first, IMDb id second; a title alone is too loose to bind a link to. */
export function vodLinkTitleKey(
  isSeries: boolean,
  tmdbId?: number | null,
  imdbId?: string | null,
): string | null {
  const kind = isSeries ? "tv" : "movie";
  if (tmdbId && tmdbId > 0) return `${kind}|tmdb:${tmdbId}`;
  const imdb = imdbId?.trim().toLowerCase() ?? "";
  return /^tt\d+$/.test(imdb) ? `${kind}|imdb:${imdb}` : null;
}

function validLink(value: unknown): IptvManualVodLink | null {
  if (!value || typeof value !== "object") return null;
  const raw = value as Record<string, unknown>;
  const sourceId = typeof raw.sourceId === "string" ? raw.sourceId.trim() : "";
  const itemId = Number(raw.itemId);
  if (!sourceId || !Number.isInteger(itemId) || itemId <= 0) return null;
  const extension =
    typeof raw.containerExtension === "string" && raw.containerExtension.trim()
      ? raw.containerExtension.trim()
      : null;
  return {
    sourceId,
    isSeries: raw.isSeries === true,
    itemId,
    name: typeof raw.name === "string" ? raw.name : "",
    containerExtension: extension,
    savedAtMs: Number.isFinite(Number(raw.savedAtMs)) ? Number(raw.savedAtMs) : 0,
  };
}

/** The union of two devices' links for one title: per playlist and kind the newer link wins. Newest first. */
export function mergeVodLinks(
  first: readonly unknown[],
  second: readonly unknown[],
): IptvManualVodLink[] {
  const bySlot = new Map<string, IptvManualVodLink>();
  for (const candidate of [...first, ...second]) {
    const link = validLink(candidate);
    if (!link) continue;
    const slot = `${link.sourceId}|${link.isSeries ? "tv" : "movie"}`;
    const existing = bySlot.get(slot);
    if (!existing || link.savedAtMs >= existing.savedAtMs) bySlot.set(slot, link);
  }
  return [...bySlot.values()]
    .sort((a, b) => b.savedAtMs - a.savedAtMs)
    .slice(0, MAX_VOD_LINKS_PER_TITLE);
}

export function mergeVodLinkTitles(
  first: VodLinksByTitle,
  second: VodLinksByTitle,
): VodLinksByTitle {
  const merged: VodLinksByTitle = {};
  for (const key of new Set([...Object.keys(first), ...Object.keys(second)])) {
    const links = mergeVodLinks(first[key] ?? [], second[key] ?? []);
    if (links.length) merged[key] = links;
  }
  return merged;
}

/** One profile's links out of the cloud snapshot, with anything malformed left out. */
export function vodLinksFromPayload(
  root: Record<string, unknown>,
  profileId: string,
): VodLinksByTitle {
  const byProfile = root.iptvManualVodLinksByProfile;
  if (!byProfile || typeof byProfile !== "object") return {};
  const titles = (byProfile as Record<string, unknown>)[profileId];
  if (!titles || typeof titles !== "object") return {};
  const result: VodLinksByTitle = {};
  for (const [key, links] of Object.entries(titles as Record<string, unknown>)) {
    if (!Array.isArray(links)) continue;
    const valid = mergeVodLinks(links, []);
    if (valid.length) result[key] = valid;
  }
  return result;
}

const localKey = (profileId: string) =>
  `arvio.web.iptvManualVodLinks.v1:${profileId}`;

export function loadLocalVodLinks(profileId: string | null): VodLinksByTitle {
  if (!profileId) return {};
  return mergeVodLinkTitles(loadStored<VodLinksByTitle>(localKey(profileId), {}), {});
}

/** Remembers a link in this browser and returns the title's links. */
export function rememberLocalVodLink(
  profileId: string | null,
  titleKey: string,
  link: IptvManualVodLink,
): IptvManualVodLink[] {
  const stored = loadLocalVodLinks(profileId);
  const links = mergeVodLinks(stored[titleKey] ?? [], [link]);
  if (profileId) saveStored(localKey(profileId), { ...stored, [titleKey]: links });
  return links;
}

/** Keeps what the cloud sent in this browser, so the links also work offline. */
export function storeLocalVodLinks(profileId: string | null, links: VodLinksByTitle) {
  if (!profileId || !Object.keys(links).length) return;
  const stored = loadLocalVodLinks(profileId);
  const merged = mergeVodLinkTitles(stored, links);
  if (JSON.stringify(merged) !== JSON.stringify(stored)) saveStored(localKey(profileId), merged);
}

/**
 * Scores [normalizedName] against the query, both already normalized. Every query word has to be in the name; an
 * exact name beats a prefix, a prefix beats a word in the middle, and shorter names win ties because the extra
 * words are usually tags ("4K", "MULTI", a language). Null when the name does not match. Same rules as the app.
 */
export function vodSearchScore(normalizedQuery: string, normalizedName: string): number | null {
  if (!normalizedQuery || !normalizedName) return null;
  const queryTokens = normalizedQuery.split(" ").filter(Boolean);
  if (!queryTokens.length) return null;
  const nameTokens = normalizedName.split(" ").filter(Boolean);
  const allPresent = queryTokens.every((q) =>
    nameTokens.some((token) => token === q || token.startsWith(q)),
  );
  if (!allPresent) return null;
  let base = 500;
  if (normalizedName === normalizedQuery) base = 3000;
  else if (normalizedName.startsWith(normalizedQuery)) base = 2000;
  else if (normalizedName.includes(normalizedQuery)) base = 1500;
  else if (queryTokens.every((q) => nameTokens.some((token) => token === q))) base = 1000;
  return base - Math.max(nameTokens.length - queryTokens.length, 0) * 10;
}

/** The matching entries for a query, best first, at most [limit]. */
export function rankVodSearch<T>(
  query: string,
  candidates: readonly T[],
  nameOf: (item: T) => string,
  normalize: (value: string) => string,
  limit = MAX_VOD_SEARCH_RESULTS,
): T[] {
  const normalizedQuery = normalize(query);
  if (!normalizedQuery) return [];
  const scored: Array<{ item: T; score: number; name: string }> = [];
  for (const item of candidates) {
    const name = nameOf(item);
    const score = vodSearchScore(normalizedQuery, normalize(name));
    if (score !== null) scored.push({ item, score, name });
  }
  scored.sort((a, b) => b.score - a.score || a.name.toLowerCase().localeCompare(b.name.toLowerCase()));
  return scored.slice(0, limit).map((entry) => entry.item);
}
