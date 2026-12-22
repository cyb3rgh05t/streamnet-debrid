package com.arflix.tv.data.repository

import com.arflix.tv.data.api.TraktActivityTimestamps
import com.arflix.tv.data.api.TraktLastActivities
import com.arflix.tv.data.api.TraktShowActivityTimestamps
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ContinueWatchingActivityGateTest {

    private fun activities(
        episodeWatched: String? = "2026-12-01",
        episodePaused: String? = null,
        rated: String? = null,
    ) = TraktLastActivities(
        all = null,
        movies = TraktActivityTimestamps(),
        episodes = TraktActivityTimestamps(watchedAt = episodeWatched, pausedAt = episodePaused, ratedAt = rated),
        shows = TraktShowActivityTimestamps(),
        seasons = null, comments = null, lists = null, watchlist = null, favorites = null,
        recommendations = null, collaborations = null, account = null, savedFilters = null,
    )

    @Test
    fun fingerprintChangesWithPlaybackButNotWithRatings() {
        val base = continueWatchingActivityFingerprint(activities())

        assertThat(continueWatchingActivityFingerprint(activities(rated = "2026-12-05"))).isEqualTo(base)
        assertThat(continueWatchingActivityFingerprint(activities(episodePaused = "2026-12-05"))).isNotEqualTo(base)
        assertThat(continueWatchingActivityFingerprint(activities(episodeWatched = "2026-12-09"))).isNotEqualTo(base)
    }

    @Test
    fun reusesOnlyForTheSameProfileFingerprintAndWithinTheMaxAge() {
        val gate = ContinueWatchingActivityGate(maxAgeMs = 1_000L)
        gate.record("p1", "a|b", nowMs = 10_000L)

        assertThat(gate.canReuse("p1", "a|b", nowMs = 10_500L)).isTrue()
        assertThat(gate.canReuse("p1", "a|c", nowMs = 10_500L)).isFalse()
        assertThat(gate.canReuse("p2", "a|b", nowMs = 10_500L)).isFalse()
        assertThat(gate.canReuse("p1", "a|b", nowMs = 11_500L)).isFalse()
        assertThat(gate.canReuse("p1", null, nowMs = 10_500L)).isFalse()
    }

    @Test
    fun anUnknownFingerprintOrResetForgetsEverything() {
        val gate = ContinueWatchingActivityGate()
        gate.record("p1", "a|b", nowMs = 1L)
        gate.record("p1", null, nowMs = 2L)
        assertThat(gate.canReuse("p1", "a|b", nowMs = 3L)).isFalse()
    }
}
