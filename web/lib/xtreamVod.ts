import { buildXtreamPlayerApiUrl, fetchXtreamJson, playlistProxyHeaders, xtreamInfoFromUrl, type XtreamInfo } from "./iptv";
import type { IptvPlaylistEntry, MediaItem, StreamSource } from "./types";
import {
  MANUAL_VOD_SOURCE_ID,
  rankVodSearch,
  type IptvManualVodLink,
  type IptvVodSearchHit
} from "./vodLinks";

// IPTV VOD as a source (parity with the Android app): when an Xtream playlist
// carries a VOD/series library, match the opened title against it and inject the
// provider's on-demand file as a playable source. Matching order mirrors the
// app: TMDB id → IMDb id → normalized title + year.

type XtreamVodStream = {
  stream_id?: string | number;
  name?: string;
  year?: string | number;
  container_extension?: string;
  imdb?: string;
  imdb_id?: string;
  tmdb?: string | number;
  tmdb_id?: string | number;
  category_id?: string | number;
};

type XtreamSeries = {
  series_id?: string | number;
  name?: string;
  year?: string | number;
  releaseDate?: string;
  release_date?: string;
  tmdb?: string | number;
  tmdb_id?: string | number;
  imdb?: string;
  imdb_id?: string;
};

type XtreamEpisode = {
  id?: string | number;
  episode_num?: string | number;
  episode_number?: string | number;
  season?: string | number;
  title?: string;
  container_extension?: string;
  info?: { container_extension?: string };
};

type XtreamSeriesInfo = {
  episodes?: Record<string, XtreamEpisode[]>;
};

const VOD_CACHE = new Map<string, { at: number; movies: XtreamVodStream[]; series: XtreamSeries[] }>();
const VOD_TTL_MS = 30 * 60 * 1000;

const releaseTagPattern = /\b(2160p|1080p|720p|480p|4k|uhd|fhd|hdr|dv|dovi|hevc|x265|x264|h264|remux|bluray|bdrip|webrip|web[- ]?dl|proper|repack|multi|dubbed|dual[- ]?audio|imax|extended)\b/gi;
const ignoredTitleTokens = new Set(["the", "a", "an"]);
const specialLetters: Record<string, string> = {
  "ß": "ss", "ẞ": "ss", "ı": "i", "ø": "o", "æ": "ae", "œ": "oe", "đ": "d", "ð": "d", "ł": "l", "þ": "th"
};

function foldLetters(value: string) {
  const lower = value.toLowerCase().replace(/[ßẞıøæœđðłþ]/g, (char) => specialLetters[char] ?? char);
  return lower.normalize("NFD").replace(/\p{M}+/gu, "");
}

/**
 * The comparable form of a title, the same rules as the Android app: brackets, release tags and
 * accents go, "&" is "and", "ue/oe/ae" count as the umlaut they transcribe, a leading "the/a/an"
 * and a trailing year are ignored ("Müller" = "Mueller", "Die Hard (1988)" = "Die Hard").
 */
function titleKey(value: string) {
  const stripped = value
    .replace(/\[[^\]]*]/g, " ")
    .replace(/\([^)]*\)/g, " ")
    .replace(/\b(s|season)\s*\d{1,2}\b/gi, " ")
    .replace(/\b(e|ep|episode)\s*\d{1,3}\b/gi, " ")
    .replace(releaseTagPattern, " ");
  const normalized = foldLetters(stripped)
    .replace(/&/g, " and ")
    .replace(/[^a-z0-9]+/g, " ")
    .trim()
    .replace(/ue/g, "u")
    .replace(/oe/g, "o")
    .replace(/ae/g, "a");
  const tokens = normalized.split(" ").filter((token) => token && !ignoredTitleTokens.has(token));
  const last = tokens[tokens.length - 1];
  if (tokens.length > 1 && /^(19|20)\d{2}$/.test(last)) tokens.pop();
  return tokens.join(" ");
}

function yearsCompatible(a: number | null, b: number | null) {
  return a === null || b === null || Math.abs(a - b) <= 1;
}

/** "Supernatural: Zur Hölle" -> "supernatural"; null without a subtitle or when the head is too short to trust. */
function mainTitleKey(value: string) {
  const head = value.trim().split(/\s*:\s*|\s+[-–—]\s+/, 2)[0] ?? "";
  if (head.length === value.trim().length) return null;
  const key = titleKey(head);
  return key.length >= 4 && key !== titleKey(value) ? key : null;
}

/** A sequel number the other side leaves out inside the title: "Pacific Rim 2: Uprising" = "Pacific Rim: Uprising". */
function withoutInnerSequelNumber(key: string) {
  const tokens = key.split(" ");
  if (tokens.length < 3) return key;
  return tokens
    .filter((token, index) => index === 0 || index === tokens.length - 1 || token.length > 2 || !/^\d+$/.test(token))
    .join(" ");
}

export function movieTitlesMatch(providerName: string, queryTitle: string) {
  const provider = titleKey(providerName);
  const query = titleKey(queryTitle);
  if (!provider || !query) return false;
  if (provider === query) return true;
  const providerStripped = withoutInnerSequelNumber(provider);
  const queryStripped = withoutInnerSequelNumber(query);
  return (
    (providerStripped !== provider && queryStripped === query && providerStripped === query) ||
    (queryStripped !== query && providerStripped === provider && queryStripped === provider)
  );
}

/** Both sides must state a compatible year for a subtitle difference, so "Star Trek" never matches "Star Trek: Picard". */
export function seriesTitlesMatch(providerName: string, queryTitle: string, providerYear: number | null, queryYear: number | null) {
  const provider = titleKey(providerName);
  const query = titleKey(queryTitle);
  if (!provider || !query) return false;
  if (provider === query) return true;
  if (providerYear === null || queryYear === null || !yearsCompatible(queryYear, providerYear)) return false;
  return mainTitleKey(providerName) === query || mainTitleKey(queryTitle) === provider;
}

/** False when both sides name an id and they differ: a title match must not override a known identity. */
function identityConflicts(want: { tmdb: string; imdb: string }, entry: { tmdb_id?: string | number; tmdb?: string | number; imdb?: string; imdb_id?: string }) {
  const entryTmdb = tmdbOf(entry);
  if (want.tmdb && entryTmdb) return want.tmdb !== entryTmdb;
  const entryImdb = imdbOf(entry);
  return Boolean(want.imdb && entryImdb && want.imdb !== entryImdb);
}

function parseYear(value?: string | number): number | null {
  const str = String(value ?? "");
  const match = str.match(/\b(19|20)\d{2}\b/);
  return match ? Number(match[0]) : null;
}

function tmdbOf(entry: { tmdb?: string | number; tmdb_id?: string | number }): string {
  const raw = entry.tmdb ?? entry.tmdb_id;
  const str = String(raw ?? "").trim();
  return /^\d+$/.test(str) ? str : "";
}

function imdbOf(entry: { imdb?: string; imdb_id?: string }): string {
  const raw = (entry.imdb ?? entry.imdb_id ?? "").trim().toLowerCase();
  return /^tt\d+$/.test(raw) ? raw : "";
}

function xtreamInfoFromPlaylists(playlists: IptvPlaylistEntry[]): XtreamInfo | null {
  for (const playlist of playlists) {
    if (playlist.enabled === false) continue;
    const info = xtreamInfoFromUrl(playlist.epgUrl ?? "") ?? xtreamInfoFromUrl(playlist.m3uUrl ?? "");
    if (info) return info;
  }
  return null;
}

const refreshing = new Set<string>();

async function downloadVodCatalog(info: XtreamInfo, userAgent?: string, refresh = false) {
  const headers = playlistProxyHeaders(userAgent);
  const [movies, series] = await Promise.all([
    fetchXtreamJson<XtreamVodStream[]>(buildXtreamPlayerApiUrl(info.baseUrl, info.username, info.password, "get_vod_streams"), headers, refresh).catch(() => []),
    fetchXtreamJson<XtreamSeries[]>(buildXtreamPlayerApiUrl(info.baseUrl, info.username, info.password, "get_series"), headers, refresh).catch(() => [])
  ]);
  return {
    at: Date.now(),
    movies: Array.isArray(movies) ? movies : [],
    series: Array.isArray(series) ? series : []
  };
}

/** Loads the VOD and series catalog again, ignoring the stored copy (the TV settings' "Refresh now"). */
export async function refreshVodCatalog(playlists: IptvPlaylistEntry[], userAgent?: string) {
  const info = xtreamInfoFromPlaylists(playlists);
  if (!info) return;
  const entry = await downloadVodCatalog(info, userAgent, true);
  if (entry.movies.length || entry.series.length) VOD_CACHE.set(`${info.baseUrl}|${info.username}`, entry);
}

// An expired catalog is returned right away and reloaded in the background; only a missing one waits for the download.
async function loadVodCatalog(info: XtreamInfo, userAgent?: string) {
  const cacheKey = `${info.baseUrl}|${info.username}`;
  const cached = VOD_CACHE.get(cacheKey);
  if (cached && Date.now() - cached.at < VOD_TTL_MS) return cached;
  if (cached) {
    if (!refreshing.has(cacheKey)) {
      refreshing.add(cacheKey);
      void downloadVodCatalog(info, userAgent)
        .then((fresh) => {
          if (fresh.movies.length || fresh.series.length) VOD_CACHE.set(cacheKey, fresh);
          else VOD_CACHE.set(cacheKey, { ...cached, at: Date.now() });
        })
        .finally(() => refreshing.delete(cacheKey));
    }
    return cached;
  }
  const entry = await downloadVodCatalog(info, userAgent);
  // A failed download looks like an empty catalog; remembering it would hide the library for the whole TTL.
  if (entry.movies.length || entry.series.length) VOD_CACHE.set(cacheKey, entry);
  return entry;
}

function movieVodUrl(info: XtreamInfo, streamId: string | number, ext?: string) {
  const extension = (ext || "mkv").replace(/^\./, "");
  return `${info.baseUrl}/movie/${encodeURIComponent(info.username)}/${encodeURIComponent(info.password)}/${streamId}.${extension}`;
}

function seriesVodUrl(info: XtreamInfo, streamId: string | number, ext?: string) {
  const extension = (ext || "mkv").replace(/^\./, "");
  return `${info.baseUrl}/series/${encodeURIComponent(info.username)}/${encodeURIComponent(info.password)}/${streamId}.${extension}`;
}

function toSource(name: string, url: string, quality: string, addonName: string, description?: string): StreamSource {
  return {
    source: name,
    addonName,
    addonId: "iptv_xtream_vod",
    quality,
    size: "",
    url,
    // Honest expectation: these play through the user's own IPTV line. Panels
    // gate streams by IP/region/player and can flip policy at any time — when
    // they refuse the user's network, NO player (browser, VLC, the app) can
    // open the stream, and that is invisible to us up front (the catalog API
    // and the media endpoints have separate access rules; e.g. tx-4kott serves
    // its catalog to datacenter egress while 403'ing media to the same client).
    description: description ?? "Streams via your IPTV line — if your provider blocks your network or region, no player can open it"
  };
}

function inferQuality(text: string): string {
  const upper = text.toUpperCase();
  if (upper.includes("2160") || upper.includes("4K") || upper.includes("UHD")) return "4K";
  if (upper.includes("1080")) return "1080p";
  if (upper.includes("720")) return "720p";
  return "HD";
}

export type ManualVodOptions = {
  /** Playlist entries the user linked to this title by hand. */
  links: readonly IptvManualVodLink[];
  /** The second line of such a source ("Linked by you"), in the user's language. */
  label: string;
};

function manualMovieSources(info: XtreamInfo, options?: ManualVodOptions): StreamSource[] {
  return (options?.links ?? [])
    .filter((link) => !link.isSeries)
    .map((link) => {
      const name = link.name.trim() || "IPTV VOD";
      return toSource(name, movieVodUrl(info, link.itemId, link.containerExtension ?? undefined), inferQuality(name), "IPTV VOD", options?.label);
    });
}

/** Puts manually linked sources first; an automatic match of the same stream is dropped. */
function manualFirst(manual: StreamSource[], automatic: StreamSource[]): StreamSource[] {
  if (!manual.length) return automatic;
  const urls = new Set(manual.map((source) => source.url));
  return [...manual, ...automatic.filter((source) => !urls.has(source.url))];
}

export async function findMovieVodSources(
  playlists: IptvPlaylistEntry[],
  item: MediaItem,
  userAgent?: string,
  manual?: ManualVodOptions
): Promise<StreamSource[]> {
  const info = xtreamInfoFromPlaylists(playlists);
  if (!info) return [];
  const manualSources = manualMovieSources(info, manual);
  const automatic = await findMovieVodSourcesAutomatic(info, item, userAgent).catch(() => [] as StreamSource[]);
  return manualFirst(manualSources, automatic);
}

async function findMovieVodSourcesAutomatic(
  info: XtreamInfo,
  item: MediaItem,
  userAgent?: string
): Promise<StreamSource[]> {
  const { movies } = await loadVodCatalog(info, userAgent);
  if (!movies.length) return [];

  const wantTmdb = String(item.id);
  const wantImdb = item.imdbId?.toLowerCase() ?? "";
  const want = { tmdb: /^\d+$/.test(wantTmdb) && item.id > 0 ? wantTmdb : "", imdb: wantImdb };
  const wantYear = item.year ? Number(item.year) || null : parseYear(item.releaseDate ?? "");

  const idMatches = movies.filter((movie) =>
    (wantTmdb && tmdbOf(movie) === wantTmdb) || (wantImdb && imdbOf(movie) === wantImdb)
  );

  const matches = idMatches.length
    ? idMatches
    : movies.filter((movie) => {
        if (!movieTitlesMatch(movie.name ?? "", item.title) || identityConflicts(want, movie)) return false;
        const movieYear = parseYear(movie.year) ?? parseYear(movie.name);
        // Title match must agree on year (±1) when both are known.
        return yearsCompatible(wantYear, movieYear);
      });

  return matches
    .filter((movie) => movie.stream_id !== undefined)
    .slice(0, 8)
    .map((movie) => {
      const name = movie.name?.trim() || item.title;
      return toSource(name, movieVodUrl(info, movie.stream_id!, movie.container_extension), inferQuality(name), "IPTV VOD");
    });
}

/** The playable file of one episode of a series, looked up in the series' own episode list. */
async function episodeSourcesOfSeries(
  info: XtreamInfo,
  seriesId: string | number,
  item: MediaItem,
  season: number,
  episode: number,
  userAgent?: string,
  description?: string
): Promise<StreamSource[]> {
  const headers = playlistProxyHeaders(userAgent);
  const infoUrl = buildXtreamPlayerApiUrl(info.baseUrl, info.username, info.password, "get_series_info");
  const seriesInfo = await fetchXtreamJson<XtreamSeriesInfo>(`${infoUrl}&series_id=${seriesId}`, headers).catch(() => null);
  const episodes = seriesInfo?.episodes?.[String(season)] ?? [];
  const found = episodes.find((ep) => Number(ep.episode_num ?? ep.episode_number) === episode);
  if (!found?.id) return [];

  const ext = found.container_extension ?? found.info?.container_extension;
  const name = found.title?.trim() || `${item.title} S${season}E${episode}`;
  return [toSource(name, seriesVodUrl(info, found.id, ext), inferQuality(name), "IPTV Series VOD", description)];
}

export async function findEpisodeVodSource(
  playlists: IptvPlaylistEntry[],
  item: MediaItem,
  season: number,
  episode: number,
  userAgent?: string,
  manual?: ManualVodOptions
): Promise<StreamSource[]> {
  const info = xtreamInfoFromPlaylists(playlists);
  if (!info) return [];
  const manualSources = (
    await Promise.all(
      (manual?.links ?? [])
        .filter((link) => link.isSeries)
        .map((link) => episodeSourcesOfSeries(info, link.itemId, item, season, episode, userAgent, manual?.label))
    )
  ).flat();
  const automatic = await findEpisodeVodSourceAutomatic(info, item, season, episode, userAgent).catch(() => [] as StreamSource[]);
  return manualFirst(manualSources, automatic);
}

async function findEpisodeVodSourceAutomatic(
  info: XtreamInfo,
  item: MediaItem,
  season: number,
  episode: number,
  userAgent?: string
): Promise<StreamSource[]> {
  const { series } = await loadVodCatalog(info, userAgent);
  if (!series.length) return [];

  const wantTmdb = String(item.id);
  const wantImdb = item.imdbId?.toLowerCase() ?? "";
  const want = { tmdb: /^\d+$/.test(wantTmdb) && item.id > 0 ? wantTmdb : "", imdb: wantImdb };
  const wantYear = item.year ? Number(item.year) || null : parseYear(item.releaseDate ?? "");

  const seriesYear = (entry: XtreamSeries) =>
    parseYear(entry.year) ?? parseYear(entry.releaseDate ?? entry.release_date) ?? parseYear(entry.name);
  const match =
    series.find((entry) => (wantTmdb && tmdbOf(entry) === wantTmdb) || (wantImdb && imdbOf(entry) === wantImdb)) ??
    series.find(
      (entry) =>
        !identityConflicts(want, entry) &&
        seriesTitlesMatch(entry.name ?? "", item.title, seriesYear(entry), wantYear) &&
        yearsCompatible(wantYear, seriesYear(entry))
    );
  if (!match?.series_id) return [];

  return episodeSourcesOfSeries(info, match.series_id, item, season, episode, userAgent);
}

/** True when the first enabled playlist is an Xtream one, so its catalogue can be searched by hand. */
export function hasXtreamVod(playlists: IptvPlaylistEntry[]): boolean {
  return xtreamInfoFromPlaylists(playlists) !== null;
}

/**
 * Searches the playlist's movie (or series) catalogue for a title the user typed. Uses the catalogue the
 * automatic lookup already downloads and keeps for 30 minutes.
 */
export async function searchVodCatalog(
  playlists: IptvPlaylistEntry[],
  query: string,
  isSeries: boolean,
  userAgent?: string
): Promise<IptvVodSearchHit[]> {
  const info = xtreamInfoFromPlaylists(playlists);
  if (!info || !query.trim()) return [];
  const { movies, series } = await loadVodCatalog(info, userAgent);
  if (isSeries) {
    return rankVodSearch(
      query,
      series.filter((entry) => Number(entry.series_id) > 0 && entry.name?.trim()),
      (entry) => entry.name ?? "",
      titleKey
    ).map((entry) => ({
      sourceId: MANUAL_VOD_SOURCE_ID,
      providerName: "IPTV",
      isSeries: true,
      itemId: Number(entry.series_id),
      name: (entry.name ?? "").trim(),
      year: parseYear(entry.year) ? String(parseYear(entry.year)) : null
    }));
  }
  return rankVodSearch(
    query,
    movies.filter((entry) => Number(entry.stream_id) > 0 && entry.name?.trim()),
    (entry) => entry.name ?? "",
    titleKey
  ).map((entry) => ({
    sourceId: MANUAL_VOD_SOURCE_ID,
    providerName: "IPTV",
    isSeries: false,
    itemId: Number(entry.stream_id),
    name: (entry.name ?? "").trim(),
    year: parseYear(entry.year) ? String(parseYear(entry.year)) : null,
    containerExtension: entry.container_extension?.trim() || null
  }));
}

/**
 * The playable sources of a search hit for this title, so the list can offer them the moment the user links it.
 * A movie gives one source; a series gives the variants of the opened season and episode of that series.
 */
export async function sourcesForVodHit(
  playlists: IptvPlaylistEntry[],
  item: MediaItem,
  hit: IptvVodSearchHit,
  season: number | null,
  episode: number | null,
  userAgent: string | undefined,
  label: string
): Promise<StreamSource[]> {
  const info = xtreamInfoFromPlaylists(playlists);
  if (!info) return [];
  if (!hit.isSeries) {
    return manualMovieSources(info, {
      links: [{ sourceId: hit.sourceId, isSeries: false, itemId: hit.itemId, name: hit.name, containerExtension: hit.containerExtension, savedAtMs: 0 }],
      label
    });
  }
  if (!season || !episode) return [];
  return episodeSourcesOfSeries(info, hit.itemId, item, season, episode, userAgent, label);
}
