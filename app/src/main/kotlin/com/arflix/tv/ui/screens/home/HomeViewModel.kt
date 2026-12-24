package com.arflix.tv.ui.screens.home

import android.util.Log

import android.app.ActivityManager
import android.content.Context
import com.arflix.tv.util.settingsDataStore
import androidx.compose.runtime.mutableStateMapOf
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import com.arflix.tv.data.model.Category
import com.arflix.tv.data.model.CatalogConfig
import com.arflix.tv.data.model.CatalogKind
import com.arflix.tv.data.model.CatalogSourceType
import com.arflix.tv.data.model.CollectionGroupKind
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.model.NextEpisode
import com.arflix.tv.data.model.SportsAddonCapabilities
import com.arflix.tv.R
import com.arflix.tv.data.repository.MediaRepository
import com.arflix.tv.data.repository.cleanIptvArtworkTitle
import com.arflix.tv.data.repository.normalizeIptvArtworkTitle
import com.arflix.tv.data.repository.TraktRepository
import com.arflix.tv.data.repository.TraktSyncService
import com.arflix.tv.data.repository.ContinueWatchingItem
import com.arflix.tv.data.repository.ContinueWatchingUpdate
import com.arflix.tv.data.repository.ContinueWatchingUpdates
import com.arflix.tv.data.repository.CatalogRepository
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.LauncherContinueWatchingRepository
import com.arflix.tv.data.repository.ProfileManager
import com.arflix.tv.data.repository.SportsRepository
import com.arflix.tv.data.repository.StreamRepository
import com.arflix.tv.data.repository.IptvRepository
import com.arflix.tv.data.repository.isEnabledVodStreamingAddon
import com.arflix.tv.data.repository.needsRichCurrentEpg
import com.arflix.tv.data.repository.HomeServerRepository
import com.arflix.tv.data.repository.CloudSyncStatus
import com.arflix.tv.data.repository.CollectionTemplateManifest
import com.arflix.tv.data.repository.GenreFanartRepository
import com.arflix.tv.data.repository.WatchHistoryRepository
import com.arflix.tv.data.repository.WatchlistRepository
import com.arflix.tv.data.repository.sync.TrackingFeature
import com.arflix.tv.ui.screens.tv.live.liveChannelFallbackArtwork
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.Constants
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.LAST_APP_LANGUAGE_KEY
import com.arflix.tv.util.detectDeviceType
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import androidx.tracing.trace
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancelAndJoin
import java.text.SimpleDateFormat
import java.text.Normalizer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.abs

internal fun newestFirstChannelIds(channelIds: List<String>): List<String> =
    channelIds.asReversed().map { it.trim() }.filter { it.isNotBlank() }.distinct()

internal fun <T> recentlyWatchedFirst(keys: List<T>, changedAt: Map<T, Long>): List<T> =
    keys.asReversed().sortedByDescending { changedAt[it] ?: 0L }

internal suspend fun awaitHomeArtworkIdle(
    lastNavigationMs: () -> Long,
    nowMs: () -> Long,
    quietPeriodMs: Long = 1_000L
) {
    while (true) {
        val lastNavigation = lastNavigationMs()
        if (lastNavigation <= 0L) return
        val remaining = quietPeriodMs - (nowMs() - lastNavigation).coerceAtLeast(0L)
        if (remaining <= 0L) return
        delay(remaining)
    }
}

internal fun preserveStartupHomeHero(
    state: HomeUiState,
    incomingHero: MediaItem?,
    incomingLogo: String?
): HomeUiState {
    val current = state.heroItem?.takeUnless { it.isPlaceholder }
    val incoming = incomingHero?.takeUnless { it.isPlaceholder }
    val hero = current?.let { mergeHomeHeroMetadata(it, incoming) } ?: incoming
    val sameIncoming = hero != null && incoming != null &&
        hero.id == incoming.id && hero.mediaType == incoming.mediaType
    return state.copy(
        heroItem = hero,
        heroLogoUrl = if (current != null) {
            state.heroLogoUrl ?: incomingLogo.takeIf { sameIncoming }
        } else {
            incomingLogo.takeIf { incoming != null }
        }
    )
}

internal fun mergeHomeHeroMetadata(incoming: MediaItem, visible: MediaItem?): MediaItem {
    if (visible == null || incoming.id != visible.id || incoming.mediaType != visible.mediaType) return incoming
    return incoming.copy(
        image = incoming.image.ifBlank { visible.image },
        backdrop = incoming.backdrop?.takeIf { it.isNotBlank() } ?: visible.backdrop,
        year = incoming.year.ifBlank { visible.year },
        genreIds = incoming.genreIds.ifEmpty { visible.genreIds },
        duration = incoming.duration.takeIf { it.isNotBlank() && it != "0m" } ?: visible.duration,
        releaseDate = incoming.releaseDate?.takeIf { it.isNotBlank() } ?: visible.releaseDate,
        imdbRating = incoming.imdbRating.ifBlank { visible.imdbRating },
        tmdbRating = incoming.tmdbRating.ifBlank { visible.tmdbRating },
        certification = incoming.certification?.takeIf { it.isNotBlank() } ?: visible.certification,
        budget = incoming.budget?.takeIf { it > 0L } ?: visible.budget,
        overview = incoming.overview.ifBlank { visible.overview },
        primaryNetworkLogo = incoming.primaryNetworkLogo ?: visible.primaryNetworkLogo,
    )
}

internal fun normalizeLogoCacheLanguage(language: String): String =
    language.ifBlank { "en-US" }
        .replace('_', '-')
        .replace("iw", "he")
        .lowercase(Locale.US)

internal fun isLogoCacheLanguageCurrent(cachedLanguage: String?, contentLanguage: String): Boolean =
    cachedLanguage != null &&
        normalizeLogoCacheLanguage(cachedLanguage) == normalizeLogoCacheLanguage(contentLanguage)

internal class HomeTrailerCache(private val maxEntries: Int = 64) {
    private data class Entry(val trailerKey: String?, val retryAfterMs: Long)
    private val entries = object : LinkedHashMap<String, Entry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun trailerKey(identity: String): String? = entries[identity]?.trailerKey

    @Synchronized
    fun shouldLoad(identity: String, nowMs: Long): Boolean {
        val entry = entries[identity] ?: return true
        return entry.trailerKey == null && nowMs >= entry.retryAfterMs
    }

    @Synchronized
    fun record(identity: String, trailerKey: String?, nowMs: Long) {
        entries[identity] = Entry(trailerKey, nowMs + 60_000L)
    }

    @Synchronized
    fun clear() = entries.clear()
}

internal data class HomeWatchedBadgeState(
    val isWatched: Boolean,
    val isPartiallyWatched: Boolean,
)

internal fun resolveHomeWatchedBadgeState(
    item: MediaItem,
    watchedMovies: Set<Int>,
    watchedEpisodeCount: Int,
    seriesEpisodeCount: Int? = item.seriesEpisodeCount,
): HomeWatchedBadgeState = when (item.mediaType) {
    MediaType.MOVIE -> HomeWatchedBadgeState(
        isWatched = item.id in watchedMovies,
        isPartiallyWatched = false,
    )
    MediaType.TV -> {
        val isComplete = seriesEpisodeCount != null &&
            seriesEpisodeCount > 0 &&
            watchedEpisodeCount >= seriesEpisodeCount
        HomeWatchedBadgeState(
            isWatched = isComplete,
            isPartiallyWatched = watchedEpisodeCount > 0 && !isComplete,
        )
    }
}

private const val RECENT_TV_HOME_ITEM_LIMIT = 10
private const val HOME_TV_GUIDE_WINDOW_MS = 48L * 60L * 60_000L
internal fun isIptvLiveHomeCategory(categoryId: String): Boolean =
    categoryId == HomeViewModel.FAVORITE_TV_CATEGORY_ID ||
        categoryId == HomeViewModel.RECENT_TV_CATEGORY_ID

internal fun isAvailableInXtreamVod(
    item: MediaItem,
    availability: IptvRepository.XtreamVodAvailability,
): Boolean = availability.contains(item)

/** Collection rails the IPTV-only Home keeps; each tile is filtered to what the provider library holds. */
internal val IPTV_ONLY_COLLECTION_ROW_IDS = setOf(
    "collection_row_service",
    "collection_row_franchise",
    "collection_row_decade",
    "collection_row_movie_genre",
    "collection_row_tv_genre",
)

private fun isIptvOnlyCollectionCategory(category: Category): Boolean =
    category.id in IPTV_ONLY_COLLECTION_ROW_IDS

/**
 * Rows that announce unreleased titles. They can never be part of the provider's VOD library, so the
 * IPTV-only availability filter would always empty and drop them.
 */
internal val IPTV_ONLY_INFORMATIONAL_CATEGORY_IDS = setOf("coming_soon", "upcoming_series")

internal fun recentTvHomeChannelIds(channelIds: List<String>): List<String> =
    newestFirstChannelIds(channelIds).take(RECENT_TV_HOME_ITEM_LIMIT)

internal fun mergeIptvHomeCategories(
    current: List<Category>,
    freshById: Map<String, Category>,
    catalogOrder: List<String>,
): List<Category> {
    val tvCategoryIds = setOf(HomeViewModel.FAVORITE_TV_CATEGORY_ID, HomeViewModel.RECENT_TV_CATEGORY_ID)
    val renderedOrder = catalogOrder.map { catalogId ->
        catalogId.replaceFirst("collection_rail_", "collection_row_")
    }
    val merged = current.filterNot { it.id in tvCategoryIds }.toMutableList()
    renderedOrder.forEachIndexed { orderIndex, categoryId ->
        if (categoryId !in tvCategoryIds) return@forEachIndexed
        val category = freshById[categoryId] ?: return@forEachIndexed
        val laterCatalogIds = renderedOrder.drop(orderIndex + 1).toSet()
        val insertionIndex = merged.indexOfFirst { it.id in laterCatalogIds }
            .takeIf { it >= 0 }
            ?: merged.size
        merged.add(insertionIndex, category)
    }
    return merged
}

internal fun orderHomeCategories(
    categories: List<Category>,
    catalogOrder: List<String>,
): List<Category> {
    val renderedOrder = catalogOrder.map { catalogId ->
        catalogId.replaceFirst("collection_rail_", "collection_row_")
    }
    val categoriesById = categories.associateBy { it.id }
    val orderedIds = renderedOrder.toSet()
    val continueWatching = categories.filter { it.id == "continue_watching" }
    val ordered = renderedOrder.mapNotNull(categoriesById::get)
    val remaining = categories.filter {
        it.id != "continue_watching" && it.id !in orderedIds
    }
    return continueWatching + ordered + remaining
}

internal class HomeReloadGate {
    private var running = false
    private var pending = false

    fun request(): Boolean {
        if (running) {
            pending = true
            return false
        }
        running = true
        return true
    }

    fun finish(): Boolean {
        val reload = pending
        reset()
        return reload
    }

    fun reset() {
        running = false
        pending = false
    }
}

internal class HomeCategoryBatcher(
    private val scope: CoroutineScope,
    private val publish: (List<Category>) -> Unit,
    private val windowMs: Long = 120L
) {
    private val pending = LinkedHashMap<String, Category>()
    private var flushJob: Job? = null

    fun offer(category: Category, immediately: Boolean) {
        pending[category.id] = category
        if (immediately) {
            flush()
        } else if (flushJob == null) {
            flushJob = scope.launch {
                delay(windowMs)
                flush()
            }
        }
    }

    fun flush() {
        flushJob?.cancel()
        flushJob = null
        if (pending.isEmpty()) return
        val batch = pending.values.toList()
        pending.clear()
        publish(batch)
    }

    fun cancel() {
        flushJob?.cancel()
        flushJob = null
        pending.clear()
    }
}

internal fun mergeReadyHomeCategory(
    current: List<Category>,
    ready: Category,
    catalogOrder: List<String>,
): List<Category> {
    if (ready.id !in catalogOrder || ready.items.isEmpty()) return current
    val byId = current.associateBy { it.id }.toMutableMap()
    val existing = byId[ready.id]
    byId[ready.id] = if (existing != null && existing.items.size > ready.items.size &&
        existing.items.take(ready.items.size).map { "${it.mediaType}:${it.id}" } ==
        ready.items.map { "${it.mediaType}:${it.id}" }
    ) {
        ready.copy(items = ready.items + existing.items.drop(ready.items.size))
    } else ready
    return orderHomeCategories(byId.values.toList(), catalogOrder)
}

private val HOME_SERVICE_CATALOG_TITLES = setOf(
    "netflix", "prime video", "prime", "apple tv+", "apple tv plus",
    "apple tv", "disney+", "disney plus", "paramount+", "paramount plus",
    "hbo max", "max", "hulu", "shudder", "jiohotstar", "sonyliv",
    "sky", "crunchyroll", "peacock",
)

internal fun preserveLiveHomeRows(
    current: List<Category>,
    incoming: List<Category>,
    catalogOrder: List<String>,
    keepContinueWatchingPlaceholders: Boolean = true,
): List<Category> {
    fun isLiveRow(category: Category): Boolean =
        category.id == "continue_watching" || isIptvLiveHomeCategory(category.id)
    // A placeholder-only Continue Watching row is only worth keeping while a source (Trakt) may still
    // deliver data; otherwise it would shimmer forever above the real rows.
    fun isDeadContinueWatchingPlaceholder(category: Category): Boolean =
        !keepContinueWatchingPlaceholders &&
            category.id == "continue_watching" &&
            category.items.none { !it.isPlaceholder }
    return orderHomeCategories(
        incoming.filterNot(::isLiveRow) +
            current.filter { isLiveRow(it) && !isDeadContinueWatchingPlaceholder(it) },
        catalogOrder,
    )
}

internal fun resolveCachedCollectionCatalog(
    item: MediaItem,
    catalogsByMediaId: Map<Int, CatalogConfig>,
    catalogById: (String) -> CatalogConfig?,
): CatalogConfig? {
    catalogsByMediaId[item.id]?.let { return it }
    val status = item.status ?: return null
    if (!status.startsWith("collection:")) return null
    val catalogId = status.removePrefix("collection:").takeIf { it.isNotBlank() } ?: return null
    return catalogById(catalogId)
}

@androidx.compose.runtime.Immutable
data class HomeUiState(
    val isLoading: Boolean = false,
    val isInitialLoad: Boolean = true,
    // True while IPTV-only Home waits for the provider library index; nothing else can be shown yet.
    val iptvOnlyLoading: Boolean = false,
    val iptvOnlyMode: Boolean = false,
    val categories: List<Category> = emptyList(),
    val collectionRows: List<HomeCollectionRow> = emptyList(),
    val error: String? = null,
    // Current hero (may update during transitions)
    val heroItem: MediaItem? = null,
    val heroLogoUrl: String? = null,
    val heroTrailerKey: String? = null,
    val trailerAutoPlay: Boolean = false,
    val trailerSoundEnabled: Boolean = false,
    val trailerDelaySeconds: Int = 2,
    val trailerInCards: Boolean = true,
    val trailerCinemaMode: Boolean = false,
    // Home hero metadata visibility toggles (issue #72)
    val showBudget: Boolean = true,
    val showCertification: Boolean = true,
    val autoScrollHomeOverview: Boolean = false,
    val heroOverviewOverride: String? = null,
    val cardLogoUrls: Map<String, String> = emptyMap(),
    // Previous hero for crossfade (Phase 2.1)
    val previousHeroItem: MediaItem? = null,
    val previousHeroLogoUrl: String? = null,
    // Transition state for animations
    val isHeroTransitioning: Boolean = false,
    val isAuthenticated: Boolean = false,
    val clockFormat: String = "24h",
    // Cloud sync status for the indicator on the home top bar
    val syncStatus: com.arflix.tv.data.repository.CloudSyncStatus = com.arflix.tv.data.repository.CloudSyncStatus.NOT_SIGNED_IN,
    // Toast
    val toastMessage: String? = null,
    val toastType: ToastType = ToastType.INFO,
    // App Updates
    val updateStatus: com.arflix.tv.updater.UpdateStatus = com.arflix.tv.updater.UpdateStatus.Idle,
    val showAppUpdateDialog: Boolean = false,
    val showUnknownSourcesDialog: Boolean = false,
    val hasUpdateBadge: Boolean = false,
    val categoryHasMoreMap: Map<String, Boolean> = emptyMap(),
    val loadingCategoryIds: Set<String> = emptySet(),
    val smoothScrolling: Boolean = true,
    val homeBillboard: Boolean = false,
    val homeBillboardSource: String = "mix"
)

internal fun projectHomeForIptvOnlyMode(
    state: HomeUiState,
    enabled: Boolean,
    availability: IptvRepository.XtreamVodAvailability? = null,
    filteredCollectionRows: List<HomeCollectionRow>? = null,
): HomeUiState {
    if (!enabled) return state
    val iptvCollectionRows = filteredCollectionRows ?: state.collectionRows.filter { row ->
        row.id in IPTV_ONLY_COLLECTION_ROW_IDS
    }
    val availableCollectionIds = iptvCollectionRows
        .flatMap { it.items }
        .mapTo(HashSet(), CatalogConfig::id)
    val categories = state.categories.mapNotNull { category ->
        when {
            category.id == "continue_watching" -> category
            isIptvLiveHomeCategory(category.id) -> category
            category.id in IPTV_ONLY_INFORMATIONAL_CATEGORY_IDS -> category
            availability == null -> null
            category.id.startsWith("collection_row_") -> category
                .takeIf(::isIptvOnlyCollectionCategory)
                ?.let { collectionCategory ->
                    if (filteredCollectionRows == null) {
                        collectionCategory
                    } else {
                        collectionCategory.copy(
                            items = collectionCategory.items.filter { item ->
                                item.status?.removePrefix("collection:") in availableCollectionIds
                            }
                        ).takeIf { it.items.isNotEmpty() }
                    }
                }
            else -> category.copy(
                items = category.items.filter { item ->
                    item.isHomeServer || isAvailableInXtreamVod(item, availability)
                }
            ).takeIf { it.items.isNotEmpty() }
        }
    }
    val iptvItems = categories.flatMap(Category::items)
    val currentHero = state.heroItem?.takeIf { hero ->
        iptvItems.any { it.id == hero.id && it.mediaType == hero.mediaType }
    }
    val hero = currentHero ?: iptvItems.firstOrNull()
    val heroChanged = hero?.id != state.heroItem?.id
    return state.copy(
        categories = categories,
        collectionRows = iptvCollectionRows,
        heroItem = hero,
        heroLogoUrl = if (heroChanged) null else state.heroLogoUrl,
        heroTrailerKey = null,
        previousHeroItem = null,
        previousHeroLogoUrl = null,
        isHeroTransitioning = false,
        iptvOnlyLoading = availability == null,
        iptvOnlyMode = true,
        categoryHasMoreMap = state.categoryHasMoreMap.filterKeys { categoryId ->
            categories.any { it.id == categoryId }
        },
    )
}

@androidx.compose.runtime.Immutable
data class HomeCollectionRow(
    val id: String,
    val title: String,
    val items: List<CatalogConfig>
)

internal fun compactHomeCategoriesForCache(
    categories: List<Category>,
    maxItemsPerCategory: Int
): List<Category> = categories.mapNotNull { category ->
    val items = category.items
        .asSequence()
        .filter { item -> !item.isPlaceholder && item.title.isNotBlank() && item.title != "Unknown" }
        .take(maxItemsPerCategory)
        .toList()
    category.copy(items = items).takeIf { items.isNotEmpty() }
}

internal fun appendUniqueHomePageItems(
    latestItems: List<MediaItem>,
    incomingItems: List<MediaItem>,
): List<MediaItem> {
    val seen = latestItems.mapTo(HashSet(latestItems.size)) { "${it.mediaType.name}_${it.id}" }
    return latestItems + incomingItems.filter { item ->
        seen.add("${item.mediaType.name}_${item.id}")
    }
}

enum class ToastType {
    SUCCESS, ERROR, INFO
}

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val catalogRepository: CatalogRepository,
    private val streamRepository: StreamRepository,
    private val sportsRepository: SportsRepository,
    private val traktRepository: TraktRepository,
    private val remoteSyncManager: com.arflix.tv.data.repository.sync.RemoteSyncManager,
    private val traktSyncService: TraktSyncService,
    private val iptvRepository: IptvRepository,
    private val homeServerRepository: HomeServerRepository,
    private val genreFanartRepository: GenreFanartRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val watchlistRepository: WatchlistRepository,
    private val cloudSyncRepository: CloudSyncRepository,
    private val launcherContinueWatchingRepository: LauncherContinueWatchingRepository,
    private val continueWatchingUpdates: ContinueWatchingUpdates,
    private val realtimeSyncManager: com.arflix.tv.data.repository.RealtimeSyncManager,
    private val profileManager: ProfileManager,
    private val appUpdateRepository: com.arflix.tv.updater.AppUpdateRepository,
    private val apkDownloader: com.arflix.tv.updater.ApkDownloader,
    private val updatePreferences: com.arflix.tv.updater.UpdatePreferences,
    private val updateStatusManager: com.arflix.tv.updater.UpdateStatusManager,
    private val youTubeExtractor: com.arflix.tv.data.api.InAppYouTubeExtractor,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val imageLoader: ImageLoader by lazy(LazyThreadSafetyMode.NONE) {
        context.imageLoader
    }

    private data class HeroDetailsSnapshot(
        val duration: String,
        val releaseDate: String?,
        val imdbRating: String,
        val tmdbRating: String,
        val certification: String?,
        val budget: Long?,
        val overview: String,
        val primaryNetworkLogo: String? = null,
        val fullyLoaded: Boolean = false,
        val year: String = "",
        val image: String = "",
        val backdrop: String? = null,
        val genreIds: List<Int> = emptyList()
    )

    private data class CategoryPaginationState(
        var loadedCount: Int = 0,
        var hasMore: Boolean = true,
        var isLoading: Boolean = false
    )

    // IPTV favorite channels — maps MediaItem.id (Int hash) to channel data
    private val iptvChannelMap = ConcurrentHashMap<Int, com.arflix.tv.data.model.IptvChannel>()
    private val _sportsHomeRows = MutableStateFlow(sportsRepository.defaultHomeRows())
    val sportsHomeRows: StateFlow<List<Category>> = combine(
        _sportsHomeRows,
        catalogRepository.observeCatalogs().map { catalogs ->
            catalogs.map { it.id }.toSet()
        }.distinctUntilChanged()
    ) { rows, visibleIds ->
        rows.filter { it.id in visibleIds }
    }.let { flow ->
        val state = MutableStateFlow<List<Category>>(emptyList())
        viewModelScope.launch { flow.collect { state.value = it } }
        state.asStateFlow()
    }
    private var selectedSportsCategoryId: String? = null

    /** The library's watchlist, for the "For you" strip on Home. */
    val watchlistItems: StateFlow<List<MediaItem>> get() = watchlistRepository.watchlistItems

    companion object {
        const val RECENTLY_WATCHED_MOVIES_CATEGORY_ID = "recently_watched_movies"
        const val RECENTLY_WATCHED_SERIES_CATEGORY_ID = "recently_watched_series"
        const val FAVORITE_TV_CATEGORY_ID = "favorite_tv"
        const val RECENT_TV_CATEGORY_ID = "recent_tv"
        /** Prefix used in MediaItem.status to identify IPTV items. */
        const val IPTV_STATUS_PREFIX = "iptv:"
        private const val TOP_10_ITEM_LIMIT = 10
        private val HARD_CAPPED_TOP_10_CATALOG_IDS = setOf(
            "top10_movies_today",
            "top10_shows_today"
        )
    }

    /** Check if a MediaItem represents an IPTV channel. */
    fun isIptvItem(item: MediaItem): Boolean = item.status?.startsWith(IPTV_STATUS_PREFIX) == true

    fun isCollectionItem(item: MediaItem): Boolean = item.status?.startsWith("collection:") == true

    fun isSportsHomeItem(item: MediaItem): Boolean =
        SportsAddonCapabilities.isSportsHomeStatus(item.status)

    fun withSportsHomeRows(
        categories: List<Category>,
        sportsRows: List<Category>
    ): List<Category> = sportsRepository.mergeSportsRows(categories, sportsRows)

    fun openSportsHomeItem(
        item: MediaItem,
        onNavigateToSettings: () -> Unit,
        onNavigateToPlayer: (MediaType, Int, String, String?, String?) -> Unit
    ) {
        val status = item.status.orEmpty()
        viewModelScope.launch {
            val addons = streamRepository.installedAddons.first()
            val hasSportsAddon = addons.any { addon ->
                addon.isInstalled &&
                    addon.isEnabled &&
                    SportsAddonCapabilities.isSportsLiveTvAddon(addon)
            }

            when {
                SportsAddonCapabilities.isSportsEventStatus(status) -> {
                    if (!hasSportsAddon) {
                        showSportsToast(context.getString(R.string.home_sports_addon_required), ToastType.INFO)
                        onNavigateToSettings()
                        return@launch
                    }
                    if (!item.badge.equals("LIVE", ignoreCase = true)) {
                        showSportsToast(context.getString(R.string.home_sports_event_not_live), ToastType.INFO)
                        return@launch
                    }
                    showSportsToast(context.getString(R.string.home_sports_opening), ToastType.INFO)
                    val playback = sportsRepository.resolvePlayback(status, item.title)
                    if (playback == null) {
                        showSportsToast(context.getString(R.string.home_sports_playback_failed), ToastType.ERROR)
                    } else {
                        onNavigateToPlayer(
                            MediaType.TV,
                            playback.mediaId,
                            playback.streamUrl,
                            playback.addonId,
                            playback.sourceName
                        )
                    }
                }

                SportsAddonCapabilities.isSportsCategoryStatus(status) -> {
                    if (!hasSportsAddon) {
                        showSportsToast(context.getString(R.string.home_sports_addon_required), ToastType.INFO)
                        onNavigateToSettings()
                        return@launch
                    }
                    selectedSportsCategoryId = sportsRepository.selectedSportIdFromStatus(status)
                    _sportsHomeRows.value = sportsRepository.buildHomeRows(addons, selectedSportsCategoryId)
                }

                else -> {
                    showSportsToast(context.getString(R.string.home_sports_addon_required), ToastType.INFO)
                    onNavigateToSettings()
                }
            }
        }
    }

    private fun showSportsToast(message: String, type: ToastType) {
        _uiState.value = _uiState.value.copy(
            toastMessage = message,
            toastType = type
        )
    }

    /** Returns the service / franchise hero-video URL for a focused collection tile, or null. */
    fun getCollectionHeroVideoUrl(item: MediaItem): String? {
        if (!isCollectionItem(item)) return null
        return resolveCollectionCatalog(item)?.collectionHeroVideoUrl
            ?.takeIf { it.isNotBlank() }
    }

    fun getCollectionHeroImageUrl(item: MediaItem): String? {
        if (!isCollectionItem(item)) return null
        val catalog = resolveCollectionCatalog(item)
        return catalog?.collectionHeroImageUrl
            ?.takeIf { it.isNotBlank() }
            ?: catalog?.collectionCoverImageUrl?.takeIf { it.isNotBlank() }
    }

    private fun isActionableMediaItem(item: MediaItem): Boolean {
        // Non-actionable items are expected during filtering: invalid IDs cannot be opened,
        // placeholders are synthetic UI entries, and collection tiles use their own handling.
        return item.id > 0 && !item.isPlaceholder && !isCollectionItem(item) && !isSportsHomeItem(item)
    }

    private fun continueWatchingKey(mediaType: MediaType, id: Int): String {
        return "${mediaType.name}:$id"
    }

    private suspend fun applyContinueWatchingDismissals(
        items: List<ContinueWatchingItem>
    ): List<ContinueWatchingItem> {
        val cloudFiltered = try {
            traktRepository.filterDismissedContinueWatchingItems(items)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            items
        }
        return cloudFiltered.filter { item ->
            val key = continueWatchingKey(item.mediaType, item.id)
            val dismissedAt = dismissedContinueWatchingAt[key] ?: return@filter true
            if (item.updatedAtMs > dismissedAt) {
                dismissedContinueWatchingAt.remove(key)
                true
            } else {
                false
            }
        }
    }

    private fun isHardCappedTop10Catalog(categoryId: String): Boolean {
        return categoryId in HARD_CAPPED_TOP_10_CATALOG_IDS
    }

    private fun Category.withTop10CapIfNeeded(): Category {
        return if (isHardCappedTop10Catalog(id) && items.size > TOP_10_ITEM_LIMIT) {
            copy(items = items.take(TOP_10_ITEM_LIMIT))
        } else {
            this
        }
    }

    private suspend fun isCatalogPosterMode(catalogId: String): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val prefs = context.settingsDataStore.data.first()
                val profileId = profileManager.getProfileIdSync().ifBlank { "default" }

                // 1. Check specific row layout mode
                val rowKey = "home:$catalogId"
                val normalizedRowKey = com.arflix.tv.ui.components.normalizeCatalogueRowLayoutKey(rowKey)
                val rowPrefKey = stringPreferencesKey(
                    "profile_${profileId}_catalogue_row_layout_${normalizedRowKey}"
                )
                val rowValue = prefs[rowPrefKey]
                if (rowValue != null) {
                    return@withContext rowValue.trim().equals("Poster", ignoreCase = true)
                }

                // 2. Check profile global default card layout mode
                val profilePrefKey = stringPreferencesKey("profile_${profileId}_card_layout_mode")
                val profileValue = prefs[profilePrefKey]
                if (profileValue != null) {
                    return@withContext profileValue.trim().equals("Poster", ignoreCase = true)
                }

                // 3. Check legacy global default card layout mode
                val legacyPrefKey = stringPreferencesKey("card_layout_mode")
                val legacyValue = prefs[legacyPrefKey]
                if (legacyValue != null) {
                    return@withContext legacyValue.trim().equals("Poster", ignoreCase = true)
                }

                // Default fallback
                false
            } catch (e: Exception) {
                if (e is CancellationException) throw e

                false
            }
        }
    }

    private suspend fun catalogInitialLimit(catalog: CatalogConfig): Int {
        if (isHardCappedTop10Catalog(catalog.id)) return TOP_10_ITEM_LIMIT

        if (isCatalogPosterMode(catalog.id)) {
            // Dynamic limit calculation for portrait (poster) catalogs
            val screenWidthDp = context.resources.configuration.screenWidthDp
            val posterWidth = if (isTvDevice) 119 else 124
            val posterSpacing = if (isTvDevice) 14 else 10
            val padding = 16

            // Calculate how many items fit on the screen
            val fitCount = (screenWidthDp - padding) / (posterWidth + posterSpacing)

            // We want to load at least 12 items, or fitCount + 2 (comfort items), whichever is larger
            return maxOf(12, fitCount + 2)
        }

        return initialCategoryItemCap
    }

    private suspend fun getCategoryPageSize(categoryId: String): Int {
        if (isCatalogPosterMode(categoryId)) {
            // Dynamic limit calculation for portrait (poster) catalogs
            val screenWidthDp = context.resources.configuration.screenWidthDp
            val posterWidth = if (isTvDevice) 119 else 124
            val posterSpacing = if (isTvDevice) 14 else 10
            val padding = 16

            // Calculate how many items fit on the screen
            val fitCount = (screenWidthDp - padding) / (posterWidth + posterSpacing)

            // We want to load at least 12 items, or fitCount + 2 (comfort items), whichever is larger
            return maxOf(12, fitCount + 2)
        }
        return categoryPageSize
    }

    private fun continueWatchingShowKey(item: ContinueWatchingItem): String {
        return continueWatchingKey(item.mediaType, item.id)
    }

    private fun parseContinueWatchingUpdatedAt(primary: String?, fallback: String? = null): Long {
        fun parse(value: String?): Long {
            if (value.isNullOrBlank()) return 0L
            return try {
                java.time.Instant.parse(value).toEpochMilli()
            } catch (e: Exception) {
                if (e is CancellationException) throw e

                0L
            }
        }
        return maxOf(parse(primary), parse(fallback))
    }

    private fun needsContinueWatchingArtworkRepair(item: ContinueWatchingItem): Boolean {
        return item.posterPath.isNullOrBlank() ||
            item.backdropPath.isNullOrBlank() ||
            item.overview.isBlank() ||
            item.durationSeconds <= 0L ||
            item.year.isBlank() ||
            needsEpisodeCounts(item)
    }

    private fun needsEpisodeCounts(item: ContinueWatchingItem): Boolean =
        item.mediaType == MediaType.TV && item.totalEpisodes <= 0

    private fun episodeCountsKey(item: ContinueWatchingItem): String =
        "${item.mediaType}:${item.id}:${item.season ?: -1}:${item.episode ?: -1}"

    private fun withKnownEpisodeCounts(items: List<ContinueWatchingItem>): List<ContinueWatchingItem> =
        items.map { item ->
            if (!needsEpisodeCounts(item)) return@map item
            val known = knownEpisodeCounts[episodeCountsKey(item)] ?: return@map item
            item.copy(totalEpisodes = known.first, watchedEpisodes = known.second)
        }

    private fun rememberEpisodeCounts(items: List<ContinueWatchingItem>) {
        items.forEach { item ->
            if (item.mediaType == MediaType.TV && item.totalEpisodes > 0) {
                knownEpisodeCounts[episodeCountsKey(item)] = item.totalEpisodes to item.watchedEpisodes
            }
        }
    }

    private suspend fun repairContinueWatchingMetadataIfNeeded(
        rawItems: List<ContinueWatchingItem>,
        prioritizeFirstItem: Boolean = false,
    ): List<ContinueWatchingItem> {
        val items = withKnownEpisodeCounts(rawItems)
        if (items.none(::needsContinueWatchingArtworkRepair) && !prioritizeFirstItem) return items
        return try {
            coroutineScope {
                val semaphore = Semaphore(5)
                items.mapIndexed { index, original ->
                    async(networkDispatcher) {
                        if (!needsContinueWatchingArtworkRepair(original) && !(prioritizeFirstItem && index == 0)) {
                            return@async original
                        }
                        semaphore.withPermit {
                            val details = runCatching {
                                if (original.mediaType == MediaType.MOVIE) {
                                    mediaRepository.getMovieDetails(original.id)
                                } else {
                                    mediaRepository.getTvDetails(original.id)
                                }
                            }.getOrNull() ?: return@withPermit original
                            // Only the show's episode counts are missing for most cards. They come from the
                            // same enrichment the first card already used, and only the counts are taken
                            // over so the artwork does not change under the user.
                            val counted = if (needsEpisodeCounts(original)) {
                                runCatching { traktRepository.enrichContinueWatchingItems(listOf(original)).firstOrNull() }
                                    .getOrNull()
                            } else {
                                null
                            }
                            mergeContinueWatchingVisuals(
                                preferred = original.copy(
                                    title = details.title.ifBlank { original.title },
                                    // Existing artwork stays; the TMDB images only fill what is missing.
                                    backdropPath = original.backdropPath?.takeIf { it.isNotBlank() } ?: details.backdrop,
                                    posterPath = original.posterPath?.takeIf { it.isNotBlank() }
                                        ?: details.image.ifBlank { null },
                                    totalEpisodes = counted?.totalEpisodes ?: original.totalEpisodes,
                                    watchedEpisodes = counted?.watchedEpisodes ?: original.watchedEpisodes,
                                    year = details.year.ifBlank { original.year },
                                    releaseDate = details.releaseDate.orEmpty().ifBlank { original.releaseDate },
                                    overview = details.overview.ifBlank { original.overview },
                                    imdbRating = details.imdbRating.ifBlank { original.imdbRating },
                                    tmdbRating = details.tmdbRating.ifBlank { original.tmdbRating },
                                    duration = details.duration.ifBlank { original.duration },
                                    budget = details.budget ?: original.budget,
                                ),
                                fallback = original,
                            )
                        }
                    }
                }
                    .awaitAll()
                    .ifEmpty { items }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            AppLogger.recordException(
                throwable = error,
                context = mapOf(
                    "error_area" to "ContinueWatching",
                    "cw_phase" to "metadata_repair"
                )
            )
            items
        }
    }

    private fun overviewLooksTruncated(overview: String): Boolean {
        val value = overview.trim()
        return value.isBlank() || value.endsWith("...") || value.length < 140
    }

    private suspend fun resolveBestOverview(item: MediaItem, candidateOverview: String): String {
        val base = candidateOverview.trim()
        if (!overviewLooksTruncated(base) || item.title.isBlank()) {
            return base
        }

        val searchMatches = try {
            mediaRepository.search(item.title)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val bestMatch = searchMatches
            .filter { match -> match.overview.isNotBlank() }
            .maxByOrNull { match ->
                val titleBonus = if (match.title.equals(item.title, ignoreCase = true)) 1_000 else 0
                val typeBonus = if (match.mediaType == item.mediaType) 120 else 0
                val qualityBonus = if (!overviewLooksTruncated(match.overview)) 80 else 0
                titleBonus + typeBonus + qualityBonus + match.overview.length
            }

        val improved = bestMatch?.overview?.trim().orEmpty()
        return if (
            improved.isNotBlank() &&
            (improved.length > base.length || (!improved.endsWith("...") && base.endsWith("...")))
        ) {
            improved
        } else {
            base
        }
    }

    private suspend fun resolvePrimaryNetworkLogo(mediaType: MediaType, mediaId: Int): String? {
        return runCatching {
            mediaRepository.getStreamingServices(
                mediaType = mediaType,
                mediaId = mediaId,
                preferredRegion = Locale.getDefault().country
            )
        }.getOrNull()
            ?.services
            ?.firstOrNull()
            ?.logoUrl
            ?.takeIf { it.isNotBlank() }
    }

    private fun heroDetailsKey(item: MediaItem): String = "${item.mediaType}_${item.id}"

    private fun MediaItem.withHeroDetails(snapshot: HeroDetailsSnapshot): MediaItem {
        return copy(
            year = snapshot.year.ifBlank { year },
            genreIds = snapshot.genreIds.ifEmpty { genreIds },
            image = snapshot.image.ifBlank { image },
            backdrop = snapshot.backdrop?.takeIf { it.isNotBlank() } ?: backdrop,
            duration = snapshot.duration.takeIf { it.isNotBlank() && it != "0m" } ?: duration,
            releaseDate = snapshot.releaseDate?.takeIf { it.isNotBlank() } ?: releaseDate,
            imdbRating = snapshot.imdbRating.ifEmpty { imdbRating },
            tmdbRating = snapshot.tmdbRating.ifEmpty { tmdbRating },
            certification = snapshot.certification?.takeIf { it.isNotBlank() } ?: certification,
            budget = snapshot.budget?.takeIf { it > 0L } ?: budget,
            overview = snapshot.overview.ifBlank { overview },
            primaryNetworkLogo = snapshot.primaryNetworkLogo ?: primaryNetworkLogo
        )
    }

    private fun snapshotFromCachedFullItem(item: MediaItem): HeroDetailsSnapshot? {
        val cached = mediaRepository.getCachedFullItem(item.mediaType, item.id) ?: return null
        return HeroDetailsSnapshot(
            duration = cached.duration,
            releaseDate = cached.releaseDate,
            imdbRating = cached.imdbRating,
            tmdbRating = cached.tmdbRating,
            certification = cached.certification,
            budget = cached.budget,
            overview = cached.overview,
            primaryNetworkLogo = cached.primaryNetworkLogo,
            fullyLoaded = false,
            year = cached.year,
            image = cached.image,
            backdrop = cached.backdrop,
            genreIds = cached.genreIds
        )
    }

    private fun getCachedHeroDetailsSnapshot(item: MediaItem): HeroDetailsSnapshot? {
        val key = heroDetailsKey(item)
        return heroDetailsCache[key]
            ?: snapshotFromCachedFullItem(item)?.also { heroDetailsCache[key] = it }
    }

    private fun applyHeroDetailsSnapshotIfCurrent(item: MediaItem, snapshot: HeroDetailsSnapshot): Boolean {
        val currentHero = _uiState.value.heroItem
        if (currentHero?.id != item.id || currentHero.mediaType != item.mediaType) return false

        val updatedHero = currentHero.withHeroDetails(snapshot)
        if (updatedHero == currentHero && !_uiState.value.isHeroTransitioning) return false
        mediaRepository.cacheItem(updatedHero)
        _uiState.value = _uiState.value.copy(
            heroItem = updatedHero,
            heroOverviewOverride = snapshot.overview.ifBlank { updatedHero.overview },
            isHeroTransitioning = false
        )
        return true
    }

    private suspend fun loadHeroDetailsSnapshot(item: MediaItem): HeroDetailsSnapshot? {
        if (!isActionableMediaItem(item) || isIptvItem(item) || isCollectionItem(item)) {
            return null
        }

        return coroutineScope {
            val detailsDeferred = async {
                runCatching {
                    if (item.mediaType == MediaType.MOVIE) {
                        mediaRepository.getMovieDetails(item.id)
                    } else {
                        mediaRepository.getTvDetails(item.id)
                    }
                }.getOrNull()
            }
            val providerLogoDeferred = async {
                resolvePrimaryNetworkLogo(item.mediaType, item.id)
            }

            val details = detailsDeferred.await()
            val primaryNetworkLogo = providerLogoDeferred.await()
            if (details == null && primaryNetworkLogo == null) {
                return@coroutineScope null
            }

            val resolvedOverview = resolveBestOverview(
                item = item,
                candidateOverview = details?.overview?.ifBlank { item.overview } ?: item.overview
            )
            HeroDetailsSnapshot(
                duration = details?.duration.orEmpty(),
                releaseDate = details?.releaseDate,
                imdbRating = details?.imdbRating.orEmpty(),
                tmdbRating = details?.tmdbRating.orEmpty(),
                certification = details?.certification,
                budget = details?.budget,
                overview = resolvedOverview,
                primaryNetworkLogo = primaryNetworkLogo,
                fullyLoaded = details != null,
                year = details?.year.orEmpty(),
                image = details?.image.orEmpty(),
                backdrop = details?.backdrop,
                genreIds = details?.genreIds.orEmpty()
            )
        }
    }

    private fun isEpisodeAlreadyAired(rawAirDate: String): Boolean {
        val value = rawAirDate.trim()
        if (value.isEmpty()) return true
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            parser.isLenient = false
            val parsed = parser.parse(value) ?: return true
            parsed.time <= System.currentTimeMillis()
        } catch (e: Exception) {
                if (e is CancellationException) throw e

            true
        }
    }

    private suspend fun sanitizeContinueWatchingItems(
        items: List<ContinueWatchingItem>,
        allowNetwork: Boolean = true,
    ): List<ContinueWatchingItem> {
        val installedAddons = streamRepository.installedAddons.first()
        val nonLiveItems = items.filterNot { item ->
            SportsAddonCapabilities.isLiveStreamOrSportsItem(
                mediaType = item.mediaType,
                id = item.id,
                streamAddonId = item.streamAddonId,
                title = item.title,
                addons = installedAddons
            )
        }
        if (nonLiveItems.isEmpty()) return emptyList()

        val seasonEpisodesCache = HashMap<Pair<Int, Int>, List<com.arflix.tv.data.model.Episode>?>()

        return nonLiveItems.mapNotNull { item ->
            if (item.mediaType != MediaType.TV) {

                return@mapNotNull item
            }

            val season = item.season
            val episode = item.episode
            if (season == null || episode == null) {
                return@mapNotNull item
            }
            if (!allowNetwork) {
                return@mapNotNull item
            }

            val cacheKey = item.id to season
            val seasonEpisodes = if (seasonEpisodesCache.containsKey(cacheKey)) {
                seasonEpisodesCache[cacheKey]
            } else {
                val fetched = runCatching {
                    mediaRepository.getSeasonAirDates(item.id, season)
                }.getOrNull()
                seasonEpisodesCache[cacheKey] = fetched
                fetched
            }

            // If TMDB fetch failed, keep the item rather than silently dropping it.
            if (seasonEpisodes == null) {
                return@mapNotNull item
            }

            // If TMDB doesn't have episodes for this season yet (e.g., a brand-new
            // season premiere that Trakt knows about but TMDB hasn't indexed), keep
            // the item. Trakt's progress API is authoritative for "what to watch next."
            // The previous code dropped these items, causing shows with new season
            // premieres to silently disappear from Continue Watching.
            if (seasonEpisodes.isEmpty()) {
                return@mapNotNull item // Keep — TMDB may not have the season data yet
            }

            val matchedEpisode = seasonEpisodes.firstOrNull { it.episodeNumber == episode }
            if (matchedEpisode == null) {
                return@mapNotNull item // Keep — episode may not be on TMDB yet
            }

            if (item.isUpNext && !isEpisodeAlreadyAired(matchedEpisode.airDate)) {
                return@mapNotNull null
            }

            item.copy(
                episodeTitle = item.episodeTitle ?: matchedEpisode.name
            )
        }
    }

    /** Extract the IPTV channel ID from a MediaItem's status field. */
    fun getIptvChannelId(item: MediaItem): String? =
        item.status?.removePrefix(IPTV_STATUS_PREFIX)?.takeIf { it.isNotBlank() }

    /** Get the stream URL for an IPTV MediaItem. */
    fun getIptvStreamUrl(itemId: Int): String? = iptvChannelMap[itemId]?.streamUrl

    suspend fun lookupIptvProgramBackdrop(
        rawTitle: String,
        startUtcMillis: Long? = null,
        endUtcMillis: Long? = null,
        description: String? = null,
    ): String? {
        val durationMs = programDurationMs(startUtcMillis, endUtcMillis)
        return try {
            mediaRepository.lookupIptvProgramBackdrop(rawTitle, durationMs, description)
        } catch (e: java.io.IOException) {
            AppLogger.e("HomeVM", "IPTV backdrop lookup failed", e)
            null
        } catch (e: retrofit2.HttpException) {
            AppLogger.e("HomeVM", "IPTV backdrop lookup failed", e)
            null
        }
    }

    suspend fun lookupIptvProgramLogo(
        rawTitle: String,
        startUtcMillis: Long? = null,
        endUtcMillis: Long? = null,
        description: String? = null,
    ): String? {
        val durationMs = programDurationMs(startUtcMillis, endUtcMillis)
        return try {
            mediaRepository.lookupIptvProgramLogo(rawTitle, durationMs, description)
        } catch (e: java.io.IOException) {
            AppLogger.e("HomeVM", "IPTV logo lookup failed", e)
            null
        } catch (e: retrofit2.HttpException) {
            AppLogger.e("HomeVM", "IPTV logo lookup failed", e)
            null
        }
    }

    private fun programDurationMs(startUtcMillis: Long?, endUtcMillis: Long?): Long? =
        if (startUtcMillis != null && endUtcMillis != null && endUtcMillis > startUtcMillis) {
            endUtcMillis - startUtcMillis
        } else {
            null
        }

    fun observeIptvProgramBackdrop(
        rawTitle: String,
        startUtcMillis: Long? = null,
        endUtcMillis: Long? = null,
        description: String? = null,
    ) = mediaRepository.observeIptvProgramArtwork(
        rawTitle,
        programDurationMs(startUtcMillis, endUtcMillis),
        preferLogo = false,
        description = description,
    )

    fun observeIptvProgramLogo(
        rawTitle: String,
        startUtcMillis: Long? = null,
        endUtcMillis: Long? = null,
        description: String? = null,
    ) = mediaRepository.observeIptvProgramArtwork(
        rawTitle,
        programDurationMs(startUtcMillis, endUtcMillis),
        preferLogo = true,
        description = description,
    )

    private data class IptvProgramQuery(
        val cleanedTitle: String,
        val normalizedTitle: String,
        val releaseYear: Int?,
        val preferTvType: Boolean
    ) {
        val cacheKey: String = buildString {
            append(normalizedTitle)
            releaseYear?.let {
                append(":")
                append(it)
            }
        }
    }

    private data class IptvScoredCandidate(
        val item: MediaItem,
        val score: Int,
        val exactTitle: Boolean,
        val titleOverlap: Double
    )

    private fun parseIptvProgramQuery(rawTitle: String): IptvProgramQuery? {
        val releaseYear = IPTV_YEAR_REGEX.find(rawTitle)?.value?.toIntOrNull()
        val preferTv = IPTV_SEASON_EPISODE_REGEX.containsMatchIn(rawTitle)
        val cleaned = rawTitle
            .replace(IPTV_PAREN_CONTENT_REGEX, " ")
            .replace(IPTV_BRACKET_CONTENT_REGEX, " ")
            .replace(IPTV_NOISE_TOKEN_REGEX, " ")
            .replace(IPTV_YEAR_REGEX, " ")
            .replace(IPTV_MULTI_SPACE_REGEX, " ")
            .trim()
        if (cleaned.length < 3) return null
        val normalizedTitle = normalizeIptvTitle(cleaned)
        if (normalizedTitle.length < 3) return null
        return IptvProgramQuery(
            cleanedTitle = cleaned,
            normalizedTitle = normalizedTitle,
            releaseYear = releaseYear,
            preferTvType = preferTv
        )
    }

    private fun normalizeIptvTitle(value: String): String {
        val ascii = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(IPTV_DIACRITICS_REGEX, "")
        return ascii
            .lowercase(Locale.US)
            .replace("&", " and ")
            .replace(IPTV_NON_ALNUM_REGEX, " ")
            .replace(IPTV_ARTICLES_REGEX, " ")
            .replace(IPTV_MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun titleTokenOverlap(left: String, right: String): Double {
        val leftTokens = left.split(' ').filter { it.length > 1 }.toSet()
        val rightTokens = right.split(' ').filter { it.length > 1 }.toSet()
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) return 0.0
        val common = leftTokens.intersect(rightTokens).size.toDouble()
        return common / maxOf(leftTokens.size, rightTokens.size).toDouble()
    }

    private fun scoreIptvCandidate(query: IptvProgramQuery, item: MediaItem): IptvScoredCandidate {
        val normalizedCandidateTitle = normalizeIptvTitle(item.title)
        val exactTitle = normalizedCandidateTitle == query.normalizedTitle
        val overlap = titleTokenOverlap(query.normalizedTitle, normalizedCandidateTitle)

        var score = 0
        if (query.preferTvType) {
            score += if (item.mediaType == MediaType.TV) 70 else -180
        }

        when {
            exactTitle -> score += 220
            query.normalizedTitle in normalizedCandidateTitle || normalizedCandidateTitle in query.normalizedTitle -> score += 120
            overlap >= 0.8 -> score += 95
            overlap >= 0.6 -> score += 65
            overlap >= 0.4 -> score += 25
            else -> score -= 80
        }

        val candidateYear = item.releaseDate?.take(4)?.toIntOrNull() ?: item.year.toIntOrNull()
        if (query.releaseYear != null) {
            if (candidateYear == null) {
                score -= 20
            } else {
                val yearDelta = abs(query.releaseYear - candidateYear)
                when {
                    yearDelta == 0 -> score += 140
                    yearDelta == 1 -> score += 70
                    yearDelta == 2 -> score += 20
                    else -> score -= 220
                }
            }
        }

        score += ((item.popularity / 5f).toInt()).coerceIn(0, 40)

        return IptvScoredCandidate(
            item = item,
            score = score,
            exactTitle = exactTitle,
            titleOverlap = overlap
        )
    }

    private fun isAcceptableIptvCandidate(query: IptvProgramQuery, candidate: IptvScoredCandidate): Boolean {
        if (query.releaseYear != null) {
            return candidate.score >= IPTV_MIN_SCORE_WITH_YEAR
        }
        if (candidate.exactTitle) {
            return candidate.score >= IPTV_MIN_SCORE_EXACT_TITLE
        }
        return candidate.score >= IPTV_MIN_SCORE_FUZZY_TITLE && candidate.titleOverlap >= 0.6
    }

    private suspend fun searchIptvProgramCandidates(query: IptvProgramQuery): List<IptvScoredCandidate> {
        val searchQueries = buildList {
            add(query.cleanedTitle)
            query.releaseYear?.let { year -> add("${query.cleanedTitle} $year") }
        }.distinct()

        val languageOverrides = mutableListOf<String?>()
        languageOverrides += null
        val contentLanguage = mediaRepository.contentLanguage
        if (!contentLanguage.startsWith("en", ignoreCase = true)) {
            languageOverrides += "en-US"
        }

        val bestByKey = LinkedHashMap<String, IptvScoredCandidate>()
        for (searchQuery in searchQueries) {
            for (languageOverride in languageOverrides) {
                val results = runCatching {
                    if (languageOverride == null) {
                        mediaRepository.search(searchQuery)
                    } else {
                        mediaRepository.search(searchQuery, languageOverride = languageOverride)
                    }
                }.getOrDefault(emptyList())

                for (item in results) {
                    val candidate = scoreIptvCandidate(query, item)
                    val candidateKey = "${item.mediaType.name}:${item.id}"
                    val current = bestByKey[candidateKey]
                    if (current == null || candidate.score > current.score) {
                        bestByKey[candidateKey] = candidate
                    }
                }
            }
        }

        return bestByKey.values
            .sortedByDescending { it.score }
            .take(IPTV_SEARCH_CANDIDATE_LIMIT)
    }

    private fun iptvChannelToMediaItem(
        channel: com.arflix.tv.data.model.IptvChannel,
        epg: com.arflix.tv.data.model.IptvNowNext?
    ): MediaItem {
        val stableId = channel.id.hashCode() and 0x7FFFFFFF
        iptvChannelMap[stableId] = channel

        val nowProgram = epg?.now
        val nextProgram = epg?.next ?: epg?.later ?: epg?.upcoming?.firstOrNull()
        val timeFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).apply {
            timeZone = java.util.TimeZone.getDefault()
        }
        fun fmtRange(p: com.arflix.tv.data.model.IptvProgram): String {
            val s = timeFmt.format(java.util.Date(p.startUtcMillis))
            val e = timeFmt.format(java.util.Date(p.endUtcMillis))
            return "$s - $e"
        }
        val overviewParts = mutableListOf<String>()
        if (nowProgram != null) {
            overviewParts.add("Now: ${fmtRange(nowProgram)}  ${nowProgram.title}")
            if (!nowProgram.description.isNullOrBlank()) {
                overviewParts.add(nowProgram.description)
            }
        }
        if (nextProgram != null) {
            overviewParts.add("Next: ${fmtRange(nextProgram)}  ${nextProgram.title}")
        }

        return MediaItem(
            id = stableId,
            title = channel.name,
            subtitle = channel.group,
            overview = overviewParts.joinToString("\n").ifBlank { "Live TV" },
            mediaType = MediaType.TV,
            image = channel.logo ?: "",
            backdrop = liveChannelFallbackArtwork(channel)?.assetPath ?: channel.logo,
            badge = "LIVE",
            status = "$IPTV_STATUS_PREFIX${channel.id}",
            isOngoing = true,
            liveChannelNumber = channel.providerChannelNumber,
            liveProgramTitle = nowProgram?.title,
            liveProgramStartMs = nowProgram?.startUtcMillis,
            liveProgramEndMs = nowProgram?.endUtcMillis,
            liveProgramDescription = nowProgram?.description,
            liveNextProgramTitle = nextProgram?.title,
        )
    }

    private fun hasHomeGuideData(item: com.arflix.tv.data.model.IptvNowNext?): Boolean =
        item?.now != null ||
            item?.next != null ||
            item?.later != null ||
            item?.upcoming?.isNotEmpty() == true ||
            item?.recent?.isNotEmpty() == true

    private fun mergeHomeGuideSlices(
        primary: com.arflix.tv.data.model.IptvNowNext?,
        secondary: com.arflix.tv.data.model.IptvNowNext?,
    ): com.arflix.tv.data.model.IptvNowNext? {
        if (!hasHomeGuideData(primary)) return secondary
        if (!hasHomeGuideData(secondary)) return primary
        primary ?: return secondary
        secondary ?: return primary
        return com.arflix.tv.data.model.IptvNowNext(
            now = primary.now ?: secondary.now,
            next = primary.next ?: secondary.next,
            later = primary.later ?: secondary.later,
            upcoming = (primary.upcoming + secondary.upcoming)
                .distinctBy { "${it.startUtcMillis}:${it.endUtcMillis}:${it.title}" }
                .sortedBy { it.startUtcMillis },
            recent = (primary.recent + secondary.recent)
                .distinctBy { "${it.startUtcMillis}:${it.endUtcMillis}:${it.title}" }
                .sortedBy { it.startUtcMillis },
        )
    }

    /**
     * Favorite/Recent TV rows only depend on local IPTV caches. They must never wait for the
     * watched-state initialisation (Trakt/Supabase network calls) that the recently-watched rows need.
     */
    private suspend fun buildIptvTvCategories(): Map<String, Category> {
        val snapshot = iptvRepository.getMemoryCachedSnapshot()
            ?: iptvRepository.getCachedSnapshotOrNull()
            ?: return emptyMap()
        val favoriteIds = iptvRepository.observeFavoriteChannels().first().toHashSet()
        val recentIds = recentTvHomeChannelIds(
            iptvRepository.observeTvSessionState().first().recentChannelIds
        )
        val relevantIds = favoriteIds + recentIds
        if (relevantIds.isEmpty()) return emptyMap()

        iptvRepository.reDeriveCachedNowNext(relevantIds)
        val freshSnapshot = iptvRepository.getMemoryCachedSnapshot() ?: snapshot
        val nowMs = System.currentTimeMillis()
        val indexedGuide = iptvRepository.indexedGuideWindow(
            channelIds = relevantIds,
            startMs = nowMs - HOME_TV_GUIDE_WINDOW_MS,
            endMs = nowMs + HOME_TV_GUIDE_WINDOW_MS,
        )
        val homeNowNext = buildMap {
            relevantIds.forEach { channelId ->
                mergeHomeGuideSlices(
                    primary = indexedGuide[channelId],
                    secondary = freshSnapshot.nowNext[channelId],
                )?.let { put(channelId, it) }
            }
        }
        val channelsById = freshSnapshot.channels.associateBy { it.id }

        fun category(id: String, title: String, channels: List<com.arflix.tv.data.model.IptvChannel>): Category? {
            val items = channels.map { channel ->
                iptvChannelToMediaItem(channel, homeNowNext[channel.id])
            }
            return items.takeIf { it.isNotEmpty() }?.let { Category(id = id, title = title, items = it) }
        }

        return buildMap {
            category(
                FAVORITE_TV_CATEGORY_ID,
                "Favorite TV",
                freshSnapshot.channels.filter { it.id in favoriteIds }
            )?.let { put(it.id, it) }
            category(
                RECENT_TV_CATEGORY_ID,
                "Recently Watched TV",
                recentIds.mapNotNull(channelsById::get)
            )?.let { put(it.id, it) }
        }
    }

    private suspend fun buildRecentlyWatchedCategories(
        allowNetwork: Boolean = false,
        visibleCatalogIds: Set<String> = savedCatalogById.keys.toSet(),
    ): Map<String, Category> = coroutineScope {
        val watchedCatalogIds = setOf(
            RECENTLY_WATCHED_MOVIES_CATEGORY_ID,
            RECENTLY_WATCHED_SERIES_CATEGORY_ID,
        ).intersect(visibleCatalogIds)
        if (watchedCatalogIds.isEmpty()) return@coroutineScope emptyMap()
        runCatching { traktRepository.initializeWatchedCache() }
            .onFailure { error ->
                if (error is CancellationException) throw error
            }

        val (movieChanges, episodeChanges) = traktRepository.getLocalWatchedChangeTimes()
        val movieChangeTimes = movieChanges.mapNotNull { (key, timestamp) ->
            key.toIntOrNull()?.let { id -> id to timestamp }
        }.toMap()
        val watchedMovieIds = recentlyWatchedFirst(
            traktRepository.getWatchedMoviesFromCache().filter { it > 0 }.toList(),
            movieChangeTimes
        )
            .take(20)
        val watchedEpisodeKeys = recentlyWatchedFirst(
            traktRepository.getWatchedEpisodesFromCache().toList(),
            episodeChanges
        )
        val watchedSeriesIds = watchedEpisodeKeys
            .mapNotNull { key ->
                key.removePrefix("show_tmdb:")
                    .substringBefore(':')
                    .toIntOrNull()
                    ?.takeIf { it > 0 }
            }
            .distinct()
            .take(20)
        val latestWatchedEpisodeBySeries = watchedEpisodeKeys
            .mapNotNull { key ->
                val parts = key.removePrefix("show_tmdb:").split(':')
                if (parts.size != 3) return@mapNotNull null
                val seriesId = parts[0].toIntOrNull() ?: return@mapNotNull null
                val season = parts[1].toIntOrNull() ?: return@mapNotNull null
                val episode = parts[2].toIntOrNull() ?: return@mapNotNull null
                seriesId to (season to episode)
            }
            .distinctBy { it.first }
            .toMap()

        val detailSemaphore = kotlinx.coroutines.sync.Semaphore(5)
        val movies = watchedMovieIds.map { id ->
            async {
                runCatching {
                    detailSemaphore.withPermit {
                        if (allowNetwork) {
                            mediaRepository.getMovieDetails(id)
                        } else {
                            mediaRepository.getCachedFullItem(MediaType.MOVIE, id)
                                ?: mediaRepository.getCachedItem(MediaType.MOVIE, id)
                        }
                    }
                }
                    .getOrNull()
                    ?.copy(isWatched = true)
            }
        }.awaitAll().filterNotNull()

        val series = watchedSeriesIds.map { id ->
            async {
                runCatching {
                    detailSemaphore.withPermit {
                        if (allowNetwork) {
                            mediaRepository.getTvDetails(id)
                        } else {
                            mediaRepository.getCachedFullItem(MediaType.TV, id)
                                ?: mediaRepository.getCachedItem(MediaType.TV, id)
                        }
                    }
                }
                    .getOrNull()
                    ?.copy(
                        isWatched = true,
                        nextEpisode = latestWatchedEpisodeBySeries[id]?.let { (season, episode) ->
                            NextEpisode(
                                id = 0,
                                seasonNumber = season,
                                episodeNumber = episode,
                                name = "Episode $episode",
                            )
                        },
                    )
            }
        }.awaitAll().filterNotNull()

        buildMap {
            if (RECENTLY_WATCHED_MOVIES_CATEGORY_ID in watchedCatalogIds && movies.isNotEmpty()) {
                put(
                    RECENTLY_WATCHED_MOVIES_CATEGORY_ID,
                    Category(
                        id = RECENTLY_WATCHED_MOVIES_CATEGORY_ID,
                        title = "Recently Watched Movies",
                        items = movies,
                    )
                )
            }
            if (RECENTLY_WATCHED_SERIES_CATEGORY_ID in watchedCatalogIds && series.isNotEmpty()) {
                put(
                    RECENTLY_WATCHED_SERIES_CATEGORY_ID,
                    Category(
                        id = RECENTLY_WATCHED_SERIES_CATEGORY_ID,
                        title = "Recently Watched Series",
                        items = series,
                    )
                )
            }
        }
    }

    private fun scheduleRecentlyWatchedHydration(delayMs: Long = 900L) {
        recentlyWatchedHydrationJob?.cancel()
        recentlyWatchedHydrationJob = viewModelScope.launch(networkDispatcher) {
            delay(delayMs.coerceAtLeast(if (isLowRamDevice) 650L else 300L))
            val hydrated = runCatching {
                buildRecentlyWatchedCategories(
                    allowNetwork = true,
                    visibleCatalogIds = savedCatalogById.keys.toSet(),
                )
            }.getOrDefault(emptyMap())
            if (hydrated.isEmpty()) return@launch

            withContext(Dispatchers.Main.immediate) {
                val merged = _uiState.value.categories.toMutableList()
                hydrated.forEach { (id, category) ->
                    val index = merged.indexOfFirst { it.id == id }
                    if (index >= 0) merged[index] = category else merged.add(category)
                }
                _uiState.value = _uiState.value.copy(categories = merged)
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { persistCategoriesCache(merged) }
                }
            }
        }
    }

    private suspend fun refreshIptvVodAvailability(allowNetwork: Boolean) {
        val startedAtMs = SystemClock.elapsedRealtime()
        val availability = runCatching {
            iptvRepository.getXtreamVodAvailability(allowNetwork = allowNetwork)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            System.err.println("[IPTV-VOD] availability load failed allowNetwork=$allowNetwork reason=${error.message}")
            AppLogger.e("HomeVM", "Failed to load IPTV VOD availability: ${error.message}", error)
            return
        }
        System.err.println(
            "[IPTV-VOD] availability loaded keys=${availability.keys.size} allowNetwork=$allowNetwork " +
                "ms=${SystemClock.elapsedRealtime() - startedAtMs}"
        )
        // A cache-only or failed refresh yields an empty set; it must not wipe out a previously
        // loaded provider library, otherwise every rail is filtered away.
        val previous = _iptvVodAvailability.value
        if (availability.keys.isEmpty() && previous != null && previous.keys.isNotEmpty()) return
        // Reuse the already indexed instance when the library did not change.
        val effective = previous?.takeIf { it == availability } ?: availability
        _iptvVodAvailability.value = effective
        prioritizeIptvOnlyInitialHero(effective)
        refreshIptvCollectionRows(effective)
    }

    private fun refreshIptvCollectionRows(availability: IptvRepository.XtreamVodAvailability) {
        val sourceRows = _uiState.value.collectionRows.filter { row ->
            row.id in IPTV_ONLY_COLLECTION_ROW_IDS
        }
        // The same inputs again (this runs after every Home load and every availability refresh) must not
        // throw away a finished or running scan: restarting it cancelled the in-flight TMDB requests,
        // re-fetched the same pages and briefly un-filtered the rows.
        val scanKey = availability to sourceRows.flatMap { row -> listOf(row.id) + row.items.map(CatalogConfig::id) }
        if (scanKey == lastIptvCollectionScanKey &&
            (iptvCollectionFilterJob?.isActive == true || _iptvCollectionRows.value != null)
        ) {
            return
        }
        lastIptvCollectionScanKey = scanKey
        iptvCollectionFilterJob?.cancel()
        _iptvCollectionRows.value = null
        if (sourceRows.isEmpty()) return

        val availabilityHash = availability.keys.hashCode()
        iptvCollectionFilterJob = viewModelScope.launch(networkDispatcher) {
            val semaphore = Semaphore(4)
            val filteredRows = sourceRows.map { row ->
                val retained = row.items.map { catalog ->
                    async {
                        semaphore.withPermit {
                            val cacheKey = catalog.id to availabilityHash
                            val known = iptvCollectionContentCache[cacheKey]
                            val has = known ?: collectionHasIptvContent(catalog, availability)
                                ?.also { iptvCollectionContentCache[cacheKey] = it }
                            catalog.takeIf { has == true }
                        }
                    }
                }.awaitAll().filterNotNull()
                row.copy(items = retained)
            }.filter { it.items.isNotEmpty() }
            if (iptvRepository.observeConfig().first().iptvOnlyMode) {
                _iptvCollectionRows.value = filteredRows
            }
        }
    }

    /** True/false once the catalog was scanned; null when a page failed to load (not cached, retried later). */
    private suspend fun collectionHasIptvContent(
        catalog: CatalogConfig,
        availability: IptvRepository.XtreamVodAvailability,
    ): Boolean? {
        var offset = 0
        var hasMore = true
        var pagesScanned = 0
        while (hasMore && pagesScanned < 20) {
            val page = runCatching {
                mediaRepository.loadCollectionCatalogPage(catalog, offset = offset, limit = 48)
            }.getOrNull() ?: return null
            if (page.items.any(availability::contains)) return true
            if (page.items.isEmpty()) return false
            offset += page.items.size
            hasMore = page.hasMore
            pagesScanned++
        }
        return false
    }

    private fun prioritizeIptvOnlyInitialHero(availability: IptvRepository.XtreamVodAvailability) {
        val hero = projectHomeForIptvOnlyMode(_uiState.value, enabled = true, availability).heroItem
            ?: return
        val current = _uiState.value.heroItem
        if (current?.id != hero.id || current.mediaType != hero.mediaType) {
            _uiState.value = _uiState.value.copy(
                heroItem = hero,
                heroLogoUrl = null,
                heroTrailerKey = null,
                previousHeroItem = null,
                previousHeroLogoUrl = null,
                isHeroTransitioning = false,
            )
        }
        if (isIptvItem(hero)) {
            val title = hero.liveProgramTitle?.takeIf { it.isNotBlank() } ?: return
            viewModelScope.launch(networkDispatcher) {
                coroutineScope {
                    launch {
                        lookupIptvProgramBackdrop(title, hero.liveProgramStartMs, hero.liveProgramEndMs, hero.liveProgramDescription)
                    }
                    launch {
                        lookupIptvProgramLogo(title, hero.liveProgramStartMs, hero.liveProgramEndMs, hero.liveProgramDescription)
                    }
                }
            }
        } else if (isStartupSettling()) {
            scheduleStartupHeroHydration(hero)
        } else {
            hydrateHeroDetailsIfNeeded(hero)
        }
    }

    private fun isCustomCatalogConfig(cfg: CatalogConfig): Boolean {
        if (cfg.kind == CatalogKind.COLLECTION || cfg.kind == CatalogKind.COLLECTION_RAIL) {
            return false
        }
        return !cfg.isPreinstalled ||
            cfg.id.startsWith("custom_") ||
            !cfg.sourceUrl.isNullOrBlank() ||
            !cfg.sourceRef.isNullOrBlank()
    }

    private fun isCollectionRailConfig(cfg: CatalogConfig): Boolean = cfg.kind == CatalogKind.COLLECTION_RAIL

    private fun isCollectionTileConfig(cfg: CatalogConfig): Boolean = cfg.kind == CatalogKind.COLLECTION

    private fun isSportsCatalogRow(categoryId: String): Boolean =
        categoryId == SportsAddonCapabilities.SPORTS_CATEGORY_ROW_ID ||
            categoryId == SportsAddonCapabilities.POPULAR_LIVE_TV_ROW_ID

    private fun collectionRowId(group: CollectionGroupKind): String {
        return "collection_row_${group.name.lowercase(Locale.US)}"
    }

    private fun hasRealItems(category: Category?): Boolean {
        return category?.items?.any { !it.isPlaceholder } == true
    }

    private fun hasRealBaseCategories(): Boolean =
        _uiState.value.categories.any { category ->
            category.id != "continue_watching" &&
                !category.id.startsWith("collection_row_") &&
                hasRealItems(category)
        }

    private fun markHomeDataLoadSuccessful(requestId: Long) {
        if (requestId == loadHomeRequestId) {
            lastHomeDataLoadAtMs = SystemClock.elapsedRealtime()
        }
    }

    private fun chooseInitialHero(categories: List<Category>): MediaItem? {
        val continueWatchingHero = categories
            .firstOrNull { it.id == "continue_watching" }
            ?.items
            ?.firstOrNull { !it.isPlaceholder }
        if (continueWatchingHero != null) return continueWatchingHero

        val preferredRow = categories.firstOrNull { category ->
            !category.id.startsWith("collection_row_") && category.items.any { !it.isPlaceholder }
        }
        return preferredRow?.items?.firstOrNull { !it.isPlaceholder }
            ?: categories.asSequence()
                .flatMap { it.items.asSequence() }
                .firstOrNull { !it.isPlaceholder }
            ?: categories.firstOrNull()?.items?.firstOrNull()
    }

    private fun refreshTvCatalogEpg(
        networkFetch: Boolean = false,
        requestedChannelIds: Set<String>? = null,
    ) {
        activeEpgRefreshJob?.cancel()
        activeEpgRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val categories = _uiState.value.categories
                val tvCategoryIds = setOf(FAVORITE_TV_CATEGORY_ID, RECENT_TV_CATEGORY_ID)
                val tvCategories = categories
                    .filter { it.id in tvCategoryIds }
                val channelIds = requestedChannelIds?.filterTo(LinkedHashSet()) { it.isNotBlank() }
                    ?: tvCategories
                        .flatMap { it.items }
                        .mapNotNull(::getIptvChannelId)
                        .toSet()
                if (channelIds.isEmpty()) return@launch

                // Optionally do network refresh first
                if (networkFetch) {
                    val now = SystemClock.elapsedRealtime()
                    if (
                        lastEpgNetworkRefreshMs == 0L ||
                        now - lastEpgNetworkRefreshMs >= EPG_NETWORK_REFRESH_MS
                    ) {
                        lastEpgNetworkRefreshMs = now
                        val snapshot = iptvRepository.getMemoryCachedSnapshot()
                        val prioritizedMissingIds = buildSet {
                            tvCategories
                                .sortedBy { if (it.id == RECENT_TV_CATEGORY_ID) 0 else 1 }
                                .flatMap { it.items }
                                .mapNotNull(::getIptvChannelId)
                                .filter { channelId ->
                                    val guide = snapshot?.nowNext?.get(channelId)
                                    needsRichCurrentEpg(guide)
                                }
                                .forEach(::add)
                        }
                        val networkIds = prioritizedMissingIds.ifEmpty { channelIds }
                        runCatching { iptvRepository.refreshEpgForChannels(networkIds) }
                    }
                }

                // Re-derive now/next from (possibly updated) cached data
                iptvRepository.reDeriveCachedNowNext(channelIds)

                val freshCategories = runCatching { buildIptvTvCategories() }.getOrDefault(emptyMap())
                if (freshCategories.isEmpty()) return@launch

                withContext(Dispatchers.Main.immediate) {
                    val current = _uiState.value.categories.toMutableList()
                    var changed = false
                    freshCategories.forEach { (categoryId, freshCategory) ->
                        val idx = current.indexOfFirst { it.id == categoryId }
                        if (idx < 0) return@forEach
                        val configuredTitle = savedCatalogById[categoryId]?.title.orEmpty()
                        val titled = if (configuredTitle.isNotBlank()) {
                            freshCategory.copy(title = configuredTitle)
                        } else {
                            freshCategory
                        }
                        if (current[idx] != titled) {
                            current[idx] = titled
                            changed = true
                        }
                    }
                    if (changed) {
                        val currentHero = _uiState.value.heroItem
                        val updatedHero = currentHero
                            ?.takeIf(::isIptvItem)
                            ?.let { hero ->
                                current.asSequence()
                                    .flatMap { it.items.asSequence() }
                                    .firstOrNull { it.id == hero.id }
                            }
                        _uiState.value = _uiState.value.copy(categories = current)
                        if (updatedHero != null) {
                            _uiState.value = _uiState.value.copy(heroItem = updatedHero)
                        }
                    }
                }
                warmFirstIptvRailArtwork(_uiState.value.categories)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e("HomeVM", "[EPG-Refresh] Error: ${e.message}", e)
            }
        }
    }

    /** Start periodic EPG refresh for IPTV home rows. */
    private fun startEpgRefreshTimer() {
        epgRefreshJob?.cancel()
        activeEpgRefreshJob?.cancel()
        iptvHomeArtworkWarmupJob?.cancel()
        epgRefreshJob = viewModelScope.launch {
            delay(if (isLowRamDevice) 20_000L else 10_000L)
            var tickCount = 0L
            while (true) {
                tickCount++
                // Every tick (60s): local re-derive
                // Every 5th tick (5 min): also do network refresh
                val doNetwork = tickCount % ((EPG_NETWORK_REFRESH_MS / EPG_LOCAL_REFRESH_MS).coerceAtLeast(1)) == 0L
                refreshTvCatalogEpg(networkFetch = doNetwork)
                delay(EPG_LOCAL_REFRESH_MS)
            }
        }
    }

    private fun warmFirstIptvRailArtwork(categories: List<Category>) {
        val firstItems = categories
            .filter { isIptvLiveHomeCategory(it.id) }
            .flatMap { it.items.take(6) }
            .distinctBy { it.id }
        if (firstItems.isEmpty()) return

        iptvHomeArtworkWarmupJob?.cancel()
        iptvHomeArtworkWarmupJob = viewModelScope.launch(networkDispatcher) {
            delayUntilStartupSettled(extraDelayMs = 600L)
            val semaphore = Semaphore(2)
            firstItems.mapNotNull { item ->
                val title = item.liveProgramTitle?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                async {
                    semaphore.withPermit {
                        awaitHomeArtworkIdle(
                            lastNavigationMs = { lastArtworkNavigationAtMs },
                            nowMs = { SystemClock.elapsedRealtime() }
                        )
                        coroutineScope {
                            val backdrop = async {
                                lookupIptvProgramBackdrop(title, item.liveProgramStartMs, item.liveProgramEndMs, item.liveProgramDescription)
                            }
                            val logo = async {
                                lookupIptvProgramLogo(title, item.liveProgramStartMs, item.liveProgramEndMs, item.liveProgramDescription)
                            }
                            backdrop.await()?.let { preloadBackdropImages(listOf(it)) }
                            logo.await()?.let { preloadLogoImages(listOf(it), batchLimit = 1) }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private val isTvDevice = detectDeviceType(context) == DeviceType.TV
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val isLowRamDevice =
        activityManager.isLowRamDevice ||
            activityManager.memoryClass <= 256 ||
            (isTvDevice && activityManager.memoryClass <= 384)
    private val gson = com.google.gson.Gson()

    // Disk cache key for the home categories — profile-scoped so each profile gets
    // its own cached home screen. On app launch, the cached categories are shown
    // immediately (within 1 frame) while loadHomeData() fetches fresh data from
    // TMDB in the background. This eliminates the visible skeleton/loading phase
    // that made the app feel slow on startup.
    // Use a plain file in the cache dir instead of DataStore — DataStore has
    // a size limit and the categories JSON can be 200KB+. A cache file is faster
    // to read/write and doesn't trigger DataStore observers.
    private fun categoriesCacheFile(): java.io.File {
        val profileId = profileManager.getProfileIdSync()
            .ifBlank { "default" }
            .replace(HomeVMRegexes.ALPHANUMERIC_REGEX, "_")
        val language = mediaRepository.contentLanguage
            .replace(HomeVMRegexes.ALPHANUMERIC_REGEX, "_")
        return java.io.File(context.cacheDir, "home_categories_cache_${profileId}_$language.json")
    }

    private fun continueWatchingCacheFile(): java.io.File {
        val profileId = profileManager.getProfileIdSync()
            .ifBlank { "default" }
            .replace(HomeVMRegexes.ALPHANUMERIC_REGEX, "_")
        val language = mediaRepository.contentLanguage
            .replace(HomeVMRegexes.ALPHANUMERIC_REGEX, "_")
        return java.io.File(context.filesDir, "home_continue_watching_${profileId}_$language.json")
    }

    private suspend fun applyContentLanguageFromPrefs(): String {
        val prefs = context.settingsDataStore.data.first()
        val profileId = profileManager.getProfileId()
        val fallbackLanguage = prefs[LAST_APP_LANGUAGE_KEY] ?: "de-DE"
        val language = com.arflix.tv.util.normalizeAppLanguage(
            prefs[profileManager.profileStringKeyFor(profileId, "content_language")] ?: fallbackLanguage
        )
        mediaRepository.contentLanguage = language
        return language
    }

    private val cacheWriteGate = CacheWriteGate()

    private fun persistCategoriesCache(categories: List<Category>) {
        val cacheable = compactHomeCategoriesForCache(
            categories = categories,
            maxItemsPerCategory = homeCacheItemsPerCategory
        )
        if (cacheable.isEmpty()) return
        runCatching {
            val target = categoriesCacheFile()
            val json = gson.toJson(cacheable)
            if (!cacheWriteGate.shouldWrite(target.path, json, target.exists())) return@runCatching
            val temporary = java.io.File(target.parentFile, "${target.name}.tmp")
            temporary.writeText(json)
            if (temporary.length() > maxCategoriesCacheBytes) {
                temporary.delete()
                return@runCatching
            }
            if (target.exists() && !target.delete()) {
                temporary.delete()
                return@runCatching
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            cacheWriteGate.recordWritten(target.path, json)
        }
    }

    private fun persistContinueWatchingCache(items: List<ContinueWatchingItem>) {
        runCatching {
            val target = continueWatchingCacheFile()
            if (items.isEmpty()) {
                target.delete()
                cacheWriteGate.forget(target.path)
                return@runCatching
            }
            val json = gson.toJson(items.take(Constants.MAX_CONTINUE_WATCHING))
            if (!cacheWriteGate.shouldWrite(target.path, json, target.exists())) return@runCatching
            val temporary = java.io.File(target.parentFile, "${target.name}.tmp")
            temporary.writeText(json)
            if (target.exists() && !target.delete()) {
                temporary.delete()
                return@runCatching
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            cacheWriteGate.recordWritten(target.path, json)
        }
    }

    private fun loadContinueWatchingCache(): List<ContinueWatchingItem> = runCatching {
        val file = continueWatchingCacheFile()
        if (!file.exists() || file.length() > maxContinueWatchingCacheBytes) return emptyList()
        val json = file.readText()
        if (json.isBlank()) return emptyList()
        val type = com.google.gson.reflect.TypeToken
            .getParameterized(MutableList::class.java, ContinueWatchingItem::class.java)
            .type
        val parsed: List<ContinueWatchingItem> = gson.fromJson(json, type) ?: emptyList()
        parsed.filter { it.id > 0 && it.title.isNotBlank() }.take(Constants.MAX_CONTINUE_WATCHING)
    }.getOrDefault(emptyList())

    private fun loadCategoriesCache(): List<Category> {
        return runCatching {
            val file = categoriesCacheFile()
            if (!file.exists()) return emptyList()
            if (file.length() > maxCategoriesCacheBytes) {
                file.delete()
                return emptyList()
            }
            val json = file.readText()
            if (json.isBlank()) return emptyList()
            val type = com.google.gson.reflect.TypeToken
                .getParameterized(MutableList::class.java, Category::class.java)
                .type
            val parsed: List<Category> = gson.fromJson(json, type) ?: emptyList()
            var hadBlankTitles = false
            val sanitized = parsed.map { cat ->
                val cleanItems = cat.items.filter { item ->
                    val isValid = item.title.isNotBlank() && item.title != "Unknown"
                    if (!isValid) hadBlankTitles = true
                    isValid
                }
                cat.copy(items = cleanItems)
            }.filter { it.items.isNotEmpty() }

            if (hadBlankTitles) {
                file.delete()
            }
            sanitized
        }.getOrDefault(emptyList())
    }
    // IO concurrency for network requests (logo fetches, catalog loads, etc.)
    private val networkParallelism = if (isLowRamDevice) 4 else 8
    private val networkDispatcher = Dispatchers.IO.limitedParallelism(networkParallelism)
    private var lastContinueWatchingItems: List<MediaItem> = emptyList()
    private var lastContinueWatchingUpdateMs: Long = 0L
    private var lastForcedContinueWatchingRefreshMs: Long = 0L
    private var lastResolvedBaseCategories: List<Category> = emptyList()
    private val dismissedContinueWatchingAt = Collections.synchronizedMap(mutableMapOf<String, Long>())
    private val CONTINUE_WATCHING_REFRESH_MS = 45_000L
    private val WATCHED_BADGES_REFRESH_MS = 90_000L
    private val HOME_DATA_STALE_AFTER_MS = 6 * 60 * 60 * 1000L
    private var lastHomeDataLoadAtMs = 0L
    private var homeDataLoadAttempted = false
    private var lastWatchedBadgesRefreshMs: Long = 0L
    private val HOME_PLACEHOLDER_ITEM_COUNT = 8
    private val IPTV_SEARCH_CANDIDATE_LIMIT = 12
    private val IPTV_LOGO_CANDIDATE_LIMIT = 5
    private val IPTV_MIN_SCORE_WITH_YEAR = 180
    private val IPTV_MIN_SCORE_EXACT_TITLE = 150
    private val IPTV_MIN_SCORE_FUZZY_TITLE = 230
    private val IPTV_PAREN_CONTENT_REGEX = Regex("""\([^)]*\)""")
    private val IPTV_BRACKET_CONTENT_REGEX = Regex("""\[[^]]*]""")
    private val IPTV_NOISE_TOKEN_REGEX = Regex("""(?i)\b(live|hd|uhd|fhd|4k|hdr|dolby|vision|ep\.?\s*\d+|episode\s*\d+|staffel\s*\d+|folge\s*\d+|part\s*\d+)\b""")
    private val IPTV_SEASON_EPISODE_REGEX = Regex("""(?i)\b(s\d{1,2}\s*e\d{1,2}|season\s*\d+|staffel\s*\d+)\b""")
    private val IPTV_YEAR_REGEX = Regex("""\b(19|20)\d{2}\b""")
    private val IPTV_DIACRITICS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val IPTV_NON_ALNUM_REGEX = Regex("""[^a-z0-9\s]""")
    private val IPTV_ARTICLES_REGEX = Regex("""\b(the|a|an|der|die|das|ein|eine)\b""")
    private val IPTV_MULTI_SPACE_REGEX = Regex("""\s+""")

    // EPG refresh intervals for IPTV rows
    /** Local re-derive: shift now/next from cached programs when a program ends. */
    private val EPG_LOCAL_REFRESH_MS = 60_000L
    /** Network refresh: fetch fresh short EPG for dashboard IPTV channels (Xtream only). */
    private val EPG_NETWORK_REFRESH_MS = 5 * 60_000L
    /** If startup cache is older than this, do one early network refresh for IPTV rows. */
    private val EPG_STARTUP_NETWORK_STALE_MS = 2 * 60_000L
    private var epgRefreshJob: Job? = null
    private var activeEpgRefreshJob: Job? = null
    private var iptvHomeArtworkWarmupJob: Job? = null
    private var iptvCollectionFilterJob: Job? = null
    private var lastIptvCollectionScanKey: Pair<IptvRepository.XtreamVodAvailability, List<String>>? = null
    private val iptvCollectionContentCache = ConcurrentHashMap<Pair<String, Int>, Boolean>()
    private var lastEpgNetworkRefreshMs: Long = 0L

    private val _uiState = MutableStateFlow(HomeUiState())
    private val _iptvVodAvailability = MutableStateFlow<IptvRepository.XtreamVodAvailability?>(null)
    private val _iptvCollectionRows = MutableStateFlow<List<HomeCollectionRow>?>(null)
    val uiState: StateFlow<HomeUiState> = combine(
        _uiState,
        iptvRepository.observeConfig().map { it.iptvOnlyMode }.distinctUntilChanged(),
        _iptvVodAvailability,
        _iptvCollectionRows,
    ) { state, iptvOnlyMode, availability, filteredCollectionRows ->
        projectHomeForIptvOnlyMode(state, iptvOnlyMode, availability, filteredCollectionRows)
    }
        // The IPTV-only projection walks every Home rail against the provider library. Running it on
        // the main thread for each of the ~15 row publishes while Home loads froze the UI; conflate so
        // only the latest state is projected.
        .conflate()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())
    val cardLogoUrls = mutableStateMapOf<String, String>()

    // Debounce job for hero updates (Phase 6.1)
    private var heroUpdateJob: Job? = null
    private var heroDetailsJob: Job? = null
    private var prefetchJob: Job? = null
    private var preloadCategoryPriorityJob: Job? = null
    private val preloadCategoryJobs = ConcurrentHashMap<Int, Job>()
    private var backgroundCategoryPrefetchJob: Job? = null
    private var startupCatalogWarmupJob: Job? = null
    private var recentlyWatchedHydrationJob: Job? = null
    private var customCatalogsJob: Job? = null
    private var loadHomeJob: Job? = null
    private val homeReloadGate = HomeReloadGate()
    private var activeHomeCatalogs: List<CatalogConfig>? = null
    private var syncingHomeCatalogs = false
    private var refreshContinueWatchingJob: Job? = null
    private var watchedBadgesJob: Job? = null
    private val initialCategoriesCacheReady = CompletableDeferred<Unit>()
    private var loadHomeRequestId: Long = 0L
    private var activeRuntimeProfileId: String? = null
    private var observedContentLanguage: String? = null
    private val HERO_DEBOUNCE_MS = 80L // Short debounce; focus idle is handled in HomeScreen
    private val startupCreatedAtMs = SystemClock.elapsedRealtime()
    private val startupSettleMs = if (isLowRamDevice) 5_000L else 4_000L

    // Phase 6.2-6.3: Fast scroll detection
    private var lastFocusChangeTime = 0L
    @Volatile
    private var lastArtworkNavigationAtMs = 0L
    private var consecutiveFastChanges = 0
    private val FAST_SCROLL_THRESHOLD_MS = 650L  // Under 650ms = fast scrolling
    private val FAST_SCROLL_DEBOUNCE_MS = 220L   // Keep hero responsive without updating every key repeat

    private val FOCUS_PREFETCH_COALESCE_MS = if (isLowRamDevice) 180L else 120L
    private val BACKDROP_IDLE_PREFETCH_MS = if (isLowRamDevice) 220L else 160L

    private val homeLandscapeCardWidthDp = 210
    private val homeLogoWidthDp = 220
    private val homeLogoHeightDp = 64
    private val logoPreloadWidth = (homeLogoWidthDp * context.resources.displayMetrics.density)
        .toInt()
        .coerceAtLeast(1)
    private val logoPreloadHeight = (homeLogoHeightDp * context.resources.displayMetrics.density)
        .toInt()
        .coerceAtLeast(1)
    private val cardBackdropWidth = (homeLandscapeCardWidthDp * context.resources.displayMetrics.density)
        .toInt()
        .coerceAtLeast(1)
    private val cardBackdropHeight = (cardBackdropWidth / (16f / 9f))
        .toInt()
        .coerceAtLeast(1)
    private val backdropPreloadWidth = cardBackdropWidth
    private val backdropPreloadHeight = cardBackdropHeight
    private val initialLogoPrefetchRows = 1
    private val initialLogoPrefetchItemsPerRow = if (isLowRamDevice) 1 else 2
    // Keep startup work small; remaining cards warm lazily as rows become visible.
    private val initialBackdropPrefetchItems = if (isLowRamDevice) 2 else 4
    private val incrementalLogoPrefetchItems = if (isLowRamDevice) 4 else 6
    private val prioritizedLogoPrefetchItems = if (isLowRamDevice) 5 else 7
    private val incrementalBackdropPrefetchItems = if (isLowRamDevice) 4 else 7
    private val startupWarmupCategoryCount = if (isLowRamDevice) 2 else 3
    private val startupWarmupItemsPerRow = if (isLowRamDevice) 2 else 3
    private val initialCategoryItemCap = if (isLowRamDevice) 8 else 10
    private val categoryPageSize = if (isLowRamDevice) 8 else 10
    private val nearEndThreshold = 4

    // Track current focus for ahead-of-focus preloading
    private var currentRowIndex = 0
    private var currentItemIndex = 0

    // Track if preloaded data was used to avoid duplicate loading
    private var usedPreloadedData = false

    private val maxLogoCacheEntries = if (isLowRamDevice) 220 else 420
    private val maxLogoCacheJsonChars = if (isLowRamDevice) 250_000 else 500_000
    private val homeCacheItemsPerCategory = if (isLowRamDevice) 12 else 16
    // Older builds persisted complete 40-item rows, so allow one migration read of
    // those snapshots. New writes are compact and normally stay well below 2 MB.
    private val maxCategoriesCacheBytes = if (isLowRamDevice) 8_000_000L else 12_000_000L
    private val maxContinueWatchingCacheBytes = 2_000_000L
    private val logoCacheLock = Any()
    private val logoCache = LinkedHashMap<String, String>(maxLogoCacheEntries + 32, 0.75f, true)
    private var logoCacheRevision: Long = 0L
    private var lastPublishedLogoCacheRevision: Long = -1L
    private val logoCachePrefs = context.getSharedPreferences("logo_cache", Context.MODE_PRIVATE)
    @Volatile
    private var logoCacheLanguage: String? = logoCachePrefs.getString("content_language", null)
    private var logoCacheDiskWriteJob: Job? = null
    private val logoFetchInFlight = Collections.synchronizedSet(mutableSetOf<String>())
    private val heroDetailsCache = ConcurrentHashMap<String, HeroDetailsSnapshot>()
    private val heroDetailsFetchInFlight = Collections.synchronizedSet(mutableSetOf<String>())
    private val heroTrailerCache = HomeTrailerCache()
    private var heroTrailerJob: Job? = null
    private var heroTrailerRequestKey: String? = null
    private val heroDetailsPrefetchSemaphore = Semaphore(if (isLowRamDevice) 1 else 2)
    private val savedCatalogById = ConcurrentHashMap<String, CatalogConfig>()
    private val categoryPaginationStates = ConcurrentHashMap<String, CategoryPaginationState>()
    private val preloadedRequests: MutableSet<String> = run {
        val backingMap = object : java.util.LinkedHashMap<String, Boolean>(1200, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>): Boolean {
                return size > 1200
            }
        }
        Collections.synchronizedSet(Collections.newSetFromMap(backingMap))
    }
    private var logoCachePublishJob: Job? = null
    @Volatile
    private var pendingLogoPublishPriority: Boolean = false
    private var lastLogoCachePublishMs: Long = 0L
    private val LOGO_CACHE_PUBLISH_THROTTLE_MS = if (isLowRamDevice) 650L else 420L
    private val LOGO_CACHE_IDLE_REQUIRED_MS = if (isLowRamDevice) 520L else 360L
    private val LOGO_CACHE_FAST_SCROLL_IDLE_MS = if (isLowRamDevice) 320L else 220L

    private fun getCachedLogo(key: String): String? = synchronized(logoCacheLock) {
        logoCache[key]
    }

    private fun isStartupSettling(): Boolean {
        return SystemClock.elapsedRealtime() - startupCreatedAtMs < startupSettleMs
    }

    private suspend fun delayUntilStartupSettled(extraDelayMs: Long = 0L) {
        val waitMs = (startupCreatedAtMs + startupSettleMs + extraDelayMs) -
            SystemClock.elapsedRealtime()
        if (waitMs > 0L) {
            delay(waitMs)
        }
    }

    private fun scheduleInitialHomeLoad() {
        viewModelScope.launch {
            initialCategoriesCacheReady.await()
            loadHomeData()
        }
    }

    private fun scheduleStartupImageWarmup(
        logoUrls: List<String> = emptyList(),
        backdropUrls: List<String> = emptyList()
    ) {
        if (logoUrls.isEmpty() && backdropUrls.isEmpty()) return
        viewModelScope.launch(networkDispatcher) {
            delayUntilStartupSettled(1_200L)
            if (logoUrls.isNotEmpty()) {
                preloadLogoImages(
                    logoUrls,
                    batchLimit = if (isLowRamDevice) 2 else 3
                )
            }
            if (backdropUrls.isNotEmpty()) {
                preloadBackdropImages(backdropUrls)
            }
        }
    }

    private fun scheduleStartupCatalogImageWarmup(categories: List<Category>) {
        if (categories.isEmpty()) return
        startupCatalogWarmupJob?.cancel()
        val warmupRows = categories
            .asSequence()
            .filterNot { it.id.startsWith("collection_row_") }
            .take(startupWarmupCategoryCount)
            .toList()
        if (warmupRows.isEmpty()) return

        startupCatalogWarmupJob = viewModelScope.launch(networkDispatcher) {
            delayUntilStartupSettled(if (isLowRamDevice) 1_600L else 1_000L)
            warmupRows.forEach { category ->
                val backdropUrls = category.items
                    .take(startupWarmupItemsPerRow)
                    .mapNotNull { it.backdrop ?: it.image }
                if (backdropUrls.isNotEmpty()) {
                    preloadBackdropImages(backdropUrls)
                }
                delay(if (isLowRamDevice) 260L else 160L)
            }
        }
    }

    private fun scheduleStartupHeroHydration(item: MediaItem) {
        heroDetailsJob?.cancel()
        heroDetailsJob = viewModelScope.launch(networkDispatcher) {
            delay(if (isLowRamDevice) 700L else 300L)
            val currentHero = _uiState.value.heroItem
            if (currentHero?.id == item.id && currentHero.mediaType == item.mediaType) {
                hydrateHeroDetailsIfNeeded(item)
            }
        }
    }

    private fun resetProfileRuntimeState(profileId: String) {
        loadHomeJob?.cancel()
        loadHomeRequestId++
        homeReloadGate.reset()
        activeHomeCatalogs = null
        syncingHomeCatalogs = false
        refreshContinueWatchingJob?.cancel()
        cwFetchJob?.cancel()
        cwFetchJob = null
        watchedBadgesJob?.cancel()
        preloadCategoryPriorityJob?.cancel()
        preloadCategoryJobs.values.forEach { it.cancel() }
        preloadCategoryJobs.clear()
        startupCatalogWarmupJob?.cancel()
        customCatalogsJob?.cancel()
        epgRefreshJob?.cancel()
        activeEpgRefreshJob?.cancel()
        iptvHomeArtworkWarmupJob?.cancel()
        iptvCollectionFilterJob?.cancel()
        lastContinueWatchingItems = emptyList()
        lastContinueWatchingUpdateMs = 0L
        lastResolvedBaseCategories = emptyList()
        lastHomeDataLoadAtMs = 0L
        homeDataLoadAttempted = false
        dismissedContinueWatchingAt.clear()
        categoryPaginationStates.clear()
        savedCatalogById.clear()
        collectionCatalogByMediaId.clear()
        iptvChannelMap.clear()
        traktRepository.clearAllProfileCaches()
        watchlistRepository.clearWatchlistCache()
        watchHistoryRepository.clearProfileCaches()
        iptvRepository.invalidateCache()
        _iptvVodAvailability.value = null
        _iptvCollectionRows.value = null
        lastIptvCollectionScanKey = null
        iptvCollectionContentCache.clear()
        _uiState.value = HomeUiState(syncStatus = _uiState.value.syncStatus)
        activeRuntimeProfileId = profileId
    }

    private fun hasCachedLogo(key: String): Boolean = synchronized(logoCacheLock) {
        logoCache.containsKey(key)
    }

    private fun putCachedLogo(key: String, value: String): Boolean {
        synchronized(logoCacheLock) {
            val existing = logoCache[key]
            if (existing == value) return false
            logoCache[key] = value
            while (logoCache.size > maxLogoCacheEntries) {
                val oldestKey = logoCache.entries.iterator().next().key
                logoCache.remove(oldestKey)
            }
            logoCacheRevision += 1L
            return true
        }
    }

    private fun putCachedLogos(entries: Map<String, String>): Boolean {
        if (entries.isEmpty()) return false
        var changed = false
        synchronized(logoCacheLock) {
            entries.forEach { (key, value) ->
                if (logoCache[key] != value) {
                    logoCache[key] = value
                    changed = true
                }
            }
            if (changed) {
                while (logoCache.size > maxLogoCacheEntries) {
                    val oldestKey = logoCache.entries.iterator().next().key
                    logoCache.remove(oldestKey)
                }
                logoCacheRevision += 1L
            }
        }
        if (changed) saveLogoCacheToDisk()
        return changed
    }

    private fun snapshotLogoCache(): Map<String, String> = synchronized(logoCacheLock) {
        LinkedHashMap(logoCache)
    }

    private fun replaceCardLogoState(snapshot: Map<String, String>) {
        val keysToRemove = cardLogoUrls.keys.toList().filterNot { snapshot.containsKey(it) }
        keysToRemove.forEach { cardLogoUrls.remove(it) }
        snapshot.forEach { (key, value) ->
            if (cardLogoUrls[key] != value) {
                cardLogoUrls[key] = value
            }
        }
    }

    private fun publishLogoCacheSnapshotIfChanged() {
        val snapshot: Map<String, String>
        synchronized(logoCacheLock) {
            if (logoCacheRevision == lastPublishedLogoCacheRevision) return
            snapshot = LinkedHashMap(logoCache)
            lastPublishedLogoCacheRevision = logoCacheRevision
        }
        lastLogoCachePublishMs = SystemClock.elapsedRealtime()
        replaceCardLogoState(snapshot)
    }

    private fun scheduleLogoCachePublish(highPriority: Boolean = false) {
        if (highPriority) {
            pendingLogoPublishPriority = true
        }
        val idleElapsedAtSchedule = System.currentTimeMillis() - lastFocusChangeTime
        if (highPriority && idleElapsedAtSchedule < LOGO_CACHE_FAST_SCROLL_IDLE_MS) {
            // During rapid D-pad movement, avoid forcing immediate full-map publishes.
            pendingLogoPublishPriority = false
        }
        if (logoCachePublishJob?.isActive == true) {
            if (highPriority) {
                logoCachePublishJob?.cancel()
            } else {
                return
            }
        }
        logoCachePublishJob = viewModelScope.launch {
            val priorityNow = pendingLogoPublishPriority
            pendingLogoPublishPriority = false
            if (priorityNow) {
                val elapsedSincePublish = SystemClock.elapsedRealtime() - lastLogoCachePublishMs
                val priorityThrottleMs = if (isLowRamDevice) 120L else 80L
                val throttleWaitMs = (priorityThrottleMs - elapsedSincePublish).coerceAtLeast(0L)
                val idleElapsedMs = System.currentTimeMillis() - lastFocusChangeTime
                val idleWaitMs = (LOGO_CACHE_FAST_SCROLL_IDLE_MS - idleElapsedMs).coerceAtLeast(0L)
                val waitMs = maxOf(throttleWaitMs, idleWaitMs)
                if (waitMs > 0L) delay(waitMs)
            } else {
                while (true) {
                    val elapsedSincePublish = SystemClock.elapsedRealtime() - lastLogoCachePublishMs
                    val throttleWaitMs = (LOGO_CACHE_PUBLISH_THROTTLE_MS - elapsedSincePublish).coerceAtLeast(0L)
                    val idleElapsedMs = System.currentTimeMillis() - lastFocusChangeTime
                    val idleWaitMs = (LOGO_CACHE_IDLE_REQUIRED_MS - idleElapsedMs).coerceAtLeast(0L)
                    val waitMs = maxOf(throttleWaitMs, idleWaitMs)
                    if (waitMs <= 0L) break
                    delay(waitMs)
                }
            }
            publishLogoCacheSnapshotIfChanged()
        }
    }

    /** Restore logo URL cache from disk (SharedPreferences). Called once at init. */
    private fun restoreLogoCacheFromDisk() {
        try {
            val storedLanguage = logoCachePrefs.getString("content_language", null)
            if (!isLogoCacheLanguageCurrent(storedLanguage, logoCacheLanguage.orEmpty())) {
                logoCachePrefs.edit().remove("urls").remove("content_language").apply()
                return
            }
            val json = logoCachePrefs.getString("urls", null) ?: return
            if (json.length > maxLogoCacheJsonChars) {
                logoCachePrefs.edit().remove("urls").apply()
                return
            }
            val map = org.json.JSONObject(json)
            val keys = map.keys()
            synchronized(logoCacheLock) {
                if (!isLogoCacheLanguageCurrent(storedLanguage, logoCacheLanguage.orEmpty())) {
                    return
                }
                while (keys.hasNext()) {
                    val key = keys.next()
                    logoCache[key] = map.getString(key)
                    while (logoCache.size > maxLogoCacheEntries) {
                        val eldestKey = logoCache.entries.iterator().next().key
                        logoCache.remove(eldestKey)
                    }
                }
                if (logoCache.isNotEmpty()) {
                    logoCacheRevision += 1L
                }
            }
            System.err.println("HomeVM: restored ${logoCache.size} logo URLs from disk cache")
        } catch (e: Throwable) {
            System.err.println("HomeVM: failed to restore logo cache: ${e.message}")
            runCatching { logoCachePrefs.edit().remove("urls").apply() }
        }
    }

    /** Persist logo URL cache to disk (debounced). */
    private fun saveLogoCacheToDisk() {
        logoCacheDiskWriteJob?.cancel()
        logoCacheDiskWriteJob = viewModelScope.launch(Dispatchers.IO) {
            delay(2_000L) // debounce: wait 2s after last change before writing
            try {
                val snapshot = synchronized(logoCacheLock) { LinkedHashMap(logoCache) }
                val json = org.json.JSONObject(snapshot as Map<*, *>).toString()
                val language = normalizeLogoCacheLanguage(mediaRepository.contentLanguage)
                logoCacheLanguage = language
                logoCachePrefs.edit()
                    .putString("content_language", language)
                    .putString("urls", json)
                    .apply()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e("HomeVM", "failed to save logo cache: ${e.message}", e)
            }
        }
    }

    private fun invalidateContentLanguageCaches(contentLanguage: String) {
        heroUpdateJob?.cancel()
        heroDetailsJob?.cancel()
        prefetchJob?.cancel()
        logoCacheDiskWriteJob?.cancel()
        heroDetailsCache.clear()
        heroDetailsFetchInFlight.clear()
        heroTrailerJob?.cancel()
        heroTrailerRequestKey = null
        heroTrailerCache.clear()
        synchronized(logoCacheLock) {
            logoCacheLanguage = normalizeLogoCacheLanguage(contentLanguage)
            logoCache.clear()
            logoCacheRevision += 1L
        }
        replaceCardLogoState(emptyMap())
        logoCachePrefs.edit()
            .remove("urls")
            .putString("content_language", logoCacheLanguage)
            .apply()
        lastResolvedBaseCategories = emptyList()
        mediaRepository.clearMediaCache()
        _uiState.value = _uiState.value.copy(
            heroOverviewOverride = null,
            heroTrailerKey = null,
            isHeroTransitioning = false
        )
    }

    init {
        viewModelScope.launch {
            iptvRepository.dataRefreshEvents.collect {
                mediaRepository.clearIptvArtworkMisses()
                refreshIptvHomeCatalogs()
                if (iptvRepository.observeConfig().first().iptvOnlyMode) {
                    refreshIptvVodAvailability(allowNetwork = true)
                }
            }
        }
        viewModelScope.launch {
            iptvRepository.observeConfig()
                .map { config ->
                    Triple(
                        profileManager.getProfileIdSync(),
                        config.iptvOnlyMode,
                        config.excludedVodCategoryIds to config.excludedSeriesCategoryIds,
                    )
                }
                .distinctUntilChanged()
                .collectLatest { (_, enabled) ->
                    if (enabled) {
                        refreshIptvVodAvailability(allowNetwork = true)
                    } else {
                        _iptvVodAvailability.value = null
                        iptvCollectionFilterJob?.cancel()
                        _iptvCollectionRows.value = null
                        lastIptvCollectionScanKey = null
                    }
                }
        }
        viewModelScope.launch {
            iptvRepository.observeTvSessionState()
                .map { session -> session.recentChannelIds }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refreshIptvHomeCatalogs()
                }
        }
        viewModelScope.launch {
            streamRepository.installedAddons.collectLatest { addons ->
                _sportsHomeRows.value = sportsRepository.buildHomeRows(addons, selectedSportsCategoryId)
            }
        }

        viewModelScope.launch {
            homeServerRepository.connections
                .distinctUntilChanged()
                .collect { connections ->
                    iptvRepository.reconcileIptvOnlyModeWithHomeServer(
                        hasHomeServer = connections.any { it.isUsable },
                        hasVodAddon = streamRepository.installedAddons.first().any(::isEnabledVodStreamingAddon)
                    )
                }
        }

        viewModelScope.launch {
            profileManager.activeProfileId
                .distinctUntilChanged()
                .collect { profileId ->
                    val previousProfileId = activeRuntimeProfileId
                    if (previousProfileId == null) {
                        activeRuntimeProfileId = profileId
                        launchContinueWatchingFetch()
                        return@collect
                    }
                    if (previousProfileId != profileId) {
                        resetProfileRuntimeState(profileId)
                        loadHomeData()
                        launchContinueWatchingFetch()
                        startEpgRefreshTimer()
                    }
                }
        }

        // Keep Home preferences bound to the active profile. Cloud restore and profile
        // switching can update DataStore after this ViewModel has already been created.
        viewModelScope.launch {
            try {
                observeHomeProfilePreferences(
                    activeProfileId = profileManager.activeProfileId,
                    preferences = context.settingsDataStore.data
                ).collect { preferences ->
                    val previousState = _uiState.value
                    val autoplayJustEnabled = !previousState.trailerAutoPlay && preferences.trailerAutoPlay
                    mediaRepository.contentLanguage = preferences.contentLanguage
                    val normalizedLanguage = mediaRepository.contentLanguage
                    val langChanged = observedContentLanguage?.let { it != normalizedLanguage } ?: false
                    val logoLanguageChanged = !isLogoCacheLanguageCurrent(
                        logoCacheLanguage,
                        normalizedLanguage,
                    )
                    observedContentLanguage = normalizedLanguage

                    _uiState.value = previousState.copy(
                        trailerAutoPlay = preferences.trailerAutoPlay,
                        trailerSoundEnabled = preferences.trailerSoundEnabled,
                        trailerDelaySeconds = preferences.trailerDelaySeconds,
                        trailerInCards = preferences.trailerInCards,
                        trailerCinemaMode = preferences.trailerCinemaMode,
                        showBudget = preferences.showBudget,
                        showCertification = preferences.showCertification,
                        autoScrollHomeOverview = preferences.autoScrollHomeOverview,
                        clockFormat = preferences.clockFormat,
                        smoothScrolling = preferences.smoothScrolling,
                        homeBillboard = preferences.homeBillboard,
                        homeBillboardSource = preferences.homeBillboardSource
                    )

                    if (langChanged || logoLanguageChanged) {
                        invalidateContentLanguageCaches(normalizedLanguage)
                        loadHomeData(restart = true)
                    } else if (autoplayJustEnabled) {
                        _uiState.value.heroItem?.let(::hydrateHeroDetailsIfNeeded)
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e("HomeVM", "Failed to observe profile preferences: ${e.message}", e)
            }
        }

        // Subscribe to realtime watch_history events so Continue Watching refreshes on
        // this device within a few seconds of another device updating the shared
        // Supabase watch_history table. Before this, mid-playback updates from device A
        // were only visible on device B after a manual Home ON_RESUME or the 5-minute
        // periodic sync — so switching devices mid-episode always showed the stale
        // resume position. Fixes #91.
        viewModelScope.launch {
            // collectLatest + delay: a burst of events (a restore emits several) is handled once.
            realtimeSyncManager.watchHistoryEvents.collectLatest {
                delay(300L)
                // Fast path: directly update the progress bar on existing CW cards using
                // Supabase watch_history data (which Device A writes every ~5s). This gives
                // immediate visual feedback without waiting for the full Trakt re-fetch
                // (which can take 10+ seconds for profiles with hundreds of watched items).
                runCatching {
                    val historyEntries = watchHistoryRepository.getContinueWatching()
                    if (historyEntries.isNotEmpty()) {
                        val latestCategories = _uiState.value.categories.toMutableList()
                        val cwIndex = latestCategories.indexOfFirst { it.id == "continue_watching" }
                        if (cwIndex >= 0) {
                            val existingCategory = latestCategories[cwIndex]
                            val sortedHistory = historyEntries.sortedByDescending {
                                it.updated_at ?: it.paused_at.orEmpty()
                            }
                            val updatedItems = existingCategory.items.map { mediaItem ->
                                val mediaTypeKey = if (mediaItem.mediaType == MediaType.TV) "tv" else "movie"
                                val itemSeason = mediaItem.nextEpisode?.seasonNumber
                                val itemEpisode = mediaItem.nextEpisode?.episodeNumber
                                val exactKey = "$mediaTypeKey:${mediaItem.id}:${itemSeason ?: -1}:${itemEpisode ?: -1}"
                                val match = sortedHistory.firstOrNull { entry ->
                                    "${entry.media_type}:${entry.show_tmdb_id}:${entry.season ?: -1}:${entry.episode ?: -1}" == exactKey
                                }
                                if (match != null) {
                                    val storedProgress = (match.progress * 100f).toInt()
                                    val derivedProgress = if (storedProgress <= 0 && match.duration_seconds > 0 && match.position_seconds > 0) {
                                        ((match.position_seconds.toFloat() / match.duration_seconds.toFloat()) * 100f)
                                            .toInt()
                                            .coerceAtLeast(1)
                                    } else if (storedProgress <= 0 && match.position_seconds > 0) {
                                        1
                                    } else {
                                        storedProgress
                                    }
                                    mediaItem.copy(progress = derivedProgress.coerceIn(0, 100))
                                } else {
                                    mediaItem
                                }
                            }
                            latestCategories[cwIndex] = existingCategory.copy(items = updatedItems)
                            _uiState.value = _uiState.value.copy(categories = latestCategories)
                        }
                    }
                }
                // Full refresh: re-resolve from all sources (Trakt, local, Supabase).
                // This runs after the fast path so the progress bar updates immediately,
                // then the authoritative Trakt data (with correct subtitle/resume label)
                // replaces it when the fetch completes.
                refreshContinueWatchingOnly(force = true)
                refreshWatchedBadges(immediate = true)
                // Rebuild only Recently Watched after a burst of watched events;
                // keep the rest of Home and the current hero untouched.
                scheduleRecentlyWatchedHydration(delayMs = 450L)
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
            }
        }

        viewModelScope.launch {
            continueWatchingUpdates.updates.collect { update ->
                val activeProfileId = profileManager.getProfileIdSync().ifBlank { "default" }
                if (update.profileId != activeProfileId) return@collect

                val categories = when (update) {
                    is ContinueWatchingUpdate.Upsert -> {
                        val item = update.item.toMediaItem(context)
                        mediaRepository.cacheItem(item)
                        ContinueWatchingRowReducer.upsert(_uiState.value.categories, item)
                    }
                    is ContinueWatchingUpdate.Remove -> ContinueWatchingRowReducer.remove(
                        categories = _uiState.value.categories,
                        mediaType = update.mediaType,
                        tmdbId = update.tmdbId,
                        season = update.season,
                        episode = update.episode
                    )
                }
                val continueWatchingItems = categories
                    .firstOrNull { it.id == "continue_watching" }
                    ?.items
                    .orEmpty()
                if (update is ContinueWatchingUpdate.Remove) {
                    withContext(Dispatchers.IO) {
                        persistContinueWatchingCache(emptyList())
                    }
                }
                lastContinueWatchingItems = continueWatchingItems
                lastContinueWatchingUpdateMs = SystemClock.elapsedRealtime()
                _uiState.value = _uiState.value.copy(categories = categories)
            }
        }

        // Reload home data when account_sync changes arrive from another device
        // (catalogs, addons, settings pushed by TV/phone). This ensures the UI
        // reflects the latest state without waiting for the next ON_RESUME.
        viewModelScope.launch {
            realtimeSyncManager.accountSyncEvents.collectLatest {
                delay(750L)
                // The launcher row is refreshed by the paired watch-history event.
                loadHomeData()
            }
        }

        // Collect sync status so the UI can show a connection indicator.
        viewModelScope.launch {
            realtimeSyncManager.syncStatusFlow.collect { status ->
                _uiState.value = _uiState.value.copy(syncStatus = status)
            }
        }
        // Restore logo URL cache from disk off the main thread. This used to run
        // synchronously during HomeViewModel init, which made the profile->home
        // transition much more likely to hitch or ANR on phones with larger caches.
        viewModelScope.launch(Dispatchers.IO) {
            restoreLogoCacheFromDisk()
            val cachedLogos = snapshotLogoCache()
            if (cachedLogos.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    replaceCardLogoState(cachedLogos)
                }
                // Keep startup smooth: defer memory warmup until after initial Home rendering.
                delay(if (isLowRamDevice) 1_800L else 1_200L)
                val cachedUrls = synchronized(logoCacheLock) { logoCache.values.toList() }
                preloadLogoImages(
                    cachedUrls.takeLast(if (isLowRamDevice) 8 else 12),
                    batchLimit = if (isLowRamDevice) 4 else 6
                )
            }
        }

        // Instantly show last session's home categories from disk cache so the home
        // screen appears populated within 1 frame of launch — no skeleton loading
        // phase. loadHomeData() refreshes from TMDB in the background and silently
        // replaces the cached data when it arrives.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                applyContentLanguageFromPrefs()
                val cachedCategories = loadCategoriesCache()
                val orderedCachedCategories = if (cachedCategories.isNotEmpty()) {
                    runCatching {
                        orderHomeCategories(
                            categories = cachedCategories,
                            catalogOrder = catalogRepository.getCatalogs().map { it.id },
                        )
                    }.getOrDefault(cachedCategories)
                } else {
                    cachedCategories
                }
                if (orderedCachedCategories.isNotEmpty() && !hasRealBaseCategories()) {
                    val cachedHero = chooseInitialHero(orderedCachedCategories)
                    val cachedHeroKey = cachedHero?.let { "${it.mediaType}_${it.id}" }
                    val cachedHeroLogo = cachedHeroKey?.let { getCachedLogo(it) }
                    withContext(Dispatchers.Main) {
                        if (!hasRealBaseCategories()) {
                            val liveContinueWatching = _uiState.value.categories
                                .firstOrNull { it.id == "continue_watching" }
                            val mergedCategories = if (liveContinueWatching != null) {
                                listOf(liveContinueWatching) + orderedCachedCategories.filterNot {
                                    it.id == "continue_watching"
                                }
                            } else {
                                orderedCachedCategories
                            }
                            val liveHero = _uiState.value.heroItem
                            val cachedLiveHero = liveHero?.let { live ->
                                orderedCachedCategories.asSequence()
                                    .flatMap { it.items.asSequence() }
                                    .firstOrNull { it.id == live.id && it.mediaType == live.mediaType }
                            }
                            val finalHero = liveHero?.let { mergeHomeHeroMetadata(it, cachedLiveHero) } ?: cachedHero
                            val finalLogo = if (liveHero != null) {
                                _uiState.value.heroLogoUrl
                                    ?: getCachedLogo("${liveHero.mediaType}_${liveHero.id}")
                            } else {
                                cachedHeroLogo
                            }
                            _uiState.value = _uiState.value.copy(
                                isLoading = false,
                                isInitialLoad = false,
                                categories = mergedCategories,
                                heroItem = finalHero,
                                heroLogoUrl = finalLogo,
                                error = null
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            } finally {
                initialCategoriesCacheReady.complete(Unit)
            }
        }

        // Instantly show Continue Watching from disk cache before anything else loads.
        // When Trakt is connected, we still use the cache for instant display but the
        // cache will only contain Trakt-sourced items after the first successful
        // resolveContinueWatchingItems call (which saves Trakt-only data to the cache).
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cached = traktRepository.filterDismissedContinueWatchingItems(
                    preloadStartupContinueWatchingItems()
                )
                if (cached.isNotEmpty()) {
                    val merged = mergeContinueWatchingResumeData(cached)
                    val cwCategory = Category(
                        id = "continue_watching",
                        title = "Continue Watching",
                        items = merged.map { it.toMediaItem(context) }
                    )
                    cwCategory.items.forEach { mediaRepository.cacheItem(it) }

                    // Set hero item IMMEDIATELY from raw CW data (before the slow
                    // merge step) so the hero section, clear logo, and overview text
                    // appear on the very first frame after profile selection.
                    val rawFirstItem = merged.firstOrNull()?.toMediaItem(context)?.let { raw ->
                        getCachedHeroDetailsSnapshot(raw)?.let { raw.withHeroDetails(it) } ?: raw
                    }
                    val heroKey = rawFirstItem?.let { "${it.mediaType}_${it.id}" }
                    val heroLogo = heroKey?.let { getCachedLogo(it) }

                    withContext(Dispatchers.Main) {
                        if (rawFirstItem != null && _uiState.value.heroItem == null) {
                            if (heroLogo != null) {
                                if (isStartupSettling()) {
                                    scheduleStartupImageWarmup(logoUrls = listOf(heroLogo))
                                } else {
                                    preloadLogoImages(listOf(heroLogo), batchLimit = 1)
                                }
                            }
                            mediaRepository.cacheItem(rawFirstItem)
                            _uiState.value = _uiState.value.copy(
                                heroItem = rawFirstItem,
                                heroLogoUrl = heroLogo
                            )
                            if (isStartupSettling()) {
                                scheduleStartupHeroHydration(rawFirstItem)
                            } else {
                                hydrateHeroDetailsIfNeeded(rawFirstItem)
                            }
                        }

                        lastContinueWatchingItems = cwCategory.items
                        lastContinueWatchingUpdateMs = SystemClock.elapsedRealtime()
                        val updated = _uiState.value.categories.toMutableList()
                        val idx = updated.indexOfFirst { it.id == "continue_watching" }
                        if (idx >= 0) updated[idx] = cwCategory else updated.add(0, cwCategory)
                        _uiState.value = _uiState.value.copy(
                            categories = updated
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e("HomeVM", "preload CW cache failed: ${e.message}", e)
            }
        }
        scheduleInitialHomeLoad()
        // Defer heavy background warmups so first-launch navigation remains smooth.
        viewModelScope.launch {
            delay(if (isLowRamDevice) 10 * 60_000L else 8 * 60_000L)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                try {
                    iptvRepository.warmXtreamVodCachesIfPossible()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    AppLogger.e("HomeVM", "warmXtreamVodCachesIfPossible failed", e)
                }
            }
        }
        viewModelScope.launch {
            try {
                // Start CW fetch as soon as Trakt auth is available. This no longer
                // blocks on base catalog loading because the CW fetch runs in its own
                // coroutine and updates the row independently when ready.
                traktRepository.isAuthenticated.filter { it }.first()
                launchContinueWatchingFetch()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e("HomeVM", "auth observer CW refresh failed: ${e.message}", e)
            }
        }
        viewModelScope.launch {
            traktSyncService.syncEvents.collect { status ->
                if (status == com.arflix.tv.data.repository.SyncStatus.COMPLETED) {
                    refreshContinueWatchingOnly(force = true)
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            delay(if (isLowRamDevice) 6_000L else 3_000L)
            // Warm IPTV channels + EPG in background after startup settles.
            // First load from disk cache (fast), then do targeted network EPG refresh
            // for favorite channels so home screen shows current program info.
            try {
                iptvRepository.prefetchFreshStartupData()
                val snapshot = iptvRepository.getMemoryCachedSnapshot() ?: return@launch
                // Phase 2: Refresh EPG for favorite channels (lightweight network call)
                val snap = iptvRepository.getMemoryCachedSnapshot()
                if (snap != null) {
                    val startupChannelIds = buildSet {
                        addAll(snap.favoriteChannels.filter { it.isNotBlank() })
                        addAll(iptvRepository.observeTvSessionState().first().recentChannelIds.filter { it.isNotBlank() })
                    }
                    if (startupChannelIds.isNotEmpty()) {
                        val epgAgeMs = iptvRepository.cachedEpgAgeMs()
                        val shouldNetworkRefresh = epgAgeMs == Long.MAX_VALUE ||
                            epgAgeMs >= EPG_STARTUP_NETWORK_STALE_MS ||
                            startupChannelIds.any { channelId ->
                                needsRichCurrentEpg(snap.nowNext[channelId])
                            }
                        refreshTvCatalogEpg(
                            networkFetch = shouldNetworkRefresh,
                            requestedChannelIds = startupChannelIds,
                        )
                    }
                }
                    } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
        // Periodically refresh EPG data for IPTV rows after Home settles.
        viewModelScope.launch {
            delay(if (isLowRamDevice) 20_000L else 10_000L)
            startEpgRefreshTimer()
        }
        viewModelScope.launch {
            catalogRepository.observeCatalogs()
                .distinctUntilChanged()
                .collect { catalogs ->
                    // Apply catalog reorder/add/remove immediately on Home.
                    if (catalogs != activeHomeCatalogs) {
                        loadHomeData(restart = activeHomeCatalogs != null && !syncingHomeCatalogs)
                    }
                }
        }

        viewModelScope.launch {
            var previousStatus: com.arflix.tv.updater.UpdateStatus = com.arflix.tv.updater.UpdateStatus.Idle
            updateStatusManager.status.collect { status ->
                val hasBadge = status is com.arflix.tv.updater.UpdateStatus.UpdateAvailable || status is com.arflix.tv.updater.UpdateStatus.ReadyToInstall || status is com.arflix.tv.updater.UpdateStatus.Downloading

                var shouldAutoOpen = false
                var isIgnored = false
                if (status is com.arflix.tv.updater.UpdateStatus.UpdateAvailable) {
                    val persistedIgnoredTag = updatePreferences.ignoredTag.first()
                    if (persistedIgnoredTag == status.update.tag || updateStatusManager.sessionIgnoredTag == status.update.tag) {
                        isIgnored = true
                    }
                }

                // Auto-open only when we first discover a new unignored update
                if (status is com.arflix.tv.updater.UpdateStatus.UpdateAvailable && previousStatus !is com.arflix.tv.updater.UpdateStatus.UpdateAvailable && !isIgnored) {
                    shouldAutoOpen = true
                }

                _uiState.value = _uiState.value.copy(
                    updateStatus = status,
                    showAppUpdateDialog = if (shouldAutoOpen) true else _uiState.value.showAppUpdateDialog,
                    hasUpdateBadge = hasBadge && !isIgnored
                )

                previousStatus = status
            }
        }

    }

    /**
     * Set preloaded data from StartupViewModel for instant display.
     * This skips the initial network call since data is already loaded.
     *
     * Shows placeholder Continue Watching cards immediately while real data loads.
     */
    fun setPreloadedData(
        categories: List<Category>,
        heroItem: MediaItem?,
        heroLogoUrl: String?,
        logoCache: Map<String, String>
    ) {

        if (usedPreloadedData) {
            if (logoCache.isNotEmpty()) {
                if (putCachedLogos(logoCache)) {
                    publishLogoCacheSnapshotIfChanged()
                }
            }
            val currentState = _uiState.value
            if (heroLogoUrl != null && currentState.heroLogoUrl == null &&
                currentState.heroItem?.id == heroItem?.id && currentState.heroItem?.mediaType == heroItem?.mediaType
            ) {
                _uiState.value = currentState.copy(heroLogoUrl = heroLogoUrl)
            }
            return
        }
        if (categories.isEmpty()) {
            return
        }

        usedPreloadedData = true

        putCachedLogos(logoCache)

        // Filter out any existing continue_watching from preloaded data
        val filteredCategories = categories.filter { it.id != "continue_watching" }.toMutableList()

        // Preserve real CW data if we already have it (from disk cache preload in init).
        // Only show placeholders if we have NO real CW items yet.
        val existingCW = _uiState.value.categories.firstOrNull {
            it.id == "continue_watching" && it.items.isNotEmpty() &&
                it.items.none { item -> item.isPlaceholder }
        }
        if (existingCW != null) {
            filteredCategories.add(0, existingCW)
        } else {
            val placeholderItems = (1..5).map { index ->
                MediaItem(
                    id = -index, // Negative IDs for placeholders
                    title = "",
                    mediaType = MediaType.MOVIE,
                    isPlaceholder = true
                )
            }
            val placeholderContinueWatching = Category(
                id = "continue_watching",
                title = "Continue Watching",
                items = placeholderItems
            )
            filteredCategories.add(0, placeholderContinueWatching)
        }

        val startupHero = chooseInitialHero(filteredCategories) ?: heroItem
        val startupLogo = heroLogoUrl.takeIf {
            startupHero?.id == heroItem?.id && startupHero?.mediaType == heroItem?.mediaType
        }
        _uiState.value = preserveStartupHomeHero(_uiState.value.copy(
            isLoading = false,
            isInitialLoad = false,
            categories = filteredCategories,
            error = null
        ), startupHero, startupLogo)
        replaceCardLogoState(snapshotLogoCache())
        // Freshly rebuilt categories always start with isWatched=false; the 90s
        // debounce must not skip re-applying badges here or checkmarks stay
        // missing until the cooldown lapses on its own.
        refreshWatchedBadges(immediate = true)
    }

    private var cwFetchJob: Job? = null
    // Episode counts already resolved per card (show + season + episode). Lists that arrive later
    // from the history/Trakt path carry no counts, so without this the badge disappeared and was
    // re-fetched on every refresh.
    private val knownEpisodeCounts = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Int>>()
    private val prefetchedDetailsKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private val collectionCatalogByMediaId = ConcurrentHashMap<Int, CatalogConfig>()
    private val defaultCollectionCatalogById: Map<String, CatalogConfig> by lazy(LazyThreadSafetyMode.NONE) {
        mediaRepository.getDefaultCatalogConfigs()
            .filter { it.kind == CatalogKind.COLLECTION }
            .associateBy { it.id }
    }

    private fun resolveCollectionCatalog(item: MediaItem): CatalogConfig? {
        val catalog = resolveCachedCollectionCatalog(
            item = item,
            catalogsByMediaId = collectionCatalogByMediaId,
            catalogById = { catalogId ->
                savedCatalogById[catalogId] ?: defaultCollectionCatalogById[catalogId]
            }
        ) ?: return null
        collectionCatalogByMediaId[item.id] = catalog
        return catalog
    }

    fun getCollectionCatalog(item: MediaItem): CatalogConfig? {
        return resolveCollectionCatalog(item)
    }

    private val collectionTitleResById: Map<String, Int> = mapOf(
        "Featured" to R.string.featured,
        "Services" to R.string.services,
        "Streaming Services" to R.string.services,
        "Genres" to R.string.genres,
        "Movie Genres" to R.string.movie_genres,
        "TV Genres" to R.string.tv_genres,
        "Movie Studios" to R.string.movie_studios,
        "TV Networks" to R.string.tv_networks,
        "Decades" to R.string.decades,
        "Franchises" to R.string.franchises,
        "Networks" to R.string.networks,
        "Latest Movies" to R.string.collections_latest_movies,
        "Latest Shows" to R.string.collections_latest_shows,
        "Trending Movies" to R.string.trending_movies,
        "Trending Shows" to R.string.trending_in_shows,
        "Action" to R.string.collections_genre_action,
        "Comedy" to R.string.collections_genre_comedy,
        "Sci-Fi" to R.string.collections_genre_sci_fi,
        "Thriller" to R.string.collections_genre_thriller,
        "Drama" to R.string.collections_genre_drama,
        "Horror" to R.string.collections_genre_horror,
        "Documentary" to R.string.collections_genre_documentary,
        "Romance" to R.string.collections_genre_romance,
        "Animation" to R.string.collections_genre_animation,
        "Family" to R.string.collections_genre_family,
        "Fantasy" to R.string.collections_genre_fantasy,
        "Adventure" to R.string.collections_genre_adventure,
        "Superhero" to R.string.collections_genre_superhero,
        "War & Military" to R.string.collections_genre_war_military,
        "20's Movies" to R.string.collections_decade_20s,
        "10's Movies" to R.string.collections_decade_10s,
        "00's Movies" to R.string.collections_decade_00s,
        "90's Movies" to R.string.collections_decade_90s,
        "80's Movies" to R.string.collections_decade_80s,
        "70's Movies" to R.string.collections_decade_70s,
        "60's Movies" to R.string.collections_decade_60s,
    )

    /** Display-only localization of preinstalled collection/rail titles. The persisted
     *  CatalogConfig keeps the English title (used for matching/dedup); only the
     *  ephemeral Category/MediaItem shown on the home screen is translated. */
    private fun localizedCollectionTitle(title: String): String =
        collectionTitleResById[title]?.let { context.getString(it) } ?: title

    private fun toCollectionCategory(row: HomeCollectionRow): Category {
        val items = row.items.mapIndexed { index, config ->
            val fakeId = (config.id.hashCode() and Int.MAX_VALUE).let { if (it == 0) index + 1 else it }
            collectionCatalogByMediaId[fakeId] = config
            // Cards intentionally do NOT seed a clearlogo or a description
            // for collection tiles — the branded cover is the whole card,
            // per the design spec. Clearlogo lives only on the collection
            // detail hero; description lives only on detail, never on
            // the home-row card.
            MediaItem(
                id = fakeId,
                title = localizedCollectionTitle(config.title),
                overview = "",
                mediaType = MediaType.MOVIE,
                image = config.collectionCoverImageUrl.orEmpty(),
                backdrop = config.collectionFocusGifUrl
                    ?: config.collectionHeroImageUrl
                    ?: config.collectionCoverImageUrl,
                status = "collection:${config.id}",
                collectionGroup = config.collectionGroup,
                collectionTileShape = config.collectionTileShape,
                collectionHideTitle = config.collectionHideTitle
            )
        }
        return Category(
            id = row.id,
            title = localizedCollectionTitle(row.title),
            items = items
        )
    }

    /**
     * Fetch Continue Watching in its OWN coroutine that is NOT cancelled by
     * loadHomeData restarts. loadHomeData() is called multiple times during
     * startup (profile load, catalog observer, cloud pull), each cancelling
     * the previous job. When getContinueWatching() was inside that job, the
     * 30-60s Trakt fetch (all watched shows × progress API) was always getting
     * cancelled before completing. This decoupled coroutine survives those
     * restarts and updates the CW row independently when the data arrives.
     */
    private fun launchContinueWatchingFetch() {
        // Don't restart if already running
        if (cwFetchJob?.isActive == true) return
        cwFetchJob = viewModelScope.launch(Dispatchers.IO) {
            val localUpdateRevision = continueWatchingUpdates.revision
            val cached = try {
                preloadStartupContinueWatchingItems()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (error: Exception) {
                AppLogger.recordException(
                    throwable = error,
                    context = mapOf(
                        "error_area" to "ContinueWatching",
                        "cw_phase" to "preload_startup"
                    )
                )
                emptyList()
            }
            if (cached.isNotEmpty() && continueWatchingUpdates.revision == localUpdateRevision) {
                publishContinueWatching(cached)
            }

            // FAST PATH — resolve from cached Trakt/local data and publish
            // immediately. Avoids the 30–60s cold-refresh wait that used to
            // leave the CW row empty for minutes (especially when the Trakt
            // progress endpoint throttles with HTTP 429).
            val instant = try {
                resolveContinueWatchingItemsStable(forceFresh = false, allowNetwork = false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (error: Exception) {
                AppLogger.recordException(
                    throwable = error,
                    context = mapOf(
                        "error_area" to "ContinueWatching",
                        "cw_phase" to "instant"
                    )
                )
                emptyList()
            }
            if (instant.isNotEmpty() && continueWatchingUpdates.revision == localUpdateRevision) {
                publishContinueWatching(instant)
            }

            val firstHeroSource = instant.ifEmpty { cached }
            if (firstHeroSource.isNotEmpty() && continueWatchingUpdates.revision == localUpdateRevision) {
                val first = repairContinueWatchingMetadataIfNeeded(
                    firstHeroSource.take(1), prioritizeFirstItem = true
                ).firstOrNull()
                if (first != null && first != firstHeroSource.first() &&
                    continueWatchingUpdates.revision == localUpdateRevision
                ) {
                    publishContinueWatching(listOf(first) + firstHeroSource.drop(1))
                }
            }

            // SLOW PATH — do a freshness refresh in the background. If it
            // returns something different, republish. Swallows transient
            // Trakt 429s so the visible row doesn't blink back to empty.
            delayUntilStartupSettled(extraDelayMs = 4_000L)
            val hydratedInstant = repairContinueWatchingMetadataIfNeeded(instant)
            if (
                hydratedInstant != instant &&
                continueWatchingUpdates.revision == localUpdateRevision
            ) {
                publishContinueWatching(hydratedInstant)
            }
            val fresh = try {
                resolveContinueWatchingItemsStable(forceFresh = true, allowNetwork = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (error: Exception) {
                AppLogger.recordException(
                    throwable = error,
                    context = mapOf(
                        "error_area" to "ContinueWatching",
                        "cw_phase" to "fresh"
                    )
                )
                emptyList()
            }
            if (
                fresh.isNotEmpty() &&
                fresh != instant &&
                continueWatchingUpdates.revision == localUpdateRevision
            ) {
                // Without repairing metadata here, items missing year/releaseDate/backdrop
                // (common straight from the tracking provider) overwrite the already
                // hydrated instant list, causing hero fields like the release year to
                // flash away until the next repair pass runs.
                val hydratedFresh = repairContinueWatchingMetadataIfNeeded(fresh)
                if (continueWatchingUpdates.revision == localUpdateRevision) {
                    publishContinueWatching(hydratedFresh)
                }
            }
            val traktConnected = try {
            traktRepository.hasTrakt()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
            if (traktConnected && cached.isEmpty() && instant.isEmpty() && fresh.isEmpty()) {
                AppLogger.breadcrumb(
                    tag = "ContinueWatching",
                    message = "trakt_connected_empty_all_paths",
                    severity = "warning"
                )
            }
            if (cached.isEmpty() && instant.isEmpty() && fresh.isEmpty() &&
                continueWatchingUpdates.revision == localUpdateRevision
            ) {
                withContext(Dispatchers.Main) { dropPlaceholderContinueWatching() }
            }
        }
    }

    private suspend fun isTraktConnectedSafe(): Boolean = try {
        traktRepository.hasTrakt()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Removes a Continue Watching row that has no real items, e.g. the skeleton row after an empty fetch. */
    private fun dropPlaceholderContinueWatching() {
        val current = _uiState.value.categories
        val index = current.indexOfFirst { it.id == "continue_watching" }
        val row = current.getOrNull(index) ?: return
        if (row.items.any { !it.isPlaceholder }) return
        _uiState.value = _uiState.value.copy(
            categories = current.toMutableList().also { it.removeAt(index) }
        )
    }

    private fun restartContinueWatchingFetch() {
        cwFetchJob?.cancel()
        cwFetchJob = null
        launchContinueWatchingFetch()
    }

    private suspend fun publishContinueWatching(rawItems: List<ContinueWatchingItem>) {
        val items = withKnownEpisodeCounts(rawItems)
        rememberEpisodeCounts(items)
        withContext(Dispatchers.IO) {
            persistContinueWatchingCache(items)
        }
        val continueWatchingCategory = Category(
            id = "continue_watching",
            title = "Continue Watching",
            items = items.map { it.toMediaItem(context) }
        )
        continueWatchingCategory.items.forEach { mediaRepository.cacheItem(it) }
        lastContinueWatchingItems = continueWatchingCategory.items
        lastContinueWatchingUpdateMs = SystemClock.elapsedRealtime()
        withContext(Dispatchers.Main) {
            val current = _uiState.value.categories.toMutableList()
            val cwIdx = current.indexOfFirst { it.id == "continue_watching" }
            if (cwIdx >= 0) {
                current[cwIdx] = continueWatchingCategory
            } else {
                current.add(0, continueWatchingCategory)
            }
            val state = _uiState.value
            val refreshedHero = state.heroItem?.let { visible ->
                continueWatchingCategory.items.firstOrNull {
                    it.id == visible.id && it.mediaType == visible.mediaType
                }?.let { mergeHomeHeroMetadata(it, visible) } ?: visible
            }
            _uiState.value = state.copy(categories = current, heroItem = refreshedHero)
        }
    }

    private fun loadHomeData(restart: Boolean = false) {
        if (restart) {
            loadHomeJob?.cancel()
            homeReloadGate.reset()
        }
        if (!homeReloadGate.request()) return
        homeDataLoadAttempted = true
        val requestId = ++loadHomeRequestId
        loadHomeJob = viewModelScope.launch loadHome@{
            val loadStartedAt = SystemClock.elapsedRealtime()
            fun logLoadStage(stage: String) {
                Log.d("HomePerf", "load=$requestId stage=$stage elapsedMs=${SystemClock.elapsedRealtime() - loadStartedAt}")
            }
            var readyRowsPublisher: HomeCategoryBatcher? = null
            logLoadStage("started")
            try {
                initialCategoriesCacheReady.await()
                if (requestId != loadHomeRequestId) return@loadHome
                applyContentLanguageFromPrefs()
                launchContinueWatchingFetch()
                val localCatalogs = withContext(Dispatchers.IO) { catalogRepository.getCatalogs() }
                val localTv = withContext(Dispatchers.IO) {
                    runCatching { buildIptvTvCategories() }.getOrDefault(emptyMap())
                }
                if (requestId != loadHomeRequestId) return@loadHome
                val localRows = mergeIptvHomeCategories(
                    _uiState.value.categories, localTv, localCatalogs.map { it.id },
                )
                _uiState.value = _uiState.value.copy(
                    categories = localRows,
                    heroItem = _uiState.value.heroItem ?: chooseInitialHero(localRows),
                    isLoading = !localRows.any(::hasRealItems),
                    isInitialLoad = false,
                )
                logLoadStage("local_tv_rows_published")
                if (_uiState.value.categories.isEmpty()) {
                    val persistedCatalogs = withContext(Dispatchers.IO) {
                        runCatching { catalogRepository.getCatalogs() }.getOrDefault(emptyList())
                    }
                    val persistedSkeleton = buildProfileSkeletonCategories(
                        savedCatalogs = persistedCatalogs,
                        cachedContinueWatching = emptyList()
                    )
                    if (requestId != loadHomeRequestId) return@loadHome
                    if (persistedSkeleton.isNotEmpty()) {
                        val currentHero = _uiState.value.heroItem
                        _uiState.value = _uiState.value.copy(
                            isLoading = true,
                            isInitialLoad = false,
                            categories = persistedSkeleton,
                            heroItem = currentHero,
                            heroLogoUrl = _uiState.value.heroLogoUrl,
                            error = null
                        )
                    }
                }

                if (_uiState.value.categories.isEmpty()) {
                    // Build the early skeleton from the default catalog list minus any
                    // preinstalled catalogs the user has explicitly hidden for the active
                    // profile. Without this filter, deleted catalogs flash back into view
                    // for 1-3 seconds on every cold load and on every loadHomeData() call,
                    // which is the "catalog reappears after deletion" symptom reported in
                    // issue #71 (and the duplicate #74 which we already closed).
                    val hiddenForSkeleton = runCatching {
                        catalogRepository.getHiddenPreinstalledCatalogIdsForActiveProfile().toSet()
                    }.getOrDefault(emptySet())
                    val skeletonDefaults = mediaRepository.getDefaultCatalogConfigs()
                        .filterNot { cfg -> cfg.isPreinstalled && cfg.id in hiddenForSkeleton }
                    val earlySkeleton = buildProfileSkeletonCategories(
                        savedCatalogs = skeletonDefaults,
                        cachedContinueWatching = emptyList()
                    )
                    if (requestId != loadHomeRequestId) return@loadHome
                    if (earlySkeleton.isNotEmpty()) {
                        val currentHero = _uiState.value.heroItem
                        _uiState.value = _uiState.value.copy(
                            isLoading = true,
                            isInitialLoad = false,
                            categories = earlySkeleton,
                            heroItem = currentHero
                                ?: earlySkeleton.firstOrNull()?.items?.firstOrNull { !it.isPlaceholder },
                            heroLogoUrl = _uiState.value.heroLogoUrl,
                            error = null
                        )
                    }
                }

                val cachedContinueWatching = preloadStartupContinueWatchingItems()
                val mergedCachedContinueWatching = mergeContinueWatchingResumeData(cachedContinueWatching)
                syncingHomeCatalogs = true
                val savedCatalogs = withContext(networkDispatcher) {
                    runCatching {
                        streamRepository.removeCustomAddonsByUrl(
                            CollectionTemplateManifest.autoInstalledAddonUrls() +
                                MediaRepository.STREAMING_COLLECTION_ADDON_URL
                        )
                        streamRepository.removeCustomAddonsByManifestIds(
                            CollectionTemplateManifest.collectionOnlyAddonManifestIdsForCleanup()
                        )
                        val addons = streamRepository.installedAddons.first()
                        catalogRepository.syncAddonCatalogs(addons)
                        catalogRepository.syncHomeServerCatalogs(
                            homeServerRepository.getCatalogCandidates(),
                            removeMissing = homeServerRepository.currentConnections().let { connections ->
                                connections.isEmpty() || connections.any { it.collections.isNotEmpty() }
                            }
                        )
                        // Ensure built-in preinstalled catalogs exist, then re-read
                        // the persisted catalog list so the returned value includes
                        // BOTH built-ins AND the addon catalogs just synced above.
                        // Previously `ensurePreinstalledDefaults()` was returned
                        // directly, and its output didn't include newly-synced
                        // addon catalogs — that's why user-added Stremio addons
                        // (Bharat Binge, AIO Metadata, etc.) appeared in the
                        // Catalogs tab but were dropped from the Home screen.
                        catalogRepository.ensurePreinstalledDefaults(
                            mediaRepository.getDefaultCatalogConfigs()
                        )
                        catalogRepository.getCatalogs()
                    }.getOrElse {
                        if (it is CancellationException) throw it
                        AppLogger.e("HomeVM", "Failed to synchronize Home catalogs", it)
                        // If sync/defaults fail, fall back to whatever is already saved
                        // (includes user's custom Trakt catalogs) instead of only preinstalled defaults.
                        runCatching { catalogRepository.getCatalogs() }
                            .getOrDefault(mediaRepository.getDefaultCatalogConfigs())
                    }
                }
                savedCatalogById.clear()
                savedCatalogs.forEach { savedCatalogById[it.id] = it }
                activeHomeCatalogs = savedCatalogs
                syncingHomeCatalogs = false
                categoryPaginationStates.clear()

                val catalogOrder = savedCatalogs.map { it.id }
                val catalogById = savedCatalogs.associateBy { it.id }
                val publisher = HomeCategoryBatcher(this, publish = { batch ->
                    if (requestId == loadHomeRequestId) {
                        trace("StreamNet.Home.publishRows") {
                            val current = _uiState.value
                            val rows = batch.fold(current.categories) { existing, ready ->
                                mergeReadyHomeCategory(existing, ready, catalogOrder)
                            }
                            val hasReadyContent = rows.any(::hasRealItems)
                            val updated = current.copy(
                                categories = rows,
                                heroItem = current.heroItem ?: chooseInitialHero(rows),
                                isLoading = !hasReadyContent,
                                isInitialLoad = false,
                                categoryHasMoreMap = categoryPaginationStates.mapValues { it.value.hasMore },
                                error = null,
                            )
                            if (updated != current) _uiState.value = updated
                            if (hasReadyContent) markHomeDataLoadSuccessful(requestId)
                            logLoadStage("row_batch_published_${batch.size}")
                        }
                    }
                })
                readyRowsPublisher = publisher
                suspend fun publishReadyCategory(category: Category) {
                    val config = catalogById[category.id] ?: return
                    if (isCollectionRailConfig(config) || isCollectionTileConfig(config)) return
                    if (config.sourceType == CatalogSourceType.ADDON &&
                        category.title.trim().lowercase(Locale.US) in HOME_SERVICE_CATALOG_TITLES
                    ) return
                    withContext(Dispatchers.Main.immediate) {
                        if (requestId != loadHomeRequestId) return@withContext
                        val ready = category.copy(title = config.title.ifBlank { category.title })
                            .withTop10CapIfNeeded()
                        publisher.offer(
                            ready,
                            immediately = !_uiState.value.categories.any(::hasRealItems) && hasRealItems(ready),
                        )
                    }
                }

                // When Home is opened from profile selection, avoid an empty frame by showing
                // profile-ordered skeleton rows immediately while real catalogs load.
                if (_uiState.value.categories.isEmpty()) {
                    val skeletonCategories = buildProfileSkeletonCategories(
                        savedCatalogs = savedCatalogs,
                        cachedContinueWatching = mergedCachedContinueWatching
                    )
                    if (requestId != loadHomeRequestId) return@loadHome
                    if (skeletonCategories.isNotEmpty()) {
                        val skeletonHero = chooseInitialHero(skeletonCategories)
                        _uiState.value = _uiState.value.copy(
                            isLoading = true,
                            isInitialLoad = false,
                            categories = skeletonCategories,
                            heroItem = skeletonHero,
                            heroLogoUrl = null,
                            error = null
                        )
                    }
                } else {
                    // Keep preloaded/previous UI visible and refresh in background.
                    _uiState.value = _uiState.value.copy(isLoading = false, error = null)
                }

                val currentBaseCategories = _uiState.value.categories.filter {
                    it.id != "continue_watching" && !it.id.startsWith("collection_row_")
                }
                val watchedCategoriesDeferred = async(Dispatchers.IO) {
                    runCatching {
                        buildRecentlyWatchedCategories(
                            visibleCatalogIds = savedCatalogs.mapTo(mutableSetOf()) { it.id },
                        )
                    }.getOrDefault(emptyMap())
                }
                val tvCategories = withContext(Dispatchers.IO) {
                    runCatching { buildIptvTvCategories() }.getOrDefault(emptyMap())
                }
                if (requestId != loadHomeRequestId) return@loadHome
                val earlyTvCategories = mergeIptvHomeCategories(
                    current = _uiState.value.categories,
                    freshById = tvCategories,
                    catalogOrder = savedCatalogs.map { it.id },
                )
                _uiState.value = _uiState.value.copy(
                    categories = earlyTvCategories,
                    heroItem = _uiState.value.heroItem ?: chooseInitialHero(earlyTvCategories),
                    isLoading = !earlyTvCategories.any(::hasRealItems),
                    isInitialLoad = false,
                )
                logLoadStage("tv_rows_published")
                warmFirstIptvRailArtwork(earlyTvCategories)

                var loadedFreshCatalogRows = false
                var categories = withContext(networkDispatcher) {
                    val mdblistConfigs = savedCatalogs.filter {
                        it.isPreinstalled && !it.sourceUrl.isNullOrBlank() &&
                            !isCollectionRailConfig(it) && !isCollectionTileConfig(it)
                    }
                    val customCatalogConfigs = savedCatalogs.filter(::isCustomCatalogConfig)
                    val remoteCatalogIds = (mdblistConfigs + customCatalogConfigs).mapTo(mutableSetOf()) { it.id }
                    val catalogSemaphore = Semaphore(if (isLowRamDevice) 1 else 2)
                    val remoteCatalogJobs = savedCatalogs.filter { it.id in remoteCatalogIds }.map { cfg ->
                        async(networkDispatcher) {
                            catalogSemaphore.withPermit {
                                try {
                                    val result = mediaRepository.loadCustomCatalogPage(
                                        catalog = cfg, offset = 0,
                                        limit = if (cfg.isPreinstalled) {
                                            if (isHardCappedTop10Catalog(cfg.id)) TOP_10_ITEM_LIMIT else 20
                                        } else catalogInitialLimit(cfg),
                                    )
                                    if (result.items.isEmpty()) return@withPermit null
                                    val category = Category(cfg.id, cfg.title, result.items).withTop10CapIfNeeded()
                                    categoryPaginationStates[cfg.id] = CategoryPaginationState(
                                        loadedCount = category.items.size,
                                        hasMore = result.hasMore && !isHardCappedTop10Catalog(cfg.id),
                                    )
                                    publishReadyCategory(category)
                                    category
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    AppLogger.e("HomeVM", "Failed to load Home catalog ${cfg.id}", e)
                                    null
                                }
                            }
                        }
                    }
                    val baseCategories = runCatching {
                        mediaRepository.getHomeCategories { publishReadyCategory(it) }
                    }.getOrElse {
                        if (it is CancellationException) throw it
                        AppLogger.e("HomeVM", "Failed to load TMDB Home rows", it)
                        emptyList()
                    }
                    loadedFreshCatalogRows = baseCategories.any(::hasRealItems)
                    logLoadStage("tmdb_rows_ready")

                    val watchedCategories = watchedCategoriesDeferred.await()
                    val baseById = LinkedHashMap<String, Category>().apply {
                        currentBaseCategories.forEach { put(it.id, it) }
                        baseCategories.forEach { put(it.id, it) }
                        _sportsHomeRows.value.forEach { put(it.id, it) }
                        listOf(
                            FAVORITE_TV_CATEGORY_ID,
                            RECENT_TV_CATEGORY_ID,
                            RECENTLY_WATCHED_MOVIES_CATEGORY_ID,
                            RECENTLY_WATCHED_SERIES_CATEGORY_ID,
                        ).forEach { categoryId ->
                            val category = tvCategories[categoryId] ?: watchedCategories[categoryId]
                            if (category != null) put(categoryId, category) else remove(categoryId)
                        }
                    }

                    // Split preinstalled into TMDB-based and MDBList-based
                    val tmdbPreinstalled = savedCatalogs
                        .filter {
                            it.isPreinstalled &&
                                it.sourceUrl.isNullOrBlank() &&
                                !isCollectionRailConfig(it) &&
                                !isCollectionTileConfig(it)
                        }
                        .mapNotNull { cfg ->
                            val category = baseById[cfg.id] ?: return@mapNotNull null
                            if (cfg.title.isNotBlank() && cfg.title != category.title) {
                                category.copy(title = cfg.title)
                            } else {
                                category
                            }
                        }
                    // Publish the built-in rows as soon as TMDB responds. Addon,
                    // MDBList, home-server and logo enrichment may take longer, but
                    // they must not hold Trending/Continue Watching in skeleton state.
                    val publishedTmdbIds = baseCategories.mapTo(mutableSetOf()) { it.id }
                    tmdbPreinstalled.filterNot {
                        isIptvLiveHomeCategory(it.id) ||
                            it.id in publishedTmdbIds || it.id in remoteCatalogIds
                    }
                        .forEach { publishReadyCategory(it) }
                    val remoteCategories = remoteCatalogJobs.awaitAll().filterNotNull()
                    val mdblistIds = mdblistConfigs.mapTo(mutableSetOf()) { it.id }
                    val mdblistCategories = remoteCategories.filter { it.id in mdblistIds }
                    loadedFreshCatalogRows = loadedFreshCatalogRows || mdblistCategories.any(::hasRealItems)
                    val cachedMdblist = currentBaseCategories.filter { it.id in mdblistIds }
                    val allPreinstalledById = (cachedMdblist + tmdbPreinstalled + mdblistCategories).associateBy { it.id }
                    val preinstalled = savedCatalogs
                        .filter {
                            it.isPreinstalled &&
                                !isCollectionRailConfig(it) &&
                                !isCollectionTileConfig(it)
                        }
                        .mapNotNull { cfg -> allPreinstalledById[cfg.id] }
                    val customIds = customCatalogConfigs.mapTo(mutableSetOf()) { it.id }
                    val freshCustomCategories = remoteCategories.filter { it.id in customIds }
                    logLoadStage("custom_rows_ready")
                    loadedFreshCatalogRows = loadedFreshCatalogRows || freshCustomCategories.any(::hasRealItems)

                    // Fall back to previously cached data for any custom catalog
                    // that failed to load in this round
                    val stickyCustomById = currentBaseCategories
                        .filter { category ->
                            customCatalogConfigs.any { it.id == category.id } && category.items.isNotEmpty()
                        }
                        .associateBy { it.id }
                    val freshCustomById = freshCustomCategories.associateBy { it.id }

                    // Build the final list following the user's savedCatalogs order
                    // for ALL catalog types (preinstalled, MDBList, custom/Trakt).
                    // The previous code added all preinstalled first, then appended
                    // custom catalogs at the end — which ignored the user's configured
                    // ordering and always put Favorite TV before custom catalogs
                    // regardless of where the user placed it.
                    val allById = LinkedHashMap<String, Category>()
                    // Seed with preinstalled data
                    preinstalled.forEach { allById[it.id] = it }
                    // Layer on fresh custom catalog data (prefer fresh, fall back to cached)
                    customCatalogConfigs.forEach { cfg ->
                        val cat = freshCustomById[cfg.id]
                            ?: stickyCustomById[cfg.id]
                            ?: return@forEach
                        allById[cat.id] = cat
                    }
                    // Fallback: if no preinstalled loaded at all, use base/cached
                    if (preinstalled.isEmpty()) {
                        val fallback = baseCategories.ifEmpty { currentBaseCategories.ifEmpty { lastResolvedBaseCategories } }
                        fallback.forEach { allById.putIfAbsent(it.id, it) }
                    }

                    // Resolve in savedCatalogs order — this is the user's configured
                    // catalog ordering from Settings > Catalogs.
                    // Addon-provided service-branded catalogs (Netflix, Disney+,
                    // Hulu etc. rows contributed by aio-metadata / org.kris /
                    // local scraper addons) are suppressed here - we already surface
                    // those services via the collection-tile Services row, so
                    // having a second identically-named catalog row below it
                    // was duplicative per user feedback. Preinstalled catalogs
                    // (Trending, Just Added, Top 10, etc.) are never skipped.
                    val resolved = savedCatalogs.mapNotNull { cfg ->
                        if (isCollectionRailConfig(cfg) || isCollectionTileConfig(cfg)) {
                            return@mapNotNull null
                        }
                        val cat = allById[cfg.id]
                        if (cat == null || cat.items.isEmpty()) return@mapNotNull null
                        if (cfg.sourceType == CatalogSourceType.ADDON &&
                            cat.title.trim().lowercase(Locale.US) in HOME_SERVICE_CATALOG_TITLES
                        ) return@mapNotNull null
                        cat.withTop10CapIfNeeded()
                    }.toMutableList()
                    resolved
                }
                val collectionRows = withContext(networkDispatcher) {
                    val collectionConfigs = genreFanartRepository.decorateCatalogs(
                        savedCatalogs.filter { cfg ->
                            isCollectionTileConfig(cfg) && CollectionTemplateManifest.isValidCollectionConfig(cfg)
                        }
                    )

                    savedCatalogs.mapNotNull { cfg ->
                        if (!isCollectionRailConfig(cfg) || !CollectionTemplateManifest.isValidCollectionConfig(cfg)) {
                            return@mapNotNull null
                        }
                        val group = cfg.collectionGroup ?: return@mapNotNull null
                        val items = collectionConfigs
                            .filter { it.collectionGroup == group }
                        if (items.isEmpty()) {
                            null
                        } else {
                            HomeCollectionRow(
                                id = collectionRowId(group),
                                title = cfg.title,
                                items = items
                            )
                        }
                    }
                }
                val categoryById = categories.associateBy { it.id }
                val collectionCategoryById = collectionRows.associateBy { it.id }
                categories = savedCatalogs.mapNotNull { cfg ->
                    when {
                        isCollectionTileConfig(cfg) -> null
                        isCollectionRailConfig(cfg) -> {
                            val group = cfg.collectionGroup ?: return@mapNotNull null
                            collectionCategoryById[collectionRowId(group)]?.let { toCollectionCategory(it) }
                        }
                        else -> categoryById[cfg.id]
                    }
                }.toMutableList()
                if (categories.any { it.id != "continue_watching" && !it.id.startsWith("collection_row_") }) {
                    lastResolvedBaseCategories = categories.filter {
                        it.id != "continue_watching" && !it.id.startsWith("collection_row_")
                    }
                }
                categories.forEach { category ->
                    if (category.id != "continue_watching" && !category.id.startsWith("collection_row_")) {
                        categoryPaginationStates.getOrPut(category.id) {
                            CategoryPaginationState(
                                loadedCount = category.items.size,
                                hasMore = !isSportsCatalogRow(category.id) &&
                                    category.items.size >= getCategoryPageSize(category.id) &&
                                    !isHardCappedTop10Catalog(category.id)
                            )
                        }
                    }
                }
                if (requestId != loadHomeRequestId) return@loadHome

                val existingCW = _uiState.value.categories.firstOrNull {
                    it.id == "continue_watching" && it.items.isNotEmpty() &&
                        it.items.none { item -> item.isPlaceholder }
                }
                if (existingCW != null) {
                    categories.add(0, existingCW)
                } else if (cachedContinueWatching.isNotEmpty()) {
                    // Show the persisted CW cache instantly regardless of
                    // whether Trakt is connected. For Trakt users, the cache
                    // holds the last-successful Trakt resolution, so there's
                    // no reason to gate it behind auth — the slow fresh
                    // Trakt fetch (launchContinueWatchingFetch below) will
                    // still overwrite the row when it finishes. Previously
                    // Trakt users saw the row disappear during loadHomeData
                    // and only reappear 30-60s later when the fresh fetch
                    // completed.
                    val cwCat = Category(
                        id = "continue_watching",
                        title = "Continue Watching",
                        items = mergedCachedContinueWatching.map { it.toMediaItem(context) }
                    )
                    categories.add(0, cwCat)
                }
                // The independent CW fetch was started before catalog loading.

                // During catalog-triggered reloads, chooseInitialHero can pick
                // the first Continue Watching item and overwrite the currently
                // focused hero. Preserve the existing hero when possible, and
                // let the focus watcher correct it on the next focus change.
                val heroItem = if (_uiState.value.heroItem != null) {
                    val currentHero = _uiState.value.heroItem!!
                    // Preserve current hero during reload.  Try to find it in the fresh
                    // categories; if the same id/mediaType still exists, use the fresh
                    // instance to ensure reference consistency.  If not found, keep the
                    // old hero — it's still valid UI and the hero-update LaunchedEffect
                    // will correct it when the user moves focus.
                    categories.asSequence()
                        .flatMap { it.items.asSequence() }
                        .firstOrNull { it.id == currentHero.id && it.mediaType == currentHero.mediaType }
                        ?: currentHero
                } else {
                    chooseInitialHero(categories)
                }

                publisher.flush()
                // Keep the last rendered presentation while the background
                // badge/artwork jobs catch up with a fresh catalog snapshot.
                val previousItems = _uiState.value.categories
                    .asSequence()
                    .flatMap { it.items.asSequence() }
                    .associateBy { "${it.mediaType.name}:${it.id}" }
                val awaitingContinueWatching = isTraktConnectedSafe()
                val stabilizedCategories = preserveLiveHomeRows(
                    current = _uiState.value.categories,
                    incoming = categories,
                    catalogOrder = savedCatalogs.map { it.id },
                    keepContinueWatchingPlaceholders = awaitingContinueWatching,
                ).map { category ->
                    val latestCategory = _uiState.value.categories.firstOrNull { it.id == category.id }
                    val retainedCategory = mergeReadyHomeCategory(
                        current = listOfNotNull(latestCategory),
                        ready = category,
                        catalogOrder = listOf(category.id),
                    ).firstOrNull() ?: category
                    retainedCategory.copy(
                        items = retainedCategory.items.map { item ->
                            val previous = previousItems["${item.mediaType.name}:${item.id}"]
                                ?: return@map item
                            item.copy(
                                image = item.image.ifBlank { previous.image },
                                backdrop = item.backdrop ?: previous.backdrop,
                                year = item.year.ifBlank { previous.year },
                                releaseDate = item.releaseDate ?: previous.releaseDate,
                                overview = item.overview.ifBlank { previous.overview },
                                isWatched = item.isWatched || previous.isWatched,
                                isPartiallyWatched = item.isPartiallyWatched || previous.isPartiallyWatched,
                            )
                        }
                    )
                }
                val stabilizedHero = heroItem?.let { hero ->
                    val candidate = stabilizedCategories.asSequence()
                        .flatMap { it.items.asSequence() }
                        .firstOrNull { it.id == hero.id && it.mediaType == hero.mediaType }
                        ?: hero
                    mergeHomeHeroMetadata(candidate, _uiState.value.heroItem)
                }
                stabilizedCategories.forEach { category ->
                    categoryPaginationStates[category.id]?.loadedCount = category.items.size
                }

                // The catalog rows are complete enough to use now. Logo lookups and
                // image preloads continue below and update decoration independently.
                // Previously the whole page stayed in skeleton state until every logo
                // request completed.
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    isInitialLoad = false,
                    categories = stabilizedCategories,
                    collectionRows = collectionRows,
                    heroItem = stabilizedHero,
                    categoryHasMoreMap = categoryPaginationStates.mapValues { it.value.hasMore },
                    error = null
                )
                logLoadStage("catalog_rows_published")
                stabilizedHero?.let { item ->
                    if (isStartupSettling()) {
                        scheduleStartupHeroHydration(item)
                    } else {
                        hydrateHeroDetailsIfNeeded(item)
                    }
                }

                // Preload logos for the first visible rows so card overlays appear immediately.
                // Skip IPTV items — their channel logo is already in item.image.
                // Skip items with disk-cached logos — no network call needed.
                val itemsToPreload = stabilizedCategories
                    .take(initialLogoPrefetchRows)
                    .flatMap { it.items.take(initialLogoPrefetchItemsPerRow) }
                    .filter { isActionableMediaItem(it) && !isIptvItem(it) }

                // Separate: items already in logo cache (instant) vs items needing fetch
                val cachedLogoResults = mutableMapOf<String, String>()
                val itemsNeedingFetch = mutableListOf<MediaItem>()
                for (item in itemsToPreload) {
                    val key = "${item.mediaType}_${item.id}"
                    val cached = getCachedLogo(key)
                    if (cached != null) {
                        cachedLogoResults[key] = cached
                    } else {
                        itemsNeedingFetch.add(item)
                    }
                }

                // If we have disk-cached logos, publish them immediately (before network fetch)
                if (cachedLogoResults.isNotEmpty()) {
                    val heroLogoFromCache = heroItem?.let { item ->
                        val key = "${item.mediaType}_${item.id}"
                        cachedLogoResults[key]
                    }
                    if (heroLogoFromCache != null || cachedLogoResults.isNotEmpty()) {
                        // Use high batch limit for initial display — preload all cached logos at once
                        if (isStartupSettling()) {
                            scheduleStartupImageWarmup(logoUrls = cachedLogoResults.values.toList())
                        } else {
                            preloadLogoImages(
                                cachedLogoResults.values.toList(),
                                batchLimit = if (isLowRamDevice) 4 else 6
                            )
                        }
                        _uiState.value = _uiState.value.copy(
                            heroLogoUrl = if (_uiState.value.heroItem?.id == heroItem?.id &&
                                _uiState.value.heroItem?.mediaType == heroItem?.mediaType
                            ) heroLogoFromCache ?: _uiState.value.heroLogoUrl else _uiState.value.heroLogoUrl,
                        )
                        replaceCardLogoState(snapshotLogoCache())
                    }
                }

                // Fetch remaining logos from TMDB (only items not in disk cache)
                val logoJobs = itemsNeedingFetch.map { item ->
                    async(networkDispatcher) {
                        val key = "${item.mediaType}_${item.id}"
                        try {
                            val logoUrl = mediaRepository.getLogoUrl(item.mediaType, item.id)
                            if (logoUrl != null) key to logoUrl else null
                        } catch (e: Exception) {
                if (e is CancellationException) throw e

                            null
                        }
                    }
                }
                val fetchedLogoResults = logoJobs.awaitAll().filterNotNull().toMap()
                if (requestId != loadHomeRequestId) return@loadHome

                val logoResults = cachedLogoResults + fetchedLogoResults

                // Phase 1.2: Preload actual images with Coil (only newly fetched)
                if (fetchedLogoResults.isNotEmpty()) {
                    if (isStartupSettling()) {
                        scheduleStartupImageWarmup(logoUrls = fetchedLogoResults.values.toList())
                    } else {
                        preloadLogoImages(
                            fetchedLogoResults.values.toList(),
                            batchLimit = if (isLowRamDevice) 4 else 6
                        )
                    }
                }

                // Also preload backdrop images for first row
                val backdropUrls = categories.firstOrNull()?.items?.take(initialBackdropPrefetchItems)?.mapNotNull {
                    it.backdrop ?: it.image
                } ?: emptyList()
                if (isStartupSettling()) {
                    scheduleStartupImageWarmup(backdropUrls = backdropUrls)
                } else {
                    preloadBackdropImages(backdropUrls)
                }

                val heroLogoUrl = heroItem?.let { item ->
                    val key = "${item.mediaType}_${item.id}"
                    getCachedLogo(key) ?: logoResults[key]
                }

                putCachedLogos(logoResults)

                val isAuthenticated = traktRepository.isAuthenticated.first()
                _uiState.value = _uiState.value.copy(
                    heroLogoUrl = if (_uiState.value.heroItem?.id == heroItem?.id &&
                        _uiState.value.heroItem?.mediaType == heroItem?.mediaType
                    ) heroLogoUrl else _uiState.value.heroLogoUrl,
                    isAuthenticated = isAuthenticated,
                )
                if (loadedFreshCatalogRows) {
                    markHomeDataLoadSuccessful(requestId)
                }
                if (iptvRepository.observeConfig().first().iptvOnlyMode) {
                    refreshIptvVodAvailability(allowNetwork = false)
                }
                heroItem?.let { item ->
                    if (isStartupSettling()) {
                        scheduleStartupHeroHydration(item)
                    } else {
                        hydrateHeroDetailsIfNeeded(item)
                    }
                }
                replaceCardLogoState(snapshotLogoCache())
                // categories was just replaced wholesale (isWatched resets to false);
                // skipping this due to the 90s debounce is what leaves checkmarks
                // missing after frequent loadHomeData reloads (catalog/IPTV/cloud sync).
                refreshWatchedBadges(immediate = true)
                scheduleStartupCatalogImageWarmup(categories)
                scheduleRecentlyWatchedHydration()

                // Persist the real categories to disk so the next app launch
                // shows them immediately without waiting for TMDB API calls.
                viewModelScope.launch(Dispatchers.IO) {
                    runCatching { persistCategoriesCache(_uiState.value.categories) }
                }

                // On mobile/touch devices, prefetch logos for ALL categories in the background
                // since there's no D-pad focus to trigger incremental loading.
                if (!isLowRamDevice && !isTvDevice) {
                    backgroundCategoryPrefetchJob?.cancel()
                    backgroundCategoryPrefetchJob = viewModelScope.launch(networkDispatcher) {
                        delay(1_500L) // Let initial UI settle first
                        for (i in initialLogoPrefetchRows until categories.size) {
                            preloadLogosForCategory(i, prioritizeVisible = false)
                            delay(300L) // Stagger to avoid API rate limiting
                        }
                    }
                }

                // If cached IPTV rows have stale/empty EPG text, refresh them
                // after Home has had time to settle. Doing network EPG work during
                // startup competes with TV D-pad navigation and causes GC stalls.
                val staleTvCategory = _uiState.value.categories.firstOrNull { category ->
                    category.id in setOf(FAVORITE_TV_CATEGORY_ID, RECENT_TV_CATEGORY_ID) &&
                        category.items.any { it.overview == "Live TV" }
                }
                if (staleTvCategory != null) {
                    viewModelScope.launch(Dispatchers.IO) {
                        delay(if (isLowRamDevice) 8 * 60_000L else 6 * 60_000L)
                        refreshTvCatalogEpg(networkFetch = false)
                    }
                }

                // Custom catalogs are now loaded in the bulk path above (parallel
                // fetch alongside TMDB + MDBList). No need for incremental loading
                // which caused the slow one-by-one appearance and the viewport "trip"
                // when rows were inserted mid-list.

                // Continue Watching has its own cache-first fetch lifecycle. Avoid
                // starting a second delayed fresh fetch here; overlapping resolution
                // and TMDB hydration made startup slower and caused stale UI races.
              } catch (e: Exception) {
                if (e is CancellationException) throw e

                if (requestId != loadHomeRequestId) return@loadHome
                AppLogger.e("HomeVM", "Failed to load Home", e)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    isInitialLoad = false,
                    error = if (_uiState.value.categories.isEmpty()) e.message ?: context.getString(R.string.home_failed_load_content) else null
                )
            } finally {
                readyRowsPublisher?.cancel()
                if (requestId == loadHomeRequestId) {
                    syncingHomeCatalogs = false
                    loadHomeJob = null
                    if (homeReloadGate.finish()) loadHomeData()
                }
            }
        }
    }

    /**
     * Warm critical details assets while the card is focused so opening Details feels instant:
     * - clearlogo URL
     * - next-episode season episodes for TV (or season 1)
     * The calls hit in-memory/network caches and are safe to fire-and-forget.
     */
    fun prefetchDetailsAssets(item: MediaItem) {
        if (!isActionableMediaItem(item) || isIptvItem(item) || isCollectionItem(item)) return
        val key = "${item.mediaType}_${item.id}_${item.nextEpisode?.seasonNumber ?: 1}"
        if (!prefetchedDetailsKeys.add(key)) return
        viewModelScope.launch(networkDispatcher) {
            runCatching { mediaRepository.getLogoUrl(item.mediaType, item.id) }
            if (item.mediaType == MediaType.TV) {
                val season = item.nextEpisode?.seasonNumber ?: 1
                runCatching { mediaRepository.getSeasonEpisodes(item.id, season) }
            }
        }
    }

    private fun loadCustomCatalogsIncrementally(savedCatalogs: List<CatalogConfig>) {
        customCatalogsJob?.cancel()
        customCatalogsJob = viewModelScope.launch(networkDispatcher) {
            delay(if (isLowRamDevice) 700L else 350L)
            val customCatalogs = savedCatalogs.filter { cfg -> isCustomCatalogConfig(cfg) }
            if (customCatalogs.isEmpty()) return@launch
            val customIds = customCatalogs.map { it.id }.toSet()
            val existingCustomById = _uiState.value.categories
                .filter { category -> customIds.contains(category.id) && category.items.isNotEmpty() }
                .associateBy { it.id }
            val baseCategories = _uiState.value.categories.filterNot { customIds.contains(it.id) }
            val baseById = baseCategories.associateBy { it.id }

            val loadedById = java.util.concurrent.ConcurrentHashMap<String, Category>()
            var lastCustomCatalogPublishMs = 0L
            fun publishMerged() {
                val latestState = _uiState.value
                val currentCategories = latestState.categories.toMutableList()

                // Preserve CW from latest state
                val latestCW = latestState.categories.firstOrNull {
                    it.id == "continue_watching" && it.items.isNotEmpty()
                }

                // For each custom catalog that has loaded, update it IN-PLACE if it
                // already has a slot in the displayed list, or APPEND it at the end
                // if it's brand new. This prevents mid-list insertions that cause
                // LazyColumn to re-layout and the viewport to jump ("trip" bug).
                // Base (TMDB) catalogs are NOT touched here — they're set in the
                // main loadHomeData path which does a single bulk replacement.
                var anyChange = false
                for (id in customIds) {
                    val freshData = loadedById[id]
                        ?: existingCustomById[id]
                        ?: continue
                    if (freshData.items.isEmpty()) continue

                    val existingIdx = currentCategories.indexOfFirst { it.id == id }
                    if (existingIdx >= 0) {
                        if (currentCategories[existingIdx].items.size != freshData.items.size) {
                            currentCategories[existingIdx] = freshData
                            anyChange = true
                        }
                    } else {
                        // Append new custom catalog at end — no mid-list insert
                        currentCategories.add(freshData)
                        anyChange = true
                    }
                }

                listOf(FAVORITE_TV_CATEGORY_ID, RECENT_TV_CATEGORY_ID).forEach { categoryId ->
                    val tvCategory = baseById[categoryId]
                    if (tvCategory != null && tvCategory.items.isNotEmpty()) {
                        val index = currentCategories.indexOfFirst { it.id == categoryId }
                        if (index >= 0) {
                            currentCategories[index] = tvCategory
                        } else {
                            currentCategories.add(tvCategory)
                        }
                        anyChange = true
                    }
                }

                // Restore CW at position 0
                if (latestCW != null) {
                    val cwIdx = currentCategories.indexOfFirst { it.id == "continue_watching" }
                    if (cwIdx >= 0) {
                        currentCategories[cwIdx] = latestCW
                    } else {
                        currentCategories.add(0, latestCW)
                        anyChange = true
                    }
                }

                if (!anyChange) return
                _uiState.value = latestState.copy(
                    categories = currentCategories,
                    categoryHasMoreMap = categoryPaginationStates.mapValues { it.value.hasMore }
                )
            }
            suspend fun publishMergedThrottled(force: Boolean = false) {
                if (!force) {
                    val elapsed = SystemClock.elapsedRealtime() - lastCustomCatalogPublishMs
                    val waitMs = (450L - elapsed).coerceAtLeast(0L)
                    if (waitMs > 0L) delay(waitMs)
                }
                withContext(Dispatchers.Main.immediate) {
                    publishMerged()
                    lastCustomCatalogPublishMs = SystemClock.elapsedRealtime()
                }
            }
            publishMergedThrottled(force = true)

            // Load custom catalogs in parallel (up to 3 concurrently) for faster appearance
            val catalogSemaphore = kotlinx.coroutines.sync.Semaphore(if (isLowRamDevice) 2 else 3)
            val jobs = customCatalogs.map { catalog ->
                async(networkDispatcher) {
                    catalogSemaphore.withPermit {
                        val firstPage = runCatching {
                            mediaRepository.loadCustomCatalogPage(
                                catalog = catalog,
                                offset = 0,
                                limit = catalogInitialLimit(catalog)
                            )
                        }.getOrNull()
                        if (firstPage == null || firstPage.items.isEmpty()) {
                            loadedById[catalog.id] = Category(
                                id = catalog.id,
                                title = catalog.title,
                                items = emptyList()
                            )
                            categoryPaginationStates[catalog.id] = CategoryPaginationState(
                                loadedCount = 0,
                                hasMore = false
                            )
                        } else {
                            val category = Category(
                                id = catalog.id,
                                title = catalog.title,
                                items = firstPage.items
                            ).withTop10CapIfNeeded()
                            loadedById[catalog.id] = category
                            categoryPaginationStates[catalog.id] = CategoryPaginationState(
                                loadedCount = category.items.size,
                                hasMore = firstPage.hasMore && !isHardCappedTop10Catalog(catalog.id)
                            )
                        }
                        // Coalesce incremental row inserts so catalog arrivals do
                        // not repeatedly relayout Home while the user is scrolling.
                        publishMergedThrottled()
                    }
                }
            }
            jobs.awaitAll()
        }
    }

    fun maybeLoadNextPageForCategory(categoryId: String, focusedItemIndex: Int) {
        if (categoryId == "continue_watching") return
        if (isHardCappedTop10Catalog(categoryId)) return
        val currentCategory = _uiState.value.categories.firstOrNull { it.id == categoryId } ?: return
        if (currentCategory.items.isEmpty() || currentCategory.items.all { it.isPlaceholder }) return
        if (focusedItemIndex < currentCategory.items.size - nearEndThreshold) return
        loadNextPageForCategory(categoryId)
    }

    fun onMobileCategoryVisiblePosition(categoryId: String, lastVisibleItemIndex: Int) {
        if (lastVisibleItemIndex < 0) return
        maybeLoadNextPageForCategory(categoryId, lastVisibleItemIndex)
        prefetchLogosAroundCategoryPosition(categoryId, lastVisibleItemIndex)
    }

    private fun prefetchLogosAroundCategoryPosition(categoryId: String, itemIndex: Int) {
        val category = _uiState.value.categories.firstOrNull { it.id == categoryId } ?: return
        if (category.id.startsWith("collection_row_") || category.items.isEmpty()) return

        val startIndex = (itemIndex - 2).coerceAtLeast(0)
        val endIndex = minOf(itemIndex + prioritizedLogoPrefetchItems, category.items.lastIndex)
        if (startIndex > endIndex) return

        val itemsToLoad = (startIndex..endIndex)
            .mapNotNull { index -> category.items.getOrNull(index) }
            .filter { item ->
                if (!isActionableMediaItem(item) || isIptvItem(item)) return@filter false
                val key = "${item.mediaType}_${item.id}"
                !hasCachedLogo(key) && logoFetchInFlight.add(key)
            }

        if (itemsToLoad.isEmpty()) return

        viewModelScope.launch(networkDispatcher) {
            val logoJobs = itemsToLoad.map { item ->
                async(networkDispatcher) {
                    val key = "${item.mediaType}_${item.id}"
                    try {
                        val logoUrl = mediaRepository.getLogoUrl(item.mediaType, item.id)
                        if (logoUrl != null) key to logoUrl else null
                    } catch (e: Exception) {
                if (e is CancellationException) throw e

                        null
                    } finally {
                        logoFetchInFlight.remove(key)
                    }
                }
            }
            val newLogos = logoJobs.awaitAll().filterNotNull().toMap()
            if (newLogos.isNotEmpty()) {
                if (putCachedLogos(newLogos)) {
                    scheduleLogoCachePublish(highPriority = true)
                }
                preloadLogoImages(newLogos.values.toList())
            }
        }
    }

    fun loadNextPageForCategory(categoryId: String) {
        if (isHardCappedTop10Catalog(categoryId)) return
        val pagination = categoryPaginationStates.getOrPut(categoryId) {
            CategoryPaginationState(
                loadedCount = _uiState.value.categories.firstOrNull { it.id == categoryId }?.items?.size ?: 0
            )
        }
        if (!pagination.hasMore || pagination.isLoading) return

        pagination.isLoading = true
        updatePaginationStatesInUiState()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val currentCategories = _uiState.value.categories
                val currentCategory = currentCategories.firstOrNull { it.id == categoryId } ?: return@launch

                val catalog = savedCatalogById[categoryId]
                val pageSize = getCategoryPageSize(categoryId)
                val result = if (catalog?.isPreinstalled == true && catalog.sourceUrl.isNullOrBlank()) {
                    // Pure TMDB preinstalled catalog (no MDBList source)
                    val nextPage = (currentCategory.items.size / 20) + 1
                    mediaRepository.loadHomeCategoryPage(categoryId, nextPage)
                } else {
                    // MDBList/custom catalog (including preinstalled MDBList ones)
                    val cfg = catalog ?: return@launch
                    mediaRepository.loadCustomCatalogPage(
                        catalog = cfg,
                        offset = currentCategory.items.size,
                        limit = pageSize
                    )
                }

                if (result.items.isEmpty()) {
                    pagination.hasMore = false
                    return@launch
                }

                // The watched-badge refresh may have updated categories while this page
                // was loading. Merge into the latest state so the network result cannot
                // restore the older undecorated item copies.
                val latestCategories = _uiState.value.categories
                val latestCategory = latestCategories.firstOrNull { it.id == categoryId } ?: return@launch
                val watchedMovies = traktRepository.getWatchedMoviesFromCache()
                val watchedEpisodeCounts = traktRepository.getWatchedEpisodesFromCache().asSequence()
                    .mapNotNull { key ->
                        key.removePrefix("show_tmdb:")
                            .substringBefore(':')
                            .toIntOrNull()
                    }
                    .groupingBy { it }
                    .eachCount()
                val decoratedNewItems = result.items.map { item ->
                    val episodeCount = item.seriesEpisodeCount
                        ?: mediaRepository.getCachedFullItem(item.mediaType, item.id)?.seriesEpisodeCount
                    val watchedState = resolveHomeWatchedBadgeState(
                        item = item,
                        watchedMovies = watchedMovies,
                        watchedEpisodeCount = watchedEpisodeCounts[item.id] ?: 0,
                        seriesEpisodeCount = episodeCount,
                    )
                    item.copy(
                        isWatched = watchedState.isWatched,
                        isPartiallyWatched = watchedState.isPartiallyWatched,
                    )
                }

                val mergedItems = appendUniqueHomePageItems(latestCategory.items, decoratedNewItems)
                if (mergedItems.size == latestCategory.items.size) {
                    pagination.hasMore = false
                    return@launch
                }
                val uniqueNewItems = mergedItems.drop(latestCategory.items.size)

                val updatedCategories = latestCategories.map { category ->
                    if (category.id == categoryId) {
                        category.copy(items = mergedItems)
                    } else {
                        category
                    }
                }

                uniqueNewItems.forEach { mediaRepository.cacheItem(it) }
                val logoEntries = uniqueNewItems.take(6).mapNotNull { item ->
                    if (!isActionableMediaItem(item) || isIptvItem(item)) return@mapNotNull null
                    val key = "${item.mediaType}_${item.id}"
                    if (hasCachedLogo(key) || !logoFetchInFlight.add(key)) return@mapNotNull null
                    val logo = runCatching {
                        mediaRepository.getLogoUrl(item.mediaType, item.id)
                    }.getOrNull()
                    logoFetchInFlight.remove(key)
                    if (logo == null) return@mapNotNull null
                    key to logo
                }
                if (logoEntries.isNotEmpty()) {
                    val logoMap = logoEntries.toMap()
                    if (putCachedLogos(logoMap)) {
                        scheduleLogoCachePublish()
                    }
                    preloadLogoImages(logoMap.values.toList())
                }
                preloadBackdropImages(uniqueNewItems.take(incrementalBackdropPrefetchItems).mapNotNull { it.backdrop ?: it.image })

                pagination.loadedCount = updatedCategories
                    .firstOrNull { it.id == categoryId }
                    ?.items
                    ?.size
                    ?: pagination.loadedCount
                pagination.hasMore = result.hasMore

                _uiState.value = _uiState.value.copy(
                    categories = updatedCategories,
                    categoryHasMoreMap = _uiState.value.categoryHasMoreMap + (categoryId to result.hasMore)
                )
                markHomeDataLoadSuccessful(loadHomeRequestId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e

                AppLogger.e("HomeVM", "Failed to load next page for $categoryId", e)
            } finally {
                pagination.isLoading = false
                updatePaginationStatesInUiState()
            }
        }
    }

    private fun updatePaginationStatesInUiState() {
        val hasMoreMap = categoryPaginationStates.mapValues { it.value.hasMore }
        _uiState.value = _uiState.value.copy(
            categoryHasMoreMap = hasMoreMap,
            loadingCategoryIds = categoryPaginationStates.filterValues { it.isLoading }.keys.toSet()
        )
    }

    private fun createPlaceholderItems(count: Int = HOME_PLACEHOLDER_ITEM_COUNT): List<MediaItem> =
        (1..count).map { index ->
            MediaItem(
                id = -index,
                title = "",
                mediaType = MediaType.MOVIE,
                isPlaceholder = true
            )
        }

    private fun buildProfileSkeletonCategories(
        savedCatalogs: List<com.arflix.tv.data.model.CatalogConfig>,
        cachedContinueWatching: List<ContinueWatchingItem>
    ): List<Category> {
        val placeholderItems = createPlaceholderItems()

        val rows = mutableListOf<Category>()
        if (cachedContinueWatching.isNotEmpty()) {
            rows.add(
                Category(
                    id = "continue_watching",
                    title = "Continue Watching",
                    items = cachedContinueWatching.map { it.toMediaItem(context) }
                )
            )
        } else {
            rows.add(
                Category(
                    id = "continue_watching",
                    title = "Continue Watching",
                    items = placeholderItems
                )
            )
        }

        savedCatalogs.forEach { cfg ->
            if (isCollectionTileConfig(cfg)) return@forEach
            val rowItems = if (isCollectionRailConfig(cfg)) {
                val group = cfg.collectionGroup
                val matchingConfigs = savedCatalogs.filter {
                    isCollectionTileConfig(it) && it.collectionGroup == group
                }
                if (matchingConfigs.isNotEmpty()) {
                    matchingConfigs.mapIndexed { idx, itemCfg ->
                        MediaItem(
                            id = -100 - idx,
                            title = "",
                            mediaType = MediaType.MOVIE,
                            isPlaceholder = true,
                            collectionTileShape = itemCfg.collectionTileShape,
                            collectionHideTitle = itemCfg.collectionHideTitle
                        )
                    }
                } else {
                    placeholderItems
                }
            } else {
                placeholderItems
            }

            rows.add(
                Category(
                    id = if (isCollectionRailConfig(cfg)) {
                        collectionRowId(cfg.collectionGroup ?: return@forEach)
                    } else {
                        cfg.id
                    },
                    title = cfg.title,
                    items = rowItems
                )
            )
        }

        return rows
    }

    /**
     * Phase 1.2: Preload images into Coil's memory/disk cache
     * Uses target display sizes to reduce decode overhead.
     */
    private fun preloadImagesWithCoil(urls: List<String>, width: Int, height: Int, batchLimit: Int = 0) {
        // Bumped from 2/4 to 4/8 — enough to preload one full row of cards on
        // the home screen. The old limits left the majority of visible cards
        // without preloaded images on cold start.
        val defaultLimit = if (isLowRamDevice) 4 else 8
        val limit = if (batchLimit > 0) batchLimit else defaultLimit
        val uniqueUrls = urls.asSequence().filter { url ->
            preloadedRequests.add("$url|${width}x${height}")
        }.take(limit).toList()
        if (uniqueUrls.isEmpty()) return

        uniqueUrls.forEach { url ->
            val requestWidth = width.coerceAtLeast(1)
            val requestHeight = height.coerceAtLeast(1)
            val cacheKey = "$url|${requestWidth}x$requestHeight"
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(requestWidth, requestHeight)
                .precision(Precision.INEXACT)
                .allowHardware(true)
                .memoryCacheKey(cacheKey)
                .placeholderMemoryCacheKey(cacheKey)
                .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                .build()
            imageLoader.enqueue(request)
        }
    }

    private fun preloadLogoImages(urls: List<String>, batchLimit: Int = 0) {
        preloadImagesWithCoil(urls, logoPreloadWidth, logoPreloadHeight, batchLimit)
    }

    private fun preloadBackdropImages(urls: List<String>) {
        preloadImagesWithCoil(urls, backdropPreloadWidth, backdropPreloadHeight)
    }

    private fun scheduleIdleBackdropPreload(urls: List<String>) {
        if (urls.isEmpty()) return
        val requestedAt = lastFocusChangeTime
        viewModelScope.launch(networkDispatcher) {
            delay(BACKDROP_IDLE_PREFETCH_MS)
            if (lastFocusChangeTime != requestedAt) return@launch
            preloadBackdropImages(urls)
        }
    }

    fun refresh() {
        loadHomeData()
    }

    fun refreshHomeDataIfStale() {
        if (!homeDataLoadAttempted || loadHomeJob?.isActive == true) return
        val lastLoadAtMs = lastHomeDataLoadAtMs
        if (lastLoadAtMs == 0L || SystemClock.elapsedRealtime() - lastLoadAtMs >= HOME_DATA_STALE_AFTER_MS) {
            loadHomeData()
        }
    }

    fun refreshIptvHomeCatalogs() {
        viewModelScope.launch(Dispatchers.IO) {
            val catalogs = runCatching { catalogRepository.getCatalogs() }.getOrDefault(emptyList())
            val catalogOrder = catalogs.map { it.id }
            val configuredTitles = catalogs.associate { it.id to it.title }
            val freshCategories = runCatching { buildIptvTvCategories() }
                .getOrDefault(emptyMap())
                .mapValues { (categoryId, category) ->
                    configuredTitles[categoryId]
                        ?.takeIf { it.isNotBlank() }
                        ?.let { category.copy(title = it) }
                        ?: category
                }

            withContext(Dispatchers.Main.immediate) {
                val currentState = _uiState.value
                val merged = mergeIptvHomeCategories(
                    current = currentState.categories,
                    freshById = freshCategories,
                    catalogOrder = catalogOrder,
                )
                if (merged == currentState.categories) return@withContext

                val updatedHero = currentState.heroItem
                    ?.takeIf(::isIptvItem)
                    ?.let { hero ->
                        merged.asSequence()
                            .flatMap { it.items.asSequence() }
                            .firstOrNull { it.id == hero.id }
                    }
                _uiState.value = currentState.copy(
                    categories = merged,
                    heroItem = updatedHero ?: currentState.heroItem,
                )
            }
            warmFirstIptvRailArtwork(_uiState.value.categories)
            refreshTvCatalogEpg(networkFetch = true)
        }
    }

    fun toggleIptvFavorite(item: MediaItem) {
        val channelId = getIptvChannelId(item) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            iptvRepository.toggleFavoriteChannel(channelId)
            refreshIptvHomeCatalogs()
        }
    }

    private suspend fun resolveContinueWatchingItems(forceFresh: Boolean): List<ContinueWatchingItem> {
        val isTraktAuthenticated = try {
            traktRepository.isAuthenticated.first()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        // MDBList profiles have no Trakt token but still source CW from a remote provider —
        // route them through the same getContinueWatching() path (it branches to MDBList).
        val isAlternativeRemoteActive = try {
            traktRepository.isAlternativeRemoteActive()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        val useRemoteSync = isTraktAuthenticated || isAlternativeRemoteActive
        // Debug: write CW state to a file we can pull via adb
        val items: List<ContinueWatchingItem> = if (useRemoteSync) {
            // When connected to Trakt, use ONLY Trakt as the source of truth for
            // Continue Watching. The previous code merged local/history items which
            // polluted the CW row with shows not on the user's Trakt — e.g., items
            // watched before connecting Trakt, or items from StreamNet Cloud watch_history
            // that Trakt doesn't know about. Trakt users expect CW to match exactly
            // what Trakt shows as "Up Next."
            val traktItems = if (forceFresh) {
                runCatching { traktRepository.getContinueWatching(forceRefresh = true) }.getOrDefault(emptyList())
            } else {
                val cached = traktRepository.getCachedContinueWatching()
                if (cached.isNotEmpty()) cached else runCatching { traktRepository.getContinueWatching() }.getOrDefault(emptyList())
            }

            // Enrich Trakt items with local resume position data where available.
            // This preserves exact playback position (e.g., "resume at 32:15") which
            // Trakt's progress API doesn't provide — it only gives episode-level progress.
            val localItems = runCatching { traktRepository.getLocalContinueWatching() }.getOrDefault(emptyList())
            val historyItems = loadContinueWatchingFromHistory()
            val localByKey = (localItems + historyItems).associateBy { "${it.mediaType}:${it.id}" }

            traktItems.map { traktItem ->
                val key = "${traktItem.mediaType}:${traktItem.id}"
                val local = localByKey[key]
                if (local != null && local.season == traktItem.season && local.episode == traktItem.episode) {
                    // Same episode — enrich with local resume position
                    traktItem.copy(
                        resumePositionSeconds = maxOf(traktItem.resumePositionSeconds, local.resumePositionSeconds),
                        durationSeconds = maxOf(traktItem.durationSeconds, local.durationSeconds),
                        episodeTitle = traktItem.episodeTitle ?: local.episodeTitle,
                        backdropPath = traktItem.backdropPath ?: local.backdropPath,
                        posterPath = traktItem.posterPath ?: local.posterPath,
                        totalEpisodes = if (traktItem.totalEpisodes > 0) traktItem.totalEpisodes else local.totalEpisodes,
                        watchedEpisodes = if (traktItem.watchedEpisodes > 0) traktItem.watchedEpisodes else local.watchedEpisodes
                    )
                } else {
                    traktItem
                }
            }
        } else {
            val historyItems = loadContinueWatchingFromHistory()
            if (historyItems.isNotEmpty()) {
                // Cloud watch_history is the shared source of truth for non-Trakt
                // profiles. Only fall back to local CW when the cloud has nothing
                // yet, so one device's stale local cache cannot override another
                // device's synced progress/episode.
                historyItems
            } else {
                runCatching { traktRepository.getLocalContinueWatching() }.getOrDefault(emptyList())
            }
        }

        val sanitizedItems = sanitizeContinueWatchingItems(items)
        return applyContinueWatchingDismissals(sanitizedItems)
            // Don't filter by progress range for Trakt items — Trakt's progress API
            // is authoritative. Some "up next" items have synthetic progress = 0
            // (brand new season premiere, never started) which the old 1..99 filter
            // was dropping. For non-Trakt items, keep the 1..99 filter to avoid
            // showing completed (100%) or never-started (0%) items.
            .filter { item ->
                if (useRemoteSync) true else item.progress in 1..99
            }
            .sortedWith(
                compareByDescending<ContinueWatchingItem> { it.updatedAtMs }
                    .thenByDescending { it.resumePositionSeconds }
                    .thenByDescending { it.progress }
            )
            .take(Constants.MAX_CONTINUE_WATCHING)
    }

    /**
     * Pull the full cloud state (addons, catalogs, settings, profiles) on ON_RESUME.
     * This is the critical fix for the "addon added on phone but not on TV" symptom:
     * when the TV comes back from background, the WebSocket may be dead, so we do
     * an explicit pull to catch any account_sync_state changes that were missed.
     * Throttled to at most once per 10 seconds to avoid excessive pulls on rapid
     * activity transitions (e.g., player back → home → details → home).
     */
    @Volatile
    private var lastCloudPullTimestamp = 0L
    private val cloudPullThrottleMs = 10_000L

    fun pullCloudStateOnResume() {
        val now = System.currentTimeMillis()
        if (now - lastCloudPullTimestamp < cloudPullThrottleMs) return
        lastCloudPullTimestamp = now
        viewModelScope.launch(Dispatchers.IO) {
            // Give the local Home/CW snapshots first access to IO and the main
            // thread. Cloud payloads can exceed 1 MB and used to starve startup.
            if (_uiState.value.categories.isEmpty() || isStartupSettling()) {
                delayUntilStartupSettled(extraDelayMs = 750L)
            }
            // If a previous push failed (dirty flag), retry it now before pulling.
            // This ensures the cloud has our latest state before we pull the other
            // device's state on top of it — preventing stale overwrites.
            if (cloudSyncRepository.isPushDirty) {
                android.util.Log.i("HomeViewModel", "Retrying dirty push before pull")
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            }
            val result = runCatching {
                cloudSyncRepository.pullFromCloud()
            }
            result.onSuccess { restoreResult ->
                if (restoreResult == CloudSyncRepository.RestoreResult.RESTORED) {
                    val profileId = profileManager.getProfileIdSync().ifBlank { "default" }
                    if (activeRuntimeProfileId != null && activeRuntimeProfileId != profileId) {
                        resetProfileRuntimeState(profileId)
                    }
                    // Cloud state was applied — reload home data so catalog changes,
                    // addon changes, and settings from the other device take effect
                    // immediately without waiting for the observeCatalogs flow.
                    // One Continue Watching fetch is enough: restartContinueWatchingFetch resolves
                    // it fresh and publishes it, a second forced refresh would only repeat that.
                    loadHomeData()
                    refreshWatchedBadges(immediate = true)
                    restartContinueWatchingFetch()
                }
            }.onFailure {
                android.util.Log.w("HomeViewModel", "ON_RESUME cloud pull failed: ${it.message}")
            }
        }
    }

    fun refreshContinueWatchingOnly(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (force && now - lastForcedContinueWatchingRefreshMs < 3_000L) return
        if (force) lastForcedContinueWatchingRefreshMs = now
        if (!force && cwFetchJob?.isActive == true) return
        // Don't cancel an in-progress Trakt fetch - restarting a fetch that takes
        // 10+ seconds (424 watched shows, 41 filtered, 50 progress API calls) wastes
        // time and causes Continue Watching to never appear. Multiple callers
        // (ON_RESUME, isAuthenticated observer, sync completion) would keep cancelling
        // each other's fetches. The throttle mechanism prevents redundant fetches.
        if (refreshContinueWatchingJob?.isActive == true) {
            if (force) refreshContinueWatchingJob?.cancel() else return
        }
        refreshContinueWatchingJob = viewModelScope.launch {
            try {
                val now = SystemClock.elapsedRealtime()
                val startCategories = _uiState.value.categories
                val continueWatchingIndexAtStart = startCategories.indexOfFirst { it.id == "continue_watching" }
                val existingContinueWatching = startCategories.getOrNull(continueWatchingIndexAtStart)
                val hasPlaceholders = existingContinueWatching?.items?.any { it.isPlaceholder } == true

                // Allow refresh if we have placeholders (need to replace them), otherwise throttle
                if (!force && !hasPlaceholders && now - lastContinueWatchingUpdateMs < CONTINUE_WATCHING_REFRESH_MS) {
                    return@launch
                }

                val localUpdateRevision = continueWatchingUpdates.revision
                val resolvedContinueWatching = resolveContinueWatchingItemsStable(forceFresh = force)
                if (continueWatchingUpdates.revision != localUpdateRevision) return@launch

                if (resolvedContinueWatching.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        persistContinueWatchingCache(resolvedContinueWatching)
                    }
                    val mergedContinueWatching = mergeContinueWatchingResumeData(resolvedContinueWatching)
                    val visibleContinueWatching = _uiState.value.categories
                        .firstOrNull { it.id == "continue_watching" }
                        ?.items
                        .orEmpty()
                        .associateBy { item ->
                            val episode = item.nextEpisode
                            "${item.mediaType}:${item.id}:${episode?.seasonNumber ?: -1}:${episode?.episodeNumber ?: -1}"
                        }
                    val categoryItems = mergedContinueWatching.map { item ->
                        val mediaItem = item.toMediaItem(context)
                        val episode = mediaItem.nextEpisode
                        val key = "${mediaItem.mediaType}:${mediaItem.id}:${episode?.seasonNumber ?: -1}:${episode?.episodeNumber ?: -1}"
                        val visibleItem = visibleContinueWatching[key]
                        if (visibleItem != null && visibleItem.progress > mediaItem.progress) {
                            visibleItem
                        } else {
                            mediaItem
                        }
                    }
                    val continueWatchingCategory = Category(
                        id = "continue_watching",
                        title = "Continue Watching",
                        items = categoryItems
                    )
                    continueWatchingCategory.items.forEach { mediaRepository.cacheItem(it) }
                    lastContinueWatchingItems = continueWatchingCategory.items
                    lastContinueWatchingUpdateMs = now
                    val latestCategories = _uiState.value.categories.toMutableList()
                    val continueWatchingIndex = latestCategories.indexOfFirst { it.id == "continue_watching" }
                    if (continueWatchingIndex >= 0) {
                        latestCategories[continueWatchingIndex] = continueWatchingCategory
                    } else {
                        latestCategories.add(0, continueWatchingCategory)
                    }
                    _uiState.value = _uiState.value.copy(categories = latestCategories)
                } else {
                    // No new data from any source
                    val latestCategories = _uiState.value.categories.toMutableList()
                    val continueWatchingIndex = latestCategories.indexOfFirst { it.id == "continue_watching" }
                    val latestHasPlaceholders = latestCategories
                        .getOrNull(continueWatchingIndex)
                        ?.items
                        ?.any { it.isPlaceholder } == true
                    if (hasPlaceholders) {
                        // We had placeholders but no data loaded - remove the placeholder category
                        if (continueWatchingIndex >= 0) {
                            latestCategories.removeAt(continueWatchingIndex)
                            _uiState.value = _uiState.value.copy(categories = latestCategories)
                        }
                    } else if (!latestHasPlaceholders && continueWatchingIndex >= 0) {
                        // Continue Watching exists with real data - preserve it exactly as is
                        return@launch
                    } else if (lastContinueWatchingItems.isNotEmpty()) {
                        // Only resurrect last-known CW items for non-Trakt profiles.
                        // For Trakt profiles, if the fresh fetch returned empty, that
                        // means the user genuinely has nothing to continue — don't
                        // re-insert stale items that may include non-Trakt ghost data.
                        val isTraktAuth = runCatching { traktRepository.isAuthenticated.first() }.getOrDefault(false)
                        if (isTraktAuth) {
                            return@launch // Trakt said empty — trust it
                        }
                        val persistedDismissedKeys = runCatching {
                            traktRepository.getDismissedContinueWatchingShowKeys()
                        }.getOrDefault(emptySet())
                        val safeItems = lastContinueWatchingItems.filterNot { item ->
                            val showKey = continueWatchingKey(item.mediaType, item.id)
                            dismissedContinueWatchingAt.containsKey(showKey) || persistedDismissedKeys.contains(showKey)
                        }
                        if (safeItems.isEmpty()) {
                            return@launch
                        }
                        val continueWatchingCategory = Category(
                            id = "continue_watching",
                            title = "Continue Watching",
                            items = safeItems
                        )
                        latestCategories.add(0, continueWatchingCategory)
                        _uiState.value = _uiState.value.copy(categories = latestCategories)
                    }
                    // Else: No data anywhere - nothing to show, UI already doesn't have it
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e

                // Silently fail - don't clear existing data on error
                AppLogger.e("HomeVM", "launchContinueWatchingFetch failed", e)
            }
        }
    }

    private suspend fun loadContinueWatchingFromHistory(): List<ContinueWatchingItem> {
        return try {
            val entries = watchHistoryRepository.getContinueWatching()
            if (entries.isEmpty()) return emptyList()
            val mapped = entries.distinctBy { entry ->
                // Deduplicate at show level for TV — only keep the most recent episode per show.
                // Entries are already sorted by updated_at desc, so distinctBy keeps the latest.
                "${entry.media_type}:${entry.show_tmdb_id}"
            }.mapNotNull { entry ->
                val mediaType = if (entry.media_type == "tv") MediaType.TV else MediaType.MOVIE
                val storedPct = (entry.progress * 100f).toInt()
                val hasResumePosition = entry.position_seconds > 0L
                val derivedPct = when {
                    storedPct > 0 -> storedPct
                    entry.duration_seconds > 0 && hasResumePosition ->
                        ((entry.position_seconds.toFloat() / entry.duration_seconds.toFloat()) * 100f).toInt()
                    hasResumePosition -> 1
                    else -> 0
                }
                val resolvedTitle = entry.title
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: entry.episode_title
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                    ?: "Untitled"
                ContinueWatchingItem(
                    id = entry.show_tmdb_id,
                    title = resolvedTitle,
                    mediaType = mediaType,
                    progress = derivedPct.coerceIn(0, 100),
                    resumePositionSeconds = entry.position_seconds.coerceAtLeast(0L),
                    durationSeconds = entry.duration_seconds.coerceAtLeast(0L),
                    season = entry.season,
                    episode = entry.episode,
                    episodeTitle = entry.episode_title,
                    backdropPath = entry.backdrop_path,
                    posterPath = entry.poster_path,
                    updatedAtMs = parseContinueWatchingUpdatedAt(entry.updated_at, entry.paused_at)
                )
            }
            mapped
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun loadContinueWatchingFromHistoryStable(
        allowNetwork: Boolean = true,
    ): List<ContinueWatchingItem> {
        return try {
            val entries = watchHistoryRepository.getContinueWatching()
            if (entries.isEmpty()) return emptyList()
            val mapped = entries.map { entry ->
                val mediaType = if (entry.media_type == "tv") MediaType.TV else MediaType.MOVIE
                val derivedPct = continueWatchingProgressPercent(
                    entry.position_seconds, entry.duration_seconds, entry.progress
                )
                val resolvedTitle = entry.title
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: entry.episode_title
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                    ?: "Untitled"
                ContinueWatchingItem(
                    id = entry.show_tmdb_id,
                    title = resolvedTitle,
                    mediaType = mediaType,
                    progress = derivedPct.coerceIn(0, 100),
                    resumePositionSeconds = entry.position_seconds.coerceAtLeast(0L),
                    durationSeconds = entry.duration_seconds.coerceAtLeast(0L),
                    season = entry.season,
                    episode = entry.episode,
                    episodeTitle = entry.episode_title,
                    backdropPath = entry.backdrop_path,
                    posterPath = entry.poster_path,
                    updatedAtMs = parseContinueWatchingUpdatedAt(entry.updated_at, entry.paused_at)
                )
            }
            if (!allowNetwork || mapped.isEmpty()) {
                mapped
            } else {
                val enrichedFirst = traktRepository
                    .enrichContinueWatchingItems(mapped.take(1))
                    .firstOrNull()
                if (enrichedFirst == null) mapped else {
                    listOf(enrichedFirst) + mapped.drop(1)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (error: Exception) {
            AppLogger.e("HomeVM", "Continue Watching history resolution failed", error)
            emptyList()
        }
    }

    private suspend fun resolveContinueWatchingItemsStable(
        forceFresh: Boolean,
        allowNetwork: Boolean = true,
    ): List<ContinueWatchingItem> {
        val useRemoteSync = try {
            remoteSyncManager.isRemoteConnected(TrackingFeature.CONTINUE_WATCHING)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        val items = if (useRemoteSync) {
            val remoteItems = if (forceFresh) {
                try {
                    remoteSyncManager.getContinueWatching(forceRefresh = true)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (error: Exception) {
                    AppLogger.recordException(
                        throwable = error,
                        context = mapOf(
                            "error_area" to "ContinueWatching",
                            "cw_phase" to "remote_fresh",
                            "force_fresh" to forceFresh.toString()
                        )
                    )
                    emptyList()
                }
            } else {
                try {
                    remoteSyncManager.getContinueWatching()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (error: Exception) {
                    AppLogger.recordException(
                        throwable = error,
                        context = mapOf(
                            "error_area" to "ContinueWatching",
                            "cw_phase" to "remote_cached_miss"
                        )
                    )
                    emptyList()
                }
            }
            val localItems = try {
                traktRepository.getLocalContinueWatchingSnapshot()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val historyItems = loadContinueWatchingFromHistoryStable(allowNetwork = allowNetwork)
            mergeTraktAndRecentLocalContinueWatching(
                traktItems = remoteItems,
                localItems = localItems,
                historyItems = historyItems
            )
        } else {
            val historyItems = loadContinueWatchingFromHistoryStable(allowNetwork = allowNetwork)
            val localItems = try {
                traktRepository.getLocalContinueWatchingSnapshot()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            mergeTraktAndRecentLocalContinueWatching(
                traktItems = emptyList(),
                localItems = localItems,
                historyItems = historyItems
            )
        }

        val sanitizedItems = sanitizeContinueWatchingItems(items, allowNetwork = allowNetwork)
        val visibleItems = applyContinueWatchingDismissals(sanitizedItems)
        return visibleItems.filter { item ->
                item.isUpNext || isActiveContinueWatchingResume(item)
            }
            .take(Constants.MAX_CONTINUE_WATCHING)
    }

    private suspend fun preloadStartupContinueWatchingItems(): List<ContinueWatchingItem> {
        // Startup must never wait for Trakt, Simkl, MDBList, or cloud traffic.
        // This profile-scoped snapshot is updated after every successful remote
        // resolution and gives every tracking provider the same instant path.
        val diskItems = loadContinueWatchingCache()
        val items = if (diskItems.isNotEmpty()) {
            diskItems
        } else {
            val traktCache = try {
                traktRepository.loadPersistedContinueWatchingForStartup()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (traktCache.isNotEmpty()) {
                traktCache
            } else {
                try {
                    traktRepository.getLocalContinueWatching()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }

        // Keep this path disk-only. Metadata repair and cloud history merging happen
        // in launchContinueWatchingFetch after the cached Home presentation is visible.
        return applyContinueWatchingDismissals(
            sanitizeContinueWatchingItems(items, allowNetwork = false)
        )
            .filter { item ->
                item.isUpNext || isActiveContinueWatchingResume(item)
            }
            .take(Constants.MAX_CONTINUE_WATCHING)
    }

    private suspend fun mergeContinueWatchingResumeData(
        items: List<ContinueWatchingItem>
    ): List<ContinueWatchingItem> {
        if (items.isEmpty()) return emptyList()
        return try {
            val historyEntries = watchHistoryRepository.getContinueWatching()
            if (historyEntries.isEmpty()) return items

            val sortedHistory = historyEntries.sortedByDescending { it.updated_at ?: it.paused_at.orEmpty() }
            val byExactKey = sortedHistory.associateBy { entry ->
                "${entry.media_type}:${entry.show_tmdb_id}:${entry.season ?: -1}:${entry.episode ?: -1}"
            }
            val byShowKey = sortedHistory.associateBy { entry ->
                "${entry.media_type}:${entry.show_tmdb_id}"
            }

            items.map { item ->
                val mediaTypeKey = if (item.mediaType == MediaType.TV) "tv" else "movie"
                val exactKey = "$mediaTypeKey:${item.id}:${item.season ?: -1}:${item.episode ?: -1}"
                val showKey = "$mediaTypeKey:${item.id}"
                // Only use exact episode-matched history, NOT show-level fallback.
                // Show-level fallback caused old episode's position to leak to the next episode.
                val match = byExactKey[exactKey]
                if (match == null) {
                    item
                } else {
                    val storedProgress = (match.progress * 100f).toInt()
                    val derivedProgress = if (storedProgress <= 0 && match.duration_seconds > 0 && match.position_seconds > 0) {
                        ((match.position_seconds.toFloat() / match.duration_seconds.toFloat()) * 100f).toInt()
                    } else {
                        storedProgress
                    }
                    item.copy(
                        progress = derivedProgress.coerceIn(0, 100),
                        resumePositionSeconds = match.position_seconds.coerceAtLeast(0L),
                        durationSeconds = maxOf(item.durationSeconds, match.duration_seconds.coerceAtLeast(0L)),
                        season = item.season ?: match.season,
                        episode = item.episode ?: match.episode,
                        episodeTitle = item.episodeTitle ?: match.episode_title
                    )
                }
            }
        } catch (e: Exception) {
                if (e is CancellationException) throw e

            items
        }
    }

    private fun refreshWatchedBadges(immediate: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!immediate && now - lastWatchedBadgesRefreshMs < WATCHED_BADGES_REFRESH_MS) return

        watchedBadgesJob?.cancel()
        watchedBadgesJob = viewModelScope.launch(networkDispatcher) {
            if (!immediate) {
                delay(if (isLowRamDevice) 3_000L else 1_800L)
            }
            try {
                // Watched state can come from local/cloud, MDBList, or Simkl as well
                // as Trakt. Do not gate the shared badge refresh on Trakt auth.
                traktRepository.initializeWatchedCache()
                val categories = _uiState.value.categories
                if (categories.isEmpty()) return@launch

                val watchedMovies = traktRepository.getWatchedMoviesFromCache()
                val watchedEpisodes = traktRepository.getWatchedEpisodesFromCache()

                val watchedEpisodeCounts = watchedEpisodes.asSequence()
                    .mapNotNull { key ->
                        key.removePrefix("show_tmdb:")
                            .substringBefore(':')
                            .toIntOrNull()
                    }
                    .groupingBy { it }
                    .eachCount()

                val seriesEpisodeCounts = categories.asSequence()
                    .flatMap { it.items.asSequence() }
                    .filter { it.mediaType == MediaType.TV && (watchedEpisodeCounts[it.id] ?: 0) > 0 }
                    .distinctBy { it.id }
                    .mapNotNull { item ->
                        val count = item.seriesEpisodeCount
                            ?: mediaRepository.getCachedFullItem(MediaType.TV, item.id)?.seriesEpisodeCount
                        count?.let { item.id to it }
                    }
                    .toMap()

                fun decorateBadges(
                    source: List<Category>,
                    episodeTotals: Map<Int, Int>,
                ): List<Category> = source.map { category ->
                    val updatedItems = category.items.map { item ->
                        val watchedState = resolveHomeWatchedBadgeState(
                            item = item,
                            watchedMovies = watchedMovies,
                            watchedEpisodeCount = watchedEpisodeCounts[item.id] ?: 0,
                            seriesEpisodeCount = episodeTotals[item.id],
                        )
                        if (item.isWatched == watchedState.isWatched &&
                            item.isPartiallyWatched == watchedState.isPartiallyWatched
                        ) {
                            item
                        } else {
                            item.copy(
                                isWatched = watchedState.isWatched,
                                isPartiallyWatched = watchedState.isPartiallyWatched,
                            )
                        }
                    }
                    if (updatedItems == category.items) category else category.copy(items = updatedItems)
                }

                fun publishBadges(updatedCategories: List<Category>) {
                    val currentState = _uiState.value
                    if (updatedCategories == currentState.categories) return
                    val updatedHero = currentState.heroItem?.let { hero ->
                        updatedCategories.asSequence()
                            .flatMap { it.items.asSequence() }
                            .firstOrNull { it.id == hero.id && it.mediaType == hero.mediaType }
                            ?.let { candidate -> mergeHomeHeroMetadata(candidate, hero) }
                            ?: hero
                    }
                    _uiState.value = currentState.copy(
                        categories = updatedCategories,
                        heroItem = updatedHero,
                    )
                }

                publishBadges(decorateBadges(categories, seriesEpisodeCounts))

                val unresolvedSeriesIds = categories.asSequence()
                    .flatMap { it.items.asSequence() }
                    .filter { item ->
                        item.mediaType == MediaType.TV &&
                            (watchedEpisodeCounts[item.id] ?: 0) > 0 &&
                            item.id !in seriesEpisodeCounts
                    }
                    .map { it.id }
                    .distinct()
                    .toList()
                if (unresolvedSeriesIds.isNotEmpty()) {
                    val detailSemaphore = Semaphore(5)
                    val loadedEpisodeCounts = coroutineScope {
                        unresolvedSeriesIds.map { showId ->
                            async {
                                detailSemaphore.withPermit {
                                    showId to runCatching {
                                        mediaRepository.getTvDetails(showId).seriesEpisodeCount
                                    }.getOrNull()
                                }
                            }
                        }.awaitAll()
                    }.mapNotNull { (showId, count) -> count?.let { showId to it } }
                        .toMap()
                    if (loadedEpisodeCounts.isNotEmpty()) {
                        publishBadges(
                            decorateBadges(
                                _uiState.value.categories,
                                seriesEpisodeCounts + loadedEpisodeCounts,
                            )
                        )
                    }
                }
                lastWatchedBadgesRefreshMs = SystemClock.elapsedRealtime()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.e("HomeVM", "refreshWatchedBadges failed: ${e.message}", e)
            }
        }
    }

    /**
     * Phase 1.4 & 6.1 & 6.2-6.3: Update hero with adaptive debouncing
     * Uses fast-scroll detection for smoother experience during rapid navigation
     */
    fun updateHeroVisualItemImmediately(item: MediaItem) {
        if (isCollectionItem(item)) {
            updateHeroItem(item)
            return
        }
        if (!isActionableMediaItem(item)) return

        val cacheKey = "${item.mediaType}_${item.id}"
        heroUpdateJob?.cancel()
        heroDetailsJob?.cancel()
        performHeroUpdate(item, getCachedLogo(cacheKey))
        scheduleHeroDetailsFetch(item, fastScrolling = true)
    }

    fun updateHeroItem(item: MediaItem) {
        if (isCollectionItem(item)) {
            if (item.isPlaceholder) return
            heroUpdateJob?.cancel()
            heroDetailsJob?.cancel()
            val catalog = resolveCollectionCatalog(item)
            val collectionLogo = catalog?.collectionClearLogoUrl?.takeIf { it.isNotBlank() }
            // Prefer the high-res static hero art for the backdrop so the
            // hero area reads as a cinematic still rather than a looping GIF.
            val heroBackdrop = catalog?.collectionHeroImageUrl?.takeIf { it.isNotBlank() }
                ?: item.backdrop
            val heroItem = if (heroBackdrop != null && heroBackdrop != item.backdrop) {
                item.copy(backdrop = heroBackdrop)
            } else item
            _uiState.value = _uiState.value.copy(
                previousHeroItem = _uiState.value.heroItem,
                previousHeroLogoUrl = _uiState.value.heroLogoUrl,
                heroItem = heroItem,
                heroLogoUrl = collectionLogo,
                heroOverviewOverride = item.overview,
                heroTrailerKey = null,
                isHeroTransitioning = false
            )
            return
        }
        if (!isActionableMediaItem(item)) {
            return
        }

        val cacheKey = "${item.mediaType}_${item.id}"
        val cachedLogo = getCachedLogo(cacheKey)

        // Phase 6.2-6.3: Detect fast scrolling
        val currentTime = System.currentTimeMillis()
        val timeSinceLastChange = currentTime - lastFocusChangeTime
        lastFocusChangeTime = currentTime

        val isFastScrolling = timeSinceLastChange < FAST_SCROLL_THRESHOLD_MS
        if (isFastScrolling) {
            consecutiveFastChanges++
        } else {
            consecutiveFastChanges = 0
        }

        // Adaptive debounce: higher during fast scroll sequences
        val debounceMs = when {
            consecutiveFastChanges > 3 -> FAST_SCROLL_DEBOUNCE_MS  // Very fast scroll
            consecutiveFastChanges > 1 -> HERO_DEBOUNCE_MS + 50    // Moderate fast scroll
            cachedLogo != null -> 0L  // Cached = instant
            else -> HERO_DEBOUNCE_MS  // Normal debounce
        }

        // Phase 1.4: If logo is cached and not fast-scrolling, update immediately
        val fastScrolling = consecutiveFastChanges > 1
        if (cachedLogo != null && !fastScrolling) {
            heroUpdateJob?.cancel()
            performHeroUpdate(item, cachedLogo)
            scheduleHeroDetailsFetch(item, fastScrolling)
            return
        }

        // Phase 6.1 + 6.2-6.3: Adaptive debounce
        heroUpdateJob?.cancel()
        heroDetailsJob?.cancel()
        heroUpdateJob = viewModelScope.launch {
            if (debounceMs > 0) {
                delay(debounceMs)
            }

            // Check if still the current focus after debounce
            val currentCachedLogo = getCachedLogo(cacheKey)
            performHeroUpdate(item, currentCachedLogo)
            scheduleHeroDetailsFetch(item, fastScrolling)

            // Fetch logo async if not cached (skip IPTV — uses channel logo directly)
            if (currentCachedLogo == null && isActionableMediaItem(item) && !isIptvItem(item)) {
                try {
                    val logoUrl = withContext(networkDispatcher) {
                        mediaRepository.getLogoUrl(item.mediaType, item.id)
                    }
                    if (logoUrl != null && _uiState.value.heroItem?.id == item.id) {
                        putCachedLogo(cacheKey, logoUrl)
                        _uiState.value = _uiState.value.copy(
                            heroLogoUrl = logoUrl,
                            isHeroTransitioning = false
                        )
                        scheduleLogoCachePublish()
                        // Preload the logo image
                        preloadLogoImages(listOf(logoUrl))
                    }
                } catch (e: Exception) {
                if (e is CancellationException) throw e

                    // Logo fetch failed
                    AppLogger.e("HomeVM", "Hero logo fetch failed", e)
                }
            }
        }
    }

    private fun performHeroUpdate(item: MediaItem, logoUrl: String?) {
        val currentState = _uiState.value
        val currentHero = currentState.heroItem
        val cachedDetails = getCachedHeroDetailsSnapshot(item)
        val sameHero = currentHero?.id == item.id && currentHero.mediaType == item.mediaType
        val presentationItem = mergeHomeHeroMetadata(item, currentHero)
        val heroItem = cachedDetails?.let { presentationItem.withHeroDetails(it) } ?: presentationItem
        val resolvedLogo = logoUrl ?: currentState.heroLogoUrl.takeIf { sameHero }
        if (currentHero?.id == item.id &&
            currentHero.mediaType == item.mediaType &&
            currentState.heroLogoUrl == resolvedLogo &&
            !currentState.isHeroTransitioning
        ) {
            if (heroItem != currentHero) {
                _uiState.value = currentState.copy(heroItem = heroItem)
            }
            if (cachedDetails != null) {
                applyHeroDetailsSnapshotIfCurrent(item, cachedDetails)
            }
            return
        }

        // Save previous hero for crossfade animation, clear trailer for new hero
        _uiState.value = currentState.copy(
            previousHeroItem = if (sameHero) currentState.previousHeroItem else currentState.heroItem,
            previousHeroLogoUrl = if (sameHero) currentState.previousHeroLogoUrl else currentState.heroLogoUrl,
            heroItem = heroItem,
            heroLogoUrl = resolvedLogo,
            heroOverviewOverride = cachedDetails?.overview?.ifBlank { heroItem.overview },
            heroTrailerKey = if (sameHero) currentState.heroTrailerKey else null,
            isHeroTransitioning = !sameHero
        )
    }

    private fun hydrateHeroDetailsIfNeeded(item: MediaItem) {
        if (!isActionableMediaItem(item) || isIptvItem(item) || isCollectionItem(item)) {
            return
        }

        requestHeroTrailer(item)

        val normalizedOverview = item.overview.trim()
        val looksTruncated = normalizedOverview.endsWith("...") || normalizedOverview.length < 120
        if (
            normalizedOverview.isNotBlank() &&
            !looksTruncated &&
            item.duration.isNotBlank() &&
            item.duration != "0m" &&
            item.genreIds.isNotEmpty() &&
            item.imdbRating.isNotBlank() &&
            item.primaryNetworkLogo != null
        ) {
            return
        }

        heroDetailsJob?.cancel()
        heroDetailsJob = viewModelScope.launch(networkDispatcher) {
            try {
                val snapshot = loadHeroDetailsSnapshot(item) ?: return@launch
                heroDetailsCache[heroDetailsKey(item)] = snapshot
                applyHeroDetailsSnapshotIfCurrent(item, snapshot)
                snapshot.primaryNetworkLogo?.let { preloadLogoImages(listOf(it)) }

                    } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
        }
    }

    private fun prefetchTrailerUrl(trailerKey: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                youTubeExtractor.extractPlaybackSource("https://www.youtube.com/watch?v=$trailerKey")
            }
        }
    }

    private fun scheduleHeroDetailsFetch(item: MediaItem, fastScrolling: Boolean) {
        heroDetailsJob?.cancel()

        requestHeroTrailer(item)

        heroDetailsJob = viewModelScope.launch(networkDispatcher) {
            val detailsKey = heroDetailsKey(item)
            val cachedDetails = getCachedHeroDetailsSnapshot(item)
            if (cachedDetails != null) {
                applyHeroDetailsSnapshotIfCurrent(item, cachedDetails)
                if (cachedDetails.fullyLoaded) return@launch
                // Keep the partial snapshot visible while the full snapshot
                // fills in missing provider/FSK/budget fields in place.
            }

            val currentHero = _uiState.value.heroItem
            if (currentHero?.id != item.id) return@launch

            try {
                val snapshot = loadHeroDetailsSnapshot(item) ?: return@launch
                heroDetailsCache[detailsKey] = snapshot
                applyHeroDetailsSnapshotIfCurrent(item, snapshot)
                snapshot.primaryNetworkLogo?.let { preloadLogoImages(listOf(it)) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.value = _uiState.value.copy(isHeroTransitioning = false)
            }
        }
    }

    /**
     * Phase 1.3: Ahead-of-focus preloading
     * Call this when focus changes to preload nearby items
     */
    @Synchronized
    private fun requestHeroTrailer(item: MediaItem) {
        val state = _uiState.value
        if (!state.trailerAutoPlay || !isActionableMediaItem(item) || isIptvItem(item) || isCollectionItem(item)) return
        if (state.heroItem?.id != item.id || state.heroItem.mediaType != item.mediaType) return
        if (state.heroTrailerKey != null) return
        val language = mediaRepository.contentLanguage
        val identity = "$language:${item.mediaType}:${item.id}"
        val cachedKey = heroTrailerCache.trailerKey(identity)
        if (cachedKey != null) {
            _uiState.value = state.copy(heroTrailerKey = cachedKey)
            return
        }
        if (heroTrailerRequestKey == identity && heroTrailerJob?.isActive == true) return
        if (!heroTrailerCache.shouldLoad(identity, SystemClock.elapsedRealtime())) return
        heroTrailerJob?.cancel()
        heroTrailerRequestKey = identity
        heroTrailerJob = viewModelScope.launch(networkDispatcher) {
            try {
                var trailerKey = mediaRepository.getTrailerKey(item.mediaType, item.id)
                if (trailerKey == null) {
                    delay(1_500L)
                    val current = _uiState.value
                    if (!current.trailerAutoPlay || current.heroItem?.id != item.id ||
                        current.heroItem.mediaType != item.mediaType || mediaRepository.contentLanguage != language
                    ) return@launch
                    trailerKey = mediaRepository.getTrailerKey(item.mediaType, item.id)
                }
                if (mediaRepository.contentLanguage != language) return@launch
                heroTrailerCache.record(identity, trailerKey, SystemClock.elapsedRealtime())
                val resolvedKey = trailerKey ?: return@launch
                withContext(Dispatchers.Main.immediate) {
                    val current = _uiState.value
                    if (current.trailerAutoPlay && current.heroItem?.id == item.id && current.heroItem.mediaType == item.mediaType) {
                        _uiState.value = current.copy(heroTrailerKey = resolvedKey)
                        prefetchTrailerUrl(resolvedKey)
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                heroTrailerCache.record(identity, null, SystemClock.elapsedRealtime())
                AppLogger.e("HomeVM", "Hero trailer fetch failed", error)
            }
        }
    }

    private suspend fun prefetchHeroDetailsForFocusWindow(items: List<MediaItem>) {
        delayUntilStartupSettled()
        val itemsToLoad = items
            .asSequence()
            .filter { item -> !isIptvItem(item) && !isCollectionItem(item) }
            .filter { item -> getCachedHeroDetailsSnapshot(item)?.fullyLoaded != true }
            .filter { item -> heroDetailsFetchInFlight.add(heroDetailsKey(item)) }
            .take(if (isLowRamDevice) 2 else 4)
            .toList()

        if (itemsToLoad.isEmpty()) return

        val providerLogoUrls = coroutineScope {
            itemsToLoad.map { item ->
                async(networkDispatcher) {
                    val key = heroDetailsKey(item)
                    try {
                        heroDetailsPrefetchSemaphore.withPermit {
                            val snapshot = loadHeroDetailsSnapshot(item) ?: return@withPermit null
                            heroDetailsCache[key] = snapshot
                            snapshot.primaryNetworkLogo
                        }
                    } catch (e: Exception) {
                if (e is CancellationException) throw e

                        null
                    } finally {
                        heroDetailsFetchInFlight.remove(key)
                    }
                }
            }.awaitAll().filterNotNull()
        }

        if (providerLogoUrls.isNotEmpty()) {
            preloadLogoImages(providerLogoUrls)
        }
    }

    fun onFocusChanged(rowIndex: Int, itemIndex: Int, shouldPrefetch: Boolean = true) {
        currentRowIndex = rowIndex
        currentItemIndex = itemIndex
        lastFocusChangeTime = System.currentTimeMillis()
        lastArtworkNavigationAtMs = SystemClock.elapsedRealtime()
        if (!shouldPrefetch) {
            prefetchJob?.cancel()
            return
        }

        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(networkDispatcher) {
            delay(FOCUS_PREFETCH_COALESCE_MS)

            // Indices come from the displayed list, which differs from the stored one in IPTV-only mode.
            val categories = uiState.value.categories
            if (rowIndex < 0 || rowIndex >= categories.size) return@launch

            val category = categories[rowIndex]

            if (category.items.isEmpty()) return@launch
            if (category.id.startsWith("collection_row_")) return@launch

            // Ensure focused card + next 4 cards get logo priority.
            val startIndex = itemIndex.coerceIn(0, category.items.lastIndex)
            val endIndex = minOf(itemIndex + 4, category.items.lastIndex)
            if (startIndex > endIndex) return@launch

            val focusWindowItems = (startIndex..endIndex)
                .mapNotNull { category.items.getOrNull(it) }

            val actionableFocusWindowItems = focusWindowItems
                .filter { isActionableMediaItem(it) && !isIptvItem(it) && !isCollectionItem(it) }

            val itemsToLoad = actionableFocusWindowItems.filter { item ->
                val key = "${item.mediaType}_${item.id}"
                !hasCachedLogo(key) && logoFetchInFlight.add(key)
            }

            if (itemsToLoad.isNotEmpty()) {
                // Fetch logos for focused window
                val logoJobs = itemsToLoad.map { item ->
                    async(networkDispatcher) {
                        val key = "${item.mediaType}_${item.id}"
                        try {
                            val logoUrl = mediaRepository.getLogoUrl(item)
                            if (logoUrl != null) key to logoUrl else null
                        } catch (e: Exception) {
                if (e is CancellationException) throw e

                            null
                        } finally {
                            logoFetchInFlight.remove(key)
                        }
                    }
                }
                val newLogos = logoJobs.awaitAll().filterNotNull().toMap()

                if (newLogos.isNotEmpty()) {
                    if (putCachedLogos(newLogos)) {
                        scheduleLogoCachePublish(highPriority = true)
                    }
                    // Preload actual images
                    preloadLogoImages(newLogos.values.toList())
                }
            }

            // IMDb ratings and service/provider logos live in the hero metadata,
            // not the card-logo cache. Warm the focused item and nearby cards so
            // moving focus can render those fields from memory.
            prefetchHeroDetailsForFocusWindow(focusWindowItems)

            // Keep extra backdrop decoding off the active DPAD path; focused
            // cards still request their own images while warmup waits for idle.
            val backdropUrls = focusWindowItems
                .take(incrementalBackdropPrefetchItems + 1)
                .mapNotNull { it.backdrop ?: it.image }
            scheduleIdleBackdropPreload(backdropUrls)
        }
    }

    /**
     * Warms the logos (and some hero details) of items that are not a stored row, such as the "For you"
     * billboard slides, so the hero shows their logo at once instead of the title text first.
     */
    fun prefetchLogosAndDetails(items: List<MediaItem>) {
        val actionable = items.filter { isActionableMediaItem(it) && !isIptvItem(it) && !isCollectionItem(it) }
        if (actionable.isEmpty()) return
        viewModelScope.launch(networkDispatcher) {
            val itemsToLoad = actionable.filter { item ->
                val key = "${item.mediaType}_${item.id}"
                !hasCachedLogo(key) && logoFetchInFlight.add(key)
            }
            if (itemsToLoad.isNotEmpty()) {
                val newLogos = itemsToLoad.map { item ->
                    async(networkDispatcher) {
                        val key = "${item.mediaType}_${item.id}"
                        try {
                            val logoUrl = mediaRepository.getLogoUrl(item)
                            if (logoUrl != null) key to logoUrl else null
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            null
                        } finally {
                            logoFetchInFlight.remove(key)
                        }
                    }
                }.awaitAll().filterNotNull().toMap()
                if (newLogos.isNotEmpty()) {
                    if (putCachedLogos(newLogos)) scheduleLogoCachePublish(highPriority = true)
                    preloadLogoImages(newLogos.values.toList())
                }
            }
            prefetchHeroDetailsForFocusWindow(actionable)
        }
    }

    /**
     * Phase 1.1: Preload logos for category + next 2 categories
     */
    fun preloadLogosForCategory(categoryIndex: Int, prioritizeVisible: Boolean = false) {
        if (prioritizeVisible) {
            preloadCategoryPriorityJob?.cancel()
        } else {
            preloadCategoryJobs.remove(categoryIndex)?.cancel()
        }
        val targetJob = viewModelScope.launch(networkDispatcher) {
            try {
                delay(
                    if (prioritizeVisible) {
                        if (isLowRamDevice) 60L else 30L
                    } else {
                        if (isLowRamDevice) 200L else 100L
                    }
                )
                // Indices come from the displayed list, which differs from the stored one in IPTV-only mode.
                val categories = uiState.value.categories
                if (categoryIndex < 0 || categoryIndex >= categories.size) return@launch
                val category = categories[categoryIndex]
                if (category.id.startsWith("collection_row_")) return@launch
                val maxLogoItems = if (prioritizeVisible) prioritizedLogoPrefetchItems else incrementalLogoPrefetchItems

                val itemsToLoad = category.items.take(maxLogoItems).filter { item ->
                    if (!isActionableMediaItem(item)) return@filter false
                    if (isIptvItem(item)) return@filter false  // IPTV items use channel logo directly
                    val key = "${item.mediaType}_${item.id}"
                    !hasCachedLogo(key) && logoFetchInFlight.add(key)
                }

                if (itemsToLoad.isNotEmpty()) {
                    val logoJobs = itemsToLoad.map { item ->
                        async(networkDispatcher) {
                            val key = "${item.mediaType}_${item.id}"
                            try {
                                val logoUrl = mediaRepository.getLogoUrl(item.mediaType, item.id)
                                if (logoUrl != null) key to logoUrl else null
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                null
                            } finally {
                                logoFetchInFlight.remove(key)
                            }
                        }
                    }
                    val newLogos = logoJobs.awaitAll().filterNotNull().toMap()
                    if (newLogos.isNotEmpty()) {
                        if (putCachedLogos(newLogos)) {
                            scheduleLogoCachePublish(highPriority = prioritizeVisible)
                        }
                        // Preload actual images
                        preloadLogoImages(newLogos.values.toList())
                    }
                }

                val backdropItems = if (prioritizeVisible) {
                    incrementalBackdropPrefetchItems + 1
                } else {
                    incrementalBackdropPrefetchItems
                }
                val backdropUrls = category.items.take(backdropItems).mapNotNull { it.backdrop ?: it.image }
                scheduleIdleBackdropPreload(backdropUrls)
            } finally {
                if (!prioritizeVisible) {
                    preloadCategoryJobs.remove(categoryIndex)
                }
            }
        }
        if (prioritizeVisible) {
            preloadCategoryPriorityJob = targetJob
        } else {
            preloadCategoryJobs[categoryIndex] = targetJob
        }
    }

    /**
     * Clear hero transition state after animation completes
     */
    fun onHeroTransitionComplete() {
        _uiState.value = _uiState.value.copy(
            previousHeroItem = null,
            previousHeroLogoUrl = null,
            isHeroTransitioning = false
        )
    }

    fun toggleWatchlist(item: MediaItem) {
        viewModelScope.launch {
            try {
                val isInWatchlist = watchlistRepository.isInWatchlist(item.mediaType, item.id)
                val remoteConnected = try {
                    remoteSyncManager.isRemoteConnected()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                val isAnime = item.mediaType == MediaType.TV &&
                    item.originalLanguage.equals("ja", ignoreCase = true) &&
                    item.genreIds.contains(16)
                if (isInWatchlist) {
                    if (remoteConnected && !remoteSyncManager.removeFromWatchlist(item.mediaType, item.id, isAnime)) {
                        throw IllegalStateException("Failed to remove from remote watchlist")
                    }
                    watchlistRepository.removeFromWatchlist(item.mediaType, item.id)
                } else {
                    if (remoteConnected && !remoteSyncManager.addToWatchlist(item.mediaType, item.id, isAnime)) {
                        throw IllegalStateException("Failed to add to remote watchlist")
                    }
                    watchlistRepository.addToWatchlist(item.mediaType, item.id, item)
                }
                val cloudPushResult: Result<Unit> = runCatching {
                    cloudSyncRepository.pushLocalSnapshotToCloud()
                }.getOrElse { Result.failure(it) }
                cloudPushResult
                    .onFailure { error ->
                        AppLogger.recordException(
                            throwable = error,
                            context = mapOf(
                                "error_area" to "Watchlist",
                                "watchlist_phase" to "home_toggle_cloud_push",
                                "media_type" to item.mediaType.name.lowercase(),
                                "trakt_connected" to remoteConnected.toString()
                            )
                        )
                    }
                _uiState.value = _uiState.value.copy(
                    toastMessage = if (isInWatchlist) context.getString(R.string.watchlist_toast_removed) else context.getString(R.string.added_to_watchlist),
                    toastType = ToastType.SUCCESS
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AppLogger.recordException(
                    throwable = e,
                    context = mapOf(
                        "error_area" to "Watchlist",
                        "watchlist_phase" to "home_toggle",
                        "media_type" to item.mediaType.name.lowercase()
                    )
                )
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_update_watchlist),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun toggleWatched(item: MediaItem) {
        viewModelScope.launch {
            try {
                if (item.mediaType == MediaType.MOVIE) {
                    if (item.isWatched) {
                        traktRepository.markMovieUnwatched(item.id)
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.details_marked_unwatched),
                            toastType = ToastType.SUCCESS
                        )
                    } else {
                        traktRepository.markMovieWatched(item.id)
                        watchHistoryRepository.removeFromHistory(item.id, null, null)
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.details_marked_watched),
                            toastType = ToastType.SUCCESS
                        )
                    }
                } else {
                    val nextEp = item.nextEpisode
                    if (nextEp != null) {
                        // OPTIMISTIC UI UPDATE: Remove from CW and show toast immediately
                        val updatedCategories = _uiState.value.categories.map { category ->
                            if (category.id == "continue_watching") {
                                category.copy(items = category.items.filter { it.id != item.id })
                            } else {
                                category
                            }
                        }.filter { category ->
                            category.id != "continue_watching" || category.items.isNotEmpty()
                        }

                        _uiState.value = _uiState.value.copy(
                            categories = updatedCategories,
                            toastMessage = context.getString(R.string.details_episode_marked_watched, nextEp.seasonNumber, nextEp.episodeNumber),
                            toastType = ToastType.SUCCESS
                        )

                        // Sync to backend after UI update (these may be slow for non-Trakt/non-Cloud profiles)
                        traktRepository.markEpisodeWatched(item.id, nextEp.seasonNumber, nextEp.episodeNumber)
                        watchHistoryRepository.removeFromHistory(item.id, nextEp.seasonNumber, nextEp.episodeNumber)

                        // Save the NEXT episode to CW (local + cloud) so it appears on all devices
                        try {
                            // Handle season boundaries: if this was the last episode of the season, move to next season
                            var followingSeason = nextEp.seasonNumber
                            var followingEpisode = nextEp.episodeNumber + 1
                            val seasonEpisodes = mediaRepository.getSeasonEpisodes(item.id, nextEp.seasonNumber)
                            if (seasonEpisodes != null && followingEpisode > seasonEpisodes.size) {
                                followingSeason = nextEp.seasonNumber + 1
                                followingEpisode = 1
                            }
                            traktRepository.saveLocalContinueWatching(
                                mediaType = MediaType.TV,
                                tmdbId = item.id,
                                title = item.title,
                                posterPath = item.image,
                                backdropPath = item.backdrop,
                                season = followingSeason,
                                episode = followingEpisode,
                                episodeTitle = null,
                                progress = 3,
                                positionSeconds = 0L,
                                durationSeconds = 1L,
                                year = item.year
                            )
                            watchHistoryRepository.saveProgress(
                                mediaType = MediaType.TV,
                                tmdbId = item.id,
                                title = item.title,
                                poster = item.image,
                                backdrop = item.backdrop,
                                season = followingSeason,
                                episode = followingEpisode,
                                episodeTitle = null,
                                progress = 0.01f,
                                duration = 0L,
                                position = 0L
                            )
                            lastContinueWatchingUpdateMs = 0L
                            refreshContinueWatchingOnly(force = true)
                                } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
                    } else {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.home_no_episode_info),
                            toastType = ToastType.ERROR
                        )
                    }
                }
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                // Push cloud snapshot so other devices see the watched-status change
                // and the updated Continue Watching entry. Without this, the snapshot
                // (localCW, localWatchedMovies, localWatchedEpisodes, dismissedCW)
                // was never updated — only the Supabase watch_history table was.
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_update_watched),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun markWatched(item: MediaItem) {
        viewModelScope.launch {
            try {
                if (item.mediaType == MediaType.MOVIE) {
                    if (!item.isWatched) {
                        traktRepository.markMovieWatched(item.id)
                        watchHistoryRepository.removeFromHistory(item.id, null, null)
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.details_marked_watched),
                            toastType = ToastType.SUCCESS
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.home_already_watched),
                            toastType = ToastType.INFO
                        )
                    }
                } else {
                    val nextEp = item.nextEpisode
                    if (nextEp != null) {
                        // OPTIMISTIC UI UPDATE: Remove from CW and show toast immediately
                        val updatedCategories = _uiState.value.categories.map { category ->
                            if (category.id == "continue_watching") {
                                category.copy(items = category.items.filter { it.id != item.id })
                            } else {
                                category
                            }
                        }.filter { category ->
                            category.id != "continue_watching" || category.items.isNotEmpty()
                        }

                        _uiState.value = _uiState.value.copy(
                            categories = updatedCategories,
                            toastMessage = context.getString(R.string.details_episode_marked_watched, nextEp.seasonNumber, nextEp.episodeNumber),
                            toastType = ToastType.SUCCESS
                        )

                        // Sync to backend after UI update (these may be slow for non-Trakt/non-Cloud profiles)
                        try {
                            traktRepository.markEpisodeWatched(item.id, nextEp.seasonNumber, nextEp.episodeNumber)
                                } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
                        try {
                            watchHistoryRepository.removeFromHistory(item.id, nextEp.seasonNumber, nextEp.episodeNumber)
                                } catch (e: Exception) {
                if (e is CancellationException) throw e
            }

                        // Save the NEXT episode to CW (local + cloud) so it appears on all devices
                        try {
                            var followingSeason = nextEp.seasonNumber
                            var followingEpisode = nextEp.episodeNumber + 1
                            val seasonEps = mediaRepository.getSeasonEpisodes(item.id, nextEp.seasonNumber)
                            if (seasonEps != null && followingEpisode > seasonEps.size) {
                                followingSeason = nextEp.seasonNumber + 1
                                followingEpisode = 1
                            }
                            traktRepository.saveLocalContinueWatching(
                                mediaType = MediaType.TV,
                                tmdbId = item.id,
                                title = item.title,
                                posterPath = item.image,
                                backdropPath = item.backdrop,
                                season = followingSeason,
                                episode = followingEpisode,
                                episodeTitle = null,
                                progress = 3,
                                positionSeconds = 0L,
                                durationSeconds = 1L,
                                year = item.year
                            )
                            // Also save to Supabase for cross-device sync
                            watchHistoryRepository.saveProgress(
                                mediaType = MediaType.TV,
                                tmdbId = item.id,
                                title = item.title,
                                poster = item.image,
                                backdrop = item.backdrop,
                                season = followingSeason,
                                episode = followingEpisode,
                                episodeTitle = null,
                                progress = 0.01f,
                                duration = 0L,
                                position = 0L
                            )
                            // Reset throttle so refresh actually runs
                            lastContinueWatchingUpdateMs = 0L
                            refreshContinueWatchingOnly(force = true)
                                } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
                    } else {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.home_no_episode_info),
                            toastType = ToastType.ERROR
                        )
                    }
                }
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                // Push cloud snapshot so other devices see watched status + CW update
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_update_watched),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun dismissToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    private val _homeTip = MutableStateFlow<HomeTip?>(null)
    /** The first-start tip currently due on Home, or null. Evaluated on demand, not on every settings change. */
    val homeTip: StateFlow<HomeTip?> = _homeTip.asStateFlow()

    fun refreshHomeTip() {
        viewModelScope.launch(Dispatchers.IO) { _homeTip.value = loadNextHomeTip() }
    }

    private suspend fun loadNextHomeTip(): HomeTip? {
        val prefs = context.settingsDataStore.data.first()
        val hasUserAddon = streamRepository.installedAddons.first()
            .any { it.isInstalled && it.isEnabled && it.id != "opensubtitles" }
        val hasIptvSource = iptvRepository.observeConfig().first().hasConfiguredSource()
        return selectHomeTip(
            dismissedIds = prefs[HOME_TIPS_DISMISSED_KEY].orEmpty(),
            hasUserAddon = hasUserAddon,
            hasIptvSource = hasIptvSource,
        )
    }

    fun dismissHomeTip(tip: HomeTip) {
        // Ignore repeated clicks while the current tip is still being swapped for the next one.
        if (_homeTip.value != tip) return
        viewModelScope.launch(Dispatchers.IO) {
            context.settingsDataStore.edit { prefs ->
                prefs[HOME_TIPS_DISMISSED_KEY] = prefs[HOME_TIPS_DISMISSED_KEY].orEmpty() + tip.id
            }
            // Replace the tip in one step (no empty gap) so the Home layout doesn't collapse and jump in between.
            _homeTip.value = loadNextHomeTip()
        }
    }

    suspend fun isInWatchlist(item: MediaItem): Boolean {
        return watchlistRepository.isInWatchlist(item.mediaType, item.id)
    }

    fun removeFromContinueWatching(item: MediaItem) {
        viewModelScope.launch {
            try {
                val season = if (item.mediaType == MediaType.TV) item.nextEpisode?.seasonNumber else null
                val episode = if (item.mediaType == MediaType.TV) item.nextEpisode?.episodeNumber else null
                dismissedContinueWatchingAt[continueWatchingKey(item.mediaType, item.id)] = System.currentTimeMillis()

                watchHistoryRepository.removeFromHistory(item.id, season, episode)
                remoteSyncManager.dismissContinueWatching(item.mediaType, item.id, season, episode)
                traktRepository.removeFromContinueWatchingCache(item.id, null, null, item.mediaType)
                traktRepository.dismissContinueWatching(item)
                runCatching { cloudSyncRepository.pushToCloud() }

                val updatedCategories = _uiState.value.categories.map { category ->
                    if (category.id == "continue_watching") {
                        category.copy(items = category.items.filter { it.id != item.id })
                    } else {
                        category
                    }
                }.filter { category ->
                    category.id != "continue_watching" || category.items.isNotEmpty()
                }

                _uiState.value = _uiState.value.copy(
                    categories = updatedCategories,
                    toastMessage = context.getString(R.string.home_removed_continue_watching),
                    toastType = ToastType.SUCCESS
                )
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                updatedCategories.firstOrNull { it.id == "continue_watching" }?.let { category ->
                    lastContinueWatchingItems = category.items
                    lastContinueWatchingUpdateMs = SystemClock.elapsedRealtime()
                } ?: run {
                    lastContinueWatchingItems = emptyList()
                    lastContinueWatchingUpdateMs = SystemClock.elapsedRealtime()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.home_failed_remove_continue_watching),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    // --- App Update Methods ---

    fun checkForAppUpdates(silent: Boolean = false) {
        if (!appUpdateRepository.supportsSelfUpdate()) return

        viewModelScope.launch {
            if (!silent) {
                updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Checking)
            }

            val result = appUpdateRepository.getLatestUpdate()
            result.onSuccess { update ->
                val localVer = appUpdateRepository.getInstalledVersionName()
                val isNewer = com.arflix.tv.updater.VersionUtils.isRemoteNewer(update.tag, localVer)

                if (isNewer) {
                    updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.UpdateAvailable(update))
                } else {
                    if (!silent) {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.update_already_latest),
                            toastType = ToastType.INFO
                        )
                    }
                    updateStatusManager.reset()
                }
            }.onFailure { error ->
                if (!silent) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = error.message ?: context.getString(R.string.update_check_failed),
                        toastType = ToastType.ERROR
                    )
                }
                updateStatusManager.reset()
            }
        }
    }

    private var downloadJob: kotlinx.coroutines.Job? = null

    fun downloadAppUpdate() {
        val currentStatus = updateStatusManager.status.value
        val update = when (currentStatus) {
            is com.arflix.tv.updater.UpdateStatus.UpdateAvailable -> currentStatus.update
            is com.arflix.tv.updater.UpdateStatus.Failure -> currentStatus.update
            else -> return
        } ?: return

        if (!appUpdateRepository.supportsSelfUpdate()) return

        downloadJob = viewModelScope.launch {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Downloading(0f, update))

            val dest = com.arflix.tv.updater.ApkInstaller.buildUpdateDestinationFile(context, update.assetName)
            com.arflix.tv.updater.ApkInstaller.cleanupDownloadedUpdates(context, keepPath = dest.absolutePath)

            val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
                apkDownloader.download(update.assetUrl, dest) { downloaded, total ->
                    val progress = if (total != null && total > 0L) {
                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else null

                    updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Downloading(progress, update))
                }
            }

            result.onSuccess { file ->
                updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.ReadyToInstall(file.absolutePath, update))
            }.onFailure { error ->
                updateStatusManager.updateStatus(
                    com.arflix.tv.updater.UpdateStatus.Failure(error.message ?: context.getString(R.string.update_download_failed), update)
                )
            }
        }
    }

    fun cancelDownloadAppUpdate() {
        downloadJob?.cancel()
        downloadJob = null
        val currentStatus = updateStatusManager.status.value
        if (currentStatus is com.arflix.tv.updater.UpdateStatus.Downloading) {
            com.arflix.tv.updater.ApkInstaller.cleanupDownloadedUpdates(context)
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.UpdateAvailable(currentStatus.update))
        }
    }

    fun installAppUpdateOrRequestPermission() {
        val currentStatus = updateStatusManager.status.value
        if (currentStatus !is com.arflix.tv.updater.UpdateStatus.ReadyToInstall && currentStatus !is com.arflix.tv.updater.UpdateStatus.Failure) return

        val apkPath = if (currentStatus is com.arflix.tv.updater.UpdateStatus.ReadyToInstall) currentStatus.apkPath else return
        val update = currentStatus.update
        val apkFile = java.io.File(apkPath)

        if (!apkFile.exists()) {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Failure("Downloaded file is missing", update))
            return
        }

        if (!com.arflix.tv.updater.ApkInstaller.canRequestPackageInstalls(context)) {
            _uiState.value = _uiState.value.copy(showUnknownSourcesDialog = true, showAppUpdateDialog = false)
            return
        }

        val conflictMsg = com.arflix.tv.updater.ApkInstaller.checkSignatureConflict(context, apkFile)
        if (conflictMsg != null) {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Failure(conflictMsg, update))
            return
        }

        com.arflix.tv.updater.ApkInstaller.launchInstall(context, apkFile)
        updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Installing(update))

        // Mark this release as ignored so it doesn't pop up again if the user cancels the install
        viewModelScope.launch {
            updatePreferences.setIgnoredTag(update.tag)
        }
    }

    fun dismissAppUpdateDialog() {
        _uiState.value = _uiState.value.copy(showAppUpdateDialog = false, showUnknownSourcesDialog = false)
        // We do not reset updateStatusManager here, so the badge remains active
    }

    fun openUnknownSourcesSettings() {
        _uiState.value = _uiState.value.copy(
            showUnknownSourcesDialog = false,
            showAppUpdateDialog = true,
        )
        com.arflix.tv.updater.ApkInstaller.buildUnknownSourcesSettingsIntent(context)?.let { intent ->
            context.startActivity(intent)
        }
    }

    fun ignoreAppUpdate() {
        val currentStatus = updateStatusManager.status.value
        if (currentStatus is com.arflix.tv.updater.UpdateStatus.UpdateAvailable) {
            updateStatusManager.sessionIgnoredTag = currentStatus.update.tag
            viewModelScope.launch {
                updatePreferences.setIgnoredTag(currentStatus.update.tag)
            }
        }
        _uiState.value = _uiState.value.copy(showAppUpdateDialog = false, hasUpdateBadge = false)
        updateStatusManager.reset()
    }
}

private object HomeVMRegexes {
    val ALPHANUMERIC_REGEX = Regex("[^A-Za-z0-9_.-]")
    val FILE_NAME_REGEX = Regex("[^a-zA-Z0-9._-]")
}
