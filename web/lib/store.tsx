"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import {
  getStreams,
  getStreamsProgressive,
  installAddon as installAddonManifest,
  loadLocalAddons,
  normalizeAddons,
  saveLocalAddons,
  withAddonEnabled,
} from "./addons";
import { AuthClient, SESSION_KEY, decodeJwtPayload } from "./auth";
import { startWebPresence } from "./presence";
import { accentProfileColor, normalizeAccentName } from "./accent";
import { config, getAuthPortalUrl } from "./config";
import {
  collectionRailIdForGroup,
  defaultCatalogs,
  mergeCatalogs,
} from "./catalogs";
import { subscribeCentralConfig } from "./catalogConfig";
import {
  getContinueWatching,
  isLiveStreamOrSportsItem,
  pullCloudContinueWatchingDismissals,
  pullCloudPayload,
  pullRawPayload,
  pullCloudProfiles,
  pullCloudTrackingSelection,
  pullCloudWatchedState,
  pullCloudWatchlist,
  removeContinueWatchingProgress,
  saveCloudAddons,
  saveCloudProfiles,
  saveCloudSettings,
  saveCloudTrackingSelection,
  saveCloudWatchlist,
  flushCloudPayloadOutbox,
  hasPendingCloudPayload,
  saveWatchedState,
  getRawPayloadRevision,
  fetchRemoteRevision,
  pullCloudVodLinks,
  saveCloudVodLink,
} from "./cloud";
import {
  subscribeCloudSyncEvents,
  type CloudLiveStatus,
} from "./cloudSyncEvents";
import {
  completionTimes,
  dedupeContinueWatchingShows,
  filterDismissedContinueWatching,
  includeIptvContinueWatching,
  isPausedContinueWatchingItem,
  isUnwatchedContinueWatching,
  isWatchedShowEpisode,
  mediaWatchKey,
  watchedKeysFromShowProgress,
  mergePartialContinueWatching,
  mergeTrackerContinueWatching,
  mergeWatchlistItems,
  preserveActiveCloudResumes,
  pruneCompletedResume,
  traktProgressActivityKey,
} from "./continueWatching";
import { cachedDebridDirectUrl, parseDebridStream } from "./debrid";
import { createPendingExternalPlayback } from "./externalPlayback";
import { externalLaunchMode, openExternalPlayer } from "./externalPlayers";
import { playbackPlan } from "./streamCompatibility";
import { prepareBrowserStream } from "./prepareBrowserStream";
import { reportHomeServerPlayback } from "./homeServerPlayback";
import { loadHomeServerRows, loadHomeServerWatchlistItems } from "./homeserver";
import {
  buildXtreamCatchupUrl,
  iptvPlaylistSignature,
  loadIptvChannelIdentities,
  loadIptvGuideForChannels,
  loadIptvSnapshot,
  loadPlaylists,
  savePlaylists,
  xtreamInfoFromUrl,
} from "./iptv";
import {
  loadLocalVodLinks,
  mergeVodLinks,
  rememberLocalVodLink,
  storeLocalVodLinks,
  vodLinkTitleKey,
  type IptvManualVodLink,
  type IptvVodSearchHit,
} from "./vodLinks";
import {
  isCurrentIptvSnapshot,
  onlyTvSessionChanged,
  recordTvPlayback,
  tvSessionUploadDelayMs,
} from "./iptvSession";
import {
  dedupeMedia,
  historyToItem,
  hydrateTraktItems,
  traktItemToMedia,
  traktWatchedToMedia,
  traktPlaybackToMedia,
  traktUpNextToMedia,
} from "./mappers";
import {
  loadStored,
  purgeLegacyStorage,
  removeStored,
  saveStored,
} from "./storage";
import {
  getDetails,
  getSeasonEpisodes,
  loadCatalog,
  searchMedia,
  resolveTmdbId,
  setTmdbLanguage,
  setTmdbStreamingRegion,
} from "./tmdb";
import { verifyProfilePin } from "./profilePin";
import { hydratedProfileId } from "./profiles";
import { localize } from "./i18n";
import { needsPlaylistSetup, playlistPromptKey } from "./playlistOnboarding";
import {
  flushSettingsOutbox,
  hasPendingSettings,
  queueSettings,
} from "./settingsOutbox";
import type {
  MetadataProviderId,
  ProviderPriorityConfig,
} from "./metadata/types";
import { TraktClient, type TraktDeviceCode } from "./trakt";
import {
  continueWatchingActivitySignature,
  createTraktActivityCheck,
  type TraktActivitySnapshot,
} from "./traktActivity";
import { mdblistClient } from "./mdblist";
import { simklClient, type SimklPinCode } from "./simkl";
import {
  activeSyncProvider,
  defaultTrackingPreferences,
  loadTrackingPreferences,
  readsFrom,
  sameTrackingSources,
  saveTrackingPreferences,
  syncClient,
  type TrackingPreferences,
} from "./sync";
import type {
  AppSettings,
  AuthSession,
  Category,
  InstalledAddon,
  IptvChannel,
  IptvPlaylistEntry,
  IptvProgram,
  CatalogConfig,
  IptvSnapshot,
  MediaItem,
  NavSection,
  Profile,
  StreamSource,
} from "./types";

// Reclaim space from superseded cache keys before anything reads or writes —
// once localStorage is full every save fails silently, which starved the
// Continue Watching seed and Trakt progress caches on long-lived installs.
purgeLegacyStorage();

export const authClient = new AuthClient();
export const traktClient = new TraktClient();

const settingsKey = "arvio.web.settings";
const PROFILES_KEY = "arvio.web.profiles";
const ACTIVE_PROFILE_KEY = "arvio.web.activeProfileId";
const AVATAR_IMAGES_KEY = "arvio.web.avatarImages";
const SYNC_TIMESTAMPS_KEY = "arvio.web.syncTimestamps";
// Which account the locally-cached profiles belong to. Profiles live in a single
// browser-global localStorage key, so without this a second account signing in
// on the same browser would see the FIRST account's profiles (they persist until
// the cloud pull replaces them — and a brand-new account has no cloud profiles to
// replace them with). We stamp the owner email and ignore cached profiles that
// belong to a different account.
const PROFILES_OWNER_KEY = "arvio.web.profilesOwner";

function currentAccountEmail(): string {
  return (authClient.session?.email ?? "").trim().toLowerCase();
}

type SyncTimestamps = { refreshAt: number; pullAt: number; pushAt: number };

function syncTimestampsKey() {
  return `${SYNC_TIMESTAMPS_KEY}:${authClient.session?.userId ?? "local"}`;
}

// Cached profiles are only trusted when they belong to the signed-in account
// (or when signed out, where local-only profiles are expected).
function localProfilesMatchAccount(): boolean {
  const owner = (loadStored<string | null>(PROFILES_OWNER_KEY, null) ?? "")
    .trim()
    .toLowerCase();
  const email = currentAccountEmail();
  if (!email) return true; // signed out: local profiles are fine
  return owner === email;
}

export function getPriorityConfig(
  settings: AppSettings,
): ProviderPriorityConfig {
  return {
    movieProviders:
      (settings.metadataMovieProviders as MetadataProviderId[]) ?? ["tmdb"],
    tvProviders: (settings.metadataTvProviders as MetadataProviderId[]) ?? [
      "tvdb",
      "tmdb",
    ],
    animeProviders:
      (settings.metadataAnimeProviders as MetadataProviderId[]) ?? [
        "anilist",
        "tvdb",
        "tmdb",
      ],
    customTmdbApiKey: settings.customTmdbApiKey,
    customTvdbApiKey: settings.customTvdbApiKey,
    customTvdbUserPin: settings.customTvdbUserPin,
  };
}

// Instant-paint caches for Continue Watching / Watchlist. The TTL is deliberately
// long: a stale list is strictly better than a blank rail (the fresh fetch
// replaces it seconds later). The old 24h TTL left the rail blank on the first
// open of the day whenever the previous enriched refresh was more than a day ago.
const LIST_CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000;

function cwCacheKeyFor(
  profileId: string | null | undefined,
  accountId: string | null | undefined,
) {
  return `arvio.web.cw.v3:${accountId ?? "local"}:${profileId ?? "no-profile"}`;
}

function watchlistCacheKeyFor(
  profileId: string | null | undefined,
  accountId: string | null | undefined,
) {
  return `arvio.web.watchlist.v2:${accountId ?? "local"}:${profileId ?? "no-profile"}`;
}

function readCachedList(key: string): MediaItem[] {
  const cached = loadStored<{ at: number; items: MediaItem[] } | null>(
    key,
    null,
  );
  return cached?.items?.length && Date.now() - cached.at < LIST_CACHE_TTL_MS
    ? cached.items
    : [];
}

// Cache-only representation of a media item: cast/related are the bulk of a
// hydrated item (tens of KB each) and the rails never render them — details
// refetches both anyway. Full items once pushed localStorage past its ~5MB
// quota, after which EVERY cache write failed silently.
function slimCacheItem(item: MediaItem): MediaItem {
  const { cast, related, ...slim } = item;
  return slim;
}

function saveCachedList(key: string, items: MediaItem[], max: number) {
  try {
    saveStored(key, {
      at: Date.now(),
      items: items.slice(0, max).map(slimCacheItem),
    });
  } catch {
    // Never let a cache write break the refresh.
  }
}

export type AppView = "profiles" | "login" | "app";

function randomProfileColor() {
  const colors = [
    0xffe50914, 0xff1db954, 0xff3b82f6, 0xfff59e0b, 0xff8b5cf6, 0xffec4899,
    0xff14b8a6, 0xff6366f1,
  ];
  return colors[Math.floor(Math.random() * colors.length)];
}

function automaticProfileColor() {
  const stored = loadStored<{ accentColor?: string }>(settingsKey, {});
  return accentProfileColor(
    normalizeAccentName(stored.accentColor ?? "Orange"),
  );
}

function makeProfile(name: string, avatarColor: number, avatarId = 0): Profile {
  const now = Date.now();
  return {
    id:
      globalThis.crypto?.randomUUID?.() ??
      `p_${now}_${Math.floor(Math.random() * 1e6)}`,
    name,
    avatarColor,
    avatarId,
    avatarImageVersion: 0,
    isKidsProfile: false,
    pin: null,
    isLocked: false,
    createdAt: now,
    lastUsedAt: now,
  };
}

export const defaultSettings: AppSettings = {
  autoPlayNext: true,
  autoPlaySingleSource: false,
  autoPlayMinQuality: "any",
  frameRateMatchingMode: "off",
  trailerAutoPlay: true,
  trailerSound: false,
  trailerDelaySeconds: 2,
  trailerInCards: true,
  trailerCinemaMode: false,
  volumeBoostDb: 0,
  includeSpecials: false,
  qualityFilterPreset: "off",
  qualityFilters: [],
  uiLanguage: "de",
  language: "de-DE",
  defaultSubtitle: "en",
  secondarySubtitle: "",
  audioLanguage: "",
  streamingRegion: "auto",
  subtitleSize: 100,
  subtitleColor: "#ffffff",
  subtitleColorName: "White",
  subtitleOffsetMs: 0,
  subtitleOffset: "bottom",
  subtitleStyle: "outline",
  subtitleStylized: false,
  filterSubtitlesByLanguage: false,
  removeHearingImpaired: true,
  aiSubtitlesEnabled: false,
  aiSubtitleModel: "off",
  aiAutoSelect: false,
  aiApiKey: "",
  defaultPlayer: "browser",
  cardLayoutMode: "landscape",
  catalogueRowLayoutModes: {},
  deviceModeOverride: "auto",
  oledBlack: false,
  clockFormat: "24h",
  showBudget: true,
  showCertification: true,
  smoothScrolling: true,
  spoilerBlur: false,
  accentColor: "Orange",
  dnsProvider: "system",
  showLoadingStats: false,
  customUserAgent: "",
  torrServerBaseUrl: "",
  skipProfileSelection: false,
  cardDensity: "comfortable",
  catalogs: defaultCatalogs,
  hiddenCatalogIds: [],
  hiddenHomeServerCatalogIds: [],
  disabledAddonIds: [],
  homeServers: [],
  iptvPlaylists: [],
  iptvStalkerUrl: "",
  iptvStalkerMac: "",
  favoriteChannelIds: [],
  favoriteGroupIds: [],
  hiddenGroupIds: [],
  groupOrder: [],
  hiddenChannelIds: [],
  channelOrder: [],
  customTmdbApiKey: "",
  customTvdbApiKey: "",
  customTvdbUserPin: "",
  metadataMovieProviders: ["tmdb"],
  metadataTvProviders: ["tvdb", "tmdb"],
  metadataAnimeProviders: ["anilist", "tvdb", "tmdb"],
  iptvSortOrder: "provider",
};

const emptyIptv: IptvSnapshot = {
  channels: [],
  grouped: {},
  nowNext: {},
  favoriteGroups: [],
  favoriteChannels: [],
  hiddenGroups: [],
  groupOrder: [],
  playlistWarnings: [],
  epgWarning: undefined,
  loadedAt: 0,
};

function traktWatchedKeys(movies: unknown[], shows: unknown[]) {
  const keys = new Set<string>();
  movies.forEach((raw) => {
    const item = raw as {
      movie?: { ids?: { tmdb?: number } };
      status?: string;
      last_watched_at?: string;
    };
    const tmdb = item.movie?.ids?.tmdb;
    if (tmdb) {
      if (item.status === undefined || item.status === "completed") {
        keys.add(`movie:${tmdb}`);
      }
    }
  });
  shows.forEach((raw) => {
    const item = raw as {
      show?: { ids?: { tmdb?: number }; aired_episodes?: number };
      status?: string;
      seasons?: Array<{
        number?: number;
        episodes?: Array<{ number?: number }>;
      }>;
    };
    const tmdb = item.show?.ids?.tmdb;
    if (!tmdb) return;
    let watchedEpisodes = 0;
    item.seasons?.forEach((season) => {
      const seasonNumber = season.number;
      // Specials (season 0) don't count toward aired_episodes.
      if (seasonNumber === undefined || seasonNumber === null) return;
      season.episodes?.forEach((episode) => {
        if (episode.number === undefined || episode.number === null) return;
        keys.add(`tv:${tmdb}:${seasonNumber}:${episode.number}`);
        if (seasonNumber > 0) watchedEpisodes += 1;
      });
    });
    // Only badge the whole show when all aired episodes are accounted for.
    const aired = item.show?.aired_episodes;
    if (typeof aired === "number" && aired > 0 && watchedEpisodes >= aired) {
      keys.add(`tv:${tmdb}`);
    }
  });
  return keys;
}

function filterWatchedContinueWatching(
  items: MediaItem[],
  watchedKeys: Set<string>,
  addons: InstalledAddon[],
  completions?: Map<string, number>,
  activeResumeKeys: Set<string> = new Set(),
) {
  const nonLive = items.filter(
    (item) => !isLiveStreamOrSportsItem(item, addons),
  );
  if (!watchedKeys.size) return nonLive;
  return nonLive.filter((item) =>
    isUnwatchedContinueWatching(
      item,
      watchedKeys,
      completions,
      activeResumeKeys,
    ),
  );
}

function isMediaWatched(
  item: MediaItem,
  watchedKeys: Set<string>,
  seasonNumber?: number | null,
  episodeNumber?: number | null,
) {
  return isWatchedShowEpisode(item, watchedKeys, seasonNumber, episodeNumber);
}

function traktActivityTime(raw: unknown) {
  const item = raw as {
    last_watched_at?: string;
    last_updated_at?: string;
    show?: { title?: string };
  };
  return Date.parse(item.last_watched_at ?? item.last_updated_at ?? "") || 0;
}

// How many watched shows we ask Trakt for per-show progress. The activity-keyed
// progress cache means only shows whose last_watched_at MOVED cost a call on a
// repeat refresh, so this ceiling mostly bounds the very first sync of a large
// library. 120 silently truncated Up Next for heavy Trakt users.
const UP_NEXT_SHOW_LIMIT = 300;
// How many Continue Watching rows get the (expensive) per-item TMDB hydration.
// Rows past this still render — they just use the data Trakt/cloud already gave
// us — instead of being dropped from the rail entirely.
const CW_HYDRATE_LIMIT = 50;

async function loadTraktUpNext(
  watchedShowsRows: unknown[],
  includeSpecials: boolean,
  hiddenShowIds: Set<number>,
  isCurrent = () => true,
) {
  // Fetch per-show progress for the whole watched-shows list (newest-activity
  // first) so Continue Watching surfaces every show with an unwatched next
  // episode — not just the most recent handful. The activity-keyed cache means
  // repeat refreshes only hit shows whose last_watched_at actually changed, and
  // concurrency is throttled so this never becomes the old 48-parallel burst.
  //
  // Shows the user hid from progress on Trakt are dropped BEFORE the slice, so
  // they neither appear in the rail nor consume one of the fetch slots.
  const watchedShows = watchedShowsRows
    .filter((raw) => {
      const traktId = (raw as { show?: { ids?: { trakt?: number } } }).show?.ids
        ?.trakt;
      return !(typeof traktId === "number" && hiddenShowIds.has(traktId));
    })
    .sort((a, b) => traktActivityTime(b) - traktActivityTime(a))
    .slice(0, UP_NEXT_SHOW_LIMIT);
  const results: Array<MediaItem | null> = new Array(watchedShows.length).fill(
    null,
  );
  const progressWatchedKeys = new Set<string>();
  let cursor = 0;
  // Distinguishes "progress fetch failed" (rate-limited/blocked) from "show has
  // no next episode" — an empty result with failures present is a partial
  // outage, not an empty Continue Watching.
  let fetchFailures = 0;
  const workers = Array.from(
    { length: Math.min(8, watchedShows.length) },
    async () => {
      while (cursor < watchedShows.length && isCurrent()) {
        const index = cursor;
        cursor += 1;
        const watched = watchedShows[index];
        const row = watched as {
          show?: { ids?: { trakt?: number; tmdb?: number } };
        };
        const traktId = row.show?.ids?.trakt;
        if (!traktId) continue;
        // The client owns the account-scoped, expiring cache. A second, timeless
        // cache here hid newly aired episodes and could leak progress by profile.
        const progress = await traktClient
          .showProgress(
            traktId,
            includeSpecials,
            traktProgressActivityKey(watched),
          )
          .catch(() => null);
        if (!progress) fetchFailures += 1;
        if (progress && row.show?.ids?.tmdb) {
          watchedKeysFromShowProgress(row.show.ids.tmdb, progress).forEach(
            (key) => progressWatchedKeys.add(key),
          );
        }
        results[index] = traktUpNextToMedia(watched, progress);
      }
    },
  );
  await Promise.all(workers);
  const items = results
    .filter((item): item is MediaItem => Boolean(item))
    .filter((item) => includeSpecials || item.seasonNumber !== 0);
  return { items, fetchFailures, watchedKeys: progressWatchedKeys };
}

function mergeTraktWithLocalResume(
  traktItems: MediaItem[],
  localItems: MediaItem[],
  activeResumeKeys: Set<string> = new Set(),
) {
  if (!localItems.length) return traktItems;
  const exactKey = (item: MediaItem) => {
    const plexKey =
      item.homeServerType === "plex" && item.homeServerItemId
        ? `plex:${item.homeServerId ?? "global"}:${item.homeServerItemId}`
        : null;
    return (
      plexKey ??
      `${item.mediaType}:${item.id}:${item.seasonNumber ?? ""}:${item.episodeNumber ?? ""}`
    );
  };
  const isNewer = (candidate: MediaItem, current: MediaItem) =>
    (candidate.activityAt ?? 0) > (current.activityAt ?? 0) ||
    ((candidate.activityAt ?? 0) === (current.activityAt ?? 0) &&
      ((candidate.resumePositionSeconds ?? 0) >
        (current.resumePositionSeconds ?? 0) ||
        ((candidate.resumePositionSeconds ?? 0) ===
          (current.resumePositionSeconds ?? 0) &&
          (candidate.progress ?? 0) > (current.progress ?? 0))));
  const localByEpisode = new Map<string, MediaItem>();
  for (const item of localItems) {
    const key = exactKey(item);
    const current = localByEpisode.get(key);
    if (!current || isNewer(item, current)) localByEpisode.set(key, item);
  }
  const traktEpisodeKeys = new Set(traktItems.map(exactKey));
  const mergedTraktItems = traktItems.map((item) => {
    const local = localByEpisode.get(exactKey(item));
    if (!local) return item;
    return {
      ...item,
      image: item.image || local.image,
      backdrop: item.backdrop || local.backdrop,
      episodeStill: item.episodeStill || local.episodeStill,
      episodeTitle: item.episodeTitle ?? local.episodeTitle ?? null,
      progress: Math.max(item.progress ?? 0, local.progress ?? 0),
      resumePositionSeconds: Math.max(
        item.resumePositionSeconds ?? 0,
        local.resumePositionSeconds ?? 0,
      ),
      durationSeconds: Math.max(
        item.durationSeconds ?? 0,
        local.durationSeconds ?? 0,
      ),
      streamAddonId: item.streamAddonId ?? local.streamAddonId,
      timeRemainingLabel:
        local.timeRemainingLabel ?? item.timeRemainingLabel ?? null,
      activityAt: Math.max(item.activityAt ?? 0, local.activityAt ?? 0),
    };
  });
  const candidates = [
    ...mergedTraktItems,
    ...localItems.filter(
      (item) =>
        !traktEpisodeKeys.has(exactKey(item)) &&
        isPausedContinueWatchingItem(item),
    ),
  ];
  return dedupeContinueWatchingShows(candidates, activeResumeKeys);
}

async function hydrateContinueWatchingItems(
  items: MediaItem[],
  language: string,
) {
  // Throttled pool (not one big Promise.all): 50 parallel TMDB calls at startup
  // starved user-initiated fetches (opening a details page mid-boot timed out
  // and rendered without seasons/cast). Only the head of the rail pays for
  // hydration; the tail is passed through unhydrated rather than DROPPED, which
  // used to silently cut Continue Watching off at 50 rows.
  const source = items.slice(0, CW_HYDRATE_LIMIT);
  const tail = items.slice(CW_HYDRATE_LIMIT);
  const hydrated: Array<MediaItem | null> = new Array(source.length).fill(null);
  let cursor = 0;
  const workers = Array.from(
    { length: Math.min(10, source.length) },
    async () => {
      while (cursor < source.length) {
        const index = cursor;
        cursor += 1;
        const item = source[index];
        const episodeMetadataPromise =
          item.mediaType === "tv" &&
          item.seasonNumber != null &&
          item.episodeNumber != null
            ? getSeasonEpisodes(item.id, item.seasonNumber, language)
                .then((episodes) =>
                  episodes.find(
                    (episode) => episode.episodeNumber === item.episodeNumber,
                  ),
                )
                .catch(() => null)
            : Promise.resolve(null);
        const [details, episodeMetadata] = await Promise.all([
          getDetails(item).catch(() => item),
          episodeMetadataPromise,
        ]);
        const enriched = {
          ...details,
          ...item,
          image: item.image || details.image,
          backdrop: item.backdrop || details.backdrop,
          episodeStill: null,
          overview: details.overview || item.overview,
          rating: details.rating || item.rating,
          duration: details.duration || item.duration,
        };
        hydrated[index] = {
          ...enriched,
          episodeStill: episodeMetadata?.still || item.episodeStill || null,
          episodeTitle:
            item.episodeTitle?.trim() || episodeMetadata?.name?.trim() || null,
        };
      }
    },
  );
  await Promise.all(workers);
  // Metadata providers can disagree about season numbering. Artwork must never
  // change Trakt's selected episode or remove it based on TMDB episode counts.
  return [...hydrated, ...tail].filter((item): item is MediaItem =>
    Boolean(item),
  );
}

// Only locally advancing playback uses TMDB's season boundaries, not imported
// tracker progress (which may use a different episode ordering).
function nextLocalEpisode(item: MediaItem): MediaItem | null {
  const { seasonNumber, episodeNumber } = item;
  if (!seasonNumber || !episodeNumber) return item;
  const seasons = (item.seasons ?? []).filter(
    (season) => season.seasonNumber > 0,
  );
  const current = seasons.find(
    (season) => season.seasonNumber === seasonNumber,
  );
  if (!current?.episodeCount || episodeNumber <= current.episodeCount)
    return item;
  const next = seasons
    .filter(
      (season) =>
        season.seasonNumber > seasonNumber && (season.episodeCount ?? 0) > 0,
    )
    .sort((a, b) => a.seasonNumber - b.seasonNumber)[0];
  return next
    ? {
        ...item,
        seasonNumber: next.seasonNumber,
        episodeNumber: 1,
        episodeTitle: null,
        episodeStill: null,
        subtitle: `S${next.seasonNumber} E1`,
      }
    : null;
}

function sameSettings(a: AppSettings, b: AppSettings) {
  return JSON.stringify(a) === JSON.stringify(b);
}

export interface AppStore {
  view: AppView;
  cloudLoginRequired: boolean;
  cloudProfilesHydrated: boolean;
  profiles: Profile[];
  activeProfile: Profile | null;
  avatarImages: Record<string, string>;
  manageMode: boolean;
  setManageMode: (value: boolean) => void;
  selectProfile: (profile: Profile, pin?: string) => Promise<void>;
  createProfile: (
    name: string,
    avatarColor: number,
    avatarId: number,
  ) => Promise<void>;
  updateProfile: (profile: Profile) => Promise<void>;
  deleteProfile: (id: string) => Promise<void>;
  switchProfile: () => void;
  goToLogin: () => void;
  backToProfiles: () => void;

  section: NavSection;
  setSection: (section: NavSection) => void;
  // One-shot request for SettingsScreen to open a specific tab (e.g. "tv").
  settingsSectionRequest: string | null;
  clearSettingsSectionRequest: () => void;
  categories: Category[];
  catalogConfigs: CatalogConfig[];
  loadCatalogRow: (catalog: CatalogConfig) => Promise<Category | null>;
  homeServerRows: Category[];
  continueWatching: MediaItem[];
  watchlist: MediaItem[];
  isWatched: (
    item: MediaItem,
    seasonNumber?: number | null,
    episodeNumber?: number | null,
  ) => boolean;
  isPartiallyWatched: (item: MediaItem) => boolean;
  markWatchedLocally: (
    item: {
      mediaType: MediaItem["mediaType"];
      id: number;
      season?: number | null;
      episode?: number | null;
    },
    watched?: boolean,
  ) => void;
  hero: MediaItem | null;
  setHeroPreview: (item: MediaItem | null) => void;
  selected: MediaItem | null;
  streams: StreamSource[];
  selectedEpisode: { season: number; episode: number } | null;
  loadEpisodeStreams: (
    item: MediaItem,
    season: number,
    episode: number,
    resumePositionSeconds?: number,
  ) => Promise<StreamSource[]>;
  advanceEpisode: () => Promise<boolean>;
  activeStream: StreamSource | null;
  activeChannel: IptvChannel | null;
  addons: InstalledAddon[];
  addonsReady: boolean;
  iptvSnapshot: IptvSnapshot;
  query: string;
  setQuery: (value: string) => void;
  results: MediaItem[];
  settings: AppSettings;
  setSettings: (next: AppSettings) => void;
  updateSettings: (patch: Partial<AppSettings>) => void;
  auth: AuthSession | null;
  cloudLive: CloudLiveStatus;
  traktConnected: boolean;
  mdblistConnected: boolean;
  simklConnected: boolean;
  trackingPreferences: TrackingPreferences;
  updateTrackingPreferences: (
    patch: Partial<TrackingPreferences>,
  ) => Promise<void>;
  deviceCode: TraktDeviceCode | null;
  simklDeviceCode: SimklPinCode | null;
  busy: string;
  toast: string | null;
  setToast: (value: string | null) => void;

  refreshData: (profileIdOverride?: string | null) => Promise<void>;
  // force: fetch the playlists again instead of reusing their stored copies, and say what came out of it.
  refreshIptv: (options?: { force?: boolean }) => Promise<void>;
  loadIptvGuide: (channels: IptvChannel[]) => Promise<void>;
  // Channels whose guide request has finished (with or without data); a missing guide before that means it is still loading.
  iptvGuideSettled: ReadonlySet<string>;
  openDetails: (item: MediaItem) => Promise<void>;
  closeDetails: () => void;
  playStream: (
    stream: StreamSource,
    options?: {
      forceTranscode?: boolean;
      forceRemux?: boolean;
      forceBrowser?: boolean;
      preserveLiveChannel?: boolean;
    },
  ) => void;
  playTrailer: (item: MediaItem) => Promise<void>;
  playChannel: (channel: IptvChannel) => void;
  recordChannelPlayback: (channel: IptvChannel) => void;
  playCatchup: (channel: IptvChannel, program: IptvProgram) => void;
  closePlayer: () => void;
  installAddon: (url: string) => Promise<void>;
  removeAddon: (addon: InstalledAddon) => Promise<void>;
  setAddonsState: (next: InstalledAddon[]) => Promise<void>;
  signIn: (
    email: string,
    password: string,
    mode: "sign-in" | "sign-up",
    navigateToProfiles?: boolean,
  ) => Promise<void>;
  signOut: () => void;
  beginTrakt: () => Promise<void>;
  pollTrakt: () => Promise<void>;
  disconnectTrakt: () => void;
  connectMdblist: (key: string) => Promise<void>;
  disconnectMdblist: () => void;
  beginSimkl: () => Promise<void>;
  pollSimkl: () => Promise<void>;
  disconnectSimkl: () => void;
  // Watchlist list-source switcher (Trakt custom lists / collection).
  loadTraktLists: () => Promise<Array<{ id: string; name: string }>>;
  loadTraktListItems: (source: string) => Promise<MediaItem[]>;
  loadTrackerLibrary: (
    provider: "trakt" | "simkl",
    source: string,
  ) => Promise<MediaItem[]>;
  settingsSyncState: "local" | "saved" | "pending" | "error";
  syncTimestamps: {
    refreshAt: number;
    pullAt: number;
    pushAt: number;
  };
  searchState: "idle" | "loading" | "error";

  toggleWatchlist: (item: MediaItem) => Promise<void>;
  toggleWatched: (
    item: MediaItem,
    seasonNumber?: number | null,
    episodeNumber?: number | null,
    skipSync?: boolean,
  ) => Promise<void>;
  removeFromContinueWatching: (item: MediaItem) => Promise<void>;
  // Manual search of the IPTV playlist's VOD catalogue: the source list's "search your playlist" action, for a title
  // the automatic match missed. A picked entry is linked to the title for this profile on every device.
  canSearchIptvVod: boolean;
  searchIptvVod: (
    query: string,
    isSeries: boolean,
  ) => Promise<IptvVodSearchHit[]>;
  linkIptvVod: (
    item: MediaItem,
    hit: IptvVodSearchHit,
    season?: number | null,
    episode?: number | null,
  ) => Promise<{ saved: boolean; found: number }>;
  activeContextMenu: ContextMenuTarget | null;
  openContextMenu: (target: ContextMenuTarget) => void;
  closeContextMenu: () => void;
}

export interface ContextMenuTarget {
  item?: MediaItem;
  title?: string;
  subtitle?: string;
  isContinueWatching?: boolean;
  position?: { x: number; y: number } | null;
  actions?: Array<{
    id: string;
    label: string;
    icon: React.ReactNode;
    danger?: boolean;
    action: () => void | Promise<void>;
  }>;
}

export const AppContext = createContext<AppStore | null>(null);

export function useApp(): AppStore {
  const store = useContext(AppContext);
  if (!store) throw new Error("useApp must be used within <AppProvider>");
  return store;
}

export function AppProvider({
  children,
  initialView,
  cloudLoginRequired = false,
}: {
  children: React.ReactNode;
  initialView?: AppView;
  cloudLoginRequired?: boolean;
}) {
  const [section, setSection] = useState<NavSection>("home");
  const [settingsSectionRequest, setSettingsSectionRequest] = useState<string | null>(null);
  const clearSettingsSectionRequest = useCallback(() => setSettingsSectionRequest(null), []);
  // Seed Continue Watching + Watchlist synchronously from the last-known lists
  // for the active profile so both are on screen the instant the app renders —
  // without this CW stays blank until the ~120-call Trakt up-next fetch returns,
  // and only appeared after a navigation round-trip remounted the screen.
  const initialProfileId = loadStored<string | null>(ACTIVE_PROFILE_KEY, null);
  const initialAccountId = authClient.session?.userId;
  const initialCw = readCachedList(
    cwCacheKeyFor(initialProfileId, initialAccountId),
  );
  const initialWatchlist = readCachedList(
    watchlistCacheKeyFor(initialProfileId, initialAccountId),
  );
  const [categories, setCategories] = useState<Category[]>(
    initialCw.length
      ? [
          {
            id: "continue_watching",
            title: "Continue Watching",
            items: initialCw,
          },
        ]
      : [],
  );
  const [catalogConfigs, setCatalogConfigs] = useState<CatalogConfig[]>([]);
  // Bumped when the central catalog configuration (lists, extra franchises, overrides) arrives from the backend.
  const [centralConfigVersion, setCentralConfigVersion] = useState(0);
  useEffect(
    () => subscribeCentralConfig(() => setCentralConfigVersion((version) => version + 1)),
    [],
  );
  const [homeServerRows, setHomeServerRows] = useState<Category[]>([]);
  const [continueWatching, setContinueWatching] =
    useState<MediaItem[]>(initialCw);
  const [watchlist, setWatchlist] = useState<MediaItem[]>(initialWatchlist);
  // Where the on-screen CW list came from, so later paints know whether they may
  // replace it: cache seed < fast paint (playback-only) < fresh enriched list.
  const cwSourceRef = useRef<"none" | "seed" | "fast" | "fresh">(
    initialCw.length ? "seed" : "none",
  );
  // The profile key of the LATEST refresh request. In-flight refreshes for a
  // previous profile check this before writing state, so switching profiles can
  // never end with the old profile's rows landing after the new profile's.
  const refreshKeyRef = useRef<string | null>(null);
  const refreshGenerationRef = useRef(0);
  const traktActivityRef = useRef<TraktActivitySnapshot>(null);
  const [watchedKeys, setWatchedKeys] = useState<Set<string>>(() => new Set());
  const [selected, setSelected] = useState<MediaItem | null>(null);
  const [streams, setStreams] = useState<StreamSource[]>([]);
  const [selectedEpisode, setSelectedEpisode] = useState<{
    season: number;
    episode: number;
  } | null>(null);
  const [activeStream, setActiveStream] = useState<StreamSource | null>(null);
  const [activeChannel, setActiveChannel] = useState<IptvChannel | null>(null);
  const playingRef = useRef(false);
  playingRef.current = Boolean(activeStream || activeChannel);
  const [addons, setAddons] = useState<InstalledAddon[]>([]);
  const [addonsReady, setAddonsReady] = useState(false);
  const [iptvSnapshot, setIptvSnapshot] = useState<IptvSnapshot>(emptyIptv);
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<MediaItem[]>([]);
  const [searchState, setSearchState] = useState<"idle" | "loading" | "error">(
    "idle",
  );
  const [settingsSyncState, setSettingsSyncState] = useState<
    "local" | "saved" | "pending" | "error"
  >("local");
  const [syncTimestamps, setSyncTimestamps] = useState<SyncTimestamps>(() =>
    loadStored<SyncTimestamps>(syncTimestampsKey(), {
      refreshAt: 0,
      pullAt: 0,
      pushAt: 0,
    }),
  );
  const markSyncTimestamp = useCallback((field: keyof SyncTimestamps) => {
    const next = {
      ...syncTimestampsRef.current,
      [field]: Date.now(),
    };
    syncTimestampsRef.current = next;
    setSyncTimestamps(next);
    saveStored(syncTimestampsKey(), next);
  }, []);
  const syncTimestampsRef = useRef(syncTimestamps);
  const [settings, setSettings] = useState<AppSettings>(() => {
    const stored = loadStored<AppSettings>(settingsKey, defaultSettings);
    const storedLanguage = stored as AppSettings & {
      userSelectedLanguage?: boolean;
    };
    return {
      ...defaultSettings,
      ...stored,
      accentColor: normalizeAccentName(stored.accentColor),
      uiLanguage:
        storedLanguage.userSelectedLanguage === true &&
        stored.uiLanguage === "en"
          ? "en"
          : "de",
      language: stored.uiLanguage === "en" ? "en-US" : "de-DE",
      iptvPlaylists: loadPlaylists(),
      catalogs: mergeCatalogs(stored.catalogs, stored.hiddenCatalogIds),
    };
  });
  const [auth, setAuth] = useState(() => authClient.session);
  const [cloudLive, setCloudLive] = useState<CloudLiveStatus>("connecting");
  const [traktConnected, setTraktConnected] = useState(
    () => traktClient.isConnected,
  );
  const [mdblistConnected, setMdblistConnected] = useState(
    () => mdblistClient.isConnected,
  );
  const [simklConnected, setSimklConnected] = useState(
    () => simklClient.isConnected,
  );
  const [deviceCode, setDeviceCode] = useState<TraktDeviceCode | null>(null);
  const [simklDeviceCode, setSimklDeviceCode] = useState<SimklPinCode | null>(
    null,
  );

  useEffect(() => {
    return authClient.onSessionChange((session) => {
      setAuth(session);
      setCloudLive("connecting");
      if (!session) {
        setCloudProfilesHydrated(true);
        setContinueWatching([]);
        setWatchlist([]);
        setView("login");
      }
    });
  }, []);
  const [busy, setBusy] = useState("Loading StreamNet");
  const [toast, setToast] = useState<string | null>(null);
  const [cloudProfilesHydrated, setCloudProfilesHydrated] = useState(
    () => !authClient.session,
  );
  const refreshInFlightRef = useRef<{
    key: string;
    promise: Promise<void>;
  } | null>(null);
  const iptvGuideInFlightRef = useRef(new Set<string>());
  const [guideSettledState, setGuideSettledState] = useState<{
    scope: string;
    ids: ReadonlySet<string>;
  }>({ scope: "", ids: new Set() });
  // Snapshot of the settings last known to match the cloud, so the autosave
  // effect can skip pushing settings that just CAME from the cloud (an echo
  // write every app boot = a wasted account-sync-push per user per session).
  const lastSyncedSettingsRef = useRef<string | null>(null);
  const lastSettingsUploadAtRef = useRef(0);
  const sourceGeneration = useRef(0);
  // Saved position of the episode picked in the details list, so playing it continues there.
  const episodeResumeRef = useRef<{
    season: number;
    episode: number;
    seconds: number;
  } | null>(null);
  const playbackGeneration = useRef(0);
  const playbackPreparation = useRef<AbortController | null>(null);
  const ownedPlayback = useRef<{
    stream: StreamSource;
    settings: AppSettings;
  } | null>(null);
  const stopOwnedPlayback = useCallback(() => {
    const owned = ownedPlayback.current;
    ownedPlayback.current = null;
    if (owned)
      void reportHomeServerPlayback(owned.stream, owned.settings, "stop").catch(
        () => undefined,
      );
  }, []);
  const iptvRefresh = useRef<{ key: string; promise: Promise<void> } | null>(
    null,
  );
  const guideRetryAfter = useRef(new Map<string, number>());

  const [profiles, setProfiles] = useState<Profile[]>(() => {
    // Don't surface a previous account's cached profiles when a different account
    // is signed in on this browser — start clean and let the cloud pull fill in.
    const stored = localProfilesMatchAccount()
      ? loadStored<Profile[]>(PROFILES_KEY, [])
      : [];
    return stored.length
      ? stored
      : [makeProfile("Profile 1", automaticProfileColor(), 0)];
  });
  const [activeProfileId, setActiveProfileId] = useState<string | null>(() =>
    localProfilesMatchAccount()
      ? loadStored<string | null>(ACTIVE_PROFILE_KEY, null)
      : null,
  );
  const activeProfileIdRef = useRef(activeProfileId);
  activeProfileIdRef.current = activeProfileId;
  useEffect(
    () => () => {
      playbackPreparation.current?.abort();
      stopOwnedPlayback();
    },
    [activeProfileId, auth?.userId, stopOwnedPlayback],
  );
  const [trackingPreferences, setTrackingPreferences] =
    useState<TrackingPreferences>(() =>
      loadTrackingPreferences(activeProfileId),
    );
  // Hydrate cached custom-avatar images synchronously so profile tiles paint the
  // real avatar on first render instead of flashing the letter fallback.
  const [avatarImages, setAvatarImagesState] = useState<Record<string, string>>(
    () => loadStored<Record<string, string>>(AVATAR_IMAGES_KEY, {}),
  );
  const setAvatarImages = useCallback((next: Record<string, string>) => {
    setAvatarImagesState(next);
    saveStored(AVATAR_IMAGES_KEY, next);
  }, []);
  const [manageMode, setManageMode] = useState(false);
  const [view, setView] = useState<AppView>(() => {
    if (initialView) return initialView;
    if (!authClient.session) return "login";
    const stored = loadStored<Profile[]>(PROFILES_KEY, []);
    const activeId = loadStored<string | null>(ACTIVE_PROFILE_KEY, null);
    const skip = loadStored<AppSettings>(
      settingsKey,
      defaultSettings,
    ).skipProfileSelection;
    if (
      skip &&
      activeId &&
      stored.some((p) => p.id === activeId && !p.isLocked)
    )
      return "app";
    return "profiles";
  });

  const activeProfile = profiles.find((p) => p.id === activeProfileId) ?? null;
  useEffect(() => startWebPresence(authClient, activeProfileId), [auth?.userId, activeProfileId]);

  const [heroPreview, setHeroPreview] = useState<MediaItem | null>(null);
  const hero =
    heroPreview ?? continueWatching[0] ?? categories[0]?.items[0] ?? null;

  // Refs so stable callbacks always read the latest values without re-creating.
  const addonsRef = useRef(addons);
  useEffect(() => {
    addonsRef.current = addons;
  }, [addons]);

  const settingsRef = useRef(settings);
  useEffect(() => {
    settingsRef.current = settings;
  }, [settings]);

  useEffect(() => {
    const effectiveCatalogs = mergeCatalogs(
      settings.catalogs,
      settings.hiddenCatalogIds,
    );
    const enabledIds = new Set(
      effectiveCatalogs
        .filter((catalog) => catalog.enabled)
        .map((catalog) => catalog.id),
    );
    setCatalogConfigs(
      effectiveCatalogs.filter((catalog) => {
        if (!catalog.enabled || catalog.sourceType === "home-server") {
          return false;
        }
        const kind = String(catalog.kind ?? "").toUpperCase();
        if (kind !== "COLLECTION") return true;
        const railId = collectionRailIdForGroup(catalog.collectionGroup);
        return !railId || enabledIds.has(railId);
      }),
    );
  }, [settings.catalogs, settings.hiddenCatalogIds, centralConfigVersion]);

  useEffect(() => {
    let cancelled = false;
    const effectiveCatalogs = mergeCatalogs(
      settings.catalogs,
      settings.hiddenCatalogIds,
    );
    void loadHomeServerRows(
      settings.homeServers,
      settings.hiddenHomeServerCatalogIds,
      effectiveCatalogs,
    )
      .then((rows) => {
        if (!cancelled) setHomeServerRows(rows);
      })
      .catch(() => {
        if (!cancelled) setHomeServerRows([]);
      });
    return () => {
      cancelled = true;
    };
  }, [
    settings.catalogs,
    settings.hiddenCatalogIds,
    settings.hiddenHomeServerCatalogIds,
    settings.homeServers,
  ]);

  const deviceCodeRef = useRef(deviceCode);
  useEffect(() => {
    deviceCodeRef.current = deviceCode;
  }, [deviceCode]);

  const simklDeviceCodeRef = useRef(simklDeviceCode);
  useEffect(() => {
    simklDeviceCodeRef.current = simklDeviceCode;
  }, [simklDeviceCode]);

  const persistAddons = useCallback(
    async (next: InstalledAddon[], options: { removedIds?: string[] } = {}) => {
      const normalized = normalizeAddons(next);
      setAddons(normalized);
      saveLocalAddons(normalized);
      // Cloud writes are union-based; a removal must be an explicit id list so the
      // shared library can never be shrunk by a stale/partial in-memory view.
      await saveCloudAddons(authClient, normalized, activeProfileId, {
        removedIds: options.removedIds,
      }).catch(() => undefined);
    },
    [activeProfileId],
  );

  const refreshData = useCallback(
    (profileIdOverride?: string | null, background = false) => {
      const profileId = profileIdOverride ?? activeProfileId;
      const accountId = authClient.session?.userId;
      const key = `${accountId ?? "local"}:${profileId ?? "no-profile"}`;
      refreshKeyRef.current = key;
      const existing = refreshInFlightRef.current;
      if (existing?.key === key) return existing.promise;
      const generation = ++refreshGenerationRef.current;
      const isCurrent = () =>
        refreshGenerationRef.current === generation &&
        refreshKeyRef.current === key &&
        activeProfileIdRef.current === profileId &&
        authClient.session?.userId === accountId;
      traktClient.setProfile(profileId);
      mdblistClient.setProfile(profileId);
      simklClient.setProfile(profileId);
      setTrackingPreferences(loadTrackingPreferences(profileId));
      setTraktConnected(traktClient.isConnected);
      setMdblistConnected(mdblistClient.isConnected);
      setSimklConnected(simklClient.isConnected);
      // Capture the version BEFORE history reads; otherwise a watch arriving mid-
      // refresh could be acknowledged without ever fetching that updated history.
      const activityRead = readsFrom("continueWatching", "trakt")
        ? traktClient.continueWatchingActivity().catch(() => null)
        : Promise.resolve(null);
      const run = (async () => {
        const currentSettings = settingsRef.current;
        if (!background) {
          setAddonsReady(false);
          setBusy("Syncing catalogs");
        }
        // Paint Continue Watching instantly from the last known list for this
        // profile — the fresh Trakt fetch replaces it seconds later. Without
        // this the rail sits empty while up to ~17 Trakt calls round-trip.
        const cwCacheKey = cwCacheKeyFor(profileId, accountId);
        const watchlistCacheKey = watchlistCacheKeyFor(profileId, accountId);
        try {
          const cachedCw = readCachedList(cwCacheKey);
          if (cachedCw.length && cwSourceRef.current === "none") {
            cwSourceRef.current = "seed";
            setContinueWatching(cachedCw);
            setCategories((current) =>
              current.some((c) => c.id === "continue_watching")
                ? current
                : [
                    {
                      id: "continue_watching",
                      title: "Continue Watching",
                      items: cachedCw,
                    },
                    ...current,
                  ],
            );
          }
          // Same instant-paint for the watchlist grid — without this it sits blank
          // until ~15 Trakt calls round-trip.
          const cachedWatchlist = readCachedList(watchlistCacheKey);
          if (cachedWatchlist.length) {
            setWatchlist((current) =>
              current.length ? current : cachedWatchlist,
            );
          }
        } catch {
          // Cache read must never block the refresh.
        }
        try {
          const localAddons = loadLocalAddons();
          await flushCloudPayloadOutbox(authClient).catch(() =>
            setSettingsSyncState("error"),
          );
          await flushSettingsOutbox(authClient).catch(() =>
            setSettingsSyncState("error"),
          );
          const cloud =
            authClient.session && !hasPendingSettings(authClient, profileId)
              ? await pullCloudPayload(authClient, profileId).catch(() => null)
              : null;
          if (cloud) markSyncTimestamp("pullAt");
          let effectiveSettings = currentSettings;
          if (authClient.session && profileId) {
            const cloudTracking = await pullCloudTrackingSelection(
              authClient,
              profileId,
            ).catch(() => null);
            if (!isCurrent()) return;
            if (cloudTracking) {
              if (!cloudTracking.hasCloudState) {
                const localPreferences = loadTrackingPreferences(profileId);
                const localTracking =
                  traktClient.token || simklClient.token || mdblistClient.key
                    ? {
                        provider: traktClient.token
                          ? ("TRAKT" as const)
                          : simklClient.token
                            ? ("SIMKL" as const)
                            : ("MDBLIST" as const),
                        traktToken: traktClient.token,
                        mdbListApiKey: mdblistClient.key,
                        simklToken: simklClient.token,
                        trackingPreferences: localPreferences,
                      }
                    : null;
                if (localTracking) {
                  await saveCloudTrackingSelection(
                    authClient,
                    profileId,
                    localTracking,
                  ).catch(() => undefined);
                  if (!isCurrent()) return;
                }
              } else {
                traktClient.setToken(cloudTracking.traktToken);
                simklClient.setToken(cloudTracking.simklToken);
                mdblistClient.setKey(cloudTracking.mdbListApiKey);
                const preferences =
                  cloudTracking.trackingPreferences ??
                  defaultTrackingPreferences();
                saveTrackingPreferences(profileId, preferences);
                setTrackingPreferences(preferences);
              }
              setTraktConnected(traktClient.isConnected);
              setSimklConnected(simklClient.isConnected);
              setMdblistConnected(mdblistClient.isConnected);
            }
          }
          if (!isCurrent()) return;
          // A user can edit favorites while the cloud/tracker requests above are
          // in flight. Do not replace those edits with the earlier cloud response.
          const settingsChangedDuringPull =
            settingsRef.current !== currentSettings ||
            hasPendingSettings(authClient, profileId);
          if (cloud?.settings && !settingsChangedDuringPull) {
            effectiveSettings = {
              ...defaultSettings,
              ...currentSettings,
              ...cloud.settings,
              catalogs: mergeCatalogs(
                cloud.settings?.catalogs ?? currentSettings.catalogs,
                cloud.settings?.hiddenCatalogIds ??
                  currentSettings.hiddenCatalogIds,
              ),
              iptvPlaylists:
                cloud.settings?.iptvPlaylists ?? currentSettings.iptvPlaylists,
              favoriteChannelIds:
                cloud.settings?.favoriteChannelIds ??
                currentSettings.favoriteChannelIds,
              iptvTvSession:
                cloud.settings?.iptvTvSession ?? currentSettings.iptvTvSession,
              favoriteGroupIds:
                cloud.settings?.favoriteGroupIds ??
                currentSettings.favoriteGroupIds,
              hiddenGroupIds:
                cloud.settings?.hiddenGroupIds ??
                currentSettings.hiddenGroupIds,
              lockedIptvGroupIds:
                cloud.settings?.lockedIptvGroupIds ??
                currentSettings.lockedIptvGroupIds,
              groupOrder:
                cloud.settings?.groupOrder ?? currentSettings.groupOrder,
              hiddenChannelIds:
                cloud.settings?.hiddenChannelIds ??
                currentSettings.hiddenChannelIds,
              channelOrder:
                cloud.settings?.channelOrder ?? currentSettings.channelOrder,
            };
            if (!sameSettings(settingsRef.current, effectiveSettings))
              setSettings(effectiveSettings);
            // Record what we just synced FROM the cloud (same shape the autosave
            // effect compares against) so it doesn't push it straight back.
            lastSyncedSettingsRef.current = JSON.stringify({
              settings: effectiveSettings,
              activeProfileId: profileId,
            });
            savePlaylists(effectiveSettings.iptvPlaylists);
          } else if (settingsChangedDuringPull) {
            effectiveSettings = settingsRef.current;
          }
          // Addon-wipe protection. Prefer cloud, fall back to local, but NEVER let a
          // failed/empty pull replace a non-empty list. A null `cloud` means the pull
          // errored (Cloudflare-challenged the request, offline, etc.) — treat that as
          // "keep what we have", not "the library is empty".
          const cloudAddons = normalizeAddons(cloud?.addons ?? []);
          const localNormalized = normalizeAddons(localAddons);
          const currentAddons = normalizeAddons(addonsRef.current);
          const source = cloudAddons.length
            ? cloudAddons
            : localNormalized.length
              ? localNormalized
              : currentAddons;
          // If the pull explicitly returned an EMPTY cloud list but we still hold
          // addons locally, the cloud is stale/partial — self-heal by pushing our
          // list back up instead of wiping.
          const cloudReturnedEmpty = cloud !== null && cloudAddons.length === 0;
          const addonState = source.map((addon) =>
            withAddonEnabled(
              addon,
              !effectiveSettings.disabledAddonIds.includes(addon.id) &&
                addon.enabled !== false,
            ),
          );
          setAddons(addonState);
          setAddonsReady(true);
          // Only persist locally when we actually have addons — an empty list can't
          // overwrite a good one.
          if (addonState.length) saveLocalAddons(addonState);
          if (cloudReturnedEmpty && source.length && authClient.session) {
            void saveCloudAddons(authClient, source, profileId).catch(
              () => undefined,
            );
          }

          const effectiveCatalogs = mergeCatalogs(
            effectiveSettings.catalogs,
            effectiveSettings.hiddenCatalogIds,
          );
          setCatalogConfigs(
            effectiveCatalogs.filter(
              (catalog) =>
                catalog.enabled && catalog.sourceType !== "home-server",
            ),
          );

          const client = syncClient();
          const traktReady = client.isConnected;
          const activitySignature = continueWatchingActivitySignature(
            await activityRead,
          );
          if (!isCurrent()) return;
          const readFailures = new Set<string>();
          const failedRead = (feature: string) => {
            readFailures.add(feature);
            return [];
          };
          const watchedMoviesRead = traktReady
            ? client.watched("movies").catch(() => failedRead("watched-movies"))
            : Promise.resolve([]);
          const watchedShowsRead = traktReady
            ? client.watched("shows").catch(() => failedRead("watched-shows"))
            : Promise.resolve([]);
          const cwUsesTrakt = readsFrom("continueWatching", "trakt");
          const cwOnlyTrakt =
            cwUsesTrakt &&
            !readsFrom("continueWatching", "simkl") &&
            !readsFrom("continueWatching", "mdblist");
          const sameHistorySources = sameTrackingSources(
            "watched",
            "continueWatching",
          );
          // Reconcile each successful history read before progress, watchlist or artwork requests finish.
          const readCwHistory = (
            type: "movies" | "shows",
            shared: Promise<unknown[]>,
          ) => {
            const read = sameHistorySources
              ? shared.then((rows) => {
                  if (readFailures.has(`watched-${type}`))
                    readFailures.add(`cw-${type}`);
                  return rows;
                })
              : client
                  .watched(type, "continueWatching")
                  .catch(() => failedRead(`cw-${type}`));
            return read.then((rows) => {
              if (!isCurrent()) return rows;
              const completions = completionTimes(
                type === "movies" ? rows : [],
                type === "shows" ? rows : [],
              );
              if (!completions.size) return rows;
              setContinueWatching((current) =>
                pruneCompletedResume(current, completions),
              );
              setCategories((current) =>
                current.flatMap((category) => {
                  if (category.id !== "continue_watching") return [category];
                  const items = pruneCompletedResume(
                    category.items,
                    completions,
                  );
                  return items.length
                    ? [
                        items === category.items
                          ? category
                          : { ...category, items },
                      ]
                    : [];
                }),
              );
              const cached = readCachedList(cwCacheKey);
              const pruned = pruneCompletedResume(cached, completions);
              if (pruned !== cached) {
                if (pruned.length) saveCachedList(cwCacheKey, pruned, 20);
                else removeStored(cwCacheKey);
              }
              return rows;
            });
          };
          const cwMoviesRead = traktReady
            ? readCwHistory("movies", watchedMoviesRead)
            : Promise.resolve([]);
          const cwShowsRead = traktReady
            ? readCwHistory("shows", watchedShowsRead)
            : Promise.resolve([]);
          // Per-show progress specifically needs Trakt history, even when both trackers supply CW.
          const cwTraktShowsRead = !cwUsesTrakt
            ? Promise.resolve([])
            : cwOnlyTrakt
              ? cwShowsRead
              : traktClient
                  .watched("shows")
                  .catch(() => failedRead("cw-watched"));
          const watchlistReady = ["trakt", "simkl", "mdblist"].some(
            (provider) =>
              readsFrom("watchlist", provider as "trakt" | "simkl" | "mdblist"),
          );
          const [
            historyRows,
            traktRows,
            playbackRows,
            watchedMoviesRows,
            watchedShowsRows,
            cloudWatchlistRows,
            homeServerWatchlistRows,
            cloudWatchedState,
            cloudDismissals,
            hiddenShowIds,
            cwMovies,
            cwShows,
          ] = await Promise.all([
            authClient.session
              ? getContinueWatching(authClient, profileId, addonState).catch(
                  () => [],
                )
              : Promise.resolve([]),
            traktReady
              ? client.watchlist().catch(() => failedRead("watchlist"))
              : Promise.resolve([]),
            traktReady
              ? client.playback().catch(() => failedRead("playback"))
              : Promise.resolve([]),
            watchedMoviesRead,
            watchedShowsRead,
            authClient.session
              ? pullCloudWatchlist(authClient, profileId).catch(() => [])
              : Promise.resolve([]),
            loadHomeServerWatchlistItems(effectiveSettings.homeServers).catch(
              () => [],
            ),
            authClient.session
              ? pullCloudWatchedState(authClient, profileId ?? "default").catch(
                  () => ({
                    keys: new Set<string>(),
                    activityAt: new Map<string, number>(),
                    removedAt: new Map<string, number>(),
                  }),
                )
              : Promise.resolve({
                  keys: new Set<string>(),
                  activityAt: new Map<string, number>(),
                  removedAt: new Map<string, number>(),
                }),
            authClient.session
              ? pullCloudContinueWatchingDismissals(
                  authClient,
                  profileId,
                ).catch(() => new Map<string, number>())
              : Promise.resolve(new Map<string, number>()),
            // Only Trakt has a hidden-from-progress concept; MDBList reads return an
            // empty set so the filters below are no-ops for it.
            readsFrom("continueWatching", "trakt")
              ? traktClient
                  .hiddenProgressShowIds()
                  .catch(() => new Set<number>())
              : Promise.resolve(new Set<number>()),
            cwMoviesRead,
            cwShowsRead,
          ]);
          if (!isCurrent()) return;
          const cwCompletions = completionTimes(cwMovies, cwShows);
          const cwWatchedKeys = traktWatchedKeys(cwMovies, cwShows);

          // Shows dropped on Trakt ("hide from progress") must not resurface here —
          // Trakt omits them from Up Next, so both the playback and up-next paths
          // filter them out.
          const isHiddenShow = (item: MediaItem) =>
            item.mediaType === "tv" &&
            typeof item.traktId === "number" &&
            hiddenShowIds.has(item.traktId);
          const isDismissed = (item: MediaItem) => {
            const showKey =
              item.mediaType === "movie" ? `movie:${item.id}` : `tv:${item.id}`;
            const exactKey =
              item.mediaType === "tv" &&
              item.seasonNumber != null &&
              item.episodeNumber != null
                ? `${showKey}:${item.seasonNumber}:${item.episodeNumber}`
                : showKey;
            const dismissedAt = Math.max(
              cloudDismissals.get(showKey) ?? 0,
              cloudDismissals.get(exactKey) ?? 0,
            );
            return dismissedAt > 0 && (item.activityAt ?? 0) <= dismissedAt;
          };
          const pruneCloudDismissals = (items: MediaItem[]) =>
            filterDismissedContinueWatching(items, cloudDismissals);
          setContinueWatching((current) => pruneCloudDismissals(current));
          setCategories((current) =>
            current.flatMap((category) => {
              if (category.id !== "continue_watching") return [category];
              const items = pruneCloudDismissals(category.items);
              return items.length
                ? [items === category.items ? category : { ...category, items }]
                : [];
            }),
          );
          const cachedAfterDismissals = pruneCloudDismissals(
            readCachedList(cwCacheKey),
          );
          if (cachedAfterDismissals.length) {
            saveCachedList(cwCacheKey, cachedAfterDismissals, 20);
          } else {
            removeStored(cwCacheKey);
          }
          const cloudCw = historyRows.map(historyToItem);
          const activeCloudResumeKeys = new Set(
            cloudCw
              .map((item) => mediaWatchKey(item))
              .filter((key): key is string => Boolean(key)),
          );
          const traktPlaybackCw = playbackRows
            .map(traktPlaybackToMedia)
            .filter(isPausedContinueWatchingItem)
            .filter((item) => !isHiddenShow(item) && !isDismissed(item));

          // ── Fast paint ─────────────────────────────────────────────────────────
          // The cloud watchlist + cloud/playback CW are already available now (the
          // cloud pull is ~400ms). Paint them immediately so both rails appear in
          // ~1s, WITHOUT waiting on loadTraktUpNext (~120 per-show progress calls)
          // or the per-item TMDB hydration below. The richer Trakt up-next data
          // enriches CW a moment later.
          const fastWatchlistSource = mergeWatchlistItems(
            traktRows.map(traktItemToMedia),
            cloudWatchlistRows,
            homeServerWatchlistRows,
          );
          // A saved home-server title is an additive import into the StreamNet
          // profile list. Removing it on Plex/Jellyfin/Emby never deletes the
          // user's Cloud copy; removing it in StreamNet remains explicit.
          void hydrateTraktItems(homeServerWatchlistRows)
            .then(async (hydratedHomeItems) => {
              if (!isCurrent()) return;
              const importable = hydratedHomeItems.filter(
                (item) => item.id > 0,
              );
              const importedWatchlist = mergeWatchlistItems(
                cloudWatchlistRows,
                importable,
              );
              const cloudKeys = new Set(
                cloudWatchlistRows.map(
                  (item) => `${item.mediaType}:${item.id}`,
                ),
              );
              if (
                importable.some(
                  (item) => !cloudKeys.has(`${item.mediaType}:${item.id}`),
                ) &&
                authClient.session
              ) {
                await saveCloudWatchlist(
                  authClient,
                  importedWatchlist,
                  profileId,
                ).catch(() => undefined);
              }
            })
            .catch(() => undefined);
          if (fastWatchlistSource.length) {
            void hydrateTraktItems(fastWatchlistSource)
              .then((hydrated) => {
                if (hydrated.length && isCurrent()) {
                  setWatchlist((current) =>
                    current.length ? current : hydrated,
                  );
                  saveCachedList(watchlistCacheKey, hydrated, 60);
                }
              })
              .catch(() => undefined);
          }
          // Dedupe the fast paint at SHOW level, not per episode: the same series
          // can sit at a different episode in Trakt playback than in the local cloud
          // resume (you watched on another device), and dedupeMedia keys on the
          // episode subtitle — which rendered that series twice until the enriched
          // pass tidied up. Trakt playback is the newer truth, so it wins.
          const fastCw = dedupeContinueWatchingShows(
            pruneCompletedResume(
              [
                ...traktPlaybackCw,
                ...cloudCw.filter(
                  (item) =>
                    isPausedContinueWatchingItem(item) &&
                    !isHiddenShow(item) &&
                    !isDismissed(item),
                ),
              ],
              cwCompletions,
              activeCloudResumeKeys,
            ),
            activeCloudResumeKeys,
          ).sort((a, b) => (b.activityAt ?? 0) - (a.activityAt ?? 0));
          if (fastCw.length) {
            void hydrateContinueWatchingItems(fastCw, settings.language)
              .then((hydrated) => {
                // Only fill an empty rail: replacing a seeded cache list with this
                // playback-only list would visibly shrink the rail for a few seconds
                // until the enriched list lands.
                if (!isCurrent() || cwSourceRef.current !== "none") return;
                cwSourceRef.current = "fast";
                setContinueWatching(hydrated);
                setCategories((current) =>
                  current.some((c) => c.id === "continue_watching")
                    ? current
                    : [
                        {
                          id: "continue_watching",
                          title: "Continue Watching",
                          items: hydrated,
                        },
                        ...current,
                      ],
                );
                // First visit on a device (no cache yet): persist this list so the
                // NEXT open paints instantly even if this session ends before the
                // enriched pipeline (which normally owns the cache) completes. Never
                // overwrite an existing richer cache with this playback-only list.
                if (!readCachedList(cwCacheKey).length) {
                  saveCachedList(cwCacheKey, hydrated, 20);
                }
              })
              .catch(() => undefined);
          }
          // ───────────────────────────────────────────────────────────────────────

          const cwTraktShows = await cwTraktShowsRead;
          const upNext = cwUsesTrakt
            ? await loadTraktUpNext(
                cwTraktShows,
                effectiveSettings.includeSpecials,
                hiddenShowIds,
                isCurrent,
              ).catch(() => ({
                items: [] as MediaItem[],
                fetchFailures: 1,
                watchedKeys: new Set<string>(),
              }))
            : {
                items: [] as MediaItem[],
                fetchFailures: 0,
                watchedKeys: new Set<string>(),
              };
          const upNextRows = upNext.items;
          const watchedKeys = new Set([
            ...traktWatchedKeys(watchedMoviesRows, watchedShowsRows),
            ...cloudWatchedState.keys,
            ...(upNext.watchedKeys ?? []),
          ]);
          const trackerCompletions = completionTimes(
            watchedMoviesRows,
            watchedShowsRows,
          );
          cloudWatchedState.removedAt.forEach((removedAt, key) => {
            if (removedAt < (trackerCompletions.get(key) ?? 0)) return;
            watchedKeys.delete(key);
            if (key.startsWith("tv:")) {
              const showKey = key.split(":").slice(0, 2).join(":");
              const showWatchedAt = Math.max(
                0,
                ...watchedShowsRows
                  .filter(
                    (row) =>
                      (row as { show?: { ids?: { tmdb?: number } } }).show?.ids
                        ?.tmdb === Number(key.split(":")[1]),
                  )
                  .map(traktActivityTime),
              );
              if (removedAt >= showWatchedAt) watchedKeys.delete(showKey);
            }
          });

          // Build the two Android-compatible Recently Watched rails from the
          // provider rows plus cloud-synced watched keys. Cloud keys are enough
          // to recover local-only Android history even when Trakt is disabled.
          const watchedSeeds = new Map<string, MediaItem>();
          const addWatchedSeed = (item: MediaItem) => {
            if (item.id > 0) {
              const key = `${item.mediaType}:${item.id}`;
              const previous = watchedSeeds.get(key);
              watchedSeeds.set(key, {
                ...previous,
                ...item,
                title: previous?.title ?? item.title,
                activityAt: Math.max(
                  previous?.activityAt ?? 0,
                  item.activityAt ?? 0,
                ),
                isWatched: true,
              });
            }
          };
          watchedMoviesRows.forEach(
            (row) =>
              watchedKeys.has(`movie:${traktWatchedToMedia(row).id}`) &&
              addWatchedSeed(traktWatchedToMedia(row)),
          );
          watchedShowsRows.forEach((row) =>
            addWatchedSeed(traktWatchedToMedia(row)),
          );
          cloudWatchedState.keys.forEach((key) => {
            const [type, rawId] = key.split(":");
            const id = Number(rawId);
            if ((type === "movie" || type === "tv") && Number.isFinite(id)) {
              addWatchedSeed({
                id,
                title: `${type === "movie" ? "Movie" : "Series"} ${id}`,
                mediaType: type === "movie" ? "movie" : "tv",
                activityAt: cloudWatchedState.activityAt.get(key) ?? 0,
              });
            }
          });
          const watchedSeedItems = ["movie", "tv"].flatMap((type) =>
            [...watchedSeeds.values()]
              .filter(
                (item) =>
                  item.mediaType === type &&
                  (type === "movie"
                    ? watchedKeys.has(`movie:${item.id}`)
                    : [...watchedKeys].some(
                        (key) =>
                          key === `tv:${item.id}` ||
                          key.startsWith(`tv:${item.id}:`),
                      )),
              )
              .sort(
                (left, right) =>
                  (right.activityAt ?? 0) - (left.activityAt ?? 0),
              )
              .slice(0, 20),
          );
          const watchedRailItems = await hydrateTraktItems(watchedSeedItems);
          if (isCurrent()) {
            const movies = watchedRailItems
              .filter((item) => item.mediaType === "movie")
              .slice(0, 20);
            const series = watchedRailItems
              .filter((item) => item.mediaType === "tv")
              .slice(0, 20);
            setCategories((current) => {
              const withoutRecent = current.filter(
                (category) =>
                  category.id !== "recently_watched_movies" &&
                  category.id !== "recently_watched_series",
              );
              return [
                ...(movies.length
                  ? [
                      {
                        id: "recently_watched_movies",
                        title: "Recently Watched Movies",
                        items: movies,
                      },
                    ]
                  : []),
                ...(series.length
                  ? [
                      {
                        id: "recently_watched_series",
                        title: "Recently Watched Series",
                        items: series,
                      },
                    ]
                  : []),
                ...withoutRecent,
              ];
            });
          }
          // Cloud watched flags may be older than a provider's reset/progress response.
          // Keep those flags for badges, but do not let them veto tracker Continue Watching.
          const traktCw = mergeTraktWithLocalResume(
            mergeTrackerContinueWatching(
              traktPlaybackCw,
              upNextRows,
              cwWatchedKeys,
              cwCompletions,
            ),
            // Cloud resumes are device-originated playback state, so retain
            // active entries even when Trakt is also connected. Dismissals
            // and completion filters below still remove stale records.
            cloudCw,
            activeCloudResumeKeys,
          );
          if (isCurrent()) {
            const movieReadFailed = readFailures.has("watched-movies");
            const showReadFailed = readFailures.has("watched-shows");
            setWatchedKeys((current) => {
              const next = new Set(watchedKeys);
              if (movieReadFailed) {
                current.forEach((key) => {
                  if (key.startsWith("movie:")) next.add(key);
                });
              }
              if (showReadFailed) {
                current.forEach((key) => {
                  if (key.startsWith("tv:")) next.add(key);
                });
              }
              return next;
            });
          }
          const cwBase = includeIptvContinueWatching(
            traktReady ? traktCw : cloudCw.filter(isPausedContinueWatchingItem),
            cloudCw.filter((item) => !isHiddenShow(item) && !isDismissed(item)),
          );
          // Order newest-activity-first across playback + up-next (matches the app's
          // updatedAt-descending sort) so the row leads with what you last watched.
          const cwSorted = dedupeMedia(cwBase)
            .filter((item) => !isDismissed(item))
            .sort((a, b) => (b.activityAt ?? 0) - (a.activityAt ?? 0));
          const cw = await hydrateContinueWatchingItems(
            preserveActiveCloudResumes(
              filterWatchedContinueWatching(
                cwSorted,
                traktReady ? cwWatchedKeys : watchedKeys,
                addonState,
                traktReady ? cwCompletions : undefined,
                activeCloudResumeKeys,
              ),
              cloudCw.filter((item) => {
                const hasSavedResume =
                  (item.progress ?? 0) > 0 ||
                  (item.resumePositionSeconds ?? 0) > 0;
                return (
                  hasSavedResume &&
                  (item.progress ?? 0) < 90 &&
                  !isHiddenShow(item) &&
                  !isDismissed(item) &&
                  !isLiveStreamOrSportsItem(item, addonState)
                );
              }),
              activeCloudResumeKeys,
            ),
            settings.language,
          );
          const cloudResumeFallback = await hydrateContinueWatchingItems(
            cloudCw.filter((item) => {
              const hasSavedResume =
                (item.progress ?? 0) > 0 ||
                (item.resumePositionSeconds ?? 0) > 0;
              return (
                hasSavedResume &&
                (item.progress ?? 0) < 90 &&
                !isHiddenShow(item) &&
                !isDismissed(item) &&
                !isLiveStreamOrSportsItem(item, addonState)
              );
            }),
            settings.language,
          );
          const finalCw = dedupeContinueWatchingShows(
            [...cw, ...cloudResumeFallback],
            activeCloudResumeKeys,
          );
          // Trakt outage guard: when Trakt is connected but every read came back
          // empty, the calls were blocked (Cloudflare challenges the CORS
          // preflight intermittently, especially on VPN/datacenter IPs) — keep
          // showing the cached rail instead of wiping it with an empty list.
          const traktOutage =
            readFailures.has("playback") ||
            readFailures.has("cw-watched") ||
            readFailures.has("cw-movies") ||
            readFailures.has("cw-shows");
          if (
            !traktOutage &&
            upNext.fetchFailures === 0 &&
            isCurrent() &&
            activitySignature
          ) {
            traktActivityRef.current = {
              key: `${accountId ?? "local"}:${profileId}`,
              signature: activitySignature,
            };
          }
          // Enriched CW (adds Trakt up-next episodes) replaces the fast paint. When
          // the fresh list is non-empty we swap it in. An empty result with Trakt
          // connected and reads healthy means the rail is GENUINELY empty — clear it
          // and its cache so a finished library can't resurrect a stale rail. During
          // an outage (all reads empty) we keep whatever is painted.
          if (!traktOutage && isCurrent()) {
            const reconcile = (current: MediaItem[]) =>
              upNext.fetchFailures > 0
                ? mergePartialContinueWatching(
                    finalCw,
                    current.filter(
                      (item) => !isHiddenShow(item) && !isDismissed(item),
                    ),
                    cwCompletions,
                  )
                : finalCw;
            if (finalCw.length) {
              cwSourceRef.current = "fresh";
              setContinueWatching(reconcile);
              saveCachedList(
                cwCacheKey,
                reconcile(readCachedList(cwCacheKey)),
                20,
              );
              setCategories((current) => {
                const others = current.filter(
                  (c) => c.id !== "continue_watching",
                );
                const previous =
                  current.find((c) => c.id === "continue_watching")?.items ??
                  [];
                return [
                  {
                    id: "continue_watching",
                    title: "Continue Watching",
                    items: reconcile(previous),
                  },
                  ...others,
                ];
              });
            } else if (upNext.fetchFailures === 0) {
              // Only clear on a CLEAN pass: any per-show progress failure means this
              // empty result could be a partial outage, and wiping the cache would
              // recreate the blank-rail-on-startup bug the seed exists to prevent.
              cwSourceRef.current = "fresh";
              setContinueWatching([]);
              setCategories((current) =>
                current.filter((c) => c.id !== "continue_watching"),
              );
              removeStored(cwCacheKey);
            }
          }
          // Refresh the watchlist with the authoritative Trakt list if it differs.
          const watchlistSource = mergeWatchlistItems(
            watchlistReady && !readFailures.has("watchlist")
              ? traktRows.map(traktItemToMedia)
              : [],
            cloudWatchlistRows,
            homeServerWatchlistRows,
          );
          const hydratedWatchlist = await hydrateTraktItems(watchlistSource);
          if (!readFailures.has("watchlist") && isCurrent()) {
            setWatchlist(hydratedWatchlist);
            saveCachedList(watchlistCacheKey, hydratedWatchlist, 60);
          }
        } catch (error) {
          if (isCurrent()) {
            setAddonsReady(true);
            if (!background)
              setToast(
                error instanceof Error
                  ? error.message
                  : "Failed to load StreamNet",
              );
          }
        } finally {
          if (isCurrent() && !background) setBusy("");
        }
      })();
      refreshInFlightRef.current = { key, promise: run };
      return run.finally(() => {
        markSyncTimestamp("refreshAt");
        if (refreshInFlightRef.current?.promise === run)
          refreshInFlightRef.current = null;
      });
      // eslint-disable-next-line react-hooks/exhaustive-deps
    },
    [activeProfileId, markSyncTimestamp],
  );

  const refreshIptv = useCallback(async (options?: { force?: boolean }) => {
    const force = options?.force === true;
    const currentSettings = settingsRef.current;
    const profileId = activeProfileIdRef.current;
    const account = authClient.session?.userId;
    const signature = iptvPlaylistSignature(currentSettings.iptvPlaylists);
    const key = `${account}:${profileId}:${signature}:${force ? "force" : "auto"}`;
    if (iptvRefresh.current?.key === key) return iptvRefresh.current.promise;
    const isCurrent = () =>
      activeProfileIdRef.current === profileId &&
      authClient.session?.userId === account &&
      iptvPlaylistSignature(settingsRef.current.iptvPlaylists) === signature;
    const run = (async () => {
      setBusy("Loading TV");
      try {
        const loadedIptv = await loadIptvSnapshot(
          currentSettings.iptvPlaylists,
          currentSettings.favoriteChannelIds,
          currentSettings.favoriteGroupIds,
          currentSettings.hiddenGroupIds,
          currentSettings.groupOrder,
          { userAgent: currentSettings.customUserAgent, refresh: force },
        );
        if (force) {
          // The on-demand VOD catalog is reloaded too, so new titles match without waiting for its cache.
          void import("./xtreamVod")
            .then((vod) =>
              vod.refreshVodCatalog(
                currentSettings.iptvPlaylists,
                currentSettings.customUserAgent,
              ),
            )
            .catch(() => undefined);
        }
        // A forced refresh that got nothing back (provider paused or unreachable) keeps the lists on screen.
        const failedEmpty =
          force &&
          !loadedIptv.allChannels?.length &&
          Boolean(loadedIptv.playlistWarnings?.length);
        if (isCurrent() && !failedEmpty) {
          // Stamp which playlists this snapshot came from so Live TV can reuse it
          // on re-entry instead of rebuilding ~139k channels every visit.
          setIptvSnapshot({
            ...loadedIptv,
            signature,
            scopeKey: `${account ?? "local"}:${profileId ?? "local"}`,
          });
        }
        if (force && isCurrent()) {
          const count = (loadedIptv.allChannels ?? loadedIptv.channels).length;
          setToast(
            failedEmpty
              ? (loadedIptv.playlistWarnings?.[0] ?? "Failed to load Live TV")
              : `TV aktualisiert: ${count.toLocaleString("de-DE")} Sender`,
          );
        }
      } catch (error) {
        if (isCurrent())
          setToast(
            error instanceof Error ? error.message : "Failed to load Live TV",
          );
      } finally {
        if (isCurrent()) setBusy("");
      }
    })();
    iptvRefresh.current = { key, promise: run };
    return run.finally(() => {
      if (iptvRefresh.current?.promise === run) iptvRefresh.current = null;
    });
  }, []);

  useEffect(() => {
    const channels = iptvSnapshot.allChannels ?? iptvSnapshot.channels;
    if (
      !channels.length ||
      iptvSnapshot.identitiesLoaded ||
      iptvSnapshot.signature !== iptvPlaylistSignature(settings.iptvPlaylists)
    )
      return;
    let cancelled = false;
    const profileId = activeProfileId;
    void loadIptvChannelIdentities(settings.iptvPlaylists, channels, {
      userAgent: settings.customUserAgent,
    }).then((enriched) => {
      if (cancelled || activeProfileIdRef.current !== profileId) return;
      const byId = new Map(enriched.map((channel) => [channel.id, channel]));
      setIptvSnapshot((current) =>
        current.scopeKey !== iptvSnapshot.scopeKey ||
        current.signature !== iptvSnapshot.signature ||
        (current.allChannels ?? current.channels) !== channels
          ? current
          : {
              ...current,
              identitiesLoaded: true,
              allChannels: enriched,
              channels: current.channels.map(
                (channel) => byId.get(channel.id) ?? channel,
              ),
            },
      );
    });
    return () => {
      cancelled = true;
    };
  }, [
    iptvSnapshot.allChannels,
    iptvSnapshot.channels,
    iptvSnapshot.signature,
    iptvSnapshot.identitiesLoaded,
    settings.iptvPlaylists,
    settings.customUserAgent,
    activeProfileId,
  ]);

  const loadIptvGuide = useCallback(
    async (channels: IptvChannel[]) => {
      if (!channels.length) return;
      const currentSettings = settingsRef.current;
      const profileId = activeProfileIdRef.current;
      const account = authClient.session?.userId;
      const signature = iptvPlaylistSignature(currentSettings.iptvPlaylists);
      const scopedKey = (id: string) =>
        `${account}:${profileId}:${signature}:${id}`;
      // A guide entry whose "now" programme already ended is stale — refetch it so
      // the rows keep showing what is actually on air.
      const isFresh = (channelId: string) => {
        const entry = iptvSnapshot.nowNext[channelId];
        if (!entry) return false;
        if (entry.now) return entry.now.endUtcMillis > Date.now();
        return true;
      };
      const missing = channels.filter(
        (channel) =>
          !isFresh(channel.id) &&
          !iptvGuideInFlightRef.current.has(scopedKey(channel.id)) &&
          (guideRetryAfter.current.get(scopedKey(channel.id)) ?? 0) <
            Date.now(),
      );
      if (!missing.length) return;
      missing.forEach((channel) => {
        iptvGuideInFlightRef.current.add(scopedKey(channel.id));
        guideRetryAfter.current.set(scopedKey(channel.id), Date.now() + 60_000);
      });
      if (guideRetryAfter.current.size > 2000)
        for (const [key, expiry] of guideRetryAfter.current)
          if (expiry < Date.now()) guideRetryAfter.current.delete(key);
      try {
        const settleScope = `${account}:${profileId}:${signature}`;
        const markSettled = () =>
          setGuideSettledState((current) => {
            const ids = new Set(current.scope === settleScope ? current.ids : []);
            missing.forEach((channel) => ids.add(channel.id));
            return { scope: settleScope, ids };
          });
        let guide: Awaited<ReturnType<typeof loadIptvGuideForChannels>>;
        try {
          guide = await loadIptvGuideForChannels(
            currentSettings.iptvPlaylists,
            missing,
          );
        } catch (error) {
          markSettled();
          throw error;
        }
        if (
          activeProfileIdRef.current !== profileId ||
          authClient.session?.userId !== account ||
          iptvPlaylistSignature(settingsRef.current.iptvPlaylists) !== signature
        )
          return;
        markSettled();
        if (!Object.keys(guide).length) return;
        setIptvSnapshot((current) => ({
          ...current,
          nowNext: {
            ...current.nowNext,
            ...guide,
          },
        }));
      } catch {
        // Guide is helpful but should never block channel browsing/playback.
      } finally {
        missing.forEach((channel) =>
          iptvGuideInFlightRef.current.delete(scopedKey(channel.id)),
        );
      }
    },
    [iptvSnapshot.nowNext],
  );

  useEffect(() => {
    if (typeof window === "undefined") return;
    const hash = window.location.hash || "";
    if (hash.includes("access_token=") && hash.includes("refresh_token=")) {
      if (config.selfHosted) {
        window.history.replaceState(
          {},
          document.title,
          window.location.pathname + window.location.search,
        );
        return;
      }
      try {
        const params = new URLSearchParams(hash.replace(/^#/, ""));
        const access_token = params.get("access_token");
        const refresh_token = params.get("refresh_token");
        const email = params.get("email") || "";
        const expires_in = Number(params.get("expires_in") || "3600");
        if (access_token && refresh_token) {
          const payload = decodeJwtPayload(access_token);
          const userId = (payload.sub as string | undefined) ?? "";
          const session = {
            accessToken: access_token,
            refreshToken: refresh_token,
            userId,
            email,
            expiresAt: Date.now() + expires_in * 1000,
          };

          saveStored(SESSION_KEY, session);
          authClient.session = session;
          setAuth(session);
          setCloudProfilesHydrated(false);

          // Clear hash parameters from URL without a page reload
          const cleanUrl = window.location.pathname + window.location.search;
          window.history.replaceState({}, document.title, cleanUrl);

          // Redirect to appropriate view
          const stored = loadStored<Profile[]>(PROFILES_KEY, []);
          const activeId = loadStored<string | null>(ACTIVE_PROFILE_KEY, null);
          const skip = settings.skipProfileSelection;
          if (
            skip &&
            activeId &&
            stored.some((p) => p.id === activeId && !p.isLocked)
          ) {
            setView("app");
          } else {
            setView("profiles");
          }
        }
      } catch (err) {
        console.error("Failed to parse callback auth parameters", err);
      }
    }
  }, [settings.skipProfileSelection]);

  useEffect(() => {
    // Also runs on the profile-selection screen ("profiles" view): the last-used
    // profile is almost always the one picked, so Continue Watching and the
    // rails are already loading (or loaded) by the time Home first mounts.
    if (view === "login") return;
    if (authClient.session && !cloudProfilesHydrated) return;
    void refreshData();
  }, [cloudProfilesHydrated, refreshData, view]);

  useEffect(() => {
    if (
      view !== "app" ||
      !traktConnected ||
      (authClient.session && !cloudProfilesHydrated)
    )
      return;
    const monitor = createTraktActivityCheck({
      key: `${auth?.userId ?? "local"}:${activeProfileId}`,
      snapshot: traktActivityRef,
      isActive: () =>
        document.visibilityState === "visible" &&
        !playingRef.current &&
        !refreshInFlightRef.current &&
        readsFrom("continueWatching", "trakt"),
      read: async () =>
        continueWatchingActivitySignature(
          await traktClient.continueWatchingActivity(),
        ),
      refresh: () => refreshData(undefined, true),
    });
    // No media polling or full sync loop: one tiny direct Trakt check every two
    // visible, idle minutes. Unchanged activity costs zero Netlify calls.
    const timer = window.setInterval(() => {
      void monitor.check();
    }, 120_000);
    return () => {
      monitor.dispose();
      window.clearInterval(timer);
    };
  }, [
    activeProfileId,
    auth?.userId,
    cloudProfilesHydrated,
    refreshData,
    traktConnected,
    view,
  ]);

  useEffect(() => {
    if (view === "login" || (authClient.session && !cloudProfilesHydrated))
      return undefined;
    let lastRefreshAt = 0;
    const refreshOnReturn = () => {
      if (document.visibilityState !== "visible") return;
      const now = Date.now();
      if (now - lastRefreshAt < 2_000) return;
      lastRefreshAt = now;
      void refreshData();
    };
    window.addEventListener("focus", refreshOnReturn);
    document.addEventListener("visibilitychange", refreshOnReturn);
    return () => {
      window.removeEventListener("focus", refreshOnReturn);
      document.removeEventListener("visibilitychange", refreshOnReturn);
    };
  }, [cloudProfilesHydrated, refreshData, view]);

  // First use: once the profile's settings are synced and no playlist exists yet,
  // send the user straight to the playlist form (once per account + profile).
  useEffect(() => {
    if (view !== "app" || !activeProfileId || !addonsReady) return;
    if (authClient.session && !cloudProfilesHydrated) return;
    const key = playlistPromptKey(auth?.userId, activeProfileId);
    if (loadStored<boolean>(key, false)) return;
    saveStored(key, true);
    if (!needsPlaylistSetup(settings.iptvPlaylists)) return;
    setSettingsSectionRequest("tv");
    setSection("settings");
    setToast(
      localize(
        settingsRef.current.uiLanguage,
        "Richte zuerst deine Playlist ein, um loszulegen.",
        "Set up your playlist first to get started.",
      ),
    );
  }, [
    view,
    activeProfileId,
    addonsReady,
    cloudProfilesHydrated,
    auth?.userId,
    settings.iptvPlaylists,
  ]);

  useEffect(() => {
    if (!auth || view === "login") return undefined;
    let debounceTimer: NodeJS.Timeout | null = null;
    const unsubscribe = subscribeCloudSyncEvents(authClient, (event) => {
      const currentRev = getRawPayloadRevision(auth.userId);
      if (
        event.changedAreas?.includes("continue_watching") ||
        event.revision > currentRev
      ) {
        if (debounceTimer) clearTimeout(debounceTimer);
        debounceTimer = setTimeout(() => {
          void refreshData(undefined, true);
        }, 300);
      }
    }, setCloudLive);
    return () => {
      if (debounceTimer) clearTimeout(debounceTimer);
      unsubscribe();
    };
  }, [auth, refreshData, view]);

  useEffect(() => {
    const session = authClient.session;
    if (!session || view === "login") return undefined;
    let disposed = false;
    let initialized = false;
    let checking = false;

    const checkCloudRevision = async () => {
      if (disposed || checking || document.visibilityState !== "visible")
        return;
      checking = true;
      try {
        const before = getRawPayloadRevision(session.userId);
        if (initialized && before > 0) {
          const remote = await fetchRemoteRevision(authClient);
          if (remote !== null && remote === before) return;
        }
        await pullRawPayload(authClient);
        const after = getRawPayloadRevision(session.userId);
        if (initialized && after > before && !disposed) {
          await refreshData(undefined, true);
        }
        initialized = true;
      } catch {
        // SSE and focus/visibility refresh remain available when polling fails.
      } finally {
        checking = false;
      }
    };

    void checkCloudRevision();
    const timer = window.setInterval(() => {
      void checkCloudRevision();
    }, 10_000);
    return () => {
      disposed = true;
      window.clearInterval(timer);
    };
  }, [authClient, refreshData, view]);

  useEffect(() => {
    saveStored(settingsKey, settings);
    savePlaylists(settings.iptvPlaylists);
    if (!authClient.session || !activeProfileId) {
      setSettingsSyncState("local");
      return;
    }
    if (authClient.session && !cloudProfilesHydrated) return;
    // Skip the cloud push when settings + active profile still match what we
    // last synced from the cloud — otherwise every boot echoes the just-pulled
    // settings straight back, a wasted account-sync-push per user per session. A
    // genuine change (user toggled a setting, switched profile) differs from the
    // snapshot and still saves.
    const snapshot = JSON.stringify({ settings, activeProfileId });
    if (
      lastSyncedSettingsRef.current !== null &&
      snapshot === lastSyncedSettingsRef.current
    ) {
      setSettingsSyncState(
        hasPendingSettings(authClient) ? "pending" : "saved",
      );
      return;
    }
    // Persist immediately; only the network flush is debounced.
    // Compare only this profile's acknowledged values, preserving other devices' edits.
    let baseline: AppSettings | null = null;
    try {
      if (lastSyncedSettingsRef.current) {
        const parsed = JSON.parse(lastSyncedSettingsRef.current) as {
          settings?: AppSettings;
          activeProfileId?: string | null;
        };
        if (parsed.activeProfileId === activeProfileId && parsed.settings)
          baseline = parsed.settings;
      }
    } catch {
      baseline = null;
    }
    // Profile hydration is asynchronous. Until this profile has an acknowledged
    // baseline, settings still belong to the previous profile or browser defaults.
    if (!baseline) return;
    const accountId = authClient.session?.userId;
    const submitted = { settings, activeProfileId };
    const flush = () => {
      void flushSettingsOutbox(authClient)
        .then(() => {
          if (
            authClient.session?.userId !== accountId ||
            activeProfileIdRef.current !== activeProfileId
          )
            return;
          lastSettingsUploadAtRef.current = Date.now();
          markSyncTimestamp("pushAt");
          lastSyncedSettingsRef.current = JSON.stringify(submitted);
          setSettingsSyncState(
            hasPendingSettings(authClient) ? "pending" : "saved",
          );
        })
        .catch(() => setSettingsSyncState("error"));
    };
    const delay = onlyTvSessionChanged(settings, baseline)
      ? tvSessionUploadDelayMs(Date.now(), lastSettingsUploadAtRef.current, 1200)
      : 1200;
    if (delay > 1200) {
      // Only the Live TV session changed (channel zapping): hold the upload back, nothing is queued or shown
      // as pending until then. Hiding the page uploads it right away.
      const upload = () => {
        setSettingsSyncState("pending");
        try {
          queueSettings(authClient, activeProfileId, settings, baseline);
        } catch (error) {
          setSettingsSyncState("error");
          setToast(
            error instanceof Error ? error.message : "Could not save settings",
          );
          return;
        }
        flush();
      };
      const handle = setTimeout(upload, delay);
      const onVisibility = () => {
        if (document.visibilityState !== "hidden") return;
        clearTimeout(handle);
        document.removeEventListener("visibilitychange", onVisibility);
        upload();
      };
      document.addEventListener("visibilitychange", onVisibility);
      return () => {
        clearTimeout(handle);
        document.removeEventListener("visibilitychange", onVisibility);
      };
    }
    setSettingsSyncState("pending");
    try {
      queueSettings(authClient, activeProfileId, settings, baseline);
    } catch (error) {
      setSettingsSyncState("error");
      setToast(
        error instanceof Error ? error.message : "Could not save settings",
      );
      return;
    }
    const handle = setTimeout(flush, 1200);
    return () => clearTimeout(handle);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [
    settings,
    activeProfileId,
    profiles,
    cloudProfilesHydrated,
    markSyncTimestamp,
  ]);

  useEffect(() => {
    const retry = () => {
      const pendingSettings = hasPendingSettings(authClient);
      const pendingPayload = hasPendingCloudPayload(authClient);
      if (!pendingSettings && !pendingPayload) return;
      setSettingsSyncState("pending");
      void (async () => {
        if (pendingPayload) await flushCloudPayloadOutbox(authClient);
        if (pendingSettings) await flushSettingsOutbox(authClient);
      })()
        .then(() => {
          markSyncTimestamp("pushAt");
          setSettingsSyncState("saved");
        })
        .catch(() => setSettingsSyncState("error"));
    };
    window.addEventListener("online", retry);
    const timer = window.setInterval(retry, 30_000);
    return () => {
      window.removeEventListener("online", retry);
      window.clearInterval(timer);
    };
  }, [markSyncTimestamp]);

  useEffect(() => {
    const onCloudPushSucceeded = () => markSyncTimestamp("pushAt");
    window.addEventListener(
      "streamnet-cloud-push-succeeded",
      onCloudPushSucceeded,
    );
    return () =>
      window.removeEventListener(
        "streamnet-cloud-push-succeeded",
        onCloudPushSucceeded,
      );
  }, [markSyncTimestamp]);

  useEffect(() => {
    const onVodProgressSaved = (event: Event) => {
      const profileId = (event as CustomEvent<{ profileId?: string }>).detail
        ?.profileId;
      if (!profileId || profileId !== activeProfileIdRef.current) return;
      void refreshData(profileId, true);
    };
    window.addEventListener("streamnet-vod-progress-saved", onVodProgressSaved);
    return () =>
      window.removeEventListener(
        "streamnet-vod-progress-saved",
        onVodProgressSaved,
      );
  }, [refreshData]);

  useEffect(() => {
    saveStored(PROFILES_KEY, profiles);
    saveStored(ACTIVE_PROFILE_KEY, activeProfileId);
    // Stamp which account these cached profiles belong to (empty when signed
    // out), so another account on this browser won't inherit them.
    saveStored(PROFILES_OWNER_KEY, currentAccountEmail());
  }, [profiles, activeProfileId, auth]);

  // When signed in, pull the shared profiles from the same account_sync_state
  // payload Android writes to (cloud wins, matching replaceProfilesFromCloud).
  useEffect(() => {
    if (!authClient.session) {
      setCloudProfilesHydrated(true);
      return;
    }
    let cancelled = false;
    void pullCloudProfiles(authClient)
      .then((cloud) => {
        if (cancelled) return;
        if (cloud.profiles.length) {
          setProfiles(cloud.profiles);
          setAvatarImages(cloud.avatarImages);
          // Read the current selection when the request completes: a user may
          // have chosen a profile while this older cloud snapshot was loading.
          const selectedId = hydratedProfileId(
            activeProfileIdRef.current,
            cloud.profiles,
            cloud.activeProfileId,
          );
          activeProfileIdRef.current = selectedId;
          setActiveProfileId(selectedId);
          void refreshData(selectedId);
        } else {
          // New account with no cloud profiles yet. If the local profiles were
          // stamped for a DIFFERENT account, they leaked from a previous
          // session — replace them with one clean profile.
          if (!localProfilesMatchAccount()) {
            const fresh = [
              makeProfile("Profile 1", automaticProfileColor(), 0),
            ];
            setProfiles(fresh);
            setActiveProfileId(fresh[0].id);
            saveStored(PROFILES_OWNER_KEY, currentAccountEmail());
            void refreshData(fresh[0].id);
          } else {
            void refreshData(activeProfileIdRef.current);
          }
        }
        setCloudProfilesHydrated(true);
      })
      .catch(() => {
        if (!cancelled) setCloudProfilesHydrated(true);
      });
    return () => {
      cancelled = true;
    };
  }, [auth, refreshData]);

  useEffect(() => {
    let current = true;
    setSearchState(query.trim() ? "loading" : "idle");
    const handle = setTimeout(async () => {
      if (!query.trim()) {
        setResults([]);
        return;
      }
      try {
        const found = await searchMedia(query, settings.language);
        if (current) {
          setResults(found);
          setSearchState("idle");
        }
      } catch {
        if (current) setSearchState("error");
      }
    }, 260);
    return () => {
      current = false;
      clearTimeout(handle);
    };
  }, [query, settings.language]);

  const updateSettings = useCallback((patch: Partial<AppSettings>) => {
    setSettings((prev) => {
      const next = { ...prev, ...patch };
      if (patch.uiLanguage) {
        next.language = patch.uiLanguage === "en" ? "en-US" : "de-DE";
        (
          next as AppSettings & { userSelectedLanguage?: boolean }
        ).userSelectedLanguage = true;
      }
      return next;
    });
  }, []);

  useEffect(() => {
    setTmdbLanguage(settings.uiLanguage === "en" ? "en-US" : "de-DE");
  }, [settings.uiLanguage]);

  useEffect(() => {
    setTmdbStreamingRegion(settings.streamingRegion);
  }, [settings.streamingRegion]);

  const isWatched = useCallback(
    (
      item: MediaItem,
      seasonNumber?: number | null,
      episodeNumber?: number | null,
    ) => isMediaWatched(item, watchedKeys, seasonNumber, episodeNumber),
    [watchedKeys],
  );

  const isPartiallyWatched = useCallback(
    (item: MediaItem) => {
      if (item.mediaType !== "tv" || watchedKeys.has(`tv:${item.id}`))
        return false;
      const prefix = `tv:${item.id}:`;
      return [...watchedKeys].some((key) => key.startsWith(prefix));
    },
    [watchedKeys],
  );

  // Optimistic watched-mark: badge + drop from Continue Watching instantly,
  // before the Trakt round-trip returns (used by the external-playback prompt
  // and the details Mark Watched flow so the UI responds immediately).
  const markWatchedLocally = useCallback(
    (
      item: {
        mediaType: MediaItem["mediaType"];
        id: number;
        season?: number | null;
        episode?: number | null;
      },
      watched = true,
    ) => {
      const target = {
        ...item,
        seasonNumber: item.season ?? null,
        episodeNumber: item.episode ?? null,
      } as unknown as MediaItem;
      const key = mediaWatchKey(target, item.season, item.episode);
      if (!key) return;
      setWatchedKeys((prev) => {
        const next = new Set(prev);
        if (watched) next.add(key);
        else {
          next.delete(key);
          if (
            item.mediaType === "tv" &&
            item.season != null &&
            item.episode != null
          ) {
            next.delete(`tv:${item.id}`);
          }
        }
        return next;
      });
      if (watched) {
        setContinueWatching((prev) =>
          prev.filter(
            (entry) =>
              mediaWatchKey(entry) !== key &&
              mediaWatchKey(entry) !== `${item.mediaType}:${item.id}`,
          ),
        );
        setCategories((prev) =>
          prev
            .map((cat) =>
              cat.id === "continue_watching"
                ? {
                    ...cat,
                    items: cat.items.filter(
                      (entry) =>
                        mediaWatchKey(entry) !== key &&
                        mediaWatchKey(entry) !== `${item.mediaType}:${item.id}`,
                    ),
                  }
                : cat,
            )
            .filter(
              (cat) => cat.id !== "continue_watching" || cat.items.length,
            ),
        );
      }
    },
    [],
  );

  // Merge a fresh addon-stream list in without dropping IPTV VOD sources that
  // were appended asynchronously (they carry addonId "iptv_xtream_vod").
  const mergeStreams = useCallback((incoming: StreamSource[]) => {
    setStreams((prev) => {
      // Preserve the supplemental sources injected in parallel (Xtream VOD and
      // home-server files) when the addon/debrid streams resolve.
      const extras = prev.filter(
        (source) =>
          source.addonId === "iptv_xtream_vod" ||
          source.addonId === "home_server",
      );
      const seen = new Set(incoming.map((s) => s.url ?? s.source));
      return [
        ...incoming,
        ...extras.filter((s) => !seen.has(s.url ?? s.source)),
      ];
    });
  }, []);

  // The links the user made for this title: this browser's copy plus what the cloud holds (other browsers and the
  // apps). The cloud ones are kept in the browser so they also apply offline.
  const manualVodLinks = useCallback(
    async (item: MediaItem, isSeries: boolean): Promise<IptvManualVodLink[]> => {
      const profileId = activeProfileIdRef.current;
      const key = item.id > 0 ? vodLinkTitleKey(isSeries, item.id, item.imdbId) : null;
      if (!key || !profileId) return [];
      let links = loadLocalVodLinks(profileId)[key] ?? [];
      if (authClient.session) {
        try {
          const cloud = await pullCloudVodLinks(authClient, profileId);
          storeLocalVodLinks(profileId, cloud);
          links = mergeVodLinks(links, cloud[key] ?? []);
        } catch {
          // Offline or signed out: the links of this browser are enough.
        }
      }
      return links;
    },
    [],
  );

  // Look up the opened title in the Xtream VOD/series catalog and append any
  // match as a supplemental source (parity with the Android app).
  const appendVodSources = useCallback(
    (item: MediaItem, season?: number, episode?: number) => {
      const generation = sourceGeneration.current;
      const playlists = settingsRef.current.iptvPlaylists;
      if (!playlists?.length) return Promise.resolve([] as StreamSource[]);
      return (async () => {
        try {
          const { findMovieVodSources, findEpisodeVodSource } =
            await import("./xtreamVod");
          const ua = settingsRef.current.customUserAgent;
          const isEpisode = Boolean(season && episode);
          const manual = {
            links: await manualVodLinks(item, isEpisode),
            label: localize(
              settingsRef.current.uiLanguage,
              "Von dir verknüpft",
              "Linked by you",
            ),
          };
          const sources = isEpisode
            ? await findEpisodeVodSource(playlists, item, season!, episode!, ua, manual)
            : await findMovieVodSources(playlists, item, ua, manual);
          if (!sources.length || sourceGeneration.current !== generation)
            return [];
          setStreams((prev) => {
            const seen = new Set(prev.map((s) => s.url ?? s.source));
            const fresh = sources.filter((s) => s.url && !seen.has(s.url));
            return fresh.length ? [...prev, ...fresh] : prev;
          });
          return sources;
        } catch {
          // VOD is best-effort; addon sources are unaffected on failure.
          return [];
        }
      })();
    },
    [manualVodLinks],
  );

  // An Xtream playlist is set up, so its VOD catalogue can be searched by hand.
  const canSearchIptvVod = useMemo(
    () =>
      (settings.iptvPlaylists ?? []).some(
        (playlist) =>
          playlist.enabled !== false &&
          Boolean(
            xtreamInfoFromUrl(playlist.epgUrl ?? "") ??
              xtreamInfoFromUrl(playlist.m3uUrl ?? ""),
          ),
      ),
    [settings.iptvPlaylists],
  );

  const searchIptvVod = useCallback(
    async (query: string, isSeries: boolean) => {
      const { searchVodCatalog } = await import("./xtreamVod");
      return searchVodCatalog(
        settingsRef.current.iptvPlaylists ?? [],
        query,
        isSeries,
        settingsRef.current.customUserAgent,
      );
    },
    [],
  );

  // The user picked an entry: offer its sources in the list at once, then remember the link for this profile
  // in the browser and in the cloud, where the apps and other browsers pick it up.
  const linkIptvVod = useCallback(
    async (
      item: MediaItem,
      hit: IptvVodSearchHit,
      season?: number | null,
      episode?: number | null,
    ) => {
      const generation = sourceGeneration.current;
      const { sourcesForVodHit } = await import("./xtreamVod");
      const sources = await sourcesForVodHit(
        settingsRef.current.iptvPlaylists ?? [],
        item,
        hit,
        season ?? null,
        episode ?? null,
        settingsRef.current.customUserAgent,
        localize(settingsRef.current.uiLanguage, "Von dir verknüpft", "Linked by you"),
      ).catch(() => [] as StreamSource[]);
      const playable = sources.filter((source) => source.url);
      if (playable.length && sourceGeneration.current === generation) {
        setStreams((prev) => {
          const urls = new Set(playable.map((source) => source.url));
          return [...playable, ...prev.filter((source) => !urls.has(source.url))];
        });
      }
      const profileId = activeProfileIdRef.current;
      const titleKey =
        item.id > 0 ? vodLinkTitleKey(hit.isSeries, item.id, item.imdbId) : null;
      // A title without an id has nothing to bind the link to; it still plays this time.
      if (!profileId || !titleKey) return { saved: false, found: playable.length };
      const link: IptvManualVodLink = {
        sourceId: hit.sourceId,
        isSeries: hit.isSeries,
        itemId: hit.itemId,
        name: hit.name,
        containerExtension: hit.containerExtension ?? null,
        savedAtMs: Date.now(),
      };
      rememberLocalVodLink(profileId, titleKey, link);
      if (authClient.session) {
        try {
          await saveCloudVodLink(authClient, profileId, titleKey, link);
        } catch {
          // Kept in this browser; a failed upload is queued like any other cloud change.
        }
      }
      return { saved: true, found: playable.length };
    },
    [],
  );

  // Match the opened title on the user's home servers (Jellyfin/Emby/Plex) and
  // append any files found as sources — parity with the Android app, which
  // surfaces home-server media in the same source list as addons.
  const appendHomeServerSources = useCallback(
    (item: MediaItem, season?: number, episode?: number) => {
      const generation = sourceGeneration.current;
      const servers = settingsRef.current.homeServers;
      if (!servers?.length) return Promise.resolve([] as StreamSource[]);
      return (async () => {
        try {
          const {
            resolveHomeServerMovieSources,
            resolveHomeServerEpisodeSources,
          } = await import("./homeserver");
          const target = {
            title: item.title,
            year: item.year ? Number(item.year) || undefined : undefined,
            imdbId: item.imdbId ?? undefined,
            tmdbId:
              item.tmdbId ??
              (item.id > 0 && !item.isHomeServer ? item.id : undefined),
          };
          const sources =
            season && episode
              ? await resolveHomeServerEpisodeSources(
                  servers,
                  target,
                  season,
                  episode,
                )
              : await resolveHomeServerMovieSources(servers, target);
          if (!sources.length || sourceGeneration.current !== generation)
            return [];
          setStreams((prev) => {
            const seen = new Set(prev.map((s) => s.url ?? s.source));
            const fresh = sources.filter((s) => s.url && !seen.has(s.url));
            return fresh.length ? [...prev, ...fresh] : prev;
          });
          return sources;
        } catch {
          // Best-effort; addon/debrid sources are unaffected on failure.
          return [];
        }
      })();
    },
    [],
  );

  const openDetails = useCallback(async (item: MediaItem) => {
    const generation = ++sourceGeneration.current;
    const publish = (rows: StreamSource[]) => {
      if (sourceGeneration.current === generation) mergeStreams(rows);
    };
    setSelected(item);
    setSelectedEpisode(null);
    // Home-server items carry their own metadata + a direct stream URL — no TMDB.
    if (item.isHomeServer && !item.tmdbId) {
      setSelected(item);
      setStreams(
        item.homeServerUrl
          ? [
              {
                source: item.title,
                addonName: "Home Server",
                quality: "Direct",
                size: "",
                url: item.homeServerUrl,
              },
            ]
          : [],
      );
      setBusy("");
      return;
    }
    setBusy("Opening details");
    setStreams([]);
    const priorityConfig = getPriorityConfig(settingsRef.current);
    const resolvedId =
      item.id > 0 ? item.id : await resolveTmdbId(item).catch(() => null);
    if (sourceGeneration.current !== generation) return;
    if (!resolvedId && !item.isHomeServer) {
      setBusy("");
      setToast(
        localize(
          settingsRef.current.uiLanguage,
          "Für diesen Titel konnten keine Metadaten gefunden werden.",
          "Metadata could not be matched for this title.",
        ),
      );
      return;
    }
    const detailsTarget =
      item.isHomeServer && item.tmdbId
        ? { ...item, id: item.tmdbId }
        : { ...item, id: resolvedId ?? item.id };
    const detailed = await getDetails(detailsTarget, priorityConfig).catch(
      () => item,
    );
    if (sourceGeneration.current !== generation) return;
    const withResumeEpisode = {
      ...detailed,
      ...(item.isHomeServer
        ? {
            isHomeServer: true,
            homeServerUrl: item.homeServerUrl,
            homeServerItemId: item.homeServerItemId,
            homeServerId: item.homeServerId,
            homeServerType: item.homeServerType,
            tmdbId: item.tmdbId,
            image: detailed.image || item.image,
            backdrop: detailed.backdrop || item.backdrop,
          }
        : {}),
      seasonNumber: item.seasonNumber ?? detailed.seasonNumber ?? null,
      episodeNumber: item.episodeNumber ?? detailed.episodeNumber ?? null,
      episodeTitle: item.episodeTitle ?? detailed.episodeTitle ?? null,
      progress: item.progress ?? detailed.progress,
      resumePositionSeconds:
        item.resumePositionSeconds ?? detailed.resumePositionSeconds,
      durationSeconds: item.durationSeconds ?? detailed.durationSeconds,
      timeRemainingLabel:
        item.timeRemainingLabel ?? detailed.timeRemainingLabel,
    };
    setSelected(withResumeEpisode);
    // Movies fetch sources immediately. Continue-watching TV entries already
    // know their episode, so load that episode's sources without an extra tap.
    if (item.mediaType === "movie") {
      setBusy("Finding sources");
      appendVodSources(withResumeEpisode);
      appendHomeServerSources(withResumeEpisode);
      const found = await getStreamsProgressive(
        addonsRef.current,
        withResumeEpisode,
        undefined,
        undefined,
        publish,
      ).catch(() => []);
      publish(found);
    } else if (
      withResumeEpisode.seasonNumber &&
      withResumeEpisode.episodeNumber
    ) {
      setSelectedEpisode({
        season: withResumeEpisode.seasonNumber,
        episode: withResumeEpisode.episodeNumber,
      });
      setBusy("Finding sources");
      appendVodSources(
        withResumeEpisode,
        withResumeEpisode.seasonNumber,
        withResumeEpisode.episodeNumber,
      );
      appendHomeServerSources(
        withResumeEpisode,
        withResumeEpisode.seasonNumber,
        withResumeEpisode.episodeNumber,
      );
      const found = await getStreamsProgressive(
        addonsRef.current,
        withResumeEpisode,
        withResumeEpisode.seasonNumber,
        withResumeEpisode.episodeNumber,
        publish,
      ).catch(() => []);
      publish(found);
    }
    if (sourceGeneration.current === generation) setBusy("");
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const loadEpisodeStreams = useCallback(
    async (
      item: MediaItem,
      season: number,
      episode: number,
      resumePositionSeconds?: number,
    ) => {
      const generation = ++sourceGeneration.current;
      const publish = (rows: StreamSource[]) => {
        if (sourceGeneration.current === generation) mergeStreams(rows);
      };
      episodeResumeRef.current =
        resumePositionSeconds && resumePositionSeconds > 0
          ? { season, episode, seconds: resumePositionSeconds }
          : null;
      setSelectedEpisode({ season, episode });
      setStreams([]);
      setBusy("Finding sources");

      appendVodSources(item, season, episode);
      appendHomeServerSources(item, season, episode);
      const found = await getStreamsProgressive(
        addonsRef.current,
        item,
        season,
        episode,
        publish,
      ).catch(() => []);
      publish(found);
      if (sourceGeneration.current === generation) setBusy("");
      return found;
      // eslint-disable-next-line react-hooks/exhaustive-deps
    },
    [],
  );

  const closeDetails = useCallback(() => {
    sourceGeneration.current++;
    playbackGeneration.current++;
    episodeResumeRef.current = null;
    setSelected(null);
    setSelectedEpisode(null);
    setStreams([]);
  }, []);

  const playStream = useCallback(
    (
      stream: StreamSource,
      options: {
        forceTranscode?: boolean;
        forceRemux?: boolean;
        forceBrowser?: boolean;
        preserveLiveChannel?: boolean;
      } = {},
    ) => {
      playbackPreparation.current?.abort();
      stopOwnedPlayback();
      const preserveLiveChannel = !!(
        options.preserveLiveChannel && options.forceBrowser && activeChannel
      );
      if (!preserveLiveChannel) setActiveStream(null);
      const sameEpisode =
        selected?.mediaType === "movie" ||
        (selected?.seasonNumber === selectedEpisode?.season &&
          selected?.episodeNumber === selectedEpisode?.episode);
      // Inherit the saved position regardless of the watched flag — manually
      // picking a source (e.g. after a stuck/dead one) must not silently
      // restart a title just because it crossed the watched threshold.
      if (
        !preserveLiveChannel &&
        stream.resumePositionSeconds === undefined &&
        selected &&
        sameEpisode
      ) {
        stream = {
          ...stream,
          resumePositionSeconds: selected.resumePositionSeconds,
        };
      }
      const episodeResume = episodeResumeRef.current;
      if (
        !preserveLiveChannel &&
        stream.resumePositionSeconds === undefined &&
        episodeResume &&
        episodeResume.season === selectedEpisode?.season &&
        episodeResume.episode === selectedEpisode?.episode
      ) {
        stream = { ...stream, resumePositionSeconds: episodeResume.seconds };
      }
      const controller = new AbortController();
      playbackPreparation.current = controller;
      const generation = ++playbackGeneration.current;
      const profileId = activeProfileIdRef.current;
      const accountId = authClient.session?.userId;
      const isCurrent = () =>
        generation === playbackGeneration.current &&
        profileId === activeProfileIdRef.current &&
        accountId === authClient.session?.userId;
      if (!stream.url) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Diese Quelle hat noch keine direkte Stream-URL.",
            "This source has no direct stream URL yet.",
          ),
        );
        return;
      }
      // Default external player (VLC / Infuse): hand the source straight to it,
      // resolving the debrid CDN URL first (external players can't follow the
      // torrentio redirect chain). A pending record lets ARVIO scrobble to Trakt
      // + save progress when the user returns. forceBrowser overrides (e.g. the
      // in-player source panel, which is already in the browser player).
      const preferredPlayer = settingsRef.current.defaultPlayer;
      if (
        !options.forceBrowser &&
        !options.forceRemux &&
        !options.forceTranscode &&
        (preferredPlayer === "vlc" || preferredPlayer === "infuse")
      ) {
        const externalItem = selected;
        const externalTitle =
          selected?.title ?? stream.source ?? "StreamNet stream";
        const preferredSub = settingsRef.current.defaultSubtitle;
        // The deep link MUST fire synchronously in the Play click — custom-scheme
        // navigation (vlc-x-callback://) is blocked after an await. Use the
        // prefetch-cached CDN url if present, otherwise the raw source (VLC
        // follows the redirect itself). Subtitles attach only if we already have
        // them from the panel prefetch on the stream.
        const cached = parseDebridStream(stream.url)
          ? cachedDebridDirectUrl(stream.url)
          : null;
        const target = cached
          ? { ...stream, url: cached, originalUrl: stream.url }
          : stream;
        setToast(
          preferredPlayer === "vlc" && externalLaunchMode("vlc") === "playlist"
            ? localize(
                settingsRef.current.uiLanguage,
                "VLC-Wiedergabeliste gespeichert. Öffne sie in deinen Downloads.",
                "VLC playlist saved; open it from your downloads to play.",
              )
            : `${localize(settingsRef.current.uiLanguage, "Wird geöffnet in", "Opening in")} ${preferredPlayer.toUpperCase()}...`,
        );
        createPendingExternalPlayback({
          player: preferredPlayer,
          item: externalItem,
          stream: target,
          title: externalTitle,
          profileId: activeProfile?.id ?? null,
          season: selectedEpisode?.season ?? null,
          episode: selectedEpisode?.episode ?? null,
        });
        openExternalPlayer(
          preferredPlayer,
          target,
          externalTitle,
          preferredSub,
        );
        return;
      }
      setToast(
        stream.homeServer || options.forceTranscode
          ? localize(
              settingsRef.current.uiLanguage,
              "Browser-Wiedergabe wird vorbereitet ...",
              "Preparing browser playback...",
            )
          : null,
      );
      const timeout = window.setTimeout(() => {
        controller.abort();
        if (isCurrent())
          setToast(
            localize(
              settingsRef.current.uiLanguage,
              "Die Quelle hat nicht geantwortet. Bitte versuche es erneut oder wähle eine andere Quelle.",
              "The source did not respond. Please try again or choose another source.",
            ),
          );
      }, 20000);
      void prepareBrowserStream(stream, settingsRef.current, {
        ...options,
        signal: controller.signal,
      })
        .then((prepared) => {
          if (!isCurrent() || controller.signal.aborted) {
            void reportHomeServerPlayback(
              prepared,
              settingsRef.current,
              "stop",
            ).catch(() => undefined);
            return;
          }
          if (!preserveLiveChannel) setActiveChannel(null);
          ownedPlayback.current = {
            stream: prepared,
            settings: settingsRef.current,
          };
          setActiveStream(prepared);
        })
        .catch((error: unknown) => {
          if (isCurrent() && !controller.signal.aborted)
            setToast(
              error instanceof Error
                ? error.message
                : localize(
                    settingsRef.current.uiLanguage,
                    "Diese Quelle konnte nicht vorbereitet werden.",
                    "Could not prepare this source.",
                  ),
            );
        })
        .finally(() => window.clearTimeout(timeout));
    },
    [selected, activeProfile, selectedEpisode, activeChannel],
  );

  const advanceEpisode = useCallback(async (): Promise<boolean> => {
    if (!selected || selected.mediaType !== "tv" || !selectedEpisode)
      return false;
    const generation = ++sourceGeneration.current;
    const playback = ++playbackGeneration.current;
    const isCurrent = () =>
      sourceGeneration.current === generation &&
      playbackGeneration.current === playback;
    try {
      const next = nextLocalEpisode({
        ...selected,
        timeRemainingLabel: "Up next",
        seasonNumber: selectedEpisode.season,
        episodeNumber: selectedEpisode.episode + 1,
      });
      if (!next?.seasonNumber || !next.episodeNumber) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Du hast die letzte verfügbare Folge erreicht.",
            "You have reached the last available episode.",
          ),
        );
        return false;
      }
      const episodes = await getSeasonEpisodes(
        selected.tmdbId ?? selected.id,
        next.seasonNumber,
      );
      if (!isCurrent()) return false;
      const episode = episodes.find(
        (item) => item.episodeNumber === next.episodeNumber,
      );
      if (
        !episode ||
        (episode.airDate && Date.parse(episode.airDate) > Date.now())
      ) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Die nächste Folge ist noch nicht verfügbar.",
            "The next episode is not available yet.",
          ),
        );
        return false;
      }
      let started = false;
      const choose = (rows: StreamSource[]) => {
        if (!isCurrent() || started) return;
        const candidate = rows.find(
          (row) => row.url && playbackPlan(row).route === "here",
        );
        if (!candidate) return;
        started = true;
        setSelectedEpisode({
          season: next.seasonNumber!,
          episode: next.episodeNumber!,
        });
        setSelected((item) =>
          item
            ? {
                ...item,
                seasonNumber: next.seasonNumber,
                episodeNumber: next.episodeNumber,
                episodeTitle: episode.name,
                episodeStill: episode.still,
              }
            : item,
        );
        setActiveStream(null);
        playStream(
          { ...candidate, autoSelect: true, resumePositionSeconds: 0 },
          { forceBrowser: true },
        );
      };
      setStreams([]);
      const publish = (rows: StreamSource[]) => {
        if (sourceGeneration.current === generation) {
          mergeStreams(rows);
          choose(rows);
        }
      };
      // All source types participate; one unavailable provider does not hold up another.
      await Promise.allSettled([
        getStreamsProgressive(
          addonsRef.current,
          selected,
          next.seasonNumber,
          next.episodeNumber,
          publish,
        ).then(publish),
        appendHomeServerSources(
          selected,
          next.seasonNumber,
          next.episodeNumber,
        ).then(choose),
        appendVodSources(selected, next.seasonNumber, next.episodeNumber).then(
          choose,
        ),
      ]);
      if (!started && isCurrent())
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Für die nächste Folge wurde keine im Browser abspielbare Quelle gefunden. Wähle eine Quelle manuell.",
            "No browser-playable source for the next episode. Choose a source manually.",
          ),
        );
      return started;
    } catch {
      if (isCurrent())
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Die nächste Folge konnte nicht geladen werden. Bitte versuche es erneut.",
            "Could not load the next episode. Please retry.",
          ),
        );
      return false;
    }
  }, [
    selected,
    selectedEpisode,
    playStream,
    mergeStreams,
    appendHomeServerSources,
    appendVodSources,
  ]);

  const playTrailer = useCallback(
    async (item: MediaItem) => {
      let url = item.trailerUrl ?? null;
      if (!url) {
        const priorityConfig = getPriorityConfig(settingsRef.current);
        const detailed = await getDetails(item, priorityConfig).catch(
          () => item,
        );
        url = detailed.trailerUrl ?? null;
        setSelected((current) => current ?? detailed);
      }
      if (!url) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Für diesen Titel ist kein Trailer verfügbar.",
            "No trailer available for this title.",
          ),
        );
        return;
      }
      // Trailers are YouTube page URLs — the built-in <video> player can't play
      // those. Open YouTube directly: the YouTube app on mobile (youtube.com/
      // youtu.be deep-links into it) or a new browser tab on desktop.
      if (typeof window !== "undefined") {
        const videoId = url.match(/(?:v=|youtu\.be\/|embed\/)([\w-]{11})/)?.[1];
        const target = videoId
          ? `https://www.youtube.com/watch?v=${videoId}`
          : url;
        const opened = window.open(target, "_blank", "noopener,noreferrer");
        if (!opened) window.location.href = target;
      }
    },
    [setToast],
  );

  // Hand a live/catch-up stream to VLC/Infuse. Most IPTV is plain-HTTP (mixed
  // content in a secure page) and many providers block anything but a real
  // player, so an external player is the reliable path — it plays from the
  // user's own connection with no browser restrictions, at zero server cost.
  // Returns true when the handoff fired (so the caller skips the browser player).
  const openLiveExternally = useCallback(
    (stream: StreamSource, title: string): boolean => {
      const player = settingsRef.current.defaultPlayer;
      if (player !== "vlc" && player !== "infuse") return false;
      setToast(
        player === "infuse"
          ? "Opening in Infuse..."
          : externalLaunchMode("vlc") === "playlist"
            ? "VLC playlist saved — open it from your downloads to play."
            : "Opening in VLC...",
      );
      openExternalPlayer(
        player,
        stream,
        title,
        settingsRef.current.defaultSubtitle,
      );
      return true;
    },
    [],
  );

  const recordChannelPlayback = useCallback((channel: IptvChannel) => {
    setSettings((current) => ({
      ...current,
      iptvTvSession: recordTvPlayback(current.iptvTvSession, channel),
    }));
  }, []);

  const playChannel = useCallback(
    (channel: IptvChannel) => {
      playbackPreparation.current?.abort();
      stopOwnedPlayback();
      playbackGeneration.current++;
      const stream: StreamSource = {
        source: channel.name,
        addonName: "Live TV",
        quality: "Live",
        size: "",
        url: channel.streamUrl,
        description: channel.group,
        behaviorHints: { proxyHeaders: { request: channel.requestHeaders } },
      };
      recordChannelPlayback(channel);
      if (openLiveExternally(stream, channel.name)) return;
      setActiveChannel(channel);
      setActiveStream(stream);
    },
    [openLiveExternally, recordChannelPlayback],
  );

  // Catch-up plays a finished programme from the panel's archive. It is a
  // seekable VOD stream (no activeChannel → scrubber works), but the player
  // still gives it the IPTV proxy ladder via the "Catch-up" addonName marker.
  const playCatchup = useCallback(
    (channel: IptvChannel, program: IptvProgram) => {
      playbackPreparation.current?.abort();
      stopOwnedPlayback();
      playbackGeneration.current++;
      const url = buildXtreamCatchupUrl(
        settingsRef.current.iptvPlaylists,
        channel,
        program,
      );
      if (!url) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Für diesen Sender ist keine zeitversetzte Wiedergabe verfügbar.",
            "Catch-up is not available for this channel.",
          ),
        );
        return;
      }
      const title = `${channel.name} · ${program.title}`;
      const stream: StreamSource = {
        source: title,
        addonName: "Catch-up",
        quality: "Catch-up",
        size: "",
        url,
        description: channel.group,
        behaviorHints: { proxyHeaders: { request: channel.requestHeaders } },
      };
      if (openLiveExternally(stream, title)) return;
      setActiveChannel(null);
      setActiveStream(stream);
    },
    [setToast, openLiveExternally],
  );

  const closePlayer = useCallback(() => {
    playbackPreparation.current?.abort();
    stopOwnedPlayback();
    playbackGeneration.current++;
    setActiveStream(null);
    setActiveChannel(null);
  }, []);

  const loadCatalogRow = useCallback(
    (catalog: CatalogConfig) =>
      loadCatalog(
        catalog,
        settings.language,
        addonsRef.current,
        settingsRef.current.homeServers,
      ),
    [settings.language],
  );

  const installAddon = useCallback(
    async (url: string) => {
      const addon = await installAddonManifest(url);
      const next = [
        addon,
        ...addonsRef.current.filter((candidate) => candidate.id !== addon.id),
      ];
      await persistAddons(next);
    },
    [persistAddons],
  );

  const removeAddon = useCallback(
    async (addon: InstalledAddon) => {
      const next = addonsRef.current.filter(
        (candidate) => candidate.id !== addon.id,
      );
      await persistAddons(next, { removedIds: [addon.id] });
    },
    [persistAddons],
  );

  const setAddonsState = useCallback(
    async (next: InstalledAddon[]) => {
      await persistAddons(next);
      setSettings((prev) => ({
        ...prev,
        disabledAddonIds: next
          .filter((addon) => addon.enabled === false)
          .map((addon) => addon.id),
      }));
    },
    [persistAddons],
  );

  const signIn = useCallback(
    async (
      email: string,
      password: string,
      mode: "sign-in" | "sign-up",
      navigateToProfiles = true,
    ) => {
      const trimmedEmail = email.trim();
      if (!trimmedEmail || !password)
        throw new Error("Enter your email and password.");
      setBusy(mode === "sign-up" ? "Creating account" : "Signing in");
      setToast(null);
      try {
        const previousEmail = currentAccountEmail();
        const session =
          mode === "sign-up"
            ? await authClient.signUp(trimmedEmail, password)
            : await authClient.signIn(trimmedEmail, password);
        // Signing into a DIFFERENT account on this browser: drop the previous
        // account's in-memory + cached profiles so they don't show through while
        // the new account's cloud profiles load. A brand-new account then starts
        // with one clean profile instead of inheriting the old ones.
        if (previousEmail && previousEmail !== trimmedEmail.toLowerCase()) {
          const fresh = [makeProfile("Profile 1", automaticProfileColor(), 0)];
          setProfiles(fresh);
          setActiveProfileId(fresh[0].id);
          setContinueWatching([]);
          setWatchlist([]);
          setCategories([]);
          setWatchedKeys(new Set());
          cwSourceRef.current = "none";
        }
        setCloudProfilesHydrated(false);
        setAuth(session);
        if (navigateToProfiles) setView("profiles");
      } catch (error) {
        // "Confirm your email" is an answer, not a failure: the login screen explains it.
        const needsConfirmation = (error as { code?: string | null }).code?.startsWith("email_");
        const message =
          error instanceof Error ? error.message : "Authentication failed.";
        if (!needsConfirmation) setToast(message);
        throw error;
      } finally {
        setBusy("");
      }
    },
    [refreshData, activeProfileId],
  );

  const signOut = useCallback(() => {
    authClient.signOut();
    setAuth(null);
    setCloudProfilesHydrated(true);
    setView("login");
    setToast("Von StreamNet Cloud abgemeldet.");
  }, []);

  const beginTrakt = useCallback(async () => {
    traktClient.setProfile(activeProfileIdRef.current);
    setDeviceCode(await traktClient.beginDeviceLink());
  }, []);

  const pollTrakt = useCallback(async () => {
    const targetProfileId = activeProfileIdRef.current;
    const code = deviceCodeRef.current;
    if (!code) return;
    const token = await traktClient.pollDeviceToken(code.device_code);
    if (activeProfileIdRef.current !== targetProfileId) return;
    traktClient.setProfile(targetProfileId);
    mdblistClient.setProfile(targetProfileId);
    simklClient.setProfile(targetProfileId);
    traktClient.setToken(token);
    setTraktConnected(true);
    setDeviceCode(null);
    const previousPreferences = loadTrackingPreferences(targetProfileId);
    const upgradeMode = (current: TrackingPreferences["watchlistReadMode"]) =>
      current === "auto" ? ("trakt" as const) : current;
    const nextPreferences: TrackingPreferences = {
      watchlistReadMode: upgradeMode(previousPreferences.watchlistReadMode),
      continueWatchingReadMode: upgradeMode(
        previousPreferences.continueWatchingReadMode,
      ),
      watchedReadMode: upgradeMode(previousPreferences.watchedReadMode),
      writeToTrakt: true,
      writeToSimkl: simklClient.isConnected && previousPreferences.writeToSimkl,
    };
    if (targetProfileId)
      saveTrackingPreferences(targetProfileId, nextPreferences);
    setTrackingPreferences(nextPreferences);
    if (targetProfileId) {
      await saveCloudTrackingSelection(authClient, targetProfileId, {
        provider: "TRAKT",
        traktToken: token,
        mdbListApiKey: mdblistClient.key,
        simklToken: simklClient.token,
        trackingPreferences: nextPreferences,
        changedDomains: ["routing", "trakt"],
      }).catch(() => undefined);
    }
    if (activeProfileIdRef.current === targetProfileId) {
      await refreshData(targetProfileId);
    }
  }, [refreshData]);

  const disconnectTrakt = useCallback(async () => {
    const targetProfileId = activeProfileIdRef.current;
    traktClient.setProfile(targetProfileId);
    traktClient.disconnect();
    setTraktConnected(false);
    const current = loadTrackingPreferences(targetProfileId);
    const fallback = simklClient.isConnected
      ? ("simkl" as const)
      : mdblistClient.isConnected
        ? ("mdblist" as const)
        : ("auto" as const);
    const replaceTrakt = (mode: typeof current.watchlistReadMode) =>
      mode === "trakt" || mode === "both" ? fallback : mode;
    const nextPreferences: TrackingPreferences = {
      watchlistReadMode: replaceTrakt(current.watchlistReadMode),
      continueWatchingReadMode: replaceTrakt(current.continueWatchingReadMode),
      watchedReadMode: replaceTrakt(current.watchedReadMode),
      writeToTrakt: false,
      writeToSimkl: simklClient.isConnected && current.writeToSimkl,
    };
    if (targetProfileId)
      saveTrackingPreferences(targetProfileId, nextPreferences);
    setTrackingPreferences(nextPreferences);
    if (targetProfileId) {
      await saveCloudTrackingSelection(authClient, targetProfileId, {
        provider: simklClient.isConnected
          ? "SIMKL"
          : mdblistClient.isConnected
            ? "MDBLIST"
            : "NONE",
        traktToken: null,
        mdbListApiKey: mdblistClient.key,
        simklToken: simklClient.token,
        trackingPreferences: nextPreferences,
        changedDomains: ["routing", "trakt"],
      }).catch(() => undefined);
    }
    if (activeProfileIdRef.current === targetProfileId) {
      await refreshData(targetProfileId);
    }
  }, [refreshData]);

  const connectMdblist = useCallback(
    async (key: string) => {
      const targetProfileId = activeProfileIdRef.current;
      const ok = await mdblistClient.validateKey(key);
      if (!ok) throw new Error("Invalid MDBList API key");
      if (activeProfileIdRef.current !== targetProfileId) return;
      traktClient.setProfile(targetProfileId);
      mdblistClient.setProfile(targetProfileId);
      simklClient.setProfile(targetProfileId);
      mdblistClient.setKey(key);
      setMdblistConnected(true);
      const currentPreferences = loadTrackingPreferences(targetProfileId);
      const hasPrimaryTracker =
        traktClient.isConnected || simklClient.isConnected;
      const mdbPreferences: TrackingPreferences = {
        watchlistReadMode: hasPrimaryTracker
          ? currentPreferences.watchlistReadMode
          : "mdblist",
        continueWatchingReadMode: hasPrimaryTracker
          ? currentPreferences.continueWatchingReadMode
          : "mdblist",
        watchedReadMode: hasPrimaryTracker
          ? currentPreferences.watchedReadMode
          : "mdblist",
        writeToTrakt:
          traktClient.isConnected && currentPreferences.writeToTrakt,
        writeToSimkl:
          simklClient.isConnected && currentPreferences.writeToSimkl,
      };
      if (targetProfileId)
        saveTrackingPreferences(targetProfileId, mdbPreferences);
      setTrackingPreferences(mdbPreferences);
      if (targetProfileId) {
        await saveCloudTrackingSelection(authClient, targetProfileId, {
          provider: traktClient.isConnected
            ? "TRAKT"
            : simklClient.isConnected
              ? "SIMKL"
              : "MDBLIST",
          traktToken: traktClient.token,
          mdbListApiKey: key,
          simklToken: simklClient.token,
          trackingPreferences: mdbPreferences,
          changedDomains: ["routing", "mdblist"],
        }).catch(() => undefined);
      }
      if (activeProfileIdRef.current === targetProfileId) {
        await refreshData(targetProfileId);
      }
    },
    [refreshData],
  );

  const disconnectMdblist = useCallback(async () => {
    const targetProfileId = activeProfileIdRef.current;
    mdblistClient.setProfile(targetProfileId);
    mdblistClient.disconnect();
    setMdblistConnected(false);
    const current = loadTrackingPreferences(targetProfileId);
    const fallback = traktClient.isConnected
      ? ("trakt" as const)
      : simklClient.isConnected
        ? ("simkl" as const)
        : ("auto" as const);
    const replaceMdbList = (mode: TrackingPreferences["watchlistReadMode"]) =>
      mode === "mdblist" ? fallback : mode;
    const nextPreferences: TrackingPreferences = {
      watchlistReadMode: replaceMdbList(current.watchlistReadMode),
      continueWatchingReadMode: replaceMdbList(
        current.continueWatchingReadMode,
      ),
      watchedReadMode: replaceMdbList(current.watchedReadMode),
      writeToTrakt: traktClient.isConnected && current.writeToTrakt,
      writeToSimkl: simklClient.isConnected && current.writeToSimkl,
    };
    if (targetProfileId)
      saveTrackingPreferences(targetProfileId, nextPreferences);
    setTrackingPreferences(nextPreferences);
    if (targetProfileId) {
      await saveCloudTrackingSelection(authClient, targetProfileId, {
        provider: traktClient.isConnected
          ? "TRAKT"
          : simklClient.isConnected
            ? "SIMKL"
            : "NONE",
        traktToken: traktClient.token,
        mdbListApiKey: null,
        simklToken: simklClient.token,
        trackingPreferences: nextPreferences,
        changedDomains: ["routing", "mdblist"],
      }).catch(() => undefined);
    }
    if (activeProfileIdRef.current === targetProfileId) {
      await refreshData(targetProfileId);
    }
  }, [refreshData]);

  const beginSimkl = useCallback(async () => {
    simklClient.setProfile(activeProfileIdRef.current);
    setSimklDeviceCode(await simklClient.beginPinAuth());
  }, []);

  const pollSimkl = useCallback(async () => {
    const targetProfileId = activeProfileIdRef.current;
    const code = simklDeviceCodeRef.current;
    if (!code) return;
    const token = await simklClient.pollPinToken(code.user_code);
    if (!token) {
      throw new Error(
        "Simkl has not approved this PIN yet. Please approve the code on Simkl.",
      );
    }
    if (activeProfileIdRef.current !== targetProfileId) return;
    traktClient.setProfile(targetProfileId);
    mdblistClient.setProfile(targetProfileId);
    simklClient.setProfile(targetProfileId);
    simklClient.setToken(token);
    setSimklConnected(true);
    setSimklDeviceCode(null);
    const previousPreferences = loadTrackingPreferences(targetProfileId);
    const mode = traktClient.isConnected
      ? ("trakt" as const)
      : ("simkl" as const);
    const upgradeMode = (current: TrackingPreferences["watchlistReadMode"]) =>
      current === "auto" ? mode : current;
    const nextPreferences: TrackingPreferences = {
      watchlistReadMode: upgradeMode(previousPreferences.watchlistReadMode),
      continueWatchingReadMode: upgradeMode(
        previousPreferences.continueWatchingReadMode,
      ),
      watchedReadMode: upgradeMode(previousPreferences.watchedReadMode),
      writeToTrakt: traktClient.isConnected && previousPreferences.writeToTrakt,
      writeToSimkl: true,
    };
    if (targetProfileId)
      saveTrackingPreferences(targetProfileId, nextPreferences);
    setTrackingPreferences(nextPreferences);
    if (targetProfileId) {
      await saveCloudTrackingSelection(authClient, targetProfileId, {
        provider: traktClient.isConnected ? "TRAKT" : "SIMKL",
        traktToken: traktClient.token,
        mdbListApiKey: mdblistClient.key,
        simklToken: token,
        trackingPreferences: nextPreferences,
        changedDomains: ["routing", "simkl"],
      }).catch(() => undefined);
    }
    if (activeProfileIdRef.current === targetProfileId) {
      await refreshData(targetProfileId);
    }
  }, [refreshData]);

  const disconnectSimkl = useCallback(async () => {
    const targetProfileId = activeProfileIdRef.current;
    simklClient.setProfile(targetProfileId);
    simklClient.disconnect();
    setSimklConnected(false);
    const current = loadTrackingPreferences(targetProfileId);
    const fallback = traktClient.isConnected
      ? ("trakt" as const)
      : mdblistClient.isConnected
        ? ("mdblist" as const)
        : ("auto" as const);
    const replaceSimkl = (mode: typeof current.watchlistReadMode) =>
      mode === "simkl" || mode === "both" ? fallback : mode;
    const nextPreferences: TrackingPreferences = {
      watchlistReadMode: replaceSimkl(current.watchlistReadMode),
      continueWatchingReadMode: replaceSimkl(current.continueWatchingReadMode),
      watchedReadMode: replaceSimkl(current.watchedReadMode),
      writeToTrakt: traktClient.isConnected && current.writeToTrakt,
      writeToSimkl: false,
    };
    if (targetProfileId)
      saveTrackingPreferences(targetProfileId, nextPreferences);
    setTrackingPreferences(nextPreferences);
    if (targetProfileId) {
      await saveCloudTrackingSelection(authClient, targetProfileId, {
        provider: traktClient.isConnected
          ? "TRAKT"
          : mdblistClient.isConnected
            ? "MDBLIST"
            : "NONE",
        traktToken: traktClient.token,
        mdbListApiKey: mdblistClient.key,
        simklToken: null,
        trackingPreferences: nextPreferences,
        changedDomains: ["routing", "simkl"],
      }).catch(() => undefined);
    }
    if (activeProfileIdRef.current === targetProfileId) {
      await refreshData(targetProfileId);
    }
  }, [refreshData]);

  const updateTrackingPreferences = useCallback(
    async (patch: Partial<TrackingPreferences>) => {
      const profileId = activeProfileIdRef.current;
      if (!profileId) return;
      const next = saveTrackingPreferences(profileId, {
        ...loadTrackingPreferences(profileId),
        ...patch,
      });
      setTrackingPreferences(next);
      await saveCloudTrackingSelection(authClient, profileId, {
        provider: traktClient.isConnected
          ? "TRAKT"
          : simklClient.isConnected
            ? "SIMKL"
            : mdblistClient.isConnected
              ? "MDBLIST"
              : "NONE",
        traktToken: traktClient.token,
        mdbListApiKey: mdblistClient.key,
        simklToken: simklClient.token,
        trackingPreferences: next,
        changedDomains: ["routing"],
      }).catch(() => undefined);
      await refreshData(profileId);
    },
    [refreshData],
  );

  // Watchlist list-source switcher. Returns the user's custom Trakt lists to
  // populate the dropdown (built-in Watchlist/Collection are added by the UI).
  const loadTraktLists = useCallback(async (): Promise<
    Array<{ id: string; name: string }>
  > => {
    if (!traktClient.isConnected) return [];
    const lists = await traktClient.userLists();
    return (lists as Array<Record<string, unknown>>)
      .map((list) => {
        const ids = (list.ids ?? {}) as Record<string, unknown>;
        const id = String(ids.trakt ?? ids.slug ?? "");
        const name = String(list.name ?? "").trim();
        return id && name ? { id, name } : null;
      })
      .filter((v): v is { id: string; name: string } => Boolean(v));
  }, []);

  // Fetch + hydrate a chosen list source into MediaItems. `source` is one of:
  // "watchlist", "collection", or "list:<id>".
  const fetchTraktListItems = useCallback(
    async (source: string, cacheKey: string): Promise<MediaItem[]> => {
      let rows: unknown[] = [];
      if (source === "collection") {
        const [movies, shows] = await Promise.all([
          traktClient.collection("movies"),
          traktClient.collection("shows"),
        ]);
        rows = [...(movies as unknown[]), ...(shows as unknown[])];
      } else if (source.startsWith("list:")) {
        rows = await traktClient.listItems(source.slice(5));
      } else {
        rows = await traktClient.watchlist();
      }
      const hydrated = await hydrateTraktItems(rows.map(traktItemToMedia));
      saveCachedList(cacheKey, hydrated, 200);
      return hydrated;
    },
    [],
  );

  // Returns cached items instantly (with a background refresh) when fresh, else
  // fetches. Cached per-source for instant re-selection.
  const loadTraktListItems = useCallback(
    async (source: string): Promise<MediaItem[]> => {
      if (!traktClient.isConnected) return [];
      const cacheKey = `arvio.web.traktlist.v2:${authClient.session?.userId ?? "local"}:${traktClient.currentProfileId}:${source}`;
      try {
        const cached = loadStored<{ at: number; items: MediaItem[] } | null>(
          cacheKey,
          null,
        );
        if (cached?.items?.length && Date.now() - cached.at < 30 * 60 * 1000) {
          void fetchTraktListItems(source, cacheKey).catch(() => undefined);
          return cached.items;
        }
      } catch {
        // ignore cache errors
      }
      return fetchTraktListItems(source, cacheKey);
    },
    [fetchTraktListItems],
  );

  const loadTrackerLibrary = useCallback(
    async (
      provider: "trakt" | "simkl",
      source: string,
    ): Promise<MediaItem[]> => {
      if (provider === "trakt") {
        if (!traktClient.isConnected)
          throw new Error("Connect Trakt in Settings.");
        if (source === "watched") {
          const [movies, shows] = await Promise.all([
            traktClient.watched("movies"),
            traktClient.watched("shows"),
          ]);
          return hydrateTraktItems(
            dedupeMedia(
              [...(movies as unknown[]), ...(shows as unknown[])].map(
                traktItemToMedia,
              ),
            ),
          );
        }
        return fetchTraktListItems(
          source,
          `arvio.web.traktlist.v2:${authClient.session?.userId ?? "local"}:${traktClient.currentProfileId}:${source}`,
        );
      }
      if (!simklClient.isConnected)
        throw new Error("Connect Simkl in Settings.");
      if (
        !["plantowatch", "watching", "completed", "hold", "dropped"].includes(
          source,
        )
      )
        throw new Error("Unknown Simkl library");
      const rows = await simklClient.library(
        source as "plantowatch" | "watching" | "completed" | "hold" | "dropped",
      );
      return hydrateTraktItems(dedupeMedia(rows.map(traktItemToMedia)));
    },
    [fetchTraktListItems],
  );

  const persistProfiles = useCallback(
    (next: Profile[], activeId: string | null) => {
      activeProfileIdRef.current = activeId;
      setProfiles(next);
      setActiveProfileId(activeId);
      saveStored(PROFILES_KEY, next);
      saveStored(ACTIVE_PROFILE_KEY, activeId);
      void saveCloudProfiles(authClient, next, activeId).catch(() => undefined);
    },
    [],
  );

  const selectProfile = useCallback(
    async (profile: Profile, pin?: string) => {
      if (
        profile.isLocked &&
        profile.pin &&
        !(await verifyProfilePin(pin ?? "", profile.pin))
      ) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Entsperre dieses Profil mit seiner PIN.",
            "Unlock this profile with its PIN.",
          ),
        );
        return;
      }
      const updated = profiles.map((p) =>
        p.id === profile.id ? { ...p, lastUsedAt: Date.now() } : p,
      );
      const switching = profile.id !== activeProfileId;
      persistProfiles(updated, profile.id);
      traktClient.setProfile(profile.id);
      mdblistClient.setProfile(profile.id);
      simklClient.setProfile(profile.id);
      setTraktConnected(traktClient.isConnected);
      setMdblistConnected(mdblistClient.isConnected);
      setSimklConnected(simklClient.isConnected);
      setManageMode(false);
      if (switching) {
        setDeviceCode(null);
        setSimklDeviceCode(null);
        // Drop the previous profile's rows and seed from the new profile's cache
        // so its Continue Watching paints instantly. refreshKeyRef (updated by the
        // refreshData call below) invalidates any in-flight refresh for the old
        // profile before it can write its rows over these.
        const accountId = authClient.session?.userId;
        const seededCw = readCachedList(cwCacheKeyFor(profile.id, accountId));
        cwSourceRef.current = seededCw.length ? "seed" : "none";
        setContinueWatching(seededCw);
        setCategories(
          seededCw.length
            ? [
                {
                  id: "continue_watching",
                  title: "Continue Watching",
                  items: seededCw,
                },
              ]
            : [],
        );
        setWatchlist(
          readCachedList(watchlistCacheKeyFor(profile.id, accountId)),
        );
        setWatchedKeys(new Set());
      }
      setView("app");
      setSection("home");
      void refreshData(profile.id);
    },
    [profiles, activeProfileId, persistProfiles, refreshData],
  );

  const createProfile = useCallback(
    async (name: string, avatarColor: number, avatarId: number) => {
      const profile = makeProfile(
        name || "Profile",
        avatarColor || randomProfileColor(),
        avatarId,
      );
      persistProfiles([...profiles, profile], activeProfileId);
    },
    [profiles, activeProfileId, persistProfiles],
  );

  const updateProfileAction = useCallback(
    async (profile: Profile) => {
      persistProfiles(
        profiles.map((p) => (p.id === profile.id ? profile : p)),
        activeProfileId,
      );
    },
    [profiles, activeProfileId, persistProfiles],
  );

  const deleteProfileAction = useCallback(
    async (id: string) => {
      const next = profiles.filter((p) => p.id !== id);
      persistProfiles(next, activeProfileId === id ? null : activeProfileId);
    },
    [profiles, activeProfileId, persistProfiles],
  );

  const switchProfile = useCallback(() => {
    setManageMode(false);
    setView("profiles");
  }, []);

  const goToLogin = useCallback(() => {
    if (config.selfHosted) {
      setView("login");
      return;
    }
    if (typeof window !== "undefined") {
      const redirectUri = window.location.origin + "/";
      const portalUrl = getAuthPortalUrl();
      window.location.href = `${portalUrl}?redirect_uri=${encodeURIComponent(redirectUri)}`;
    }
  }, []);
  const backToProfiles = useCallback(() => setView("profiles"), []);

  const [activeContextMenu, setActiveContextMenu] =
    useState<ContextMenuTarget | null>(null);

  const openContextMenu = useCallback((target: ContextMenuTarget) => {
    setActiveContextMenu(target);
  }, []);

  const closeContextMenu = useCallback(() => {
    setActiveContextMenu(null);
  }, []);

  const toggleWatchlist = useCallback(
    async (item: MediaItem) => {
      const inWatchlist = watchlist.some(
        (entry) => entry.mediaType === item.mediaType && entry.id === item.id,
      );
      const slim = slimCacheItem(item);
      const cacheKey = watchlistCacheKeyFor(
        activeProfileId,
        authClient.session?.userId,
      );
      const nextWatchlist = inWatchlist
        ? watchlist.filter(
            (entry) =>
              !(entry.mediaType === item.mediaType && entry.id === item.id),
          )
        : [slim, ...watchlist];
      setWatchlist(nextWatchlist);
      saveCachedList(cacheKey, nextWatchlist, 60);

      let trackerError: unknown = null;
      let cloudError: unknown = null;
      const provider = activeSyncProvider();
      if (provider !== "none") {
        const ref = {
          mediaType: item.mediaType,
          tmdbId: item.id,
          isAnime:
            item.mediaType === "tv" &&
            item.originalLanguage === "ja" &&
            Boolean(item.genreIds?.includes(16)),
        };
        try {
          if (inWatchlist) await syncClient().removeFromWatchlist(ref);
          else await syncClient().addToWatchlist(ref);
        } catch (err) {
          trackerError = err;
        }
      }
      try {
        if (authClient.session) {
          await saveCloudWatchlist(authClient, nextWatchlist, activeProfileId);
        }
      } catch (err) {
        cloudError = err;
      }

      if (trackerError && !cloudError) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            inWatchlist
              ? "Lokal und in StreamNet Cloud entfernt. Tracker-Sync fehlgeschlagen."
              : "Lokal und in StreamNet Cloud gespeichert. Tracker-Sync fehlgeschlagen.",
            inWatchlist
              ? "Removed locally and from StreamNet Cloud. Tracker sync failed."
              : "Saved locally and to StreamNet Cloud. Tracker sync failed.",
          ),
        );
      } else if (cloudError) {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            "Lokal aktualisiert, aber StreamNet Cloud konnte nicht gespeichert werden.",
            "Updated locally, but StreamNet Cloud could not be saved.",
          ),
        );
      } else {
        setToast(
          localize(
            settingsRef.current.uiLanguage,
            inWatchlist
              ? "Von der Merkliste entfernt."
              : "Zur Merkliste hinzugefügt.",
            inWatchlist ? "Removed from watchlist." : "Added to watchlist.",
          ),
        );
      }
    },
    [watchlist, activeProfileId, authClient],
  );

  const toggleWatched = useCallback(
    async (
      item: MediaItem,
      seasonNumber?: number | null,
      episodeNumber?: number | null,
      skipSync?: boolean,
    ) => {
      const currentlyWatched = isWatched(item, seasonNumber, episodeNumber);
      markWatchedLocally(
        {
          mediaType: item.mediaType,
          id: item.id,
          season: seasonNumber,
          episode: episodeNumber,
        },
        !currentlyWatched,
      );
      setToast(
        !currentlyWatched
          ? localize(
              settingsRef.current.uiLanguage,
              "Als gesehen markiert.",
              "Marked as watched.",
            )
          : localize(
              settingsRef.current.uiLanguage,
              "Als ungesehen markiert.",
              "Marked as unwatched.",
            ),
      );

      if (authClient.session) {
        try {
          await saveWatchedState(
            authClient,
            {
              id: item.id,
              mediaType: item.mediaType,
              seasonNumber: seasonNumber ?? item.seasonNumber ?? null,
              episodeNumber: episodeNumber ?? item.episodeNumber ?? null,
            },
            !currentlyWatched,
            activeProfileId,
          );
        } catch {
          // Cloud sync best effort
        }
      }

      if (!skipSync && activeSyncProvider() !== "none") {
        try {
          const ref = {
            mediaType: item.mediaType,
            tmdbId: item.id,
            season:
              typeof seasonNumber === "number"
                ? seasonNumber
                : (item.seasonNumber ?? undefined),
            episode:
              typeof episodeNumber === "number"
                ? episodeNumber
                : (item.episodeNumber ?? undefined),
            isAnime:
              item.mediaType === "tv" &&
              item.originalLanguage === "ja" &&
              Boolean(item.genreIds?.includes(16)),
          };
          if (!currentlyWatched) {
            await syncClient().addToHistory(ref);
          } else {
            await syncClient().removeFromHistory(ref);
          }
        } catch {
          // Sync best effort
        }
      }
    },
    [isWatched, markWatchedLocally, authClient, activeProfileId],
  );

  const removeFromContinueWatching = useCallback(
    async (item: MediaItem) => {
      const key = mediaWatchKey(item);
      const cacheKey = cwCacheKeyFor(
        activeProfileId,
        authClient.session?.userId,
      );

      setContinueWatching((prev) => {
        const next = prev.filter(
          (entry) =>
            mediaWatchKey(entry) !== key &&
            mediaWatchKey(entry) !== `${item.mediaType}:${item.id}`,
        );
        saveCachedList(cacheKey, next, 30);
        return next;
      });

      setCategories((prev) =>
        prev
          .map((cat) =>
            cat.id === "continue_watching"
              ? {
                  ...cat,
                  items: cat.items.filter(
                    (entry) =>
                      mediaWatchKey(entry) !== key &&
                      mediaWatchKey(entry) !== `${item.mediaType}:${item.id}`,
                  ),
                }
              : cat,
          )
          .filter((cat) => cat.id !== "continue_watching" || cat.items.length),
      );

      setToast(
        localize(
          settingsRef.current.uiLanguage,
          "Aus Weiterschauen entfernt.",
          "Removed from Continue Watching.",
        ),
      );

      if (authClient.session) {
        try {
          await removeContinueWatchingProgress(
            authClient,
            item,
            activeProfileId,
          );
        } catch {
          // Cloud sync best effort
        }
      }

      if (activeSyncProvider() !== "none") {
        try {
          await syncClient().dismissFromContinueWatching({
            mediaType: item.mediaType,
            tmdbId: item.id,
            season: item.seasonNumber,
            episode: item.episodeNumber,
          });
        } catch {
          // Sync best effort
        }
      }
    },
    [activeProfileId, authClient],
  );

  const value = useMemo<AppStore>(
    () => ({
      view,
      cloudLoginRequired,
      cloudProfilesHydrated,
      profiles,
      activeProfile,
      avatarImages,
      manageMode,
      setManageMode,
      selectProfile,
      createProfile,
      updateProfile: updateProfileAction,
      deleteProfile: deleteProfileAction,
      switchProfile,
      goToLogin,
      backToProfiles,
      section,
      setSection,
      settingsSectionRequest,
      clearSettingsSectionRequest,
      categories,
      catalogConfigs,
      loadCatalogRow,
      homeServerRows,
      continueWatching,
      watchlist,
      isWatched,
      isPartiallyWatched,
      markWatchedLocally,
      hero,
      setHeroPreview,
      selected,
      streams,
      selectedEpisode,
      loadEpisodeStreams,
      advanceEpisode,
      activeStream,
      activeChannel,
      addons,
      addonsReady,
      iptvSnapshot: isCurrentIptvSnapshot(
        iptvSnapshot,
        `${auth?.userId ?? "local"}:${activeProfileId ?? "local"}`,
        iptvPlaylistSignature(settings.iptvPlaylists),
      )
        ? iptvSnapshot
        : emptyIptv,
      query,
      setQuery,
      results,
      searchState,
      settingsSyncState,
      syncTimestamps,
      settings,
      setSettings,
      updateSettings,
      auth,
      cloudLive,
      traktConnected,
      mdblistConnected,
      simklConnected,
      trackingPreferences,
      updateTrackingPreferences,
      deviceCode,
      simklDeviceCode,
      busy,
      toast,
      setToast,
      refreshData,
      refreshIptv,
      loadIptvGuide,
      iptvGuideSettled: guideSettledState.ids,
      openDetails,
      closeDetails,
      playStream,
      playTrailer,
      playChannel,
      recordChannelPlayback,
      playCatchup,
      closePlayer,
      installAddon,
      removeAddon,
      setAddonsState,
      signIn,
      signOut,
      beginTrakt,
      pollTrakt,
      disconnectTrakt,
      connectMdblist,
      disconnectMdblist,
      beginSimkl,
      pollSimkl,
      disconnectSimkl,
      loadTraktLists,
      loadTraktListItems,
      loadTrackerLibrary,
      toggleWatchlist,
      toggleWatched,
      removeFromContinueWatching,
      canSearchIptvVod,
      searchIptvVod,
      linkIptvVod,
      activeContextMenu,
      openContextMenu,
      closeContextMenu,
    }),
    [
      view,
      cloudLoginRequired,
      cloudProfilesHydrated,
      profiles,
      activeProfile,
      activeProfileId,
      avatarImages,
      manageMode,
      selectProfile,
      createProfile,
      updateProfileAction,
      deleteProfileAction,
      switchProfile,
      goToLogin,
      backToProfiles,
      section,
      settingsSectionRequest,
      clearSettingsSectionRequest,
      categories,
      catalogConfigs,
      loadCatalogRow,
      homeServerRows,
      continueWatching,
      watchlist,
      isWatched,
      isPartiallyWatched,
      hero,
      heroPreview,
      selected,
      streams,
      selectedEpisode,
      loadEpisodeStreams,
      advanceEpisode,
      activeStream,
      activeChannel,
      addons,
      addonsReady,
      iptvSnapshot,
      query,
      results,
      searchState,
      settingsSyncState,
      settings,
      auth,
      cloudLive,
      traktConnected,
      mdblistConnected,
      simklConnected,
      trackingPreferences,
      deviceCode,
      simklDeviceCode,
      busy,
      toast,
      updateSettings,
      refreshData,
      openDetails,
      closeDetails,
      playStream,
      playTrailer,
      playChannel,
      recordChannelPlayback,
      playCatchup,
      closePlayer,
      refreshIptv,
      loadIptvGuide,
      guideSettledState,
      installAddon,
      removeAddon,
      setAddonsState,
      signIn,
      signOut,
      beginTrakt,
      pollTrakt,
      disconnectTrakt,
      connectMdblist,
      disconnectMdblist,
      beginSimkl,
      pollSimkl,
      disconnectSimkl,
      updateTrackingPreferences,
      loadTraktLists,
      loadTraktListItems,
      loadTrackerLibrary,
      toggleWatchlist,
      toggleWatched,
      removeFromContinueWatching,
      canSearchIptvVod,
      searchIptvVod,
      linkIptvVod,
      activeContextMenu,
      openContextMenu,
      closeContextMenu,
    ],
  );

  return <AppContext.Provider value={value}>{children}</AppContext.Provider>;
}
