package com.arflix.tv.data.repository

import com.arflix.tv.data.api.MdbLastActivities

/**
 * MDBList's whole watch history from one read of `/sync/watched`: the three things callers want from it
 * (watched movies, watched episodes, per-show progress) used to page through that history separately.
 *
 * [signature] is what `/sync/last_activities` said when the history was read. A later launch confirms
 * the saved history with that one small request and only pages through it again when a mark moved.
 */
internal data class MdbWatchedSnapshot(
    val signature: String?,
    val fetchedAtMs: Long,
    val movies: Set<Int>,
    val episodes: Set<String>,
    val shows: List<MdbShowWatchedProgress>
)

/** The activity stamps that change whenever watched marks change. `journal_at` is the one that moves when an episode is un-marked on the website. */
internal fun mdbActivitySignature(activities: MdbLastActivities): String? {
    val stamps = listOf(
        activities.watchedAt,
        activities.seasonWatchedAt,
        activities.episodeWatchedAt,
        activities.journalAt
    )
    // Without any stamp nothing can be confirmed unchanged.
    return if (stamps.all { it.isNullOrBlank() }) null else stamps.joinToString("|") { it.orEmpty() }
}

internal enum class MdbWatchedUse {
    /** Read a moment ago (the near-simultaneous reads of one refresh): use it as it is. */
    REUSE,

    /** Saved earlier: one `last_activities` request tells whether it is still right. */
    CONFIRM,

    /** Nothing usable: read the history. */
    FETCH
}

internal fun mdbWatchedUse(cached: MdbWatchedSnapshot?, nowMs: Long, coalesceMs: Long): MdbWatchedUse = when {
    cached == null -> MdbWatchedUse.FETCH
    nowMs - cached.fetchedAtMs in 0 until coalesceMs && cached.fetchedAtMs > 0L -> MdbWatchedUse.REUSE
    cached.signature == null -> MdbWatchedUse.FETCH
    else -> MdbWatchedUse.CONFIRM
}
