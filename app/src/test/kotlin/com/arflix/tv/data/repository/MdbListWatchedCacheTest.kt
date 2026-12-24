package com.arflix.tv.data.repository

import com.arflix.tv.data.api.MdbLastActivities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MdbListWatchedCacheTest {

    private fun snapshot(signature: String? = "a", fetchedAtMs: Long = 0L) = MdbWatchedSnapshot(
        signature = signature,
        fetchedAtMs = fetchedAtMs,
        movies = emptySet(),
        episodes = emptySet(),
        shows = emptyList()
    )

    @Test
    fun theSignatureMovesWithAnyWatchedMarkIncludingTheJournal() {
        val base = MdbLastActivities(watchedAt = "1", seasonWatchedAt = "2", episodeWatchedAt = "3", journalAt = "4")

        assertEquals(mdbActivitySignature(base), mdbActivitySignature(base.copy()))
        assertNotEquals(mdbActivitySignature(base), mdbActivitySignature(base.copy(watchedAt = "x")))
        assertNotEquals(mdbActivitySignature(base), mdbActivitySignature(base.copy(episodeWatchedAt = "x")))
        // Un-marking an episode on the website moves only the journal.
        assertNotEquals(mdbActivitySignature(base), mdbActivitySignature(base.copy(journalAt = "x")))
    }

    @Test
    fun pausesAndRatingsDoNotInvalidateTheHistory() {
        val base = MdbLastActivities(watchedAt = "1", episodeWatchedAt = "3")

        assertEquals(
            mdbActivitySignature(base),
            mdbActivitySignature(base.copy(pausedAt = "p", episodePausedAt = "q", ratedAt = "r"))
        )
    }

    @Test
    fun withoutAnyStampNothingCanBeConfirmed() {
        assertNull(mdbActivitySignature(MdbLastActivities()))
    }

    @Test
    fun aReadFromAMomentAgoIsSharedASavedOneIsConfirmedAndAMissingOneIsRead() {
        assertEquals(MdbWatchedUse.FETCH, mdbWatchedUse(null, 1_000L, 15_000L))
        assertEquals(MdbWatchedUse.REUSE, mdbWatchedUse(snapshot(fetchedAtMs = 1_000L), 5_000L, 15_000L))
        assertEquals(MdbWatchedUse.CONFIRM, mdbWatchedUse(snapshot(fetchedAtMs = 1_000L), 20_000L, 15_000L))
        // Without a signature the saved history cannot be confirmed.
        assertEquals(MdbWatchedUse.FETCH, mdbWatchedUse(snapshot(signature = null, fetchedAtMs = 1_000L), 20_000L, 15_000L))
        // A mark was written: fetchedAtMs is reset, so the next read confirms instead of reusing.
        assertEquals(MdbWatchedUse.CONFIRM, mdbWatchedUse(snapshot(fetchedAtMs = 0L), 5_000L, 15_000L))
    }
}
