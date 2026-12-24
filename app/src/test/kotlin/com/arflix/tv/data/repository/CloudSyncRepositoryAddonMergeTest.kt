package com.arflix.tv.data.repository

import com.arflix.tv.data.model.Addon
import com.arflix.tv.data.model.AddonType
import com.arflix.tv.data.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class CloudSyncRepositoryAddonMergeTest {
    @Test
    fun `remote only profiles do not restore image bytes after explicit avatar removal`() {
        val local = """{"profiles":[{"id":"main","name":"Main"}]}"""
        val remote = """{"profiles":[{"id":"main","name":"Main"},{"id":"other","name":"Other","avatarImageVersion":0,"avatarUpdatedAt":300}],"profileAvatarImagesById":{"other":"removed-photo"}}"""
        val merged = JSONObject(mergeProfilesForPush(local, remote))
        assertEquals(2, merged.getJSONArray("profiles").length())
        assertFalse(merged.getJSONObject("profileAvatarImagesById").has("other"))
    }

    @Test
    fun `newer explicit photo removal survives older uploaded photo in either direction`() {
        val removed = """{"profiles":[{"id":"main","name":"Removed","lastUsedAt":100,"avatarId":7,"avatarImageVersion":0,"avatarUpdatedAt":300}]}"""
        val oldPhoto = """{"profiles":[{"id":"main","name":"Old photo","lastUsedAt":400,"avatarImageVersion":200}],"profileAvatarImagesById":{"main":"old-photo"}}"""
        listOf(mergeProfilesForPush(removed, oldPhoto), mergeProfilesForPush(oldPhoto, removed)).forEach {
            val merged = JSONObject(it)
            val profile = merged.getJSONArray("profiles").getJSONObject(0)
            assertEquals(0L, profile.getLong("avatarImageVersion"))
            assertEquals(7, profile.getInt("avatarId"))
            assertEquals(300L, profile.getLong("avatarUpdatedAt"))
            assertFalse(merged.getJSONObject("profileAvatarImagesById").has("main"))
        }
    }

    @Test
    fun `legacy profile without avatar state cannot erase an uploaded photo`() {
        val legacy = """{"profiles":[{"id":"main","name":"Legacy","lastUsedAt":400}]}"""
        val photo = """{"profiles":[{"id":"main","name":"Photo","lastUsedAt":100,"avatarImageVersion":200}],"profileAvatarImagesById":{"main":"photo"}}"""
        val merged = JSONObject(mergeProfilesForPush(legacy, photo))
        assertEquals(200L, merged.getJSONArray("profiles").getJSONObject(0).getLong("avatarImageVersion"))
        assertEquals("photo", merged.getJSONObject("profileAvatarImagesById").getString("main"))
    }

    @Test
    fun `inline avatar export never labels an older fallback photo as a newer version`() {
        assertEquals("local-photo", selectInlineProfileAvatar(200, "local-photo", "old-photo", 100))
        assertEquals("same-photo", selectInlineProfileAvatar(200, null, "same-photo", 200))
        assertEquals(null, selectInlineProfileAvatar(200, null, "old-photo", 100))
        assertEquals(null, selectInlineProfileAvatar(200, null, "unknown-photo", null))
    }

    @Test
    fun `avatar image can be recovered from peer only for the same version`() {
        val local = """{"profiles":[{"id":"main","name":"Main","lastUsedAt":300,"avatarImageVersion":200}]}"""
        val matching = """{"profiles":[{"id":"main","name":"Main","lastUsedAt":200,"avatarImageVersion":200}],"profileAvatarImagesById":{"main":"matching-photo"}}"""
        val older = """{"profiles":[{"id":"main","name":"Main","lastUsedAt":200,"avatarImageVersion":100}],"profileAvatarImagesById":{"main":"old-photo"}}"""

        assertEquals("matching-photo", JSONObject(mergeProfilesForPush(local, matching))
            .getJSONObject("profileAvatarImagesById").getString("main"))
        assertFalse(JSONObject(mergeProfilesForPush(local, older))
            .getJSONObject("profileAvatarImagesById").has("main"))
    }

    @Test
    fun `newer remote avatar survives newer local profile usage with matching image`() {
        val local = """{"profiles":[{"id":"main","name":"Local","lastUsedAt":300,"avatarImageVersion":100}],"profileAvatarImagesById":{"main":"old-photo"}}"""
        val remote = """{"profiles":[{"id":"main","name":"Remote","lastUsedAt":200,"avatarImageVersion":200}],"profileAvatarImagesById":{"main":"new-photo"}}"""

        val merged = JSONObject(mergeProfilesForPush(local, remote))
        val profile = merged.getJSONArray("profiles").getJSONObject(0)
        assertEquals("Local", profile.getString("name"))
        assertEquals(200L, profile.getLong("avatarImageVersion"))
        assertEquals("new-photo", merged.getJSONObject("profileAvatarImagesById").getString("main"))
    }

    @Test
    fun `newer local avatar survives newer remote profile usage with matching image`() {
        val local = """{"profiles":[{"id":"main","name":"Local","lastUsedAt":200,"avatarImageVersion":200}],"profileAvatarImagesById":{"main":"new-photo"}}"""
        val remote = """{"profiles":[{"id":"main","name":"Remote","lastUsedAt":300,"avatarImageVersion":100}],"profileAvatarImagesById":{"main":"old-photo"}}"""

        val merged = JSONObject(mergeProfilesForPush(local, remote))
        val profile = merged.getJSONArray("profiles").getJSONObject(0)
        assertEquals("Remote", profile.getString("name"))
        assertEquals(200L, profile.getLong("avatarImageVersion"))
        assertEquals("new-photo", merged.getJSONObject("profileAvatarImagesById").getString("main"))
    }

    @Test
    fun `stale device push preserves profile created on another device`() {
        val local = """{"profiles":[{"id":"main","name":"Main","lastUsedAt":100}],"profileSettingsById":{"main":{"accentColor":"Orange"}},"iptvByProfile":{"main":{"playlists":[]}}}"""
        val remote = """{"profiles":[{"id":"main","name":"Main","lastUsedAt":100},{"id":"tv","name":"TV","lastUsedAt":200}],"profileSettingsById":{"main":{"accentColor":"Orange"},"tv":{"accentColor":"Gold"}},"iptvByProfile":{"main":{"playlists":[]},"tv":{"playlists":[{"id":"list_1","name":"TV","m3uUrl":"https://tv.example/list.m3u"}],"tvSession":{"lastChannelId":"channel-7"}}},"traktTokens":{"tv":{"accessToken":"remote-token"}},"mdbListSyncByProfile":{"tv":{"provider":"MDBLIST"}},"catalogsByProfile":{"tv":[{"id":"remote-catalog"}]},"catalogsUpdatedAtByProfile":{"tv":200},"watchlistByProfile":{"tv":[{"mediaType":"movie","tmdbId":7,"addedAt":200}]},"watchlistUpdatedAtByProfile":{"tv":200},"localContinueWatchingByProfile":{"tv":[{"id":7,"mediaType":"MOVIE","progress":50,"updatedAtMs":200}]}}"""

        val merged = JSONObject(mergeProfilesForPush(local, remote))
        val profiles = merged.getJSONArray("profiles")

        assertEquals(2, profiles.length())
        assertEquals(setOf("main", "tv"), (0 until profiles.length()).map {
            profiles.getJSONObject(it).getString("id")
        }.toSet())
        assertEquals("Gold", merged.getJSONObject("profileSettingsById").getJSONObject("tv").getString("accentColor"))
        assertEquals(
            "https://tv.example/list.m3u",
            merged.getJSONObject("iptvByProfile").getJSONObject("tv")
                .getJSONArray("playlists").getJSONObject(0).getString("m3uUrl")
        )
        assertEquals(
            "channel-7",
            merged.getJSONObject("iptvByProfile").getJSONObject("tv")
                .getJSONObject("tvSession").getString("lastChannelId")
        )
        assertEquals("remote-token", merged.getJSONObject("traktTokens").getJSONObject("tv").getString("accessToken"))
        assertEquals("MDBLIST", merged.getJSONObject("mdbListSyncByProfile").getJSONObject("tv").getString("provider"))
        assertEquals("remote-catalog", merged.getJSONObject("catalogsByProfile").getJSONArray("tv").getJSONObject(0).getString("id"))
        assertEquals(7, merged.getJSONObject("watchlistByProfile").getJSONArray("tv").getJSONObject(0).getInt("tmdbId"))
        assertEquals(50, merged.getJSONObject("localContinueWatchingByProfile").getJSONArray("tv").getJSONObject(0).getInt("progress"))
    }

    @Test
    fun `local continue watching list infers missing media types`() {
        val normalized = JSONArray(
            normalizeCloudContinueWatchingMediaTypes(
                """[{"id":1,"title":"Movie","overview":null},{"id":2,"title":"Show","season":1,"episode":2}]"""
            )
        )

        assertEquals("MOVIE", normalized.getJSONObject(0).getString("mediaType"))
        assertEquals("", normalized.getJSONObject(0).getString("overview"))
        assertEquals("", normalized.getJSONObject(0).getString("year"))
        assertEquals("", normalized.getJSONObject(0).getString("duration"))
        assertEquals("TV", normalized.getJSONObject(1).getString("mediaType"))
    }

    @Test
    fun `profile deletion tombstone prevents a stale device from restoring it`() {
        val local = """{"profiles":[{"id":"main","name":"Main","createdAt":100,"lastUsedAt":100},{"id":"old","name":"Old","createdAt":100,"lastUsedAt":100}]}"""
        val remote = """{"profiles":[{"id":"main","name":"Main","createdAt":100,"lastUsedAt":100}],"profileDeletedAtById":{"old":200}}"""

        val merged = JSONObject(mergeProfilesForPush(local, remote))
        val profiles = merged.getJSONArray("profiles")

        assertEquals(listOf("main"), (0 until profiles.length()).map {
            profiles.getJSONObject(it).getString("id")
        })
        assertEquals(200L, merged.getJSONObject("profileDeletedAtById").getLong("old"))
    }

    @Test
    fun `leftovers of a deleted profile are removed but only with a tombstone`() {
        val payload = """{"profiles":[{"id":"main","name":"Main"}],"profileDeletedAtById":{"old":200},
            "localContinueWatchingByProfile":{"main":[{"id":1}],"old":[{"id":2}],"never-deleted":[{"id":3}]},
            "dismissedContinueWatchingByProfile":{"main":"movie:1,5","old":"movie:2,5"},
            "iptvByProfile":{"main":{},"old":{}},"streamNetHostOverridesByProfile":{"old":{"a":"b"}},
            "fieldUpdatedAt":{"p:main:accentColor":1,"p:old:accentColor":2,"i:old:m3uUrl":3,"g:dnsProvider":4}}"""

        val cleaned = JSONObject(pruneDeletedProfileState(payload))

        assertEquals(setOf("main", "never-deleted"), cleaned.getJSONObject("localContinueWatchingByProfile").keys().asSequence().toSet())
        assertEquals(setOf("main"), cleaned.getJSONObject("dismissedContinueWatchingByProfile").keys().asSequence().toSet())
        assertFalse(cleaned.getJSONObject("iptvByProfile").has("old"))
        assertFalse(cleaned.getJSONObject("streamNetHostOverridesByProfile").has("old"))
        assertEquals(setOf("p:main:accentColor", "g:dnsProvider"), cleaned.getJSONObject("fieldUpdatedAt").keys().asSequence().toSet())
        // The tombstone itself must stay so other devices keep honouring the deletion.
        assertEquals(200L, cleaned.getJSONObject("profileDeletedAtById").getLong("old"))
    }

    @Test
    fun `pruning never touches a profile that still exists or a payload without profiles`() {
        val recreated = """{"profiles":[{"id":"old","name":"Back"}],"profileDeletedAtById":{"old":200},"localContinueWatchingByProfile":{"old":[{"id":2}]}}"""
        assertEquals(recreated, pruneDeletedProfileState(recreated))
        val noProfiles = """{"profiles":[],"profileDeletedAtById":{"old":200},"localContinueWatchingByProfile":{"old":[{"id":2}]}}"""
        assertEquals(noProfiles, pruneDeletedProfileState(noProfiles))
        val noTombstone = """{"profiles":[{"id":"main"}],"localContinueWatchingByProfile":{"ghost":[{"id":2}]}}"""
        assertEquals(noTombstone, pruneDeletedProfileState(noTombstone))
    }

    @Test
    fun `newer settings lock survives a profile with newer general metadata`() {
        val local = """{"profiles":[{"id":"main","name":"Local","lastUsedAt":100,"settingsPin":"local-pin","settingsLocked":true,"settingsLockUpdatedAt":300}]}"""
        val remote = """{"profiles":[{"id":"main","name":"Remote","lastUsedAt":200,"settingsPin":"remote-pin","settingsLocked":false,"settingsLockUpdatedAt":150}]}"""

        val profile = JSONObject(mergeProfilesForPush(local, remote))
            .getJSONArray("profiles")
            .getJSONObject(0)

        assertEquals("Remote", profile.getString("name"))
        assertEquals("local-pin", profile.getString("settingsPin"))
        assertTrue(profile.getBoolean("settingsLocked"))
        assertEquals(300L, profile.getLong("settingsLockUpdatedAt"))
    }

    @Test
    fun `newer remote settings lock survives newer local general metadata`() {
        val local = """{"profiles":[{"id":"main","name":"Local","lastUsedAt":300,"settingsPin":"local-pin","settingsLocked":false,"settingsLockUpdatedAt":100}]}"""
        val remote = """{"profiles":[{"id":"main","name":"Remote","lastUsedAt":200,"settingsPin":"remote-pin","settingsLocked":true,"settingsLockUpdatedAt":250}]}"""

        val profile = JSONObject(mergeProfilesForPush(local, remote))
            .getJSONArray("profiles")
            .getJSONObject(0)

        assertEquals("Local", profile.getString("name"))
        assertEquals("remote-pin", profile.getString("settingsPin"))
        assertTrue(profile.getBoolean("settingsLocked"))
        assertEquals(250L, profile.getLong("settingsLockUpdatedAt"))
    }

    @Test
    fun `remote IPTV group preferences win unless changed locally`() {
        val local = """{"iptvByProfile":{"main":{"hiddenGroups":["list|Local Hidden"],"groupOrder":["list|Local First"],"groupOrderSchema":3,"hiddenChannels":["list:1"],"channelOrder":["list:2"]}}}"""
        val remote = """{"iptvByProfile":{"main":{"hiddenGroups":["list|Remote Hidden"],"groupOrder":["list|Remote First"],"groupOrderSchema":3,"hiddenChannels":["list:9"],"channelOrder":["list:8","list:7"]}}}"""

        val merged = JSONObject(mergeRemoteIptvGroupPreferences(local, remote, emptySet()))
            .getJSONObject("iptvByProfile")
            .getJSONObject("main")
        val locallyDirty = JSONObject(mergeRemoteIptvGroupPreferences(local, remote, setOf("main")))
            .getJSONObject("iptvByProfile")
            .getJSONObject("main")

        assertEquals("list|Remote Hidden", merged.getJSONArray("hiddenGroups").getString(0))
        assertEquals("list|Remote First", merged.getJSONArray("groupOrder").getString(0))
        assertEquals("list:9", merged.getJSONArray("hiddenChannels").getString(0))
        assertEquals("list:8", merged.getJSONArray("channelOrder").getString(0))
        assertEquals("list|Local Hidden", locallyDirty.getJSONArray("hiddenGroups").getString(0))
        assertEquals("list|Local First", locallyDirty.getJSONArray("groupOrder").getString(0))
        assertEquals("list:1", locallyDirty.getJSONArray("hiddenChannels").getString(0))
    }

    @Test
    fun `newer remote addon order wins during stale device push`() {
        val local = """{"addonsByProfile":{"main":[{"id":"first"},{"id":"second"}]},"addonsUpdatedAt":100}"""
        val remote = """{"addonsByProfile":{"main":[{"id":"second"},{"id":"first"}]},"addonsUpdatedAt":200}"""

        val merged = JSONObject(mergeAddonsByTimestamp(local, remote))
        val addons = merged.getJSONObject("addonsByProfile").getJSONArray("main")

        assertEquals(listOf("second", "first"), (0 until addons.length()).map {
            addons.getJSONObject(it).getString("id")
        })
        assertEquals(200L, merged.getLong("addonsUpdatedAt"))
    }

    @Test
    fun `newer local addon order survives older remote snapshot`() {
        val local = """{"addonsByProfile":{"main":[{"id":"second"},{"id":"first"}]},"addonsUpdatedAt":300}"""
        val remote = """{"addonsByProfile":{"main":[{"id":"first"},{"id":"second"}]},"addonsUpdatedAt":200}"""

        val addons = JSONObject(mergeAddonsByTimestamp(local, remote))
            .getJSONObject("addonsByProfile").getJSONArray("main")

        assertEquals(listOf("second", "first"), (0 until addons.length()).map {
            addons.getJSONObject(it).getString("id")
        })
    }

    @Test
    fun `stale local continue watching push keeps newer remote progress`() {
        val localItem = continueWatchingItem(progress = 20, updatedAtMs = 100L)
        val remoteItem = continueWatchingItem(progress = 80, updatedAtMs = 200L)
        val local = JSONObject()
            .put("localContinueWatchingByProfile", JSONObject().put("main", org.json.JSONArray(listOf(JSONObject(com.google.gson.Gson().toJson(localItem))))))
            .toString()
        val remote = JSONObject()
            .put("localContinueWatchingByProfile", JSONObject().put("main", org.json.JSONArray(listOf(JSONObject(com.google.gson.Gson().toJson(remoteItem))))))
            .toString()

        val merged = JSONObject(mergeLocalHistoryByTimestamp(local, remote))
            .getJSONObject("localContinueWatchingByProfile")
            .getJSONArray("main")
            .getJSONObject(0)

        assertEquals(80, merged.getInt("progress"))
        assertEquals(200L, merged.getLong("updatedAtMs"))
    }

    @Test
    fun `manual iptv vod links of both devices survive a push merge`() {
        val local = """{"iptvManualVodLinksByProfile":{"main":{"movie|tmdb:1":[{"sourceId":"xtream","isSeries":false,"itemId":11,"name":"New","savedAtMs":200}]}}}"""
        val remote = """{"iptvManualVodLinksByProfile":{"main":{"movie|tmdb:1":[{"sourceId":"xtream","isSeries":false,"itemId":10,"name":"Old","savedAtMs":100}],"movie|tmdb:2":[{"sourceId":"xtream","isSeries":false,"itemId":20,"name":"Other","savedAtMs":100}]}}}"""
        val merged = JSONObject(mergeLocalHistoryByTimestamp(local, remote))
            .getJSONObject("iptvManualVodLinksByProfile")
            .getJSONObject("main")

        assertEquals(11, merged.getJSONArray("movie|tmdb:1").getJSONObject(0).getInt("itemId"))
        assertEquals(20, merged.getJSONArray("movie|tmdb:2").getJSONObject(0).getInt("itemId"))
    }

    @Test
    fun `legacy web progress without timestamp survives when no dismissal exists`() {
        val remote = """{"localContinueWatchingByProfile":{"main":[{"id":123,"title":"Web movie","mediaType":"MOVIE","progress":25,"updatedAtMs":0}]}}"""
        val merged = JSONObject(mergeLocalHistoryByTimestamp("{}", remote))
            .getJSONObject("localContinueWatchingByProfile")
            .getJSONArray("main")

        assertEquals(1, merged.length())
        assertEquals(25, merged.getJSONObject(0).getInt("progress"))
        assertEquals(0L, merged.getJSONObject(0).getLong("updatedAtMs"))
    }

    @Test
    fun `legacy untimestamped progress still respects an actual dismissal`() {
        val remote = """{"localContinueWatchingByProfile":{"main":[{"id":123,"mediaType":"MOVIE","progress":25,"updatedAtMs":0}]}}"""
        val local = """{"dismissedContinueWatchingByProfile":{"main":"movie:123,200"}}"""
        val merged = JSONObject(mergeLocalHistoryByTimestamp(local, remote))
            .getJSONObject("localContinueWatchingByProfile")
            .getJSONArray("main")

        assertEquals(0, merged.length())
    }

    @Test
    fun `cloud continue watching import infers missing media types without changing valid types`() {
        val normalized = JSONObject(
            normalizeCloudContinueWatchingMediaTypes(
                """{"main":[{"id":1,"title":"Movie","progress":20},{"id":2,"title":"Episode","season":1,"episode":3,"progress":30},{"id":3,"title":"Typed","mediaType":"TV","season":2,"episode":4,"progress":40}]}"""
            )
        ).getJSONArray("main")

        assertEquals("MOVIE", normalized.getJSONObject(0).getString("mediaType"))
        assertEquals("TV", normalized.getJSONObject(1).getString("mediaType"))
        assertEquals("TV", normalized.getJSONObject(2).getString("mediaType"))
    }

    @Test
    fun `newer watched tombstone removes stale remote episode but keeps next episode`() {
        val watchedEpisode = continueWatchingItem(progress = 80, updatedAtMs = 100L)
        val nextEpisode = watchedEpisode.copy(
            episode = 2,
            displayEpisode = 2,
            progress = 10,
            updatedAtMs = 300L
        )
        val remote = JSONObject()
            .put(
                "localContinueWatchingByProfile",
                JSONObject().put(
                    "main",
                    org.json.JSONArray(
                        listOf(
                            JSONObject(com.google.gson.Gson().toJson(watchedEpisode)),
                            JSONObject(com.google.gson.Gson().toJson(nextEpisode))
                        )
                    )
                )
            )
            .toString()
        val local = JSONObject()
            .put(
                "dismissedContinueWatchingByProfile",
                JSONObject().put("main", "tv:${watchedEpisode.id}:${watchedEpisode.season}:${watchedEpisode.episode},200")
            )
            .toString()

        val mergedItems = JSONObject(mergeLocalHistoryByTimestamp(local, remote))
            .getJSONObject("localContinueWatchingByProfile")
            .getJSONArray("main")

        assertEquals(1, mergedItems.length())
        assertEquals(2, mergedItems.getJSONObject(0).getInt("episode"))
    }

    @Test
    fun `newer watched tombstone leaves an explicit empty profile after stale progress removal`() {
        val staleMovie = continueWatchingItem(
            mediaType = MediaType.MOVIE,
            progress = 70,
            updatedAtMs = 100L
        )
        val local = JSONObject()
            .put(
                "localContinueWatchingByProfile",
                JSONObject().put(
                    "main",
                    org.json.JSONArray(listOf(JSONObject(com.google.gson.Gson().toJson(staleMovie))))
                )
            )
            .put(
                "dismissedContinueWatchingByProfile",
                JSONObject().put("main", "movie:${staleMovie.id},200")
            )
            .toString()

        val mergedItems = JSONObject(mergeLocalHistoryByTimestamp(local, "{}"))
            .getJSONObject("localContinueWatchingByProfile")
            .getJSONArray("main")

        assertEquals(0, mergedItems.length())
    }

    @Test
    fun `stale local watched push does not remove newer remote watched ids`() {
        val local = JSONObject()
            .put("localWatchedMoviesByProfile", JSONObject().put("main", org.json.JSONArray(listOf(1))))
            .put("localWatchedEpisodesByProfile", JSONObject().put("main", org.json.JSONArray(listOf("10:1:1"))))
            .toString()
        val remote = JSONObject()
            .put("localWatchedMoviesByProfile", JSONObject().put("main", org.json.JSONArray(listOf(2))))
            .put("localWatchedEpisodesByProfile", JSONObject().put("main", org.json.JSONArray(listOf("10:1:2"))))
            .toString()

        val merged = JSONObject(mergeLocalHistoryByTimestamp(local, remote))

        assertEquals(
            listOf(2, 1),
            (0 until merged.getJSONObject("localWatchedMoviesByProfile").getJSONArray("main").length())
                .map { merged.getJSONObject("localWatchedMoviesByProfile").getJSONArray("main").getInt(it) }
        )
        assertEquals(
            listOf("10:1:2", "10:1:1"),
            (0 until merged.getJSONObject("localWatchedEpisodesByProfile").getJSONArray("main").length())
                .map { merged.getJSONObject("localWatchedEpisodesByProfile").getJSONArray("main").getString(it) }
        )
    }

    @Test
    fun `newer local unwatched action removes stale remote watched state`() {
        val local = JSONObject()
            .put("localWatchedMoviesByProfile", JSONObject().put("main", org.json.JSONArray()))
            .put("localWatchedEpisodesByProfile", JSONObject().put("main", org.json.JSONArray()))
            .put("localWatchedMovieChangesByProfile", JSONObject().put("main", "1,300"))
            .put("localWatchedEpisodeChangesByProfile", JSONObject().put("main", "10:1:1,300"))
            .toString()
        val remote = JSONObject()
            .put("localWatchedMoviesByProfile", JSONObject().put("main", org.json.JSONArray(listOf(1))))
            .put("localWatchedEpisodesByProfile", JSONObject().put("main", org.json.JSONArray(listOf("10:1:1"))))
            .put("localWatchedMovieChangesByProfile", JSONObject().put("main", "1,100"))
            .put("localWatchedEpisodeChangesByProfile", JSONObject().put("main", "10:1:1,100"))
            .toString()

        val merged = JSONObject(mergeLocalHistoryByTimestamp(local, remote))

        assertEquals(0, merged.getJSONObject("localWatchedMoviesByProfile").getJSONArray("main").length())
        assertEquals(0, merged.getJSONObject("localWatchedEpisodesByProfile").getJSONArray("main").length())
    }

    @Test
    fun `newer local watched action beats an older remote unwatched action`() {
        val local = JSONObject()
            .put("localWatchedMoviesByProfile", JSONObject().put("main", org.json.JSONArray(listOf(1))))
            .put("localWatchedMovieChangesByProfile", JSONObject().put("main", "1,300"))
            .toString()
        val remote = JSONObject()
            .put("localWatchedMoviesByProfile", JSONObject().put("main", org.json.JSONArray()))
            .put("localWatchedMovieChangesByProfile", JSONObject().put("main", "1,100"))
            .toString()

        val merged = JSONObject(mergeLocalHistoryByTimestamp(local, remote))

        assertEquals(1, merged.getJSONObject("localWatchedMoviesByProfile").getJSONArray("main").getInt(0))
    }

    @Test
    fun `removed watchlist item is not resurrected by a device that still holds it`() {
        val local = JSONObject()
            .put("watchlistByProfile", JSONObject().put("main", org.json.JSONArray()
                .put(JSONObject().put("mediaType", "movie").put("tmdbId", 2).put("addedAt", 150L))))
            .put("watchlistUpdatedAtByProfile", JSONObject().put("main", 300L))
            .put("watchlistRemovedByProfile", JSONObject().put("main", "movie:1,200"))
            .toString()
        val remote = JSONObject()
            .put("watchlistByProfile", JSONObject().put("main", org.json.JSONArray()
                .put(JSONObject().put("mediaType", "movie").put("tmdbId", 1).put("addedAt", 100L))
                .put(JSONObject().put("mediaType", "movie").put("tmdbId", 2).put("addedAt", 150L))))
            .put("watchlistUpdatedAtByProfile", JSONObject().put("main", 100L))
            .toString()

        val merged = JSONObject(mergeWatchlistPayloads(local, remote))
        val items = merged.getJSONObject("watchlistByProfile").getJSONArray("main")

        assertEquals(listOf(2), (0 until items.length()).map { items.getJSONObject(it).getInt("tmdbId") })
        assertEquals("movie:1,200", merged.getJSONObject("watchlistRemovedByProfile").getString("main"))
    }

    @Test
    fun `re-added watchlist item survives its older removal tombstone`() {
        val local = JSONObject()
            .put("watchlistByProfile", JSONObject().put("main", org.json.JSONArray()
                .put(JSONObject().put("mediaType", "tv").put("tmdbId", 7).put("addedAt", 500L))))
            .put("watchlistUpdatedAtByProfile", JSONObject().put("main", 500L))
            .toString()
        val remote = JSONObject()
            .put("watchlistByProfile", JSONObject().put("main", org.json.JSONArray()
                .put(JSONObject().put("mediaType", "tv").put("tmdbId", 7).put("addedAt", 100L))))
            .put("watchlistUpdatedAtByProfile", JSONObject().put("main", 200L))
            .put("watchlistRemovedByProfile", JSONObject().put("main", "tv:7,200"))
            .toString()

        val items = JSONObject(mergeWatchlistPayloads(local, remote))
            .getJSONObject("watchlistByProfile")
            .getJSONArray("main")

        assertEquals(1, items.length())
        assertEquals(500L, items.getJSONObject(0).getLong("addedAt"))
    }

    @Test
    fun `stale local catalog push keeps newer remote catalog profile state`() {
        val local = JSONObject()
            .put("catalogsByProfile", JSONObject().put("main", org.json.JSONArray().put(JSONObject().put("id", "old"))))
            .put("hiddenAddonByProfile", JSONObject().put("main", org.json.JSONArray().put("old_hidden")))
            .put("hiddenCustomByProfile", JSONObject().put("main", org.json.JSONArray().put("old_custom_hidden")))
            .put("catalogsUpdatedAtByProfile", JSONObject().put("main", 100L))
            .toString()
        val remote = JSONObject()
            .put("catalogsByProfile", JSONObject().put("main", org.json.JSONArray().put(JSONObject().put("id", "new"))))
            .put("hiddenAddonByProfile", JSONObject().put("main", org.json.JSONArray().put("new_hidden")))
            .put("hiddenCustomByProfile", JSONObject().put("main", org.json.JSONArray().put("new_custom_hidden")))
            .put("catalogsUpdatedAtByProfile", JSONObject().put("main", 200L))
            .toString()

        val merged = JSONObject(mergeCatalogsByTimestamp(local, remote))

        assertEquals(
            "new",
            merged.getJSONObject("catalogsByProfile").getJSONArray("main").getJSONObject(0).getString("id")
        )
        assertEquals(
            "new_hidden",
            merged.getJSONObject("hiddenAddonByProfile").getJSONArray("main").getString(0)
        )
        assertEquals(
            "new_custom_hidden",
            merged.getJSONObject("hiddenCustomByProfile").getJSONArray("main").getString(0)
        )
        assertEquals(200L, merged.getJSONObject("catalogsUpdatedAtByProfile").getLong("main"))
    }

    @Test
    fun `newer web visibility and deletion replace stale Android URL state together`() {
        val local = """{"catalogsByProfile":{"main":[{"id":"custom","enabled":false}]},"hiddenCustomByProfile":{"main":["custom"]},"catalogsUpdatedAtByProfile":{"main":100}}"""
        val enabled = """{"catalogsByProfile":{"main":[{"id":"custom","enabled":true}]},"hiddenCustomByProfile":{"main":[]},"catalogsUpdatedAtByProfile":{"main":200}}"""
        val deleted = """{"catalogsByProfile":{"main":[]},"hiddenCustomByProfile":{"main":["custom"]},"catalogsUpdatedAtByProfile":{"main":300}}"""

        val restored = JSONObject(mergeCatalogsByTimestamp(local, enabled))
        assertTrue(restored.getJSONObject("catalogsByProfile").getJSONArray("main").getJSONObject(0).getBoolean("enabled"))
        assertEquals(0, restored.getJSONObject("hiddenCustomByProfile").getJSONArray("main").length())

        val removed = JSONObject(mergeCatalogsByTimestamp(restored.toString(), deleted))
        assertEquals(0, removed.getJSONObject("catalogsByProfile").getJSONArray("main").length())
        assertEquals("custom", removed.getJSONObject("hiddenCustomByProfile").getJSONArray("main").getString(0))
    }

    @Test
    fun `locally reordered catalogs win push despite newer remote device clock`() {
        val local = JSONObject()
            .put("catalogsByProfile", JSONObject().put("main", org.json.JSONArray()
                .put(JSONObject().put("id", "favorite_tv"))
                .put(JSONObject().put("id", "collection_rail_service"))))
            .put("catalogsUpdatedAtByProfile", JSONObject().put("main", 100L))
            .toString()
        val remote = JSONObject()
            .put("catalogsByProfile", JSONObject().put("main", org.json.JSONArray()
                .put(JSONObject().put("id", "collection_rail_service"))
                .put(JSONObject().put("id", "favorite_tv"))))
            .put("catalogsUpdatedAtByProfile", JSONObject().put("main", 200L))
            .toString()

        val merged = JSONObject(mergeCatalogsByTimestamp(local, remote, setOf("main")))
        val catalogs = merged.getJSONObject("catalogsByProfile").getJSONArray("main")

        assertEquals("favorite_tv", catalogs.getJSONObject(0).getString("id"))
        assertEquals("collection_rail_service", catalogs.getJSONObject(1).getString("id"))
        assertEquals(200L, merged.getJSONObject("catalogsUpdatedAtByProfile").getLong("main"))
    }

    @Test
    fun `explicit restore applies cloud catalogs despite newer local startup timestamp`() {
        assertFalse(
            shouldApplyCloudCatalogState(
                cloudUpdatedAt = 100L,
                localUpdatedAt = 200L,
                forceApplyRemote = false,
            )
        )
        assertTrue(
            shouldApplyCloudCatalogState(
                cloudUpdatedAt = 100L,
                localUpdatedAt = 200L,
                forceApplyRemote = true,
            )
        )
    }

    @Test
    fun `cloud addons win when ids match`() {
        val local = addon(id = "flix", name = "Local Flix")
        val cloud = addon(id = "flix", name = "Cloud Flix", isEnabled = false)

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = listOf(cloud),
            localAddons = listOf(local)
        )

        assertFalse(preserved)
        assertEquals(listOf("Cloud Flix"), merged.map { it.name })
        assertEquals(false, merged.single().isEnabled)
    }

    @Test
    fun `local addon absent from cloud is removed (removal propagates)`() {
        // The other device removed "flix" — the cloud no longer lists it. Reconcile must drop it
        // locally instead of re-adding it (the old union bug).
        val cloud = addon(id = "torrentio", name = "Torrentio")
        val localFlix = addon(id = "flix", name = "FlixStreams")

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = listOf(cloud),
            localAddons = listOf(cloud, localFlix)
        )

        assertFalse(preserved)
        assertEquals(listOf("torrentio"), merged.map { it.id })
    }

    @Test
    fun `empty cloud preserves local addons (empty-guard)`() {
        val localFlix = addon(id = "flix", name = "FlixStreams")

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = emptyList(),
            localAddons = listOf(localFlix)
        )

        assertFalse(preserved)
        assertEquals(listOf("flix"), merged.map { it.id })
    }

    @Test
    fun `intentional empty cloud (newer set-timestamp) removes all local addons`() {
        val localFlix = addon(id = "flix", name = "FlixStreams")

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = emptyList(),
            localAddons = listOf(localFlix),
            cloudAddonsUpdatedAt = 100L,
            localAddonsUpdatedAt = 50L
        )

        assertFalse(preserved)
        assertEquals(emptyList<Addon>(), merged)
    }

    @Test
    fun `newer local set keeps local values and adds remote-only addons`() {
        val cloud = addon(id = "torrentio", name = "Torrentio")
        val localFlix = addon(id = "flix", name = "FlixStreams")

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = listOf(cloud),
            localAddons = listOf(localFlix),
            cloudAddonsUpdatedAt = 50L,
            localAddonsUpdatedAt = 100L
        )

        assertFalse(preserved)
        assertEquals(listOf("flix", "torrentio"), merged.map { it.id })
    }

    @Test
    fun `newer local set keeps local addon value when ids match`() {
        val cloud = addon(id = "flix", name = "Cloud Flix", isEnabled = false)
        val local = addon(id = "flix", name = "Local Flix", isEnabled = true)

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = listOf(cloud),
            localAddons = listOf(local),
            cloudAddonsUpdatedAt = 50L,
            localAddonsUpdatedAt = 100L
        )

        assertFalse(preserved)
        assertEquals(listOf("Local Flix"), merged.map { it.name })
        assertEquals(true, merged.single().isEnabled)
    }

    @Test
    fun `forced cloud pull applies cloud addons even when local timestamp is newer`() {
        val cloudUsenet = addon(id = "com.usenet.streamer.p.vanholsting", name = "NZB Treasure")
        val localOpenSubtitles = addon(id = "opensubtitles", name = "OpenSubtitles", type = AddonType.SUBTITLE)

        val (merged, preserved) = reconcileAddonsWithCloud(
            cloudAddons = listOf(localOpenSubtitles, cloudUsenet),
            localAddons = listOf(localOpenSubtitles),
            cloudAddonsUpdatedAt = 50L,
            localAddonsUpdatedAt = 100L,
            forceApplyRemote = true
        )

        assertFalse(preserved)
        assertEquals(listOf("opensubtitles", "com.usenet.streamer.p.vanholsting"), merged.map { it.id })
    }

    private fun addon(
        id: String,
        name: String,
        type: AddonType = AddonType.CUSTOM,
        isEnabled: Boolean = true
    ) = Addon(
        id = id,
        name = name,
        version = "1.0.0",
        description = "",
        isInstalled = true,
        isEnabled = isEnabled,
        type = type,
        url = "https://example.com/$id/manifest.json"
    )

    private fun continueWatchingItem(
        progress: Int,
        updatedAtMs: Long,
        mediaType: MediaType = MediaType.TV
    ) = ContinueWatchingItem(
        id = 42,
        title = "Show",
        mediaType = mediaType,
        progress = progress,
        season = if (mediaType == MediaType.TV) 1 else null,
        episode = if (mediaType == MediaType.TV) 1 else null,
        updatedAtMs = updatedAtMs
    )
}
