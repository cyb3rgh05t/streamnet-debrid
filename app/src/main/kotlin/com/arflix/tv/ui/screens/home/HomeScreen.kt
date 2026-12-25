@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.arflix.tv.ui.screens.home

import androidx.activity.compose.BackHandler
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.res.painterResource
import com.arflix.tv.R
import com.arflix.tv.ui.screens.tv.live.liveChannelFallbackArtwork
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.arflix.tv.ui.components.HeroMetadataBadge
import com.arflix.tv.ui.components.ArvioDialogButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.tv.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import coil.request.CachePolicy
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import android.os.SystemClock
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.ImageLoader
import coil.imageLoader
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import coil.size.Precision
import com.arflix.tv.data.model.Category
import com.arflix.tv.data.model.CatalogConfig
import com.arflix.tv.data.model.CollectionGroupKind
import com.arflix.tv.data.model.CollectionTileShape
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.model.isPortrait
import com.arflix.tv.network.OkHttpProvider
import com.arflix.tv.ui.components.FeaturedMediaCard
import com.arflix.tv.ui.components.PlaceholderCard
import com.arflix.tv.ui.components.MediaCard as ArvioMediaCard
import com.arflix.tv.ui.components.TrailerPlayer
import com.arflix.tv.ui.components.CardLayoutMode
import com.arflix.tv.ui.components.AppTopBar
import com.arflix.tv.ui.components.AppTopBarHeight
import com.arflix.tv.ui.components.AutoScrollingSynopsis
import com.arflix.tv.ui.components.MobileHeroBanner
import com.arflix.tv.ui.components.ProfileAvatarVisual
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.LocalDeviceType
import com.arflix.tv.ui.components.MediaContextMenu
import com.arflix.tv.ui.components.rememberCardLayoutMode
import com.arflix.tv.ui.components.rememberCatalogueRowLayoutMode
import com.arflix.tv.ui.components.rememberCatalogueRowLayouts
import com.arflix.tv.ui.components.Toast
import com.arflix.tv.ui.components.ToastType as ComponentToastType
import com.arflix.tv.ui.components.SidebarItem
import com.arflix.tv.ui.components.topBarFocusedItem
import com.arflix.tv.ui.components.topBarMaxIndex
import com.arflix.tv.ui.components.topBarSelectedIndex
import com.arflix.tv.ui.components.movieGenreNameRes
import com.arflix.tv.ui.components.tvGenreNameRes
import com.arflix.tv.ui.focus.arvioManualBringIntoViewBoundary
import com.arflix.tv.ui.focus.arvioDpadFocusGroup
import com.arflix.tv.ui.focus.isArvioDpadNavigationKey
import com.arflix.tv.ui.focus.rememberArvioDpadRepeatGate
import com.arflix.tv.ui.skin.ArvioFocusableSurface
import com.arflix.tv.ui.skin.ArvioSkin
import com.arflix.tv.ui.skin.rememberArvioCardShape
import com.arflix.tv.ui.skin.resolveAccentColor
import com.arflix.tv.ui.theme.AnimationConstants
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.NeutralLogoBrandGradient
import com.arflix.tv.ui.theme.logoBrandGradient
import com.arflix.tv.ui.theme.BackgroundCard
import com.arflix.tv.ui.theme.appBackgroundDark
import com.arflix.tv.ui.theme.AccentRed
import com.arflix.tv.ui.theme.PrimeBlue
import com.arflix.tv.ui.theme.PrimeGreen
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary
import com.arflix.tv.ui.theme.contrastingContentColor
import com.arflix.tv.ui.theme.BackgroundGradientCenter
import com.arflix.tv.ui.theme.BackgroundGradientEnd
import com.arflix.tv.ui.theme.BackgroundGradientStart
import com.arflix.tv.util.isInCinema
import com.arflix.tv.util.parseRatingValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import dagger.hilt.android.EntryPointAccessors
import com.arflix.tv.ui.components.TrailerPlayerEntryPoint
import kotlin.math.max
import kotlin.random.Random
import kotlin.math.min
import kotlin.math.abs
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.res.stringResource



private object HomeRegexes {
    val HTML_TAG = Regex("<[^>]*>")
    val NON_BREAKING_SPACE = Regex("[\u00A0\u2007\u202F]")
    val UNICODE_SPACE = Regex("\\p{Z}+")
    val WHITESPACE = Regex("\\s+")
}

internal fun cleanOverviewText(value: String): String {
    return value
        .replace(HomeRegexes.HTML_TAG, " ")
        .replace(HomeRegexes.NON_BREAKING_SPACE, " ")
        .replace(HomeRegexes.UNICODE_SPACE, " ")
        .replace(HomeRegexes.WHITESPACE, " ")
        .trim()
}

private fun Context.genreNames(mediaType: MediaType, genreIds: List<Int>): List<String> =
    genreIds.mapNotNull { id ->
        val resource = if (mediaType == MediaType.TV) tvGenreNameRes(id) else movieGenreNameRes(id)
        resource?.let(::getString)
    }

@Stable
private class HomeFocusState(
    initialRowIndex: Int = 0,
    initialItemIndex: Int = 0,
    initialSidebarIndex: Int = 1
) {
    var isSidebarFocused by mutableStateOf(false)
    var sidebarFocusIndex by mutableIntStateOf(initialSidebarIndex)
    var currentRowIndex by mutableIntStateOf(initialRowIndex)
    var currentItemIndex by mutableIntStateOf(initialItemIndex)
    var lastNavEventTime by mutableLongStateOf(0L)
    var userHasNavigated by mutableStateOf(false)
    // True while the D-pad focus sits on the first-start tip under the first row (not saved across navigation).
    var isTipFocused by mutableStateOf(false)
    // Per-row item indices — when pressing D-pad Down, we save the current item
    // index for the current row so pressing Up later returns to the same position.
    // Netflix preserves horizontal scroll position across rows; without this,
    // every Down press resets to item 0 which is jarring.
    // Catalog IDs remain stable while background loads insert or reorder rows.
    val rowItemIndicesByCategoryId = mutableMapOf<String, Int>()
    // Keep the exact focused title as well as its index. Catalog refreshes can
    // insert or reorder items, so the numeric index alone is not a stable anchor.
    val rowItemKeysByCategoryId = mutableMapOf<String, String>()

    companion object {
        private const val KEY_SEPARATOR = '\u0001'

        // `userHasNavigated` is saved as the 4th element (0/1). Without it,
        // returning from a Collection/Details screen caused the "preferred
        // start row" reset to fire (since the field defaulted back to false),
        // which snapped the scroll position to Trending Movies — losing the
        // user's place in Franchises or wherever they were.
        // The 5th element carries the focused item key per row: after watching
        // something, Continue Watching is reordered, so the index alone would
        // point to a different title when returning from Details.
        val Saver: androidx.compose.runtime.saveable.Saver<HomeFocusState, List<Any>> =
            androidx.compose.runtime.saveable.Saver(
                save = {
                    listOf(
                        it.currentRowIndex,
                        it.currentItemIndex,
                        it.sidebarFocusIndex,
                        if (it.userHasNavigated) 1 else 0,
                        ArrayList(
                            it.rowItemKeysByCategoryId.map { (categoryId, itemKey) ->
                                "$categoryId$KEY_SEPARATOR$itemKey"
                            }
                        )
                    )
                },
                restore = {
                    HomeFocusState(it[0] as Int, it[1] as Int, it[2] as Int).apply {
                        userHasNavigated = ((it.getOrNull(3) as? Int) ?: 0) == 1
                        (it.getOrNull(4) as? List<*>)?.forEach { entry ->
                            val text = entry as? String ?: return@forEach
                            val split = text.indexOf(KEY_SEPARATOR)
                            if (split > 0) {
                                rowItemKeysByCategoryId[text.substring(0, split)] = text.substring(split + 1)
                            }
                        }
                    }
                }
            )
    }
}

@Composable
private fun localizedCategoryTitle(category: Category): String = when (category.id) {
    "continue_watching"        -> stringResource(R.string.continue_watching)
    HomeViewModel.RECENTLY_WATCHED_MOVIES_CATEGORY_ID -> stringResource(R.string.home_recently_watched_movies)
    HomeViewModel.RECENTLY_WATCHED_SERIES_CATEGORY_ID -> stringResource(R.string.home_recently_watched_series)
    HomeViewModel.FAVORITE_TV_CATEGORY_ID -> stringResource(R.string.home_favorite_tv)
    HomeViewModel.RECENT_TV_CATEGORY_ID   -> stringResource(R.string.home_recently_watched_tv)
    "trending_movies"          -> stringResource(R.string.trending_movies)
    "trending_series"          -> stringResource(R.string.trending_series)
    "trending_tv"              -> stringResource(R.string.trending_in_shows)
    "trending_anime"           -> stringResource(R.string.trending_anime)
    "collection_row_service"   -> stringResource(R.string.services)
    "collection_row_genre"     -> stringResource(R.string.genres)
    "collection_row_movie_genre" -> stringResource(R.string.movie_genres)
    "collection_row_tv_genre"  -> stringResource(R.string.tv_genres)
    "collection_row_studio"    -> stringResource(R.string.movie_studios)
    "collection_row_network"   -> stringResource(R.string.tv_networks)
    "collection_row_decade"    -> stringResource(R.string.decades)
    "collection_row_franchise" -> stringResource(R.string.franchises)
    "collection_row_featured"  -> stringResource(R.string.featured)
    "top10_movies_today"       -> stringResource(R.string.home_top10_movies_today)
    "top10_shows_today"        -> stringResource(R.string.home_top10_shows_today)
    "just_added"               -> stringResource(R.string.home_just_added)
    "top_movies_week"          -> stringResource(R.string.home_top_movies_week)
    "new_kdramas"              -> stringResource(R.string.home_new_kdramas)
    "coming_soon"              -> stringResource(R.string.home_upcoming_movies)
    "upcoming_series"          -> stringResource(R.string.home_upcoming_series)
    else -> when (category.title) {
        "Continue Watching" -> stringResource(R.string.continue_watching)
        "Latest Movies" -> stringResource(R.string.collections_latest_movies)
        "Latest Shows" -> stringResource(R.string.collections_latest_shows)
        "Trending Movies", "Trending in Movies" -> stringResource(R.string.trending_movies)
        "Trending Shows", "Trending in Shows" -> stringResource(R.string.trending_in_shows)
        "Trending Anime", "Trending in Anime" -> stringResource(R.string.trending_anime)
        "Featured" -> stringResource(R.string.featured)
        "Services", "Streaming Services" -> stringResource(R.string.services)
        "Genres" -> stringResource(R.string.genres)
        "Movie Genres" -> stringResource(R.string.movie_genres)
        "TV Genres" -> stringResource(R.string.tv_genres)
        "Movie Studios" -> stringResource(R.string.movie_studios)
        "TV Networks" -> stringResource(R.string.tv_networks)
        "Decades" -> stringResource(R.string.decades)
        "Franchises" -> stringResource(R.string.franchises)
        else -> category.title
    }
}

private fun deduplicateHomeCategories(categories: List<Category>): List<Category> {
    if (categories.size < 2) return categories
    val byId = LinkedHashMap<String, Category>(categories.size)
    categories.forEach { category ->
        val existing = byId[category.id]
        byId[category.id] = when {
            existing == null -> category
            category.id == "continue_watching" -> chooseContinueWatchingCategory(existing, category)
            existing.items.isEmpty() && category.items.isNotEmpty() -> category
            else -> existing
        }
    }
    return byId.values.toList()
}

private fun chooseContinueWatchingCategory(first: Category, second: Category): Category {
    val firstHasRealItems = first.items.any { !it.isPlaceholder }
    val secondHasRealItems = second.items.any { !it.isPlaceholder }
    return when {
        secondHasRealItems && !firstHasRealItems -> second
        firstHasRealItems && !secondHasRealItems -> first
        second.items.size > first.items.size -> second
        else -> first
    }
}

private fun getFocusedItem(categories: List<Category>, rowIndex: Int, itemIndex: Int): MediaItem? {
    val row = categories.getOrNull(rowIndex)
    return row?.items?.getOrNull(itemIndex)
        ?: row?.items?.firstOrNull()
        ?: categories.firstOrNull()?.items?.firstOrNull()
}

private fun homeRowItemKey(item: MediaItem): String {
    val episodeSuffix = item.nextEpisode?.let { "_S${it.seasonNumber}E${it.episodeNumber}" }.orEmpty()
    return "${item.mediaType.name}-${item.id}$episodeSuffix"
}

internal fun stableHomeRowItemKeys(categoryId: String, items: List<MediaItem>): List<String> {
    val occurrences = HashMap<String, Int>()
    return items.map { item ->
        val baseKey = if (item.isPlaceholder) {
            "placeholder_${categoryId}_${item.id}"
        } else {
            homeRowItemKey(item)
        }
        val occurrence = occurrences[baseKey] ?: 0
        occurrences[baseKey] = occurrence + 1
        if (occurrence == 0) baseKey else "$baseKey#duplicate$occurrence"
    }
}

internal fun stableHomeRowKey(layout: String, categoryId: String): String =
    "${layout}_home_row_$categoryId"

internal fun shouldShowWatchedBadge(categoryId: String): Boolean = categoryId !in setOf(
    "continue_watching",
    HomeViewModel.RECENTLY_WATCHED_MOVIES_CATEGORY_ID,
    HomeViewModel.RECENTLY_WATCHED_SERIES_CATEGORY_ID,
)

internal fun shouldDisplayHomeCategory(category: Category): Boolean =
    category.id != HomeViewModel.RECENT_TV_CATEGORY_ID ||
        category.items.any { !it.isPlaceholder }

internal fun mobileHeroItems(categories: List<Category>): List<MediaItem> =
    categories
        .firstOrNull { it.id == "continue_watching" }
        ?.items
        .orEmpty()
        .filter { it.id > 0 && !it.isPlaceholder }
        .distinctBy { "${it.mediaType}_${it.id}" }
        .take(10)

internal fun resolveHomeCategoryIndex(
    categoryIds: List<String>,
    preferredCategoryId: String?,
    fallbackIndex: Int
): Int {
    if (categoryIds.isEmpty()) return 0
    val preferredIndex = preferredCategoryId?.let(categoryIds::indexOf) ?: -1
    return if (preferredIndex >= 0) {
        preferredIndex
    } else {
        fallbackIndex.coerceIn(0, categoryIds.lastIndex)
    }
}

/**
 * The row Home should focus after its rows changed. Until the user navigates, that is the start
 * row: rows that appear above the initially shown one (IPTV-only Home loads in stages) must not pull
 * focus along with the old row. Afterwards focus follows the row it was on.
 */
internal fun resolveHomeFocusRow(
    categories: List<Category>,
    userHasNavigated: Boolean,
    preferredCategoryId: String?,
    currentRowIndex: Int,
): Int {
    if (categories.isEmpty()) return 0
    if (!userHasNavigated) return preferredHomeStartRowIndex(categories)
    return resolveHomeCategoryIndex(categories.map { it.id }, preferredCategoryId, currentRowIndex)
}

internal fun resolveHomeItemIndex(
    itemKeys: List<String>,
    preferredItemKey: String?,
    fallbackIndex: Int
): Int {
    val preferredIndex = preferredItemKey?.let(itemKeys::indexOf) ?: -1
    if (preferredIndex >= 0) return preferredIndex
    // Same title, different episode suffix (e.g. Continue Watching advanced to the next episode).
    val preferredIdentity = preferredItemKey?.let(::homeRowItemIdentity)
    if (preferredIdentity != null) {
        val identityIndex = itemKeys.indexOfFirst { homeRowItemIdentity(it) == preferredIdentity }
        if (identityIndex >= 0) return identityIndex
    }
    if (itemKeys.isEmpty()) return 0
    return fallbackIndex.coerceIn(0, itemKeys.lastIndex)
}

private val homeRowEpisodeSuffix = Regex("_S\\d+E\\d+")

private fun homeRowItemIdentity(itemKey: String): String =
    itemKey.substringBefore("#duplicate").replace(homeRowEpisodeSuffix, "")

internal fun clampHomeItemIndex(items: List<MediaItem>, index: Int): Int {
    val realItemCount = items.count { !it.isPlaceholder }
    val navigableItemCount = if (realItemCount > 0) realItemCount else items.size
    return if (navigableItemCount == 0) 0 else index.coerceIn(0, navigableItemCount - 1)
}

@androidx.compose.runtime.Immutable
private data class HomeFocusedHeroSnapshot(
    val rowIndex: Int,
    val itemIndex: Int,
    val focusedItemKey: String,
    val heroItemKey: String,
    val sidebarFocused: Boolean
)

private const val HOME_BACKDROP_MAX_WIDTH_PX = 1920
private const val HOME_BACKDROP_MAX_HEIGHT_PX = 1080

@Composable
private inline fun TraceHomeComposition(name: String, content: @Composable () -> Unit) {
    androidx.tracing.Trace.beginSection(name)
    content()
    androidx.tracing.Trace.endSection()
}

internal fun homeFocusedItemLoadKey(categories: List<Category>, rowIndex: Int, itemIndex: Int): String? {
    val category = categories.getOrNull(rowIndex) ?: return null
    val item = category.items.getOrNull(itemIndex)?.takeUnless { it.isPlaceholder } ?: return null
    return "${category.id}:${homeRowItemKey(item)}"
}

internal fun preferredHomeStartRowIndex(categories: List<Category>): Int {
    val preferredCategoryIds = listOf(
        HOME_FOR_YOU_ROW_ID,
        "continue_watching",
        HomeViewModel.FAVORITE_TV_CATEGORY_ID,
    )
    preferredCategoryIds.forEach { categoryId ->
        val index = categories.indexOfFirst { category ->
            category.id == categoryId &&
                shouldDisplayHomeCategory(category) &&
                category.items.any { !it.isPlaceholder }
        }
        if (index >= 0) return index
    }
    return categories.indexOfFirst(::shouldDisplayHomeCategory).coerceAtLeast(0)
}

private fun isActionableHomeItem(item: MediaItem?): Boolean {
    return item != null &&
    item.id > 0 &&
        !item.isPlaceholder
}

internal fun isFixedLandscapeHomeCategory(categoryId: String): Boolean =
    categoryId == HomeViewModel.FAVORITE_TV_CATEGORY_ID ||
        categoryId == HomeViewModel.RECENT_TV_CATEGORY_ID

internal fun shouldPlayIptvHomeHero(
    isTouchDevice: Boolean,
    userHasNavigated: Boolean,
    suppressPlayback: Boolean,
    categoryId: String?,
): Boolean = !isTouchDevice &&
    userHasNavigated &&
    !suppressPlayback &&
    categoryId != HomeViewModel.FAVORITE_TV_CATEGORY_ID &&
    categoryId != HomeViewModel.RECENT_TV_CATEGORY_ID

internal fun canPaginateHomeCategory(categoryId: String, hasMore: Boolean): Boolean =
    hasMore && !categoryId.startsWith("collection_row_")

internal fun canExpandHomeCardToFeatured(
    categoryId: String,
    isIptvCategory: Boolean,
    usesPosterCards: Boolean,
    trailerKey: String?,
): Boolean = categoryId != "continue_watching" &&
    !isIptvCategory &&
    !usesPosterCards &&
    trailerKey != null

@androidx.compose.runtime.Immutable
private data class HomeHeroPlaybackHandles(
    val player: ExoPlayer,
    val cachedHlsFactory: HlsMediaSource.Factory,
    val uncachedHlsFactory: HlsMediaSource.Factory,
    val cachedMediaSourceFactory: DefaultMediaSourceFactory,
    val uncachedMediaSourceFactory: DefaultMediaSourceFactory
)

private object HomeHeroPreviewCache {
    @Volatile
    private var instance: SimpleCache? = null

    fun getInstance(context: Context): SimpleCache {
        return instance ?: synchronized(this) {
            instance ?: run {
                val cacheDir = java.io.File(context.applicationContext.cacheDir, "media3_home_hero_preview_cache").apply { mkdirs() }
                val evictor = LeastRecentlyUsedCacheEvictor(96L * 1024L * 1024L)
                SimpleCache(cacheDir, evictor, StandaloneDatabaseProvider(context.applicationContext)).also {
                    instance = it
                }
            }
        }
    }
}

private fun createHomeHeroPlaybackHandles(context: Context): HomeHeroPlaybackHandles {
    val heroOkHttp = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(2, 2, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .dns(OkHttpProvider.dns)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    val heroDataSourceFactory =
        OkHttpDataSource.Factory(heroOkHttp).setUserAgent("StreamNet/1.7.0 (Android TV)")
    val cachedHeroDataSourceFactory = CacheDataSource.Factory()
        .setCache(HomeHeroPreviewCache.getInstance(context))
        .setUpstreamDataSourceFactory(heroDataSourceFactory)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    val cachedHeroHlsFactory = HlsMediaSource.Factory(cachedHeroDataSourceFactory)
        .setAllowChunklessPreparation(true)
    val uncachedHeroHlsFactory = HlsMediaSource.Factory(heroDataSourceFactory)
        .setAllowChunklessPreparation(true)
    val cachedHeroDefaultFactory = DefaultMediaSourceFactory(context)
        .setDataSourceFactory(cachedHeroDataSourceFactory)
    val uncachedHeroDefaultFactory = DefaultMediaSourceFactory(context)
        .setDataSourceFactory(heroDataSourceFactory)
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(4_000, 20_000, 1_200, 2_500)
        .setTargetBufferBytes(24 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(true)
        .setBackBuffer(0, false)
        .build()
    val player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(cachedHeroDefaultFactory)
        .setLoadControl(loadControl)
        .build()
        .apply {
            playWhenReady = false
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            volume = 1f
        }
    return HomeHeroPlaybackHandles(
        player = player,
        cachedHlsFactory = cachedHeroHlsFactory,
        uncachedHlsFactory = uncachedHeroHlsFactory,
        cachedMediaSourceFactory = cachedHeroDefaultFactory,
        uncachedMediaSourceFactory = uncachedHeroDefaultFactory
    )
}

/** Last scroll velocity per list, so a key repeat continues the motion instead of restarting from rest. */
private class HomeScrollMomentum(var velocity: Float = 0f, var endedAtNanos: Long = 0L)

private val homeScrollMomentum =
    java.util.Collections.synchronizedMap(java.util.WeakHashMap<androidx.compose.foundation.lazy.LazyListState, HomeScrollMomentum>())

private const val HOME_SCROLL_MOMENTUM_WINDOW_NANOS = 140_000_000L

/**
 * Animates the list by [deltaPx] with a critically damped spring. Every D-pad repeat cancels and
 * restarts this call; a fixed-duration tween would ease in from rest each time (stop-and-go), so the
 * velocity of the interrupted motion is handed to the next one. [durationMillis] is only a speed hint
 * (shorter = stiffer spring).
 */
internal suspend fun androidx.compose.foundation.lazy.LazyListState.animateHomeScrollDelta(
    deltaPx: Float,
    durationMillis: Int,
    isRtl: Boolean = false
) {
    val targetDelta = if (isRtl) -deltaPx else deltaPx
    if (abs(targetDelta) <= 1f) return
    val stiffness = when {
        durationMillis <= 120 -> 1_600f
        durationMillis <= 150 -> 1_000f
        durationMillis <= 180 -> 850f
        else -> 700f
    }
    val momentum = homeScrollMomentum.getOrPut(this) { HomeScrollMomentum() }
    val sinceLastMotionNanos = System.nanoTime() - momentum.endedAtNanos
    val sameDirection = momentum.velocity * targetDelta > 0f
    // A critically damped spring only overshoots when the carried velocity exceeds sqrt(stiffness) * distance.
    val maxCarriedVelocity = kotlin.math.sqrt(stiffness) * abs(targetDelta)
    val initialVelocity = if (sameDirection && sinceLastMotionNanos < HOME_SCROLL_MOMENTUM_WINDOW_NANOS) {
        momentum.velocity.coerceIn(-maxCarriedVelocity, maxCarriedVelocity)
    } else {
        0f
    }
    scroll(scrollPriority = MutatePriority.PreventUserInput) {
        var previousValue = 0f
        try {
            animate(
                initialValue = 0f,
                targetValue = targetDelta,
                initialVelocity = initialVelocity,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = stiffness,
                    visibilityThreshold = 0.5f
                )
            ) { value, velocity ->
                val step = value - previousValue
                if (abs(step) > 0.01f) {
                    scrollBy(step)
                }
                previousValue = value
                momentum.velocity = velocity
                momentum.endedAtNanos = System.nanoTime()
            }
        } finally {
            if (previousValue == targetDelta) momentum.velocity = 0f
        }
    }
}



@Composable
private fun HomeBackdropCrossfade(
    backdropUrl: String?,
    backdropSize: Pair<Int, Int>,
    showAsLogo: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var displayedBackdropUrl by remember { mutableStateOf<String?>(null) }
    var displayedAsLogo by remember { mutableStateOf(false) }
    var pendingBackdropUrl by remember { mutableStateOf<String?>(null) }
    var pendingAsLogo by remember { mutableStateOf(false) }
    var pendingBackdropReady by remember { mutableStateOf(false) }
    val pendingAlpha = remember { Animatable(0f) }
    var logoGradient by remember { mutableStateOf(NeutralLogoBrandGradient) }
    var pendingLogoGradient by remember { mutableStateOf<List<Color>?>(null) }
    val logoGradientCache = remember { mutableMapOf<String, List<Color>>() }
    val (backdropWidthPx, backdropHeightPx) = backdropSize

    LaunchedEffect(backdropUrl, showAsLogo) {
        when {
            backdropUrl.isNullOrBlank() -> {
                displayedBackdropUrl = null
                displayedAsLogo = false
                pendingBackdropUrl = null
                pendingAsLogo = false
                pendingBackdropReady = false
                pendingLogoGradient = null
                pendingAlpha.snapTo(0f)
            }

            displayedBackdropUrl == null -> {
                displayedBackdropUrl = backdropUrl
                displayedAsLogo = showAsLogo
                pendingBackdropUrl = null
                pendingAsLogo = false
                pendingBackdropReady = false
                pendingLogoGradient = null
                pendingAlpha.snapTo(0f)
            }

            displayedBackdropUrl == backdropUrl && displayedAsLogo == showAsLogo -> {
                pendingBackdropUrl = null
                pendingAsLogo = false
                pendingBackdropReady = false
                pendingLogoGradient = null
                pendingAlpha.snapTo(0f)
            }

            else -> {
                pendingBackdropUrl = backdropUrl
                pendingAsLogo = showAsLogo
                pendingBackdropReady = false
                pendingLogoGradient = null
                pendingAlpha.snapTo(0f)
            }
        }
    }

    LaunchedEffect(pendingBackdropUrl, pendingBackdropReady) {
        val target = pendingBackdropUrl ?: return@LaunchedEffect
        if (!pendingBackdropReady) return@LaunchedEffect
        pendingAlpha.snapTo(0f)
        pendingAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
        displayedBackdropUrl = target
        displayedAsLogo = pendingAsLogo
        pendingLogoGradient?.let { logoGradient = it }
        pendingBackdropUrl = null
        pendingAsLogo = false
        pendingBackdropReady = false
        pendingLogoGradient = null
        pendingAlpha.snapTo(0f)
    }

    fun buildBackdropRequest(url: String): ImageRequest =
        "$url|${backdropWidthPx}x$backdropHeightPx".let { cacheKey ->
        ImageRequest.Builder(context)
            .data(url)
            .size(backdropWidthPx, backdropHeightPx)
            .precision(Precision.INEXACT)
            .allowHardware(true)
            .memoryCacheKey(cacheKey)
            .placeholderMemoryCacheKey(cacheKey)
            .crossfade(false)
            .build()
        }

    Box(modifier = modifier) {
        if (displayedAsLogo) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(logoGradient))
                    .graphicsLayer {
                        alpha = if (pendingBackdropReady) 1f - pendingAlpha.value else 1f
                    }
            )
        }
        pendingLogoGradient?.takeIf { pendingAsLogo }?.let { nextGradient ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(nextGradient))
                    .graphicsLayer { alpha = pendingAlpha.value }
            )
        }
        displayedBackdropUrl?.let { stableBackdropUrl ->
            val request = remember(stableBackdropUrl, backdropWidthPx, backdropHeightPx) {
                buildBackdropRequest(stableBackdropUrl)
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                    contentScale = if (displayedAsLogo) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { success ->
                    if (displayedAsLogo && displayedBackdropUrl == stableBackdropUrl) {
                        logoGradient = logoGradientCache.getOrPut(stableBackdropUrl) {
                            logoBrandGradient(
                                success.result.drawable,
                                allowLightBackground = true,
                            )
                        }
                    }
                },
                modifier = if (displayedAsLogo) {
                    Modifier
                        .align(Alignment.Center)
                        .offset(y = (-88).dp)
                        .fillMaxWidth(0.46f)
                        .fillMaxHeight(0.34f)
                } else {
                    Modifier.fillMaxSize()
                }
                    .graphicsLayer {
                        val baseAlpha = if (displayedAsLogo) 0.72f else 1f
                        val outgoingAlpha = if (pendingBackdropReady) 1f - pendingAlpha.value else 1f
                        alpha = baseAlpha * outgoingAlpha
                    }
            )
        }

        pendingBackdropUrl?.let { nextBackdropUrl ->
            val request = remember(nextBackdropUrl, backdropWidthPx, backdropHeightPx) {
                buildBackdropRequest(nextBackdropUrl)
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = if (pendingAsLogo) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { success ->
                    if (pendingBackdropUrl != nextBackdropUrl) return@AsyncImage
                    if (pendingAsLogo) {
                        pendingLogoGradient = logoGradientCache.getOrPut(nextBackdropUrl) {
                            logoBrandGradient(
                                success.result.drawable,
                                allowLightBackground = true,
                            )
                        }
                        logoGradient = pendingLogoGradient ?: logoGradient
                    }
                    pendingBackdropReady = true
                },
                modifier = if (pendingAsLogo) {
                    Modifier
                        .align(Alignment.Center)
                        .offset(y = (-88).dp)
                        .fillMaxWidth(0.46f)
                        .fillMaxHeight(0.34f)
                } else {
                    Modifier.fillMaxSize()
                }
                    .graphicsLayer {
                        alpha = pendingAlpha.value * if (pendingAsLogo) 0.72f else 1f
                    }
            )
        }
    }
}

/**
 * Home screen matching webapp design exactly:
 * - Large hero with logo image
 * - Single visible content row with large cards
 * - Slim sidebar on left
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = hiltViewModel(),
    preloadedCategories: List<Category> = emptyList(),
    preloadedHeroItem: MediaItem? = null,
    preloadedHeroLogoUrl: String? = null,
    preloadedLogoCache: Map<String, String> = emptyMap(),
    currentProfile: com.arflix.tv.data.model.Profile? = null,
    onNavigateToDetails: (MediaType, Int, Int?, Int?) -> Unit = { _, _, _, _ -> },
    onNavigateToCollection: (String) -> Unit = {},
    onNavigateToSearch: () -> Unit = {},
    onNavigateToWatchlist: () -> Unit = {},
    onNavigateToOffline: () -> Unit = {},
    onNavigateToTv: (channelId: String?, streamUrl: String?) -> Unit = { _, _ -> },
    onNavigateToPlayer: (MediaType, Int, String, String?, String?) -> Unit = { _, _, _, _, _ -> },
    onNavigateToSettings: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onExitApp: () -> Unit = {}
) = TraceHomeComposition("StreamNet.Home.compose") {
    val isMobile = LocalDeviceType.current.isTouchDevice()

    // Use preloaded data from StartupViewModel if available
    LaunchedEffect(preloadedCategories, preloadedHeroItem, preloadedHeroLogoUrl, preloadedLogoCache) {
        if (preloadedCategories.isNotEmpty()) {
            viewModel.setPreloadedData(
                categories = preloadedCategories,
                heroItem = preloadedHeroItem,
                heroLogoUrl = preloadedHeroLogoUrl,
                logoCache = preloadedLogoCache
            )
        }
    }
    // Lifecycle-aware: stops collecting when HomeScreen is off-screen so the
    // ViewModel's TMDB/Trakt refresh pushes don't drive recompositions behind
    // an invisible UI.
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Per-card logo reads now come from a stable snapshotStateMap so a single
    // logo arriving no longer recomposes the full home surface.
    val cardLogoUrls = viewModel.cardLogoUrls
    val profileCount = if (currentProfile != null) 1 else 0
    val usePosterCards = rememberCardLayoutMode() == CardLayoutMode.POSTER
    val lifecycleOwner = LocalLifecycleOwner.current
    var suppressSelectUntilMs by remember { mutableLongStateOf(0L) }

    val rawDisplayCategoriesBase = if (uiState.categories.isNotEmpty()) {
        uiState.categories
    } else {
        preloadedCategories
    }
    val sportsHomeRows by viewModel.sportsHomeRows.collectAsStateWithLifecycle()
    val rawDisplayCategories = remember(rawDisplayCategoriesBase, sportsHomeRows) {
        viewModel.withSportsHomeRows(rawDisplayCategoriesBase, sportsHomeRows)
    }
    val baseDisplayCategories = remember(rawDisplayCategories) {
        deduplicateHomeCategories(rawDisplayCategories).filter(::shouldDisplayHomeCategory)
    }
    // "For you" billboard on top of the rows (TV, switched on in Settings > Interface, synced per profile):
    // watchlist and today's popular titles. Its row is invisible; the hero shows the slide it is on.
    val billboardEnabled = uiState.homeBillboard
    val billboardSource = HomeForYouSource.fromKey(uiState.homeBillboardSource)
    val watchlistItems by viewModel.watchlistItems.collectAsStateWithLifecycle()
    val forYouTitle = stringResource(R.string.home_for_you)
    val forYou = remember(isMobile, billboardEnabled, billboardSource, uiState.iptvOnlyMode, baseDisplayCategories, watchlistItems, forYouTitle) {
        if (isMobile || !billboardEnabled || uiState.iptvOnlyMode) {
            null
        } else {
            fun rowItems(id: String) = baseDisplayCategories.firstOrNull { it.id == id }?.items.orEmpty()
            buildHomeForYou(
                watchlist = watchlistItems,
                popularMovies = rowItems("trending_movies"),
                popularSeries = rowItems("trending_tv"),
                title = forYouTitle,
                source = billboardSource,
                random = Random(homeForYouSessionSeed),
            )
        }
    }
    val forYouKinds = forYou?.kinds.orEmpty()
    // The slides' logos are warmed as soon as the billboard exists, so auto-advance never waits for one.
    LaunchedEffect(forYou) {
        forYou?.let { viewModel.prefetchLogosAndDetails(it.category.items) }
    }
    val displayCategories = remember(baseDisplayCategories, forYou) {
        if (forYou == null) baseDisplayCategories else listOf(forYou.category) + baseDisplayCategories
    }

    // Use rememberSaveable to persist focus position across navigation (back from details page)
    val focusState = rememberSaveable(saver = HomeFocusState.Saver) { HomeFocusState() }

    LaunchedEffect(Unit) {
        // Prevent stale select key events from previous screen from reopening details.
        suppressSelectUntilMs = SystemClock.elapsedRealtime() + 150L
        viewModel.refreshIptvHomeCatalogs()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Keep the profile-to-Home transition local-first. A forced remote
                // refresh here cancelled the cache fast path on every app launch.
                viewModel.refreshHomeDataIfStale()
                viewModel.refreshContinueWatchingOnly(force = false)
                viewModel.refreshIptvHomeCatalogs()
                // Pull the full cloud state (addons, catalogs, settings) on resume.
                // This catches any changes pushed by another device while this one
                // was backgrounded — the WebSocket may have been killed by Android,
                // so we can't rely on realtime alone. Throttled internally to avoid
                // redundant pulls on rapid activity transitions.
                viewModel.pullCloudStateOnResume()
                suppressSelectUntilMs = SystemClock.elapsedRealtime() + 150L
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    val displayHeroItem = uiState.heroItem ?: preloadedHeroItem
        ?: if (uiState.categories.isEmpty()) {
            // Only fall through to first-row hero while the ViewModel is still
            // publishing its initial categories. Once categories are populated,
            // the hero-update LaunchedEffect drives heroItem from focused cards.
            displayCategories.firstOrNull()?.items?.firstOrNull()
        } else {
            null
        }
    val displayHeroLogo = uiState.heroLogoUrl ?: preloadedHeroLogoUrl
    val displayHeroOverview = uiState.heroOverviewOverride
    val latestDisplayCategories by rememberUpdatedState(displayCategories)
    val latestDisplayHeroItem by rememberUpdatedState(displayHeroItem)

    val context = LocalContext.current
    val openSportsHomeItem: (MediaItem) -> Unit = { item ->
        viewModel.openSportsHomeItem(
            item = item,
            onNavigateToSettings = onNavigateToSettings,
            onNavigateToPlayer = onNavigateToPlayer
        )
    }
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val backdropSize = remember(configuration, density) {
        val widthPx = with(density) { configuration.screenWidthDp.dp.roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) { configuration.screenHeightDp.dp.roundToPx() }.coerceAtLeast(1)
        // Cap the decode size so 4K TVs don't decode ~33 MB backdrops that overflow
        // the TV image memory cache; the scrimmed backdrop looks identical at 1080p.
        val scale = minOf(
            1f,
            HOME_BACKDROP_MAX_WIDTH_PX.toFloat() / widthPx,
            HOME_BACKDROP_MAX_HEIGHT_PX.toFloat() / heightPx
        )
        (widthPx * scale).toInt().coerceAtLeast(1) to (heightPx * scale).toInt().coerceAtLeast(1)
    }
    val backdropGradient = remember {
        Brush.linearGradient(
            colors = listOf(
                BackgroundGradientStart,
                BackgroundGradientCenter,
                BackgroundGradientEnd
            )
        )
    }
    val contentStartPadding = if (isMobile) 16.dp else 36.dp

    val fastScrollThresholdMs = 650L
    val heroVideoIdleThresholdMs = 6_000L
    val startupEffectsDelayMs = if (isMobile) 0L else 900L
    var startupEffectsSettled by remember { mutableStateOf(isMobile) }
    var suppressHeroVideoPlayback by remember { mutableStateOf(false) }

    LaunchedEffect(isMobile) {
        if (isMobile) {
            startupEffectsSettled = true
            return@LaunchedEffect
        }
        startupEffectsSettled = false
        delay(startupEffectsDelayMs)
        startupEffectsSettled = true
    }
    val allowHomeBackgroundWork = startupEffectsSettled || focusState.userHasNavigated
    val showCinematicHomeLayer = isMobile || allowHomeBackgroundWork
    val limitRowsDuringStartup = !isMobile && !allowHomeBackgroundWork && !focusState.userHasNavigated

    LaunchedEffect(isMobile, focusState) {
        if (isMobile) {
            suppressHeroVideoPlayback = false
            return@LaunchedEffect
        }
        snapshotFlow { focusState.lastNavEventTime to focusState.isSidebarFocused }
            .distinctUntilChanged()
            .collectLatest { (anchor, sidebarFocused) ->
                if (sidebarFocused) {
                    suppressHeroVideoPlayback = true
                    return@collectLatest
                }
                if (anchor <= 0L) {
                    suppressHeroVideoPlayback = false
                    return@collectLatest
                }
                suppressHeroVideoPlayback = true
                delay(heroVideoIdleThresholdMs)
                if (focusState.lastNavEventTime == anchor && !focusState.isSidebarFocused) {
                    suppressHeroVideoPlayback = false
                }
            }
    }

    // Context menu state (Menu button only, no long-press)
    var showContextMenu by remember { mutableStateOf(false) }
    var contextMenuItem by remember { mutableStateOf<MediaItem?>(null) }
    var programDetailsItem by remember { mutableStateOf<MediaItem?>(null) }
    var contextMenuIsContinueWatching by remember { mutableStateOf(false) }
    var contextMenuIsInWatchlist by remember { mutableStateOf(false) }

    BackHandler(enabled = showContextMenu) {
        showContextMenu = false
        contextMenuItem = null
        contextMenuIsContinueWatching = false
    }

    // First-start tip: evaluated once Home has settled, so it never competes with startup work.
    val homeTip by viewModel.homeTip.collectAsStateWithLifecycle()
    LaunchedEffect(allowHomeBackgroundWork) {
        if (allowHomeBackgroundWork) viewModel.refreshHomeTip()
    }
    val visibleHomeTip = homeTip.takeIf { allowHomeBackgroundWork && !showContextMenu }
    BackHandler(enabled = visibleHomeTip != null) {
        visibleHomeTip?.let(viewModel::dismissHomeTip)
    }
    // Rendered inside the row list, under the first row.
    val tipBanner: (@Composable (isFocused: Boolean) -> Unit)? = remember(visibleHomeTip, isMobile) {
        visibleHomeTip?.let { tip ->
            { isFocused ->
                HomeTipBanner(
                    tip = tip,
                    isTouchDevice = isMobile,
                    isFocused = isFocused,
                    onDismiss = { viewModel.dismissHomeTip(tip) },
                )
            }
        }
    }

    // Preload artwork for the focused row and the next rows soon after DPAD settles.
    LaunchedEffect(allowHomeBackgroundWork) {
        if (!allowHomeBackgroundWork) return@LaunchedEffect
        val rowPreloadIdleMs = 320L
        snapshotFlow {
            Triple(
                focusState.currentRowIndex,
                focusState.currentItemIndex,
                focusState.lastNavEventTime
            ) to (focusState.isSidebarFocused to homeFocusedItemLoadKey(
                latestDisplayCategories, focusState.currentRowIndex, focusState.currentItemIndex
            ))
        }
            .distinctUntilChanged()
            .collectLatest { (position, target) ->
                val (rowIndex, itemIndex, navEventTime) = position
                val (sidebarFocused, itemKey) = target
                // The billboard row exists only in the displayed list; the stored rows start after it.
                val storedRowOffset = if (latestDisplayCategories.firstOrNull()?.id == HOME_FOR_YOU_ROW_ID) 1 else 0
                val storedRow = rowIndex - storedRowOffset
                viewModel.onFocusChanged(storedRow, itemIndex, shouldPrefetch = false)
                if (sidebarFocused || itemKey == null) return@collectLatest
                val idleForMs = if (navEventTime > 0L) {
                    SystemClock.elapsedRealtime() - navEventTime
                } else {
                    rowPreloadIdleMs
                }
                if (idleForMs < rowPreloadIdleMs) {
                    delay(rowPreloadIdleMs - idleForMs)
                }
                if (focusState.currentRowIndex != rowIndex) return@collectLatest
                if (focusState.currentItemIndex != itemIndex) return@collectLatest
                if (homeFocusedItemLoadKey(latestDisplayCategories, rowIndex, itemIndex) != itemKey) return@collectLatest
                viewModel.onFocusChanged(storedRow, itemIndex, shouldPrefetch = true)
                if (storedRow < 0) {
                    // On the billboard: its slides are not a stored row, warm their logos and details directly.
                    latestDisplayCategories.getOrNull(rowIndex)?.let { viewModel.prefetchLogosAndDetails(it.items) }
                }
                viewModel.preloadLogosForCategory(storedRow, prioritizeVisible = true)
                viewModel.preloadLogosForCategory(storedRow + 1, prioritizeVisible = false)
                viewModel.preloadLogosForCategory(storedRow + 2, prioritizeVisible = false)
            }
    }

    // Update hero based on focused item with adaptive idle delay to avoid heavy churn while scrolling
    LaunchedEffect(allowHomeBackgroundWork) {
        if (!allowHomeBackgroundWork) return@LaunchedEffect
        snapshotFlow {
            val focusedItem = latestDisplayCategories
                .getOrNull(focusState.currentRowIndex)
                ?.items
                ?.getOrNull(focusState.currentItemIndex)
            HomeFocusedHeroSnapshot(
                rowIndex = focusState.currentRowIndex,
                itemIndex = focusState.currentItemIndex,
                // Include the exact focused item key so async row updates, especially
                // Continue Watching reloads, cannot leave the hero bound to an old
                // first-row fallback while the visual focus is on another card.
                focusedItemKey = focusedItem?.let { homeRowItemKey(it) }.orEmpty(),
                // Also include the current hero key. Background home/CW refreshes can
                // republish the initial row-0 hero without changing focus indices; this
                // forces the watcher to restore the actually focused card.
                heroItemKey = latestDisplayHeroItem?.let { homeRowItemKey(it) }.orEmpty(),
                sidebarFocused = focusState.isSidebarFocused
            )
        }
            .distinctUntilChanged()
            .collectLatest { focusSnapshot ->
                val categoriesSnapshot = latestDisplayCategories
                // The billboard keeps running while the sidebar has the focus: the hero shows its slides.
                val heroFrozenBySidebar = focusState.isSidebarFocused &&
                    categoriesSnapshot.getOrNull(focusSnapshot.rowIndex)?.id != HOME_FOR_YOU_ROW_ID
                if (categoriesSnapshot.isEmpty() || heroFrozenBySidebar) return@collectLatest
                if (focusSnapshot.focusedItemKey.isBlank()) return@collectLatest
                categoriesSnapshot.getOrNull(focusSnapshot.rowIndex)
                    ?.items
                    ?.getOrNull(focusSnapshot.itemIndex)
                    ?: return@collectLatest

                val now = SystemClock.elapsedRealtime()
                val isFastScrolling = now - focusState.lastNavEventTime < fastScrollThresholdMs
                if (isFastScrolling) {
                    delay(360L)
                    if (
                        focusState.currentRowIndex != focusSnapshot.rowIndex ||
                        focusState.currentItemIndex != focusSnapshot.itemIndex ||
                        (focusState.isSidebarFocused &&
                            categoriesSnapshot.getOrNull(focusSnapshot.rowIndex)?.id != HOME_FOR_YOU_ROW_ID)
                    ) {
                        return@collectLatest
                    }
                }
                val latestFocusedItem = latestDisplayCategories
                    .getOrNull(focusSnapshot.rowIndex)
                    ?.items
                    ?.getOrNull(focusSnapshot.itemIndex)
                    ?: return@collectLatest
                if (homeRowItemKey(latestFocusedItem) != focusSnapshot.focusedItemKey) {
                    return@collectLatest
                }
                viewModel.updateHeroItem(latestFocusedItem)
            }
    }

    // Billboard auto-advance: while the billboard keeps the focus and no key is pressed, the next slide
    // follows after a few seconds (wrapping around). Any key press, a menu or leaving it restarts the wait.
    LaunchedEffect(allowHomeBackgroundWork) {
        if (!allowHomeBackgroundWork) return@LaunchedEffect
        snapshotFlow {
            val row = latestDisplayCategories.getOrNull(focusState.currentRowIndex)
            val onBillboard = row?.id == HOME_FOR_YOU_ROW_ID &&
                !focusState.isTipFocused &&
                !showContextMenu && programDetailsItem == null
            if (onBillboard) {
                Triple(focusState.currentItemIndex, focusState.lastNavEventTime, row?.items?.size ?: 0)
            } else {
                null
            }
        }
            .distinctUntilChanged()
            .collectLatest { state ->
                val (index, _, count) = state ?: return@collectLatest
                if (count < 2) return@collectLatest
                delay(HOME_FOR_YOU_AUTOSCROLL_MS)
                focusState.currentItemIndex = (index + 1) % count
            }
    }

    // Infinite row pagination: keep initial Home fast, then append as user reaches row end.
    LaunchedEffect(allowHomeBackgroundWork) {
        if (!allowHomeBackgroundWork) return@LaunchedEffect
        snapshotFlow {
            Triple(
                focusState.currentRowIndex,
                focusState.currentItemIndex,
                focusState.isSidebarFocused
            )
        }
            .distinctUntilChanged()
            .collectLatest { (rowIndex, itemIndex, sidebarFocused) ->
                if (sidebarFocused) return@collectLatest
                val category = latestDisplayCategories.getOrNull(rowIndex) ?: return@collectLatest
                viewModel.maybeLoadNextPageForCategory(category.id, itemIndex)
            }
    }

    LaunchedEffect(showContextMenu, contextMenuItem) {
        if (showContextMenu) {
            val item = contextMenuItem
            contextMenuIsInWatchlist = if (item != null) {
                viewModel.isInWatchlist(item)
            } else {
                false
            }
        } else {
            contextMenuIsInWatchlist = false
        }
    }

    // ── IPTV + service-collection hero player state ──
    val isHeroIptv = displayHeroItem != null && viewModel.isIptvItem(displayHeroItem)
    val isHeroCollection = displayHeroItem != null && viewModel.isCollectionItem(displayHeroItem)
    // Track service-collection "played once" — after the video ends we stop
    // re-spawning the player until the user focuses a *different* service.
    // Keyed on the focused collection id so re-entering the card after
    // moving elsewhere replays it.
    var collectionVideoFinishedId by remember { mutableStateOf<Int?>(null) }
    val heroVideoAllowed = !isMobile
    val serviceHeroVideoUrl = displayHeroItem
        ?.takeIf { heroVideoAllowed && isHeroCollection && collectionVideoFinishedId != it.id }
        ?.let { viewModel.getCollectionHeroVideoUrl(it) }
    val focusedHeroCategoryId = latestDisplayCategories
        .getOrNull(focusState.currentRowIndex)
        ?.id
    val heroVideoUrl = when {
        !heroVideoAllowed -> null
        // Service collection MP4s should start as soon as the card becomes the hero.
        // Keep the idle gate for heavier IPTV/live playback, but do not delay MP4 previews.
        serviceHeroVideoUrl != null -> serviceHeroVideoUrl
        isHeroIptv && shouldPlayIptvHomeHero(
            isTouchDevice = isMobile,
            userHasNavigated = focusState.userHasNavigated,
            suppressPlayback = suppressHeroVideoPlayback,
            categoryId = focusedHeroCategoryId,
        ) -> displayHeroItem?.let { viewModel.getIptvStreamUrl(it.id) }
        else -> null
    }

    var isTrailerPlaying by remember { mutableStateOf(false) }
    var trailerSuppressed by remember { mutableStateOf(false) }
    LaunchedEffect(displayHeroItem?.id) { trailerSuppressed = false }
    val heroRowIsContinueWatching = latestDisplayCategories
        .getOrNull(focusState.currentRowIndex)?.id == "continue_watching"
    val trailerOverlayAlpha = remember { Animatable(1f) }
    // Cinema mode (TV only): the trailer takes over the whole screen and the Home content fades out until a key is
    // pressed. Otherwise it plays behind the Home content in place of the backdrop.
    val trailerCinemaActive = !isMobile && !uiState.trailerInCards && uiState.trailerCinemaMode
    LaunchedEffect(isTrailerPlaying, trailerCinemaActive) {
        if (isTrailerPlaying && trailerCinemaActive) {
            trailerOverlayAlpha.animateTo(0f, tween(1500, easing = FastOutSlowInEasing))
        } else {
            trailerOverlayAlpha.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
        }
    }

    var heroPlaybackHandles by remember { mutableStateOf<HomeHeroPlaybackHandles?>(null) }
    var preparedHeroVideoUrl by remember { mutableStateOf<String?>(null) }
    var readyHeroVideoUrl by remember { mutableStateOf<String?>(null) }
    val heroExoPlayer = heroPlaybackHandles?.player
    DisposableEffect(Unit) {
        onDispose {
            heroPlaybackHandles?.player?.release()
            heroPlaybackHandles = null
            preparedHeroVideoUrl = null
            readyHeroVideoUrl = null
        }
    }

    // Service-collection video lifecycle: play once on focus, with sound,
    // then mark the card "played" so subsequent focus returns fall back to
    // the stock image. IPTV live streams bypass this (they loop naturally).
    val heroVideoFadeDurationMs = if (isMobile) 420 else 220
    val focusedCollectionId = displayHeroItem?.id?.takeIf { isHeroCollection }
    val latestFocusedCollectionId by rememberUpdatedState(focusedCollectionId)
    val latestHeroVideoUrl by rememberUpdatedState(heroVideoUrl)
    val heroVideoAlpha by animateFloatAsState(
        targetValue = if (heroVideoUrl != null && readyHeroVideoUrl == heroVideoUrl) 1f else 0f,
        animationSpec = tween(durationMillis = heroVideoFadeDurationMs),
        label = "home-hero-video-alpha"
    )
    DisposableEffect(heroExoPlayer) {
        val player = heroExoPlayer ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                latestHeroVideoUrl?.let {
                    readyHeroVideoUrl = it
                    player.volume = 1f
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_ENDED -> latestFocusedCollectionId?.let { collectionVideoFinishedId = it }
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(heroVideoUrl) {
        if (heroVideoUrl != null && heroPlaybackHandles == null) {
            heroPlaybackHandles = createHomeHeroPlaybackHandles(context)
        }
        val player = heroPlaybackHandles?.player
        if (heroVideoUrl != null) {
            val handles = heroPlaybackHandles ?: return@LaunchedEffect
            if (preparedHeroVideoUrl != heroVideoUrl) {
                readyHeroVideoUrl = null
                player?.stop()
                player?.clearMediaItems()
                val mi = androidx.media3.common.MediaItem.Builder()
                    .setUri(heroVideoUrl)
                    .setLiveConfiguration(
                        androidx.media3.common.MediaItem.LiveConfiguration.Builder()
                            .setMinPlaybackSpeed(1.0f).setMaxPlaybackSpeed(1.0f)
                            .setTargetOffsetMs(4_000).build()
                    ).build()
                val lower = heroVideoUrl.lowercase()
                if (lower.contains(".m3u8") || lower.contains("/hls") || lower.contains("format=hls")) {
                    val hlsFactory = if (isHeroCollection) handles.cachedHlsFactory else handles.uncachedHlsFactory
                    player?.setMediaSource(hlsFactory.createMediaSource(mi))
                } else {
                    val mediaSourceFactory = if (isHeroCollection) handles.cachedMediaSourceFactory else handles.uncachedMediaSourceFactory
                    player?.setMediaSource(mediaSourceFactory.createMediaSource(mi))
                }
                player?.prepare()
                preparedHeroVideoUrl = heroVideoUrl
            }
            // Service videos play once with sound and stop; IPTV live streams
            // naturally don't loop (they're live) so REPEAT_MODE_OFF is safe
            // for both paths.
            player?.repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
            if (readyHeroVideoUrl != heroVideoUrl) player?.volume = 0f
            player?.playWhenReady = true
        } else {
            readyHeroVideoUrl = null
            player?.playWhenReady = false
            player?.volume = 0f
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackgroundDark())
            .onPreviewKeyEvent { event ->
                // On TV the tip takes no focus; Back closes it before the rows see the key.
                if (!isMobile && forYou == null && visibleHomeTip != null && event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Back || event.key == Key.Escape)
                ) {
                    viewModel.dismissHomeTip(visibleHomeTip)
                    true
                } else {
                    false
                }
            }
      ) {
        val iptvHeroBackdrop by produceState<String?>(
            null,
            displayHeroItem?.id,
            displayHeroItem?.image,
            displayHeroItem?.backdrop,
            displayHeroItem?.liveProgramTitle,
            displayHeroItem?.liveProgramStartMs,
            displayHeroItem?.liveProgramEndMs,
            displayHeroItem?.liveProgramDescription,
        ) {
            value = null
            val title = displayHeroItem
                ?.takeIf(viewModel::isIptvItem)
                ?.liveProgramTitle
                ?.takeIf { it.isNotBlank() }
                ?: return@produceState
            viewModel.observeIptvProgramBackdrop(
                title,
                displayHeroItem.liveProgramStartMs,
                displayHeroItem.liveProgramEndMs,
                displayHeroItem.liveProgramDescription,
            ).collect { value = it }
        }
        val iptvHeroCategoryBackdrop = remember(displayHeroItem?.subtitle) {
            iptvHomeCategoryBackdrop(displayHeroItem?.subtitle)
        }
        val iptvHeroProgramLogo by produceState<String?>(
            null,
            displayHeroItem?.id,
            displayHeroItem?.image,
            displayHeroItem?.backdrop,
            displayHeroItem?.liveProgramTitle,
            displayHeroItem?.liveProgramStartMs,
            displayHeroItem?.liveProgramEndMs,
            displayHeroItem?.liveProgramDescription,
        ) {
            val title = displayHeroItem
                ?.takeIf(viewModel::isIptvItem)
                ?.liveProgramTitle
                ?.takeIf { it.isNotBlank() }
                ?: return@produceState
            viewModel.observeIptvProgramLogo(
                title,
                displayHeroItem.liveProgramStartMs,
                displayHeroItem.liveProgramEndMs,
                displayHeroItem.liveProgramDescription,
            ).collect { value = it }
        }
        val currentBackdrop = displayHeroItem?.let { item ->
            when {
                viewModel.isIptvItem(item) -> iptvHeroBackdrop
                    ?: iptvHeroCategoryBackdrop
                    ?: "android.resource://${context.packageName}/${R.drawable.live_tv_theatre_fanart}"
                viewModel.isCollectionItem(item) -> viewModel.getCollectionHeroImageUrl(item) ?: item.image
                else -> item.backdrop ?: item.image
            }
        }
        val showHeroAsCompanyLogo = displayHeroItem?.collectionGroup == CollectionGroupKind.STUDIO ||
            displayHeroItem?.collectionGroup == CollectionGroupKind.NETWORK
        var settledBackdrop by remember { mutableStateOf<String?>(null) }
        val latestCurrentBackdrop by rememberUpdatedState(currentBackdrop)
        LaunchedEffect(currentBackdrop, isMobile) {
            if (isMobile) {
                settledBackdrop = currentBackdrop
                return@LaunchedEffect
            }
            if (currentBackdrop.isNullOrBlank() || settledBackdrop == null) {
                settledBackdrop = currentBackdrop
                return@LaunchedEffect
            }
            if (currentBackdrop == settledBackdrop) return@LaunchedEffect

            val elapsedSinceNav = SystemClock.elapsedRealtime() - focusState.lastNavEventTime
            val settleDelayMs = (420L - elapsedSinceNav).coerceAtLeast(0L)
            if (settleDelayMs > 0L) {
                delay(settleDelayMs)
            }
            if (latestCurrentBackdrop == currentBackdrop) {
                settledBackdrop = currentBackdrop
            }
        }
        // On mobile, the hero backdrop is rendered inline inside MobileHomeRowsLayer — skip the fixed backdrop.
        // On TV, fill the entire screen with the backdrop.
        if (!isMobile) {
            val backdropModifier = Modifier.fillMaxSize()
            Box(modifier = backdropModifier) {
                if (!showCinematicHomeLayer || settledBackdrop == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = backdropGradient
                            )
                    )
                }

                if (showCinematicHomeLayer && settledBackdrop != null) {
                    HomeBackdropCrossfade(
                        backdropUrl = settledBackdrop,
                        backdropSize = backdropSize,
                        showAsLogo = showHeroAsCompanyLogo,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (heroExoPlayer != null && (heroVideoUrl != null || heroVideoAlpha > 0.01f)) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                setControllerAutoShow(false)
                                hideController()
                                isFocusable = false
                                isFocusableInTouchMode = false
                                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                                setKeepContentOnPlayerReset(true)
                                player = heroExoPlayer
                            }
                        },
                        update = { pv ->
                            pv.useController = false
                            pv.setControllerAutoShow(false)
                            pv.hideController()
                            pv.player = heroExoPlayer
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = heroVideoAlpha }
                    )
                }

                // YouTube trailer auto-play — on TV, trailer plays inside the focused card instead
                if ((isMobile || !uiState.trailerInCards) && heroVideoUrl == null && uiState.trailerAutoPlay && uiState.heroTrailerKey != null && !trailerSuppressed && !heroRowIsContinueWatching) {
                    TrailerPlayer(
                        youtubeKey = uiState.heroTrailerKey!!,
                        delayMs = uiState.trailerDelaySeconds * 1000L,
                        volume = if (uiState.trailerSoundEnabled) 1f else 0f,
                        onPlayingChanged = { playing -> isTrailerPlaying = playing },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // === SCRIM SYSTEM ===
                val bottomScrimBase = com.arflix.tv.ui.theme.scrimBaseColor()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val width = size.width
                            val height = size.height
                            val leftScrim = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to bottomScrimBase.copy(alpha = 0.95f),
                                    0.12f to bottomScrimBase.copy(alpha = 0.88f),
                                    0.22f to bottomScrimBase.copy(alpha = 0.72f),
                                    0.32f to bottomScrimBase.copy(alpha = 0.50f),
                                    0.42f to bottomScrimBase.copy(alpha = 0.30f),
                                    0.55f to bottomScrimBase.copy(alpha = 0.10f),
                                    0.65f to Color.Transparent,
                                    1.0f to Color.Transparent
                                ),
                                startX = 0f,
                                endX = width
                            )
                            val topScrim = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Black.copy(alpha = 0.7f),
                                    0.06f to Color.Black.copy(alpha = 0.45f),
                                    0.15f to Color.Black.copy(alpha = 0.15f),
                                    0.25f to Color.Transparent,
                                    1.0f to Color.Transparent
                                ),
                                startY = 0f,
                                endY = height
                            )
                            val bottomScrim = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.85f to Color.Transparent,
                                    0.92f to bottomScrimBase.copy(alpha = 0.5f),
                                    1.0f to bottomScrimBase.copy(alpha = 0.85f)
                                ),
                                startY = 0f,
                                endY = height
                            )
                            onDrawBehind {
                                drawRect(
                                    brush = leftScrim,
                                    size = Size(width * 0.66f, height)
                                )
                                drawRect(
                                    brush = topScrim,
                                    size = Size(width, height * 0.26f)
                                )
                                drawRect(
                                    brush = bottomScrim,
                                    topLeft = Offset(0f, height * 0.84f),
                                    size = Size(width, height * 0.16f)
                                )
                            }
                        }
                )
            }
        } // end if (!isMobile) backdrop

        Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = trailerOverlayAlpha.value }) {
        HomeInputLayer(
            categories = displayCategories,
            cardLogoUrls = cardLogoUrls,
            focusState = focusState,
            limitRowsDuringStartup = limitRowsDuringStartup,
            suppressSelectUntilMs = suppressSelectUntilMs,
            contentStartPadding = contentStartPadding,
            fastScrollThresholdMs = fastScrollThresholdMs,
            usePosterCards = usePosterCards,
            isContextMenuOpen = showContextMenu,
            trailerIsPlaying = isTrailerPlaying && trailerCinemaActive,
            onTrailerStop = { trailerSuppressed = true },
            isMobile = isMobile,
            focusFirstRowWhenReady = uiState.iptvOnlyMode && !uiState.iptvOnlyLoading &&
                displayCategories.any(::shouldDisplayHomeCategory),
            heroItem = displayHeroItem,
            heroOverviewOverride = displayHeroOverview,
            onPlay = {
                displayHeroItem?.let { item ->
                    if (viewModel.isSportsHomeItem(item)) {
                        openSportsHomeItem(item)
                    } else if (viewModel.isIptvItem(item)) {
                        onNavigateToTv(viewModel.getIptvChannelId(item), viewModel.getIptvStreamUrl(item.id))
                    } else if (viewModel.isCollectionItem(item)) {
                        onNavigateToCollection(item.status?.removePrefix("collection:").orEmpty())
                    } else {
                        onNavigateToDetails(item.mediaType, item.id, item.nextEpisode?.seasonNumber, item.nextEpisode?.episodeNumber)
                    }
                }
            },
            onDetails = {
                displayHeroItem?.let { item ->
                    if (viewModel.isSportsHomeItem(item)) {
                        openSportsHomeItem(item)
                    } else if (viewModel.isIptvItem(item)) {
                        onNavigateToTv(viewModel.getIptvChannelId(item), viewModel.getIptvStreamUrl(item.id))
                    } else if (viewModel.isCollectionItem(item)) {
                        onNavigateToCollection(item.status?.removePrefix("collection:").orEmpty())
                    } else {
                        onNavigateToDetails(item.mediaType, item.id, null, null)
                    }
                }
            },
            currentProfile = currentProfile,
            profileCount = profileCount,
            clockFormat = uiState.clockFormat,
            syncStatus = uiState.syncStatus,
            hasUpdateBadge = uiState.hasUpdateBadge,
            categoryHasMoreMap = uiState.categoryHasMoreMap,
            loadingCategoryIds = uiState.loadingCategoryIds,
            smoothScrolling = uiState.smoothScrolling,
            onLoadMoreCategory = { viewModel.loadNextPageForCategory(it) },
            onItemFocusedPrefetch = {},
            onMobileCategoryVisiblePosition = { categoryId, lastVisibleItemIndex ->
                viewModel.onMobileCategoryVisiblePosition(categoryId, lastVisibleItemIndex)
            },
            onNavigateToDetails = onNavigateToDetails,
            onNavigateToCollection = onNavigateToCollection,
            onNavigateToSearch = onNavigateToSearch,
            onNavigateToWatchlist = onNavigateToWatchlist,
            onNavigateToOffline = onNavigateToOffline,
            onNavigateToTv = onNavigateToTv,
            getIptvStreamUrl = { itemId -> viewModel.getIptvStreamUrl(itemId) },
            lookupIptvProgramBackdrop = viewModel::observeIptvProgramBackdrop,
            isSportsHomeItem = { item -> viewModel.isSportsHomeItem(item) },
            onSportsHomeItemClick = openSportsHomeItem,
            onNavigateToSettings = onNavigateToSettings,
            onSwitchProfile = onSwitchProfile,
            onExitApp = onExitApp,
            featuredTrailerKey = if (!isMobile && uiState.trailerInCards && uiState.trailerAutoPlay && !trailerSuppressed && !heroRowIsContinueWatching) uiState.heroTrailerKey else null,
            featuredTrailerDelayMs = uiState.trailerDelaySeconds * 1000L,
            featuredTrailerVolume = if (uiState.trailerSoundEnabled) 1f else 0f,
            tipBanner = if (forYou != null) null else tipBanner,
            onTipDismiss = { visibleHomeTip?.let(viewModel::dismissHomeTip) },
            onOpenContextMenu = { item, isContinue ->
                contextMenuItem = item
                contextMenuIsContinueWatching = isContinue
                showContextMenu = true
            }
        )
        } // end trailer-dim wrapper

        if (showCinematicHomeLayer) {
            Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = trailerOverlayAlpha.value }) {
            val focusedCategoryId = displayCategories
                .getOrNull(focusState.currentRowIndex)
                ?.id
            // A badge by the hero logo names why the billboard slide is shown. It follows the title the hero
            // shows, not the focus: the hero lags the focus, and a badge that switches earlier flickers.
            val heroSlideIndex = displayHeroItem?.let { hero ->
                forYou?.category?.items?.indexOfFirst { it.id == hero.id && it.mediaType == hero.mediaType }
            } ?: -1
            val heroIsFocusedRowItem = focusedCategoryId != HOME_FOR_YOU_ROW_ID && displayHeroItem?.let { hero ->
                displayCategories.getOrNull(focusState.currentRowIndex)?.items
                    ?.getOrNull(focusState.currentItemIndex)
                    ?.let { it.id == hero.id && it.mediaType == hero.mediaType }
            } == true
            val billboardBadge = if (heroSlideIndex >= 0 && !heroIsFocusedRowItem) {
                when (forYouKinds.getOrNull(heroSlideIndex)) {
                    HomeForYouKind.WATCHLIST -> HeroBadge(stringResource(R.string.home_for_you_badge_watchlist), Icons.Default.Bookmark)
                    HomeForYouKind.POPULAR -> HeroBadge(stringResource(R.string.home_for_you_badge_popular), Icons.Default.Whatshot)
                    null -> null
                }
            } else {
                null
            }
            val latestHero = HomeHeroLayerContent(
                item = displayHeroItem,
                logoUrl = if (isHeroIptv) iptvHeroProgramLogo else displayHeroLogo,
                overview = displayHeroOverview,
                badge = billboardBadge,
                scrollIptvFallbackTitle = isHeroIptv &&
                    focusedCategoryId == HomeViewModel.RECENT_TV_CATEGORY_ID
            )
            // The hero text (logo, metadata, overview, badge) fades out and in when another title takes over,
            // in step with the backdrop's crossfade, instead of switching in one frame.
            val heroContent = rememberCrossfadedHeroContent(latestHero) {
                (420L - (SystemClock.elapsedRealtime() - focusState.lastNavEventTime)).coerceAtLeast(0L)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = heroContent.alpha }
            ) {
            HomeHeroLayer(
                heroItem = heroContent.content.item,
                heroLogoUrl = heroContent.content.logoUrl,
                heroOverviewOverride = heroContent.content.overview,
                heroBadge = heroContent.content.badge,
                scrollIptvFallbackTitle = heroContent.content.scrollIptvFallbackTitle,
                contentStartPadding = contentStartPadding,
                isMobile = isMobile,
                showBudget = uiState.showBudget,
                showCertification = uiState.showCertification,
                autoScrollHomeOverview = uiState.autoScrollHomeOverview,
                onNavigateToDetails = onNavigateToDetails,
                onNavigateToTv = { channelId, streamUrl -> onNavigateToTv(channelId, streamUrl) },
                isIptvItem = { item -> viewModel.isIptvItem(item) },
                getIptvChannelId = { item -> viewModel.getIptvChannelId(item) },
                getIptvStreamUrl = { itemId -> viewModel.getIptvStreamUrl(itemId) }
            )
            }
            } // end trailer-dim wrapper
        }

        // Error state - show message when loading failed and no content
        if (!uiState.isLoading && displayCategories.isEmpty() && uiState.error != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(appBackgroundDark()),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.no_results),
                        style = ArflixTypography.sectionTitle,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = uiState.error ?: stringResource(R.string.home_please_check_connection),
                        style = ArflixTypography.body,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    androidx.tv.material3.Button(
                        onClick = { viewModel.refresh() }
                    ) {
                        Text(stringResource(R.string.retry))
                    }
                }
            }
        }

        if (uiState.iptvOnlyLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(50f),
                contentAlignment = Alignment.Center
            ) {
                val accent = resolveAccentColor(ArvioSkin.colors.accent)
                Row(
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                        .border(2.dp, accent, RoundedCornerShape(16.dp))
                        .padding(horizontal = 28.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        color = accent,
                        strokeWidth = 3.dp
                    )
                    Text(
                        text = stringResource(R.string.home_iptv_loading_library),
                        style = ArflixTypography.body,
                        color = TextPrimary
                    )
                }
            }
        }

        // Context menu
        contextMenuItem?.let { item ->
            val isIptvChannel = viewModel.isIptvItem(item)
            val iptvChannelId = viewModel.getIptvChannelId(item)
            val isFavoriteChannel = (displayCategories
                .firstOrNull { it.id == HomeViewModel.FAVORITE_TV_CATEGORY_ID }
                ?.items
                ?.any { favorite -> viewModel.getIptvChannelId(favorite) == iptvChannelId }) == true
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(120f)
            ) {
                MediaContextMenu(
                    isVisible = showContextMenu,
                    title = item.title,
                    isInWatchlist = contextMenuIsInWatchlist,
                    isWatched = item.isWatched,
                    isContinueWatching = contextMenuIsContinueWatching,
                    isIptvChannel = isIptvChannel,
                    isFavoriteChannel = isFavoriteChannel,
                    onPlay = {
                        if (viewModel.isSportsHomeItem(item)) {
                            openSportsHomeItem(item)
                        } else if (viewModel.isIptvItem(item)) {
                            onNavigateToTv(viewModel.getIptvChannelId(item), viewModel.getIptvStreamUrl(item.id))
                        } else {
                            onNavigateToDetails(item.mediaType, item.id, item.nextEpisode?.seasonNumber, item.nextEpisode?.episodeNumber)
                        }
                    },
                    onViewDetails = {
                        if (viewModel.isSportsHomeItem(item)) {
                            openSportsHomeItem(item)
                        } else if (viewModel.isIptvItem(item)) {
                            programDetailsItem = item
                        } else {
                            onNavigateToDetails(item.mediaType, item.id, item.nextEpisode?.seasonNumber, item.nextEpisode?.episodeNumber)
                        }
                    },
                    onToggleWatchlist = {
                        viewModel.toggleWatchlist(item)
                    },
                    onToggleWatched = {
                        viewModel.toggleWatched(item)
                    },
                    onToggleFavoriteChannel = {
                        viewModel.toggleIptvFavorite(item)
                    },
                    onRemoveFromContinueWatching = if (contextMenuIsContinueWatching) {
                        { viewModel.removeFromContinueWatching(item) }
                    } else null,
                    onDismiss = {
                        showContextMenu = false
                        contextMenuItem = null
                        contextMenuIsContinueWatching = false
                    }
                )
            }
        }

        programDetailsItem?.let { item ->
            IptvProgramDetailsDialog(
                item = item,
                lookupBackdrop = { viewModel.observeIptvProgramBackdrop(it, item.liveProgramStartMs, item.liveProgramEndMs, item.liveProgramDescription) },
                lookupLogo = { viewModel.observeIptvProgramLogo(it, item.liveProgramStartMs, item.liveProgramEndMs, item.liveProgramDescription) },
                onPlay = {
                    programDetailsItem = null
                    onNavigateToTv(viewModel.getIptvChannelId(item), viewModel.getIptvStreamUrl(item.id))
                },
                onDismiss = { programDetailsItem = null }
            )
        }


        // Toast notification
        uiState.toastMessage?.let { message ->
            Toast(
                message = message,
                type = when (uiState.toastType) {
                    ToastType.SUCCESS -> ComponentToastType.SUCCESS
                    ToastType.ERROR -> ComponentToastType.ERROR
                    ToastType.INFO -> ComponentToastType.INFO
                },
                isVisible = true,
                onDismiss = { viewModel.dismissToast() }
            )
        }

        // App Update Modal
        if (uiState.showAppUpdateDialog) {
            com.arflix.tv.ui.components.AppUpdateModal(
                status = uiState.updateStatus,
                onDownload = { viewModel.downloadAppUpdate() },
                onCancelDownload = { viewModel.cancelDownloadAppUpdate() },
                onInstall = { viewModel.installAppUpdateOrRequestPermission() },
                onDismiss = { viewModel.dismissAppUpdateDialog() },
                onIgnore = { viewModel.ignoreAppUpdate() }
            )
        }

        if (uiState.showUnknownSourcesDialog) {
            com.arflix.tv.ui.components.UnknownSourcesModal(
                onDismiss = { viewModel.dismissAppUpdateDialog() },
                onOpenSettings = { viewModel.openUnknownSourcesSettings() }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IptvProgramDetailsDialog(
    item: MediaItem,
    lookupBackdrop: (String) -> Flow<String?>,
    lookupLogo: (String) -> Flow<String?>,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isMobile = LocalDeviceType.current.isTouchDevice()
    val accent = resolveAccentColor(fallback = AccentRed)
    val dialogFocusRequester = remember { FocusRequester() }
    var focusedButton by remember(item.id) { mutableIntStateOf(1) }
    var interactionsArmed by remember(item.id) { mutableStateOf(isMobile) }
    val programTitle = item.liveProgramTitle?.takeIf { it.isNotBlank() } ?: item.title
    val programBackdrop by produceState<String?>(null, programTitle, item.liveProgramDescription, item.liveProgramStartMs) {
        lookupBackdrop(programTitle).collect { value = it }
    }
    val programLogo by produceState<String?>(null, programTitle, item.liveProgramDescription, item.liveProgramStartMs) {
        lookupLogo(programTitle).collect { value = it }
    }
    val fallbackBackdrop = remember(item.subtitle) {
        iptvHomeCategoryBackdrop(item.subtitle)
    } ?: "android.resource://${LocalContext.current.packageName}/${R.drawable.live_tv_theatre_fanart}"

    LaunchedEffect(item.id, isMobile) {
        if (!isMobile) {
            dialogFocusRequester.requestFocus()
            delay(250L)
            interactionsArmed = true
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        com.arflix.tv.util.DialogNavigationSound()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .widthIn(max = if (isMobile) 520.dp else 820.dp)
                    .fillMaxWidth(if (isMobile) 0.92f else 0.76f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(BackgroundCard)
                    .border(
                        width = 1.dp,
                        color = accent.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable(enabled = false, onClick = {})
                    .then(
                        if (isMobile) Modifier else Modifier
                            .focusRequester(dialogFocusRequester)
                            .focusable()
                            .onPreviewKeyEvent { event ->
                                if (!interactionsArmed || event.type != KeyEventType.KeyDown) {
                                    return@onPreviewKeyEvent !interactionsArmed &&
                                        event.key in setOf(Key.Enter, Key.DirectionCenter)
                                }
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        focusedButton = 0
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        focusedButton = 1
                                        true
                                    }
                                    Key.Enter, Key.DirectionCenter -> {
                                        if (focusedButton == 0) onPlay() else onDismiss()
                                        true
                                    }
                                    else -> false
                                }
                            }
                    ),
            ) {
                if (!isMobile) {
                    AsyncImage(
                        model = programBackdrop ?: fallbackBackdrop,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                    val iptvHeroScrimBase = com.arflix.tv.ui.theme.scrimBaseColor()
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0f to iptvHeroScrimBase.copy(alpha = 0.9f),
                                    0.68f to iptvHeroScrimBase.copy(alpha = 0.62f),
                                    1f to iptvHeroScrimBase.copy(alpha = 0.34f),
                                )
                            )
                            .background(
                                Brush.verticalGradient(
                                    0f to iptvHeroScrimBase.copy(alpha = 0.18f),
                                    0.72f to iptvHeroScrimBase.copy(alpha = 0.55f),
                                    1f to iptvHeroScrimBase.copy(alpha = 0.9f),
                                )
                            ),
                    )
                }
                Column(
                    modifier = Modifier.padding(
                        horizontal = if (isMobile) 24.dp else 34.dp,
                        vertical = if (isMobile) 20.dp else 30.dp,
                    ),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    IptvHeroSection(
                        item = item,
                        programLogoUrl = programLogo,
                        scrollFallbackTitle = false,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(if (isMobile) 1f else 0.68f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    ) {
                        ArvioDialogButton(
                            text = stringResource(R.string.play),
                            isFocused = isMobile || focusedButton == 0,
                            isPrimary = true,
                            modifier = Modifier.widthIn(min = 140.dp),
                            onClick = onPlay
                        )
                        ArvioDialogButton(
                            text = stringResource(R.string.close),
                            isFocused = !isMobile && focusedButton == 1,
                            modifier = Modifier.widthIn(min = 140.dp),
                            onClick = onDismiss
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroMarqueeTitle(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = ArflixTypography.heroTitle,
    color: Color = Color.White,
    maxLines: Int = 1,
    slowScroll: Boolean = false,
) {
    val marqueeText = text.ifBlank { " " }
    val scrollState = rememberScrollState()
    val shouldScroll = remember(marqueeText) { marqueeText.length > 20 }
    var marqueeActive by remember(marqueeText) { mutableStateOf(false) }
    val scrollDurationMillis = remember(scrollState.maxValue, slowScroll) {
        val millisecondsPerPixel = if (slowScroll) 55 else 18
        (scrollState.maxValue * millisecondsPerPixel).coerceIn(
            if (slowScroll) 12_000 else 4_000,
            if (slowScroll) 30_000 else 12_000,
        )
    }

    LaunchedEffect(marqueeText, shouldScroll) {
        if (!shouldScroll) {
            scrollState.scrollTo(0)
            marqueeActive = false
            return@LaunchedEffect
        }
        delay(1_500L)
        marqueeActive = true
        while (true) {
            val maxScroll = scrollState.maxValue
            if (maxScroll <= 0) {
                delay(250L)
                continue
            }
            scrollState.animateScrollTo(
                maxScroll,
                tween(durationMillis = scrollDurationMillis, easing = LinearEasing)
            )
            delay(if (slowScroll) 2_000L else 1_200L)
            scrollState.animateScrollTo(
                0,
                tween(durationMillis = scrollDurationMillis / 2, easing = LinearEasing)
            )
            delay(if (slowScroll) 1_500L else 700L)
        }
    }

    Text(
        text = marqueeText,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .horizontalScroll(scrollState, enabled = shouldScroll && marqueeActive, reverseScrolling = false)
    )
}

@Composable
private fun IptvHeroSection(
    item: MediaItem,
    programLogoUrl: String?,
    scrollFallbackTitle: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val accent = resolveAccentColor(fallback = AccentRed)
    val nowMs by produceState(System.currentTimeMillis(), item.id) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }
    val startMs = item.liveProgramStartMs
    val endMs = item.liveProgramEndMs
    val hasSchedule = startMs != null && endMs != null && endMs > startMs
    val progress = if (hasSchedule) {
        ((nowMs - startMs!!).toFloat() / (endMs!! - startMs).toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val minutesLeft = endMs
        ?.takeIf { it > nowMs }
        ?.let { ((it - nowMs + 59_999L) / 60_000L).coerceAtLeast(1L) }
    val textShadow = Shadow(
        color = Color.Black.copy(alpha = 0.9f),
        offset = Offset(0f, 2f),
        blurRadius = 8f,
    )

    Column(
        modifier = if (compact) modifier.fillMaxWidth() else modifier.width(360.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val hasProgramLogo = !programLogoUrl.isNullOrBlank()
        Box(
            modifier = Modifier.height(if (compact) 52.dp else 72.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (hasProgramLogo) {
                AsyncImage(
                    model = programLogoUrl,
                    contentDescription = item.liveProgramTitle,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier
                        .width(if (compact) 260.dp else 320.dp)
                        .height(if (compact) 52.dp else 72.dp),
                )
            } else {
                val fallbackTitle = item.liveProgramTitle?.takeIf { it.isNotBlank() } ?: item.title
                HomeHeroMarqueeTitle(
                    text = fallbackTitle,
                    style = ArflixTypography.heroTitle.copy(
                        fontSize = if (compact) 28.sp else 38.sp,
                        lineHeight = if (compact) 32.sp else 40.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.sp,
                        shadow = textShadow,
                    ),
                    color = Color.White,
                    maxLines = 1,
                    slowScroll = scrollFallbackTitle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 52.dp else 72.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.image.isNotBlank()) {
                AsyncImage(
                    model = item.image,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier
                        .height(30.dp)
                        .widthIn(min = 24.dp, max = 84.dp),
                )
            } else {
                Text(
                    text = item.title,
                    style = ArflixTypography.caption.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = textShadow,
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            item.subtitle.takeIf { it.isNotBlank() }?.let { category ->
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(accent)
                )
                Text(
                    text = com.arflix.tv.ui.components.metadataTextWithAccentSeparators(category, accent),
                    style = ArflixTypography.caption.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = textShadow,
                    ),
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (hasSchedule) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${formatIptvCardClock(startMs!!)} - ${formatIptvCardClock(endMs!!)}",
                        style = ArflixTypography.caption.copy(fontSize = 12.sp, shadow = textShadow),
                        color = Color.White.copy(alpha = 0.82f),
                    )
                    minutesLeft?.let {
                        Text(
                            text = stringResource(R.string.live_label_minutes_left, it),
                            style = ArflixTypography.caption.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                shadow = textShadow,
                            ),
                            color = accent,
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    color = accent,
                    trackColor = Color.White.copy(alpha = 0.18f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp)),
                )
            }
        }

        item.liveProgramDescription?.takeIf { it.isNotBlank() }?.let { description ->
            Text(
                text = cleanOverviewText(description).ifBlank {
                    stringResource(R.string.no_description_available)
                },
                style = ArflixTypography.body.copy(
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    shadow = textShadow,
                ),
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        item.liveNextProgramTitle?.takeIf { it.isNotBlank() }?.let { nextTitle ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.live_badge_next),
                    style = ArflixTypography.caption.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        shadow = textShadow,
                    ),
                    color = accent,
                )
                Text(
                    text = nextTitle,
                    style = ArflixTypography.caption.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        shadow = textShadow,
                    ),
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A small accent badge beside the hero logo. */
internal data class HeroBadge(val text: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HeroSection(
    item: MediaItem,
    logoUrl: String?,
    scrollIptvFallbackTitle: Boolean = false,
    overviewOverride: String? = null,
    // Hide the Budget line on the hero metadata row when false. Plumbed from
    // HomeUiState.showBudget, which is loaded from the per-profile
    // `show_budget_on_home` DataStore key and defaults to true so existing
    // users see no behavior change. Issue #72.
    showBudget: Boolean = true,
    showCertification: Boolean = true,
    autoScrollHomeOverview: Boolean = false,
    overviewMaxHeight: Dp = 72.dp,
    // A small badge at the right end of the logo row, e.g. why a billboard slide is shown;
    // badgeEndOffset pushes it past the end padding the caller keeps free for the artwork.
    badge: HeroBadge? = null,
    badgeEndOffset: Dp = 0.dp,
    modifier: Modifier = Modifier,
    measurementOnly: Boolean = false
) {
    if (item.status?.startsWith("iptv:") == true) {
        IptvHeroSection(
            item = item,
            programLogoUrl = logoUrl,
            scrollFallbackTitle = scrollIptvFallbackTitle,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val metadataLogoImageLoader = context.imageLoader
    val density = LocalDensity.current
    val logoSize = remember(density) {
        val widthPx = with(density) { 320.dp.roundToPx() }
        val heightPx = with(density) { 72.dp.roundToPx() }
        widthPx.coerceAtLeast(1) to heightPx.coerceAtLeast(1)
    }

    // === PREMIUM LAYERED TEXT SHADOWS ===
    // Multiple shadows create depth and ensure readability on any background
    val textShadowPrimary = Shadow(
        color = Color.Black.copy(alpha = 0.9f),
        offset = Offset(0f, 2f),
        blurRadius = 8f  // Soft spread shadow
    )
    val textShadowSecondary = Shadow(
        color = Color.Black.copy(alpha = 0.7f),
        offset = Offset(1f, 3f),
        blurRadius = 4f  // Medium shadow
    )
    // Use primary shadow for text (Compose only supports one shadow per text)
    // But the frosted pill provides additional protection
    val textShadow = textShadowPrimary
    val heroTextWidth = 360.dp
    // A logo that is still being fetched leaves the title text out: the text only appears for a title that
    // has no logo (after a short wait) or whose logo failed, so the logo does not replace flashing text.
    var failedLogoUrl by remember(item.mediaType, item.id) { mutableStateOf<String?>(null) }
    var titleFallbackAllowed by remember(item.mediaType, item.id) { mutableStateOf(false) }
    LaunchedEffect(item.mediaType, item.id) {
        delay(400L)
        titleFallbackAllowed = true
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Bottom
    ) {
        // Performance: Instant logo transition, no animation overhead
        key(logoUrl, item.id) {
            val currentLogoUrl = logoUrl
            val currentItem = item
            val configuration = LocalConfiguration.current
            val showInCinema = remember(currentItem.releaseDate, currentItem.mediaType) {
                isInCinema(currentItem)
            }
            val inCinemaColor = Color(0xFF8AD5FF)
            Row(
                modifier = if (badge != null) Modifier.fillMaxWidth() else Modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier.height(72.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (measurementOnly) {
                        Spacer(modifier = Modifier.height(72.dp).width(320.dp))
                    } else if (currentLogoUrl != null) {
                        val (logoWidthPx, logoHeightPx) = logoSize
                        val request = remember(currentLogoUrl, logoWidthPx, logoHeightPx) {
                            val cacheKey = "$currentLogoUrl|${logoWidthPx}x$logoHeightPx"
                            ImageRequest.Builder(context)
                                .data(currentLogoUrl)
                                .bitmapConfig(Bitmap.Config.ARGB_8888)
                                .allowRgb565(false)
                                .size(logoWidthPx, logoHeightPx)
                                .precision(Precision.INEXACT)
                                .allowHardware(true)
                                .memoryCacheKey(cacheKey)
                                .placeholderMemoryCacheKey(cacheKey)
                                .crossfade(220)
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = currentItem.title,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            onError = { failedLogoUrl = currentLogoUrl },
                            modifier = Modifier
                                .height(72.dp)
                                .width(320.dp)
                        )
                    }
                    val logoFailed = currentLogoUrl != null && failedLogoUrl == currentLogoUrl
                    if (!measurementOnly && ((currentLogoUrl == null && titleFallbackAllowed) || logoFailed)) {
                        // Fallback to title text with a single-line marquee for long names.
                        val fallbackTitle = currentItem.title.uppercase()
                        HomeHeroMarqueeTitle(
                            text = fallbackTitle,
                            style = ArflixTypography.heroTitle.copy(
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 2.sp,
                                shadow = textShadow
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = Modifier
                                .width(heroTextWidth)
                                .height(72.dp)
                        )
                    }
                }

                if (showInCinema) {
                    Box(
                        modifier = Modifier
                            .background(inCinemaColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.in_cinema),
                            style = ArflixTypography.caption.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.Black
                        )
                    }
                }

                // Far right of the logo row, level with the billboard's position pill above the rows.
                if (!measurementOnly && badge != null) {
                    Spacer(modifier = Modifier.weight(1f))
                    val badgeAccent = resolveAccentColor(ArvioSkin.colors.accent)
                    val badgeShape = RoundedCornerShape(50)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .offset(x = badgeEndOffset)
                            .background(Color.Black.copy(alpha = 0.55f), badgeShape)
                            .background(badgeAccent.copy(alpha = 0.16f), badgeShape)
                            .border(width = 1.5.dp, color = badgeAccent, shape = badgeShape)
                            .padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp)
                    ) {
                        Icon(
                            imageVector = badge.icon,
                            contentDescription = null,
                            tint = badgeAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = badge.text.uppercase(),
                            style = ArflixTypography.caption.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.2.sp
                            ),
                            color = badgeAccent
                        )
                    }
                }
            }
        }

                Spacer(modifier = Modifier.height(4.dp))

        // Performance: Use key instead of AnimatedContent for faster transitions
        key(item.id) {
            val currentItem = item
            val isIptvHero = currentItem.status?.startsWith("iptv:") == true
            Column {
                if (isIptvHero) {
                    // IPTV hero: LIVE badge + channel group
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .background(AccentRed, RoundedCornerShape(4.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.live).uppercase(),
                                style = ArflixTypography.caption.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black
                                ),
                                color = Color.White
                            )
                        }
                        if (currentItem.subtitle.isNotBlank()) {
                            Text(
                                text = currentItem.subtitle,
                                style = ArflixTypography.caption.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    shadow = textShadow
                                ),
                                color = Color.White
                            )
                        }
                    }
                } else {
                    // Get actual genre names from genre IDs (memoized to avoid list allocations per recomposition)
                    val genreNames = context.genreNames(currentItem.mediaType, currentItem.genreIds)
                    // The first badge row stays on one line: with two genres that don't fit next to
                    // the date and runtime, only the first genre is shown.
                    var visibleGenreCount by remember(currentItem.mediaType, currentItem.genreIds) { mutableIntStateOf(2) }
                    val genreText = genreNames
                        .take(visibleGenreCount)
                        .joinToString(" / ")
                    val displayDate = currentItem.releaseDate?.takeIf { it.isNotEmpty() } ?: currentItem.year
                    val hasDuration = currentItem.duration.isNotEmpty() && currentItem.duration != "0m"
                    val hasGenre = genreText.isNotEmpty()
                    val primaryNetworkLogo = currentItem.primaryNetworkLogo?.takeIf { it.isNotBlank() }
                    val budgetText = remember(currentItem.mediaType, currentItem.budget) {
                        val budgetValue = currentItem.budget
                        if (currentItem.mediaType == MediaType.MOVIE && budgetValue != null && budgetValue > 0L) {
                            formatBudgetCompact(budgetValue)
                        } else {
                            null
                        }
                    }
                    val rating = imdbRatingFor(currentItem)
                    val ratingValue = parseRatingValue(rating)
                    val hasRatingMetadata = ratingValue > 0f
                    val hasBudgetMetadata = showBudget && !budgetText.isNullOrBlank()
                    val certificationText = currentItem.certification
                        ?.takeIf { showCertification && it.isNotBlank() }
                    val hasCertificationMetadata = certificationText != null
                    val hasSecondaryMetadata = primaryNetworkLogo != null ||
                        hasRatingMetadata ||
                        hasCertificationMetadata ||
                        hasBudgetMetadata

                    Column(
                        modifier = Modifier.width(heroTextWidth),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (hasGenre) {
                                HeroMetadataBadge(
                                    text = genreText,
                                    modifier = Modifier.weight(1f, fill = false),
                                    onTextLayout = { layout ->
                                        if (layout.lineCount > 0 && layout.isLineEllipsized(0) && visibleGenreCount > 1) {
                                            visibleGenreCount = 1
                                        }
                                    }
                                )
                            }

                            if (displayDate.isNotEmpty()) {
                                HeroMetadataBadge(displayDate)
                            }

                            if (hasDuration) {
                                HeroMetadataBadge(currentItem.duration)
                            }
                        }

                        if (hasSecondaryMetadata) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (primaryNetworkLogo != null) {
                                    val networkLogoRequest = remember(primaryNetworkLogo, context) {
                                        ImageRequest.Builder(context)
                                            .data(primaryNetworkLogo)
                                            .bitmapConfig(Bitmap.Config.ARGB_8888)
                                            .allowRgb565(false)
                                            .build()
                                    }
                                    if (measurementOnly) {
                                        Spacer(modifier = Modifier.height(16.dp).width(58.dp))
                                    } else AsyncImage(
                                        model = networkLogoRequest,
                                        imageLoader = metadataLogoImageLoader,
                                        contentDescription = stringResource(R.string.home_cd_primary_provider),
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .height(16.dp)
                                            .width(58.dp)
                                            .align(Alignment.CenterVertically)
                                    )

                                    if (hasRatingMetadata) {
                                        Text(
                                            text = "|",
                                            style = ArflixTypography.caption.copy(
                                                fontSize = 12.sp,
                                                shadow = textShadow
                                            ),
                                            color = resolveAccentColor(ArvioSkin.colors.accent),
                                            modifier = Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                }

                                if (hasRatingMetadata) {
                                    Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                                        ImdbSvgRatingBadge(
                                            rating = rating,
                                            imageLoader = metadataLogoImageLoader,
                                            ratingFontSize = 13,
                                            logoWidth = 36.dp,
                                            logoHeight = 15.dp,
                                            badgeNumber = true,
                                            textShadow = textShadow
                                        )
                                    }
                                }

                                if (hasCertificationMetadata) {
                                    HeroMetadataBadge(certificationText)
                                }

                                if (hasBudgetMetadata) {
                                    HeroMetadataBadge("${stringResource(R.string.budget)} $budgetText")
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Overview text (EPG data for IPTV, synopsis for movies/shows)
                val displayOverview = remember(overviewOverride, currentItem.overview) {
                    cleanOverviewText(overviewOverride.orEmpty()).ifBlank {
                        cleanOverviewText(currentItem.overview)
                    }
                }

                if (measurementOnly || displayOverview.isBlank()) {
                    Spacer(modifier = Modifier.width(360.dp).height(overviewMaxHeight))
                } else AutoScrollingSynopsis(
                    text = displayOverview,
                    autoScroll = autoScrollHomeOverview,
                    maxLines = 4,
                    style = ArflixTypography.body.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        lineHeight = 16.sp,
                        shadow = textShadow
                    ),
                    color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier
                        .width(360.dp)
                        .height(overviewMaxHeight)
                )
            }
        }
    }
}

private fun formatBudgetCompact(budget: Long): String {
    return when {
        budget >= 1_000_000_000 -> "$${budget / 1_000_000_000.0}B"
        budget >= 1_000_000 -> "$${budget / 1_000_000}M"
        budget >= 1_000 -> "$${budget / 1_000}K"
        else -> "$$budget"
    }
}

private fun imdbRatingFor(item: MediaItem): String {
    val imdbValue = parseRatingValue(item.imdbRating)
    return if (imdbValue > 0f) item.imdbRating else ""
}

@Composable
private fun TopRankRibbon(
    rank: Int,
    isFocused: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val clamped = rank.coerceIn(1, 10)
    val resId = when (clamped) {
        1 -> R.drawable.rank_banner_01
        2 -> R.drawable.rank_banner_02
        3 -> R.drawable.rank_banner_03
        4 -> R.drawable.rank_banner_04
        5 -> R.drawable.rank_banner_05
        6 -> R.drawable.rank_banner_06
        7 -> R.drawable.rank_banner_07
        8 -> R.drawable.rank_banner_08
        9 -> R.drawable.rank_banner_09
        else -> R.drawable.rank_banner_10
    }
    val width = if (compact) 30.dp else 38.dp
    val context = LocalContext.current
    val density = LocalDensity.current
    // Decode only the pixels we'll actually draw — the source PNGs are 3334×3334 but
    // the ribbon is displayed at 30–38dp. Full-size decode was ~44 MB per card × 10 cards.
    val targetPx = remember(compact, density) {
        with(density) { (if (compact) 60.dp else 76.dp).roundToPx() }
    }

    AsyncImage(
        model = ImageRequest.Builder(context)
            .data(resId)
            .size(targetPx, targetPx)
            .allowHardware(true)
            .build(),
        contentDescription = stringResource(R.string.home_cd_rank, clamped),
        contentScale = ContentScale.Fit,
        modifier = modifier
            .width(width)
            .alpha(if (isFocused) 1f else 0.97f)
    )
}

/** What the TV hero layer shows: the title, its logo and overview, and the billboard's reason badge. */
private data class HomeHeroLayerContent(
    val item: MediaItem?,
    val logoUrl: String?,
    val overview: String?,
    val badge: HeroBadge?,
    val scrollIptvFallbackTitle: Boolean
)

private class CrossfadedHeroContent(
    val content: HomeHeroLayerContent,
    private val alphaAnimation: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>
) {
    /** Read inside a graphicsLayer block, so the fade never recomposes the hero. */
    val alpha: Float get() = alphaAnimation.value
}

/**
 * Keeps showing the previous title's hero text while it fades out, then the new one while it fades in.
 * Changes that belong to the shown title (its logo or overview arriving) apply at once, without a fade.
 */
@Composable
private fun rememberCrossfadedHeroContent(
    latest: HomeHeroLayerContent,
    // How long the backdrop still waits for the focus to settle; the text waits the same, so both change together.
    settleDelayMs: () -> Long
): CrossfadedHeroContent {
    val alpha = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(latest) }
    val latestState = rememberUpdatedState(latest)
    val settleDelayState = rememberUpdatedState(settleDelayMs)
    val latestId = latest.item?.id
    LaunchedEffect(latest) {
        if (shown.item?.id == latest.item?.id) shown = latest
    }
    LaunchedEffect(latestId) {
        if (shown.item?.id != latestId) {
            // Nothing visible yet: show the first title without waiting for a fade-out.
            if (shown.item != null) {
                alpha.animateTo(0f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
                val wait = settleDelayState.value()
                if (wait > 0L) delay(wait)
            }
            shown = latestState.value
        }
        alpha.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }
    val content = if (shown.item?.id == latestId) latest else shown
    return CrossfadedHeroContent(content, alpha)
}

@Composable
private fun HomeHeroLayer(
    heroItem: MediaItem?,
    heroLogoUrl: String?,
    heroOverviewOverride: String?,
    heroBadge: HeroBadge? = null,
    scrollIptvFallbackTitle: Boolean = false,
    contentStartPadding: androidx.compose.ui.unit.Dp,
    isMobile: Boolean = false,
    showBudget: Boolean = true,
    showCertification: Boolean = true,
    autoScrollHomeOverview: Boolean = false,
    onNavigateToDetails: (MediaType, Int, Int?, Int?) -> Unit = { _, _, _, _ -> },
    onNavigateToTv: (channelId: String?, streamUrl: String?) -> Unit = { _, _ -> },
    isIptvItem: (MediaItem) -> Boolean = { false },
    getIptvChannelId: (MediaItem) -> String? = { null },
    getIptvStreamUrl: (Int) -> String? = { null }
) {
    if (isMobile) {
        // Mobile hero is rendered inline inside MobileHomeRowsLayer's LazyColumn — no fixed overlay needed.
    } else {
        // TV hero: full-screen overlay with clearlogo
        val uiScale = com.arflix.tv.util.LocalTvUiScaleFactor.current

        SubcomposeLayout(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(3f)
        ) { constraints ->
            val viewportHeightDp = constraints.maxHeight.toDp().value
            val rowsViewportHeightDp = com.arflix.tv.ui.components.resolveTvHomeRowsViewportHeight(
                contentHeightDp = (viewportHeightDp - 24f).coerceAtLeast(0f),
                uiScale = uiScale,
            )
            val item = heroItem
            val isCollection = item?.status.orEmpty().startsWith("collection:")
            val isGenreCollection = item?.collectionGroup == CollectionGroupKind.GENRE ||
                item?.collectionGroup == CollectionGroupKind.MOVIE_GENRE ||
                item?.collectionGroup == CollectionGroupKind.TV_GENRE
            val hasHeroContent = item != null && (!isCollection || isGenreCollection)
            val modifier = Modifier.padding(start = contentStartPadding, end = 400.dp)
            val heroContent = if (hasHeroContent) {
                val metadataMeasure = subcompose("homeHeroMeasure") {
                    val contentModifier = Modifier
                        .padding(start = contentStartPadding, end = 400.dp)
                    when {
                        !isCollection -> HeroSection(
                            item = item!!,
                            logoUrl = heroLogoUrl,
                            overviewOverride = heroOverviewOverride,
                            showBudget = showBudget,
                            showCertification = showCertification,
                            autoScrollHomeOverview = autoScrollHomeOverview,
                            overviewMaxHeight = 72.dp,
                            measurementOnly = true,
                            scrollIptvFallbackTitle = scrollIptvFallbackTitle,
                            modifier = contentModifier
                        )
                        isGenreCollection -> HomeHeroMarqueeTitle(
                            text = item!!.title.uppercase(),
                            style = ArflixTypography.heroTitle.copy(
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Black,
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.95f),
                                    offset = Offset(0f, 2f),
                                    blurRadius = 10f
                                )
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = contentModifier
                                .width(420.dp)
                                .height(72.dp)
                        )
                    }
                }.single().measure(
                    constraints.copy(
                        minWidth = 0,
                        minHeight = 0,
                    )
                )
                val fittedOverviewHeight = com.arflix.tv.ui.components.resolveTvHomeHeroOverviewHeight(
                    viewportHeightDp = viewportHeightDp,
                    measuredHeroHeightDp = metadataMeasure.height.toDp().value,
                    overviewHeightDp = 72f,
                    rowsViewportHeightDp = rowsViewportHeightDp,
                    topBarInsetDp = AppTopBarHeight.value,
                ).dp
                subcompose("homeHero") {
                    when {
                        !isCollection -> HeroSection(
                            item = item!!,
                            logoUrl = heroLogoUrl,
                            overviewOverride = heroOverviewOverride,
                            showBudget = showBudget,
                            showCertification = showCertification,
                            autoScrollHomeOverview = autoScrollHomeOverview,
                            overviewMaxHeight = fittedOverviewHeight,
                            scrollIptvFallbackTitle = scrollIptvFallbackTitle,
                            badge = heroBadge,
                            badgeEndOffset = 352.dp,
                            modifier = modifier,
                        )
                        isGenreCollection -> HomeHeroMarqueeTitle(
                            text = item!!.title.uppercase(),
                            style = ArflixTypography.heroTitle.copy(
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Black,
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.95f),
                                    offset = Offset(0f, 2f),
                                    blurRadius = 10f
                                )
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = modifier
                                .width(420.dp)
                                .height(72.dp)
                        )
                    }
                }.single().measure(
                    constraints.copy(minWidth = 0, minHeight = 0)
                )
            } else {
                null
            }
            val rowsGapDp = 16f
            val heroBottomPadding = rowsViewportHeightDp + rowsGapDp
            val heroTop = heroContent?.let {
                com.arflix.tv.ui.components.resolveTvHomeHeroTop(
                    viewportHeightDp = constraints.maxHeight.toDp().value,
                    heroHeightDp = it.height.toDp().value,
                    bottomPaddingDp = heroBottomPadding,
                    topBarInsetDp = AppTopBarHeight.value,
                ).dp.roundToPx()
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                heroContent?.placeRelative(0, heroTop ?: 0)
            }
        }
    }
}

/** Compact mobile hero overlay with gradient, title, metadata, description, and action buttons. */
@Composable
private fun MobileHeroOverlay(
    item: MediaItem,
    overviewOverride: String?,
    contentStartPadding: androidx.compose.ui.unit.Dp,
    onPlay: () -> Unit,
    onDetails: () -> Unit
) {
    val context = LocalContext.current
    val metadataLogoImageLoader = context.imageLoader
    val mobileHeroGradient = remember {
        Brush.verticalGradient(
            listOf(
                Color.Transparent,
                Color.Transparent,
                Color.Black.copy(alpha = 0.7f),
                Color.Black.copy(alpha = 0.95f)
            )
        )
    }

    val textShadow = Shadow(
        color = Color.Black.copy(alpha = 0.9f),
        offset = Offset(0f, 2f),
        blurRadius = 8f
    )

    val genreText = context.genreNames(item.mediaType, item.genreIds).take(2).joinToString(" | ")
    val year = item.releaseDate?.take(4)?.takeIf { it.isNotEmpty() } ?: item.year
    val rating = imdbRatingFor(item)
    val ratingValue = parseRatingValue(rating)
    val hasMetadata = genreText.isNotEmpty() || year.isNotEmpty() || ratingValue > 0f

    val displayOverview = remember(overviewOverride, item.overview) {
        cleanOverviewText(overviewOverride.orEmpty()).ifBlank {
            cleanOverviewText(item.overview)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.42f)
            .zIndex(3f)
    ) {
        // Bottom gradient over the backdrop
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.6f)
                .align(Alignment.BottomCenter)
                .background(mobileHeroGradient)
        )

        // Content at the bottom
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = contentStartPadding, end = contentStartPadding, bottom = 12.dp)
        ) {
            // Title
            Text(
                text = item.title,
                style = ArflixTypography.heroTitle.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = textShadow
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (hasMetadata) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (genreText.isNotEmpty()) {
                        Text(
                            text = com.arflix.tv.ui.components.metadataTextWithAccentSeparators(
                                genreText, resolveAccentColor(ArvioSkin.colors.accent)
                            ),
                            style = ArflixTypography.caption.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                shadow = textShadow
                            ),
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (year.isNotEmpty()) {
                        if (genreText.isNotEmpty()) {
                            Text(
                                text = "|",
                                style = ArflixTypography.caption.copy(fontSize = 12.sp, shadow = textShadow),
                                color = resolveAccentColor(ArvioSkin.colors.accent)
                            )
                        }
                        Text(
                            text = year,
                            style = ArflixTypography.caption.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                shadow = textShadow
                            ),
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1
                        )
                    }
                    if (ratingValue > 0f) {
                        if (genreText.isNotEmpty() || year.isNotEmpty()) {
                            Text(
                                text = "|",
                                style = ArflixTypography.caption.copy(fontSize = 12.sp, shadow = textShadow),
                                color = resolveAccentColor(ArvioSkin.colors.accent)
                            )
                        }
                        ImdbSvgRatingBadge(
                            rating = rating,
                            imageLoader = metadataLogoImageLoader,
                            ratingFontSize = 12,
                            logoWidth = 32.dp,
                            logoHeight = 13.dp,
                            textShadow = textShadow
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            if (displayOverview.isBlank()) {
                Spacer(modifier = Modifier.fillMaxWidth().height(32.dp))
            } else AutoScrollingSynopsis(
                text = displayOverview,
                style = ArflixTypography.body.copy(
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    shadow = textShadow
                ),
                color = Color.White.copy(alpha = 0.75f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Action buttons
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Play button
                Box(
                    modifier = Modifier
                        .background(AccentRed, RoundedCornerShape(8.dp))
                        .clickable(onClick = onPlay)
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.play),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.play),
                            style = ArflixTypography.caption.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                    }
                }

                // Details button
                Box(
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
                        .clickable(onClick = onDetails)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = stringResource(R.string.details),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.details),
                            style = ArflixTypography.caption.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

/** Netflix-style mobile hero carousel: card-based banner pager with profile/search overlay. */
@Composable
private fun MobileHomeHeader(
    currentProfile: com.arflix.tv.data.model.Profile?,
    onNavigateToSearch: () -> Unit,
    onSwitchProfile: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 26.dp, end = 26.dp, top = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (currentProfile != null) {
            val context = LocalContext.current
            val lockState = com.arflix.tv.ui.components.LocalCloudLockState.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { onSwitchProfile() }
                ) {
                    ProfileAvatarVisual(
                        profile = currentProfile,
                        letterFontSize = 15.sp,
                        iconPadding = 5.dp
                    )
                }
                // A tap tells what the lock means (the colour alone is easy to misread).
                com.arflix.tv.ui.components.CloudLockBadge(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .clip(CircleShape)
                        .clickable {
                            com.arflix.tv.ui.components.AppToastBus.show(
                                context.getString(com.arflix.tv.ui.components.cloudLockDescriptionRes(lockState))
                            )
                        }
                        .padding(6.dp),
                    state = lockState,
                )
            }
        } else {
            Spacer(modifier = Modifier.size(38.dp))
        }
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = stringResource(R.string.search),
            tint = Color.White,
            modifier = Modifier
                .size(26.dp)
                .clickable { onNavigateToSearch() }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MobileHeroCarousel(
    categories: List<Category>,
    cardLogoUrls: Map<String, String> = emptyMap(),
    currentProfile: com.arflix.tv.data.model.Profile? = null,
    onNavigateToSearch: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onNavigateToDetails: (MediaType, Int, Int?, Int?) -> Unit
) {
    val context = LocalContext.current
    val isTablet = LocalDeviceType.current == DeviceType.TABLET
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    val heroAspectRatio = if (isLandscape) 2.9f else if (isTablet) 2.5f else 3f / 4f
    val tabletHeroMaxHeight = if (isLandscape || isTablet) {
        val heightFraction = if (isLandscape) 0.40f else 0.42f
        (configuration.screenHeightDp * heightFraction).dp.coerceIn(220.dp, if (isLandscape) 300.dp else 340.dp)
    } else {
        Dp.Unspecified
    }
    val pagerHorizontalPadding = if (isLandscape) 132.dp else if (isTablet) 180.dp else 64.dp
    val pagerPageSpacing = if (isTablet) 24.dp else 18.dp

    val heroItems = remember(categories) { mobileHeroItems(categories) }

    if (heroItems.isEmpty()) {
        MobileHomeHeader(
            currentProfile = currentProfile,
            onNavigateToSearch = onNavigateToSearch,
            onSwitchProfile = onSwitchProfile,
        )
        return
    }

    // Circular paging: use a large virtual page count that's a multiple of heroItems.size
    // so page % heroItems.size always maps correctly and starts at item[0].
    val virtualPageCount = heroItems.size * 1000
    val initialPage = heroItems.size * 500
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { virtualPageCount }
    )

    // Restart the 10s countdown whenever the pager settles on a new page,
    // whether from a user swipe or the previous auto-advance. This gives
    // the user a full 10s after any manual interaction before the next advance.
    LaunchedEffect(pagerState.settledPage, heroItems.size) {
        if (heroItems.size <= 1) return@LaunchedEffect
        delay(10000L)
        pagerState.animateScrollToPage(
            pagerState.currentPage + 1,
            animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing)
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        MobileHomeHeader(
            currentProfile = currentProfile,
            onNavigateToSearch = onNavigateToSearch,
            onSwitchProfile = onSwitchProfile,
        )

        // Banner card pager — circular, peeks at adjacent cards on both sides
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = pagerHorizontalPadding),
            pageSpacing = pagerPageSpacing,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val item = heroItems[page % heroItems.size]
            val genres = context.genreNames(item.mediaType, item.genreIds).take(3)
            val releaseLabel = remember(item.id, item.releaseDate, item.year) {
                val rd = item.releaseDate
                if (!rd.isNullOrBlank()) {
                    runCatching {
                        val parsed = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).parse(rd)
                        parsed?.let { releaseDate ->
                            val today = java.util.Calendar.getInstance().apply {
                                set(java.util.Calendar.HOUR_OF_DAY, 0)
                                set(java.util.Calendar.MINUTE, 0)
                                set(java.util.Calendar.SECOND, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }.time
                            if (releaseDate.after(today)) {
                                java.text.SimpleDateFormat("d. MMM yyyy", java.util.Locale.getDefault()).format(releaseDate)
                            } else {
                                java.text.SimpleDateFormat("yyyy", java.util.Locale.getDefault()).format(releaseDate)
                            }
                        }
                    }.getOrNull() ?: item.year
                } else {
                    item.year
                }
            }
            val rating = remember(item.id, item.imdbRating) { imdbRatingFor(item) }
            val logoUrl = remember(item.id) { cardLogoUrls["${item.mediaType}_${item.id}"] }

            // Scale down cards that aren't in the center; animate smoothly as they scroll in/out
            val scale by remember(page) {
                derivedStateOf {
                    val offset = abs(
                        (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                    )
                    (1f - offset * 0.13f).coerceIn(0.87f, 1f)
                }
            }

            MobileHeroBanner(
                imageUrl = item.backdrop ?: item.image ?: "",
                title = item.title,
                genres = genres,
                year = releaseLabel,
                rating = rating,
                cardAspectRatio = heroAspectRatio,
                maxCardHeight = tabletHeroMaxHeight,
                logoUrl = logoUrl,
                onClick = { onNavigateToDetails(item.mediaType, item.id, null, null) },
                modifier = Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
            )
        }

        // Animated pill indicators — centered below the pager
        if (heroItems.size > 1) {
            val currentIndex = pagerState.currentPage % heroItems.size
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                heroItems.forEachIndexed { index, _ ->
                    if (index > 0) Spacer(modifier = Modifier.width(5.dp))
                    val isSelected = currentIndex == index
                    val expandFraction by animateFloatAsState(
                        targetValue = if (isSelected) 1f else 0f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "pill_$index"
                    )
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(6.dp + 18.dp * expandFraction)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (isSelected) Color.White else Color.White.copy(alpha = 0.30f)
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeInputLayer(
    categories: List<Category>,
    cardLogoUrls: Map<String, String>,
    focusState: HomeFocusState,
    limitRowsDuringStartup: Boolean,
    suppressSelectUntilMs: Long,
    contentStartPadding: androidx.compose.ui.unit.Dp,
    fastScrollThresholdMs: Long,
    usePosterCards: Boolean,
    isContextMenuOpen: Boolean,
    trailerIsPlaying: Boolean = false,
    onTrailerStop: () -> Unit = {},
    isMobile: Boolean = false,
    focusFirstRowWhenReady: Boolean = false,
    heroItem: MediaItem? = null,
    heroOverviewOverride: String? = null,
    onPlay: () -> Unit = {},
    onDetails: () -> Unit = {},
    currentProfile: com.arflix.tv.data.model.Profile?,
    profileCount: Int = 1,
    clockFormat: String = "24h",
    syncStatus: com.arflix.tv.data.repository.CloudSyncStatus = com.arflix.tv.data.repository.CloudSyncStatus.NOT_SIGNED_IN,
    hasUpdateBadge: Boolean = false,
    categoryHasMoreMap: Map<String, Boolean> = emptyMap(),
    loadingCategoryIds: Set<String> = emptySet(),
    smoothScrolling: Boolean = true,
    onLoadMoreCategory: (String) -> Unit = {},
    onItemFocusedPrefetch: (MediaItem) -> Unit = {},
    onMobileCategoryVisiblePosition: (String, Int) -> Unit = { _, _ -> },
    onNavigateToDetails: (MediaType, Int, Int?, Int?) -> Unit,
    onNavigateToCollection: (String) -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToWatchlist: () -> Unit,
    onNavigateToOffline: () -> Unit,
    onNavigateToTv: (channelId: String?, streamUrl: String?) -> Unit,
    getIptvStreamUrl: (itemId: Int) -> String?,
    lookupIptvProgramBackdrop: (String, Long?, Long?, String?) -> Flow<String?> = { _, _, _, _ -> flowOf(null) },
    isSportsHomeItem: (MediaItem) -> Boolean = { false },
    onSportsHomeItemClick: (MediaItem) -> Unit = {},
    onNavigateToSettings: () -> Unit,
    onSwitchProfile: () -> Unit,
    onExitApp: () -> Unit,
    featuredTrailerKey: String? = null,
    featuredTrailerDelayMs: Long = 0L,
    featuredTrailerVolume: Float = 0f,
    tipBanner: (@Composable (isFocused: Boolean) -> Unit)? = null,
    onTipDismiss: () -> Unit = {},
    onOpenContextMenu: (MediaItem, Boolean) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    var selectPressedInHome by remember { mutableStateOf(false) }
    var selectDownAtMs by remember { mutableLongStateOf(0L) }
    var rootHasFocus by remember { mutableStateOf(false) }
    val focusRecoveryDelayMs = 180L
    var preferredCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    val dpadRepeatGate = rememberArvioDpadRepeatGate(
        horizontalMinRepeatIntervalMs = 60L,
        verticalMinRepeatIntervalMs = 112L
    )
    // Profile avatar is always shown when a profile exists (clickable, opens
    // profile switcher). Focus navigation includes it as the first focusable item.
    val hasProfile = currentProfile != null
    val hasOfflineDownloads = com.arflix.tv.ui.components.LocalHasOfflineDownloads.current
    val maxSidebarIndex = topBarMaxIndex(hasProfile, hasOfflineDownloads)
    com.arflix.tv.ui.components.PreserveTopBarFocus(
        focusState.sidebarFocusIndex, hasProfile, hasOfflineDownloads
    ) { focusState.sidebarFocusIndex = it }

    LaunchedEffect(Unit) {
        if (!isMobile && !focusState.userHasNavigated) {
            focusState.isSidebarFocused = true
            focusState.sidebarFocusIndex = topBarSelectedIndex(SidebarItem.HOME, hasProfile, hasOfflineDownloads)
        }
        focusRequester.requestFocus()
    }
    // IPTV-only Home starts on the top bar while it still loads; once rows exist, move to the first
    // row unless the user already navigated.
    LaunchedEffect(focusFirstRowWhenReady) {
        if (focusFirstRowWhenReady && !isMobile && !focusState.userHasNavigated && focusState.isSidebarFocused) {
            focusState.isSidebarFocused = false
        }
    }
    LaunchedEffect(rootHasFocus, isContextMenuOpen, isMobile) {
        if (isMobile || isContextMenuOpen || rootHasFocus) return@LaunchedEffect
        delay(focusRecoveryDelayMs)
        if (!rootHasFocus && !isContextMenuOpen) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    LaunchedEffect(hasProfile) {
        if (!focusState.userHasNavigated && focusState.isSidebarFocused) {
            focusState.sidebarFocusIndex = topBarSelectedIndex(SidebarItem.HOME, hasProfile, hasOfflineDownloads)
        }
    }

    // Row insertion/reordering must not replace the focused catalog identity.
    LaunchedEffect(focusState.currentRowIndex) {
        preferredCategoryId = categories.getOrNull(focusState.currentRowIndex)?.id
    }

    // Clamp focus indices when the category list structurally changes (rows added
    // or removed). This uses only the category IDs as the key — NOT item counts —
    // so it only fires when rows themselves appear/disappear, not when items within
    // a row change (which happens 8-14 times during cold start as skeletons are
    // replaced by real data, logos load, badges update, etc.).
    //
    // The previous implementation used item counts in the key and also contained
    // a "fallback to first non-empty row" path that aggressively reset focus
    // indices, plus a requestFocus() call that fought with the existing focused
    // card. Both of those caused the visible "trip" on startup where focus
    // disappeared until the user pressed Up/Down.
    //
    // The new approach is purely defensive: only clamp out-of-bounds indices,
    // never jump to a different row, never re-request focus.
    val categoryIds = remember(categories) { categories.map { it.id } }
    val preferredStartRow = preferredHomeStartRowIndex(categories)
    LaunchedEffect(categoryIds, preferredStartRow) {
        if (categories.isEmpty()) return@LaunchedEffect

        val targetRow = resolveHomeFocusRow(
            categories = categories,
            userHasNavigated = focusState.userHasNavigated,
            preferredCategoryId = preferredCategoryId,
            currentRowIndex = focusState.currentRowIndex,
        )
        val targetId = categories.getOrNull(targetRow)?.id
        if (!focusState.userHasNavigated && (targetRow != focusState.currentRowIndex || targetId != preferredCategoryId)) {
            focusState.currentItemIndex = 0
        }
        focusState.currentRowIndex = targetRow
        preferredCategoryId = targetId
    }

    BackHandler {
        selectPressedInHome = false
        selectDownAtMs = 0L
        if (focusState.isSidebarFocused) {
            onExitApp()
        } else {
            categories.getOrNull(focusState.currentRowIndex)?.id?.let { categoryId ->
                focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
            }
            focusState.isSidebarFocused = true
        }
    }

    // Registered after the handler above so it wins: Back ends a cinema-mode trailer before it navigates.
    BackHandler(enabled = trailerIsPlaying) { onTrailerStop() }

    val focusedCategory = categories.getOrNull(focusState.currentRowIndex)
    val focusedCategoryId = focusedCategory?.id
    val focusedItemKeys = remember(focusedCategoryId, focusedCategory?.items) {
        if (focusedCategory == null) emptyList() else {
            stableHomeRowItemKeys(focusedCategory.id, focusedCategory.items)
        }
    }
    // Restore the same title when a row is reordered or refreshed. Always clamp
    // to a real item so focus cannot move into paging placeholders.
    LaunchedEffect(focusedCategoryId, focusedItemKeys) {
        val categoryId = focusedCategoryId ?: return@LaunchedEffect
        val resolvedIndex = resolveHomeItemIndex(
            itemKeys = focusedItemKeys,
            preferredItemKey = focusState.rowItemKeysByCategoryId[categoryId],
            fallbackIndex = focusState.currentItemIndex
        )
        if (focusState.currentItemIndex != resolvedIndex) {
            focusState.currentItemIndex = resolvedIndex
        }
        focusState.rowItemIndicesByCategoryId[categoryId] = resolvedIndex
    }

    // User navigation updates the stable identity anchor. This effect is not
    // keyed on the item list, so a background reorder cannot overwrite it first.
    LaunchedEffect(focusedCategoryId, focusState.currentItemIndex) {
        val categoryId = focusedCategoryId ?: return@LaunchedEffect
        val itemIndex = focusState.currentItemIndex
        focusState.rowItemIndicesByCategoryId[categoryId] = itemIndex
        focusedItemKeys.getOrNull(itemIndex)?.let { itemKey ->
            focusState.rowItemKeysByCategoryId[categoryId] = itemKey
        }
    }

    val tipVisible = tipBanner != null
    LaunchedEffect(tipVisible) {
        if (!tipVisible) focusState.isTipFocused = false
    }

    val keyEventModifier = if (isMobile) {
        Modifier // No D-pad key handling on mobile
    } else {
        Modifier.onPreviewKeyEvent { event ->
            if (isContextMenuOpen) {
                return@onPreviewKeyEvent false
            }
            if (trailerIsPlaying && event.type == KeyEventType.KeyDown &&
                (isArvioDpadNavigationKey(event.key) || event.key == Key.Enter || event.key == Key.DirectionCenter || event.key == Key.Back)
            ) {
                onTrailerStop()
                return@onPreviewKeyEvent true
            }
            if (event.type == KeyEventType.KeyUp && isArvioDpadNavigationKey(event.key)) {
                dpadRepeatGate.reset()
            }
            if (
                event.type == KeyEventType.KeyDown &&
                isArvioDpadNavigationKey(event.key) &&
                dpadRepeatGate.shouldSkip(
                    keyCode = event.nativeKeyEvent.keyCode,
                    repeatCount = event.nativeKeyEvent.repeatCount,
                    nowMs = SystemClock.elapsedRealtime()
                )
            ) {
                return@onPreviewKeyEvent true
            }

            val moveNext = {
                if (focusState.isSidebarFocused) {
                    if (focusState.sidebarFocusIndex < maxSidebarIndex) {
                        focusState.sidebarFocusIndex++
                        focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                    }
                    true
                } else {
                    val maxItems = categories.getOrNull(focusState.currentRowIndex)?.items?.size ?: 0
                    if (focusState.currentItemIndex < maxItems - 1) {
                        focusState.currentItemIndex++
                        focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                    }
                    true
                }
            }

            val movePrev = {
                if (!focusState.isSidebarFocused) {
                    if (focusState.currentItemIndex == 0) {
                        true
                    } else {
                        focusState.currentItemIndex--
                        focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                        true
                    }
                } else {
                    if (focusState.sidebarFocusIndex > 0) {
                        focusState.sidebarFocusIndex--
                        focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                    }
                    true
                }
            }

            if (focusState.isTipFocused && event.type == KeyEventType.KeyDown) {
                when (event.key) {
                    Key.Enter, Key.DirectionCenter -> {
                        // Focus stays on the banner so the next tip can be dismissed right away; it is released once no tip is left.
                        onTipDismiss()
                        return@onPreviewKeyEvent true
                    }
                    Key.DirectionUp -> {
                        focusState.isTipFocused = false
                        focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                        return@onPreviewKeyEvent true
                    }
                    Key.DirectionDown -> {
                        focusState.isTipFocused = false
                        if (categories.size > 1) {
                            focusState.currentRowIndex = 1
                            val nextCategory = categories.getOrNull(1)
                            focusState.currentItemIndex = nextCategory
                                ?.let { clampHomeItemIndex(it.items, focusState.rowItemIndicesByCategoryId[it.id] ?: 0) }
                                ?: 0
                        }
                        focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                        return@onPreviewKeyEvent true
                    }
                    Key.DirectionLeft, Key.DirectionRight -> return@onPreviewKeyEvent true
                    else -> Unit
                }
            }

            when (event.type) {
                KeyEventType.KeyDown -> when (event.key) {
                    Key.Enter, Key.DirectionCenter -> {
                        // Track KeyDown time for long-press detection.
                        // Sidebar actions fire immediately; content items wait for KeyUp
                        // to distinguish tap (navigate) from long-press (context menu).
                        if (focusState.isSidebarFocused) {
                            if (hasProfile && focusState.sidebarFocusIndex == 0) {
                                onSwitchProfile()
                            } else {
                                when (topBarFocusedItem(focusState.sidebarFocusIndex, hasProfile, hasOfflineDownloads)) {
                                    SidebarItem.SEARCH -> onNavigateToSearch()
                                    SidebarItem.HOME -> Unit
                                    SidebarItem.WATCHLIST -> onNavigateToWatchlist()
                                    SidebarItem.OFFLINE -> onNavigateToOffline()
                                    SidebarItem.TV -> onNavigateToTv(null, null)
                                    SidebarItem.SETTINGS -> onNavigateToSettings()
                                    null -> Unit
                                }
                            }
                        } else {
                            if (!selectPressedInHome) {
                                selectPressedInHome = true
                                selectDownAtMs = SystemClock.elapsedRealtime()
                            }
                        }
                        true
                    }

                    Key.DirectionLeft -> {
                        selectPressedInHome = false
                        selectDownAtMs = 0L
                        focusState.userHasNavigated = true
                        if (isRtl) moveNext() else movePrev()
                    }
                    Key.DirectionRight -> {
                        selectPressedInHome = false
                        selectDownAtMs = 0L
                        focusState.userHasNavigated = true
                        if (isRtl) movePrev() else moveNext()
                    }
                    Key.DirectionUp -> {
                        selectPressedInHome = false
                        selectDownAtMs = 0L
                        focusState.userHasNavigated = true
                        if (focusState.isSidebarFocused) {
                            true
                        } else if (tipVisible && focusState.currentRowIndex == 1) {
                            // The tip sits between row 1 and row 2: moving up stops on it first.
                            categories.getOrNull(1)?.id?.let { categoryId ->
                                focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
                            }
                            focusState.currentRowIndex = 0
                            focusState.isTipFocused = true
                            focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                            true
                        } else if (focusState.currentRowIndex > 0) {
                            // Save current item position before leaving this row
                            categories.getOrNull(focusState.currentRowIndex)?.id?.let { categoryId ->
                                focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
                            }
                            focusState.currentRowIndex--
                            // Restore saved position for the target row (or 0 if never visited)
                            val targetCategory = categories.getOrNull(focusState.currentRowIndex)
                            val restoredIndex = targetCategory?.id
                                ?.let(focusState.rowItemIndicesByCategoryId::get)
                                ?: 0
                            focusState.currentItemIndex = targetCategory
                                ?.let { clampHomeItemIndex(it.items, restoredIndex) }
                                ?: 0
                            focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                            true
                        } else {
                            categories.getOrNull(focusState.currentRowIndex)?.id?.let { categoryId ->
                                focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
                            }
                            focusState.isSidebarFocused = true
                            true
                        }
                    }
                    Key.DirectionDown -> {
                        selectPressedInHome = false
                        selectDownAtMs = 0L
                        focusState.userHasNavigated = true
                        if (focusState.isSidebarFocused) {
                            focusState.isSidebarFocused = false
                            val targetCategory = categories.getOrNull(focusState.currentRowIndex)
                            val restoredIndex = targetCategory?.id
                                ?.let(focusState.rowItemIndicesByCategoryId::get)
                                ?: focusState.currentItemIndex
                            focusState.currentItemIndex = targetCategory
                                ?.let { clampHomeItemIndex(it.items, restoredIndex) }
                                ?: 0
                            focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                            true
                        } else if (tipVisible && focusState.currentRowIndex == 0) {
                            categories.getOrNull(0)?.id?.let { categoryId ->
                                focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
                            }
                            focusState.isTipFocused = true
                            focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                            true
                        } else if (!focusState.isSidebarFocused && focusState.currentRowIndex < categories.size - 1) {
                            // Save current item position before leaving this row
                            categories.getOrNull(focusState.currentRowIndex)?.id?.let { categoryId ->
                                focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
                            }
                            focusState.currentRowIndex++
                            // Restore saved position for the target row (or 0 if never visited)
                            val targetCategory = categories.getOrNull(focusState.currentRowIndex)
                            val restoredIndex = targetCategory?.id
                                ?.let(focusState.rowItemIndicesByCategoryId::get)
                                ?: 0
                            focusState.currentItemIndex = targetCategory
                                ?.let { clampHomeItemIndex(it.items, restoredIndex) }
                                ?: 0
                            focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                            true
                        } else {
                            true
                        }
                    }
                        Key.Back, Key.Escape -> {
                            selectPressedInHome = false
                            selectDownAtMs = 0L
                            if (focusState.isSidebarFocused) {
                                onExitApp()
                            } else {
                                categories.getOrNull(focusState.currentRowIndex)?.id?.let { categoryId ->
                                    focusState.rowItemIndicesByCategoryId[categoryId] = focusState.currentItemIndex
                                }
                                focusState.isSidebarFocused = true
                            }
                            true
                        }
                        Key.Menu, Key.Info -> {
                            selectPressedInHome = false
                            selectDownAtMs = 0L
                            if (!focusState.isSidebarFocused) {
                                val currentItem = getFocusedItem(
                                    categories,
                                    focusState.currentRowIndex,
                                    focusState.currentItemIndex
                                )
                                currentItem?.takeIf { isActionableHomeItem(it) }?.let { item ->
                                    if (isSportsHomeItem(item)) {
                                        onSportsHomeItemClick(item)
                                    } else {
                                        val currentCategory = categories.getOrNull(focusState.currentRowIndex)
                                        val isContinue = currentCategory?.id == "continue_watching"
                                        onOpenContextMenu(item, isContinue)
                                    }
                                }
                            }
                            true
                        }
                        else -> false
                    }
                    KeyEventType.KeyUp -> when (event.key) {
                        Key.Enter, Key.DirectionCenter -> {
                            if (selectPressedInHome && !focusState.isSidebarFocused) {
                                val holdMs = SystemClock.elapsedRealtime() - selectDownAtMs
                                val currentItem = getFocusedItem(
                                    categories,
                                    focusState.currentRowIndex,
                                    focusState.currentItemIndex
                                )
                                currentItem?.takeIf { isActionableHomeItem(it) }?.let { item ->
                                    if (isSportsHomeItem(item)) {
                                        onSportsHomeItemClick(item)
                                        return@let
                                    }
                                    if (holdMs >= 500L) {
                                        // Long-press: open context menu
                                        val currentCategory = categories.getOrNull(focusState.currentRowIndex)
                                        val isContinue = currentCategory?.id == "continue_watching"
                                        onOpenContextMenu(item, isContinue)
                                    } else {
                                        // Short press: navigate. Must check collection:
                                        // BEFORE falling through to Details — D-pad SELECT
                                        // on a service tile (Netflix, HBO, ...) was hitting
                                        // DetailsScreen with the synthetic hash id and
                                        // spamming TMDB 404s instead of opening the catalog.
                                        val iptvId = item.status?.removePrefix("iptv:")
                                            ?.takeIf { item.status?.startsWith("iptv:") == true && it.isNotBlank() }
                                        val collectionId = item.status?.removePrefix("collection:")
                                            ?.takeIf { item.status?.startsWith("collection:") == true && it.isNotBlank() }
                                        if (iptvId != null) {
                                            onNavigateToTv(iptvId, getIptvStreamUrl(item.id))
                                        } else if (collectionId != null) {
                                            onNavigateToCollection(collectionId)
                                        } else {
                                            onNavigateToDetails(item.mediaType, item.id, item.nextEpisode?.seasonNumber, item.nextEpisode?.episodeNumber)
                                        }
                                    }
                                }
                            }
                            selectPressedInHome = false
                            selectDownAtMs = 0L
                            true
                        }
                        else -> false
                    }
                    else -> false
                }
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .onFocusChanged {
                rootHasFocus = it.hasFocus
                if (!it.hasFocus) {
                    selectPressedInHome = false
                    selectDownAtMs = 0L
                }
            }
            .focusable()
            .then(keyEventModifier)
    ) {
        if (!isMobile) {
            AppTopBar(
                selectedItem = SidebarItem.HOME,
                isFocused = focusState.isSidebarFocused,
                focusedIndex = focusState.sidebarFocusIndex,
                profile = currentProfile,
                profileCount = profileCount,
                clockFormat = clockFormat,
                hasUpdateBadge = hasUpdateBadge
            )
        }

        HomeRowsLayer(
            categories = categories,
            cardLogoUrls = cardLogoUrls,
            focusState = focusState,
            limitRowsDuringStartup = limitRowsDuringStartup,
            contentStartPadding = contentStartPadding,
            fastScrollThresholdMs = fastScrollThresholdMs,
            usePosterCards = usePosterCards,
            isMobile = isMobile,
            categoryHasMoreMap = categoryHasMoreMap,
            loadingCategoryIds = loadingCategoryIds,
            smoothScrolling = smoothScrolling,
            onLoadMoreCategory = onLoadMoreCategory,
            onItemFocusedPrefetch = onItemFocusedPrefetch,
            heroItem = heroItem,
            heroOverviewOverride = heroOverviewOverride,
            onPlay = onPlay,
            onDetails = onDetails,
            currentProfile = currentProfile,
            onNavigateToSearch = onNavigateToSearch,
            onSwitchProfile = onSwitchProfile,
            onNavigateToDetails = onNavigateToDetails,
            onMobileCategoryVisiblePosition = onMobileCategoryVisiblePosition,
            featuredTrailerKey = featuredTrailerKey,
            featuredTrailerDelayMs = featuredTrailerDelayMs,
            featuredTrailerVolume = featuredTrailerVolume,
            lookupIptvProgramBackdrop = lookupIptvProgramBackdrop,
            tipBanner = tipBanner,
            onItemClick = { item ->
                if (!isActionableHomeItem(item)) {
                    return@HomeRowsLayer
                }
                if (isSportsHomeItem(item)) {
                    onSportsHomeItemClick(item)
                    return@HomeRowsLayer
                }
                val iptvId = item.status?.removePrefix("iptv:")?.takeIf { item.status?.startsWith("iptv:") == true && it.isNotBlank() }
                val collectionId = item.status?.removePrefix("collection:")?.takeIf { item.status?.startsWith("collection:") == true && it.isNotBlank() }
                if (iptvId != null) {
                    onNavigateToTv(iptvId, getIptvStreamUrl(item.id))
                } else if (collectionId != null) {
                    onNavigateToCollection(collectionId)
                } else {
                    onNavigateToDetails(item.mediaType, item.id, item.nextEpisode?.seasonNumber, item.nextEpisode?.episodeNumber)
                }
            },
            onItemLongClick = if (isMobile) {
                { item, isContinue ->
                    if (isSportsHomeItem(item)) {
                        onSportsHomeItemClick(item)
                    } else {
                        onOpenContextMenu(item, isContinue)
                    }
                }
            } else null
        )
    }
}

@Composable
private fun HomeRowsLayer(
    categories: List<Category>,
    cardLogoUrls: Map<String, String>,
    focusState: HomeFocusState,
    limitRowsDuringStartup: Boolean,
    contentStartPadding: androidx.compose.ui.unit.Dp,
    fastScrollThresholdMs: Long,
    usePosterCards: Boolean,
    isMobile: Boolean = false,
    categoryHasMoreMap: Map<String, Boolean> = emptyMap(),
    loadingCategoryIds: Set<String> = emptySet(),
    smoothScrolling: Boolean = true,
    onLoadMoreCategory: (String) -> Unit = {},
    onItemFocusedPrefetch: (MediaItem) -> Unit = {},
    heroItem: MediaItem? = null,
    heroOverviewOverride: String? = null,
    onPlay: () -> Unit = {},
    onDetails: () -> Unit = {},
    currentProfile: com.arflix.tv.data.model.Profile? = null,
    onNavigateToSearch: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onNavigateToDetails: (MediaType, Int, Int?, Int?) -> Unit = { _, _, _, _ -> },
    onMobileCategoryVisiblePosition: (String, Int) -> Unit = { _, _ -> },
    featuredTrailerKey: String? = null,
    featuredTrailerDelayMs: Long = 0L,
    featuredTrailerVolume: Float = 0f,
    lookupIptvProgramBackdrop: (String, Long?, Long?, String?) -> Flow<String?> = { _, _, _, _ -> flowOf(null) },
    tipBanner: (@Composable (isFocused: Boolean) -> Unit)? = null,
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem, Boolean) -> Unit)? = null
) {
    if (isMobile) {
        MobileHomeRowsLayer(
            categories = categories,
            cardLogoUrls = cardLogoUrls,
            contentStartPadding = contentStartPadding,
            currentProfile = currentProfile,
            onNavigateToSearch = onNavigateToSearch,
            onSwitchProfile = onSwitchProfile,
            usePosterCards = usePosterCards,
            categoryHasMoreMap = categoryHasMoreMap,
            loadingCategoryIds = loadingCategoryIds,
            onLoadMoreCategory = onLoadMoreCategory,
            onNavigateToDetails = onNavigateToDetails,
            lookupIptvProgramBackdrop = lookupIptvProgramBackdrop,
            onItemClick = onItemClick,
            onItemLongClick = onItemLongClick,
            tipBanner = tipBanner,
            onCategoryVisiblePosition = { categoryId, lastVisibleItemIndex ->
                onMobileCategoryVisiblePosition(categoryId, lastVisibleItemIndex)
                val rowIndex = categories.indexOfFirst { it.id == categoryId }
                val visibleItem = categories
                    .getOrNull(rowIndex)
                    ?.items
                    ?.getOrNull(lastVisibleItemIndex)
                if (visibleItem != null) onItemFocusedPrefetch(visibleItem)
            }
        )
    } else {
        TvHomeRowsLayer(
            categories = categories,
            cardLogoUrls = cardLogoUrls,
            focusState = focusState,
            limitRowsDuringStartup = limitRowsDuringStartup,
            contentStartPadding = contentStartPadding,
            fastScrollThresholdMs = fastScrollThresholdMs,
            usePosterCards = usePosterCards,
            categoryHasMoreMap = categoryHasMoreMap,
            loadingCategoryIds = loadingCategoryIds,
            smoothScrolling = smoothScrolling,
            onLoadMoreCategory = onLoadMoreCategory,
            onItemFocusedPrefetch = onItemFocusedPrefetch,
            featuredTrailerKey = featuredTrailerKey,
            featuredTrailerDelayMs = featuredTrailerDelayMs,
            featuredTrailerVolume = featuredTrailerVolume,
            lookupIptvProgramBackdrop = lookupIptvProgramBackdrop,
            tipBanner = tipBanner,
            onItemClick = onItemClick
        )
    }
}

/** Mobile-optimized rows: free-scrolling LazyColumn with smaller cards, no viewport constraint. */
@Composable
private fun MobileHomeRowsLayer(
    categories: List<Category>,
    cardLogoUrls: Map<String, String>,
    contentStartPadding: androidx.compose.ui.unit.Dp,
    usePosterCards: Boolean,
    currentProfile: com.arflix.tv.data.model.Profile? = null,
    onNavigateToSearch: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    categoryHasMoreMap: Map<String, Boolean> = emptyMap(),
    loadingCategoryIds: Set<String> = emptySet(),
    onLoadMoreCategory: (String) -> Unit = {},
    onNavigateToDetails: (MediaType, Int, Int?, Int?) -> Unit = { _, _, _, _ -> },
    lookupIptvProgramBackdrop: (String, Long?, Long?, String?) -> Flow<String?> = { _, _, _, _ -> flowOf(null) },
    onItemClick: (MediaItem) -> Unit,
    onItemLongClick: ((MediaItem, Boolean) -> Unit)? = null,
    tipBanner: (@Composable (isFocused: Boolean) -> Unit)? = null,
    onCategoryVisiblePosition: (String, Int) -> Unit = { _, _ -> }
) {
    val mobileItemSpacing = 14.dp

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Hero carousel — profile/search row + banner card pager
        item(key = "mobile_hero", contentType = "mobile_hero") {
            MobileHeroCarousel(
                categories = categories,
                cardLogoUrls = cardLogoUrls,
                currentProfile = currentProfile,
                onNavigateToSearch = onNavigateToSearch,
                onSwitchProfile = onSwitchProfile,
                onNavigateToDetails = onNavigateToDetails
            )
        }

        itemsIndexed(
            items = categories,
            key = { _, category -> stableHomeRowKey("mobile", category.id) },
            contentType = { _, _ -> "mobile_home_category_row" }
        ) { rowIndex, category ->
            val isContinueWatching = category.id == "continue_watching"
            val isRecentlyWatchedSeries = category.id == HomeViewModel.RECENTLY_WATCHED_SERIES_CATEGORY_ID
            val isRanked = category.title.contains("Top 10", ignoreCase = true)
            val isCollectionRow = category.id.startsWith("collection_row_")
            val isIptvCategory = isFixedLandscapeHomeCategory(category.id)
            val rowKey = remember(category.id) { "home:${category.id}" }
            val rowUsePosterCards = !isIptvCategory && rememberCatalogueRowLayoutMode(rowKey) == CardLayoutMode.POSTER
            val isPortrait = category.isPortrait(rowUsePosterCards)
            val rowMobileItemWidth = if (isPortrait) 120.dp else 200.dp
            val rowState = rememberLazyListState()

            LaunchedEffect(rowState, category.id) {
                snapshotFlow {
                    rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                }
                    .distinctUntilChanged()
                    .collectLatest { lastVisible ->
                        if (lastVisible >= 0) {
                            onCategoryVisiblePosition(category.id, lastVisible)
                        }
                    }
            }

            Column(modifier = Modifier.padding(bottom = 0.dp)) {
                // Section title
                Row(
                    modifier = Modifier.padding(
                        start = contentStartPadding,
                        bottom = 4.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = localizedCategoryTitle(category),
                        style = ArflixTypography.sectionTitle.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.8f),
                                offset = androidx.compose.ui.geometry.Offset(1f, 1f),
                                blurRadius = 4f
                            )
                        ),
                        color = Color.White
                    )
                    if (category.id in loadingCategoryIds) {
                        HomeRailLoadingIndicator()
                    }
                }

                val rowHasMore = canPaginateHomeCategory(
                    categoryId = category.id,
                    hasMore = categoryHasMoreMap[category.id] == true,
                )
                val isPortrait = if (isCollectionRow) {
                    category.items.firstOrNull()?.collectionTileShape == CollectionTileShape.POSTER
                } else {
                    rowUsePosterCards && !isIptvCategory
                }
                val itemsToRender = remember(category.items) {
                    if (category.items.isEmpty()) {
                        (1..8).map { index ->
                            MediaItem(
                                id = -index,
                                title = "",
                                mediaType = MediaType.MOVIE,
                                isPlaceholder = true
                            )
                        }
                    } else {
                        val realItems = category.items.filterNot { it.isPlaceholder }
                        realItems.ifEmpty { category.items }
                    }
                }
                val itemKeys = remember(category.id, itemsToRender) {
                    stableHomeRowItemKeys(category.id, itemsToRender)
                }
                // Items arriving in front of the first visible one must not leave the row scrolled past them.
                val previousFirstKey = remember(category.id) { arrayOfNulls<String>(1) }
                LaunchedEffect(itemKeys) {
                    val first = itemKeys.firstOrNull()
                    val previous = previousFirstKey[0]
                    previousFirstKey[0] = first
                    if (previous == null || previous == first || rowState.isScrollInProgress) return@LaunchedEffect
                    if (rowState.firstVisibleItemIndex > 0 || rowState.firstVisibleItemScrollOffset > 0) {
                        rowState.scrollToItem(0)
                    }
                }

                // Horizontal card row with touch scrolling
                LazyRow(
                    state = rowState,
                    modifier = Modifier.arvioDpadFocusGroup(),
                    contentPadding = PaddingValues(
                        start = contentStartPadding,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 4.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(mobileItemSpacing)
                ) {
                    itemsIndexed(
                        itemsToRender,
                        key = { index, _ -> itemKeys[index] },
                        contentType = { _, item -> if (item.isPlaceholder) "placeholder_card" else "${item.mediaType.name}_mobile_card" }
                    ) { index, item ->
                        if (item.isPlaceholder) {
                            LaunchedEffect(item.id) {
                                onLoadMoreCategory(category.id)
                            }
                        } else if (rowHasMore && index >= itemsToRender.size - 5) {
                            LaunchedEffect(itemsToRender.size) {
                                onLoadMoreCategory(category.id)
                            }
                        }
                        val currentItem = rememberUpdatedState(item)
                        val onCardClick = remember {
                            { onItemClick(currentItem.value) }
                        }
                        val onCardLongClick = if (onItemLongClick != null) {
                            remember {
                                { onItemLongClick(currentItem.value, isContinueWatching) }
                            }
                        } else null
                        if (isRanked && index < 10) {
                            Box(
                                modifier = Modifier.width(rowMobileItemWidth)
                            ) {
                                val cardLogoUrl = if (isCollectionRow) null else cardLogoUrls["${item.mediaType}_${item.id}"]
                                if (!item.isPlaceholder && (isIptvCategory || item.status?.startsWith("iptv:") == true)) {
                                    IptvHomeCard(
                                        item = item,
                                        width = rowMobileItemWidth,
                                        matchLandscapeFootprint = true,
                                        isFocused = false,
                                        lookupBackdrop = lookupIptvProgramBackdrop,
                                        onFocused = {},
                                        onClick = onCardClick,
                                        onLongClick = onCardLongClick,
                                    )
                                } else {
                                    ArvioMediaCard(
                                        item = item,
                                        width = rowMobileItemWidth,
                                        isLandscape = !isPortrait,
                                        logoImageUrl = cardLogoUrl,
                                        showProgress = false,
                                        showWatched = shouldShowWatchedBadge(category.id),
                                        showTitle = !item.collectionHideTitle,
                                        isFocusedOverride = false,
                                        enableSystemFocus = false,
                                        onFocused = {},
                                        onClick = onCardClick,
                                        onLongClick = onCardLongClick,
                                    )
                                }
                                TopRankRibbon(
                                    rank = index + 1,
                                    isFocused = false,
                                    compact = true,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .zIndex(2f)
                                        .padding(start = 6.dp)
                                )
                            }
                        } else {
                            val cardLogoUrl = if (isCollectionRow) null else cardLogoUrls["${item.mediaType}_${item.id}"]
                            if (!item.isPlaceholder && (isIptvCategory || item.status?.startsWith("iptv:") == true)) {
                                IptvHomeCard(
                                    item = item,
                                    width = rowMobileItemWidth,
                                    matchLandscapeFootprint = true,
                                    isFocused = false,
                                    lookupBackdrop = lookupIptvProgramBackdrop,
                                    onFocused = {},
                                    onClick = onCardClick,
                                    onLongClick = onCardLongClick,
                                )
                            } else {
                                ArvioMediaCard(
                                    item = item,
                                    width = rowMobileItemWidth,
                                    isLandscape = !isPortrait,
                                    logoImageUrl = cardLogoUrl,
                                    showProgress = isContinueWatching,
                                    showEpisodeInfo = isRecentlyWatchedSeries,
                                    showWatched = shouldShowWatchedBadge(category.id),
                                    showTitle = !item.collectionHideTitle,
                                    isFocusedOverride = false,
                                    enableSystemFocus = false,
                                    onFocused = {},
                                    onClick = onCardClick,
                                    onLongClick = onCardLongClick,
                                )
                            }
                        }
                    }
                    if (category.id in loadingCategoryIds && rowHasMore &&
                        itemsToRender.any { !it.isPlaceholder }
                    ) {
                        items(
                            count = 3,
                            key = { index -> "${category.id}:loading_more:$index" },
                            contentType = { "pagination_skeleton" }
                        ) {
                            PlaceholderCard(
                                width = rowMobileItemWidth,
                                isLandscape = !isPortrait,
                                showTitle = !isCollectionRow,
                                showSubtitle = false
                            )
                        }
                    }
                }
                if (rowIndex == 0 && tipBanner != null) {
                    Box(modifier = Modifier.padding(start = contentStartPadding, end = 16.dp, top = 10.dp)) {
                        tipBanner(false)
                    }
                }
            }
        }
    }
}

/** TV-optimized rows: D-pad controlled, viewport-constrained to bottom half of screen. */
@Composable
private fun TvHomeRowsLayer(
    categories: List<Category>,
    cardLogoUrls: Map<String, String>,
    focusState: HomeFocusState,
    limitRowsDuringStartup: Boolean,
    contentStartPadding: androidx.compose.ui.unit.Dp,
    fastScrollThresholdMs: Long,
    usePosterCards: Boolean,
    categoryHasMoreMap: Map<String, Boolean> = emptyMap(),
    loadingCategoryIds: Set<String> = emptySet(),
    smoothScrolling: Boolean = true,
    onLoadMoreCategory: (String) -> Unit = {},
    onItemFocusedPrefetch: (MediaItem) -> Unit = {},
    featuredTrailerKey: String? = null,
    featuredTrailerDelayMs: Long = 0L,
    featuredTrailerVolume: Float = 0f,
    lookupIptvProgramBackdrop: (String, Long?, Long?, String?) -> Flow<String?> = { _, _, _, _ -> flowOf(null) },
    tipBanner: (@Composable (isFocused: Boolean) -> Unit)? = null,
    onItemClick: (MediaItem) -> Unit
) = TraceHomeComposition("StreamNet.Home.TVRows.compose") {
    // ── Focus-row stabilizer ──
    // Track the focused row by its category ID (stable) rather than integer
    // index. When new catalogs are inserted above the focused row (e.g.,
    // "Favorite TV" or custom Trakt lists loading), the integer index of the
    // focused row shifts but its ID stays the same. Without this correction
    // the LazyColumn would scroll to the wrong row and the focus highlight
    // would visually "trip" to a different catalog until the user presses
    // Up/Down to re-establish focus. This was the root cause of the startup
    // focus/catalog glitch.
    var focusedCategoryId by remember { mutableStateOf<String?>(null) }
    // Sync: when the user moves focus (currentRowIndex changes from D-pad),
    // update the tracked category ID.
    LaunchedEffect(focusState.currentRowIndex) {
        val id = categories.getOrNull(focusState.currentRowIndex)?.id
        if (id != null) focusedCategoryId = id
    }
    LaunchedEffect(categories) {
        val tracked = focusedCategoryId ?: return@LaunchedEffect
        val newIndex = categories.indexOfFirst { it.id == tracked }
        if (newIndex >= 0 && newIndex != focusState.currentRowIndex) {
            focusState.currentRowIndex = newIndex
        }
    }

    val currentRowIndex = focusState.currentRowIndex
    val rowWindowStart = remember(categories, currentRowIndex, limitRowsDuringStartup) {
        if (!limitRowsDuringStartup || categories.size <= 3) {
            0
        } else {
            currentRowIndex
                .coerceIn(0, (categories.size - 1).coerceAtLeast(0))
        }
    }
    val renderedCategories = remember(categories, rowWindowStart, limitRowsDuringStartup) {
        if (!limitRowsDuringStartup || categories.size <= 3) {
            categories
        } else {
            categories.subList(
                rowWindowStart,
                min(categories.size, rowWindowStart + 3)
            )
        }
    }
    val localCurrentRowIndex = (currentRowIndex - rowWindowStart)
        .coerceIn(0, (renderedCategories.size - 1).coerceAtLeast(0))

    val density = LocalDensity.current
    val catalogueLayouts = rememberCatalogueRowLayouts()
    val rowLayoutModes = remember(renderedCategories, catalogueLayouts) { renderedCategories.map { category ->
        !isFixedLandscapeHomeCategory(category.id) &&
            category.id != HOME_FOR_YOU_ROW_ID &&
            catalogueLayouts.forRow("home:${category.id}") == CardLayoutMode.POSTER
    } }
    val showTipUnderFirstRow = tipBanner != null && rowWindowStart == 0
    // Tile rows without titles leave empty space under their cards; trim it so the tip sits close to them.
    val tipRowTrim = if (showTipUnderFirstRow &&
        renderedCategories.firstOrNull()?.items?.firstOrNull()?.collectionHideTitle == true
    ) 36.dp else 0.dp
    val categoryHeightsPx = remember(renderedCategories, rowLayoutModes, density, showTipUnderFirstRow) {
        renderedCategories.mapIndexed { idx, category ->
            val usePoster = rowLayoutModes.getOrNull(idx) ?: false
            val heightDp = homeRowHeight(category.id, usePoster) +
                if (idx == 0 && showTipUnderFirstRow) HOME_TIP_TV_HEIGHT - tipRowTrim else 0.dp
            with(density) { heightDp.toPx() }
        }
    }

    var isFastScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(focusState) {
        snapshotFlow { focusState.lastNavEventTime }
            .distinctUntilChanged()
            .collectLatest { anchor ->
                if (anchor <= 0L) {
                    isFastScrolling = false
                    return@collectLatest
                }
                isFastScrolling = true
                delay(fastScrollThresholdMs)
                if (focusState.lastNavEventTime == anchor) {
                    isFastScrolling = false
                }
            }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 24.dp)
    ) {
        val rowsViewportHeight = com.arflix.tv.ui.components.resolveTvHomeRowsViewportHeight(
            contentHeightDp = maxHeight.value,
            uiScale = com.arflix.tv.util.LocalTvUiScaleFactor.current,
        ).dp
        val listState = rememberLazyListState()
        var lastAppliedTargetIndex by remember { mutableIntStateOf(-1) }
        val targetIndex = localCurrentRowIndex.coerceIn(0, (renderedCategories.size - 1).coerceAtLeast(0))
        LaunchedEffect(targetIndex) {
            if (focusState.isTipFocused) return@LaunchedEffect
            val currentIndex = listState.firstVisibleItemIndex
            val currentOffset = listState.firstVisibleItemScrollOffset
            val initialPlacement = lastAppliedTargetIndex < 0
            if (currentIndex == targetIndex && currentOffset <= 2) {
                lastAppliedTargetIndex = targetIndex
                return@LaunchedEffect
            }

            val recentUserNav = focusState.lastNavEventTime > 0L &&
                (SystemClock.elapsedRealtime() - focusState.lastNavEventTime) <= fastScrollThresholdMs
            if (!initialPlacement && !recentUserNav) return@LaunchedEffect

            val jumpDistance = abs(targetIndex - currentIndex)
            if (initialPlacement || jumpDistance > 7) {
                listState.scrollToItem(index = targetIndex, scrollOffset = 0)
            } else {
                if (smoothScrolling) {
                    val visibleTarget = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == targetIndex }
                    val deltaPx = if (visibleTarget != null) {
                        visibleTarget.offset.toFloat()
                    } else {
                        if (targetIndex < currentIndex) {
                            val intermediateSum = (targetIndex until currentIndex).sumOf { idx ->
                                categoryHeightsPx.getOrNull(idx)?.toDouble() ?: (202.0 * density.density)
                            }.toFloat()
                            -(intermediateSum + currentOffset)
                        } else {
                            val intermediateSum = (currentIndex until targetIndex).sumOf { idx ->
                                categoryHeightsPx.getOrNull(idx)?.toDouble() ?: (202.0 * density.density)
                            }.toFloat()
                            intermediateSum - currentOffset
                        }
                    }
                    listState.animateHomeScrollDelta(
                        deltaPx = deltaPx,
                        durationMillis = if (jumpDistance >= 3) 180 else 150
                    )
                    if (
                        listState.firstVisibleItemIndex != targetIndex ||
                        abs(listState.firstVisibleItemScrollOffset) > 6
                    ) {
                        listState.scrollToItem(index = targetIndex, scrollOffset = 0)
                    }
                } else {
                    listState.scrollToItem(index = targetIndex, scrollOffset = 0)
                }
            }
            lastAppliedTargetIndex = targetIndex
        }
        // Focusing the tip scrolls it fully into view (row + tip are taller than the viewport); leaving it scrolls back.
        LaunchedEffect(focusState.isTipFocused, showTipUnderFirstRow) {
            if (!showTipUnderFirstRow) {
                // The last tip is gone: undo the scroll that brought it into view so the first row isn't cut off.
                if (focusState.currentRowIndex == 0 && listState.firstVisibleItemIndex == 0 &&
                    listState.firstVisibleItemScrollOffset > 0
                ) {
                    listState.scrollToItem(0)
                }
                return@LaunchedEffect
            }
            if (focusState.isTipFocused) {
                val firstRowDp = homeRowHeight(
                    renderedCategories.firstOrNull()?.id.orEmpty(),
                    rowLayoutModes.getOrNull(0) == true
                ) - tipRowTrim
                val overflowPx = with(density) {
                    (firstRowDp + HOME_TIP_TV_HEIGHT - rowsViewportHeight).toPx()
                }
                listState.animateScrollToItem(0, scrollOffset = overflowPx.coerceAtLeast(0f).toInt())
            } else if (focusState.currentRowIndex == 0 && listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset > 0
            ) {
                listState.animateScrollToItem(0)
            }
        }
        // Rows that load above the initially shown one leave the list anchored on the old row
        // (LazyColumn keeps the first visible key). Until the user navigates, keep the target row on top.
        val renderedRowIds = remember(renderedCategories) { renderedCategories.map { it.id } }
        LaunchedEffect(renderedRowIds, targetIndex) {
            if (focusState.userHasNavigated || renderedRowIds.isEmpty()) return@LaunchedEffect
            if (listState.firstVisibleItemIndex != targetIndex || listState.firstVisibleItemScrollOffset > 2) {
                listState.scrollToItem(index = targetIndex, scrollOffset = 0)
            }
        }
        // Keep rows in the lower portion of the screen so hero metadata has dedicated space,
        // matching the separation used on Details.
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(rowsViewportHeight)
                .arvioManualBringIntoViewBoundary()
                .clipToBounds()
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = rowsViewportHeight),
                modifier = Modifier
                    .fillMaxSize()
                    .arvioDpadFocusGroup(enableFocusRestorer = false)
                    .clipToBounds(),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                itemsIndexed(
                    items = renderedCategories,
                    key = { _, category -> stableHomeRowKey("tv", category.id) },
                    contentType = { _, category ->
                        when {
                            category.id.startsWith("collection_row_") -> "home_collection_row"
                            category.id == HOME_FOR_YOU_ROW_ID -> "home_for_you_strip"
                            category.title.contains("Top 10", ignoreCase = true) -> "home_ranked_row"
                            else -> "home_category_row"
                        }
                    }
                ) { index, category ->
                    val actualRowIndex = rowWindowStart + index
                    val rowIsFocused = !focusState.isSidebarFocused && !focusState.isTipFocused &&
                        actualRowIndex == focusState.currentRowIndex
                    val rowUsePosterCards = rowLayoutModes.getOrElse(index) { false }
                    val rowHeight = homeRowHeight(category.id, rowUsePosterCards)
                    val onRowLoadMore = remember(category.id) {
                        { onLoadMoreCategory(category.id) }
                    }
                    val onRowItemFocused = remember(actualRowIndex, category.id) {
                        { _: MediaItem, itemIdx: Int ->
                            focusState.currentRowIndex = actualRowIndex
                            focusState.currentItemIndex = itemIdx
                            focusState.rowItemIndicesByCategoryId[category.id] = itemIdx
                            focusState.isSidebarFocused = false
                            focusState.lastNavEventTime = SystemClock.elapsedRealtime()
                        }
                    }
                    Column {
                    Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .clipToBounds()
                    ) {
                        if (category.id == HOME_FOR_YOU_ROW_ID) {
                            // The billboard row has no height: the hero above shows the slide and the
                            // indicator is drawn over the hero's right side (see HomeBillboardIndicator).
                            Unit
                        } else {
                        ContentRow(
                            category = category,
                            cardLogoUrls = cardLogoUrls,
                            isCurrentRow = rowIsFocused,
                            isRanked = category.title.contains("Top 10", ignoreCase = true),
                            usePosterCards = rowUsePosterCards,
                            startPadding = contentStartPadding,
                            categoryHasMore = categoryHasMoreMap[category.id] == true,
                            isLoadingMore = category.id in loadingCategoryIds,
                            smoothScrolling = smoothScrolling,
                            onLoadMore = onRowLoadMore,
                            focusedItemIndex = if (rowIsFocused) focusState.currentItemIndex else -1,
                            isFastScrolling = rowIsFocused && isFastScrolling,
                            featuredTrailerKey = if (rowIsFocused) featuredTrailerKey else null,
                            featuredTrailerDelayMs = featuredTrailerDelayMs,
                            featuredTrailerVolume = featuredTrailerVolume,
                            lookupIptvProgramBackdrop = lookupIptvProgramBackdrop,
                            onItemClick = onItemClick,
                            onItemFocused = onRowItemFocused
                        )
                        }
                    }
                    if (index == 0 && showTipUnderFirstRow) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = -tipRowTrim)
                                .height(HOME_TIP_TV_HEIGHT)
                                .padding(start = contentStartPadding, end = 48.dp, top = 6.dp, bottom = 8.dp)
                        ) {
                            tipBanner?.invoke(focusState.isTipFocused)
                        }
                    }
                    }
                }
            }
        }
        // "For you" billboard position, over the hero's free right side just above the rows.
        categories.firstOrNull { it.id == HOME_FOR_YOU_ROW_ID }?.let { billboard ->
            HomeBillboardIndicator(
                category = billboard,
                isCurrentRow = !focusState.isTipFocused &&
                    categories.getOrNull(focusState.currentRowIndex)?.id == HOME_FOR_YOU_ROW_ID,
                isFocused = !focusState.isSidebarFocused,
                activeIndex = focusState.currentItemIndex,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 48.dp, bottom = rowsViewportHeight + 12.dp)
            )
        }
    }
}

private fun homeRowHeight(categoryId: String, usePoster: Boolean) = when {
    // The billboard row only carries the focus; the hero above is what is seen.
    categoryId == HOME_FOR_YOU_ROW_ID -> 0.dp
    usePoster -> 245.dp
    else -> 202.dp
}

/**
 * Position of the "For you" billboard slide the hero shows: arrows and one dot per slide (the reason
 * is a badge by the hero logo). Left/Right is handled by the normal row logic; this only draws where you are.
 */
@Composable
private fun HomeBillboardIndicator(
    category: Category,
    isCurrentRow: Boolean,
    isFocused: Boolean,
    activeIndex: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val accent = resolveAccentColor(ArvioSkin.colors.accent)
    val slideCount = category.items.size
    val active = activeIndex.coerceIn(0, (slideCount - 1).coerceAtLeast(0))

    // Warm the disk cache with the slides' backdrops so browsing does not wait for the network.
    LaunchedEffect(category.items) {
        val loader = context.imageLoader
        category.items.forEach { item ->
            (item.backdrop ?: item.image).takeIf { it.isNotBlank() }?.let { url ->
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(HOME_BACKDROP_MAX_WIDTH_PX, HOME_BACKDROP_MAX_HEIGHT_PX)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .build()
                )
            }
        }
    }

    val shape = RoundedCornerShape(22.dp)
    // Shown while the billboard is the active row: complete with the focus on it, only the dots while
    // the sidebar has the focus. The hero shows the slide it is on.
    val alpha by animateFloatAsState(
        targetValue = if (isCurrentRow) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "billboardIndicatorAlpha"
    )
    if (alpha <= 0.01f) return
    Row(
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .background(Color.Black.copy(alpha = 0.55f), shape)
            .then(if (isFocused) Modifier.border(width = 2.dp, color = accent, shape = shape) else Modifier)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isFocused) {
            Text(
                text = "\u2039",
                style = ArflixTypography.sectionTitle.copy(fontSize = 22.sp),
                color = TextPrimary
            )
            Spacer(modifier = Modifier.width(14.dp))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(slideCount) { index ->
                val width by animateDpAsState(
                    targetValue = if (index == active) 24.dp else 8.dp,
                    animationSpec = tween(durationMillis = 150),
                    label = "forYouDot"
                )
                Box(
                    modifier = Modifier
                        .width(width)
                        .height(8.dp)
                        .background(
                            color = if (index == active) accent else accent.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(4.dp)
                        )
                )
            }
        }
        if (isFocused) {
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = "\u203A",
                style = ArflixTypography.sectionTitle.copy(fontSize = 22.sp),
                color = TextPrimary
            )
        }
    }
}

@Composable
private fun lockedHomeRailEndPadding(
    itemWidth: Dp,
    startPadding: Dp,
    minimum: Dp
): Dp {
    val configuration = LocalConfiguration.current
    return (configuration.screenWidthDp.dp - startPadding - itemWidth)
        .coerceAtLeast(minimum)
}

@Composable
private fun ArcticFuseRatingBadge(
    label: String,
    rating: String,
    backgroundColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .background(backgroundColor, RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = ArflixTypography.caption.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black
                )
            )
        }
        Text(
            text = rating,
            style = ArflixTypography.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = Color.White
        )
    }
}

@Composable
private fun PrimeLogo(modifier: Modifier = Modifier) {
    // Simple text-based logo for now, but blue "prime" with smile curve
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        // "prime" text
        Text(
            text = "prime",
            style = TextStyle(
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                color = PrimeBlue,
                letterSpacing = (-0.5).sp
            )
        )
        // Smile curve path could be drawn here, but text is sufficient for now
    }
}

@Composable
private fun IncludedWithPrimeBadge() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = null,
            tint = PrimeBlue,
            modifier = Modifier
                .size(16.dp)
                .background(Color.Transparent) // No circle bg in screenshot, just check
        )
        Text(
            text = stringResource(R.string.included_with_prime),
            style = ArflixTypography.caption.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            ),
            color = TextPrimary
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MetaPill(text: String) {
    Box(
        modifier = Modifier
            .background(
                color = Color.White.copy(alpha = 0.2f),
                shape = RoundedCornerShape(2.dp)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = ArflixTypography.caption.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            ),
            color = TextPrimary
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ImdbSvgRatingBadge(
    rating: String,
    imageLoader: ImageLoader,
    ratingFontSize: Int,
    logoWidth: Dp,
    logoHeight: Dp,
    textShadow: Shadow,
    badgeNumber: Boolean = false
) {
    val context = LocalContext.current
    val request = remember(context) {
        ImageRequest.Builder(context)
            .data(R.raw.logo_imdb_rectangle)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .allowRgb565(false)
            .build()
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = "IMDb",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .width(logoWidth)
                .height(logoHeight)
        )
        if (badgeNumber) {
            HeroMetadataBadge(rating)
        } else Text(
            text = rating,
            style = ArflixTypography.caption.copy(
                fontSize = ratingFontSize.sp,
                fontWeight = FontWeight.Bold,
                shadow = textShadow
            ),
            color = Color.White,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ImdbBadge(rating: String) {
    // Kept for compatibility but not strictly in new hero design
    Box(
        modifier = Modifier
            .background(
                color = Color(0xFFF5C518), // IMDb yellow
                shape = RoundedCornerShape(4.dp)
            )
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "IMDb",
                style = ArflixTypography.caption.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black
                )
            )
            Text(
                text = rating,
                style = ArflixTypography.caption.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black
                )
            )
        }
    }
}

@Composable
private fun HomeRailLoadingIndicator() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        androidx.compose.material3.CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            color = resolveAccentColor(ArvioSkin.colors.accent),
            strokeWidth = 2.dp
        )
        Text(
            text = stringResource(R.string.home_loading_more),
            style = ArflixTypography.caption,
            color = TextSecondary
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ContentRow(
    category: Category,
    cardLogoUrls: Map<String, String>,
    isCurrentRow: Boolean,
    isRanked: Boolean = false,
    usePosterCards: Boolean = false,
    startPadding: androidx.compose.ui.unit.Dp = 12.dp,
    categoryHasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    smoothScrolling: Boolean = true,
    onLoadMore: () -> Unit = {},
    focusedItemIndex: Int,
    isFastScrolling: Boolean,
    featuredTrailerKey: String? = null,
    featuredTrailerDelayMs: Long = 0L,
    featuredTrailerVolume: Float = 0f,
    lookupIptvProgramBackdrop: (String, Long?, Long?, String?) -> Flow<String?> = { _, _, _, _ -> flowOf(null) },
    onItemClick: (MediaItem) -> Unit,
    onItemFocused: (MediaItem, Int) -> Unit
) = TraceHomeComposition("StreamNet.Home.ContentRow.compose") {
    val isCollectionRow = category.id.startsWith("collection_row_")
    val effectiveCategoryHasMore = canPaginateHomeCategory(category.id, categoryHasMore)
    val rowState = rememberLazyListState()
    val density = LocalDensity.current
    val isContinueWatching = category.id == "continue_watching"
    val isRecentlyWatchedSeries = category.id == HomeViewModel.RECENTLY_WATCHED_SERIES_CATEGORY_ID
    // Poster rows felt too tight vertically when focused. Instead of adding more
    // row spacing (which made the section layout feel loose), slightly reduce the
    // poster card width so the 1.05x focus zoom has more breathing room inside the
    // existing row spacing. ~5% smaller than before.
    val effectivePosterMode = if (isCollectionRow) {
        category.items.firstOrNull()?.collectionTileShape == CollectionTileShape.POSTER
    } else {
        usePosterCards
    }
    val cardAspectRatio = if (effectivePosterMode) 2f / 3f else 16f / 9f
    val itemWidth = if (effectivePosterMode) 105.dp else 210.dp
    val itemSpacing = 14.dp
    val itemsToRender = remember(category.items) {
        if (category.items.isEmpty()) {
            (1..8).map { index ->
                MediaItem(
                    id = -index,
                    title = "",
                    mediaType = MediaType.MOVIE,
                    isPlaceholder = true
                )
            }
        } else {
            val realItems = category.items.filterNot { it.isPlaceholder }
            realItems.ifEmpty { category.items }
        }
    }
    val itemKeys = remember(category.id, itemsToRender) {
        stableHomeRowItemKeys(category.id, itemsToRender)
    }
    // The list keeps the first visible item in place when items arrive in front of it (continue
    // watching, recently watched); a resting row must show the new first item again.
    val previousFirstKey = remember(category.id) { arrayOfNulls<String>(1) }
    LaunchedEffect(itemKeys, isCurrentRow) {
        val first = itemKeys.firstOrNull()
        val previous = previousFirstKey[0]
        previousFirstKey[0] = first
        if (isCurrentRow || previous == null || previous == first) return@LaunchedEffect
        if (rowState.firstVisibleItemIndex > 0 || rowState.firstVisibleItemScrollOffset > 0) {
            rowState.scrollToItem(0)
        }
    }
    val isRtlLayout = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val totalItems = itemsToRender.size
    val maxFirstIndex = remember(totalItems) {
        (totalItems - 1).coerceAtLeast(0)
    }
    val isScrollable = totalItems > 1
    val itemSpanPx = remember(density, itemWidth, itemSpacing) {
        with(density) { (itemWidth + itemSpacing).toPx().coerceAtLeast(1f) }
    }
    val isIptvCategory = category.id == HomeViewModel.FAVORITE_TV_CATEGORY_ID ||
        category.id == HomeViewModel.RECENT_TV_CATEGORY_ID
    val hasFeaturedCard = canExpandHomeCardToFeatured(
        categoryId = category.id,
        isIptvCategory = isIptvCategory,
        usesPosterCards = effectivePosterMode,
        trailerKey = featuredTrailerKey,
    )
    // Tracks which item index has held focus long enough to expand.
    // Using an index (not a boolean) means the derived `featuredExpanded`
    // evaluates to false immediately in the same composition frame when
    // focusedItemIndex changes — no async LaunchedEffect reset needed.
    // Without this, the new card briefly saw featuredExpanded=true
    // (stale from the previous card) and rendered at 380dp, causing a
    // layout overshoot in the LazyRow before snapping back.
    var featuredExpandedForIndex by remember { mutableIntStateOf(-1) }
    val featuredExpanded = hasFeaturedCard && isCurrentRow &&
        featuredExpandedForIndex == focusedItemIndex && focusedItemIndex >= 0
    val context = LocalContext.current
    val trailerExtractor = remember {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            TrailerPlayerEntryPoint::class.java
        ).inAppYouTubeExtractor()
    }
    // Pre-warm the URL cache the moment a card gets focus — races ahead of the
    // expansion delay so the cache is populated by the time the card expands.
    LaunchedEffect(focusedItemIndex, featuredTrailerKey) {
        val key = featuredTrailerKey ?: return@LaunchedEffect
        if (!hasFeaturedCard || !isCurrentRow || focusedItemIndex < 0) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            try { trailerExtractor.extractPlaybackSource("https://www.youtube.com/watch?v=$key") }
            catch (_: Exception) {}
        }
    }
    LaunchedEffect(focusedItemIndex, hasFeaturedCard) {
        featuredExpandedForIndex = -1
        if (hasFeaturedCard && isCurrentRow && focusedItemIndex >= 0) {
            delay(featuredTrailerDelayMs.coerceAtLeast(500L))
            featuredExpandedForIndex = focusedItemIndex
        }
    }
    val railFocusOverlayEligible = !isIptvCategory && isCurrentRow && isScrollable && focusedItemIndex >= 0 && totalItems > 0 &&
        !hasFeaturedCard &&
        focusedItemIndex <= maxFirstIndex
    // Scroll position changes every frame while the rail animates; derivedStateOf
    // limits recomposition to the moments this boolean actually flips.
    val focusedItemAtRailStart by remember(rowState, focusedItemIndex) {
        derivedStateOf {
            focusedItemIndex == rowState.firstVisibleItemIndex &&
                rowState.firstVisibleItemScrollOffset == 0
        }
    }
    val railFocusOverlayActive = railFocusOverlayEligible && focusedItemAtRailStart
    val focusedCardIndex = if (railFocusOverlayActive) {
        -1
    } else {
        focusedItemIndex
    }
    val railFocusShape = rememberArvioCardShape(ArvioSkin.radius.md)
    val railEndPadding = lockedHomeRailEndPadding(
        itemWidth = itemWidth,
        startPadding = startPadding,
        minimum = itemWidth + 30.dp
    )
    val latestOnItemClick = rememberUpdatedState(onItemClick)
    val latestOnItemFocused = rememberUpdatedState(onItemFocused)
    // Keep focused card anchored by scrolling the row on every focus change.
    // Use smooth scroll (animated) for D-pad moves to avoid abrupt jumps.
    var lastScrollIndex by remember { mutableIntStateOf(-1) }
    var lastScrollOffset by remember { mutableIntStateOf(-1) }
    LaunchedEffect(isCurrentRow, category.id) {
        lastScrollIndex = -1
        lastScrollOffset = -1
    }
    LaunchedEffect(isCurrentRow, focusedItemIndex, totalItems) {
        if (!isCurrentRow || focusedItemIndex < 0 || totalItems == 0) return@LaunchedEffect

        val currentFirstIndex = rowState.firstVisibleItemIndex.coerceAtMost(maxFirstIndex)
        val currentFirstOffset = rowState.firstVisibleItemScrollOffset
        // TV rows should behave like a stable focus rail: the focused tile stays
        // in the first visible slot while D-pad Right moves the row underneath it.
        // Allowing a leading comfort item made focus sit on the second tile.
        val scrollTargetIndex = when {
            !isScrollable || lastScrollIndex == -1 -> focusedItemIndex.coerceAtMost(maxFirstIndex)
            focusedItemIndex != currentFirstIndex -> focusedItemIndex.coerceAtLeast(0)
            else -> currentFirstIndex
        }.coerceAtMost(maxFirstIndex)

        val extraOffset = 0

        if (lastScrollIndex == scrollTargetIndex && lastScrollOffset == extraOffset) return@LaunchedEffect
        val isFirstScroll = lastScrollIndex == -1
        lastScrollIndex = scrollTargetIndex
        lastScrollOffset = extraOffset

        if (isFirstScroll) {
            // First time we jump directly to the correct position (no animation)
            rowState.scrollToItem(index = scrollTargetIndex, scrollOffset = extraOffset)
            return@LaunchedEffect
        }

        val currentLastIndex = rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: currentFirstIndex
        val targetOutsideViewport = focusedItemIndex < currentFirstIndex || focusedItemIndex > currentLastIndex
        val jumpDistance = abs(scrollTargetIndex - currentFirstIndex)
        val offsetDelta = abs(extraOffset - currentFirstOffset)
        if (jumpDistance > 7) {
            rowState.scrollToItem(index = scrollTargetIndex, scrollOffset = extraOffset)
        } else if (
            scrollTargetIndex != currentFirstIndex ||
            targetOutsideViewport ||
            offsetDelta > 1
        ) {
            if (smoothScrolling) {
                val deltaPx = ((scrollTargetIndex - currentFirstIndex) * itemSpanPx) + (extraOffset - currentFirstOffset)
                rowState.animateHomeScrollDelta(
                    deltaPx = deltaPx,
                    durationMillis = when {
                        isFastScrolling -> 115
                        jumpDistance >= 3 -> 180
                        else -> 150
                    },
                    isRtl = isRtlLayout
                )
                if (
                    !isFastScrolling && (
                        rowState.firstVisibleItemIndex != scrollTargetIndex ||
                            abs(rowState.firstVisibleItemScrollOffset - extraOffset) > 6
                        )
                ) {
                    rowState.scrollToItem(index = scrollTargetIndex, scrollOffset = extraOffset)
                }
            } else {
                rowState.scrollToItem(index = scrollTargetIndex, scrollOffset = extraOffset)
            }
        } else {
            rowState.scrollToItem(index = scrollTargetIndex, scrollOffset = extraOffset)
        }
    }

    Column(
        modifier = Modifier
            .padding(bottom = 12.dp)
    ) {
        // Section title - clean white text, aligned with cards
        Row(
            modifier = Modifier.padding(start = startPadding, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = localizedCategoryTitle(category),
                style = ArflixTypography.sectionTitle.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.8f),
                        offset = androidx.compose.ui.geometry.Offset(1f, 1f),
                        blurRadius = 4f
                    )
                ),
                color = Color.White
            )
            if (isLoadingMore) {
                HomeRailLoadingIndicator()
            }
        }

        // Cards row - clipped to hide previous items when scrolling
        val clipModifier = if (isContinueWatching) Modifier else Modifier.clipToBounds()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .arvioManualBringIntoViewBoundary()
                .then(clipModifier)
        ) {
            LazyRow(
                state = rowState,
                modifier = Modifier.arvioDpadFocusGroup(enableFocusRestorer = false),
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = railEndPadding,
                    top = 8.dp,
                    bottom = 8.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(itemSpacing),
                userScrollEnabled = false
            ) {
                itemsIndexed(
                    itemsToRender,
                    key = { index, _ -> itemKeys[index] },
                    contentType = { index, item ->
                        when {
                            item.isPlaceholder -> "placeholder_card"
                            isCollectionRow -> "collection_tile"
                            isRanked && index < 10 -> "${item.mediaType.name}_ranked_card"
                            else -> "${item.mediaType.name}_card"
                        }
                    }
                ) { index, item ->
                if (item.isPlaceholder) {
                    LaunchedEffect(item.id) {
                        onLoadMore()
                    }
                } else if (effectiveCategoryHasMore && index >= itemsToRender.size - 5) {
                    LaunchedEffect(itemsToRender.size) {
                        onLoadMore()
                    }
                }
                val itemIsFocused = isCurrentRow && index == focusedCardIndex
                val currentItem = rememberUpdatedState(item)
                val onCardFocused = remember(index) {
                    { latestOnItemFocused.value(currentItem.value, index) }
                }
                val onCardClick = remember {
                    { latestOnItemClick.value(currentItem.value) }
                }
                if (isRanked && index < 10) {
                    val cardLogoUrl = if (isCollectionRow) null else cardLogoUrls["${item.mediaType}_${item.id}"]
                    val rankedExpanded = hasFeaturedCard && itemIsFocused && featuredExpanded
                    if (rankedExpanded) {
                        // Expanded: fresh Animatable starting at itemWidth so the expansion
                        // animates in from the card's resting size. This branch is only entered
                        // after the 500ms focus-settle delay, so the Animatable is always new.
                        val expandAnim = remember { Animatable(itemWidth.value) }
                        LaunchedEffect(Unit) {
                            expandAnim.animateTo(380f, spring())
                        }
                        val expandedWidth = expandAnim.value.dp
                        Box(modifier = Modifier.width(expandedWidth)) {
                            FeaturedMediaCard(
                                item = item,
                                width = expandedWidth,
                                height = 146.dp,
                                trailerKey = featuredTrailerKey,
                                trailerDelayMs = 0L,
                                trailerVolume = featuredTrailerVolume,
                                onClick = onCardClick,
                            )
                            TopRankRibbon(
                                rank = index + 1,
                                isFocused = itemIsFocused,
                                compact = !effectivePosterMode,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .zIndex(2f)
                                    .padding(start = 8.dp)
                            )
                        }
                    } else if (!item.isPlaceholder && (isIptvCategory || item.status?.startsWith("iptv:") == true)) {
                        IptvHomeCard(
                            item = item,
                            width = itemWidth,
                            matchLandscapeFootprint = true,
                            isFocused = itemIsFocused && !railFocusOverlayActive,
                            lookupBackdrop = lookupIptvProgramBackdrop,
                            onFocused = onCardFocused,
                            onClick = onCardClick,
                        )
                    } else {
                        // Collapsed: plain constant width — no animation state, no frame delay.
                        // The LazyRow item is immediately itemWidth, same as non-ranked cards,
                        // so the scroll delta is always computed against the correct layout.
                        Box(modifier = Modifier.width(itemWidth)) {
                            ArvioMediaCard(
                                item = item,
                                width = itemWidth,
                                isLandscape = !effectivePosterMode,
                                logoImageUrl = cardLogoUrl,
                                showLogoImage = true,
                                raiseOnFocus = !isFastScrolling,
                                showProgress = false,
                                showEpisodeInfo = isRecentlyWatchedSeries,
                                showWatched = shouldShowWatchedBadge(category.id),
                                showTitle = isCollectionRow && !item.collectionHideTitle,
                                isFocusedOverride = itemIsFocused && !railFocusOverlayActive,
                                focusedScale = 1f,
                                enableFocusedImageSwap = !isCollectionRow && !isFastScrolling,
                                animateFocus = false,
                                enableSystemFocus = false,
                                onFocused = onCardFocused,
                                onClick = onCardClick,
                            )
                            TopRankRibbon(
                                rank = index + 1,
                                isFocused = itemIsFocused,
                                compact = !effectivePosterMode,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .zIndex(2f)
                                    .padding(start = 8.dp)
                            )
                        }
                    }
                } else {
                    val cardLogoUrl = if (isCollectionRow) null else cardLogoUrls["${item.mediaType}_${item.id}"]
                    val cardExpanded = hasFeaturedCard && itemIsFocused && featuredExpanded
                    val animatedCardWidth by animateDpAsState(
                        targetValue = if (cardExpanded) 380.dp else itemWidth,
                        animationSpec = if (cardExpanded) spring() else snap(),
                        label = "featuredCardWidth"
                    )
                    if (!item.isPlaceholder && (isIptvCategory || item.status?.startsWith("iptv:") == true)) {
                        IptvHomeCard(
                            item = item,
                            width = itemWidth,
                            matchLandscapeFootprint = true,
                            isFocused = itemIsFocused && !railFocusOverlayActive,
                            lookupBackdrop = lookupIptvProgramBackdrop,
                            onFocused = onCardFocused,
                            onClick = onCardClick,
                        )
                    } else if (cardExpanded) {
                        FeaturedMediaCard(
                            item = item,
                            width = animatedCardWidth,
                            height = 146.dp,
                            trailerKey = featuredTrailerKey,
                            trailerDelayMs = 0L,
                            trailerVolume = featuredTrailerVolume,
                            onClick = onCardClick,
                        )
                    } else {
                        // Normal card — not focused, not yet expanded, or hasFeaturedCard off
                        ArvioMediaCard(
                            item = item,
                            width = itemWidth,
                            isLandscape = !effectivePosterMode,
                            logoImageUrl = cardLogoUrl,
                            showLogoImage = true,
                            raiseOnFocus = !isFastScrolling,
                            showProgress = isContinueWatching,
                            showEpisodeInfo = isRecentlyWatchedSeries,
                            showWatched = shouldShowWatchedBadge(category.id),
                            showTitle = isCollectionRow && !item.collectionHideTitle,
                            isFocusedOverride = itemIsFocused && !railFocusOverlayActive,
                            focusedScale = 1f,
                            enableFocusedImageSwap = !isCollectionRow && !isFastScrolling,
                            animateFocus = false,
                            enableSystemFocus = false,
                            onFocused = onCardFocused,
                            onClick = onCardClick,
                        )
                    }
                }
                }
                if (isLoadingMore && effectiveCategoryHasMore &&
                    itemsToRender.any { !it.isPlaceholder }
                ) {
                    items(
                        count = 3,
                        key = { index -> "${category.id}:loading_more:$index" },
                        contentType = { "pagination_skeleton" }
                    ) {
                        PlaceholderCard(
                            width = itemWidth,
                            isLandscape = !effectivePosterMode,
                            showTitle = false,
                            showSubtitle = false
                        )
                    }
                }
            }
            if (railFocusOverlayActive) {
                ArvioFocusableSurface(
                    modifier = Modifier
                        .padding(start = startPadding, top = 8.dp)
                        .width(itemWidth)
                        .aspectRatio(cardAspectRatio)
                        .zIndex(4f),
                    shape = railFocusShape,
                    backgroundColor = Color.Transparent,
                    outlineColor = ArvioSkin.colors.focusOutline,
                    outlineWidth = 2.5.dp,
                    focusedScale = 1f,
                    pressedScale = 0.97f,
                    animateFocus = false,
                    enableSystemFocus = false,
                    isFocusedOverride = true
                ) {
                    // Empty by design: this keeps the D-pad focus ring anchored to
                    // the first rail slot while the selected item scrolls under it.
                }
            }
        }  // Close Box
    }  // Close Column
}

@Composable
private fun IptvHomeCard(
    item: MediaItem,
    width: Dp,
    matchLandscapeFootprint: Boolean = false,
    isFocused: Boolean,
    lookupBackdrop: (String, Long?, Long?, String?) -> Flow<String?>,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) = TraceHomeComposition("StreamNet.Home.IPTVCard.compose") {
    val isMobile = LocalDeviceType.current.isTouchDevice()
    var logoGradient by remember(item.image, item.title) {
        mutableStateOf(iptvLogoFallbackGradient(item.title))
    }
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }
    val backdropUrl by produceState<String?>(
        null,
        item.id,
        item.image,
        item.backdrop,
        item.liveProgramTitle,
        item.liveProgramStartMs,
        item.liveProgramEndMs,
        item.liveProgramDescription,
    ) {
        value = null
        val title = item.liveProgramTitle?.takeIf { it.isNotBlank() } ?: return@produceState
        lookupBackdrop(title, item.liveProgramStartMs, item.liveProgramEndMs, item.liveProgramDescription).collect { value = it }
    }
    val categoryBackdropUrl = remember(item.subtitle, item.backdrop, item.image) {
        item.backdrop
            ?.takeIf { it.isNotBlank() && it != item.image }
            ?: iptvHomeCategoryBackdrop(item.subtitle)
    }
    val hasProgramBackdrop = !backdropUrl.isNullOrBlank()
    val programBackdropAlpha = if (hasProgramBackdrop && !isMobile) 0.9f else 1f
    val programScrimMidAlpha = if (hasProgramBackdrop && !isMobile) 0.3f else 0.2f
    val start = item.liveProgramStartMs
    val end = item.liveProgramEndMs
    val progress = if (start != null && end != null && end > start) {
        ((nowMs - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
    } else 0f
    val minsLeft = end?.let { ((it - nowMs) / 60_000L).coerceAtLeast(0L) }
    val shape = RoundedCornerShape(8.dp)
    val accent = resolveAccentColor(fallback = AccentRed)

    ArvioFocusableSurface(
        modifier = Modifier
            .width(width)
            .then(
                if (matchLandscapeFootprint) Modifier.aspectRatio(16f / 9f)
                else Modifier.height(154.dp)
            ),
        shape = shape,
        backgroundColor = Color(0xFF12151A),
        outlineColor = accent,
        outlineWidth = 2.dp,
        focusedScale = 1f,
        animateFocus = false,
        enableSystemFocus = false,
        isFocusedOverride = isFocused,
        onClick = onClick,
        onLongClick = onLongClick,
        onFocusChanged = { if (it) onFocused() },
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(logoGradient))
                )
                if (!backdropUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = backdropUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().alpha(programBackdropAlpha),
                    )
                } else if (!categoryBackdropUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = categoryBackdropUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().alpha(0.9f),
                    )
                } else if (item.image.isNotBlank()) {
                    AsyncImage(
                        model = item.image,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = 0.26f
                                scaleX = 1.16f
                                scaleY = 1.16f
                            },
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.22f)),
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.58f to Color(0xFF12151A).copy(alpha = if (hasProgramBackdrop) programScrimMidAlpha else 0.3f),
                            1f to Color(0xFF12151A).copy(alpha = 0.85f),
                        )
                    )
                )
                if (item.image.isNotBlank()) {
                    AsyncImage(
                        model = item.image,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        onSuccess = { success ->
                            logoGradient = iptvLogoGradient(success.result.drawable, item.title)
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 7.dp, end = 7.dp)
                            .size(if (hasProgramBackdrop) 38.dp else 58.dp)
                            .alpha(1f),
                    )
                }
                Box(
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(AccentRed, RoundedCornerShape(3.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(stringResource(R.string.live_badge_live), style = ArflixTypography.caption.copy(fontSize = 7.sp, fontWeight = FontWeight.Black), color = Color.White)
                }
            }
            Column(
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, style = ArflixTypography.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.Black), color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(item.liveProgramTitle ?: stringResource(R.string.live_status_guide_pending), style = ArflixTypography.caption.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (start != null && end != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(formatIptvCardClock(start), style = ArflixTypography.caption.copy(fontSize = 7.sp), color = Color.White.copy(alpha = 0.58f))
                        LinearProgressIndicator(
                            progress = { progress },
                            color = accent,
                            trackColor = Color.White.copy(alpha = 0.12f),
                            modifier = Modifier.weight(1f).height(2.dp).clip(RoundedCornerShape(99.dp)),
                        )
                        if (minsLeft != null && minsLeft > 0) {
                            Text(stringResource(R.string.live_label_minutes_left, minsLeft), style = ArflixTypography.caption.copy(fontSize = 7.sp), color = accent)
                        }
                    }
                }
                item.liveNextProgramTitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) {
                                append(stringResource(R.string.live_badge_next))
                            }
                            append("  ")
                            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.62f))) {
                                append(it)
                            }
                        },
                        style = ArflixTypography.caption.copy(fontSize = 7.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun iptvHomeCategoryBackdrop(groupName: String?): String? =
    liveChannelFallbackArtwork(groupName = groupName, countryCode = null)
        ?.takeUnless { it.isCountryFlag }
        ?.assetPath

private fun iptvLogoFallbackGradient(seed: String): List<Color> {
    val hue = (seed.hashCode().toLong().let { if (it < 0L) -it else it } % 360L).toFloat()
    return listOf(
        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.58f, 0.42f))),
        Color(android.graphics.Color.HSVToColor(floatArrayOf((hue + 28f) % 360f, 0.68f, 0.24f))),
        Color(0xFF12151A),
    )
}

private fun iptvLogoGradient(
    drawable: android.graphics.drawable.Drawable,
    seed: String,
): List<Color> {
    return runCatching {
        val bitmap = android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val previousBounds = android.graphics.Rect(drawable.bounds)
        drawable.setBounds(0, 0, bitmap.width, bitmap.height)
        drawable.draw(canvas)
        drawable.bounds = previousBounds

        var red = 0L
        var green = 0L
        var blue = 0L
        var weight = 0L
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = android.graphics.Color.alpha(pixel)
                if (alpha < 48) continue
                val pixelRed = android.graphics.Color.red(pixel)
                val pixelGreen = android.graphics.Color.green(pixel)
                val pixelBlue = android.graphics.Color.blue(pixel)
                val brightness = (pixelRed + pixelGreen + pixelBlue) / 3
                if (brightness > 246 || brightness < 8) continue
                red += pixelRed * alpha
                green += pixelGreen * alpha
                blue += pixelBlue * alpha
                weight += alpha
            }
        }
        bitmap.recycle()
        if (weight == 0L) return@runCatching iptvLogoFallbackGradient(seed)

        val average = android.graphics.Color.rgb(
            (red / weight).toInt(),
            (green / weight).toInt(),
            (blue / weight).toInt(),
        )
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(average, hsv)
        val primary = android.graphics.Color.HSVToColor(
            floatArrayOf(hsv[0], hsv[1].coerceAtLeast(0.42f), 0.42f)
        )
        val secondary = android.graphics.Color.HSVToColor(
            floatArrayOf((hsv[0] + 24f) % 360f, hsv[1].coerceAtLeast(0.5f), 0.22f)
        )
        listOf(Color(primary), Color(secondary), Color(0xFF12151A))
    }.getOrElse {
        iptvLogoFallbackGradient(seed)
    }
}

private fun formatIptvCardClock(timestampMs: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestampMs))
