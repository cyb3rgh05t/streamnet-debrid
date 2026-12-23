package com.arflix.tv.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.arflix.tv.data.model.Category
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.model.Profile
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.ui.screens.details.DetailsScreen
import com.arflix.tv.ui.screens.home.HomeScreen
import com.arflix.tv.ui.screens.login.LoginScreen
import com.arflix.tv.ui.screens.offline.OfflineDownloadsScreen
import com.arflix.tv.ui.screens.player.PlayerScreen
import com.arflix.tv.ui.screens.collections.CollectionDetailsScreen
import com.arflix.tv.ui.screens.search.SearchScreen
import com.arflix.tv.ui.screens.settings.CloudConnectScreen
import com.arflix.tv.ui.screens.settings.SettingsScreen
import com.arflix.tv.ui.screens.settings.telegram.TelegramSettingsScreen
import com.arflix.tv.ui.screens.tv.live.LiveTvScreen
import com.arflix.tv.ui.screens.watchlist.WatchlistScreen
import com.arflix.tv.ui.screens.profile.ProfileSelectionScreen
import com.arflix.tv.util.LocalDeviceType

/**
 * Navigation destinations
 */
sealed class Screen(val route: String) {
    data object Login : Screen("login")
    data object CloudConnect : Screen("cloud_connect")
    data object Home : Screen("home")
    data object Search : Screen("search")
    data object Watchlist : Screen("watchlist")
    data object Offline : Screen("offline")
    data object CollectionDetails : Screen("collections/{catalogId}") {
        fun createRoute(catalogId: String): String {
            return "collections/${android.net.Uri.encode(catalogId)}"
        }
    }
    data object Tv : Screen("tv?channelId={channelId}&streamUrl={streamUrl}") {
        fun createRoute(channelId: String? = null, streamUrl: String? = null): String {
            if (channelId == null) return "tv"
            val enc = java.net.URLEncoder.encode(channelId, "UTF-8")
            val streamEnc = streamUrl?.let { java.net.URLEncoder.encode(it, "UTF-8") }
            return if (streamEnc != null) "tv?channelId=$enc&streamUrl=$streamEnc" else "tv?channelId=$enc"
        }
    }
    data object Settings : Screen("settings") {
        fun createRoute(
            autoCloudAuth: Boolean = false,
            initialSection: String? = null,
            openStreamNetTv: Boolean = false,
        ): String {
            val base = "settings"
            val params = mutableListOf<String>()
            if (autoCloudAuth) params.add("autoCloudAuth=true")
            initialSection?.let { params.add("initialSection=$it") }
            if (openStreamNetTv) params.add("openStreamNetTv=true")
            return if (params.isNotEmpty()) "$base?${params.joinToString("&")}" else base
        }
    }
    data object TelegramSettings : Screen("telegram_settings")
    data object UsenetSettings : Screen("usenet_settings")
    data object ProfileSelection : Screen("profile_selection")

    data object Details : Screen("details/{mediaType}/{mediaId}?initialSeason={initialSeason}&initialEpisode={initialEpisode}") {
        fun createRoute(
            mediaType: MediaType,
            mediaId: Int,
            initialSeason: Int? = null,
            initialEpisode: Int? = null
        ): String {
            val base = "details/${mediaType.name.lowercase()}/$mediaId"
            val params = mutableListOf<String>()
            initialSeason?.let { params.add("initialSeason=$it") }
            initialEpisode?.let { params.add("initialEpisode=$it") }
            return if (params.isNotEmpty()) "$base?${params.joinToString("&")}" else base
        }
    }

    data object Player : Screen("player/{mediaType}/{mediaId}?seasonNumber={seasonNumber}&episodeNumber={episodeNumber}&tmdbSeasonNumber={tmdbSeasonNumber}&tmdbEpisodeNumber={tmdbEpisodeNumber}&kitsuId={kitsuId}&kitsuEpisodeNumber={kitsuEpisodeNumber}&imdbId={imdbId}&streamUrl={streamUrl}&preferredAddonId={preferredAddonId}&preferredSourceName={preferredSourceName}&preferredBingeGroup={preferredBingeGroup}&startPositionMs={startPositionMs}&isLiveStream={isLiveStream}&offlineDownloadId={offlineDownloadId}") {
        fun createRoute(
            mediaType: MediaType,
            mediaId: Int,
            seasonNumber: Int? = null,
            episodeNumber: Int? = null,
            tmdbSeasonNumber: Int? = seasonNumber,
            tmdbEpisodeNumber: Int? = episodeNumber,
            kitsuId: Int? = null,
            kitsuEpisodeNumber: Int? = null,
            imdbId: String? = null,
            streamUrl: String? = null,
            preferredAddonId: String? = null,
            preferredSourceName: String? = null,
            preferredBingeGroup: String? = null,
            startPositionMs: Long? = null,
            isLiveStream: Boolean = false,
            offlineDownloadId: String? = null
        ): String {
            val base = "player/${mediaType.name.lowercase()}/$mediaId"
            val params = mutableListOf<String>()
            seasonNumber?.let { params.add("seasonNumber=$it") }
            episodeNumber?.let { params.add("episodeNumber=$it") }
            tmdbSeasonNumber?.let { params.add("tmdbSeasonNumber=$it") }
            tmdbEpisodeNumber?.let { params.add("tmdbEpisodeNumber=$it") }
            kitsuId?.let { params.add("kitsuId=$it") }
            kitsuEpisodeNumber?.let { params.add("kitsuEpisodeNumber=$it") }
            imdbId?.let { params.add("imdbId=${java.net.URLEncoder.encode(it, "UTF-8")}") }
            streamUrl?.let { params.add("streamUrl=${java.net.URLEncoder.encode(it, "UTF-8")}") }
            preferredAddonId?.let { params.add("preferredAddonId=${java.net.URLEncoder.encode(it, "UTF-8")}") }
            preferredSourceName?.let { params.add("preferredSourceName=${java.net.URLEncoder.encode(it, "UTF-8")}") }
            preferredBingeGroup?.let { params.add("preferredBingeGroup=${java.net.URLEncoder.encode(it, "UTF-8")}") }
            startPositionMs?.let { params.add("startPositionMs=$it") }
            if (isLiveStream) params.add("isLiveStream=true")
            offlineDownloadId?.let { params.add("offlineDownloadId=${java.net.URLEncoder.encode(it, "UTF-8")}") }
            return if (params.isNotEmpty()) "$base?${params.joinToString("&")}" else base
        }
    }
}

internal fun resolveStartDestination(
    isCloudConnected: Boolean,
    cloudConnectDismissed: Boolean,
    skipProfileSelection: Boolean,
    hasActiveProfile: Boolean,
    // No connection at launch and titles saved on the device: go straight to them instead of a Home
    // that cannot load. A PIN-locked profile still asks for its PIN first, so it is not skipped.
    offlineLaunch: Boolean = false,
    activeProfileLocked: Boolean = false,
): String = when {
    offlineLaunch && hasActiveProfile && !activeProfileLocked -> Screen.Offline.route
    !isCloudConnected && !cloudConnectDismissed -> Screen.CloudConnect.route
    skipProfileSelection && hasActiveProfile -> Screen.Home.route
    else -> Screen.ProfileSelection.route
}

/**
 * Without any IPTV source Home has nothing to build from, so the first profile selection opens the TV
 * settings once instead of an empty Home. With a cloud account [cloudSettled] must be true: the cloud
 * state was read, so a playlist restored from a backup or another device is already counted in
 * [hasIptvSource]; if the cloud could not be read the prompt stays silent.
 */
internal fun shouldPromptTvSetup(
    hasIptvSource: Boolean,
    alreadyPrompted: Boolean,
    cloudSettled: Boolean = true,
): Boolean = !hasIptvSource && !alreadyPrompted && cloudSettled

internal fun NavHostController.navigateToProfileSelection() {
    navigate(Screen.ProfileSelection.route) {
        popUpTo(graph.id) { inclusive = false }
        launchSingleTop = true
    }
}

/**
 * Main navigation graph
 */
@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    startDestination: String = Screen.Login.route,
    preloadedCategories: List<Category> = emptyList(),
    preloadedHeroItem: MediaItem? = null,
    preloadedHeroLogoUrl: String? = null,
    preloadedLogoCache: Map<String, String> = emptyMap(),
    preloadedTrendingBackdropUrls: List<String> = emptyList(),
    preloadedTrendingPosterUrls: List<String> = emptyList(),
    currentProfile: Profile? = null,
    isCloudConnected: Boolean = false,
    onSwitchProfile: () -> Unit = {},
    onCloudConnectSkipped: () -> Unit = {},
    resolveProfileSetupRoute: suspend () -> String? = { null },
    onTvFullscreenChanged: (Boolean) -> Unit = {},
    onExitApp: () -> Unit = {}
) {
    val navigationScope = androidx.compose.runtime.rememberCoroutineScope()
    val navigateTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(Screen.Home.route) { saveState = true }
            launchSingleTop = true
            // A restored Live TV entry would keep its old channel and ignore the one that was just chosen.
            restoreState = !route.startsWith("tv?channelId=")
        }
    }

    val navigateHome: () -> Unit = {
        if (!navController.popBackStack(Screen.Home.route, inclusive = false)) {
            navController.navigate(Screen.Home.route) {
                popUpTo(Screen.Home.route) { inclusive = true; saveState = false }
                launchSingleTop = true
                restoreState = false
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        // Premium screen transitions — subtle fade + slight depth push.
        // Netflix TV uses ~250ms fade; this is tuned for Android TV's 60fps.
        // Pure crossfade — no horizontal slides (those feel mobile, not TV).
        // Netflix TV uses ~250ms crossfade for all screen transitions.
        enterTransition = { fadeIn(androidx.compose.animation.core.tween(250)) },
        exitTransition = { fadeOut(androidx.compose.animation.core.tween(200)) },
        popEnterTransition = { fadeIn(androidx.compose.animation.core.tween(250)) },
        popExitTransition = { fadeOut(androidx.compose.animation.core.tween(200)) }
    ) {
        // Login screen
        composable(Screen.Login.route) {
            LoginScreen(
                onLoginSuccess = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                }
            )
        }

        // Cloud sign-in page shown before the profile selection while no cloud account is connected
        composable(Screen.CloudConnect.route) {
            CloudConnectScreen(
                backdropUrls = preloadedTrendingBackdropUrls,
                posterUrls = preloadedTrendingPosterUrls,
                onConnected = { navController.navigateToProfileSelection() },
                onSkip = {
                    onCloudConnectSkipped()
                    navController.navigateToProfileSelection()
                }
            )
        }

        // Home screen
        composable(Screen.Home.route) {
            HomeScreen(
                preloadedCategories = preloadedCategories,
                preloadedHeroItem = preloadedHeroItem,
                preloadedHeroLogoUrl = preloadedHeroLogoUrl,
                preloadedLogoCache = preloadedLogoCache,
                currentProfile = currentProfile,
                onNavigateToDetails = { mediaType, mediaId, initialSeason, initialEpisode ->
                    navController.navigate(Screen.Details.createRoute(mediaType, mediaId, initialSeason, initialEpisode))
                },
                onNavigateToCollection = { catalogId ->
                    navController.navigate(Screen.CollectionDetails.createRoute(catalogId))
                },
                onNavigateToSearch = {
                    navigateTopLevel(Screen.Search.route)
                },
                onNavigateToWatchlist = {
                    navigateTopLevel(Screen.Watchlist.route)
                },
                onNavigateToOffline = {
                    navigateTopLevel(Screen.Offline.route)
                },
                onNavigateToTv = { channelId, streamUrl ->
                    navigateTopLevel(Screen.Tv.createRoute(channelId, streamUrl))
                },
                onNavigateToPlayer = { mediaType, mediaId, streamUrl, preferredAddonId, preferredSourceName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            mediaType = mediaType,
                            mediaId = mediaId,
                            streamUrl = streamUrl,
                            preferredAddonId = preferredAddonId,
                            preferredSourceName = preferredSourceName,
                            isLiveStream = true
                        )
                    )
                },
                onNavigateToSettings = {
                    navigateTopLevel(Screen.Settings.route)
                },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onExitApp = onExitApp
            )
        }

        // Search screen
        composable(Screen.Search.route) {
            SearchScreen(
                currentProfile = currentProfile,
                onNavigateToDetails = { mediaType, mediaId ->
                    navController.navigate(Screen.Details.createRoute(mediaType, mediaId))
                },
                onNavigateToHome = { navigateHome() },
                onNavigateToWatchlist = { navigateTopLevel(Screen.Watchlist.route) },
                onNavigateToOffline = { navigateTopLevel(Screen.Offline.route) },
                onNavigateToTv = { navigateTopLevel(Screen.Tv.createRoute()) },
                onNavigateToSettings = { navigateTopLevel(Screen.Settings.route) },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onBack = { navigateHome() }
            )
        }

        // Watchlist screen
        composable(Screen.Watchlist.route) {
            WatchlistScreen(
                currentProfile = currentProfile,
                onNavigateToDetails = { mediaType, mediaId ->
                    navController.navigate(Screen.Details.createRoute(mediaType, mediaId))
                },
                onNavigateToHome = { navigateHome() },
                onNavigateToSearch = { navigateTopLevel(Screen.Search.route) },
                onNavigateToOffline = { navigateTopLevel(Screen.Offline.route) },
                onNavigateToTv = { navigateTopLevel(Screen.Tv.createRoute()) },
                onNavigateToSettings = { section ->
                    navigateTopLevel(Screen.Settings.createRoute(initialSection = section))
                },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onBack = { navigateHome() }
            )
        }

        composable(Screen.Offline.route) {
            OfflineDownloadsScreen(
                currentProfile = currentProfile,
                onNavigateToHome = { navigateHome() },
                onNavigateToSearch = { navigateTopLevel(Screen.Search.route) },
                onNavigateToWatchlist = { navigateTopLevel(Screen.Watchlist.route) },
                onNavigateToTv = { navigateTopLevel(Screen.Tv.createRoute()) },
                onNavigateToSettings = { navigateTopLevel(Screen.Settings.route) },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onPlayOfflineDownload = { download ->
                    val type = download.mediaType ?: return@OfflineDownloadsScreen
                    navController.navigate(
                        Screen.Player.createRoute(
                            mediaType = type,
                            mediaId = download.mediaId,
                            seasonNumber = download.seasonNumber,
                            episodeNumber = download.episodeNumber,
                            tmdbSeasonNumber = download.tmdbSeasonNumber,
                            tmdbEpisodeNumber = download.tmdbEpisodeNumber,
                            streamUrl = download.streamUrl,
                            preferredAddonId = download.addonId,
                            preferredSourceName = download.sourceName,
                            offlineDownloadId = download.id
                        )
                    )
                },
                onBack = { navigateHome() }
            )
        }

        // TV screen
        composable(
            route = Screen.Tv.route,
            arguments = listOf(
                navArgument("channelId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("streamUrl") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { backStackEntry ->
            val initialChannelId = backStackEntry.arguments?.getString("channelId")
            val initialStreamUrl = backStackEntry.arguments?.getString("streamUrl")
            LiveTvScreen(
                currentProfile = currentProfile,
                initialChannelId = initialChannelId,
                initialStreamUrl = initialStreamUrl,
                onFullscreenChanged = onTvFullscreenChanged,
                onNavigateToHome = { navigateHome() },
                onNavigateToSearch = { navigateTopLevel(Screen.Search.route) },
                onNavigateToWatchlist = { navigateTopLevel(Screen.Watchlist.route) },
                onNavigateToOffline = { navigateTopLevel(Screen.Offline.route) },
                onNavigateToSettings = { navigateTopLevel(Screen.Settings.route) },
                onNavigateToIptvSettings = { navigateTopLevel(Screen.Settings.createRoute(initialSection = "iptv")) },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onBack = { navController.popBackStack() }
            )
        }

        // Settings screen
        composable(
            route = "settings?autoCloudAuth={autoCloudAuth}&initialSection={initialSection}&installPackUrl={installPackUrl}&openStreamNetTv={openStreamNetTv}",
            arguments = listOf(
                navArgument("openStreamNetTv") {
                    type = NavType.BoolType
                    defaultValue = false
                },
                navArgument("autoCloudAuth") {
                    type = NavType.BoolType
                    defaultValue = false
                },
                navArgument("initialSection") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("installPackUrl") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val autoCloudAuth = backStackEntry.arguments?.getBoolean("autoCloudAuth") ?: false
            val initialSection = backStackEntry.arguments?.getString("initialSection")
            val installPackUrl = backStackEntry.arguments?.getString("installPackUrl")
            val openStreamNetTv = backStackEntry.arguments?.getBoolean("openStreamNetTv") ?: false
            // Settings can be the first destination (TV setup after the first profile selection).
            val goHomeFromSettings: () -> Unit = {
                if (navController.previousBackStackEntry != null) {
                    navigateHome()
                } else {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(navController.graph.id) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            }
            SettingsScreen(
                currentProfile = currentProfile,
                autoStartCloudAuth = autoCloudAuth,
                autoOpenStreamNetTv = openStreamNetTv,
                initialSection = initialSection,
                installPackUrl = installPackUrl,
                onNavigateToHome = goHomeFromSettings,
                onNavigateToSearch = { navigateTopLevel(Screen.Search.route) },
                onNavigateToTv = { navigateTopLevel(Screen.Tv.createRoute()) },
                onNavigateToWatchlist = { navigateTopLevel(Screen.Watchlist.route) },
                onNavigateToOffline = { navigateTopLevel(Screen.Offline.route) },
                onNavigateToTelegramSettings = { navController.navigate(Screen.TelegramSettings.route) },
                onNavigateToUsenetSettings = { navController.navigate(Screen.UsenetSettings.route) },
                onPlayOfflineDownload = { download ->
                    val type = download.mediaType ?: return@SettingsScreen
                    navController.navigate(
                        Screen.Player.createRoute(
                            mediaType = type,
                            mediaId = download.mediaId,
                            seasonNumber = download.seasonNumber,
                            episodeNumber = download.episodeNumber,
                            tmdbSeasonNumber = download.tmdbSeasonNumber,
                            tmdbEpisodeNumber = download.tmdbEpisodeNumber,
                            streamUrl = download.streamUrl,
                            preferredAddonId = download.addonId,
                            preferredSourceName = download.sourceName,
                            offlineDownloadId = download.id
                        )
                    )
                },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onBack = {
                    if (navController.previousBackStackEntry != null) navController.popBackStack()
                    else goHomeFromSettings()
                }
            )
        }

        // Telegram settings screen
        composable(Screen.TelegramSettings.route) {
            TelegramSettingsScreen(onBack = { navController.popBackStack() })
        }

        // Usenet settings screen (provider + Newznab indexers)
        composable(Screen.UsenetSettings.route) {
            com.arflix.tv.ui.screens.settings.usenet.UsenetSettingsScreen(onBack = { navController.popBackStack() })
        }

        // Profile selection screen
        composable(Screen.ProfileSelection.route) {
            ProfileSelectionScreen(
                trendingBackdropUrls = preloadedTrendingBackdropUrls,
                trendingPosterUrls = preloadedTrendingPosterUrls,
                onProfileSelected = {
                    navigationScope.launch {
                        val target = resolveProfileSetupRoute() ?: Screen.Home.route
                        navController.navigate(target) {
                            popUpTo(Screen.ProfileSelection.route) { inclusive = true }
                        }
                    }
                },
                onShowAddProfile = { /* Handled internally by ProfileSelectionScreen */ }
            )
        }

        // Details screen
        composable(
            route = Screen.CollectionDetails.route,
            arguments = listOf(navArgument("catalogId") { type = NavType.StringType })
        ) { backStackEntry ->
            val catalogId = backStackEntry.arguments?.getString("catalogId").orEmpty()
            if (catalogId.isBlank()) {
                navigateHome()
                return@composable
            }
            CollectionDetailsScreen(
                catalogId = catalogId,
                currentProfile = currentProfile,
                onNavigateToDetails = { mediaType, mediaId ->
                    navController.navigate(Screen.Details.createRoute(mediaType, mediaId))
                },
                onNavigateToPlayer = { mediaType, mediaId, streamUrl, preferredAddonId, preferredSourceName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            mediaType = mediaType,
                            mediaId = mediaId,
                            streamUrl = streamUrl,
                            preferredAddonId = preferredAddonId,
                            preferredSourceName = preferredSourceName,
                            isLiveStream = true
                        )
                    )
                },
                onNavigateToHome = { navigateHome() },
                onNavigateToSearch = { navigateTopLevel(Screen.Search.route) },
                onNavigateToWatchlist = { navigateTopLevel(Screen.Watchlist.route) },
                onNavigateToTv = { navigateTopLevel(Screen.Tv.createRoute()) },
                onNavigateToSettings = { navigateTopLevel(Screen.Settings.route) },
                onBack = { navController.popBackStack() }
            )
        }

        // Details screen
        composable(
            route = Screen.Details.route,
            arguments = listOf(
                navArgument("mediaType") { type = NavType.StringType },
                navArgument("mediaId") { type = NavType.IntType },
                navArgument("initialSeason") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("initialEpisode") {
                    type = NavType.IntType
                    defaultValue = -1
                }
            )
        ) { backStackEntry ->
            val mediaTypeStr = backStackEntry.arguments?.getString("mediaType") ?: "movie"
            val mediaId = backStackEntry.arguments?.getInt("mediaId") ?: 0
            if (mediaId <= 0) {
                navigateHome()
                return@composable
            }
            val initialSeason = backStackEntry.arguments?.getInt("initialSeason")?.takeIf { it >= 0 }
            val initialEpisode = backStackEntry.arguments?.getInt("initialEpisode")?.takeIf { it >= 0 }
            val mediaType = if (mediaTypeStr == "tv") MediaType.TV else MediaType.MOVIE

            DetailsScreen(
                mediaType = mediaType,
                mediaId = mediaId,
                initialSeason = initialSeason,
                initialEpisode = initialEpisode,
                currentProfile = currentProfile,
                onNavigateToPlayer = { type, id, identity, imdbId, url, preferredAddonId, preferredSourceName, startPositionMs ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            mediaType = type,
                            mediaId = id,
                            seasonNumber = identity?.displaySeason,
                            episodeNumber = identity?.displayEpisode,
                            tmdbSeasonNumber = identity?.tmdbSeason,
                            tmdbEpisodeNumber = identity?.tmdbEpisode,
                            kitsuId = identity?.kitsuId,
                            kitsuEpisodeNumber = identity?.kitsuEpisode,
                            imdbId = imdbId,
                            streamUrl = url,
                            preferredAddonId = preferredAddonId,
                            preferredSourceName = preferredSourceName,
                            startPositionMs = startPositionMs
                        )
                    )
                },
                onNavigateToDetails = { type, id ->
                    navController.navigate(Screen.Details.createRoute(type, id))
                },
                onNavigateToCollection = { catalogId ->
                    navController.navigate(Screen.CollectionDetails.createRoute(catalogId))
                },
                onNavigateToHome = {
                    navigateHome()
                },
                onNavigateToSearch = {
                    navigateTopLevel(Screen.Search.route)
                },
                onNavigateToTv = {
                    navigateTopLevel(Screen.Tv.createRoute())
                },
                onNavigateToWatchlist = {
                    navigateTopLevel(Screen.Watchlist.route)
                },
                onNavigateToOffline = {
                    navigateTopLevel(Screen.Offline.route)
                },
                onNavigateToSettings = {
                    navigateTopLevel(Screen.Settings.route)
                },
                onSwitchProfile = {
                    onSwitchProfile()
                    navController.navigateToProfileSelection()
                },
                onBack = { navController.popBackStack() }
            )
        }

        // Player screen
        composable(
            route = Screen.Player.route,
            arguments = listOf(
                navArgument("mediaType") { type = NavType.StringType },
                navArgument("mediaId") { type = NavType.IntType },
                navArgument("seasonNumber") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("episodeNumber") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("tmdbSeasonNumber") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("tmdbEpisodeNumber") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("kitsuId") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("kitsuEpisodeNumber") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("imdbId") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("streamUrl") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("preferredAddonId") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("preferredSourceName") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("preferredBingeGroup") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("startPositionMs") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("isLiveStream") {
                    type = NavType.BoolType
                    defaultValue = false
                },
                navArgument("offlineDownloadId") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val mediaTypeStr = backStackEntry.arguments?.getString("mediaType") ?: "movie"
            val mediaId = backStackEntry.arguments?.getInt("mediaId") ?: 0
            val seasonNumber = backStackEntry.arguments?.getInt("seasonNumber")?.takeIf { it >= 0 }
            val episodeNumber = backStackEntry.arguments?.getInt("episodeNumber")?.takeIf { it >= 0 }
            val tmdbSeasonNumber = backStackEntry.arguments?.getInt("tmdbSeasonNumber")?.takeIf { it >= 0 }
                ?: seasonNumber
            val tmdbEpisodeNumber = backStackEntry.arguments?.getInt("tmdbEpisodeNumber")?.takeIf { it >= 0 }
                ?: episodeNumber
            val kitsuId = backStackEntry.arguments?.getInt("kitsuId")?.takeIf { it > 0 }
            val kitsuEpisodeNumber = backStackEntry.arguments?.getInt("kitsuEpisodeNumber")?.takeIf { it > 0 }
            val imdbId = backStackEntry.arguments?.getString("imdbId")?.takeIf { it.isNotBlank() }
            val streamUrl = backStackEntry.arguments?.getString("streamUrl")?.takeIf { it.isNotEmpty() }
            val preferredAddonId = backStackEntry.arguments?.getString("preferredAddonId")?.takeIf { it.isNotBlank() }
            val preferredSourceName = backStackEntry.arguments?.getString("preferredSourceName")?.takeIf { it.isNotBlank() }
            val preferredBingeGroup = backStackEntry.arguments?.getString("preferredBingeGroup")?.takeIf { it.isNotBlank() }
            val startPositionMs = backStackEntry.arguments?.getLong("startPositionMs")?.takeIf { it >= 0L }
            val isLiveStream = backStackEntry.arguments?.getBoolean("isLiveStream") ?: false
            val offlineDownloadId = backStackEntry.arguments?.getString("offlineDownloadId")?.takeIf { it.isNotBlank() }
            val mediaType = if (mediaTypeStr == "tv") MediaType.TV else MediaType.MOVIE

            PlayerScreen(
                mediaType = mediaType,
                mediaId = mediaId,
                seasonNumber = seasonNumber,
                episodeNumber = episodeNumber,
                tmdbSeasonNumber = tmdbSeasonNumber,
                tmdbEpisodeNumber = tmdbEpisodeNumber,
                kitsuId = kitsuId,
                kitsuEpisodeNumber = kitsuEpisodeNumber,
                imdbId = imdbId,
                streamUrl = streamUrl,
                preferredAddonId = preferredAddonId,
                preferredSourceName = preferredSourceName,
                preferredBingeGroup = preferredBingeGroup,
                startPositionMs = startPositionMs,
                isLiveStream = isLiveStream,
                offlineDownloadId = offlineDownloadId,
                onBack = { navController.popBackStack() },
                onPlayNext = { nextIdentity, nextPreferredAddonId, nextPreferredSourceName, nextPreferredBingeGroup ->
                    // Navigate to next episode
                    navController.navigate(
                        Screen.Player.createRoute(
                            mediaType = mediaType,
                            mediaId = mediaId,
                            seasonNumber = nextIdentity.displaySeason,
                            episodeNumber = nextIdentity.displayEpisode,
                            tmdbSeasonNumber = nextIdentity.tmdbSeason,
                            tmdbEpisodeNumber = nextIdentity.tmdbEpisode,
                            kitsuId = nextIdentity.kitsuId,
                            kitsuEpisodeNumber = nextIdentity.kitsuEpisode,
                            preferredAddonId = nextPreferredAddonId,
                            preferredSourceName = nextPreferredSourceName,
                            preferredBingeGroup = nextPreferredBingeGroup
                        )
                    ) {
                        popUpTo(Screen.Player.route) { inclusive = true }
                    }
                }
            )
        }
    }
}
