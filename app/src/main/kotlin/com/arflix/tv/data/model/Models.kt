package com.arflix.tv.data.model

import androidx.compose.runtime.Immutable
import java.io.Serializable

/**
 * Media item - represents a movie or TV show
 * Matches webapp's MediaItem type
 */
@Immutable
data class MediaItem(
    val id: Int,
    val title: String,
    val subtitle: String = "",
    val overview: String = "",
    val year: String = "",
    val releaseDate: String? = null,
    val rating: String = "",
    val duration: String = "",
    val imdbRating: String = "",
    val tmdbRating: String = "",
    val mediaType: MediaType = MediaType.MOVIE,
    val image: String = "",
    val backdrop: String? = null,
    val progress: Int = 0,
    val isWatched: Boolean = false,
    val isPartiallyWatched: Boolean = false,
    val traktId: Int? = null,
    val badge: String? = null,
    val genreIds: List<Int> = emptyList(),
    val originalLanguage: String? = null,
    val primaryNetworkLogo: String? = null,
    val isOngoing: Boolean = false,
    val totalEpisodes: Int? = null,
    val watchedEpisodes: Int? = null,
    val seriesEpisodeCount: Int? = null,
    val nextEpisode: NextEpisode? = null,
    // Additional movie-specific fields
    val certification: String? = null,
    val budget: Long? = null,
    val revenue: Long? = null,
    // TV show status
    val status: String? = null, // "Returning Series", "Ended", "Canceled"
    val collectionGroup: CollectionGroupKind? = null,
    val collectionTileShape: CollectionTileShape? = null,
    val collectionHideTitle: Boolean = false,
    // Character name (for person filmography / known for)
    val character: String = "",
    // Popularity score from TMDB (higher = more mainstream content)
    val popularity: Float = 0f,
    // Source-specific added timestamp, used for exact newest-first watchlist ordering.
    val addedAt: Long = 0L,
    // Explicit source order when a remote list already gives the correct order.
    val sourceOrder: Int = Int.MAX_VALUE,
    val timelineEntryId: String? = null,
    val timelineSection: String? = null,
    val timelineMetadataUnavailable: Boolean = false,
    // Display name of a timeline entry (e.g. "What If...? - Staffel 2"); the title stays the title's own, so
    // availability matching and the details page keep using it.
    val timelineLabel: String? = null,
    // Placeholder card - shows skeleton loading animation
    val isPlaceholder: Boolean = false,
    // Continue Watching: formatted time remaining (e.g., "23min left", "1hr 15min left")
    val timeRemainingLabel: String? = null,
    // Continue Watching: true only when progress represents current movie/episode playback.
    val showPlaybackProgress: Boolean = true,
    // Continue Watching: provider explicitly selected this as the next unwatched episode.
    val isUpNext: Boolean = false,
    val liveChannelNumber: String? = null,
    val liveProgramTitle: String? = null,
    val liveProgramStartMs: Long? = null,
    val liveProgramEndMs: Long? = null,
    val liveProgramDescription: String? = null,
    val liveNextProgramTitle: String? = null,
    // Native home-server identity. The TMDB id remains `id` when available;
    // unmatched server items use a stable negative id and still render/open.
    val isHomeServer: Boolean = false,
    val homeServerItemId: String? = null,
    val homeServerSourceRef: String? = null,
    val homeServerProvider: String? = null,
    val homeServerImdbId: String? = null,
    // TMDB original title, set only when it differs from `title`. Lets IPTV-only availability match a
    // provider that lists the original (e.g. English) name while `title` is localized.
    val originalTitle: String? = null,
) : Serializable

internal val MediaItem.collectionCardKey: String
    get() = timelineEntryId ?: "${mediaType}-${id}"

enum class MediaType {
    MOVIE, TV
}

/**
 * Next episode to watch
 */
@Immutable
data class NextEpisode(
    val id: Int,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val overview: String = ""
) : Serializable

/**
 * Episode details
 */
@Immutable
data class EpisodeIdentity(
    val displaySeason: Int,
    val displayEpisode: Int,
    val tmdbSeason: Int,
    val tmdbEpisode: Int,
    val kitsuId: Int? = null,
    val kitsuEpisode: Int? = null,
    val armEpisodeId: Int? = null
) : Serializable {
    val kitsuQuery: String?
        get() = kitsuId?.let { id -> kitsuEpisode?.let { episode -> "kitsu:$id:$episode" } }

    companion object {
        fun canonical(season: Int, episode: Int) = EpisodeIdentity(
            displaySeason = season,
            displayEpisode = episode,
            tmdbSeason = season,
            tmdbEpisode = episode
        )
    }
}

@Immutable
data class Episode(
    val id: Int,
    val episodeNumber: Int,
    val seasonNumber: Int,
    val name: String,
    val overview: String = "",
    val stillPath: String? = null,
    val voteAverage: Float = 0f,
    val imdbRating: String = "",
    val runtime: Int = 0,
    val airDate: String = "",
    val isWatched: Boolean = false,
    /** Single source of truth for display, TMDB and anime-provider coordinates. */
    val identity: EpisodeIdentity = EpisodeIdentity.canonical(seasonNumber, episodeNumber)
) : Serializable {
    val tmdbSeasonNumber: Int get() = identity.tmdbSeason
    val tmdbEpisodeNumber: Int get() = identity.tmdbEpisode
    val kitsuId: Int? get() = identity.kitsuId
    val kitsuEpisodeNumber: Int? get() = identity.kitsuEpisode
}

/**
 * Cast member
 */
@Immutable
data class CastMember(
    val id: Int,
    val name: String,
    val character: String = "",
    val profilePath: String? = null
) : Serializable

/**
 * Community review shown on details pages.
 */
@Immutable
data class Review(
    val id: String,
    val author: String,
    val authorUsername: String = "",
    val authorAvatar: String? = null,
    val content: String,
    val rating: Float? = null,
    val createdAt: String = ""
) : Serializable

/**
 * Person details (for cast modal)
 */
@Immutable
data class PersonDetails(
    val id: Int,
    val name: String,
    val biography: String = "",
    val placeOfBirth: String? = null,
    val birthday: String? = null,
    val profilePath: String? = null,
    val knownFor: List<MediaItem> = emptyList()
) : Serializable

/**
 * Category/Row of media items
 */
@Immutable
data class Category(
    val id: String,
    val title: String,
    val items: List<MediaItem>
) : Serializable

fun Category.isPortrait(globalPosterMode: Boolean): Boolean {
    val isCollectionRow = id.startsWith("collection_row_")
    return if (isCollectionRow) {
        items.firstOrNull()?.collectionTileShape == CollectionTileShape.POSTER
    } else {
        globalPosterMode
    }
}

/**
 * Stream source from addons - enhanced with behavior hints.
 *
 * Marked @Immutable so Compose can skip recomposition on stable list renders
 * in the source picker. All fields are read-only primitives or nested
 * immutable types (StreamBehaviorHints is also @Immutable; subtitles/sources
 * lists are constructed once and treated as immutable by convention).
 */
@Immutable
data class StreamSource(
    val source: String,
    val addonName: String,
    val addonId: String = "",
    val quality: String,
    val size: String,
    val sizeBytes: Long? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val behaviorHints: StreamBehaviorHints? = null,
    val subtitles: List<Subtitle> = emptyList(),
    // Stremio "sources" are commonly tracker URLs. Keeping them helps P2P playback (TorrServer) work
    // across more addons.
    val sources: List<String> = emptyList(),
    val description: String? = null,
    // Raw Stremio "name" field (e.g. AIOStreams' "2160p (4k) [TB]\nRemux\nExtended"). Carries
    // clean, delimited quality tags that garbage filenames run together ("4Kremux") — used for
    // chip/label detection in the source menu.
    val rawLabel: String? = null,
    // Original Stremio title. Some addons use it for source/indexer details
    // that are intentionally separate from behaviorHints.filename.
    val addonTitle: String? = null,
    val addonSourceOrder: Int? = null,
    // Jellyfin/Emby/Plex only: what the player reports to the server so the play shows as a session.
    val homeServerSession: HomeServerPlaybackSession? = null
) : Serializable

/**
 * A Jellyfin/Emby/Plex stream as the server knows it. The player reports start, progress and stop
 * with these ids (Jellyfin/Emby POST /Sessions/Playing..., Plex /:/timeline), so the play shows in
 * the server's dashboard and in tools that read its sessions. Headers carry the user's token: never log or persist them.
 */
@Immutable
data class HomeServerPlaybackSession(
    val serverUrl: String,
    // Plex reports through GET /:/timeline instead of the Jellyfin/Emby /Sessions/Playing calls.
    val isPlex: Boolean = false,
    val itemId: String,
    val mediaSourceId: String,
    val playSessionId: String,
    val playMethod: String,
    val headers: Map<String, String> = emptyMap()
) : Serializable
internal fun StreamSource.isXtreamVodSource(): Boolean = addonId == "iptv_xtream_vod"

/**
 * Stream behavior hints - all primitive / immutable fields, safe for
 * @Immutable so it composes stably inside a StreamSource list.
 */
@Immutable
data class StreamBehaviorHints(
    val notWebReady: Boolean = false,
    val cached: Boolean? = null,
    val bingeGroup: String? = null,
    val countryWhitelist: List<String>? = null,
    val proxyHeaders: ProxyHeaders? = null,
    val videoHash: String? = null,
    val videoSize: Long? = null,
    val filename: String? = null,
    val provider: String? = null,
    val providerCode: String? = null,
    val sourceLabel: String? = null,
    val indexer: String? = null,
    val indexerCode: String? = null,
    val language: String? = null
) : Serializable

data class ProxyHeaders(
    val request: Map<String, String>? = null,
    val response: Map<String, String>? = null
) : Serializable

/**
 * Subtitle track
 */
data class Subtitle(
    val id: String,
    val url: String,
    val lang: String,
    val label: String,
    val provider: String = "",
    val isEmbedded: Boolean = false,
    val groupIndex: Int? = null,
    val trackIndex: Int? = null,
    val isForced: Boolean = false,
    // True for image-based subtitle tracks (PGS/VOBSUB/DVB). These carry no text and
    // therefore cannot be used as an AI translation source.
    val isBitmap: Boolean = false,
) : Serializable

/**
 * Stremio Addon Manifest - full support for any Stremio addon
 * Based on: https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/api/responses/manifest.md
 */
data class AddonManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String = "",
    val logo: String? = null,
    val background: String? = null,
    val types: List<String> = emptyList(),         // ["movie", "series", "channel", "tv"]
    val resources: List<AddonResource> = emptyList(),
    val catalogs: List<AddonCatalog> = emptyList(),
    val idPrefixes: List<String>? = null,          // ["tt"] for IMDB, ["kitsu:"] for Kitsu
    val behaviorHints: AddonBehaviorHints? = null
) : Serializable

/**
 * Addon resource descriptor
 */
data class AddonResource(
    val name: String,                              // "stream", "meta", "catalog", "subtitles"
    val types: List<String> = emptyList(),         // ["movie", "series"]
    val idPrefixes: List<String>? = null           // ID prefix filter
) : Serializable

/**
 * Addon catalog descriptor
 */
data class AddonCatalog(
    val type: String,                              // "movie", "series"
    val id: String,                                // catalog ID
    val name: String = "",
    val genres: List<String>? = null,
    val extra: List<AddonCatalogExtra>? = null
) : Serializable

data class AddonCatalogExtra(
    val name: String,                              // "search", "genre", "skip"
    val isRequired: Boolean = false,
    val options: List<String>? = null
) : Serializable

data class AddonBehaviorHints(
    val adult: Boolean = false,
    val p2p: Boolean = false,
    val configurable: Boolean = false,
    val configurationRequired: Boolean = false
) : Serializable

/**
 * Installed addon with manifest data
 */
data class Addon(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val isInstalled: Boolean,
    val isEnabled: Boolean = true,
    val type: AddonType,
    val runtimeKind: RuntimeKind = RuntimeKind.STREMIO,
    val installSource: AddonInstallSource = AddonInstallSource.DIRECT_URL,
    val url: String? = null,
    val logo: String? = null,
    val manifest: AddonManifest? = null,           // Full manifest for advanced filtering
    val transportUrl: String? = null               // Base URL for API calls (without manifest.json)
)

enum class AddonType {
    OFFICIAL, COMMUNITY, SUBTITLE, METADATA, CUSTOM
}

enum class RuntimeKind {
    STREMIO, TELEGRAM
}

enum class AddonInstallSource {
    DIRECT_URL
}

/**
 * Stream fetch result with addon info for callback-based fetching
 */
data class AddonStreamResult(
    val streams: List<StreamSource>,
    val addonId: String,
    val addonName: String,
    val error: Exception? = null
) : Serializable

/**
 * Quality filter entry - device-scoped regex patterns to exclude quality tiers.
 * These filters apply to ALL profiles on this device (e.g., 1080p TV always excludes 4K)
 * regardless of which profile is logged in. This ensures device capabilities limit quality,
 * not user profiles.
 *
 * Example: 1080p TV with regex "4K|2160p" excludes 4K streams for all users
 */
@Immutable
data class QualityFilterConfig(
    val id: String = "", // UUID for unique identification
    val deviceName: String = "", // Display name (e.g., "Living Room TV", "Bedroom Fire TV")
    val regexPattern: String = "", // Regex pattern to EXCLUDE matching qualities (e.g., "4K|2160p")
    val enabled: Boolean = true, // Enable/disable filter without deleting
    val createdAt: Long = System.currentTimeMillis()
) : Serializable
