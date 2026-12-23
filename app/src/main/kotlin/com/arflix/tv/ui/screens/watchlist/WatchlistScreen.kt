package com.arflix.tv.ui.screens.watchlist

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import com.arflix.tv.ui.screens.tv.live.LiveColors
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.model.CatalogSourceType
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.repository.HomeServerCatalogCandidate
import com.arflix.tv.data.repository.HomeServerKind
import com.arflix.tv.data.repository.HomeServerLibrarySort
import com.arflix.tv.ui.components.AppTopBar
import com.arflix.tv.ui.components.AppTopBarHeight
import com.arflix.tv.ui.components.CardLayoutMode
import com.arflix.tv.ui.components.ContextActions
import com.arflix.tv.ui.components.ContextMenu
import com.arflix.tv.ui.components.EmptyContentState
import com.arflix.tv.ui.components.LoadingIndicator
import com.arflix.tv.ui.components.MediaCard
import com.arflix.tv.ui.components.SidebarItem
import com.arflix.tv.ui.components.TextInputModal
import com.arflix.tv.ui.components.Toast
import com.arflix.tv.ui.components.ToastType as ComponentToastType
import com.arflix.tv.ui.components.rememberCardLayoutMode
import com.arflix.tv.ui.components.topBarFocusedItem
import com.arflix.tv.ui.components.topBarMaxIndex
import com.arflix.tv.ui.skin.resolveAccentColor
import coil.compose.AsyncImage
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.LocalOledBlackBackground
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.appBackgroundDark
import com.arflix.tv.util.LocalDeviceType
import com.arflix.tv.util.tr
import kotlinx.coroutines.delay

private enum class WatchlistFocusZone {
    TOP_BAR,
    PROVIDERS,
    LIBRARIES,
    FILTERS,
    CONTENT
}

/** Sortable "yyyy-MM-dd" key of a title's release; undated titles get "" and sort last when descending. */
internal fun watchlistReleaseSortKey(item: MediaItem): String {
    val raw = item.releaseDate?.trim().orEmpty()
    Regex("^(\\d{4}-\\d{2}-\\d{2})").find(raw)?.let { return it.groupValues[1] }
    if (raw.isNotBlank()) {
        runCatching {
            java.time.LocalDate.parse(raw, java.time.format.DateTimeFormatter.ofPattern("d MMM uuuu", java.util.Locale.US))
                .toString()
        }.getOrNull()?.let { return it }
    }
    val year = item.year.trim()
    return if (year.length == 4 && year.all(Char::isDigit)) "$year-01-01" else ""
}

private data class LibraryFilter(
    val label: String,
    val isSort: Boolean = false,
    val isSearch: Boolean = false,
    val isRefresh: Boolean = false,
    val iconOnly: Boolean = false,
    val isType: Boolean = false,
    val mediaType: MediaType? = null
)

private data class LibraryProviderOption(
    val id: String,
    val label: String,
    val homeServerKind: HomeServerKind? = null,
    val trackerSources: List<WatchlistSourceItem> = emptyList()
) {
    val isWatchlist: Boolean get() = id == WATCHLIST_PROVIDER_ID
    val isHomeServer: Boolean get() = homeServerKind != null
    val isTracker: Boolean get() = trackerSources.isNotEmpty()
}

private fun WatchlistSourceItem.trackerProviderLabel(): String? {
    return when (this) {
        is WatchlistSourceItem.TrackerList -> provider.displayName
        is WatchlistSourceItem.Catalog -> {
            val url = config.sourceUrl.orEmpty()
            val identity = listOf(config.id, config.title, config.addonName.orEmpty(), url).joinToString(" ")
            when {
                config.sourceType == CatalogSourceType.TRAKT || identity.contains("trakt", ignoreCase = true) -> "Trakt"
                identity.contains("simkl", ignoreCase = true) -> "Simkl"
                else -> null
            }
        }
        else -> null
    }
}

private fun WatchlistSourceItem.asSidebarLibrary(
    providerLabel: String,
    localizedTitle: String = title
): HomeServerCatalogCandidate {
    return HomeServerCatalogCandidate(
        title = localizedTitle,
        sourceRef = id,
        serverName = providerLabel,
        collectionName = localizedTitle,
        collectionType = "mixed",
        serverKind = HomeServerKind.UNKNOWN,
        connectionId = "tracker:${providerLabel.lowercase()}"
    )
}

private const val WATCHLIST_PROVIDER_ID = "provider:watchlist"

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun WatchlistScreen(
    viewModel: WatchlistViewModel = hiltViewModel(),
    currentProfile: com.arflix.tv.data.model.Profile? = null,
    onNavigateToDetails: (MediaType, Int) -> Unit = { _, _ -> },
    onNavigateToHome: () -> Unit = {},
    onNavigateToSearch: () -> Unit = {},
    onNavigateToOffline: () -> Unit = {},
    onNavigateToTv: () -> Unit = {},
    onNavigateToSettings: (String) -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onBack: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val logoUrls by viewModel.logoUrls.collectAsStateWithLifecycle()
    val isMobile = LocalDeviceType.current.isTouchDevice()
    val usePosterCards = rememberCardLayoutMode() == CardLayoutMode.POSTER
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val cardWidth: Dp = if (usePosterCards) {
        if (isMobile) ((screenWidth - 62.dp) / 2).coerceIn(112.dp, 150.dp) else 110.dp
    } else {
        if (isMobile) ((screenWidth - 62.dp) / 2).coerceIn(138.dp, 210.dp) else 210.dp
    }
    val libraryCardWidth = cardWidth
    val libraryColumns = if (isMobile) {
        (((screenWidth - 48.dp) + 12.dp) / (cardWidth + 12.dp))
            .toInt()
            .coerceAtLeast(2)
    } else {
        // The grid has the full width (sources are a chip row above it), so it takes as many cards as fit.
        val fitting = (((screenWidth - 48.dp) + 12.dp) / (cardWidth + 12.dp)).toInt()
        maxOf(if (usePosterCards) 6 else 4, fitting).coerceAtMost(8)
    }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val rootFocusRequester = remember { FocusRequester() }
    val hasProfile = currentProfile != null
    val hasOfflineDownloads = com.arflix.tv.ui.components.LocalHasOfflineDownloads.current
    val maxSidebarIndex = topBarMaxIndex(hasProfile, hasOfflineDownloads)
    var sidebarFocusIndex by remember { mutableIntStateOf(if (hasProfile) 3 else 2) }
    com.arflix.tv.ui.components.PreserveTopBarFocus(
        sidebarFocusIndex, hasProfile, hasOfflineDownloads
    ) { sidebarFocusIndex = it }
    // Saveable so that the position survives opening a title and coming back.
    var focusZone by rememberSaveable { mutableStateOf(if (isMobile) WatchlistFocusZone.CONTENT else WatchlistFocusZone.TOP_BAR) }
    // Entry focus is decided once the lists are known and stops as soon as the user moves.
    var entryFocusLocked by rememberSaveable { mutableStateOf(false) }
    var providerFocusIndex by rememberSaveable { mutableIntStateOf(0) }
    var libraryFocusIndex by rememberSaveable { mutableIntStateOf(0) }
    var filterFocusIndex by rememberSaveable { mutableIntStateOf(0) }
    var watchlistTypeFilter by rememberSaveable { mutableStateOf<MediaType?>(null) }
    var focusedItemIndex by rememberSaveable { mutableIntStateOf(0) }
    var enterKeyDownTimeMs by remember { mutableLongStateOf(-1L) }
    var showSearchModal by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var sortFocusIndex by remember { mutableIntStateOf(0) }
    var selectedProviderId by rememberSaveable { mutableStateOf(WATCHLIST_PROVIDER_ID) }
    var trackerSearchQuery by rememberSaveable { mutableStateOf("") }
    var searchToastMessage by remember { mutableStateOf<String?>(null) }
    var contextMenuItem by remember { mutableStateOf<MediaItem?>(null) }
    var contextMenuCanRemoveWatchlist by remember { mutableStateOf(false) }
    val longPressThresholdMs = 500L
    val libraryGridState = rememberLazyGridState()

    val trackerGroups = remember(uiState.sources) {
        uiState.sources
            .mapNotNull { source -> source.trackerProviderLabel()?.let { label -> label to source } }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
    }
    val myWatchlistLabel = stringResource(R.string.watchlist_my_watchlist)
    val serverLabel = stringResource(R.string.watchlist_provider_home_server)
    val providers = remember(libraryState.providers, trackerGroups, myWatchlistLabel, serverLabel) {
        buildList {
            add(LibraryProviderOption(id = WATCHLIST_PROVIDER_ID, label = myWatchlistLabel))
            libraryState.providers.forEach { kind ->
                val label = when (kind) {
                    HomeServerKind.PLEX -> "Plex"
                    HomeServerKind.JELLYFIN -> "Jellyfin"
                    HomeServerKind.EMBY -> "Emby"
                    HomeServerKind.UNKNOWN -> serverLabel
                }
                add(LibraryProviderOption(id = "provider:home:${kind.name}", label = label, homeServerKind = kind))
            }
            listOf("Trakt", "Simkl").forEach { label ->
                trackerGroups[label]?.takeIf { it.isNotEmpty() }?.let { sources ->
                    add(
                        LibraryProviderOption(
                            id = "provider:tracker:${label.lowercase()}",
                            label = label,
                            trackerSources = sources
                        )
                    )
                }
            }
        }
    }
    val activeProvider = providers.firstOrNull { it.id == selectedProviderId } ?: providers.first()
    val selectedProviderIndex = providers.indexOfFirst { it.id == activeProvider.id }.coerceAtLeast(0)
    val isHomeServerMode = activeProvider.isHomeServer
    val isTrackerMode = activeProvider.isTracker
    val localizedContext = LocalContext.current
    val providerLibraries = remember(
        libraryState.libraries,
        activeProvider.id,
        activeProvider.trackerSources,
        localizedContext
    ) {
        when {
            activeProvider.isHomeServer -> libraryState.libraries.filter {
                it.serverKind == activeProvider.homeServerKind
            }
            activeProvider.isTracker -> activeProvider.trackerSources.map { source ->
                val localizedTitle = (source as? WatchlistSourceItem.TrackerList)
                    ?.titleRes
                    ?.let(localizedContext::getString)
                    ?: source.title
                source.asSidebarLibrary(activeProvider.label, localizedTitle)
            }
            else -> emptyList()
        }
    }
    val trackerItems = remember(uiState.allItems, trackerSearchQuery, activeProvider.id) {
        val query = trackerSearchQuery.trim()
        if (!isTrackerMode || query.isBlank()) uiState.allItems else uiState.allItems.filter { item ->
            item.title.contains(query, ignoreCase = true) ||
                item.overview.contains(query, ignoreCase = true)
        }
    }
    val watchlistItems = remember(uiState.movies, uiState.series, watchlistTypeFilter, trackerSearchQuery) {
        val query = trackerSearchQuery.trim()
        val combined = (uiState.movies + uiState.series).filter { item ->
            (watchlistTypeFilter == null || item.mediaType == watchlistTypeFilter) &&
                (query.isBlank() || item.title.contains(query, ignoreCase = true))
        }
        // "All" mixes both types, so it follows the release date (newest first, undated last).
        if (watchlistTypeFilter == null) {
            combined.sortedByDescending { watchlistReleaseSortKey(it) }
        } else {
            combined
        }
    }
    val activeLibraryState = when {
        isHomeServerMode -> libraryState
        isTrackerMode -> HomeLibraryUiState(
            selectedSourceRef = uiState.selectedSourceId,
            items = trackerItems,
            isLoading = uiState.isLoading,
            isLoadingMore = uiState.isLoadingMore,
            hasMore = uiState.hasMore,
            searchQuery = trackerSearchQuery,
            error = uiState.error
        )
        else -> HomeLibraryUiState(
            selectedSourceRef = uiState.selectedSourceId,
            items = watchlistItems,
            isLoading = uiState.isLoading,
            searchQuery = trackerSearchQuery
        )
    }
    val selectedLibraryIndex = providerLibraries.indexOfFirst { it.sourceRef == activeLibraryState.selectedSourceRef }
        .coerceAtLeast(0)
    val filters = if (isHomeServerMode) {
        listOf(
            LibraryFilter(tr("Sort"), isSort = true),
            LibraryFilter(tr("Search"), isSearch = true, iconOnly = true),
            LibraryFilter(tr("Refresh"), isRefresh = true, iconOnly = true)
        )
    } else if (isTrackerMode) {
        listOf(
            LibraryFilter(tr("Search"), isSearch = true, iconOnly = true),
            LibraryFilter(tr("Refresh"), isRefresh = true, iconOnly = true)
        )
    } else {
        listOf(
            LibraryFilter(stringResource(R.string.watchlist_filter_all), isType = true, mediaType = null),
            LibraryFilter(stringResource(R.string.movies), isType = true, mediaType = MediaType.MOVIE),
            LibraryFilter(stringResource(R.string.series), isType = true, mediaType = MediaType.TV),
            LibraryFilter(tr("Search"), isSearch = true, iconOnly = true),
            LibraryFilter(tr("Refresh"), isRefresh = true, iconOnly = true)
        )
    }
    val sortOptions = listOf(
        tr("Recently added") to HomeServerLibrarySort.RECENTLY_ADDED,
        tr("Highest rated") to HomeServerLibrarySort.RATING,
        tr("Title A-Z") to HomeServerLibrarySort.TITLE
    )
    val watchlistTotal = uiState.movies.size + uiState.series.size
    val isLibraryMode = isHomeServerMode || isTrackerMode
    val visibleLibraryItems = activeLibraryState.items

    // Fanart of the open title behind the whole page (top bar, tabs and grid); disabled with the OLED black
    // background and on touch devices.
    val fanartEnabled = !isMobile && !LocalOledBlackBackground.current
    val fanartUrl: String? = if (fanartEnabled) {
        val focused = visibleLibraryItems.getOrNull(focusedItemIndex.coerceAtLeast(0))
        focused?.backdrop?.takeIf { it.isNotBlank() } ?: focused?.image?.takeIf { it.isNotBlank() }
    } else {
        null
    }
    fun moveToContent() {
        focusZone = WatchlistFocusZone.CONTENT
        focusedItemIndex = focusedItemIndex.coerceIn(0, visibleLibraryItems.size - 1).coerceAtLeast(0)
    }

    fun activateProvider(index: Int) {
        providerFocusIndex = index.coerceIn(0, (providers.size - 1).coerceAtLeast(0))
        val provider = providers[providerFocusIndex]
        selectedProviderId = provider.id
        trackerSearchQuery = ""
        when {
            provider.isWatchlist -> {
                viewModel.selectLibraryProvider(null)
                viewModel.selectSource(WatchlistSourceItem.MyWatchlist.id)
            }
            provider.isHomeServer -> viewModel.selectLibraryProvider(provider.homeServerKind)
            provider.isTracker -> {
                viewModel.selectLibraryProvider(null)
                provider.trackerSources.firstOrNull()?.let { viewModel.selectSource(it.id) }
            }
        }
        libraryFocusIndex = 0
        focusedItemIndex = 0
    }

    fun activateFilter(index: Int) {
        val filter = filters.getOrNull(index) ?: return
        when {
            filter.isType -> watchlistTypeFilter = filter.mediaType
            filter.isSearch -> showSearchModal = true
            filter.isRefresh -> if (isHomeServerMode) viewModel.refreshLibrary() else viewModel.refresh()
            filter.isSort -> {
                sortFocusIndex = sortOptions.indexOfFirst { it.second == libraryState.sort }.coerceAtLeast(0)
                showSortMenu = true
            }
        }
        focusedItemIndex = 0
    }

    BackHandler(enabled = showSortMenu) {
        showSortMenu = false
        focusZone = WatchlistFocusZone.FILTERS
    }
    BackHandler(enabled = !showSearchModal && !showSortMenu) {
        if (focusZone == WatchlistFocusZone.TOP_BAR) onBack() else focusZone = WatchlistFocusZone.TOP_BAR
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var initialResumeHandled = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (initialResumeHandled) viewModel.refreshAfterResume() else initialResumeHandled = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // With only "My Watchlist" there is nothing to switch to, so the tab (and its focus stop) is hidden.
    val showProviderTabs = providers.size > 1
    LaunchedEffect(showProviderTabs) {
        if (!showProviderTabs && focusZone == WatchlistFocusZone.PROVIDERS) focusZone = WatchlistFocusZone.FILTERS
    }
    LaunchedEffect(Unit) { rootFocusRequester.requestFocus() }
    // The search dialog takes the focus with it; hand it back so the D-pad keeps working afterwards.
    LaunchedEffect(showSearchModal) {
        if (!showSearchModal) {
            delay(150)
            runCatching { rootFocusRequester.requestFocus() }
        }
    }
    // Nothing saved and no other source: stay on the navigation. A connected home server or tracker
    // puts the focus on the source tabs, otherwise it jumps to the first saved item.
    LaunchedEffect(uiState.isLoading, providers.size, watchlistTotal, entryFocusLocked) {
        if (entryFocusLocked || isMobile || uiState.isLoading) return@LaunchedEffect
        when {
            providers.size > 1 -> focusZone = WatchlistFocusZone.PROVIDERS
            watchlistTotal > 0 -> {
                focusedItemIndex = 0
                focusZone = WatchlistFocusZone.CONTENT
            }
            else -> focusZone = WatchlistFocusZone.TOP_BAR
        }
    }
    // A search without any hit is dropped again so the full list is shown instead of an empty page.
    val noSearchHits = activeLibraryState.searchQuery.isNotBlank() &&
        activeLibraryState.items.isEmpty() &&
        !activeLibraryState.isLoading &&
        !activeLibraryState.isLoadingMore
    LaunchedEffect(noSearchHits, activeLibraryState.searchQuery) {
        if (!noSearchHits) return@LaunchedEffect
        searchToastMessage = localizedContext.getString(R.string.library_no_matching_titles)
        watchlistTypeFilter = null
        if (isHomeServerMode) viewModel.setLibrarySearch("") else trackerSearchQuery = ""
    }
    LaunchedEffect(providers.map { it.id }) {
        if (providers.none { it.id == selectedProviderId }) {
            selectedProviderId = WATCHLIST_PROVIDER_ID
            viewModel.selectLibraryProvider(null)
            viewModel.selectSource(WatchlistSourceItem.MyWatchlist.id)
        }
    }
    LaunchedEffect(selectedProviderIndex) { providerFocusIndex = selectedProviderIndex }
    LaunchedEffect(selectedLibraryIndex) { libraryFocusIndex = selectedLibraryIndex }
    // Only a real change of source, sort, search or filter resets the position; the first run after
    // coming back from a details page must keep it.
    val libraryViewKey = "${activeLibraryState.selectedSourceRef}|${activeLibraryState.sort}|${activeLibraryState.searchQuery}|$watchlistTypeFilter"
    var lastLibraryViewKey by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(libraryViewKey) {
        if (lastLibraryViewKey != null && lastLibraryViewKey != libraryViewKey) {
            focusedItemIndex = 0
            libraryGridState.scrollToItem(0)
        }
        lastLibraryViewKey = libraryViewKey
    }
    LaunchedEffect(focusedItemIndex, visibleLibraryItems.size) {
        if (visibleLibraryItems.isNotEmpty()) {
            val safe = focusedItemIndex.coerceIn(0, visibleLibraryItems.lastIndex)
            if (safe != focusedItemIndex) focusedItemIndex = safe
            libraryGridState.bringItemIntoView(safe)
            if (isLibraryMode && safe >= visibleLibraryItems.size - libraryColumns * 2) {
                if (isHomeServerMode) viewModel.loadMoreLibrary() else viewModel.loadMoreActiveSource()
            }
        }
    }
    LaunchedEffect(
        libraryGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index,
        isMobile,
        activeLibraryState.hasMore
    ) {
        val last = libraryGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (isLibraryMode && isMobile && last >= visibleLibraryItems.size - libraryColumns * 2) {
            if (isHomeServerMode) viewModel.loadMoreLibrary() else viewModel.loadMoreActiveSource()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBackgroundDark())
            .focusRequester(rootFocusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (showSearchModal) return@onKeyEvent false
                val effectiveKey = when (event.key) {
                    Key.DirectionLeft -> if (isRtl) Key.DirectionRight else Key.DirectionLeft
                    Key.DirectionRight -> if (isRtl) Key.DirectionLeft else Key.DirectionRight
                    else -> event.key
                }
                if (showSortMenu) {
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent true
                    return@onKeyEvent when (effectiveKey) {
                        Key.Back, Key.Escape -> {
                            showSortMenu = false
                            focusZone = WatchlistFocusZone.FILTERS
                            true
                        }
                        Key.DirectionUp, Key.DirectionLeft -> {
                            sortFocusIndex = (sortFocusIndex - 1).coerceAtLeast(0)
                            true
                        }
                        Key.DirectionDown, Key.DirectionRight -> {
                            sortFocusIndex = (sortFocusIndex + 1).coerceAtMost(sortOptions.lastIndex)
                            true
                        }
                        Key.Enter, Key.DirectionCenter -> {
                            sortOptions.getOrNull(sortFocusIndex)?.second?.let(viewModel::setLibrarySort)
                            showSortMenu = false
                            focusZone = WatchlistFocusZone.FILTERS
                            true
                        }
                        else -> true
                    }
                }
                if (event.type == KeyEventType.KeyDown) {
                    entryFocusLocked = true
                    when (effectiveKey) {
                        Key.Back, Key.Escape -> {
                            if (focusZone == WatchlistFocusZone.TOP_BAR) onBack() else focusZone = WatchlistFocusZone.TOP_BAR
                            true
                        }
                        Key.DirectionLeft -> {
                            when (focusZone) {
                                WatchlistFocusZone.TOP_BAR -> sidebarFocusIndex = (sidebarFocusIndex - 1).coerceAtLeast(0)
                                WatchlistFocusZone.PROVIDERS -> providerFocusIndex = (providerFocusIndex - 1).coerceAtLeast(0)
                                WatchlistFocusZone.LIBRARIES -> libraryFocusIndex = (libraryFocusIndex - 1).coerceAtLeast(0)
                                WatchlistFocusZone.FILTERS -> {
                                    if (filterFocusIndex == 0) {
                                        if (showProviderTabs) {
                                            providerFocusIndex = providers.lastIndex.coerceAtLeast(0)
                                            focusZone = WatchlistFocusZone.PROVIDERS
                                        }
                                    } else {
                                        filterFocusIndex = (filterFocusIndex - 1).coerceAtLeast(0)
                                    }
                                }
                                WatchlistFocusZone.CONTENT -> {
                                    if (focusedItemIndex % libraryColumns > 0) focusedItemIndex--
                                }
                            }
                            true
                        }
                        Key.DirectionRight -> {
                            when (focusZone) {
                                WatchlistFocusZone.TOP_BAR -> sidebarFocusIndex = (sidebarFocusIndex + 1).coerceAtMost(maxSidebarIndex)
                                WatchlistFocusZone.PROVIDERS -> {
                                    if (providerFocusIndex >= providers.lastIndex) {
                                        filterFocusIndex = 0
                                        focusZone = WatchlistFocusZone.FILTERS
                                    } else {
                                        providerFocusIndex = (providerFocusIndex + 1).coerceAtMost(providers.lastIndex)
                                    }
                                }
                                WatchlistFocusZone.LIBRARIES ->
                                    libraryFocusIndex = (libraryFocusIndex + 1).coerceAtMost(providerLibraries.lastIndex.coerceAtLeast(0))
                                WatchlistFocusZone.FILTERS -> filterFocusIndex = (filterFocusIndex + 1).coerceAtMost(filters.lastIndex)
                                WatchlistFocusZone.CONTENT -> {
                                    if (focusedItemIndex < visibleLibraryItems.lastIndex) focusedItemIndex++
                                }
                            }
                            true
                        }
                        Key.DirectionUp -> {
                            when (focusZone) {
                                WatchlistFocusZone.TOP_BAR -> Unit
                                WatchlistFocusZone.PROVIDERS -> focusZone = WatchlistFocusZone.TOP_BAR
                                WatchlistFocusZone.LIBRARIES -> {
                                    focusZone = if (showProviderTabs) WatchlistFocusZone.PROVIDERS else WatchlistFocusZone.FILTERS
                                }
                                WatchlistFocusZone.FILTERS -> focusZone = WatchlistFocusZone.TOP_BAR
                                WatchlistFocusZone.CONTENT -> {
                                    if (focusedItemIndex >= libraryColumns) {
                                        focusedItemIndex -= libraryColumns
                                    } else {
                                        focusZone = if (isLibraryMode && providerLibraries.isNotEmpty()) {
                                            WatchlistFocusZone.LIBRARIES
                                        } else {
                                            WatchlistFocusZone.FILTERS
                                        }
                                    }
                                }
                            }
                            true
                        }
                        Key.DirectionDown -> {
                            when (focusZone) {
                                WatchlistFocusZone.TOP_BAR -> {
                                    if (showProviderTabs) {
                                        focusZone = WatchlistFocusZone.PROVIDERS
                                    } else {
                                        filterFocusIndex = filterFocusIndex.coerceIn(0, filters.lastIndex)
                                        focusZone = WatchlistFocusZone.FILTERS
                                    }
                                }
                                WatchlistFocusZone.PROVIDERS -> {
                                    focusZone = if (isLibraryMode && providerLibraries.isNotEmpty()) WatchlistFocusZone.LIBRARIES else WatchlistFocusZone.CONTENT
                                }
                                WatchlistFocusZone.LIBRARIES -> if (visibleLibraryItems.isNotEmpty()) moveToContent()
                                WatchlistFocusZone.FILTERS -> {
                                    if (isLibraryMode && providerLibraries.isNotEmpty()) {
                                        focusZone = WatchlistFocusZone.LIBRARIES
                                    } else if (visibleLibraryItems.isNotEmpty()) {
                                        moveToContent()
                                    }
                                }
                                WatchlistFocusZone.CONTENT -> {
                                    val next = focusedItemIndex + libraryColumns
                                    if (next < visibleLibraryItems.size) focusedItemIndex = next
                                }
                            }
                            true
                        }
                        Key.Enter, Key.DirectionCenter -> {
                            when (focusZone) {
                                WatchlistFocusZone.TOP_BAR -> {
                                    if (hasProfile && sidebarFocusIndex == 0) {
                                        onSwitchProfile()
                                    } else {
                                        when (topBarFocusedItem(sidebarFocusIndex, hasProfile, hasOfflineDownloads)) {
                                            SidebarItem.SEARCH -> onNavigateToSearch()
                                            SidebarItem.HOME -> onNavigateToHome()
                                            SidebarItem.WATCHLIST -> Unit
                                            SidebarItem.OFFLINE -> onNavigateToOffline()
                                            SidebarItem.TV -> onNavigateToTv()
                                            SidebarItem.SETTINGS -> onNavigateToSettings("")
                                            null -> Unit
                                        }
                                    }
                                }
                                WatchlistFocusZone.PROVIDERS -> activateProvider(providerFocusIndex)
                                WatchlistFocusZone.LIBRARIES -> providerLibraries.getOrNull(libraryFocusIndex)?.let { library ->
                                    if (isHomeServerMode) {
                                        viewModel.selectLibrary(library.sourceRef)
                                    } else {
                                        viewModel.selectSource(library.sourceRef)
                                    }
                                    focusedItemIndex = 0
                                }
                                WatchlistFocusZone.FILTERS -> activateFilter(filterFocusIndex)
                                WatchlistFocusZone.CONTENT -> enterKeyDownTimeMs = SystemClock.elapsedRealtime()
                            }
                            true
                        }
                        else -> false
                    }
                } else if (event.type == KeyEventType.KeyUp && effectiveKey in listOf(Key.Enter, Key.DirectionCenter)) {
                    if (focusZone == WatchlistFocusZone.CONTENT && enterKeyDownTimeMs >= 0L) {
                        val holdMs = SystemClock.elapsedRealtime() - enterKeyDownTimeMs
                        val item = visibleLibraryItems.getOrNull(focusedItemIndex)
                        if (item != null) {
                            if (!isLibraryMode && holdMs >= longPressThresholdMs) viewModel.removeFromWatchlist(item)
                            else onNavigateToDetails(item.mediaType, item.id)
                        }
                        enterKeyDownTimeMs = -1L
                    }
                    true
                } else {
                    false
                }
            }
    ) {
        if (fanartEnabled) {
            WatchlistFanartBackground(url = fanartUrl)
        }
        if (!isMobile) {
            AppTopBar(
                selectedItem = SidebarItem.WATCHLIST,
                isFocused = focusZone == WatchlistFocusZone.TOP_BAR,
                focusedIndex = sidebarFocusIndex,
                profile = currentProfile
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = if (isMobile) 0.dp else AppTopBarHeight - 10.dp)
        ) {
            val headerTitle = if (activeProvider.isWatchlist) {
                stringResource(R.string.watchlist_my_watchlist)
            } else {
                stringResource(R.string.watchlist_provider_library_title, activeProvider.label)
            }
            val countLabel = if (activeLibraryState.items.isEmpty()) {
                null
            } else {
                stringResource(R.string.watchlist_titles_count, activeLibraryState.items.size)
            }
            if (isMobile) {
                LibraryHeader(
                    eyebrow = if (activeProvider.isWatchlist) null else stringResource(R.string.watchlist_eyebrow_library),
                    title = headerTitle,
                    countLabel = countLabel,
                    isMobile = true
                )
            }

            ProviderTabs(
                providers = providers,
                selectedIndex = selectedProviderIndex,
                focusedIndex = if (focusZone == WatchlistFocusZone.PROVIDERS) providerFocusIndex else -1,
                libraryState = activeLibraryState,
                filters = filters,
                selectedTypeFilter = watchlistTypeFilter,
                focusedFilterIndex = if (focusZone == WatchlistFocusZone.FILTERS) filterFocusIndex else -1,
                showLibraryControls = true,
                showProviders = showProviderTabs,
                isMobile = isMobile,
                countLabel = countLabel,
                onSelect = ::activateProvider,
                onFilterSelect = { index ->
                    filterFocusIndex = index
                    activateFilter(index)
                }
            )

            if (!isMobile) {
                val heroItem = visibleLibraryItems.getOrNull(focusedItemIndex.coerceAtLeast(0))
                LibraryHero(
                    item = heroItem,
                    logoUrl = heroItem?.let { logoUrls[watchlistLogoKey(it)] },
                    label = headerTitle
                )
            }

            HomeLibraryContent(
                state = activeLibraryState,
                logoUrls = logoUrls,
                libraries = providerLibraries,
                selectedLibraryIndex = selectedLibraryIndex,
                focusedLibraryIndex = if (focusZone == WatchlistFocusZone.LIBRARIES) libraryFocusIndex else -1,
                focusedItemIndex = if (focusZone == WatchlistFocusZone.CONTENT) focusedItemIndex else -1,
                gridState = libraryGridState,
                columns = libraryColumns,
                cardWidth = libraryCardWidth,
                isLandscape = !usePosterCards,
                isMobile = isMobile,
                emptyTitle = if (isLibraryMode) null else stringResource(R.string.empty_watchlist),
                emptySubtitle = if (isLibraryMode) null else stringResource(R.string.add_later),
                onLibrarySelect = { index, library ->
                    libraryFocusIndex = index
                    if (isHomeServerMode) {
                        viewModel.selectLibrary(library.sourceRef)
                    } else {
                        viewModel.selectSource(library.sourceRef)
                    }
                    focusedItemIndex = 0
                },
                onItemFocused = { focusedItemIndex = it },
                onItemVisible = viewModel::ensureLogo,
                onItemClick = { onNavigateToDetails(it.mediaType, it.id) },
                onItemLongPress = { item ->
                    contextMenuItem = item
                    contextMenuCanRemoveWatchlist = !isLibraryMode
                },
                onLoadMore = {
                    if (isHomeServerMode) {
                        viewModel.loadMoreLibrary()
                    } else if (isLibraryMode) {
                        viewModel.loadMoreActiveSource()
                    }
                }
            )
        }

        contextMenuItem?.let { item ->
            ContextMenu(
                isVisible = true,
                title = item.title,
                subtitle = item.year.takeIf { it.isNotBlank() } ?: item.releaseDate,
                actions = buildList {
                    add(ContextActions.viewDetails)
                    if (contextMenuCanRemoveWatchlist) add(ContextActions.removeWatchlist)
                },
                onAction = { action ->
                    when (action.id) {
                        "view_details" -> onNavigateToDetails(item.mediaType, item.id)
                        "remove_watchlist" -> viewModel.removeFromWatchlist(item)
                    }
                    contextMenuItem = null
                },
                onDismiss = { contextMenuItem = null }
            )
        }

        uiState.toastMessage?.let { message ->
            Toast(
                message = message,
                type = when (uiState.toastType) {
                    ToastType.SUCCESS -> ComponentToastType.SUCCESS
                    ToastType.ERROR -> ComponentToastType.ERROR
                    ToastType.INFO -> ComponentToastType.INFO
                },
                isVisible = true,
                onDismiss = viewModel::dismissToast
            )
        }

        searchToastMessage?.let { message ->
            Toast(
                message = message,
                type = ComponentToastType.INFO,
                isVisible = true,
                onDismiss = { searchToastMessage = null }
            )
        }

        TextInputModal(
            isVisible = showSearchModal,
            title = tr("Search library"),
            hint = tr("Movie or series title"),
            initialValue = activeLibraryState.searchQuery,
            onConfirm = {
                showSearchModal = false
                if (isHomeServerMode) {
                    viewModel.setLibrarySearch(it.trim())
                } else {
                    trackerSearchQuery = it.trim()
                }
                focusZone = WatchlistFocusZone.FILTERS
            },
            onCancel = {
                showSearchModal = false
                focusZone = WatchlistFocusZone.FILTERS
            }
        )

        if (showSortMenu) {
            SortSelectionOverlay(
                options = sortOptions,
                selectedSort = activeLibraryState.sort,
                focusedIndex = sortFocusIndex,
                isMobile = isMobile,
                onFocus = { sortFocusIndex = it },
                onSelect = { sort ->
                    viewModel.setLibrarySort(sort)
                    showSortMenu = false
                    focusZone = WatchlistFocusZone.FILTERS
                },
                onDismiss = {
                    showSortMenu = false
                    focusZone = WatchlistFocusZone.FILTERS
                }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ProviderTabs(
    providers: List<LibraryProviderOption>,
    selectedIndex: Int,
    focusedIndex: Int,
    libraryState: HomeLibraryUiState,
    filters: List<LibraryFilter>,
    selectedTypeFilter: MediaType?,
    focusedFilterIndex: Int,
    showLibraryControls: Boolean,
    showProviders: Boolean,
    isMobile: Boolean,
    countLabel: String? = null,
    onSelect: (Int) -> Unit,
    onFilterSelect: (Int) -> Unit
) {
    val uiAccent = resolveAccentColor(fallback = Pink)
    val tabListState = rememberLazyListState()
    val focusedTabIndex = when {
        focusedIndex >= 0 -> focusedIndex
        showLibraryControls && focusedFilterIndex >= 0 -> (if (showProviders) providers.size else 0) + focusedFilterIndex
        else -> -1
    }
    LaunchedEffect(focusedTabIndex) {
        if (focusedTabIndex >= 0) {
            tabListState.animateScrollToItem(focusedTabIndex)
        }
    }
    if (!isMobile) {
        // TV: tabs on the left, count and controls (type, sort, search, refresh) on the right.
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                state = tabListState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showProviders) itemsIndexed(providers, key = { _, provider -> provider.id }) { index, provider ->
                    LibraryTextTab(
                        label = provider.label,
                        selected = index == selectedIndex,
                        focused = index == focusedIndex,
                        accent = uiAccent
                    )
                }
            }
            if (countLabel != null) {
                Text(
                    text = countLabel,
                    style = ArflixTypography.caption.copy(fontSize = 12.sp),
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
            if (showLibraryControls) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    filters.forEachIndexed { index, filter ->
                        LibraryFilterControl(
                            state = libraryState,
                            filter = filter,
                            index = index,
                            selectedTypeFilter = selectedTypeFilter,
                            focusedFilterIndex = focusedFilterIndex,
                            isMobile = false,
                            onSelect = { onFilterSelect(index) }
                        )
                    }
                }
            }
        }
        return
    }
    LazyRow(
        state = tabListState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showProviders) itemsIndexed(providers, key = { _, provider -> provider.id }) { index, provider ->
            SelectablePill(
                label = provider.label,
                selected = index == selectedIndex,
                focused = index == focusedIndex,
                accent = uiAccent,
                modifier = Modifier.clickable { onSelect(index) },
                leading = if (provider.isWatchlist) null else uiAccent,
                compact = true
            )
        }
        if (showLibraryControls) {
            itemsIndexed(filters, key = { index, filter -> "library-control-$index-${filter.label}" }) { index, filter ->
                LibraryFilterControl(
                    state = libraryState,
                    filter = filter,
                    index = index,
                    selectedTypeFilter = selectedTypeFilter,
                    focusedFilterIndex = focusedFilterIndex,
                    isMobile = isMobile,
                    onSelect = { onFilterSelect(index) }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ColumnScope.HomeLibraryContent(
    state: HomeLibraryUiState,
    logoUrls: Map<String, String>,
    libraries: List<HomeServerCatalogCandidate>,
    selectedLibraryIndex: Int,
    focusedLibraryIndex: Int,
    focusedItemIndex: Int,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    columns: Int,
    cardWidth: Dp,
    isLandscape: Boolean,
    isMobile: Boolean,
    emptyTitle: String? = null,
    emptySubtitle: String? = null,
    onLibrarySelect: (Int, HomeServerCatalogCandidate) -> Unit,
    onItemFocused: (Int) -> Unit,
    onItemVisible: (MediaItem) -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemLongPress: (MediaItem) -> Unit,
    onLoadMore: () -> Unit
) {
    if (isMobile && libraries.isNotEmpty()) {
        MobileLibrarySelector(
            libraries = libraries,
            selectedIndex = selectedLibraryIndex,
            onSelect = onLibrarySelect
        )
    }

    if (isMobile) {
        LibraryResults(
            state = state,
            logoUrls = logoUrls,
            focusedItemIndex = focusedItemIndex,
            gridState = gridState,
            columns = columns,
            cardWidth = cardWidth,
            isLandscape = isLandscape,
            isMobile = true,
            emptyTitle = emptyTitle,
            emptySubtitle = emptySubtitle,
            onItemFocused = onItemFocused,
            onItemVisible = onItemVisible,
            onItemClick = onItemClick,
            onItemLongPress = onItemLongPress,
            onLoadMore = onLoadMore
        )
    } else {
        // Sources are a chip row above the grid, so the grid gets the full width.
        if (libraries.isNotEmpty()) {
            LibraryChipRow(
                libraries = libraries,
                selectedIndex = selectedLibraryIndex,
                focusedIndex = focusedLibraryIndex
            )
        }
        LibraryResults(
            state = state,
            logoUrls = logoUrls,
            focusedItemIndex = focusedItemIndex,
            gridState = gridState,
            columns = columns,
            cardWidth = cardWidth,
            isLandscape = isLandscape,
            isMobile = false,
            emptyTitle = emptyTitle,
            emptySubtitle = emptySubtitle,
            onItemFocused = onItemFocused,
            onItemVisible = onItemVisible,
            onItemClick = onItemClick,
            onItemLongPress = onItemLongPress,
            onLoadMore = onLoadMore
        )
    }
}

@Composable
private fun MobileLibrarySelector(
    libraries: List<HomeServerCatalogCandidate>,
    selectedIndex: Int,
    onSelect: (Int, HomeServerCatalogCandidate) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val uiAccent = resolveAccentColor(fallback = Pink)
    val selected = libraries.getOrNull(selectedIndex) ?: libraries.first()
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(uiAccent.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                .border(1.dp, uiAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .clickable { expanded = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(uiAccent, RoundedCornerShape(2.dp))
            )
            Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
                Text(
                    text = selected.collectionName.ifBlank { selected.title },
                    style = ArflixTypography.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = selected.serverName,
                    style = ArflixTypography.caption.copy(fontSize = 10.sp),
                    color = uiAccent.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = tr("Choose library"), tint = uiAccent)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(Color(0xFF151719))
                .border(1.dp, uiAccent.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                .width(280.dp)
        ) {
            libraries.forEachIndexed { index, library ->
                DropdownMenuItem(
                    modifier = if (index == selectedIndex) {
                        Modifier.background(uiAccent.copy(alpha = 0.14f))
                    } else {
                        Modifier
                    },
                    text = {
                        Text(
                            text = library.collectionName.ifBlank { library.title },
                            color = if (index == selectedIndex) uiAccent else Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(index, library)
                    },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(
                                    if (index == selectedIndex) uiAccent else Color.White.copy(alpha = 0.7f),
                                    RoundedCornerShape(2.dp)
                                )
                        )
                    }
                )
            }
        }
    }
}

/** Sources of the open section as one scrolling chip row above the grid. */
@Composable
private fun LibraryChipRow(
    libraries: List<HomeServerCatalogCandidate>,
    selectedIndex: Int,
    focusedIndex: Int
) {
    val uiAccent = resolveAccentColor(fallback = Pink)
    val listState = rememberLazyListState()
    LaunchedEffect(focusedIndex, libraries.size) {
        if (libraries.isNotEmpty() && focusedIndex in libraries.indices) {
            listState.animateScrollToItem(focusedIndex)
        }
    }
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(libraries, key = { _, item -> item.sourceRef }) { index, library ->
            SelectablePill(
                label = library.collectionName.ifBlank { library.title },
                selected = index == selectedIndex,
                focused = index == focusedIndex,
                accent = uiAccent,
                compact = true,
                icon = if (library.collectionType.lowercase().let { "movie" in it || "film" in it }) {
                    Icons.Outlined.Movie
                } else {
                    Icons.Outlined.Tv
                }
            )
        }
    }
}

@Composable
private fun LibraryFilterControl(
    state: HomeLibraryUiState,
    filter: LibraryFilter,
    index: Int,
    selectedTypeFilter: MediaType?,
    focusedFilterIndex: Int,
    isMobile: Boolean,
    onSelect: () -> Unit
) {
    val uiAccent = resolveAccentColor(fallback = Pink)
    val selected = when {
        filter.isType -> filter.mediaType == selectedTypeFilter
        filter.isSort -> true
        filter.isSearch -> state.searchQuery.isNotBlank()
        else -> false
    }
    val label = when {
        filter.isSort -> when (state.sort) {
            HomeServerLibrarySort.RECENTLY_ADDED -> tr("Recently added")
            HomeServerLibrarySort.RATING -> tr("Highest rated")
            HomeServerLibrarySort.TITLE -> tr("Title A-Z")
        }
        filter.isSearch && state.searchQuery.isNotBlank() -> state.searchQuery
        else -> filter.label
    }
    SelectablePill(
        label = label,
        selected = selected,
        focused = index == focusedFilterIndex,
        accent = uiAccent,
        compact = true,
        iconOnly = filter.iconOnly,
        spinning = filter.isRefresh && state.isLoading,
        icon = when {
            filter.isSort -> Icons.AutoMirrored.Outlined.Sort
            filter.isSearch -> Icons.Outlined.Search
            filter.isRefresh -> Icons.Outlined.Refresh
            else -> null
        },
        modifier = Modifier.clickable(enabled = isMobile) { onSelect() }
    )
}

@Composable
private fun SortSelectionOverlay(
    options: List<Pair<String, HomeServerLibrarySort>>,
    selectedSort: HomeServerLibrarySort,
    focusedIndex: Int,
    isMobile: Boolean,
    onFocus: (Int) -> Unit,
    onSelect: (HomeServerLibrarySort) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = resolveAccentColor(fallback = Pink)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(enabled = isMobile) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(if (isMobile) 304.dp else 330.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(LiveColors.PanelRaised)
                .border(1.5.dp, accent.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
                .clickable(enabled = isMobile) { }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = tr("Sort library"),
                style = ArflixTypography.sectionTitle.copy(fontSize = 18.sp),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 7.dp)
            )
            options.forEachIndexed { index, (label, sort) ->
                val focused = index == focusedIndex
                val selected = sort == selectedSort
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .background(
                            when {
                                selected -> accent.copy(alpha = if (focused) 0.22f else 0.14f)
                                focused -> LiveColors.Panel
                                else -> LiveColors.PanelDeep
                            },
                            RoundedCornerShape(10.dp)
                        )
                        .border(
                            if (focused) 2.dp else 1.dp,
                            if (focused) accent else LiveColors.Divider,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable(enabled = isMobile) {
                            onFocus(index)
                            onSelect(sort)
                        }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = ArflixTypography.body.copy(fontSize = 14.sp),
                        color = Color.White.copy(alpha = if (focused || selected) 1f else 0.7f),
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = tr("Selected"),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.LibraryResults(
    state: HomeLibraryUiState,
    logoUrls: Map<String, String>,
    focusedItemIndex: Int,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    columns: Int,
    cardWidth: Dp,
    isLandscape: Boolean,
    isMobile: Boolean,
    emptyTitle: String? = null,
    emptySubtitle: String? = null,
    onItemFocused: (Int) -> Unit,
    onItemVisible: (MediaItem) -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemLongPress: (MediaItem) -> Unit,
    onLoadMore: () -> Unit
) {
    when {
        state.isLoading && state.items.isEmpty() -> CenteredLoading()
        state.error != null && state.items.isEmpty() -> LibraryMessage(
            title = stringResource(R.string.library_unavailable),
            subtitle = state.error
        )
        state.items.isEmpty() -> LibraryMessage(
            title = if (state.searchQuery.isBlank()) emptyTitle ?: stringResource(R.string.library_empty) else stringResource(R.string.library_no_matching_titles),
            subtitle = if (state.searchQuery.isBlank()) emptySubtitle ?: stringResource(R.string.library_choose_another) else stringResource(R.string.library_try_different_search)
        )
        else -> {
            val contentAlpha by animateFloatAsState(
                targetValue = if (state.isLoading) 0.56f else 1f,
                animationSpec = tween(durationMillis = 140),
                label = "library-content-alpha"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = contentAlpha },
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        top = 8.dp,
                        bottom = 32.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(15.dp),
                    userScrollEnabled = isMobile && !state.isLoading
                ) {
                    gridItemsIndexed(
                        items = state.items,
                        key = { index, item -> watchlistItemKey(item, index) },
                        contentType = { _, item -> "library-${item.mediaType}" }
                    ) { index, item ->
                        LaunchedEffect(watchlistLogoKey(item)) {
                            onItemVisible(item)
                        }
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.TopStart
                        ) {
                            MediaCard(
                                item = item,
                                width = cardWidth,
                                isLandscape = isLandscape,
                                logoImageUrl = logoUrls[watchlistLogoKey(item)],
                                showTitle = true,
                                titleMaxLines = 1,
                                marqueeTitleOnFocus = true,
                                isFocusedOverride = index == focusedItemIndex,
                                enableSystemFocus = false,
                                onFocused = { onItemFocused(index) },
                                onClick = { onItemClick(item) },
                                onLongClick = { onItemLongPress(item) }
                            )
                        }
                    }
                    if (state.isLoadingMore) {
                        item(key = "library-loading-more", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                LoadingIndicator(color = resolveAccentColor(fallback = Pink), size = 34.dp)
                            }
                        }
                    }
                }
                if (state.isLoading) {
                    Box(
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 34.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingIndicator(color = resolveAccentColor(fallback = Pink), size = 25.dp)
                    }
                }
            }
            LaunchedEffect(gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index) {
                val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                if (last >= state.items.size - columns * 2) onLoadMore()
            }
        }
    }
}

/** TV spotlight of the open title over the page's fanart: logo, facts and a short overview. */
@Composable
private fun LibraryHero(
    item: MediaItem?,
    logoUrl: String?,
    label: String
) {
    val accent = resolveAccentColor(fallback = Pink)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp)
            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Text(
            text = label.uppercase(),
            style = ArflixTypography.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = accent,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        if (item == null) return@Column
        key(item.mediaType, item.id) {
            var logoFailed by remember(logoUrl) { mutableStateOf(false) }
            Box(modifier = Modifier.height(48.dp).fillMaxWidth(0.5f), contentAlignment = Alignment.CenterStart) {
                if (!logoUrl.isNullOrBlank() && !logoFailed) {
                    AsyncImage(
                        model = logoUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        onError = { logoFailed = true },
                        modifier = Modifier.height(48.dp).widthIn(max = 280.dp)
                    )
                } else {
                    Text(
                        text = item.title.uppercase(),
                        style = ArflixTypography.heroTitle.copy(fontSize = 26.sp, fontWeight = FontWeight.Black),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            val typeLabel = stringResource(if (item.mediaType == MediaType.MOVIE) R.string.movie else R.string.series)
            val facts = listOfNotNull(
                item.year.takeIf { it.isNotBlank() },
                typeLabel,
                item.duration.takeIf { it.isNotBlank() },
                item.certification?.takeIf { it.isNotBlank() },
                item.imdbRating.takeIf { it.isNotBlank() }?.let { "IMDb $it" }
            )
            Text(
                text = facts.joinToString("  ·  "),
                style = ArflixTypography.caption.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                modifier = Modifier.padding(top = 8.dp)
            )
            if (item.overview.isNotBlank()) {
                Text(
                    text = item.overview,
                    style = ArflixTypography.body.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(0.55f).padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun LibraryHeader(
    eyebrow: String?,
    title: String,
    countLabel: String?,
    isMobile: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = if (isMobile) 16.dp else 4.dp, bottom = if (isMobile) 10.dp else 6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (eyebrow != null) {
                Text(
                    text = eyebrow.uppercase(),
                    style = ArflixTypography.caption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = resolveAccentColor(fallback = Pink)
                )
            }
            Text(
                text = title,
                style = ArflixTypography.heroTitle.copy(fontSize = if (isMobile) 26.sp else 24.sp),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (countLabel != null) {
            Text(
                text = countLabel,
                style = ArflixTypography.caption.copy(fontSize = 12.sp),
                color = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
            )
        }
    }
}

/** TV section tab: plain text, an accent bar marks the open section, the accent fill marks the focus. */
@Composable
private fun LibraryTextTab(
    label: String,
    selected: Boolean,
    focused: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ink = when {
        focused -> if (accent.luminance() > 0.4f) Color.Black else Color.White
        selected -> Color.White
        else -> Color.White.copy(alpha = 0.6f)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) accent else Color.Transparent)
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = ink,
            fontSize = 17.sp,
            maxLines = 1,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium
        )
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .width(20.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(if (selected && !focused) accent else Color.Transparent)
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    focused: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    leading: Color? = null,
    compact: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconOnly: Boolean = false,
    spinning: Boolean = false
) {
    val shape = RoundedCornerShape(percent = 50)
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.018f else 1f,
        animationSpec = tween(durationMillis = 110),
        label = "pill-focus-scale"
    )
    val background = when {
        selected -> accent.copy(alpha = if (focused) 0.22f else 0.14f)
        focused -> accent.copy(alpha = 0.10f)
        else -> Color.White.copy(alpha = 0.045f)
    }
    val foreground = if (selected || focused) Color.White else Color.White.copy(alpha = 0.66f)
    Row(
        modifier = modifier
            .height(if (compact) 34.dp else 40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(background, shape)
            .border(
                width = if (focused) 2.dp else if (selected) 1.dp else 0.5.dp,
                color = when {
                    focused -> accent
                    selected -> accent.copy(alpha = 0.62f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
                shape = shape
            )
            .padding(horizontal = if (iconOnly) 9.dp else if (compact) 12.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (leading != null) {
            Box(modifier = Modifier.size(7.dp).background(leading, RoundedCornerShape(percent = 50)))
        }
        if (icon != null) {
            val rotation = if (spinning) {
                rememberInfiniteTransition(label = "pill-spin").animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
                    label = "pill-spin-angle"
                ).value
            } else {
                0f
            }
            Icon(
                icon,
                contentDescription = if (iconOnly) label else null,
                tint = if (spinning) accent else foreground,
                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = rotation }
            )
        }
        if (!iconOnly) {
            Text(
                text = label,
                color = foreground,
                fontSize = if (compact) 13.sp else 14.sp,
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CenteredLoading() {
    Box(modifier = Modifier.fillMaxWidth().fillMaxSize(), contentAlignment = Alignment.Center) {
        LoadingIndicator(color = resolveAccentColor(fallback = Pink), size = 56.dp)
    }
}

/**
 * Scrolls only when the focused item is not fully visible, and only by the missing distance.
 */
private suspend fun androidx.compose.foundation.lazy.grid.LazyGridState.bringItemIntoView(index: Int) {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        animateScrollToItem(index)
        return
    }
    val start = info.viewportStartOffset + info.beforeContentPadding
    val end = info.viewportEndOffset - info.afterContentPadding
    val top = item.offset.y
    val bottom = top + item.size.height
    val delta = when {
        top < start -> top - start
        bottom > end -> bottom - end
        else -> 0
    }
    if (delta != 0) animateScrollBy(delta.toFloat(), tween(durationMillis = 140, easing = LinearOutSlowInEasing))
}

@Composable
private fun WatchlistFanartBackground(url: String?) {
    val base = appBackgroundDark()
    // Wait for the D-pad to rest so fast scrolling does not decode a full-screen image per step.
    val shownUrl by produceState<String?>(initialValue = url, url) {
        if (url == null) {
            value = null
        } else {
            delay(280)
            value = url
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(targetState = shownUrl, animationSpec = tween(durationMillis = 350), label = "watchlist-fanart") { target ->
            if (target != null) {
                AsyncImage(
                    model = target,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }
                )
            }
        }
        // Keep the top bar, tabs and card text readable on top of the artwork.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(base.copy(alpha = 0.78f), base.copy(alpha = 0.55f), base.copy(alpha = 0.92f))
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(base.copy(alpha = 0.7f), Color.Transparent)
                    )
                )
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun LibraryMessage(title: String, subtitle: String) {
    EmptyContentState(
        title = title,
        subtitle = subtitle,
        icon = Icons.Outlined.Bookmark,
    )
}
