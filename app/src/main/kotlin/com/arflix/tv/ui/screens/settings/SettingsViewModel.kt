package com.arflix.tv.ui.screens.settings

import com.arflix.tv.util.ProfileSettingName
import com.arflix.tv.util.profileBooleanSettingKey
import com.arflix.tv.util.profileStringSettingKey
import com.arflix.tv.util.readProfileBoolean
import com.arflix.tv.util.readProfileStringOrNull
import com.arflix.tv.util.deviceDisplayDataStore
import android.content.Context
import android.graphics.Bitmap
import coil.Coil
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arflix.tv.BuildConfig
import com.arflix.tv.R
import com.arflix.tv.server.AiKeyConfigServer
import com.arflix.tv.ui.screens.home.HomeForYouSource
import com.arflix.tv.ui.screens.player.SubtitleAiModel
import com.arflix.tv.ui.screens.player.SubtitleFontOption
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.DeviceIpAddress
import com.arflix.tv.util.DiagnosticsManager
import com.arflix.tv.util.QrCodeGenerator
import com.arflix.tv.data.api.TraktDeviceCode
import com.arflix.tv.data.model.Addon
import com.arflix.tv.data.model.CatalogConfig
import com.arflix.tv.data.model.CatalogDiscoveryResult
import com.arflix.tv.data.model.CatalogKind
import com.arflix.tv.data.model.CatalogPackManifest
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.model.Profile
import com.arflix.tv.data.model.hasSettingsPin
import com.arflix.tv.data.model.requiresSettingsPin
import com.arflix.tv.data.model.QualityFilterConfig
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CatalogDiscoveryRepository
import com.arflix.tv.data.repository.CatalogRepository
import com.arflix.tv.data.repository.CollectionTemplateManifest
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.HomeServerConnection
import com.arflix.tv.data.repository.HomeServerKind
import com.arflix.tv.data.repository.HomeServerCodeAuthPhase
import com.arflix.tv.data.repository.HomeServerRepository
import com.arflix.tv.data.repository.PlexPinAuthSession
import com.arflix.tv.data.repository.IptvConfig
import com.arflix.tv.data.repository.IptvRepository
import com.arflix.tv.data.repository.configuredIptvPlaylistCount
import com.arflix.tv.data.repository.configuredStreamNetTvPlaylist
import com.arflix.tv.data.repository.ensureStreamNetTvPreset
import com.arflix.tv.data.repository.streamNetLoginHost
import com.arflix.tv.data.repository.isStreamNetTvPlaylist
import com.arflix.tv.data.repository.normalizeIptvSortOrder
import com.arflix.tv.data.repository.IptvPlaylistEntry
import com.arflix.tv.data.repository.LauncherContinueWatchingRepository
import com.arflix.tv.data.repository.MediaRepository
import com.arflix.tv.data.repository.ProfileManager
import com.arflix.tv.data.repository.ProfileRepository
import com.arflix.tv.data.repository.StreamRepository
import com.arflix.tv.data.repository.isEnabledVodStreamingAddon
import com.arflix.tv.data.repository.TvDeviceAuthRepository
import com.arflix.tv.data.repository.TvDeviceAuthSession
import com.arflix.tv.data.repository.TvDeviceAuthStatusType
import com.arflix.tv.data.repository.TraktRepository
import com.arflix.tv.data.repository.TraktSyncService
import com.arflix.tv.data.repository.WatchlistRepository
import com.arflix.tv.data.repository.offline.OfflineDownloadItem
import com.arflix.tv.data.repository.offline.OfflineDownloadRepository
import com.arflix.tv.network.OkHttpProvider
import com.arflix.tv.data.repository.SyncProgress
import com.arflix.tv.data.repository.STREAMING_REGION_AUTO
import com.arflix.tv.data.repository.normalizeStreamingRegionSetting
import com.arflix.tv.data.repository.SyncStatus
import com.arflix.tv.data.repository.SyncResult
import com.arflix.tv.ui.components.CARD_LAYOUT_MODE_LANDSCAPE
import com.arflix.tv.ui.components.catalogueRowLayoutPreferencePrefixFor
import com.arflix.tv.ui.components.normalizeCardLayoutMode
import com.arflix.tv.updater.ApkDownloader
import com.arflix.tv.updater.ApkInstaller
import com.arflix.tv.updater.AppUpdate
import com.arflix.tv.updater.AppUpdateRepository
import com.arflix.tv.updater.UpdatePreferences
import com.arflix.tv.updater.VersionUtils
import com.arflix.tv.util.AuthEmailValidator
import com.arflix.tv.util.DeviceType
import com.arflix.tv.util.detectPhysicalDeviceType
import com.arflix.tv.util.LAST_APP_LANGUAGE_KEY
import com.arflix.tv.util.PinUtil
import com.arflix.tv.util.settingsDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject

enum class ToastType {
    SUCCESS, ERROR, INFO
}

data class AiKeyServerState(
    val isActive: Boolean = false,
    val serverUrl: String? = null,
    val qrBitmap: Bitmap? = null,
    val keyReceived: Boolean = false
)

data class SettingsUiState(
    val defaultSubtitle: String = "Off",
    val subtitleOptions: List<String> = emptyList(),
    val defaultAudioLanguage: String = "Auto (Original)",
    val audioLanguageOptions: List<String> = emptyList(),
    val cardLayoutMode: String = CARD_LAYOUT_MODE_LANDSCAPE,
    val liveTvLayoutMode: String = "streamnet",
    val liveTvNetflixTitleSize: String = "Normal",
    val liveTvNetflixDescriptionSize: String = "Normal",
    val liveTvClassicTitleSize: String = "Normal",
    val liveTvClassicDescriptionSize: String = "Normal",
    val liveTvShowChannelNumbers: Boolean = false,
    val frameRateMatchingMode: String = "Off",
    val autoPlayNext: Boolean = true,
    val autoPlaySingleSource: Boolean = true,
    val autoPlayMinQuality: String = "Any",
    val dnsProvider: String = "System DNS",
    val dnsProviderOptions: List<String> = listOf("System DNS", "Cloudflare", "Google", "AdGuard"),
    val customUserAgent: String = "",
    val subtitleSize: String = "Medium",
    val subtitleColor: String = "White",
    val subtitleStyle: String = "Bold",
    val subtitleFont: String = SubtitleFontOption.DEFAULT_PREFERENCE,
    val subtitleOffset: String = "Bottom",
    val subtitleStylized: Boolean = true,
    val filterSubtitlesByLanguage: Boolean = true,
    val secondarySubtitle: String = "Off",
    val trailerAutoPlay: Boolean = false,
    val trailerSoundEnabled: Boolean = false,
    val trailerDelaySeconds: Int = 2,
    val trailerInCards: Boolean = true,
    val trailerCinemaMode: Boolean = false,
    val showBudget: Boolean = true,
    val showCertification: Boolean = true,
    val autoScrollHomeOverview: Boolean = false,
    val showEpisodeRatings: Boolean = true,
    // Volume boost in decibels (0 = off, up to 15 dB). Applied via system LoudnessEnhancer
    // attached to the ExoPlayer audio session. Issue #88.
    val volumeBoostDb: Int = 0,
    val showLoadingStats: Boolean = true,
    val diagnosticsSharingEnabled: Boolean = true,
    val includeSpecials: Boolean = false,
    val isLoggedIn: Boolean = false,
    val accountEmail: String? = null,
    val showCloudPairDialog: Boolean = false,
    val cloudUserCode: String? = null,
    val cloudVerificationUrl: String? = null,
    @androidx.annotation.StringRes val cloudAuthStatusMessage: Int? = null,
    val showCloudEmailPasswordDialog: Boolean = false,
    val isCloudAuthWorking: Boolean = false,
    val cloudEmailPasswordError: String? = null,
    val isForceCloudSyncing: Boolean = false,
    val lastCloudSyncStatus: String? = null,
    val shouldSwitchProfile: Boolean = false,
    val watchlistCount: Int = 0,
    val historyCount: Int = 0,
    // Trakt
    val isTraktAuthenticated: Boolean = false,
    val traktCode: TraktDeviceCode? = null,
    val isTraktAuthStarting: Boolean = false,
    val isTraktPolling: Boolean = false,
    val traktExpiration: String? = null,
    val traktUsername: String? = null,
    // MDBList (alternative remote sync provider)
    val isMdbListConnected: Boolean = false,
    val mdbListConnecting: Boolean = false,
    val mdbListUsername: String? = null,
    // Simkl (alternative remote sync provider)
    val isSimklConnected: Boolean = false,
    val isSimklAuthStarting: Boolean = false,
    val isSimklPolling: Boolean = false,
    val simklUserCode: String? = null,
    val simklVerificationUrl: String? = null,
    val simklUsername: String? = null,
    val trackingWatchlistReadMode: com.arflix.tv.data.repository.sync.TrackingReadMode =
        com.arflix.tv.data.repository.sync.TrackingReadMode.AUTO,
    val trackingContinueReadMode: com.arflix.tv.data.repository.sync.TrackingReadMode =
        com.arflix.tv.data.repository.sync.TrackingReadMode.AUTO,
    val trackingWatchedReadMode: com.arflix.tv.data.repository.sync.TrackingReadMode =
        com.arflix.tv.data.repository.sync.TrackingReadMode.AUTO,
    val trackingWriteToTrakt: Boolean = false,
    val trackingWriteToSimkl: Boolean = false,
    // Trakt Sync
    val isSyncing: Boolean = false,
    val syncProgress: SyncProgress = SyncProgress(),
    val lastSyncTime: String? = null,
    val syncedMovies: Int = 0,
    val syncedEpisodes: Int = 0,
    // IPTV
    val iptvM3uUrl: String = "",
    val iptvEpgUrl: String = "",
    val iptvPlaylists: List<IptvPlaylistEntry> = emptyList(),
    val iptvStalkerUrl: String = "",
    val iptvStalkerMac: String = "",
    val iptvShowSpecialCategories: Boolean = true,
    val iptvOnlyMode: Boolean = true,
    val iptvVodSearchEnabled: Boolean = true,
    val iptvSortOrder: String = "provider",
    val iptvChannelCount: Int = 0,
    val isIptvLoading: Boolean = false,
    val iptvError: String? = null,
    val iptvStatusMessage: String? = null,
    val iptvStatusType: ToastType = ToastType.INFO,
    val iptvProgressText: String? = null,
    val iptvProgressPercent: Int = 0,
    val iptvSelectedPlaylistId: String? = null,
    val iptvAvailableGroups: List<String> = emptyList(),
    val iptvHiddenGroups: List<String> = emptyList(),
    val iptvGroupOrder: List<String> = emptyList(),
    val iptvVodCategories: List<IptvRepository.XtreamVodCategoryInfo> = emptyList(),
    val iptvSeriesCategories: List<IptvRepository.XtreamSeriesCategoryInfo> = emptyList(),
    val iptvExcludedVodCategoryIds: List<String> = emptyList(),
    val iptvExcludedSeriesCategoryIds: List<String> = emptyList(),
    val isIptvVodCategoriesLoading: Boolean = false,
    val offlineDownloads: List<OfflineDownloadItem> = emptyList(),
    // App updates
    val isSelfUpdateSupported: Boolean = true,
    val updateStatus: com.arflix.tv.updater.UpdateStatus = com.arflix.tv.updater.UpdateStatus.Idle,
    val showAppUpdateDialog: Boolean = false,
    val showUnknownSourcesDialog: Boolean = false,
    // Catalogs
    val catalogs: List<CatalogConfig> = emptyList(),
    val catalogSearchQuery: String = "",
    val catalogSearchResults: List<CatalogDiscoveryResult> = emptyList(),
    val isCatalogSearching: Boolean = false,
    val catalogSearchError: String? = null,
    val pendingPackManifest: CatalogPackManifest? = null,
    val pendingPackUrl: String? = null,
    val isPackLoading: Boolean = false,
    val packError: String? = null,
    // Addons
    val addons: List<Addon> = emptyList(),
    val isRefreshingAddons: Boolean = false,
    val torrServerBaseUrl: String = "",
    val homeServerConnection: HomeServerConnection? = null,
    val homeServerConnections: List<HomeServerConnection> = emptyList(),
    val isHomeServerConnecting: Boolean = false,
    val homeServerError: String? = null,
    val plexHomeServerAuth: PlexPinAuthSession? = null,
    val isPlexHomeServerPolling: Boolean = false,
    val homeServerCodeAuthPhase: HomeServerCodeAuthPhase? = null,
    // Content language (TMDB metadata)
    val contentLanguage: String = "de-DE",
    val streamingRegion: String = STREAMING_REGION_AUTO,
    // Device mode override
    val deviceModeOverride: String = "auto",
    // Skip profile selection
    val skipProfileSelection: Boolean = false,
    val settingsLockEnabled: Boolean = false,
    val hasSettingsPin: Boolean = false,
    val oledBlackBackground: Boolean = false,
    val accentGradientBackground: Boolean = false,
    val clockFormat: String = "24h",
    val qualityFilters: List<QualityFilterConfig> = emptyList(),
    // Spoiler blur â€” blur unwatched episode card images and hide synopsis
    val spoilerBlurEnabled: Boolean = false,
    // Accent color — user-selectable theme colour for focus rings, buttons, and selected items
    val accentColor: String = "Orange",
    val qualityFilterPresetLabel: String = "OFF",
    // Toast
    val toastMessage: String? = null,
    val toastType: ToastType = ToastType.INFO,
    // AI Subtitles
    val subtitleAiEnabled: Boolean = false,
    val subtitleAiAutoSelect: Boolean = false,
    val subtitleAiFindBestMatch: Boolean = false,
    val subtitlePreloadEnabled: Boolean = true,
    val dolbyVisionCompatEnabled: Boolean = true,
    val subtitleAiApiKey: String = "",
    val subtitleAiModel: SubtitleAiModel = SubtitleAiModel.GROQ_LLAMA_70B,
    val subtitleRemoveHearingImpaired: Boolean = true,
    val aiKeyServerState: AiKeyServerState = AiKeyServerState(),
    val smoothScrolling: Boolean = true,
    val homeBillboard: Boolean = false,
    val homeBillboardSource: String = "mix",
    val tvUiScalePercent: Int = 100,
    val tvNavigationSoundEnabled: Boolean = true
)

internal fun SettingsUiState.withIptvConnecting(message: String): SettingsUiState = copy(
    isIptvLoading = true,
    iptvError = null,
    iptvStatusMessage = message,
    iptvStatusType = ToastType.INFO,
    iptvProgressText = message,
    iptvProgressPercent = 0,
)

internal fun shouldUseDirectCloudAuth(deviceType: DeviceType): Boolean = deviceType.isTouchDevice()

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profileManager: ProfileManager,
    private val traktRepository: TraktRepository,
    private val streamRepository: StreamRepository,
    private val mediaRepository: MediaRepository,
    private val catalogRepository: CatalogRepository,
    private val catalogDiscoveryRepository: CatalogDiscoveryRepository,
    private val iptvRepository: IptvRepository,
    private val homeServerRepository: HomeServerRepository,
    private val watchlistRepository: WatchlistRepository,
    private val authRepository: AuthRepository,
    private val profileRepository: ProfileRepository,
    private val tvDeviceAuthRepository: TvDeviceAuthRepository,
    private val traktSyncService: TraktSyncService,
    private val cloudSyncRepository: CloudSyncRepository,
    private val launcherContinueWatchingRepository: LauncherContinueWatchingRepository,
    private val appUpdateRepository: AppUpdateRepository,
    private val updatePreferences: UpdatePreferences,
    private val apkDownloader: ApkDownloader,
    private val updateStatusManager: com.arflix.tv.updater.UpdateStatusManager,
    private val mdbListRepository: com.arflix.tv.data.repository.MdbListRepository,
    private val syncProviderStore: com.arflix.tv.data.repository.sync.SyncProviderStore,
    private val watchHistoryRepository: com.arflix.tv.data.repository.WatchHistoryRepository,
    private val simklAuthManager: com.arflix.tv.data.repository.simkl.SimklAuthManager,
    private val offlineDownloadRepository: OfflineDownloadRepository
) : ViewModel() {
    private val usesDirectCloudAuth: Boolean
        get() = shouldUseDirectCloudAuth(detectPhysicalDeviceType(context))

    private fun visibleCatalogs(catalogs: List<CatalogConfig>): List<CatalogConfig> {
        return catalogs.filter { config ->
            when (config.kind) {
                CatalogKind.COLLECTION -> false
                CatalogKind.COLLECTION_RAIL -> CollectionTemplateManifest.isValidCollectionConfig(config)
                else -> true
            }
        }
    }

    private suspend fun settingsCatalogs(): List<CatalogConfig> {
        val defaults = mediaRepository.getDefaultCatalogConfigs()
        catalogRepository.ensurePreinstalledDefaults(defaults)
        val addons = streamRepository.installedAddons.first()
        return visibleCatalogs(catalogRepository.getCatalogsForSettings(defaults, addons))
    }

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private fun contentLanguageKey() = profileManager.profileStringKey("content_language")
    private fun streamingRegionKey() = profileManager.profileStringKey("streaming_region")

    private fun defaultSubtitleKey() = profileManager.profileStringKey("default_subtitle")
    private fun defaultSubtitleKeyFor(profileId: String) = profileManager.profileStringKeyFor(profileId, "default_subtitle")
    private fun subtitleSettingsUpdatedAtKey() = profileManager.profileStringKey("subtitle_settings_updated_at")
    private fun defaultAudioLanguageKey() = profileManager.profileStringKey("default_audio_language")
    private fun defaultAudioLanguageKeyFor(profileId: String) = profileManager.profileStringKeyFor(profileId, "default_audio_language")
    private fun subtitleUsageKey() = profileManager.profileStringKey("subtitle_usage_v1")
    private fun cardLayoutModeKey() = profileManager.profileStringKey("card_layout_mode")
    private fun cardLayoutModeKeyFor(profileId: String) = profileManager.profileStringKeyFor(profileId, "card_layout_mode")
    private fun liveTvLayoutModeKey() = profileManager.profileStringKey("live_tv_layout_mode")
    private fun liveTvNetflixTitleSizeKey() = profileManager.profileStringKey("live_tv_netflix_title_size")
    private fun liveTvNetflixDescriptionSizeKey() = profileManager.profileStringKey("live_tv_netflix_description_size")
    private fun liveTvClassicTitleSizeKey() = profileManager.profileStringKey("live_tv_classic_title_size")
    private fun liveTvClassicDescriptionSizeKey() = profileManager.profileStringKey("live_tv_classic_description_size")
    private fun liveTvShowChannelNumbersKey() = profileManager.profileBooleanKey("live_tv_show_channel_numbers")
    private fun frameRateMatchingModeKey() = profileManager.profileStringKey("frame_rate_matching_mode")
    private fun frameRateMatchingModeKeyFor(profileId: String) = profileManager.profileStringKeyFor(profileId, "frame_rate_matching_mode")
    private fun autoPlayNextKey() = profileManager.profileBooleanKey("auto_play_next")
    private fun autoPlayNextKeyFor(profileId: String) = profileManager.profileBooleanKeyFor(profileId, "auto_play_next")
    private fun autoPlaySingleSourceKey() = profileManager.profileBooleanKey("auto_play_single_source")
    private fun autoPlaySingleSourceKeyFor(profileId: String) = profileManager.profileBooleanKeyFor(profileId, "auto_play_single_source")
    private fun autoPlayMinQualityKey() = profileManager.profileStringKey("auto_play_min_quality")
    private fun autoPlayMinQualityKeyFor(profileId: String) = profileManager.profileStringKeyFor(profileId, "auto_play_min_quality")
    private fun trailerAutoPlayKey() = profileManager.profileBooleanKey("trailer_auto_play")
    private fun trailerSoundEnabledKey() = profileManager.profileBooleanKey("trailer_sound_enabled")
    private fun trailerDelayKey() = profileManager.profileStringKey("trailer_delay_seconds")
    private fun trailerInCardsKey() = profileManager.profileBooleanKey("trailer_in_cards")
    private fun trailerCinemaModeKey() = profileManager.profileBooleanKey("trailer_cinema_mode")
    private fun showBudgetKey() = profileManager.profileBooleanKey("show_budget_on_home")
    private fun showCertificationKey() = profileManager.profileBooleanKey("show_certification")
    private fun autoScrollHomeOverviewKey() = profileManager.profileBooleanKey("auto_scroll_home_overview")
    private fun showEpisodeRatingsKey() = profileManager.profileBooleanKey("show_episode_ratings")
    private fun clockFormatKey() = profileManager.profileStringKey("clock_format")
    private fun accentColorKey() = profileManager.profileStringKey("accent_color")
    private fun smoothScrollingKey() = profileManager.profileBooleanKey("smooth_scrolling")
    private fun homeBillboardKey() = profileManager.profileBooleanKey("home_billboard")
    private fun homeBillboardSourceKey() = profileManager.profileStringKey("home_billboard_source")
    private fun spoilerBlurKey() = profileManager.profileBooleanKey("spoiler_blur")
    // Stored as a string because ProfileManager has no int helper and we only persist
    // a handful of discrete dB values. Parsed back to Int on read.
    private fun volumeBoostDbKey() = profileManager.profileStringKey("volume_boost_db")
    private fun showLoadingStatsKey() = profileManager.profileBooleanKey("show_loading_stats")

    private fun subtitleSizeKey() = profileManager.profileStringKey("subtitle_size")
    private fun subtitleColorKey() = profileManager.profileStringKey("subtitle_color")
    private fun subtitleOffsetKey() = profileManager.profileStringKey("subtitle_offset")
    private fun subtitleStyleKey() = profileManager.profileStringKey("subtitle_style")
    private fun subtitleFontKey() = profileManager.profileStringKey("subtitle_font")
    private fun subtitleStylizedKey() = profileManager.profileBooleanKey("subtitle_stylized")
    private fun filterSubtitlesByLanguageKey() = profileManager.profileBooleanKey("filter_subtitles_by_lang")
    private fun secondarySubtitleKey() = profileManager.profileStringKey("secondary_subtitle")
    private val dnsProviderKey = stringPreferencesKey(OkHttpProvider.DNS_PROVIDER_PREF_KEY)
    private val customUserAgentKey = stringPreferencesKey(OkHttpProvider.USER_AGENT_PREF_KEY)
    private fun includeSpecialsKey() = profileManager.profileBooleanKey("include_specials")
    private val qualityFiltersKey = stringPreferencesKey("quality_filters")

    // AI subtitle settings: the *LegacyKey values are the pre-2.6.023 device-wide fallback; the API key stays global
    private val subtitleAiEnabledLegacyKey = booleanPreferencesKey("subtitle_ai_enabled")
    private val subtitleAiAutoSelectLegacyKey = booleanPreferencesKey("subtitle_ai_auto_select")
    private val subtitleAiFindBestMatchLegacyKey = booleanPreferencesKey("subtitle_ai_find_best_match")
    private val subtitlePreloadEnabledLegacyKey = booleanPreferencesKey("subtitle_preload_enabled")
    private val dolbyVisionCompatKey = booleanPreferencesKey("dolby_vision_compat")
    private val subtitleAiApiKeyKey = stringPreferencesKey("subtitle_ai_api_key")
    private val subtitleAiModelLegacyKey = stringPreferencesKey("subtitle_ai_model")
    private val subtitleRemoveHearingImpairedLegacyKey = booleanPreferencesKey("subtitle_remove_hearing_impaired")
    private fun profileFlag(name: String) = profileBooleanSettingKey(profileManager.getProfileIdSync(), name)
    private fun includeSpecialsKeyFor(profileId: String) = profileManager.profileBooleanKeyFor(profileId, "include_specials")
    private val gson = Gson()
    private var lastObservedIptvM3u: String = ""
    private var lastObservedStalkerUrl: String = ""

    private var traktPollingJob: Job? = null
    private var simklPollingJob: Job? = null
    private var traktStartupJob: Job? = null
    private var loadSettingsJob: Job? = null
    private var integrationMetadataJob: Job? = null
    private var syncSummaryJob: Job? = null
    private var plexHomeServerPollingJob: Job? = null
    private var plexHomeServerUrl: String? = null
    private var plexHomeServerDisplayName: String? = null
    private var iptvLoadJob: Job? = null
    private var iptvGroupLoadJob: Job? = null
    private var iptvPlaylistAccountInfoJob: Job? = null
    private var catalogSearchJob: Job? = null
    private var settingsCloudSyncJob: Job? = null
    private var aiKeyServer: AiKeyConfigServer? = null
    private var lastCloudSyncedUserId: String? = null
    private var cloudDeviceCode: String? = null
    private var cloudUserCode: String? = null
    private var cloudVerificationUrl: String? = null
    private var cloudPollIntervalMs: Long = 800L
    private var cloudExpiresAtMs: Long = 0L
    private var cloudPollingJob: Job? = null
    private var pendingProfileSwitchAfterCloudLogin: Boolean = false
    private var observedProfileId: String? = null
    private var hasObservedIptvConfig: Boolean = false
    private var lastObservedIptvConfigSignature: String? = null

    private enum class CloudRestoreResult {
        RESTORED,
        NO_BACKUP,
        FAILED
    }

    private fun launchSettingsTask(flow: String, block: suspend () -> Unit): Job =
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.recordException(
                    throwable = error,
                    context = mapOf("error_area" to "Settings", "settings_flow" to flow)
                )
            }
        }

    private enum class QualityFilterPreset(
        val label: String,
        val filterId: String?,
        val regexPattern: String?
    ) {
        OFF(label = "OFF", filterId = null, regexPattern = null),
        HD_1080_PLUS(
            label = "1080p+",
            filterId = "preset_quality_1080_plus",
            regexPattern = "(?:360|480|576|720)p|cam|hdcam|hdts|hdtc|telesync|telecine|ts|tc|screener|scr|sd"
        ),
        HD_1080_ONLY(
            label = "1080p only",
            filterId = "preset_quality_1080_only",
            regexPattern = "(?:2160|4k|uhd)|(?:360|480|576|720)p|cam|hdcam|hdts|hdtc|telesync|telecine|ts|tc|screener|scr|sd"
        ),
        HD_720_PLUS(
            label = "720p+",
            filterId = "preset_quality_720_plus",
            regexPattern = "(?:360|480|576)p|cam|hdcam|hdts|hdtc|telesync|telecine|ts|tc|screener|scr|sd"
        ),
        CUSTOM(label = "CUSTOM", filterId = null, regexPattern = null);

        fun toFilters(): List<QualityFilterConfig> {
            if (this == OFF || this == CUSTOM || filterId == null || regexPattern == null) return emptyList()
            return listOf(
                QualityFilterConfig(
                    id = filterId,
                    deviceName = "Preset: $label",
                    regexPattern = regexPattern,
                    enabled = true
                )
            )
        }
    }

    init {
        _uiState.value = _uiState.value.copy(
            diagnosticsSharingEnabled = DiagnosticsManager.isReportingEnabled(context)
        )
        loadSettings()
        viewModelScope.launch {
            context.deviceDisplayDataStore.data.collect { preferences ->
                _uiState.value = _uiState.value.copy(
                    tvNavigationSoundEnabled = preferences[com.arflix.tv.util.TV_NAVIGATION_SOUND_KEY] ?: true,
                    tvUiScalePercent = com.arflix.tv.util.normalizeTvUiScalePercent(
                        preferences[com.arflix.tv.util.TV_UI_SCALE_PERCENT_KEY] ?: 100
                    )
                )
            }
        }
        observeProfileChanges()
        observeProfileSecurity()
        observeAddons()
        observeTorrServer()
        observeHomeServer()
        observeSyncState()
        observeAuthState()
        observeIptvConfig()
        observeIptvGroupPrefs()
        observeOfflineDownloads()
        initializeCatalogs()
        observeCatalogs()
        initializeUpdaterState()
        checkForAppUpdates(force = false, showNoUpdateFeedback = false)
    }

    private fun observeIptvGroupPrefs() {
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                iptvRepository.observeHiddenGroups(),
                iptvRepository.observeGroupOrder()
            ) { hidden, order -> Pair(hidden, order) }
            .collect { (hidden, order) ->
                _uiState.value = _uiState.value.copy(
                    iptvHiddenGroups = hidden,
                    iptvGroupOrder = order
                )
            }
        }
    }

    private fun observeOfflineDownloads() {
        viewModelScope.launch {
            offlineDownloadRepository.downloads.collect { downloads ->
                _uiState.value = _uiState.value.copy(offlineDownloads = downloads)
            }
        }
    }

    fun removeOfflineDownload(id: String) {
        offlineDownloadRepository.remove(id)
    }

    fun pauseOfflineDownload(id: String) {
        offlineDownloadRepository.pause(id)
    }

    fun resumeOfflineDownload(id: String) {
        offlineDownloadRepository.resume(id)
    }

    private fun initializeUpdaterState() {
        _uiState.value = _uiState.value.copy(
            isSelfUpdateSupported = appUpdateRepository.supportsSelfUpdate()
        )
        // If the app was updated to a new version, clear any previously ignored tag
        // so future updates are shown again.
        viewModelScope.launch {
            val ignoredTag = updatePreferences.ignoredTag.first()
            if (ignoredTag != null) {
                val installedVersion = appUpdateRepository.getInstalledVersionName()
                val ignoredNormalized = com.arflix.tv.updater.VersionUtils.normalize(ignoredTag)
                val installedNormalized = com.arflix.tv.updater.VersionUtils.normalize(installedVersion)
                if (ignoredNormalized == installedNormalized || !com.arflix.tv.updater.VersionUtils.isRemoteNewer(ignoredTag, installedVersion)) {
                    updatePreferences.setIgnoredTag(null)
                }
            }
        }

        viewModelScope.launch {
            updateStatusManager.status.collect { status ->
                _uiState.value = _uiState.value.copy(
                    updateStatus = status
                )
            }
        }
    }

    fun setDiagnosticsSharingEnabled(enabled: Boolean) {
        DiagnosticsManager.setReportingEnabled(context, enabled)
        _uiState.value = _uiState.value.copy(diagnosticsSharingEnabled = enabled)
    }

    private fun observeProfileSecurity() {
        viewModelScope.launch {
            profileRepository.activeProfile.collect { profile ->
                _uiState.value = _uiState.value.copy(
                    settingsLockEnabled = profile?.requiresSettingsPin() == true,
                    hasSettingsPin = profile?.hasSettingsPin() == true
                )
            }
        }
    }

    fun setSettingsLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val profile = profileRepository.getActiveProfile() ?: return@launch
            if (enabled && !profile.hasSettingsPin()) return@launch
            profileRepository.updateProfile(
                profile.copy(
                    settingsLocked = enabled,
                    settingsLockUpdatedAt = System.currentTimeMillis()
                )
            )
            _uiState.value = _uiState.value.copy(
                toastMessage = context.getString(
                    if (enabled) R.string.settings_lock_enabled_toast
                    else R.string.settings_lock_disabled_toast
                ),
                toastType = ToastType.SUCCESS
            )
        }
    }

    fun setupSettingsPin(pin: String) {
        if (!PinUtil.isValidPin(pin)) return
        viewModelScope.launch {
            val profile = profileRepository.getActiveProfile() ?: return@launch
            profileRepository.updateProfile(
                profile.copy(
                    settingsPin = PinUtil.hashPin(pin),
                    settingsLocked = true,
                    settingsLockUpdatedAt = System.currentTimeMillis()
                )
            )
            _uiState.value = _uiState.value.copy(
                toastMessage = context.getString(R.string.settings_pin_saved_toast),
                toastType = ToastType.SUCCESS
            )
        }
    }

    private fun loadSettings() {
        loadSettingsJob?.cancel()
        integrationMetadataJob?.cancel()
        syncSummaryJob?.cancel()
        loadSettingsJob = viewModelScope.launch {
            val loadProfileId = profileManager.getProfileIdSync()
            // Load local preferences first
            val prefs = context.settingsDataStore.data.first()
            var defaultSub = prefs[defaultSubtitleKey()] ?: "Off"
            val defaultAudio = prefs[defaultAudioLanguageKey()] ?: "Auto (Original)"
            val cardLayoutMode = normalizeCardLayoutMode(prefs[cardLayoutModeKey()])
            val liveTvLayoutMode = normalizeLiveTvLayoutMode(prefs[liveTvLayoutModeKey()])
            val liveTvNetflixTitleSize = normalizeLiveTvInfoTextSize(prefs[liveTvNetflixTitleSizeKey()])
            val liveTvNetflixDescriptionSize = normalizeLiveTvInfoTextSize(prefs[liveTvNetflixDescriptionSizeKey()])
            val liveTvClassicTitleSize = normalizeLiveTvInfoTextSize(prefs[liveTvClassicTitleSizeKey()])
            val liveTvClassicDescriptionSize = normalizeLiveTvInfoTextSize(prefs[liveTvClassicDescriptionSizeKey()])
            val liveTvShowChannelNumbers = prefs[liveTvShowChannelNumbersKey()] ?: false
            val frameRateMode = normalizeFrameRateMode(prefs[frameRateMatchingModeKey()])
            val deviceModeOverride = prefs[com.arflix.tv.util.DEVICE_MODE_OVERRIDE_KEY] ?: "auto"
            val skipProfileSelection = prefs[com.arflix.tv.util.SKIP_PROFILE_SELECTION_KEY] ?: false
            val oledBlackBackground = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.OLED_BLACK_BACKGROUND,
                com.arflix.tv.util.OLED_BLACK_BACKGROUND_KEY, false
            )
            val accentGradientBackground = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.ACCENT_GRADIENT_BACKGROUND,
                com.arflix.tv.util.ACCENT_GRADIENT_BACKGROUND_KEY, false
            )
            val contentLang = com.arflix.tv.util.normalizeAppLanguage(prefs[contentLanguageKey()])
            // Apply content language to MediaRepository immediately
            mediaRepository.contentLanguage = contentLang
            val streamingRegion = normalizeStreamingRegionSetting(prefs[streamingRegionKey()])
            mediaRepository.streamingRegionSetting = streamingRegion
            var autoPlay = prefs[autoPlayNextKey()] ?: true
            var autoPlaySingleSource = prefs[autoPlaySingleSourceKey()] ?: true
            // Ensure defaults are persisted on first launch so they're never ambiguous
            if (prefs[autoPlaySingleSourceKey()] == null) {
                autoPlaySingleSource = true
                context.settingsDataStore.edit { it[autoPlaySingleSourceKey()] = true }
            }
            if (prefs[autoPlayNextKey()] == null) {
                context.settingsDataStore.edit { it[autoPlayNextKey()] = true }
            }
            val autoPlayMinQuality = normalizeAutoPlayMinQuality(prefs[autoPlayMinQualityKey()])
            val trailerAutoPlay = prefs[trailerAutoPlayKey()] ?: false
            val trailerSoundEnabled = prefs[trailerSoundEnabledKey()] ?: false
            val trailerDelaySeconds = prefs[trailerDelayKey()]?.toIntOrNull() ?: 2
            val trailerInCards = prefs[trailerInCardsKey()] ?: true
            val trailerCinemaMode = prefs[trailerCinemaModeKey()] ?: false
            val spoilerBlurEnabled = prefs[spoilerBlurKey()] ?: false
            val showBudget = prefs[showBudgetKey()] ?: true
            val showCertification = prefs[showCertificationKey()] ?: true
            val autoScrollHomeOverview = prefs[autoScrollHomeOverviewKey()] ?: false
            val showEpisodeRatings = prefs[showEpisodeRatingsKey()] ?: true
            val clockFormat = prefs[clockFormatKey()] ?: "24h"
            // One-time migration: read old "focus_border_color" key if new "accent_color" is absent
            val OLD_FOCUS_BORDER_COLOR_KEY = stringPreferencesKey("focus_border_color")
            val legacyColor = prefs[OLD_FOCUS_BORDER_COLOR_KEY]
            val accentColor = prefs[accentColorKey()]
                ?: prefs[com.arflix.tv.util.ACCENT_COLOR_KEY]
                ?: legacyColor
                ?: "Orange"
            // Schedule async migration to copy old key → new key and delete old
            if (legacyColor != null) {
                viewModelScope.launch {
                    context.settingsDataStore.edit {
                        val old = it[OLD_FOCUS_BORDER_COLOR_KEY] ?: return@edit
                        it[com.arflix.tv.util.ACCENT_COLOR_KEY] = old
                        it.remove(OLD_FOCUS_BORDER_COLOR_KEY)
                    }
                }
            }
            val volumeBoostDb = prefs[volumeBoostDbKey()]?.toIntOrNull()?.coerceIn(0, 15) ?: 0
            val showLoadingStats = prefs[showLoadingStatsKey()] ?: true
            val smoothScrolling = prefs[smoothScrollingKey()] ?: true
            val homeBillboard = prefs[homeBillboardKey()] ?: false
            val homeBillboardSource = HomeForYouSource.fromKey(prefs[homeBillboardSourceKey()]).key
            val iptvVodSearchEnabled = iptvRepository.isVodSearchEnabled()

            val subtitleSize = prefs[subtitleSizeKey()] ?: "Medium"
            val subtitleColor = prefs[subtitleColorKey()] ?: "White"
            val subtitleStyle = prefs[subtitleStyleKey()] ?: "Bold"
            val subtitleFont = prefs[subtitleFontKey()] ?: SubtitleFontOption.DEFAULT_PREFERENCE
            val subtitleOffset = prefs[subtitleOffsetKey()] ?: "Bottom"
            val subtitleStylized = prefs[subtitleStylizedKey()] ?: true
            val filterSubtitlesByLanguage = prefs[filterSubtitlesByLanguageKey()] ?: true
            val secondarySubtitle = prefs[secondarySubtitleKey()]?.trim()?.takeIf { it.isNotBlank() } ?: "Off"
            val dnsProviderValue = normalizeDnsProviderValue(prefs[dnsProviderKey])
            val customUserAgent = prefs[customUserAgentKey].orEmpty().trim()
            OkHttpProvider.setCustomUserAgent(customUserAgent)
            val includeSpecials = prefs[includeSpecialsKey()] ?: false
            val qualityFilters = runCatching {
                val json = prefs[qualityFiltersKey].orEmpty()
                if (json.isBlank()) {
                    emptyList()
                } else {
                    gson.fromJson<List<QualityFilterConfig>>(
                        json,
                        TypeToken.getParameterized(List::class.java, QualityFilterConfig::class.java).type
                    ).orEmpty()
                }
            }.getOrDefault(emptyList())

            val subtitleAiEnabled = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.SUBTITLE_AI_ENABLED, subtitleAiEnabledLegacyKey, false
            )
            val subtitleAiAutoSelect = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.SUBTITLE_AI_AUTO_SELECT, subtitleAiAutoSelectLegacyKey, false
            )
            val subtitleAiFindBestMatch = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.SUBTITLE_AI_FIND_BEST_MATCH, subtitleAiFindBestMatchLegacyKey, false
            )
            val subtitlePreloadEnabled = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.SUBTITLE_PRELOAD_ENABLED, subtitlePreloadEnabledLegacyKey, true
            )
            val dolbyVisionCompatEnabled = prefs[dolbyVisionCompatKey] ?: true
            val subtitleAiApiKey = prefs[subtitleAiApiKeyKey] ?: ""
            val subtitleAiModel = runCatching {
                SubtitleAiModel.valueOf(
                    readProfileStringOrNull(
                        prefs, loadProfileId, ProfileSettingName.SUBTITLE_AI_MODEL, subtitleAiModelLegacyKey
                    ) ?: SubtitleAiModel.GROQ_LLAMA_70B.name
                )
            }.getOrDefault(SubtitleAiModel.GROQ_LLAMA_70B)
            val subtitleRemoveHearingImpaired = readProfileBoolean(
                prefs, loadProfileId, ProfileSettingName.SUBTITLE_REMOVE_HEARING_IMPAIRED,
                subtitleRemoveHearingImpairedLegacyKey, true
            )

            // Check auth statuses
            val authState = authRepository.authState.first()
            val isLoggedIn = authState is AuthState.Authenticated
            val accountEmail = (authState as? AuthState.Authenticated)?.email
            val isTrakt = traktRepository.hasTrakt()
            val isMdbList = mdbListRepository.isConnected()
            val isSimkl = simklAuthManager.isConnected()
            val trackingPreferences = syncProviderStore.getTrackingPreferences()

            if (profileManager.getProfileIdSync() != loadProfileId) return@launch

            // Get Trakt expiration if authenticated
            var traktExpiration: String? = null
            if (isTrakt) {
                traktExpiration = traktRepository.getTokenExpirationDate()
            }

            val subtitleOptions = loadSubtitleOptions(defaultSub)
            val audioLanguageOptions = loadAudioLanguageOptions(defaultAudio)
            val existingCatalogs = settingsCatalogs()
            val watchlistCount = try {
                watchlistRepository.getLocalWatchlistItems().size
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                0
            }
            val historyCount = try {
                watchHistoryRepository.getContinueWatching().size
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                0
            }

            val currentState = _uiState.value
            _uiState.value = currentState.copy(
                defaultSubtitle = defaultSub,
                subtitleOptions = subtitleOptions,
                defaultAudioLanguage = defaultAudio,
                audioLanguageOptions = audioLanguageOptions,
                cardLayoutMode = cardLayoutMode,
                liveTvLayoutMode = liveTvLayoutMode,
                liveTvNetflixTitleSize = liveTvNetflixTitleSize,
                liveTvNetflixDescriptionSize = liveTvNetflixDescriptionSize,
                liveTvClassicTitleSize = liveTvClassicTitleSize,
                liveTvClassicDescriptionSize = liveTvClassicDescriptionSize,
                liveTvShowChannelNumbers = liveTvShowChannelNumbers,
                frameRateMatchingMode = frameRateMode,
                autoPlayNext = autoPlay,
                autoPlaySingleSource = autoPlaySingleSource,
                autoPlayMinQuality = autoPlayMinQuality,
                trailerAutoPlay = trailerAutoPlay,
                trailerSoundEnabled = trailerSoundEnabled,
                trailerDelaySeconds = trailerDelaySeconds,
                trailerInCards = trailerInCards,
                trailerCinemaMode = trailerCinemaMode,
                showBudget = showBudget,
                showCertification = showCertification,
                autoScrollHomeOverview = autoScrollHomeOverview,
                showEpisodeRatings = showEpisodeRatings,
                volumeBoostDb = volumeBoostDb,
                showLoadingStats = showLoadingStats,

                subtitleSize = subtitleSize,
                subtitleColor = subtitleColor,
                subtitleStyle = subtitleStyle,
                subtitleFont = subtitleFont,
                subtitleOffset = subtitleOffset,
                subtitleStylized = subtitleStylized,
                filterSubtitlesByLanguage = filterSubtitlesByLanguage,
                secondarySubtitle = secondarySubtitle,
                dnsProvider = dnsProviderLabel(dnsProviderValue),
                customUserAgent = customUserAgent,
                includeSpecials = includeSpecials,
                spoilerBlurEnabled = spoilerBlurEnabled,
                isLoggedIn = isLoggedIn,
                accountEmail = accountEmail,
                isTraktAuthenticated = isTrakt,
                traktExpiration = traktExpiration,
                watchlistCount = watchlistCount,
                historyCount = historyCount,
                traktUsername = null,
                isMdbListConnected = isMdbList,
                mdbListUsername = null,
                isSimklConnected = isSimkl,
                simklUsername = null,
                trackingWatchlistReadMode = trackingPreferences.watchlistReadMode,
                trackingContinueReadMode = trackingPreferences.continueWatchingReadMode,
                trackingWatchedReadMode = trackingPreferences.watchedReadMode,
                trackingWriteToTrakt = trackingPreferences.writeToTrakt == true,
                trackingWriteToSimkl = trackingPreferences.writeToSimkl == true,
                lastSyncTime = null,
                syncedMovies = 0,
                syncedEpisodes = 0,
                catalogs = existingCatalogs,
                contentLanguage = contentLang,
                streamingRegion = streamingRegion,
                deviceModeOverride = deviceModeOverride,
                skipProfileSelection = skipProfileSelection,
                oledBlackBackground = oledBlackBackground,
                accentGradientBackground = accentGradientBackground,
                clockFormat = clockFormat,
                accentColor = accentColor,
                qualityFilters = qualityFilters,
                qualityFilterPresetLabel = detectQualityFilterPreset(qualityFilters).label,
                subtitleAiEnabled = subtitleAiEnabled,
                subtitleAiAutoSelect = subtitleAiAutoSelect,
                subtitleAiFindBestMatch = subtitleAiFindBestMatch,
                subtitlePreloadEnabled = subtitlePreloadEnabled,
                dolbyVisionCompatEnabled = dolbyVisionCompatEnabled,
                subtitleAiApiKey = subtitleAiApiKey,
                subtitleAiModel = subtitleAiModel,
                subtitleRemoveHearingImpaired = subtitleRemoveHearingImpaired,
                smoothScrolling = smoothScrolling,
                homeBillboard = homeBillboard,
                homeBillboardSource = homeBillboardSource,
            )

            refreshIntegrationUsernames(loadProfileId, isTrakt, isMdbList, isSimkl)
            if (isTrakt) refreshSyncSummary(loadProfileId)
        }
    }

    private fun refreshIntegrationUsernames(
        profileId: String,
        isTraktConnected: Boolean,
        isMdbListConnected: Boolean,
        isSimklConnected: Boolean = false
    ) {
        integrationMetadataJob?.cancel()
        integrationMetadataJob = viewModelScope.launch {
            if (isTraktConnected) {
                launch {
                    val username = try {
                        withTimeoutOrNull(5_000L) { traktRepository.fetchUsername() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (
                        profileManager.getProfileIdSync() == profileId &&
                        _uiState.value.isTraktAuthenticated
                    ) {
                        _uiState.value = _uiState.value.copy(traktUsername = username)
                    }
                }
            }

            if (isMdbListConnected) {
                launch {
                    val username = try {
                        withTimeoutOrNull(5_000L) { mdbListRepository.fetchUsername() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (
                        profileManager.getProfileIdSync() == profileId &&
                        _uiState.value.isMdbListConnected
                    ) {
                        _uiState.value = _uiState.value.copy(mdbListUsername = username)
                    }
                }
            }

            if (isSimklConnected) {
                launch {
                    val username = try {
                        withTimeoutOrNull(5_000L) { simklAuthManager.fetchUsername() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (
                        profileManager.getProfileIdSync() == profileId &&
                        _uiState.value.isSimklConnected
                    ) {
                        _uiState.value = _uiState.value.copy(simklUsername = username)
                    }
                }
            }
        }
    }

    private fun refreshSyncSummary(profileId: String) {
        syncSummaryJob?.cancel()
        syncSummaryJob = viewModelScope.launch {
            val previousLastSyncTime = _uiState.value.lastSyncTime
            val summary = traktSyncService.getLastSyncSummary()
            if (
                profileManager.getProfileIdSync() != profileId ||
                _uiState.value.lastSyncTime != previousLastSyncTime
            ) return@launch
            _uiState.value = _uiState.value.copy(
                lastSyncTime = formatSyncTime(summary?.lastSyncAt),
                syncedMovies = summary?.moviesSynced ?: 0,
                syncedEpisodes = summary?.episodesSynced ?: 0
            )
        }
    }

    private fun observeProfileChanges() {
        viewModelScope.launch {
            profileManager.activeProfileId.collect { profileId ->
                if (observedProfileId == profileId) return@collect
                observedProfileId = profileId
                hasObservedIptvConfig = false
                lastObservedIptvConfigSignature = null
                loadSettings()
            }
        }
    }

    fun refreshSubtitleOptions() {
        viewModelScope.launch {
            val options = loadSubtitleOptions(_uiState.value.defaultSubtitle)
            if (_uiState.value.subtitleOptions != options) {
                _uiState.value = _uiState.value.copy(subtitleOptions = options)
            }
        }
    }

    fun refreshAudioLanguageOptions() {
        viewModelScope.launch {
            val options = loadAudioLanguageOptions(_uiState.value.defaultAudioLanguage)
            if (_uiState.value.audioLanguageOptions != options) {
                _uiState.value = _uiState.value.copy(audioLanguageOptions = options)
            }
        }
    }

    private fun observeAddons() {
        viewModelScope.launch {
            streamRepository.installedAddons.collect { addons ->
                runCatching {
                    catalogRepository.syncAddonCatalogs(addons)
                }
                if (_uiState.value.addons != addons) {
                    _uiState.value = _uiState.value.copy(addons = addons)
                }
            }
        }
    }

    private fun observeTorrServer() {
        viewModelScope.launch {
            streamRepository.observeTorrServerBaseUrl().collect { url ->
                if (_uiState.value.torrServerBaseUrl != url) {
                    _uiState.value = _uiState.value.copy(torrServerBaseUrl = url)
                }
            }
        }
    }

    private fun observeHomeServer() {
        viewModelScope.launch {
            homeServerRepository.connections.collect { connections ->
                _uiState.value = _uiState.value.copy(
                    homeServerConnection = connections.firstOrNull(),
                    homeServerConnections = connections
                )
                if (connections.isEmpty() || connections.any { it.collections.isNotEmpty() }) {
                    syncHomeServerCatalogsFromConnections()
                }
            }
        }
    }

    private fun observeSyncState() {
        // Observe sync progress
        viewModelScope.launch {
            traktSyncService.syncProgress.collect { progress ->
                if (_uiState.value.syncProgress != progress) {
                    _uiState.value = _uiState.value.copy(syncProgress = progress)
                }
            }
        }

        // Observe sync status
        viewModelScope.launch {
            traktSyncService.isSyncing.collect { isSyncing ->
                if (_uiState.value.isSyncing != isSyncing) {
                    _uiState.value = _uiState.value.copy(isSyncing = isSyncing)
                }
            }
        }

    }

    private fun formatSyncTime(isoTime: String?): String? {
        if (isoTime == null) return null
        return try {
            val instant = java.time.Instant.parse(isoTime)
            val formatter = java.time.format.DateTimeFormatter
                .ofPattern("MMM dd, yyyy 'at' h:mm a")
                .withZone(java.time.ZoneId.systemDefault())
            formatter.format(instant)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            null
        }
    }

    fun resetIptvGroupOrder(playlistId: String) {
        launchSettingsTask("iptv_reset_group_order") {
            iptvRepository.resetGroupOrder(playlistId)
        }
    }

    fun setIptvSelectedPlaylistId(playlistId: String?) {
        val selectedPlaylistId = playlistId?.trim().orEmpty()
        if (selectedPlaylistId.isBlank()) {
            iptvGroupLoadJob?.cancel()
            _uiState.value = _uiState.value.copy(
                iptvSelectedPlaylistId = null,
                iptvAvailableGroups = emptyList()
            )
            return
        }

        _uiState.value = _uiState.value.copy(
            iptvSelectedPlaylistId = selectedPlaylistId,
            iptvAvailableGroups = emptyList()
        )
        iptvGroupLoadJob?.cancel()
        iptvGroupLoadJob = launchSettingsTask("iptv_load_groups") {
            val groups = loadIptvGroupsForPlaylist(selectedPlaylistId)
            if (_uiState.value.iptvSelectedPlaylistId == selectedPlaylistId) {
                _uiState.value = _uiState.value.copy(iptvAvailableGroups = groups)
            }
        }
    }

    private suspend fun loadIptvGroupsForPlaylist(playlistId: String): List<String> {
        val pagedGroups = withContext(Dispatchers.IO) {
            iptvRepository.pagedPlaylistGroupCounts()
                .asSequence()
                .filter { (id, _, count) -> id == playlistId && count > 0 }
                .map { (_, group, _) -> group.trim().ifBlank { "Ungrouped" } }
                .distinct()
                .toList()
        }
        if (pagedGroups.isNotEmpty()) return pagedGroups

        val snapshot = iptvRepository.getMemoryCachedSnapshot()
            ?: iptvRepository.getCachedSnapshotOrNull()
        return withContext(Dispatchers.Default) {
            snapshot?.channels
                ?.asSequence()
                ?.filter { it.id.startsWith("$playlistId:") }
                ?.map { it.group.trim().ifBlank { "Ungrouped" } }
                ?.distinct()
                ?.toList()
                .orEmpty()
        }
    }

    fun toggleIptvHiddenGroup(playlistId: String, groupName: String) {
        launchSettingsTask("iptv_toggle_hidden_group") {
            iptvRepository.toggleHiddenGroup(playlistId, groupName)
        }
    }

    fun loadIptvVodCategories() {
        if (_uiState.value.isIptvVodCategoriesLoading) return
        _uiState.value = _uiState.value.copy(isIptvVodCategoriesLoading = true)
        viewModelScope.launch {
            try {
                val (movies, series) = coroutineScope {
                    val movieRequest = async { iptvRepository.getStreamNetVodCategories() }
                    val seriesRequest = async { iptvRepository.getStreamNetSeriesCategories() }
                    movieRequest.await() to seriesRequest.await()
                }
                _uiState.value = _uiState.value.copy(
                    iptvVodCategories = movies,
                    iptvSeriesCategories = series,
                    isIptvVodCategoriesLoading = false,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.recordException(
                    throwable = error,
                    context = mapOf("error_area" to "IPTV", "flow" to "load_vod_categories")
                )
                _uiState.value = _uiState.value.copy(isIptvVodCategoriesLoading = false)
            }
        }
    }

    fun setIptvVodCategoryExcluded(mediaType: MediaType, categoryId: String, excluded: Boolean) {
        launchSettingsTask("iptv_set_vod_category") {
            iptvRepository.setVodCategoryExcluded(mediaType, categoryId, excluded)
        }
    }

    fun resetIptvVodCategoryExclusions(mediaType: MediaType) {
        launchSettingsTask("iptv_reset_vod_categories") {
            iptvRepository.resetVodCategoryExclusions(mediaType)
        }
    }

    fun moveIptvGroupUp(playlistId: String, groupName: String) {
        launchSettingsTask("iptv_move_group_up") {
            iptvRepository.moveGroupUp(playlistId, groupName, _uiState.value.iptvAvailableGroups)
        }
    }

    fun moveIptvGroupDown(playlistId: String, groupName: String) {
        launchSettingsTask("iptv_move_group_down") {
            iptvRepository.moveGroupDown(playlistId, groupName, _uiState.value.iptvAvailableGroups)
        }
    }

    fun moveIptvGroupToTop(playlistId: String, groupName: String) {
        launchSettingsTask("iptv_move_group_to_top") {
            iptvRepository.moveGroupToTop(playlistId, groupName, _uiState.value.iptvAvailableGroups)
        }
    }

    // ========== App Updates ==========

    fun performFullSync(silent: Boolean = false) {
        viewModelScope.launch {
            if (_uiState.value.isSyncing) return@launch
            val result = traktSyncService.performFullSync()
            when (result) {
                is SyncResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        syncedMovies = result.moviesSynced,
                        syncedEpisodes = result.episodesSynced,
                        lastSyncTime = formatSyncTime(java.time.Instant.now().toString()),
                        toastMessage = context.getString(R.string.toast_synced_movies_episodes, result.moviesSynced, result.episodesSynced),
                        toastType = ToastType.SUCCESS
                    )
                    // Invalidate repository cache to pick up new data
                    traktRepository.invalidateWatchedCache()
                    traktRepository.initializeWatchedCache()
                }
                is SyncResult.Error -> {
                    if (!silent) {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.sync_failed, result.message),
                            toastType = ToastType.ERROR
                        )
                    }
                }
            }
        }
    }

    fun performIncrementalSync() {
        viewModelScope.launch {
            val result = traktSyncService.performIncrementalSync()
            when (result) {
                is SyncResult.Success -> {
                    _uiState.value = _uiState.value.copy(
                        syncedMovies = _uiState.value.syncedMovies + result.moviesSynced,
                        syncedEpisodes = _uiState.value.syncedEpisodes + result.episodesSynced,
                        lastSyncTime = formatSyncTime(java.time.Instant.now().toString()),
                        toastMessage = if (result.moviesSynced == 0 && result.episodesSynced == 0)
                            "Already up to date"
                        else
                            "Synced ${result.moviesSynced} movies and ${result.episodesSynced} episodes",
                        toastType = ToastType.SUCCESS
                    )
                    // Invalidate repository cache to pick up new data
                    traktRepository.invalidateWatchedCache()
                    traktRepository.initializeWatchedCache()
                }
                is SyncResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.sync_failed, result.message),
                        toastType = ToastType.ERROR
                    )
                }
            }
        }
    }

    fun setDefaultSubtitle(language: String) {
        viewModelScope.launch {
            // Save locally
            val changedAt = System.currentTimeMillis()
            context.settingsDataStore.edit { prefs ->
                prefs[defaultSubtitleKey()] = language
                prefs[subtitleSettingsUpdatedAtKey()] = changedAt.toString()
            }
            _uiState.value = _uiState.value.copy(
                defaultSubtitle = language,
                subtitleOptions = loadSubtitleOptions(language)
            )

            // Sync to cloud
            authRepository.saveDefaultSubtitleToProfile(language)
            syncLocalStateToCloud(silent = true, force = true)
        }
    }

    fun setDefaultAudioLanguage(language: String) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[defaultAudioLanguageKey()] = language
            }
            _uiState.value = _uiState.value.copy(
                defaultAudioLanguage = language,
                audioLanguageOptions = loadAudioLanguageOptions(language)
            )
            syncLocalStateToCloud(silent = true)
        }
    }

    private suspend fun loadSubtitleOptions(current: String): List<String> {
        val prefs = context.settingsDataStore.data.first()
        val json = prefs[subtitleUsageKey()]
        val type = TypeToken.getParameterized(Map::class.java, String::class.java, Int::class.javaObjectType).type
        val usage: Map<String, Int> = if (!json.isNullOrBlank()) {
            gson.fromJson(json, type)
        } else {
            emptyMap()
        }

        val topUsed = usage.entries
            .sortedByDescending { it.value }
            .map { entry -> displayLanguage(entry.key) }
            .filter { it.isNotBlank() }
            .take(30)

        // Keep this list >= 25 items; this is the "always available" picker list.
        val defaults = listOf(
            "English",
            "Arabic",
            "Bengali",
            "Bulgarian",
            "Chinese",
            "Croatian",
            "Czech",
            "Danish",
            "Dutch",
            "Estonian",
            "Finnish",
            "French",
            "German",
            "Greek",
            "Gujarati",
            "Hebrew",
            "Hindi",
            "Hungarian",
            "Indonesian",
            "Italian",
            "Japanese",
            "Kannada",
            "Korean",
            "Lithuanian",
            "Malayalam",
            "Marathi",
            "Norwegian",
            "Persian",
            "Polish",
            "Portuguese",
            "Portuguese (Brazil)",
            "Punjabi",
            "Romanian",
            "Russian",
            "Serbian",
            "Slovak",
            "Slovenian",
            "Spanish",
            "Swedish",
            "Tamil",
            "Telugu",
            "Thai",
            "Turkish",
            "Ukrainian",
            "Vietnamese"
        )
        val base = buildList {
            add("Off")
            add("Forced")
            if (current.isNotBlank() && current != "Off" && current != "Forced") add(current)
            addAll(topUsed)
            addAll(defaults)
        }

        return base.distinct().take(60)
    }

    private fun loadAudioLanguageOptions(current: String): List<String> {
        val defaults = listOf(
            "Auto (Original)",
            "None",
            "English",
            "Arabic",
            "Bengali",
            "Bulgarian",
            "Chinese",
            "Croatian",
            "Czech",
            "Danish",
            "Dutch",
            "Estonian",
            "Finnish",
            "French",
            "German",
            "Greek",
            "Gujarati",
            "Hebrew",
            "Hindi",
            "Hungarian",
            "Indonesian",
            "Italian",
            "Japanese",
            "Kannada",
            "Korean",
            "Lithuanian",
            "Malayalam",
            "Marathi",
            "Norwegian",
            "Persian",
            "Polish",
            "Portuguese",
            "Portuguese (Brazil)",
            "Punjabi",
            "Romanian",
            "Russian",
            "Serbian",
            "Slovak",
            "Slovenian",
            "Spanish",
            "Swedish",
            "Tamil",
            "Telugu",
            "Thai",
            "Turkish",
            "Ukrainian",
            "Vietnamese"
        )
        return buildList {
            if (current.isNotBlank()) add(current)
            addAll(defaults)
        }.distinct().take(60)
    }

    private fun displayLanguage(code: String): String {
        val normalized = code.trim()
        if (normalized.isBlank()) return ""
        val isCode = normalized.length <= 3 && normalized.all { it.isLetter() }
        if (!isCode) return normalized.replaceFirstChar { it.uppercase() }
        val locale = java.util.Locale(normalized)
        val name = locale.getDisplayLanguage(java.util.Locale.ENGLISH)
        return if (name.isNullOrBlank()) normalized else name
    }

    fun setAutoPlayNext(enabled: Boolean) {
        viewModelScope.launch {
            // Save locally
            context.settingsDataStore.edit { prefs ->
                prefs[autoPlayNextKey()] = enabled
            }
            _uiState.value = _uiState.value.copy(autoPlayNext = enabled)

            // Sync to cloud
            authRepository.saveAutoPlayNextToProfile(enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setAutoPlaySingleSource(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[autoPlaySingleSourceKey()] = enabled
            }
            _uiState.value = _uiState.value.copy(autoPlaySingleSource = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setSecondarySubtitle(language: String) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[secondarySubtitleKey()] = language
            }
            _uiState.value = _uiState.value.copy(secondarySubtitle = language)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setFilterSubtitlesByLanguage(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[filterSubtitlesByLanguageKey()] = enabled
            }
            _uiState.value = _uiState.value.copy(filterSubtitlesByLanguage = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun cycleAutoPlayMinQuality() {
        val current = normalizeAutoPlayMinQuality(_uiState.value.autoPlayMinQuality)
        val next = when (current) {
            "Any" -> "720p"
            "720p" -> "1080p"
            "1080p" -> "4K"
            else -> "Any"
        }
        setAutoPlayMinQuality(next)
    }

    private fun setAutoPlayMinQuality(value: String) {
        val normalized = normalizeAutoPlayMinQuality(value)
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[autoPlayMinQualityKey()] = normalized
            }
            _uiState.value = _uiState.value.copy(autoPlayMinQuality = normalized)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun toggleCardLayoutMode() {
        val next = if (_uiState.value.cardLayoutMode.equals("Poster", ignoreCase = true)) {
            CARD_LAYOUT_MODE_LANDSCAPE
        } else {
            "Poster"
        }
        setCardLayoutMode(next)
    }

    fun setCardLayoutMode(mode: String) {
        val normalized = normalizeCardLayoutMode(mode)
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[cardLayoutModeKey()] = normalized
                val rowPrefix = catalogueRowLayoutPreferencePrefixFor(profileManager.getProfileIdSync())
                prefs.asMap().keys
                    .filter { it.name.startsWith(rowPrefix) }
                    .forEach { key -> prefs.remove(key) }
            }
            _uiState.value = _uiState.value.copy(cardLayoutMode = normalized)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun toggleLiveTvLayoutMode() {
        val next = if (_uiState.value.liveTvLayoutMode == "classic") "streamnet" else "classic"
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[liveTvLayoutModeKey()] = next
            }
            cloudSyncRepository.markProfileSettingDirty("live_tv_layout_mode")
            _uiState.value = _uiState.value.copy(liveTvLayoutMode = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    private fun normalizeLiveTvLayoutMode(value: String?): String {
        return when (value?.lowercase()) {
            "classic" -> "classic"
            null -> com.arflix.tv.util.LiveTvLayoutDefault.get(context)
            else -> "streamnet"
        }
    }

    fun cycleLiveTvNetflixTitleSize() = cycleLiveTvInfoTextSize(liveTvNetflixTitleSizeKey()) {
        _uiState.value.copy(liveTvNetflixTitleSize = it)
    }

    fun cycleLiveTvNetflixDescriptionSize() = cycleLiveTvInfoTextSize(liveTvNetflixDescriptionSizeKey()) {
        _uiState.value.copy(liveTvNetflixDescriptionSize = it)
    }

    fun cycleLiveTvClassicTitleSize() = cycleLiveTvInfoTextSize(liveTvClassicTitleSizeKey()) {
        _uiState.value.copy(liveTvClassicTitleSize = it)
    }

    fun cycleLiveTvClassicDescriptionSize() = cycleLiveTvInfoTextSize(liveTvClassicDescriptionSizeKey()) {
        _uiState.value.copy(liveTvClassicDescriptionSize = it)
    }

    fun toggleLiveTvShowChannelNumbers() {
        val next = !_uiState.value.liveTvShowChannelNumbers
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs -> prefs[liveTvShowChannelNumbersKey()] = next }
            cloudSyncRepository.markProfileSettingDirty("live_tv_show_channel_numbers")
            _uiState.value = _uiState.value.copy(liveTvShowChannelNumbers = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    private fun cycleLiveTvInfoTextSize(
        key: androidx.datastore.preferences.core.Preferences.Key<String>,
        update: (String) -> SettingsUiState
    ) {
        val next = nextLiveTvInfoTextSize(_uiState.value.run {
            when (key) {
                liveTvNetflixTitleSizeKey() -> liveTvNetflixTitleSize
                liveTvNetflixDescriptionSizeKey() -> liveTvNetflixDescriptionSize
                liveTvClassicTitleSizeKey() -> liveTvClassicTitleSize
                else -> liveTvClassicDescriptionSize
            }
        })
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs -> prefs[key] = next }
            val fieldName = when (key) {
                liveTvNetflixTitleSizeKey() -> "live_tv_netflix_title_size"
                liveTvNetflixDescriptionSizeKey() -> "live_tv_netflix_description_size"
                liveTvClassicTitleSizeKey() -> "live_tv_classic_title_size"
                else -> "live_tv_classic_description_size"
            }
            cloudSyncRepository.markProfileSettingDirty(fieldName)
            _uiState.value = update(next)
            syncLocalStateToCloud(silent = true)
        }
    }

    private fun normalizeLiveTvInfoTextSize(value: String?): String {
        return when (value?.lowercase()) {
            "small" -> "Small"
            "large" -> "Large"
            "extra large", "extra_large", "xlarge", "xl" -> "Extra Large"
            else -> "Normal"
        }
    }

    private fun nextLiveTvInfoTextSize(value: String): String {
        return when (normalizeLiveTvInfoTextSize(value)) {
            "Small" -> "Normal"
            "Normal" -> "Large"
            "Large" -> "Extra Large"
            else -> "Small"
        }
    }

    /** Set content/metadata language for TMDB (e.g. "en-US", "fr-FR", "nl-NL"). */
    fun setContentLanguage(lang: String) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[contentLanguageKey()] = lang
                prefs[LAST_APP_LANGUAGE_KEY] = lang
            }
            // Mirror to SharedPreferences so attachBaseContext can read it synchronously on next launch
            context.getSharedPreferences("app_locale", android.content.Context.MODE_PRIVATE)
                .edit().putString("locale_tag", lang).apply()
            mediaRepository.contentLanguage = lang
            _uiState.value = _uiState.value.copy(contentLanguage = lang)
            syncLocalStateToCloud(silent = true)
        }
    }

    /** Set the region TMDB uses for streaming-service collections ("auto" or an ISO country code). */
    fun setStreamingRegion(region: String) {
        val value = normalizeStreamingRegionSetting(region)
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs -> prefs[streamingRegionKey()] = value }
            mediaRepository.streamingRegionSetting = value
            _uiState.value = _uiState.value.copy(streamingRegion = value)
            syncLocalStateToCloud(silent = true)
        }
    }

    /** Set UI mode override: "auto", "tv", "tablet", "phone". Requires app restart. */
    fun setDeviceModeOverride(mode: String) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[com.arflix.tv.util.DEVICE_MODE_OVERRIDE_KEY] = mode
            }
            // Mirror to SharedPreferences so the next cold start's
            // pre-onCreate detectDeviceType() read picks it up synchronously.
            com.arflix.tv.util.setDeviceModeOverrideCache(
                context,
                if (mode == "auto") null else mode,
            )
            _uiState.value = _uiState.value.copy(deviceModeOverride = mode)
        }
    }

    fun setSkipProfileSelection(skip: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[com.arflix.tv.util.SKIP_PROFILE_SELECTION_KEY] = skip
            }
            _uiState.value = _uiState.value.copy(skipProfileSelection = skip)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setOledBlackBackground(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[profileFlag(ProfileSettingName.OLED_BLACK_BACKGROUND)] = enabled
            }
            _uiState.value = _uiState.value.copy(oledBlackBackground = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setAccentGradientBackground(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[profileFlag(ProfileSettingName.ACCENT_GRADIENT_BACKGROUND)] = enabled
            }
            _uiState.value = _uiState.value.copy(accentGradientBackground = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun cycleFrameRateMatchingMode() {
        val current = normalizeFrameRateMode(_uiState.value.frameRateMatchingMode)
        val next = when (current) {
            "Off" -> "Seamless only"
            "Seamless only" -> "Always"
            else -> "Off"
        }
        setFrameRateMatchingMode(next)
    }

    fun setFrameRateMatchingMode(mode: String) {
        val normalized = normalizeFrameRateMode(mode)
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[frameRateMatchingModeKey()] = normalized
            }
            _uiState.value = _uiState.value.copy(frameRateMatchingMode = normalized)
            syncLocalStateToCloud(silent = true)
        }
    }

    private fun normalizeFrameRateMode(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "off" -> "Off"
            "seamless", "seamless only", "only if seamless", "only_if_seamless" -> "Seamless only"
            "always" -> "Always"
            else -> "Off"
        }
    }

    private fun normalizeAutoPlayMinQuality(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "any" -> "Any"
            "720p", "hd" -> "720p"
            "1080p", "fullhd", "fhd" -> "1080p"
            "4k", "2160p", "uhd" -> "4K"
            else -> "Any"
        }
    }

    fun setSpoilerBlurEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[spoilerBlurKey()] = enabled }
            _uiState.value = _uiState.value.copy(spoilerBlurEnabled = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setTrailerAutoPlay(enabled: Boolean) {
        viewModelScope.launch { context.settingsDataStore.edit { it[trailerAutoPlayKey()] = enabled }; _uiState.value = _uiState.value.copy(trailerAutoPlay = enabled); syncLocalStateToCloud(silent = true) }
    }

    fun setTrailerSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { context.settingsDataStore.edit { it[trailerSoundEnabledKey()] = enabled }; _uiState.value = _uiState.value.copy(trailerSoundEnabled = enabled); syncLocalStateToCloud(silent = true) }
    }

    /** Card -> hero background -> cinema mode -> card. Stored as two flags so older versions keep working. */
    fun cycleTrailerStyle() {
        val state = _uiState.value
        val (inCards, cinema) = when {
            state.trailerInCards -> false to false
            !state.trailerCinemaMode -> false to true
            else -> true to false
        }
        viewModelScope.launch {
            context.settingsDataStore.edit {
                it[trailerInCardsKey()] = inCards
                it[trailerCinemaModeKey()] = cinema
            }
            _uiState.value = _uiState.value.copy(trailerInCards = inCards, trailerCinemaMode = cinema)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun cycleTrailerDelay() {
        val next = when (_uiState.value.trailerDelaySeconds) {
            0 -> 1
            1 -> 2
            2 -> 3
            3 -> 5
            else -> 0
        }
        viewModelScope.launch {
            context.settingsDataStore.edit { it[trailerDelayKey()] = next.toString() }
            _uiState.value = _uiState.value.copy(trailerDelaySeconds = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setShowBudget(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[showBudgetKey()] = enabled }
            _uiState.value = _uiState.value.copy(showBudget = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setShowCertification(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[showCertificationKey()] = enabled }
            _uiState.value = _uiState.value.copy(showCertification = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setAutoScrollHomeOverview(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[autoScrollHomeOverviewKey()] = enabled }
            _uiState.value = _uiState.value.copy(autoScrollHomeOverview = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setShowEpisodeRatings(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[showEpisodeRatingsKey()] = enabled }
            _uiState.value = _uiState.value.copy(showEpisodeRatings = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun toggleTvUiScale() {
        viewModelScope.launch {
            context.deviceDisplayDataStore.edit { preferences ->
                val current = com.arflix.tv.util.normalizeTvUiScalePercent(
                    preferences[com.arflix.tv.util.TV_UI_SCALE_PERCENT_KEY] ?: 100
                )
                preferences[com.arflix.tv.util.TV_UI_SCALE_PERCENT_KEY] = com.arflix.tv.util.nextTvUiScalePercent(current)
            }
        }
    }

    fun setTvNavigationSoundEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.deviceDisplayDataStore.edit {
                it[com.arflix.tv.util.TV_NAVIGATION_SOUND_KEY] = enabled
            }
        }
    }

    fun setSmoothScrolling(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[smoothScrollingKey()] = enabled }
            _uiState.value = _uiState.value.copy(smoothScrolling = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setHomeBillboard(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[homeBillboardKey()] = enabled }
            _uiState.value = _uiState.value.copy(homeBillboard = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun cycleHomeBillboardSource() {
        val sources = HomeForYouSource.entries
        val next = sources[(sources.indexOfFirst { it.key == _uiState.value.homeBillboardSource } + 1) % sources.size].key
        viewModelScope.launch {
            context.settingsDataStore.edit { it[homeBillboardSourceKey()] = next }
            _uiState.value = _uiState.value.copy(homeBillboardSource = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setShowLoadingStats(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[showLoadingStatsKey()] = enabled }
            _uiState.value = _uiState.value.copy(showLoadingStats = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun cycleClockFormat() {
        val next = if (_uiState.value.clockFormat == "24h") "12h" else "24h"
        viewModelScope.launch {
            context.settingsDataStore.edit { it[clockFormatKey()] = next }
            _uiState.value = _uiState.value.copy(clockFormat = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    /**
     * Cycle the accent color through the rainbow palette.
     * Order: White → Red → Orange → Yellow → Green → Blue → Indigo → Violet → White
     */
    fun cycleAccentColor() {
        val colors = listOf("White", "Red", "Orange", "Yellow", "Green", "Blue", "Indigo", "Violet")
        val current = _uiState.value.accentColor
        val nextIndex = (colors.indexOf(current) + 1) % colors.size
        val next = colors[nextIndex]
        viewModelScope.launch {
            context.settingsDataStore.edit { it[accentColorKey()] = next }
            _uiState.value = _uiState.value.copy(accentColor = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    /**
     * Cycle the volume boost through discrete dB steps: 0 -> 3 -> 6 -> 9 -> 12 -> 15 -> 0.
     * 0 dB = LoudnessEnhancer disabled (no overhead, no clipping). Above +12 dB is
     * cropped to +15 dB since higher values tend to introduce audible distortion on
     * streaming content with already-compressed audio. Issue #88.
     */
    fun cycleVolumeBoost() {
        val current = _uiState.value.volumeBoostDb
        val next = when {
            current < 3 -> 3
            current < 6 -> 6
            current < 9 -> 9
            current < 12 -> 12
            current < 15 -> 15
            else -> 0
        }
        viewModelScope.launch {
            context.settingsDataStore.edit { it[volumeBoostDbKey()] = next.toString() }
            _uiState.value = _uiState.value.copy(volumeBoostDb = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun cycleSubtitleSize() {
        val next = when (_uiState.value.subtitleSize) { "Small" -> "Medium"; "Medium" -> "Large"; "Large" -> "Extra Large"; else -> "Small" }
        viewModelScope.launch { context.settingsDataStore.edit { it[subtitleSizeKey()] = next }; _uiState.value = _uiState.value.copy(subtitleSize = next); syncLocalStateToCloud(silent = true) }
    }

    fun cycleSubtitleColor() {
        val next = when (_uiState.value.subtitleColor) { "White" -> "Yellow"; "Yellow" -> "Green"; "Green" -> "Cyan"; else -> "White" }
        viewModelScope.launch { context.settingsDataStore.edit { it[subtitleColorKey()] = next }; _uiState.value = _uiState.value.copy(subtitleColor = next); syncLocalStateToCloud(silent = true) }
    }

    fun cycleSubtitleOffset() {
        val next = when (_uiState.value.subtitleOffset) { "Bottom" -> "Low"; "Low" -> "Medium"; "Medium" -> "High"; else -> "Bottom" }
        viewModelScope.launch { context.settingsDataStore.edit { it[subtitleOffsetKey()] = next }; _uiState.value = _uiState.value.copy(subtitleOffset = next); syncLocalStateToCloud(silent = true) }
    }

    fun cycleSubtitleStyle() {
        val next = when (_uiState.value.subtitleStyle) { "Bold" -> "Normal"; "Normal" -> "Background"; else -> "Bold" }
        viewModelScope.launch { context.settingsDataStore.edit { it[subtitleStyleKey()] = next }; _uiState.value = _uiState.value.copy(subtitleStyle = next); syncLocalStateToCloud(silent = true) }
    }

    fun cycleSubtitleFont() {
        val next = SubtitleFontOption.nextPreference(_uiState.value.subtitleFont)
        viewModelScope.launch {
            context.settingsDataStore.edit { it[subtitleFontKey()] = next }
            _uiState.value = _uiState.value.copy(subtitleFont = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun toggleSubtitleStylized() {
        val next = !_uiState.value.subtitleStylized
        viewModelScope.launch {
            context.settingsDataStore.edit { it[subtitleStylizedKey()] = next }
            _uiState.value = _uiState.value.copy(subtitleStylized = next)
            syncLocalStateToCloud(silent = true)
        }
    }

    // -- AI Subtitles ---------------------------------------------------------

    fun setSubtitleAiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[profileFlag(ProfileSettingName.SUBTITLE_AI_ENABLED)] = enabled }
            _uiState.value = _uiState.value.copy(subtitleAiEnabled = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setSubtitleAiAutoSelect(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[profileFlag(ProfileSettingName.SUBTITLE_AI_AUTO_SELECT)] = enabled }
            _uiState.value = _uiState.value.copy(subtitleAiAutoSelect = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setSubtitleAiFindBestMatch(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[profileFlag(ProfileSettingName.SUBTITLE_AI_FIND_BEST_MATCH)] = enabled }
            _uiState.value = _uiState.value.copy(subtitleAiFindBestMatch = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setSubtitlePreloadEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[profileFlag(ProfileSettingName.SUBTITLE_PRELOAD_ENABLED)] = enabled }
            _uiState.value = _uiState.value.copy(subtitlePreloadEnabled = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setDolbyVisionCompatEnabled(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[dolbyVisionCompatKey] = enabled }
            _uiState.value = _uiState.value.copy(dolbyVisionCompatEnabled = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setSubtitleRemoveHearingImpaired(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[profileFlag(ProfileSettingName.SUBTITLE_REMOVE_HEARING_IMPAIRED)] = enabled }
            _uiState.value = _uiState.value.copy(subtitleRemoveHearingImpaired = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun saveSubtitleAiApiKey(key: String) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[subtitleAiApiKeyKey] = key.trim() }
            _uiState.value = _uiState.value.copy(subtitleAiApiKey = key.trim())
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setSubtitleAiModel(model: SubtitleAiModel) {
        viewModelScope.launch {
            context.settingsDataStore.edit { it[profileStringSettingKey(profileManager.getProfileIdSync(), ProfileSettingName.SUBTITLE_AI_MODEL)] = model.name }
            _uiState.value = _uiState.value.copy(subtitleAiModel = model)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun startAiKeyServer() {
        viewModelScope.launch {
            stopAiKeyServerInternal()
            val server = AiKeyConfigServer.startOnAvailablePort(
                onKeyReceived = { key ->
                    viewModelScope.launch {
                        saveSubtitleAiApiKey(key)
                        _uiState.value = _uiState.value.copy(
                            aiKeyServerState = _uiState.value.aiKeyServerState.copy(keyReceived = true)
                        )
                        kotlinx.coroutines.delay(2500)
                        stopAiKeyServerInternal()
                        _uiState.value = _uiState.value.copy(aiKeyServerState = AiKeyServerState())
                    }
                }
            ) ?: return@launch
            aiKeyServer = server
            val ip = DeviceIpAddress.get(context) ?: "device-ip"
            // Include the one-time pairing token as query param so the QR (scanned
            // by a phone) encodes the token and the server can validate it.
            val url = "http://$ip:${server.listeningPort}?t=${server.currentPairingToken}"
            val qr = runCatching { QrCodeGenerator.generate(url, 512) }.getOrNull()
            _uiState.value = _uiState.value.copy(
                aiKeyServerState = AiKeyServerState(isActive = true, serverUrl = url, qrBitmap = qr)
            )
        }
    }

    fun stopAiKeyServer() {
        stopAiKeyServerInternal()
        _uiState.value = _uiState.value.copy(aiKeyServerState = AiKeyServerState())
    }

    private fun stopAiKeyServerInternal() {
        aiKeyServer?.stop()
        aiKeyServer = null
    }

    private fun normalizeDnsProviderValue(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            "system", "system dns", "system_dns" -> "system"
            "cloudflare", "cloudflare dns", "cloudflare_dns" -> "cloudflare"
            "google" -> "google"
            "adguard", "ad guard" -> "adguard"
            else -> "system"
        }
    }

    private fun dnsProviderLabel(value: String): String {
        return when (normalizeDnsProviderValue(value)) {
            "system" -> "System DNS"
            "google" -> "Google"
            "adguard" -> "AdGuard"
            else -> "Cloudflare"
        }
    }

    private fun dnsProviderValueFromLabel(label: String): String {
        return when (label.trim().lowercase()) {
            "system dns" -> "system"
            "google" -> "google"
            "adguard" -> "adguard"
            else -> "cloudflare"
        }
    }

    fun setDnsProvider(label: String) {
        val value = dnsProviderValueFromLabel(label)
        viewModelScope.launch {
            val currentValue = dnsProviderValueFromLabel(_uiState.value.dnsProvider)
            if (value == currentValue) {
                return@launch
            }

            withContext(Dispatchers.IO) {
                OkHttpProvider.setDnsProvider(OkHttpProvider.parseDnsProvider(value))
                // Warm up the new DNS provider's lazy init off the main thread
                // so the first image request doesn't block
                runCatching { OkHttpProvider.dns.lookup("image.tmdb.org") }
            }
            context.settingsDataStore.edit { prefs ->
                prefs[dnsProviderKey] = value
            }
            _uiState.value = _uiState.value.copy(
                dnsProvider = dnsProviderLabel(value)
            )
            syncLocalStateToCloud(silent = true)

            // Replace Coil image loader with one using the new DNS
            val imageLoader = withContext(Dispatchers.IO) {
                OkHttpProvider.createCoilImageLoader(context)
            }
            Coil.setImageLoader(imageLoader)
        }
    }

    fun setCustomUserAgent(value: String) {
        val trimmed = value.trim()
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                if (trimmed.isBlank()) {
                    prefs.remove(customUserAgentKey)
                } else {
                    prefs[customUserAgentKey] = trimmed
                }
            }
            OkHttpProvider.setCustomUserAgent(trimmed)
            _uiState.value = _uiState.value.copy(
                customUserAgent = trimmed
            )
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setIncludeSpecials(enabled: Boolean) {
        viewModelScope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[includeSpecialsKey()] = enabled
            }
            _uiState.value = _uiState.value.copy(includeSpecials = enabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun addQualityFilter(deviceName: String, regexPattern: String): Boolean {
        val trimmedRegex = regexPattern.trim()
        if (trimmedRegex.isBlank()) return false
        try {
            Regex(trimmedRegex)
        } catch (_: java.util.regex.PatternSyntaxException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }

        viewModelScope.launch {
            val next = _uiState.value.qualityFilters + QualityFilterConfig(
                id = java.util.UUID.randomUUID().toString(),
                deviceName = deviceName.trim(),
                regexPattern = trimmedRegex,
                enabled = true
            )
            saveQualityFilters(next)
        }
        return true
    }

    fun updateQualityFilter(filterId: String, deviceName: String, regexPattern: String): Boolean {
        val trimmedRegex = regexPattern.trim()
        if (trimmedRegex.isBlank()) return false
        try {
            Regex(trimmedRegex)
        } catch (_: java.util.regex.PatternSyntaxException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }

        viewModelScope.launch {
            val next = _uiState.value.qualityFilters.map { filter ->
                if (filter.id == filterId) {
                    filter.copy(
                        deviceName = deviceName.trim(),
                        regexPattern = trimmedRegex
                    )
                } else {
                    filter
                }
            }
            saveQualityFilters(next)
        }
        return true
    }

    fun cycleQualityFilterPreset() {
        viewModelScope.launch {
            val currentPreset = detectQualityFilterPreset(_uiState.value.qualityFilters)

            // Prevent losing custom filters by cycling into a preset
            if (currentPreset == QualityFilterPreset.CUSTOM) {
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.toast_custom_filters_detected),
                    toastType = ToastType.INFO
                )
                return@launch
            }

            val nextPreset = when (currentPreset) {
                QualityFilterPreset.OFF -> QualityFilterPreset.HD_1080_PLUS
                QualityFilterPreset.HD_1080_PLUS -> QualityFilterPreset.HD_1080_ONLY
                QualityFilterPreset.HD_1080_ONLY -> QualityFilterPreset.HD_720_PLUS
                QualityFilterPreset.HD_720_PLUS -> QualityFilterPreset.OFF
                QualityFilterPreset.CUSTOM -> return@launch // Already handled above
            }
            saveQualityFilters(nextPreset.toFilters())
        }
    }

    fun toggleQualityFilter(filterId: String) {
        viewModelScope.launch {
            val next = _uiState.value.qualityFilters.map { filter ->
                if (filter.id == filterId) filter.copy(enabled = !filter.enabled) else filter
            }
            saveQualityFilters(next)
        }
    }

    fun deleteQualityFilter(filterId: String) {
        viewModelScope.launch {
            val next = _uiState.value.qualityFilters.filterNot { it.id == filterId }
            saveQualityFilters(next)
        }
    }

    private suspend fun saveQualityFilters(filters: List<QualityFilterConfig>) {
        context.settingsDataStore.edit { prefs ->
            prefs[qualityFiltersKey] = gson.toJson(filters)
        }
        // Device-scoped capability filter: intentionally local and not cloud-synced.
        _uiState.value = _uiState.value.copy(
            qualityFilters = filters,
            qualityFilterPresetLabel = detectQualityFilterPreset(filters).label
        )
        // Update in-memory cache in StreamRepository to avoid DataStore reads in hot path
        streamRepository.updateQualityFiltersCache(filters)
    }

    private fun detectQualityFilterPreset(filters: List<QualityFilterConfig>): QualityFilterPreset {
        val enabled = filters.filter { it.enabled && it.regexPattern.isNotBlank() }
        if (enabled.isEmpty()) return QualityFilterPreset.OFF
        if (enabled.size != 1) return QualityFilterPreset.CUSTOM

        val single = enabled.first()
        return QualityFilterPreset.entries.firstOrNull { preset ->
            preset != QualityFilterPreset.OFF &&
                preset != QualityFilterPreset.CUSTOM &&
                preset.filterId == single.id &&
                preset.regexPattern == single.regexPattern
        } ?: QualityFilterPreset.CUSTOM
    }

    // ========== Addon Management ==========

    fun toggleAddon(addonId: String) {
        viewModelScope.launch {
            streamRepository.toggleAddon(addonId)
            val addonsAfterToggle = streamRepository.installedAddons.first()
            runCatching {
                catalogRepository.syncAddonCatalogs(addonsAfterToggle)
            }
            syncLocalStateToCloud(silent = true)
        }
    }

    fun moveAddonUp(addonId: String) {
        moveAddon(addonId, moveUp = true)
    }

    fun moveAddonDown(addonId: String) {
        moveAddon(addonId, moveUp = false)
    }

    private fun moveAddon(addonId: String, moveUp: Boolean) {
        viewModelScope.launch {
            val moved = if (moveUp) {
                streamRepository.moveAddonUp(addonId)
            } else {
                streamRepository.moveAddonDown(addonId)
            }
            if (!moved) return@launch
            val addonsAfterMove = streamRepository.installedAddons.first()
            runCatching {
                catalogRepository.syncAddonCatalogs(addonsAfterMove)
            }
            _uiState.value = _uiState.value.copy(addons = addonsAfterMove)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun addCustomAddon(url: String) {
        viewModelScope.launch {
            val result = streamRepository.addCustomAddon(url)
            result.onSuccess { addon ->
                // Small delay to let DataStore flush the write before reading back
                delay(150)
                val currentAddons = streamRepository.installedAddons.first()
                val importedCatalogs = addon.manifest?.catalogs?.size ?: 0
                runCatching {
                    catalogRepository.syncAddonCatalogs(currentAddons)
                }
                _uiState.value = _uiState.value.copy(
                    addons = currentAddons,
                    toastMessage = if (importedCatalogs > 0) {
                        context.getString(R.string.settings_addon_added_with_catalogs, addon.name, importedCatalogs)
                    } else {
                        context.getString(R.string.settings_addon_added_no_catalogs, addon.name)
                    },
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.addon_failed_add),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun refreshAddons() {
        if (_uiState.value.isRefreshingAddons) return
        _uiState.value = _uiState.value.copy(isRefreshingAddons = true)
        viewModelScope.launch {
            try {
                if (authRepository.hasValidCloudSyncSession()) {
                    val restoreResult = restoreCloudStateToLocalInternal(
                        silent = true,
                        pushPendingLocalFirst = false
                    )
                    if (restoreResult == CloudRestoreResult.FAILED) {
                        _uiState.value = _uiState.value.copy(
                            isRefreshingAddons = false,
                            toastMessage = context.getString(R.string.toast_cloud_restore_addons_unchanged),
                            toastType = ToastType.ERROR
                        )
                        return@launch
                    }
                }
                val report = streamRepository.refreshInstalledAddons()
                val updatedAddons = streamRepository.installedAddons.first()
                runCatching {
                    catalogRepository.syncAddonCatalogs(updatedAddons)
                }
                val toast = context.getString(R.string.settings_addons_refresh_summary, report.refreshed, report.failed)
                _uiState.value = _uiState.value.copy(
                    addons = updatedAddons,
                    isRefreshingAddons = false,
                    toastMessage = toast,
                    toastType = if (report.failed == 0) ToastType.SUCCESS else ToastType.INFO
                )
                syncLocalStateToCloud(silent = true)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.value = _uiState.value.copy(
                    isRefreshingAddons = false,
                    toastMessage = context.getString(R.string.toast_addons_refresh_failed),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    private fun observeAuthState() {
        viewModelScope.launch {
            authRepository.authState.collect { state ->
                val isLoggedIn = state is AuthState.Authenticated
                val email = (state as? AuthState.Authenticated)?.email
                val userId = (state as? AuthState.Authenticated)?.userId
                _uiState.value = _uiState.value.copy(
                    isLoggedIn = isLoggedIn,
                    accountEmail = email
                )
                if (!userId.isNullOrBlank() && lastCloudSyncedUserId != userId) {
                    lastCloudSyncedUserId = userId
                    val restoreResult = restoreCloudStateToLocalInternal(
                        silent = true,
                        pushPendingLocalFirst = false
                    )
                    // Only seed cloud when there is truly no backup yet.
                    if (
                        restoreResult == CloudRestoreResult.NO_BACKUP &&
                        cloudSyncRepository.hasMeaningfulLocalProfiles()
                    ) {
                        syncLocalStateToCloud(silent = true, force = true)
                    }
                    if (pendingProfileSwitchAfterCloudLogin) {
                        pendingProfileSwitchAfterCloudLogin = false
                        _uiState.value = _uiState.value.copy(shouldSwitchProfile = true)
                    }
                } else if (!isLoggedIn) {
                    lastCloudSyncedUserId = null
                }
            }
        }
    }

    private fun observeIptvConfig() {
        viewModelScope.launch {
            iptvRepository.observeConfig().collect { config ->
                val current = _uiState.value
                if (current.iptvM3uUrl != config.m3uUrl || current.iptvEpgUrl != config.epgUrl || current.iptvStalkerUrl != config.stalkerPortalUrl || current.iptvStalkerMac != config.stalkerMacAddress || current.iptvPlaylists != config.playlists || current.iptvSortOrder != config.sortOrder || current.iptvShowSpecialCategories != config.showSpecialCategories || current.iptvOnlyMode != config.iptvOnlyMode || current.iptvExcludedVodCategoryIds != config.excludedVodCategoryIds || current.iptvExcludedSeriesCategoryIds != config.excludedSeriesCategoryIds) {
                    _uiState.value = current.copy(
                        iptvM3uUrl = config.m3uUrl,
                        iptvEpgUrl = config.epgUrl,
                        iptvPlaylists = config.playlists,
                        iptvStalkerUrl = config.stalkerPortalUrl,
                        iptvStalkerMac = config.stalkerMacAddress,
                        iptvSortOrder = config.sortOrder,
                        iptvShowSpecialCategories = config.showSpecialCategories,
                        iptvOnlyMode = config.iptvOnlyMode,
                        iptvExcludedVodCategoryIds = config.excludedVodCategoryIds,
                        iptvExcludedSeriesCategoryIds = config.excludedSeriesCategoryIds,
                    )
                }
                if (!hasObservedIptvConfig) {
                    hasObservedIptvConfig = true
                    lastObservedIptvM3u = config.m3uUrl
                    lastObservedStalkerUrl = config.stalkerPortalUrl
                    lastObservedIptvConfigSignature = config.syncSignature()
                    if (
                        config.m3uUrl.isBlank() &&
                        config.stalkerPortalUrl.isBlank() &&
                        config.playlists.none { it.enabled && it.m3uUrl.isNotBlank() }
                    ) {
                        _uiState.value = _uiState.value.copy(
                            iptvChannelCount = 0,
                            iptvError = null,
                            iptvProgressText = null,
                            iptvProgressPercent = 0
                        )
                    } else {
                        loadCachedIptvChannelCount(config.syncSignature())
                    }
                    refreshIptvPlaylistAccountInfoIfNeeded(config.playlists)
                    return@collect
                }

                val hasAnyConfig = config.m3uUrl.isNotBlank() ||
                    config.stalkerPortalUrl.isNotBlank() ||
                    config.playlists.any { it.enabled && it.m3uUrl.isNotBlank() }
                val configSignature = config.syncSignature()
                if (hasAnyConfig && configSignature != lastObservedIptvConfigSignature) {
                    lastObservedIptvM3u = config.m3uUrl
                    lastObservedStalkerUrl = config.stalkerPortalUrl
                    lastObservedIptvConfigSignature = configSignature
                    if (iptvLoadJob?.isActive != true) {
                        refreshIptv(showToast = false, force = false)
                    }
                    refreshIptvPlaylistAccountInfoIfNeeded(config.playlists)
                } else if (!hasAnyConfig) {
                    lastObservedIptvM3u = ""
                    lastObservedStalkerUrl = ""
                    lastObservedIptvConfigSignature = configSignature
                    _uiState.value = _uiState.value.copy(
                        iptvChannelCount = 0,
                        iptvError = null,
                        iptvProgressText = null,
                        iptvProgressPercent = 0
                    )
                }
            }
        }
    }

    private fun refreshIptvPlaylistAccountInfoIfNeeded(playlists: List<IptvPlaylistEntry>) {
        val now = System.currentTimeMillis()
        val hasStaleXtreamPlaylist = playlists.any { playlist ->
            playlist.m3uUrl.isNotBlank() &&
                (playlist.expirationCheckedAtMillis <= 0L || now - playlist.expirationCheckedAtMillis >= 12 * 60 * 60_000L)
        }
        if (!hasStaleXtreamPlaylist || iptvPlaylistAccountInfoJob?.isActive == true) return
        iptvPlaylistAccountInfoJob = viewModelScope.launch {
            val refreshed = iptvRepository.refreshPlaylistAccountInfo(playlists)
            if (refreshed != playlists) {
                iptvRepository.savePlaylists(refreshed)
                syncLocalStateToCloud(silent = true)
            }
        }
    }

    private fun loadCachedIptvChannelCount(configSignature: String) {
        launchSettingsTask("iptv_cached_channel_count") {
            val snapshot = iptvRepository.getMemoryCachedSnapshot()
                ?: iptvRepository.getCachedSnapshotOrNull()
                ?: return@launchSettingsTask
            if (lastObservedIptvConfigSignature == configSignature) {
                _uiState.value = _uiState.value.copy(iptvChannelCount = snapshot.channels.size)
            }
        }
    }

    private fun observeCatalogs() {
        viewModelScope.launch {
            catalogRepository.observeCatalogs().collect {
                val visible = settingsCatalogs()
                if (_uiState.value.catalogs != visible) {
                    _uiState.value = _uiState.value.copy(catalogs = visible)
                }
            }
        }
    }

    private fun initializeCatalogs() {
        viewModelScope.launch {
            runCatching {
                catalogRepository.ensurePreinstalledDefaults(mediaRepository.getDefaultCatalogConfigs())
            }
        }
    }

    fun loadPackManifest(url: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isPackLoading = true,
                packError = null,
                pendingPackManifest = null,
                pendingPackUrl = null
            )
            val result = catalogRepository.fetchCatalogPackManifest(url)
            result.onSuccess { manifest ->
                _uiState.value = _uiState.value.copy(
                    isPackLoading = false,
                    pendingPackManifest = manifest,
                    pendingPackUrl = url
                )
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isPackLoading = false,
                    packError = error.message ?: context.getString(R.string.settings_pack_manifest_failed),
                    pendingPackUrl = null
                )
            }
        }
    }

    fun clearPendingPack() {
        _uiState.value = _uiState.value.copy(
            pendingPackManifest = null,
            pendingPackUrl = null,
            isPackLoading = false,
            packError = null
        )
    }

    fun confirmInstallPack(url: String) {
        val manifest = _uiState.value.pendingPackManifest
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isPackLoading = true,
                packError = null
            )
            val result = catalogRepository.addCatalogPack(url, manifest, _uiState.value.catalogs)
            result.onSuccess { installedManifest ->
                _uiState.value = _uiState.value.copy(
                    isPackLoading = false,
                    pendingPackManifest = null,
                    pendingPackUrl = null,
                    toastMessage = context.getString(R.string.toast_pack_installed, installedManifest.name),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isPackLoading = false,
                    packError = error.message ?: context.getString(R.string.settings_pack_install_failed)
                )
            }
        }
    }

    fun removeCatalogPack(packId: String) {
        viewModelScope.launch {
            val result = catalogRepository.removeCatalogPack(packId)
            result.onSuccess {
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.toast_pack_removed),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.settings_pack_remove_failed),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun addCatalog(url: String) {
        viewModelScope.launch {
            val result = catalogRepository.addCustomCatalog(url)
            result.onSuccess { catalog ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.toast_catalog_added, catalog.title),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.catalog_failed_add),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun setCatalogSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(
            catalogSearchQuery = query,
            catalogSearchError = null
        )
    }

    fun searchCatalogLists(query: String = _uiState.value.catalogSearchQuery) {
        val normalizedQuery = query.trim()
        catalogSearchJob?.cancel()
        if (normalizedQuery.length < 2) {
            _uiState.value = _uiState.value.copy(
                catalogSearchResults = emptyList(),
                isCatalogSearching = false,
                catalogSearchError = if (normalizedQuery.isBlank()) null else context.getString(R.string.settings_catalog_query_min_chars)
            )
            return
        }

        catalogSearchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isCatalogSearching = true,
                catalogSearchError = null
            )
            val result = catalogDiscoveryRepository.searchCatalogLists(normalizedQuery)
            result.onSuccess { lists ->
                _uiState.value = _uiState.value.copy(
                    catalogSearchResults = lists,
                    isCatalogSearching = false,
                    catalogSearchError = if (lists.isEmpty()) context.getString(R.string.settings_catalog_no_trakt_lists) else null
                )
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    catalogSearchResults = emptyList(),
                    isCatalogSearching = false,
                    catalogSearchError = error.message ?: context.getString(R.string.catalog_failed_search)
                )
            }
        }
    }

    fun clearCatalogDiscovery() {
        catalogSearchJob?.cancel()
        catalogSearchJob = null
        _uiState.value = _uiState.value.copy(
            catalogSearchQuery = "",
            catalogSearchResults = emptyList(),
            isCatalogSearching = false,
            catalogSearchError = null
        )
    }

    fun addDiscoveredCatalog(result: CatalogDiscoveryResult) {
        viewModelScope.launch {
            val addResult = catalogRepository.addCustomCatalog(result.sourceUrl)
            addResult.onSuccess { catalog ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.toast_catalog_added, catalog.title),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.catalog_failed_add),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun updateCatalog(catalogId: String, url: String) {
        viewModelScope.launch {
            val result = catalogRepository.updateCustomCatalog(catalogId, url)
            result.onSuccess { catalog ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.toast_catalog_updated, catalog.title),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.catalog_failed_update),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun removeCatalog(catalogId: String) {
        viewModelScope.launch {
            val result = catalogRepository.removeCustomCatalog(catalogId)
            result.onSuccess {
                val updatedCatalogs = settingsCatalogs()
                _uiState.value = _uiState.value.copy(
                    catalogs = updatedCatalogs,
                    toastMessage = context.getString(R.string.toast_catalog_removed),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.catalog_failed_remove),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun setCatalogEnabled(catalogId: String, enabled: Boolean) {
        viewModelScope.launch {
            val catalog = _uiState.value.catalogs.firstOrNull { it.id == catalogId } ?: return@launch
            runCatching {
                catalogRepository.setCatalogEnabled(catalog, enabled)
                _uiState.value = _uiState.value.copy(catalogs = settingsCatalogs())
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.catalog_failed_update),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun unpackCatalog(catalogId: String) {
        viewModelScope.launch {
            val current = settingsCatalogs()
            val index = current.indexOfFirst { it.id == catalogId }
            if (index != -1) {
                val target = current[index]
                if (target.packId != null) {
                    val updated = current.toMutableList()
                    updated[index] = target.copy(packId = null, packName = null)
                    catalogRepository.replaceCatalogsForActiveProfile(updated)

                    // Update state
                    val visible = visibleCatalogs(updated)
                    _uiState.value = _uiState.value.copy(
                        catalogs = visible,
                        toastMessage = context.getString(R.string.toast_catalog_row_extracted),
                        toastType = ToastType.SUCCESS
                    )
                    syncLocalStateToCloud(silent = true)
                }
            }
        }
    }

    fun renameCatalog(catalogId: String, newTitle: String) {
        viewModelScope.launch {
            val success = catalogRepository.renameCatalog(catalogId, newTitle)
            if (success) {
                syncLocalStateToCloud(silent = true)
            }
        }
    }

    fun moveCatalogUp(catalogId: String) {
        viewModelScope.launch {
            catalogRepository.moveCatalogUp(catalogId, _uiState.value.catalogs)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun moveCatalogDown(catalogId: String) {
        viewModelScope.launch {
            catalogRepository.moveCatalogDown(catalogId, _uiState.value.catalogs)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun saveIptvConfig(m3uUrl: String, epgUrl: String) {
        viewModelScope.launch {
            val trimmedM3u = m3uUrl.trim()
            val trimmedEpg = epgUrl.trim()
            if (trimmedM3u.isBlank()) {
                _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.toast_m3u_required),
                    toastType = ToastType.ERROR
                )
                return@launch
            }

            // Prevent duplicate auto-refresh from observer right after save.
            lastObservedIptvM3u = trimmedM3u
            iptvRepository.saveConfig(trimmedM3u, trimmedEpg)
            // Push to cloud AFTER the DataStore write is confirmed, so all profiles
            // (not just the active one) have their latest IPTV config captured.
            syncLocalStateToCloud(silent = true)
            refreshIptv(showToast = true, configured = true, force = false)
        }
    }

    fun saveStalkerConfig(portalUrl: String, macAddress: String) {
        viewModelScope.launch {
            if (portalUrl.isBlank() || macAddress.isBlank()) {
                _uiState.value = _uiState.value.copy(toastMessage = context.getString(R.string.toast_portal_mac_required), toastType = ToastType.ERROR)
                return@launch
            }
            iptvRepository.saveStalkerConfig(portalUrl, macAddress)
            syncLocalStateToCloud(silent = true)
            refreshIptv(showToast = true, configured = true, force = true)
        }
    }

    /**
     * Save IPTV config while supporting explicit Xtream credentials.
     * Host/base is taken from M3U field; credentials are entered separately.
     */
    fun saveIptvConfigWithXtream(
        sourceOrHost: String,
        epgUrl: String,
        xtreamUsername: String,
        xtreamPassword: String
    ) {
        val host = sourceOrHost.trim()
        val epg = epgUrl.trim()
        val user = xtreamUsername.trim()
        val pass = xtreamPassword.trim()

        val usingXtream = user.isNotBlank() || pass.isNotBlank()
        if (usingXtream && (user.isBlank() || pass.isBlank())) {
            _uiState.value = _uiState.value.copy(
                toastMessage = context.getString(R.string.toast_xtream_credentials_required),
                toastType = ToastType.ERROR
            )
            return
        }

        val m3uInput = if (usingXtream) "$host $user $pass" else host
        // If no manual EPG was provided, derive Xtream XMLTV from host/user/pass.
        val epgInput = when {
            epg.isNotBlank() -> epg
            usingXtream -> "$host $user $pass"
            else -> epg
        }

        saveIptvConfig(m3uInput, epgInput)
    }

    fun saveIptvPlaylists(playlists: List<IptvPlaylistEntry>) {
        viewModelScope.launch {
            iptvRepository.savePlaylists(playlists)
            _uiState.value = _uiState.value.copy(
                iptvPlaylists = ensureStreamNetTvPreset(playlists, BuildConfig.STREAMNET_TV_XTREAM_URL),
                toastMessage = context.getString(R.string.toast_iptv_playlists_updated),
                toastType = ToastType.SUCCESS
            )
            refreshIptvPlaylistAccountInfoIfNeeded(playlists)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun activateStreamNetTvPlaylist(
        playlists: List<IptvPlaylistEntry>,
        username: String,
        password: String,
    ) {
        val existingPreset = playlists.firstOrNull(::isStreamNetTvPlaylist)
        val loginHost = streamNetLoginHost(existingPreset, BuildConfig.STREAMNET_TV_XTREAM_URL)
        val entry = configuredStreamNetTvPlaylist(
            host = loginHost,
            username = username,
            password = password,
            hostOverride = existingPreset?.streamNetHostOverride.orEmpty(),
        )
        if (entry == null) {
            val message = if (loginHost.isBlank()) {
                context.getString(R.string.toast_streamnet_tv_unavailable)
            } else {
                context.getString(R.string.toast_streamnet_credentials_required)
            }
            _uiState.value = _uiState.value.copy(toastMessage = message, toastType = ToastType.ERROR)
            return
        }

        val preparedPlaylists = ensureStreamNetTvPreset(playlists, BuildConfig.STREAMNET_TV_XTREAM_URL)
        val presetIsConfigured = preparedPlaylists
            .firstOrNull(::isStreamNetTvPlaylist)
            ?.m3uUrl
            ?.isNotBlank() == true
        if (!presetIsConfigured && configuredIptvPlaylistCount(preparedPlaylists) >= 3) {
            _uiState.value = _uiState.value.copy(
                toastMessage = context.getString(R.string.toast_iptv_playlist_limit),
                toastType = ToastType.ERROR,
            )
            return
        }

        _uiState.value = _uiState.value.withIptvConnecting(
            context.getString(R.string.settings_connecting)
        )
        viewModelScope.launch {
            runCatching {
                val updated = preparedPlaylists.toMutableList()
                val presetIndex = updated.indexOfFirst(::isStreamNetTvPlaylist)
                if (presetIndex >= 0) updated[presetIndex] = entry else updated.add(0, entry)
                iptvRepository.savePlaylists(updated)
                _uiState.value = _uiState.value.copy(
                    iptvPlaylists = ensureStreamNetTvPreset(updated, BuildConfig.STREAMNET_TV_XTREAM_URL)
                )
                syncLocalStateToCloud(silent = true)
                refreshIptv(showToast = true, configured = true, force = true)
            }.onFailure { error ->
                val message = error.message ?: context.getString(R.string.iptv_failed_load_m3u)
                _uiState.value = _uiState.value.copy(
                    isIptvLoading = false,
                    iptvError = message,
                    iptvStatusMessage = message,
                    iptvStatusType = ToastType.ERROR,
                    iptvProgressText = null,
                    iptvProgressPercent = 0,
                    toastMessage = message,
                    toastType = ToastType.ERROR,
                )
            }
        }
    }

    fun refreshIptv(showToast: Boolean = true, configured: Boolean = false, force: Boolean = true) {
        viewModelScope.launch {
            val currentConfig = iptvRepository.observeConfig().first()
            // Check legacy m3uUrl, multi-playlist entries, and Stalker portal
            val hasPlaylists = currentConfig.playlists.any { it.m3uUrl.isNotBlank() && it.enabled }
            if (currentConfig.m3uUrl.isBlank() && currentConfig.stalkerPortalUrl.isBlank() && !hasPlaylists) return@launch

            val runningJob = iptvLoadJob
            if (runningJob?.isActive == true) {
                if (!force) return@launch
                runningJob.cancelAndJoin()
            }

            iptvLoadJob = launch {
            _uiState.value = _uiState.value.copy(isIptvLoading = true, iptvError = null)
            // When the user explicitly forces a refresh (Settings → Refresh
            // IPTV), nuke every IPTV-side cache before reloading so the
            // snapshot + warm-up below go all the way back to the provider.
            // Auto-triggered refreshes (force=false) keep their soft TTL
            // behavior.
            if (force) {
                runCatching { iptvRepository.purgeAllIptvSourceCaches() }
            }
            runCatching {
                val snapshot = iptvRepository.loadSnapshot(
                    forcePlaylistReload = force,
                    forceEpgReload = force,
                    allowNetworkEpgFetch = true,
                    onProgress = { progress ->
                        _uiState.value = _uiState.value.copy(
                            isIptvLoading = true,
                            iptvProgressText = progress.message,
                            iptvProgressPercent = progress.percent ?: _uiState.value.iptvProgressPercent
                        )
                    }
                )
                val epgCovered = snapshot.channels.count { channel ->
                    val item = snapshot.nowNext[channel.id]
                    item != null && (
                        item.now != null ||
                            item.next != null ||
                            item.later != null ||
                            item.upcoming.isNotEmpty() ||
                            item.recent.isNotEmpty()
                        )
                }
                val epgMissing = (snapshot.channels.size - epgCovered).coerceAtLeast(0)
                val epgStatus = when {
                    snapshot.channels.isEmpty() -> ""
                    epgCovered > 0 -> context.getString(R.string.settings_iptv_epg_coverage, epgCovered, epgMissing)
                    else -> context.getString(R.string.settings_iptv_epg_no_guide)
                }
                val doneMsg = if (configured) {
                    snapshot.epgWarning ?: context.getString(R.string.settings_iptv_connected_status, snapshot.channels.size, epgStatus)
                } else {
                    snapshot.epgWarning ?: context.getString(R.string.settings_iptv_refreshed_status, snapshot.channels.size, epgStatus)
                }
                _uiState.value = _uiState.value.copy(
                    isIptvLoading = false,
                    iptvChannelCount = snapshot.channels.size,
                    iptvError = null,
                    iptvStatusMessage = doneMsg,
                    iptvStatusType = if (snapshot.epgWarning != null) ToastType.INFO else ToastType.SUCCESS,
                    iptvProgressText = context.getString(R.string.done),
                    iptvProgressPercent = 100,
                    toastMessage = if (showToast) {
                        if (configured) context.getString(R.string.settings_iptv_configured_toast, snapshot.channels.size)
                        else context.getString(R.string.settings_iptv_refreshed_toast, snapshot.channels.size)
                    } else _uiState.value.toastMessage,
                    toastType = if (showToast) ToastType.SUCCESS else _uiState.value.toastType
                )
                iptvRepository.notifyDataRefresh()
                launch {
                    runCatching { iptvRepository.warmXtreamVodCachesIfPossible() }
                }
            }.onFailure { error ->
                if (error is CancellationException) {
                    return@onFailure
                }
                val failMessage = context.getString(
                    if (configured) R.string.settings_iptv_load_failed else R.string.settings_iptv_refresh_failed
                )
                _uiState.value = _uiState.value.copy(
                    isIptvLoading = false,
                    iptvError = error.message ?: failMessage,
                    iptvStatusMessage = error.message ?: failMessage,
                    iptvStatusType = ToastType.ERROR,
                    iptvProgressText = null,
                    iptvProgressPercent = 0,
                    toastMessage = if (showToast) failMessage else _uiState.value.toastMessage,
                    toastType = if (showToast) ToastType.ERROR else _uiState.value.toastType
                )
            }
            }.also { job ->
                job.invokeOnCompletion {
                    if (iptvLoadJob === job) {
                        iptvLoadJob = null
                    }
                }
            }
        }
    }

    fun setIptvShowSpecialCategories(show: Boolean) {
        launchSettingsTask("iptv_special_categories") {
            iptvRepository.saveShowSpecialCategories(show)
        }
    }

    fun setIptvOnlyMode(enabled: Boolean) {
        launchSettingsTask("iptv_only_mode") {
            val hasVodAddon = streamRepository.installedAddons.first().any(::isEnabledVodStreamingAddon)
            val effectiveEnabled = enabled || !hasVodAddon
            iptvRepository.saveIptvOnlyMode(effectiveEnabled)
            _uiState.value = _uiState.value.copy(iptvOnlyMode = effectiveEnabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setIptvVodSearchEnabled(enabled: Boolean) {
        launchSettingsTask("iptv_vod_search") {
            val hasVodAddon = streamRepository.installedAddons.first().any(::isEnabledVodStreamingAddon)
            val effectiveEnabled = enabled || !hasVodAddon
            iptvRepository.saveVodSearchEnabled(effectiveEnabled)
            _uiState.value = _uiState.value.copy(iptvVodSearchEnabled = effectiveEnabled)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setIptvSortOrder(mode: String) {
        val normalized = normalizeIptvSortOrder(mode)
        _uiState.value = _uiState.value.copy(iptvSortOrder = normalized)
        launchSettingsTask("iptv_sort_order") {
            iptvRepository.saveSortOrder(normalized)
            syncLocalStateToCloud(silent = true)
        }
    }

    fun clearIptvConfig() {
        viewModelScope.launch {
            iptvLoadJob?.cancel()
            iptvRepository.clearConfig()
            _uiState.value = _uiState.value.copy(
                isIptvLoading = false,
                iptvChannelCount = 0,
                iptvError = null,
                iptvStatusMessage = context.getString(R.string.toast_iptv_playlist_removed),
                iptvStatusType = ToastType.SUCCESS,
                iptvProgressText = null,
                iptvProgressPercent = 0,
                toastMessage = context.getString(R.string.toast_iptv_playlist_removed),
                toastType = ToastType.SUCCESS
            )
            syncLocalStateToCloud(silent = true)
        }
    }

    fun removeAddon(addonId: String) {
        viewModelScope.launch {
            streamRepository.removeAddon(addonId)
            val addonsAfterRemove = streamRepository.installedAddons.first()
            runCatching {
                catalogRepository.syncAddonCatalogs(addonsAfterRemove)
            }
            syncLocalStateToCloud(silent = true)
        }
    }

    fun setTorrServerBaseUrl(url: String) {
        viewModelScope.launch {
            streamRepository.setTorrServerBaseUrl(url)
            syncLocalStateToCloud(silent = true)
        }
    }

    /**
     * [forcePairing] starts the TV pairing session even on touch hardware. Used by the cloud page
     * when the UI mode was forced to TV: the QR code needs a session, which the direct e-mail
     * login of touch devices never creates.
     */
    fun startCloudAuth(forcePairing: Boolean = false) {
        if (_uiState.value.isLoggedIn || _uiState.value.isCloudAuthWorking) return
        if (usesDirectCloudAuth && !forcePairing) {
            _uiState.value = _uiState.value.copy(
                showCloudPairDialog = false,
                showCloudEmailPasswordDialog = true,
                cloudAuthStatusMessage = null,
                isCloudAuthWorking = false,
                cloudEmailPasswordError = null
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isCloudAuthWorking = true,
                showCloudPairDialog = true,
                cloudAuthStatusMessage = R.string.settings_cloud_pair_starting
            )
            ensureCloudAuthSession(startPolling = true)
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        isCloudAuthWorking = true,
                        showCloudPairDialog = true,
                        cloudUserCode = cloudUserCode,
                        cloudVerificationUrl = cloudVerificationUrl,
                        cloudAuthStatusMessage = R.string.settings_waiting_for_approval
                    )
                }
                .onFailure { error ->
                    clearCloudAuthSession()
                    _uiState.value = _uiState.value.copy(
                        isCloudAuthWorking = false,
                        showCloudPairDialog = false,
                        cloudAuthStatusMessage = null,
                        toastMessage = error.message ?: context.getString(R.string.cloud_login_failed_start),
                        toastType = ToastType.ERROR
                    )
                }
        }
    }

    fun cancelCloudAuth() {
        clearCloudAuthSession()
        _uiState.value = _uiState.value.copy(
            showCloudPairDialog = false,
            cloudUserCode = null,
            cloudVerificationUrl = null,
            cloudAuthStatusMessage = null,
            showCloudEmailPasswordDialog = false,
            isCloudAuthWorking = false,
            cloudEmailPasswordError = null
        )
    }

    fun openCloudEmailPasswordDialog() {
        if (_uiState.value.isLoggedIn) return
        if (usesDirectCloudAuth) {
            _uiState.value = _uiState.value.copy(
                showCloudPairDialog = false,
                showCloudEmailPasswordDialog = true,
                cloudAuthStatusMessage = null,
                isCloudAuthWorking = false,
                cloudEmailPasswordError = null
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                showCloudPairDialog = false,
                showCloudEmailPasswordDialog = false,
                cloudAuthStatusMessage = null,
                isCloudAuthWorking = true
            )
            ensureCloudAuthSession(startPolling = false)
                .onSuccess {
                    _uiState.value = _uiState.value.copy(
                        showCloudPairDialog = false,
                        showCloudEmailPasswordDialog = true,
                        cloudAuthStatusMessage = null,
                        isCloudAuthWorking = false
                    )
                }
                .onFailure { error ->
                    clearCloudAuthSession()
                    _uiState.value = _uiState.value.copy(
                        showCloudEmailPasswordDialog = false,
                        cloudAuthStatusMessage = null,
                        isCloudAuthWorking = false,
                        toastMessage = error.message ?: context.getString(R.string.cloud_signin_failed_start),
                        toastType = ToastType.ERROR
                    )
                }
        }
    }

    fun closeCloudEmailPasswordDialog() {
        _uiState.value = _uiState.value.copy(
            showCloudEmailPasswordDialog = false,
            cloudEmailPasswordError = null
        )
    }

    fun completeCloudAuthWithEmailPassword(
        email: String,
        password: String,
        createAccount: Boolean
    ) {
        pendingProfileSwitchAfterCloudLogin = false
        val trimmedEmail = AuthEmailValidator.normalize(email)
        AuthEmailValidator.validate(trimmedEmail, rejectDisposable = createAccount)?.let { messageRes ->
            val message = context.getString(messageRes)
            _uiState.value = _uiState.value.copy(
                cloudEmailPasswordError = message,
                toastMessage = message,
                toastType = ToastType.ERROR
            )
            return
        }
        if (password.isBlank()) {
            _uiState.value = _uiState.value.copy(
                cloudEmailPasswordError = context.getString(R.string.toast_password_required),
                toastMessage = context.getString(R.string.toast_password_required),
                toastType = ToastType.ERROR
            )
            return
        }

        if (usesDirectCloudAuth) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(
                    isCloudAuthWorking = true,
                    shouldSwitchProfile = false,
                )
                val result = if (createAccount) {
                    authRepository.signUp(trimmedEmail, password)
                } else {
                    authRepository.signIn(trimmedEmail, password)
                }
                _uiState.value = if (result.isSuccess) {
                    var restoreResult = withTimeoutOrNull(15_000L) {
                        restoreCloudStateToLocalInternal(
                            silent = true,
                            pushPendingLocalFirst = false,
                            forceApplyRemote = true,
                        )
                    } ?: CloudRestoreResult.FAILED
                    if (restoreResult == CloudRestoreResult.FAILED) {
                        delay(1_200L)
                        restoreResult = withTimeoutOrNull(15_000L) {
                            restoreCloudStateToLocalInternal(
                                silent = true,
                                pushPendingLocalFirst = false,
                                forceApplyRemote = true,
                            )
                        } ?: CloudRestoreResult.FAILED
                    }
                    _uiState.value.copy(
                        showCloudEmailPasswordDialog = false,
                        isCloudAuthWorking = false,
                        cloudEmailPasswordError = null,
                        shouldSwitchProfile = true,
                        toastMessage = when {
                            createAccount -> context.getString(R.string.cloud_login_account_created)
                            restoreResult == CloudRestoreResult.RESTORED -> context.getString(R.string.cloud_login_restored)
                            restoreResult == CloudRestoreResult.NO_BACKUP -> context.getString(R.string.cloud_login_success)
                            else -> context.getString(R.string.cloud_login_restore_failed)
                        },
                        toastType = if (restoreResult == CloudRestoreResult.FAILED) ToastType.ERROR else ToastType.SUCCESS
                    )
                } else {
                    val errorMessage = result.exceptionOrNull()?.message
                        ?: context.getString(R.string.auth_signin_failed)
                    pendingProfileSwitchAfterCloudLogin = false
                    _uiState.value.copy(
                        showCloudEmailPasswordDialog = true,
                        showCloudPairDialog = false,
                        isCloudAuthWorking = false,
                        shouldSwitchProfile = false,
                        cloudAuthStatusMessage = null,
                        cloudEmailPasswordError = errorMessage,
                        toastMessage = errorMessage,
                        toastType = ToastType.ERROR
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCloudAuthWorking = true)
            val sessionReady = ensureCloudAuthSession(startPolling = false)
            if (sessionReady.isFailure) {
                clearCloudAuthSession()
                pendingProfileSwitchAfterCloudLogin = false
                _uiState.value = _uiState.value.copy(
                    showCloudEmailPasswordDialog = true,
                    showCloudPairDialog = false,
                    shouldSwitchProfile = false,
                    cloudEmailPasswordError = sessionReady.exceptionOrNull()?.message
                        ?: context.getString(R.string.cloud_signin_could_not_start),
                    toastMessage = sessionReady.exceptionOrNull()?.message ?: context.getString(R.string.cloud_signin_could_not_start),
                    toastType = ToastType.ERROR,
                    cloudAuthStatusMessage = null,
                    isCloudAuthWorking = false
                )
                return@launch
            }

            val userCode = cloudUserCode
            if (userCode.isNullOrBlank()) {
                clearCloudAuthSession()
                pendingProfileSwitchAfterCloudLogin = false
                _uiState.value = _uiState.value.copy(
                    showCloudEmailPasswordDialog = true,
                    showCloudPairDialog = false,
                    shouldSwitchProfile = false,
                    cloudEmailPasswordError = context.getString(R.string.cloud_signin_could_not_start),
                    toastMessage = context.getString(R.string.cloud_signin_could_not_start),
                    toastType = ToastType.ERROR,
                    cloudAuthStatusMessage = null,
                    isCloudAuthWorking = false
                )
                return@launch
            }

            tvDeviceAuthRepository.completeWithEmailPassword(
                userCode = userCode,
                email = trimmedEmail,
                password = password,
                intent = if (createAccount) "signup" else "signin"
            ).onSuccess {
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.settings_waiting_for_approval),
                    toastType = ToastType.INFO,
                    showCloudEmailPasswordDialog = false,
                    showCloudPairDialog = true,
                    cloudAuthStatusMessage = R.string.settings_waiting_for_approval,
                    isCloudAuthWorking = true
                )
                startCloudPolling()
            }.onFailure { error ->
                pendingProfileSwitchAfterCloudLogin = false
                _uiState.value = _uiState.value.copy(
                    showCloudEmailPasswordDialog = true,
                    showCloudPairDialog = false,
                    shouldSwitchProfile = false,
                    cloudEmailPasswordError = error.message ?: context.getString(R.string.tv_link_failed),
                    toastMessage = error.message ?: context.getString(R.string.tv_link_failed),
                    toastType = ToastType.ERROR,
                    cloudAuthStatusMessage = null,
                    isCloudAuthWorking = false
                )
            }
        }
    }

    private fun startCloudPolling() {
        val deviceCode = cloudDeviceCode ?: return
        cloudPollingJob?.cancel()
        cloudPollingJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isCloudAuthWorking = true,
                showCloudPairDialog = true,
                cloudUserCode = cloudUserCode,
                cloudVerificationUrl = cloudVerificationUrl,
                cloudAuthStatusMessage = R.string.settings_waiting_for_approval
            )

            val now = System.currentTimeMillis()
            val intervalMs = cloudPollIntervalMs.coerceIn(500L, 3_000L)
            val hardDeadline = now + 10 * 60_000L // never poll longer than 10 minutes
            val deadline = listOf(
                cloudExpiresAtMs.takeIf { it > 0L } ?: (now + 60_000L),
                hardDeadline
            ).minOrNull() ?: hardDeadline

            while (System.currentTimeMillis() < deadline) {
                val status = tvDeviceAuthRepository.pollStatus(deviceCode).getOrNull()
                when (status?.status) {
                    TvDeviceAuthStatusType.PENDING -> Unit
                    TvDeviceAuthStatusType.APPROVED -> {
                        val access = status.accessToken
                        val refresh = status.refreshToken
                        if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
                            _uiState.value = _uiState.value.copy(
                                isCloudAuthWorking = false,
                                cloudAuthStatusMessage = null,
                                toastMessage = status.message ?: context.getString(R.string.tv_link_approved_no_tokens),
                                toastType = ToastType.ERROR
                            )
                            return@launch
                        }

                        _uiState.value = _uiState.value.copy(
                            isCloudAuthWorking = true,
                            showCloudPairDialog = true,
                            cloudAuthStatusMessage = R.string.settings_cloud_pair_loading_data
                        )

                        val tokenImport = authRepository.signInWithSessionTokens(access, refresh)
                        if (tokenImport.isSuccess) {
                            // TV auth previously stopped at token import, relying only on
                            // auth-state observation for restore. On slower networks/session
                            // propagation this could fail once and never retry, leaving a
                            // freshly signed-in device with empty addons/settings/CW.
                            // Now with timeout protection and retry.
                            var restoreResult = withTimeoutOrNull(15_000L) {
                                restoreCloudStateToLocalInternal(
                                    silent = true,
                                    pushPendingLocalFirst = false
                                )
                            } ?: CloudRestoreResult.FAILED
                            if (restoreResult == CloudRestoreResult.FAILED) {
                                delay(1200)
                                restoreResult = withTimeoutOrNull(15_000L) {
                                    restoreCloudStateToLocalInternal(
                                        silent = true,
                                        pushPendingLocalFirst = false
                                    )
                                } ?: CloudRestoreResult.FAILED
                            }

                            clearCloudAuthSession(cancelPolling = false)
                            pendingProfileSwitchAfterCloudLogin = false
                            _uiState.value = _uiState.value.copy(
                                isCloudAuthWorking = false,
                                showCloudPairDialog = false,
                                showCloudEmailPasswordDialog = false,
                                cloudUserCode = null,
                                cloudVerificationUrl = null,
                                cloudAuthStatusMessage = null,
                                shouldSwitchProfile = true,
                                toastMessage = when (restoreResult) {
                                    CloudRestoreResult.RESTORED -> context.getString(R.string.cloud_login_restored)
                                    CloudRestoreResult.NO_BACKUP -> context.getString(R.string.cloud_login_success)
                                    CloudRestoreResult.FAILED -> context.getString(R.string.cloud_login_restore_failed)
                                },
                                toastType = when (restoreResult) {
                                    CloudRestoreResult.FAILED -> ToastType.ERROR
                                    else -> ToastType.SUCCESS
                                }
                            )
                            return@launch
                        } else {
                            _uiState.value = _uiState.value.copy(
                                isCloudAuthWorking = false,
                                cloudAuthStatusMessage = null,
                                toastMessage = tokenImport.exceptionOrNull()?.message ?: context.getString(R.string.cloud_failed_import_tokens),
                                toastType = ToastType.ERROR
                            )
                            return@launch
                        }
                    }
                    TvDeviceAuthStatusType.EXPIRED -> {
                        _uiState.value = _uiState.value.copy(
                            isCloudAuthWorking = false,
                            showCloudPairDialog = false,
                            showCloudEmailPasswordDialog = false,
                            cloudUserCode = null,
                            cloudVerificationUrl = null,
                            cloudAuthStatusMessage = null,
                            toastMessage = status.message ?: context.getString(R.string.cloud_signin_expired),
                            toastType = ToastType.ERROR
                        )
                        clearCloudAuthSession(cancelPolling = false)
                        return@launch
                    }
                    TvDeviceAuthStatusType.ERROR -> {
                        _uiState.value = _uiState.value.copy(
                            isCloudAuthWorking = false,
                            cloudAuthStatusMessage = null,
                            toastMessage = status.message ?: context.getString(R.string.cloud_signin_failed),
                            toastType = ToastType.ERROR
                        )
                        return@launch
                    }
                    else -> Unit
                }
                delay(intervalMs)
            }

            _uiState.value = _uiState.value.copy(
                isCloudAuthWorking = false,
                cloudAuthStatusMessage = null,
                toastMessage = context.getString(R.string.toast_sign_in_incomplete),
                toastType = ToastType.ERROR
            )
            clearCloudAuthSession(cancelPolling = false)
        }
    }

    private fun hasActiveCloudAuthSession(): Boolean {
        val hasCodes = !cloudDeviceCode.isNullOrBlank() && !cloudUserCode.isNullOrBlank()
        if (!hasCodes) return false
        return cloudExpiresAtMs <= 0L || System.currentTimeMillis() < cloudExpiresAtMs
    }

    private fun applyCloudAuthSession(session: TvDeviceAuthSession) {
        cloudDeviceCode = session.deviceCode
        cloudUserCode = session.userCode
        cloudVerificationUrl = session.verificationUrl
        cloudPollIntervalMs = (session.intervalSeconds.coerceIn(1, 10) * 1000L)
        cloudExpiresAtMs = System.currentTimeMillis() + (session.expiresInSeconds.coerceAtLeast(30) * 1000L)
    }

    private fun clearCloudAuthSession(cancelPolling: Boolean = true) {
        cloudDeviceCode = null
        cloudUserCode = null
        cloudVerificationUrl = null
        cloudPollIntervalMs = 800L
        cloudExpiresAtMs = 0L
        if (cancelPolling) {
            cloudPollingJob?.cancel()
        }
        cloudPollingJob = null
    }

    private suspend fun ensureCloudAuthSession(startPolling: Boolean): Result<Unit> {
        if (hasActiveCloudAuthSession()) {
            if (startPolling && cloudPollingJob?.isActive != true) {
                startCloudPolling()
            }
            return Result.success(Unit)
        }

        clearCloudAuthSession()
        return tvDeviceAuthRepository.startSession().map { session ->
            applyCloudAuthSession(session)
            if (startPolling) {
                startCloudPolling()
            }
        }
    }

    fun connectHomeServer(
        serverUrl: String,
        username: String,
        password: String,
        displayName: String = "",
        expectedKind: HomeServerKind = HomeServerKind.UNKNOWN
    ) {
        if (_uiState.value.isHomeServerConnecting) return
        viewModelScope.launch {
            cancelPlexHomeServerAuth(updateState = false)
            _uiState.value = _uiState.value.copy(
                isHomeServerConnecting = true,
                homeServerError = null,
                homeServerCodeAuthPhase = null,
                    toastMessage = context.getString(R.string.toast_connecting_home_server),
                toastType = ToastType.INFO
            )
            val result = homeServerRepository.connect(serverUrl, username, password, displayName, expectedKind)
            result.onSuccess { connection ->
                iptvRepository.reconcileIptvOnlyModeWithHomeServer(
                    hasHomeServer = true,
                    hasVodAddon = streamRepository.installedAddons.first().any(::isEnabledVodStreamingAddon)
                )
                if (connection.collections.isNotEmpty()) {
                    syncHomeServerCatalogsFromConnections()
                }
                val connections = homeServerRepository.currentConnections()
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    homeServerConnection = connection,
                    homeServerConnections = connections,
                    homeServerError = null,
                    toastMessage = context.getString(R.string.toast_home_server_connected),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    homeServerError = error.message ?: context.getString(R.string.homeserver_connection_failed),
                    toastMessage = error.message ?: context.getString(R.string.homeserver_connection_failed),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun startPlexHomeServerAuth(
        serverUrl: String,
        displayName: String = "",
        expectedKind: HomeServerKind = HomeServerKind.UNKNOWN
    ) {
        if (_uiState.value.isHomeServerConnecting || _uiState.value.isPlexHomeServerPolling) return
        val trimmedUrl = serverUrl.trim()

        viewModelScope.launch {
            cancelPlexHomeServerAuth(updateState = false)
            plexHomeServerUrl = trimmedUrl
            plexHomeServerDisplayName = displayName.trim()
            _uiState.value = _uiState.value.copy(
                isHomeServerConnecting = true,
                homeServerError = null,
                plexHomeServerAuth = null,
                isPlexHomeServerPolling = false,
                homeServerCodeAuthPhase = HomeServerCodeAuthPhase.STARTING_CODE,
                    toastMessage = context.getString(R.string.toast_starting_code_sign_in),
                toastType = ToastType.INFO
            )
            val result = homeServerRepository.startHomeServerCodeAuth(trimmedUrl, expectedKind)
            result.onSuccess { session ->
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    plexHomeServerAuth = session,
                    isPlexHomeServerPolling = true,
                    homeServerCodeAuthPhase = HomeServerCodeAuthPhase.WAITING_FOR_APPROVAL,
                    homeServerError = null,
                    toastMessage = context.getString(R.string.toast_enter_connection_code),
                    toastType = ToastType.INFO
                )
                startPlexHomeServerPolling(trimmedUrl, session)
            }.onFailure { error ->
                plexHomeServerUrl = null
                plexHomeServerDisplayName = null
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    plexHomeServerAuth = null,
                    isPlexHomeServerPolling = false,
                    homeServerCodeAuthPhase = null,
                    homeServerError = error.message ?: context.getString(R.string.homeserver_code_signin_failed),
                    toastMessage = error.message ?: context.getString(R.string.homeserver_code_signin_failed),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    private fun startPlexHomeServerPolling(serverUrl: String, session: PlexPinAuthSession) {
        plexHomeServerPollingJob?.cancel()
        plexHomeServerPollingJob = viewModelScope.launch {
            val deadline = System.currentTimeMillis() + (session.expiresIn.coerceIn(60, 900) * 1000L)
            var lastFailure: String? = null
            while (System.currentTimeMillis() < deadline) {
                delay(session.interval.coerceIn(2, 15) * 1000L)
                _uiState.value = _uiState.value.copy(
                    homeServerCodeAuthPhase = HomeServerCodeAuthPhase.CHECKING_APPROVAL
                )
                val connectionResult = homeServerRepository.pollHomeServerCodeAuth(
                    session = session,
                    preferredServerUrl = serverUrl,
                    displayName = plexHomeServerDisplayName.orEmpty(),
                    onProgress = { phase ->
                        _uiState.value = _uiState.value.copy(homeServerCodeAuthPhase = phase)
                    }
                )
                if (connectionResult.isFailure) {
                    val error = connectionResult.exceptionOrNull()
                    val message = error?.message
                        ?: context.getString(R.string.homeserver_server_connection_failed)
                    plexHomeServerUrl = null
                    plexHomeServerDisplayName = null
                    _uiState.value = _uiState.value.copy(
                        isHomeServerConnecting = false,
                        plexHomeServerAuth = null,
                        isPlexHomeServerPolling = false,
                        homeServerCodeAuthPhase = null,
                        homeServerError = message,
                        toastMessage = message,
                        toastType = ToastType.ERROR
                    )
                    return@launch
                }
                val connection = connectionResult.getOrNull()
                if (connection == null) {
                    _uiState.value = _uiState.value.copy(
                        homeServerCodeAuthPhase = HomeServerCodeAuthPhase.WAITING_FOR_APPROVAL
                    )
                    continue
                }

                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = true,
                    homeServerCodeAuthPhase = HomeServerCodeAuthPhase.FINALIZING,
                    toastMessage = context.getString(R.string.toast_connecting_server),
                    toastType = ToastType.INFO
                )
                runCatching {
                    syncHomeServerCatalogsFromConnections()
                    iptvRepository.reconcileIptvOnlyModeWithHomeServer(
                        hasHomeServer = true,
                        hasVodAddon = streamRepository.installedAddons.first().any(::isEnabledVodStreamingAddon)
                    )
                    val connections = homeServerRepository.currentConnections()
                    plexHomeServerUrl = null
                    plexHomeServerDisplayName = null
                    _uiState.value = _uiState.value.copy(
                        isHomeServerConnecting = false,
                        homeServerConnection = connection,
                        homeServerConnections = connections,
                        plexHomeServerAuth = null,
                        isPlexHomeServerPolling = false,
                        homeServerCodeAuthPhase = null,
                        homeServerError = null,
                        toastMessage = context.getString(R.string.toast_server_connected),
                        toastType = ToastType.SUCCESS
                    )
                    syncLocalStateToCloud(silent = true)
                    return@launch
                }.onFailure { error ->
                    plexHomeServerUrl = null
                    plexHomeServerDisplayName = null
                    _uiState.value = _uiState.value.copy(
                        isHomeServerConnecting = false,
                        plexHomeServerAuth = null,
                        isPlexHomeServerPolling = false,
                        homeServerCodeAuthPhase = null,
                        homeServerError = error.message ?: context.getString(R.string.homeserver_server_connection_failed),
                        toastMessage = error.message ?: context.getString(R.string.homeserver_server_connection_failed),
                        toastType = ToastType.ERROR
                    )
                    return@launch
                }
            }

            plexHomeServerUrl = null
            plexHomeServerDisplayName = null
            _uiState.value = _uiState.value.copy(
                isHomeServerConnecting = false,
                plexHomeServerAuth = null,
                isPlexHomeServerPolling = false,
                homeServerCodeAuthPhase = null,
                homeServerError = lastFailure ?: context.getString(R.string.settings_activation_code_expired),
                toastMessage = lastFailure ?: context.getString(R.string.settings_activation_code_expired),
                toastType = ToastType.ERROR
            )
        }
    }

    fun cancelPlexHomeServerAuth(updateState: Boolean = true) {
        plexHomeServerPollingJob?.cancel()
        plexHomeServerPollingJob = null
        plexHomeServerUrl = null
        plexHomeServerDisplayName = null
        if (updateState) {
            _uiState.value = _uiState.value.copy(
                isHomeServerConnecting = false,
                plexHomeServerAuth = null,
                isPlexHomeServerPolling = false,
                homeServerCodeAuthPhase = null
            )
        }
    }

    fun testHomeServerConnection() {
        if (_uiState.value.isHomeServerConnecting) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isHomeServerConnecting = true,
                homeServerError = null
            )
            val result = homeServerRepository.testConnections()
            result.onSuccess { connections ->
                syncHomeServerCatalogsFromConnections()
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    homeServerConnection = connections.firstOrNull(),
                    homeServerConnections = connections,
                    homeServerError = null,
                    toastMessage = context.getString(R.string.toast_home_server_reachable),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    homeServerError = error.message ?: context.getString(R.string.homeserver_test_failed),
                    toastMessage = error.message ?: context.getString(R.string.homeserver_test_failed),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun reloadHomeServerLibraries() {
        if (_uiState.value.isHomeServerConnecting) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isHomeServerConnecting = true, homeServerError = null)
            homeServerRepository.refreshLibraries().onSuccess { connections ->
                syncHomeServerCatalogsFromConnections()
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    homeServerConnection = connections.firstOrNull(),
                    homeServerConnections = connections,
                    homeServerError = null,
                    toastMessage = context.getString(R.string.toast_libraries_reloaded),
                    toastType = ToastType.SUCCESS
                )
                syncLocalStateToCloud(silent = true)
            }.onFailure { error ->
                _uiState.value = _uiState.value.copy(
                    isHomeServerConnecting = false,
                    homeServerError = error.message ?: context.getString(R.string.homeserver_test_failed),
                    toastMessage = error.message ?: context.getString(R.string.homeserver_test_failed),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun setHomeServerLibraryEnabled(connectionId: String, libraryId: String, enabled: Boolean) {
        viewModelScope.launch {
            homeServerRepository.setLibraryEnabled(connectionId, libraryId, enabled)
            syncHomeServerCatalogsFromConnections()
            syncLocalStateToCloud(silent = true)
        }
    }

    fun disconnectHomeServer() {
        viewModelScope.launch {
            cancelPlexHomeServerAuth(updateState = false)
            homeServerRepository.disconnect()
            catalogRepository.syncHomeServerCatalogs(emptyList(), removeMissing = true)
            _uiState.value = _uiState.value.copy(
                homeServerConnection = null,
                homeServerConnections = emptyList(),
                plexHomeServerAuth = null,
                isPlexHomeServerPolling = false,
                homeServerCodeAuthPhase = null,
                homeServerError = null,
                    toastMessage = context.getString(R.string.toast_home_server_disconnected),
                toastType = ToastType.INFO
            )
            syncLocalStateToCloud(silent = true)
        }
    }

    private suspend fun syncHomeServerCatalogsFromConnections() {
        val candidates = homeServerRepository.getCatalogCandidates()
        val connections = homeServerRepository.currentConnections()
        catalogRepository.syncHomeServerCatalogs(
            candidates,
            removeMissing = connections.isEmpty() || connections.any { it.collections.isNotEmpty() }
        )
    }

    fun syncLocalStateToCloud(silent: Boolean = false, force: Boolean = false) {
        if (!force && !_uiState.value.isLoggedIn) return
        settingsCloudSyncJob?.cancel()
        settingsCloudSyncJob = viewModelScope.launch {
            try {
                if (!force) delay(350)
                if (!ensureCloudSyncSession()) return@launch
                if (force) {
                    cloudSyncRepository.markLocalStateDirtyNow()
                } else {
                    cloudSyncRepository.markLocalStateDirty()
                }
                var result = cloudSyncRepository.pushToCloud(force = force)
                if (result.isFailure) {
                    delay(1200)
                    result = cloudSyncRepository.pushToCloud(force = force)
                }

                if (!silent && result.isSuccess) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.toast_cloud_sync_complete),
                        toastType = ToastType.SUCCESS
                    )
                } else if (!silent && result.isFailure) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = result.exceptionOrNull()?.message ?: context.getString(R.string.cloud_sync_failed),
                        toastType = ToastType.ERROR
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.recordException(
                    throwable = error,
                    context = mapOf(
                        "error_area" to "Settings",
                        "cloud_flow" to "settings_push"
                    )
                )
                if (!silent) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = error.message ?: context.getString(R.string.cloud_sync_failed),
                        toastType = ToastType.ERROR
                    )
                }
            }
        }
    }

    fun syncCloudStateToLocal(silent: Boolean = false) {
        if (!_uiState.value.isLoggedIn) return
        viewModelScope.launch {
            restoreCloudStateToLocalInternal(silent = silent)
        }
    }

    fun forceCloudSyncNow() {
        if (_uiState.value.isForceCloudSyncing) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isForceCloudSyncing = true,
                lastCloudSyncStatus = context.getString(R.string.settings_cloud_push_status_uploading),
                    toastMessage = context.getString(R.string.toast_forcing_cloud_sync),
                toastType = ToastType.INFO
            )

            if (!ensureCloudSyncSession()) {
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(R.string.settings_cloud_session_expired_status),
                    toastMessage = context.getString(R.string.toast_reconnect_cloud_sync),
                    toastType = ToastType.INFO
                )
                return@launch
            }

            // Push local state first (30s timeout), then pull remote state so this device ends
            // with the server-authoritative snapshot after upload.
            cloudSyncRepository.markLocalStateDirtyNow()
            var pushResult = withTimeoutOrNull(30_000L) {
                cloudSyncRepository.pushLocalSnapshotToCloud()
            }
            if (pushResult == null) {
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(R.string.settings_cloud_upload_timed_out),
                    toastMessage = context.getString(R.string.toast_cloud_sync_timed_out),
                    toastType = ToastType.ERROR
                )
                return@launch
            }
            if (pushResult.isFailure) {
                delay(1200)
                pushResult = withTimeoutOrNull(30_000L) {
                    cloudSyncRepository.pushLocalSnapshotToCloud()
                }
            }
            if (pushResult == null || pushResult.isFailure) {
                val uploadError = pushResult?.exceptionOrNull()?.message ?: context.getString(R.string.cloud_sync_failed_upload)
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(
                        R.string.settings_cloud_push_failed_status,
                        uploadError.take(120)
                    ),
                    toastMessage = context.getString(R.string.cloud_sync_failed_upload),
                    toastType = ToastType.ERROR
                )
                return@launch
            }

            // Pull from cloud with timeout and single retry on failure
            var restoreResult = withTimeoutOrNull(30_000L) {
                restoreCloudStateToLocalInternal(
                    silent = true,
                    pushPendingLocalFirst = false
                )
            } ?: CloudRestoreResult.FAILED

            if (restoreResult == CloudRestoreResult.FAILED) {
                delay(1200)
                restoreResult = withTimeoutOrNull(30_000L) {
                    restoreCloudStateToLocalInternal(
                        silent = true,
                        pushPendingLocalFirst = false
                    )
                } ?: CloudRestoreResult.FAILED
            }

            _uiState.value = _uiState.value.copy(
                isForceCloudSyncing = false,
                lastCloudSyncStatus = when (restoreResult) {
                    CloudRestoreResult.RESTORED -> context.getString(R.string.settings_cloud_sync_verified)
                    CloudRestoreResult.NO_BACKUP -> context.getString(R.string.settings_cloud_sync_no_backup)
                    CloudRestoreResult.FAILED -> context.getString(R.string.settings_cloud_sync_restore_failed)
                },
                toastMessage = when (restoreResult) {
                    CloudRestoreResult.RESTORED -> context.getString(R.string.toast_cloud_sync_complete)
                    CloudRestoreResult.NO_BACKUP -> context.getString(R.string.settings_cloud_sync_no_backup)
                    CloudRestoreResult.FAILED -> context.getString(R.string.settings_cloud_sync_restore_failed)
                },
                toastType = if (restoreResult == CloudRestoreResult.FAILED) {
                    ToastType.ERROR
                } else {
                    ToastType.SUCCESS
                }
            )
        }
    }

    fun forceCloudPushOnly() {
        if (_uiState.value.isForceCloudSyncing) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isForceCloudSyncing = true,
                lastCloudSyncStatus = context.getString(R.string.settings_cloud_push_status_uploading),
                toastMessage = context.getString(R.string.settings_cloud_push_toast_uploading),
                toastType = ToastType.INFO
            )

            if (!ensureCloudSyncSession()) {
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(R.string.settings_cloud_session_expired_status),
                    toastMessage = context.getString(R.string.settings_cloud_session_expired_push_toast),
                    toastType = ToastType.INFO
                )
                return@launch
            }

            cloudSyncRepository.markLocalStateDirtyNow()
            val pushResult = withTimeoutOrNull(30_000L) {
                cloudSyncRepository.pushLocalSnapshotToCloud()
            }

            if (pushResult == null || pushResult.isFailure) {
                val uploadError = pushResult?.exceptionOrNull()?.message ?: context.getString(R.string.settings_cloud_pull_upload_error_default)
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(R.string.settings_cloud_push_failed_status, uploadError.take(120)),
                    toastMessage = uploadError,
                    toastType = ToastType.ERROR
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(R.string.settings_cloud_push_success_status),
                    toastMessage = context.getString(R.string.settings_cloud_push_success_toast),
                    toastType = ToastType.SUCCESS
                )
            }
        }
    }

    fun forceCloudPullOnly() {
        if (_uiState.value.isForceCloudSyncing) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isForceCloudSyncing = true,
                lastCloudSyncStatus = context.getString(R.string.settings_cloud_pull_status_pulling),
                toastMessage = context.getString(R.string.settings_cloud_pull_toast_pulling),
                toastType = ToastType.INFO
            )

            if (!ensureCloudSyncSession()) {
                _uiState.value = _uiState.value.copy(
                    isForceCloudSyncing = false,
                    lastCloudSyncStatus = context.getString(R.string.settings_cloud_session_expired_status),
                    toastMessage = context.getString(R.string.settings_cloud_session_expired_pull_toast),
                    toastType = ToastType.INFO
                )
                return@launch
            }

            val restoreResult = withTimeoutOrNull(30_000L) {
                restoreCloudStateToLocalInternal(
                    silent = true,
                    pushPendingLocalFirst = false,
                    forceApplyRemote = true,
                )
            } ?: CloudRestoreResult.FAILED

            _uiState.value = _uiState.value.copy(
                isForceCloudSyncing = false,
                lastCloudSyncStatus = when (restoreResult) {
                    CloudRestoreResult.RESTORED -> context.getString(R.string.settings_cloud_pull_restored_status)
                    CloudRestoreResult.NO_BACKUP -> context.getString(R.string.settings_cloud_pull_no_backup_status)
                    CloudRestoreResult.FAILED -> context.getString(R.string.settings_cloud_pull_failed_status)
                },
                toastMessage = when (restoreResult) {
                    CloudRestoreResult.RESTORED -> context.getString(R.string.settings_cloud_pull_restored_toast)
                    CloudRestoreResult.NO_BACKUP -> context.getString(R.string.settings_cloud_pull_no_backup_toast)
                    CloudRestoreResult.FAILED -> context.getString(R.string.settings_cloud_pull_failed_status)
                },
                toastType = if (restoreResult == CloudRestoreResult.FAILED) ToastType.ERROR else ToastType.SUCCESS
            )
        }
    }

    private suspend fun ensureCloudSyncSession(): Boolean {
        if (authRepository.hasValidCloudSyncSession()) {
            return true
        }
        if (authRepository.getCurrentUserIdForSync().isNullOrBlank()) {
            authRepository.checkAuthState()
        }
        return authRepository.hasValidCloudSyncSession()
    }

    fun validateCloudSession() {
        if (!_uiState.value.isLoggedIn) return
        viewModelScope.launch {
            authRepository.refreshAccessToken()
        }
    }

    private suspend fun restoreCloudStateToLocalInternal(
        silent: Boolean,
        pushPendingLocalFirst: Boolean = true,
        forceApplyRemote: Boolean = false,
    ): CloudRestoreResult {
        return try {
            when (
                cloudSyncRepository.pullFromCloud(
                    pushPendingLocalFirst = pushPendingLocalFirst,
                    forceApplyRemote = forceApplyRemote,
                )
            ) {
            CloudSyncRepository.RestoreResult.RESTORED -> {
                loadSettings()
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                if (!silent) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.toast_cloud_restore_complete),
                        toastType = ToastType.SUCCESS
                    )
                }
                CloudRestoreResult.RESTORED
            }
            CloudSyncRepository.RestoreResult.UNCHANGED -> {
                if (!silent) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.toast_cloud_already_current),
                        toastType = ToastType.SUCCESS
                    )
                }
                CloudRestoreResult.RESTORED
            }
            CloudSyncRepository.RestoreResult.NO_BACKUP -> {
                if (!silent) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.toast_no_cloud_backup),
                        toastType = ToastType.INFO
                    )
                }
                CloudRestoreResult.NO_BACKUP
            }
            CloudSyncRepository.RestoreResult.FAILED -> {
                if (!silent) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.toast_cloud_restore_failed),
                        toastType = ToastType.ERROR
                    )
                }
                CloudRestoreResult.FAILED
            }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.recordException(
                throwable = error,
                context = mapOf(
                    "error_area" to "Settings",
                    "cloud_flow" to "settings_restore"
                )
            )
            if (!silent) {
                _uiState.value = _uiState.value.copy(
                    toastMessage = error.message ?: context.getString(R.string.toast_cloud_restore_failed),
                    toastType = ToastType.ERROR
                )
            }
            CloudRestoreResult.FAILED
        }
    }

    fun onCloudProfileSwitchHandled() {
        if (_uiState.value.shouldSwitchProfile) {
            _uiState.value = _uiState.value.copy(shouldSwitchProfile = false)
        }
    }

    fun checkForAppUpdates(force: Boolean, showNoUpdateFeedback: Boolean) {
        if (!appUpdateRepository.supportsSelfUpdate()) {
            _uiState.value = _uiState.value.copy(showAppUpdateDialog = force)
            return
        }

        viewModelScope.launch {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Checking)
            val result = appUpdateRepository.getLatestUpdate()
            updatePreferences.setLastCheckAtMs(System.currentTimeMillis())

            result.onSuccess { update ->
                val localVer = appUpdateRepository.getInstalledVersionName()
                val isNewer = com.arflix.tv.updater.VersionUtils.isRemoteNewer(update.tag, localVer)

                if (isNewer) {
                    updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.UpdateAvailable(update))
                    val ignoredTag = updatePreferences.ignoredTag.first()
                    if (com.arflix.tv.updater.shouldShowAppUpdateDialog(
                            force = force,
                            updateTag = update.tag,
                            persistedIgnoredTag = ignoredTag,
                            sessionIgnoredTag = updateStatusManager.sessionIgnoredTag,
                        )
                    ) {
                        _uiState.value = _uiState.value.copy(showAppUpdateDialog = true)
                    }
                } else {
                    if (showNoUpdateFeedback) {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.toast_latest_version),
                            toastType = ToastType.INFO
                        )
                    }
                    updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Success)
                }
            }.onFailure { error ->
                if (showNoUpdateFeedback) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = error.message ?: context.getString(R.string.update_check_failed),
                        toastType = ToastType.ERROR
                    )
                }
                updateStatusManager.updateStatus(
                    com.arflix.tv.updater.UpdateStatus.Failure(
                        error.message ?: context.getString(R.string.update_check_failed)
                    )
                )
            }
        }
    }

    fun dismissAppUpdateDialog() {
        _uiState.value = _uiState.value.copy(showAppUpdateDialog = false, showUnknownSourcesDialog = false)
    }

    fun ignoreAppUpdate() {
        val currentStatus = updateStatusManager.status.value
        if (currentStatus is com.arflix.tv.updater.UpdateStatus.UpdateAvailable) {
            updateStatusManager.sessionIgnoredTag = currentStatus.update.tag
            viewModelScope.launch {
                updatePreferences.setIgnoredTag(currentStatus.update.tag)
            }
        }
        _uiState.value = _uiState.value.copy(showAppUpdateDialog = false)
        updateStatusManager.reset()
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
        if (!ApkInstaller.canRequestPackageInstalls(context)) {
            _uiState.value = _uiState.value.copy(showUnknownSourcesDialog = true, showAppUpdateDialog = false)
            return
        }

        downloadJob = viewModelScope.launch {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Downloading(0f, update))

            val dest = ApkInstaller.buildUpdateDestinationFile(context, update.assetName)
            ApkInstaller.cleanupDownloadedUpdates(context, keepPath = dest.absolutePath)

            val result = withContext(Dispatchers.IO) {
                apkDownloader.download(update.assetUrl, dest) { downloaded, total ->
                    val progress = if (total != null && total > 0L) {
                        (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else null

                    updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Downloading(progress, update))
                }
            }

            result.onSuccess { file ->
                updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.ReadyToInstall(file.absolutePath, update))
                installAppUpdateOrRequestPermission()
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
            ApkInstaller.cleanupDownloadedUpdates(context)
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.UpdateAvailable(currentStatus.update))
        }
    }

    fun installAppUpdateOrRequestPermission() {
        val currentStatus = updateStatusManager.status.value
        if (currentStatus !is com.arflix.tv.updater.UpdateStatus.ReadyToInstall && currentStatus !is com.arflix.tv.updater.UpdateStatus.Failure) return

        val apkPath = if (currentStatus is com.arflix.tv.updater.UpdateStatus.ReadyToInstall) currentStatus.apkPath else return
        val update = currentStatus.update
        val apkFile = File(apkPath)

        if (!apkFile.exists()) {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Failure("Downloaded file is missing", update))
            return
        }

        if (!ApkInstaller.canRequestPackageInstalls(context)) {
            _uiState.value = _uiState.value.copy(showUnknownSourcesDialog = true, showAppUpdateDialog = false)
            return
        }

        val conflictMsg = ApkInstaller.checkSignatureConflict(context, apkFile)
        if (conflictMsg != null) {
            updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Failure(conflictMsg, update))
            return
        }

        ApkInstaller.launchInstall(context, apkFile)
        updateStatusManager.updateStatus(com.arflix.tv.updater.UpdateStatus.Installing(update))

        viewModelScope.launch {
            updatePreferences.setIgnoredTag(update.tag)
        }
    }

    fun openUnknownSourcesSettings() {
        ApkInstaller.buildUnknownSourcesSettingsIntent(context)?.let { intent ->
            context.startActivity(intent)
        }
    }

    // ========== Trakt Authentication ==========

    fun startTraktAuth() {
        val current = _uiState.value
        if (current.isTraktAuthStarting || current.isTraktPolling) return

        traktStartupJob?.cancel()
        traktPollingJob?.cancel()
        traktStartupJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                traktCode = null,
                isTraktAuthStarting = true,
                isTraktPolling = false,
                traktUsername = null,
                toastMessage = null
            )

            try {
                traktRepository.logout()
                val deviceCode = withContext(Dispatchers.IO) {
                    traktRepository.getDeviceCode()
                }
                _uiState.value = _uiState.value.copy(
                    traktCode = deviceCode,
                    isTraktAuthStarting = false,
                    isTraktAuthenticated = false,
                    traktUsername = null,
                    isTraktPolling = true
                )

                // Start polling for token
                startTraktPolling(deviceCode)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e

                System.err.println("SettingsVM: failed to start Trakt auth: ${e.message}")
                val message = when (e) {
                    is retrofit2.HttpException -> context.getString(R.string.settings_trakt_activation_failed_http, e.code())
                    else -> context.getString(R.string.settings_trakt_activation_failed)
                }
                _uiState.value = _uiState.value.copy(
                    traktCode = null,
                    isTraktAuthStarting = false,
                    isTraktPolling = false,
                    traktUsername = null,
                    toastMessage = message,
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun reconnectTrakt() {
        viewModelScope.launch {
            cancelTraktAuth()
            traktRepository.logout()
            _uiState.value = _uiState.value.copy(
                isTraktAuthenticated = false,
                traktUsername = null,
                traktExpiration = null
            )
            startTraktAuth()
        }
    }

    private fun startTraktPolling(deviceCode: TraktDeviceCode) {
        traktPollingJob?.cancel()
        traktPollingJob = viewModelScope.launch {
            val expiresAt = System.currentTimeMillis() + (deviceCode.expiresIn * 1000)
            var lastFailure: String? = null
            var pollDelayMs = deviceCode.interval.coerceAtLeast(1) * 1000L

            while (System.currentTimeMillis() < expiresAt) {
                delay(pollDelayMs)

                try {
                    traktRepository.pollForToken(deviceCode.deviceCode)

                    // Get the expiration date
                    val expirationDate = traktRepository.getTokenExpirationDate()

                    // Success!
                    // Trakt and Simkl can coexist. MDBList remains an exclusive legacy provider.
                    simklPollingJob?.cancel()
                    simklPollingJob = null
                    syncProviderStore.setMdbListApiKey(null)
                    syncProviderStore.onProviderConnected(com.arflix.tv.data.repository.sync.SyncProvider.TRAKT)
                    val simklStillConnected = simklAuthManager.isConnected()
                    val trackingPreferences = syncProviderStore.getTrackingPreferences()
                    _uiState.value = _uiState.value.copy(
                        isTraktAuthenticated = true,
                        traktUsername = null,
                        isMdbListConnected = false,
                        mdbListUsername = null,
                        isSimklConnected = simklStillConnected,
                        isSimklPolling = false,
                        simklUserCode = null,
                        simklVerificationUrl = null,
                        traktCode = null,
                        isTraktAuthStarting = false,
                        isTraktPolling = false,
                        traktExpiration = expirationDate,
                        trackingWatchlistReadMode = trackingPreferences.watchlistReadMode,
                        trackingContinueReadMode = trackingPreferences.continueWatchingReadMode,
                        trackingWatchedReadMode = trackingPreferences.watchedReadMode,
                        trackingWriteToTrakt = trackingPreferences.writeToTrakt == true,
                        trackingWriteToSimkl = trackingPreferences.writeToSimkl == true,
                        toastMessage = context.getString(R.string.toast_trakt_connected),
                        toastType = ToastType.SUCCESS
                    )
                    refreshIntegrationUsernames(
                        profileManager.getProfileIdSync(),
                        isTraktConnected = true,
                        isMdbListConnected = false,
                        isSimklConnected = simklStillConnected
                    )
                    traktRepository.clearContinueWatchingCache()
                    runCatching { traktRepository.getContinueWatching() }
                    performFullSync(silent = true)
                    syncLocalStateToCloud(silent = true, force = true)
                    runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                    return@launch
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e

                    val httpError = e as? retrofit2.HttpException
                    val isPending = when {
                        httpError?.code() == 400 -> true
                        else -> e.message?.contains("400") == true ||
                            e.message?.contains("pending", ignoreCase = true) == true
                    }
                    if (isPending) continue

                    // Trakt uses 429 to ask device clients to slow down. Keep the
                    // activation alive and honor Retry-After instead of aborting it.
                    if (httpError?.code() == 429) {
                        val retryAfterMs = httpError.response()
                            ?.headers()
                            ?.get("Retry-After")
                            ?.toLongOrNull()
                            ?.times(1000L)
                        pollDelayMs = maxOf(
                            pollDelayMs + 1_000L,
                            retryAfterMs ?: 0L
                        ).coerceAtMost(30_000L)
                        continue
                    }

                    lastFailure = when (httpError?.code()) {
                        404 -> context.getString(R.string.settings_trakt_code_invalid)
                        409 -> context.getString(R.string.settings_trakt_code_used)
                        410 -> context.getString(R.string.settings_activation_code_expired)
                        418 -> context.getString(R.string.settings_trakt_authorization_denied)
                        null -> context.getString(R.string.settings_trakt_authorization_failed)
                        else -> context.getString(R.string.settings_trakt_authorization_failed_http, httpError.code())
                    }
                    break
                }
            }

            // Expired or failed
            _uiState.value = _uiState.value.copy(
                traktCode = null,
                isTraktAuthStarting = false,
                isTraktPolling = false,
                traktUsername = null,
                toastMessage = lastFailure ?: context.getString(R.string.settings_activation_code_expired),
                toastType = ToastType.ERROR
            )
        }
    }

    fun cancelTraktAuth() {
        traktPollingJob?.cancel()
        traktStartupJob?.cancel()
        _uiState.value = _uiState.value.copy(
            traktCode = null,
            isTraktAuthStarting = false,
            isTraktPolling = false,
            traktUsername = null
        )
    }

    fun disconnectTrakt() {
        viewModelScope.launch {
            cancelTraktAuth()
            traktRepository.logout()
            syncProviderStore.onProviderDisconnected(com.arflix.tv.data.repository.sync.SyncProvider.TRAKT)
            val preferences = syncProviderStore.getTrackingPreferences()
            _uiState.value = _uiState.value.copy(
                isTraktAuthenticated = false,
                traktUsername = null,
                traktExpiration = null,
                lastSyncTime = null,
                syncedMovies = 0,
                syncedEpisodes = 0,
                trackingWatchlistReadMode = preferences.watchlistReadMode,
                trackingContinueReadMode = preferences.continueWatchingReadMode,
                trackingWatchedReadMode = preferences.watchedReadMode,
                trackingWriteToTrakt = false,
                trackingWriteToSimkl = preferences.writeToSimkl == true,
                toastMessage = context.getString(R.string.toast_trakt_disconnected),
                toastType = ToastType.SUCCESS
            )
            syncLocalStateToCloud(silent = true, force = true)
        }
    }

    // ========== MDBList Authentication (API key) ==========

    /**
     * Connect MDBList using a user API key from mdblist.com/preferences.
     * MDBList and Trakt are mutually exclusive per profile, so connecting MDBList
     * disconnects Trakt for the active profile.
     */
    fun connectMdbList(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty() || _uiState.value.mdbListConnecting) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(mdbListConnecting = true)
            val valid = runCatching { mdbListRepository.validateKey(trimmed) }.getOrDefault(false)
            if (!valid) {
                _uiState.value = _uiState.value.copy(
                    mdbListConnecting = false,
                    toastMessage = context.getString(R.string.mdblist_invalid_key),
                    toastType = ToastType.ERROR
                )
                return@launch
            }
            // Mutual exclusion: drop Trakt and Simkl for this profile.
            cancelTraktAuth()
            runCatching { traktRepository.logout() }
            simklPollingJob?.cancel()
            simklPollingJob = null
            runCatching { simklAuthManager.disconnect() }
            syncProviderStore.setMdbListApiKey(trimmed)
            syncProviderStore.onProviderConnected(com.arflix.tv.data.repository.sync.SyncProvider.MDBLIST)
            val trackingPreferences = syncProviderStore.getTrackingPreferences()
            _uiState.value = _uiState.value.copy(
                mdbListConnecting = false,
                isMdbListConnected = true,
                mdbListUsername = null,
                isTraktAuthenticated = false,
                traktUsername = null,
                traktExpiration = null,
                isSimklConnected = false,
                simklUsername = null,
                isSimklPolling = false,
                simklUserCode = null,
                simklVerificationUrl = null,
                lastSyncTime = null,
                syncedMovies = 0,
                syncedEpisodes = 0,
                trackingWatchlistReadMode = trackingPreferences.watchlistReadMode,
                trackingContinueReadMode = trackingPreferences.continueWatchingReadMode,
                trackingWatchedReadMode = trackingPreferences.watchedReadMode,
                trackingWriteToTrakt = trackingPreferences.writeToTrakt == true,
                trackingWriteToSimkl = trackingPreferences.writeToSimkl == true,
                toastMessage = context.getString(R.string.mdblist_connected),
                toastType = ToastType.SUCCESS
            )
            refreshIntegrationUsernames(
                profileManager.getProfileIdSync(),
                isTraktConnected = false,
                isMdbListConnected = true,
                isSimklConnected = false
            )
            // The MDBList watchlist is pulled when the Watchlist screen next loads.
            syncLocalStateToCloud(silent = true, force = true)
            runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
        }
    }

    fun disconnectMdbList() {
        viewModelScope.launch {
            syncProviderStore.setMdbListApiKey(null)
            syncProviderStore.onProviderDisconnected(com.arflix.tv.data.repository.sync.SyncProvider.MDBLIST)
            val trackingPreferences = syncProviderStore.getTrackingPreferences()
            _uiState.value = _uiState.value.copy(
                isMdbListConnected = false,
                mdbListUsername = null,
                trackingWatchlistReadMode = trackingPreferences.watchlistReadMode,
                trackingContinueReadMode = trackingPreferences.continueWatchingReadMode,
                trackingWatchedReadMode = trackingPreferences.watchedReadMode,
                trackingWriteToTrakt = trackingPreferences.writeToTrakt == true,
                trackingWriteToSimkl = trackingPreferences.writeToSimkl == true,
                toastMessage = context.getString(R.string.mdblist_disconnected),
                toastType = ToastType.SUCCESS
            )
            syncLocalStateToCloud(silent = true, force = true)
        }
    }

    // ========== Simkl Authentication ==========

    fun startSimklAuth() {
        simklPollingJob?.cancel()
        simklPollingJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSimklAuthStarting = true)
            runCatching {
                val pinRes = simklAuthManager.startPinAuth()
                _uiState.value = _uiState.value.copy(
                    isSimklAuthStarting = false,
                    isSimklPolling = true,
                    simklUserCode = pinRes.userCode,
                    simklVerificationUrl = pinRes.verificationUrl
                )
                startSimklPolling(pinRes.userCode, pinRes.expiresIn, pinRes.interval)
            }.onFailure { e ->
                if (e is CancellationException) throw e
                _uiState.value = _uiState.value.copy(
                    isSimklAuthStarting = false,
                    isSimklPolling = false,
                    simklUserCode = null,
                    simklVerificationUrl = null,
                    toastMessage = context.getString(R.string.toast_simkl_auth_error, e.message ?: ""),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    private fun startSimklPolling(userCode: String, expiresInSec: Int, intervalSec: Int) {
        simklPollingJob?.cancel()
        simklPollingJob = viewModelScope.launch {
            val expiresAt = System.currentTimeMillis() + (expiresInSec * 1000L)
            val pollDelayMs = intervalSec.coerceAtLeast(3) * 1000L

            while (System.currentTimeMillis() < expiresAt) {
                delay(pollDelayMs)
                try {
                    val success = simklAuthManager.pollPinAuth(userCode)
                    if (success) {
                        syncProviderStore.setMdbListApiKey(null)
                        val traktStillConnected = traktRepository.hasTrakt()
                        val trackingPreferences = syncProviderStore.getTrackingPreferences()
                        _uiState.value = _uiState.value.copy(
                            isSimklPolling = false,
                            isSimklConnected = true,
                            simklUserCode = null,
                            simklVerificationUrl = null,
                            isTraktAuthenticated = traktStillConnected,
                            isMdbListConnected = false,
                            mdbListUsername = null,
                            trackingWatchlistReadMode = trackingPreferences.watchlistReadMode,
                            trackingContinueReadMode = trackingPreferences.continueWatchingReadMode,
                            trackingWatchedReadMode = trackingPreferences.watchedReadMode,
                            trackingWriteToTrakt = trackingPreferences.writeToTrakt == true,
                            trackingWriteToSimkl = trackingPreferences.writeToSimkl == true,
                            toastMessage = context.getString(R.string.toast_simkl_connected),
                            toastType = ToastType.SUCCESS
                        )
                        refreshIntegrationUsernames(
                            profileManager.getProfileIdSync(),
                            isTraktConnected = traktStillConnected,
                            isMdbListConnected = false,
                            isSimklConnected = true
                        )
                        syncLocalStateToCloud(silent = true, force = true)
                        runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                        return@launch
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    AppLogger.e("SettingsViewModel", "Simkl polling error: ${e.message}")
                }
            }
            _uiState.value = _uiState.value.copy(
                isSimklPolling = false,
                simklUserCode = null,
                simklVerificationUrl = null,
                toastMessage = context.getString(R.string.toast_simkl_timed_out),
                toastType = ToastType.ERROR
            )
        }
    }

    fun pollSimklAuth() {
        val userCode = _uiState.value.simklUserCode ?: return
        simklPollingJob?.cancel()
        simklPollingJob = viewModelScope.launch {
            runCatching {
                val success = simklAuthManager.pollPinAuth(userCode)
                if (success) {
                    syncProviderStore.setMdbListApiKey(null)
                    val traktStillConnected = traktRepository.hasTrakt()
                    val trackingPreferences = syncProviderStore.getTrackingPreferences()
                    _uiState.value = _uiState.value.copy(
                        isSimklPolling = false,
                        isSimklConnected = true,
                        simklUserCode = null,
                        simklVerificationUrl = null,
                        isTraktAuthenticated = traktStillConnected,
                        isMdbListConnected = false,
                        mdbListUsername = null,
                        trackingWatchlistReadMode = trackingPreferences.watchlistReadMode,
                        trackingContinueReadMode = trackingPreferences.continueWatchingReadMode,
                        trackingWatchedReadMode = trackingPreferences.watchedReadMode,
                        trackingWriteToTrakt = trackingPreferences.writeToTrakt == true,
                        trackingWriteToSimkl = trackingPreferences.writeToSimkl == true,
                        toastMessage = context.getString(R.string.toast_simkl_connected),
                        toastType = ToastType.SUCCESS
                    )
                    refreshIntegrationUsernames(
                        profileManager.getProfileIdSync(),
                        isTraktConnected = traktStillConnected,
                        isMdbListConnected = false,
                        isSimklConnected = true
                    )
                    syncLocalStateToCloud(silent = true, force = true)
                    runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                }
            }
        }
    }

    fun disconnectSimkl() {
        simklPollingJob?.cancel()
        simklPollingJob = null
        viewModelScope.launch {
            simklAuthManager.disconnect()
            val preferences = syncProviderStore.getTrackingPreferences()
            _uiState.value = _uiState.value.copy(
                isSimklConnected = false,
                isSimklPolling = false,
                simklUserCode = null,
                simklVerificationUrl = null,
                simklUsername = null,
                trackingWatchlistReadMode = preferences.watchlistReadMode,
                trackingContinueReadMode = preferences.continueWatchingReadMode,
                trackingWatchedReadMode = preferences.watchedReadMode,
                trackingWriteToTrakt = preferences.writeToTrakt == true,
                trackingWriteToSimkl = false,
                toastMessage = context.getString(R.string.toast_simkl_disconnected),
                toastType = ToastType.SUCCESS
            )
        }
    }

    fun setTrackingReadMode(
        feature: com.arflix.tv.data.repository.sync.TrackingFeature,
        mode: com.arflix.tv.data.repository.sync.TrackingReadMode
    ) {
        viewModelScope.launch {
            syncProviderStore.setReadMode(feature, mode)
            val preferences = syncProviderStore.getTrackingPreferences()
            _uiState.value = _uiState.value.copy(
                trackingWatchlistReadMode = preferences.watchlistReadMode,
                trackingContinueReadMode = preferences.continueWatchingReadMode,
                trackingWatchedReadMode = preferences.watchedReadMode
            )
            syncLocalStateToCloud(silent = true, force = true)
        }
    }

    fun setTrackingWriteTarget(provider: com.arflix.tv.data.repository.sync.SyncProvider, enabled: Boolean) {
        viewModelScope.launch {
            syncProviderStore.setWriteTarget(provider, enabled)
            val preferences = syncProviderStore.getTrackingPreferences()
            _uiState.value = _uiState.value.copy(
                trackingWriteToTrakt = preferences.writeToTrakt == true,
                trackingWriteToSimkl = preferences.writeToSimkl == true
            )
            syncLocalStateToCloud(silent = true, force = true)
        }
    }

    fun dismissToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    fun logout() {
        viewModelScope.launch {
            cancelCloudAuth()
            _uiState.value = _uiState.value.copy(
                toastMessage = context.getString(R.string.toast_signing_out),
                toastType = ToastType.INFO
            )
            authRepository.signOut()
            _uiState.value = _uiState.value.copy(
                toastMessage = context.getString(R.string.toast_signed_out),
                toastType = ToastType.SUCCESS
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        traktPollingJob?.cancel()
        iptvGroupLoadJob?.cancel()
        stopAiKeyServerInternal()
        plexHomeServerPollingJob?.cancel()
    }
}

private fun IptvConfig.syncSignature(): String {
    val playlistsSignature = playlists
        .joinToString("|") { playlist ->
            listOf(
                playlist.id,
                playlist.name,
                playlist.m3uUrl,
                playlist.epgUrl,
                playlist.epgUrls.orEmpty().joinToString(","),
                playlist.enabled.toString()
            ).joinToString("~")
        }
    return listOf(
        m3uUrl,
        epgUrl,
        stalkerPortalUrl,
        stalkerMacAddress,
        playlistsSignature
    ).joinToString("||")
}
