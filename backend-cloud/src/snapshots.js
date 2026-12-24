import { isDeepStrictEqual } from "node:util";
import { preserveStreamNetHostOverrides } from "./streamnet-host-overrides.js";

export function payloadMetrics(payload) {
  const profiles = Array.isArray(payload?.profiles) ? payload.profiles : null;
  const profileCount = profiles?.length ?? null;
  const profileIds = new Set(
    (profiles || []).map((profile) => profile?.id).filter(Boolean),
  );
  const scopedKeys = [
    "profileSettingsById",
    "addonsByProfile",
    "catalogsByProfile",
    "hiddenPreinstalledByProfile",
    "hiddenAddonByProfile",
    "hiddenHomeServerByProfile",
    "hiddenCustomByProfile",
    "iptvByProfile",
    "watchlistByProfile",
  ];
  const scopedCoverage = scopedKeys.reduce((total, key) => {
    const scoped = payload?.[key];
    if (!scoped || typeof scoped !== "object" || Array.isArray(scoped))
      return total;
    return (
      total + [...profileIds].filter((id) => Object.hasOwn(scoped, id)).length
    );
  }, 0);
  const hasFullShape = scopedKeys.some((key) =>
    Object.hasOwn(payload || {}, key),
  );
  const hasConfiguredState =
    (payload?.addons?.length || 0) > 0 ||
    Object.values(payload?.addonsByProfile || {}).some(
      (value) => Array.isArray(value) && value.length > 0,
    ) ||
    scopedCoverage > 0;
  const restoreRank =
    profileCount === 0
      ? 0
      : profileCount > 1 && hasFullShape
        ? 80
        : profileCount > 1
          ? 70
          : hasConfiguredState && hasFullShape
            ? 50
            : hasConfiguredState
              ? 40
              : hasFullShape
                ? 30
                : 10;
  return { profileCount, scopedCoverage, restoreRank };
}

export function payloadUpdatedAtMillis(payload) {
  const updatedAt = Number(payload?.updatedAt || 0);
  return Number.isSafeInteger(updatedAt) && updatedAt > 0 ? updatedAt : null;
}

/**
 * Whether two snapshots hold the same data. Only the top-level `updatedAt` is ignored: every device stamps
 * it with the push time, so it differs even when nothing else changed. Key order does not matter.
 */
// Sections keyed by profile: when one differs, the field inside the profile entry is named too ("iptvByProfile.tvSession"),
// so a push loop between two devices shows which setting they keep overwriting. Only names are kept, never values.
const detailedSections = ["iptvByProfile", "profileSettingsById"];

/**
 * Names of the top-level sections whose value differs between two payloads (the timestamp `updatedAt` is ignored),
 * followed by the changed fields of the per-profile sections in [detailedSections].
 */
export function changedTopLevelKeys(before, after, limit = 16) {
  if (!isPlainObject(before) || !isPlainObject(after)) return [];
  const names = new Set([...Object.keys(before), ...Object.keys(after)]);
  names.delete("updatedAt");
  const changed = [...names].filter((name) => !isDeepStrictEqual(before[name], after[name])).sort();
  const details = [];
  for (const section of detailedSections) {
    if (!changed.includes(section) || !isPlainObject(before[section]) || !isPlainObject(after[section])) continue;
    const fields = new Set();
    for (const profileId of new Set([...Object.keys(before[section]), ...Object.keys(after[section])])) {
      const left = before[section][profileId];
      const right = after[section][profileId];
      if (!isPlainObject(left) || !isPlainObject(right)) {
        fields.add("*");
        continue;
      }
      for (const field of new Set([...Object.keys(left), ...Object.keys(right)])) {
        if (!isDeepStrictEqual(left[field], right[field])) fields.add(field);
      }
    }
    for (const field of [...fields].sort()) details.push(`${section}.${field}`);
  }
  return [...changed, ...details].slice(0, limit);
}

export function payloadsEquivalent(left, right) {
  if (!isPlainObject(left) || !isPlainObject(right)) return false;
  const { updatedAt: _left, ...leftRest } = left;
  const { updatedAt: _right, ...rightRest } = right;
  return isDeepStrictEqual(leftRest, rightRest);
}

/**
 * The legacy account-wide `catalogs` list duplicates `catalogsByProfile` (about 40 % of all stored snapshot
 * data). Apps and the web player read it only for a profile that has no `catalogsByProfile` entry, so it is
 * dropped once every profile has one. Anything older keeps it. Returns whether it was removed.
 */
export function dropRedundantLegacyCatalogs(payload) {
  if (!payload || typeof payload !== "object" || !Object.hasOwn(payload, "catalogs")) return false;
  const byProfile = payload.catalogsByProfile;
  const profiles = Array.isArray(payload.profiles) ? payload.profiles : [];
  if (!byProfile || typeof byProfile !== "object" || Array.isArray(byProfile) || !profiles.length) return false;
  const covered = profiles.every((profile) => profile?.id && Array.isArray(byProfile[profile.id]));
  if (!covered) return false;
  delete payload.catalogs;
  return true;
}

function isPlainObject(value) {
  return !!value && typeof value === "object" && !Array.isArray(value);
}

// Everything the cloud snapshot keeps per profile id. Mirrors profileScopedObjectKeys in the Android
// app's CloudSyncRepository (plus the avatar images, which are keyed the same way).
export const profileScopedRoots = [
  "profileSettingsById",
  "traktTokens",
  "mdbListSyncByProfile",
  "dismissedContinueWatchingByProfile",
  "localContinueWatchingByProfile",
  "localWatchedMoviesByProfile",
  "localWatchedEpisodesByProfile",
  "localWatchedMovieChangesByProfile",
  "localWatchedEpisodeChangesByProfile",
  "addonsByProfile",
  "catalogsByProfile",
  "hiddenPreinstalledByProfile",
  "hiddenAddonByProfile",
  "hiddenHomeServerByProfile",
  "hiddenCustomByProfile",
  "catalogsUpdatedAtByProfile",
  "iptvByProfile",
  "iptvManualVodLinksByProfile",
  "watchlistByProfile",
  "watchlistUpdatedAtByProfile",
  "watchlistRemovedByProfile",
  "streamNetHostOverridesByProfile",
  "profileAvatarImagesById",
];

/**
 * A push without `expectedRevision` is not based on the latest snapshot: a copy a device queued while offline, or an
 * old app. The field merge below restores what it can, but the profile list itself is taken from the push, so such a
 * push used to drop every profile the device did not know about, and the maintenance clean-up then deleted what was
 * left of them (live-TV settings, categories). A profile missing from the push comes back, with its per-profile data
 * the push lacks, unless a deletion marker (`profileDeletedAtById`, written by the apps and the admin panel) says
 * it was deleted on purpose.
 */
export function keepProfilesMissingFromPush(incoming, current) {
  if (!isPlainObject(incoming) || !isPlainObject(current) || !Array.isArray(current.profiles)) return false;
  const known = new Set((Array.isArray(incoming.profiles) ? incoming.profiles : []).map((profile) => profile?.id).filter(Boolean));
  const deleted = (id) => Boolean(incoming.profileDeletedAtById?.[id] || current.profileDeletedAtById?.[id]);
  const missing = current.profiles.filter((profile) => profile?.id && !known.has(profile.id) && !deleted(profile.id));
  if (!missing.length) return false;
  incoming.profiles = [...(Array.isArray(incoming.profiles) ? incoming.profiles : []), ...cloneJson(missing)];
  for (const { id } of missing) {
    for (const rootKey of profileScopedRoots) {
      if (!isPlainObject(current[rootKey]) || !Object.hasOwn(current[rootKey], id)) continue;
      if (!isPlainObject(incoming[rootKey])) incoming[rootKey] = {};
      if (!Object.hasOwn(incoming[rootKey], id)) incoming[rootKey][id] = cloneJson(current[rootKey][id]);
    }
  }
  return true;
}

function cloneJson(value) {
  return JSON.parse(JSON.stringify(value));
}

function mergeFieldValue(root, key) {
  if (key.startsWith("g:")) {
    const field = key.slice(2);
    return Object.hasOwn(root, field) ? root[field] : undefined;
  }
  if (key.startsWith("i:")) {
    const [, profileId, field] = key.split(":");
    const profile = root?.iptvByProfile?.[profileId];
    return isPlainObject(profile) && Object.hasOwn(profile, field)
      ? profile[field]
      : undefined;
  }
  if (key.startsWith("p:")) {
    const [, profileId, field] = key.split(":");
    const profile = root?.profileSettingsById?.[profileId];
    return isPlainObject(profile) && Object.hasOwn(profile, field)
      ? profile[field]
      : undefined;
  }
  return undefined;
}

function setMergeFieldValue(root, key, value) {
  if (key.startsWith("g:")) {
    root[key.slice(2)] = value;
    return;
  }
  if (key.startsWith("i:")) {
    const [, profileId, field] = key.split(":");
    if (!isPlainObject(root.iptvByProfile)) root.iptvByProfile = {};
    if (!isPlainObject(root.iptvByProfile[profileId]))
      root.iptvByProfile[profileId] = {};
    root.iptvByProfile[profileId][field] = value;
    return;
  }
  if (key.startsWith("p:")) {
    const [, profileId, field] = key.split(":");
    if (!isPlainObject(root.profileSettingsById)) root.profileSettingsById = {};
    if (!isPlainObject(root.profileSettingsById[profileId]))
      root.profileSettingsById[profileId] = {};
    root.profileSettingsById[profileId][field] = value;
  }
}

function continueWatchingItemKey(item) {
  if (!isPlainObject(item)) return null;
  const mediaType =
    String(item.mediaType || "movie").toLowerCase() === "tv" ? "tv" : "movie";
  const id = Number(item.id || 0);
  if (!Number.isInteger(id) || id === 0) return null;
  if (mediaType === "tv" && item.season != null && item.episode != null) {
    return `${mediaType}:${id}:${item.season}:${item.episode}`;
  }
  return `${mediaType}:${id}`;
}

// The snapshot keeps up to this many entries per profile (the apps show their newest 50). It is a safety net against
// an ever growing snapshot, not a limit users should reach: dismissed entries are dropped before the list is cut,
// otherwise finished titles would use up the slots and push valid, older entries out of the snapshot for good.
const maxContinueWatchingPerProfile = 200;

function mergeContinueWatchingProfiles(incoming, current, dismissals = null) {
  const incomingProfiles = isPlainObject(incoming) ? incoming : {};
  const currentProfiles = isPlainObject(current) ? current : {};
  const profileIds = new Set([
    ...Object.keys(currentProfiles),
    ...Object.keys(incomingProfiles),
  ]);
  const mergedProfiles = {};
  for (const profileId of profileIds) {
    const itemsByKey = new Map();
    const marks = parseDismissalMarks(isPlainObject(dismissals) ? dismissals[profileId] : "");
    for (const source of [currentProfiles, incomingProfiles]) {
      const items = Array.isArray(source[profileId]) ? source[profileId] : [];
      for (const item of items) {
        const key = continueWatchingItemKey(item);
        if (!key) continue;
        if (isDismissedContinueWatching(item, marks)) continue;
        const existing = itemsByKey.get(key);
        const updatedAt = Number(item.updatedAtMs || 0);
        if (!existing || updatedAt >= Number(existing.updatedAtMs || 0)) {
          itemsByKey.set(key, item);
        }
      }
    }
    if (itemsByKey.size > 0 || Object.hasOwn(currentProfiles, profileId)) {
      mergedProfiles[profileId] = [...itemsByKey.values()]
        .sort(
          (left, right) =>
            Number(right.updatedAtMs || 0) - Number(left.updatedAtMs || 0),
        )
        .slice(0, maxContinueWatchingPerProfile);
    }
  }
  return mergedProfiles;
}

function parseDismissalMarks(encoded) {
  const marks = new Map();
  for (const entry of String(encoded || "").split("|")) {
    const separator = entry.lastIndexOf(",");
    const timestamp = Number(entry.slice(separator + 1));
    if (separator > 0 && Number.isFinite(timestamp)) marks.set(entry.slice(0, separator), timestamp);
  }
  return marks;
}

/**
 * Same rule as the apps: an entry is gone once it was dismissed (finished or removed) at or after its last update,
 * by its exact key ("movie:1", "tv:1:2:3") or for the whole show ("tv:1"). The union of the devices' lists would
 * otherwise keep a finished title for ever, because the app that finished it simply no longer sends it.
 */
function isDismissedContinueWatching(item, marks) {
  if (!marks.size || !isPlainObject(item)) return false;
  const type = String(item.mediaType || "movie").toLowerCase() === "tv" ? "tv" : "movie";
  const show = `${type}:${Number(item.id || 0)}`;
  const exact = type === "tv" && item.season != null && item.episode != null ? `${show}:${item.season}:${item.episode}` : show;
  const dismissedAt = Math.max(marks.get(exact) || 0, marks.get(show) || 0);
  return dismissedAt > 0 && dismissedAt >= Number(item.updatedAtMs || 0);
}
function mergeContinueWatchingDismissals(incoming, current) {
  const incomingProfiles = isPlainObject(incoming) ? incoming : {};
  const currentProfiles = isPlainObject(current) ? current : {};
  const profileIds = new Set([
    ...Object.keys(currentProfiles),
    ...Object.keys(incomingProfiles),
  ]);
  const mergedProfiles = {};
  for (const profileId of profileIds) {
    const timestamps = new Map();
    for (const source of [currentProfiles, incomingProfiles]) {
      const encoded = String(source[profileId] || "");
      for (const entry of encoded.split("|")) {
        const separator = entry.lastIndexOf(",");
        if (separator <= 0) continue;
        const timestamp = Number(entry.slice(separator + 1));
        if (!Number.isFinite(timestamp)) continue;
        const key = entry.slice(0, separator);
        timestamps.set(key, Math.max(timestamps.get(key) || 0, timestamp));
      }
    }
    if (timestamps.size > 0) {
      mergedProfiles[profileId] = [...timestamps.entries()]
        .map(([key, timestamp]) => `${key},${timestamp}`)
        .join("|");
    }
  }
  return mergedProfiles;
}

// Playlist entries a user linked to a title by hand (the apps' and the web player's "search your IPTV playlist"):
// { profileId: { "movie|tmdb:42": [{ sourceId, isSeries, itemId, name, containerExtension, savedAtMs }] } }.
const maxManualVodLinksPerTitle = 8;

/**
 * Union of the devices' links. Per title, a newer link for the same playlist (sourceId + kind) replaces an older one,
 * so choosing another entry on one device wins everywhere; links on different playlists are all kept. Links are never
 * dropped just because a device that has not synced yet does not send them.
 */
function mergeManualVodLinks(incoming, current) {
  const incomingProfiles = isPlainObject(incoming) ? incoming : {};
  const currentProfiles = isPlainObject(current) ? current : {};
  const merged = {};
  for (const profileId of new Set([...Object.keys(currentProfiles), ...Object.keys(incomingProfiles)])) {
    const titles = {};
    for (const source of [currentProfiles, incomingProfiles]) {
      const byTitle = isPlainObject(source[profileId]) ? source[profileId] : {};
      for (const [titleKey, links] of Object.entries(byTitle)) {
        if (!Array.isArray(links)) continue;
        const bySlot = titles[titleKey] || (titles[titleKey] = new Map());
        for (const link of links) {
          if (!isPlainObject(link) || !link.sourceId || !(Number(link.itemId) > 0)) continue;
          const slot = `${link.sourceId}|${link.isSeries ? "tv" : "movie"}`;
          const existing = bySlot.get(slot);
          if (!existing || Number(link.savedAtMs || 0) >= Number(existing.savedAtMs || 0)) bySlot.set(slot, link);
        }
      }
    }
    const profileLinks = {};
    for (const [titleKey, bySlot] of Object.entries(titles)) {
      const links = [...bySlot.values()]
        .sort((left, right) => Number(right.savedAtMs || 0) - Number(left.savedAtMs || 0))
        .slice(0, maxManualVodLinksPerTitle);
      if (links.length) profileLinks[titleKey] = links;
    }
    if (Object.keys(profileLinks).length) merged[profileId] = profileLinks;
  }
  return merged;
}

export function mergePushPayloadByFieldTimestamps(
  incomingPayload,
  currentPayload,
  { keepMissingProfiles = false } = {},
) {
  if (!isPlainObject(incomingPayload)) {
    return incomingPayload;
  }
  const incoming = cloneJson(incomingPayload);
  if (!isPlainObject(currentPayload)) {
    return preserveStreamNetHostOverrides(incoming, {});
  }
  if (keepMissingProfiles) keepProfilesMissingFromPush(incoming, currentPayload);
  const incomingAddonsUpdatedAt = Number(incoming.addonsUpdatedAt || 0);
  const currentAddonsUpdatedAt = Number(currentPayload.addonsUpdatedAt || 0);
  if (currentAddonsUpdatedAt > incomingAddonsUpdatedAt) {
    if (Object.hasOwn(currentPayload, "addons")) {
      incoming.addons = cloneJson(currentPayload.addons);
    } else {
      delete incoming.addons;
    }
    if (Object.hasOwn(currentPayload, "addonsByProfile")) {
      incoming.addonsByProfile = cloneJson(currentPayload.addonsByProfile);
    } else {
      delete incoming.addonsByProfile;
    }
    incoming.addonsUpdatedAt = currentAddonsUpdatedAt;
  }
  // Merge the dismissals first: they decide which Continue Watching entries survive.
  let mergedDismissals = {};
  if (
    Object.hasOwn(currentPayload, "dismissedContinueWatchingByProfile") ||
    Object.hasOwn(incoming, "dismissedContinueWatchingByProfile")
  ) {
    mergedDismissals = mergeContinueWatchingDismissals(
      incoming.dismissedContinueWatchingByProfile,
      currentPayload.dismissedContinueWatchingByProfile,
    );
    incoming.dismissedContinueWatchingByProfile = mergedDismissals;
  }
  for (const key of [
    "localContinueWatchingByProfile",
    "continueWatchingByProfile",
    "watchHistoryByProfile",
  ]) {
    if (Object.hasOwn(currentPayload, key) || Object.hasOwn(incoming, key)) {
      incoming[key] = mergeContinueWatchingProfiles(
        incoming[key],
        currentPayload[key],
        key === "localContinueWatchingByProfile" ? mergedDismissals : null,
      );
    }
  }
  if (
    Object.hasOwn(currentPayload, "iptvManualVodLinksByProfile") ||
    Object.hasOwn(incoming, "iptvManualVodLinksByProfile")
  ) {
    incoming.iptvManualVodLinksByProfile = mergeManualVodLinks(
      incoming.iptvManualVodLinksByProfile,
      currentPayload.iptvManualVodLinksByProfile,
    );
  }
  const incomingTs = isPlainObject(incoming.fieldUpdatedAt)
    ? incoming.fieldUpdatedAt
    : {};
  const currentTs = isPlainObject(currentPayload.fieldUpdatedAt)
    ? currentPayload.fieldUpdatedAt
    : {};
  const mergedTs = { ...incomingTs };
  const keys = new Set([...Object.keys(incomingTs), ...Object.keys(currentTs)]);
  for (const key of keys) {
    const incomingTime = Number(incomingTs[key] || 0);
    const currentTime = Number(currentTs[key] || 0);
    if (currentTime > incomingTime) {
      const value = mergeFieldValue(currentPayload, key);
      if (value !== undefined)
        setMergeFieldValue(incoming, key, cloneJson(value));
      if (currentTime > 0) mergedTs[key] = currentTime;
    } else if (incomingTime > 0) {
      mergedTs[key] = incomingTime;
    }
  }
  incoming.fieldUpdatedAt = mergedTs;
  return preserveStreamNetHostOverrides(incoming, currentPayload);
}
