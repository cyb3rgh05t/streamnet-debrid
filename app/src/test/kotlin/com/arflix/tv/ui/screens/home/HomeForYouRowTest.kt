package com.arflix.tv.ui.screens.home

import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HomeForYouRowTest {

    private fun item(id: Int, type: MediaType = MediaType.MOVIE, backdrop: String? = "https://img/$id.jpg", watched: Boolean = false, status: String? = null) =
        MediaItem(id = id, title = "T$id", mediaType = type, backdrop = backdrop, isWatched = watched, status = status)

    private fun build(
        cw: List<MediaItem> = emptyList(),
        wl: List<MediaItem> = emptyList(),
        movies: List<MediaItem> = emptyList(),
        series: List<MediaItem> = emptyList(),
        source: HomeForYouSource = HomeForYouSource.MIX,
    ) = buildHomeForYou(cw, wl, movies, series, "For you", source)

    @Test
    fun aSingleSourceUsesOnlyThatReasonAndFillsUpToTheCap() {
        val result = build(
            cw = (1..8).map { item(it) },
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
            cw = listOf(item(1)),
            wl = listOf(item(2), item(3)),
            movies = listOf(item(4)),
            source = HomeForYouSource.CONTINUE,
        )!!

        assertThat(result.kinds.toSet()).containsExactly(
            HomeForYouKind.CONTINUE, HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR,
        )
    }

    @Test
    fun anUnknownSourceKeyMeansMix() {
        assertThat(HomeForYouSource.fromKey("popular")).isEqualTo(HomeForYouSource.POPULAR)
        assertThat(HomeForYouSource.fromKey("nonsense")).isEqualTo(HomeForYouSource.MIX)
        assertThat(HomeForYouSource.fromKey(null)).isEqualTo(HomeForYouSource.MIX)
    }

    @Test
    fun takesOneOfEachReasonFirstThenTheSecondOfEach() {
        val result = build(
            cw = listOf(item(1), item(2)),
            wl = listOf(item(3), item(4)),
            movies = listOf(item(5)),
            series = listOf(item(6, MediaType.TV)),
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(1, 3, 5, 2, 4, 6).inOrder()
        assertThat(result.kinds).containsExactly(
            HomeForYouKind.CONTINUE, HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR,
            HomeForYouKind.CONTINUE, HomeForYouKind.WATCHLIST, HomeForYouKind.POPULAR,
        ).inOrder()
        assertThat(result.category.id).isEqualTo(HOME_FOR_YOU_ROW_ID)
    }

    @Test
    fun aTitleAppearsOnceUnderTheFirstReasonAndWatchedPopularOnesAreSkipped() {
        val result = build(
            cw = listOf(item(1)),
            wl = listOf(item(1), item(2)),
            movies = listOf(item(3, watched = true), item(4)),
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(1, 2, 4).inOrder()
    }

    @Test
    fun skipsItemsWithoutArtworkPlaceholdersAndSpecialRows() {
        val result = build(
            cw = listOf(item(1, backdrop = null), item(2, status = "iptv:abc"), item(3)),
            wl = listOf(item(4), item(5)),
            movies = listOf(item(6)),
        )!!

        assertThat(result.category.items.map { it.id }).containsExactly(3, 4, 6, 5).inOrder()
    }

    @Test
    fun capsAtSixSlidesAndNeedsAtLeastThree() {
        val many = build(
            cw = (1..5).map { item(it) },
            wl = (10..15).map { item(it) },
            movies = (20..25).map { item(it) },
        )!!
        assertThat(many.category.items).hasSize(HOME_FOR_YOU_MAX_SLIDES)

        assertThat(build(cw = listOf(item(1), item(2)))).isNull()
        assertThat(build()).isNull()
    }

    @Test
    fun theStripIsTheStartRowWhenItExists() {
        val strip = build(cw = listOf(item(1)), wl = listOf(item(2)), movies = listOf(item(3)))!!.category
        val cw = com.arflix.tv.data.model.Category("continue_watching", "CW", listOf(item(1)))

        assertThat(preferredHomeStartRowIndex(listOf(strip, cw))).isEqualTo(0)
        assertThat(preferredHomeStartRowIndex(listOf(cw))).isEqualTo(0)
    }
}
