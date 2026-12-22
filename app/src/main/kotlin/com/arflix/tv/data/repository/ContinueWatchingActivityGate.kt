package com.arflix.tv.data.repository

import com.arflix.tv.data.api.TraktLastActivities

/**
 * The parts of Trakt's `sync/last_activities` that can change the Continue Watching row: paused and
 * watched playback of episodes and movies, and shows hidden from progress. Unrelated activity
 * (ratings, lists, comments) does not alter the fingerprint.
 */
internal fun continueWatchingActivityFingerprint(activities: TraktLastActivities): String = listOf(
    activities.episodes?.watchedAt,
    activities.episodes?.pausedAt,
    activities.movies?.watchedAt,
    activities.movies?.pausedAt,
    activities.shows?.hiddenAt,
    activities.seasons?.hiddenAt,
    activities.episodes?.hiddenAt,
).joinToString("|") { it.orEmpty() }

/**
 * Lets a forced Continue Watching refresh reuse the last full result while Trakt reports no
 * relevant activity. The reuse is bounded by [maxAgeMs]: a newly aired episode makes a show
 * "up next" without any activity on the account, so a full refresh still happens now and then.
 */
internal class ContinueWatchingActivityGate(private val maxAgeMs: Long = 20 * 60_000L) {
    private var profileId: String? = null
    private var fingerprint: String? = null
    private var recordedAtMs = 0L

    @Synchronized
    fun canReuse(profile: String, currentFingerprint: String?, nowMs: Long): Boolean =
        currentFingerprint != null &&
            profileId == profile &&
            fingerprint == currentFingerprint &&
            nowMs - recordedAtMs in 0 until maxAgeMs

    @Synchronized
    fun record(profile: String, recordedFingerprint: String?, nowMs: Long) {
        if (recordedFingerprint == null) {
            reset()
            return
        }
        profileId = profile
        fingerprint = recordedFingerprint
        recordedAtMs = nowMs
    }

    @Synchronized
    fun reset() {
        profileId = null
        fingerprint = null
        recordedAtMs = 0L
    }
}
