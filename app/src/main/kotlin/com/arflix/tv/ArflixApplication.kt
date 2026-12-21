package com.arflix.tv

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.imageLoader
import coil.memory.MemoryCache
import com.arflix.tv.network.OkHttpProvider
import com.arflix.tv.data.repository.AppUsageAnalyticsRepository
import com.arflix.tv.data.repository.DevicePresenceRepository
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncCoordinator
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.RealtimeSyncManager
import com.arflix.tv.data.repository.WatchlistRepository
import com.arflix.tv.data.repository.ProfileManager
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.DiagnosticsManager
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.detectDeviceType
import com.arflix.tv.worker.TraktSyncWorker
import com.arflix.tv.worker.IptvRefreshWorker
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.arflix.tv.util.settingsDataStore
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * StreamNet Application class
 */
@HiltAndroidApp
class ArflixApplication : Application(), Configuration.Provider, ImageLoaderFactory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile
    private var appImageLoader: ImageLoader? = null

    @Inject
    lateinit var workerFactory: HiltWorkerFactory
    @Inject
    lateinit var profileManager: ProfileManager
    @Inject
    lateinit var authRepository: AuthRepository
    // Lazy: CloudSyncRepository pulls in most of the repository graph (IPTV, streams, Trakt, catalogs).
    // Resolving these in the background coroutines keeps that work off the main thread during cold start.
    @Inject
    lateinit var cloudSyncRepository: Lazy<CloudSyncRepository>
    @Inject
    lateinit var cloudSyncCoordinator: Lazy<CloudSyncCoordinator>
    @Inject
    lateinit var realtimeSyncManager: Lazy<RealtimeSyncManager>
    @Inject
    lateinit var watchlistRepository: Lazy<WatchlistRepository>
    @Inject
    lateinit var appUsageAnalyticsRepository: Lazy<AppUsageAnalyticsRepository>
    @Inject
    lateinit var devicePresenceRepository: DevicePresenceRepository

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        OkHttpProvider.init(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Must run on the first launch of this version so updated installs keep the old default layout.
        com.arflix.tv.util.LiveTvLayoutDefault.get(this)
        registerActivityLifecycleCallbacks(devicePresenceRepository)

        // Initialize global DNS provider and user agent from DataStore before network calls.
        appScope.launch(Dispatchers.IO) {
            val prefs = settingsDataStore.data.first()
            val dnsKey = androidx.datastore.preferences.core.stringPreferencesKey(OkHttpProvider.DNS_PROVIDER_PREF_KEY)
            val dnsPref = prefs[dnsKey]
            val provider = OkHttpProvider.parseDnsProvider(dnsPref)
            OkHttpProvider.setDnsProvider(provider)

            val uaKey = androidx.datastore.preferences.core.stringPreferencesKey(OkHttpProvider.USER_AGENT_PREF_KEY)
            val savedUserAgent = prefs[uaKey].orEmpty()
            OkHttpProvider.setCustomUserAgent(savedUserAgent)

            runCatching { OkHttpProvider.dns.lookup("image.tmdb.org") }
        }

        DiagnosticsManager.initialize(this)

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val prefs = getSharedPreferences("arvio_crash_store", android.content.Context.MODE_PRIVATE)
                val fallbackId = java.util.UUID.randomUUID().toString()
                prefs.edit()
                    .putString("last_crash_id", fallbackId)
                    .putString("last_crash_msg", "${throwable::class.java.simpleName}: ${throwable.message?.take(200) ?: ""}")
                    .putString("last_crash_details", Log.getStackTraceString(throwable).take(12_000))
                    .putLong("last_crash_time", System.currentTimeMillis())
                    .putString("last_crash_version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    .putBoolean("has_pending_crash_report", true)
                    .commit()
            } catch (_: Throwable) {
            } finally {
                defaultHandler?.uncaughtException(thread, throwable) ?: android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
        // Initialize active profile asynchronously to avoid blocking cold start.
        appScope.launch {
            // Wire realtime push notification when realtime is enabled.
            cloudSyncRepository.get().onPushCompleted = { realtimeSyncManager.get().markPush() }
            runCatching { profileManager.initialize() }
            // Preload watchlist cache in background for instant display
            runCatching { watchlistRepository.get().getWatchlistItems() }
            delay(2_500L)
            cloudSyncCoordinator.get().start()
            if (!authRepository.getCurrentUserId().isNullOrBlank()) {
                if (BuildConfig.ENABLE_REALTIME_CLOUD_SYNC) {
                    realtimeSyncManager.get().start()
                }
                // Pull early enough that reopening the app feels like an actual
                // sync, while still letting the first frame and profile bootstrap land.
                delay(3_000L)
                runCatching { cloudSyncRepository.get().pullFromCloud() }
            }
        }

        appScope.launch {
            // Eagerly initialize Coil's DiskLruCache on a background thread
            // to avoid blocking the main thread later when Home cards start
            // loading images. The DiskLruCache.initialize() call is expensive
            // (300-400ms on first run) and heavily locks other Coil requests.
            try {
                imageLoader
            } catch (e: Exception) {
                Log.w("ArflixApplication", "Failed to initialize Coil cache", e)
            }
        }

        appScope.launch {
            // Wait for first navigation/auth restore work to start so the
            // event can include account context without delaying app launch.
            delay(3_000L)
            try {
                appUsageAnalyticsRepository.get().recordAppOpen()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ArflixApplication", "Failed to record app open analytics", e)
            }
        }

        // Observe auth state: start realtime on login, stop on logout
        appScope.launch {
            // The last state that was not just a transition, to tell a reconnect from the first start.
            var lastSettledState: AuthState? = null
            authRepository.authState.collectLatest { state ->
                when (state) {
                    is AuthState.Authenticated -> {
                        val reconnected = lastSettledState is AuthState.NotAuthenticated || lastSettledState is AuthState.Error
                        lastSettledState = state
                        delay(2_000L)
                        if (!authRepository.getCurrentUserId().isNullOrBlank()) {
                            cloudSyncCoordinator.get().start()
                            if (BuildConfig.ENABLE_REALTIME_CLOUD_SYNC) {
                                realtimeSyncManager.get().start()
                            }
                            val pull = runCatching { cloudSyncRepository.get().pullFromCloud() }.getOrNull()
                            // Screens that were open while the cloud was gone have not seen the pulled state.
                            if (reconnected && pull != null && pull != CloudSyncRepository.RestoreResult.FAILED) {
                                realtimeSyncManager.get().notifyCloudRestored()
                            }
                        }
                    }
                    AuthState.NotAuthenticated -> {
                        lastSettledState = state
                        realtimeSyncManager.get().stop()
                        cloudSyncCoordinator.get().stop()
                    }
                    is AuthState.Error -> {
                        lastSettledState = state
                        realtimeSyncManager.get().stop()
                        cloudSyncCoordinator.get().stop()
                        // The session check only runs at app start; without a retry a short server outage there
                        // would leave sync off until the app is restarted. collectLatest ends this loop as soon
                        // as the state changes (signed in, or no saved session).
                        var waitMs = AUTH_RETRY_INITIAL_DELAY_MS
                        while (true) {
                            delay(waitMs)
                            runCatching { authRepository.checkAuthState() }
                            waitMs = (waitMs * 2).coerceAtMost(AUTH_RETRY_MAX_DELAY_MS)
                        }
                    }
                    AuthState.Loading -> Unit
                }
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val isTvDevice = detectDeviceType(this) == DeviceType.TV
        val isLowRamDevice = isLowRamDevice()
        return ImageLoader.Builder(this)
            // Use the dedicated Coil HTTP client instead of the main API client.
            // Avoids logging interceptor overhead and connection pool contention.
            .okHttpClient(OkHttpProvider.coilClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    // The 2 GB Android TV dump showed Arvio spending most of
                    // its memory in native bitmap/texture allocations
                    // (255 MB native heap, 77 MB GPU cache). Use a fixed TV
                    // image budget instead of a percent of largeHeap memory so
                    // low-RAM TVs do not drift into zram pressure while rows
                    // are being scrolled.
                    .maxSizeBytes(
                        when {
                            isTvDevice && isLowRamDevice -> 32 * 1024 * 1024
                            isTvDevice -> 48 * 1024 * 1024
                            else -> 64 * 1024 * 1024
                        }
                    )
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(if (isTvDevice) 128L * 1024L * 1024L else 96L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .bitmapConfig(Bitmap.Config.RGB_565)
            // No global placeholder — card composables use their own surface
            // background color as the visual placeholder. A global placeholder
            // causes a dark-rectangle flash behind transparent clearlogo PNGs
            // on the home hero. Error = transparent so failed loads are invisible
            // (the card surface background is the fallback visual).
            .error(android.R.color.transparent)
            .components {
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
            .also { appImageLoader = it }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
        ) {
            clearImageMemoryCaches()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        clearImageMemoryCaches()
    }

    private fun clearImageMemoryCaches() {
        appImageLoader?.memoryCache?.clear()
        // Settings can replace Coil's global loader after DNS changes; clear the
        // active loader too so memory-pressure callbacks always affect what UI uses.
        runCatching { imageLoader.memoryCache?.clear() }
    }

    private fun isLowRamDevice(): Boolean {
        val activityManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
        return activityManager?.isLowRamDevice == true
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.ASSERT)
            .build()

    /**
     * Schedule periodic Trakt data sync
     */
    fun scheduleTraktSyncIfNeeded() {
        // Use INCREMENTAL sync on startup for fast app launch
        // Full sync only happens on periodic schedule or explicit user action
        val oneTimeRequest = OneTimeWorkRequestBuilder<TraktSyncWorker>()
            // Defer startup sync to keep first-run navigation and scrolling smooth.
            .setInitialDelay(2, TimeUnit.MINUTES)
            .setInputData(
                workDataOf(TraktSyncWorker.INPUT_SYNC_MODE to TraktSyncWorker.SYNC_MODE_INCREMENTAL)
            )
            .addTag(TraktSyncWorker.TAG)
            .build()

        val syncRequest = PeriodicWorkRequestBuilder<TraktSyncWorker>(
            TraktSyncWorker.SYNC_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .addTag(TraktSyncWorker.TAG)
            .build()

        WorkManager.getInstance(this).enqueueUniqueWork(
            TraktSyncWorker.WORK_NAME_ON_OPEN,
            ExistingWorkPolicy.KEEP,
            oneTimeRequest
        )

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            TraktSyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            syncRequest
        )
    }

    fun scheduleIptvRefreshIfNeeded() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val bootstrapRequest = OneTimeWorkRequestBuilder<IptvRefreshWorker>()
            .setInitialDelay(20, TimeUnit.SECONDS)
            .setConstraints(constraints)
            .setInputData(workDataOf(IptvRefreshWorker.KEY_BOOTSTRAP_IF_STALE to true))
            .addTag(IptvRefreshWorker.TAG)
            .build()

        WorkManager.getInstance(this).enqueueUniqueWork(
            IptvRefreshWorker.BOOTSTRAP_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            bootstrapRequest,
        )

        val refreshRequest = PeriodicWorkRequestBuilder<IptvRefreshWorker>(
            IptvRefreshWorker.REFRESH_INTERVAL_HOURS,
            TimeUnit.HOURS,
        )
            .setInitialDelay(IptvRefreshWorker.REFRESH_INTERVAL_HOURS, TimeUnit.HOURS)
            .setConstraints(constraints)
            .addTag(IptvRefreshWorker.TAG)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            IptvRefreshWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            refreshRequest,
        )
    }

    companion object {
        lateinit var instance: ArflixApplication
            private set

        fun trimImageMemory() {
            if (::instance.isInitialized) {
                instance.clearImageMemoryCaches()
            }
        }
    }
}
// Retry of the cloud session check after it failed at app start: first after 15 seconds, then doubling up to 5 minutes.
private const val AUTH_RETRY_INITIAL_DELAY_MS = 15_000L
private const val AUTH_RETRY_MAX_DELAY_MS = 300_000L
