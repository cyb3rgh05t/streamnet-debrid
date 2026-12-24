package com.arflix.tv.data.repository

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.arflix.tv.data.model.Addon
import com.arflix.tv.data.model.AddonType
import com.arflix.tv.data.model.CatalogConfig
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.model.Profile
import com.arflix.tv.data.model.withLatestAvatarFrom
import com.arflix.tv.data.repository.ContinueWatchingItem
import com.arflix.tv.network.OkHttpProvider
import com.arflix.tv.ui.components.CARD_LAYOUT_MODE_LANDSCAPE
import com.arflix.tv.ui.components.catalogueRowLayoutKeyFromPreferenceName
import com.arflix.tv.ui.components.catalogueRowLayoutPreferencePrefixFor
import com.arflix.tv.ui.components.normalizeCardLayoutMode
import com.arflix.tv.ui.components.profileCatalogueRowLayoutModeKey
import com.arflix.tv.util.LAST_APP_LANGUAGE_KEY
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.BackgroundThreadPriority
import com.arflix.tv.data.usenet.putCloudFields
import com.arflix.tv.data.usenet.withCloudFields
import com.arflix.tv.util.ACCENT_COLOR_KEY
import com.arflix.tv.util.OLED_BLACK_BACKGROUND_KEY
import com.arflix.tv.util.ProfileSettingName
import com.arflix.tv.util.profileBooleanSettingKey
import com.arflix.tv.util.profileStringSettingKey
import com.arflix.tv.util.readProfileBoolean
import com.arflix.tv.util.readProfileStringOrNull
import com.arflix.tv.util.ACCENT_GRADIENT_BACKGROUND_KEY
import com.arflix.tv.util.SKIP_PROFILE_SELECTION_KEY
import com.arflix.tv.util.Constants
import com.arflix.tv.util.profileAccentColorKey
import com.arflix.tv.util.settingsDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import javax.inject.Inject
import javax.inject.Singleton

internal fun normalizeCloudContinueWatchingMediaTypes(json: String): String {
    fun normalize(items: JSONArray) {
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val mediaType = item.optString("mediaType").uppercase()
            if (mediaType == "MOVIE" || mediaType == "TV") {
                item.put("mediaType", mediaType)
            } else {
                item.put("mediaType", if (item.has("season") || item.has("episode")) "TV" else "MOVIE")
            }
            listOf("title", "year", "releaseDate", "overview", "imdbRating", "tmdbRating", "duration")
                .forEach { field ->
                    if (!item.has(field) || item.isNull(field)) item.put(field, "")
                }
        }
    }

    return if (json.trimStart().startsWith("[")) {
        JSONArray(json).also(::normalize).toString()
    } else {
        JSONObject(json).also { profiles ->
            profiles.keys().forEach { profileId ->
                profiles.optJSONArray(profileId)?.let(::normalize)
            }
        }.toString()
    }
}

/**
 * Reconcile local addons to the cloud list — the cloud is authoritative. A local addon that is
 * ABSENT from the cloud was removed on another device, so it is dropped here; this is what makes
 * addon REMOVALS propagate across devices. (The previous behavior UNIONED the two lists, re-adding
 * anything the cloud had dropped, which is exactly why a removal never took effect on other
 * devices.)
 *
 * The tricky case is an EMPTY cloud list, which could be either an intentional "removed everything"
 * or a blank/partial pull. They are told apart by a set-level timestamp: [cloudAddonsUpdatedAt] is
 * bumped on any user add/remove. An empty cloud is honored (all local addons dropped) only when it
 * is genuinely NEWER than what we have ([cloudAddonsUpdatedAt] > [localAddonsUpdatedAt]); otherwise
 * the empty is treated as a bad pull and local addons are preserved.
 *
 * The Boolean (kept for the call sites) is always false: we adopt the cloud, nothing to re-push.
 */
internal fun reconcileAddonsWithCloud(
    cloudAddons: List<Addon>,
    localAddons: List<Addon>,
    cloudAddonsUpdatedAt: Long = 0L,
    localAddonsUpdatedAt: Long = 0L,
    forceApplyRemote: Boolean = false
): Pair<List<Addon>, Boolean> {
    val cloud = cloudAddons.filter { it.id.trim().isNotBlank() }
    if (cloud.isEmpty()) {
        // Intentional removal of everything (STRICTLY newer set-timestamp) → honor it; otherwise
        // this is a blank/partial pull (or a fresh install with default addons) → keep local.
        return if (forceApplyRemote || cloudAddonsUpdatedAt > localAddonsUpdatedAt) {
            emptyList<Addon>() to false
        } else {
            localAddons to false
        }
    }
    // A local set-change newer than the cloud's shouldn't be overwritten field-for-field, but
    // cloud-only add-ons must still arrive automatically. This covers a TV that has a newer local
    // add-on timestamp yet is missing an add-on added from another device.
    if (!forceApplyRemote && localAddonsUpdatedAt > cloudAddonsUpdatedAt) {
        val merged = LinkedHashMap<String, Addon>()
        localAddons.filter { it.id.trim().isNotBlank() }.forEach { merged[it.id.trim()] = it }
        cloud.forEach { addon -> merged.putIfAbsent(addon.id.trim(), addon) }
        return merged.values.toList() to false
    }
    val reconciled = LinkedHashMap<String, Addon>()
    cloud.forEach { reconciled[it.id.trim()] = it }
    return reconciled.values.toList() to false
}

internal fun mergeAddonsByTimestamp(localPayload: String, remotePayload: String): String {
    return runCatching {
        val local = JSONObject(localPayload)
        val remote = JSONObject(remotePayload)
        val localUpdatedAt = local.optLong("addonsUpdatedAt", 0L)
        val remoteUpdatedAt = remote.optLong("addonsUpdatedAt", 0L)
        if (remoteUpdatedAt <= localUpdatedAt) return@runCatching localPayload

        listOf("addonsByProfile", "addons").forEach { key ->
            if (remote.has(key)) local.put(key, remote.get(key)) else local.remove(key)
        }
        local.put("addonsUpdatedAt", remoteUpdatedAt)
        local.toString()
    }.getOrDefault(localPayload)
}

internal fun mergeRemoteIptvGroupPreferences(
    localPayload: String,
    remotePayload: String,
    locallyDirtyProfileIds: Set<String>,
): String {
    return runCatching {
        val local = JSONObject(localPayload)
        val remote = JSONObject(remotePayload)
        val localByProfile = local.optJSONObject("iptvByProfile") ?: return@runCatching localPayload
        val remoteByProfile = remote.optJSONObject("iptvByProfile") ?: return@runCatching localPayload
        val remoteKeys = remoteByProfile.keys()
        while (remoteKeys.hasNext()) {
            val profileId = remoteKeys.next()
            if (profileId in locallyDirtyProfileIds) continue
            val remoteProfile = remoteByProfile.optJSONObject(profileId) ?: continue
            val localProfile = localByProfile.optJSONObject(profileId) ?: continue
            val localUpdatedAt = localProfile.optLong("groupPreferencesUpdatedAt", 0L)
            val remoteUpdatedAt = remoteProfile.optLong("groupPreferencesUpdatedAt", 0L)
            val useRemote = when {
                remoteUpdatedAt > 0L -> remoteUpdatedAt >= localUpdatedAt
                else -> localUpdatedAt == 0L
            }
            if (!useRemote) continue
            remoteProfile.optJSONArray("hiddenGroups")?.let { remoteHiddenGroups ->
                localProfile.put("hiddenGroups", remoteHiddenGroups)
            }
            remoteProfile.optJSONArray("hiddenChannels")?.let { localProfile.put("hiddenChannels", it) }
            remoteProfile.optJSONArray("channelOrder")?.let { localProfile.put("channelOrder", it) }
            if (remoteProfile.optInt("groupOrderSchema", 0) < IPTV_GROUP_ORDER_SCHEMA) continue
            val remoteGroupOrder = remoteProfile.optJSONArray("groupOrder") ?: continue
            localProfile.put("groupOrder", remoteGroupOrder)
            localProfile.put("groupOrderSchema", remoteProfile.optInt("groupOrderSchema"))
            if (remoteUpdatedAt > 0L) {
                localProfile.put("groupPreferencesUpdatedAt", remoteUpdatedAt)
            }
        }
        local.toString()
    }.getOrDefault(localPayload)
}

internal fun mergeLocalHistoryByTimestamp(
    localPayload: String,
    remotePayload: String,
    gson: Gson = Gson(),
): String {
    return runCatching {
        val local = JSONObject(localPayload)
        val remote = JSONObject(remotePayload)
        mergeDismissedContinueWatching(local, remote)
        mergeLocalContinueWatching(local, remote, gson)
        mergeManualVodLinks(local, remote, gson)
        mergeWatchedState(
            local,
            remote,
            "localWatchedMoviesByProfile",
            "localWatchedMovieChangesByProfile",
            ::decodeIntArray,
            { it.toString() },
        )
        mergeWatchedState(
            local,
            remote,
            "localWatchedEpisodesByProfile",
            "localWatchedEpisodeChangesByProfile",
            ::decodeStringArray,
            { it },
        )
        local.toString()
    }.getOrDefault(localPayload)
}

internal fun mergeWatchlistPayloads(localPayload: String, remotePayload: String): String {
    return runCatching {
        val localRoot = JSONObject(localPayload)
        val remoteRoot = JSONObject(remotePayload)

        val localLists = localRoot.optJSONObject("watchlistByProfile") ?: JSONObject()
        val remoteLists = remoteRoot.optJSONObject("watchlistByProfile") ?: JSONObject()
        val localTs = localRoot.optJSONObject("watchlistUpdatedAtByProfile") ?: JSONObject()
        val remoteTs = remoteRoot.optJSONObject("watchlistUpdatedAtByProfile") ?: JSONObject()
        val localRemoved = localRoot.optJSONObject("watchlistRemovedByProfile") ?: JSONObject()
        val remoteRemoved = remoteRoot.optJSONObject("watchlistRemovedByProfile") ?: JSONObject()

        val mergedLists = JSONObject()
        val mergedTs = JSONObject()
        val mergedRemoved = JSONObject()
        val profileIds = LinkedHashSet<String>().apply {
            localLists.keys().forEachRemaining { add(it) }
            remoteLists.keys().forEachRemaining { add(it) }
            localTs.keys().forEachRemaining { add(it) }
            remoteTs.keys().forEachRemaining { add(it) }
            localRemoved.keys().forEachRemaining { add(it) }
            remoteRemoved.keys().forEachRemaining { add(it) }
        }

        profileIds.forEach { profileId ->
            val localUpdatedAt = localTs.optLong(profileId, 0L)
            val remoteUpdatedAt = remoteTs.optLong(profileId, 0L)
            val useRemote = remoteUpdatedAt >= localUpdatedAt
            val removals = mergeWatchlistRemovals(
                decodeWatchlistRemovals(localRemoved.optString(profileId)),
                decodeWatchlistRemovals(remoteRemoved.optString(profileId)),
            )
            val localArray = localLists.optJSONArray(profileId) ?: JSONArray()
            val remoteArray = remoteLists.optJSONArray(profileId) ?: JSONArray()
            val chosenArray = if (localArray.length() > 0 && remoteArray.length() > 0) {
                // Watchlist updates historically used one profile-level timestamp. A device
                // with a partial list could therefore erase older items from another device.
                // Merge distinct entries when both sides have data; an empty newer side still
                // represents an explicit clear and is handled by the branches below.
                val merged = LinkedHashMap<String, JSONObject>()
                listOf(localArray, remoteArray).forEach { array ->
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        val key = watchlistItemKey(item.optString("mediaType"), item.optInt("tmdbId"))
                        val existing = merged[key]
                        if (existing == null || item.optLong("addedAt") >= existing.optLong("addedAt")) {
                            merged[key] = item
                        }
                    }
                }
                JSONArray().also { array -> merged.values.forEach(array::put) }
            } else if (useRemote) {
                remoteArray
            } else {
                localArray
            }

            // Without this the union merge above resurrects every item that another
            // device still holds, which is what made removals reappear after a pull.
            val survivingArray = JSONArray()
            for (index in 0 until chosenArray.length()) {
                val item = chosenArray.optJSONObject(index) ?: continue
                val key = watchlistItemKey(item.optString("mediaType"), item.optInt("tmdbId"))
                if (isWatchlistItemRemoved(removals, key, item.optLong("addedAt"))) continue
                survivingArray.put(item)
            }

            mergedLists.put(profileId, survivingArray)
            mergedTs.put(profileId, max(localUpdatedAt, remoteUpdatedAt))
            if (removals.isNotEmpty()) {
                mergedRemoved.put(profileId, encodeWatchlistRemovals(removals))
            }
        }

        localRoot.put("watchlistByProfile", mergedLists)
        localRoot.put("watchlistUpdatedAtByProfile", mergedTs)
        if (mergedRemoved.length() > 0) {
            localRoot.put("watchlistRemovedByProfile", mergedRemoved)
        }
        localRoot.toString()
    }.getOrDefault(localPayload)
}

internal fun mergeCatalogsByTimestamp(
    localPayload: String,
    remotePayload: String,
    locallyDirtyProfiles: Set<String> = emptySet(),
): String {
    return runCatching {
        val local = JSONObject(localPayload)
        val remote = JSONObject(remotePayload)
        val localTs = local.optJSONObject("catalogsUpdatedAtByProfile") ?: JSONObject()
        val remoteTs = remote.optJSONObject("catalogsUpdatedAtByProfile") ?: JSONObject()
        val mergedTs = JSONObject()
        val profileIds = LinkedHashSet<String>().apply {
            localTs.keys().forEachRemaining { add(it) }
            remoteTs.keys().forEachRemaining { add(it) }
            local.optJSONObject("catalogsByProfile")?.keys()?.forEachRemaining { add(it) }
            remote.optJSONObject("catalogsByProfile")?.keys()?.forEachRemaining { add(it) }
        }
        profileIds.forEach { profileId ->
            val localUpdatedAt = localTs.optLong(profileId, 0L)
            val remoteUpdatedAt = remoteTs.optLong(profileId, 0L)
            if (profileId !in locallyDirtyProfiles && remoteUpdatedAt >= localUpdatedAt) {
                copyProfileArray(remote, local, "catalogsByProfile", profileId)
                copyProfileArray(remote, local, "hiddenPreinstalledByProfile", profileId)
                copyProfileArray(remote, local, "hiddenAddonByProfile", profileId)
                copyProfileArray(remote, local, "hiddenHomeServerByProfile", profileId)
                copyProfileArray(remote, local, "hiddenCustomByProfile", profileId)
            }
            mergedTs.put(profileId, max(localUpdatedAt, remoteUpdatedAt))
        }
        if (mergedTs.length() > 0) {
            local.put("catalogsUpdatedAtByProfile", mergedTs)
        }
        local.toString()
    }.getOrDefault(localPayload)
}

internal fun shouldApplyCloudCatalogState(
    cloudUpdatedAt: Long,
    localUpdatedAt: Long,
    forceApplyRemote: Boolean,
): Boolean = forceApplyRemote || cloudUpdatedAt <= 0L || cloudUpdatedAt >= localUpdatedAt

internal fun mergeProfilesForPush(localPayload: String, remotePayload: String): String {
    return runCatching {
        val local = JSONObject(localPayload)
        val remote = JSONObject(remotePayload)
        val gson = Gson()
        val profileType = TypeToken.getParameterized(List::class.java, Profile::class.java).type
        val localProfiles = gson.fromJson<List<Profile>>(
            local.optJSONArray("profiles")?.toString() ?: "[]",
            profileType
        ).orEmpty()
        val remoteProfiles = gson.fromJson<List<Profile>>(
            remote.optJSONArray("profiles")?.toString() ?: "[]",
            profileType
        ).orEmpty()
        if (localProfiles.isEmpty() && remoteProfiles.isEmpty()) return@runCatching localPayload

        val deletedAtById = LinkedHashMap<String, Long>()
        listOf(local, remote).forEach { root ->
            root.optJSONObject("profileDeletedAtById")?.keys()?.forEachRemaining { profileId ->
                val deletedAt = root.optJSONObject("profileDeletedAtById")?.optLong(profileId, 0L) ?: 0L
                if (deletedAt > 0L) deletedAtById[profileId] = max(deletedAtById[profileId] ?: 0L, deletedAt)
            }
        }
        val merged = LinkedHashMap<String, Profile>()
        remoteProfiles.filter { it.id.isNotBlank() }.forEach { merged[it.id] = it }
        localProfiles.filter { it.id.isNotBlank() }.forEach { localProfile ->
            val remoteProfile = merged[localProfile.id]
            if (remoteProfile == null) {
                merged[localProfile.id] = localProfile
            } else {
                val baseProfile = if (localProfile.lastUsedAt >= remoteProfile.lastUsedAt) {
                    localProfile
                } else {
                    remoteProfile
                }
                val settingsLockProfile = if (
                    localProfile.settingsLockUpdatedAt >= remoteProfile.settingsLockUpdatedAt
                ) {
                    localProfile
                } else {
                    remoteProfile
                }
                val avatarProfile = baseProfile.withLatestAvatarFrom(
                    if (baseProfile === localProfile) remoteProfile else localProfile
                )
                merged[localProfile.id] = avatarProfile.copy(
                    avatarId = if (avatarProfile.avatarImageVersion > 0L) 0 else avatarProfile.avatarId,
                    settingsPin = settingsLockProfile.settingsPin,
                    settingsLocked = settingsLockProfile.settingsLocked,
                    settingsLockUpdatedAt = max(
                        localProfile.settingsLockUpdatedAt,
                        remoteProfile.settingsLockUpdatedAt
                    )
                )
            }
        }
        val survivingProfiles = merged.values.filter { profile ->
            // Only a real tombstone may drop a profile; payloads without `createdAt`
            // deserialize to 0 and would otherwise delete every profile.
            val deletedAt = deletedAtById[profile.id] ?: return@filter true
            profile.createdAt > deletedAt
        }
        local.put("profiles", JSONArray(gson.toJson(survivingProfiles)))
        if (local.has("profileAvatarImagesById") || remote.has("profileAvatarImagesById")) {
            val localImages = local.optJSONObject("profileAvatarImagesById")
            val remoteImages = remote.optJSONObject("profileAvatarImagesById")
            val localById = localProfiles.associateBy { it.id }
            val remoteById = remoteProfiles.associateBy { it.id }
            val images = JSONObject()
            survivingProfiles.forEach { profile ->
                val localImage = localImages?.optString(profile.id)?.takeIf { it.isNotBlank() }
                val remoteImage = remoteImages?.optString(profile.id)?.takeIf { it.isNotBlank() }
                val image = if (profile.avatarImageVersion > 0L) {
                    localImage?.takeIf { localById[profile.id]?.avatarImageVersion == profile.avatarImageVersion }
                        ?: remoteImage?.takeIf { remoteById[profile.id]?.avatarImageVersion == profile.avatarImageVersion }
                } else if (profile.avatarUpdatedAt <= 0L) {
                    localImage ?: remoteImage
                } else null
                if (image != null) images.put(profile.id, image)
            }
            local.put("profileAvatarImagesById", images)
        }
        preserveRemoteOnlyProfileState(
            local = local,
            remote = remote,
            localProfileIds = localProfiles.mapTo(HashSet()) { it.id },
            survivingProfileIds = survivingProfiles.mapTo(HashSet()) { it.id },
        )
        if (deletedAtById.isNotEmpty()) {
            local.put("profileDeletedAtById", JSONObject(deletedAtById))
        }
        local.toString()
    }.getOrDefault(localPayload)
}

// Snapshot objects keyed by profile id. Keep in sync with what buildCloudSnapshotJson writes per profile.
private val profileScopedObjectKeys = listOf(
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
)

/**
 * Drops what is left of deleted profiles: their entries in every per-profile container and their
 * per-field timestamps. Only a profile with a deletion tombstone that is also absent from the
 * profile list is touched, so a profile that merely is missing from a stale device's list is safe.
 * Returns how many profiles were cleaned.
 */
internal fun pruneDeletedProfileState(root: JSONObject): Int {
    val tombstones = root.optJSONObject("profileDeletedAtById") ?: return 0
    val profiles = root.optJSONArray("profiles") ?: return 0
    val existing = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it)?.optString("id") }
        .filter { it.isNotBlank() }.toSet()
    // Without any known profile the list itself may be broken; never clean in that case.
    if (existing.isEmpty()) return 0
    val deleted = tombstones.keys().asSequence()
        .filter { tombstones.optLong(it, 0L) > 0L && it !in existing }.toList()
    if (deleted.isEmpty()) return 0
    deleted.forEach { profileId ->
        profileScopedObjectKeys.forEach { containerKey ->
            root.optJSONObject(containerKey)?.remove(profileId)
        }
    }
    root.optJSONObject("fieldUpdatedAt")?.let { stamps ->
        val prefixes = deleted.flatMap { listOf("p:$it:", "i:$it:") }
        stamps.keys().asSequence().toList()
            .filter { key -> prefixes.any { key.startsWith(it) } }
            .forEach { stamps.remove(it) }
    }
    return deleted.size
}

internal fun pruneDeletedProfileState(payload: String): String = runCatching {
    val root = JSONObject(payload)
    if (pruneDeletedProfileState(root) > 0) root.toString() else payload
}.getOrDefault(payload)

private fun preserveRemoteOnlyProfileState(
    local: JSONObject,
    remote: JSONObject,
    localProfileIds: Set<String>,
    survivingProfileIds: Set<String>,
) {
    val remoteOnlyProfileIds = survivingProfileIds - localProfileIds
    if (remoteOnlyProfileIds.isEmpty()) return

    profileScopedObjectKeys.forEach { containerKey ->
        val remoteContainer = remote.optJSONObject(containerKey) ?: return@forEach
        val localContainer = local.optJSONObject(containerKey)
            ?: JSONObject().also { local.put(containerKey, it) }
        remoteOnlyProfileIds.forEach { profileId ->
            if (remoteContainer.has(profileId)) {
                localContainer.put(profileId, remoteContainer.get(profileId))
            }
        }
    }
}

private fun copyProfileArray(sourceRoot: JSONObject, targetRoot: JSONObject, containerKey: String, profileId: String) {
    val sourceContainer = sourceRoot.optJSONObject(containerKey) ?: return
    val sourceArray = sourceContainer.optJSONArray(profileId) ?: return
    val targetContainer = targetRoot.optJSONObject(containerKey)
        ?: JSONObject().also { targetRoot.put(containerKey, it) }
    targetContainer.put(profileId, sourceArray)
}

private fun mergeLocalContinueWatching(local: JSONObject, remote: JSONObject, gson: Gson) {
    val localProfiles = local.optJSONObject("localContinueWatchingByProfile") ?: JSONObject()
    val remoteProfiles = remote.optJSONObject("localContinueWatchingByProfile") ?: JSONObject()
    val dismissedProfiles = local.optJSONObject("dismissedContinueWatchingByProfile") ?: JSONObject()
    val mergedProfiles = JSONObject()
    profileIdsFor(localProfiles, remoteProfiles).forEach { profileId ->
        val dismissed = decodeDismissedContinueWatching(dismissedProfiles.optString(profileId))
        val byItem = LinkedHashMap<String, ContinueWatchingItem>()
        (decodeContinueWatchingItems(remoteProfiles.optJSONArray(profileId), gson) +
            decodeContinueWatchingItems(localProfiles.optJSONArray(profileId), gson))
            .forEach { item ->
                val exactKey = if (item.mediaType == MediaType.MOVIE) {
                    "movie:${item.id}"
                } else if (item.season != null && item.episode != null) {
                    "tv:${item.id}:${item.season}:${item.episode}"
                } else {
                    "tv:${item.id}"
                }
                val showKey = if (item.mediaType == MediaType.MOVIE) "movie:${item.id}" else "tv:${item.id}"
                val dismissedAt = max(dismissed[exactKey] ?: 0L, dismissed[showKey] ?: 0L)
                if (dismissedAt > 0L && dismissedAt >= item.updatedAtMs) return@forEach
                val key = "${item.mediaType}:${item.id}"
                val existing = byItem[key]
                if (existing == null || item.updatedAtMs > existing.updatedAtMs) {
                    byItem[key] = item
                }
            }
        val merged = byItem.values
            .sortedByDescending { it.updatedAtMs }
            .take(Constants.MAX_CONTINUE_WATCHING)
        mergedProfiles.put(profileId, JSONArray(gson.toJson(merged)))
    }
    local.put("localContinueWatchingByProfile", mergedProfiles)
}

private fun mergeDismissedContinueWatching(local: JSONObject, remote: JSONObject) {
    val localProfiles = local.optJSONObject("dismissedContinueWatchingByProfile") ?: JSONObject()
    val remoteProfiles = remote.optJSONObject("dismissedContinueWatchingByProfile") ?: JSONObject()
    val mergedProfiles = JSONObject()
    profileIdsFor(localProfiles, remoteProfiles).forEach { profileId ->
        val merged = LinkedHashMap<String, Long>()
        (decodeDismissedContinueWatching(remoteProfiles.optString(profileId)) +
            decodeDismissedContinueWatching(localProfiles.optString(profileId)))
            .forEach { (key, timestamp) ->
                merged[key] = max(merged[key] ?: 0L, timestamp)
            }
        if (merged.isNotEmpty()) {
            mergedProfiles.put(
                profileId,
                merged.entries.joinToString("|") { (key, timestamp) -> "$key,$timestamp" }
            )
        }
    }
    if (mergedProfiles.length() > 0) {
        local.put("dismissedContinueWatchingByProfile", mergedProfiles)
    }
}

/** Keeps the links of both sides (per title the newer link of each playlist wins), like the cloud backend does. */
private fun mergeManualVodLinks(local: JSONObject, remote: JSONObject, gson: Gson) {
    val key = "iptvManualVodLinksByProfile"
    val localProfiles = local.optJSONObject(key) ?: JSONObject()
    val remoteProfiles = remote.optJSONObject(key) ?: JSONObject()
    if (localProfiles.length() == 0 && remoteProfiles.length() == 0) return
    val type = TypeToken.getParameterized(
        Map::class.java,
        String::class.java,
        TypeToken.getParameterized(
            Map::class.java,
            String::class.java,
            TypeToken.getParameterized(List::class.java, IptvManualVodLink::class.java).type
        ).type
    ).type
    val localMap: Map<String, Map<String, List<IptvManualVodLink>>> =
        runCatching { gson.fromJson<Map<String, Map<String, List<IptvManualVodLink>>>>(localProfiles.toString(), type) }
            .getOrNull().orEmpty()
    val remoteMap: Map<String, Map<String, List<IptvManualVodLink>>> =
        runCatching { gson.fromJson<Map<String, Map<String, List<IptvManualVodLink>>>>(remoteProfiles.toString(), type) }
            .getOrNull().orEmpty()
    val merged = (localMap.keys + remoteMap.keys).associateWith { profileId ->
        IptvManualVodMatch.mergeTitleMaps(localMap[profileId].orEmpty(), remoteMap[profileId].orEmpty())
    }.filterValues { it.isNotEmpty() }
    local.put(key, JSONObject(gson.toJson(merged)))
}

private fun decodeDismissedContinueWatching(raw: String?): Map<String, Long> {
    if (raw.isNullOrBlank()) return emptyMap()
    return raw.split('|').mapNotNull { entry ->
        val separator = entry.lastIndexOf(',')
        if (separator <= 0 || separator >= entry.lastIndex) return@mapNotNull null
        val timestamp = entry.substring(separator + 1).toLongOrNull() ?: return@mapNotNull null
        entry.substring(0, separator) to timestamp
    }.toMap()
}

private fun decodeContinueWatchingItems(array: JSONArray?, gson: Gson): List<ContinueWatchingItem> {
    if (array == null || array.length() == 0) return emptyList()
    return runCatching {
        val type = TypeToken.getParameterized(List::class.java, ContinueWatchingItem::class.java).type
        gson.fromJson<List<ContinueWatchingItem>>(array.toString(), type).orEmpty()
    }.getOrDefault(emptyList())
}

private fun <T> mergeWatchedState(
    local: JSONObject,
    remote: JSONObject,
    listKey: String,
    changesKey: String,
    decodeList: (JSONArray?) -> List<T>,
    itemKey: (T) -> String,
) {
    val localProfiles = local.optJSONObject(listKey) ?: JSONObject()
    val remoteProfiles = remote.optJSONObject(listKey) ?: JSONObject()
    val localChanges = local.optJSONObject(changesKey) ?: JSONObject()
    val remoteChanges = remote.optJSONObject(changesKey) ?: JSONObject()
    val mergedProfiles = JSONObject()
    val mergedChanges = JSONObject()
    val profileIds = LinkedHashSet<String>().apply {
        addAll(profileIdsFor(localProfiles, remoteProfiles))
        addAll(profileIdsFor(localChanges, remoteChanges))
    }
    profileIds.forEach { profileId ->
        val localItems = decodeList(localProfiles.optJSONArray(profileId)).associateBy(itemKey)
        val remoteItems = decodeList(remoteProfiles.optJSONArray(profileId)).associateBy(itemKey)
        val localTimestamps = decodeDismissedContinueWatching(localChanges.optString(profileId))
        val remoteTimestamps = decodeDismissedContinueWatching(remoteChanges.optString(profileId))
        val keys = LinkedHashSet<String>().apply {
            addAll(remoteItems.keys)
            addAll(localItems.keys)
            addAll(remoteTimestamps.keys)
            addAll(localTimestamps.keys)
        }
        val surviving = keys.mapNotNull { key ->
            val localTimestamp = localTimestamps[key] ?: 0L
            val remoteTimestamp = remoteTimestamps[key] ?: 0L
            when {
                localTimestamp > remoteTimestamp -> localItems[key]
                remoteTimestamp > localTimestamp -> remoteItems[key]
                else -> localItems[key] ?: remoteItems[key]
            }
        }
        mergedProfiles.put(profileId, JSONArray(surviving))
        val timestamps = keys.mapNotNull { key ->
            max(localTimestamps[key] ?: 0L, remoteTimestamps[key] ?: 0L)
                .takeIf { it > 0L }
                ?.let { key to it }
        }.toMap()
        if (timestamps.isNotEmpty()) {
            mergedChanges.put(
                profileId,
                timestamps.entries.joinToString("|") { (key, value) -> "$key,$value" },
            )
        }
    }
    if (profileIds.isNotEmpty()) {
        local.put(listKey, mergedProfiles)
    }
    if (mergedChanges.length() > 0) {
        local.put(changesKey, mergedChanges)
    }
}

private fun profileIdsFor(first: JSONObject, second: JSONObject): Set<String> {
    return LinkedHashSet<String>().apply {
        first.keys().forEachRemaining { add(it) }
        second.keys().forEachRemaining { add(it) }
    }
}

private fun decodeIntArray(array: JSONArray?): List<Int> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        array.optInt(index).takeIf { array.opt(index) != null }
    }
}

private fun decodeStringArray(array: JSONArray?): List<String> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        array.optString(index).trim().takeIf { it.isNotBlank() }
    }
}

/**
 * Shared cloud sync logic used by both SettingsViewModel (full push/pull on
 * Settings screen) and ProfileViewModel (pull on profile selection).
 *
 * This repository handles the data layer: build the cloud JSON snapshot,
 * push it to the server, and restore cloud state to local repositories.
 * UI-specific concerns (toasts, loading indicators) are left to the ViewModels.
 */
@Singleton
class CloudSyncRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val profileRepository: ProfileRepository,
    private val profileManager: ProfileManager,
    private val catalogRepository: CatalogRepository,
    private val iptvRepository: IptvRepository,
    private val streamRepository: StreamRepository,
    private val homeServerRepository: HomeServerRepository,
    private val traktRepository: TraktRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val watchlistRepository: WatchlistRepository,
    private val profileAvatarImageManager: ProfileAvatarImageManager,
    private val invalidationBus: CloudSyncInvalidationBus,
    private val syncProviderStore: com.arflix.tv.data.repository.sync.SyncProviderStore,
    private val usenetRepository: dagger.Lazy<com.arflix.tv.data.usenet.UsenetRepository>
) {
    private companion object {
        const val FORCED_RESTORE_PUSH_GUARD_MS = 15_000L
    }

    private val TAG = "CloudSync"
    private val gson = Gson()
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudSyncLocalDirtyAtKey = longPreferencesKey("cloud_sync_local_dirty_at")
    private val cloudSyncLastPushAtKey = longPreferencesKey("cloud_sync_last_push_at")
    private val cloudSyncLastAppliedAtKey = longPreferencesKey("cloud_sync_last_applied_at")
    // Per-field last-writer-wins support (multi-device conflict resolution). `fieldTs` maps a
    // canonical field key ("g:accentColor", "p:<profileId>:autoPlayNext") → epochMs of the last
    // LOCAL change; `fieldBase` stores the value we last stamped, so we can detect local changes by
    // diffing without hooking every write site.
    private val cloudSyncFieldTsKey = stringPreferencesKey("cloud_sync_field_ts")
    private val cloudSyncFieldBaseKey = stringPreferencesKey("cloud_sync_field_base")
    private val globalDnsProviderKey = stringPreferencesKey(OkHttpProvider.DNS_PROVIDER_PREF_KEY)
    private val customUserAgentKey = stringPreferencesKey(OkHttpProvider.USER_AGENT_PREF_KEY)
    @Volatile
    private var latestLocalDirtyAt: Long = 0L

    private fun payloadSizeBucket(payload: String): String = when {
        payload.length < 10_000 -> "lt_10kb"
        payload.length < 100_000 -> "lt_100kb"
        payload.length < 1_000_000 -> "lt_1mb"
        else -> "gte_1mb"
    }

    private fun cloudPayloadProfileCount(payload: String): Int? {
        if (payload.isBlank()) return null
        return try {
            val root = JSONObject(payload)
            if (!root.has("profiles")) null else root.optJSONArray("profiles")?.length() ?: 0
        } catch (e: Exception) {
            null
        }
    }

    private fun hasMeaningfulLocalProfiles(profiles: List<Profile>): Boolean {
        if (profiles.isEmpty()) return false
        if (profiles.size > 1) return true

        val profile = profiles.first()
        return !profile.name.equals("Profile 1", ignoreCase = true) ||
            profile.avatarId != 0 ||
            profile.avatarImageVersion > 0L ||
            profile.isKidsProfile ||
            profile.isLocked ||
            !profile.pin.isNullOrBlank()
    }

    suspend fun hasMeaningfulLocalProfiles(): Boolean {
        return hasMeaningfulLocalProfiles(profileRepository.getProfiles())
    }

    private fun shouldRestoreRemoteBeforePush(localPayload: String, remotePayload: String): Boolean {
        val localRank = accountSyncPayloadRestoreRank(localPayload)
        val remoteRank = accountSyncPayloadRestoreRank(remotePayload)

        if (localRank >= 40) return false
        return remoteRank >= 40 && localRank < 40
    }

    private fun mergeAddonsForSharedRestore(addonLists: Iterable<List<Addon>>): List<Addon> {
        val merged = LinkedHashMap<String, Addon>()
        addonLists.flatten().forEach { addon ->
            val id = addon.id.trim()
            if (id.isNotBlank()) {
                merged.putIfAbsent(id, addon)
            }
        }
        return merged.values.toList()
    }

    /**
     * Serializes push/pull so they can never overlap. Without this, a manual
     * Save in Settings that coincides with a realtime pull (or a startup pull
     * that coincides with an auto-push) can interleave DataStore writes and
     * leave the local cache diverged from the cloud — which showed up as
     * "sync silently stops, needs logout/login to recover".
     */
    private val cloudSyncMutex = Mutex()
    @Volatile
    private var lastSuccessfulCloudPullAtMs = 0L
    private val cloudPullBurstWindowMs = 30_000L
    private val cloudPullRevisionGate = CloudPullRevisionGate()

    /** Callback invoked after a successful push so realtime listeners can skip the echo. */
    var onPushCompleted: (() -> Unit)? = null

    /**
     * Dirty flag: set to true when a push fails, cleared on next successful push.
     * Callers (HomeViewModel.pullCloudStateOnResume, RealtimeSyncManager periodic sync)
     * can check this and retry the push so failed pushes aren't permanently lost.
     */
    @Volatile
    var isPushDirty: Boolean = false
        private set

    fun markLocalStateDirty() {
        val dirtyAt = System.currentTimeMillis()
        latestLocalDirtyAt = max(latestLocalDirtyAt, dirtyAt)
        isPushDirty = true
        repositoryScope.launch {
            persistLocalDirty(dirtyAt)
        }
    }

    suspend fun markLocalStateDirtyNow() {
        val dirtyAt = System.currentTimeMillis()
        latestLocalDirtyAt = max(latestLocalDirtyAt, dirtyAt)
        isPushDirty = true
        persistLocalDirty(dirtyAt)
    }

    private suspend fun persistLocalDirty(dirtyAt: Long) {
        if (dirtyAt <= 0L || latestLocalDirtyAt <= 0L) return
        context.settingsDataStore.edit { prefs ->
            if (latestLocalDirtyAt <= 0L) return@edit
            val existing = prefs[cloudSyncLocalDirtyAtKey] ?: 0L
            prefs[cloudSyncLocalDirtyAtKey] = max(existing, dirtyAt)
        }
    }

    private suspend fun markPushFailedDirty() {
        val dirtyAt = latestLocalDirtyAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        latestLocalDirtyAt = max(latestLocalDirtyAt, dirtyAt)
        isPushDirty = true
        persistLocalDirty(dirtyAt)
    }

    private suspend fun clearLocalDirtyAfterSuccessfulPush() {
        latestLocalDirtyAt = 0L
        isPushDirty = false
        iptvRepository.clearGroupPreferencesLocallyDirty()
        catalogRepository.clearCatalogOrderLocallyDirty()
        context.settingsDataStore.edit { prefs ->
            prefs.remove(cloudSyncLocalDirtyAtKey)
            prefs[cloudSyncLastPushAtKey] = System.currentTimeMillis()
        }
    }

    private suspend fun clearStaleLocalDirtyBeforeRemoteRestore() {
        latestLocalDirtyAt = 0L
        isPushDirty = false
        context.settingsDataStore.edit { prefs ->
            prefs.remove(cloudSyncLocalDirtyAtKey)
        }
    }

    suspend fun hasPendingLocalChanges(): Boolean {
        val storedDirtyAt = context.settingsDataStore.data.first()[cloudSyncLocalDirtyAtKey] ?: 0L
        if (storedDirtyAt > 0L) {
            latestLocalDirtyAt = max(latestLocalDirtyAt, storedDirtyAt)
        }
        return isPushDirty || latestLocalDirtyAt > 0L || storedDirtyAt > 0L
    }

    private suspend fun markCloudPayloadApplied(payload: String, payloadHash: Int) {
        val cloudUpdatedAt = try { JSONObject(payload).optLong("updatedAt", 0L) } catch (e: Exception) { 0L }
        context.settingsDataStore.edit { prefs ->
            prefs[cloudSyncLastAppliedAtKey] = cloudUpdatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            prefs[androidx.datastore.preferences.core.intPreferencesKey("cloud_sync_last_applied_hash")] = payloadHash
        }
    }

    enum class RestoreResult { RESTORED, UNCHANGED, NO_BACKUP, FAILED }

    // ── Data class for per-profile settings stored in cloud ──

    data class CloudProfileSettings(
        val defaultSubtitle: String = "Off",
        val defaultAudioLanguage: String = "Auto (Original)",
        val contentLanguage: String = "de-DE",
        // Null while no device has stored one: a missing value must not reset the local choice.
        val streamingRegion: String? = null,
        val subtitleSize: String = "Medium",
        val subtitleColor: String = "White",
        val subtitleStyle: String = "Bold",
        val subtitleFont: String? = null,
        val subtitleOffset: String = "Bottom",
        val subtitleStylized: Boolean = true,
        val cardLayoutMode: String = CARD_LAYOUT_MODE_LANDSCAPE,
        val liveTvLayoutMode: String = "streamnet",
        val liveTvNetflixTitleSize: String = "Normal",
        val liveTvNetflixDescriptionSize: String = "Normal",
        val liveTvClassicTitleSize: String = "Normal",
        val liveTvClassicDescriptionSize: String = "Normal",
        val liveTvShowChannelNumbers: Boolean = false,
        val frameRateMatchingMode: String = "Off",
        val autoPlayNext: Boolean = true,
        val autoPlaySingleSource: Boolean = true,
        val autoPlayMinQuality: String = "Any",
        val trailerAutoPlay: Boolean = false,
        val trailerSoundEnabled: Boolean = false,
        val trailerDelaySeconds: Int = 2,
        val trailerInCards: Boolean = true,
        // Null until a device stores one: a missing value must not reset the local choice.
        val trailerCinemaMode: Boolean? = null,
        val clockFormat: String = "24h",
        val accentColor: String? = null,
        val showBudget: Boolean = true,
        val showCertification: Boolean? = null,
        val autoScrollHomeOverview: Boolean? = null,
        val showEpisodeRatings: Boolean? = null,
        val showLoadingStats: Boolean? = null,
        val smoothScrolling: Boolean? = null,
        // Null until a device stores one: a missing value must not reset the local choice.
        val homeBillboard: Boolean? = null,
        val homeBillboardSource: String? = null,
        val spoilerBlurEnabled: Boolean = false,
        val volumeBoostDb: Int = 0,
        val includeSpecials: Boolean = false,
        val dnsProvider: String = "system",
        val subtitleUsageJson: String = "",
        val subtitleSettingsUpdatedAt: Long = 0L,
        val secondarySubtitle: String = "Off",
        val filterSubtitlesByLanguage: Boolean = true,
        val homeServerConnectionJson: String? = null,
        val torrServerBaseUrl: String? = null,
        val catalogueRowLayoutModes: Map<String, String> = emptyMap(),
        // Per-profile since 2.6.023; null = not stored by any device yet (never resets a local choice).
        val oledBlackBackground: Boolean? = null,
        val accentGradientBackground: Boolean? = null,
        val subtitlePreloadEnabled: Boolean? = null,
        val subtitleRemoveHearingImpaired: Boolean? = null,
        val subtitleAiEnabled: Boolean? = null,
        val subtitleAiAutoSelect: Boolean? = null,
        val subtitleAiFindBestMatch: Boolean? = null,
        val subtitleAiModel: String? = null
    )

    // ── DataStore key helpers ──

    private fun contentLanguageKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "content_language")
    private fun streamingRegionKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "streaming_region")
    private fun trailerAutoPlayKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "trailer_auto_play")
    private fun trailerSoundEnabledKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "trailer_sound_enabled")
    private fun trailerCinemaModeKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "trailer_cinema_mode")

    private fun trailerInCardsKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "trailer_in_cards")
    private fun trailerDelayKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "trailer_delay_seconds")
    private fun clockFormatKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "clock_format")
    private fun accentColorKeyFor(profileId: String) = profileAccentColorKey(profileId)
    private fun showBudgetKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "show_budget_on_home")
    private fun showCertificationKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "show_certification")
    private fun autoScrollHomeOverviewKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "auto_scroll_home_overview")
    private fun showEpisodeRatingsKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "show_episode_ratings")
    private fun showLoadingStatsKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "show_loading_stats")
    private fun smoothScrollingKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "smooth_scrolling")
    private fun homeBillboardKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "home_billboard")
    private fun homeBillboardSourceKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "home_billboard_source")
    private fun spoilerBlurKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "spoiler_blur")
    private fun volumeBoostDbKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "volume_boost_db")
    private fun dnsProviderKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "dns_provider")
    private fun subtitleUsageKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_usage_v1")
    private fun subtitleSettingsUpdatedAtKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_settings_updated_at")

    private fun subtitleSizeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_size")
    private fun subtitleColorKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_color")
    private fun subtitleOffsetKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_offset")
    private fun subtitleStyleKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_style")
    private fun subtitleFontKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "subtitle_font")
    private fun subtitleStylizedKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "subtitle_stylized")
    private fun iptvHiddenGroupsKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "iptv_hidden_groups")
    private fun iptvGroupOrderKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "iptv_group_order")
    private fun secondarySubtitleKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "secondary_subtitle")
    private fun filterSubtitlesByLanguageKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "filter_subtitles_by_lang")
    private fun defaultSubtitleKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "default_subtitle")
    private fun defaultAudioLanguageKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "default_audio_language")
    private fun cardLayoutModeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "card_layout_mode")
    private fun liveTvLayoutModeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "live_tv_layout_mode")
    private fun liveTvNetflixTitleSizeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "live_tv_netflix_title_size")
    private fun liveTvNetflixDescriptionSizeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "live_tv_netflix_description_size")
    private fun liveTvClassicTitleSizeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "live_tv_classic_title_size")
    private fun liveTvClassicDescriptionSizeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "live_tv_classic_description_size")
    private fun liveTvShowChannelNumbersKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "live_tv_show_channel_numbers")
    private fun frameRateMatchingModeKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "frame_rate_matching_mode")
    private fun autoPlayNextKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "auto_play_next")
    private fun autoPlaySingleSourceKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "auto_play_single_source")
    private fun autoPlayMinQualityKeyFor(profileId: String) =
        profileManager.profileStringKeyFor(profileId, "auto_play_min_quality")
    private fun includeSpecialsKeyFor(profileId: String) =
        profileManager.profileBooleanKeyFor(profileId, "include_specials")
    private fun dnsProviderKey() = profileManager.profileStringKey("dns_provider")
    private fun subtitleUsageKey() = profileManager.profileStringKey("subtitle_usage_v1")
    private fun subtitleSettingsUpdatedAtKey() = profileManager.profileStringKey("subtitle_settings_updated_at")

    // Global AI subtitle keys (non-profile-scoped, device-wide)
    private val subtitleAiEnabledKey = androidx.datastore.preferences.core.booleanPreferencesKey("subtitle_ai_enabled")
    private val subtitleAiAutoSelectKey = androidx.datastore.preferences.core.booleanPreferencesKey("subtitle_ai_auto_select")
    private val subtitleAiFindBestMatchKey = androidx.datastore.preferences.core.booleanPreferencesKey("subtitle_ai_find_best_match")
    private val subtitlePreloadEnabledKey = androidx.datastore.preferences.core.booleanPreferencesKey("subtitle_preload_enabled")
    private val dolbyVisionCompatKey = androidx.datastore.preferences.core.booleanPreferencesKey("dolby_vision_compat")
    private val subtitleAiApiKeyKey = androidx.datastore.preferences.core.stringPreferencesKey("subtitle_ai_api_key")
    private val subtitleAiModelKey = androidx.datastore.preferences.core.stringPreferencesKey("subtitle_ai_model")
    private val subtitleRemoveHearingImpairedKey = androidx.datastore.preferences.core.booleanPreferencesKey("subtitle_remove_hearing_impaired")

    // Active-profile key shortcuts (used for legacy flat fields in snapshot)
    private fun defaultSubtitleKey() = profileManager.profileStringKey("default_subtitle")
    private fun defaultAudioLanguageKey() = profileManager.profileStringKey("default_audio_language")
    private fun cardLayoutModeKey() = profileManager.profileStringKey("card_layout_mode")
    private fun liveTvLayoutModeKey() = profileManager.profileStringKey("live_tv_layout_mode")
    private fun liveTvNetflixTitleSizeKey() = profileManager.profileStringKey("live_tv_netflix_title_size")
    private fun liveTvNetflixDescriptionSizeKey() = profileManager.profileStringKey("live_tv_netflix_description_size")
    private fun liveTvClassicTitleSizeKey() = profileManager.profileStringKey("live_tv_classic_title_size")
    private fun liveTvClassicDescriptionSizeKey() = profileManager.profileStringKey("live_tv_classic_description_size")
    private fun liveTvShowChannelNumbersKey() = profileManager.profileBooleanKey("live_tv_show_channel_numbers")
    private fun frameRateMatchingModeKey() = profileManager.profileStringKey("frame_rate_matching_mode")
    private fun autoPlayNextKey() = profileManager.profileBooleanKey("auto_play_next")
    private fun autoPlaySingleSourceKey() = profileManager.profileBooleanKey("auto_play_single_source")
    private fun autoPlayMinQualityKey() = profileManager.profileStringKey("auto_play_min_quality")
    private fun includeSpecialsKey() = profileManager.profileBooleanKey("include_specials")

    private fun catalogueRowLayoutModesForProfile(
        prefs: androidx.datastore.preferences.core.Preferences,
        profileId: String
    ): Map<String, String> {
        val prefix = catalogueRowLayoutPreferencePrefixFor(profileId)
        return prefs.asMap()
            .mapNotNull { (key, value) ->
                val rowKey = catalogueRowLayoutKeyFromPreferenceName(profileId, key.name)
                    ?: return@mapNotNull null
                val normalized = normalizeCardLayoutMode(value as? String)
                if (key.name.startsWith(prefix)) rowKey to normalized else null
            }
            .toMap()
    }

    // ── Normalize helpers ──

    private fun normalizeLiveTvLayoutMode(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "classic" -> "classic"
            null -> com.arflix.tv.util.LiveTvLayoutDefault.get(context)
            else -> "streamnet"
        }
    }

    private fun normalizeLiveTvInfoTextSize(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "small" -> "Small"
            "large" -> "Large"
            "extra large", "extra_large", "xlarge", "xl" -> "Extra Large"
            else -> "Normal"
        }
    }

    private fun normalizeFrameRateMode(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "off" -> "Off"
            "seamless", "seamless only", "only if seamless", "only_if_seamless" -> "Seamless only"
            "always" -> "Always"
            else -> "Off"
        }
    }

    private fun normalizeAutoPlayMinQuality(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "any" -> "Any"
            "720p", "hd" -> "720p"
            "1080p", "fullhd", "fhd" -> "1080p"
            "4k", "2160p", "uhd" -> "4K"
            else -> "Any"
        }
    }

    // ══════════════════════════════════════════════════════════
    //  PER-FIELD TIMESTAMP LAST-WRITER-WINS (multi-device merge)
    // ══════════════════════════════════════════════════════════
    //
    // The cloud payload is one whole-account blob written last-writer-wins with no clock, so an
    // already-open device can revert a peer's setting by pushing its stale snapshot. To fix that
    // without a backend change, every scalar setting carries a per-field `fieldUpdatedAt` timestamp
    // and both PUSH and APPLY merge field-by-field: a field is only overwritten by a value with a
    // NEWER timestamp. Scope = genuine globals + per-profile settings; list domains keep their
    // existing merges; `defaultSubtitle` keeps its own `subtitleSettingsUpdatedAt` logic.

    private val globalMergeKeys = listOf(
        "accentColor", "skipProfileSelection", "customUserAgent",
        "dnsProvider", "dolbyVisionCompatEnabled", "subtitleAiApiKey"
    ) + com.arflix.tv.data.usenet.USENET_CLOUD_KEYS
    // Per-profile fields excluded from the generic merge (handled by their own logic / not values).
    private val profileMergeExclude = setOf("defaultSubtitle", "subtitleSettingsUpdatedAt")
    private val iptvMergeExclude = setOf(
        "hiddenGroups",
        "hiddenChannels",
        "channelOrder",
        "groupOrder",
        "groupOrderSchema",
        "groupPreferencesUpdatedAt",
    )

    /** Canonical field keys present in [root]: "g:<globalKey>" and "p:<profileId>:<field>". */
    private fun mergeKeysOf(root: JSONObject): List<String> {
        val keys = ArrayList<String>()
        for (g in globalMergeKeys) if (root.has(g)) keys.add("g:$g")
        root.optJSONObject("profileSettingsById")?.let { ps ->
            for (pid in ps.keys()) {
                ps.optJSONObject(pid)?.let { p ->
                    for (f in p.keys()) if (f !in profileMergeExclude) keys.add("p:$pid:$f")
                }
            }
        }
        root.optJSONObject("iptvByProfile")?.let { iptv ->
            for (pid in iptv.keys()) {
                val profile = iptv.optJSONObject(pid) ?: continue
                for (field in profile.keys()) {
                    if (field !in iptvMergeExclude) keys.add("i:$pid:$field")
                }
            }
        }
        return keys
    }

    private fun mergeFieldValue(root: JSONObject, key: String): Any? {
        if (key.startsWith("g:")) {
            val k = key.substring(2)
            return if (root.has(k)) root.get(k) else null
        }
        if (key.startsWith("i:")) {
            val rest = key.substring(2)
            val pid = rest.substringBefore(':')
            val field = rest.substringAfter(':')
            val profile = root.optJSONObject("iptvByProfile")?.optJSONObject(pid) ?: return null
            return if (profile.has(field)) profile.get(field) else null
        }
        val rest = key.substring(2)
        val pid = rest.substringBefore(':')
        val field = rest.substringAfter(':')
        val p = root.optJSONObject("profileSettingsById")?.optJSONObject(pid) ?: return null
        return if (p.has(field)) p.get(field) else null
    }

    private fun setMergeFieldValue(root: JSONObject, key: String, value: Any) {
        if (key.startsWith("g:")) {
            root.put(key.substring(2), value)
            return
        }
        if (key.startsWith("i:")) {
            val rest = key.substring(2)
            val pid = rest.substringBefore(':')
            val field = rest.substringAfter(':')
            val profiles = root.optJSONObject("iptvByProfile")
                ?: JSONObject().also { root.put("iptvByProfile", it) }
            val profile = profiles.optJSONObject(pid) ?: JSONObject().also { profiles.put(pid, it) }
            profile.put(field, value)
            return
        }
        val rest = key.substring(2)
        val pid = rest.substringBefore(':')
        val field = rest.substringAfter(':')
        val ps = root.optJSONObject("profileSettingsById") ?: JSONObject().also { root.put("profileSettingsById", it) }
        val p = ps.optJSONObject(pid) ?: JSONObject().also { ps.put(pid, it) }
        p.put(field, value)
    }

    private suspend fun loadJsonMap(key: androidx.datastore.preferences.core.Preferences.Key<String>): JSONObject {
        val raw = context.settingsDataStore.data.first()[key]
        return runCatching { if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw) }.getOrDefault(JSONObject())
    }

    suspend fun markProfileSettingDirty(fieldName: String) {
        val profileId = profileManager.getProfileId()
        val key = "p:$profileId:$fieldName"
        val timestamps = loadJsonMap(cloudSyncFieldTsKey)
        timestamps.put(key, System.currentTimeMillis())
        context.settingsDataStore.edit { prefs ->
            prefs[cloudSyncFieldTsKey] = timestamps.toString()
        }
    }

    /**
     * Diff current local field values in [localRoot] against the stored baseline; stamp changed
     * fields with now() and persist the timestamp + baseline maps. Returns the timestamp map so the
     * caller can embed it as `fieldUpdatedAt`. Generic — no per-write hooks; a change is stamped on
     * the next snapshot build, within the push debounce.
     */
    private suspend fun stampAndLoadFieldTs(localRoot: JSONObject): JSONObject {
        val tsMap = loadJsonMap(cloudSyncFieldTsKey)
        val baseMap = loadJsonMap(cloudSyncFieldBaseKey)
        val now = System.currentTimeMillis()
        var changed = false
        for (key in mergeKeysOf(localRoot)) {
            val current = mergeFieldValue(localRoot, key)?.toString() ?: continue
            val base = if (baseMap.has(key)) baseMap.optString(key) else null
            if (base == null) {
                // First time we've seen this field (e.g. a fresh upgrade): record the baseline but
                // do NOT stamp a timestamp. A field with no prior baseline is not evidence of a
                // local change, so it must not out-timestamp a peer's newer cloud value and revert
                // it — it stays untimestamped (loses to any real cloud timestamp) until the user
                // actually changes it, which the next build detects via this baseline.
                baseMap.put(key, current)
                if (key.startsWith("i:") && isPushDirty) {
                    tsMap.put(key, now)
                }
                changed = true
            } else if (base != current) {
                baseMap.put(key, current)
                tsMap.put(key, now)
                changed = true
            }
        }
        if (changed) {
            context.settingsDataStore.edit {
                it[cloudSyncFieldTsKey] = tsMap.toString()
                it[cloudSyncFieldBaseKey] = baseMap.toString()
            }
        }
        return tsMap
    }

    /**
     * After applying a merged remote payload, reset the local baseline + timestamps to match it so
     * the next snapshot build doesn't re-stamp remote-applied values as fresh local changes (which
     * would ping-pong them back).
     */
    private suspend fun persistFieldStateFromApplied(appliedRoot: JSONObject) {
        val ts = appliedRoot.optJSONObject("fieldUpdatedAt") ?: JSONObject()
        val base = JSONObject()
        for (key in mergeKeysOf(appliedRoot)) {
            mergeFieldValue(appliedRoot, key)?.let { base.put(key, it.toString()) }
        }
        context.settingsDataStore.edit {
            it[cloudSyncFieldTsKey] = ts.toString()
            it[cloudSyncFieldBaseKey] = base.toString()
        }
    }

    private data class SettingsMergeResult(val json: String, val otherWonKeys: Set<String>)

    /**
     * Field-level last-writer-wins: returns [baseStr] with each merge field replaced by [otherStr]'s
     * value where [otherStr]'s per-field timestamp is strictly newer; `fieldUpdatedAt` becomes the
     * per-key max. `otherWonKeys` = the fields where [otherStr] won. Used both ways: on PUSH
     * base=local/other=remote (never write a field older than cloud's); on APPLY base=remote/
     * other=local (never let an older remote value overwrite a newer-unpushed local one).
     */
    private fun mergeSettingsByTimestamp(baseStr: String, otherStr: String): SettingsMergeResult {
        val base = try { JSONObject(baseStr) } catch (e: org.json.JSONException) { null } ?: return SettingsMergeResult(baseStr, emptySet())
        val other = try { JSONObject(otherStr) } catch (e: org.json.JSONException) { null } ?: return SettingsMergeResult(baseStr, emptySet())
        val baseTs = base.optJSONObject("fieldUpdatedAt") ?: JSONObject()
        val otherTs = other.optJSONObject("fieldUpdatedAt") ?: JSONObject()
        val mergedTs = try { JSONObject(baseTs.toString()) } catch (e: org.json.JSONException) { JSONObject() }
        val otherWon = HashSet<String>()
        val allKeys = LinkedHashSet<String>().apply { addAll(mergeKeysOf(base)); addAll(mergeKeysOf(other)) }
        for (key in allKeys) {
            val bt = baseTs.optLong(key, 0L)
            val ot = otherTs.optLong(key, 0L)
            if (ot > bt) {
                val v = mergeFieldValue(other, key)
                if (v != null) {
                    setMergeFieldValue(base, key, v)
                    mergedTs.put(key, ot)
                    otherWon.add(key)
                }
            } else if (bt > 0L) {
                mergedTs.put(key, bt)
            }
        }
        base.put("fieldUpdatedAt", mergedTs)
        return SettingsMergeResult(base.toString(), otherWon)
    }

    // ══════════════════════════════════════════════════════════
    //  BUILD CLOUD SNAPSHOT JSON
    // ══════════════════════════════════════════════════════════

    /**
     * Builds the full cloud snapshot JSON for all profiles.
     * This replaces the SettingsViewModel version and does NOT reference any UI state.
     */
    suspend fun buildCloudSnapshotJson(): String {
        val prefs = context.settingsDataStore.data.first()
        val root = JSONObject()
        val profiles = profileRepository.getProfiles()
        val globalDnsProvider = prefs[globalDnsProviderKey] ?: prefs[dnsProviderKey()] ?: "system"

        // Per-profile settings
        val profileSettingsById = buildMap<String, CloudProfileSettings> {
            profiles.forEach { profile ->
                put(
                    profile.id,
                    CloudProfileSettings(
                        defaultSubtitle = prefs[defaultSubtitleKeyFor(profile.id)] ?: "Off",
                        defaultAudioLanguage = prefs[defaultAudioLanguageKeyFor(profile.id)] ?: "Auto (Original)",
                        contentLanguage = prefs[contentLanguageKeyFor(profile.id)] ?: "de-DE",
                        streamingRegion = normalizeStreamingRegionSetting(prefs[streamingRegionKeyFor(profile.id)]),

                        trailerAutoPlay = prefs[trailerAutoPlayKeyFor(profile.id)] ?: false,
                        trailerSoundEnabled = prefs[trailerSoundEnabledKeyFor(profile.id)] ?: false,
                        trailerDelaySeconds = prefs[trailerDelayKeyFor(profile.id)]?.toIntOrNull() ?: 2,
                        trailerInCards = prefs[trailerInCardsKeyFor(profile.id)] ?: true,
                        trailerCinemaMode = prefs[trailerCinemaModeKeyFor(profile.id)],
                        clockFormat = prefs[clockFormatKeyFor(profile.id)] ?: "24h",
                        accentColor = prefs[accentColorKeyFor(profile.id)]
                            ?: prefs[ACCENT_COLOR_KEY]
                            ?: "Orange",
                        showBudget = prefs[showBudgetKeyFor(profile.id)] ?: true,
                        showCertification = prefs[showCertificationKeyFor(profile.id)] ?: true,
                        autoScrollHomeOverview = prefs[autoScrollHomeOverviewKeyFor(profile.id)] ?: false,
                        showEpisodeRatings = prefs[showEpisodeRatingsKeyFor(profile.id)] ?: true,
                        showLoadingStats = prefs[showLoadingStatsKeyFor(profile.id)] ?: true,
                        smoothScrolling = prefs[smoothScrollingKeyFor(profile.id)] ?: true,
                        homeBillboard = prefs[homeBillboardKeyFor(profile.id)],
                        homeBillboardSource = prefs[homeBillboardSourceKeyFor(profile.id)],
                        spoilerBlurEnabled = prefs[spoilerBlurKeyFor(profile.id)] ?: false,
                        volumeBoostDb = prefs[volumeBoostDbKeyFor(profile.id)]?.toIntOrNull()?.coerceIn(0, 15) ?: 0,
                        dnsProvider = prefs[dnsProviderKeyFor(profile.id)] ?: globalDnsProvider,
                        subtitleUsageJson = prefs[subtitleUsageKeyFor(profile.id)] ?: "",
                        subtitleSettingsUpdatedAt = prefs[subtitleSettingsUpdatedAtKeyFor(profile.id)]?.toLongOrNull() ?: 0L,
                        subtitleSize = prefs[subtitleSizeKeyFor(profile.id)] ?: "Medium",
                        subtitleColor = prefs[subtitleColorKeyFor(profile.id)] ?: "White",
                        subtitleOffset = prefs[subtitleOffsetKeyFor(profile.id)] ?: "Bottom",
                        subtitleStyle = prefs[subtitleStyleKeyFor(profile.id)] ?: "Bold",
                        subtitleFont = prefs[subtitleFontKeyFor(profile.id)] ?: "System",
                        subtitleStylized = prefs[subtitleStylizedKeyFor(profile.id)] ?: true,
                        secondarySubtitle = prefs[secondarySubtitleKeyFor(profile.id)] ?: "Off",
                        filterSubtitlesByLanguage = prefs[filterSubtitlesByLanguageKeyFor(profile.id)] ?: true,
                        homeServerConnectionJson = homeServerRepository.exportCloudConnectionsJsonForProfile(profile.id),
                        torrServerBaseUrl = streamRepository.exportTorrServerBaseUrlForProfile(profile.id),
                        catalogueRowLayoutModes = catalogueRowLayoutModesForProfile(prefs, profile.id),
                        cardLayoutMode = normalizeCardLayoutMode(
                            prefs[cardLayoutModeKeyFor(profile.id)] ?: CARD_LAYOUT_MODE_LANDSCAPE
                        ),
                        liveTvLayoutMode = normalizeLiveTvLayoutMode(prefs[liveTvLayoutModeKeyFor(profile.id)]),
                        liveTvNetflixTitleSize = normalizeLiveTvInfoTextSize(prefs[liveTvNetflixTitleSizeKeyFor(profile.id)]),
                        liveTvNetflixDescriptionSize = normalizeLiveTvInfoTextSize(prefs[liveTvNetflixDescriptionSizeKeyFor(profile.id)]),
                        liveTvClassicTitleSize = normalizeLiveTvInfoTextSize(prefs[liveTvClassicTitleSizeKeyFor(profile.id)]),
                        liveTvClassicDescriptionSize = normalizeLiveTvInfoTextSize(prefs[liveTvClassicDescriptionSizeKeyFor(profile.id)]),
                        liveTvShowChannelNumbers = prefs[liveTvShowChannelNumbersKeyFor(profile.id)] ?: false,
                        frameRateMatchingMode = normalizeFrameRateMode(
                            prefs[frameRateMatchingModeKeyFor(profile.id)] ?: "Off"
                        ),
                        autoPlayNext = prefs[autoPlayNextKeyFor(profile.id)] ?: true,
                        autoPlaySingleSource = prefs[autoPlaySingleSourceKeyFor(profile.id)] ?: true,
                        autoPlayMinQuality = normalizeAutoPlayMinQuality(
                            prefs[autoPlayMinQualityKeyFor(profile.id)] ?: "Any"
                        ),
                        includeSpecials = prefs[includeSpecialsKeyFor(profile.id)] ?: false,
                        oledBlackBackground = readProfileBoolean(prefs, profile.id, ProfileSettingName.OLED_BLACK_BACKGROUND, OLED_BLACK_BACKGROUND_KEY, false),
                        accentGradientBackground = readProfileBoolean(prefs, profile.id, ProfileSettingName.ACCENT_GRADIENT_BACKGROUND, ACCENT_GRADIENT_BACKGROUND_KEY, false),
                        subtitlePreloadEnabled = readProfileBoolean(prefs, profile.id, ProfileSettingName.SUBTITLE_PRELOAD_ENABLED, subtitlePreloadEnabledKey, true),
                        subtitleRemoveHearingImpaired = readProfileBoolean(prefs, profile.id, ProfileSettingName.SUBTITLE_REMOVE_HEARING_IMPAIRED, subtitleRemoveHearingImpairedKey, true),
                        subtitleAiEnabled = readProfileBoolean(prefs, profile.id, ProfileSettingName.SUBTITLE_AI_ENABLED, subtitleAiEnabledKey, false),
                        subtitleAiAutoSelect = readProfileBoolean(prefs, profile.id, ProfileSettingName.SUBTITLE_AI_AUTO_SELECT, subtitleAiAutoSelectKey, false),
                        subtitleAiFindBestMatch = readProfileBoolean(prefs, profile.id, ProfileSettingName.SUBTITLE_AI_FIND_BEST_MATCH, subtitleAiFindBestMatchKey, false),
                        subtitleAiModel = readProfileStringOrNull(prefs, profile.id, ProfileSettingName.SUBTITLE_AI_MODEL, subtitleAiModelKey) ?: "GROQ_LLAMA_70B"
                    )
                )
            }
        }

        root.put("version", 1)
        root.put("updatedAt", System.currentTimeMillis())
        // Legacy flat fields (for backward compat with older clients)
        root.put("defaultSubtitle", prefs[defaultSubtitleKey()] ?: "Off")
        root.put("defaultAudioLanguage", prefs[defaultAudioLanguageKey()] ?: "Auto (Original)")
        root.put("cardLayoutMode", normalizeCardLayoutMode(prefs[cardLayoutModeKey()] ?: CARD_LAYOUT_MODE_LANDSCAPE))
        root.put("liveTvLayoutMode", normalizeLiveTvLayoutMode(prefs[liveTvLayoutModeKey()]))
        root.put("liveTvNetflixTitleSize", normalizeLiveTvInfoTextSize(prefs[liveTvNetflixTitleSizeKey()]))
        root.put("liveTvNetflixDescriptionSize", normalizeLiveTvInfoTextSize(prefs[liveTvNetflixDescriptionSizeKey()]))
        root.put("liveTvClassicTitleSize", normalizeLiveTvInfoTextSize(prefs[liveTvClassicTitleSizeKey()]))
        root.put("liveTvClassicDescriptionSize", normalizeLiveTvInfoTextSize(prefs[liveTvClassicDescriptionSizeKey()]))
        root.put("liveTvShowChannelNumbers", prefs[liveTvShowChannelNumbersKey()] ?: false)
        root.put("frameRateMatchingMode", prefs[frameRateMatchingModeKey()] ?: "Off")
        root.put("autoPlayNext", prefs[autoPlayNextKey()] ?: true)
        root.put("autoPlaySingleSource", prefs[autoPlaySingleSourceKey()] ?: true)
        root.put("autoPlayMinQuality", normalizeAutoPlayMinQuality(prefs[autoPlayMinQualityKey()] ?: "Any"))
        root.put("includeSpecials", prefs[includeSpecialsKey()] ?: false)
        root.put("dnsProvider", globalDnsProvider)
        root.put("customUserAgent", prefs[customUserAgentKey] ?: "")
        // Top-level copies of the per-profile settings below mirror the active profile, for older apps.
        val mirrorProfileId = profileRepository.getActiveProfileId()
        root.put("oledBlackBackground", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.OLED_BLACK_BACKGROUND, OLED_BLACK_BACKGROUND_KEY, false))
        root.put("accentGradientBackground", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.ACCENT_GRADIENT_BACKGROUND, ACCENT_GRADIENT_BACKGROUND_KEY, false))
        val accentColor = prefs[ACCENT_COLOR_KEY] ?: "Orange"
        root.put("accentColor", accentColor)
        root.put("focusBorderColor", accentColor)
        root.put("subtitleUsageJson", prefs[subtitleUsageKey()] ?: "")
        root.put("subtitleSettingsUpdatedAt", prefs[subtitleSettingsUpdatedAtKey()]?.toLongOrNull() ?: 0L)
        root.put("skipProfileSelection", prefs[SKIP_PROFILE_SELECTION_KEY] ?: false)

        root.put("subtitleAiEnabled", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.SUBTITLE_AI_ENABLED, subtitleAiEnabledKey, false))
        root.put("subtitleAiAutoSelect", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.SUBTITLE_AI_AUTO_SELECT, subtitleAiAutoSelectKey, false))
        root.put("subtitleAiFindBestMatch", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.SUBTITLE_AI_FIND_BEST_MATCH, subtitleAiFindBestMatchKey, false))
        root.put("subtitlePreloadEnabled", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.SUBTITLE_PRELOAD_ENABLED, subtitlePreloadEnabledKey, true))
        root.put("subtitleAiModel", readProfileStringOrNull(prefs, mirrorProfileId, ProfileSettingName.SUBTITLE_AI_MODEL, subtitleAiModelKey) ?: "GROQ_LLAMA_70B")
        root.put("subtitleRemoveHearingImpaired", readProfileBoolean(prefs, mirrorProfileId, ProfileSettingName.SUBTITLE_REMOVE_HEARING_IMPAIRED, subtitleRemoveHearingImpairedKey, true))
        // Device/account-wide settings
        root.put("dolbyVisionCompatEnabled", prefs[dolbyVisionCompatKey] ?: true)
        root.put("subtitleAiApiKey", prefs[subtitleAiApiKeyKey] ?: "")
        // Usenet provider, indexers and quality (device-local data, synced like the other account-wide settings).
        runCatching { usenetRepository.get().currentSettings().putCloudFields(root) }

        root.put("activeProfileId", profileRepository.getActiveProfileId() ?: JSONObject.NULL)
        root.put("profiles", JSONArray(gson.toJson(profiles)))
        val existingAvatarPayload = authRepository.loadAccountSyncPayload()
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { payload ->
                runCatching {
                    JSONObject(payload)
                }.getOrNull()
            }
        root.put(
            "profileAvatarImagesById",
            profileAvatarImageManager.buildInlineAvatarImagesJson(
                profiles,
                existingAvatarPayload?.optJSONObject("profileAvatarImagesById"),
                existingAvatarPayload?.optJSONArray("profiles")
            )
        )
        root.put("profileSettingsById", JSONObject(gson.toJson(profileSettingsById)))

        // Validate active Trakt auth before exporting so revoked tokens do not
        // get written back to cloud and restored on the next launch.
        runCatching { traktRepository.hasTrakt() }

        // Trakt tokens per profile
        val traktTokens = traktRepository.exportTokensForProfiles(profiles.map { it.id })
        root.put("traktTokens", JSONObject(gson.toJson(traktTokens)))

        // MDBList selection (provider + API key) per profile
        val mdbListSyncByProfile = syncProviderStore.exportForProfiles(profiles.map { it.id })
        root.put("mdbListSyncByProfile", JSONObject(gson.toJson(mdbListSyncByProfile)))

        // Dismissed Continue Watching keys per profile (persist hide/remove state)
        val dismissedContinueWatchingByProfile =
            traktRepository.exportDismissedContinueWatchingForProfiles(profiles.map { it.id })
        root.put(
            "dismissedContinueWatchingByProfile",
            JSONObject(gson.toJson(dismissedContinueWatchingByProfile))
        )

        val localContinueWatchingByProfile =
            traktRepository.exportLocalContinueWatchingForProfiles(profiles.map { it.id })
        root.put(
            "localContinueWatchingByProfile",
            JSONObject(gson.toJson(localContinueWatchingByProfile))
        )

        val localWatchedMoviesByProfile =
            traktRepository.exportLocalWatchedMoviesForProfiles(profiles.map { it.id })
        root.put(
            "localWatchedMoviesByProfile",
            JSONObject(gson.toJson(localWatchedMoviesByProfile))
        )

        val localWatchedEpisodesByProfile =
            traktRepository.exportLocalWatchedEpisodesForProfiles(profiles.map { it.id })
        root.put(
            "localWatchedEpisodesByProfile",
            JSONObject(gson.toJson(localWatchedEpisodesByProfile))
        )
        root.put(
            "localWatchedMovieChangesByProfile",
            JSONObject(
                gson.toJson(
                    traktRepository.exportLocalWatchedMovieChangesForProfiles(profiles.map { it.id })
                )
            )
        )
        root.put(
            "localWatchedEpisodeChangesByProfile",
            JSONObject(
                gson.toJson(
                    traktRepository.exportLocalWatchedEpisodeChangesForProfiles(profiles.map { it.id })
                )
            )
        )

        // Installation/configuration is account-wide; activation is profile-specific.
        val sharedAddons = streamRepository.getSharedAddons()
        val addonsByProfile = buildMap<String, List<Addon>> {
            profiles.forEach { profile ->
                put(profile.id, streamRepository.getAddonsForProfile(profile.id))
            }
        }
        root.put("addonsByProfile", JSONObject(gson.toJson(addonsByProfile)))
        // Set-level timestamp so an intentional "removed everything" can be told apart from a blank
        // pull on apply (see reconcileAddonsWithCloud).
        root.put("addonsUpdatedAt", streamRepository.getAddonsUpdatedAt())

        // Catalogs per profile
        val catalogsByProfile = buildMap<String, List<CatalogConfig>> {
            profiles.forEach { profile ->
                put(
                    profile.id,
                    catalogRepository.getCatalogsForCloudSync(
                        profile.id,
                        addonsByProfile[profile.id].orEmpty()
                    )
                )
            }
        }
        root.put("catalogsByProfile", JSONObject(gson.toJson(catalogsByProfile)))

        // Hidden preinstalled catalogs per profile
        val hiddenPreinstalledByProfile = buildMap<String, List<String>> {
            profiles.forEach { profile ->
                put(profile.id, catalogRepository.getHiddenPreinstalledCatalogIdsForProfile(profile.id))
            }
        }
        root.put("hiddenPreinstalledByProfile", JSONObject(gson.toJson(hiddenPreinstalledByProfile)))

        // Hidden addon catalogs per profile — without this, a deletion on one
        // device is undone by another device's next addon sync.
        val hiddenAddonByProfile = buildMap<String, List<String>> {
            profiles.forEach { profile ->
                put(profile.id, catalogRepository.getHiddenAddonCatalogIdsForProfile(profile.id))
            }
        }
        root.put("hiddenAddonByProfile", JSONObject(gson.toJson(hiddenAddonByProfile)))

        val hiddenHomeServerByProfile = buildMap<String, List<String>> {
            profiles.forEach { profile ->
                put(profile.id, catalogRepository.getHiddenHomeServerCatalogIdsForProfile(profile.id))
            }
        }
        root.put("hiddenHomeServerByProfile", JSONObject(gson.toJson(hiddenHomeServerByProfile)))

        val hiddenCustomByProfile = buildMap<String, List<String>> {
            profiles.forEach { profile ->
                put(profile.id, catalogRepository.getHiddenCustomCatalogIdsForProfile(profile.id))
            }
        }
        root.put("hiddenCustomByProfile", JSONObject(gson.toJson(hiddenCustomByProfile)))

        val catalogsUpdatedAtByProfile = buildMap<String, Long> {
            profiles.forEach { profile ->
                put(profile.id, catalogRepository.getCatalogsUpdatedAtForProfile(profile.id))
            }
        }
        root.put("catalogsUpdatedAtByProfile", JSONObject(gson.toJson(catalogsUpdatedAtByProfile)))

        // IPTV config per profile (including favorites)
        val iptvByProfile = buildMap<String, IptvCloudProfileState> {
            profiles.forEach { profile ->
                put(profile.id, iptvRepository.exportCloudConfigForProfile(profile.id))
            }
        }
        root.put("iptvByProfile", JSONObject(gson.toJson(iptvByProfile)))
        root.put(
            "iptvManualVodLinksByProfile",
            JSONObject(gson.toJson(iptvRepository.exportManualVodLinks(profiles.map { it.id })))
        )

        // Watchlist per profile
        val watchlistByProfile = buildMap<String, List<LocalWatchlistItem>> {
            profiles.forEach { profile ->
                put(profile.id, watchlistRepository.exportWatchlistForProfile(profile.id))
            }
        }
        root.put("watchlistByProfile", JSONObject(gson.toJson(watchlistByProfile)))
        val watchlistUpdatedAtByProfile = buildMap<String, Long> {
            profiles.forEach { profile ->
                put(profile.id, watchlistRepository.exportWatchlistUpdatedAtForProfile(profile.id))
            }
        }
        root.put("watchlistUpdatedAtByProfile", JSONObject(gson.toJson(watchlistUpdatedAtByProfile)))
        val watchlistRemovedByProfile = buildMap<String, String> {
            profiles.forEach { profile ->
                val removals = watchlistRepository.exportWatchlistRemovedForProfile(profile.id)
                if (removals.isNotBlank()) put(profile.id, removals)
            }
        }
        root.put("watchlistRemovedByProfile", JSONObject(gson.toJson(watchlistRemovedByProfile)))

        // Backward compatibility fields (legacy single-profile clients)
        root.put("addons", JSONArray(gson.toJson(sharedAddons)))
        root.put("catalogs", JSONArray(gson.toJson(catalogRepository.getCatalogs())))
        root.put(
            "hiddenPreinstalledCatalogs",
            JSONArray(gson.toJson(catalogRepository.getHiddenPreinstalledCatalogIdsForActiveProfile()))
        )
        val iptvConfig = iptvRepository.observeConfig().first()
        root.put("iptvM3uUrl", iptvConfig.m3uUrl)
        root.put("iptvEpgUrl", iptvConfig.epgUrl)
        root.put("iptvFavoriteGroups", JSONArray(gson.toJson(iptvRepository.observeFavoriteGroups().first())))
        root.put("iptvFavoriteChannels", JSONArray(gson.toJson(iptvRepository.observeFavoriteChannels().first())))


        // Informational
        val isTraktLinked = traktRepository.hasTrakt()
        root.put("traktLinked", isTraktLinked)
        root.put("traktExpiration", JSONObject.NULL)

        // Per-field last-writer-wins timestamps (multi-device merge). Diff-stamps any locally
        // changed scalar setting and embeds the map so push/apply can merge field-by-field.
        root.put("fieldUpdatedAt", stampAndLoadFieldTs(root))

        return root.toString()
    }

    @Volatile
    private var lastPushedPayloadHash: Int? = null
    private var lastPushedRevision: Long? = null

    @Volatile
    var pushFailureCount: Int = 0
        private set

    @Volatile
    private var lastPushAttemptAt: Long = 0L

    @Volatile
    private var automaticPushBlockedUntil: Long = 0L

    // ══════════════════════════════════════════════════════════
    //  PUSH LOCAL STATE TO CLOUD
    // ══════════════════════════════════════════════════════════

    suspend fun pushToCloud(force: Boolean = false): Result<Unit> = withContext(Dispatchers.IO + BackgroundThreadPriority) {
        if (System.currentTimeMillis() < automaticPushBlockedUntil) {
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_skipped_forced_restore_guard",
                severity = "info",
            )
            return@withContext Result.success(Unit)
        }
        cloudSyncMutex.withLock {
            pushToCloudLocked(force = force, allowRemoteRestoreBeforePush = !force)
        }
    }

    /**
     * The push after a local change event. Like `pushToCloud(force = true)` it ignores the backoff, but it does not
     * upload a snapshot that is identical to the last successful upload: change events also fire without a real change,
     * and every such upload moved ~300 KB only for the server to answer "unchanged".
     */
    suspend fun pushChangesToCloud(): Result<Unit> = withContext(Dispatchers.IO + BackgroundThreadPriority) {
        if (System.currentTimeMillis() < automaticPushBlockedUntil) return@withContext Result.success(Unit)
        cloudSyncMutex.withLock {
            pushToCloudLocked(force = true, allowRemoteRestoreBeforePush = false, skipIfIdentical = true)
        }
    }

    suspend fun pushLocalSnapshotToCloud(): Result<Unit> = withContext(Dispatchers.IO + BackgroundThreadPriority) {
        cloudSyncMutex.withLock {
            pushToCloudLocked(force = true, allowRemoteRestoreBeforePush = false)
        }
    }

    private suspend fun pushToCloudLocked(
        force: Boolean = false,
        allowRemoteRestoreBeforePush: Boolean = true,
        skipIfIdentical: Boolean = false,
    ): Result<Unit> {
        val now = System.currentTimeMillis()
        if (!force && pushFailureCount > 0) {
            val requiredBackoffMs = (2_000L * (1 shl (pushFailureCount - 1).coerceAtMost(6))).coerceAtMost(300_000L)
            if (now - lastPushAttemptAt < requiredBackoffMs) {
                AppLogger.breadcrumb(
                    tag = "CloudSync",
                    message = "push_skipped_backoff delay=${requiredBackoffMs}",
                    severity = "info"
                )
                return Result.failure(IllegalStateException("Exponential backoff active: wait ${requiredBackoffMs}ms"))
            }
        }
        lastPushAttemptAt = now

        val userId = authRepository.getCurrentUserIdForSync()
        if (userId.isNullOrBlank()) {
            Log.w(TAG, "Push skipped: no valid cloud user session dirty=$isPushDirty force=$force")
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_skipped_not_logged_in dirty=$isPushDirty",
                severity = "warning"
            )
            return Result.failure(IllegalStateException("Not logged in"))
        }
        val payload = runCatching { buildCloudSnapshotJson() }.getOrElse {
            markPushFailedDirty()
            pushFailureCount++
            AppLogger.recordException(
                throwable = it,
                context = mapOf(
                    "error_area" to "CloudSync",
                    "cloud_flow" to "push_build_payload",
                    "dirty" to isPushDirty.toString()
                )
            )
            return Result.failure(it)
        }

        val remoteSnapshotResult = authRepository.loadAccountSyncSnapshot()
        if (remoteSnapshotResult.isFailure) {
            val error = remoteSnapshotResult.exceptionOrNull()
                ?: IllegalStateException("Cloud snapshot revision unavailable")
            markPushFailedDirty()
            pushFailureCount++
            AppLogger.recordException(
                throwable = error,
                context = mapOf(
                    "error_area" to "CloudSync",
                    "cloud_flow" to "push_load_revision",
                    "dirty" to isPushDirty.toString()
                )
            )
            return Result.failure(error)
        }
        val remoteSnapshot = remoteSnapshotResult.getOrNull()
        val existingRemotePayload = remoteSnapshot?.payload?.takeIf { it.isNotBlank() }
        if (
            allowRemoteRestoreBeforePush &&
            existingRemotePayload != null &&
            shouldRestoreRemoteBeforePush(payload, existingRemotePayload)
        ) {
            val localProfileCount = cloudPayloadProfileCount(payload)
            val remoteProfileCount = cloudPayloadProfileCount(existingRemotePayload)
            Log.w(
                TAG,
                "Push blocked because remote snapshot is richer; local_profiles=$localProfileCount remote_profiles=$remoteProfileCount"
            )
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_blocked_remote_richer local_profiles=$localProfileCount remote_profiles=$remoteProfileCount",
                severity = "warning"
            )
            return runCatching {
                invalidationBus.suppressDuringRemoteApply {
                    clearStaleLocalDirtyBeforeRemoteRestore()
                    applyCloudPayload(existingRemotePayload)
                }
                markCloudPayloadApplied(existingRemotePayload, existingRemotePayload.hashCode())
                clearLocalDirtyAfterSuccessfulPush()
            }.fold(
                onSuccess = {
                    Log.i(TAG, "Restored richer remote snapshot before push")
                    Result.success(Unit)
                },
                onFailure = { error ->
                    markPushFailedDirty()
                    pushFailureCount++
                    Log.w(TAG, "Failed to restore richer remote snapshot before push: ${error.message}", error)
                    Result.failure(error)
                }
            )
        }

        val effectivePayload = if (existingRemotePayload != null) {
            mergePayloadForPush(payload, existingRemotePayload)
        } else {
            payload
        }

        var uploadedPayload = effectivePayload
        var payloadHash = cloudPayloadHash(effectivePayload)

        if (!force && payloadHash != null && payloadHash == lastPushedPayloadHash && !isPushDirty && pushFailureCount == 0) {
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_skipped_duplicate_hash",
                severity = "info"
            )
            return Result.success(Unit)
        }

        if (shouldSkipIdenticalPush(
                skipIfIdentical, effectivePayload, existingRemotePayload, pushFailureCount,
                payloadHash, lastPushedPayloadHash, remoteSnapshot?.revision, lastPushedRevision,
            )
        ) {
            // The cloud already holds exactly this: nothing is left to upload, so the change marker can go.
            clearStaleLocalDirtyBeforeRemoteRestore()
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_skipped_identical_to_last_upload",
                severity = "info"
            )
            return Result.success(Unit)
        }

        var result = authRepository.saveAccountSyncPayload(uploadedPayload, remoteSnapshot?.revision)
        val conflict = result.exceptionOrNull() as? AccountSyncRevisionConflictException
        val conflictPayload = conflict?.currentPayload?.takeIf { it.isNotBlank() }
        if (conflictPayload != null) {
            uploadedPayload = mergePayloadForPush(uploadedPayload, conflictPayload)
            payloadHash = cloudPayloadHash(uploadedPayload)
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_revision_conflict_retry revision=${conflict.currentRevision}",
                severity = "info"
            )
            result = authRepository.saveAccountSyncPayload(uploadedPayload, conflict.currentRevision)
        }
        if (result.isSuccess) {
            clearLocalDirtyAfterSuccessfulPush()
            lastPushedPayloadHash = payloadHash
            lastPushedRevision = authRepository.currentAccountSyncRevision()
            pushFailureCount = 0
            Log.i(TAG, "Push succeeded size=${payloadSizeBucket(uploadedPayload)}")
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "push_success size=${payloadSizeBucket(uploadedPayload)} user=${userId.take(8)}",
                severity = "info"
            )
            onPushCompleted?.invoke()
        } else {
            // Mark dirty so the next ON_RESUME or periodic sync retries the push.
            // Without this, a single network hiccup would permanently diverge the
            // cloud state until the user explicitly changes another setting.
            markPushFailedDirty()
            pushFailureCount++
            Log.w(
                TAG,
                "Push failed size=${payloadSizeBucket(uploadedPayload)} failures=$pushFailureCount error=${result.exceptionOrNull()?.message}"
            )
            AppLogger.recordException(
                throwable = result.exceptionOrNull() ?: IllegalStateException("Cloud push failed"),
                context = mapOf(
                    "error_area" to "CloudSync",
                    "cloud_flow" to "push_save_payload",
                    "dirty" to isPushDirty.toString(),
                    "payload_size" to payloadSizeBucket(uploadedPayload),
                    "failure_count" to pushFailureCount.toString()
                )
            )
        }
        return result
    }

    private fun mergePayloadForPush(localPayload: String, remotePayload: String): String {
        val profilesMergedPayload = mergeProfilesForPush(localPayload, remotePayload)
        val groupPreferencesMerged = mergeRemoteIptvGroupPreferences(
            profilesMergedPayload,
            remotePayload,
            iptvRepository.groupPreferencesLocallyDirtyProfiles(),
        )
        val settingsMergedPayload = mergeSettingsByTimestamp(
            baseStr = groupPreferencesMerged,
            otherStr = remotePayload,
        ).json
        val addonsMergedPayload = mergeAddonsByTimestamp(
            localPayload = settingsMergedPayload,
            remotePayload = remotePayload,
        )
        val watchlistMergedPayload = mergeWatchlistByTimestamp(
            localPayload = addonsMergedPayload,
            remotePayload = remotePayload,
        )
        val catalogsMergedPayload = mergeCatalogsByTimestamp(
            localPayload = watchlistMergedPayload,
            remotePayload = remotePayload,
            locallyDirtyProfiles = catalogRepository.catalogOrderLocallyDirtyProfiles(),
        )
        val historyMergedPayload = mergeLocalHistoryByTimestamp(
            localPayload = catalogsMergedPayload,
            remotePayload = remotePayload,
            gson = gson,
        )
        val traktMergedPayload = mergeRemoteTraktTokens(historyMergedPayload, remotePayload)
        // Last step: the merges above mix the remote state back in, including deleted profiles.
        return pruneDeletedProfileState(mergeRemoteTrackingPreferences(traktMergedPayload, remotePayload))
    }

    private fun mergeWatchlistByTimestamp(localPayload: String, remotePayload: String): String {
        return mergeWatchlistPayloads(localPayload, remotePayload)
    }

    private fun mergeRemoteTraktTokens(localPayload: String, remotePayload: String): String {
        return runCatching {
            val localRoot = JSONObject(localPayload)
            val remoteTokens = JSONObject(remotePayload).optJSONObject("traktTokens")
                ?: return localPayload
            val localTokens = localRoot.optJSONObject("traktTokens")
                ?: JSONObject().also { localRoot.put("traktTokens", it) }
            remoteTokens.keys().forEach { profileId ->
                val remoteToken = remoteTokens.optJSONObject(profileId) ?: return@forEach
                val localToken = localTokens.optJSONObject(profileId)
                val remoteUpdatedAt = remoteToken.optLong("updatedAt", 0L)
                val localUpdatedAt = localToken?.optLong("updatedAt", 0L) ?: 0L
                if (localToken == null || remoteUpdatedAt >= localUpdatedAt) {
                    localTokens.put(profileId, JSONObject(remoteToken.toString()))
                }
            }
            localRoot.toString()
        }.getOrDefault(localPayload)
    }

    private fun mergeRemoteTrackingPreferences(localPayload: String, remotePayload: String): String {
        return runCatching {
            val localRoot = JSONObject(localPayload)
            val remoteSelections = JSONObject(remotePayload).optJSONObject("mdbListSyncByProfile")
                ?: return localPayload
            val localSelections = localRoot.optJSONObject("mdbListSyncByProfile")
                ?: JSONObject().also { localRoot.put("mdbListSyncByProfile", it) }
            remoteSelections.keys().forEach { profileId ->
                val remote = remoteSelections.optJSONObject(profileId) ?: return@forEach
                val local = localSelections.optJSONObject(profileId)
                if (local == null) {
                    localSelections.put(profileId, JSONObject(remote.toString()))
                    return@forEach
                }
                if (remote.optLong("updatedAt", 0L) >= local.optLong("updatedAt", 0L)) {
                    listOf(
                        "provider", "watchlistReadMode", "continueWatchingReadMode",
                        "watchedReadMode", "writeToTrakt", "writeToSimkl", "updatedAt"
                    ).forEach { copyOptionalJsonField(local, remote, it) }
                }
                mergeTrackingCredential(local, remote, "simklAccessToken", "simklCredentialUpdatedAt")
                mergeTrackingCredential(local, remote, "mdbListApiKey", "mdbListCredentialUpdatedAt")
            }
            localRoot.toString()
        }.getOrDefault(localPayload)
    }

    private fun mergeTrackingCredential(
        local: JSONObject,
        remote: JSONObject,
        credentialField: String,
        timestampField: String
    ) {
        val remoteUpdatedAt = remote.optLong(timestampField, 0L)
        val localUpdatedAt = local.optLong(timestampField, 0L)
        val remoteWins = remoteUpdatedAt > localUpdatedAt ||
            (remoteUpdatedAt > 0L && remoteUpdatedAt == localUpdatedAt)
        val legacyRemoteCanRestore = remoteUpdatedAt == 0L && localUpdatedAt == 0L &&
            remote.has(credentialField) && !local.has(credentialField)
        if (remoteWins || legacyRemoteCanRestore) {
            copyOptionalJsonField(local, remote, credentialField)
            copyOptionalJsonField(local, remote, timestampField)
        }
    }

    private fun copyOptionalJsonField(target: JSONObject, source: JSONObject, field: String) {
        if (source.has(field)) target.put(field, source.opt(field)) else target.remove(field)
    }

    private fun cloudPayloadHash(payload: String): Int? = runCatching {
        JSONObject(payload).apply {
            remove("updatedAt")
            remove("revision")
        }.toString().hashCode()
    }.getOrNull()

    // ══════════════════════════════════════════════════════════
    //  PULL CLOUD STATE TO LOCAL
    // ══════════════════════════════════════════════════════════

    /**
     * Restores the full cloud state to local repositories.
     * Returns [RestoreResult] indicating what happened.
     */
    suspend fun pullFromCloud(
        pushPendingLocalFirst: Boolean = true,
        forceApplyRemote: Boolean = false,
    ): RestoreResult = withContext(Dispatchers.IO + BackgroundThreadPriority) {
        pullFromCloudOffMain(pushPendingLocalFirst, forceApplyRemote)
    }

    // The snapshot is often over 1 MB: downloading, parsing and applying it must not run on the
    // caller's thread (several callers are on Main) nor at normal priority next to the player.
    private suspend fun pullFromCloudOffMain(
        pushPendingLocalFirst: Boolean,
        forceApplyRemote: Boolean,
    ): RestoreResult {
        if (forceApplyRemote) {
            automaticPushBlockedUntil = System.currentTimeMillis() + FORCED_RESTORE_PUSH_GUARD_MS
        }
        return cloudSyncMutex.withLock {
        val hasPendingLocalChanges = hasPendingLocalChanges()
        if (
            !forceApplyRemote &&
            !hasPendingLocalChanges &&
            System.currentTimeMillis() - lastSuccessfulCloudPullAtMs < cloudPullBurstWindowMs
        ) {
            return@withLock RestoreResult.UNCHANGED
        }
        if (pushPendingLocalFirst && hasPendingLocalChanges) {
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_pushes_pending_local_first",
                severity = "info"
            )
            val pushResult = pushToCloudLocked()
            if (pushResult.isFailure) {
                AppLogger.recordException(
                    throwable = pushResult.exceptionOrNull() ?: IllegalStateException("Pending local cloud push failed"),
                    context = mapOf(
                        "error_area" to "CloudSync",
                        "cloud_flow" to "pull_pre_push_pending_local"
                    )
                )
                return@withLock RestoreResult.FAILED
            }
        } else if (!pushPendingLocalFirst && hasPendingLocalChanges) {
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_remote_first_skips_pending_local_push",
                severity = "info"
            )
        }

        // Cheap check first: when the cloud still holds the revision this device has already
        // applied, the full snapshot (often over 1 MB) is not downloaded again. Any failure of the
        // check (offline, older backend) falls through to the normal full pull.
        if (!forceApplyRemote && !hasPendingLocalChanges) {
            val remoteRevision = authRepository.fetchRemoteAccountSyncRevision()
            if (cloudPullRevisionGate.canSkip(authRepository.getCurrentUserId(), remoteRevision)) {
                lastSuccessfulCloudPullAtMs = System.currentTimeMillis()
                AppLogger.breadcrumb(
                    tag = "CloudSync",
                    message = "pull_skipped_unchanged_revision",
                    severity = "info"
                )
                return@withLock RestoreResult.UNCHANGED
            }
        }

        val payloadResult = authRepository.loadAccountSyncPayload()
        if (payloadResult.isFailure) {
            AppLogger.recordException(
                throwable = payloadResult.exceptionOrNull() ?: IllegalStateException("Cloud pull failed"),
                context = mapOf(
                    "error_area" to "CloudSync",
                    "cloud_flow" to "pull_load_payload"
                )
            )
            return@withLock RestoreResult.FAILED
        }
        lastSuccessfulCloudPullAtMs = System.currentTimeMillis()
        val downloadedRevision = authRepository.currentAccountSyncRevision()

        val payload = payloadResult.getOrNull().orEmpty()
        if (payload.isBlank()) {
            Log.i(TAG, "Pull found no cloud backup")
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_no_backup",
                severity = "info"
            )
            return@withLock RestoreResult.NO_BACKUP
        }

        val remoteRestoreRank = accountSyncPayloadRestoreRank(payload)
        val localRestoreRank = runCatching {
            accountSyncPayloadRestoreRank(buildCloudSnapshotJson())
        }.getOrDefault(0)
        if (localRestoreRank > remoteRestoreRank && remoteRestoreRank <= 10) {
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_remote_placeholder_seed_local local_rank=$localRestoreRank remote_rank=$remoteRestoreRank",
                severity = "warning"
            )
            val pushResult = pushToCloudLocked()
            return@withLock if (pushResult.isSuccess) RestoreResult.RESTORED else RestoreResult.FAILED
        }

        val cloudProfileCount = cloudPayloadProfileCount(payload)
        if (!pushPendingLocalFirst && cloudProfileCount != null && cloudProfileCount <= 0) {
            val localProfiles = profileRepository.getProfiles()
            if (hasMeaningfulLocalProfiles(localProfiles)) {
                AppLogger.breadcrumb(
                    tag = "CloudSync",
                    message = "pull_remote_profiles_empty_seed_local local_profiles=${localProfiles.size}",
                    severity = "warning"
                )
                val pushResult = pushToCloudLocked()
                return@withLock if (pushResult.isSuccess) RestoreResult.RESTORED else RestoreResult.FAILED
            }

            Log.i(TAG, "Pull found cloud backup without usable profiles")
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_remote_profiles_empty_no_restore local_profiles=${localProfiles.size}",
                severity = "warning"
            )
            return@withLock RestoreResult.NO_BACKUP
        }

        if (!pushPendingLocalFirst && cloudProfileCount == null) {
            val localProfiles = profileRepository.getProfiles()
            if (hasMeaningfulLocalProfiles(localProfiles)) {
                AppLogger.breadcrumb(
                    tag = "CloudSync",
                    message = "pull_remote_profiles_missing_seed_local local_profiles=${localProfiles.size}",
                    severity = "warning"
                )
                val pushResult = pushToCloudLocked()
                return@withLock if (pushResult.isSuccess) RestoreResult.RESTORED else RestoreResult.FAILED
            }

            Log.i(TAG, "Pull found legacy cloud backup without profile list")
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_remote_profiles_missing_no_restore local_profiles=${localProfiles.size}",
                severity = "warning"
            )
            return@withLock RestoreResult.NO_BACKUP
        }

        val prefs = context.settingsDataStore.data.first()
        val lastAppliedHash = prefs[androidx.datastore.preferences.core.intPreferencesKey("cloud_sync_last_applied_hash")]
        val payloadHash = cloudPayloadHash(payload)

        // A new SSE revision does not necessarily mean the payload changed for
        // this device. Never reapply an identical snapshot: applying it walks
        // every repository, emits observers, and can trigger another Home load.
        if (payloadHash != null && lastAppliedHash == payloadHash) {
            Log.i(TAG, "Pull skipped identical payload")
            AppLogger.breadcrumb(
                tag = "CloudSync",
                message = "pull_skipped_identical_payload",
                severity = "info"
            )
            cloudPullRevisionGate.markVerified(authRepository.getCurrentUserId(), downloadedRevision)
            return@withLock RestoreResult.UNCHANGED
        }

        runCatching {
            invalidationBus.suppressDuringRemoteApply {
                if (!pushPendingLocalFirst) {
                    clearStaleLocalDirtyBeforeRemoteRestore()
                }
                applyCloudPayload(payload, forceApplyRemote = forceApplyRemote)
            }
            markCloudPayloadApplied(payload, payloadHash ?: payload.hashCode())
        }.fold(
            onSuccess = {
                cloudPullRevisionGate.markVerified(authRepository.getCurrentUserId(), downloadedRevision)
                Log.i(TAG, "Pull restored size=${payloadSizeBucket(payload)}")
                AppLogger.breadcrumb(
                    tag = "CloudSync",
                    message = "pull_restored size=${payloadSizeBucket(payload)}",
                    severity = "info"
                )
                RestoreResult.RESTORED
            },
            onFailure = { e ->
                Log.w(TAG, "Pull failed size=${payloadSizeBucket(payload)} error=${e.message}")
                System.err.println("[CLOUD-SYNC] pullFromCloud failed: ${e.message}")
                AppLogger.recordException(
                    throwable = e,
                    context = mapOf(
                        "error_area" to "CloudSync",
                        "cloud_flow" to "pull_apply_payload",
                        "payload_size" to payloadSizeBucket(payload)
                    )
                )
                RestoreResult.FAILED
            }
        )
        }
    }

    /**
     * Applies a cloud JSON payload to all local repositories.
     */
    private suspend fun applyCloudPayload(
        payload: String,
        forceApplyRemote: Boolean = false,
    ) {
        // Field-level merge BEFORE applying: overlay any local scalar setting that is NEWER than the
        // remote's onto the incoming payload, so a pull can't overwrite a not-yet-pushed local
        // change. `defaultSubtitle` is excluded (kept by its own subtitleSettingsUpdatedAt logic
        // below). Skipped when the remote predates this feature (no `fieldUpdatedAt`) so rollout
        // behaves exactly like today until every device is on the new code. The rest of this
        // function then writes the merged values exactly as before.
        val incomingHasFieldTs = runCatching {
            JSONObject(payload).optJSONObject("fieldUpdatedAt") != null
        }.getOrDefault(false)
        val localSnapshotForMerge = if (incomingHasFieldTs) {
            runCatching { buildCloudSnapshotJson() }.getOrNull()
        } else {
            null
        }
        val settingsMerge = localSnapshotForMerge?.let {
            mergeSettingsByTimestamp(baseStr = payload, otherStr = it)
        }
        val preservedLocalSettings = settingsMerge?.otherWonKeys?.isNotEmpty() == true
        val root = JSONObject(settingsMerge?.json ?: payload)

        // The apply steps live in separate functions: one huge method exceeds ART's compiler
        // instruction limit and would stay interpreted forever.
        applyCloudProfiles(root)
        val activeProfileId = profileRepository.getActiveProfileId()
            ?: profileRepository.getProfiles().firstOrNull()?.id ?: "default"
        val preservedNewerLocalSubtitle = applyCloudProfileSettings(root, activeProfileId)
        applyCloudGlobalSettings(root, activeProfileId)
        if (preservedNewerLocalSubtitle) {
            markLocalStateDirty()
        } else {
            authRepository.saveDefaultSubtitleToProfile(root.optString("defaultSubtitle", "Off"))
        }
        authRepository.saveAutoPlayNextToProfile(root.optBoolean("autoPlayNext", true))
        applyCloudIntegrations(root, forceApplyRemote)
        applyCloudCatalogs(root, activeProfileId, forceApplyRemote)
        applyCloudIptv(root, activeProfileId)
        applyCloudWatchState(root)
        traktRepository.clearAllProfileCaches()
        // Continue Watching is backed by the separate /watch-history API. An
        // account snapshot restore does not change that data, so keep its cache
        // warm and avoid refetching it after every CloudSync pull.

        // Reset the per-field baseline/timestamps to the merged result so the next snapshot build
        // does not see remote-applied values as fresh local changes (ping-pong guard). If we
        // preserved a newer-local setting, mark dirty so it gets pushed up — safe now that push
        // merges by timestamp and can't revert a peer.
        if (incomingHasFieldTs) {
            persistFieldStateFromApplied(root)
            if (preservedLocalSettings) markLocalStateDirty()
        }

        System.err.println("[CLOUD-SYNC] Full cloud restore applied successfully")
    }

    private suspend fun applyCloudProfiles(root: JSONObject) {
        // ── Profiles ──
        val avatarImagesById = root.optJSONObject("profileAvatarImagesById")
        root.optJSONArray("profiles")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
            val type = TypeToken.getParameterized(List::class.java, Profile::class.java).type
            val profiles: List<Profile> = gson.fromJson(json, type) ?: emptyList()
            val activeProfileId = root.optString("activeProfileId").ifBlank { null }
            if (profiles.isNotEmpty()) {
                val localProfilesById = profileRepository.getProfiles().associateBy { it.id }
                val fallbackAvatarVersion = root.optLong("updatedAt", System.currentTimeMillis())
                    .takeIf { it > 0L }
                    ?: System.currentTimeMillis()
                val restoredProfiles = profiles.map { profile ->
                    val inlineAvatar = avatarImagesById
                        ?.optString(profile.id)
                        ?.takeIf { it.isNotBlank() }
                    val localProfile = localProfilesById[profile.id]
                    val reconciledAvatar = profile.withLatestAvatarFrom(localProfile)
                    val profileWithAvatarState = when {
                        reconciledAvatar.avatarUpdatedAt > 0L || reconciledAvatar.avatarImageVersion > 0L -> reconciledAvatar
                        !inlineAvatar.isNullOrBlank() -> {
                            profile.copy(
                                avatarId = 0,
                                avatarImageVersion = fallbackAvatarVersion,
                                avatarImageStoragePath = null
                            )
                        }
                        else -> reconciledAvatar
                    }
                    val matchingInlineAvatar = inlineAvatar.takeIf {
                        profileWithAvatarState.avatarImageVersion == profile.avatarImageVersion ||
                            (profile.avatarImageVersion <= 0L && profile.avatarUpdatedAt <= 0L &&
                                localProfile?.avatarImageVersion?.let { it <= 0L } != false &&
                                localProfile?.avatarUpdatedAt?.let { it <= 0L } != false)
                    }
                    profileAvatarImageManager.restoreAvatarIfNeeded(profileWithAvatarState, matchingInlineAvatar)
                    profileWithAvatarState
                }
                // Preserve local active profile if it exists in cloud set
                val localActiveId = profileRepository.getActiveProfileId()
                val effectiveActiveId = if (localActiveId != null &&
                    restoredProfiles.any { it.id == localActiveId }
                ) localActiveId else activeProfileId
                profileRepository.replaceProfilesFromCloud(restoredProfiles, effectiveActiveId)
                val effectiveProfile = restoredProfiles.firstOrNull { it.id == effectiveActiveId }
                if (effectiveProfile != null) {
                    profileManager.setCurrentProfileId(effectiveProfile.id)
                    profileManager.setCurrentProfileName(effectiveProfile.name)
                }
            }
        }

    }

    private suspend fun applyCloudProfileSettings(root: JSONObject, activeProfileId: String): Boolean {
        val fallbackDefaultSubtitle = root.optString("defaultSubtitle", "Off")
        val fallbackDefaultAudioLanguage = root.optString("defaultAudioLanguage", "Auto (Original)")
        val fallbackCardLayoutMode = normalizeCardLayoutMode(root.optString("cardLayoutMode", CARD_LAYOUT_MODE_LANDSCAPE))
        val fallbackLiveTvLayoutMode = normalizeLiveTvLayoutMode(root.optString("liveTvLayoutMode", "").takeIf { it.isNotBlank() })
        val fallbackLiveTvNetflixTitleSize = normalizeLiveTvInfoTextSize(root.optString("liveTvNetflixTitleSize", "Normal"))
        val fallbackLiveTvNetflixDescriptionSize = normalizeLiveTvInfoTextSize(root.optString("liveTvNetflixDescriptionSize", "Normal"))
        val fallbackLiveTvClassicTitleSize = normalizeLiveTvInfoTextSize(root.optString("liveTvClassicTitleSize", "Normal"))
        val fallbackLiveTvClassicDescriptionSize = normalizeLiveTvInfoTextSize(root.optString("liveTvClassicDescriptionSize", "Normal"))
        val fallbackLiveTvShowChannelNumbers = root.optBoolean("liveTvShowChannelNumbers", false)
        val fallbackFrameRateMatchingMode = normalizeFrameRateMode(root.optString("frameRateMatchingMode", "Off"))
        val fallbackAutoPlayNext = root.optBoolean("autoPlayNext", true)
        val fallbackAutoPlaySingleSource = root.optBoolean("autoPlaySingleSource", true)
        val fallbackAutoPlayMinQuality = normalizeAutoPlayMinQuality(root.optString("autoPlayMinQuality", "Any"))
        val fallbackIncludeSpecials = root.optBoolean("includeSpecials", false)
        val fallbackSubtitleSettingsUpdatedAt = root.optLong("subtitleSettingsUpdatedAt", 0L)
        var preservedNewerLocalSubtitle = false
        val homeServerConnectionsToImport = linkedMapOf<String, String?>()
        val torrServerUrlsToImport = linkedMapOf<String, String?>()

        // ── Per-profile settings ──
        root.optJSONObject("profileSettingsById")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
            val type = TypeToken.getParameterized(Map::class.java, String::class.java, CloudProfileSettings::class.java).type
            val settingsByProfile: Map<String, CloudProfileSettings> = gson.fromJson(json, type) ?: emptyMap()
            if (settingsByProfile.isNotEmpty()) {
                context.settingsDataStore.edit { prefs ->
                    settingsByProfile.forEach { (profileId, state) ->
                        val defaultSubtitleKey = defaultSubtitleKeyFor(profileId)
                        val subtitleUpdatedAtKey = subtitleSettingsUpdatedAtKeyFor(profileId)
                        val localSubtitle = prefs[defaultSubtitleKey]?.trim().orEmpty()
                        val localSubtitleUpdatedAt = prefs[subtitleUpdatedAtKey]?.toLongOrNull() ?: 0L
                        val cloudSubtitle = state.defaultSubtitle.trim().ifBlank { "Off" }
                        val keepLocalSubtitle = localSubtitle.isNotBlank() &&
                            !localSubtitle.equals(cloudSubtitle, ignoreCase = true) &&
                            (
                                localSubtitleUpdatedAt > state.subtitleSettingsUpdatedAt ||
                                    (
                                        state.subtitleSettingsUpdatedAt <= 0L &&
                                            cloudSubtitle.equals("Off", ignoreCase = true) &&
                                            !localSubtitle.equals("Off", ignoreCase = true)
                                        )
                                )

                        if (keepLocalSubtitle) {
                            preservedNewerLocalSubtitle = true
                        } else {
                            prefs[defaultSubtitleKey] = cloudSubtitle
                            if (state.subtitleSettingsUpdatedAt > 0L) {
                                prefs[subtitleUpdatedAtKey] = state.subtitleSettingsUpdatedAt.toString()
                            }
                        }
                        prefs[defaultAudioLanguageKeyFor(profileId)] = state.defaultAudioLanguage
                        prefs[contentLanguageKeyFor(profileId)] = state.contentLanguage
                        state.streamingRegion?.let {
                            prefs[streamingRegionKeyFor(profileId)] = normalizeStreamingRegionSetting(it)
                        }
                        if (profileId == activeProfileId) {
                            prefs[LAST_APP_LANGUAGE_KEY] = state.contentLanguage
                            context.getSharedPreferences("app_locale", Context.MODE_PRIVATE)
                                .edit().putString("locale_tag", state.contentLanguage).apply()
                        }

                        prefs[trailerAutoPlayKeyFor(profileId)] = state.trailerAutoPlay
                        prefs[trailerSoundEnabledKeyFor(profileId)] = state.trailerSoundEnabled
                        prefs[trailerDelayKeyFor(profileId)] = state.trailerDelaySeconds.toString()
                        prefs[trailerInCardsKeyFor(profileId)] = state.trailerInCards
                        state.trailerCinemaMode?.let { prefs[trailerCinemaModeKeyFor(profileId)] = it }
                        prefs[clockFormatKeyFor(profileId)] = state.clockFormat
                        state.accentColor?.takeIf { it.isNotBlank() }?.let {
                            prefs[accentColorKeyFor(profileId)] = it
                        }
                        prefs[showBudgetKeyFor(profileId)] = state.showBudget
                        state.showCertification?.let { prefs[showCertificationKeyFor(profileId)] = it }
                        state.autoScrollHomeOverview?.let { prefs[autoScrollHomeOverviewKeyFor(profileId)] = it }
                        state.showEpisodeRatings?.let { prefs[showEpisodeRatingsKeyFor(profileId)] = it }
                        state.showLoadingStats?.let { prefs[showLoadingStatsKeyFor(profileId)] = it }
                        state.smoothScrolling?.let { prefs[smoothScrollingKeyFor(profileId)] = it }
                        state.homeBillboard?.let { prefs[homeBillboardKeyFor(profileId)] = it }
                        state.homeBillboardSource?.takeIf { it.isNotBlank() }?.let {
                            prefs[homeBillboardSourceKeyFor(profileId)] = it
                        }
                        prefs[spoilerBlurKeyFor(profileId)] = state.spoilerBlurEnabled
                        prefs[volumeBoostDbKeyFor(profileId)] = state.volumeBoostDb.coerceIn(0, 15).toString()
                        prefs[dnsProviderKeyFor(profileId)] = state.dnsProvider.ifBlank { "system" }
                        if (state.subtitleUsageJson.isBlank()) {
                            prefs.remove(subtitleUsageKeyFor(profileId))
                        } else {
                            prefs[subtitleUsageKeyFor(profileId)] = state.subtitleUsageJson
                        }
                        prefs[subtitleSizeKeyFor(profileId)] = state.subtitleSize
                        prefs[subtitleColorKeyFor(profileId)] = state.subtitleColor
                        prefs[subtitleOffsetKeyFor(profileId)] = state.subtitleOffset
                        prefs[subtitleStyleKeyFor(profileId)] = state.subtitleStyle
                        state.subtitleFont?.let { prefs[subtitleFontKeyFor(profileId)] = it }
                        prefs[subtitleStylizedKeyFor(profileId)] = state.subtitleStylized
                        prefs[secondarySubtitleKeyFor(profileId)] = state.secondarySubtitle.ifBlank { "Off" }
                        prefs[filterSubtitlesByLanguageKeyFor(profileId)] = state.filterSubtitlesByLanguage
                        state.homeServerConnectionJson?.let { homeServerConnectionJson ->
                            homeServerConnectionsToImport[profileId] = homeServerConnectionJson
                        }
                        state.torrServerBaseUrl?.let { torrServerBaseUrl ->
                            torrServerUrlsToImport[profileId] = torrServerBaseUrl
                        }
                        val normalizedProfileLayout = normalizeCardLayoutMode(state.cardLayoutMode)
                        prefs[cardLayoutModeKeyFor(profileId)] = normalizedProfileLayout
                        prefs[liveTvLayoutModeKeyFor(profileId)] = normalizeLiveTvLayoutMode(state.liveTvLayoutMode)
                        prefs[liveTvNetflixTitleSizeKeyFor(profileId)] = normalizeLiveTvInfoTextSize(state.liveTvNetflixTitleSize)
                        prefs[liveTvNetflixDescriptionSizeKeyFor(profileId)] = normalizeLiveTvInfoTextSize(state.liveTvNetflixDescriptionSize)
                        prefs[liveTvClassicTitleSizeKeyFor(profileId)] = normalizeLiveTvInfoTextSize(state.liveTvClassicTitleSize)
                        prefs[liveTvClassicDescriptionSizeKeyFor(profileId)] = normalizeLiveTvInfoTextSize(state.liveTvClassicDescriptionSize)
                        prefs[liveTvShowChannelNumbersKeyFor(profileId)] = state.liveTvShowChannelNumbers
                        state.catalogueRowLayoutModes.forEach { (rowKey, mode) ->
                            prefs[profileCatalogueRowLayoutModeKey(profileId, rowKey)] = normalizeCardLayoutMode(mode)
                        }
                        prefs[frameRateMatchingModeKeyFor(profileId)] = normalizeFrameRateMode(state.frameRateMatchingMode)
                        prefs[autoPlayNextKeyFor(profileId)] = state.autoPlayNext
                        prefs[autoPlaySingleSourceKeyFor(profileId)] = state.autoPlaySingleSource
                        prefs[autoPlayMinQualityKeyFor(profileId)] = normalizeAutoPlayMinQuality(state.autoPlayMinQuality)
                        prefs[includeSpecialsKeyFor(profileId)] = state.includeSpecials
                        state.oledBlackBackground?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.OLED_BLACK_BACKGROUND)] = it }
                        state.accentGradientBackground?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.ACCENT_GRADIENT_BACKGROUND)] = it }
                        state.subtitlePreloadEnabled?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.SUBTITLE_PRELOAD_ENABLED)] = it }
                        state.subtitleRemoveHearingImpaired?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.SUBTITLE_REMOVE_HEARING_IMPAIRED)] = it }
                        state.subtitleAiEnabled?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.SUBTITLE_AI_ENABLED)] = it }
                        state.subtitleAiAutoSelect?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.SUBTITLE_AI_AUTO_SELECT)] = it }
                        state.subtitleAiFindBestMatch?.let { prefs[profileBooleanSettingKey(profileId, ProfileSettingName.SUBTITLE_AI_FIND_BEST_MATCH)] = it }
                        state.subtitleAiModel?.takeIf { it.isNotBlank() }?.let { prefs[profileStringSettingKey(profileId, ProfileSettingName.SUBTITLE_AI_MODEL)] = it }
                    }
                }
            }
        } ?: run {
            // Legacy fallback: single-profile settings
            context.settingsDataStore.edit { prefs ->
                val defaultSubtitleKey = defaultSubtitleKeyFor(activeProfileId)
                val subtitleUpdatedAtKey = subtitleSettingsUpdatedAtKeyFor(activeProfileId)
                val localSubtitle = prefs[defaultSubtitleKey]?.trim().orEmpty()
                val localSubtitleUpdatedAt = prefs[subtitleUpdatedAtKey]?.toLongOrNull() ?: 0L
                val cloudSubtitle = fallbackDefaultSubtitle.trim().ifBlank { "Off" }
                val keepLocalSubtitle = localSubtitle.isNotBlank() &&
                    !localSubtitle.equals(cloudSubtitle, ignoreCase = true) &&
                    (
                        localSubtitleUpdatedAt > fallbackSubtitleSettingsUpdatedAt ||
                            (
                                fallbackSubtitleSettingsUpdatedAt <= 0L &&
                                    cloudSubtitle.equals("Off", ignoreCase = true) &&
                                    !localSubtitle.equals("Off", ignoreCase = true)
                                )
                            )
                if (keepLocalSubtitle) {
                    preservedNewerLocalSubtitle = true
                } else {
                    prefs[defaultSubtitleKey] = cloudSubtitle
                    if (fallbackSubtitleSettingsUpdatedAt > 0L) {
                        prefs[subtitleUpdatedAtKey] = fallbackSubtitleSettingsUpdatedAt.toString()
                    }
                }
                prefs[defaultAudioLanguageKeyFor(activeProfileId)] = fallbackDefaultAudioLanguage
                prefs[cardLayoutModeKeyFor(activeProfileId)] = fallbackCardLayoutMode
                prefs[liveTvLayoutModeKeyFor(activeProfileId)] = fallbackLiveTvLayoutMode
                prefs[liveTvNetflixTitleSizeKeyFor(activeProfileId)] = fallbackLiveTvNetflixTitleSize
                prefs[liveTvNetflixDescriptionSizeKeyFor(activeProfileId)] = fallbackLiveTvNetflixDescriptionSize
                prefs[liveTvClassicTitleSizeKeyFor(activeProfileId)] = fallbackLiveTvClassicTitleSize
                prefs[liveTvClassicDescriptionSizeKeyFor(activeProfileId)] = fallbackLiveTvClassicDescriptionSize
                prefs[liveTvShowChannelNumbersKeyFor(activeProfileId)] = fallbackLiveTvShowChannelNumbers
                prefs[frameRateMatchingModeKeyFor(activeProfileId)] = fallbackFrameRateMatchingMode
                prefs[autoPlayNextKeyFor(activeProfileId)] = fallbackAutoPlayNext
                prefs[autoPlaySingleSourceKeyFor(activeProfileId)] = fallbackAutoPlaySingleSource
                prefs[autoPlayMinQualityKeyFor(activeProfileId)] = fallbackAutoPlayMinQuality
                prefs[includeSpecialsKeyFor(activeProfileId)] = fallbackIncludeSpecials
                prefs[dnsProviderKeyFor(activeProfileId)] = root.optString("dnsProvider", "system").ifBlank { "system" }
                root.optString("subtitleUsageJson", "").let { usage ->
                    if (usage.isBlank()) prefs.remove(subtitleUsageKeyFor(activeProfileId)) else prefs[subtitleUsageKeyFor(activeProfileId)] = usage
                }
            }
        }
        homeServerConnectionsToImport.forEach { (profileId, json) ->
            homeServerRepository.importCloudConnectionsJsonForProfile(profileId, json)
        }
        torrServerUrlsToImport.forEach { (profileId, url) ->
            streamRepository.importTorrServerBaseUrlForProfile(profileId, url)
        }
        return preservedNewerLocalSubtitle
    }

    private suspend fun applyCloudGlobalSettings(root: JSONObject, activeProfileId: String) {
        var restoredDnsProvider: String? = null
        var restoredCustomUserAgent: String? = null
        fun activeProfileHasCloudField(field: String): Boolean =
            root.optJSONObject("profileSettingsById")?.optJSONObject(activeProfileId)?.has(field) == true
        if (
            root.has("dnsProvider") ||
            root.has("customUserAgent") ||
            root.has("oledBlackBackground") ||
            root.has("accentGradientBackground") ||
            root.has("accentColor") ||
            root.has("focusBorderColor")
        ) {
            context.settingsDataStore.edit { prefs ->
                if (root.has("dnsProvider")) {
                    val dnsProvider = root.optString("dnsProvider", "system").ifBlank { "system" }
                    prefs[globalDnsProviderKey] = dnsProvider
                    prefs[dnsProviderKeyFor(activeProfileId)] = dnsProvider
                    restoredDnsProvider = dnsProvider
                }
                if (root.has("customUserAgent")) {
                    val userAgent = root.optString("customUserAgent", "").trim()
                    if (userAgent.isBlank()) {
                        prefs.remove(customUserAgentKey)
                    } else {
                        prefs[customUserAgentKey] = userAgent
                    }
                    restoredCustomUserAgent = userAgent
                }
                // Snapshots from apps older than 2.6.023 only carry these as top-level, device-wide
                // values; they become the fallback for profiles that have no value of their own.
                if (root.has("oledBlackBackground") && !activeProfileHasCloudField("oledBlackBackground")) {
                    prefs[OLED_BLACK_BACKGROUND_KEY] = root.optBoolean("oledBlackBackground", false)
                }
                if (root.has("accentGradientBackground") && !activeProfileHasCloudField("accentGradientBackground")) {
                    prefs[ACCENT_GRADIENT_BACKGROUND_KEY] = root.optBoolean("accentGradientBackground", false)
                }
                if ((root.has("accentColor") || root.has("focusBorderColor")) &&
                    root.optJSONObject("profileSettingsById")?.has(activeProfileId) != true
                ) {
                    prefs[ACCENT_COLOR_KEY] = root.optString(
                        "accentColor",
                        root.optString("focusBorderColor", "White")
                    ).ifBlank { "White" }
                }
            }
            restoredDnsProvider?.let { OkHttpProvider.setDnsProvider(OkHttpProvider.parseDnsProvider(it)) }
            restoredCustomUserAgent?.let { OkHttpProvider.setCustomUserAgent(it) }
        }
        if (root.has("skipProfileSelection")) {
            context.settingsDataStore.edit { prefs ->
                prefs[SKIP_PROFILE_SELECTION_KEY] = root.optBoolean("skipProfileSelection", false)
            }
        }

        // Usenet: only fields the snapshot carries; unstamped ones never wipe a configured provider.
        if (com.arflix.tv.data.usenet.USENET_CLOUD_KEYS.any { root.has(it) }) {
            val stamps = root.optJSONObject("fieldUpdatedAt")
            val stamped = com.arflix.tv.data.usenet.USENET_CLOUD_KEYS
                .filter { (stamps?.optLong("g:$it", 0L) ?: 0L) > 0L }
                .toSet()
            runCatching {
                usenetRepository.get().updateSettings(fromCloud = true) { it.withCloudFields(root, stamped) }
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_usenet"))
            }
        }

        // Global AI subtitle settings
        val hasAiSettings = root.has("subtitleAiEnabled") || root.has("subtitleAiApiKey")
        if (hasAiSettings) {
            context.settingsDataStore.edit { prefs ->
                // Per-profile values arrive with profileSettingsById; the top-level copies are only the
                // fallback for snapshots written by apps older than 2.6.023.
                if (!activeProfileHasCloudField("subtitleAiEnabled")) {
                    prefs[subtitleAiEnabledKey] = root.optBoolean("subtitleAiEnabled", false)
                }
                if (!activeProfileHasCloudField("subtitleAiAutoSelect")) {
                    prefs[subtitleAiAutoSelectKey] = root.optBoolean("subtitleAiAutoSelect", false)
                }
                if (!activeProfileHasCloudField("subtitleAiFindBestMatch")) {
                    prefs[subtitleAiFindBestMatchKey] = root.optBoolean("subtitleAiFindBestMatch", false)
                }
                // Only apply when the backup actually carries the field — backups pushed by app
                // versions that predate the setting must not reset it (realtime sync pulls after
                // EVERY push from any device, so one old-version device would keep wiping it).
                if (root.has("subtitlePreloadEnabled") && !activeProfileHasCloudField("subtitlePreloadEnabled")) {
                    prefs[subtitlePreloadEnabledKey] = root.optBoolean("subtitlePreloadEnabled", false)
                }
                // has() guard: backups from app versions predating this field must not reset it.
                if (root.has("dolbyVisionCompatEnabled")) {
                    prefs[dolbyVisionCompatKey] = root.optBoolean("dolbyVisionCompatEnabled", true)
                }
                val apiKey = root.optString("subtitleAiApiKey", "")
                if (apiKey.isNotBlank()) prefs[subtitleAiApiKeyKey] = apiKey
                val model = root.optString("subtitleAiModel", "GROQ_LLAMA_70B")
                if (model.isNotBlank() && !activeProfileHasCloudField("subtitleAiModel")) prefs[subtitleAiModelKey] = model
                if (!activeProfileHasCloudField("subtitleRemoveHearingImpaired")) {
                    prefs[subtitleRemoveHearingImpairedKey] = root.optBoolean("subtitleRemoveHearingImpaired", true)
                }
            }
        }
    }

    private suspend fun applyCloudIntegrations(root: JSONObject, forceApplyRemote: Boolean) {
        // ── Trakt tokens ──
        runCatching {
            root.optJSONObject("traktTokens")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TraktRepository.CloudTraktToken::class.java).type
                val tokens: Map<String, TraktRepository.CloudTraktToken> = gson.fromJson(json, type) ?: emptyMap()
                traktRepository.importTokensForProfiles(tokens)
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_trakt_tokens")) }

        // ── MDBList selection (provider + API key) ──
        runCatching {
            root.optJSONObject("mdbListSyncByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(
                    Map::class.java,
                    String::class.java,
                    com.arflix.tv.data.repository.sync.SyncProviderStore.ProfileSyncSelection::class.java
                ).type
                val map: Map<String, com.arflix.tv.data.repository.sync.SyncProviderStore.ProfileSyncSelection> =
                    gson.fromJson(json, type) ?: emptyMap()
                syncProviderStore.importForProfiles(map)
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_mdblist_sync")) }

        // ── Addons ──
        runCatching {
            val cloudAddonsTs = root.optLong("addonsUpdatedAt", 0L)
            val localAddonsTs = streamRepository.getAddonsUpdatedAt()
            var appliedCloudAddons = false
            root.optJSONObject("addonsByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, Addon::class.java).type).type
                val map: Map<String, List<Addon>> = gson.fromJson(json, type) ?: emptyMap()
                val sharedAddons = root.optJSONArray("addons")
                    ?.toString()
                    ?.let { addonsJson ->
                        val addonType = TypeToken.getParameterized(List::class.java, Addon::class.java).type
                        gson.fromJson<List<Addon>>(addonsJson, addonType)
                    }
                    .orEmpty()
                    .ifEmpty { mergeAddonsForSharedRestore(map.values) }
                val localAddons = streamRepository.installedAddons.first()
                val (resolvedAddons, _) = reconcileAddonsWithCloud(
                    cloudAddons = sharedAddons,
                    localAddons = localAddons,
                    cloudAddonsUpdatedAt = cloudAddonsTs,
                    localAddonsUpdatedAt = localAddonsTs,
                    forceApplyRemote = forceApplyRemote
                )
                // Apply the reconciled list even when it is empty — an intentional "removed all"
                // must propagate (reconcile only returns empty when the cloud set is genuinely newer;
                // opensubtitles is re-enforced downstream so playback isn't left with nothing).
                streamRepository.replaceAccountAddonsFromCloud(resolvedAddons, map)
                appliedCloudAddons = true
            }
            root.optJSONArray("addons")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                if (!root.has("addonsByProfile")) {
                    val type = TypeToken.getParameterized(List::class.java, Addon::class.java).type
                    val addons: List<Addon> = gson.fromJson(json, type) ?: emptyList()
                    val localAddons = streamRepository.installedAddons.first()
                    val (resolvedAddons, _) = reconcileAddonsWithCloud(
                        cloudAddons = addons,
                        localAddons = localAddons,
                        cloudAddonsUpdatedAt = cloudAddonsTs,
                        localAddonsUpdatedAt = localAddonsTs,
                        forceApplyRemote = forceApplyRemote
                    )
                    streamRepository.replaceSharedAddonsFromCloud(resolvedAddons)
                    appliedCloudAddons = true
                }
            }
            // Keep the local set-timestamp in step with the cloud we just adopted, so we don't
            // re-adopt/loop on the next pull.
            if (appliedCloudAddons && cloudAddonsTs > localAddonsTs) {
                streamRepository.setAddonsUpdatedAt(cloudAddonsTs)
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_addons")) }

    }

    private suspend fun applyCloudCatalogs(root: JSONObject, activeProfileId: String, forceApplyRemote: Boolean) {
        // ── Catalogs ──
        runCatching {
            val catalogsUpdatedAt = root.optJSONObject("catalogsUpdatedAtByProfile")
            root.optJSONObject("catalogsByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val catalogsByProfile = JSONObject(json)
                catalogsByProfile.keys().forEach { profileId ->
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(profileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(profileId)
                    if (shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        val catalogs = catalogRepository.parseCatalogsJson(catalogsByProfile.getJSONArray(profileId).toString())
                        catalogRepository.replaceCatalogsForProfile(profileId, catalogs, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(profileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
            root.optJSONArray("catalogs")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                if (!root.has("catalogsByProfile")) {
                    val catalogs = catalogRepository.parseCatalogsJson(json)
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(activeProfileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(activeProfileId)
                    if (catalogs.isNotEmpty() && shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        catalogRepository.replaceCatalogsForProfile(activeProfileId, catalogs, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(activeProfileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_catalogs")) }

        // ── Hidden preinstalled catalogs ──
        runCatching {
            val catalogsUpdatedAt = root.optJSONObject("catalogsUpdatedAtByProfile")
            root.optJSONObject("hiddenPreinstalledByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, String::class.java).type).type
                val map: Map<String, List<String>> = gson.fromJson(json, type) ?: emptyMap()
                map.forEach { (profileId, hidden) ->
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(profileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(profileId)
                    if (shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        catalogRepository.setHiddenPreinstalledCatalogIdsForProfile(profileId, hidden, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(profileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
            root.optJSONArray("hiddenPreinstalledCatalogs")?.toString()?.let { json ->
                if (!root.has("hiddenPreinstalledByProfile")) {
                    val hidden = if (json.isBlank()) {
                        emptyList()
                    } else {
                        val type = TypeToken.getParameterized(List::class.java, String::class.java).type
                        gson.fromJson<List<String>>(json, type) ?: emptyList()
                    }
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(activeProfileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(activeProfileId)
                    if (shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        catalogRepository.setHiddenPreinstalledCatalogIdsForProfile(activeProfileId, hidden, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(activeProfileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_hidden_preinstalled")) }

        // ── Hidden addon catalogs ──
        runCatching {
            val catalogsUpdatedAt = root.optJSONObject("catalogsUpdatedAtByProfile")
            root.optJSONObject("hiddenAddonByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, String::class.java).type).type
                val map: Map<String, List<String>> = gson.fromJson(json, type) ?: emptyMap()
                map.forEach { (profileId, hidden) ->
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(profileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(profileId)
                    if (shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        catalogRepository.setHiddenAddonCatalogIdsForProfile(profileId, hidden, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(profileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_hidden_addons")) }

        // ── Hidden Home Server catalogs ──
        runCatching {
            val catalogsUpdatedAt = root.optJSONObject("catalogsUpdatedAtByProfile")
            root.optJSONObject("hiddenHomeServerByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, String::class.java).type).type
                val map: Map<String, List<String>> = gson.fromJson(json, type) ?: emptyMap()
                map.forEach { (profileId, hidden) ->
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(profileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(profileId)
                    if (shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        catalogRepository.setHiddenHomeServerCatalogIdsForProfile(profileId, hidden, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(profileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_hidden_home_server")) }

        // ── Hidden custom catalogs ──
        runCatching {
            val catalogsUpdatedAt = root.optJSONObject("catalogsUpdatedAtByProfile")
            root.optJSONObject("hiddenCustomByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, String::class.java).type).type
                val map: Map<String, List<String>> = gson.fromJson(json, type) ?: emptyMap()
                map.forEach { (profileId, hidden) ->
                    val cloudUpdatedAt = catalogsUpdatedAt?.optLong(profileId, 0L) ?: 0L
                    val localUpdatedAt = catalogRepository.getCatalogsUpdatedAtForProfile(profileId)
                    if (shouldApplyCloudCatalogState(cloudUpdatedAt, localUpdatedAt, forceApplyRemote)) {
                        catalogRepository.setHiddenCustomCatalogIdsForProfile(profileId, hidden, stampChange = false)
                        catalogRepository.setCatalogsUpdatedAtForProfile(profileId, max(cloudUpdatedAt, localUpdatedAt))
                    }
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_hidden_custom")) }

    }

    private suspend fun applyCloudIptv(root: JSONObject, activeProfileId: String) {
        // ── Manual IPTV VOD links (the title search of the source list) ──
        runCatching {
            root.optJSONObject("iptvManualVodLinksByProfile")?.toString()?.takeIf { it.length > 2 }?.let { json ->
                val type = TypeToken.getParameterized(
                    Map::class.java,
                    String::class.java,
                    TypeToken.getParameterized(
                        Map::class.java,
                        String::class.java,
                        TypeToken.getParameterized(List::class.java, IptvManualVodLink::class.java).type
                    ).type
                ).type
                val map: Map<String, Map<String, List<IptvManualVodLink>>> = gson.fromJson(json, type) ?: emptyMap()
                iptvRepository.importManualVodLinks(map)
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_iptv_vod_links")) }

        // ── IPTV config + favorites ──
        runCatching {
            var importedActiveProfileIptv = false
            var activeProfileIptvChanged = false
            root.optJSONObject("iptvByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, IptvCloudProfileState::class.java).type
                val map: Map<String, IptvCloudProfileState> = gson.fromJson(json, type) ?: emptyMap()
                map.forEach { (profileId, state) ->
                    val changed = iptvRepository.importCloudConfigForProfile(profileId, state)
                    if (profileId == activeProfileId) {
                        importedActiveProfileIptv = true
                        activeProfileIptvChanged = changed
                    }
                }
            }

            // Legacy IPTV flat fields (only used if iptvByProfile is absent)
            val cloudHasIptvKeys = root.has("iptvM3uUrl") || root.has("iptvEpgUrl") ||
                root.has("iptvFavoriteGroups") || root.has("iptvFavoriteChannels")
            val m3u = root.optString("iptvM3uUrl")
            val epg = root.optString("iptvEpgUrl")
            val favorites = root.optJSONArray("iptvFavoriteGroups")?.toString().orEmpty().let { j ->
                if (j.isBlank()) emptyList() else {
                    val type = TypeToken.getParameterized(List::class.java, String::class.java).type
                    gson.fromJson<List<String>>(j, type) ?: emptyList()
                }
            }
            val favoriteChannels = root.optJSONArray("iptvFavoriteChannels")?.toString().orEmpty().let { j ->
                if (j.isBlank()) emptyList() else {
                    val type = TypeToken.getParameterized(List::class.java, String::class.java).type
                    gson.fromJson<List<String>>(j, type) ?: emptyList()
                }
            }
            val localIptv = iptvRepository.observeConfig().first()
            val cloudHasIptvData = m3u.isNotBlank() || epg.isNotBlank() || favorites.isNotEmpty() || favoriteChannels.isNotEmpty()
            val localHasIptvData = localIptv.m3uUrl.isNotBlank() || localIptv.epgUrl.isNotBlank()
            var importedLegacyIptv = false
            if (!root.has("iptvByProfile") && cloudHasIptvKeys && (cloudHasIptvData || !localHasIptvData)) {
                iptvRepository.importCloudConfig(m3u, epg, favorites, favoriteChannels)
                importedLegacyIptv = true
            }

            if (importedActiveProfileIptv || importedLegacyIptv) {
                if (activeProfileIptvChanged || importedLegacyIptv) {
                    runCatching {
                        iptvRepository.invalidateCache()
                    }
                }
                iptvRepository.reconcileIptvOnlyModeWithVodAddons(
                    hasVodAddon = streamRepository.installedAddons.first().any(::isEnabledVodStreamingAddon)
                )
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_iptv")) }

    }

    private suspend fun applyCloudWatchState(root: JSONObject) {
        // ── Watchlist ──
        runCatching {
            root.optJSONObject("watchlistByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, LocalWatchlistItem::class.java).type).type
                val map: Map<String, List<LocalWatchlistItem>> = gson.fromJson(json, type) ?: emptyMap()
                val watchlistUpdatedAt = root.optJSONObject("watchlistUpdatedAtByProfile")
                val watchlistRemoved = root.optJSONObject("watchlistRemovedByProfile")
                map.forEach { (profileId, items) ->
                    // Restore the cloud mirror for every profile, including Trakt profiles.
                    // Trakt remains the source of truth after a successful live sync, but
                    // skipping this cache made fresh installs show an empty watchlist while
                    // auth/network refresh was still settling or failed.
                    val cloudUpdatedAt = watchlistUpdatedAt
                        ?.optLong(profileId, 0L)
                        ?.takeIf { it > 0L }
                    watchlistRepository.importWatchlistForProfile(
                        profileId = profileId,
                        cloudItems = items,
                        cloudUpdatedAtMs = cloudUpdatedAt,
                        cloudRemovals = decodeWatchlistRemovals(watchlistRemoved?.optString(profileId))
                    )
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_watchlist")) }

        // ── Dismissed Continue Watching ──
        runCatching {
            root.optJSONObject("dismissedContinueWatchingByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, String::class.java).type
                val map: Map<String, String> = gson.fromJson(json, type) ?: emptyMap()
                traktRepository.importDismissedContinueWatchingForProfiles(map)
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_dismissed_cw")) }

        // ── Local Continue Watching ──
        runCatching {
            // Import the shared resume list for every profile. The Home resolver
            // merges it with Trakt/MDBList so progress created by the WebUI is not lost.
            root.optJSONObject("localContinueWatchingByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, ContinueWatchingItem::class.java).type).type
                val map: Map<String, List<ContinueWatchingItem>> =
                    gson.fromJson(normalizeCloudContinueWatchingMediaTypes(json), type) ?: emptyMap()
                if (map.isNotEmpty()) {
                    traktRepository.importLocalContinueWatchingForProfiles(map)
                }
            }
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_local_cw")) }

        runCatching {
            root.optJSONObject("localWatchedMoviesByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, Int::class.javaObjectType).type).type
                val map: Map<String, List<Int>> = gson.fromJson(json, type) ?: emptyMap()
                traktRepository.importLocalWatchedMoviesForProfiles(map)
            }

            root.optJSONObject("localWatchedEpisodesByProfile")?.toString()?.takeIf { it.isNotBlank() }?.let { json ->
                val type = TypeToken.getParameterized(Map::class.java, String::class.java, TypeToken.getParameterized(List::class.java, String::class.java).type).type
                val map: Map<String, List<String>> = gson.fromJson(json, type) ?: emptyMap()
                traktRepository.importLocalWatchedEpisodesForProfiles(map)
            }

            val changesType = TypeToken.getParameterized(
                Map::class.java,
                String::class.java,
                String::class.java
            ).type
            val movieChanges: Map<String, String> = root
                .optJSONObject("localWatchedMovieChangesByProfile")
                ?.let { gson.fromJson(it.toString(), changesType) }
                ?: emptyMap()
            val episodeChanges: Map<String, String> = root
                .optJSONObject("localWatchedEpisodeChangesByProfile")
                ?.let { gson.fromJson(it.toString(), changesType) }
                ?: emptyMap()
            traktRepository.importLocalWatchedChangesForProfiles(movieChanges, episodeChanges)
        }.onFailure { AppLogger.recordException(it, mapOf("error_area" to "CloudSync", "cloud_flow" to "apply_local_watched")) }

    }
}

/**
 * An upload is skipped when it would add nothing: either the cloud snapshot just downloaded already holds exactly this
 * content (ignoring `updatedAt` and `revision`), or the cloud is still at the revision our own last upload produced and
 * the content is the same as that upload. The second rule matters because the server normalises what it stores (for
 * example it drops the redundant legacy `catalogs` list), so the app's snapshot never equals the stored one byte for
 * byte. A failed earlier upload always disables the skip.
 */
internal fun shouldSkipIdenticalPush(
    skipIfIdentical: Boolean,
    effectivePayload: String,
    remotePayload: String?,
    failureCount: Int,
    payloadHash: Int? = null,
    lastPushedHash: Int? = null,
    remoteRevision: Long? = null,
    lastPushedRevision: Long? = null,
): Boolean {
    if (!skipIfIdentical || failureCount != 0) return false
    val unchangedSinceOwnUpload = payloadHash != null && payloadHash == lastPushedHash &&
        remoteRevision != null && remoteRevision == lastPushedRevision
    if (unchangedSinceOwnUpload) return true
    return remotePayload != null && runCatching {
        jsonValuesEqual(stripSyncMeta(JSONObject(effectivePayload)), stripSyncMeta(JSONObject(remotePayload)))
    }.getOrDefault(false)
}

private fun stripSyncMeta(json: JSONObject): JSONObject = json.apply {
    remove("updatedAt")
    remove("revision")
}

private fun jsonValuesEqual(a: Any?, b: Any?): Boolean = when {
    a is JSONObject && b is JSONObject ->
        a.length() == b.length() && a.keys().asSequence().all { key -> b.has(key) && jsonValuesEqual(a.opt(key), b.opt(key)) }
    a is JSONArray && b is JSONArray ->
        a.length() == b.length() && (0 until a.length()).all { jsonValuesEqual(a.opt(it), b.opt(it)) }
    a === JSONObject.NULL || b === JSONObject.NULL -> a === b
    else -> a == b
}
