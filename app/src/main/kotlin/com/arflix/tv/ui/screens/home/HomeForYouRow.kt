package com.arflix.tv.ui.screens.home

import com.arflix.tv.data.model.Category
import com.arflix.tv.data.model.MediaItem
import kotlin.random.Random

/*
 * The TV Home "For you" billboard: a strip on top of the rows whose slides mix a few reasons to
 * press OK. It is an ordinary Home row to the focus logic, so Left/Right browses the slides, the
 * hero above shows the focused one and OK opens it; only its drawing differs (dots, no cards).
 */

internal const val HOME_FOR_YOU_ROW_ID = "home_for_you"
internal const val HOME_FOR_YOU_MAX_SLIDES = 6
internal const val HOME_FOR_YOU_MIN_SLIDES = 3
/** How many of the first watchlist / popular titles the slides are drawn from. */
internal const val HOME_FOR_YOU_POOL = 12
/** How long the billboard stays on a slide before it moves on by itself. */
internal const val HOME_FOR_YOU_AUTOSCROLL_MS = 8_000L

/** Fixed for the app's lifetime: the billboard varies from start to start, not while browsing or coming back. */
internal val homeForYouSessionSeed: Long = System.nanoTime()

/** Why a slide is shown. */
internal enum class HomeForYouKind { CONTINUE, WATCHLIST, POPULAR }

/** Which reasons the billboard draws its slides from, chosen in Settings. */
internal enum class HomeForYouSource(val key: String, val only: HomeForYouKind?) {
    MIX("mix", null),
    CONTINUE("continue", HomeForYouKind.CONTINUE),
    WATCHLIST("watchlist", HomeForYouKind.WATCHLIST),
    POPULAR("popular", HomeForYouKind.POPULAR);

    companion object {
        fun fromKey(key: String?): HomeForYouSource = entries.firstOrNull { it.key == key } ?: MIX
    }
}

/** The strip's row and, aligned with its items, the reason of each slide. */
internal data class HomeForYou(val category: Category, val kinds: List<HomeForYouKind>)

private fun MediaItem.slideKey(): String = "${mediaType.name}-$id"

private fun MediaItem.hasArtwork(): Boolean = !(backdrop ?: image).isNullOrBlank()

private fun MediaItem.isSpecialRowItem(): Boolean {
    val value = status.orEmpty()
    return value.startsWith("iptv:") || value.startsWith("collection:") ||
        value.startsWith("sports_collection:") ||
        com.arflix.tv.data.model.SportsAddonCapabilities.isSportsHomeStatus(value)
}

/**
 * Up to [HOME_FOR_YOU_MAX_SLIDES] slides, taking in turn from Continue Watching, the watchlist and
 * today's popular titles (movies and series alternating), so the first slides show one of each. A
 * title appears once, under the first reason that has it. Returns null when fewer than
 * [HOME_FOR_YOU_MIN_SLIDES] usable slides exist: a strip of one or two would add a row for nothing.
 */
internal fun buildHomeForYou(
    continueWatching: List<MediaItem>,
    watchlist: List<MediaItem>,
    popularMovies: List<MediaItem>,
    popularSeries: List<MediaItem>,
    title: String,
    source: HomeForYouSource = HomeForYouSource.MIX,
    random: Random? = null,
): HomeForYou? {
    fun usable(items: List<MediaItem>, allowWatched: Boolean): List<MediaItem> = items.filter {
        it.id > 0 && !it.isPlaceholder && it.hasArtwork() && !it.isSpecialRowItem() && (allowWatched || !it.isWatched)
    }
    // Watchlist and popular titles are drawn from the first few instead of always showing the same ones;
    // Continue Watching stays in order of recency.
    fun varied(items: List<MediaItem>): List<MediaItem> =
        if (random == null) items else items.take(HOME_FOR_YOU_POOL).shuffled(random)

    val popular = varied(usable(popularMovies, allowWatched = false))
        .zipAlternating(varied(usable(popularSeries, allowWatched = false)))
    val allSources = listOf(
        HomeForYouKind.CONTINUE to usable(continueWatching, allowWatched = true),
        HomeForYouKind.WATCHLIST to varied(usable(watchlist, allowWatched = false)),
        HomeForYouKind.POPULAR to popular,
    )

    fun build(sources: List<Pair<HomeForYouKind, List<MediaItem>>>, passes: Int): HomeForYou? {
        val pointers = IntArray(sources.size)
        val used = hashSetOf<String>()
        val slides = mutableListOf<MediaItem>()
        val kinds = mutableListOf<HomeForYouKind>()

        // In turn over the reasons: the first slide of each, then the second of each.
        repeat(passes) {
            sources.forEachIndexed { index, (kind, items) ->
                if (slides.size >= HOME_FOR_YOU_MAX_SLIDES) return@forEachIndexed
                while (pointers[index] < items.size) {
                    val candidate = items[pointers[index]++]
                    if (used.add(candidate.slideKey())) {
                        slides += candidate
                        kinds += kind
                        break
                    }
                }
            }
        }
        if (slides.size < HOME_FOR_YOU_MIN_SLIDES) return null
        return HomeForYou(Category(id = HOME_FOR_YOU_ROW_ID, title = title, items = slides), kinds)
    }

    val only = source.only
    if (only != null) {
        // A single reason with too few titles falls back to the mix instead of removing the billboard.
        build(allSources.filter { it.first == only }, HOME_FOR_YOU_MAX_SLIDES)?.let { return it }
    }
    return build(allSources, passes = 2)
}

private fun List<MediaItem>.zipAlternating(other: List<MediaItem>): List<MediaItem> {
    val out = ArrayList<MediaItem>(size + other.size)
    for (i in 0 until maxOf(size, other.size)) {
        getOrNull(i)?.let(out::add)
        other.getOrNull(i)?.let(out::add)
    }
    return out
}
