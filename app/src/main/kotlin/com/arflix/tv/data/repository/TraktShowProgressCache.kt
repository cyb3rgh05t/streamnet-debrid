package com.arflix.tv.data.repository

import com.arflix.tv.data.api.TraktWatchedShow
import com.google.gson.Gson
import com.google.gson.JsonParser

/**
 * Up Next per watched show: the answer of one `shows/{id}/progress/watched` read (Trakt) or of the
 * next-episode lookup (MDBList), kept per show and on disk so a launch does not ask again for every
 * show it has watched (up to 300 requests, eight at a time, before the row could settle).
 *
 * An entry is tied to the show's watched record ([traktWatchedShowKey], [mdbListShowKey]): any play,
 * mark or removal in that show changes the record and makes the entry unusable. What the record cannot
 * show is a new episode airing, so an entry also ages: after [freshMs], or once the account's activity
 * moved on, it is read again.
 */
internal class TraktShowProgressCache(private val freshMs: Long = 300_000L) {
    data class Entry(
        val traktId: Int,
        val watchedKey: String,
        val signature: String?,
        val fetchedAtMs: Long,
        /** Null is an answer too: the show is finished, or its next episode has not aired. */
        val candidate: ContinueWatchingCandidate?
    )

    enum class Use {
        /** No usable answer: read it now. */
        FETCH,

        /** Recent and nothing changed since. */
        REUSE
    }

    private var scope: Pair<String, Boolean>? = null
    private val entries = HashMap<Int, Entry>()

    @Synchronized
    fun isLoadedFor(profileId: String, includeSpecials: Boolean): Boolean = scope == (profileId to includeSpecials)

    @Synchronized
    fun load(profileId: String, includeSpecials: Boolean, saved: List<Entry>) {
        scope = profileId to includeSpecials
        entries.clear()
        saved.forEach { entries[it.traktId] = it }
    }

    /**
     * How to answer [traktId] in a read made under the account [signature]. Without a signature
     * nothing can be confirmed unchanged, so every show is read, as before this cache existed.
     */
    @Synchronized
    fun decide(
        traktId: Int,
        watchedKey: String,
        signature: String?,
        nowMs: Long
    ): Pair<Use, Entry?> {
        val entry = entries[traktId]
        if (signature == null || entry == null || entry.watchedKey != watchedKey) return Use.FETCH to null
        val fresh = entry.signature == signature && nowMs - entry.fetchedAtMs in 0 until freshMs
        return if (fresh) Use.REUSE to entry else Use.FETCH to null
    }

    @Synchronized
    fun put(profileId: String, includeSpecials: Boolean, entry: Entry) {
        if (scope != (profileId to includeSpecials)) return
        entries[entry.traktId] = entry
    }

    @Synchronized
    fun entry(traktId: Int): Entry? = entries[traktId]

    /** Drops shows no longer among the watched shows Up Next is built from. */
    @Synchronized
    fun retainOnly(traktIds: Set<Int>) {
        entries.keys.retainAll(traktIds)
    }

    @Synchronized
    fun snapshot(): List<Entry> = entries.values.toList()

    @Synchronized
    fun clear() {
        scope = null
        entries.clear()
    }
}

/** Everything about a show's watched record that changes when anything is watched, marked or removed in it. */
internal fun traktWatchedShowKey(watched: TraktWatchedShow): String =
    listOf(
        watched.lastWatchedAt.orEmpty(),
        watched.lastUpdatedAt.orEmpty(),
        watched.plays.toString(),
        watched.seasons?.sumOf { season -> season.episodes.size }?.toString().orEmpty()
    ).joinToString("|")

/** Everything about an MDBList show's watch history that its next episode depends on. */
internal fun mdbListShowKey(progress: MdbShowWatchedProgress): String {
    val episodes = progress.watchedBySeason.toSortedMap().entries.joinToString(";") { (season, numbers) ->
        "$season:" + numbers.sorted().joinToString(",")
    }
    return listOf(
        progress.lastWatchedAtMs.toString(),
        progress.watchedBySeason.values.sumOf { it.size }.toString(),
        episodes.hashCode().toString()
    ).joinToString("|")
}

internal fun encodeShowProgress(entries: List<TraktShowProgressCache.Entry>, gson: Gson): String =
    gson.toJson(entries)

/** Reads [encodeShowProgress] output; Gson skips Kotlin defaults, so every field is checked. */
internal fun decodeShowProgress(json: String, gson: Gson): List<TraktShowProgressCache.Entry> {
    val array = try {
        JsonParser.parseString(json).takeIf { it.isJsonArray }?.asJsonArray
    } catch (_: Exception) {
        null
    } ?: return emptyList()
    return array.mapNotNull { element ->
        val raw = try {
            gson.fromJson(element, TraktShowProgressCache.Entry::class.java)
        } catch (_: Exception) {
            null
        } ?: return@mapNotNull null
        @Suppress("SENSELESS_COMPARISON")
        if (raw.watchedKey == null || raw.traktId <= 0 || raw.fetchedAtMs <= 0L) return@mapNotNull null
        val candidate = raw.candidate?.let { saved ->
            @Suppress("SENSELESS_COMPARISON")
            if (saved.item == null || saved.item.id == 0 || saved.item.title.isNullOrBlank()) return@mapNotNull null
            ContinueWatchingCandidate(saved.item, saved.lastActivityAt.orEmpty())
        }
        raw.copy(candidate = candidate)
    }
}

/** Shared by queued reads: after a rate limit nothing asks again until the cooldown has passed. */
internal class TraktRequestBackoff {
    private var failures = 0
    private var openUntilMs = 0L

    @Synchronized
    fun isOpen(nowMs: Long): Boolean = nowMs < openUntilMs

    @Synchronized
    fun rateLimited(nowMs: Long, retryAfterSeconds: Long? = null): Long {
        failures = (failures + 1).coerceAtMost(6)
        val exponentialMs = (60_000L shl (failures - 1)).coerceAtMost(30 * 60_000L)
        val serverMs = retryAfterSeconds?.coerceIn(0L, Long.MAX_VALUE / 1000L)?.times(1000L) ?: 0L
        val cooldownMs = maxOf(exponentialMs, serverMs).coerceAtMost(Long.MAX_VALUE - nowMs)
        openUntilMs = maxOf(openUntilMs, nowMs + cooldownMs)
        return openUntilMs - nowMs
    }

    @Synchronized
    fun reset() {
        failures = 0
        openUntilMs = 0L
    }
}
