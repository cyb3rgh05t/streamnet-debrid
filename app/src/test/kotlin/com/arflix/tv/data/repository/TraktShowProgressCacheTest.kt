package com.arflix.tv.data.repository

import com.arflix.tv.data.api.TraktWatchedEpisode
import com.arflix.tv.data.api.TraktWatchedSeason
import com.arflix.tv.data.api.TraktWatchedShow
import com.arflix.tv.data.api.TraktShowInfo
import com.arflix.tv.data.api.TraktIds
import com.arflix.tv.data.model.MediaType
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraktShowProgressCacheTest {

    private fun candidate(show: Int = 1, episode: Int = 4) = ContinueWatchingCandidate(
        item = ContinueWatchingItem(
            id = show,
            title = "Show $show",
            mediaType = MediaType.TV,
            progress = 40,
            resumePositionSeconds = 0L,
            durationSeconds = 0L,
            season = 1,
            episode = episode,
            isUpNext = true
        ),
        lastActivityAt = "2026-12-01T10:00:00Z"
    )

    private fun entry(
        traktId: Int = 1,
        key: String = "k",
        signature: String? = "s",
        fetchedAtMs: Long = 1_000L,
        candidate: ContinueWatchingCandidate? = candidate()
    ) = TraktShowProgressCache.Entry(traktId, key, signature, fetchedAtMs, candidate)

    private fun loaded(freshMs: Long = 10_000L, vararg saved: TraktShowProgressCache.Entry) =
        TraktShowProgressCache(freshMs).also { it.load("p", false, saved.toList()) }

    @Test
    fun anUnchangedRecentAnswerIsReusedAndAnythingElseIsReadAgain() {
        val cache = loaded(10_000L, entry())

        assertEquals(TraktShowProgressCache.Use.REUSE, cache.decide(1, "k", "s", 5_000L).first)
        // The show's watched record moved.
        assertEquals(TraktShowProgressCache.Use.FETCH, cache.decide(1, "other", "s", 5_000L).first)
        // The account's activity moved on.
        assertEquals(TraktShowProgressCache.Use.FETCH, cache.decide(1, "k", "t", 5_000L).first)
        // Too old: a new episode may have aired.
        assertEquals(TraktShowProgressCache.Use.FETCH, cache.decide(1, "k", "s", 20_000L).first)
        // Nothing to confirm it by.
        assertEquals(TraktShowProgressCache.Use.FETCH, cache.decide(1, "k", null, 5_000L).first)
        // An unknown show.
        assertEquals(TraktShowProgressCache.Use.FETCH, cache.decide(2, "k", "s", 5_000L).first)
    }

    @Test
    fun aNullCandidateIsAnAnswerToo() {
        val cache = loaded(10_000L, entry(candidate = null))

        val (use, saved) = cache.decide(1, "k", "s", 5_000L)

        assertEquals(TraktShowProgressCache.Use.REUSE, use)
        assertNull(saved?.candidate)
    }

    @Test
    fun entriesOfAnotherProfileOrSpecialsSettingAreNotKept() {
        val cache = loaded(10_000L, entry())

        assertTrue(cache.isLoadedFor("p", false))
        assertFalse(cache.isLoadedFor("p", true))
        assertFalse(cache.isLoadedFor("other", false))
        cache.put("other", false, entry(traktId = 9))
        assertNull(cache.entry(9))
        cache.retainOnly(setOf(5))
        assertNull(cache.entry(1))
    }

    @Test
    fun savedAnswersSurviveEncodingAndBrokenOnesAreDropped() {
        val gson = Gson()
        val json = encodeShowProgress(listOf(entry(), entry(traktId = 2, candidate = null)), gson)

        val decoded = decodeShowProgress(json, gson)

        assertEquals(listOf(1, 2), decoded.map { it.traktId })
        assertEquals(4, decoded.first().candidate?.item?.episode)
        assertNull(decoded.last().candidate)
        assertTrue(decodeShowProgress("not json", gson).isEmpty())
        assertTrue(decodeShowProgress("[{\"traktId\":0}]", gson).isEmpty())
    }

    @Test
    fun theWatchedRecordKeyMovesWithAnyPlayMarkOrRemoval() {
        val base = TraktWatchedShow(
            plays = 3, lastWatchedAt = "a", lastUpdatedAt = "b",
            show = TraktShowInfo(title = "S", year = 2020, ids = TraktIds(trakt = 1, tmdb = 2)),
            seasons = listOf(TraktWatchedSeason(1, listOf(TraktWatchedEpisode(1, 1, "a"), TraktWatchedEpisode(2, 1, "a"))))
        )

        assertEquals(traktWatchedShowKey(base), traktWatchedShowKey(base.copy()))
        assertNotEquals(traktWatchedShowKey(base), traktWatchedShowKey(base.copy(plays = 4)))
        assertNotEquals(traktWatchedShowKey(base), traktWatchedShowKey(base.copy(lastWatchedAt = "c")))
        assertNotEquals(
            traktWatchedShowKey(base),
            traktWatchedShowKey(base.copy(seasons = listOf(TraktWatchedSeason(1, listOf(TraktWatchedEpisode(1, 1, "a"))))))
        )
    }

    @Test
    fun theMdbListKeyMovesWhenAnEpisodeIsMarkedOrUnmarked() {
        val base = MdbShowWatchedProgress(1, "S", "2020", mapOf(1 to setOf(1, 2), 2 to setOf(1)), 100L)

        assertEquals(mdbListShowKey(base), mdbListShowKey(base.copy()))
        assertNotEquals(mdbListShowKey(base), mdbListShowKey(base.copy(watchedBySeason = mapOf(1 to setOf(1, 2, 3), 2 to setOf(1)))))
        // Un-marking one episode and marking another keeps the count: the episodes themselves count.
        assertNotEquals(mdbListShowKey(base), mdbListShowKey(base.copy(watchedBySeason = mapOf(1 to setOf(1, 3), 2 to setOf(1)))))
    }

    @Test
    fun aRateLimitPausesWithGrowingCooldownAndAnAnswerResetsIt() {
        val backoff = TraktRequestBackoff()

        assertFalse(backoff.isOpen(0L))
        val first = backoff.rateLimited(0L)
        assertEquals(60_000L, first)
        assertTrue(backoff.isOpen(59_000L))
        assertFalse(backoff.isOpen(60_000L))
        assertEquals(120_000L, backoff.rateLimited(60_000L))
        // The server's Retry-After wins when it asks for longer.
        assertEquals(600_000L, backoff.rateLimited(200_000L, retryAfterSeconds = 600L))
        backoff.reset()
        assertFalse(backoff.isOpen(300_000L))
    }
}
