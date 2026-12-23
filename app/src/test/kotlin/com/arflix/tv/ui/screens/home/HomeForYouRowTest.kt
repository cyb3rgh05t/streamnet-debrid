package com.arflix.tv.ui.screens.home

import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.random.Random

class HomeForYouRowTest {

    private fun item(id: Int, type: MediaType = MediaType.MOVIE, backdrop: String? = "https://img/$id.jpg", watched: Boolean = false, status: String? = null) =
        MediaItem(id = id, title = "T$id", mediaType = type, backdrop = backdrop, isWatched = watched, status = status)

    private fun build(
        wl: List<MediaItem> = emptyList(),
        movies: List<MediaItem> = emptyList(),
        series: List<MediaItem> = emptyList(),
        source: HomeForYouSource = HomeForYouSource.MIX,
        random: Random? = null,
    ) = buildHomeForYou(wl, movies, series, "For you", source, random)

    @Test
    fun takesInTurnFromTheWatchlistAndPopularTitles() {
        val result = build(
            wl = listOf(item(1), item(2), item(3)),
            movies = listOf(item(10), item(11)),
            series = listOf(item(20, MediaType.TV)),
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(1, 10, 2, 20, 3, 11).inOrder()
        assertThat(result.kinds).containsExactly(
            HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR,
            HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR,
            HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR,
        ).inOrder()
        assertThat(result.category.id).isEqualTo(HOME_FOR_YOU_ROW_ID)
    }

    @Test
    fun aTitleAppearsOnceAndWatchedOnesAreSkipped() {
        val result = build(
            wl = listOf(item(1, watched = true), item(2), item(3)),
            movies = listOf(item(2), item(4)),
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(2, 4, 3).inOrder()
    }

    @Test
    fun skipsItemsWithoutArtworkAndSpecialRows() {
        val result = build(
            wl = listOf(item(1, backdrop = null), item(2, status = "iptv:abc"), item(3), item(4)),
            movies = listOf(item(5), item(6)),
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(3, 5, 4, 6).inOrder()
    }

    @Test
    fun capsAtSixSlidesAndNeedsAtLeastThree() {
        val many = build(
            wl = (10..15).map { item(it) },
            movies = (20..25).map { item(it) },
        )!!
        assertThat(many.category.items).hasSize(HOME_FOR_YOU_MAX_SLIDES)

        assertThat(build(wl = listOf(item(1), item(2)))).isNull()
        assertThat(build()).isNull()
    }

    @Test
    fun aSingleSourceUsesOnlyThatReasonAndFillsUpToTheCap() {
        val result = build(
            wl = (10..15).map { item(it) },
            movies = (20..25).map { item(it) },
            source = HomeForYouSource.WATCHLIST,
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(10, 11, 12, 13, 14, 15).inOrder()
        assertThat(result.kinds.toSet()).containsExactly(HomeForYouKind.WATCHLIST)
    }

    @Test
    fun aSingleSourceWithTooFewTitlesFallsBackToTheMix() {
        val result = build(
            wl = listOf(item(2), item(3)),
            movies = listOf(item(4)),
            source = HomeForYouSource.POPULAR,
        )!!

        assertThat(result.kinds.toSet()).containsExactly(HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR)
    }

    @Test
    fun withARandomTheSlidesVaryWithinTheFirstTitlesOfEachSource() {
        fun run(seed: Int) = build(
            wl = (100..130).map { item(it) },
            movies = (200..230).map { item(it) },
            series = (300..330).map { item(it, MediaType.TV) },
            random = Random(seed),
        )!!

        val results = (1..8).map { run(it) }
        results.forEach { result ->
            result.category.items.forEach { slide ->
                assertThat(slide.id % 100).isLessThan(HOME_FOR_YOU_POOL)
            }
        }
        assertThat(results.map { it.category.items.map { slide -> slide.id } }.toSet().size).isGreaterThan(1)
        assertThat(run(3).category.items.map { it.id }).isEqualTo(run(3).category.items.map { it.id })
    }

    @Test
    fun anUnknownSourceKeyMeansMix() {
        assertThat(HomeForYouSource.fromKey("popular")).isEqualTo(HomeForYouSource.POPULAR)
        assertThat(HomeForYouSource.fromKey("continue")).isEqualTo(HomeForYouSource.MIX)
        assertThat(HomeForYouSource.fromKey(null)).isEqualTo(HomeForYouSource.MIX)
    }

    @Test
    fun theStripIsTheStartRowWhenItExists() {
        val strip = build(wl = listOf(item(1), item(2)), movies = listOf(item(3)))!!.category
        val cw = com.arflix.tv.data.model.Category("continue_watching", "CW", listOf(item(1)))

        assertThat(preferredHomeStartRowIndex(listOf(strip, cw))).isEqualTo(0)
        assertThat(preferredHomeStartRowIndex(listOf(cw))).isEqualTo(0)
    }
}
