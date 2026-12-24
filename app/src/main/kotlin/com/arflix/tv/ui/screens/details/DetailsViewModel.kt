package com.arflix.tv.ui.screens.details

import android.content.Context
import android.util.Log
import com.arflix.tv.R
import com.arflix.tv.ui.screens.player.safePlaybackHeaders
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arflix.tv.data.model.Addon
import com.arflix.tv.data.model.AddonType
import com.arflix.tv.data.model.CastMember
import com.arflix.tv.data.model.Episode
import com.arflix.tv.data.model.EpisodeIdentity
import com.arflix.tv.data.model.MediaItem
import com.arflix.tv.data.model.MediaType
import com.arflix.tv.data.api.VodRequestApi
import com.arflix.tv.data.api.VodRequestBody
import com.arflix.tv.data.model.PersonDetails
import com.arflix.tv.data.model.Review
import com.arflix.tv.data.model.StreamSource
import com.arflix.tv.data.model.Subtitle
import com.arflix.tv.data.api.TmdbApi
import com.arflix.tv.data.api.TraktComment
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.HomeServerRepository
import com.arflix.tv.data.repository.LauncherContinueWatchingRepository
import com.arflix.tv.data.repository.MediaRepository
import com.arflix.tv.data.repository.ProfileManager
import com.arflix.tv.data.repository.SeriesEpisodeAvailability
import com.arflix.tv.data.repository.StreamRepository
import com.arflix.tv.data.repository.providerScopedStreamIdentity
import com.arflix.tv.data.repository.TraktRepository
import com.arflix.tv.data.repository.WatchHistoryRepository
import com.arflix.tv.data.repository.WatchlistRepository
import com.arflix.tv.data.repository.offline.OfflineDownloadRepository
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.AnimeMapper
import com.arflix.tv.util.AnimeSeasonStructure
import com.arflix.tv.util.Constants
import com.arflix.tv.util.isLocalPlaybackNewer
import com.arflix.tv.util.settingsDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

data class DetailsUiState(
    val isLoading: Boolean = true,
    val item: MediaItem? = null,
    val imdbId: String? = null,  // Real IMDB ID for stream resolution
    val tvdbId: Int? = null,     // TVDB ID for Kitsu anime mapping
    val logoUrl: String? = null,
    val trailerKey: String? = null,
    val episodes: List<Episode> = emptyList(),
    val totalSeasons: Int = 1,
    val currentSeason: Int = 1,
    val cast: List<CastMember> = emptyList(),
    val crew: List<CastMember> = emptyList(),
    val similar: List<MediaItem> = emptyList(),
    val similarLogoUrls: Map<String, String> = emptyMap(),
    val reviews: List<Review> = emptyList(),
    val error: String? = null,
    // Person modal
    val showPersonModal: Boolean = false,
    val selectedPerson: PersonDetails? = null,
    val isLoadingPerson: Boolean = false,
    // Streams
    val streams: List<StreamSource> = emptyList(),
    val subtitles: List<Subtitle> = emptyList(),
    val isLoadingStreams: Boolean = false,
    val streamSearchStartTime: Long = 0L,
    val completedAddons: Int = 0,
    val totalAddons: Int = 0,
    val hasStreamingAddons: Boolean = true,
    /** The "Search your IPTV playlist" source row (#1218): the Xtream playlist can be searched by hand. */
    val iptvVodSearchRow: Boolean = false,
    /** The open manual playlist search, or null. */
    val iptvVodSearch: IptvVodSearchUiState? = null,
    val addonOrderedIds: List<String> = emptyList(),
    val isInWatchlist: Boolean = false,
    val showEpisodeRatings: Boolean = true,
    // Toast
    val toastMessage: String? = null,
    val toastType: ToastType = ToastType.INFO,
    // Genre names
    val genres: List<String> = emptyList(),
    val language: String? = null,
    // Budget (movies only)
    val budget: String? = null,
    val certification: String? = null,
    // Show status
    val showStatus: String? = null,
    // Streaming services from TMDB watch providers
    val streamingServices: List<StreamingServiceUi> = emptyList(),
    val providerRegion: String? = null,
    // Initial positions for Continue Watching navigation
    val initialEpisodeIndex: Int = 0,
    val initialSeasonIndex: Int = 0,
    // Season progress: Map<seasonNumber, Pair<watchedCount, totalCount>>
    val seasonProgress: Map<Int, Pair<Int, Int>> = emptyMap(),
    // IPTV-only mode: seasons the provider does not carry at all (their TMDB list stays visible).
    val unavailableSeasons: Set<Int> = emptySet(),
    val playSeason: Int? = null,
    val playEpisode: Int? = null,
    val playTmdbSeason: Int? = null,
    val playTmdbEpisode: Int? = null,
    val playLabel: String? = null,
    val playPositionMs: Long? = null,
    val autoPlaySingleSource: Boolean = true,
    val autoPlayMinQuality: String = "Any",
    // TMDB collection (franchise) info — populated for movies that belong to a collection
    val collectionId: Int? = null,
    val collectionName: String? = null,
    val collectionItems: List<MediaItem> = emptyList(),
    val collectionPosterPath: String? = null
)

data class StreamingServiceUi(
    val name: String,
    val logoUrl: String? = null
)

private data class PlayTarget(
    val season: Int? = null,
    val episode: Int? = null,
    val label: String,
    val positionMs: Long? = null
)

private data class SeasonProgressResult(
    val progress: Map<Int, Pair<Int, Int>>,
    val hasWatched: Boolean,
    val nextUnwatched: Pair<Int, Int>?
)

private data class ResumeInfo(
    val season: Int? = null,
    val episode: Int? = null,
    val label: String,
    val positionMs: Long
)

internal fun episodePlayLabelResource(
    season: Int,
    episode: Int,
    hasWatchedEpisodes: Boolean,
    resumePositionMs: Long? = null
): Int = if (
    season == 1 && episode == 1 && !hasWatchedEpisodes && (resumePositionMs ?: 0L) <= 0L
) {
    R.string.play_start_s1e1
} else {
    R.string.continue_season_episode
}

// TMDB Genre mappings
private val movieGenres = mapOf(
    28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy",
    80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
    14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
    9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 10770 to "TV Movie",
    53 to "Thriller", 10752 to "War", 37 to "Western"
)

private val tvGenres = mapOf(
    10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy",
    80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
    10762 to "Kids", 9648 to "Mystery", 10763 to "News", 10764 to "Reality",
    10765 to "Sci-Fi & Fantasy", 10766 to "Soap", 10767 to "Talk",
    10768 to "War & Politics", 37 to "Western"
)

private val languages = mapOf(
    "en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German",
    "it" to "Italian", "pt" to "Portuguese", "ja" to "Japanese", "ko" to "Korean",
    "zh" to "Chinese", "hi" to "Hindi", "ru" to "Russian", "ar" to "Arabic",
    "nl" to "Dutch", "sv" to "Swedish", "pl" to "Polish", "tr" to "Turkish",
    "th" to "Thai", "vi" to "Vietnamese", "id" to "Indonesian", "tl" to "Tagalog"
)

/**
 * Format budget number to human-readable string
 */
private fun formatBudget(budget: Long): String {
    return when {
        budget >= 1_000_000_000 -> "$${budget / 1_000_000_000.0}B"
        budget >= 1_000_000 -> "$${budget / 1_000_000}M"
        budget >= 1_000 -> "$${budget / 1_000}K"
        else -> "$$budget"
    }
}

enum class ToastType {
    SUCCESS, ERROR, INFO
}

/** Manual search in the Xtream playlist's VOD (#1218): typing a title, then picking an entry. */
data class IptvVodSearchUiState(
    val query: String,
    val editing: Boolean,
    val isSeries: Boolean,
    val isSearching: Boolean = false,
    val searched: Boolean = false,
    val hits: List<com.arflix.tv.data.repository.IptvVodSearchHit> = emptyList(),
    val isLinking: Boolean = false
)

private fun isSupplementalStream(stream: StreamSource): Boolean =
    stream.addonId == "iptv_xtream_vod" || stream.addonId == HomeServerRepository.ADDON_ID

private fun Addon.isVodStreamingAddon(): Boolean =
    isEnabled &&
        type != AddonType.SUBTITLE &&
        true

internal fun overviewLooksIncomplete(overview: String): Boolean {
    val value = overview.trim()
    return value.isBlank() || value.endsWith("...") || value.length < 140
}

internal fun selectBestOverview(
    item: MediaItem,
    candidateOverview: String,
    searchMatches: List<MediaItem>,
): String {
    val base = candidateOverview.trim()
    if (!overviewLooksIncomplete(base) || item.title.isBlank()) return base

    val bestMatch = searchMatches
        .filter { it.overview.isNotBlank() }
        .maxByOrNull { match ->
            val idBonus = if (match.id == item.id) 2_000 else 0
            val titleBonus = if (match.title.equals(item.title, ignoreCase = true)) 1_000 else 0
            val typeBonus = if (match.mediaType == item.mediaType) 120 else 0
            val qualityBonus = if (!overviewLooksIncomplete(match.overview)) 80 else 0
            idBonus + titleBonus + typeBonus + qualityBonus + match.overview.length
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

// Headroom kept free next to a download, so the device does not run completely full.
private const val OFFLINE_FREE_SPACE_RESERVE_BYTES = 200L * 1024 * 1024

@HiltViewModel
class DetailsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaRepository: MediaRepository,
    private val profileManager: ProfileManager,
    private val traktRepository: TraktRepository,
    private val remoteSyncManager: com.arflix.tv.data.repository.sync.RemoteSyncManager,
    private val streamRepository: StreamRepository,
    private val animeMapper: AnimeMapper,
    private val tmdbApi: TmdbApi,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val watchlistRepository: WatchlistRepository,
    private val cloudSyncRepository: CloudSyncRepository,
    private val launcherContinueWatchingRepository: LauncherContinueWatchingRepository,
    private val offlineDownloadRepository: OfflineDownloadRepository
    , private val vodRequestApi: VodRequestApi
) : ViewModel() {

    companion object {
        private const val TAG = "DetailsViewModel"
        private const val MIN_COMMUNITY_REVIEW_CHARS = 40
        private const val MAX_COMMUNITY_REVIEW_CHARS = 1400
        private const val MIN_COMMUNITY_REVIEW_WORDS = 8
        private const val MIN_COMMUNITY_REVIEW_COUNT = 1
    }

    private val _uiState = MutableStateFlow(DetailsUiState())
    // What the IPTV provider carries for the open show; null = unknown or not filtering.
    private val episodeAvailability = MutableStateFlow<SeriesEpisodeAvailability?>(null)
    private var episodeAvailabilityJob: Job? = null
    // The screen sees the episodes the provider offers; everything in this class keeps working on _uiState.
    val uiState: StateFlow<DetailsUiState> = combine(_uiState, episodeAvailability, ::applyEpisodeAvailability)
        .stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value)

    private var currentMediaType: MediaType = MediaType.MOVIE
    private var currentMediaId: Int = 0
    private var animeSeasonStructure: AnimeSeasonStructure? = null
    // The episode the user last started playing from this screen, kept so that returning from the
    // player (which recreates the details screen) points the Continue button at that episode even
    // when the play was too brief to record a resume point. Scoped to a media id.
    private var lastPlayedMediaId: Int = 0
    private var lastPlayedIdentity: EpisodeIdentity? = null
    @Volatile private var vodRequestInFlight = false

    fun requestVodMedia() {
        if (vodRequestInFlight || currentMediaId <= 0 || com.arflix.tv.util.Constants.VOD_REQUEST_API_KEY.isBlank()) return
        vodRequestInFlight = true
        viewModelScope.launch {
            try {
                val response = vodRequestApi.requestMedia(
                    apiKey = com.arflix.tv.util.Constants.VOD_REQUEST_API_KEY,
                    request = VodRequestBody(
                        mediaId = currentMediaId,
                        mediaType = if (currentMediaType == MediaType.MOVIE) "movie" else "tv",
                        seasons = if (currentMediaType == MediaType.TV) "all" else null,
                    ),
                )
                val message = when (response.code()) {
                    201 -> R.string.vod_request_created
                    202 -> R.string.vod_request_already_available
                    401 -> R.string.vod_request_not_authenticated
                    403 -> R.string.vod_request_forbidden
                    409 -> R.string.vod_request_already_requested
                    else -> if (response.isSuccessful) R.string.vod_request_created else R.string.vod_request_failed
                }
                showToast(context.getString(message), if (response.isSuccessful) ToastType.SUCCESS else ToastType.ERROR)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                showToast(context.getString(R.string.vod_request_failed), ToastType.ERROR)
            } finally {
                vodRequestInFlight = false
            }
        }
    }

    fun recordPlayedEpisode(mediaId: Int, identity: EpisodeIdentity?) {
        lastPlayedMediaId = mediaId
        lastPlayedIdentity = identity
    }
    private var vodAppendJob: kotlinx.coroutines.Job? = null
    private var vodCompletedRequestId: Long = -1L
    private var vodCompletionCountedRequestId: Long = -1L
    private var addonSearchFinishedRequestId: Long = -1L
    private var homeServerCompletedRequestId: Long = -1L
    private var homeServerCompletionCountedRequestId: Long = -1L

    // Home servers and IPTV VOD run outside the add-on search but count as sources in "x/y checked".
    private fun supplementalDone(requestId: Long, hasHomeServer: Boolean): Int =
        (if (vodCompletedRequestId == requestId) 1 else 0) +
            (if (hasHomeServer && homeServerCompletedRequestId == requestId) 1 else 0)
    private var homeServerAppendJob: kotlinx.coroutines.Job? = null
    private var loadStreamsJob: kotlinx.coroutines.Job? = null
    private var loadStreamsRequestId: Long = 0L

    private fun updateEmptySourceLoading(requestId: Long) {
        if (requestId != loadStreamsRequestId) return
        val current = _uiState.value
        _uiState.value = current.copy(
            isLoadingStreams = emptySourceSearchStillLoading(
                hasStreams = current.streams.isNotEmpty(),
                addonsFinished = addonSearchFinishedRequestId == requestId,
                homeServerFinished = homeServerCompletedRequestId == requestId,
                vodFinished = vodAppendJob == null || vodCompletedRequestId == requestId
            )
        )
    }
    private var focusedStreamPrewarmJob: kotlinx.coroutines.Job? = null
    private var streamListPrewarmJob: kotlinx.coroutines.Job? = null
    private var lastStreamListPrewarmKey: String = ""
    // Guards overlapping season loads: only the most recently requested season may apply its result.
    private var seasonLoadJob: kotlinx.coroutines.Job? = null
    private var seasonLoadRequestedSeason: Int = -1
    /** Set to true after loadDetails() child coroutines finish populating episodes/seasons. */
    @Volatile private var initialLoadComplete = false
    private fun autoPlaySingleSourceKey() = profileManager.profileBooleanKey("auto_play_single_source")
    private fun autoPlayMinQualityKey() = profileManager.profileStringKey("auto_play_min_quality")
    private fun showBudgetKey() = profileManager.profileBooleanKey("show_budget_on_home")
    private fun showCertificationKey() = profileManager.profileBooleanKey("show_certification")
    private fun showEpisodeRatingsKey() = profileManager.profileBooleanKey("show_episode_ratings")

    private fun isBlankRating(value: String): Boolean {
        return value.isBlank() || value == "0.0" || value == "0"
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

    private fun mergeItem(primary: MediaItem, fallback: MediaItem?): MediaItem {
        if (fallback == null) return primary
        return primary.copy(
            title = primary.title.ifBlank { fallback.title },
            subtitle = primary.subtitle.ifBlank { fallback.subtitle },
            overview = primary.overview.ifBlank { fallback.overview },
            year = primary.year.ifBlank { fallback.year },
            releaseDate = primary.releaseDate ?: fallback.releaseDate,
            rating = primary.rating.ifBlank { fallback.rating },
            duration = primary.duration.ifBlank { fallback.duration },
            imdbRating = if (isBlankRating(primary.imdbRating)) fallback.imdbRating else primary.imdbRating,
            tmdbRating = if (isBlankRating(primary.tmdbRating)) fallback.tmdbRating else primary.tmdbRating,
            image = primary.image.ifBlank { fallback.image },
            backdrop = primary.backdrop ?: fallback.backdrop,
            primaryNetworkLogo = primary.primaryNetworkLogo ?: fallback.primaryNetworkLogo,
            genreIds = if (primary.genreIds.isEmpty()) fallback.genreIds else primary.genreIds,
            originalLanguage = primary.originalLanguage ?: fallback.originalLanguage,
            isOngoing = primary.isOngoing || fallback.isOngoing,
            totalEpisodes = primary.totalEpisodes ?: fallback.totalEpisodes,
            watchedEpisodes = primary.watchedEpisodes ?: fallback.watchedEpisodes,
            certification = primary.certification ?: fallback.certification,
            budget = primary.budget ?: fallback.budget,
            revenue = primary.revenue ?: fallback.revenue,
            status = primary.status ?: fallback.status
        )
    }

    private suspend fun resolveBestOverview(item: MediaItem): String {
        if (!overviewLooksIncomplete(item.overview) || item.title.isBlank()) return item.overview.trim()
        val searchMatches = try {
            mediaRepository.search(item.title)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
        return selectBestOverview(item, item.overview, searchMatches)
    }

    fun loadDetails(mediaType: MediaType, mediaId: Int, initialSeason: Int? = null, initialEpisode: Int? = null) {
        val sameMediaAsBefore = currentMediaType == mediaType && currentMediaId == mediaId
        currentMediaType = mediaType
        currentMediaId = mediaId
        animeSeasonStructure = null
        // Returning to the same show (e.g. from the player) keeps the answer, so the list does not jump.
        if (!sameMediaAsBefore) episodeAvailability.value = null
        episodeAvailabilityJob?.cancel()
        initialLoadComplete = false
        vodAppendJob?.cancel()
        homeServerAppendJob?.cancel()
        streamListPrewarmJob?.cancel()
        focusedStreamPrewarmJob?.cancel()
        lastStreamListPrewarmKey = ""

        viewModelScope.launch {
            try {
                val prefs = context.settingsDataStore.data.first()
                val autoPlaySingleSource = prefs[autoPlaySingleSourceKey()] ?: true
                val autoPlayMinQuality = normalizeAutoPlayMinQuality(prefs[autoPlayMinQualityKey()])
                val showBudget = prefs[showBudgetKey()] ?: true
                val showCertification = prefs[showCertificationKey()] ?: true
                val showEpisodeRatings = prefs[showEpisodeRatingsKey()] ?: true

                val previousState = _uiState.value
                val previousMatches = previousState.item?.id == mediaId &&
                    previousState.item?.mediaType == mediaType
                // When re-entering the same show (e.g. the details screen was recreated behind the
                // player), the ViewModel survives in the back stack but the nav-arg episode target is
                // stale (frozen at the original deeplink). Prefer the episode the user last played
                // (recorded even for brief plays) so the Continue button follows it; fall back to
                // re-deriving from the viewed season. The season rail keeps whatever season the user
                // was browsing (previousState.currentSeason).
                val reentry = previousMatches && previousState.currentSeason > 0
                val playedIdentity = lastPlayedIdentity?.takeIf { lastPlayedMediaId == mediaId }
                val playedSeason = playedIdentity?.tmdbSeason
                val playedEpisode = playedIdentity?.tmdbEpisode
                // A finished episode must not stay pinned as the Continue target; the next unwatched
                // episode (or the saved resume point) decides instead.
                val playedEpisodeWatched = reentry && mediaType == MediaType.TV &&
                    playedSeason != null && playedEpisode != null &&
                    runCatching {
                        val key = "show_tmdb:$mediaId:$playedSeason:$playedEpisode"
                        traktRepository.getWatchedEpisodesFromCache().contains(key) ||
                            traktRepository.getWatchedEpisodesForShow(mediaId).contains(key)
                    }.getOrDefault(false)
                if (reentry) {
                    // Leaving the player still finishes the cloud history and the next-episode entry in
                    // the background; re-derive the Continue target once those have landed.
                    viewModelScope.launch {
                        delay(2_500L)
                        refreshAfterPlayerReturn()
                    }
                }
                val initialSeason = when {
                    reentry -> playedSeason.takeUnless { playedEpisodeWatched }
                    else -> initialSeason
                }
                val initialEpisode = when {
                    reentry -> playedEpisode.takeUnless { playedEpisodeWatched }
                    else -> initialEpisode
                }
                val seasonToLoad = when {
                    reentry -> previousState.currentSeason
                    else -> initialSeason ?: 1
                }
                val hasExplicitEpisodeTarget = mediaType == MediaType.TV && initialSeason != null && initialEpisode != null
                val previousItem = _uiState.value.item?.takeIf {
                    it.id == mediaId && it.mediaType == mediaType
                }
                val cachedFullItem = mediaRepository.getCachedFullItem(mediaType, mediaId)
                val cachedItem = cachedFullItem
                    ?: mediaRepository.getCachedItem(mediaType, mediaId)
                    ?: mediaRepository.getCachedItemFromDisk(mediaType, mediaId)
                val initialItem = cachedItem ?: previousItem
                val cachedLogoUrl = mediaRepository.peekCachedLogoUrl(mediaType, mediaId)
                    ?: previousState.logoUrl?.takeIf { previousMatches }
                val cachedEpisodes = if (mediaType == MediaType.TV) {
                    mediaRepository.peekCachedSeasonEpisodes(mediaId, seasonToLoad)
                        ?: previousState.episodes.takeIf { previousMatches && previousState.currentSeason == seasonToLoad }
                } else null
                val cachedTotalSeasons = if (mediaType == MediaType.TV) {
                    cachedFullItem?.totalEpisodes?.coerceAtLeast(1)
                        ?: previousState.totalSeasons.takeIf { previousMatches && !previousState.isLoading }
                        ?: 1
                } else {
                    1
                }

                _uiState.value = DetailsUiState(
                    isLoading = initialItem == null,
                    item = initialItem,
                    logoUrl = cachedLogoUrl,
                    episodes = cachedEpisodes ?: emptyList(),
                    currentSeason = seasonToLoad,
                    totalSeasons = cachedTotalSeasons,
                    playSeason = initialSeason ?: if (mediaType == MediaType.TV) 1 else null,
                    playEpisode = initialEpisode ?: if (mediaType == MediaType.TV) 1 else null,
                    playTmdbSeason = initialSeason,
                    playTmdbEpisode = initialEpisode,
                    playLabel = if (mediaType == MediaType.TV) {
                        if (initialSeason == null && initialEpisode == null) {
                            context.getString(R.string.play_start_s1e1)
                        } else if (initialSeason == 1 && initialEpisode == 1) {
                            context.getString(R.string.play_start_s1e1)
                        } else {
                            context.getString(R.string.continue_season_episode, initialSeason, initialEpisode)
                        }
                    } else {
                        null
                    },
                    showEpisodeRatings = showEpisodeRatings,
                    autoPlaySingleSource = autoPlaySingleSource,
                    autoPlayMinQuality = autoPlayMinQuality,
                    // A hint set while returning from the player must survive this rebuild.
                    toastMessage = previousState.toastMessage,
                    toastType = previousState.toastType
                )

                fun logDetailsLoadFailure(label: String, throwable: Throwable) {
                    if (throwable is CancellationException) throw throwable
                    Log.w(TAG, "Failed to load details $label", throwable)
                }

                suspend fun <T> loadDetailsPart(label: String, block: suspend () -> T): T? {
                    return runCatching { block() }
                        .onFailure { logDetailsLoadFailure(label, it) }
                        .getOrNull()
                }

                val itemDeferred = async {
                    loadDetailsPart("item") {
                        if (mediaType == MediaType.TV) {
                            mediaRepository.getTvDetails(mediaId)
                        } else {
                            mediaRepository.getMovieDetails(mediaId)
                        }
                    }
                }
                val watchlistDeferred = async {
                    loadDetailsPart("watchlist") {
                        watchlistRepository.isInWatchlist(mediaType, mediaId)
                    } ?: false
                }
                // Fetch real IMDB ID and TVDB ID from TMDB external_ids endpoint
                val externalIdsDeferred = async { resolveExternalIds(mediaType, mediaId) }
                val resumeDeferred = async { fetchResumeInfo(mediaId, mediaType, initialSeason, initialEpisode) }
                // Fetch logo URL concurrently with details to avoid ~1s delay
                val logoDeferred = async { mediaRepository.getLogoUrl(mediaType, mediaId) }

                // For TV shows, also load episodes
                val episodesDeferred = if (mediaType == MediaType.TV) {
                    async {
                        loadDetailsPart("season $seasonToLoad episodes") {
                            mediaRepository.getSeasonEpisodes(mediaId, seasonToLoad)
                        } ?: emptyList<Episode>()
                    }
                } else null

                // For TV shows, fetch season progress (watched/total per season).
                // IMPORTANT: Initialize watched cache FIRST so fetchSeasonProgress()
                // can read from the in-memory cache rather than falling back to a
                // backend query that may return stale or empty data. The async below
                // starts immediately, but initializeWatchedCache() runs synchronously
                // before it, ensuring the cache is populated before fetchSeasonProgress
                // checks getWatchedEpisodesFromCache().
                if (mediaType == MediaType.TV) {
                    runCatching { traktRepository.initializeWatchedCache() }
                }
                val seasonProgressDeferred = if (mediaType == MediaType.TV) {
                    async { fetchSeasonProgress(mediaId) }
                } else null

                val requestMediaId = mediaId
                val requestMediaType = mediaType
                fun isCurrentRequest(): Boolean {
                    return currentMediaId == requestMediaId && currentMediaType == requestMediaType
                }
                fun updateState(block: (DetailsUiState) -> DetailsUiState) {
                    if (!isCurrentRequest()) return
                    _uiState.value = block(_uiState.value)
                }

                if (mediaType == MediaType.TV) {
                    launch {
                        val firstEpisodes = runCatching { episodesDeferred?.await() }.getOrNull()
                        if (!firstEpisodes.isNullOrEmpty()) {
                            val episodeItem = runCatching { itemDeferred.await() }.getOrNull() ?: initialItem
                            val displayedEpisodes = normalizeAnimeEpisodesForDisplay(
                                tmdbId = mediaId,
                                displaySeason = seasonToLoad,
                                item = episodeItem,
                                canonicalEpisodes = firstEpisodes
                            )
                            updateState { state ->
                                if (state.currentSeason == seasonToLoad && state.episodes == displayedEpisodes) {
                                    state
                                } else {
                                    state.copy(
                                        episodes = displayedEpisodes,
                                        currentSeason = seasonToLoad
                                    )
                                }
                            }
                        }
                    }
                }

                val loadedItem = runCatching { itemDeferred.await() }.getOrNull()
                val item = loadedItem ?: initialItem
                if (item == null) {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = context.getString(R.string.details_error_load_failed)
                    )
                    return@launch
                }
                val mergedItem = mergeItem(item, initialItem).let { merged ->
                    merged.copy(overview = resolveBestOverview(merged))
                }
                val hasTrustedTvDetails = mediaType != MediaType.TV || loadedItem != null || cachedFullItem != null

                // Get total seasons for TV shows (stored in totalEpisodes field)
                val totalSeasons = if (mediaType == MediaType.TV) {
                    if (hasTrustedTvDetails) {
                        mergedItem.totalEpisodes?.coerceAtLeast(1) ?: 1
                    } else {
                        1
                    }
                } else 1

                // Map genre IDs to names
                val genreMap = if (mediaType == MediaType.TV) tvGenres else movieGenres
                val genreNames = mergedItem.genreIds.mapNotNull { genreMap[it] }.take(4)

                // Get language name
                val languageName = mergedItem.originalLanguage?.let { languages[it] ?: it.uppercase() }

                // Format budget for movies
                val budgetDisplay = if (mediaType == MediaType.MOVIE && mergedItem.budget != null && mergedItem.budget > 0) {
                    formatBudget(mergedItem.budget)
                } else null
                val visibleBudget = if (showBudget) budgetDisplay else null
                val visibleCertification = if (showCertification) mergedItem.certification else null

                // Get show status
                val showStatus = if (mediaType == MediaType.TV) mergedItem.status else null

                // Initialize watched cache lazily to avoid wiping optimistic local state.
                if (runCatching { traktRepository.getWatchedEpisodesFromCache().isEmpty() }.getOrDefault(true)) {
                    runCatching { traktRepository.initializeWatchedCache() }
                }

                // Check if item is watched (for movies, check Trakt; for TV, check if started)
                val isWatched = if (mediaType == MediaType.MOVIE) {
                    traktRepository.isMovieWatched(mediaId)
                } else {
                    // For TV shows, check if any episode is watched
                    traktRepository.hasWatchedEpisodes(mediaId)
                }
                val itemWithWatchedStatus = mergedItem.copy(isWatched = isWatched)

                val baseState = _uiState.value.copy(
                    isLoading = false,
                    item = itemWithWatchedStatus,
                    totalSeasons = totalSeasons,
                    currentSeason = seasonToLoad,
                    genres = genreNames,
                    language = languageName,
                    budget = visibleBudget,
                    certification = visibleCertification,
                    showStatus = showStatus
                )
                _uiState.value = baseState

                if (mediaType == MediaType.TV &&
                    !animeMapper.isAnimeContent(mediaId, mergedItem.genreIds, mergedItem.originalLanguage)
                ) {
                    loadEpisodeAvailability(
                        mediaId = mediaId,
                        title = mergedItem.title,
                        year = mergedItem.year.toIntOrNull(),
                        imdbId = externalIdsDeferred,
                    )
                }

                // ARM/Kitsu may expose several anime seasons for a single TMDB season. Resolve this
                // after the fast TMDB details path and only replace the UI when the mapping is
                // complete; otherwise the existing TMDB structure remains untouched.
                if (
                    mediaType == MediaType.TV &&
                    animeMapper.isAnimeContent(mediaId, mergedItem.genreIds, mergedItem.originalLanguage)
                ) {
                    launch {
                        val structure = animeMapper.resolveAnimeSeasonStructure(mediaId)
                            ?: return@launch
                        if (!isCurrentRequest()) return@launch
                        val currentState = _uiState.value
                        val canonicalTargetSeason = currentState.playTmdbSeason
                            ?: currentState.playSeason
                            ?: seasonToLoad
                        val canonicalTargetEpisode = currentState.playTmdbEpisode
                            ?: currentState.playEpisode
                            ?: initialEpisode
                            ?: 1
                        val displayTarget = structure.identityForTmdb(
                            canonicalTargetSeason,
                            canonicalTargetEpisode
                        )
                        val requestedDisplaySeason = displayTarget?.displaySeason
                            ?: seasonToLoad.coerceIn(1, structure.seasonCount)
                        val animeEpisodes = loadAnimeDisplaySeason(mediaId, requestedDisplaySeason, structure)
                        if (animeEpisodes.isEmpty() || !isCurrentRequest()) return@launch
                        animeSeasonStructure = structure
                        // Provider numbering cannot be mapped onto remapped anime seasons.
                        episodeAvailability.value = null
                        updateState { state ->
                            state.copy(
                                totalSeasons = structure.seasonCount,
                                currentSeason = requestedDisplaySeason,
                                episodes = animeEpisodes,
                                initialSeasonIndex = requestedDisplaySeason - 1,
                                playSeason = displayTarget?.displaySeason ?: state.playSeason,
                                playEpisode = displayTarget?.displayEpisode ?: state.playEpisode,
                                playTmdbSeason = canonicalTargetSeason,
                                playTmdbEpisode = canonicalTargetEpisode,
                                playLabel = displayTarget?.let {
                                    remapEpisodePlayLabel(
                                        it.displaySeason,
                                        it.displayEpisode,
                                        state.playLabel,
                                        state.playPositionMs
                                    )
                                } ?: state.playLabel
                            )
                        }
                        val displayProgress = runCatching { fetchSeasonProgress(mediaId) }.getOrNull()
                        if (animeSeasonStructure === structure && isCurrentRequest()) {
                            updateState { state ->
                                state.copy(
                                    seasonProgress = displayProgress?.progress ?: state.seasonProgress,
                                    totalSeasons = structure.seasonCount
                                )
                            }
                        }
                    }
                }

                // Calculate initial season index (0-based)
                val initialSeasonIndex = (seasonToLoad - 1).coerceAtLeast(0)
                updateState { it.copy(initialSeasonIndex = initialSeasonIndex) }

                launch {
                    val externalIds = runCatching { externalIdsDeferred.await() }.getOrNull()
                    val imdbId = externalIds?.imdbId
                    val tvdbId = externalIds?.tvdbId
                    if (!imdbId.isNullOrBlank()) {
                        mediaRepository.cacheImdbId(mediaType, mediaId, imdbId)
                        updateState { state -> state.copy(imdbId = imdbId, tvdbId = tvdbId) }
                        // Prefetch streams in background as soon as IMDB ID is available.
                        // When the user presses Play or opens Sources, results are already
                        // cached in StreamRepository, so loading appears near-instant.
                        val prefetchSeason = if (mediaType == MediaType.TV) (initialSeason ?: 1) else null
                        val prefetchEpisode = if (mediaType == MediaType.TV) (initialEpisode ?: 1) else null
                        prefetchStreamsInBackground(imdbId, prefetchSeason, prefetchEpisode)

                        launch {
                            val imdbRating = runCatching {
                                mediaRepository.getImdbRating(mediaType, mediaId, imdbId)
                            }.getOrNull()
                            if (!imdbRating.isNullOrBlank()) {
                                updateState { state ->
                                    state.copy(item = state.item?.copy(imdbRating = imdbRating))
                                }
                            }
                        }

                    } else if (tvdbId != null) {
                        updateState { state -> state.copy(tvdbId = tvdbId) }
                    }
                }

                // Logo URL was fetched concurrently with details via logoDeferred
                launch {
                    val logoUrl = runCatching { logoDeferred.await() }.getOrNull()
                    if (logoUrl != null && logoUrl != _uiState.value.logoUrl) {
                        updateState { state -> state.copy(logoUrl = logoUrl) }
                    }
                }

                launch {
                    delay(180L)
                    val trailerKey = runCatching { mediaRepository.getTrailerKey(mediaType, mediaId) }.getOrNull()
                    if (trailerKey != null) {
                        updateState { state -> state.copy(trailerKey = trailerKey) }
                    }
                }

                launch {
                    delay(220L)
                    val cast = runCatching { mediaRepository.getCast(mediaType, mediaId) }.getOrNull()
                    if (!cast.isNullOrEmpty()) {
                        updateState { state -> state.copy(cast = cast) }
                    }
                    // Served from the credits request above, no second network call.
                    val crew = runCatching { mediaRepository.getCrew(mediaType, mediaId) }.getOrNull()
                    if (!crew.isNullOrEmpty()) {
                        updateState { state -> state.copy(crew = crew) }
                    }
                }

                launch {
                    delay(320L)
                    val similar = runCatching { mediaRepository.getSimilar(mediaType, mediaId) }.getOrNull()
                    if (!similar.isNullOrEmpty()) {
                        val logos = similar.take(8).map { item ->
                            async {
                                val key = "${item.mediaType}_${item.id}"
                                val logo = runCatching {
                                    mediaRepository.getLogoUrl(item.mediaType, item.id)
                                }.getOrNull()
                                if (logo.isNullOrBlank()) null else key to logo
                            }
                        }.mapNotNull { runCatching { it.await() }.getOrNull() }.toMap()
                        updateState { state ->
                            state.copy(
                                similar = similar,
                                similarLogoUrls = logos
                            )
                        }
                    }
                }

                launch {
                    delay(420L)
                    val externalIds = runCatching { externalIdsDeferred.await() }.getOrNull()
                    val reviews = runCatching {
                        loadCommunityReviews(mediaType, mediaId, externalIds?.imdbId)
                    }.getOrNull()
                    if (!reviews.isNullOrEmpty()) {
                        updateState { state -> state.copy(reviews = reviews) }
                    }
                }

                // TMDB collection (franchise) — only for movies
                launch {
                    if (mediaType != MediaType.MOVIE) return@launch
                    val collectionRef = runCatching {
                        mediaRepository.getMovieCollectionRef(mediaId)
                    }.getOrNull()
                    if (collectionRef != null) {
                        updateState { state ->
                            state.copy(
                                collectionId = collectionRef.id,
                                collectionName = collectionRef.name,
                                collectionPosterPath = collectionRef.posterPath
                            )
                        }
                        // Fetch collection items in background
                        launch {
                            val items = runCatching {
                                mediaRepository.getTmdbCollectionItems(collectionRef.id)
                            }.getOrNull() ?: emptyList()
                            updateState { state ->
                                if (state.collectionId == collectionRef.id) {
                                    state.copy(collectionItems = items)
                                } else state
                            }
                        }
                    }
                }

                launch {
                    delay(260L)
                    val servicesResult = runCatching {
                        mediaRepository.getStreamingServices(
                            mediaType = mediaType,
                            mediaId = mediaId,
                            preferredRegion = Locale.getDefault().country
                        )
                    }.getOrNull()
                    if (servicesResult != null) {
                        updateState { state ->
                            state.copy(
                                streamingServices = servicesResult.services.map {
                                    StreamingServiceUi(
                                        name = it.name,
                                        logoUrl = it.logoUrl
                                    )
                                },
                                providerRegion = servicesResult.region
                            )
                        }
                    }
                }

                launch {
                    val episodes = runCatching { episodesDeferred?.await() }.getOrNull()
                    if (!episodes.isNullOrEmpty()) {
                        val resumeTarget = runCatching { resumeDeferred.await() }.getOrNull()
                        val fallbackTargetSeason = initialSeason ?: resumeTarget?.season
                        val fallbackTargetEpisode = initialEpisode ?: resumeTarget?.episode

                        // Decorate episodes with watched status from cache
                        val watchedKeys = runCatching {
                            traktRepository.getWatchedEpisodesForShow(mediaId)
                        }.getOrDefault(emptySet())
                        val decoratedEpisodes = if (watchedKeys.isNotEmpty()) {
                            episodes.map { ep ->
                                val key = "show_tmdb:$mediaId:${ep.seasonNumber}:${ep.episodeNumber}"
                                if (watchedKeys.contains(key)) ep.copy(isWatched = true) else ep
                            }
                        } else if (fallbackTargetSeason != null) {
                            episodes.map { ep ->
                                when {
                                    ep.seasonNumber < fallbackTargetSeason -> ep.copy(isWatched = true)
                                    ep.seasonNumber == fallbackTargetSeason -> ep.copy(
                                        isWatched = ep.episodeNumber < (fallbackTargetEpisode ?: 1)
                                    )
                                    else -> ep
                                }
                            }
                        } else {
                            val seasonNum = episodes.firstOrNull()?.seasonNumber
                            val progress = seasonNum?.let { _uiState.value.seasonProgress[it] }
                            val isFullyWatchedSeason = progress != null && progress.second > 0 && progress.first >= progress.second
                            if (isFullyWatchedSeason) {
                                episodes.map { it.copy(isWatched = true) }
                            } else {
                                episodes
                            }
                        }

                        val targetEpisodeForRow = if (initialSeason == seasonToLoad) initialEpisode else null
                        val nextUnwatchedEpisode = decoratedEpisodes.firstOrNull { !it.isWatched }
                        // Focus the explicit target episode if the caller passed one (deeplink /
                        // Continue Watching tile), otherwise focus the first unwatched episode so
                        // users don't have to scroll past every episode they've already seen.
                        // When every episode in the current season is watched we fall back to
                        // the first episode (index 0) — from there the user can jump to the next
                        // season via the season selector. See issue #117.
                        val initialEpisodeIndex = when {
                            targetEpisodeForRow != null ->
                                decoratedEpisodes.indexOfFirst { it.episodeNumber == targetEpisodeForRow }.coerceAtLeast(0)
                            nextUnwatchedEpisode != null ->
                                decoratedEpisodes.indexOf(nextUnwatchedEpisode).coerceAtLeast(0)
                            else -> 0
                        }
                        val hasWatchedEpisodes = decoratedEpisodes.any { it.isWatched }
                        updateState { state ->
                            val shouldUseEpisodeTarget = !hasExplicitEpisodeTarget &&
                                (state.playLabel.isNullOrBlank() || state.playLabel == context.getString(R.string.play_start_s1e1))
                            state.copy(
                                episodes = decoratedEpisodes,
                                initialEpisodeIndex = initialEpisodeIndex,
                                playSeason = if (shouldUseEpisodeTarget) {
                                    nextUnwatchedEpisode?.seasonNumber ?: if (hasWatchedEpisodes) 1 else state.playSeason
                                } else state.playSeason,
                                playEpisode = if (shouldUseEpisodeTarget) {
                                    nextUnwatchedEpisode?.episodeNumber ?: if (hasWatchedEpisodes) 1 else state.playEpisode
                                } else state.playEpisode,
                                playLabel = if (shouldUseEpisodeTarget) {
                                    if (nextUnwatchedEpisode != null) {
                                        context.getString(
                                            episodePlayLabelResource(
                                                nextUnwatchedEpisode.seasonNumber,
                                                nextUnwatchedEpisode.episodeNumber,
                                                hasWatchedEpisodes || state.seasonProgress.values.any { it.first > 0 },
                                                state.playPositionMs
                                            ),
                                            nextUnwatchedEpisode.seasonNumber,
                                            nextUnwatchedEpisode.episodeNumber
                                        )
                                    } else if (hasWatchedEpisodes) {
                                        context.getString(R.string.play_start_s1e1)
                                    } else {
                                        state.playLabel
                                    }
                                } else state.playLabel
                            )
                        }
                    }
                    initialLoadComplete = true
                }

                launch {
                    val isInWatchlist = runCatching { watchlistDeferred.await() }.getOrDefault(false)
                    updateState { state -> state.copy(isInWatchlist = isInWatchlist) }
                }

                launch {
                    val structureAtRead = animeSeasonStructure
                    val seasonProgressResult = if (structureAtRead == null) {
                        runCatching { seasonProgressDeferred?.await() }.getOrNull()
                    } else {
                        runCatching { fetchSeasonProgress(mediaId) }.getOrNull()
                    }
                    val baseSeasonProgress = seasonProgressResult?.progress ?: emptyMap()
                    val resumeTarget = runCatching { resumeDeferred.await() }.getOrNull()
                    val fallbackTargetSeason = initialSeason ?: resumeTarget?.season
                    val fallbackTargetEpisode = initialEpisode ?: resumeTarget?.episode
                    val seasonProgress = if (
                        fallbackTargetSeason != null &&
                        baseSeasonProgress.values.none { it.first > 0 }
                    ) {
                        val derived = baseSeasonProgress.toMutableMap()
                        val targetSeason = fallbackTargetSeason
                        val targetEpisode = fallbackTargetEpisode ?: 1
                        for ((seasonNum, counts) in baseSeasonProgress) {
                            val totalCount = counts.second
                            val watchedCount = when {
                                seasonNum < targetSeason -> totalCount
                                seasonNum == targetSeason -> (targetEpisode - 1).coerceIn(0, totalCount)
                                else -> 0
                            }
                            derived[seasonNum] = Pair(watchedCount, totalCount)
                        }
                        derived
                    } else {
                        baseSeasonProgress
                    }
                    val resolvedTotalSeasons = if (mediaType == MediaType.TV) {
                        maxOf(baseState.totalSeasons, seasonProgress.keys.maxOrNull() ?: 0, 1)
                    } else {
                        baseState.totalSeasons
                    }
                    updateState { state ->
                        if (structureAtRead == null && animeSeasonStructure != null) {
                            state
                        } else {
                            state.copy(
                                seasonProgress = seasonProgress,
                                totalSeasons = resolvedTotalSeasons
                            )
                        }
                    }
                }

                launch {
                    val resumeInfo = runCatching { resumeDeferred.await() }.getOrNull()
                    if (initialSeason != null && initialEpisode != null && mediaType == MediaType.TV) {
                        val matchedResume = resumeInfo?.takeIf {
                            it.season == initialSeason && it.episode == initialEpisode
                        }
                        updateState { state ->
                            val displayTarget = animeSeasonStructure?.identityForTmdb(
                                initialSeason,
                                initialEpisode
                            )
                            state.copy(
                                playSeason = displayTarget?.displaySeason ?: initialSeason,
                                playEpisode = displayTarget?.displayEpisode ?: initialEpisode,
                                playTmdbSeason = initialSeason,
                                playTmdbEpisode = initialEpisode,
                                playLabel = displayTarget?.let {
                                    if (matchedResume == null && it.displaySeason == 1 && it.displayEpisode == 1) {
                                        context.getString(R.string.play_start_s1e1)
                                    } else {
                                        context.getString(R.string.continue_season_episode, it.displaySeason, it.displayEpisode)
                                    }
                                } ?: matchedResume?.label ?: if (initialSeason == 1 && initialEpisode == 1) {
                                    context.getString(R.string.play_start_s1e1)
                                } else {
                                    context.getString(R.string.continue_season_episode, initialSeason, initialEpisode)
                                },
                                playPositionMs = matchedResume?.positionMs
                            )
                        }
                        return@launch
                    }
                    if (resumeInfo != null) {
                        // Fast path: show Continue immediately from local history.
                        val playTarget = buildPlayTarget(mediaType, null, resumeInfo)
                        updateState { state ->
                            val displayTarget = playTarget?.let { target ->
                                val targetSeason = target.season ?: return@let null
                                val targetEpisode = target.episode ?: return@let null
                                animeSeasonStructure?.identityForTmdb(targetSeason, targetEpisode)
                            }
                            state.copy(
                                playSeason = displayTarget?.displaySeason ?: playTarget?.season,
                                playEpisode = displayTarget?.displayEpisode ?: playTarget?.episode,
                                playTmdbSeason = playTarget?.season,
                                playTmdbEpisode = playTarget?.episode,
                                playLabel = displayTarget?.let {
                                    remapEpisodePlayLabel(
                                        it.displaySeason,
                                        it.displayEpisode,
                                        playTarget.label,
                                        playTarget.positionMs
                                    )
                                } ?: playTarget?.label,
                                playPositionMs = playTarget?.positionMs
                            )
                        }
                    } else {
                        val seasonProgressResult = runCatching { seasonProgressDeferred?.await() }.getOrNull()
                        val playTarget = buildPlayTarget(mediaType, seasonProgressResult, null)
                        updateState { state ->
                            val displayTarget = playTarget?.let { target ->
                                val targetSeason = target.season ?: return@let null
                                val targetEpisode = target.episode ?: return@let null
                                animeSeasonStructure?.identityForTmdb(targetSeason, targetEpisode)
                            }
                            state.copy(
                                playSeason = displayTarget?.displaySeason ?: playTarget?.season,
                                playEpisode = displayTarget?.displayEpisode ?: playTarget?.episode,
                                playTmdbSeason = playTarget?.season,
                                playTmdbEpisode = playTarget?.episode,
                                playLabel = displayTarget?.let {
                                    remapEpisodePlayLabel(
                                        it.displaySeason,
                                        it.displayEpisode,
                                        playTarget.label,
                                        playTarget.positionMs
                                    )
                                } ?: playTarget?.label,
                                playPositionMs = playTarget?.positionMs
                            )
                        }
                    }
                }

                if (mediaType == MediaType.TV) {
                    launch {
                        val titleForPrefetch = baseState.item?.title.orEmpty().ifBlank { mergedItem.title }
                        if (titleForPrefetch.isBlank()) {
                            return@launch
                        }
                        // Start immediately with TMDB/title so resolver can warm caches ASAP.
                        runCatching {
                            streamRepository.prefetchSeriesVodInfo(
                                imdbId = null,
                                title = titleForPrefetch,
                                year = mergedItem.year.toIntOrNull(),
                                tmdbId = mediaId
                            )
                        }.onFailure { logDetailsLoadFailure("series VOD prefetch", it) }
                        val externalIds = runCatching { externalIdsDeferred.await() }.getOrNull()
                        runCatching {
                            streamRepository.prefetchSeriesVodInfo(
                                imdbId = externalIds?.imdbId,
                                title = titleForPrefetch,
                                year = mergedItem.year.toIntOrNull(),
                                tmdbId = mediaId
                            )
                        }.onFailure { logDetailsLoadFailure("series VOD prefetch with IMDB ID", it) }
                        val resumeInfo = runCatching { resumeDeferred.await() }.getOrNull()
                        val loadedEpisodes = runCatching { episodesDeferred?.await() }.getOrNull().orEmpty()
                        val targetSeason = initialSeason
                            ?: resumeInfo?.season
                            ?: loadedEpisodes.firstOrNull()?.seasonNumber
                            ?: seasonToLoad
                        val targetEpisode = initialEpisode
                            ?: resumeInfo?.episode
                            ?: loadedEpisodes.firstOrNull()?.episodeNumber
                            ?: 1
                        runCatching {
                            streamRepository.prefetchEpisodeVod(
                                imdbId = externalIds?.imdbId,
                                year = mergedItem.year.toIntOrNull(),
                                season = targetSeason,
                                episode = targetEpisode,
                                title = titleForPrefetch,
                                tmdbId = mediaId
                            )
                        }.onFailure { logDetailsLoadFailure("episode VOD prefetch", it) }
                    }
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message
                )
            }
        }
    }

    /**
     * IPTV-only mode: asks which episodes the provider carries. Cached provider data answers first so the
     * list is right on the first frame when the show was seen before; the network answer follows.
     */
    private fun loadEpisodeAvailability(
        mediaId: Int,
        title: String,
        year: Int?,
        imdbId: kotlinx.coroutines.Deferred<ExternalIds?>,
    ) {
        episodeAvailabilityJob = viewModelScope.launch {
            val imdb = runCatching { withTimeoutOrNull(2_000L) { imdbId.await() } }.getOrNull()?.imdbId
            for (allowNetwork in listOf(false, true)) {
                val availability = runCatching {
                    streamRepository.getIptvOnlyEpisodeAvailability(title, mediaId, imdb, year, allowNetwork)
                }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                if (currentMediaId != mediaId || animeSeasonStructure != null) return@launch
                // A failed or inconclusive lookup never takes back an earlier answer.
                if (availability != null) episodeAvailability.value = availability
            }
        }
    }

    fun loadSeason(seasonNumber: Int) {
        if (currentMediaType != MediaType.TV) return
        // Don't reload if already on this season
        if (_uiState.value.currentSeason == seasonNumber && _uiState.value.episodes.isNotEmpty()) return
        // Ignore a duplicate request for a load that is already in flight (the click handler and the
        // hover effect can both ask for the same season).
        if (seasonLoadRequestedSeason == seasonNumber && seasonLoadJob?.isActive == true) return

        // Cancel any in-flight season load so only the most recently requested season can win —
        // otherwise an older, slower request could finish last and display the wrong season's
        // episodes for the currently selected season.
        seasonLoadJob?.cancel()
        seasonLoadRequestedSeason = seasonNumber
        seasonLoadJob = viewModelScope.launch {
            // Keep current episodes visible while loading new ones
            val currentEpisodes = _uiState.value.episodes

            try {
                val structure = animeSeasonStructure
                val episodes = if (structure != null) {
                    loadAnimeDisplaySeason(currentMediaId, seasonNumber, structure)
                } else {
                    val canonicalEpisodes = mediaRepository.getSeasonEpisodes(currentMediaId, seasonNumber)
                    normalizeAnimeEpisodesForDisplay(
                        tmdbId = currentMediaId,
                        displaySeason = seasonNumber,
                        item = _uiState.value.item,
                        canonicalEpisodes = canonicalEpisodes
                    )
                }
                // A newer request superseded this one while we were fetching — drop the stale result.
                if (seasonLoadRequestedSeason != seasonNumber) return@launch
                if (episodes.isNotEmpty()) {
                    // Decorate episodes with watched status from cache
                    val watchedKeys = runCatching {
                        traktRepository.getWatchedEpisodesForShow(currentMediaId)
                    }.getOrDefault(emptySet())
                    val decoratedEpisodes = if (watchedKeys.isNotEmpty()) {
                        episodes.map { ep ->
                            val key = "show_tmdb:$currentMediaId:${ep.tmdbSeasonNumber}:${ep.tmdbEpisodeNumber}"
                            if (watchedKeys.contains(key)) ep.copy(isWatched = true) else ep
                        }
                    } else {
                        val progress = _uiState.value.seasonProgress[seasonNumber]
                        val isFullyWatchedSeason = progress != null && progress.second > 0 && progress.first >= progress.second
                        if (isFullyWatchedSeason) {
                            episodes.map { it.copy(isWatched = true) }
                        } else {
                            episodes
                        }
                    }

                    // Re-check after the watched-status fetch (another suspension point) so a
                    // superseded request never overwrites the newer season's episodes.
                    if (seasonLoadRequestedSeason != seasonNumber) return@launch
                    _uiState.value = _uiState.value.copy(
                        episodes = decoratedEpisodes,
                        currentSeason = seasonNumber
                    )
                } else {
                    // If no episodes returned, keep current and show error
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.details_no_episodes_season, seasonNumber),
                        toastType = ToastType.ERROR
                    )
                }
            } catch (e: CancellationException) {
                // Superseded by a newer season request — leave the newer load's state untouched.
                throw e
            } catch (e: Exception) {
                // On error, keep showing current episodes
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_load_season, seasonNumber),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    private suspend fun loadAnimeDisplaySeason(
        tmdbId: Int,
        displaySeason: Int,
        structure: AnimeSeasonStructure
    ): List<Episode> {
        val identities = structure.seasons[displaySeason] ?: return emptyList()
        val canonicalBySeason = identities
            .map { it.tmdbSeason }
            .distinct()
            .associateWith { season ->
                mediaRepository.getSeasonEpisodes(tmdbId, season).associateBy { it.episodeNumber }
            }
        return identities.mapNotNull { identity ->
            canonicalBySeason[identity.tmdbSeason]
                ?.get(identity.tmdbEpisode)
                ?.copy(
                    seasonNumber = identity.displaySeason,
                    episodeNumber = identity.displayEpisode,
                    identity = identity
                )
        }
    }

    fun resolveEpisodeIdentity(
        displaySeason: Int?,
        displayEpisode: Int?,
        tmdbSeason: Int?,
        tmdbEpisode: Int?
    ): EpisodeIdentity? {
        if (displaySeason == null || displayEpisode == null || tmdbSeason == null || tmdbEpisode == null) {
            return null
        }
        return animeSeasonStructure?.identityForDisplay(displaySeason, displayEpisode)
            ?: animeSeasonStructure?.identityForTmdb(tmdbSeason, tmdbEpisode)
            ?: EpisodeIdentity(displaySeason, displayEpisode, tmdbSeason, tmdbEpisode)
    }

    private fun normalizeAnimeEpisodesForDisplay(
        tmdbId: Int,
        displaySeason: Int,
        item: MediaItem?,
        canonicalEpisodes: List<Episode>
    ): List<Episode> {
        val usesAbsoluteNumbers = canonicalEpisodes.isNotEmpty() &&
            canonicalEpisodes.first().episodeNumber != 1 &&
            animeMapper.isAnimeContent(tmdbId, item?.genreIds.orEmpty(), item?.originalLanguage)
        if (!usesAbsoluteNumbers) return canonicalEpisodes
        return canonicalEpisodes.mapIndexed { index, episode ->
            episode.copy(
                episodeNumber = index + 1,
                seasonNumber = displaySeason,
                identity = EpisodeIdentity(
                    displaySeason = displaySeason,
                    displayEpisode = index + 1,
                    tmdbSeason = episode.seasonNumber,
                    tmdbEpisode = episode.episodeNumber
                )
            )
        }
    }

    fun toggleWatched(episodeIndex: Int? = null) {
        val currentItem = _uiState.value.item ?: return

        viewModelScope.launch {
            try {
                if (currentMediaType == MediaType.MOVIE) {
                    val newWatched = !currentItem.isWatched
                    if (newWatched) {
                        traktRepository.markMovieWatched(currentMediaId)
                        watchHistoryRepository.removeFromHistory(currentMediaId, null, null)
                    } else {
                        traktRepository.markMovieUnwatched(currentMediaId)
                    }
                    _uiState.value = _uiState.value.copy(
                        item = currentItem.copy(isWatched = newWatched),
                        playLabel = null,
                        playPositionMs = null,
                        toastMessage = if (newWatched) context.getString(R.string.details_marked_watched) else context.getString(R.string.details_marked_unwatched),
                        toastType = ToastType.SUCCESS
                    )
                    runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                } else {
                    // The index comes from the list on screen, which may have hidden episodes.
                    val targetEpisode = uiState.value.episodes.getOrNull(episodeIndex ?: 0)
                    if (targetEpisode == null) {
                        _uiState.value = _uiState.value.copy(
                            toastMessage = context.getString(R.string.details_no_episode_selected),
                            toastType = ToastType.ERROR
                        )
                        return@launch
                    }

                    val episodeWatched = !targetEpisode.isWatched
                    if (episodeWatched) {
                        traktRepository.markEpisodeWatched(
                            currentMediaId,
                            targetEpisode.tmdbSeasonNumber,
                            targetEpisode.tmdbEpisodeNumber
                        )
                        watchHistoryRepository.removeFromHistory(
                            currentMediaId,
                            targetEpisode.tmdbSeasonNumber,
                            targetEpisode.tmdbEpisodeNumber
                        )

                        // Save the NEXT episode to CW (local + cloud) so it appears on all devices
                        try {
                            val nextIdentity = animeSeasonStructure?.nextAfterDisplay(
                                targetEpisode.seasonNumber,
                                targetEpisode.episodeNumber
                            )
                            val nextSeason = nextIdentity?.tmdbSeason ?: targetEpisode.tmdbSeasonNumber
                            val nextEp = nextIdentity?.tmdbEpisode ?: targetEpisode.tmdbEpisodeNumber + 1
                            traktRepository.saveLocalContinueWatching(
                                mediaType = MediaType.TV,
                                tmdbId = currentMediaId,
                                title = currentItem.title,
                                posterPath = currentItem.image,
                                backdropPath = currentItem.backdrop,
                                season = nextSeason,
                                episode = nextEp,
                                displaySeason = nextIdentity?.displaySeason ?: nextSeason,
                                displayEpisode = nextIdentity?.displayEpisode ?: nextEp,
                                episodeTitle = null,
                                progress = 3,
                                positionSeconds = 0L,
                                durationSeconds = 1L,
                                year = currentItem.year
                            )
                            watchHistoryRepository.saveProgress(
                                mediaType = MediaType.TV,
                                tmdbId = currentMediaId,
                                title = currentItem.title,
                                poster = currentItem.image,
                                backdrop = currentItem.backdrop,
                                season = nextSeason,
                                episode = nextEp,
                                episodeTitle = null,
                                progress = 0.01f,
                                duration = 0L,
                                position = 0L
                            )
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            com.arflix.tv.util.AppLogger.w("DetailsViewModel", "Failed to mark episode watched/save progress: ${e.message}")
                        }
                    } else {
                        traktRepository.markEpisodeUnwatched(
                            currentMediaId,
                            targetEpisode.tmdbSeasonNumber,
                            targetEpisode.tmdbEpisodeNumber
                        )
                    }

                    val updatedEpisodes = _uiState.value.episodes.map { ep ->
                        if (ep.seasonNumber == targetEpisode.seasonNumber &&
                            ep.episodeNumber == targetEpisode.episodeNumber
                        ) {
                            ep.copy(isWatched = episodeWatched)
                        } else {
                            ep
                        }
                    }

                    val anyWatched = updatedEpisodes.any { it.isWatched }
                    val optimisticProgress = _uiState.value.seasonProgress.toMutableMap().apply {
                        this[targetEpisode.seasonNumber] = Pair(
                            updatedEpisodes.count { it.isWatched },
                            updatedEpisodes.size
                        )
                    }
                    _uiState.value = _uiState.value.copy(
                        item = currentItem.copy(isWatched = anyWatched),
                        episodes = updatedEpisodes,
                        seasonProgress = optimisticProgress,
                        toastMessage = if (episodeWatched) {
                            context.getString(R.string.details_episode_marked_watched, targetEpisode.seasonNumber, targetEpisode.episodeNumber)
                        } else {
                            context.getString(R.string.details_episode_marked_unwatched, targetEpisode.seasonNumber, targetEpisode.episodeNumber)
                        },
                        toastType = ToastType.SUCCESS
                    )
                    refreshSeriesPlayTarget(optimisticProgress)
                    persistSeriesContinueWatchingTarget(currentItem)
                    runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                }
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (e: Exception) {
                Log.e(TAG, "[PlayTarget] Primary watched toggle failed tmdb=$currentMediaId", e)
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_update_watched),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun resetProgressForPlayback(
        mediaType: MediaType,
        season: Int?,
        episode: Int?,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val selectedEpisode = if (mediaType == MediaType.TV) {
                    _uiState.value.episodes.firstOrNull {
                        it.seasonNumber == season && it.episodeNumber == episode
                    }
                } else null
                val canonicalSeason = selectedEpisode?.tmdbSeasonNumber ?: season
                val canonicalEpisode = selectedEpisode?.tmdbEpisodeNumber ?: episode
                watchHistoryRepository.removeFromHistory(
                    currentMediaId,
                    canonicalSeason,
                    canonicalEpisode
                )
                _uiState.value = _uiState.value.copy(playPositionMs = 0L)
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (error: Exception) {
                Log.e(TAG, "[PlayTarget] Failed to reset playback progress", error)
            } finally {
                onComplete()
            }
        }
    }

    fun toggleWatchlist() {
        val currentItem = _uiState.value.item ?: return
        val newInWatchlist = !_uiState.value.isInWatchlist

        viewModelScope.launch {
            try {
                val isAnime = currentItem.mediaType == MediaType.TV &&
                    currentItem.originalLanguage.equals("ja", ignoreCase = true) &&
                    currentItem.genreIds.contains(16)
                val remoteConnected = runCatching { remoteSyncManager.isRemoteConnected() }.getOrDefault(false)
                if (newInWatchlist) {
                    if (remoteConnected && !remoteSyncManager.addToWatchlist(currentMediaType, currentMediaId, isAnime)) {
                        throw IllegalStateException(context.getString(R.string.details_failed_trakt_watchlist_add))
                    }
                    // Pass the full MediaItem so it appears instantly in watchlist
                    watchlistRepository.addToWatchlist(currentMediaType, currentMediaId, currentItem)
                } else {
                    if (remoteConnected && !remoteSyncManager.removeFromWatchlist(currentMediaType, currentMediaId, isAnime)) {
                        throw IllegalStateException(context.getString(R.string.details_failed_trakt_watchlist_remove))
                    }
                    watchlistRepository.removeFromWatchlist(currentMediaType, currentMediaId)
                }
                val cloudPushResult: Result<Unit> = runCatching {
                    cloudSyncRepository.pushLocalSnapshotToCloud()
                }.getOrElse { Result.failure(it) }
                cloudPushResult.onFailure { error ->
                    AppLogger.recordException(
                        throwable = error,
                        context = mapOf(
                            "error_area" to "Watchlist",
                            "watchlist_phase" to "details_toggle_cloud_push",
                            "media_type" to currentMediaType.name.lowercase()
                        )
                    )
                }

                _uiState.value = _uiState.value.copy(
                    isInWatchlist = newInWatchlist,
                    toastMessage = if (newInWatchlist) context.getString(R.string.added_to_watchlist) else context.getString(R.string.watchlist_toast_removed),
                    toastType = ToastType.SUCCESS
                )
            } catch (e: Exception) {
                Log.e("DetailsViewModel", "Error updating watchlist: ${e.message}", e)
                AppLogger.e("DetailsViewModel", "Error updating watchlist: ${e.message}", e)
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_update_watchlist),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun dismissToast() {
        _uiState.value = _uiState.value.copy(toastMessage = null)
    }

    fun showToast(message: String, type: ToastType = ToastType.INFO) {
        _uiState.value = _uiState.value.copy(
            toastMessage = message,
            toastType = type
        )
    }

    fun startOfflineDownload(
        mediaType: MediaType,
        mediaId: Int,
        episode: Episode?,
        stream: StreamSource
    ) {
        viewModelScope.launch {
            val item = _uiState.value.item
            val title = buildString {
                append(item?.title?.takeIf { it.isNotBlank() } ?: stream.source.ifBlank { stream.addonName })
                episode?.let { ep ->
                    append(" S")
                    append(ep.identity.displaySeason.toString().padStart(2, '0'))
                    append('E')
                    append(ep.identity.displayEpisode.toString().padStart(2, '0'))
                }
            }
            val subtitle = episode?.name?.takeIf { it.isNotBlank() }
            val episodeKey = episode?.identity?.let { identity ->
                "s${identity.displaySeason}e${identity.displayEpisode}:tmdb${identity.tmdbSeason}x${identity.tmdbEpisode}"
            }
            // Resolve now, like the player does: a listed debrid/proxy link may have expired, and the
            // resolved source brings the request headers its server wants.
            val resolved = runCatching { streamRepository.resolveStreamForPlayback(stream) }.getOrNull()
                ?.takeIf { offlineDownloadRepository.canDownload(it) }
                ?: stream
            val neededBytes = resolved.sizeBytes ?: stream.sizeBytes
            if (neededBytes != null && neededBytes > 0L) {
                val freeBytes = runCatching {
                    android.os.StatFs(context.filesDir.absolutePath).availableBytes
                }.getOrDefault(Long.MAX_VALUE)
                if (freeBytes < neededBytes + OFFLINE_FREE_SPACE_RESERVE_BYTES) {
                    showToast(context.getString(R.string.offline_download_no_space), ToastType.ERROR)
                    return@launch
                }
            }
            val result = offlineDownloadRepository.enqueue(
                mediaType = mediaType,
                mediaId = mediaId,
                episodeKey = episodeKey,
                title = title,
                subtitle = subtitle,
                posterUrl = item?.image,
                backdropUrl = item?.backdrop,
                stream = resolved,
                headers = resolved.behaviorHints?.proxyHeaders?.request.orEmpty().safePlaybackHeaders()
            )
            if (result.isSuccess) {
                showToast(context.getString(R.string.offline_download_started), ToastType.SUCCESS)
            } else {
                showToast(context.getString(R.string.offline_download_unavailable), ToastType.ERROR)
            }
        }
    }

    private fun isPendingDebridStream(stream: StreamSource): Boolean {
        val text = listOfNotNull(stream.source, stream.addonName, stream.quality, stream.url)
            .joinToString(" ")
            .lowercase()
        return listOf(
            "torrent being downloaded",
            "being downloaded",
            "still downloading",
            "queued",
            "not cached",
            "uncached",
            "cache pending",
            "caching",
            "processing torrent",
            "download in progress"
        ).any { text.contains(it) }
    }

    private fun sortPlayableStreamsFirst(streams: List<StreamSource>): List<StreamSource> {
        return streams.sortedBy { if (isPendingDebridStream(it)) 1 else 0 }
    }

    /**
     * Refresh watched badges and continue target when returning from Player.
     * Uses local caches/history first for near-instant UI updates.
     */
    fun refreshAfterPlayerReturn() {
        val tmdbId = currentMediaId
        if (tmdbId == 0) return
        // Don't run during initial load — would overwrite episodes/seasonProgress with empty data.
        // The isLoading guard alone is insufficient: cached items set isLoading=false immediately,
        // but episodes haven't been populated yet. Wait for the episodes coroutine to finish.
        if (_uiState.value.isLoading || !initialLoadComplete) return
        val mediaType = currentMediaType

        viewModelScope.launch {
            // Force-refresh watched episodes from backend (not just in-memory cache)
            // to pick up episodes marked watched during playback.
            val watchedKeys = if (mediaType == MediaType.TV) {
                runCatching { traktRepository.getWatchedEpisodesForShow(tmdbId) }
                    .getOrDefault(traktRepository.getWatchedEpisodesFromCache())
            } else {
                emptySet()
            }

            // Build all updates in one shot to avoid partial state writes
            val currentState = _uiState.value

            // 1. Update main item watched status
            val updatedItem = currentState.item?.let { currentItem ->
                val watched = if (mediaType == MediaType.MOVIE) {
                    traktRepository.isMovieWatched(tmdbId)
                } else {
                    traktRepository.hasWatchedEpisodes(tmdbId) ||
                        watchedKeys.any { it.startsWith("show_tmdb:$tmdbId:") }
                }
                currentItem.copy(isWatched = watched)
            }

            // 2. Update episode watched badges and season progress
            // Read the LATEST state for episodes — the snapshot captured above may be stale
            // if loadDetails() child coroutines populated episodes after we started.
            val latestForEpisodes = _uiState.value
            var updatedEpisodes = latestForEpisodes.episodes
            var updatedProgress = latestForEpisodes.seasonProgress
            if (mediaType == MediaType.TV && latestForEpisodes.episodes.isNotEmpty()) {
                val prefix = "show_tmdb:$tmdbId:"
                if (watchedKeys.any { it.startsWith(prefix) }) {
                    updatedEpisodes = latestForEpisodes.episodes.map { ep ->
                        val key = "show_tmdb:$tmdbId:${ep.tmdbSeasonNumber}:${ep.tmdbEpisodeNumber}"
                        ep.copy(isWatched = ep.isWatched || watchedKeys.contains(key))
                    }
                    val season = latestForEpisodes.currentSeason
                    val progress = latestForEpisodes.seasonProgress.toMutableMap()
                    progress[season] = Pair(updatedEpisodes.count { it.isWatched }, updatedEpisodes.size)
                    updatedProgress = progress
                }
            }

            // 3. Re-derive play target: try resume info first, then next unwatched episode
            val quickResume = fetchResumeInfoFromHistoryOnly(tmdbId, mediaType)
            val playTarget = if (quickResume != null) {
                PlayTarget(
                    season = quickResume.season,
                    episode = quickResume.episode,
                    label = quickResume.label,
                    positionMs = quickResume.positionMs
                )
            } else if (mediaType == MediaType.TV) {
                // No resume point (episode was finished) — find the next unwatched episode
                deriveNextUnwatchedPlayTarget(tmdbId, watchedKeys)
            } else {
                null
            }

            // Read latest state to avoid overwriting concurrent updates (e.g. seasonProgress)
            val latestState = _uiState.value
            val displayPlayTarget = playTarget?.let { target ->
                val season = target.season ?: return@let null
                val episode = target.episode ?: return@let null
                animeSeasonStructure?.identityForTmdb(season, episode)
            }
            _uiState.value = latestState.copy(
                item = updatedItem ?: latestState.item,
                // Only overwrite episodes if we actually computed watched badges;
                // otherwise keep the latest (avoids blanking if episodes were populated concurrently)
                episodes = if (updatedEpisodes.isNotEmpty()) updatedEpisodes else latestState.episodes,
                // Only update seasonProgress if we actually computed new data; preserve existing otherwise
                seasonProgress = if (updatedProgress !== latestForEpisodes.seasonProgress) updatedProgress else latestState.seasonProgress,
                playSeason = displayPlayTarget?.displaySeason ?: playTarget?.season ?: latestState.playSeason,
                playEpisode = displayPlayTarget?.displayEpisode ?: playTarget?.episode ?: latestState.playEpisode,
                playTmdbSeason = playTarget?.season ?: latestState.playTmdbSeason,
                playTmdbEpisode = playTarget?.episode ?: latestState.playTmdbEpisode,
                playLabel = displayPlayTarget?.let {
                    remapEpisodePlayLabel(
                        it.displaySeason,
                        it.displayEpisode,
                        playTarget.label,
                        playTarget.positionMs
                    )
                } ?: playTarget?.label ?: latestState.playLabel,
                playPositionMs = playTarget?.positionMs ?: 0L
            )
        }
    }

    /**
     * Find the next unwatched episode across all seasons to set the play button target.
     */
    private suspend fun deriveNextUnwatchedPlayTarget(tmdbId: Int, watchedKeys: Set<String>): PlayTarget? {
        return try {
            val tvDetails = tmdbApi.getTvDetails(tmdbId, Constants.TMDB_API_KEY)
            for (seasonNum in 1..tvDetails.numberOfSeasons) {
                val seasonDetails = runCatching {
                    tmdbApi.getTvSeason(tmdbId, seasonNum, Constants.TMDB_API_KEY)
                }.getOrNull() ?: continue
                val firstUnwatched = seasonDetails.episodes.firstOrNull { episode ->
                    val key = "show_tmdb:$tmdbId:$seasonNum:${episode.episodeNumber}"
                    !watchedKeys.contains(key)
                }
                if (firstUnwatched != null) {
                    return PlayTarget(
                        season = seasonNum,
                        episode = firstUnwatched.episodeNumber,
                        label = context.getString(
                            episodePlayLabelResource(
                                seasonNum,
                                firstUnwatched.episodeNumber,
                                watchedKeys.any { it.startsWith("show_tmdb:$tmdbId:") }
                            ),
                            seasonNum,
                            firstUnwatched.episodeNumber
                        )
                    )
                }
            }
            // All episodes watched — offer restart
            PlayTarget(season = 1, episode = 1, label = context.getString(R.string.play_start_s1e1))
        } catch (_: Exception) {
            null
        }
    }

    // ========== Person Modal ==========

    fun loadPerson(personId: Int) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                showPersonModal = true,
                isLoadingPerson = true,
                selectedPerson = null
            )

            try {
                val person = mediaRepository.getPersonDetails(personId)
                _uiState.value = _uiState.value.copy(
                    isLoadingPerson = false,
                    selectedPerson = person
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoadingPerson = false
                )
            }
        }
    }

    fun closePersonModal() {
        _uiState.value = _uiState.value.copy(
            showPersonModal = false,
            selectedPerson = null
        )
    }

    // ========== Stream Resolution ==========

    /**
     * Silently prefetch streams in the background so they are cached by the time
     * the user presses Play or opens Sources. Does not update UI loading state —
     * it only populates StreamRepository's internal cache.
     */
    private var prefetchJob: kotlinx.coroutines.Job? = null
    private fun prefetchStreamsInBackground(imdbId: String, season: Int?, episode: Int?) {
        prefetchJob?.cancel()
        val requestMediaType = currentMediaType
        val requestMediaId = currentMediaId
        prefetchJob = viewModelScope.launch {
            runCatching {
                if (requestMediaType == MediaType.MOVIE) {
                    launch {
                        streamRepository.resolveMovieHomeServerSources(
                            imdbId = imdbId,
                            title = _uiState.value.item?.title.orEmpty(),
                            year = _uiState.value.item?.year?.toIntOrNull(),
                            tmdbId = requestMediaId,
                            timeoutMs = 5_000L
                        )
                    }
                    streamRepository.resolveMovieStreamsProgressive(
                        imdbId = imdbId,
                        title = _uiState.value.item?.title.orEmpty(),
                        year = _uiState.value.item?.year?.toIntOrNull()
                    ).collect { progressive ->
                        prewarmVisibleStreams(
                            sortPlayableStreamsFirst(
                                progressive.streams
                                    .filter { !it.url.isNullOrBlank() && !it.url.orEmpty().startsWith("magnet:", ignoreCase = true) }
                                    .distinctBy(::providerScopedStreamIdentity)
                            )
                        )
                    }
                } else if (season != null && episode != null) {
                    launch {
                        streamRepository.resolveEpisodeHomeServerSources(
                            imdbId = imdbId,
                            season = season,
                            episode = episode,
                            title = _uiState.value.item?.title.orEmpty(),
                            tmdbId = requestMediaId,
                            tvdbId = _uiState.value.tvdbId,
                            timeoutMs = 5_000L
                        )
                    }
                    val prefetchAirDate = _uiState.value.episodes
                        .firstOrNull { it.seasonNumber == season && it.episodeNumber == episode }
                        ?.airDate?.takeIf { it.isNotBlank() }
                    streamRepository.resolveEpisodeStreamsProgressive(
                        imdbId = imdbId,
                        season = season,
                        episode = episode,
                        tmdbId = currentMediaId,
                        tvdbId = _uiState.value.tvdbId,
                        genreIds = _uiState.value.item?.genreIds ?: emptyList(),
                        originalLanguage = _uiState.value.item?.originalLanguage,
                        title = _uiState.value.item?.title ?: "",
                        airDate = prefetchAirDate
                    ).collect { progressive ->
                        prewarmVisibleStreams(
                            sortPlayableStreamsFirst(
                                progressive.streams
                                    .filter { !it.url.isNullOrBlank() && !it.url.orEmpty().startsWith("magnet:", ignoreCase = true) }
                                    .distinctBy(::providerScopedStreamIdentity)
                            )
                        )
                    }
                } else {
                    null
                }
            }
        }
    }

    fun prewarmStream(stream: StreamSource) {
        focusedStreamPrewarmJob?.cancel()
        focusedStreamPrewarmJob = viewModelScope.launch {
            runCatching {
                streamRepository.prewarmStreamForPlayback(stream, allowNetworkWarmup = true)
            }
        }
    }

    fun prewarmStreamsAround(stream: StreamSource, streams: List<StreamSource>) {
        if (streams.isEmpty()) return
        focusedStreamPrewarmJob?.cancel()
        focusedStreamPrewarmJob = viewModelScope.launch {
            val index = streams.indexOf(stream).takeIf { it >= 0 } ?: 0
            val candidates = listOf(index, index + 1, index + 2)
                .mapNotNull { streams.getOrNull(it) }
                .distinctBy { "${it.addonId}:${it.source}:${it.url?.substringBefore('|')?.substringBefore('#')}" }
            runCatching {
                streamRepository.prewarmStreamsForPlayback(
                    streams = candidates,
                    limit = candidates.size,
                    allowNetworkWarmup = true
                )
            }
        }
    }

    private fun prewarmVisibleStreams(streams: List<StreamSource>) {
        if (streams.isEmpty()) return
        val topStreams = streams.take(3)
        val prewarmKey = topStreams.joinToString("|") { stream ->
            "${stream.addonId}:${stream.source}:${stream.url?.substringBefore('|')?.substringBefore('#')}"
        }
        if (prewarmKey == lastStreamListPrewarmKey) return
        lastStreamListPrewarmKey = prewarmKey
        streamListPrewarmJob?.cancel()
        streamListPrewarmJob = viewModelScope.launch {
            runCatching {
                streamRepository.prewarmStreamsForPlayback(
                    streams = topStreams,
                    limit = topStreams.size,
                    allowNetworkWarmup = true
                )
            }
        }
    }

    private var iptvVodSearchJob: Job? = null
    private var streamsEpisodeIdentity: EpisodeIdentity? = null

    /** The user selected "Search your IPTV playlist": opens the title input, prefilled. */
    fun openIptvVodSearch() {
        val item = _uiState.value.item ?: return
        _uiState.value = _uiState.value.copy(
            iptvVodSearch = IptvVodSearchUiState(
                query = item.title,
                editing = true,
                isSeries = currentMediaType != MediaType.MOVIE
            )
        )
    }

    fun editIptvVodSearch() {
        val search = _uiState.value.iptvVodSearch ?: return
        iptvVodSearchJob?.cancel()
        _uiState.value = _uiState.value.copy(iptvVodSearch = search.copy(editing = true, isSearching = false))
    }

    fun dismissIptvVodSearch() {
        iptvVodSearchJob?.cancel()
        _uiState.value = _uiState.value.copy(iptvVodSearch = null)
    }

    fun submitIptvVodSearch(query: String) {
        val search = _uiState.value.iptvVodSearch ?: return
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            dismissIptvVodSearch()
            return
        }
        iptvVodSearchJob?.cancel()
        _uiState.value = _uiState.value.copy(
            iptvVodSearch = search.copy(
                query = trimmed,
                editing = false,
                isSearching = true,
                searched = false,
                hits = emptyList()
            )
        )
        iptvVodSearchJob = viewModelScope.launch {
            val hits = try {
                streamRepository.searchIptvVod(trimmed, search.isSeries)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "[IPTV-VOD] manual search failed: ${e.message}")
                emptyList()
            }
            val current = _uiState.value.iptvVodSearch ?: return@launch
            _uiState.value = _uiState.value.copy(
                iptvVodSearch = current.copy(isSearching = false, searched = true, hits = hits)
            )
        }
    }

    /** The user picked an entry: remember it for this title and offer it in the source list at once. */
    fun linkIptvVodHit(hit: com.arflix.tv.data.repository.IptvVodSearchHit) {
        val search = _uiState.value.iptvVodSearch ?: return
        if (search.isLinking) return
        val requestId = loadStreamsRequestId
        val identity = streamsEpisodeIdentity
        val season = if (hit.isSeries) identity?.tmdbSeason ?: 1 else null
        val episode = if (hit.isSeries) identity?.tmdbEpisode ?: 1 else null
        _uiState.value = _uiState.value.copy(iptvVodSearch = search.copy(isLinking = true))
        iptvVodSearchJob?.cancel()
        iptvVodSearchJob = viewModelScope.launch {
            val (saved, sources) = try {
                streamRepository.linkIptvVod(
                    hit = hit,
                    tmdbId = currentMediaId.takeIf { it > 0 },
                    imdbId = _uiState.value.imdbId,
                    season = season,
                    episode = episode
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "[IPTV-VOD] manual link failed: ${e.message}")
                false to emptyList()
            }
            val playable = sources.filter { !it.url.isNullOrBlank() }
            if (requestId == loadStreamsRequestId && playable.isNotEmpty()) {
                val manualKeys = playable.map(::providerScopedStreamIdentity).toSet()
                _uiState.value = _uiState.value.copy(
                    streams = playable + _uiState.value.streams.filterNot {
                        providerScopedStreamIdentity(it) in manualKeys
                    }
                )
            }
            _uiState.value = _uiState.value.copy(iptvVodSearch = null)
            val message = when {
                playable.isEmpty() && hit.isSeries ->
                    context.getString(R.string.iptv_vod_search_episode_missing, season ?: 1, episode ?: 1)
                !saved -> context.getString(R.string.iptv_vod_search_not_saved)
                else -> context.getString(R.string.iptv_vod_search_linked)
            }
            showToast(message, if (playable.isEmpty()) ToastType.ERROR else ToastType.SUCCESS)
        }
    }

    fun loadStreams(imdbId: String?, identity: EpisodeIdentity? = null) {
        loadStreamsJob?.cancel()
        iptvVodSearchJob?.cancel()
        streamsEpisodeIdentity = identity
        focusedStreamPrewarmJob?.cancel()
        streamListPrewarmJob?.cancel()
        homeServerAppendJob?.cancel()
        // Reset synchronously so the modal opens in loading state immediately,
        // before the coroutine below gets a chance to run.
        _uiState.value = _uiState.value.copy(
            isLoadingStreams = true,
            completedAddons = 0,
            totalAddons = 0,
            streams = emptyList(),
            subtitles = emptyList(),
            iptvVodSearchRow = false,
            iptvVodSearch = null,
            streamSearchStartTime = System.currentTimeMillis()
        )
        vodCompletedRequestId = -1L
        vodCompletionCountedRequestId = -1L
        addonSearchFinishedRequestId = -1L
        homeServerCompletedRequestId = -1L
        homeServerCompletionCountedRequestId = -1L
        val requestId = ++loadStreamsRequestId
        val requestMediaType = currentMediaType
        val requestMediaId = currentMediaId

        loadStreamsJob = viewModelScope.launch {
            fun isCurrentRequest(): Boolean {
                return requestId == loadStreamsRequestId &&
                    currentMediaType == requestMediaType &&
                    currentMediaId == requestMediaId
            }
            if (!isCurrentRequest()) return@launch

            // If the user clicked Play/Sources very fast (e.g. from Search), the background
            // resolveExternalIds might still be running. Try to recover it from cache
            // or wait for the UI state to be updated by the background fetch.
            var currentImdbId = imdbId ?: _uiState.value.imdbId
            if (currentImdbId.isNullOrBlank()) {
                currentImdbId = mediaRepository.getCachedImdbId(requestMediaType, requestMediaId)
            }
            if (currentImdbId.isNullOrBlank()) {
                withTimeoutOrNull(3500) {
                    while (currentImdbId.isNullOrBlank() && isCurrentRequest()) {
                        delay(200)
                        currentImdbId = _uiState.value.imdbId
                    }
                }
            }
            val resolvedImdbId = currentImdbId
            val effectiveStreamId: String? = when {
                !resolvedImdbId.isNullOrBlank() -> resolvedImdbId
                requestMediaId > 0 -> "tmdb:$requestMediaId"
                else -> null
            }

            val orderedAddonIds = streamRepository.installedAddons.first()
                .filter { it.isVodStreamingAddon() }
                .map { it.id }
            _uiState.value = _uiState.value.copy(
                isLoadingStreams = true,
                completedAddons = 0,
                totalAddons = 0,
                streams = emptyList(),
                subtitles = emptyList(),
                addonOrderedIds = orderedAddonIds,
                streamSearchStartTime = System.currentTimeMillis()
            )

            if (requestMediaType == MediaType.MOVIE) {
                val title = _uiState.value.item?.title.orEmpty()
                Log.d(
                    TAG,
                    "[MovieSources] loadStreams start requestId=$requestId mediaId=$requestMediaId imdbId=${resolvedImdbId ?: "null"} title=$title"
                )
            }

            try {
                // Get current item's genre IDs and language for anime detection
                val item = _uiState.value.item
                val genreIds = item?.genreIds ?: emptyList()
                val originalLanguage = item?.originalLanguage
                val canonicalSeason = identity?.tmdbSeason
                val canonicalEpisode = identity?.tmdbEpisode
                val animeQueryOverride = identity?.kitsuQuery
                val hasHomeServerConnections = streamRepository.hasHomeServerConnections()
                val iptvVodAddonEnabled = runCatching {
                    streamRepository.isIptvVodSearchEnabled()
                }.getOrDefault(false)
                if (iptvVodAddonEnabled && streamRepository.hasIptvManualVodSearch(isSeries = requestMediaType != MediaType.MOVIE)) {
                    if (!isCurrentRequest()) return@launch
                    _uiState.value = _uiState.value.copy(iptvVodSearchRow = true)
                }
                // Start VOD append in background - runs parallel to addon stream fetch
                homeServerAppendJob = viewModelScope.launch {
                    try {
                        appendHomeServerSourcesInBackground(
                            imdbId = resolvedImdbId,
                            season = canonicalSeason,
                            episode = canonicalEpisode,
                            timeoutMs = 5_000L,
                            requestId = requestId,
                            requestMediaType = requestMediaType,
                            requestMediaId = requestMediaId
                        )
                    } finally {
                        if (requestId == loadStreamsRequestId) {
                            homeServerCompletedRequestId = requestId
                            if (hasHomeServerConnections && homeServerCompletionCountedRequestId != requestId) {
                                homeServerCompletionCountedRequestId = requestId
                                val current = _uiState.value
                                _uiState.value = current.copy(
                                    completedAddons = current.completedAddons + 1
                                )
                            }
                            updateEmptySourceLoading(requestId)
                        }
                    }
                }
                vodAppendJob?.cancel()
                vodAppendJob = if (iptvVodAddonEnabled) {
                    viewModelScope.launch {
                        // VOD lookups use disk-cached catalogs (near-instant on warm starts).
                        // On rare true cold starts, catalog download can take 15-30s for large providers.
                        val vodTimeout = if (currentMediaType == MediaType.MOVIE) 30_000L else 45_000L
                        appendVodSourceInBackground(
                            imdbId = resolvedImdbId,
                            season = canonicalSeason,
                            episode = canonicalEpisode,
                            countAsAddon = true,
                            timeoutMs = vodTimeout,
                            requestId = requestId,
                            requestMediaType = requestMediaType,
                            requestMediaId = requestMediaId
                        )
                    }
                } else {
                    null
                }

                val result = if (currentMediaType == MediaType.MOVIE) {
                    val enabledAddons = streamRepository.installedAddons.first()
                        .filter { it.isVodStreamingAddon() }
                    val enabledStreamingAddons = enabledAddons.size
                    val stremioCount = enabledAddons.count { it.runtimeKind == com.arflix.tv.data.model.RuntimeKind.STREMIO }
                    val enabledAddonNames = enabledAddons.take(4).joinToString(",") { it.name }
                    Log.d(
                        TAG,
                        "[MovieSources] enabledStreamingAddons=$enabledStreamingAddons requestId=$requestId mediaId=$requestMediaId"
                    )
                    Log.d(
                        TAG,
                        "[MovieSources] addonBreakdown stremio=$stremioCount names=$enabledAddonNames"
                    )
                    if (enabledStreamingAddons == 0) {
                        Log.w(
                            TAG,
                            "[MovieSources] no streaming addons enabled. Install/enable sources in Settings > Addons."
                        )
                    }

                    if (effectiveStreamId.isNullOrBlank()) {
                        Log.w(
                            TAG,
                            "[MovieSources] loadStreams skipped (missing imdbId) requestId=$requestId mediaId=$requestMediaId"
                        )
                        _uiState.value = _uiState.value.copy(
                            isLoadingStreams = false,
                            streams = emptyList(),
                            subtitles = emptyList(),
                            hasStreamingAddons = streamRepository.installedAddons.first()
                                .count { it.isVodStreamingAddon() } > 0 ||
                                hasHomeServerConnections
                        )
                        return@launch
                    }
                    streamRepository.resolveMovieStreamsProgressive(
                        imdbId = effectiveStreamId,
                        title = item?.title.orEmpty(),
                        year = item?.year?.toIntOrNull()
                    ).collect { progressive ->
                        if (!isCurrentRequest()) return@collect
                        // Suspends (DataStore read), so it must run before the supplemental streams are
                        // read: an IPTV-VOD/home-server result appended meanwhile would be overwritten.
                        val addonCount = streamRepository.installedAddons.first()
                            .count { it.isVodStreamingAddon() }
                        if (!isCurrentRequest()) return@collect
                        val existingVod = _uiState.value.streams.filter(::isSupplementalStream)
                        val mergedStreams = sortPlayableStreamsFirst(
                            (progressive.streams + existingVod)
                                .distinctBy(::providerScopedStreamIdentity)
                        )
                        Log.d(
                            TAG,
                            "[MovieSources] progressive requestId=$requestId final=${progressive.isFinal} " +
                                "incoming=${progressive.streams.size} merged=${mergedStreams.size} subtitles=${progressive.subtitles.size}"
                        )
                        if (progressive.isFinal) addonSearchFinishedRequestId = requestId
                        _uiState.value = _uiState.value.copy(
                            isLoadingStreams = emptySourceSearchStillLoading(
                                hasStreams = mergedStreams.isNotEmpty(),
                                addonsFinished = addonSearchFinishedRequestId == requestId,
                                homeServerFinished = homeServerCompletedRequestId == requestId,
                                vodFinished = vodAppendJob == null || vodCompletedRequestId == requestId
                            ),
                            completedAddons = progressive.completedAddons + supplementalDone(requestId, hasHomeServerConnections),
                            totalAddons = maxOf(
                                progressive.totalAddons + (if (iptvVodAddonEnabled) 1 else 0) + (if (hasHomeServerConnections) 1 else 0),
                                progressive.completedAddons + supplementalDone(requestId, hasHomeServerConnections)
                            ),
                            streams = mergedStreams,
                            subtitles = progressive.subtitles,
                            hasStreamingAddons = addonCount > 0 || hasHomeServerConnections
                        )
                        prewarmVisibleStreams(mergedStreams)
                        if (progressive.isFinal) {
                            Log.d(
                                TAG,
                                "[MovieSources] loadStreams completed requestId=$requestId mediaId=$requestMediaId totalStreams=${mergedStreams.size}"
                            )
                        }
                    }
                    return@launch
                } else {
                    if (effectiveStreamId.isNullOrBlank()) {
                        _uiState.value = _uiState.value.copy(
                            isLoadingStreams = false,
                            streams = emptyList(),
                            subtitles = emptyList(),
                            hasStreamingAddons = streamRepository.installedAddons.first()
                                .count { it.isVodStreamingAddon() } > 0 ||
                                hasHomeServerConnections
                        )
                        return@launch
                    }
                    // Look up air date for daily show stream resolution fallback
                    val episodeAirDate = identity?.let { requested ->
                        _uiState.value.episodes.firstOrNull { it.identity == requested }?.airDate
                    }?.takeIf { it.isNotBlank() }

                    streamRepository.resolveEpisodeStreamsProgressive(
                        imdbId = effectiveStreamId,
                        season = canonicalSeason ?: 1,
                        episode = canonicalEpisode ?: 1,
                        tmdbId = currentMediaId,
                        tvdbId = _uiState.value.tvdbId,
                        genreIds = genreIds,
                        originalLanguage = originalLanguage,
                        title = item?.title ?: "",
                        animeQueryOverride = animeQueryOverride,
                        airDate = episodeAirDate
                    ).collect { progressive ->
                        if (!isCurrentRequest()) return@collect
                        // Suspends (DataStore read), so it must run before the supplemental streams are
                        // read: an IPTV-VOD/home-server result appended meanwhile would be overwritten.
                        val addonCount = streamRepository.installedAddons.first()
                            .count { it.isVodStreamingAddon() }
                        if (!isCurrentRequest()) return@collect
                        val existingVod = _uiState.value.streams.filter(::isSupplementalStream)
                        val mergedStreams = sortPlayableStreamsFirst(
                            (progressive.streams + existingVod)
                                .distinctBy(::providerScopedStreamIdentity)
                        )
                        if (progressive.isFinal) addonSearchFinishedRequestId = requestId
                        _uiState.value = _uiState.value.copy(
                            isLoadingStreams = emptySourceSearchStillLoading(
                                hasStreams = mergedStreams.isNotEmpty(),
                                addonsFinished = addonSearchFinishedRequestId == requestId,
                                homeServerFinished = homeServerCompletedRequestId == requestId,
                                vodFinished = vodAppendJob == null || vodCompletedRequestId == requestId
                            ),
                            completedAddons = progressive.completedAddons + supplementalDone(requestId, hasHomeServerConnections),
                            totalAddons = maxOf(
                                progressive.totalAddons + (if (iptvVodAddonEnabled) 1 else 0) + (if (hasHomeServerConnections) 1 else 0),
                                progressive.completedAddons + supplementalDone(requestId, hasHomeServerConnections)
                            ),
                            streams = mergedStreams,
                            subtitles = progressive.subtitles,
                            hasStreamingAddons = addonCount > 0 || hasHomeServerConnections
                        )
                        prewarmVisibleStreams(mergedStreams)
                    }
                    return@launch
                }
            } catch (e: Exception) {
                if (!isCurrentRequest()) return@launch
                if (requestMediaType == MediaType.MOVIE) {
                    Log.e(
                        TAG,
                        "[MovieSources] loadStreams failed requestId=$requestId mediaId=$requestMediaId message=${e.message}",
                        e
                    )
                }
                addonSearchFinishedRequestId = requestId
                updateEmptySourceLoading(requestId)
            }
        }
    }

    fun markEpisodeWatched(season: Int, episode: Int, watched: Boolean) {
        viewModelScope.launch {
            try {
                val selectedEpisode = _uiState.value.episodes.firstOrNull {
                    it.seasonNumber == season && it.episodeNumber == episode
                }
                val canonicalSeason = selectedEpisode?.tmdbSeasonNumber ?: season
                val canonicalEpisode = selectedEpisode?.tmdbEpisodeNumber ?: episode
                if (watched) {
                    traktRepository.markEpisodeWatched(currentMediaId, canonicalSeason, canonicalEpisode)
                    // Also remove from Supabase watch_history (removes from Continue Watching)
                    watchHistoryRepository.removeFromHistory(currentMediaId, canonicalSeason, canonicalEpisode)

                    // Save the NEXT episode to CW (local + cloud) so it appears on all devices
                    val item = _uiState.value.item
                    if (item != null) {
                        try {
                            val nextIdentity = animeSeasonStructure?.nextAfterDisplay(season, episode)
                            val nextSeason = nextIdentity?.tmdbSeason ?: canonicalSeason
                            val nextEp = nextIdentity?.tmdbEpisode ?: canonicalEpisode + 1
                            traktRepository.saveLocalContinueWatching(
                                mediaType = MediaType.TV,
                                tmdbId = currentMediaId,
                                title = item.title,
                                posterPath = item.image,
                                backdropPath = item.backdrop,
                                season = nextSeason,
                                episode = nextEp,
                                displaySeason = nextIdentity?.displaySeason ?: nextSeason,
                                displayEpisode = nextIdentity?.displayEpisode ?: nextEp,
                                episodeTitle = null,
                                progress = 3,
                                positionSeconds = 0L,
                                durationSeconds = 1L,
                                year = item.year
                            )
                            watchHistoryRepository.saveProgress(
                                mediaType = MediaType.TV,
                                tmdbId = currentMediaId,
                                title = item.title,
                                poster = item.image,
                                backdrop = item.backdrop,
                                season = nextSeason,
                                episode = nextEp,
                                episodeTitle = null,
                                progress = 0.01f,
                                duration = 0L,
                                position = 0L
                            )
                        } catch (_: Exception) {}
                    }
                } else {
                    traktRepository.markEpisodeUnwatched(currentMediaId, canonicalSeason, canonicalEpisode)
                }

                // Update local state
                val updatedEpisodes = _uiState.value.episodes.map { ep ->
                    if (ep.seasonNumber == season && ep.episodeNumber == episode) {
                        ep.copy(isWatched = watched)
                    } else ep
                }
                val optimisticProgress = _uiState.value.seasonProgress.toMutableMap().apply {
                    if (_uiState.value.currentSeason == season && updatedEpisodes.isNotEmpty()) {
                        this[season] = Pair(updatedEpisodes.count { it.isWatched }, updatedEpisodes.size)
                    }
                }
                _uiState.value = _uiState.value.copy(
                    episodes = updatedEpisodes,
                    seasonProgress = optimisticProgress
                )
                refreshSeriesPlayTarget(optimisticProgress)
                _uiState.value.item?.let { persistSeriesContinueWatchingTarget(it) }
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                // Push cloud snapshot so other devices see the episode watched-status
                // change and the updated Continue Watching entry.
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (e: Exception) {
                Log.e(TAG, "[PlayTarget] Episode toggle failed tmdb=$currentMediaId s=$season e=$episode", e)
            }
        }
    }

    fun markSeasonWatched(season: Int) {
        if (currentMediaType != MediaType.TV) return
        val currentItem = _uiState.value.item ?: return

        viewModelScope.launch {
            try {
                val seasonEpisodes = if (_uiState.value.currentSeason == season && _uiState.value.episodes.isNotEmpty()) {
                    _uiState.value.episodes
                } else {
                    animeSeasonStructure?.let { loadAnimeDisplaySeason(currentMediaId, season, it) }
                        ?: mediaRepository.getSeasonEpisodes(currentMediaId, season)
                }

                if (seasonEpisodes.isEmpty()) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.details_no_episodes_season, season),
                        toastType = ToastType.ERROR
                    )
                    return@launch
                }

                // OPTIMISTIC UPDATE: Update local state immediately so the UI responds instantly
                val updatedEpisodes = if (_uiState.value.currentSeason == season) {
                    _uiState.value.episodes.map { ep ->
                        if (ep.seasonNumber == season) ep.copy(isWatched = true) else ep
                    }
                } else {
                    _uiState.value.episodes
                }
                val optimisticProgress = _uiState.value.seasonProgress.toMutableMap().apply {
                    this[season] = Pair(seasonEpisodes.size, seasonEpisodes.size)
                }
                _uiState.value = _uiState.value.copy(
                    episodes = updatedEpisodes,
                    seasonProgress = optimisticProgress
                )

                // BATCH: Use single Trakt API call for all episodes, then concurrent Supabase writes.
                // Previously this looped sequentially calling markEpisodeWatched() per episode,
                // each making its own Supabase + Trakt network call — taking ~5-12s for a full season.
                val canonicalGroups = seasonEpisodes.groupBy { it.tmdbSeasonNumber }

                if (animeSeasonStructure == null) {
                    // Preserve the existing single-season fast path for ordinary TV shows.
                    val episodeNumbers = seasonEpisodes.map { it.episodeNumber }
                    runCatching {
                        traktRepository.markSeasonWatched(currentMediaId, season, episodeNumbers)
                    }
                    runCatching {
                        watchHistoryRepository.removeFromHistory(currentMediaId, season, null)
                    }
                    episodeNumbers.map { epNum ->
                        async {
                            runCatching {
                                traktRepository.markEpisodeWatchedWithoutTraktSync(currentMediaId, season, epNum)
                            }
                        }
                    }.forEach { it.await() }
                } else {
                    // A displayed anime season may be a cour inside a larger TMDB season. Never
                    // clear or mark the rest of that canonical season by accident.
                    canonicalGroups.forEach { (tmdbSeason, episodes) ->
                        val tmdbEpisodes = episodes.map { it.tmdbEpisodeNumber }
                        runCatching {
                            traktRepository.markSeasonWatched(currentMediaId, tmdbSeason, tmdbEpisodes)
                        }
                        episodes.map { ep ->
                            async {
                                runCatching {
                                    watchHistoryRepository.removeFromHistory(
                                        currentMediaId,
                                        ep.tmdbSeasonNumber,
                                        ep.tmdbEpisodeNumber
                                    )
                                    traktRepository.markEpisodeWatchedWithoutTraktSync(
                                        currentMediaId,
                                        ep.tmdbSeasonNumber,
                                        ep.tmdbEpisodeNumber
                                    )
                                }
                            }
                        }.forEach { it.await() }
                    }
                }

                val refreshedProgress = runCatching { fetchSeasonProgress(currentMediaId) }.getOrNull()
                val nextUnwatched = refreshedProgress?.nextUnwatched

                if (nextUnwatched != null) {
                    val (nextSeason, nextEpisode) = nextUnwatched
                    val nextDisplayIdentity = animeSeasonStructure?.identityForTmdb(nextSeason, nextEpisode)
                    runCatching {
                        traktRepository.saveLocalContinueWatching(
                            mediaType = MediaType.TV,
                            tmdbId = currentMediaId,
                            title = currentItem.title,
                            posterPath = currentItem.image,
                            backdropPath = currentItem.backdrop,
                            season = nextSeason,
                            episode = nextEpisode,
                            displaySeason = nextDisplayIdentity?.displaySeason ?: nextSeason,
                            displayEpisode = nextDisplayIdentity?.displayEpisode ?: nextEpisode,
                            episodeTitle = null,
                            progress = 3,
                            positionSeconds = 0L, // next episode: no resume position yet
                            durationSeconds = 0L, // next episode: unknown duration
                            year = currentItem.year
                        )
                        watchHistoryRepository.saveProgress(
                            mediaType = MediaType.TV,
                            tmdbId = currentMediaId,
                            title = currentItem.title,
                            poster = currentItem.image,
                            backdrop = currentItem.backdrop,
                            season = nextSeason,
                            episode = nextEpisode,
                            episodeTitle = null,
                            progress = 0.01f,
                            duration = 0L,
                            position = 0L
                        )
                    }
                } else {
                    runCatching {
                        traktRepository.removeFromContinueWatchingCache(
                            currentMediaId,
                            null,
                            null,
                            MediaType.TV
                        )
                        watchHistoryRepository.removeFromHistory(currentMediaId, null, null)
                    }
                }

                val playTarget = buildPlayTarget(currentMediaType, refreshedProgress, null)
                val displayPlayTarget = playTarget?.let { target ->
                    val targetSeason = target.season ?: return@let null
                    val targetEpisode = target.episode ?: return@let null
                    animeSeasonStructure?.identityForTmdb(targetSeason, targetEpisode)
                }

                _uiState.value = _uiState.value.copy(
                    item = currentItem.copy(isWatched = nextUnwatched == null),
                    episodes = updatedEpisodes,
                    seasonProgress = refreshedProgress?.progress ?: optimisticProgress,
                    playSeason = displayPlayTarget?.displaySeason ?: playTarget?.season ?: _uiState.value.playSeason,
                    playEpisode = displayPlayTarget?.displayEpisode ?: playTarget?.episode ?: _uiState.value.playEpisode,
                    playTmdbSeason = playTarget?.season ?: _uiState.value.playTmdbSeason,
                    playTmdbEpisode = playTarget?.episode ?: _uiState.value.playTmdbEpisode,
                    playLabel = displayPlayTarget?.let {
                        remapEpisodePlayLabel(
                            it.displaySeason,
                            it.displayEpisode,
                            playTarget.label,
                            playTarget.positionMs
                        )
                    } ?: playTarget?.label ?: _uiState.value.playLabel,
                    playPositionMs = playTarget?.positionMs ?: _uiState.value.playPositionMs,
                    toastMessage = context.getString(R.string.details_season_marked_watched, season),
                    toastType = ToastType.SUCCESS
                )
                refreshSeriesPlayTarget(refreshedProgress?.progress ?: optimisticProgress, refreshedProgress)
                persistSeriesContinueWatchingTarget(currentItem)
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                // Push cloud snapshot so other devices see the entire season marked watched
                // and the updated Continue Watching entry pointing to the next unwatched episode.
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_mark_season_watched),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    fun markSeasonUnwatched(season: Int) {
        if (currentMediaType != MediaType.TV) return
        val currentItem = _uiState.value.item ?: return

        viewModelScope.launch {
            try {
                val seasonEpisodes = if (_uiState.value.currentSeason == season && _uiState.value.episodes.isNotEmpty()) {
                    _uiState.value.episodes
                } else {
                    animeSeasonStructure?.let { loadAnimeDisplaySeason(currentMediaId, season, it) }
                        ?: mediaRepository.getSeasonEpisodes(currentMediaId, season)
                }

                if (seasonEpisodes.isEmpty()) {
                    _uiState.value = _uiState.value.copy(
                        toastMessage = context.getString(R.string.details_no_episodes_season, season),
                        toastType = ToastType.ERROR
                    )
                    return@launch
                }

                // OPTIMISTIC UPDATE: Update local state immediately
                val updatedEpisodes = if (_uiState.value.currentSeason == season) {
                    _uiState.value.episodes.map { ep ->
                        if (ep.seasonNumber == season) ep.copy(isWatched = false) else ep
                    }
                } else {
                    _uiState.value.episodes
                }
                val optimisticProgress = _uiState.value.seasonProgress.toMutableMap().apply {
                    this[season] = Pair(0, seasonEpisodes.size)
                }
                _uiState.value = _uiState.value.copy(
                    episodes = updatedEpisodes,
                    seasonProgress = optimisticProgress
                )

                // BATCH: Single Trakt API call to remove all episodes, then concurrent Supabase writes
                val canonicalGroups = seasonEpisodes.groupBy { it.identity.tmdbSeason }
                val groupResults = canonicalGroups.map { (tmdbSeason, episodes) ->
                    async {
                        val tmdbEpisodes = episodes.map { it.identity.tmdbEpisode }
                        val batchRemoved = runCatching {
                            traktRepository.removeSeasonFromHistory(currentMediaId, tmdbSeason, tmdbEpisodes)
                        }.getOrDefault(false)
                        val perEpisode = episodes.map { ep ->
                            async {
                                runCatching {
                                    traktRepository.markEpisodeUnwatched(
                                        currentMediaId,
                                        ep.identity.tmdbSeason,
                                        ep.identity.tmdbEpisode,
                                        syncTrakt = !batchRemoved
                                    )
                                }
                            }
                        }.map { it.await() }
                        batchRemoved || perEpisode.all { it.isSuccess }
                    }
                }.map { it.await() }

                if (groupResults.any { !it }) {
                    _uiState.value = _uiState.value.copy(
                        episodes = updatedEpisodes,
                        seasonProgress = optimisticProgress,
                        toastMessage = context.getString(R.string.details_failed_sync_season_unwatched, season),
                        toastType = ToastType.ERROR
                    )
                    return@launch
                }

                val refreshedProgress = runCatching { fetchSeasonProgress(currentMediaId) }.getOrNull()

                _uiState.value = _uiState.value.copy(
                    item = currentItem.copy(isWatched = false),
                    episodes = updatedEpisodes,
                    seasonProgress = refreshedProgress?.progress ?: optimisticProgress,
                    toastMessage = context.getString(R.string.details_season_marked_unwatched, season),
                    toastType = ToastType.SUCCESS
                )
                refreshSeriesPlayTarget(refreshedProgress?.progress ?: optimisticProgress, refreshedProgress)
                persistSeriesContinueWatchingTarget(currentItem)
                runCatching { launcherContinueWatchingRepository.refreshForCurrentProfile() }
                runCatching { cloudSyncRepository.pushLocalSnapshotToCloud() }
            } catch (_: Exception) {
                _uiState.value = _uiState.value.copy(
                    toastMessage = context.getString(R.string.details_failed_mark_season_unwatched),
                    toastType = ToastType.ERROR
                )
            }
        }
    }

    private suspend fun refreshSeriesPlayTarget(
        fallbackProgress: Map<Int, Pair<Int, Int>>,
        prefetchedProgress: SeasonProgressResult? = null
    ) {
        val repositoryProgress = prefetchedProgress ?: runCatching { fetchSeasonProgress(currentMediaId) }.getOrNull()
        val latestState = _uiState.value
        val mergedProgress = repositoryProgress?.progress.orEmpty().toMutableMap().apply {
            putAll(fallbackProgress)
        }
        val visibleEpisodes = latestState.episodes.filter { it.seasonNumber == latestState.currentSeason }
        val nextUnwatched = mergedProgress.keys.sorted().firstNotNullOfOrNull { season ->
            val counts = mergedProgress[season] ?: return@firstNotNullOfOrNull null
            if (season == latestState.currentSeason && visibleEpisodes.isNotEmpty()) {
                visibleEpisodes.firstOrNull { !it.isWatched }?.let { Pair(season, it.episodeNumber) }
            } else if (counts.first < counts.second) {
                Pair(season, counts.first + 1)
            } else {
                null
            }
        }
        val progress = SeasonProgressResult(
            progress = mergedProgress,
            hasWatched = mergedProgress.values.any { it.first > 0 },
            nextUnwatched = nextUnwatched
        )
        val playTarget = buildPlayTarget(currentMediaType, progress, null)
        _uiState.value = latestState.copy(
            seasonProgress = progress.progress,
            playSeason = playTarget?.season,
            playEpisode = playTarget?.episode,
            playLabel = playTarget?.label,
            playPositionMs = playTarget?.positionMs
        )
    }

    private suspend fun persistSeriesContinueWatchingTarget(item: MediaItem) {
        runCatching {
            traktRepository.removeFromContinueWatchingCache(currentMediaId, null, null, MediaType.TV)
            watchHistoryRepository.removeFromHistory(currentMediaId, null, null)

            val state = _uiState.value
            val hasUnwatchedEpisodes = state.seasonProgress.values.any { (watched, total) -> watched < total }
            val season = state.playSeason
            val episode = state.playEpisode
            if (hasUnwatchedEpisodes && season != null && episode != null) {
                traktRepository.saveLocalContinueWatching(
                    mediaType = MediaType.TV,
                    tmdbId = currentMediaId,
                    title = item.title,
                    posterPath = item.image,
                    backdropPath = item.backdrop,
                    season = season,
                    episode = episode,
                    episodeTitle = null,
                    progress = 3,
                    positionSeconds = 0L,
                    durationSeconds = 1L,
                    year = item.year
                )
                watchHistoryRepository.saveProgress(
                    mediaType = MediaType.TV,
                    tmdbId = currentMediaId,
                    title = item.title,
                    poster = item.image,
                    backdrop = item.backdrop,
                    season = season,
                    episode = episode,
                    episodeTitle = null,
                    progress = 0.01f,
                    duration = 0L,
                    position = 0L
                )
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
            Log.e(TAG, "[PlayTarget] Failed to persist CW target tmdb=$currentMediaId", error)
        }
    }

    /**
     * Resolve real IMDB ID from TMDB using external_ids endpoint
     * This is required for addon stream resolution
     */
    /**
     * Fetch season progress for a TV show
     * Returns Map<seasonNumber, Pair<watchedCount, totalCount>>
     * Uses Trakt's show progress API which has accurate per-season data
     */
    private suspend fun fetchSeasonProgress(tmdbId: Int): SeasonProgressResult {
        return try {
            val cachedEpisodes = runCatching { traktRepository.getWatchedEpisodesFromCache() }.getOrDefault(emptySet())
            val cachedCountsBySeason = mutableMapOf<Int, Int>()
            val cachedKeysForShow = cachedEpisodes.filter { it.startsWith("show_tmdb:$tmdbId:") }.toSet()
            for (key in cachedKeysForShow) {
                val parts = key.split(":")
                val seasonNum = parts.getOrNull(2)?.toIntOrNull() ?: continue
                cachedCountsBySeason[seasonNum] = (cachedCountsBySeason[seasonNum] ?: 0) + 1
            }

            val watchedKeys = if (cachedKeysForShow.isNotEmpty()) {
                cachedKeysForShow
            } else {
                runCatching { traktRepository.getWatchedEpisodesForShow(tmdbId) }.getOrDefault(emptySet())
            }

            val tvDetails = tmdbApi.getTvDetails(tmdbId, Constants.TMDB_API_KEY)
            val seasonNumbers = tvDetails.seasons
                .asSequence()
                .filter { it.seasonNumber > 0 && it.episodeCount > 0 }
                .map { it.seasonNumber }
                .distinct()
                .sorted()
                .toList()
                .ifEmpty { (1..tvDetails.numberOfSeasons.coerceAtLeast(1)).toList() }

            val progressMap = mutableMapOf<Int, Pair<Int, Int>>()
            var nextUnwatched: Pair<Int, Int>? = null

            for (seasonNum in seasonNumbers) {
                try {
                    val seasonDetails = tmdbApi.getTvSeason(tmdbId, seasonNum, Constants.TMDB_API_KEY)
                    val totalEpisodes = seasonDetails.episodes.size

                    val watchedCount = if (cachedCountsBySeason.isNotEmpty()) {
                        cachedCountsBySeason[seasonNum] ?: 0
                    } else {
                        watchedKeys.count { key ->
                            key.startsWith("show_tmdb:$tmdbId:$seasonNum:")
                        }
                    }
                    progressMap[seasonNum] = Pair(watchedCount, totalEpisodes)

                    if (nextUnwatched == null) {
                        val firstUnwatched = seasonDetails.episodes.firstOrNull { episode ->
                            val key = "show_tmdb:$tmdbId:$seasonNum:${episode.episodeNumber}"
                            !watchedKeys.contains(key)
                        }
                        if (firstUnwatched != null) {
                            nextUnwatched = Pair(seasonNum, firstUnwatched.episodeNumber)
                        }
                    }
                } catch (e: Exception) {
                    // Skip seasons we can't load
                }
            }

            val watchedCoordinates = watchedKeys.mapNotNull { key ->
                val parts = key.split(":")
                val season = parts.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
                val episode = parts.getOrNull(3)?.toIntOrNull() ?: return@mapNotNull null
                season to episode
            }.toSet()
            val displayProgress = animeSeasonStructure
                ?.progressForCanonicalEpisodes(watchedCoordinates)
                ?: progressMap

            SeasonProgressResult(
                progress = displayProgress,
                hasWatched = watchedKeys.isNotEmpty() || progressMap.values.any { it.first > 0 },
                nextUnwatched = nextUnwatched
            )
        } catch (e: Exception) {
            SeasonProgressResult(emptyMap(), false, null)
        }
    }

    private suspend fun fetchResumeInfo(
        tmdbId: Int,
        mediaType: MediaType,
        preferredSeason: Int? = null,
        preferredEpisode: Int? = null
    ): ResumeInfo? {
        return try {
            val exactEntry = if (mediaType == MediaType.TV && preferredSeason != null && preferredEpisode != null) {
                watchHistoryRepository.getProgress(mediaType, tmdbId, preferredSeason, preferredEpisode)
            } else {
                null
            }
            val watchedEpisodeKeys = if (mediaType == MediaType.TV) {
                val prefix = "show_tmdb:$tmdbId:"
                val cached = runCatching {
                    traktRepository.getWatchedEpisodesFromCache()
                        .filter { it.startsWith(prefix) }
                        .toSet()
                }.getOrDefault(emptySet())
                if (cached.isNotEmpty()) {
                    cached
                } else {
                    runCatching { traktRepository.getWatchedEpisodesForShow(tmdbId) }.getOrDefault(emptySet())
                }
            } else {
                emptySet()
            }
            fun ResumeInfo?.dropIfWatchedEpisode(): ResumeInfo? {
                val info = this ?: return null
                if (mediaType != MediaType.TV) return info
                val s = info.season ?: return null
                val e = info.episode ?: return null
                val key = "show_tmdb:$tmdbId:$s:$e"
                return if (watchedEpisodeKeys.contains(key)) null else info
            }

            val entry = exactEntry ?: watchHistoryRepository.getLatestProgress(mediaType, tmdbId)
            val clockOffsetMs = watchHistoryRepository.currentServerClockOffsetMs()
            val cloudResume = if (entry != null) {
                buildResumeFromProgress(
                    mediaType = mediaType,
                    tmdbId = tmdbId,
                    season = entry.season,
                    episode = entry.episode,
                    progress = entry.progress,
                    positionSeconds = entry.position_seconds,
                    durationSeconds = entry.duration_seconds
                ).dropIfWatchedEpisode()
            } else null

            val hasRemoteTracking = runCatching { remoteSyncManager.isRemoteConnected() }.getOrDefault(false)
            val localItem = runCatching {
                traktRepository.getLocalContinueWatchingEntry(
                    mediaType = mediaType,
                    tmdbId = tmdbId,
                    season = preferredSeason ?: entry?.season,
                    episode = preferredEpisode ?: entry?.episode
                )
            }.getOrNull()
            val localFallbackItem = if (localItem == null && preferredSeason == null && preferredEpisode == null) {
                runCatching {
                    traktRepository.getBestLocalContinueWatchingEntry(
                        mediaType = mediaType,
                        tmdbId = tmdbId
                    )
                }.getOrNull()
            } else {
                null
            }

            val remoteItem = if (hasRemoteTracking) {
                withTimeoutOrNull(4_000L) {
                    runCatching {
                        remoteSyncManager.getContinueWatching()
                            .firstOrNull {
                                it.id == tmdbId &&
                                    it.mediaType == mediaType &&
                                    it.progress > 0 &&
                                    (preferredSeason == null || preferredEpisode == null || mediaType != MediaType.TV ||
                                        (it.season == preferredSeason && it.episode == preferredEpisode))
                            }
                    }.getOrNull()
                }
            } else {
                null
            }

            val resumeCandidate = listOfNotNull(remoteItem, localItem, localFallbackItem)
                .maxByOrNull { it.updatedAtMs }
            val resumeUpdatedAtMs = resumeCandidate?.updatedAtMs ?: 0L
            val localResume = if (resumeCandidate != null) {
                buildResumeFromProgress(
                    mediaType = mediaType,
                    tmdbId = tmdbId,
                    season = resumeCandidate.season,
                    episode = resumeCandidate.episode,
                    progress = resumeCandidate.progress / 100f,
                    positionSeconds = resumeCandidate.resumePositionSeconds,
                    durationSeconds = resumeCandidate.durationSeconds,
                    allowProgressDerivedResume = !resumeCandidate.isUpNext
                ).dropIfWatchedEpisode()
            } else null

            when {
                preferredSeason != null && preferredEpisode != null -> {
                    // Only use resume data that matches the requested episode.
                    // Never let a stale entry from a different episode bleed through.
                    val matchLocal = localResume?.takeIf { it.season == preferredSeason && it.episode == preferredEpisode }
                    val matchCloud = cloudResume?.takeIf { it.season == preferredSeason && it.episode == preferredEpisode }
                    if (matchLocal != null && matchCloud != null && resumeUpdatedAtMs > 0L) {
                        if (isLocalPlaybackNewer(resumeUpdatedAtMs, entry?.updated_at, entry?.paused_at, clockOffsetMs)) {
                            matchLocal
                        } else matchCloud
                    } else matchLocal ?: matchCloud
                }
                cloudResume == null -> localResume
                localResume == null -> cloudResume
                isLocalPlaybackNewer(
                    resumeUpdatedAtMs, entry?.updated_at, entry?.paused_at, clockOffsetMs,
                ) -> localResume
                resumeUpdatedAtMs > 0L -> cloudResume
                // When both exist, prefer the one for the later episode; if same episode, prefer higher position
                localResume.season != null && cloudResume.season != null && localResume.episode != null && cloudResume.episode != null -> {
                    val localEp = localResume.season!! * 10000 + localResume.episode!!
                    val cloudEp = cloudResume.season!! * 10000 + cloudResume.episode!!
                    if (localEp > cloudEp) localResume
                    else if (cloudEp > localEp) cloudResume
                    else if (localResume.positionMs > cloudResume.positionMs) localResume
                    else cloudResume
                }
                localResume.positionMs > cloudResume.positionMs -> localResume
                else -> cloudResume
            }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun fetchResumeInfoFromHistoryOnly(tmdbId: Int, mediaType: MediaType): ResumeInfo? {
        return try {
            val entry = watchHistoryRepository.getLatestProgress(mediaType, tmdbId)
            val local = traktRepository.getBestLocalContinueWatchingEntry(mediaType, tmdbId)
            if (local != null && isLocalPlaybackNewer(
                    local.updatedAtMs, entry?.updated_at, entry?.paused_at,
                    watchHistoryRepository.currentServerClockOffsetMs(),
                )) {
                val isWatchedEpisode = mediaType == MediaType.TV &&
                    traktRepository.getWatchedEpisodesFromCache()
                        .contains("show_tmdb:$tmdbId:${local.season}:${local.episode}")
                if (!isWatchedEpisode) {
                    return buildResumeFromProgress(
                        mediaType = mediaType, tmdbId = tmdbId, season = local.season,
                        episode = local.episode, progress = local.progress / 100f,
                        positionSeconds = local.resumePositionSeconds,
                        durationSeconds = local.durationSeconds,
                        allowProgressDerivedResume = !local.isUpNext,
                    )
                }
            }
            entry ?: return null
            if (mediaType == MediaType.TV && entry.season != null && entry.episode != null) {
                val watchedKey = "show_tmdb:$tmdbId:${entry.season}:${entry.episode}"
                val isWatched = runCatching {
                    traktRepository.getWatchedEpisodesFromCache().contains(watchedKey) ||
                        traktRepository.getWatchedEpisodesForShow(tmdbId).contains(watchedKey)
                }.getOrDefault(false)
                if (isWatched) return null
            }
            buildResumeFromProgress(
                mediaType = mediaType,
                tmdbId = tmdbId,
                season = entry.season,
                episode = entry.episode,
                progress = entry.progress,
                positionSeconds = entry.position_seconds,
                durationSeconds = entry.duration_seconds
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun buildResumeFromProgress(
        mediaType: MediaType,
        tmdbId: Int,
        season: Int?,
        episode: Int?,
        progress: Float,
        positionSeconds: Long,
        durationSeconds: Long,
        allowProgressDerivedResume: Boolean = true
    ): ResumeInfo? {
        val normalizedDuration = if (durationSeconds > 86_400L) durationSeconds / 1000L else durationSeconds
        val normalizedPosition = if (positionSeconds > 86_400L) positionSeconds / 1000L else positionSeconds
        val normalizedProgress = progress.coerceIn(0f, 1f)
        val minPlaybackProgress = Constants.MIN_PROGRESS_THRESHOLD / 100f

        // If both position and duration are 0, this entry has no real playback data.
        // The progress field may be a show-level synthetic value (% of episodes watched),
        // NOT an episode playback percentage. Don't derive a fake resume position from it.
        if (normalizedPosition <= 0L && normalizedDuration <= 0L) {
            return null
        }

        // TV "up next" placeholders intentionally point at the next episode with
        // little/no progress. Older builds could accidentally attach the previous
        // episode's position to that placeholder, causing labels like
        // "Continue S4E4 at 23:16" for a never-started episode.
        if (
            mediaType == MediaType.TV &&
            season != null &&
            episode != null &&
            normalizedPosition > 0L &&
            (
                (normalizedProgress <= minPlaybackProgress && normalizedDuration < 60L) ||
                    (normalizedDuration in 1L..59L && normalizedPosition >= 60L)
            )
        ) {
            return null
        }

        var seconds = when {
            normalizedPosition > 0 -> normalizedPosition
            allowProgressDerivedResume && normalizedDuration > 0 && normalizedProgress > 0f ->
                (normalizedDuration * normalizedProgress).toLong()
            else -> 0L
        }
        if (normalizedDuration > 0L && seconds > 0L) {
            seconds = seconds.coerceIn(1L, normalizedDuration.coerceAtLeast(1L))
        }
        if (seconds <= 0L) return null
        val timeLabel = formatResumeTime(seconds)
        if (timeLabel.isBlank()) return null

        return if (mediaType == MediaType.MOVIE) {
            ResumeInfo(
                label = context.getString(R.string.continue_at, timeLabel),
                positionMs = seconds * 1000L
            )
        } else {
            val s = season ?: return null
            val e = episode ?: return null
            ResumeInfo(
                season = s,
                episode = e,
                label = context.getString(R.string.continue_season_episode_at, s, e, timeLabel),
                positionMs = seconds * 1000L
            )
        }
    }

    private suspend fun resolveRuntimeSeconds(
        tmdbId: Int,
        mediaType: MediaType,
        season: Int?,
        episode: Int?
    ): Long {
        return try {
            if (mediaType == MediaType.MOVIE) {
                val details = tmdbApi.getMovieDetails(tmdbId, Constants.TMDB_API_KEY)
                (details.runtime ?: 0) * 60L
            } else {
                val details = tmdbApi.getTvDetails(tmdbId, Constants.TMDB_API_KEY)
                val avgRuntime = details.episodeRunTime.firstOrNull() ?: 0
                if (avgRuntime > 0) {
                    avgRuntime * 60L
                } else {
                    val s = season ?: return 0L
                    val e = episode ?: return 0L
                    val seasonDetails = tmdbApi.getTvSeason(tmdbId, s, Constants.TMDB_API_KEY)
                    val episodeRuntime = seasonDetails.episodes.firstOrNull { it.episodeNumber == e }?.runtime
                        ?: seasonDetails.episodes.firstOrNull { it.runtime != null }?.runtime
                        ?: 0
                    episodeRuntime * 60L
                }
            }
        } catch (_: Exception) {
            0L
        }
    }

    private fun formatResumeTime(seconds: Long): String {
        val total = seconds.coerceAtLeast(0)
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, secs)
        } else {
            "%d:%02d".format(minutes, secs)
        }
    }

    private fun remapEpisodePlayLabel(
        season: Int,
        episode: Int,
        originalLabel: String?,
        positionMs: Long?
    ): String = context.getString(
        episodePlayLabelResource(
            season,
            episode,
            originalLabel != context.getString(R.string.play_start_s1e1),
            positionMs
        ),
        season,
        episode
    )

    private fun buildPlayTarget(
        mediaType: MediaType,
        result: SeasonProgressResult?,
        resumeInfo: ResumeInfo?
    ): PlayTarget? {
        if (resumeInfo != null) {
            return PlayTarget(
                season = resumeInfo.season,
                episode = resumeInfo.episode,
                label = resumeInfo.label,
                positionMs = resumeInfo.positionMs
            )
        }
        if (mediaType == MediaType.MOVIE) return null
        if (result == null) return null
        return if (!result.hasWatched) {
            PlayTarget(
                season = 1,
                episode = 1,
                label = context.getString(R.string.play_start_s1e1)
            )
        } else {
            val next = result.nextUnwatched
            if (next != null) {
                PlayTarget(
                    season = next.first,
                    episode = next.second,
                    label = context.getString(R.string.continue_season_episode, next.first, next.second)
                )
            } else {
                PlayTarget(
                    season = 1,
                    episode = 1,
                    label = context.getString(R.string.play_start_s1e1)
                )
            }
        }
    }

    private data class ExternalIds(val imdbId: String?, val tvdbId: Int?)

    private suspend fun resolveExternalIds(mediaType: MediaType, mediaId: Int): ExternalIds {
        return try {
            val ids = when (mediaType) {
                MediaType.MOVIE -> tmdbApi.getMovieExternalIds(mediaId, Constants.TMDB_API_KEY)
                MediaType.TV -> tmdbApi.getTvExternalIds(mediaId, Constants.TMDB_API_KEY)
            }
            ExternalIds(imdbId = ids.imdbId, tvdbId = ids.tvdbId)
        } catch (_: Exception) {
            ExternalIds(null, null)
        }
    }

    private suspend fun loadCommunityReviews(
        mediaType: MediaType,
        mediaId: Int,
        imdbId: String?
    ): List<Review> {
        val traktId = imdbId?.takeIf { it.startsWith("tt", ignoreCase = true) } ?: mediaId.toString()
        val comments = loadCommunityComments(mediaType, traktId)

        val formalReviews = comments.toFilteredCommunityReviews(requireReview = true)
        val reviews = if (formalReviews.isNotEmpty()) {
            formalReviews
        } else {
            comments.toFilteredCommunityReviews(requireReview = false)
        }

        if (reviews.size >= MIN_COMMUNITY_REVIEW_COUNT) return reviews

        return loadFilteredTmdbReviews(mediaType, mediaId)
    }

    private suspend fun loadCommunityComments(mediaType: MediaType, traktId: String): List<TraktComment> {
        val liked = if (mediaType == MediaType.TV) {
            traktRepository.getShowComments(traktId, page = 1, limit = 30, sort = "likes")
        } else {
            traktRepository.getMovieComments(traktId, page = 1, limit = 30, sort = "likes")
        }
        val newest = if (liked.size < 8) {
            if (mediaType == MediaType.TV) {
                traktRepository.getShowComments(traktId, page = 1, limit = 30, sort = "newest")
            } else {
                traktRepository.getMovieComments(traktId, page = 1, limit = 30, sort = "newest")
            }
        } else {
            emptyList()
        }
        return (liked + newest).distinctBy { it.id }
    }

    private fun List<TraktComment>.toFilteredCommunityReviews(requireReview: Boolean): List<Review> {
        return asSequence()
            .filter { it.parentId == null && !it.spoiler }
            .filter { !requireReview || it.review }
            .filterNot { isSpammyReviewText(it.comment) }
            .sortedWith(
                compareByDescending<TraktComment> { it.review }
                    .thenByDescending { it.likes }
                    .thenByDescending { it.userStats?.rating ?: 0 }
                    .thenByDescending { it.createdAt }
            )
            .mapNotNull { it.toCommunityReview() }
            .distinctBy { review ->
                "${review.authorUsername}:${review.content.lowercase(Locale.US).take(140)}"
            }
            .take(8)
            .toList()
    }

    private suspend fun loadFilteredTmdbReviews(mediaType: MediaType, mediaId: Int): List<Review> {
        return mediaRepository.getReviews(mediaType, mediaId)
            .asSequence()
            .filterNot { isSpammyReviewText(it.content) }
            .mapNotNull { review ->
                val cleanedContent = cleanCommunityReviewText(review.content)
                if (cleanedContent.length !in MIN_COMMUNITY_REVIEW_CHARS..MAX_COMMUNITY_REVIEW_CHARS) {
                    return@mapNotNull null
                }
                val wordCount = cleanedContent.split(DetailsVMRegexes.reviewWhitespaceRegex).count { it.length > 1 }
                if (wordCount < MIN_COMMUNITY_REVIEW_WORDS) return@mapNotNull null
                review.copy(content = cleanedContent)
            }
            .distinctBy { review ->
                "${review.authorUsername.ifBlank { review.author }}:${review.content.lowercase(Locale.US).take(140)}"
            }
            .sortedWith(
                compareByDescending<Review> { it.rating ?: 0f }
                    .thenByDescending { it.createdAt }
            )
            .take(8)
            .toList()
    }

    private fun TraktComment.toCommunityReview(): Review? {
        val cleanedContent = cleanCommunityReviewText(comment)
        if (cleanedContent.length !in MIN_COMMUNITY_REVIEW_CHARS..MAX_COMMUNITY_REVIEW_CHARS) {
            return null
        }
        val wordCount = cleanedContent.split(DetailsVMRegexes.reviewWhitespaceRegex).count { it.length > 1 }
        if (wordCount < MIN_COMMUNITY_REVIEW_WORDS) return null

        val username = user?.username?.trim().orEmpty()
        val displayName = user?.name
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: username.takeIf { it.isNotBlank() }
            ?: "Trakt user"

        return Review(
            id = "trakt_$id",
            author = displayName,
            authorUsername = username,
            authorAvatar = null,
            content = cleanedContent,
            rating = userStats?.rating?.takeIf { it > 0 }?.toFloat(),
            createdAt = createdAt
        )
    }

    private fun cleanCommunityReviewText(raw: String): String {
        return raw
            .replace(DetailsVMRegexes.reviewMarkdownLinkRegex, "\$1")
            .replace(DetailsVMRegexes.reviewHtmlTagRegex, " ")
            .replace(DetailsVMRegexes.reviewMarkdownNoiseRegex, " ")
            .replace(DetailsVMRegexes.reviewWhitespaceRegex, " ")
            .trim()
    }

    private fun isSpammyReviewText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isBlank()) return true
        if (DetailsVMRegexes.reviewSpamRegex.containsMatchIn(text) || DetailsVMRegexes.reviewDomainRegex.containsMatchIn(text)) return true
        if (text.count { it == '$' } > 2 || text.count { it == '!' } > 6) return true

        val visibleChars = text.count { !it.isWhitespace() }.coerceAtLeast(1)
        val letters = text.count { it.isLetter() }
        return letters.toFloat() / visibleChars.toFloat() < 0.45f
    }

    private suspend fun appendHomeServerSourcesInBackground(
        imdbId: String?,
        season: Int?,
        episode: Int?,
        timeoutMs: Long,
        requestId: Long,
        requestMediaType: MediaType,
        requestMediaId: Int
    ) {
        if (requestId != loadStreamsRequestId ||
            currentMediaType != requestMediaType ||
            currentMediaId != requestMediaId
        ) {
            return
        }
        val itemTitle = _uiState.value.item?.title.orEmpty()

        val sources = if (currentMediaType == MediaType.MOVIE) {
            streamRepository.resolveMovieHomeServerSources(
                imdbId = imdbId,
                title = itemTitle,
                year = _uiState.value.item?.year?.toIntOrNull(),
                tmdbId = currentMediaId,
                timeoutMs = timeoutMs
            )
        } else {
            streamRepository.resolveEpisodeHomeServerSources(
                imdbId = imdbId,
                season = season ?: 1,
                episode = episode ?: 1,
                title = itemTitle,
                tmdbId = currentMediaId,
                tvdbId = _uiState.value.tvdbId,
                timeoutMs = timeoutMs
            )
        }
        val validSources = sources.filter { !it.url.isNullOrBlank() }
        if (validSources.isEmpty()) {
            return
        }
        val latest = _uiState.value.streams
        if (requestId != loadStreamsRequestId ||
            currentMediaType != requestMediaType ||
            currentMediaId != requestMediaId
        ) {
            return
        }
        val mergedStreams = sortPlayableStreamsFirst(
            (latest + validSources)
                .distinctBy(::providerScopedStreamIdentity)
        )
        _uiState.value = _uiState.value.copy(
            streams = mergedStreams,
            isLoadingStreams = false
        )
        prewarmVisibleStreams(mergedStreams)
    }

    private suspend fun appendVodSourceInBackground(
        imdbId: String?,
        season: Int?,
        episode: Int?,
        countAsAddon: Boolean,
        timeoutMs: Long,
        requestId: Long,
        requestMediaType: MediaType,
        requestMediaId: Int
    ) {
        if (requestId != loadStreamsRequestId ||
            currentMediaType != requestMediaType ||
            currentMediaId != requestMediaId
        ) {
            return
        }
        val itemTitle = _uiState.value.item?.title.orEmpty()

        val vodSources = try {
            if (requestMediaType == MediaType.MOVIE) {
                streamRepository.resolveMovieVodSources(
                    imdbId = imdbId,
                    title = itemTitle,
                    year = _uiState.value.item?.year?.toIntOrNull(),
                    tmdbId = currentMediaId,
                    timeoutMs = timeoutMs
                )
            } else {
                streamRepository.resolveEpisodeVodSources(
                    imdbId = imdbId,
                    year = _uiState.value.item?.year?.toIntOrNull(),
                    season = season ?: 1,
                    episode = episode ?: 1,
                    title = itemTitle,
                    tmdbId = currentMediaId,
                    tvdbId = _uiState.value.tvdbId,
                    timeoutMs = timeoutMs
                )
            }
        } finally {
            if (requestId == loadStreamsRequestId && currentMediaType == requestMediaType && currentMediaId == requestMediaId) {
                if (countAsAddon) {
                    vodCompletedRequestId = requestId
                    if (vodCompletionCountedRequestId != requestId) {
                        vodCompletionCountedRequestId = requestId
                        val current = _uiState.value
                        _uiState.value = current.copy(
                            completedAddons = current.completedAddons + 1
                        )
                    }
                }
                updateEmptySourceLoading(requestId)
            }
        }
        val validVodSources = vodSources.filter { !it.url.isNullOrBlank() }
        if (validVodSources.isEmpty()) {
            return
        }
        val latest = _uiState.value.streams
        if (requestId != loadStreamsRequestId ||
            currentMediaType != requestMediaType ||
            currentMediaId != requestMediaId
        ) {
            return
        }
        val mergedStreams = sortPlayableStreamsFirst(
            (latest + validVodSources)
                .distinctBy(::providerScopedStreamIdentity)
        )
        _uiState.value = _uiState.value.copy(
            streams = mergedStreams,
            isLoadingStreams = false
        )
        prewarmVisibleStreams(mergedStreams)
    }
}

internal fun emptySourceSearchStillLoading(
    hasStreams: Boolean,
    addonsFinished: Boolean,
    homeServerFinished: Boolean,
    vodFinished: Boolean
): Boolean = !hasStreams && !(addonsFinished && homeServerFinished && vodFinished)

private object DetailsVMRegexes {
    val reviewWhitespaceRegex = Regex("\\s+")
    val reviewMarkdownLinkRegex = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    val reviewHtmlTagRegex = Regex("<[^>]*>")
    val reviewMarkdownNoiseRegex = Regex("[*_`>#]+")
    val reviewSpamRegex = Regex(
        pattern = "\\b(?:https?://|www\\.|discord\\.gg|t\\.me/|telegram|whatsapp|onlyfans|casino|betting|viagra|loan|crypto|airdrop|promo\\s+code|coupon|download\\s+now|watch\\s+(?:free|online)|free\\s+stream|\\.xyz\\b|\\.top\\b|\\.click\\b|\\.link\\b|\\.site\\b)\\b",
        option = RegexOption.IGNORE_CASE
    )
    val reviewDomainRegex = Regex(
        pattern = "\\b[a-z0-9-]+\\.(?:com|net|org|xyz|top|click|link|site|online|shop|info)\\b",
        option = RegexOption.IGNORE_CASE
    )

}
