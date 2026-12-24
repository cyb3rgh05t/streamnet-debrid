import type { AuthClient } from "./auth";
import { writeCatalogProfileState } from "./catalogSync.ts";
import { config } from "./config";
import {
  parseHomeServerConnectionJson,
  serializeHomeServerConnectionJson,
} from "./homeserver";
import { HttpError, jsonRequest } from "./http";
import { normalizeAccentName } from "./accent";
import { preferActiveCloudResumeRecord } from "./continueWatching";
import { mergeTvSessions, normalizeTvSession } from "./iptvSession";
import { normalizeIptvPlaylist as normalizeRuntimeIptvPlaylist } from "./iptv";
import { tmdbImageUrl } from "./mediaImages";
import { loadStored, saveStored } from "./storage";
import { getWebInstallId } from "./webInstallId";
import {
  mergeVodLinks,
  vodLinksFromPayload,
  type IptvManualVodLink,
  type VodLinksByTitle,
} from "./vodLinks.ts";
import { normalizeStreamingRegionSetting } from "./streamingRegion";
import type { TraktToken } from "./trakt";
import type { SimklToken } from "./simkl";
import type { TrackingPreferences, TrackingReadMode } from "./sync";
import type {
  AppSettings,
  InstalledAddon,
  IptvPlaylistEntry,
  MediaItem,
  Profile,
  QualityFilterConfig,
  WatchHistoryEntry,
} from "./types";

export interface CloudPayload {
  version: number;
  addons: InstalledAddon[];
  settings?: Partial<AppSettings>;
  updatedAt: number;
}

type RawPayload = Record<string, unknown>;

const payloadSnapshotKey = (userId: string) =>
  `arvio.web.cloudPayloadSnapshot.v1:${userId}`;
const payloadOutboxKey = (userId: string) =>
  `arvio.web.cloudPayloadOutbox.v1:${userId}`;

function savePayloadSnapshot(userId: string, payload: RawPayload) {
  saveStored(payloadSnapshotKey(userId), payload);
}

function queuePayload(userId: string, payload: RawPayload) {
  saveStored(payloadOutboxKey(userId), payload);
  savePayloadSnapshot(userId, payload);
}

function clearQueuedPayload(userId: string) {
  saveStored<RawPayload | null>(payloadOutboxKey(userId), null);
}

export function hasPendingCloudPayload(auth: AuthClient): boolean {
  return Boolean(
    auth.session &&
    loadStored<RawPayload | null>(payloadOutboxKey(auth.session.userId), null),
  );
}

interface AccountSyncPullResponse {
  payload?: RawPayload | string | null;
  source?: string | null;
  updatedAt?: string | null;
  revision?: number;
}

interface AndroidContinueWatchingItem {
  id?: number;
  title?: string;
  mediaType?: string;
  progress?: number;
  resumePositionSeconds?: number;
  durationSeconds?: number;
  season?: number | null;
  episode?: number | null;
  episodeTitle?: string | null;
  backdropPath?: string | null;
  episodeStillPath?: string | null;
  posterPath?: string | null;
  streamKey?: string | null;
  streamAddonId?: string | null;
  streamTitle?: string | null;
  updatedAtMs?: number;
}

interface AndroidWatchlistItem {
  addedAt?: number;
  backdropPath?: string | null;
  mediaType?: string;
  posterPath?: string | null;
  sourceOrder?: number;
  title?: string | null;
  tmdbId?: number | null;
}

interface AndroidIptvProfileState {
  lockedGroups?: string[];
  m3uUrl?: string;
  epgUrl?: string;
  playlists?: IptvPlaylistEntry[];
  stalkerPortalUrl?: string;
  stalkerMacAddress?: string;
  favoriteChannels?: string[];
  favoriteGroups?: string[];
  hiddenGroups?: string[];
  hiddenChannels?: string[];
  channelOrder?: string[];
  groupOrder?: string[];
  sortOrder?: string;
}

function canUseBackendSync(auth: AuthClient) {
  return Boolean(auth.session?.accessToken);
}

async function backendRequest<T>(
  auth: AuthClient,
  path: string,
  init: RequestInit = {},
) {
  const token = await auth.accessToken();
  return jsonRequest<T>(`/api/cloud-auth/${path.replace(/^\/+/, "")}`, {
    ...init,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(init.headers ?? {}),
    },
  });
}

function parsePayload(
  payload: RawPayload | string | null | undefined,
): RawPayload {
  if (!payload) return {};
  if (typeof payload === "string") {
    try {
      return (JSON.parse(payload) as RawPayload) ?? {};
    } catch {
      return {};
    }
  }
  return payload;
}

function parseNestedJson(value: unknown): unknown {
  if (typeof value !== "string") return value;
  const trimmed = value.trim();
  if (!trimmed || (!trimmed.startsWith("{") && !trimmed.startsWith("[")))
    return value;
  try {
    return JSON.parse(trimmed) as unknown;
  } catch {
    return value;
  }
}

function objectRecord<T = unknown>(value: unknown): Record<string, T> {
  const parsed = parseNestedJson(value);
  return parsed && typeof parsed === "object" && !Array.isArray(parsed)
    ? (parsed as Record<string, T>)
    : {};
}

function arrayValue<T = unknown>(value: unknown): T[] {
  const parsed = parseNestedJson(value);
  return Array.isArray(parsed) ? (parsed as T[]) : [];
}

function parseDismissedContinueWatching(value: unknown): Map<string, number> {
  const result = new Map<string, number>();
  const raw = typeof value === "string" ? value.trim() : "";
  if (!raw) return result;
  raw.split("|").forEach((entry) => {
    const split = entry.lastIndexOf(",");
    if (split <= 0) return;
    const key = entry.slice(0, split);
    const timestamp = Number(entry.slice(split + 1));
    if (key && Number.isFinite(timestamp)) result.set(key, timestamp);
  });
  return result;
}

function encodeDismissedContinueWatching(values: Map<string, number>): string {
  return [...values.entries()]
    .map(([key, timestamp]) => `${key},${timestamp}`)
    .join("|");
}

function continueWatchingDismissalKeys(item: {
  id: number;
  mediaType: MediaItem["mediaType"];
  seasonNumber?: number | null;
  episodeNumber?: number | null;
}) {
  const showKey =
    item.mediaType === "movie" ? `movie:${item.id}` : `tv:${item.id}`;
  const exactKey =
    item.mediaType === "tv" &&
    item.seasonNumber != null &&
    item.episodeNumber != null
      ? `${showKey}:${item.seasonNumber}:${item.episodeNumber}`
      : showKey;
  return { showKey, exactKey };
}

function updateProfileDismissals(
  root: RawPayload,
  profileId: string,
  update: (values: Map<string, number>) => void,
) {
  const byProfile = objectRecord<unknown>(
    root.dismissedContinueWatchingByProfile,
  );
  const values = parseDismissedContinueWatching(byProfile[profileId]);
  update(values);
  const encoded = encodeDismissedContinueWatching(values);
  if (encoded) byProfile[profileId] = encoded;
  else delete byProfile[profileId];
  root.dismissedContinueWatchingByProfile = byProfile;
}

function scopedValue<T>(
  root: RawPayload,
  key: string,
  profileId?: string | null,
): T | undefined {
  if (!profileId) return undefined;
  const byProfile = objectRecord<T>(root[key]);
  return parseNestedJson(byProfile[profileId]) as T | undefined;
}

function setScopedValue<T>(
  root: RawPayload,
  key: string,
  profileId: string,
  value: T,
) {
  const byProfile = objectRecord<T>(root[key]);
  byProfile[profileId] = value;
  root[key] = byProfile;
}

// ── Per-field last-writer-wins support (multi-device conflict resolution) ──
// Mirrors the Android CloudSyncRepository scheme: a scalar setting carries a per-field timestamp
// under `fieldUpdatedAt` ("g:accentColor", "p:<profileId>:autoPlayNext"). Only the fields this web
// session actually changed get their timestamp bumped, so the web can't revert a phone's newer
// change and its own changes are respected by the Android merge.
function bumpFieldTs(root: RawPayload, key: string, changedAt = Date.now()) {
  const map = (
    root.fieldUpdatedAt && typeof root.fieldUpdatedAt === "object"
      ? root.fieldUpdatedAt
      : {}
  ) as Record<string, number>;
  map[key] = changedAt;
  root.fieldUpdatedAt = map;
}

/** Value equality tolerant of object/array fields (avoids reference-inequality false positives). */
function sameFieldValue(a: unknown, b: unknown): boolean {
  if (a === b) return true;
  try {
    return JSON.stringify(a) === JSON.stringify(b);
  } catch {
    return false;
  }
}

function stringArray(value: unknown): string[] {
  return arrayValue(value)
    .map((item) => String(item ?? "").trim())
    .filter(Boolean);
}

function stringValue(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

function normalizeIptvPlaylist(
  value: unknown,
  fallbackId: string,
): IptvPlaylistEntry | null {
  const raw = objectRecord(value);
  const xtreamTriplet = [
    raw.host ?? raw.server ?? raw.portal ?? raw.baseUrl,
    raw.username ?? raw.user,
    raw.password ?? raw.pass,
  ]
    .map((item) => stringValue(item))
    .filter(Boolean);
  const m3uUrl =
    stringValue(
      raw.m3uUrl ??
        raw.m3u_url ??
        raw.url ??
        raw.uri ??
        raw.playlistUrl ??
        raw.playlist_url ??
        raw.xtreamUrl ??
        raw.xtream_url,
    ) || (xtreamTriplet.length >= 3 ? xtreamTriplet.join(" ") : "");
  if (!m3uUrl) return null;
  const id = stringValue(raw.id) || fallbackId;
  const name = stringValue(raw.name) || "Cloud IPTV";
  const epgUrl = stringValue(
    raw.epgUrl ?? raw.epg_url ?? raw.xmltvUrl ?? raw.xmltv_url,
  );
  return normalizeRuntimeIptvPlaylist(
    {
      id,
      name,
      m3uUrl,
      epgUrl,
      epgUrls: stringArray(raw.epgUrls ?? raw.epg_urls),
      enabled: raw.enabled !== false,
      streamNetHostOverride: stringValue(raw.streamNetHostOverride) || undefined,
    },
    Number(fallbackId.match(/\d+$/)?.[0] ?? 1) - 1,
  );
}

function normalizeIptvPlaylists(
  value: unknown,
  fallbackPrefix: string,
): IptvPlaylistEntry[] {
  const values = arrayValue(value);
  return values.length
    ? values
        .map((playlist, index) =>
          normalizeIptvPlaylist(playlist, `${fallbackPrefix}-${index + 1}`),
        )
        .filter((playlist): playlist is IptvPlaylistEntry => Boolean(playlist))
    : [];
}

function dedupeIptvPlaylists(playlists: IptvPlaylistEntry[]) {
  const seen = new Set<string>();
  return playlists.filter((playlist) => {
    const key = `${playlist.m3uUrl.trim()}|${playlist.epgUrl?.trim() ?? ""}`;
    if (!playlist.m3uUrl.trim() || seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

function androidSubtitleSize(size: number | string | undefined) {
  if (typeof size === "string") return size;
  if (!Number.isFinite(size)) return "Medium";
  if (Number(size) <= 85) return "Small";
  if (Number(size) >= 130) return "Large";
  return "Medium";
}

function webSubtitleSize(size: unknown) {
  const raw = String(size ?? "").toLowerCase();
  if (raw === "small") return 80;
  if (raw === "large") return 140;
  if (raw === "extra large" || raw === "xlarge") return 170;
  const parsed = Number(size);
  return Number.isFinite(parsed) ? parsed : 100;
}

function androidSubtitleColor(settings: AppSettings) {
  return (
    settings.subtitleColorName || webSubtitleColorName(settings.subtitleColor)
  );
}

function webSubtitleColorName(
  value: unknown,
): AppSettings["subtitleColorName"] {
  const raw = String(value ?? "")
    .trim()
    .toLowerCase();
  if (raw.includes("yellow") || raw === "#ffff00" || raw === "#ffeb3b")
    return "Yellow";
  if (raw.includes("green") || raw === "#00ff00" || raw === "#4caf50")
    return "Green";
  if (raw.includes("cyan") || raw === "#00ffff" || raw === "#00bcd4")
    return "Cyan";
  if (raw.includes("red") || raw === "#ff0000" || raw === "#f44336")
    return "Red";
  if (raw.includes("orange") || raw === "#ffa500" || raw === "#ff9800")
    return "Orange";
  if (raw.includes("blue") || raw === "#0000ff" || raw === "#2196f3")
    return "Blue";
  if (raw.includes("violet") || raw.includes("purple") || raw === "#8b5cf6")
    return "Violet";
  return "White";
}

function webSubtitleColor(value: unknown) {
  switch (webSubtitleColorName(value)) {
    case "Yellow":
      return "#ffeb3b";
    case "Green":
      return "#4caf50";
    case "Cyan":
      return "#00bcd4";
    case "Red":
      return "#f44336";
    case "Orange":
      return "#ff9800";
    case "Blue":
      return "#2196f3";
    case "Violet":
      return "#8b5cf6";
    default:
      return "#ffffff";
  }
}

function androidSubtitleOffset(value: AppSettings["subtitleOffset"]) {
  switch (value) {
    case "low":
      return "Low";
    case "medium":
      return "Medium";
    case "high":
      return "High";
    default:
      return "Bottom";
  }
}

function webSubtitleOffset(value: unknown): AppSettings["subtitleOffset"] {
  switch (
    String(value ?? "")
      .trim()
      .toLowerCase()
  ) {
    case "low":
      return "low";
    case "medium":
      return "medium";
    case "high":
      return "high";
    default:
      return "bottom";
  }
}

function androidSubtitleStyle(value: AppSettings["subtitleStyle"]) {
  if (value === "background") return "Background";
  if (value === "shadow" || value === "raised") return "Normal";
  return "Bold";
}

function webSubtitleStyle(value: unknown): AppSettings["subtitleStyle"] {
  switch (
    String(value ?? "")
      .trim()
      .toLowerCase()
  ) {
    case "background":
      return "background";
    case "normal":
      return "shadow";
    case "bold":
    case "outline":
    default:
      return "outline";
  }
}

function androidFrameRateMode(value: AppSettings["frameRateMatchingMode"]) {
  switch (value) {
    case "seamless":
      return "Seamless only";
    case "always":
      return "Always";
    default:
      return "Off";
  }
}

function webFrameRateMode(
  value: unknown,
): AppSettings["frameRateMatchingMode"] {
  switch (
    String(value ?? "")
      .trim()
      .toLowerCase()
  ) {
    case "seamless":
    case "seamless only":
    case "only if seamless":
    case "only_if_seamless":
      return "seamless";
    case "always":
      return "always";
    default:
      return "off";
  }
}

function normalizedDns(value: unknown): AppSettings["dnsProvider"] {
  const raw = String(value ?? "")
    .trim()
    .toLowerCase();
  if (raw.includes("cloudflare")) return "cloudflare";
  if (raw.includes("google")) return "google";
  if (raw.includes("adguard") || raw.includes("ad guard")) return "adguard";
  if (raw.includes("quad9")) return "quad9";
  return "system";
}

function validQualityFilters(value: unknown): QualityFilterConfig[] {
  const values = arrayValue(value);
  if (!values.length) return [];
  return values.reduce<QualityFilterConfig[]>((filters, item, index) => {
    const raw = objectRecord(item);
    const regexPattern = stringValue(raw.regexPattern);
    if (!regexPattern) return filters;
    filters.push({
      id: stringValue(raw.id) || `filter-${index + 1}`,
      deviceName: stringValue(raw.deviceName) || "Quality filter",
      regexPattern,
      enabled: raw.enabled !== false,
      createdAt: Number(raw.createdAt) || Date.now(),
    });
    return filters;
  }, []);
}

function androidQuality(value: AppSettings["autoPlayMinQuality"]) {
  switch (value) {
    case "hd":
      return "720p";
    case "fhd":
      return "1080p";
    case "4k":
      return "4K";
    default:
      return "Any";
  }
}

function webQuality(value: unknown): AppSettings["autoPlayMinQuality"] {
  switch (String(value ?? "").toLowerCase()) {
    case "720p":
    case "hd":
      return "hd";
    case "1080p":
    case "fhd":
    case "fullhd":
      return "fhd";
    case "4k":
    case "2160p":
    case "uhd":
      return "4k";
    default:
      return "any";
  }
}

function androidProfileSettings(settings: AppSettings) {
  return {
    accentColor: normalizeAccentName(settings.accentColor),
    defaultSubtitle: settings.defaultSubtitle || "Off",
    defaultAudioLanguage: settings.audioLanguage || "Auto (Original)",
    contentLanguage: settings.language || "en-US",
    streamingRegion: normalizeStreamingRegionSetting(settings.streamingRegion),
    trailerAutoPlay: settings.trailerAutoPlay,
    trailerSoundEnabled: settings.trailerSound,
    trailerDelaySeconds: settings.trailerDelaySeconds,
    trailerInCards: settings.trailerInCards,
    trailerCinemaMode: settings.trailerCinemaMode,
    clockFormat: settings.clockFormat,
    showBudget: settings.showBudget,
    showCertification: settings.showCertification,
    showLoadingStats: settings.showLoadingStats,
    spoilerBlurEnabled: settings.spoilerBlur,
    volumeBoostDb: Math.max(
      0,
      Math.min(15, Number(settings.volumeBoostDb) || 0),
    ),
    dnsProvider: settings.dnsProvider,
    subtitleUsageJson: "",
    subtitleSettingsUpdatedAt: Date.now(),
    subtitleSize: androidSubtitleSize(settings.subtitleSize),
    subtitleColor: androidSubtitleColor(settings),
    subtitleOffset: androidSubtitleOffset(settings.subtitleOffset),
    subtitleStyle: androidSubtitleStyle(settings.subtitleStyle),
    subtitleStylized: settings.subtitleStylized,
    secondarySubtitle: settings.secondarySubtitle || "Off",
    filterSubtitlesByLanguage: settings.filterSubtitlesByLanguage,
    homeServerConnectionJson: serializeHomeServerConnectionJson(
      settings.homeServers,
    ),
    torrServerBaseUrl: settings.torrServerBaseUrl || null,
    catalogueRowLayoutModes: settings.catalogueRowLayoutModes,
    cardLayoutMode:
      settings.cardLayoutMode === "poster" ? "Poster" : "Landscape",
    frameRateMatchingMode: androidFrameRateMode(settings.frameRateMatchingMode),
    autoPlayNext: settings.autoPlayNext,
    autoPlaySingleSource: settings.autoPlaySingleSource,
    autoPlayMinQuality: androidQuality(settings.autoPlayMinQuality),
    includeSpecials: settings.includeSpecials,
    qualityFilters: settings.qualityFilters,
    // Per profile since Android 2.6.023 (they used to be device-wide root fields).
    oledBlackBackground: settings.oledBlack,
    subtitleRemoveHearingImpaired: settings.removeHearingImpaired,
    subtitleAiEnabled: settings.aiSubtitlesEnabled,
    subtitleAiAutoSelect: settings.aiAutoSelect,
  };
}

export function settingsFromAndroidProfile(
  value: unknown,
): Partial<AppSettings> {
  const state = objectRecord(value);
  const partial: Partial<AppSettings> = {};
  if ("accentColor" in state)
    partial.accentColor = normalizeAccentName(state.accentColor);
  if ("defaultSubtitle" in state)
    partial.defaultSubtitle = String(state.defaultSubtitle || "");
  if ("defaultAudioLanguage" in state)
    partial.audioLanguage = String(state.defaultAudioLanguage || "");
  if ("contentLanguage" in state)
    partial.language = String(state.contentLanguage || "en-US");
  if ("streamingRegion" in state && state.streamingRegion != null)
    partial.streamingRegion = normalizeStreamingRegionSetting(
      state.streamingRegion,
    );
  if ("trailerAutoPlay" in state)
    partial.trailerAutoPlay = Boolean(state.trailerAutoPlay);
  if ("trailerSoundEnabled" in state)
    partial.trailerSound = Boolean(state.trailerSoundEnabled);
  if ("trailerDelaySeconds" in state)
    partial.trailerDelaySeconds = Number(state.trailerDelaySeconds) || 2;
  if ("trailerInCards" in state)
    partial.trailerInCards = Boolean(state.trailerInCards);
  if ("trailerCinemaMode" in state)
    partial.trailerCinemaMode = Boolean(state.trailerCinemaMode);
  if ("clockFormat" in state)
    partial.clockFormat = String(state.clockFormat) === "12h" ? "12h" : "24h";
  if ("showBudget" in state) partial.showBudget = Boolean(state.showBudget);
  if ("showCertification" in state)
    partial.showCertification = Boolean(state.showCertification);
  if ("showLoadingStats" in state)
    partial.showLoadingStats = Boolean(state.showLoadingStats);
  if ("spoilerBlurEnabled" in state)
    partial.spoilerBlur = Boolean(state.spoilerBlurEnabled);
  if ("volumeBoostDb" in state)
    partial.volumeBoostDb = Math.max(
      0,
      Math.min(15, Number(state.volumeBoostDb) || 0),
    );
  if ("includeSpecials" in state)
    partial.includeSpecials = Boolean(state.includeSpecials);
  if ("dnsProvider" in state)
    partial.dnsProvider = normalizedDns(state.dnsProvider);
  if ("subtitleSize" in state)
    partial.subtitleSize = webSubtitleSize(state.subtitleSize);
  if ("subtitleColor" in state) {
    partial.subtitleColorName = webSubtitleColorName(state.subtitleColor);
    partial.subtitleColor = webSubtitleColor(state.subtitleColor);
  }
  if ("subtitleOffset" in state)
    partial.subtitleOffset = webSubtitleOffset(state.subtitleOffset);
  if ("subtitleStyle" in state)
    partial.subtitleStyle = webSubtitleStyle(state.subtitleStyle);
  // AI subtitle translation — same cloud fields the Android app writes, so the
  // key/model configured on the TV work here without re-entry.
  if ("subtitleAiEnabled" in state)
    partial.aiSubtitlesEnabled = Boolean(state.subtitleAiEnabled);
  if ("subtitleAiAutoSelect" in state)
    partial.aiAutoSelect = Boolean(state.subtitleAiAutoSelect);
  if ("subtitleAiApiKey" in state)
    partial.aiApiKey = String(state.subtitleAiApiKey || "");
  // The web's model is a small enum while Android stores a full model id — only adopt a value that
  // is already in the web's vocabulary.
  if ("subtitleAiModel" in state) {
    const model = String(state.subtitleAiModel || "").toLowerCase();
    if (model === "off" || model === "groq" || model === "gemini")
      partial.aiSubtitleModel = model;
  }
  if ("oledBlackBackground" in state)
    partial.oledBlack = Boolean(state.oledBlackBackground);
  if ("subtitleRemoveHearingImpaired" in state)
    partial.removeHearingImpaired = Boolean(state.subtitleRemoveHearingImpaired);
  if ("subtitleStylized" in state)
    partial.subtitleStylized = Boolean(state.subtitleStylized);
  if ("secondarySubtitle" in state)
    partial.secondarySubtitle = String(state.secondarySubtitle || "");
  if ("filterSubtitlesByLanguage" in state)
    partial.filterSubtitlesByLanguage = Boolean(
      state.filterSubtitlesByLanguage,
    );
  if (
    "homeServerConnectionJson" in state &&
    typeof state.homeServerConnectionJson === "string"
  ) {
    const connectionJson = state.homeServerConnectionJson;
    if (!connectionJson.trim()) {
      partial.homeServers = [];
    } else {
      // The Android app writes { connections: [...] } with its own field names;
      // parseHomeServerConnectionJson handles that shape, a bare array, or a
      // single object, and maps to the web HomeServerConfig.
      const parsed = parseHomeServerConnectionJson(connectionJson);
      if (parsed.length) partial.homeServers = parsed;
    }
  }
  if ("cardLayoutMode" in state)
    partial.cardLayoutMode =
      String(state.cardLayoutMode).trim().toLowerCase() === "poster"
        ? "poster"
        : "landscape";
  if ("catalogueRowLayoutModes" in state) {
    const modes = objectRecord(state.catalogueRowLayoutModes);
    partial.catalogueRowLayoutModes = Object.fromEntries(
      Object.entries(modes).map(([rowKey, mode]) => [
        rowKey,
        String(mode).trim().toLowerCase() === "poster" ? "poster" : "landscape",
      ]),
    );
  }
  if ("frameRateMatchingMode" in state)
    partial.frameRateMatchingMode = webFrameRateMode(
      state.frameRateMatchingMode,
    );
  if ("autoPlayNext" in state)
    partial.autoPlayNext = Boolean(state.autoPlayNext);
  if ("autoPlaySingleSource" in state)
    partial.autoPlaySingleSource = Boolean(state.autoPlaySingleSource);
  if ("autoPlayMinQuality" in state)
    partial.autoPlayMinQuality = webQuality(state.autoPlayMinQuality);
  if ("torrServerBaseUrl" in state)
    partial.torrServerBaseUrl = stringValue(state.torrServerBaseUrl);
  if ("qualityFilters" in state) {
    const filters = validQualityFilters(state.qualityFilters);
    partial.qualityFilters = filters;
    if (filters.length) partial.qualityFilterPreset = "custom";
  }
  return partial;
}

function iptvFromAndroid(
  value: unknown,
  root?: RawPayload,
): Partial<AppSettings> {
  const state = objectRecord(value) as AndroidIptvProfileState;
  const rootState = root ?? {};
  const rootSettings = objectRecord(rootState.settings);
  const profilePlaylists = normalizeIptvPlaylists(
    state.playlists,
    "cloud-profile",
  );
  const rootSettingsPlaylists = normalizeIptvPlaylists(
    rootSettings.iptvPlaylists,
    "cloud-settings",
  );
  const rootPlaylists = normalizeIptvPlaylists(
    rootState.iptvPlaylists ?? rootState.playlists,
    "cloud-root",
  );
  const legacyM3uUrl =
    stringValue(state.m3uUrl) || stringValue(rootState.iptvM3uUrl);
  const legacyEpgUrl =
    stringValue(state.epgUrl) || stringValue(rootState.iptvEpgUrl);
  const legacyPlaylists = legacyM3uUrl
    ? [
        {
          id: "cloud-primary",
          name: "Cloud IPTV",
          m3uUrl: legacyM3uUrl,
          epgUrl: legacyEpgUrl,
          enabled: true,
        },
      ]
    : [];
  // An explicit per-profile playlist list is authoritative, including an empty
  // one. Legacy mirrors can be stale or belong to a different profile.
  const playlists =
    "playlists" in state
      ? profilePlaylists
      : dedupeIptvPlaylists([
          ...profilePlaylists,
          ...rootSettingsPlaylists,
          ...rootPlaylists,
          ...legacyPlaylists,
        ]);
  return {
    iptvPlaylists: playlists,
    favoriteChannelIds:
      value !== undefined
        ? stringArray(state.favoriteChannels)
        : stringArray(rootState.iptvFavoriteChannels),
    iptvTvSession: normalizeTvSession(
      (state as Record<string, unknown>).tvSession,
    ),
    favoriteGroupIds:
      value !== undefined
        ? stringArray(state.favoriteGroups)
        : stringArray(rootState.iptvFavoriteGroups),
    hiddenGroupIds: stringArray(state.hiddenGroups),
    hiddenChannelIds: stringArray(state.hiddenChannels),
    channelOrder: stringArray(state.channelOrder),
    lockedIptvGroupIds: stringArray(state.lockedGroups),
    groupOrder: stringArray(state.groupOrder),
    iptvSortOrder:
      state.sortOrder === "number" || state.sortOrder === "name"
        ? state.sortOrder
        : "provider",
    iptvStalkerUrl: stringValue(
      state.stalkerPortalUrl ?? rootState.iptvStalkerUrl,
    ),
    iptvStalkerMac: stringValue(
      state.stalkerMacAddress ?? rootState.iptvStalkerMac,
    ),
  };
}

function androidCwToHistory(
  item: AndroidContinueWatchingItem,
  profileId?: string | null,
): WatchHistoryEntry | null {
  const tmdbId = Number(item.id ?? 0);
  if (!tmdbId) return null;
  const mediaType =
    String(item.mediaType ?? "movie").toLowerCase() === "tv" ? "tv" : "movie";
  const duration = Math.max(0, Number(item.durationSeconds ?? 0));
  const position = Math.max(0, Number(item.resumePositionSeconds ?? 0));
  const progress = Math.max(
    0,
    Math.min(0.99, Number(item.progress ?? 0) / 100),
  );
  return {
    user_id: "",
    profile_id: profileId ?? null,
    media_type: mediaType,
    show_tmdb_id: tmdbId,
    season: item.season ?? null,
    episode: item.episode ?? null,
    title: item.title ?? null,
    episode_title: item.episodeTitle ?? null,
    progress,
    duration_seconds: duration,
    position_seconds: position,
    backdrop_path: item.backdropPath ?? null,
    episode_still_path: item.episodeStillPath ?? null,
    poster_path: item.posterPath ?? null,
    stream_key: item.streamKey ?? null,
    stream_addon_id: item.streamAddonId ?? null,
    stream_title: item.streamTitle ?? null,
    updated_at: item.updatedAtMs
      ? new Date(item.updatedAtMs).toISOString()
      : null,
  };
}

function historyToAndroidCw(
  entry: Omit<WatchHistoryEntry, "user_id">,
): AndroidContinueWatchingItem {
  return {
    id: entry.show_tmdb_id,
    title: entry.title ?? "",
    mediaType: entry.media_type === "tv" ? "TV" : "MOVIE",
    progress: Math.round(Math.max(0, Math.min(1, entry.progress)) * 100),
    resumePositionSeconds: entry.position_seconds ?? 0,
    durationSeconds: entry.duration_seconds ?? 0,
    season: entry.season ?? null,
    episode: entry.episode ?? null,
    episodeTitle: entry.episode_title ?? null,
    backdropPath: entry.backdrop_path ?? null,
    episodeStillPath: entry.episode_still_path ?? null,
    posterPath: entry.poster_path ?? null,
    streamKey: entry.stream_key ?? null,
    streamAddonId: entry.stream_addon_id ?? null,
    streamTitle: entry.stream_title ?? entry.source ?? null,
    updatedAtMs: entry.updated_at ? Date.parse(entry.updated_at) || 0 : 0,
  };
}

function continueWatchingIdentity(item: {
  mediaType?: string;
  id?: number;
  season?: number | null;
  episode?: number | null;
}) {
  const mediaType =
    String(item.mediaType ?? "movie").toLowerCase() === "tv" ? "tv" : "movie";
  return `${mediaType}:${item.id ?? 0}:${mediaType === "tv" ? `${item.season ?? ""}:${item.episode ?? ""}` : ""}`;
}

function androidContinueWatchingItems(
  root: RawPayload,
  profileId?: string | null,
): AndroidContinueWatchingItem[] {
  const readByProfile = (key: string) => {
    const byProfile = objectRecord<unknown>(root[key]);
    if (!Object.keys(byProfile).length)
      return [] as AndroidContinueWatchingItem[];
    return profileId
      ? arrayValue<AndroidContinueWatchingItem>(byProfile[profileId])
      : Object.values(byProfile).flatMap((items) =>
          arrayValue<AndroidContinueWatchingItem>(items),
        );
  };
  const scoped = [
    ...readByProfile("localContinueWatchingByProfile"),
    ...readByProfile("continueWatchingByProfile"),
    ...readByProfile("watchHistoryByProfile"),
  ];
  const hasScopedProfileState =
    Boolean(profileId) &&
    [
      "localContinueWatchingByProfile",
      "continueWatchingByProfile",
      "watchHistoryByProfile",
    ].some((key) =>
      Object.hasOwn(objectRecord<unknown>(root[key]), profileId!),
    );
  const global = hasScopedProfileState
    ? []
    : [
        ...arrayValue<AndroidContinueWatchingItem>(root.localContinueWatching),
        ...arrayValue<AndroidContinueWatchingItem>(root.continueWatching),
      ];
  const dismissedByProfile = objectRecord<unknown>(
    root.dismissedContinueWatchingByProfile,
  );
  const dismissed = profileId
    ? parseDismissedContinueWatching(dismissedByProfile[profileId])
    : new Map<string, number>();
  const newestByTitle = new Map<string, AndroidContinueWatchingItem>();
  for (const item of [...scoped, ...global]) {
    if (!item.id) continue;
    const mediaType =
      String(item.mediaType ?? "movie").toLowerCase() === "tv" ? "tv" : "movie";
    const showKey = `${mediaType}:${item.id}`;
    const exactKey =
      mediaType === "tv" && item.season != null && item.episode != null
        ? `${showKey}:${item.season}:${item.episode}`
        : showKey;
    const dismissedAt = Math.max(
      dismissed.get(showKey) ?? 0,
      dismissed.get(exactKey) ?? 0,
    );
    const updatedAt = Number(item.updatedAtMs ?? 0);
    if (dismissedAt > 0 && dismissedAt >= updatedAt) continue;
    const existing = newestByTitle.get(showKey);
    newestByTitle.set(showKey, preferActiveCloudResumeRecord(existing, item));
  }
  return [...newestByTitle.values()];
}

// A single app refresh calls pullRawPayload five times (payload, trakt token,
// continue watching, watchlist, profiles) — all reading the SAME account-sync
// document. Deduplicate: one in-flight pull is shared by all callers, and its
// result is cached briefly so the near-simultaneous reads become ONE backend
// (Netlify function) invocation instead of five. This is the single biggest
// per-user-per-session cut on the auth backend. Writes clear the cache so the
// next read is fresh.
let rawPayloadCache: {
  userId: string;
  at: number;
  payload: RawPayload;
} | null = null;
let rawPayloadInFlight: {
  userId: string;
  promise: Promise<RawPayload>;
} | null = null;
let rawPayloadRevision: { userId: string; revision: number } | null = null;
let rawPayloadGeneration = 0;
const RAW_PAYLOAD_TTL_MS = 5_000;

export function invalidateRawPayloadCache() {
  rawPayloadCache = null;
  rawPayloadInFlight = null;
  rawPayloadGeneration++;
}

export function getRawPayloadRevision(userId?: string): number {
  if (!userId || rawPayloadRevision?.userId !== userId) return 0;
  return rawPayloadRevision.revision;
}

/** Revision of the stored snapshot without downloading it; null when the backend cannot tell (older backends). */
export async function fetchRemoteRevision(
  auth: AuthClient,
): Promise<number | null> {
  if (!auth.session) return null;
  try {
    const response = await backendRequest<{ revision?: number }>(
      auth,
      "account-sync-revision",
      { method: "GET" },
    );
    const revision = Number(response?.revision);
    return Number.isSafeInteger(revision) && revision >= 0 ? revision : null;
  } catch {
    return null;
  }
}

async function fetchRawPayload(auth: AuthClient): Promise<RawPayload> {
  if (!auth.session) return {};
  const response = await backendRequest<AccountSyncPullResponse>(
    auth,
    "account-sync-pull",
    { method: "GET" },
  );
  const revision = Number(response.revision ?? 0);
  rawPayloadRevision = {
    userId: auth.session.userId,
    revision: Number.isSafeInteger(revision) && revision >= 0 ? revision : 0,
  };
  return parsePayload(response.payload);
}

/** Read the full account_sync_state payload object (shared with Android). */
export async function pullRawPayload(auth: AuthClient): Promise<RawPayload> {
  if (!auth.session) return {};
  const userId = auth.session.userId;
  if (
    rawPayloadCache &&
    rawPayloadCache.userId === userId &&
    Date.now() - rawPayloadCache.at < RAW_PAYLOAD_TTL_MS
  ) {
    return structuredClone(rawPayloadCache.payload);
  }
  if (rawPayloadInFlight && rawPayloadInFlight.userId === userId) {
    return structuredClone(await rawPayloadInFlight.promise);
  }
  const generation = rawPayloadGeneration;
  const promise = fetchRawPayload(auth)
    .then((payload) => {
      if (
        generation === rawPayloadGeneration &&
        auth.session?.userId === userId
      )
        rawPayloadCache = { userId, at: Date.now(), payload };
      savePayloadSnapshot(userId, payload);
      return payload;
    })
    .finally(() => {
      if (rawPayloadInFlight?.promise === promise) rawPayloadInFlight = null;
    });
  rawPayloadInFlight = { userId, promise };
  return structuredClone(await promise);
}

async function writeRawPayload(auth: AuthClient, payload: RawPayload) {
  if (!auth.session) return;
  payload.userId = auth.session.userId;
  payload.updatedAt = Date.now();
  const userId = auth.session.userId;
  const sourceDeviceId = getWebInstallId();
  if (canUseBackendSync(auth)) {
    const result = await backendRequest<{
      accepted?: boolean;
      reason?: string;
      revision?: number;
    }>(auth, "account-sync-push", {
      method: "POST",
      body: JSON.stringify({
        payload,
        ...(sourceDeviceId ? { sourceDeviceId } : {}),
        ...(rawPayloadRevision?.userId === userId
          ? { expectedRevision: rawPayloadRevision.revision }
          : {}),
      }),
    });
    if (result.accepted !== true) {
      invalidateRawPayloadCache();
      throw new Error(
        "Cloud did not accept your changes. They remain queued on this device; retry sync.",
      );
    }
    if (Number.isSafeInteger(result.revision)) {
      rawPayloadRevision = { userId, revision: result.revision! };
    }
    // The server merges concurrent device edits. Read its acknowledged result,
    // not our submitted document (which may omit those edits).
    if (auth.session?.userId === userId) invalidateRawPayloadCache();
    savePayloadSnapshot(userId, payload);
    clearQueuedPayload(userId);
  }
}

export async function flushCloudPayloadOutbox(auth: AuthClient): Promise<void> {
  const userId = auth.session?.userId;
  if (!userId) return;
  const pending = loadStored<RawPayload | null>(payloadOutboxKey(userId), null);
  if (!pending) return;
  // The backend merges timestamped fields and item-level playback records. A
  // queued offline snapshot intentionally omits CAS so a newer server revision
  // can merge it instead of rejecting it as stale.
  rawPayloadRevision = null;
  await writeRawPayload(auth, structuredClone(pending));
}

/**
 * Read-modify-write the shared payload, preserving keys this app doesn't own
 * (e.g. Android's profiles / avatar images). Mirrors Android's
 * AuthRepository.mutateAccountSyncPayload.
 */
const mutationQueues = new Map<string, Promise<void>>();

export async function mutateCloudPayload(
  auth: AuthClient,
  mutator: (root: RawPayload) => void,
) {
  if (!auth.session) return;
  const userId = auth.session.userId;
  const task = (mutationQueues.get(userId) ?? Promise.resolve())
    .catch(() => undefined)
    .then(async () => {
      for (let attempt = 0; attempt < 2; attempt++) {
        if (auth.session?.userId !== userId)
          throw new Error("Account changed before sync completed");
        // A recent read cache can predate another device's change. Mutations must
        // start from a fresh snapshot, not echo that stale cached account back.
        invalidateRawPayloadCache();
        let root: RawPayload;
        try {
          await flushCloudPayloadOutbox(auth);
          root = await pullRawPayload(auth);
        } catch {
          root = structuredClone(
            loadStored<RawPayload | null>(payloadOutboxKey(userId), null) ??
              loadStored<RawPayload>(payloadSnapshotKey(userId), {}),
          );
          if (!Object.keys(root).length)
            throw new Error("Cloud snapshot unavailable while offline");
        }
        if (auth.session?.userId !== userId)
          throw new Error("Account changed before sync completed");
        mutator(root);
        try {
          await writeRawPayload(auth, root);
          return;
        } catch (error) {
          if (
            !(error instanceof HttpError) ||
            error.status !== 409 ||
            attempt > 0
          )
            queuePayload(userId, root);
          throw error;
        }
      }
    });
  mutationQueues.set(userId, task);
  try {
    await task;
  } finally {
    if (mutationQueues.get(userId) === task) mutationQueues.delete(userId);
  }
}

export async function pullCloudPayload(
  auth: AuthClient,
  profileId?: string | null,
): Promise<CloudPayload> {
  const root = await pullRawPayload(auth);
  const profileSettings = settingsFromAndroidProfile(
    scopedValue(root, "profileSettingsById", profileId),
  );
  const iptvSettings = iptvFromAndroid(
    scopedValue(root, "iptvByProfile", profileId),
    root,
  );
  const profileCatalogs = scopedValue<AppSettings["catalogs"]>(
    root,
    "catalogsByProfile",
    profileId,
  );
  const hiddenPreinstalledCatalogIds = scopedValue<string[]>(
    root,
    "hiddenPreinstalledByProfile",
    profileId,
  );
  const hiddenAddonCatalogIds = scopedValue<string[]>(root, "hiddenAddonByProfile", profileId);
  const hiddenCustomCatalogIds = scopedValue<string[]>(root, "hiddenCustomByProfile", profileId);
  const hiddenCatalogIds = [hiddenPreinstalledCatalogIds, hiddenAddonCatalogIds, hiddenCustomCatalogIds]
    .some((ids) => ids !== undefined)
    ? [...new Set([
      ...(hiddenPreinstalledCatalogIds || []),
      ...(hiddenAddonCatalogIds || []),
      ...(hiddenCustomCatalogIds || []),
    ])]
    : undefined;
  const hiddenHomeServerCatalogIds = scopedValue<string[]>(
    root,
    "hiddenHomeServerByProfile",
    profileId,
  );
  const profileAddons = scopedValue<InstalledAddon[]>(
    root,
    "addonsByProfile",
    profileId,
  );
  const legacySettings = objectRecord<unknown>(
    root.settings,
  ) as Partial<AppSettings>;
  delete legacySettings.customTmdbApiKey;
  delete legacySettings.customTvdbApiKey;
  delete legacySettings.customTvdbUserPin;
  const legacyCatalogs = arrayValue(root.catalogs) as AppSettings["catalogs"];
  const legacyHiddenCatalogIds = arrayValue<string>(
    root.hiddenPreinstalledCatalogs,
  );
  // Canonical, timestamp-managed GLOBAL settings live at the top level of the payload (written by
  // Android with per-field timestamps), NOT in the legacy `root.settings` blob. Map them so an
  // Android change (accent color, AI subtitles, etc.) is actually visible on web.
  const globalSettings: Partial<AppSettings> = {};
  if ("accentColor" in root && !("accentColor" in profileSettings))
    globalSettings.accentColor = normalizeAccentName(root.accentColor);
  // oledBlack, the AI toggles and hearing-impaired filtering are per-profile now; the root copies
  // (written by older apps / mirroring Android's active profile) are only a fallback.
  if ("oledBlackBackground" in root && !("oledBlack" in profileSettings))
    globalSettings.oledBlack = Boolean(root.oledBlackBackground);
  if ("customUserAgent" in root)
    globalSettings.customUserAgent = String(root.customUserAgent ?? "");
  if ("skipProfileSelection" in root)
    globalSettings.skipProfileSelection = Boolean(root.skipProfileSelection);
  if ("subtitleAiEnabled" in root && !("aiSubtitlesEnabled" in profileSettings))
    globalSettings.aiSubtitlesEnabled = Boolean(root.subtitleAiEnabled);
  if ("subtitleAiAutoSelect" in root && !("aiAutoSelect" in profileSettings))
    globalSettings.aiAutoSelect = Boolean(root.subtitleAiAutoSelect);
  if ("subtitleAiApiKey" in root)
    globalSettings.aiApiKey = String(root.subtitleAiApiKey ?? "");
  // The web's model is a small enum ("off"/"groq"/"gemini") while Android stores a full model id —
  // only adopt the value when it's already in the web's vocabulary (i.e. the web wrote it last).
  if ("subtitleAiModel" in root && !("aiSubtitleModel" in profileSettings)) {
    const model = String(root.subtitleAiModel ?? "");
    if (model === "off" || model === "groq" || model === "gemini")
      globalSettings.aiSubtitleModel = model;
  }
  if (
    "subtitleRemoveHearingImpaired" in root &&
    !("removeHearingImpaired" in profileSettings)
  )
    globalSettings.removeHearingImpaired = Boolean(
      root.subtitleRemoveHearingImpaired,
    );
  return {
    version: typeof root.version === "number" ? root.version : 1,
    // Union the per-profile scope with the global list. An empty/partial profile
    // scope must never hide the shared library (that was a wipe amplifier).
    addons: unionAddons(
      arrayValue<InstalledAddon>(profileAddons),
      arrayValue<InstalledAddon>(root.addons),
    ),
    settings: {
      ...legacySettings,
      ...profileSettings,
      ...globalSettings,
      ...iptvSettings,
      ...(profileCatalogs !== undefined
        ? { catalogs: arrayValue(profileCatalogs) as AppSettings["catalogs"] }
        : legacyCatalogs.length
          ? { catalogs: legacyCatalogs }
          : {}),
      ...(hiddenCatalogIds !== undefined
        ? { hiddenCatalogIds: arrayValue<string>(hiddenCatalogIds) }
        : legacyHiddenCatalogIds.length
          ? { hiddenCatalogIds: legacyHiddenCatalogIds }
          : {}),
      ...(hiddenHomeServerCatalogIds !== undefined
        ? {
            hiddenHomeServerCatalogIds: arrayValue<string>(
              hiddenHomeServerCatalogIds,
            ),
          }
        : {}),
    },
    updatedAt: typeof root.updatedAt === "number" ? root.updatedAt : 0,
  };
}

function unionAddons(
  primary: InstalledAddon[],
  existing: unknown,
): InstalledAddon[] {
  const byKey = new Map<string, InstalledAddon>();
  for (const addon of [...primary, ...arrayValue<InstalledAddon>(existing)]) {
    const key = addon?.manifestUrl || addon?.id;
    if (key && !byKey.has(key)) byKey.set(key, addon);
  }
  return [...byKey.values()];
}

function addonKey(addon: InstalledAddon): string {
  return addon.manifestUrl || addon.id;
}

function preserveAddonActivation(
  addon: InstalledAddon,
  activationSource: InstalledAddon | undefined,
): InstalledAddon {
  if (!activationSource) return addon;
  const next = { ...addon } as InstalledAddon & { isEnabled?: boolean };
  const source = activationSource as InstalledAddon & { isEnabled?: boolean };
  if (Object.hasOwn(source, "enabled")) next.enabled = source.enabled !== false;
  if (Object.hasOwn(source, "isEnabled")) {
    next.isEnabled = source.isEnabled !== false;
  }
  return next;
}

export async function saveCloudAddons(
  auth: AuthClient,
  addons: InstalledAddon[],
  profileId?: string | null,
  options: { removedIds?: string[] } = {},
) {
  const removed = new Set(options.removedIds ?? []);
  await mutateCloudPayload(auth, (root) => {
    root.version = 2;
    // Addon writes are union-based and can only shrink via an explicit remove
    // list. This makes it impossible for a stale/empty in-memory list — or an
    // empty per-profile scope — to wipe the shared library. A removal drops the
    // id from every scope; everything else is merged in.
    const applyRemovals = (list: InstalledAddon[]) =>
      list.filter((a) => !removed.has(a.id));
    const previousAccountAddons = arrayValue<InstalledAddon>(root.addons);
    const previousAccountByKey = new Map(
      previousAccountAddons.map((addon) => [addonKey(addon), addon]),
    );
    const accountAddons = applyRemovals(
      unionAddons(addons, previousAccountAddons),
    ).map((addon) =>
      preserveAddonActivation(addon, previousAccountByKey.get(addonKey(addon))),
    );
    root.addons = accountAddons;

    const profileIds = new Set<string>();
    for (const profile of arrayValue<Profile>(root.profiles)) {
      if (profile?.id) profileIds.add(profile.id);
    }
    for (const id of Object.keys(objectRecord(root.addonsByProfile))) {
      profileIds.add(id);
    }
    if (profileId) profileIds.add(profileId);

    const incomingByKey = new Map(
      addons.map((addon) => [addonKey(addon), addon]),
    );
    for (const id of profileIds) {
      const scoped = arrayValue<InstalledAddon>(
        scopedValue<InstalledAddon[]>(root, "addonsByProfile", id),
      );
      const scopedByKey = new Map(
        scoped.map((addon) => [addonKey(addon), addon]),
      );
      const profileAddons = accountAddons.map((addon) => {
        const activationSource =
          id === profileId
            ? (incomingByKey.get(addonKey(addon)) ??
              scopedByKey.get(addonKey(addon)))
            : scopedByKey.get(addonKey(addon));
        return preserveAddonActivation(addon, activationSource);
      });
      setScopedValue(root, "addonsByProfile", id, profileAddons);
    }
    // Set-level timestamp: lets Android tell an intentional "removed everything" from a blank pull,
    // so removing the last add-on(s) from web actually propagates (reconcileAddonsWithCloud).
    root.addonsUpdatedAt = Date.now();
  });
}

function androidIptvSettings(settings: AppSettings): Record<string, unknown> {
  return {
    m3uUrl: settings.iptvPlaylists[0]?.m3uUrl ?? "",
    epgUrl: settings.iptvPlaylists[0]?.epgUrl ?? "",
    playlists: settings.iptvPlaylists,
    stalkerPortalUrl: settings.iptvStalkerUrl,
    stalkerMacAddress: settings.iptvStalkerMac,
    favoriteChannels: settings.favoriteChannelIds,
    tvSession: normalizeTvSession(settings.iptvTvSession),
    favoriteGroups: settings.favoriteGroupIds,
    hiddenGroups: settings.hiddenGroupIds,
    hiddenChannels: settings.hiddenChannelIds ?? [],
    channelOrder: settings.channelOrder ?? [],
    groupOrder: settings.groupOrder,
    sortOrder: settings.iptvSortOrder ?? "provider",
  };
}

const GROUP_PREFERENCE_FIELDS = new Set([
  "hiddenGroups",
  "groupOrder",
  "hiddenChannels",
  "channelOrder",
]);

function mergeFavoriteEdits(
  remote: string[],
  local: string[],
  baseline: string[],
): string[] {
  const base = new Set(baseline);
  const remoteSet = new Set(remote);
  const localSet = new Set(local);
  // Apply this device's additions/removals/order, retaining additions from
  // other devices and not resurrecting favorites they have already removed.
  return [
    ...new Set([
      ...local.filter((id) => !base.has(id) || remoteSet.has(id)),
      ...remote.filter((id) => !base.has(id) && !localSet.has(id)),
    ]),
  ];
}

export function mergeIptvSettings(
  existing: Record<string, unknown>,
  settings: AppSettings,
  baseline?: AppSettings | null,
) {
  const incoming = androidIptvSettings(settings);
  const base = baseline ? androidIptvSettings(baseline) : null;
  const merged = { ...existing };
  let groupPreferencesChanged = false;
  for (const [field, value] of Object.entries(incoming)) {
    if (base && sameFieldValue(value, base[field])) continue;
    if (GROUP_PREFERENCE_FIELDS.has(field)) groupPreferencesChanged = true;
    if (field === "tvSession") {
      merged[field] = mergeTvSessions(existing[field], value);
      continue;
    }
    merged[field] =
      base &&
      field in existing &&
      (field === "favoriteChannels" || field === "favoriteGroups")
        ? mergeFavoriteEdits(
            stringArray(existing[field]),
            stringArray(value),
            stringArray(base[field]),
          )
        : value;
  }
  // Android resolves hidden/ordered groups and channels by this stamp; without it a newer web edit
  // would lose against any older local change on the phone.
  if (groupPreferencesChanged) merged.groupPreferencesUpdatedAt = Date.now();
  return merged;
}

export async function saveCloudSettings(
  auth: AuthClient,
  settings: AppSettings,
  addons: InstalledAddon[],
  profileId?: string | null,
  profiles: Profile[] = [],
  // The web session's last-synced settings (same profile). Used to detect which fields THIS session
  // actually changed, so we only assert (and timestamp) those — never reverting a field a phone
  // changed. Null → treat every field as changed (bootstrap / after a profile switch).
  baseline?: AppSettings | null,
  changedAt = Date.now(),
) {
  await mutateCloudPayload(auth, (root) => {
    root.version = 2;
    root.updatedAt = Date.now();
    // Settings saves intentionally do NOT touch root.addons: addon writes go
    // exclusively through saveCloudAddons (merge-protected). A stale session's
    // partial in-memory addon list must never leak into the shared payload.
    void addons;
    const {
      customTmdbApiKey: _k1,
      customTvdbApiKey: _k2,
      customTvdbUserPin: _k3,
      ...sanitizedSettings
    } = settings;
    root.settings = sanitizedSettings;

    // ── Genuine global settings that Android merges by per-field timestamp. Only write + bump the
    //    timestamp when the web actually changed the field vs its baseline; otherwise leave the
    //    (freshly read-modify-written) cloud value so a phone's newer change survives.
    const globalFields: Array<[string, unknown, unknown]> = [
      [
        "accentColor",
        normalizeAccentName(settings.accentColor),
        baseline?.accentColor,
      ],
      [
        "skipProfileSelection",
        settings.skipProfileSelection,
        baseline?.skipProfileSelection,
      ],
      ["customUserAgent", settings.customUserAgent, baseline?.customUserAgent],
      ["dnsProvider", settings.dnsProvider, baseline?.dnsProvider],
      ["subtitleAiApiKey", settings.aiApiKey, baseline?.aiApiKey],
    ];
    for (const [rootKey, newVal, baseVal] of globalFields) {
      if (!baseline || !sameFieldValue(newVal, baseVal)) {
        root[rootKey] = newVal;
        bumpFieldTs(root, `g:${rootKey}`, changedAt);
      }
    }
    root.focusBorderColor = normalizeAccentName(settings.accentColor); // mirror of accentColor (not a merge key)

    // ── Root legacy flat mirrors: only OLD Android clients read these (current clients read
    //    profileSettingsById below). Kept for backward compat; not timestamp-managed.
    root.defaultSubtitle = settings.defaultSubtitle || "Off";
    root.defaultAudioLanguage = settings.audioLanguage || "Auto (Original)";
    root.cardLayoutMode =
      settings.cardLayoutMode === "poster" ? "Poster" : "Landscape";
    root.frameRateMatchingMode = androidFrameRateMode(
      settings.frameRateMatchingMode,
    );
    root.autoPlayNext = settings.autoPlayNext;
    root.autoPlaySingleSource = settings.autoPlaySingleSource;
    root.autoPlayMinQuality = androidQuality(settings.autoPlayMinQuality);
    root.includeSpecials = settings.includeSpecials;
    root.torrServerBaseUrl = settings.torrServerBaseUrl;
    root.qualityFilters = settings.qualityFilters;
    root.catalogs = settings.catalogs;
    root.hiddenPreinstalledCatalogs = settings.hiddenCatalogIds;

    const iptvExisting = objectRecord(
      scopedValue(root, "iptvByProfile", profileId),
    );
    const iptv = mergeIptvSettings(iptvExisting, settings, baseline);
    root.iptvFavoriteChannels = iptv.favoriteChannels;
    root.iptvFavoriteGroups = iptv.favoriteGroups;
    root.iptvStalkerUrl = iptv.stalkerPortalUrl;
    root.iptvStalkerMac = iptv.stalkerMacAddress;
    root.iptvM3uUrl = iptv.m3uUrl;
    root.iptvEpgUrl = iptv.epgUrl;
    root.settings = { ...sanitizedSettings, ...iptvFromAndroid(iptv) };

    if (profiles.length) root.profiles = profiles;
    if (profileId) {
      // ── Per-profile settings: merge field-by-field over the freshly-read cloud object. Only
      //    web-changed fields are overwritten + timestamped; everything else keeps the cloud value.
      const newProfile = androidProfileSettings(settings) as Record<
        string,
        unknown
      >;
      const baseProfile = baseline
        ? (androidProfileSettings(baseline) as Record<string, unknown>)
        : null;
      const existing = (scopedValue<Record<string, unknown>>(
        root,
        "profileSettingsById",
        profileId,
      ) ?? {}) as Record<string, unknown>;
      const merged: Record<string, unknown> = { ...existing };
      // Fields the web doesn't genuinely own (always sends empty) — never write them, so they can't
      // wipe a phone's value. defaultSubtitle keeps its own timestamp logic (handled below).
      const skip = new Set([
        "subtitleUsageJson",
        "defaultSubtitle",
        "subtitleSettingsUpdatedAt",
      ]);
      for (const field of Object.keys(newProfile)) {
        if (skip.has(field)) continue;
        if (
          !baseProfile ||
          !sameFieldValue(newProfile[field], baseProfile[field])
        ) {
          merged[field] =
            field === "catalogueRowLayoutModes"
              ? {
                  ...objectRecord(merged[field]),
                  ...objectRecord(newProfile[field]),
                }
              : newProfile[field];
          bumpFieldTs(root, `p:${profileId}:${field}`, changedAt);
        }
      }
      // defaultSubtitle uses Android's own subtitleSettingsUpdatedAt LWW — assert it only when the
      // web actually changed it, bumping that timestamp so Android adopts it.
      if (
        !baseline ||
        !sameFieldValue(settings.defaultSubtitle, baseline.defaultSubtitle)
      ) {
        merged.defaultSubtitle = settings.defaultSubtitle || "Off";
        merged.subtitleSettingsUpdatedAt = changedAt;
      }
      setScopedValue(root, "profileSettingsById", profileId, merged);
      // NOTE: settings saves must NOT touch add-ons. Android now reconciles add-ons to the cloud
      // authoritatively, so writing this session's (possibly stale) add-on list here could delete an
      // add-on installed on another device. Add-ons are written exclusively by saveCloudAddons().
      writeCatalogProfileState(root, profileId, settings, baseline, changedAt);
      const newIptv = androidIptvSettings(settings);
      const baseIptv = baseline ? androidIptvSettings(baseline) : null;
      for (const [field, value] of Object.entries(newIptv)) {
        if (!baseIptv || !sameFieldValue(value, baseIptv[field])) {
          bumpFieldTs(root, `i:${profileId}:${field}`, changedAt);
        }
      }
      setScopedValue(root, "iptvByProfile", profileId, iptv);
    }
  });
}

export interface CloudProfiles {
  profiles: Profile[];
  activeProfileId: string | null;
  avatarImages: Record<string, string>;
}

export async function pullCloudProfiles(
  auth: AuthClient,
): Promise<CloudProfiles> {
  const root = await pullRawPayload(auth);
  return {
    profiles: arrayValue<Profile>(root.profiles),
    activeProfileId:
      typeof root.activeProfileId === "string" ? root.activeProfileId : null,
    avatarImages: objectRecord<string>(root.profileAvatarImagesById),
  };
}

export type CloudTrackingProvider = "NONE" | "TRAKT" | "MDBLIST" | "SIMKL";
export type CloudTrackingDomain = "routing" | "trakt" | "simkl" | "mdblist";

export interface CloudTrackingSelection {
  provider: CloudTrackingProvider;
  traktToken: TraktToken | null;
  mdbListApiKey: string | null;
  simklToken: SimklToken | null;
  trackingPreferences?: TrackingPreferences;
  changedDomains?: CloudTrackingDomain[];
}

export interface CloudTrackingSnapshot extends CloudTrackingSelection {
  hasCloudState: boolean;
  needsCleanup: boolean;
}

function normalizeCloudTrackingProvider(
  value: unknown,
): CloudTrackingProvider | null {
  const normalized =
    typeof value === "string" ? value.trim().toUpperCase() : "";
  return normalized === "NONE" ||
    normalized === "TRAKT" ||
    normalized === "MDBLIST" ||
    normalized === "SIMKL"
    ? normalized
    : null;
}

function normalizeTrackingReadMode(
  value: unknown,
  fallback: TrackingReadMode,
): TrackingReadMode {
  const normalized =
    typeof value === "string" ? value.trim().toLowerCase() : "";
  return normalized === "auto" ||
    normalized === "trakt" ||
    normalized === "simkl" ||
    normalized === "both" ||
    normalized === "mdblist"
    ? normalized
    : fallback;
}

function readCloudTraktToken(
  root: RawPayload,
  profileId: string,
): TraktToken | null {
  const tokensByProfile = objectRecord<{
    accessToken?: string;
    refreshToken?: string;
    expiresAt?: number;
    access_token?: string;
    refresh_token?: string;
    expires_at?: number;
  }>(root.traktTokens);
  const token = tokensByProfile[profileId];
  const accessToken = token?.accessToken ?? token?.access_token;
  const refreshToken = token?.refreshToken ?? token?.refresh_token;
  const rawExpiresAt = token?.expiresAt ?? token?.expires_at ?? 0;
  const expiresAt =
    rawExpiresAt > 0 && rawExpiresAt < 1_000_000_000_000
      ? rawExpiresAt * 1000
      : rawExpiresAt;
  if (!accessToken || !refreshToken) return null;
  return {
    access_token: accessToken,
    refresh_token: refreshToken,
    expires_at: expiresAt,
  };
}

function readCloudSimklToken(
  root: RawPayload,
  profileId: string,
): SimklToken | null {
  const directTokens = objectRecord<{
    access_token?: string;
    accessToken?: string;
  }>(root.simklTokens);
  const selections = objectRecord<{
    provider?: string;
    simklAccessToken?: string;
    simklCredentialUpdatedAt?: number;
  }>(root.mdbListSyncByProfile);
  const direct = directTokens[profileId];
  const selection = selections[profileId];
  const hasCanonicalCredentialState =
    Number(selection?.simklCredentialUpdatedAt ?? 0) > 0;
  const accessToken = hasCanonicalCredentialState
    ? selection?.simklAccessToken
    : (direct?.access_token ??
      direct?.accessToken ??
      selection?.simklAccessToken);
  return accessToken ? { access_token: accessToken } : null;
}

export async function pullCloudTrackingSelection(
  auth: AuthClient,
  profileId?: string | null,
): Promise<CloudTrackingSnapshot> {
  if (!profileId) {
    return {
      provider: "NONE",
      traktToken: null,
      mdbListApiKey: null,
      simklToken: null,
      trackingPreferences: {
        watchlistReadMode: "auto",
        continueWatchingReadMode: "auto",
        watchedReadMode: "auto",
        writeToTrakt: false,
        writeToSimkl: false,
      },
      hasCloudState: false,
      needsCleanup: false,
    };
  }
  const root = await pullRawPayload(auth);
  const selections = objectRecord<Record<string, unknown>>(
    root.mdbListSyncByProfile,
  );
  const selection = selections[profileId] ?? {};
  const traktToken = readCloudTraktToken(root, profileId);
  const simklToken = readCloudSimklToken(root, profileId);
  const rawMdbListKey = selection.mdbListApiKey ?? selection.mdblistApiKey;
  const mdbListApiKey =
    typeof rawMdbListKey === "string" ? rawMdbListKey.trim() || null : null;
  const explicitProvider = normalizeCloudTrackingProvider(selection.provider);
  const inferredProvider: CloudTrackingProvider = traktToken
    ? "TRAKT"
    : simklToken
      ? "SIMKL"
      : mdbListApiKey
        ? "MDBLIST"
        : "NONE";
  const requestedProvider = explicitProvider ?? inferredProvider;
  const provider: CloudTrackingProvider =
    requestedProvider === "TRAKT" && traktToken
      ? "TRAKT"
      : requestedProvider === "SIMKL" && simklToken
        ? "SIMKL"
        : requestedProvider === "MDBLIST" && mdbListApiKey
          ? "MDBLIST"
          : "NONE";
  const storedProviderCount =
    Number(Boolean(traktToken)) +
    Number(Boolean(simklToken)) +
    Number(Boolean(mdbListApiKey));
  const defaultMode: TrackingReadMode =
    provider === "TRAKT"
      ? "trakt"
      : provider === "SIMKL"
        ? "simkl"
        : provider === "MDBLIST"
          ? "mdblist"
          : traktToken
            ? "trakt"
            : simklToken
              ? "simkl"
              : mdbListApiKey
                ? "mdblist"
                : "auto";
  const trackingPreferences: TrackingPreferences = {
    watchlistReadMode: normalizeTrackingReadMode(
      selection.watchlistReadMode,
      defaultMode,
    ),
    continueWatchingReadMode: normalizeTrackingReadMode(
      selection.continueWatchingReadMode,
      defaultMode,
    ),
    watchedReadMode: normalizeTrackingReadMode(
      selection.watchedReadMode,
      defaultMode,
    ),
    writeToTrakt:
      typeof selection.writeToTrakt === "boolean"
        ? selection.writeToTrakt
        : Boolean(traktToken),
    writeToSimkl:
      typeof selection.writeToSimkl === "boolean"
        ? selection.writeToSimkl
        : Boolean(simklToken),
  };
  const hasCloudState = explicitProvider !== null || storedProviderCount > 0;
  const needsCleanup = !hasCloudState
    ? false
    : explicitProvider === null
      ? storedProviderCount > 0
      : explicitProvider !== provider;

  return {
    provider,
    traktToken,
    mdbListApiKey,
    simklToken,
    trackingPreferences,
    hasCloudState,
    needsCleanup,
  };
}

export async function saveCloudTrackingSelection(
  auth: AuthClient,
  profileId: string | null | undefined,
  selection: CloudTrackingSelection,
) {
  if (!profileId) return;
  await mutateCloudPayload(auth, (root) => {
    const traktTokens = objectRecord<Record<string, unknown>>(root.traktTokens);
    const simklTokens = objectRecord<Record<string, unknown>>(root.simklTokens);
    const selections = objectRecord<Record<string, unknown>>(
      root.mdbListSyncByProfile,
    );
    const changedDomains = new Set<CloudTrackingDomain>(
      selection.changedDomains ?? ["routing", "trakt", "simkl", "mdblist"],
    );
    const updatedAt = Date.now();
    const previousSelection = selections[profileId] ?? {};
    const previousTraktToken = traktTokens[profileId] ?? {};
    const incomingTraktAccessToken = selection.traktToken?.access_token;
    const previousTraktAccessToken =
      previousTraktToken.accessToken ?? previousTraktToken.access_token;
    const writeTraktCredential =
      changedDomains.has("trakt") ||
      Boolean(
        incomingTraktAccessToken &&
        incomingTraktAccessToken !== previousTraktAccessToken,
      );
    const incomingSimklAccessToken = selection.simklToken?.access_token;
    const previousSimklAccessToken = previousSelection.simklAccessToken;
    const writeSimklCredential =
      changedDomains.has("simkl") ||
      Boolean(
        incomingSimklAccessToken &&
        incomingSimklAccessToken !== previousSimklAccessToken,
      );
    const defaultMode: TrackingReadMode =
      selection.provider === "TRAKT"
        ? "trakt"
        : selection.provider === "SIMKL"
          ? "simkl"
          : selection.provider === "MDBLIST"
            ? "mdblist"
            : selection.traktToken
              ? "trakt"
              : selection.simklToken
                ? "simkl"
                : selection.mdbListApiKey
                  ? "mdblist"
                  : "auto";
    const preferences = selection.trackingPreferences ?? {
      watchlistReadMode: defaultMode,
      continueWatchingReadMode: defaultMode,
      watchedReadMode: defaultMode,
      writeToTrakt: Boolean(selection.traktToken),
      writeToSimkl: Boolean(selection.simklToken),
    };

    if (writeTraktCredential && selection.traktToken) {
      const token = selection.traktToken;
      traktTokens[profileId] = {
        accessToken: token.access_token,
        refreshToken: token.refresh_token,
        expiresAt: token.expires_at,
        access_token: token.access_token,
        refresh_token: token.refresh_token,
        expires_at: token.expires_at,
        updatedAt,
      };
    } else if (writeTraktCredential) {
      traktTokens[profileId] = { updatedAt };
    }
    if (writeSimklCredential && selection.simklToken?.access_token) {
      const token = selection.simklToken;
      simklTokens[profileId] = {
        access_token: token.access_token,
        accessToken: token.access_token,
        updatedAt,
      };
    } else if (writeSimklCredential) {
      simklTokens[profileId] = { updatedAt };
    }

    const nextSelection = { ...previousSelection };
    if (changedDomains.has("routing")) {
      Object.assign(nextSelection, {
        provider: selection.provider,
        watchlistReadMode: preferences.watchlistReadMode.toUpperCase(),
        continueWatchingReadMode:
          preferences.continueWatchingReadMode.toUpperCase(),
        watchedReadMode: preferences.watchedReadMode.toUpperCase(),
        writeToTrakt: preferences.writeToTrakt,
        writeToSimkl: preferences.writeToSimkl,
        updatedAt,
      });
    }
    if (changedDomains.has("mdblist")) {
      const key = selection.mdbListApiKey?.trim();
      if (key) nextSelection.mdbListApiKey = key;
      else delete nextSelection.mdbListApiKey;
      nextSelection.mdbListCredentialUpdatedAt = updatedAt;
    }
    if (writeSimklCredential) {
      const token = selection.simklToken?.access_token;
      if (token) nextSelection.simklAccessToken = token;
      else delete nextSelection.simklAccessToken;
      nextSelection.simklCredentialUpdatedAt = updatedAt;
    }
    selections[profileId] = nextSelection;

    root.traktTokens = traktTokens;
    root.traktLinked = Object.values(traktTokens).some((token) =>
      Boolean(token?.accessToken ?? token?.access_token),
    );
    root.simklTokens = simklTokens;
    root.mdbListSyncByProfile = selections;
  });
}

export async function pullCloudWatchlist(
  auth: AuthClient,
  profileId?: string | null,
): Promise<MediaItem[]> {
  const root = await pullRawPayload(auth);
  const byProfile = objectRecord<unknown>(root.watchlistByProfile);
  const items = profileId
    ? arrayValue<AndroidWatchlistItem>(byProfile[profileId])
    : Object.values(byProfile).flatMap((value) =>
        arrayValue<AndroidWatchlistItem>(value),
      );
  return items
    .map((item): MediaItem | null => {
      const id = Number(item.tmdbId ?? 0);
      if (!id) return null;
      const mediaType =
        String(item.mediaType ?? "movie").toLowerCase() === "tv"
          ? "tv"
          : "movie";
      return {
        id,
        title: item.title ?? "Untitled",
        mediaType,
        subtitle: mediaType === "tv" ? "TV Series" : "Movie",
        image: tmdbImageUrl(config.imageBase, item.posterPath),
        backdrop: tmdbImageUrl(config.backdropBase, item.backdropPath) || null,
      };
    })
    .filter((item): item is MediaItem => Boolean(item));
}

export async function saveCloudWatchlist(
  auth: AuthClient,
  items: MediaItem[],
  profileId?: string | null,
) {
  if (!profileId) return;
  await mutateCloudPayload(auth, (root) => {
    const byProfile = objectRecord<unknown>(root.watchlistByProfile);
    byProfile[profileId] = items.map(
      (item, index): AndroidWatchlistItem => ({
        tmdbId: item.id,
        mediaType: item.mediaType,
        title: item.title,
        posterPath: item.image || null,
        backdropPath: item.backdrop || null,
        addedAt: item.activityAt ?? Date.now(),
        sourceOrder: index,
      }),
    );
    root.watchlistByProfile = byProfile;
  });
}

/** The profile's manual IPTV VOD links (title key to links), as the apps and other browsers saved them. */
export async function pullCloudVodLinks(
  auth: AuthClient,
  profileId: string,
): Promise<VodLinksByTitle> {
  return vodLinksFromPayload(await pullRawPayload(auth), profileId);
}

/**
 * Adds one manual IPTV VOD link to the cloud snapshot. The link is merged with what is stored (the newer link per
 * playlist wins), so links other devices saved are kept; the backend merges the same way.
 */
export async function saveCloudVodLink(
  auth: AuthClient,
  profileId: string,
  titleKey: string,
  link: IptvManualVodLink,
) {
  await mutateCloudPayload(auth, (root) => {
    const byProfile = objectRecord<unknown>(root.iptvManualVodLinksByProfile);
    const titles = vodLinksFromPayload(root, profileId);
    titles[titleKey] = mergeVodLinks(titles[titleKey] ?? [], [link]);
    byProfile[profileId] = titles;
    root.iptvManualVodLinksByProfile = byProfile;
  });
}

export function watchedStateFromPayload(root: RawPayload, profileId: string) {
  const keys = new Set<string>();
  const activityAt = new Map<string, number>();
  const removedAt = new Map<string, number>();
  const movies = arrayValue<number>(
    objectRecord(root.localWatchedMoviesByProfile)[profileId],
  );
  const episodes = arrayValue<string>(
    objectRecord(root.localWatchedEpisodesByProfile)[profileId],
  );
  const movieChanges = parseDismissedContinueWatching(
    objectRecord(root.localWatchedMovieChangesByProfile)[profileId],
  );
  const episodeChanges = parseDismissedContinueWatching(
    objectRecord(root.localWatchedEpisodeChangesByProfile)[profileId],
  );
  movies.forEach((id) => {
    const value = Number(id);
    if (value > 0) keys.add(`movie:${value}`);
  });
  episodes.forEach((value) => {
    const match = /^show_tmdb:(\d+):(\d+):(\d+)$/.exec(String(value));
    if (match) keys.add(`tv:${match[1]}:${match[2]}:${match[3]}`);
  });
  movieChanges.forEach((timestamp, id) => {
    const key = `movie:${id}`;
    (keys.has(key) ? activityAt : removedAt).set(key, timestamp);
  });
  episodeChanges.forEach((timestamp, episodeKey) => {
    const match = /^show_tmdb:(\d+):(\d+):(\d+)$/.exec(episodeKey);
    if (!match) return;
    const key = `tv:${match[1]}:${match[2]}:${match[3]}`;
    (keys.has(key) ? activityAt : removedAt).set(key, timestamp);
  });
  return { keys, activityAt, removedAt };
}

export async function pullCloudWatchedState(
  auth: AuthClient,
  profileId: string,
) {
  return watchedStateFromPayload(await pullRawPayload(auth), profileId);
}

export async function pullCloudContinueWatchingDismissals(
  auth: AuthClient,
  profileId?: string | null,
): Promise<Map<string, number>> {
  const root = await pullRawPayload(auth);
  const byProfile = objectRecord<unknown>(
    root.dismissedContinueWatchingByProfile,
  );
  if (profileId) return parseDismissedContinueWatching(byProfile[profileId]);
  const merged = new Map<string, number>();
  Object.values(byProfile).forEach((value) => {
    parseDismissedContinueWatching(value).forEach((timestamp, key) => {
      merged.set(key, Math.max(timestamp, merged.get(key) ?? 0));
    });
  });
  return merged;
}

export async function saveCloudProfiles(
  auth: AuthClient,
  profiles: Profile[],
  activeProfileId: string | null,
) {
  await mutateCloudPayload(auth, (root) => {
    root.profiles = profiles;
    root.activeProfileId = activeProfileId;
  });
}

const liveAddonIdMarkers = [
  "livetv",
  "live_tv",
  "live-tv",
  "live_stream",
  "livestream",
  "live-stream",
  "tvchannels",
  "tv-channels",
  "iptv",
  "sports",
];

// Internal stream providers whose IDs contain "iptv" but serve on-demand
// movies and episodes. Keep this exact so regular IPTV add-ons remain live.
const explicitVodStreamAddonIds = new Set(["iptv_xtream_vod"]);

const vodTypes = new Set(["movie", "film", "series", "show", "anime"]);
const liveTypes = new Set([
  "tv",
  "channel",
  "channels",
  "live",
  "sport",
  "sports",
  "tvchannel",
  "live_tv",
  "livestream",
]);

function addonTypes(addon: InstalledAddon): string[] {
  return [
    ...(addon.types ?? []),
    ...addon.catalogs.map((catalog) => catalog.type),
    ...addon.resources.flatMap((resource) =>
      typeof resource === "string" ? [] : (resource.types ?? []),
    ),
  ].map((type) => type.trim().toLowerCase());
}

function isLiveAddonId(value?: string | null): boolean {
  const id = (value ?? "").trim().toLowerCase();
  if (explicitVodStreamAddonIds.has(id)) return false;
  if (
    !id ||
    id.includes("cinemeta") ||
    id.includes("tmdb") ||
    id.includes("torrentio")
  )
    return false;
  return liveAddonIdMarkers.some((marker) => id.includes(marker));
}

function isLiveOnlyAddon(addon: InstalledAddon): boolean {
  const types = addonTypes(addon);
  if (types.some((type) => vodTypes.has(type))) return false;
  if (isLiveAddonId(addon.id) || isLiveAddonId(addon.name)) return true;
  if (types.some((type) => liveTypes.has(type))) return true;

  const resourceNames = addon.resources.map((resource) =>
    (typeof resource === "string" ? resource : resource.name)
      .trim()
      .toLowerCase(),
  );
  const hasStream = resourceNames.some(
    (name) => name === "stream" || name === "streams",
  );
  const hasCatalog =
    addon.catalogs.length > 0 ||
    resourceNames.some((name) => name === "catalog" || name === "catalogs");
  const text = [
    addon.id,
    addon.name,
    addon.description ?? "",
    ...addon.catalogs.flatMap((catalog) => [
      catalog.type,
      catalog.id,
      catalog.name,
    ]),
  ]
    .join(" ")
    .toLowerCase();
  const hasSportsTerm =
    /(sport|football|soccer|basketball|tennis|racing|rugby|hockey|baseball|boxing|ufc|mma|cricket|golf)/.test(
      text,
    );
  const hasLiveTerm = /(live|event|match|game)/.test(text);
  return hasStream && hasCatalog && hasSportsTerm && hasLiveTerm;
}

export function isLiveStreamOrSportsItem(
  item: {
    mediaType?: string | null;
    media_type?: string | null;
    id?: number | string | null;
    show_tmdb_id?: number | string | null;
    streamAddonId?: string | null;
    stream_addon_id?: string | null;
    title?: string | null;
  },
  addons: InstalledAddon[] = [],
): boolean {
  const mediaType = (item.mediaType ?? item.media_type ?? "").toLowerCase();
  const rawId = item.show_tmdb_id ?? item.id;
  const id = typeof rawId === "number" ? rawId : Number(rawId ?? 0);

  const addonId = (
    item.streamAddonId ??
    item.stream_addon_id ??
    ""
  ).toLowerCase();
  const title = (item.title ?? "").toLowerCase();

  if (mediaType && mediaType !== "movie" && mediaType !== "tv") {
    return true;
  }
  if (!id || id <= 0) {
    return true;
  }
  if (addonId) {
    const addon = addons.find(
      (candidate) => candidate.id.toLowerCase() === addonId,
    );
    if (addon) {
      if (isLiveOnlyAddon(addon)) return true;
    } else if (isLiveAddonId(addonId)) {
      return true;
    }
  }
  if (title.startsWith("live:") || title.startsWith("[live]")) {
    return true;
  }
  return false;
}

export async function getContinueWatching(
  auth: AuthClient,
  profileId?: string | null,
  addons: InstalledAddon[] = [],
) {
  if (!auth.session) return [];
  const root = await pullRawPayload(auth);
  const snapshotItems = androidContinueWatchingItems(root, profileId);
  const backendItems = await pullCloudWatchHistory(auth, profileId).catch(
    () => [] as WatchHistoryEntry[],
  );
  const merged = new Map<string, AndroidContinueWatchingItem>();
  snapshotItems.forEach((item) =>
    merged.set(continueWatchingIdentity(item), item),
  );
  backendItems.forEach((entry) => {
    const item = historyToAndroidCw(entry);
    const key = continueWatchingIdentity(item);
    merged.set(key, preferActiveCloudResumeRecord(merged.get(key), item));
  });
  return [...merged.values()]
    .map((item) => androidCwToHistory(item, profileId))
    .filter((item): item is WatchHistoryEntry => Boolean(item))
    .filter(
      (item) =>
        (item.progress ?? 0) < 0.9 && !isLiveStreamOrSportsItem(item, addons),
    )
    .sort(
      (a, b) => Date.parse(b.updated_at ?? "") - Date.parse(a.updated_at ?? ""),
    )
    .slice(0, 50);
}

const CLOUD_WATCH_HISTORY_TTL_MS = 5_000;
const cloudWatchHistoryCache = new Map<
  string,
  { at: number; rows: WatchHistoryEntry[] }
>();

export async function pullCloudWatchHistory(
  auth: AuthClient,
  profileId?: string | null,
): Promise<WatchHistoryEntry[]> {
  if (!auth.session) return [];
  const cacheKey = `${auth.session.userId}:${profileId ?? ""}`;
  const cached = cloudWatchHistoryCache.get(cacheKey);
  if (cached && Date.now() - cached.at < CLOUD_WATCH_HISTORY_TTL_MS) {
    return structuredClone(cached.rows);
  }
  const query = profileId ? `?profile_id=${encodeURIComponent(profileId)}` : "";
  const rows = await backendRequest<WatchHistoryEntry[] & { error?: string }>(
    auth,
    `watch-history${query}`,
    { method: "GET" },
  );
  const result = Array.isArray(rows)
    ? rows.filter((entry) => !profileId || entry.profile_id === profileId)
    : [];
  cloudWatchHistoryCache.set(cacheKey, { at: Date.now(), rows: result });
  return structuredClone(result);
}

async function saveBackendWatchHistory(
  auth: AuthClient,
  entry: Omit<WatchHistoryEntry, "user_id">,
  profileId?: string | null,
) {
  if (!auth.session) return;
  await backendRequest(auth, "watch-history", {
    method: "POST",
    body: JSON.stringify({
      ...entry,
      profile_id: entry.profile_id ?? profileId ?? "default",
      media_type: entry.media_type,
      show_tmdb_id: entry.show_tmdb_id,
      season: entry.season ?? null,
      episode: entry.episode ?? null,
    }),
  });
}

export async function saveProgress(
  auth: AuthClient,
  entry: Omit<WatchHistoryEntry, "user_id">,
  profileId?: string | null,
  addons: InstalledAddon[] = [],
) {
  if (!auth.session || isLiveStreamOrSportsItem(entry, addons)) return;
  const updatedAt = Date.parse(entry.updated_at ?? "");
  entry = {
    ...entry,
    updated_at: new Date(
      Number.isFinite(updatedAt) && updatedAt > 0 ? updatedAt : Date.now(),
    ).toISOString(),
  };
  await saveBackendWatchHistory(auth, entry, profileId).catch(() => {
    console.warn("[StreamNet watch progress] Watch-history write failed; saving progress through account sync.");
  });
  cloudWatchHistoryCache.delete(
    `${auth.session.userId}:${entry.profile_id ?? profileId ?? ""}`,
  );
  await mutateCloudPayload(auth, (root) => {
    const targetProfileId = entry.profile_id ?? profileId ?? "default";
    const byProfile = objectRecord<unknown>(
      root.localContinueWatchingByProfile,
    );
    const current = arrayValue<AndroidContinueWatchingItem>(
      byProfile[targetProfileId],
    );
    const nextItem = historyToAndroidCw({
      ...entry,
      profile_id: targetProfileId,
    });
    const filtered = current.filter((candidate) => {
      const sameTitle =
        candidate.id === nextItem.id &&
        String(candidate.mediaType ?? "").toLowerCase() ===
          String(nextItem.mediaType ?? "").toLowerCase();
      if (!sameTitle) return true;
      if (nextItem.mediaType !== "TV") return false;
      return (
        candidate.season !== nextItem.season ||
        candidate.episode !== nextItem.episode
      );
    });
    byProfile[targetProfileId] =
      (nextItem.progress ?? 0) >= 90
        ? filtered
        : [nextItem, ...filtered].slice(0, 50);
    root.localContinueWatchingByProfile = byProfile;
    if ((nextItem.progress ?? 0) > 0 && (nextItem.progress ?? 0) < 90) {
      const dismissalItem = {
        id: entry.show_tmdb_id,
        mediaType: entry.media_type,
        seasonNumber: entry.season,
        episodeNumber: entry.episode,
      };
      const { showKey, exactKey } =
        continueWatchingDismissalKeys(dismissalItem);
      updateProfileDismissals(root, targetProfileId, (values) => {
        values.delete(showKey);
        values.delete(exactKey);
      });
    }
  });
  if (typeof window !== "undefined") {
    window.dispatchEvent(new CustomEvent("streamnet-cloud-push-succeeded"));
    window.dispatchEvent(
      new CustomEvent("streamnet-vod-progress-saved", {
        detail: { profileId: entry.profile_id ?? profileId ?? "default" },
      }),
    );
  }
}

export async function removeContinueWatchingProgress(
  auth: AuthClient,
  item: Pick<MediaItem, "id" | "mediaType" | "seasonNumber" | "episodeNumber">,
  profileId?: string | null,
) {
  if (!auth.session) return;
  const targetProfileId = profileId ?? "default";
  const query = new URLSearchParams({
    profile_id: targetProfileId,
    media_type: item.mediaType,
    show_tmdb_id: String(item.id),
  });
  if (item.seasonNumber != null) query.set("season", String(item.seasonNumber));
  if (item.episodeNumber != null)
    query.set("episode", String(item.episodeNumber));
  await backendRequest(auth, `watch-history?${query.toString()}`, {
    method: "DELETE",
  }).catch(() => undefined);
  cloudWatchHistoryCache.delete(`${auth.session.userId}:${targetProfileId}`);
  const matches = (candidate: AndroidContinueWatchingItem) => {
    if (
      candidate.id !== item.id ||
      String(candidate.mediaType ?? "").toLowerCase() !== item.mediaType
    )
      return false;
    if (item.mediaType !== "tv") return true;
    if (item.seasonNumber != null && candidate.season !== item.seasonNumber)
      return false;
    if (item.episodeNumber != null && candidate.episode !== item.episodeNumber)
      return false;
    return true;
  };

  await mutateCloudPayload(auth, (root) => {
    for (const key of [
      "localContinueWatchingByProfile",
      "continueWatchingByProfile",
    ]) {
      const byProfile = objectRecord<unknown>(root[key]);
      byProfile[targetProfileId] = arrayValue<AndroidContinueWatchingItem>(
        byProfile[targetProfileId],
      ).filter((candidate) => !matches(candidate));
      root[key] = byProfile;
    }
    for (const key of ["localContinueWatching", "continueWatching"]) {
      root[key] = arrayValue<AndroidContinueWatchingItem>(root[key]).filter(
        (candidate) => !matches(candidate),
      );
    }
    const { showKey, exactKey } = continueWatchingDismissalKeys(item);
    updateProfileDismissals(root, targetProfileId, (values) => {
      const now = Date.now();
      values.set(showKey, now);
      values.set(exactKey, now);
    });
  });
}

export async function saveWatchedState(
  auth: AuthClient,
  item: Pick<MediaItem, "id" | "mediaType" | "seasonNumber" | "episodeNumber">,
  watched: boolean,
  profileId?: string | null,
) {
  if (!auth.session) return;
  const targetProfileId = profileId ?? "default";
  if (item.mediaType === "tv") {
    if (item.seasonNumber == null || item.episodeNumber == null) return;
    await saveWatchedEpisodesState(
      auth,
      item.id,
      [{ seasonNumber: item.seasonNumber, episodeNumber: item.episodeNumber }],
      watched,
      targetProfileId,
    );
    return;
  }
  await mutateCloudPayload(auth, (root) => {
    if (item.mediaType === "movie") {
      const byProfile = objectRecord<unknown>(root.localWatchedMoviesByProfile);
      const ids = new Set(
        arrayValue<number>(byProfile[targetProfileId])
          .map(Number)
          .filter((id) => id > 0),
      );
      if (watched) ids.add(item.id);
      else ids.delete(item.id);
      byProfile[targetProfileId] = [...ids].sort((a, b) => a - b);
      root.localWatchedMoviesByProfile = byProfile;
      const changesByProfile = objectRecord(
        root.localWatchedMovieChangesByProfile,
      );
      const changes = parseDismissedContinueWatching(
        changesByProfile[targetProfileId],
      );
      changes.set(String(item.id), Date.now());
      changesByProfile[targetProfileId] =
        encodeDismissedContinueWatching(changes);
      root.localWatchedMovieChangesByProfile = changesByProfile;
    }

    if (watched) {
      const matches = (candidate: AndroidContinueWatchingItem) =>
        candidate.id === item.id &&
        String(candidate.mediaType ?? "").toLowerCase() === item.mediaType &&
        (item.mediaType === "movie" ||
          (item.seasonNumber == null && item.episodeNumber == null) ||
          (candidate.season === item.seasonNumber &&
            candidate.episode === item.episodeNumber));
      const byProfile = objectRecord<unknown>(
        root.localContinueWatchingByProfile,
      );
      byProfile[targetProfileId] = arrayValue<AndroidContinueWatchingItem>(
        byProfile[targetProfileId],
      ).filter((candidate) => !matches(candidate));
      root.localContinueWatchingByProfile = byProfile;
    }
  });
}

export function updateWatchedEpisodesInPayload(
  root: RawPayload,
  profileId: string,
  showId: number,
  episodes: Array<{ seasonNumber: number; episodeNumber: number }>,
  watched: boolean,
  changedAt: number,
) {
  const byProfile = objectRecord(root.localWatchedEpisodesByProfile);
  const keys = new Set(arrayValue<string>(byProfile[profileId]));
  const changesByProfile = objectRecord(
    root.localWatchedEpisodeChangesByProfile,
  );
  const changes = parseDismissedContinueWatching(changesByProfile[profileId]);
  const continueByProfile = objectRecord(root.localContinueWatchingByProfile);
  const selected = new Set(
    episodes.map(
      ({ seasonNumber, episodeNumber }) =>
        `show_tmdb:${showId}:${seasonNumber}:${episodeNumber}`,
    ),
  );
  selected.forEach((key) => {
    if (watched) keys.add(key);
    else keys.delete(key);
    changes.set(key, changedAt);
  });
  byProfile[profileId] = [...keys].sort();
  changesByProfile[profileId] = encodeDismissedContinueWatching(changes);
  root.localWatchedEpisodesByProfile = byProfile;
  root.localWatchedEpisodeChangesByProfile = changesByProfile;
  if (watched) {
    continueByProfile[profileId] = arrayValue<AndroidContinueWatchingItem>(
      continueByProfile[profileId],
    ).filter(
      (candidate) =>
        candidate.id !== showId ||
        String(candidate.mediaType ?? "").toLowerCase() !== "tv" ||
        !selected.has(
          `show_tmdb:${showId}:${candidate.season}:${candidate.episode}`,
        ),
    );
    root.localContinueWatchingByProfile = continueByProfile;
  }
}

export async function saveWatchedEpisodesState(
  auth: AuthClient,
  showId: number,
  episodes: Array<{ seasonNumber: number; episodeNumber: number }>,
  watched: boolean,
  profileId?: string | null,
) {
  if (!auth.session || !episodes.length) return;
  await mutateCloudPayload(auth, (root) =>
    updateWatchedEpisodesInPayload(
      root,
      profileId ?? "default",
      showId,
      episodes,
      watched,
      Date.now(),
    ),
  );
}

export async function markWatched(
  auth: AuthClient,
  entry: Omit<WatchHistoryEntry, "user_id" | "progress" | "position_seconds">,
  profileId?: string | null,
) {
  await saveWatchedState(
    auth,
    {
      id: entry.show_tmdb_id,
      mediaType: entry.media_type,
      seasonNumber: entry.season,
      episodeNumber: entry.episode,
    },
    true,
    profileId,
  );
}
