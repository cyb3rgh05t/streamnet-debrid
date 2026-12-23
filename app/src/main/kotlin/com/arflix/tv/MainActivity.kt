package com.arflix.tv
import androidx.compose.ui.input.key.onPreviewKeyEvent

import com.arflix.tv.util.deviceDisplayDataStore
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ViewTreeObserver
import android.view.WindowManager
import com.arflix.tv.R
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.arflix.tv.ui.components.AppBottomBar
import com.arflix.tv.ui.components.LoadingIndicator
import com.arflix.tv.ui.skin.resolveAccentColor
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.content.pm.ActivityInfo
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.DEVICE_MODE_OVERRIDE_KEY
import com.arflix.tv.util.SKIP_PROFILE_SELECTION_KEY
import com.arflix.tv.util.OLED_BLACK_BACKGROUND_KEY
import com.arflix.tv.util.ProfileSettingName
import com.arflix.tv.util.readProfileBoolean
import com.arflix.tv.util.LocalDeviceType
import com.arflix.tv.util.LocalHasTouchScreen
import com.arflix.tv.util.LocalAppLanguage
import com.arflix.tv.util.LAST_APP_LANGUAGE_KEY
import com.arflix.tv.util.detectAutoDeviceType
import com.arflix.tv.util.detectDeviceType
import com.arflix.tv.util.deviceHasTouchScreen
import com.arflix.tv.util.readProfileAccentColor
import com.arflix.tv.util.settingsDataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.arflix.tv.util.CLOUD_CONNECT_DISMISSED_KEY
import com.arflix.tv.util.tvSetupPromptedKey
import com.arflix.tv.navigation.shouldPromptTvSetup
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import androidx.compose.runtime.CompositionLocalProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.LauncherContinueWatchingRepository
import com.arflix.tv.data.repository.LauncherContinueWatchingRequest
import com.arflix.tv.data.repository.MediaRepository
import com.arflix.tv.data.repository.ProfileManager
import com.arflix.tv.data.repository.ProfileRepository
import com.arflix.tv.data.repository.StreamRepository
import com.arflix.tv.data.repository.TraktRepository
import com.arflix.tv.data.repository.WatchHistoryRepository
import com.arflix.tv.data.repository.WatchlistRepository
import com.arflix.tv.data.repository.isEnabledVodStreamingAddon
import com.arflix.tv.data.repository.offline.OfflineDownloadRepository
import com.arflix.tv.data.repository.toLauncherContinueWatchingRequest
import com.arflix.tv.navigation.AppNavigation
import com.arflix.tv.navigation.Screen
import com.arflix.tv.ui.components.AppToastBus
import com.arflix.tv.ui.screens.login.LoginScreen
import com.arflix.tv.ui.startup.StartupViewModel
import com.arflix.tv.ui.theme.ArflixTvTheme
import com.arflix.tv.ui.components.ToastType
import com.arflix.tv.updater.AppUpdateRepository
import com.arflix.tv.updater.UpdatePreferences
import com.arflix.tv.updater.UpdateStatus
import com.arflix.tv.updater.UpdateStatusManager
import com.arflix.tv.updater.VersionUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arflix.tv.ui.theme.appBackgroundDark
import coil.compose.AsyncImage
import com.arflix.tv.worker.TraktSyncWorker
import dagger.hilt.android.AndroidEntryPoint
import dagger.Lazy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private sealed interface ActiveProfileLoadState {
    data object Loading : ActiveProfileLoadState
    data class Loaded(val profile: com.arflix.tv.data.model.Profile?) : ActiveProfileLoadState
}

/**
 * Main Activity - Single activity architecture with Compose Navigation
 * Uses Android 12+ Splash Screen API for instant launch feedback
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: Lazy<AuthRepository>

    @Inject
    lateinit var profileRepository: Lazy<ProfileRepository>

    @Inject
    lateinit var cloudSyncRepository: Lazy<CloudSyncRepository>

    @Inject
    lateinit var realtimeSyncManager: Lazy<com.arflix.tv.data.repository.RealtimeSyncManager>

    @Inject
    lateinit var traktRepository: Lazy<TraktRepository>

    @Inject
    lateinit var profileManager: Lazy<ProfileManager>

    @Inject
    lateinit var watchHistoryRepository: Lazy<WatchHistoryRepository>

    @Inject
    lateinit var watchlistRepository: Lazy<WatchlistRepository>

    @Inject
    lateinit var launcherContinueWatchingRepository: Lazy<LauncherContinueWatchingRepository>

    @Inject
    lateinit var mediaRepository: Lazy<MediaRepository>

    @Inject
    lateinit var streamRepository: Lazy<StreamRepository>

    // Prefetch IPTV early so the TV screen opens without a loading stall.
    // IptvRepository is @Singleton; touching it at activity start warms the
    // in-memory snapshot (and will trigger a disk-cache read + silent
    // background refresh) so by the time the user navigates into the TV tab
    // everything is already resident.
    @Inject
    lateinit var iptvRepository: Lazy<com.arflix.tv.data.repository.IptvRepository>

    @Inject
    lateinit var offlineDownloadRepository: Lazy<OfflineDownloadRepository>

    @Inject
    lateinit var appUpdateRepository: AppUpdateRepository

    @Inject
    lateinit var updatePreferences: UpdatePreferences

    @Inject
    lateinit var updateStatusManager: UpdateStatusManager

    private var jankStats: JankStats? = null
    private var automaticUpdateCheckJob: kotlinx.coroutines.Job? = null
    private var forceNextAutomaticUpdateCheck = false
    private var pendingLauncherRequest by mutableStateOf<LauncherContinueWatchingRequest?>(null)
    private var pendingInstallPackUrl by mutableStateOf<String?>(null)

    // StartupViewModel for parallel loading during splash
    private val startupViewModel: StartupViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        val tag = newBase.getSharedPreferences("app_locale", Context.MODE_PRIVATE)
            .getString("locale_tag", null)
        if (!tag.isNullOrEmpty()) {
            val locale = java.util.Locale.forLanguageTag(tag)
            java.util.Locale.setDefault(locale)
            val config = Configuration()
            config.setLocale(locale)
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Install splash screen BEFORE super.onCreate()
        // Don't use setKeepOnScreenCondition - it causes black screen on some TV devices
        // Instead, let the splash dismiss immediately and show our Compose loading screen
        installSplashScreen()

        // Detect device type before super.onCreate().
        // The splash screen's postSplashScreenTheme is Theme.ArflixTV.Mobile (no fullscreen)
        // which is correct for phones/tablets. On TV we override to the fullscreen Leanback theme.
        val initialDeviceType = detectDeviceType(this)
        if (initialDeviceType == DeviceType.TV) {
            setTheme(R.style.Theme_ArflixTV)
        }

        super.onCreate(savedInstanceState)
        forceNextAutomaticUpdateCheck = savedInstanceState == null
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        pendingLauncherRequest = parseLauncherRequest(intent)
        pendingInstallPackUrl = parseInstallPackUrl(intent)

        val crashPrefs = getSharedPreferences("arvio_crash_store", Context.MODE_PRIVATE)
        if (crashPrefs.getBoolean("has_pending_crash_report", false)) {
            val crashId = crashPrefs.getString("last_crash_id", "N/A")
            val crashMsg = crashPrefs.getString("last_crash_msg", "Unexpected error")
            val crashTime = crashPrefs.getLong("last_crash_time", System.currentTimeMillis())
            crashPrefs.edit().putBoolean("has_pending_crash_report", false).commit()

            val crashIntent = android.content.Intent(this, com.arflix.tv.ui.screens.crash.CrashReportActivity::class.java).apply {
                putExtra(com.arflix.tv.ui.screens.crash.CrashReportActivity.EXTRA_CRASH_ID, crashId)
                putExtra(com.arflix.tv.ui.screens.crash.CrashReportActivity.EXTRA_CRASH_MSG, crashMsg)
                putExtra(com.arflix.tv.ui.screens.crash.CrashReportActivity.EXTRA_CRASH_TIME, crashTime)
            }
            startActivity(crashIntent)
        }

        // Initialize Discord RPC Manager
        com.arflix.tv.ui.screens.details.discord.DiscordRpcManager.init(this)
        intent?.data?.let { uri ->
            android.util.Log.d("MainActivity", "Received intent data URI in onCreate: $uri")
            if (uri.scheme == "arvio" && uri.host == "discord" && uri.path == "/auth") {
                android.util.Log.i("MainActivity", "Matching Discord auth redirect. Forwarding to DiscordRpcManager.")
                com.arflix.tv.ui.screens.details.discord.DiscordRpcManager.onLoginDeepLink(uri)
            }
        }

        // Set orientation based on device type
        requestedOrientation = when (initialDeviceType) {
            DeviceType.TV -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            DeviceType.TABLET -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            DeviceType.PHONE -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }

        // All devices use edge-to-edge (setDecorFitsSystemWindows=false).
        // TV hides the bars; mobile keeps them visible and Compose handles
        // insets via systemBarsPadding() in the root layout.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (initialDeviceType == DeviceType.TV) {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        } else {
            // Clear any FLAG_FULLSCREEN the Leanback theme may have set
            @Suppress("DEPRECATION")
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            // Transparent bars — the dark app background shows through them.
            // White (light) icons are used since the background is dark.
            @Suppress("DEPRECATION")
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowInsetsControllerCompat(window, window.decorView).apply {
                show(WindowInsetsCompat.Type.systemBars())
                isAppearanceLightStatusBars = false      // white icons on dark bg
                isAppearanceLightNavigationBars = false  // white icons on dark bg
            }
        }

        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { iptvRepository.get().warmupFromCacheOnly() }
        }

        setContent {
            val tvUiScalePercent by remember {
                this@MainActivity.deviceDisplayDataStore.data.map {
                    com.arflix.tv.util.normalizeTvUiScalePercent(it[com.arflix.tv.util.TV_UI_SCALE_PERCENT_KEY] ?: 100)
                }
            }.collectAsStateWithLifecycle(initialValue = 100)
            // Observe device mode override changes live from DataStore
            val deviceModeOverride by remember {
                this@MainActivity.settingsDataStore.data.map { it[DEVICE_MODE_OVERRIDE_KEY] }
            }.collectAsStateWithLifecycle(initialValue = null)
            var skipProfileSelection by remember { mutableStateOf<Boolean?>(null) }
            LaunchedEffect(Unit) {
                val skipSelection =
                    this@MainActivity.settingsDataStore.data.first()[SKIP_PROFILE_SELECTION_KEY] ?: false
                if (skipSelection) {
                    val profiles = profileRepository.get()
                    var activeProfile = profiles.getActiveProfile()
                    if (activeProfile == null) {
                        val fallbackProfile = profiles.getProfiles().maxByOrNull { it.lastUsedAt }
                            ?: profiles.createDefaultProfileIfNeeded()
                        if (fallbackProfile != null) {
                            profiles.setActiveProfile(fallbackProfile.id)
                            activeProfile = fallbackProfile
                        }
                    }
                    activeProfile?.let { profile ->
                        traktRepository.get().preloadContinueWatchingForProfile(profile.id)
                    }
                }
                skipProfileSelection = skipSelection
            }
            val activeProfileId by remember {
                profileRepository.get().activeProfileId
            }.collectAsStateWithLifecycle(initialValue = null)
            val oledBlackBackground by remember(activeProfileId) {
                this@MainActivity.settingsDataStore.data.map {
                    readProfileBoolean(
                        it, activeProfileId, ProfileSettingName.OLED_BLACK_BACKGROUND, OLED_BLACK_BACKGROUND_KEY, false
                    )
                }
            }.collectAsStateWithLifecycle(initialValue = false)
            val accentGradientBackground by remember(activeProfileId) {
                this@MainActivity.settingsDataStore.data.map {
                    readProfileBoolean(
                        it, activeProfileId, ProfileSettingName.ACCENT_GRADIENT_BACKGROUND,
                        com.arflix.tv.util.ACCENT_GRADIENT_BACKGROUND_KEY, false
                    )
                }
            }.collectAsStateWithLifecycle(initialValue = false)
            val accentColorName by remember(activeProfileId) {
                this@MainActivity.settingsDataStore.data.map { preferences ->
                    readProfileAccentColor(preferences, activeProfileId)
                }
            }.collectAsStateWithLifecycle(initialValue = "Orange")
            LaunchedEffect(activeProfileId) {
                if (activeProfileId.isNullOrBlank()) return@LaunchedEffect
                streamRepository.get().installedAddons.collect { addons ->
                    iptvRepository.get().reconcileIptvOnlyModeWithVodAddons(
                        hasVodAddon = addons.any(::isEnabledVodStreamingAddon)
                    )
                }
            }
            val appLanguage by remember(activeProfileId) {
                this@MainActivity.settingsDataStore.data.map { prefs ->
                    val fallbackLanguage = prefs[LAST_APP_LANGUAGE_KEY] ?: "de-DE"
                    val profileId = activeProfileId
                    val requestedLanguage = if (profileId.isNullOrBlank()) {
                        fallbackLanguage
                    } else {
                        prefs[stringPreferencesKey("profile_${profileId}_content_language")] ?: fallbackLanguage
                    }
                    com.arflix.tv.util.normalizeAppLanguage(requestedLanguage)
                }
            }.collectAsStateWithLifecycle(initialValue = "de-DE")
            LaunchedEffect(appLanguage) {
                mediaRepository.get().contentLanguage = appLanguage
            }
            val streamingRegionSetting by remember(activeProfileId) {
                this@MainActivity.settingsDataStore.data.map { prefs ->
                    val profileId = activeProfileId
                    if (profileId.isNullOrBlank()) {
                        com.arflix.tv.data.repository.STREAMING_REGION_AUTO
                    } else {
                        com.arflix.tv.data.repository.normalizeStreamingRegionSetting(
                            prefs[stringPreferencesKey("profile_${profileId}_streaming_region")]
                        )
                    }
                }
            }.collectAsStateWithLifecycle(initialValue = com.arflix.tv.data.repository.STREAMING_REGION_AUTO)
            LaunchedEffect(streamingRegionSetting) {
                mediaRepository.get().streamingRegionSetting = streamingRegionSetting
            }
            val currentConfiguration = LocalConfiguration.current
            val autoDeviceType = remember(
                currentConfiguration.smallestScreenWidthDp,
                currentConfiguration.screenWidthDp,
                currentConfiguration.screenHeightDp,
            ) {
                detectAutoDeviceType(this@MainActivity, currentConfiguration)
            }
            val deviceType = when (deviceModeOverride) {
                "tv" -> DeviceType.TV
                "tablet" -> DeviceType.TABLET
                "phone" -> DeviceType.PHONE
                else -> autoDeviceType
            }
            val hasTouchScreen = remember { deviceHasTouchScreen(this@MainActivity) }
            // If no touchscreen, force TV mode regardless of override setting
            // (prevents tablet/phone UI on devices with only D-pad input)
            val effectiveDeviceType = if (!hasTouchScreen && deviceType != DeviceType.TV) DeviceType.TV else deviceType
            val scale = com.arflix.tv.util.tvUiScaleFactor(tvUiScalePercent, effectiveDeviceType == DeviceType.TV)
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            val uiDensity = remember(baseDensity, scale) {
                if (scale == 1f) baseDensity else androidx.compose.ui.unit.Density(
                    density = baseDensity.density * scale,
                    fontScale = baseDensity.fontScale
                )
            }
            val uiConfiguration = remember(currentConfiguration, scale) {
                com.arflix.tv.util.scaledTvConfiguration(currentConfiguration, scale)
            }
            // Wrap the Activity as a ContextWrapper that only overrides getResources() with
            // localized resources. Hilt traverses ContextWrapper chains to find the Activity,
            // so hiltViewModel() still works correctly.
            val localizedContext = remember(appLanguage, uiConfiguration) {
                val locale = com.arflix.tv.util.appLocale(appLanguage)
                java.util.Locale.setDefault(locale)
                val config = Configuration(uiConfiguration)
                config.setLocale(locale)
                val localizedRes = this@MainActivity.createConfigurationContext(config).resources
                object : android.content.ContextWrapper(this@MainActivity) {
                    override fun getResources() = localizedRes
                }
            }
            val isRtl = remember(appLanguage) {
                val lang = java.util.Locale.forLanguageTag(appLanguage.replace('_', '-')).language
                lang in listOf("ar", "he", "iw", "fa", "ur")
            }
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalContext provides localizedContext,
                androidx.compose.ui.platform.LocalDensity provides uiDensity,
                LocalConfiguration provides uiConfiguration,
                com.arflix.tv.util.LocalTvUiScaleFactor provides scale,
                LocalAppLanguage provides appLanguage,
                LocalDeviceType provides effectiveDeviceType,
                LocalHasTouchScreen provides hasTouchScreen,
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (isRtl) androidx.compose.ui.unit.LayoutDirection.Rtl
                    else androidx.compose.ui.unit.LayoutDirection.Ltr
            ) {
                ArflixTvTheme(
                    oledBlackBackground = oledBlackBackground,
                    accentGradientBackground = accentGradientBackground,
                    accentColorName = accentColorName
                ) {
                    val startupState by startupViewModel.state.collectAsStateWithLifecycle()
                    ArflixApp(
                        authRepository = authRepository.get(),
                        profileRepository = profileRepository.get(),
                        traktRepository = traktRepository.get(),
                        profileManager = profileManager.get(),
                        watchHistoryRepository = watchHistoryRepository.get(),
                        watchlistRepository = watchlistRepository.get(),
                        iptvRepository = iptvRepository.get(),
                        cloudSyncRepository = cloudSyncRepository.get(),
                        cloudSyncStatus = realtimeSyncManager.get().syncStatusFlow,
                        launcherContinueWatchingRepository = launcherContinueWatchingRepository.get(),
                        offlineDownloadRepository = offlineDownloadRepository.get(),
                        oledBlackBackground = oledBlackBackground,
                        skipProfileSelection = skipProfileSelection,
                        pendingLauncherRequest = pendingLauncherRequest,
                        onConsumeLauncherRequest = { pendingLauncherRequest = null },
                        pendingInstallPackUrl = pendingInstallPackUrl,
                        onConsumeInstallPackUrl = { pendingInstallPackUrl = null },
                        preloadedCategories = startupState.categories,
                        preloadedHeroItem = startupState.heroItem,
                        preloadedHeroLogoUrl = startupState.heroLogoUrl,
                        preloadedLogoCache = startupState.logoCache,
                        preloadedTrendingBackdropUrls = startupState.trendingBackdropUrls,
                        preloadedTrendingPosterUrls = startupState.trendingPosterUrls,
                        onExitApp = { finish() }
                    )
                    com.arflix.tv.ui.components.AppToastHost()
                }
            }
        }

        if (BuildConfig.DEBUG) {
            jankStats = JankStats.createAndTrack(window) { frameData ->
                if (frameData.isJank) {
                    val durationMs = frameData.frameDurationUiNanos / 1_000_000
                }
            }
            PerformanceMetricsState.getHolderForHierarchy(window.decorView)
                .state?.putState("screen", "Main")
        }

        runAfterFirstDraw {
            lifecycleScope.launch {
                authRepository.get().checkAuthState()
            }
            ArflixApplication.instance.scheduleTraktSyncIfNeeded()
            ArflixApplication.instance.scheduleIptvRefreshIfNeeded()
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val repo = iptvRepository.get()
                // Cache is already warmed before setContent. Only fetch on app start
                // when no usable channel cache exists; the periodic worker handles
                // normal four-hour playlist/EPG refreshes without delaying Live TV.
                runCatching { repo.prefetchFreshStartupData() }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingLauncherRequest = parseLauncherRequest(intent)
        pendingInstallPackUrl = parseInstallPackUrl(intent)
        intent.data?.let { uri ->
            android.util.Log.d("MainActivity", "Received intent data URI in onNewIntent: $uri")
            if (uri.scheme == "arvio" && uri.host == "discord" && uri.path == "/auth") {
                android.util.Log.i("MainActivity", "Matching Discord auth redirect. Forwarding to DiscordRpcManager.")
                com.arflix.tv.ui.screens.details.discord.DiscordRpcManager.onLoginDeepLink(uri)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val force = forceNextAutomaticUpdateCheck
        forceNextAutomaticUpdateCheck = false
        checkForAppUpdateIfDue(force = force)
    }

    private fun checkForAppUpdateIfDue(force: Boolean) {
        if (!appUpdateRepository.supportsSelfUpdate()) return
        if (automaticUpdateCheckJob?.isActive == true) return
        if (updateStatusManager.status.value !is UpdateStatus.Idle) return

        automaticUpdateCheckJob = lifecycleScope.launch {
            val lastCheckAtMs = updatePreferences.lastCheckAtMs.first()
            if (!force && System.currentTimeMillis() - lastCheckAtMs < APP_UPDATE_CHECK_INTERVAL_MS) {
                return@launch
            }

            val result = appUpdateRepository.getLatestUpdate()
            updatePreferences.setLastCheckAtMs(System.currentTimeMillis())
            result.onSuccess { update ->
                val installedVersion = appUpdateRepository.getInstalledVersionName()
                if (VersionUtils.isRemoteNewer(update.tag, installedVersion)) {
                    updateStatusManager.updateStatus(UpdateStatus.UpdateAvailable(update))
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            // Re-apply immersive mode only for TV when window regains focus.
            // Mobile fullscreen is managed per-screen (e.g. player).
            val currentDeviceType = detectDeviceType(this)
            if (currentDeviceType == DeviceType.TV) {
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        }
    }

    override fun onDestroy() {
        jankStats?.isTrackingEnabled = false
        jankStats = null
        super.onDestroy()
    }

    companion object {
        private const val APP_UPDATE_CHECK_INTERVAL_MS = 60L * 60L * 1000L
    }
}

private fun MainActivity.parseLauncherRequest(intent: android.content.Intent?): LauncherContinueWatchingRequest? {
    return intent?.data?.toLauncherContinueWatchingRequest()
}

private fun MainActivity.parseInstallPackUrl(intent: android.content.Intent?): String? {
    val data = intent?.data ?: return null
    val scheme = data.scheme ?: return null
    val host = data.host ?: return null
    return if ((scheme == "streamnet" || scheme == "arvio") && host == "install-pack") {
        data.getQueryParameter("url")
    } else if ((scheme == "http" || scheme == "https") && host == "arvio.app" && data.path?.startsWith("/install-pack") == true) {
        data.getQueryParameter("url")
    } else {
        null
    }
}

private fun ComponentActivity.runAfterFirstDraw(block: () -> Unit) {
    val content = window.decorView
    content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            content.viewTreeObserver.removeOnPreDrawListener(this)
            content.post { block() }
            return true
        }
    })
}

/**
 * Simple StreamNet loading screen - app logo + spinner
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ArvioLoadingScreen(
    trendingBackdropUrls: List<String> = emptyList(),
    trendingPosterUrls: List<String> = emptyList(),
) {
    val artworkUrls = com.arflix.tv.ui.startup.rememberTrendingArtworkUrls(trendingBackdropUrls, trendingPosterUrls)
    val infiniteTransition = rememberInfiniteTransition(label = "loading")
    val reveal = remember { Animatable(0f) }
    val accentColor = Color(0xFFFF8800)
    var backdropIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        reveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 920, easing = FastOutSlowInEasing)
        )
    }

    LaunchedEffect(artworkUrls) {
        backdropIndex = 0
        while (artworkUrls.size > 1) {
            delay(5_000L)
            backdropIndex = (backdropIndex + 1) % artworkUrls.size
        }
    }

    val logoAlpha by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "logoAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        artworkUrls.getOrNull(backdropIndex)?.let { backdropUrl ->
            Crossfade(
                targetState = backdropUrl,
                animationSpec = tween(durationMillis = 1_200),
                label = "loading_trending_backdrop",
            ) { url ->
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.64f),
                            0.5f to Color.Black.copy(alpha = 0.42f),
                            1f to Color.Black.copy(alpha = 0.82f),
                        )
                    )
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(id = R.drawable.streamnet_tv_logo_full),
                contentDescription = androidx.compose.ui.res.stringResource(R.string.app_name),
                modifier = Modifier
                    .fillMaxWidth(0.52f)
                    .widthIn(max = 320.dp)
                    .graphicsLayer {
                        alpha = reveal.value * logoAlpha
                        val scale = 0.88f + (0.12f * reveal.value)
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - reveal.value) * 18.dp.toPx()
                    },
                contentScale = ContentScale.Fit,
            )
            Spacer(modifier = Modifier.height(42.dp))
            LoadingIndicator(
                size = 42.dp,
                color = accentColor,
                strokeWidth = 3.dp,
            )
        }
    }
}

/**
 * Root composable for the StreamNet app
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ArflixApp(
    authRepository: AuthRepository,
    profileRepository: ProfileRepository,
    traktRepository: TraktRepository,
    profileManager: ProfileManager,
    watchHistoryRepository: WatchHistoryRepository,
    watchlistRepository: WatchlistRepository,
    iptvRepository: com.arflix.tv.data.repository.IptvRepository,
    cloudSyncRepository: CloudSyncRepository,
    cloudSyncStatus: kotlinx.coroutines.flow.StateFlow<com.arflix.tv.data.repository.CloudSyncStatus>,
    launcherContinueWatchingRepository: LauncherContinueWatchingRepository,
    offlineDownloadRepository: OfflineDownloadRepository,
    oledBlackBackground: Boolean = false,
    skipProfileSelection: Boolean? = null,
    pendingLauncherRequest: LauncherContinueWatchingRequest? = null,
    onConsumeLauncherRequest: () -> Unit = {},
    pendingInstallPackUrl: String? = null,
    onConsumeInstallPackUrl: () -> Unit = {},
    preloadedCategories: List<com.arflix.tv.data.model.Category> = emptyList(),
    preloadedHeroItem: com.arflix.tv.data.model.MediaItem? = null,
    preloadedHeroLogoUrl: String? = null,
    preloadedLogoCache: Map<String, String> = emptyMap(),
    preloadedTrendingBackdropUrls: List<String> = emptyList(),
    preloadedTrendingPosterUrls: List<String> = emptyList(),
    onExitApp: () -> Unit = {}
) {
    val context = LocalContext.current
    val authState by authRepository.authState.collectAsStateWithLifecycle()
    val hasOfflineDownloads by remember(offlineDownloadRepository) {
        offlineDownloadRepository.downloads.map { it.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val cloudUserProfile by authRepository.userProfile.collectAsStateWithLifecycle()
    val isCloudConnected = com.arflix.tv.data.repository.resolveCloudConnectionState(
        authState = authState,
        hasAuthenticatedProfile = cloudUserProfile != null,
    )
    val activeProfileState by remember(profileRepository) {
        profileRepository.activeProfile.map { profile ->
            ActiveProfileLoadState.Loaded(profile) as ActiveProfileLoadState
        }
    }.collectAsStateWithLifecycle(initialValue = ActiveProfileLoadState.Loading)
    var startupIntroComplete by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1350)
        startupIntroComplete = true
    }
    val activeProfile = (activeProfileState as? ActiveProfileLoadState.Loaded)?.profile
    var cloudConnectDismissed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        cloudConnectDismissed = context.settingsDataStore.data.first()[CLOUD_CONNECT_DISMISSED_KEY] ?: false
    }
    // Decided once at launch: no connection, but titles saved on the device.
    var startOffline by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        startOffline = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
            val online = runCatching {
                connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
                    ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }.getOrDefault(true)
            !online && com.arflix.tv.data.repository.offline.OfflineDownloadComponents.hasCompletedDownloads(context)
        }
    }
    val startupReady = skipProfileSelection != null &&
        cloudConnectDismissed != null &&
        startOffline != null &&
        activeProfileState is ActiveProfileLoadState.Loaded &&
        authState !is AuthState.Loading

    if (!startupReady || !startupIntroComplete) {
        ArvioLoadingScreen(
            trendingBackdropUrls = preloadedTrendingBackdropUrls,
            trendingPosterUrls = preloadedTrendingPosterUrls,
        )
        return
    }

    val navController = rememberNavController()
    var showExitConfirmation by remember { mutableStateOf(false) }
    var showCloudSetupDialog by remember { mutableStateOf(false) }
    var retryingCloudSetup by remember { mutableStateOf(false) }
    val appCoroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    // Decides whether the first profile selection should open the TV setup. With a cloud account the playlist
    // may still be on its way from the cloud, so it decides only after a pull has finished.
    suspend fun decideTvSetup(): TvSetupDecision {
        val profileId = profileRepository.getActiveProfile()?.id ?: return TvSetupDecision.Skip
        val promptedKey = tvSetupPromptedKey(profileId)
        val alreadyPrompted = context.settingsDataStore.data.first()[promptedKey] ?: false
        var hasSource = iptvRepository.observeConfig().first().hasConfiguredSource()
        var cloudSettled = true
        if (isCloudConnected && !hasSource && !alreadyPrompted) {
            val pull = withTimeoutOrNull(CLOUD_SETUP_PULL_TIMEOUT_MS) {
                runCatching { cloudSyncRepository.pullFromCloud() }.getOrNull()
            }
            cloudSettled = pull != null && pull != CloudSyncRepository.RestoreResult.FAILED
            hasSource = iptvRepository.observeConfig().first().hasConfiguredSource()
        }
        if (!shouldPromptTvSetup(hasSource, alreadyPrompted)) return TvSetupDecision.Skip
        if (!cloudSettled) return TvSetupDecision.CloudUnavailable
        context.settingsDataStore.edit { it[promptedKey] = true }
        return TvSetupDecision.Open(Screen.Settings.createRoute(initialSection = "iptv", openStreamNetTv = true))
    }
    var lastAddonsSyncKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(authState, activeProfile?.id) {
        if (authState is AuthState.NotAuthenticated) {
            lastAddonsSyncKey = null
        }
        if (activeProfile != null) {
            launcherContinueWatchingRepository.refreshForCurrentProfile()
        } else {
            launcherContinueWatchingRepository.clearPublishedPrograms()
        }
    }

    // Frozen on first composition: the cloud/profile state changes while the user signs in and must
    // not swap the start destination of an already created NavHost.
    val startDestination = remember {
        com.arflix.tv.navigation.resolveStartDestination(
            isCloudConnected = isCloudConnected,
            cloudConnectDismissed = cloudConnectDismissed == true,
            skipProfileSelection = skipProfileSelection == true,
            hasActiveProfile = activeProfile != null,
            offlineLaunch = startOffline == true,
            activeProfileLocked = activeProfile?.isLocked == true,
        )
    }

    val deviceType = LocalDeviceType.current
    val isMobile = deviceType.isTouchDevice()
    val accentGradientBackground = !isMobile &&
        com.arflix.tv.ui.theme.LocalAccentGradientBackground.current
    val appAccent = com.arflix.tv.ui.skin.resolveAccentColor(fallback = Color.Black)
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val navigationSoundEnabled by remember(context) {
        context.deviceDisplayDataStore.data.map {
            it[com.arflix.tv.util.TV_NAVIGATION_SOUND_KEY] ?: true
        }
    }.collectAsStateWithLifecycle(initialValue = false)
    val navigationSound = remember(isMobile, navigationSoundEnabled) {
        if (!isMobile && navigationSoundEnabled) {
            com.arflix.tv.util.SoundManager(context.applicationContext)
        } else null
    }
    androidx.compose.runtime.DisposableEffect(navigationSound) {
        onDispose { navigationSound?.close() }
    }
    var iptvFullscreen by remember { mutableStateOf(false) }
    val navigationSoundOverlay = remember { mutableStateOf(false) }
    val dialogSoundPlayer: ((android.view.KeyEvent) -> Unit)? = remember(navigationSound) {
        navigationSound?.let { sound -> { event: android.view.KeyEvent -> sound.onKeyEvent(event) } }
    }
    LaunchedEffect(offlineDownloadRepository) {
        offlineDownloadRepository.completionEvents.collect { event ->
            AppToastBus.show(
                message = context.getString(R.string.offline_download_finished_toast, event.download.title),
                type = ToastType.SUCCESS,
                durationMs = 4_000L
            )
        }
    }
    // Tell the user when the cloud is not working: the saved login was rejected, the session check keeps failing,
    // or the realtime connection has been down for a while. Silence is only right while everything works.
    val cloudSessionLost by authRepository.cloudSessionLost.collectAsStateWithLifecycle()
    val cloudSyncState by cloudSyncStatus.collectAsStateWithLifecycle()
    var cloudReconnectingForLong by remember { mutableStateOf(false) }
    LaunchedEffect(cloudSyncState) {
        cloudReconnectingForLong = false
        if (cloudSyncState == com.arflix.tv.data.repository.CloudSyncStatus.RECONNECTING) {
            delay(20_000L)
            cloudReconnectingForLong = true
        }
    }
    val cloudNotice = com.arflix.tv.ui.components.resolveCloudNotice(
        authState = authState,
        sessionLost = cloudSessionLost,
        syncStatus = cloudSyncState,
        reconnectingForLong = cloudReconnectingForLong,
    )
    var cloudNoticeVisible by remember { mutableStateOf(false) }
    var previousCloudNotice by remember { mutableStateOf<com.arflix.tv.ui.components.CloudNoticeKind?>(null) }
    LaunchedEffect(cloudNotice) {
        val previous = previousCloudNotice
        previousCloudNotice = cloudNotice
        if (cloudNotice != null) {
            cloudNoticeVisible = true
            if (cloudNotice != com.arflix.tv.ui.components.CloudNoticeKind.RECONNECTING) {
                // The toast host starts collecting in the same frame; wait so the first message is not dropped.
                delay(1_000L)
                AppToastBus.show(
                    message = context.getString(
                        if (cloudNotice == com.arflix.tv.ui.components.CloudNoticeKind.SESSION_LOST) {
                            R.string.cloud_notice_session_lost
                        } else {
                            R.string.cloud_notice_unreachable
                        }
                    ),
                    type = ToastType.ERROR,
                    durationMs = 6_000L
                )
            }
            delay(25_000L)
            cloudNoticeVisible = false
        } else {
            cloudNoticeVisible = false
            if (previous != null && authState is AuthState.Authenticated) {
                AppToastBus.show(
                    message = context.getString(R.string.cloud_notice_reconnected),
                    type = ToastType.SUCCESS,
                    durationMs = 3_000L
                )
            }
        }
    }
    LaunchedEffect(currentRoute) {
        if (currentRoute?.startsWith("tv") != true) {
            iptvFullscreen = false
        }
    }
    // Hide bottom bar on player, profile selection, and login screens.
    // TV route shows the bottom bar on mobile (touch devices) for easy navigation;
    // the fullscreen IPTV player uses BackHandler to return to the guide.
    val showBottomBar = isMobile && activeProfile != null &&
        currentRoute != null &&
        !iptvFullscreen &&
        !currentRoute.contains("player") &&
        !currentRoute.contains("profile") &&
        !currentRoute.contains("cloud_connect") &&
        !currentRoute.contains("login")

    val cloudLockState = com.arflix.tv.ui.components.resolveCloudLockState(
        authState = authState,
        sessionLost = cloudSessionLost,
        syncStatus = cloudSyncState,
        realtimeEnabled = com.arflix.tv.BuildConfig.ENABLE_REALTIME_CLOUD_SYNC,
    )

    CompositionLocalProvider(
        com.arflix.tv.ui.components.LocalAppBottomBarVisible provides showBottomBar,
        com.arflix.tv.ui.components.LocalHasOfflineDownloads provides hasOfflineDownloads,
        com.arflix.tv.ui.components.LocalCloudLockState provides cloudLockState,
        com.arflix.tv.util.LocalNavigationSoundOverlay provides navigationSoundOverlay,
        com.arflix.tv.util.LocalNavigationSoundPlayer provides dialogSoundPlayer,
    ) {
        Column(
            modifier = Modifier
            .fillMaxSize()
            // Background fills edge-to-edge (including behind transparent bars).
            .background(
                brush = if (oledBlackBackground) {
                    Brush.linearGradient(colors = listOf(Color.Black, Color.Black))
                } else if (accentGradientBackground) {
                    // Accent tint rising from the bottom edge, fading out towards the upper half.
                    val base = appBackgroundDark()
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to base,
                            0.45f to base,
                            1f to androidx.compose.ui.graphics.lerp(base, appAccent, 0.32f)
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            appBackgroundDark(),
                            appBackgroundDark(),
                            appBackgroundDark()
                        )
                    )
                }
            )
            // On mobile, push content between the status bar and navigation bar.
            // Applied AFTER background so the gradient fills behind the bars.
            // systemBarsPadding() reads live WindowInsets, so it automatically
            // becomes 0 when the player hides the bars.
            .then(if (isMobile) Modifier.systemBarsPadding() else Modifier)
            .onPreviewKeyEvent { event ->
                val soundMode = com.arflix.tv.util.navigationSoundMode(
                    isTv = !isMobile,
                    enabled = navigationSoundEnabled,
                    route = currentRoute,
                    isFullscreen = iptvFullscreen,
                    overlayOpen = navigationSoundOverlay.value,
                )
                if (soundMode != com.arflix.tv.util.NavigationSoundMode.OFF) {
                    navigationSound?.onKeyEvent(event.nativeKeyEvent, soundMode)
                }
                false
            }
        ) {
            Box(modifier = Modifier.weight(1f)) {
                AppNavigation(
                navController = navController,
                startDestination = startDestination,
                preloadedCategories = preloadedCategories,
                preloadedHeroItem = preloadedHeroItem,
                preloadedHeroLogoUrl = preloadedHeroLogoUrl,
                preloadedLogoCache = preloadedLogoCache,
                preloadedTrendingBackdropUrls = preloadedTrendingBackdropUrls,
                preloadedTrendingPosterUrls = preloadedTrendingPosterUrls,
                currentProfile = activeProfile,
                isCloudConnected = isCloudConnected,
                resolveProfileSetupRoute = {
                    when (val decision = decideTvSetup()) {
                        is TvSetupDecision.Open -> decision.route
                        TvSetupDecision.CloudUnavailable -> {
                            showCloudSetupDialog = true
                            null
                        }
                        TvSetupDecision.Skip -> null
                    }
                },
                onCloudConnectSkipped = {
                    appCoroutineScope.launch {
                        context.settingsDataStore.edit { it[CLOUD_CONNECT_DISMISSED_KEY] = true }
                    }
                },
                onSwitchProfile = {
                    appCoroutineScope.launch {
                        traktRepository.clearAllProfileCaches()
                        watchHistoryRepository.clearProfileCaches()
                        watchlistRepository.clearWatchlistCache()
                        iptvRepository.invalidateCache()
                        profileManager.setCurrentProfileId("default")
                        profileManager.setCurrentProfileName("default")
                        profileRepository.clearActiveProfile()
                    }
                },
                onTvFullscreenChanged = { fullscreen ->
                    iptvFullscreen = fullscreen
                },
                onExitApp = { showExitConfirmation = true }
                )
                if (cloudNoticeVisible && cloudNotice != null && currentRoute?.contains("player") != true) {
                    com.arflix.tv.ui.components.CloudConnectionNotice(
                        kind = cloudNotice,
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    )
                }
                if (showCloudSetupDialog) {
                    com.arflix.tv.ui.components.CloudSetupUnavailableDialog(
                        isRetrying = retryingCloudSetup,
                        onRetry = {
                            appCoroutineScope.launch {
                                retryingCloudSetup = true
                                val decision = decideTvSetup()
                                retryingCloudSetup = false
                                when (decision) {
                                    is TvSetupDecision.Open -> {
                                        showCloudSetupDialog = false
                                        navController.navigate(decision.route) { launchSingleTop = true }
                                    }
                                    TvSetupDecision.Skip -> showCloudSetupDialog = false
                                    TvSetupDecision.CloudUnavailable -> Unit
                                }
                            }
                        },
                        onSetup = {
                            appCoroutineScope.launch {
                                profileRepository.getActiveProfile()?.id?.let { profileId ->
                                    context.settingsDataStore.edit { it[tvSetupPromptedKey(profileId)] = true }
                                }
                                showCloudSetupDialog = false
                                navController.navigate(
                                    Screen.Settings.createRoute(initialSection = "iptv", openStreamNetTv = true)
                                ) { launchSingleTop = true }
                            }
                        },
                        onDismiss = { showCloudSetupDialog = false }
                    )
                }
                if (showExitConfirmation) {
                    com.arflix.tv.ui.components.ExitAppDialog(
                        onDismiss = { showExitConfirmation = false },
                        onConfirm = {
                            showExitConfirmation = false
                            onExitApp()
                        }
                    )
                }
            }
            if (showBottomBar) {
                AppBottomBar(
                currentRoute = currentRoute,
                onNavigate = { route ->
                    navController.navigate(route) {
                        popUpTo("home") { inclusive = false }
                        launchSingleTop = true
                    }
                },
                modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    LaunchedEffect(activeProfile?.id, pendingLauncherRequest) {
        val request = pendingLauncherRequest ?: return@LaunchedEffect
        if (activeProfile == null) return@LaunchedEffect

        val route = Screen.Details.createRoute(
            mediaType = request.mediaType,
            mediaId = request.mediaId,
            initialSeason = request.season,
            initialEpisode = request.episode
        )
        navController.navigate(route) {
            popUpTo(Screen.ProfileSelection.route) { inclusive = true }
            launchSingleTop = true
        }
        onConsumeLauncherRequest()
    }

    LaunchedEffect(activeProfile?.id, pendingInstallPackUrl) {
        val packUrl = pendingInstallPackUrl ?: return@LaunchedEffect
        if (activeProfile == null) return@LaunchedEffect

        val encodedUrl = java.net.URLEncoder.encode(packUrl, "UTF-8")
        val route = "settings?initialSection=catalogs&installPackUrl=$encodedUrl"
        navController.navigate(route) {
            popUpTo(Screen.ProfileSelection.route) { inclusive = true }
            launchSingleTop = true
        }
        onConsumeInstallPackUrl()
    }
}

private const val CLOUD_SETUP_PULL_TIMEOUT_MS = 10_000L

private sealed interface TvSetupDecision {
    data object Skip : TvSetupDecision
    data object CloudUnavailable : TvSetupDecision
    data class Open(val route: String) : TvSetupDecision
}

private fun enqueueFullTraktSync(context: android.content.Context) {
    val request = OneTimeWorkRequestBuilder<TraktSyncWorker>()
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .setInputData(
            workDataOf(TraktSyncWorker.INPUT_SYNC_MODE to TraktSyncWorker.SYNC_MODE_FULL)
        )
        .addTag(TraktSyncWorker.TAG)
        .build()

    WorkManager.getInstance(context).enqueueUniqueWork(
        "trakt_sync_after_auth",
        ExistingWorkPolicy.REPLACE,
        request
    )
}
