package com.arflix.tv.data.repository

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EpisodeReleaseMatchTest {

    @Test
    fun rejectsReleaseOfAnotherSeasonAndEpisode() {
        assertThat(
            EpisodeReleaseMatch.matches(4, 6, "Tracker.2024.S02E18.German.AC3.DL.1080p.Web.x265-FuN")
        ).isFalse()
    }

    @Test
    fun rejectsReleaseOfAnotherEpisodeInTheSameSeason() {
        assertThat(
            EpisodeReleaseMatch.matches(4, 6, "Tracker.2024.S04E05.GERMAN.DL.1080p.WEB.h264-SAUERKRAUT")
        ).isFalse()
    }

    @Test
    fun acceptsTheRequestedEpisodeInCommonNotations() {
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker.2024.S04E06.GERMAN.DL.1080p")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6, "tracker s04e06 1080p")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker 4x06 German")).isTrue()
    }

    @Test
    fun acceptsMultiEpisodeFilesThatContainTheRequestedEpisode() {
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker.S04E05E06.German.1080p")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker.S04E05-E07.German.1080p")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker.S04E05-06.German.1080p")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 8, "Tracker.S04E05-E07.German.1080p")).isFalse()
    }

    @Test
    fun neverRejectsNamesWithoutAnEpisodeMarker() {
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker.2024.S04.COMPLETE.GERMAN.DL.1080p")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker S01-S04 Pack")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6, "Tracker 1080p", null, "")).isTrue()
        assertThat(EpisodeReleaseMatch.matches(4, 6)).isTrue()
    }

    @Test
    fun anyNameWithTheRequestedEpisodeKeepsTheStream() {
        // A pack name for another season next to the file name of the requested episode.
        assertThat(
            EpisodeReleaseMatch.matches(4, 6, "Tracker.S03E01.Pack", "Tracker.S04E06.mkv")
        ).isTrue()
    }
}
