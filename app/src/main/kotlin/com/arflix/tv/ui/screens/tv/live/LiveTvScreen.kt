@file:Suppress("UnsafeOptInUsageError")

package com.arflix.tv.ui.screens.tv.live

import android.app.Activity
import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.KeyEvent as AndroidKeyEvent
import android.util.Rational
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import com.arflix.tv.R
import com.arflix.tv.data.model.IptvChannel
import com.arflix.tv.data.model.IptvNowNext
import com.arflix.tv.data.model.IptvProgram
import com.arflix.tv.data.model.Profile
import com.arflix.tv.data.repository.IptvPlaybackTarget
import com.arflix.tv.data.repository.applyIptvChannelPreferences
import com.arflix.tv.ui.screens.tv.TvUiState
import com.arflix.tv.ui.screens.tv.TvViewModel
import com.arflix.tv.network.OkHttpProvider
import com.arflix.tv.ui.components.AppTopBar
import com.arflix.tv.ui.components.KeepScreenOn
import com.arflix.tv.ui.components.AppTopBarHeight
import com.arflix.tv.ui.components.SidebarItem
import com.arflix.tv.ui.components.topBarFocusedItem
import com.arflix.tv.ui.components.topBarMaxIndex
import com.arflix.tv.ui.components.topBarSelectedIndex
import com.arflix.tv.util.LocalDeviceType
import com.arflix.tv.util.settingsDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.util.Locale


private object LiveTvScreenRegexes {
    val IPTV_URL_REDACT_REGEX = Regex("""(?i)(/(?:live|movie|series|timeshift)/)([^/]+)/([^/]+)(/)""")
    val QUALITY_REMOVAL = Regex("""(?i)\b(?:4k|uhd|fhd|hd|sd|1080p|720p|60fps)\b""")
    val MULTI_SPACE = Regex("""\s+""")
    val QUERY_SECRETS = Regex("""(?i)([?&](?:username|user|uname|password|pass|pwd)=)[^&]+""")
}

private enum class LiveTvFocusZone {
    TOPBAR,
    PROVIDER_SWITCHER,
    CATEGORY_LIST,
    CHANNEL_LIST,
    EPG,
}

private const val GuideInitialWindowRows = 48
private const val GuidePageRows = 48
private const val GuideMaxWindowRows = 144
private const val GuidePagedLoadStepRows = 192
private const val GuideVisibleFirstRows = 28
private const val GuideVisibleFirstRowsAllChannels = 18
private const val CatchupSeekStepMs = 30_000L
private const val CatchupUrlAnchorGranularityMs = 60_000L
private const val IptvPlaybackUserAgent = com.arflix.tv.network.IPTV_USER_AGENT
private const val LiveBufferRecoveryTimeoutMs = 12_000L
private const val LiveBufferRecoveryMaxAttempts = 3
private const val LiveVideoFreezeTimeoutMs = 6_000L
private const val LiveVideoFreezeMaxRecoveries = 2
private const val VisibleGuidePastWindowMs = 48L * 60L * 60_000L
private const val VisibleGuideFutureWindowMs = 48L * 60L * 60_000L

internal fun fullscreenChannelZapDirection(
    key: Key,
    isTouchDevice: Boolean,
    overlayOpen: Boolean,
): Int? {
    if (isTouchDevice || overlayOpen) return null
    return when (key) {
        Key.DirectionUp -> -1
        Key.DirectionDown -> 1
        else -> null
    }
}

private enum class LiveTvAspectMode(val resizeMode: Int) {
    AUTO(AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT),
    STRETCH(AspectRatioFrameLayout.RESIZE_MODE_FILL),
    CROP(AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
}

internal fun formatLiveVideoBadge(format: Format?): String? {
    if (format == null || format.width <= 0 || format.height <= 0) return null
    val quality = when {
        format.height >= 2160 -> "UHD"
        format.height >= 1080 -> "FHD"
        format.height >= 720 -> "HD"
        else -> "SD"
    }
    return quality
}

internal fun formatLiveFpsBadge(format: Format?): String? =
    format?.frameRate?.takeIf { it > 0f }?.let { value ->
        val rounded = kotlin.math.round(value).toInt()
        if (kotlin.math.abs(value - rounded) < 0.05f) "$rounded FPS" else "%.2f FPS".format(Locale.US, value)
    }

internal fun formatLiveAudioDetails(format: Format?, locale: Locale = Locale.getDefault()): String? {
    if (format == null) return null
    return formatLiveAudioDetails(
        codecSource = format.sampleMimeType ?: format.codecs,
        channelCount = format.channelCount,
        languageTag = format.language,
        locale = locale,
    )
}

internal fun formatLiveAudioDetails(
    codecSource: String?,
    channelCount: Int,
    languageTag: String?,
    locale: Locale = Locale.getDefault(),
): String? {
    val codec = when {
        codecSource == null -> null
        codecSource.contains("eac3", ignoreCase = true) -> "E-AC-3"
        codecSource.contains("ac3", ignoreCase = true) -> "AC-3"
        codecSource.contains("ac4", ignoreCase = true) -> "AC-4"
        codecSource.contains("truehd", ignoreCase = true) -> "TrueHD"
        codecSource.contains("dts", ignoreCase = true) -> "DTS"
        codecSource.contains("opus", ignoreCase = true) -> "Opus"
        codecSource.contains("vorbis", ignoreCase = true) -> "Vorbis"
        codecSource.contains("mp4a", ignoreCase = true) || codecSource.contains("aac", ignoreCase = true) -> "AAC"
        codecSource.contains("mpeg", ignoreCase = true) -> "MP3"
        else -> codecSource.substringAfterLast('/').uppercase(Locale.ROOT)
    }
    val channels = when (channelCount) {
        1 -> "Mono"
        2 -> "2.0"
        6 -> "5.1"
        8 -> "7.1"
        in 3..7 -> "$channelCount ch"
        else -> null
    }
    val language = languageTag
        ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        ?.let { Locale.forLanguageTag(it.replace('_', '-')).getDisplayLanguage(locale) }
        ?.takeIf { it.isNotBlank() }
        ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    return listOfNotNull(codec, channels, language).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun digitForTvKeyCode(keyCode: Int): Int? = when (keyCode) {
    AndroidKeyEvent.KEYCODE_0, AndroidKeyEvent.KEYCODE_NUMPAD_0 -> 0
    AndroidKeyEvent.KEYCODE_1, AndroidKeyEvent.KEYCODE_NUMPAD_1 -> 1
    AndroidKeyEvent.KEYCODE_2, AndroidKeyEvent.KEYCODE_NUMPAD_2 -> 2
    AndroidKeyEvent.KEYCODE_3, AndroidKeyEvent.KEYCODE_NUMPAD_3 -> 3
    AndroidKeyEvent.KEYCODE_4, AndroidKeyEvent.KEYCODE_NUMPAD_4 -> 4
    AndroidKeyEvent.KEYCODE_5, AndroidKeyEvent.KEYCODE_NUMPAD_5 -> 5
    AndroidKeyEvent.KEYCODE_6, AndroidKeyEvent.KEYCODE_NUMPAD_6 -> 6
    AndroidKeyEvent.KEYCODE_7, AndroidKeyEvent.KEYCODE_NUMPAD_7 -> 7
    AndroidKeyEvent.KEYCODE_8, AndroidKeyEvent.KEYCODE_NUMPAD_8 -> 8
    AndroidKeyEvent.KEYCODE_9, AndroidKeyEvent.KEYCODE_NUMPAD_9 -> 9
    else -> null
}

private fun chooseStartupChannelId(
    filteredChannels: List<EnrichedChannel>,
    filteredChannelIds: Set<String>,
    explicitInitialChannelId: String?,
    sessionLastChannelId: String,
    hasOpenedBefore: Boolean,
    favoriteChannelIds: List<String>,
    isFullyEnriched: Boolean,
): String? {
    explicitInitialChannelId
        ?.takeIf { id -> id in filteredChannelIds }
        ?.let { return it }
    if (explicitInitialChannelId != null && !isFullyEnriched) return null

    if (hasOpenedBefore) {
        sessionLastChannelId
            .takeIf { id -> id.isNotBlank() && id in filteredChannelIds }
            ?.let { return it }

        if (sessionLastChannelId.isNotBlank() && !isFullyEnriched) return null
    }

    favoriteChannelIds
        .firstOrNull { id -> id in filteredChannelIds }
        ?.let { return it }
    if (favoriteChannelIds.isNotEmpty() && !isFullyEnriched) return null

    return filteredChannels.first().id
}

private fun firstPlaylistCategoryId(tree: LiveCategoryTree): String {
    return tree.top.firstOrNull { it.id != "all" && it.id != "fav" && it.id != "recent" }?.id
        ?: tree.global.categories.firstOrNull()?.id
        ?: tree.countries.categories.firstOrNull()?.id
        ?: tree.adult.categories.firstOrNull()?.id
        ?: "all"
}

internal fun selectPagedChannelsInProviderOrder(
    categoryId: String,
    providerWindow: List<IptvChannel>,
    favoriteChannels: List<IptvChannel>,
    recentChannels: List<IptvChannel>,
    limit: Int,
): List<IptvChannel> {
    val source = when (categoryId) {
        "fav" -> favoriteChannels
        "recent" -> recentChannels
        else -> providerWindow
    }
    // Compose may still request an index from the previous lazy-list snapshot
    // while paging replaces the backing list. Never expose a live SubList view:
    // its size can change underneath the item provider and crash older TV ART.
    return source.take(limit.coerceAtLeast(0))
}

/**
 * Live TV screen — Arvio spec §1. Three focus regions: Sidebar ↔ MiniPlayer ↔ EPG.
 * Preserves every IPTV feature from the legacy [com.arflix.tv.ui.screens.tv.TvScreen]
 * (favorites, hidden groups, EPG refresh, cloud sync) — only the UI shell is new.
 */
private fun guideWindowAround(index: Int, total: Int): Pair<Int, Int> {
    if (total <= 0) return 0 to 0
    val safeIndex = index.coerceIn(0, total - 1)
    val before = 0
    val start = (safeIndex - before).coerceAtLeast(0)
    val end = (start + GuideInitialWindowRows).coerceAtMost(total)
    val balancedStart = (end - GuideInitialWindowRows).coerceAtLeast(0)
    return balancedStart to end
}

private fun expandGuideWindowAfter(start: Int, end: Int, total: Int): Pair<Int, Int> {
    if (end >= total) return start to end
    val nextEnd = (end + GuidePageRows).coerceAtMost(total)
    val overflow = (nextEnd - start - GuideMaxWindowRows).coerceAtLeast(0)
    return (start + overflow).coerceAtMost(nextEnd) to nextEnd
}

private fun expandGuideWindowBefore(start: Int, end: Int): Pair<Int, Int> {
    if (start <= 0) return start to end
    val nextStart = (start - GuidePageRows).coerceAtLeast(0)
    val overflow = (end - nextStart - GuideMaxWindowRows).coerceAtLeast(0)
    return nextStart to (end - overflow).coerceAtLeast(nextStart)
}

private fun EnrichedChannel.hasGuideIdentity(): Boolean =
    !source.epgId.isNullOrBlank() || !source.tvgName.isNullOrBlank()

private fun IptvNowNext?.hasGuideData(): Boolean =
    this != null &&
        (now != null || next != null || later != null || upcoming.isNotEmpty() || recent.isNotEmpty())

private fun isSafePlaybackHeader(name: String, value: String): Boolean {
    return name.isNotBlank() &&
        value.isNotBlank() &&
        name.all { ch ->
            ch.code in 33..126 &&
                ch !in setOf('(', ')', '<', '>', '@', ',', ';', ':', '\\', '"', '/', '[', ']', '?', '=', '{', '}')
        } &&
        value.all { ch -> ch == '\t' || ch.code in 32..126 }
}

private fun Map<String, String>.safePlaybackHeaders(): Map<String, String> {
    if (isEmpty()) return emptyMap()
    return filter { (name, value) -> isSafePlaybackHeader(name.trim(), value.trim()) }
        .mapKeys { (name, _) -> name.trim() }
        .mapValues { (_, value) -> value.trim() }
}

private fun mergeProgramLists(
    first: List<IptvProgram>,
    second: List<IptvProgram>,
): List<IptvProgram> {
    if (first.isEmpty()) return second
    if (second.isEmpty()) return first
    return (first + second)
        .distinctBy { "${it.startUtcMillis}:${it.endUtcMillis}:${it.title}" }
        .sortedBy { it.startUtcMillis }
}

private fun mergeGuideSlices(
    primary: IptvNowNext?,
    secondary: IptvNowNext?,
): IptvNowNext? {
    if (!primary.hasGuideData()) return secondary
    if (!secondary.hasGuideData()) return primary
    primary ?: return secondary
    secondary ?: return primary
    return IptvNowNext(
        now = primary.now ?: secondary.now,
        next = primary.next ?: secondary.next,
        later = primary.later ?: secondary.later,
        upcoming = mergeProgramLists(primary.upcoming, secondary.upcoming),
        recent = mergeProgramLists(primary.recent, secondary.recent),
    )
}

private fun EnrichedChannel.guideFallbackKeys(): List<String> {
    val playlistId = id.substringBefore(':', missingDelimiterValue = "").trim()
    val prefix = playlistId.ifBlank { "default" }
    val keys = LinkedHashSet<String>()

    fun addKey(kind: String, value: String?) {
        val normalized = value
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotBlank() }
            ?: return
        keys += "$prefix|$kind:$normalized"
    }

    addKey("epg", source.epgId)
    addKey("tvg", source.tvgName)
    source.variantKey
        ?.takeIf { it != source.id }
        ?.let { addKey("variant", it) }
    addKey(
        "name",
        name
            .substringAfter('|', missingDelimiterValue = name)
            .replace(LiveTvScreenRegexes.QUALITY_REMOVAL, " ")
            .replace(LiveTvScreenRegexes.MULTI_SPACE, " ")
            .trim()
    )

    return keys.toList()
}

private fun looksLikeMpegTsUrl(url: String): Boolean {
    val lower = url.lowercase()
    val path = lower.substringBefore('?')
    if (path.endsWith(".m3u8") || "output=m3u8" in lower) return false
    if (
        path.endsWith(".ts") ||
        path.endsWith("timeshift.php") ||
        "output=ts" in lower ||
        path.contains("/timeshift/")
    ) return true

    val segments = path
        .substringAfter("://", missingDelimiterValue = "")
        .substringAfter('/', missingDelimiterValue = "")
        .trim('/')
        .split('/')
        .filter { it.isNotBlank() }
    return segments.size >= 4 &&
        segments.first().equals("live", ignoreCase = true) &&
        segments.last().substringBefore('.').toIntOrNull() != null
}

private fun IptvProgram.shiftedForCatchup(offsetMs: Long): IptvProgram {
    val latestStartOffset = (endUtcMillis - startUtcMillis - 1_000L).coerceAtLeast(0L)
    val safeOffset = offsetMs.coerceIn(0L, latestStartOffset)
    if (safeOffset <= 0L) return this
    return copy(startUtcMillis = (startUtcMillis + safeOffset).coerceAtMost(endUtcMillis - 1_000L))
}

private fun IptvChannel.catchupUrlAnchorOffset(offsetMs: Long): Long {
    val safeOffset = offsetMs.coerceAtLeast(0L)
    val type = catchupType?.trim()?.lowercase().orEmpty()
    val usesMinuteStart = type in setOf("xtream", "xc", "xciptv", "timeshift") ||
        xtreamStreamId != null ||
        streamUrl.contains("/live/", ignoreCase = true)
    return if (usesMinuteStart) {
        safeOffset - (safeOffset % CatchupUrlAnchorGranularityMs)
    } else {
        safeOffset
    }
}

private fun IptvChannel.catchupInSegmentSeekOffset(offsetMs: Long): Long {
    val safeOffset = offsetMs.coerceAtLeast(0L)
    return (safeOffset - catchupUrlAnchorOffset(safeOffset)).coerceAtLeast(0L)
}

private fun EnrichedChannel?.supportsCatchupHistory(): Boolean {
    val source = this?.source ?: return false
    if (source.catchupDays > 0) return true
    if (!source.catchupType.isNullOrBlank() || !source.catchupSource.isNullOrBlank()) return true
    return source.streamUrl.contains("/timeshift/", ignoreCase = true)
        || source.xtreamStreamId != null
        || source.streamUrl.contains("/live/", ignoreCase = true)
}

private fun EnrichedChannel.hasExplicitCatchupSource(): Boolean {
    val source = this.source
    if (source.catchupDays > 0) return true
    if (!source.catchupType.isNullOrBlank() || !source.catchupSource.isNullOrBlank()) return true
    return source.streamUrl.contains("/timeshift/", ignoreCase = true)
}

private fun catchupQualityRank(channel: EnrichedChannel): Int = when (channel.quality) {
    Quality.K4 -> 4
    Quality.FHD -> 3
    Quality.HD -> 2
    Quality.SD -> 1
    Quality.UNKNOWN -> 0
}

private fun catchupPlaybackVariant(
    channel: EnrichedChannel,
    channels: List<EnrichedChannel>
): EnrichedChannel {
    if (channel.hasExplicitCatchupSource()) return channel
    val key = variantGroupKey(channel)
    return channels
        .asSequence()
        .filter { it.id != channel.id && variantGroupKey(it) == key }
        .filter { it.hasExplicitCatchupSource() }
        .maxWithOrNull(
            compareBy<EnrichedChannel> { it.source.catchupDays }
                .thenBy { catchupQualityRank(it) }
        )
        ?: channel
}

private class LiveTvOverlayState {
    val fullscreenGuideOpen = mutableStateOf(false)
    val fullscreenSettingsOpen = mutableStateOf(false)
    val variantPickerChannel = mutableStateOf<EnrichedChannel?>(null)
    val hudPokeSignal = mutableStateOf(0)
    val quickZapOpen = mutableStateOf(false)
    val isHudVisible = mutableStateOf(false)
    val guideOpenedFromQuickZap = mutableStateOf(false)
    val guideChannel = mutableStateOf<EnrichedChannel?>(null)
}

private class LiveTvFocusRequesters {
    val sidebar = FocusRequester()
    val provider = FocusRequester()
    val epg = FocusRequester()
    val fullscreen = FocusRequester()
    val emptyState = FocusRequester()
}

@Composable
private fun LiveTvBackHandlers(
    searchOpen: Boolean,
    variantPickerOpen: Boolean,
    isFullScreen: Boolean,
    fullscreenGuideOpen: Boolean,
    fullscreenSettingsOpen: Boolean,
    onCloseSearch: () -> Unit,
    onCloseVariantPicker: () -> Unit,
    onCloseGuide: () -> Unit,
    onFullscreenBack: () -> Unit,
    onCloseSettings: () -> Unit,
    onRegularBack: () -> Unit,
) {
    BackHandler(enabled = searchOpen, onBack = onCloseSearch)
    BackHandler(enabled = !searchOpen && variantPickerOpen, onBack = onCloseVariantPicker)
    BackHandler(enabled = !searchOpen && isFullScreen && fullscreenGuideOpen, onBack = onCloseGuide)
    BackHandler(
        enabled = !searchOpen && isFullScreen && !fullscreenGuideOpen && !fullscreenSettingsOpen,
        onBack = onFullscreenBack,
    )
    BackHandler(enabled = !searchOpen && isFullScreen && fullscreenSettingsOpen, onBack = onCloseSettings)
    BackHandler(enabled = !searchOpen && !variantPickerOpen && !isFullScreen, onBack = onRegularBack)
}

private data class LiveTvPreferences(
    val clockFormat: String = "24h",
    val layoutMode: String = "streamnet",
    val netflixTitleSize: String = "Normal",
    val netflixDescriptionSize: String = "Normal",
    val classicTitleSize: String = "Normal",
    val classicDescriptionSize: String = "Normal",
    val showChannelNumbers: Boolean = false,
)

@Composable
private fun rememberLiveTvPreferences(profileId: String?): LiveTvPreferences {
    val context = LocalContext.current
    val value by remember(context, profileId) {
        val prefix = "profile_${profileId ?: "default"}_"
        val clockFormat = stringPreferencesKey("${prefix}clock_format")
        val layoutMode = stringPreferencesKey("${prefix}live_tv_layout_mode")
        val netflixTitleSize = stringPreferencesKey("${prefix}live_tv_netflix_title_size")
        val netflixDescriptionSize = stringPreferencesKey("${prefix}live_tv_netflix_description_size")
        val classicTitleSize = stringPreferencesKey("${prefix}live_tv_classic_title_size")
        val classicDescriptionSize = stringPreferencesKey("${prefix}live_tv_classic_description_size")
        val showChannelNumbers = androidx.datastore.preferences.core.booleanPreferencesKey("${prefix}live_tv_show_channel_numbers")
        val defaultLayoutMode = com.arflix.tv.util.LiveTvLayoutDefault.get(context)
        context.settingsDataStore.data.map { preferences ->
            LiveTvPreferences(
                clockFormat = preferences[clockFormat] ?: "24h",
                layoutMode = preferences[layoutMode] ?: defaultLayoutMode,
                netflixTitleSize = preferences[netflixTitleSize] ?: "Normal",
                netflixDescriptionSize = preferences[netflixDescriptionSize] ?: "Normal",
                classicTitleSize = preferences[classicTitleSize] ?: "Normal",
                classicDescriptionSize = preferences[classicDescriptionSize] ?: "Normal",
                showChannelNumbers = preferences[showChannelNumbers] ?: false,
            )
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = LiveTvPreferences(layoutMode = com.arflix.tv.util.LiveTvLayoutDefault.get(context)))
    return value
}

private data class LiveTvChannelLists(
    val variantGroups: Map<String, List<EnrichedChannel>>,
    val allDisplayChannels: List<EnrichedChannel>,
    val filteredChannels: List<EnrichedChannel>,
    val filteredChannelIndexById: Map<String, Int>,
)

@Composable
private fun rememberLiveTvChannelLists(
    visibleChannels: List<EnrichedChannel>,
    categoryChannels: List<EnrichedChannel>,
): LiveTvChannelLists {
    val variantGroupsState = remember { mutableStateOf<Map<String, List<EnrichedChannel>>>(emptyMap()) }
    val allDisplayChannelsState = remember { mutableStateOf<List<EnrichedChannel>>(emptyList()) }
    LaunchedEffect(visibleChannels) {
        if (visibleChannels.isEmpty()) {
            variantGroupsState.value = emptyMap()
            allDisplayChannelsState.value = emptyList()
            return@LaunchedEffect
        }
        if (visibleChannels.size > 8_000) {
            variantGroupsState.value = emptyMap()
            allDisplayChannelsState.value = visibleChannels
            return@LaunchedEffect
        }
        val groups = withContext(Dispatchers.Default) { buildVariantGroups(visibleChannels) }
        val collapsed = withContext(Dispatchers.Default) { collapseChannelVariants(visibleChannels, groups) }
        variantGroupsState.value = groups
        allDisplayChannelsState.value = collapsed
    }
    val variantGroups = variantGroupsState.value
    val filteredChannelsState = remember { mutableStateOf<List<EnrichedChannel>>(emptyList()) }
    val filteredChannelIndexState = remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(categoryChannels, variantGroups) {
        val collapsed = if (variantGroups.isEmpty()) {
            categoryChannels
        } else {
            withContext(Dispatchers.Default) { collapseChannelVariants(categoryChannels, variantGroups) }
        }
        val index = withContext(Dispatchers.Default) {
            HashMap<String, Int>(collapsed.size).apply {
                collapsed.forEachIndexed { idx, channel -> put(channel.id, idx) }
            }
        }
        filteredChannelsState.value = collapsed
        filteredChannelIndexState.value = index
    }
    return LiveTvChannelLists(
        variantGroups = variantGroups,
        allDisplayChannels = allDisplayChannelsState.value,
        filteredChannels = filteredChannelsState.value,
        filteredChannelIndexById = filteredChannelIndexState.value,
    )
}

@Composable
fun LiveTvScreen(
    viewModel: TvViewModel = hiltViewModel(),
    currentProfile: Profile? = null,
    initialChannelId: String? = null,
    initialStreamUrl: String? = null,
    onFullscreenChanged: (Boolean) -> Unit = {},
    onNavigateToHome: () -> Unit = {},
    onNavigateToSearch: () -> Unit = {},
    onNavigateToWatchlist: () -> Unit = {},
    onNavigateToOffline: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onNavigateToIptvSettings: (() -> Unit)? = null,
    onSwitchProfile: () -> Unit = {},
    onBack: () -> Unit = {},
) {
    // Lifecycle-aware collection so the screen stops draining state updates
    // the instant the user backs out — matters on a long-running IPTV flow
    // where the ViewModel pushes EPG refreshes every few seconds.
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentUiState by rememberUpdatedState(state)
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val deviceType = LocalDeviceType.current
    val isTouchDevice = deviceType.isTouchDevice()
    val preferences = rememberLiveTvPreferences(currentProfile?.id)
    val clockFormat = preferences.clockFormat
    val liveTvLayoutMode = preferences.layoutMode
    val liveTvNetflixTitleSize = preferences.netflixTitleSize
    val liveTvNetflixDescriptionSize = preferences.netflixDescriptionSize
    val liveTvClassicTitleSize = preferences.classicTitleSize
    val liveTvClassicDescriptionSize = preferences.classicDescriptionSize
    val useTouchRail = isTouchDevice
    val useClassicLayout = !isTouchDevice && liveTvLayoutMode == "classic"
    val useNetflixLayout = !useTouchRail && !useClassicLayout
    val miniPlayerLayout = liveTvMiniPlayerLayout(
        isTouchDevice = isTouchDevice,
        smallestScreenWidthDp = configuration.smallestScreenWidthDp,
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
    )
    val landscapeCompactMiniPlayer = miniPlayerLayout == LiveTvMiniPlayerLayout.LANDSCAPE_COMPACT
    val tabletLandscapeMiniPlayer = miniPlayerLayout == LiveTvMiniPlayerLayout.TABLET_LANDSCAPE
    val compactTouchLayout = isTouchDevice && configuration.screenWidthDp < 900
    val showTopBar = !isTouchDevice
    val contentTopPadding = if (showTopBar) AppTopBarHeight else 0.dp
    val coroutineScope = rememberCoroutineScope()
    val guideClockMillis by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }
    var selectedCategoryId by rememberSaveable { mutableStateOf("all") }
    var selectedProviderId by rememberSaveable { mutableStateOf("all") }
    val recents = remember { mutableStateOf<LinkedHashSet<String>>(LinkedHashSet()) }
    val favSet = remember(state.snapshot.favoriteChannels) { state.snapshot.favoriteChannels.toSet() }
    val hiddenGroupSet = remember(state.snapshot.hiddenGroups) { state.snapshot.hiddenGroups.toSet() }
    val hiddenChannelSet by viewModel.hiddenChannelIds.collectAsStateWithLifecycle()
    val channelOrder by viewModel.channelOrder.collectAsStateWithLifecycle()
    LaunchedEffect(state.tvSession.recentChannelIds, state.tvSession.lastChannelId) {
        val persistedRecents = state.tvSession.recentChannelIds
            .ifEmpty { listOfNotNull(state.tvSession.lastChannelId.takeIf { it.isNotBlank() }) }
        if (persistedRecents.isNotEmpty()) {
            recents.value = LinkedHashSet<String>().apply {
                persistedRecents.forEach { id ->
                    if (id.isNotBlank()) add(id)
                }
                while (size > 40) remove(first())
            }
        }
    }

    // Enrichment runs on a background dispatcher and is published through state
    // — avoids blocking recomposition for 10k+ playlists. Result is cached in
    // the ViewModel so re-visits to the TV page are instant (no 2-3s stall).
    val enrichedState = remember {
        mutableStateOf<EnrichedChannels>(
            (viewModel.cachedEnrichedChannels as? EnrichedChannels) ?: EnrichedChannels.Empty
        )
    }
    var pagedLoadedLimit by rememberSaveable { mutableIntStateOf(GuideMaxWindowRows) }
    var lastKnownPagedTotal by rememberSaveable { mutableIntStateOf(0) }
    var lastKnownPlaylistGroupCounts by remember {
        mutableStateOf<List<Triple<String, String, Int>>>(emptyList())
    }
    LaunchedEffect(selectedProviderId, selectedCategoryId) {
        pagedLoadedLimit = GuideMaxWindowRows
    }
    LaunchedEffect(state.snapshot.channels, state.snapshot.loadedAt, selectedCategoryId, favSet, recents.value, hiddenGroupSet, state.snapshot.groupOrder, pagedLoadedLimit) {
        val snapshot = state.snapshot.channels
        var pagedTotal = withContext(Dispatchers.IO) {
            if (viewModel.iptvRepository.pagedChannelsReady()) {
                viewModel.iptvRepository.pagedChannelCount(null)
            } else {
                0
            }
        }
        if (snapshot.size in 1..500 && pagedTotal <= 10_000) {
            var attempt = 0
            while (attempt < 20 && pagedTotal <= 10_000) {
                delay(250L)
                pagedTotal = withContext(Dispatchers.IO) {
                    if (viewModel.iptvRepository.pagedChannelsReady()) {
                        viewModel.iptvRepository.pagedChannelCount(null)
                    } else {
                        0
                    }
                }
                if (pagedTotal > 10_000) {
                    System.err.println("[IPTV-PagedUI] paged store became ready after ${attempt + 1} checks total=$pagedTotal snapshot=${snapshot.size}")
                }
                attempt++
            }
        }
        if (pagedTotal > 10_000) {
            lastKnownPagedTotal = pagedTotal
        } else if (lastKnownPagedTotal > 10_000) {
            // The paged channel store can briefly report "not ready" during a
            // category switch even though the full IPTV index was already shown.
            // Do not let that transient state collapse the guide back to the
            // tiny startup snapshot; keep serving category windows from the
            // paged path using the last verified total.
            pagedTotal = lastKnownPagedTotal
        }
        System.err.println("[IPTV-PagedUI] snapshot=${snapshot.size} pagedTotal=$pagedTotal category=$selectedCategoryId loadedLimit=$pagedLoadedLimit")
        if (pagedTotal > 10_000) {
            val signature = buildString {
                append("paged:")
                append(pagedTotal)
                append(':')
                append(state.snapshot.loadedAt.toEpochMilli())
                append(':')
                append(selectedCategoryId)
                append(':')
                append(favSet.hashCode())
                append(':')
                append(recents.value.hashCode())
                append(':')
                append(hiddenGroupSet.hashCode())
                append(':')
                append(state.snapshot.groupOrder.hashCode())
                append(':')
                append(state.config.showSpecialCategories)
                append(':')
                append(pagedLoadedLimit)
            }
            if (viewModel.cachedChannelsSignature == signature &&
                viewModel.cachedEnrichedChannels is EnrichedChannels
            ) {
                enrichedState.value = viewModel.cachedEnrichedChannels as EnrichedChannels
                return@LaunchedEffect
            }
            val freshGroupCounts = withContext(Dispatchers.IO) { viewModel.iptvRepository.pagedPlaylistGroupCounts() }
            val groupCounts = if (freshGroupCounts.isNotEmpty()) {
                lastKnownPlaylistGroupCounts = freshGroupCounts
                freshGroupCounts
            } else {
                lastKnownPlaylistGroupCounts
            }
            if (freshGroupCounts.isEmpty() && groupCounts.isNotEmpty()) {
                System.err.println("[IPTV-PagedUI] using cached group counts while paged store refreshes")
            }
            fun resolvePagedGroup(tree: LiveCategoryTree): Pair<String, String>? {
                val fromCounts = lastKnownPlaylistGroupCounts
                    .firstOrNull { (playlistId, groupTitle, _) ->
                        playlistGroupCategoryId(playlistId, groupTitle) == selectedCategoryId
                    }
                    ?.let { (playlistId, groupTitle, _) -> playlistId to groupTitle }
                if (fromCounts != null) return fromCounts
                val category = tree.byId(selectedCategoryId)
                return if (category?.playlistId != null && category.playlistGroupName != null) {
                    category.playlistId to category.playlistGroupName
                } else {
                    null
                }
            }
            val previousFavoriteRows = if (selectedCategoryId == "fav") {
                enrichedState.value.index.channelsFor("fav", favSet, recents.value)
            } else {
                emptyList()
            }
            val window = withContext(Dispatchers.IO) {
                val indexedFavoriteChannels = viewModel.iptvRepository
                    .pagedChannelsByIds(favSet)
                    .filterNot { isAdultGroup(it.group, it.name) }
                val favoriteChannels = if (indexedFavoriteChannels.isNotEmpty() || previousFavoriteRows.isEmpty()) {
                    indexedFavoriteChannels
                } else {
                    previousFavoriteRows.map { it.source }
                }
                val recentChannels = viewModel.iptvRepository
                    .pagedChannelsByIds(recents.value.toList().asReversed())
                    .filterNot { isAdultGroup(it.group, it.name) }
                if (selectedCategoryId == "fav") {
                    System.err.println(
                        "[IPTV-PagedWindow] favorites indexed=${indexedFavoriteChannels.size} " +
                            "previous=${previousFavoriteRows.size} window=${favoriteChannels.size}"
                    )
                }
                val pageLimit = pagedLoadedLimit.coerceAtLeast(GuideMaxWindowRows)
                fun scanCategoryWindow(categoryId: String, targetGroupTitle: String?): List<IptvChannel> {
                    if (!categoryId.startsWith("grp:")) return emptyList()
                    val targetGroupKey = looseIptvGroupKey(targetGroupTitle)
                    val targetCompactGroupKey = compactIptvGroupKey(targetGroupTitle)
                    val out = ArrayList<IptvChannel>(pageLimit)
                    var offset = 0
                    val chunkSize = 1_000
                    while (out.size < pageLimit && offset < pagedTotal) {
                        val chunk = viewModel.iptvRepository.pagedChannelWindow(null, null, offset, chunkSize)
                        if (chunk.isEmpty()) break
                        chunk.forEach { channel ->
                            val rawPlaylistId = channel.id.substringBefore(':')
                            val categoryMatches = playlistGroupCategoryId(rawPlaylistId, channel.group) == categoryId
                            val looseGroupMatches = targetGroupKey.isNotBlank() &&
                                looseIptvGroupKey(channel.group) == targetGroupKey
                            val compactGroupMatches = targetCompactGroupKey.isNotBlank() &&
                                compactIptvGroupKey(channel.group) == targetCompactGroupKey
                            if (categoryMatches || looseGroupMatches || compactGroupMatches) {
                                out += channel
                                if (out.size >= pageLimit) return out
                            }
                        }
                        offset += chunk.size
                    }
                    return out
                }
                when (selectedCategoryId) {
                    "fav", "recent" -> selectPagedChannelsInProviderOrder(
                        categoryId = selectedCategoryId,
                        providerWindow = emptyList(),
                        favoriteChannels = favoriteChannels,
                        recentChannels = recentChannels,
                        limit = pageLimit,
                    )
                    "all" -> selectPagedChannelsInProviderOrder(
                        categoryId = selectedCategoryId,
                        providerWindow = viewModel.iptvRepository.pagedChannelWindow(null, null, 0, pageLimit),
                        favoriteChannels = favoriteChannels,
                        recentChannels = recentChannels,
                        limit = pageLimit,
                    )
                    else -> {
                        val resolvedGroup = resolvePagedGroup(enrichedState.value.tree)
                        val playlistId = resolvedGroup?.first
                        val groupTitle = resolvedGroup?.second
                        System.err.println(
                            "[IPTV-PagedWindow] category=$selectedCategoryId playlist=${playlistId.orEmpty()} " +
                                "group=${groupTitle.orEmpty()} total=$pagedTotal counts=${groupCounts.size}"
                        )
                        if (playlistId != null && groupTitle != null) {
                            val exactWindow = viewModel.iptvRepository
                                .pagedChannelWindow(playlistId, groupTitle, 0, pageLimit)
                            val fallbackWindow = if (exactWindow.isEmpty()) {
                                viewModel.iptvRepository.pagedChannelWindow(null, groupTitle, 0, pageLimit)
                            } else {
                                exactWindow
                            }
                            if (exactWindow.isEmpty()) {
                                System.err.println(
                                    "[IPTV-PagedWindow] exact group empty, fallback group-only " +
                                        "category=$selectedCategoryId group=$groupTitle rows=${fallbackWindow.size}"
                                )
                            }
                            val recoveredWindow = if (fallbackWindow.isEmpty()) {
                                scanCategoryWindow(selectedCategoryId, groupTitle)
                            } else {
                                fallbackWindow
                            }
                            if (fallbackWindow.isEmpty() && recoveredWindow.isNotEmpty()) {
                                System.err.println(
                                    "[IPTV-PagedWindow] recovered category by scan " +
                                        "category=$selectedCategoryId rows=${recoveredWindow.size}"
                                )
                            }
                            selectPagedChannelsInProviderOrder(
                                categoryId = selectedCategoryId,
                                providerWindow = recoveredWindow,
                                favoriteChannels = favoriteChannels,
                                recentChannels = recentChannels,
                                limit = pageLimit,
                            )
                        } else {
                            selectPagedChannelsInProviderOrder(
                                categoryId = selectedCategoryId,
                                providerWindow = viewModel.iptvRepository.pagedChannelWindow(null, null, 0, pageLimit),
                                favoriteChannels = favoriteChannels,
                                recentChannels = recentChannels,
                                limit = pageLimit,
                            )
                        }
                    }
                }
            }
            val value = withContext(Dispatchers.Default) {
                buildPagedStartupChannelState(
                    channels = window,
                    totalChannelCount = pagedTotal,
                    playlistGroupCounts = groupCounts,
                    favorites = favSet,
                    recents = recents.value,
                    hiddenGroups = hiddenGroupSet,
                    groupOrder = state.snapshot.groupOrder,
                    showSpecialCategories = state.config.showSpecialCategories,
                )
            }
            enrichedState.value = value
            viewModel.cachedEnrichedChannels = value
            viewModel.cachedChannelsSignature = signature
            return@LaunchedEffect
        }
        if (snapshot.isEmpty()) {
            if (state.isConfigured && enrichedState.value !== EnrichedChannels.Empty) {
                System.err.println(
                    "[IPTV-UI] Skipping transient empty snapshot; reusing previous enriched channels"
                )
                return@LaunchedEffect
            }
            enrichedState.value = EnrichedChannels.Empty
            return@LaunchedEffect
        }
        // Skip re-enrichment if we already have a cache for the same playlist.
        val signature = buildString {
            append(snapshot.size)
            append(':')
            append(snapshot.firstOrNull()?.id)
            append(':')
            append(snapshot.lastOrNull()?.id)
            append(':')
            append(state.snapshot.loadedAt.toEpochMilli())
            append(':')
            append(hiddenGroupSet.hashCode())
            append(':')
            append(state.snapshot.groupOrder.hashCode())
            append(':')
            append(state.config.showSpecialCategories)
        }
        if (viewModel.cachedChannelsSignature == signature &&
            viewModel.cachedEnrichedChannels is EnrichedChannels
        ) {
            enrichedState.value = viewModel.cachedEnrichedChannels as EnrichedChannels
            return@LaunchedEffect
        }

        val initialValue = withContext(Dispatchers.Default) {
            buildFastStartupChannelState(
                channels = snapshot,
                favorites = favSet,
                recents = recents.value,
                hiddenGroups = hiddenGroupSet,
                groupOrder = state.snapshot.groupOrder,
                showSpecialCategories = state.config.showSpecialCategories,
            )
        }
        enrichedState.value = initialValue
        if (snapshot.size > 10_000) {
            viewModel.cachedEnrichedChannels = initialValue
            viewModel.cachedChannelsSignature = signature
            return@LaunchedEffect
        }
        val enriched = withContext(Dispatchers.Default) {
            snapshot.mapIndexed { idx, ch -> ch.enrich(idx + 1) }
        }
        val index = withContext(Dispatchers.Default) { buildCategoryIndex(enriched, hiddenGroupSet) }
        val tree = withContext(Dispatchers.Default) {
            buildCategoryTree(
                channels = enriched,
                favoritesCount = favSet.count { index.isVisibleNonAdultChannel(it) },
                recentCount = recents.value.count { index.isVisibleNonAdultChannel(it) },
                hiddenGroups = hiddenGroupSet,
                groupOrder = state.snapshot.groupOrder,
                showSpecialCategories = state.config.showSpecialCategories,
            )
        }
        val value = EnrichedChannels(all = enriched, tree = tree, index = index)
        enrichedState.value = value
        viewModel.cachedEnrichedChannels = value
        viewModel.cachedChannelsSignature = signature
    }
    // Re-evaluate only dynamic counts when favorites/recents change.
    LaunchedEffect(
        favSet,
        hiddenGroupSet,
        state.snapshot.groupOrder,
        state.config.showSpecialCategories,
        recents.value,
        enrichedState.value.all,
    ) {
        val current = enrichedState.value
        if (current === EnrichedChannels.Empty) return@LaunchedEffect
        val fullAllCount = current.tree.countForCategory("all") ?: current.all.size
        if (fullAllCount > current.all.size) {
            return@LaunchedEffect
        }
        val tree = withContext(Dispatchers.Default) {
            buildCategoryTree(
                channels = current.all,
                favoritesCount = favSet.count { current.index.isVisibleNonAdultChannel(it) },
                recentCount = recents.value.count { current.index.isVisibleNonAdultChannel(it) },
                hiddenGroups = hiddenGroupSet,
                groupOrder = state.snapshot.groupOrder,
                showSpecialCategories = state.config.showSpecialCategories,
            )
        }
        enrichedState.value = current.copy(tree = tree)
    }

    val providerFilters = remember(state.config, enrichedState.value.all) {
        buildTvProviderFilters(state.config, enrichedState.value.all)
    }
    LaunchedEffect(providerFilters, selectedProviderId) {
        if (providerFilters.isEmpty() || providerFilters.none { it.id == selectedProviderId }) {
            selectedProviderId = "all"
        }
    }

    val visibleEnrichedState = remember { mutableStateOf(EnrichedChannels.Empty) }
    LaunchedEffect(
        enrichedState.value,
        selectedProviderId,
        favSet,
        hiddenGroupSet,
        state.snapshot.groupOrder,
        recents.value,
        state.config,
    ) {
        val current = enrichedState.value
        if (current === EnrichedChannels.Empty) {
            visibleEnrichedState.value = EnrichedChannels.Empty
            return@LaunchedEffect
        }
        if (selectedProviderId == "all") {
            visibleEnrichedState.value = current
            return@LaunchedEffect
        }
        val visibleChannels = withContext(Dispatchers.Default) {
            current.all.filter(providerMatcher(selectedProviderId, state.config))
        }
        val index = withContext(Dispatchers.Default) { buildCategoryIndex(visibleChannels, hiddenGroupSet) }
        val tree = withContext(Dispatchers.Default) {
            buildCategoryTree(
                channels = visibleChannels,
                favoritesCount = favSet.count { index.isVisibleNonAdultChannel(it) },
                recentCount = recents.value.count { index.isVisibleNonAdultChannel(it) },
                hiddenGroups = hiddenGroupSet,
                groupOrder = state.snapshot.groupOrder,
                showSpecialCategories = state.config.showSpecialCategories,
            )
        }
        visibleEnrichedState.value = EnrichedChannels(all = visibleChannels, tree = tree, index = index)
    }
    // The category tree is rebuilt in stages while the channel list loads. A saved category that is
    // not in an early stage yet must not be replaced by a fallback; give the full list time (bounded).
    var categoryRestoreGraceExpired by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(8_000L)
        categoryRestoreGraceExpired = true
    }
    val categoryRestoreSettled = (state.channelsBootstrapped && !state.isLoading) || categoryRestoreGraceExpired
    LaunchedEffect(hiddenGroupSet, selectedCategoryId, visibleEnrichedState.value.tree, state.config.showSpecialCategories, categoryRestoreSettled) {
        val loaded = visibleEnrichedState.value
        val tree = loaded.tree
        val validated = LiveTvStartup.validatedCategoryId(
            selectedId = selectedCategoryId,
            treeLoaded = loaded !== EnrichedChannels.Empty && categoryRestoreSettled,
            categoryExists = tree.byId(selectedCategoryId) != null,
            categoryHidden = tree.hidden.categories.any { it.id == selectedCategoryId },
            showSpecialCategories = state.config.showSpecialCategories,
            fallbackId = firstPlaylistCategoryId(tree),
        )
        if (validated != selectedCategoryId) selectedCategoryId = validated
    }

    // Selected category (persist across nav). Defaults to "all".
    val hasProfile = currentProfile != null
    val hasOfflineDownloads = com.arflix.tv.ui.components.LocalHasOfflineDownloads.current
    val maxTopBarIndex = topBarMaxIndex(hasProfile, hasOfflineDownloads)
    // Composition must not read the zone directly: every chip/rail switch would recompose the whole
    // screen (about 100 ms on a Shield). Effects collect focusZoneState, composition reads derived flags.
    val focusZoneState = rememberSaveable { mutableStateOf(LiveTvFocusZone.CATEGORY_LIST) }
    var focusZone by focusZoneState
    val topBarZoneActive by remember { derivedStateOf { focusZoneState.value == LiveTvFocusZone.TOPBAR } }
    var topBarFocusIndex by rememberSaveable {
        mutableIntStateOf(topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads).coerceIn(0, maxTopBarIndex))
    }
    com.arflix.tv.ui.components.PreserveTopBarFocus(
        topBarFocusIndex, hasProfile, hasOfflineDownloads
    ) { topBarFocusIndex = it }
    var lastGuideUserNavigationAt by remember { mutableLongStateOf(0L) }
    fun noteGuideUserNavigation() {
        lastGuideUserNavigationAt = System.currentTimeMillis()
    }
    fun isGuideUserNavigating(): Boolean =
        System.currentTimeMillis() - lastGuideUserNavigationAt < 2_500L

    // Category switches are served from prebuilt buckets. Favorites and
    // recents remain ordered dynamic lists, but they are simple id lookups.
    val filteredChannelsState = remember { mutableStateOf<List<EnrichedChannel>>(emptyList()) }
    var filteredChannelsCategoryKey by remember { mutableStateOf<String?>(null) }
    // Channels of the loaded window that the user hid; keeps the paging total in step with what is shown.
    var hiddenRemovedCount by remember { mutableIntStateOf(0) }
    var channelMenuTarget by remember { mutableStateOf<EnrichedChannel?>(null) }
    val reorderState = remember { LiveReorderState() }
    // True while a channel row of the classic layout holds the focus: it then handles Up/Down itself.
    var classicGridHasFocus by remember { mutableStateOf(false) }
    val displayTree = remember(visibleEnrichedState.value.tree, hiddenChannelSet.size) {
        visibleEnrichedState.value.tree.withHiddenChannelsCategory(hiddenChannelSet.size)
    }
    LaunchedEffect(hiddenChannelSet.isEmpty(), selectedCategoryId) {
        if (hiddenChannelSet.isEmpty() && selectedCategoryId == HIDDEN_CHANNELS_CATEGORY_ID) {
            selectedCategoryId = "all"
        }
    }
    val recentsFilterKey = if (selectedCategoryId == "recent") recents.value else Unit
    LaunchedEffect(
        visibleEnrichedState.value.index,
        visibleEnrichedState.value.tree,
        selectedCategoryId,
        favSet,
        recentsFilterKey,
        pagedLoadedLimit,
        state.snapshot.sortOrder,
        hiddenChannelSet,
        channelOrder,
    ) {
        if (selectedCategoryId == HIDDEN_CHANNELS_CATEGORY_ID) {
            val index = visibleEnrichedState.value.index
            val hiddenIds = hiddenChannelSet.toList()
            val indexed = hiddenIds.mapNotNull { index.byId[it] }
            val rows = if (indexed.size < hiddenIds.size && viewModel.iptvRepository.pagedChannelsReady()) {
                val known = indexed.mapTo(HashSet()) { it.id }
                val extra = withContext(Dispatchers.IO) {
                    viewModel.iptvRepository.pagedChannelsByIds(hiddenIds.filterNot { it in known })
                }
                indexed + extra.mapIndexed { position, channel -> channel.enrichForFastStartup(indexed.size + position + 1) }
            } else {
                indexed
            }
            filteredChannelsCategoryKey = selectedCategoryId
            hiddenRemovedCount = 0
            filteredChannelsState.value = rows
            return@LaunchedEffect
        }
        val tree = visibleEnrichedState.value.tree
        val categoryCount = tree.countForCategory(selectedCategoryId) ?: 0
        var result = withContext(Dispatchers.Default) {
            visibleEnrichedState.value.index.channelsFor(
                categoryId = selectedCategoryId,
                favorites = state.snapshot.favoriteChannels,
                recents = recents.value,
            )
        }
        if (result.isEmpty() && categoryCount > 0 && selectedCategoryId.startsWith("grp:") &&
            viewModel.iptvRepository.pagedChannelsReady()
        ) {
            val resolvedGroup = lastKnownPlaylistGroupCounts
                .firstOrNull { (playlistId, groupTitle, _) ->
                    playlistGroupCategoryId(playlistId, groupTitle) == selectedCategoryId
                }
                ?.let { (playlistId, groupTitle, _) -> playlistId to groupTitle }
                ?: tree.byId(selectedCategoryId)
                    ?.takeIf { it.playlistId != null && it.playlistGroupName != null }
                    ?.let { it.playlistId!! to it.playlistGroupName!! }
            val directChannels = withContext(Dispatchers.IO) {
                val playlistId = resolvedGroup?.first
                val groupTitle = resolvedGroup?.second
                fun scanCategoryWindow(targetGroupTitle: String?): List<IptvChannel> {
                    if (!selectedCategoryId.startsWith("grp:")) return emptyList()
                    val targetGroupKey = looseIptvGroupKey(targetGroupTitle)
                    val targetCompactGroupKey = compactIptvGroupKey(targetGroupTitle)
                    val out = ArrayList<IptvChannel>(pagedLoadedLimit)
                    var offset = 0
                    val chunkSize = 1_000
                    while (out.size < pagedLoadedLimit) {
                        val chunk = viewModel.iptvRepository.pagedChannelWindow(null, null, offset, chunkSize)
                        if (chunk.isEmpty()) break
                        chunk.forEach { channel ->
                            val rawPlaylistId = channel.id.substringBefore(':')
                            val categoryMatches = playlistGroupCategoryId(rawPlaylistId, channel.group) == selectedCategoryId
                            val looseGroupMatches = targetGroupKey.isNotBlank() &&
                                looseIptvGroupKey(channel.group) == targetGroupKey
                            val compactGroupMatches = targetCompactGroupKey.isNotBlank() &&
                                compactIptvGroupKey(channel.group) == targetCompactGroupKey
                            if (categoryMatches || looseGroupMatches || compactGroupMatches) {
                                out += channel
                                if (out.size >= pagedLoadedLimit) return out
                            }
                        }
                        offset += chunk.size
                    }
                    return out
                }
                if (playlistId != null && groupTitle != null) {
                    val exact = viewModel.iptvRepository
                        .pagedChannelWindow(playlistId, groupTitle, 0, pagedLoadedLimit)
                    if (exact.isNotEmpty()) {
                        exact
                    } else {
                        val fallback = viewModel.iptvRepository.pagedChannelWindow(null, groupTitle, 0, pagedLoadedLimit)
                        if (fallback.isNotEmpty()) fallback else scanCategoryWindow(groupTitle)
                    }
                } else {
                    scanCategoryWindow(tree.byId(selectedCategoryId)?.playlistGroupName)
                }
            }
            if (directChannels.isNotEmpty()) {
                System.err.println(
                    "[IPTV-PagedWindow] recovered empty filtered category=$selectedCategoryId " +
                        "rows=${directChannels.size}/$categoryCount"
                )
                result = withContext(Dispatchers.Default) {
                    directChannels.mapIndexed { index, channel -> channel.enrichForFastStartup(index + 1) }
                }
            }
        }
        if (result.isEmpty() &&
            categoryCount > 0 &&
            filteredChannelsCategoryKey == selectedCategoryId &&
            filteredChannelsState.value.isNotEmpty()
        ) {
            System.err.println(
                "[IPTV-PagedWindow] keeping previous filtered rows while category window rebuilds " +
                    "category=$selectedCategoryId count=$categoryCount"
            )
            return@LaunchedEffect
        }
        filteredChannelsCategoryKey = selectedCategoryId
        val preferred = withContext(Dispatchers.Default) {
            applyIptvChannelPreferences(
                // "Recently watched" is ordered by time; only the other categories follow the sort setting.
                channels = if (selectedCategoryId == "recent") result else sortChannelsByConfiguredOrder(result, state.snapshot.sortOrder),
                hiddenIds = hiddenChannelSet,
                savedOrder = channelOrder,
                applyOrder = isChannelOrderCategory(selectedCategoryId),
                idOf = { it.id },
            )
        }
        hiddenRemovedCount = result.size - preferred.size
        filteredChannelsState.value = preferred
    }
    val visibleChannels = visibleEnrichedState.value.all
    // Variant grouping + collapsing + index building are O(channels). Doing them
    // synchronously in composition froze the main thread for ~10s on very large
    // playlists (50k+ channels) — the cause of janky navigation AND live-TV
    // buffering (a frozen main thread starves the player) AND the guide appearing
    // to "not load" (arriving EPG state couldn't be rendered while frozen).
    // Compute them on a background dispatcher and publish via state. Downstream
    // code tolerates an empty map/list for the one frame before this fills.
    // For very large playlists, building variant groups + collapsed copies creates
    // several more full-size (50k+) collections. With the device heap capped at
    // 384MB that tips it into a blocking-GC spiral (multi-second main-thread freezes
    // = janky nav + live-TV buffering + the guide unable to render). Above this
    // threshold we skip variant work entirely and show channels uncollapsed, reusing
    // the existing lists (no extra copies). Smaller lists keep variant collapsing.
    val channelLists = rememberLiveTvChannelLists(visibleChannels, filteredChannelsState.value)
    val variantGroups = channelLists.variantGroups
    val allDisplayChannels = channelLists.allDisplayChannels
    val filteredChannels = channelLists.filteredChannels
    val filteredChannelIndexById = channelLists.filteredChannelIndexById
    val liveTvGuideContent: @Composable () -> Unit = {
    val indexedGuideNowNextState = remember { mutableStateOf<Map<String, IptvNowNext>>(emptyMap()) }
    val selectedCategoryTotalCount = remember(visibleEnrichedState.value.tree, selectedCategoryId, filteredChannels.size, hiddenRemovedCount) {
        if (selectedCategoryId == HIDDEN_CHANNELS_CATEGORY_ID) {
            filteredChannels.size
        } else {
            visibleEnrichedState.value.tree.countForCategory(selectedCategoryId)
                ?.takeIf { it > 0 }
                ?.let { (it - hiddenRemovedCount).coerceAtLeast(filteredChannels.size) }
                ?: filteredChannels.size
        }
    }
    val visibleChannelsById = visibleEnrichedState.value.index.byId
    fun guideForChannel(channel: EnrichedChannel?): IptvNowNext? {
        if (channel == null) return null
        return mergeGuideSlices(
            indexedGuideNowNextState.value[channel.id],
            state.snapshot.nowNext[channel.id],
        )
    }
    // Playing channel — default to the one we were navigated to, else the first
    // channel of the first non-empty category.
    val rememberedChannelByCategory = remember { mutableMapOf<String, String>() }
    var playingChannelId by rememberSaveable { mutableStateOf<String?>(initialChannelId) }
    KeepScreenOn(active = playingChannelId != null)
    LaunchedEffect(playingChannelId) {
        viewModel.setLiveTvPlaybackActive(playingChannelId != null)
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.setLiveTvPlaybackActive(false) }
    }
    // Open on the channel the user last watched. The session already persists
    // lastChannelId, but nothing consumed it on entry, so Live TV always
    // started at the top of the list. Rules live in LiveTvStartup so they are
    // unit tested rather than only verifiable on a device.
    val resumeChannelId = LiveTvStartup.resumeChannelId(
        explicitChannelId = initialChannelId,
        lastChannelId = state.tvSession.lastChannelId,
        availableChannelIds = LiveTvStartup.channelIds(state.snapshot.channels),
    )
    var focusedChannelId by rememberSaveable { mutableStateOf<String?>(resumeChannelId) }
    var epgPrefetchAnchorId by rememberSaveable { mutableStateOf<String?>(resumeChannelId) }
    var startupChannelApplied by rememberSaveable(selectedProviderId) { mutableStateOf(false) }
    // A reused Live TV entry (restored state) must follow a new channel chosen on Home, also from another playlist.
    var handledInitialChannelId by rememberSaveable { mutableStateOf(initialChannelId) }
    LaunchedEffect(initialChannelId) {
        if (initialChannelId != null && initialChannelId != handledInitialChannelId) {
            handledInitialChannelId = initialChannelId
            selectedProviderId = "all"
            startupChannelApplied = false
        }
    }
    var playingCatchupProgram by remember { mutableStateOf<IptvProgram?>(null) }
    var catchupPlaybackOffsetMs by remember { mutableLongStateOf(0L) }
    val focusCommitScope = rememberCoroutineScope()
    val pendingFocusCommit = remember { arrayOf<Pair<String, String>?>(null) }
    val focusCommitJob = remember { arrayOf<Job?>(null) }
    fun commitFocusedChannel(channel: EnrichedChannel) {
        pendingFocusCommit[0] = channel.id to selectedCategoryId
        focusCommitJob[0]?.cancel()
        focusCommitJob[0] = focusCommitScope.launch {
            // Settle window before committing focus. Each commit fans out into the
            // EPG pipeline (per-channel HTTP fetch + JSON parse + guide merges) and a
            // wide recomposition. At 140ms the commit fired on EVERY step of a held
            // d-pad scroll, allocating millions of objects per sweep and dragging the
            // heap toward the cap (measured: 2s+ frames, 273 blocking GCs in 40
            // presses). 450ms skips the intermediate rows during continuous scrolling
            // and only commits where the user actually stops; visible focus highlight
            // still moves instantly (it's driven by Compose focus, not this commit).
            delay(450L)
            val (channelId, categoryId) = pendingFocusCommit[0] ?: return@launch
            if (focusedChannelId != channelId) {
                focusedChannelId = channelId
            }
            epgPrefetchAnchorId = channelId
            rememberedChannelByCategory[categoryId] = channelId
        }
    }
    DisposableEffect(Unit) {
        onDispose { focusCommitJob[0]?.cancel() }
    }
    val selectedDisplayChannelId = remember(focusedChannelId, playingChannelId, visibleChannelsById, variantGroups) {
        displayChannelIdFor(focusedChannelId ?: playingChannelId, visibleChannelsById, variantGroups)
    }
    val playingDisplayChannelId = remember(playingChannelId, visibleChannelsById, variantGroups) {
        displayChannelIdFor(playingChannelId, visibleChannelsById, variantGroups)
    }
    val indexedPlayingChannel = remember(playingChannelId, visibleEnrichedState.value, filteredChannels) {
        playingChannelId?.let { visibleEnrichedState.value.index.byId[it] }
            ?: filteredChannels.firstOrNull { it.id == playingChannelId }
    }
    var retainedPlayingChannel by remember { mutableStateOf<EnrichedChannel?>(null) }
    LaunchedEffect(playingChannelId, indexedPlayingChannel) {
        retainedPlayingChannel = when {
            playingChannelId == null -> null
            indexedPlayingChannel != null -> indexedPlayingChannel
            retainedPlayingChannel?.id == playingChannelId -> retainedPlayingChannel
            else -> retainedPlayingChannel
        }
    }
    val playingChannel = indexedPlayingChannel ?: retainedPlayingChannel?.takeIf { it.id == playingChannelId }
    val catchupUrlAnchorOffsetMs = remember(playingChannel?.source, catchupPlaybackOffsetMs) {
        playingChannel?.source?.catchupUrlAnchorOffset(catchupPlaybackOffsetMs) ?: 0L
    }
    val catchupInSegmentSeekMs = remember(playingChannel?.source, catchupPlaybackOffsetMs) {
        playingChannel?.source?.catchupInSegmentSeekOffset(catchupPlaybackOffsetMs) ?: 0L
    }
    val currentNowNext = remember(
        playingChannel,
        playingCatchupProgram,
        state.snapshot.nowNext,
        indexedGuideNowNextState.value,
        guideClockMillis,
    ) {
        val live = guideForChannel(playingChannel)
        val catchup = playingCatchupProgram
        if (catchup != null) {
            com.arflix.tv.data.model.IptvNowNext(
                now = catchup,
                next = null,
                later = null,
                upcoming = emptyList(),
                recent = emptyList()
            )
        } else {
            live?.atTime(guideClockMillis)
        }
    }
    // Only the classic and touch layouts show this preview; the Netflix layout owns its own hero.
    val browsingGuide = !useNetflixLayout &&
        (focusZone == LiveTvFocusZone.CHANNEL_LIST || focusZone == LiveTvFocusZone.EPG)
    val previewInfoChannel = remember(
        browsingGuide,
        selectedDisplayChannelId,
        focusedChannelId,
        playingChannel,
        visibleChannelsById,
        filteredChannels,
    ) {
        if (!browsingGuide) return@remember playingChannel

        val targetId = selectedDisplayChannelId ?: focusedChannelId
        targetId
            ?.let { id -> visibleChannelsById[id] ?: filteredChannels.firstOrNull { it.id == id } }
            ?: playingChannel
    }
    val previewNowNext = remember(
        previewInfoChannel,
        playingChannel,
        playingCatchupProgram,
        state.snapshot.nowNext,
        indexedGuideNowNextState.value,
    ) {
        val live = guideForChannel(previewInfoChannel)
        val catchup = playingCatchupProgram
        if (catchup != null && previewInfoChannel?.id == playingChannel?.id) {
            com.arflix.tv.data.model.IptvNowNext(
                now = catchup,
                next = null,
                later = null,
                upcoming = emptyList(),
                recent = emptyList()
            )
        } else {
            live
        }
    }

    var guideWindowStart by rememberSaveable { mutableIntStateOf(0) }
    var guideWindowEnd by rememberSaveable { mutableIntStateOf(GuideInitialWindowRows) }
    fun setGuideWindow(window: Pair<Int, Int>) {
        val total = filteredChannels.size
        val start = window.first.coerceIn(0, total.coerceAtLeast(0))
        val end = window.second.coerceIn(start, total)
        guideWindowStart = start
        guideWindowEnd = end
    }
    fun requestGuideWindowBefore() {
        setGuideWindow(expandGuideWindowBefore(guideWindowStart, guideWindowEnd))
    }
    fun requestGuideWindowAfter() {
        val hasMorePagedRows = selectedCategoryTotalCount > filteredChannels.size
        if (hasMorePagedRows && guideWindowEnd >= (filteredChannels.size - GuidePageRows).coerceAtLeast(0)) {
            pagedLoadedLimit = (pagedLoadedLimit + GuidePagedLoadStepRows)
                .coerceAtMost(selectedCategoryTotalCount)
                .coerceAtLeast(GuideMaxWindowRows)
        }
        val availableRows = maxOf(filteredChannels.size, pagedLoadedLimit.coerceAtMost(selectedCategoryTotalCount))
        setGuideWindow(expandGuideWindowAfter(guideWindowStart, guideWindowEnd, availableRows))
    }
    val filteredChannelsWindowKey = remember(filteredChannels) {
        listOf(
            filteredChannels.size.toString(),
            filteredChannels.firstOrNull()?.id.orEmpty(),
            filteredChannels.lastOrNull()?.id.orEmpty(),
        ).joinToString("|")
    }
    var guideScopeKey by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(selectedProviderId, selectedCategoryId) {
        guideScopeKey = ""
        guideWindowStart = 0
        guideWindowEnd = GuideInitialWindowRows
    }
    LaunchedEffect(selectedProviderId, selectedCategoryId, filteredChannelsWindowKey) {
        if (filteredChannels.isEmpty()) return@LaunchedEffect
        if (!LiveTvStartup.channelWindowMatchesCategory(selectedCategoryId, filteredChannelsCategoryKey)) {
            return@LaunchedEffect
        }
        val nextScopeKey = "$selectedProviderId|$selectedCategoryId"
        if (guideScopeKey != nextScopeKey) {
            val anchorId = rememberedChannelByCategory[selectedCategoryId]
                ?: focusedChannelId
                ?: playingChannelId
                ?: initialChannelId
            val anchorIndex = anchorId?.let(filteredChannelIndexById::get) ?: 0
            setGuideWindow(guideWindowAround(anchorIndex, filteredChannels.size))
            guideScopeKey = nextScopeKey
        } else if (guideWindowStart >= filteredChannels.size) {
            setGuideWindow(guideWindowAround(filteredChannels.lastIndex, filteredChannels.size))
        } else if (!isGuideUserNavigating() && guideWindowEnd <= guideWindowStart) {
            val anchorIndex = focusedChannelId?.let(filteredChannelIndexById::get)
                ?: playingChannelId?.let(filteredChannelIndexById::get)
                ?: 0
            setGuideWindow(guideWindowAround(anchorIndex, filteredChannels.size))
        }
    }
    LaunchedEffect(playingChannelId, selectedCategoryId, selectedProviderId) {
        if (isGuideUserNavigating() && (focusZone == LiveTvFocusZone.CHANNEL_LIST || focusZone == LiveTvFocusZone.EPG)) {
            return@LaunchedEffect
        }
        val index = playingChannelId?.let(filteredChannelIndexById::get) ?: return@LaunchedEffect
        if (index !in guideWindowStart until guideWindowEnd) {
            setGuideWindow(guideWindowAround(index, filteredChannels.size))
        }
    }
    val normalizedGuideStart = if (filteredChannels.isNotEmpty() && guideWindowStart >= filteredChannels.size) {
        0
    } else {
        guideWindowStart.coerceIn(0, filteredChannels.size)
    }
    val normalizedGuideEnd = guideWindowEnd.coerceIn(normalizedGuideStart, filteredChannels.size)
    val guideChannels = remember(filteredChannels, normalizedGuideStart, normalizedGuideEnd) {
        val total = filteredChannels.size
        val start = normalizedGuideStart.coerceIn(0, total)
        val end = normalizedGuideEnd.coerceIn(start, total)
        if (start >= end) {
            emptyList()
        } else {
            filteredChannels.subList(start, end).toList()
        }
    }
    LaunchedEffect(selectedCategoryId, filteredChannels.size, guideChannels.size, selectedCategoryTotalCount) {
        if (filteredChannels.isNotEmpty()) {
            System.err.println(
                "[TV-Metrics] category=$selectedCategoryId loaded=${filteredChannels.size}/$selectedCategoryTotalCount " +
                    "guideWindow=${guideChannels.size} start=$normalizedGuideStart"
            )
        }
    }
    val guideChannelIndexById = remember(guideChannels) {
        HashMap<String, Int>(guideChannels.size).apply {
            guideChannels.forEachIndexed { index, channel -> put(channel.id, index) }
        }
    }
    LaunchedEffect(guideChannels, guideClockMillis) {
        val ids = guideChannels
            .asSequence()
            .map { it.id }
            .filter { it.isNotBlank() }
            .toSet()
        if (ids.isEmpty()) {
            indexedGuideNowNextState.value = emptyMap()
            return@LaunchedEffect
        }
        val start = guideClockMillis - VisibleGuidePastWindowMs
        val end = guideClockMillis + VisibleGuideFutureWindowMs
        val startedAt = System.currentTimeMillis()
        val indexed = withContext(Dispatchers.IO) {
            viewModel.iptvRepository.indexedGuideWindow(ids, start, end)
        }
        indexedGuideNowNextState.value = indexed
        System.err.println(
            "[TV-Metrics] indexed guide visible=${indexed.size}/${ids.size} " +
                "rows=${guideChannels.size} in ${System.currentTimeMillis() - startedAt}ms"
        )
    }
    val indexedGuideNowNext = indexedGuideNowNextState.value
    val effectiveGuideNowNext = remember(state.snapshot.nowNext, indexedGuideNowNext, guideChannels) {
        HashMap<String, IptvNowNext>(guideChannels.size).apply {
            guideChannels.forEach { channel ->
                mergeGuideSlices(
                    indexedGuideNowNext[channel.id],
                    state.snapshot.nowNext[channel.id]
                )?.let { put(channel.id, it) }
            }
        }
    }

    val epgAnchorChannelId = epgPrefetchAnchorId
        ?: selectedDisplayChannelId
        ?: focusedChannelId
        ?: playingChannelId
    val epgPrefetchIds = remember(
        guideChannels,
        guideChannelIndexById,
        selectedCategoryId,
        epgAnchorChannelId,
        selectedDisplayChannelId,
        playingChannelId,
        focusedChannelId,
        favSet,
        filteredChannels,
    ) {
        val maxPrefetch = if (selectedCategoryId == "all") 96 else 180
        val visibleFirstRows = if (selectedCategoryId == "all") GuideVisibleFirstRowsAllChannels else GuideVisibleFirstRows
        val selectedSeedChannelId = epgAnchorChannelId ?: selectedDisplayChannelId ?: focusedChannelId ?: playingChannelId
        val anchorAbsoluteIndex = selectedSeedChannelId?.let(filteredChannelIndexById::get)
            ?: normalizedGuideStart
        val anchorWindowIndex = (anchorAbsoluteIndex - normalizedGuideStart)
            .takeIf { it in guideChannels.indices }
            ?: 0
        buildList<String> {
            fun addChannel(channel: EnrichedChannel?) {
                val id = channel?.id ?: return
                if (!contains(id)) add(id)
            }
            fun addGuideFirst(index: Int) {
                val channel = guideChannels.getOrNull(index) ?: return
                if (channel.hasGuideIdentity()) addChannel(channel)
            }

            // Favorites are the user's explicit fast-start set. They should get
            // guide priority even when the current category is "All" or a large
            // provider group where favorites were prepended into the first window.
            filteredChannels
                .asSequence()
                .filter { it.id in favSet }
                .filter { it.id in visibleChannelsById }
                .take(24)
                .forEach(::addChannel)

            // First paint must target the selected/focused row plus the rows visible
            // below it. These may lack tvg-id but still have an Xtream stream
            // id that can return direct short/full EPG data.
            addChannel(selectedSeedChannelId?.let(visibleChannelsById::get))
            addChannel(guideChannels.getOrNull(anchorWindowIndex))
            var nearIndex = anchorWindowIndex + 1
            var nearCount = 0
            while (nearIndex < guideChannels.size && nearCount < visibleFirstRows && size < maxPrefetch) {
                addChannel(guideChannels[nearIndex])
                nearIndex++
                nearCount++
            }
            var nearBackIndex = anchorWindowIndex - 1
            var nearBackCount = 0
            while (nearBackIndex >= 0 && nearBackCount < 8 && size < maxPrefetch) {
                addChannel(guideChannels[nearBackIndex])
                nearBackIndex--
                nearBackCount++
            }

            var index = anchorWindowIndex + 1
            while (index < guideChannels.size && size < maxPrefetch) {
                addGuideFirst(index)
                index++
            }
            var backIndex = anchorWindowIndex - 1
            var backCount = 0
            while (backIndex >= 0 && backCount < 24 && size < maxPrefetch) {
                addGuideFirst(backIndex)
                backIndex--
                backCount++
            }
            index = 0
            while (index < guideChannels.size && size < maxPrefetch) {
                addGuideFirst(index)
                index++
            }
            index = 0
            while (index < guideChannels.size && size < maxPrefetch) {
                val channel = guideChannels[index]
                if (!channel.hasGuideIdentity()) {
                    addChannel(channel)
                }
                index++
            }
        }
    }
    LaunchedEffect(selectedCategoryId, epgPrefetchIds, epgAnchorChannelId, state.iptvPreferencesLoaded, state.tvSessionLoaded, state.tvSession.lastChannelId, guideChannelIndexById, startupChannelApplied, playingChannelId, selectedDisplayChannelId, focusedChannelId) {
        val startupReady = state.iptvPreferencesLoaded && state.tvSessionLoaded
        if (startupReady && startupChannelApplied && epgPrefetchIds.isNotEmpty()) {
            val selectedId = epgAnchorChannelId
                ?: selectedDisplayChannelId
                ?: focusedChannelId
                ?: playingChannelId
                ?: epgPrefetchIds.firstOrNull()
            viewModel.prefetchVisibleCategoryEpg(
                channelIds = epgPrefetchIds,
                selectedChannelId = selectedId,
                eagerLimit = if (selectedCategoryTotalCount > 10_000) 8 else if (selectedCategoryId == "all") 12 else 24,
                backgroundLimit = if (selectedCategoryTotalCount > 10_000) 24 else if (selectedCategoryId == "all") 48 else 96,
                allowFocusedNetworkRefresh = true,
            )
        }
    }
    LaunchedEffect(playingChannelId, selectedDisplayChannelId, focusedChannelId, state.iptvPreferencesLoaded, state.tvSessionLoaded, startupChannelApplied) {
        val ids = listOfNotNull(playingChannelId, selectedDisplayChannelId, focusedChannelId)
            .filter { it.isNotBlank() }
            .distinct()
        val selectedId = selectedDisplayChannelId ?: focusedChannelId ?: playingChannelId
        if (ids.isEmpty() || selectedId.isNullOrBlank()) return@LaunchedEffect
        if (state.iptvPreferencesLoaded && state.tvSessionLoaded && startupChannelApplied) {
            System.err.println("[EPG-Current] ids=${ids.take(4)} selected=$selectedId")
            viewModel.refreshCurrentChannelEpg(selectedId, forceNetworkForLargeList = true)
            viewModel.prefetchVisibleCategoryEpg(
                channelIds = ids,
                selectedChannelId = selectedId,
                eagerLimit = 1,
                backgroundLimit = 1,
            )
        }
    }
    val catchupHistoryAnchorIds = remember(
        epgAnchorChannelId,
        selectedDisplayChannelId,
        focusedChannelId,
        playingChannelId,
        visibleChannelsById,
        visibleChannels,
    ) {
        buildList {
            listOfNotNull(epgAnchorChannelId, selectedDisplayChannelId, focusedChannelId, playingChannelId)
                .forEach { id ->
                    val channel = visibleChannelsById[id] ?: return@forEach
                    if (channel.supportsCatchupHistory() && channel.id !in this) {
                        add(channel.id)
                    }
                    val archiveVariant = catchupPlaybackVariant(channel, visibleChannels)
                    if (archiveVariant.supportsCatchupHistory() && archiveVariant.id !in this) {
                        add(archiveVariant.id)
                    }
                }
        }.take(3)
    }
    LaunchedEffect(catchupHistoryAnchorIds, state.iptvPreferencesLoaded, state.tvSessionLoaded, startupChannelApplied) {
        if (!state.iptvPreferencesLoaded || !state.tvSessionLoaded || !startupChannelApplied) return@LaunchedEffect
        if (catchupHistoryAnchorIds.isEmpty()) return@LaunchedEffect
        delay(120L)
        catchupHistoryAnchorIds.forEach { id ->
            viewModel.refreshCatchupHistoryForChannel(id)
        }
    }
    val guideStatusIds = remember(epgPrefetchIds, guideChannels, visibleChannelsById, effectiveGuideNowNext) {
        epgPrefetchIds
            .ifEmpty { guideChannels.asSequence().map { it.id }.take(96).toList() }
            .filter { id ->
                visibleChannelsById[id]?.hasGuideIdentity() == true ||
                    effectiveGuideNowNext[id].hasGuideData()
            }
            .toCollection(HashSet())
    }
    val matchedGuideCount = remember(effectiveGuideNowNext, guideStatusIds) {
        guideStatusIds.count { id ->
            effectiveGuideNowNext[id]?.let { guide ->
                guide.now != null || guide.next != null || guide.later != null ||
                    guide.upcoming.isNotEmpty() || guide.recent.isNotEmpty()
            } == true
        }
    }
    val guideLoadingInScope = remember(state.epgLoadingChannelIds, guideStatusIds) {
        state.epgLoadingChannelIds.any { it in guideStatusIds }
    }

    // Pick the startup channel only after saved IPTV preferences/session have
    // loaded. Favorites win over a stale recent channel, then we fall back to
    // the persisted recent channel, then the first filtered entry.
    LaunchedEffect(filteredChannelsWindowKey, playingChannelId, initialChannelId, state.tvSession, state.snapshot.favoriteChannels, visibleEnrichedState.value.all.size, state.iptvPreferencesLoaded, state.tvSessionLoaded, selectedProviderId, startupChannelApplied) {
        val startupStateReady = state.iptvPreferencesLoaded && state.tvSessionLoaded
        val playingVisible = playingChannelId?.let { id -> id in visibleEnrichedState.value.index.byId } == true
        val startupChannelIds = buildSet {
            addAll(filteredChannelIndexById.keys)
            initialChannelId
                ?.takeIf { it in visibleEnrichedState.value.index.byId }
                ?.let(::add)
            state.tvSession.lastChannelId
                .takeIf { it.isNotBlank() && it in visibleEnrichedState.value.index.byId }
                ?.let(::add)
        }
        if (!startupChannelApplied && filteredChannels.isNotEmpty() && (initialChannelId != null || startupStateReady)) {
            val startupChannelId = chooseStartupChannelId(
                filteredChannels = filteredChannels,
                filteredChannelIds = startupChannelIds,
                explicitInitialChannelId = initialChannelId?.takeIf { selectedProviderId == "all" || it in visibleEnrichedState.value.index.byId },
                sessionLastChannelId = state.tvSession.lastChannelId,
                hasOpenedBefore = state.tvSession.lastOpenedAt > 0L,
                favoriteChannelIds = state.snapshot.favoriteChannels,
                isFullyEnriched = visibleEnrichedState.value.all.isNotEmpty(),
            )
            if (startupChannelId != null) {
                val displayId = displayChannelIdFor(startupChannelId, visibleEnrichedState.value.index.byId, variantGroups)
                    ?: startupChannelId
                playingChannelId = startupChannelId
                focusedChannelId = displayId
                epgPrefetchAnchorId = displayId
                rememberedChannelByCategory[selectedCategoryId] = displayId
                filteredChannelIndexById[displayId]
                    ?.let { setGuideWindow(guideWindowAround(it, filteredChannels.size)) }
                startupChannelApplied = true
                System.err.println("[EPG-Startup] channel=$startupChannelId focus=$displayId")
            }
        } else if (playingChannelId == null && filteredChannels.isNotEmpty() && startupStateReady && !isGuideUserNavigating()) {
            val fallbackChannelId = chooseStartupChannelId(
                filteredChannels = filteredChannels,
                filteredChannelIds = startupChannelIds,
                explicitInitialChannelId = null,
                sessionLastChannelId = state.tvSession.lastChannelId,
                hasOpenedBefore = state.tvSession.lastOpenedAt > 0L,
                favoriteChannelIds = state.snapshot.favoriteChannels,
                isFullyEnriched = visibleEnrichedState.value.all.isNotEmpty(),
            )
            if (fallbackChannelId != null) {
                playingChannelId = fallbackChannelId
                focusedChannelId = displayChannelIdFor(fallbackChannelId, visibleEnrichedState.value.index.byId, variantGroups)
                    ?: fallbackChannelId
                epgPrefetchAnchorId = focusedChannelId
            }
        }
        // Only repair a stale focus against the window of the selected category. Right after returning
        // from Settings the list is empty or still belongs to another category, which used to wipe the
        // saved focus (rail jumped to the first channel while playback kept the right one).
        if ((focusedChannelId == null || focusedChannelId !in filteredChannelIndexById) &&
            !isGuideUserNavigating() &&
            filteredChannels.isNotEmpty() &&
            LiveTvStartup.channelWindowMatchesCategory(selectedCategoryId, filteredChannelsCategoryKey)
        ) {
            focusedChannelId = displayChannelIdFor(playingChannelId, visibleEnrichedState.value.index.byId, variantGroups)
                ?.takeIf { id -> id in filteredChannelIndexById }
                ?: filteredChannels.firstOrNull()?.id
            epgPrefetchAnchorId = focusedChannelId
        }
    }

    val liveTvInteractionContent: @Composable () -> Unit = {
    var classicSidebarHasFocus by remember { mutableStateOf(false) }
    val sidebarExpanded = !useTouchRail && (
        useNetflixLayout ||
            (focusZone != LiveTvFocusZone.CHANNEL_LIST && focusZone != LiveTvFocusZone.EPG)
        )
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var focusSelectedChannelSignal by remember { mutableIntStateOf(0) }
    var focusEpgSignal by remember { mutableIntStateOf(0) }
    var focusSelectedCategorySignal by remember { mutableIntStateOf(0) }
    var startupCategoryApplied by rememberSaveable { mutableStateOf(false) }
    var startupFocusApplied by rememberSaveable(selectedProviderId) { mutableStateOf(false) }
    // Starts at 0 so opening Live TV does NOT slam focus into the channel
    // search field. It seeded to 1, and the sidebar focuses search for any
    // value > 0, so every entry began with the selector trapped in the search
    // box. focusPlaylistSearch() still bumps it when the user actually asks
    // for search.
    var focusSearchCategorySignal by remember { mutableIntStateOf(0) }
    // Set when the top bar was entered from the search row, so Down returns to search
    // instead of jumping on to the selected category.
    var returnToSearchFromTopBar by remember { mutableStateOf(false) }
    var skipNextSidebarClaim by remember { mutableStateOf(false) }
    // Full-screen playback mode — pressing OK on an EPG row expands the
    // mini-player to cover the whole screen. Back collapses back to the grid.
    var isFullScreen by if (isTouchDevice) {
        remember { mutableStateOf(initialStreamUrl != null) }
    } else {
        rememberSaveable { mutableStateOf(initialStreamUrl != null) }
    }
    val overlayState = remember { LiveTvOverlayState() }
    var fullscreenGuideOpen by overlayState.fullscreenGuideOpen
    var fullscreenSettingsOpen by overlayState.fullscreenSettingsOpen
    var liveTvAspectMode by rememberSaveable { mutableStateOf(LiveTvAspectMode.AUTO) }
    val liveTvResizeMode = liveTvAspectMode.resizeMode
    var variantPickerChannel by overlayState.variantPickerChannel
    LaunchedEffect(isFullScreen) {
        onFullscreenChanged(isFullScreen)
    }
    DisposableEffect(Unit) {
        onDispose { onFullscreenChanged(false) }
    }
    // Focus requesters for the three regions.
    val focusRequesters = remember { LiveTvFocusRequesters() }
    val sidebarFocus = focusRequesters.sidebar
    val providerFocus = focusRequesters.provider
    val epgFocus = focusRequesters.epg
    val fsFocus = focusRequesters.fullscreen
    val emptyStateButtonFocus = focusRequesters.emptyState
    val sidebarListState = rememberLazyListState()

    var hudPokeSignal by overlayState.hudPokeSignal
    var quickZapOpen by overlayState.quickZapOpen
    var isHudVisible by overlayState.isHudVisible
    var guideOpenedFromQuickZap by overlayState.guideOpenedFromQuickZap
    var guideChannel by overlayState.guideChannel
    val navigationSoundOverlay = com.arflix.tv.util.LocalNavigationSoundOverlay.current
    val fullscreenMenuOpen = fullscreenGuideOpen || quickZapOpen || fullscreenSettingsOpen
    DisposableEffect(fullscreenMenuOpen) {
        navigationSoundOverlay?.value = fullscreenMenuOpen
        onDispose { navigationSoundOverlay?.value = false }
    }

    LaunchedEffect(
        visibleEnrichedState.value.tree,
        state.tvSessionLoaded,
        state.iptvPreferencesLoaded,
        state.tvSession.lastGroupName,
        state.tvSession.lastChannelId,
        startupCategoryApplied,
        categoryRestoreSettled,
    ) {
        val tree = visibleEnrichedState.value.tree
        if (startupCategoryApplied || !state.tvSessionLoaded || !state.iptvPreferencesLoaded || tree.top.isEmpty()) {
            return@LaunchedEffect
        }

        val restoredChannel = state.tvSession.lastChannelId
            .takeIf { it.isNotBlank() }
            ?.let(visibleEnrichedState.value.index.byId::get)
        val savedCategoryId = state.tvSession.lastGroupName.takeIf { categoryId ->
            categoryId.isNotBlank() &&
                tree.byId(categoryId) != null &&
                (restoredChannel == null || categoryMatcher(categoryId, favSet, recents.value)(restoredChannel))
        }
        val restoredCategoryId = when {
            savedCategoryId != null -> savedCategoryId
            restoredChannel != null -> bestCategoryIdForChannel(restoredChannel, tree)
            else -> null
        }

        if (LiveTvStartup.categoryRestoreMustWait(restoredCategoryId, state.tvSession.lastGroupName, categoryRestoreSettled)) {
            return@LaunchedEffect
        }
        val nextCategoryId = restoredCategoryId ?: firstPlaylistCategoryId(tree)
        if (selectedCategoryId != nextCategoryId) {
            selectedCategoryId = nextCategoryId
        }
        focusSelectedCategorySignal += 1
        startupCategoryApplied = true
    }

    LaunchedEffect(
        startupChannelApplied,
        startupCategoryApplied,
        selectedCategoryId,
        filteredChannelsWindowKey,
        selectedDisplayChannelId,
        state.tvSession.lastFocusedZone,
        startupFocusApplied,
    ) {
        if (startupFocusApplied || isTouchDevice || !startupChannelApplied || !startupCategoryApplied) {
            return@LaunchedEffect
        }
        val displayId = selectedDisplayChannelId
            ?.takeIf { it in filteredChannelIndexById }
            ?: return@LaunchedEffect
        focusedChannelId = displayId
        epgPrefetchAnchorId = displayId
        rememberedChannelByCategory[selectedCategoryId] = displayId
        filteredChannelIndexById[displayId]
            ?.let { setGuideWindow(guideWindowAround(it, filteredChannels.size)) }
        val restoredFocusZone = runCatching {
            LiveTvFocusZone.valueOf(state.tvSession.lastFocusedZone)
        }.getOrDefault(LiveTvFocusZone.CHANNEL_LIST)
        focusZone = when {
            // The Netflix layout always returns to the channel rail; the chip row only shows
            // which category is active.
            useNetflixLayout -> LiveTvFocusZone.CHANNEL_LIST
            restoredFocusZone == LiveTvFocusZone.CATEGORY_LIST -> LiveTvFocusZone.CATEGORY_LIST
            restoredFocusZone == LiveTvFocusZone.EPG -> LiveTvFocusZone.EPG
            else -> LiveTvFocusZone.CHANNEL_LIST
        }
        if (focusZone == LiveTvFocusZone.CATEGORY_LIST) {
            focusSelectedCategorySignal += 1
        } else {
            focusSelectedChannelSignal += 1
        }
        startupFocusApplied = true
    }

    // The startup flags above are rememberSaveable, so after a trip to Settings (or a layout switch)
    // they come back as "already applied" while the platform focus died with the old composition.
    // Category and channel stay selected but nothing holds D-pad focus. Re-request it once per visit.
    var focusRestorePending by remember { mutableStateOf(startupFocusApplied) }
    LaunchedEffect(focusRestorePending, filteredChannelsWindowKey, selectedDisplayChannelId, startupChannelApplied) {
        if (!focusRestorePending) return@LaunchedEffect
        if (isTouchDevice) {
            focusRestorePending = false
            return@LaunchedEffect
        }
        if (!startupChannelApplied) return@LaunchedEffect
        selectedDisplayChannelId?.takeIf { it in filteredChannelIndexById } ?: return@LaunchedEffect
        // Let the sidebar and channel list compose before asking for focus.
        delay(150L)
        if (focusZone == LiveTvFocusZone.CATEGORY_LIST && !useNetflixLayout) {
            focusSelectedCategorySignal += 1
        } else {
            focusZone = if (focusZone == LiveTvFocusZone.EPG && !useNetflixLayout) LiveTvFocusZone.EPG else LiveTvFocusZone.CHANNEL_LIST
            focusSelectedChannelSignal += 1
        }
        focusRestorePending = false
    }

    // The Netflix layout only offers a subset of the classic categories (no country / genre
    // sub-entries). A category saved by the classic layout would leave no chip active, so map it to
    // the closest category that has one (the playing channel's playlist group, else "All").
    LaunchedEffect(useNetflixLayout, visibleEnrichedState.value.tree, selectedCategoryId, startupCategoryApplied, playingChannel?.id, categoryRestoreSettled) {
        if (!useNetflixLayout || !startupCategoryApplied || !categoryRestoreSettled) return@LaunchedEffect
        val tree = visibleEnrichedState.value.tree
        if (tree.top.isEmpty() && tree.global.categories.isEmpty()) return@LaunchedEffect
        val mapped = netflixCategoryFor(selectedCategoryId, tree, playingChannel)
        if (mapped != selectedCategoryId) selectedCategoryId = mapped
    }

    // Persist sidebar category/channel navigation even before playback starts,
    // so app restarts reopen in the same Live TV context.
    LaunchedEffect(
        state.tvSessionLoaded,
        state.iptvPreferencesLoaded,
        selectedCategoryId,
        focusedChannelId,
        playingChannelId,
        startupCategoryApplied,
        useNetflixLayout,
    ) {
        if (!state.tvSessionLoaded || !state.iptvPreferencesLoaded || !startupCategoryApplied) return@LaunchedEffect
        val lastChannel = LiveTvStartup.sessionChannelId(focusedChannelId, playingChannelId)
        if (useNetflixLayout) {
            // The Netflix layout always restores to the channel rail. Saving every chip/rail switch updated
            // the ViewModel state and recomposed the whole screen on each key press.
            viewModel.rememberTvSession(
                lastChannelId = lastChannel,
                lastGroupName = selectedCategoryId,
                lastFocusedZone = LiveTvFocusZone.CHANNEL_LIST.name,
            )
            return@LaunchedEffect
        }
        snapshotFlow { focusZoneState.value }.collect { zone ->
            viewModel.rememberTvSession(
                lastChannelId = lastChannel,
                lastGroupName = selectedCategoryId,
                lastFocusedZone = zone.name,
            )
        }
    }
    val latestSessionCategoryId by rememberUpdatedState(selectedCategoryId)
    val latestSessionFocusedChannelId by rememberUpdatedState(focusedChannelId)
    val latestSessionPlayingChannelId by rememberUpdatedState(playingChannelId)
    val latestStartupCategoryApplied by rememberUpdatedState(startupCategoryApplied)
    DisposableEffect(Unit) {
        onDispose {
            if (!latestStartupCategoryApplied) return@onDispose
            val lastChannel = LiveTvStartup.sessionChannelId(
                latestSessionFocusedChannelId,
                latestSessionPlayingChannelId,
            )
            viewModel.rememberTvSession(
                lastChannelId = lastChannel,
                lastGroupName = latestSessionCategoryId,
                lastFocusedZone = if (useNetflixLayout) LiveTvFocusZone.CHANNEL_LIST.name else focusZoneState.value.name,
                flushImmediately = true,
            )
        }
    }

    fun getAvailableCategoryIds(tree: LiveCategoryTree): List<String> {
        val list = mutableListOf<String>()
        tree.top.forEach { cat ->
            if (cat.count > 0 || cat.id == "all") {
                list.add(cat.id)
                if (cat.id == "all") {
                    cat.children.forEach { child ->
                        if (child.count > 0) list.add(child.id)
                    }
                }
            }
        }
        tree.global.categories.forEach { cat ->
            if (cat.count > 0) list.add(cat.id)
        }
        tree.countries.categories.forEach { country ->
            if (country.count > 0) {
                list.add(country.id)
                country.children.forEach { child ->
                    if (child.count > 0) list.add(child.id)
                }
            }
        }
        tree.adult.categories.forEach { cat ->
            if (cat.count > 0) list.add(cat.id)
        }
        return list.distinct()
    }

    fun cycleCategory(forward: Boolean) {
        val tree = visibleEnrichedState.value.tree
        val ids = getAvailableCategoryIds(tree)
        if (ids.isEmpty()) return
        val currentIndex = ids.indexOf(selectedCategoryId)
        val nextIndex = if (forward) {
            (currentIndex + 1) % ids.size
        } else {
            (currentIndex - 1 + ids.size) % ids.size
        }
        selectedCategoryId = ids.getOrNull(nextIndex) ?: "all"
    }

    fun openFullscreenGuide() {
        guideChannel = playingChannel
        viewModel.refreshCatchupHistoryForChannel(playingChannelId)
        fullscreenGuideOpen = true
        hudPokeSignal++
    }

    DisposableEffect(activity, isFullScreen, isTouchDevice) {
        if (!isTouchDevice || !isFullScreen) {
            return@DisposableEffect onDispose { }
        }

        val previousOrientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val window = activity?.window
        if (window != null) {
            val controller = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }

        onDispose {
            if (previousOrientation != null) {
                activity.requestedOrientation = previousOrientation
            }
            if (window != null) {
                androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Prev/next zapping across the full enriched list (not the filtered
    // category) per user spec. Wraps around.
    fun zap(delta: Int) {
        noteGuideUserNavigation()
        val all = allDisplayChannels
        if (all.isEmpty()) return
        val currentDisplayId = displayChannelIdFor(playingChannelId, visibleEnrichedState.value.index.byId, variantGroups)
        val currentIdx = currentDisplayId?.let { id -> all.indexOfFirst { channel -> channel.id == id } } ?: -1
        val start = if (currentIdx >= 0) currentIdx else 0
        val size = all.size
        val nextIdx = ((start + delta) % size + size) % size
        playingChannelId = all[nextIdx].id
        focusedChannelId = all[nextIdx].id
        epgPrefetchAnchorId = all[nextIdx].id
        rememberedChannelByCategory[selectedCategoryId] = all[nextIdx].id
        playingCatchupProgram = null
        catchupPlaybackOffsetMs = 0L
        fullscreenGuideOpen = false
    }

    fun focusPlaylistSearch() {
        noteGuideUserNavigation()
        focusZone = LiveTvFocusZone.CATEGORY_LIST
        focusSearchCategorySignal += 1
        runCatching { sidebarFocus.requestFocus() }
    }

    fun focusClassicCategoryRail() {
        noteGuideUserNavigation()
        focusZone = LiveTvFocusZone.CATEGORY_LIST
        focusSelectedCategorySignal += 1
        runCatching { sidebarFocus.requestFocus() }
    }

    // Keep focus in the sidebar while that zone is active — but NOT while the
    // channel list is still loading. During a load the list is recomposing
    // underneath the focused item, so Compose keeps dropping focus and this
    // effect kept re-grabbing it: pressing a direction key while loading sent
    // the selector jumping in unrelated directions, and it stayed pinned to the
    // search field until everything had finished. Once channels exist the
    // layout is stable and normal focus handling behaves predictably.
    val channelsReady = currentUiState.snapshot.channels.isNotEmpty()
    LaunchedEffect(isTouchDevice, channelsReady) {
        snapshotFlow { focusZoneState.value }.collect { zone ->
            if (skipNextSidebarClaim) {
                skipNextSidebarClaim = false
                return@collect
            }
            if (LiveTvStartup.shouldClaimSidebarFocus(
                    isTouchDevice = isTouchDevice,
                    isCategoryZoneActive = zone == LiveTvFocusZone.CATEGORY_LIST,
                    channelsLoaded = channelsReady,
                )
            ) {
                runCatching { sidebarFocus.requestFocus() }
                focusSelectedCategorySignal += 1
            }
        }
    }

    fun focusProviderSwitcher() {
        noteGuideUserNavigation()
        if (providerFilters.size <= 1) {
            focusPlaylistSearch()
            return
        }
        focusZone = LiveTvFocusZone.PROVIDER_SWITCHER
        runCatching { providerFocus.requestFocus() }
    }

    fun focusChannelList(channelId: String? = focusedChannelId ?: playingChannelId) {
        noteGuideUserNavigation()
        channelId?.let {
            focusedChannelId = it
            epgPrefetchAnchorId = it
            rememberedChannelByCategory[selectedCategoryId] = it
            val index = filteredChannelIndexById[it]
            if (index != null && index !in guideWindowStart until guideWindowEnd) {
                setGuideWindow(guideWindowAround(index, filteredChannels.size))
            }
        }
        focusZone = LiveTvFocusZone.CHANNEL_LIST
        focusSelectedChannelSignal += 1
        runCatching { epgFocus.requestFocus() }
    }

    // OK on a leaf category in the classic sidebar hands focus to the channel list (which collapses
    // the sidebar) as soon as that category's channels exist. Until then the sidebar keeps focus, and
    // it keeps it for good when the category is empty or never loads.
    var classicChannelFocusPending by remember { mutableStateOf(false) }
    var classicChannelFocusJob by remember { mutableStateOf<Job?>(null) }
    // The Netflix chip row raises the flag too, so it must not key this effect on every zone change.
    val classicZoneKey = if (useNetflixLayout) null else focusZone
    LaunchedEffect(classicChannelFocusPending, classicZoneKey, selectedCategoryId, filteredChannelsCategoryKey, filteredChannelIndexById) {
        if (!classicChannelFocusPending) return@LaunchedEffect
        if (focusZone != LiveTvFocusZone.CATEGORY_LIST) {
            classicChannelFocusPending = false
            return@LaunchedEffect
        }
        if (!LiveTvStartup.channelWindowMatchesCategory(selectedCategoryId, filteredChannelsCategoryKey)) {
            return@LaunchedEffect
        }
        val target = sequenceOf(
            rememberedChannelByCategory[selectedCategoryId],
            displayChannelIdFor(playingChannelId, visibleEnrichedState.value.index.byId, variantGroups),
            filteredChannels.firstOrNull()?.id,
        ).firstOrNull { id -> id != null && id in filteredChannelIndexById } ?: return@LaunchedEffect
        classicChannelFocusPending = false
        classicChannelFocusJob?.cancel()
        classicChannelFocusJob = focusCommitScope.launch {
            // The grid still resets its scroll and rebuilds its rows for the new category right now.
            // Asking for focus too early left it in the sidebar while the zone already said "channel
            // list", so the next OK hit the sidebar and only the one after that reached the channel.
            delay(150L)
            repeat(6) {
                focusChannelList(target)
                delay(200L)
                if (!classicSidebarHasFocus || focusZone != LiveTvFocusZone.CHANNEL_LIST) return@launch
            }
            // Focus never left the sidebar: give it its zone back so it is expanded again.
            focusZone = LiveTvFocusZone.CATEGORY_LIST
        }
    }
    LaunchedEffect(classicChannelFocusPending) {
        if (classicChannelFocusPending) {
            delay(4_000L)
            classicChannelFocusPending = false
        }
    }

    fun focusEpg(channelId: String) {
        noteGuideUserNavigation()
        focusedChannelId = channelId
        epgPrefetchAnchorId = channelId
        rememberedChannelByCategory[selectedCategoryId] = channelId
        val index = filteredChannelIndexById[channelId]
        if (index != null && index !in guideWindowStart until guideWindowEnd) {
            setGuideWindow(guideWindowAround(index, filteredChannels.size))
        }
        focusZone = LiveTvFocusZone.EPG
        focusEpgSignal += 1
        runCatching { epgFocus.requestFocus() }
    }

    fun exitFullScreenPlayback() {
        // Return to the channel that was playing when it is part of the open category; otherwise to
        // the one last focused there. Landing on the first card made the position look lost.
        val byId = visibleEnrichedState.value.index.byId
        val playingDisplayId = displayChannelIdFor(playingChannelId, byId, variantGroups)
        val returnFocusChannelId = sequenceOf(
            playingDisplayId,
            playingChannelId,
            rememberedChannelByCategory[selectedCategoryId],
            focusedChannelId,
        ).firstOrNull { id -> id != null && id in filteredChannelIndexById }
            ?: playingChannelId
            ?: focusedChannelId
        fullscreenGuideOpen = false
        isFullScreen = false
        hudPokeSignal++
        focusCommitScope.launch {
            // Let the fullscreen layer start collapsing before returning focus
            // to the large guide. On big IPTV lists this keeps Back immediate.
            delay(16L)
            focusChannelList(returnFocusChannelId)
        }
    }

    fun selectChannel(channel: EnrichedChannel) {
        noteGuideUserNavigation()
        focusedChannelId = channel.id
        epgPrefetchAnchorId = channel.id
        rememberedChannelByCategory[selectedCategoryId] = channel.id
        val currentDisplayId = displayChannelIdFor(playingChannelId, visibleEnrichedState.value.index.byId, variantGroups)
        val isSamePlayingChannel = channel.id == playingChannelId || channel.id == currentDisplayId
        if (isSamePlayingChannel && !isFullScreen) {
            // Second tap on the already-playing channel → fullscreen
            playingCatchupProgram = null
            catchupPlaybackOffsetMs = 0L
            isFullScreen = true
            hudPokeSignal++
        } else {
            // First tap or different channel → tune in mini-player
            playingChannelId = channel.id
            playingCatchupProgram = null
            catchupPlaybackOffsetMs = 0L
            fullscreenGuideOpen = false
        }
    }

    // Fullscreen up/down follows the same order the lists use: sort setting, custom order, hidden channels left out.
    val zapChannels by remember(visibleChannels, hiddenChannelSet, state.snapshot.sortOrder, channelOrder) {
        derivedStateOf {
            applyIptvChannelPreferences(
                channels = sortChannelsByConfiguredOrder(visibleChannels, state.snapshot.sortOrder),
                hiddenIds = hiddenChannelSet,
                savedOrder = channelOrder,
                applyOrder = true,
                idOf = { it.id },
            )
        }
    }

    fun zapFullscreenChannel(direction: Int) {
        val channels = zapChannels
        if (channels.isEmpty()) return
        val currentIndex = channels.indexOfFirst { it.id == playingChannelId }
            .takeIf { it >= 0 } ?: 0
        val targetIndex = (currentIndex + direction).mod(channels.size)
        val target = channels[targetIndex]
        if (target.id != playingChannelId) {
            selectChannel(target)
        }
    }

    fun openVariantPicker(channel: EnrichedChannel) {
        noteGuideUserNavigation()
        if (variantCountFor(channel, variantGroups) > 1) {
            variantPickerChannel = channel
        }
    }

    fun playVariant(channel: EnrichedChannel) {
        noteGuideUserNavigation()
        val displayId = displayChannelIdFor(channel.id, visibleEnrichedState.value.index.byId, variantGroups) ?: channel.id
        playingChannelId = channel.id
        focusedChannelId = displayId
        epgPrefetchAnchorId = displayId
        rememberedChannelByCategory[selectedCategoryId] = displayId
        playingCatchupProgram = null
        catchupPlaybackOffsetMs = 0L
        fullscreenGuideOpen = false
        focusChannelList(displayId)
    }

    fun playProgramInMini(channel: EnrichedChannel, program: IptvProgram?) {
        noteGuideUserNavigation()
        val playbackChannel = if (program != null) {
            catchupPlaybackVariant(channel, visibleChannels)
        } else {
            channel
        }
        if (program != null && playbackChannel.id != channel.id) {
            System.err.println(
                "[IPTV-Catchup] using archive variant source=${channel.id} playback=${playbackChannel.id} " +
                    "quality=${playbackChannel.quality.label} days=${playbackChannel.catchupDays}"
            )
        }
        focusedChannelId = playbackChannel.id
        epgPrefetchAnchorId = playbackChannel.id
        rememberedChannelByCategory[selectedCategoryId] = playbackChannel.id
        playingChannelId = playbackChannel.id
        playingCatchupProgram = program
        catchupPlaybackOffsetMs = 0L
        fullscreenGuideOpen = false
        focusChannelList(playbackChannel.id)
    }

    fun playProgramInFullscreen(program: IptvProgram?, targetChannel: EnrichedChannel? = null) {
        val channel = targetChannel ?: playingChannel
        if (program != playingCatchupProgram) {
            catchupPlaybackOffsetMs = 0L
        }
        if (channel != null) {
            val playbackChannel = catchupPlaybackVariant(channel, visibleChannels)
            if (playbackChannel.id != playingChannelId) {
                System.err.println(
                    "[IPTV-Catchup] using fullscreen archive variant source=${channel.id} " +
                        "playback=${playbackChannel.id} quality=${playbackChannel.quality.label} " +
                        "days=${playbackChannel.catchupDays}"
                )
                playingChannelId = playbackChannel.id
                focusedChannelId = playbackChannel.id
                epgPrefetchAnchorId = playbackChannel.id
            }
        }
        playingCatchupProgram = program
        fullscreenGuideOpen = false
        isFullScreen = true
        hudPokeSignal++
    }

    // ExoPlayer lifecycle — mirrors the legacy screen's setup verbatim so live
    // IPTV behaviour (buffer, retries, chunkless HLS) stays identical.
    var channelNumberBuffer by remember { mutableStateOf("") }
    var lastChannelDigitAt by remember { mutableStateOf(0L) }

    fun tuneChannelNumber(channel: EnrichedChannel) {
        noteGuideUserNavigation()
        playingChannelId = channel.id
        focusedChannelId = channel.id
        epgPrefetchAnchorId = channel.id
        playingCatchupProgram = null
        catchupPlaybackOffsetMs = 0L
        fullscreenGuideOpen = false
        rememberedChannelByCategory[selectedCategoryId] = channel.id
        focusChannelList(channel.id)
        hudPokeSignal++
    }

    // Number entry matches what the lists show when channel numbers are enabled, otherwise the list position.
    val typedNumberOf: (EnrichedChannel) -> String = { channel ->
        if (preferences.showChannelNumbers) channel.displayNumber() else channel.number.toString()
    }

    fun handleChannelNumberDigit(digit: Int): Boolean {
        val now = System.currentTimeMillis()
        val prefix = if (now - lastChannelDigitAt > 1_500L) "" else channelNumberBuffer
        channelNumberBuffer = (prefix + digit.toString()).takeLast(4)
        lastChannelDigitAt = now
        visibleEnrichedState.value.all
            .firstOrNull { typedNumberOf(it) == channelNumberBuffer }
            ?.let {
                tuneChannelNumber(it)
                channelNumberBuffer = ""
            }
        return true
    }

    LaunchedEffect(channelNumberBuffer, visibleEnrichedState.value.all) {
        val query = channelNumberBuffer
        if (query.isBlank()) return@LaunchedEffect
        delay(1_200L)
        if (channelNumberBuffer != query) return@LaunchedEffect
        val target = visibleEnrichedState.value.all
            .filter { typedNumberOf(it).startsWith(query) }
            .take(2)
            .singleOrNull()
        if (target != null) {
            tuneChannelNumber(target)
        }
        channelNumberBuffer = ""
    }

    val iptvHttpClient = remember {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .dns(OkHttpProvider.dns)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .build()
    }
    val baseRequestHeaders = remember {
        mapOf(
            "Accept" to "*/*",
            "Accept-Encoding" to "identity",
            "User-Agent" to OkHttpProvider.userAgentOr(IptvPlaybackUserAgent),
            "Connection" to "keep-alive"
        )
    }
    // The User-Agent lives only in the request properties: OkHttpDataSource appends setUserAgent() on top
    // of them, which sent it twice.
    val iptvDataSourceFactory = remember(iptvHttpClient, baseRequestHeaders) {
        OkHttpDataSource.Factory(iptvHttpClient)
            .setDefaultRequestProperties(baseRequestHeaders)
    }
    val mediaSourceFactory = remember(iptvDataSourceFactory) {
        DefaultMediaSourceFactory(context)
            .setDataSourceFactory(iptvDataSourceFactory)
    }
    val livePlaybackBufferProfile = remember(context) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        buildLiveTvBufferProfile(
            memoryClassMb = activityManager?.memoryClass ?: 384,
            isLowRamDevice = activityManager?.isLowRamDevice == true
        )
    }
    val liveTvPlayerContent: @Composable () -> Unit = {
    val exoPlayer = remember(livePlaybackBufferProfile) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                livePlaybackBufferProfile.minBufferMs,
                livePlaybackBufferProfile.maxBufferMs,
                livePlaybackBufferProfile.bufferForPlaybackMs,
                livePlaybackBufferProfile.bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(livePlaybackBufferProfile.targetBufferBytes)
            // MUST be false: with time-prioritised thresholds ExoPlayer keeps buffering
            // toward maxBufferMs even past targetBufferBytes. Buffer chunks live on the
            // Java heap, so a 4K live stream could allocate hundreds of MB — pinning the
            // 384MB-capped heap at 0% free. That caused OOM crashes while navigating the
            // Live TV page AND the heavy initial buffering (bandwidth burned prefetching
            // minutes of stream while GC stalls starved the player).
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(livePlaybackBufferProfile.backBufferMs, true)
            .build()
        ExoPlayer.Builder(context)
            .setRenderersFactory(com.arflix.tv.ui.screens.player.FfmpegFirstRenderersFactory(context))
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build().apply {
                playWhenReady = true
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            }
    }

    DisposableEffect(Unit) { onDispose { exoPlayer.release() } }

    var playbackQuality by remember(exoPlayer) { mutableStateOf<LivePlaybackQuality?>(null) }
    DisposableEffect(exoPlayer) {
        val listener = LivePlaybackQualityListener(exoPlayer) { playbackQuality = it }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }
    val playingDisplayChannel = remember(playingChannel, playbackQuality) {
        playingChannel?.let { it.copy(quality = it.displayQuality(playbackQuality)) }
    }
    val previewDisplayChannel = remember(previewInfoChannel, playbackQuality) {
        previewInfoChannel?.let { it.copy(quality = it.displayQuality(playbackQuality)) }
    }
    val guideDisplayChannels = remember(guideChannels, playbackQuality) {
        guideChannels.map { it.copy(quality = it.displayQuality(playbackQuality)) }
    }

    var playerPositionMs by remember { mutableLongStateOf(0L) }
    var playerDurationMs by remember { mutableLongStateOf(0L) }
    var playerIsPlaying by remember { mutableStateOf(false) }
    var playerPlayWhenReady by remember { mutableStateOf(true) }
    var playerIsBuffering by remember { mutableStateOf(false) }
    var currentVideoFormat by remember { mutableStateOf<Format?>(null) }
    var currentAudioFormat by remember { mutableStateOf<Format?>(null) }
    var liveBufferRecoveryAttempt by remember { mutableIntStateOf(0) }
    var liveBufferRecoveryInFlight by remember { mutableStateOf(false) }
    var liveBufferStalledSinceMs by remember { mutableLongStateOf(0L) }
    var liveBufferRecoveryFailed by remember { mutableStateOf(false) }
    LaunchedEffect(exoPlayer, playingCatchupProgram, catchupUrlAnchorOffsetMs) {
        while (true) {
            val programDuration = playingCatchupProgram
                ?.let { (it.endUtcMillis - it.startUtcMillis).coerceAtLeast(0L) }
                ?: 0L
            val exoDuration = exoPlayer.duration
                .takeIf { it > 0L && it != C.TIME_UNSET }
                ?: 0L
            val duration = maxOf(programDuration, exoDuration)
            playerDurationMs = duration
            val streamOffset = if (playingCatchupProgram != null) catchupUrlAnchorOffsetMs else 0L
            playerPositionMs = (streamOffset + exoPlayer.currentPosition)
                .coerceAtLeast(0L)
                .let { position -> if (duration > 0L) position.coerceAtMost(duration) else position }
            playerIsPlaying = exoPlayer.isPlaying
            playerPlayWhenReady = exoPlayer.playWhenReady
            playerIsBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING && !liveBufferRecoveryFailed
            currentVideoFormat = exoPlayer.videoFormat
            currentAudioFormat = exoPlayer.audioFormat
            delay(if (playingCatchupProgram != null) 500L else 1_500L)
        }
    }

    LaunchedEffect(exoPlayer, playingChannelId, playingCatchupProgram) {
        liveBufferRecoveryAttempt = 0
        liveBufferRecoveryInFlight = false
        liveBufferStalledSinceMs = 0L
        liveBufferRecoveryFailed = false
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_PAUSE -> {
                    // Entering PiP also fires ON_PAUSE; the stream must keep playing
                    // in the PiP window instead of freezing (matches VOD PlayerScreen).
                    val inPip = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                        activity?.isInPictureInPictureMode == true
                    if (!inPip) exoPlayer.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (playingChannelId != null) exoPlayer.play()
                    if (currentUiState.isConfigured &&
                        currentUiState.snapshot.channels.isNotEmpty() &&
                        viewModel.iptvRepository.cachedEpgAgeMs() > 6 * 60 * 60_000L
                    ) {
                        viewModel.refresh(force = false, showLoading = false, forceEpg = false)
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    var lastPreparedStreamUrl by remember { mutableStateOf<String?>(null) }
    var lastPreparedIsHls by remember { mutableStateOf(false) }
    var lastPreparedHeaders by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var lastPreparedDrmInfo by remember { mutableStateOf<com.arflix.tv.data.model.DrmInfo?>(null) }
    var lastPreparedCatchupOffsetMs by remember { mutableLongStateOf(-1L) }
    var playerRetryCount by remember { mutableIntStateOf(0) }
    var zapPreparedAtMs by remember { mutableLongStateOf(0L) }
    var zapReadyAtMs by remember { mutableLongStateOf(0L) }
    // Timing of a channel switch, to tell slow stream start (prepare -> READY) from slow video
    // start (READY -> first frame) in user logs.
    DisposableEffect(exoPlayer) {
        val timing = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && zapPreparedAtMs > 0L && zapReadyAtMs == 0L) {
                    zapReadyAtMs = android.os.SystemClock.elapsedRealtime()
                }
            }

            override fun onRenderedFirstFrame() {
                if (zapPreparedAtMs == 0L) return
                val now = android.os.SystemClock.elapsedRealtime()
                val readyAfter = if (zapReadyAtMs > 0L) zapReadyAtMs - zapPreparedAtMs else -1L
                System.err.println(
                    "[IPTV-Zap] first frame ${now - zapPreparedAtMs} ms after prepare " +
                        "(ready after $readyAfter ms) mime=${exoPlayer.videoFormat?.sampleMimeType} " +
                        "size=${exoPlayer.videoFormat?.width}x${exoPlayer.videoFormat?.height}"
                )
                zapPreparedAtMs = 0L
                zapReadyAtMs = 0L
            }
        }
        exoPlayer.addListener(timing)
        onDispose { exoPlayer.removeListener(timing) }
    }
    var playbackDiagnostic by remember { mutableStateOf<PlaybackDiagnostic?>(null) }

    LaunchedEffect(playingChannel?.id, playbackDiagnostic?.title, playbackDiagnostic?.channel?.id) {
        val resolvedChannel = playingChannel ?: return@LaunchedEffect
        val diagnostic = playbackDiagnostic ?: return@LaunchedEffect
        if (diagnostic.channel == null && diagnostic.severity != PlaybackDiagnosticSeverity.Error) {
            playbackDiagnostic = diagnostic.copy(
                detail = resolvedChannel.name,
                channel = resolvedChannel,
            )
        }
    }

    fun prepareStream(
        stream: String,
        isHls: Boolean,
        headers: Map<String, String>,
        resetRetry: Boolean,
        initialPositionMs: Long = 0L,
        drmInfo: com.arflix.tv.data.model.DrmInfo? = null,
        forcePrepare: Boolean = false,
    ) {
        val mergedHeaders = com.arflix.tv.network.mergeRequestHeaders(baseRequestHeaders, headers.safePlaybackHeaders())
        iptvDataSourceFactory.setDefaultRequestProperties(mergedHeaders)

        if (!forcePrepare &&
            stream == lastPreparedStreamUrl &&
            isHls == lastPreparedIsHls &&
            headers == lastPreparedHeaders &&
            drmInfo == lastPreparedDrmInfo &&
            (playingCatchupProgram == null || catchupUrlAnchorOffsetMs == lastPreparedCatchupOffsetMs)
        ) {
            return
        }

        playerIsBuffering = true
        zapPreparedAtMs = android.os.SystemClock.elapsedRealtime()
        zapReadyAtMs = 0L
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        val mediaItem = MediaItem.Builder()
            .setUri(stream)
            .setMediaId(playingChannelId.orEmpty())
            .apply {
                if (isHls) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                } else if (looksLikeMpegTsUrl(stream)) {
                    setMimeType(MimeTypes.VIDEO_MP2T)
                }
                if (playingCatchupProgram == null) {
                    setLiveConfiguration(
                        MediaItem.LiveConfiguration.Builder()
                            .setMinPlaybackSpeed(1.0f).setMaxPlaybackSpeed(1.0f)
                            .setTargetOffsetMs(8_000).build()
                    )
                }
                // DRM configuration from #KODIPROP directives
                drmInfo?.let { drm ->
                    val schemeUuid = com.arflix.tv.util.ClearKeyUtil.drmSchemeToUuid(drm.scheme)
                    val drmBuilder = MediaItem.DrmConfiguration.Builder(schemeUuid)
                    if (drm.scheme == "clearkey" && !drm.licenseUrl.isNullOrBlank()) {
                        // ClearKey: build inline JWKS data URI from kid:key hex pair
                        com.arflix.tv.util.ClearKeyUtil.buildClearKeyLicenseUri(drm.licenseUrl)
                            ?.let { dataUri -> drmBuilder.setLicenseUri(dataUri) }
                    } else if (!drm.licenseUrl.isNullOrBlank()) {
                        // Widevine / PlayReady: strip Kodi pipe syntax, use clean URL
                        drmBuilder.setLicenseUri(drm.licenseUrl.substringBefore("|"))
                    }
                    setDrmConfiguration(drmBuilder.build())
                }
            }
            .build()
        if (initialPositionMs > 0L) {
            exoPlayer.setMediaItem(mediaItem, initialPositionMs)
        } else {
            exoPlayer.setMediaItem(mediaItem)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        exoPlayer.play()
        lastPreparedStreamUrl = stream
        lastPreparedIsHls = isHls
        lastPreparedHeaders = headers
        lastPreparedDrmInfo = drmInfo
        lastPreparedCatchupOffsetMs = if (playingCatchupProgram != null) catchupUrlAnchorOffsetMs else -1L
        liveBufferRecoveryInFlight = false
        liveBufferRecoveryFailed = false
        if (resetRetry) playerRetryCount = 0
        if (resetRetry) {
            playbackDiagnostic = PlaybackDiagnostic(
                title = if (playingCatchupProgram != null && initialPositionMs > 0L) context.getString(R.string.live_diag_seeking_catchup) else context.getString(R.string.live_diag_starting_stream),
                detail = playingChannel?.name ?: context.getString(R.string.live_diag_preparing_source),
                severity = PlaybackDiagnosticSeverity.Info,
                channel = playingChannel,
            )
        }
        System.err.println(
            "[IPTV-Catchup] prepare catchup=${playingCatchupProgram != null} " +
                "anchor=$catchupUrlAnchorOffsetMs inSegment=$initialPositionMs " +
                "target=$catchupPlaybackOffsetMs url=${redactPlaybackUrl(stream)}"
        )
    }

    fun reloadCurrentLiveStream() {
        val channelId = playingChannelId ?: return
        val channel = playingChannel?.source ?: return
        playerIsBuffering = true
        liveBufferRecoveryFailed = false
        playbackDiagnostic = PlaybackDiagnostic(
            title = context.getString(R.string.live_diag_retrying_source),
            detail = context.getString(R.string.live_diag_preparing_source),
            severity = PlaybackDiagnosticSeverity.Info,
            channel = playingChannel,
        )
        coroutineScope.launch {
            val reloadProgram = playingCatchupProgram
                ?.shiftedForCatchup(catchupUrlAnchorOffsetMs)
            val target = runCatching {
                viewModel.resolvePlayableStreamUrl(
                    channel = channel,
                    program = reloadProgram,
                    forceRefresh = true,
                )
            }.getOrElse { error ->
                playerIsBuffering = false
                liveBufferRecoveryInFlight = false
                playbackDiagnostic = PlaybackDiagnostic(
                    title = context.getString(R.string.live_diag_playback_failed),
                    detail = error.message ?: context.getString(R.string.live_diag_preparing_source),
                    severity = PlaybackDiagnosticSeverity.Error,
                )
                return@launch
            }
            if (playingChannelId != channelId) return@launch
            prepareStream(
                stream = target.url,
                isHls = target.isHls,
                headers = channel.requestHeaders,
                resetRetry = true,
                initialPositionMs = if (playingCatchupProgram != null) {
                    channel.catchupInSegmentSeekOffset(catchupPlaybackOffsetMs)
                } else {
                    0L
                },
                drmInfo = channel.drmInfo,
                forcePrepare = true,
            )
        }
    }

    LaunchedEffect(exoPlayer, playingChannelId, playingCatchupProgram, lastPreparedStreamUrl) {
        if (playingCatchupProgram != null) return@LaunchedEffect
        var lastPositionMs = exoPlayer.currentPosition
        while (true) {
            delay(1_000L)
            if (playingChannelId == null || lastPreparedStreamUrl == null) continue

            val currentPositionMs = exoPlayer.currentPosition
            val positionAdvanced = currentPositionMs > lastPositionMs + 1_000L
            lastPositionMs = currentPositionMs
            val stalled = exoPlayer.playbackState == Player.STATE_BUFFERING &&
                !exoPlayer.isPlaying &&
                !positionAdvanced

            if (!stalled) {
                liveBufferStalledSinceMs = 0L
                continue
            }

            val now = android.os.SystemClock.elapsedRealtime()
            if (liveBufferStalledSinceMs == 0L) {
                liveBufferStalledSinceMs = now
                continue
            }
            if (liveBufferRecoveryInFlight || now - liveBufferStalledSinceMs < LiveBufferRecoveryTimeoutMs) continue

            liveBufferStalledSinceMs = now
            if (liveBufferRecoveryAttempt >= LiveBufferRecoveryMaxAttempts) {
                liveBufferRecoveryFailed = true
                playerIsBuffering = false
                playbackDiagnostic = PlaybackDiagnostic(
                    title = context.getString(R.string.live_diag_playback_failed),
                    detail = context.getString(R.string.live_diag_preparing_source),
                    severity = PlaybackDiagnosticSeverity.Error,
                    channel = playingChannel,
                )
                continue
            }

            liveBufferRecoveryAttempt += 1
            liveBufferRecoveryInFlight = true
            reloadCurrentLiveStream()
        }
    }

    // Frozen picture with running audio: playback stays READY, so the buffer watchdog above never
    // fires, but the video decoder stopped delivering frames. Reloading the stream is what the
    // user otherwise does by zapping away and back.
    LaunchedEffect(exoPlayer, playingChannelId, playingCatchupProgram, lastPreparedStreamUrl) {
        if (playingCatchupProgram != null) return@LaunchedEffect
        var counters: androidx.media3.exoplayer.DecoderCounters? = null
        var lastRendered = -1
        var lastProgressAtMs = android.os.SystemClock.elapsedRealtime()
        var recoveries = 0
        while (true) {
            delay(1_000L)
            val now = android.os.SystemClock.elapsedRealtime()
            val videoFormat = exoPlayer.videoFormat
            // Streams that are a still cover image (radio) legitimately render very few frames.
            val moving = videoFormat != null &&
                (videoFormat.frameRate == Format.NO_VALUE.toFloat() || videoFormat.frameRate >= 5f)
            val current = exoPlayer.videoDecoderCounters
            if (playingChannelId == null || lastPreparedStreamUrl == null || !exoPlayer.isPlaying ||
                exoPlayer.audioFormat == null || !moving || current == null
            ) {
                counters = null
                lastRendered = -1
                lastProgressAtMs = now
                continue
            }
            current.ensureUpdated()
            if (current !== counters || current.renderedOutputBufferCount != lastRendered) {
                counters = current
                lastRendered = current.renderedOutputBufferCount
                lastProgressAtMs = now
                continue
            }
            if (now - lastProgressAtMs < LiveVideoFreezeTimeoutMs || liveBufferRecoveryInFlight) continue
            lastProgressAtMs = now
            if (recoveries >= LiveVideoFreezeMaxRecoveries) continue
            recoveries += 1
            System.err.println(
                "[IPTV] Video frozen while audio plays rendered=$lastRendered " +
                    "dropped=${current.droppedBufferCount} skipped=${current.skippedOutputBufferCount} " +
                    "mime=${videoFormat?.sampleMimeType} size=${videoFormat?.width}x${videoFormat?.height} " +
                    "recovery=$recoveries"
            )
            liveBufferRecoveryInFlight = true
            reloadCurrentLiveStream()
        }
    }

    fun toggleCatchupPlayback() {
        if (playingCatchupProgram == null) return
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            playerPlayWhenReady = false
            System.err.println("[IPTV-Catchup] pause position=${exoPlayer.currentPosition}")
        } else {
            exoPlayer.playWhenReady = true
            exoPlayer.play()
            playerPlayWhenReady = true
            System.err.println("[IPTV-Catchup] play position=${exoPlayer.currentPosition}")
        }
        hudPokeSignal++
    }

    fun seekCatchupBy(deltaMs: Long) {
        val program = playingCatchupProgram ?: return
        val duration = (program.endUtcMillis - program.startUtcMillis).coerceAtLeast(0L)
            .takeIf { it > 0L }
            ?: playerDurationMs
        val wasPlayRequested = exoPlayer.playWhenReady
        val maxPosition = if (duration > 1_000L) duration - 1_000L else duration
        val current = (catchupUrlAnchorOffsetMs + exoPlayer.currentPosition.coerceAtLeast(0L))
            .let { if (maxPosition > 0L) it.coerceAtMost(maxPosition) else it }
        val target = (current + deltaMs)
            .coerceAtLeast(0L)
            .let { if (maxPosition > 0L) it.coerceAtMost(maxPosition) else it }
        if (target == catchupPlaybackOffsetMs) {
            hudPokeSignal++
            return
        }
        val source = playingChannel?.source
        val targetAnchor = source?.catchupUrlAnchorOffset(target) ?: 0L
        val targetInSegment = source?.catchupInSegmentSeekOffset(target) ?: target
        val sameAnchor = targetAnchor == catchupUrlAnchorOffsetMs
        catchupPlaybackOffsetMs = target
        playerPositionMs = target
        exoPlayer.playWhenReady = true
        if (sameAnchor) {
            exoPlayer.seekTo(targetInSegment)
        }
        exoPlayer.play()
        playerPlayWhenReady = true
        System.err.println(
            "[IPTV-Catchup] seek delta=$deltaMs current=$current target=$target duration=$duration " +
                "wasPlayRequested=$wasPlayRequested state=${exoPlayer.playbackState} " +
                "anchor=$catchupUrlAnchorOffsetMs targetAnchor=$targetAnchor " +
                "inSegment=$targetInSegment sameAnchor=$sameAnchor exo=${exoPlayer.currentPosition}"
        )
        hudPokeSignal++
    }

    fun seekToPosition(targetMs: Long) {
        if (playingCatchupProgram != null) {
            val delta = targetMs - playerPositionMs
            seekCatchupBy(delta)
        } else {
            val currentNow = currentNowNext?.now
            val ch = playingChannel
            val currentElapsed = if (currentNow != null && currentNow.startUtcMillis > 0L) {
                (System.currentTimeMillis() - currentNow.startUtcMillis).coerceAtLeast(0L)
            } else {
                playerPositionMs
            }
            val boundedTarget = targetMs.coerceIn(0L, currentElapsed)
            if (boundedTarget >= currentElapsed) {
                hudPokeSignal++
                return
            }
            if (ch != null && currentNow != null && ch.supportsCatchupHistory()) {
                System.err.println("[IPTV-Catchup] auto-switch catchup program=${currentNow.title} targetMs=$boundedTarget")
                playingCatchupProgram = currentNow
                catchupPlaybackOffsetMs = boundedTarget
                playerPositionMs = boundedTarget
                lastPreparedStreamUrl = null
                playerIsBuffering = true
                hudPokeSignal++
            } else {
                val currentExo = exoPlayer.currentPosition
                val maxExo = exoPlayer.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 60_000L
                val delta = boundedTarget - currentElapsed
                val newExo = (currentExo + delta).coerceIn(0L, maxExo)
                exoPlayer.seekTo(newExo)
                hudPokeSignal++
            }
        }
    }

    fun returnCatchupToLive() {
        if (playingCatchupProgram == null) return
        System.err.println("[IPTV-Catchup] return-live channel=${playingChannelId.orEmpty()}")
        playingCatchupProgram = null
        catchupPlaybackOffsetMs = 0L
        fullscreenGuideOpen = false
        lastPreparedStreamUrl = null
        playerIsBuffering = true
        exoPlayer.play()
        hudPokeSignal++
    }

    // When the selected channel changes, swap media item.
    val currentStreamUrl = remember(playingChannel, playingCatchupProgram, catchupUrlAnchorOffsetMs) {
        val ch = playingChannel ?: return@remember initialStreamUrl
        val pr = playingCatchupProgram
        if (pr != null) {
            viewModel.iptvRepository.getCatchupUrl(ch.source, pr.shiftedForCatchup(catchupUrlAnchorOffsetMs))
        } else {
            ch.streamUrl
        }
    }
    val openFullScreenPlayer = remember(playingChannelId, currentStreamUrl) {
        {
            if (playingChannelId != null || currentStreamUrl != null) {
                isFullScreen = true
                hudPokeSignal++
            }
        }
    }
    LaunchedEffect(
        currentStreamUrl,
        playingCatchupProgram,
        catchupUrlAnchorOffsetMs,
        playingChannel?.id,
        playingChannel?.source?.requestHeaders,
        playingChannel?.source?.drmInfo,
        state.snapshot.loadedAt,
    ) {
        val rawStream = currentStreamUrl ?: return@LaunchedEffect
        val sourceChannel = playingChannel?.source
        val streamProgram = playingCatchupProgram?.shiftedForCatchup(catchupUrlAnchorOffsetMs)
        val target = runCatching {
            if (sourceChannel != null) {
                viewModel.resolvePlayableStreamUrl(sourceChannel, streamProgram, catchupAttempt = 0)
            } else {
                IptvPlaybackTarget(rawStream)
            }
        }.getOrElse { error ->
            playbackDiagnostic = PlaybackDiagnostic(
                title = if (playingCatchupProgram != null) context.getString(R.string.live_diag_catchup_unavailable) else context.getString(R.string.live_diag_playback_failed),
                detail = error.message ?: context.getString(R.string.live_diag_no_playable_stream),
                severity = PlaybackDiagnosticSeverity.Error,
            )
            System.err.println(
                "[IPTV] Failed to resolve playable stream catchup=${playingCatchupProgram != null} " +
                    "channel=${sourceChannel?.id.orEmpty()} reason=${error.message}"
            )
            return@LaunchedEffect
        }
        val headers = sourceChannel?.requestHeaders.orEmpty()
        val initialSeekMs = if (playingCatchupProgram != null) catchupInSegmentSeekMs else 0L

        prepareStream(
            stream = target.url,
            isHls = target.isHls,
            headers = headers,
            resetRetry = true,
            initialPositionMs = initialSeekMs,
            drmInfo = playingChannel?.source?.drmInfo,
        )
        // Persist "recent" as soon as playback starts.
        playingChannelId?.let { id ->
            val set = LinkedHashSet(recents.value)
            set.remove(id); set.add(id)
            while (set.size > 40) set.remove(set.first())
            recents.value = set
            viewModel.rememberTvSession(
                lastChannelId = id,
                lastGroupName = selectedCategoryId,
                lastFocusedZone = "GUIDE",
                markOpened = true,
            )
        }
    }

    DisposableEffect(
        exoPlayer,
        lastPreparedStreamUrl,
        lastPreparedIsHls,
        lastPreparedHeaders,
        playingChannel?.id,
        playingCatchupProgram,
        catchupPlaybackOffsetMs
    ) {
        val liveWindowRecovery = LiveWindowRecovery(android.os.SystemClock::elapsedRealtime)
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                playerIsBuffering = (playbackState == Player.STATE_BUFFERING)
                if (playbackState == Player.STATE_READY) {
                    playerRetryCount = 0
                    playbackDiagnostic = null
                    playerIsBuffering = false
                    liveBufferRecoveryAttempt = 0
                    liveBufferRecoveryInFlight = false
                    liveBufferStalledSinceMs = 0L
                } else if (playbackState == Player.STATE_ENDED && playingCatchupProgram == null) {
                    val endedChannelId = playingChannel?.id ?: return
                    val endedChannel = playingChannel.source
                    val endedHeaders = endedChannel.requestHeaders
                    playerIsBuffering = true
                    coroutineScope.launch {
                        var resolveAttempt = 0
                        while (playingChannelId == endedChannelId && playingCatchupProgram == null) {
                            resolveAttempt++
                            val retryTarget = runCatching {
                                viewModel.resolvePlayableStreamUrl(
                                    channel = endedChannel,
                                    program = null,
                                    forceRefresh = true,
                                )
                            }.getOrNull()
                            if (retryTarget != null) {
                                prepareStream(
                                    stream = retryTarget.url,
                                    isHls = retryTarget.isHls,
                                    headers = endedHeaders,
                                    resetRetry = false,
                                    drmInfo = endedChannel.drmInfo,
                                    forcePrepare = true,
                                )
                                return@launch
                            }
                            playbackDiagnostic = PlaybackDiagnostic(
                                title = context.getString(R.string.live_diag_retrying_source),
                                detail = context.getString(
                                    R.string.live_diag_attempt_preparing,
                                    resolveAttempt,
                                    context.getString(R.string.live_diag_preparing_source),
                                ),
                                severity = PlaybackDiagnosticSeverity.Warning,
                            )
                            delay(10_000L)
                        }
                    }
                }
            }

            override fun onIsLoadingChanged(isLoading: Boolean) {
                if (exoPlayer.playbackState == Player.STATE_BUFFERING || (isLoading && !exoPlayer.isPlaying)) {
                    playerIsBuffering = true
                } else if (exoPlayer.playbackState == Player.STATE_READY) {
                    playerIsBuffering = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                playerIsBuffering = false
                liveBufferRecoveryInFlight = false
                liveBufferStalledSinceMs = 0L
                val prepared = lastPreparedStreamUrl ?: return
                if (
                    error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW &&
                    liveWindowRecovery.claim(isCatchup = playingCatchupProgram != null)
                ) {
                    playbackDiagnostic = null
                    playerIsBuffering = true
                    exoPlayer.seekToDefaultPosition()
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                    System.err.println("[IPTV] Recovered expired live window at default live position")
                    return
                }
                val preparedIsHls = lastPreparedIsHls
                val nextAttempt = playerRetryCount + 1
                playerRetryCount = nextAttempt
                val retryChannel = playingChannel?.source
                val retryProgram = playingCatchupProgram
                val retryStreamProgram = retryProgram?.shiftedForCatchup(catchupUrlAnchorOffsetMs)
                val catchupCandidateCount = if (retryChannel != null && retryProgram != null) {
                    viewModel.iptvRepository.getCatchupUrlCandidates(
                        retryChannel,
                        retryStreamProgram ?: retryProgram
                    ).size
                } else {
                    0
                }
                val maxRetryCount = if (retryProgram != null) {
                    (catchupCandidateCount - 1).coerceAtLeast(0).coerceAtMost(2)
                } else {
                    3
                }
                if (nextAttempt > maxRetryCount && retryProgram != null) {
                    playbackDiagnostic = PlaybackDiagnostic(
                        title = context.getString(R.string.live_diag_playback_failed),
                        detail = "${error.errorCodeName}: ${classifyPlaybackError(error)}",
                        severity = PlaybackDiagnosticSeverity.Error,
                    )
                    System.err.println(
                        "[IPTV] Live playback failed after retries code=${error.errorCode} " +
                            "name=${error.errorCodeName} status=${httpResponseCode(error) ?: "-"} " +
                            "attempts=$maxRetryCount candidates=$catchupCandidateCount " +
                            "url=${redactPlaybackUrl(prepared)}"
                    )
                    return
                }
                if (retryProgram == null) {
                    playerIsBuffering = true
                }
                val retryHeaders = retryChannel?.requestHeaders ?: lastPreparedHeaders
                coroutineScope.launch {
                    val retryDelayMs = if (retryProgram == null && nextAttempt > maxRetryCount) {
                        10_000L
                    } else {
                        350L * nextAttempt
                    }
                    delay(retryDelayMs)
                    var retryTarget: IptvPlaybackTarget? = null
                    while (retryTarget == null &&
                        playingChannelId == playingChannel?.id &&
                        playingCatchupProgram == retryProgram
                    ) {
                        retryTarget = runCatching {
                            if (retryChannel != null) {
                                viewModel.resolvePlayableStreamUrl(
                                    channel = retryChannel,
                                    program = retryStreamProgram ?: retryProgram,
                                    forceRefresh = true,
                                    catchupAttempt = if (retryProgram != null) nextAttempt else 0
                                )
                            } else {
                                IptvPlaybackTarget(prepared, preparedIsHls)
                            }
                        }.getOrNull()
                        if (retryTarget == null) {
                            playbackDiagnostic = PlaybackDiagnostic(
                                title = context.getString(R.string.live_diag_retrying_source),
                                detail = context.getString(
                                    R.string.live_diag_attempt_preparing,
                                    nextAttempt,
                                    context.getString(R.string.live_diag_preparing_source),
                                ),
                                severity = PlaybackDiagnosticSeverity.Warning,
                            )
                            if (retryProgram != null) return@launch
                            delay(10_000L)
                        }
                    }
                    val resolvedTarget = retryTarget ?: return@launch
                    System.err.println(
                        "[IPTV] Retrying live playback attempt=$nextAttempt " +
                            "code=${error.errorCodeName} status=${httpResponseCode(error) ?: "-"} " +
                            "candidates=$catchupCandidateCount url=${redactPlaybackUrl(resolvedTarget.url)}"
                    )
                    playbackDiagnostic = PlaybackDiagnostic(
                        title = context.getString(R.string.live_diag_retrying_source),
                        detail = if (nextAttempt <= maxRetryCount) {
                            context.getString(
                                R.string.live_diag_attempt_after_error,
                                nextAttempt,
                                maxRetryCount,
                                context.getString(classifyPlaybackErrorRes(error)),
                            )
                        } else {
                            context.getString(
                                R.string.live_diag_attempt_after_error_unbounded,
                                nextAttempt,
                                context.getString(classifyPlaybackErrorRes(error)),
                            )
                        },
                        severity = PlaybackDiagnosticSeverity.Warning,
                    )
                    prepareStream(
                        stream = resolvedTarget.url,
                        isHls = resolvedTarget.isHls,
                        headers = retryHeaders,
                        resetRetry = false,
                        initialPositionMs = retryChannel?.catchupInSegmentSeekOffset(catchupPlaybackOffsetMs) ?: 0L,
                        drmInfo = retryChannel?.drmInfo,
                        forcePrepare = true,
                    )
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // Default IPTV entry is the playlist/category rail, focused on Search.
    LaunchedEffect(visibleEnrichedState.value !== EnrichedChannels.Empty) {
        if (!isTouchDevice && visibleEnrichedState.value !== EnrichedChannels.Empty) {
            focusPlaylistSearch()
        }
    }

    LaunchedEffect(state.isConfigured, visibleEnrichedState.value) {
        if (!isTouchDevice && !state.isConfigured && visibleEnrichedState.value === EnrichedChannels.Empty) {
            delay(100L)
            runCatching { emptyStateButtonFocus.requestFocus() }
        }
    }

    LiveTvBackHandlers(
        searchOpen = searchOpen,
        variantPickerOpen = variantPickerChannel != null,
        isFullScreen = isFullScreen,
        fullscreenGuideOpen = fullscreenGuideOpen,
        fullscreenSettingsOpen = fullscreenSettingsOpen,
        onCloseSearch = { searchOpen = false },
        onCloseVariantPicker = { variantPickerChannel = null },
        onCloseGuide = { fullscreenGuideOpen = false },
        onFullscreenBack = {
            if (playingCatchupProgram != null) {
                returnCatchupToLive()
            } else {
                exitFullScreenPlayback()
            }
        },
        onCloseSettings = {
            fullscreenSettingsOpen = false
            hudPokeSignal++
        },
        onRegularBack = {
        if (useClassicLayout && !isTouchDevice) {
            when (focusZone) {
                LiveTvFocusZone.EPG -> focusChannelList(focusedChannelId ?: playingChannelId ?: guideDisplayChannels.firstOrNull()?.id)
                LiveTvFocusZone.CHANNEL_LIST -> focusClassicCategoryRail()
                LiveTvFocusZone.PROVIDER_SWITCHER,
                LiveTvFocusZone.CATEGORY_LIST -> {
                    topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                        .coerceIn(0, maxTopBarIndex)
                    focusZone = LiveTvFocusZone.TOPBAR
                }
                LiveTvFocusZone.TOPBAR -> onBack()
            }
        } else if (!useTouchRail && focusZone != LiveTvFocusZone.TOPBAR) {
            topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                .coerceIn(0, maxTopBarIndex)
            focusZone = LiveTvFocusZone.TOPBAR
        } else {
            onBack()
        }
        },
    )

    val channelNumberExactName = remember(channelNumberBuffer, visibleChannels, preferences.showChannelNumbers) {
        visibleChannels.firstOrNull { typedNumberOf(it) == channelNumberBuffer }?.name
    }
    val channelNumberMatchCount = remember(channelNumberBuffer, visibleChannels, preferences.showChannelNumbers) {
        if (channelNumberBuffer.isBlank()) {
            0
        } else {
            visibleChannels.count { typedNumberOf(it).startsWith(channelNumberBuffer) }
        }
    }

    // The screen body is a separate composable lambda so it compiles to its own method; one
    // monolithic method exceeds ART's compiler instruction limit and stays interpreted.
    val liveTvContent: @Composable () -> Unit = {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiveColors.Bg)
            .liveReorderKeys(reorderState) { delta ->
                when (val moved = reorderState.target) {
                    is LiveReorderTarget.Category ->
                        if (delta < 0) viewModel.moveGroupUp(moved.playlistId, moved.groupName)
                        else viewModel.moveGroupDown(moved.playlistId, moved.groupName)
                    is LiveReorderTarget.Channel -> {
                        val ids = filteredChannels.map { it.id }
                        if (delta < 0) viewModel.moveChannelUp(moved.channelId, ids)
                        else viewModel.moveChannelDown(moved.channelId, ids)
                    }
                    null -> Unit
                }
            }
            .then(
                if (!isTouchDevice) {
                    Modifier.onPreviewKeyEvent { event ->
                        if (!searchOpen && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                            digitForTvKeyCode(event.nativeKeyEvent.keyCode)?.let { digit ->
                                return@onPreviewKeyEvent handleChannelNumberDigit(digit)
                            }
                        }
                        if (searchOpen || isFullScreen || event.type != KeyEventType.KeyDown) {
                            return@onPreviewKeyEvent false
                        }
                        noteGuideUserNavigation()
                        when (focusZone) {
                            LiveTvFocusZone.TOPBAR -> {
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        if (topBarFocusIndex > 0) {
                                            topBarFocusIndex = (topBarFocusIndex - 1).coerceIn(0, maxTopBarIndex)
                                        }
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        if (topBarFocusIndex < maxTopBarIndex) {
                                            topBarFocusIndex = (topBarFocusIndex + 1).coerceIn(0, maxTopBarIndex)
                                        }
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        if (!state.isConfigured && state.snapshot.channels.isEmpty()) {
                                            focusZone = LiveTvFocusZone.CATEGORY_LIST
                                            runCatching { emptyStateButtonFocus.requestFocus() }
                                        } else if (useClassicLayout) {
                                            if (returnToSearchFromTopBar) {
                                                returnToSearchFromTopBar = false
                                                skipNextSidebarClaim = true
                                                focusPlaylistSearch()
                                            } else if (providerFilters.size > 1) {
                                                focusProviderSwitcher()
                                            } else {
                                                focusClassicCategoryRail()
                                            }
                                        } else {
                                            focusPlaylistSearch()
                                            focusSelectedCategorySignal += 1
                                        }
                                        true
                                    }
                                    Key.DirectionCenter, Key.Enter -> {
                                        if (hasProfile && topBarFocusIndex == 0) {
                                            onSwitchProfile()
                                        } else {
                                            when (topBarFocusedItem(topBarFocusIndex, hasProfile, hasOfflineDownloads)) {
                                                SidebarItem.SEARCH -> onNavigateToSearch()
                                                SidebarItem.HOME -> onNavigateToHome()
                                                SidebarItem.WATCHLIST -> onNavigateToWatchlist()
                                                SidebarItem.OFFLINE -> onNavigateToOffline()
                                                SidebarItem.TV -> Unit
                                                SidebarItem.SETTINGS -> onNavigateToSettings()
                                                null -> Unit
                                            }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            LiveTvFocusZone.PROVIDER_SWITCHER -> if (useClassicLayout) {
                                when (event.key) {
                                    Key.DirectionUp -> {
                                        topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                                            .coerceIn(0, maxTopBarIndex)
                                        focusZone = LiveTvFocusZone.TOPBAR
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        focusClassicCategoryRail()
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                            LiveTvFocusZone.CATEGORY_LIST -> if (useClassicLayout) {
                                when (event.key) {
                                    Key.Back, Key.Escape -> {
                                        topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                                            .coerceIn(0, maxTopBarIndex)
                                        focusZone = LiveTvFocusZone.TOPBAR
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                            LiveTvFocusZone.CHANNEL_LIST -> if (useClassicLayout) {
                                when (event.key) {
                                    // The focused row moves the focus itself: going through screen state on every
                                    // key press recomposed the whole screen and made held scrolling stutter.
                                    Key.DirectionUp -> if (classicGridHasFocus) false else {
                                        val anchorId = focusedChannelId ?: selectedDisplayChannelId ?: playingChannelId
                                        val anchorIndex = guideDisplayChannels.indexOfFirst { it.id == anchorId }
                                            .takeIf { it >= 0 }
                                            ?: 0
                                        val targetIndex = anchorIndex - 1
                                        if (targetIndex >= 0) {
                                            focusChannelList(guideDisplayChannels[targetIndex].id)
                                        } else if (normalizedGuideStart > 0) {
                                            // More channels exist before this window: load them instead of leaving the list.
                                            requestGuideWindowBefore()
                                        }
                                        // First channel of the category: stay. Hoch used to jump into the
                                        // category sidebar here; Left/Back still goes there on purpose.
                                        true
                                    }
                                    Key.DirectionDown -> if (classicGridHasFocus) false else {
                                        val anchorId = focusedChannelId ?: selectedDisplayChannelId ?: playingChannelId
                                        val anchorIndex = guideDisplayChannels.indexOfFirst { it.id == anchorId }
                                            .takeIf { it >= 0 }
                                            ?: 0
                                        val targetIndex = anchorIndex + 1
                                        if (targetIndex < guideDisplayChannels.size) {
                                            focusChannelList(guideDisplayChannels[targetIndex].id)
                                        } else {
                                            requestGuideWindowAfter()
                                        }
                                        true
                                    }
                                    Key.DirectionLeft, Key.Back, Key.Escape -> {
                                        focusClassicCategoryRail()
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                            LiveTvFocusZone.EPG -> false
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        val fsProgress by animateFloatAsState(
            targetValue = if (isFullScreen) 1f else 0f,
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            label = "tv-fullscreen-progress",
        )

        // Content area starts below the translucent top bar so it doesn't get
        // overwritten.
        if (isFullScreen) {
            // Full-screen playback only — no grid rendered so the single
            // PlayerView owns ExoPlayer.
        } else if (!state.isConfigured && state.snapshot.channels.isEmpty()) {
            EmptyStatePane(
                message = stringResource(R.string.live_empty_no_playlist),
                actionLabel = stringResource(R.string.live_btn_open_settings),
                onAction = onNavigateToIptvSettings ?: onNavigateToSettings,
                isFocused = !topBarZoneActive,
                focusRequester = emptyStateButtonFocus,
                onMoveUp = {
                    focusZone = LiveTvFocusZone.TOPBAR
                    topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads).coerceIn(0, maxTopBarIndex)
                }
            )
        } else {
            // Content starts right under the pill row — 52 dp puts the first
            // row/search field 4 dp below the pills. The remaining top-bar
            // gradient tail is transparent enough to vanish over our near-
            // black Bg so the two regions read as one surface.
            // Content sits under the top bar (82dp tall with a dark-to-
            // transparent gradient). Starting at 0dp lets the grid/sidebar
            // background bleed up into the transparent tail of the gradient
            // so the two regions read as one surface instead of a hovering
            // chip row. The content itself gets an internal top padding so
            // nothing important renders under the opaque chips.
            if (useTouchRail) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = contentTopPadding),
                ) {
                    MiniPlayerRow(
                        exoPlayer = exoPlayer,
                        channel = playingDisplayChannel,
                        clockTickMillis = guideClockMillis,
                        nowNext = currentNowNext,
                        onFavoriteToggle = { viewModel.toggleFavoriteChannel(it) },
                        favoriteSet = favSet,
                        onFullscreenClick = openFullScreenPlayer,
                        variantCount = playingChannel?.let { variantCountFor(it, variantGroups) } ?: 1,
                        onOpenVariants = playingChannel?.let { channel -> { openVariantPicker(channel) } },
                        compact = compactTouchLayout,
                        landscapeCompact = landscapeCompactMiniPlayer,
                        tabletLandscape = tabletLandscapeMiniPlayer,
                        isBuffering = playerIsBuffering,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TouchCategoryRail(
                        tree = displayTree,
                        selectedId = selectedCategoryId,
                        onSelect = { id ->
                            noteGuideUserNavigation()
                            selectedCategoryId = id
                        },
                        onOpenSearch = { searchOpen = true },
                        onHideCategory = { playlistId, groupName ->
                            noteGuideUserNavigation()
                            selectedCategoryId = "all"
                            viewModel.toggleHiddenGroup(playlistId, groupName)
                        },
                        onUnhideCategory = { playlistId, groupName ->
                            noteGuideUserNavigation()
                            viewModel.toggleHiddenGroup(playlistId, groupName)
                        },
                        onMoveCategoryUp = { playlistId, groupName -> viewModel.moveGroupUp(playlistId, groupName) },
                        onMoveCategoryToTop = { playlistId, groupName -> viewModel.moveGroupToTop(playlistId, groupName) },
                        onMoveCategoryDown = { playlistId, groupName -> viewModel.moveGroupDown(playlistId, groupName) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    EpgGrid(
                        channels = guideDisplayChannels,
                        channelWindowOffset = normalizedGuideStart,
                        totalChannelCount = selectedCategoryTotalCount,
                        clockTickMillis = guideClockMillis,
                        nowNext = effectiveGuideNowNext,
                        epgLoadingChannelIds = state.epgLoadingChannelIds,
                        epgAttemptedChannelIds = state.epgAttemptedChannelIds,
                        isGuideBackfillLoading = false,
                        hasGuideSource = state.hasPotentialGuideSource,
                        selectedChannelId = selectedDisplayChannelId,
                        playingChannelId = playingDisplayChannelId,
                        focusSelectedChannelSignal = focusSelectedChannelSignal,
                        focusEpgSignal = focusEpgSignal,
                        focusMode = if (focusZone == LiveTvFocusZone.EPG) EpgGridFocusMode.Epg else EpgGridFocusMode.ChannelList,
                        scrollResetKey = "$selectedProviderId|$selectedCategoryId|$filteredChannelsWindowKey|$normalizedGuideStart",
                        compact = compactTouchLayout,
                        gridFocused = focusZone == LiveTvFocusZone.EPG,
                        onChannelSelect = { channel, _ ->
                            focusZone = LiveTvFocusZone.CHANNEL_LIST
                            selectChannel(channel)
                        },
                        onProgramSelect = { channel, program -> playProgramInMini(channel, program) },
                        onChannelFocused = { channel -> commitFocusedChannel(channel) },
                        onChannelFavoriteToggle = { viewModel.toggleFavoriteChannel(it) },
                        favorites = favSet,
                        variantCountFor = { channel -> variantCountFor(channel, variantGroups) },
                        onOpenVariants = { channel -> openVariantPicker(channel) },
                        onChannelMenu = { channel -> channelMenuTarget = channel },
                        onMoveLeftFromChannels = { focusPlaylistSearch() },
                        onEnterEpg = { channel -> focusEpg(channel.id) },
                        onExitEpg = { channel -> focusChannelList(channel?.id ?: focusedChannelId ?: playingChannelId) },
                        onRequestPreviousChannels = ::requestGuideWindowBefore,
                        onRequestNextChannels = ::requestGuideWindowAfter,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )
                }
            } else if (useClassicLayout) {
                LiveTvClassicLayout(
                    providerFilters = providerFilters,
                    selectedProviderId = selectedProviderId,
                    isTouchDevice = isTouchDevice,
                    providerFocus = providerFocus,
                    onSelectProvider = { id ->
                        noteGuideUserNavigation()
                        selectedProviderId = id
                        selectedCategoryId = "all"
                        focusedChannelId = null
                        epgPrefetchAnchorId = null
                    },
                    onMoveProviderUp = {
                        if (!isTouchDevice) {
                            topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                                .coerceIn(0, maxTopBarIndex)
                            focusZone = LiveTvFocusZone.TOPBAR
                        }
                    },
                    onMoveProviderDown = { if (!isTouchDevice) focusClassicCategoryRail() else focusPlaylistSearch() },
                    previewDisplayChannel = previewDisplayChannel,
                    guideClockMillis = guideClockMillis,
                    previewNowNext = previewNowNext,
                    favoriteSet = favSet,
                    exoPlayer = exoPlayer,
                    onFavoriteToggle = { viewModel.toggleFavoriteChannel(it) },
                    onFullscreenClick = openFullScreenPlayer,
                    variantCountFor = { channel -> variantCountFor(channel, variantGroups) },
                    onOpenVariants = { channel -> openVariantPicker(channel) },
                    lookupBackdrop = { program ->
                        viewModel.lookupProgramBackdrop(program.title, program.startUtcMillis, program.endUtcMillis, program.description)
                    },
                    lookupLogo = { program ->
                        viewModel.lookupProgramLogo(program.title, program.startUtcMillis, program.endUtcMillis, program.description)
                    },
                    titleTextSize = liveTvClassicTitleSize,
                    descriptionTextSize = liveTvClassicDescriptionSize,
                    compactTouchLayout = compactTouchLayout,
                    landscapeCompactMiniPlayer = landscapeCompactMiniPlayer,
                    tabletLandscapeMiniPlayer = tabletLandscapeMiniPlayer,
                    tree = displayTree,
                    selectedCategoryId = selectedCategoryId,
                    sidebarExpanded = sidebarExpanded,
                    sidebarListState = sidebarListState,
                    sidebarFocus = sidebarFocus,
                    onSelectCategory = { id ->
                        noteGuideUserNavigation()
                        selectedCategoryId = id
                    },
                    onCategoryChosen = { classicChannelFocusPending = true },
                    onOpenSearch = { searchOpen = true },
                    onHideCategory = { playlistId, groupName ->
                        noteGuideUserNavigation()
                        selectedCategoryId = "all"
                        viewModel.toggleHiddenGroup(playlistId, groupName)
                    },
                    onUnhideCategory = { playlistId, groupName ->
                        noteGuideUserNavigation()
                        viewModel.toggleHiddenGroup(playlistId, groupName)
                    },
                    onMoveCategoryUp = { playlistId, groupName -> viewModel.moveGroupUp(playlistId, groupName) },
                    onMoveCategoryToTop = { playlistId, groupName -> viewModel.moveGroupToTop(playlistId, groupName) },
                    onMoveCategoryDown = { playlistId, groupName -> viewModel.moveGroupDown(playlistId, groupName) },
                    onCategoryFocusEnter = { focusZone = LiveTvFocusZone.CATEGORY_LIST },
                    onSidebarFocusChanged = { classicSidebarHasFocus = it },
                    onMoveCategoryRight = {
                        focusChannelList(focusedChannelId ?: playingChannelId ?: guideDisplayChannels.firstOrNull()?.id)
                    },
                    onMoveUpFromSearch = {
                        returnToSearchFromTopBar = true
                        topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                            .coerceIn(0, maxTopBarIndex)
                        focusZone = LiveTvFocusZone.TOPBAR
                    },
                    focusSelectedCategorySignal = focusSelectedCategorySignal,
                    focusSearchCategorySignal = focusSearchCategorySignal,
                    isBuffering = playerIsBuffering,
                    categoryZoneActive = focusZone != LiveTvFocusZone.TOPBAR,
                    guideDisplayChannels = guideDisplayChannels,
                    channelWindowOffset = normalizedGuideStart,
                    totalChannelCount = selectedCategoryTotalCount,
                    nowNext = effectiveGuideNowNext,
                    epgLoadingChannelIds = state.epgLoadingChannelIds,
                    epgAttemptedChannelIds = state.epgAttemptedChannelIds,
                    hasGuideSource = state.hasPotentialGuideSource,
                    selectedDisplayChannelId = selectedDisplayChannelId,
                    playingDisplayChannelId = playingDisplayChannelId,
                    focusSelectedChannelSignal = focusSelectedChannelSignal,
                    focusEpgSignal = focusEpgSignal,
                    focusMode = if (focusZone == LiveTvFocusZone.EPG) EpgGridFocusMode.Epg else EpgGridFocusMode.ChannelList,
                    scrollResetKey = "$selectedProviderId|$selectedCategoryId|$filteredChannelsWindowKey|$normalizedGuideStart",
                    gridFocused = focusZone == LiveTvFocusZone.CHANNEL_LIST || focusZone == LiveTvFocusZone.EPG,
                    backHandlingEnabled = !searchOpen && variantPickerChannel == null,
                    onChannelSelect = { channel, _ ->
                        focusZone = LiveTvFocusZone.CHANNEL_LIST
                        selectChannel(channel)
                    },
                    onProgramSelect = { channel, program -> playProgramInMini(channel, program) },
                    onChannelFocused = { channel -> commitFocusedChannel(channel) },
                    onMoveLeftFromChannels = { if (isTouchDevice) focusPlaylistSearch() else focusClassicCategoryRail() },
                    onEnterEpg = { channel -> focusEpg(channel.id) },
                    onExitEpg = { channel -> focusChannelList(channel?.id ?: focusedChannelId ?: playingChannelId) },
                    onRequestPreviousChannels = ::requestGuideWindowBefore,
                    onRequestNextChannels = ::requestGuideWindowAfter,
                    contentTopPadding = contentTopPadding,
                    onChannelMenu = { channel -> channelMenuTarget = channel },
                    reorderCategoryId = reorderState.categoryId,
                    reorderChannelId = reorderState.channelId,
                    onStartReorderCategory = { id, playlistId, groupName ->
                        reorderState.target = LiveReorderTarget.Category(id, playlistId, groupName)
                    },
                    onGridFocusChanged = { classicGridHasFocus = it },
                )
            } else {
                LiveTvNetflixLayout(
                    tree = displayTree,
                    selectedCategoryId = selectedCategoryId,
                    hiddenGroups = hiddenGroupSet,
                    groupOrder = state.snapshot.groupOrder,
                    channels = filteredChannels,
                    playingChannelId = playingChannelId,
                    focusedChannelId = resolveNetflixAnchorChannelId(
                        playingChannelId,
                        rememberedChannelByCategory[selectedCategoryId],
                        focusedChannelId,
                        filteredChannelIndexById,
                        filteredChannels.firstOrNull()?.id,
                    ),
                    playingChannel = playingDisplayChannel,
                    nowNextMap = remember(state.snapshot.nowNext, effectiveGuideNowNext) {
                        state.snapshot.nowNext + effectiveGuideNowNext
                    },
                    favoriteSet = favSet,
                    exoPlayer = exoPlayer,
                    guideClockMillis = guideClockMillis,
                    isBuffering = playerIsBuffering,
                    isLoadingChannels = !state.channelsBootstrapped || state.isLoading,
                    variantCountFor = { ch -> variantCountFor(ch, variantGroups) },
                    isFullScreen = isFullScreen,
                    previewVideoEnabled = liveTvPreviewOutputEnabled(isFullScreen, fsProgress),
                    lookupBackdrop = { program ->
                        viewModel.lookupProgramBackdrop(
                            program.title,
                            program.startUtcMillis,
                            program.endUtcMillis,
                            program.description,
                        )
                    },
                    lookupLogo = { program ->
                        viewModel.lookupProgramLogo(
                            program.title,
                            program.startUtcMillis,
                            program.endUtcMillis,
                            program.description,
                        )
                    },
                    titleTextSize = liveTvNetflixTitleSize,
                    descriptionTextSize = liveTvNetflixDescriptionSize,
                    onSelectCategory = { id ->
                        noteGuideUserNavigation()
                        selectedCategoryId = id
                        focusZone = LiveTvFocusZone.CATEGORY_LIST
                        classicChannelFocusPending = true
                    },
                    onOpenSearch = { searchOpen = true },
                    onCategoryFocused = { focusZone = LiveTvFocusZone.CATEGORY_LIST },
                    onChannelFocused = { ch ->
                        focusZone = LiveTvFocusZone.CHANNEL_LIST
                        commitFocusedChannel(ch)
                    },
                    onChannelSelected = { ch -> selectChannel(ch) },
                    onFavoriteToggle = { id -> viewModel.toggleFavoriteChannel(id) },
                    onOpenVariants = { ch -> openVariantPicker(ch) },
                    onChannelMenu = { ch -> channelMenuTarget = ch },
                    onHideCategory = { playlistId, groupName ->
                        noteGuideUserNavigation()
                        selectedCategoryId = "all"
                        focusSelectedCategorySignal += 1
                        viewModel.toggleHiddenGroup(playlistId, groupName)
                    },
                    onUnhideCategory = { playlistId, groupName ->
                        noteGuideUserNavigation()
                        viewModel.toggleHiddenGroup(playlistId, groupName)
                    },
                    onMoveCategoryUp = { playlistId, groupName -> viewModel.moveGroupUp(playlistId, groupName) },
                    onMoveCategoryToTop = { playlistId, groupName -> viewModel.moveGroupToTop(playlistId, groupName) },
                    onMoveCategoryDown = { playlistId, groupName -> viewModel.moveGroupDown(playlistId, groupName) },
                    onMoveUpFromCategory = {
                        topBarFocusIndex = topBarSelectedIndex(SidebarItem.TV, hasProfile, hasOfflineDownloads)
                            .coerceIn(0, maxTopBarIndex)
                        focusZone = LiveTvFocusZone.TOPBAR
                    },
                    onMoveDownToChannels = {
                        noteGuideUserNavigation()
                        focusZone = LiveTvFocusZone.CHANNEL_LIST
                    },
                    onOpenFullscreen = openFullScreenPlayer,
                    focusSelectedChannelSignal = focusSelectedChannelSignal,
                    focusSelectedCategorySignal = focusSelectedCategorySignal,
                    categoryFocusRequester = sidebarFocus,
                    reorderCategoryId = reorderState.categoryId,
                    reorderChannelId = reorderState.channelId,
                    onStartReorderCategory = { id, playlistId, groupName ->
                        reorderState.target = LiveReorderTarget.Category(id, playlistId, groupName)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = contentTopPadding),
                )
            }
        }

        // Full-screen playback: same ExoPlayer, covers the entire screen.
        //
        // The overlay animates a scale+alpha transition so it looks like the
        // mini-player is growing into fullscreen. The transform pivot is
        // roughly the mini-player's center (sidebar ≈ 20% of width, mini-
        // player sits just below the 52dp top bar), which keeps the grow
        // anchored visually to where the user tapped instead of from screen
        // center. fsProgress stays mounted until it reaches 0, so the
        // reverse animation also plays on Back.
        if (fsProgress > 0f && playingChannel != null) {
            val scale = 0.35f + 0.65f * fsProgress
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(
                            pivotFractionX = 0.22f,
                            pivotFractionY = 0.18f,
                        )
                        scaleX = scale
                        scaleY = scale
                        alpha = fsProgress
                    }
                    .background(Color.Black)
                    .focusRequester(fsFocus)
                    .focusable()
                    .onPreviewKeyEvent { ev ->
                        if (!isFullScreen) return@onPreviewKeyEvent false
                        val zapDirection = fullscreenChannelZapDirection(
                            key = ev.key,
                            isTouchDevice = isTouchDevice,
                            overlayOpen = fullscreenSettingsOpen || fullscreenGuideOpen || quickZapOpen,
                        )
                        if (zapDirection != null) {
                            if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                                zapFullscreenChannel(zapDirection)
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        if (fullscreenSettingsOpen) {
                            false
                        } else if (fullscreenGuideOpen) {
                            when (ev.key) {
                                Key.Back, Key.Escape -> {
                                    fullscreenGuideOpen = false
                                    hudPokeSignal++
                                    true
                                }
                                else -> false
                            }
                        } else if (quickZapOpen) {
                            false
                        } else {
                            val firstPress = ev.nativeKeyEvent.repeatCount == 0
                            if (firstPress && playingCatchupProgram != null) {
                                when (ev.nativeKeyEvent.keyCode) {
                                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                                    AndroidKeyEvent.KEYCODE_SPACE -> {
                                        toggleCatchupPlayback()
                                        return@onPreviewKeyEvent true
                                    }
                                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                                        exoPlayer.play()
                                        hudPokeSignal++
                                        return@onPreviewKeyEvent true
                                    }
                                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                        exoPlayer.pause()
                                        hudPokeSignal++
                                        return@onPreviewKeyEvent true
                                    }
                                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                                        seekCatchupBy(-CatchupSeekStepMs)
                                        return@onPreviewKeyEvent true
                                    }
                                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                        seekCatchupBy(CatchupSeekStepMs)
                                        return@onPreviewKeyEvent true
                                    }
                                }
                            }
                            if (firstPress) {
                                if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                                    fullscreenSettingsOpen = true
                                    hudPokeSignal++
                                    return@onPreviewKeyEvent true
                                }
                                digitForTvKeyCode(ev.nativeKeyEvent.keyCode)?.let { digit ->
                                    hudPokeSignal++
                                    return@onPreviewKeyEvent handleChannelNumberDigit(digit)
                                }
                                if (!isHudVisible) {
                                    if (ev.key in listOf(Key.DirectionCenter, Key.Enter)) {
                                        hudPokeSignal++
                                        return@onPreviewKeyEvent true
                                    }
                                }
                            }
                            when (ev.key) {
                                Key.Back, Key.Escape -> {
                                    if (firstPress) {
                                        if (playingCatchupProgram != null) {
                                            returnCatchupToLive()
                                        } else {
                                            exitFullScreenPlayback()
                                        }
                                    }
                                    true
                                }
                                else -> false
                            }
                        }
                    }
                    .then(
                        if (isTouchDevice) {
                            Modifier.clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) {
                                hudPokeSignal++
                            }
                        } else if (isFullScreen && !fullscreenGuideOpen && !quickZapOpen && !fullscreenSettingsOpen) {
                            Modifier.onPreviewKeyEvent { ev ->
                                val isChannelKey = ev.key == Key.DirectionUp || ev.key == Key.DirectionDown
                                if (ev.type == KeyEventType.KeyDown && !isChannelKey) {
                                    hudPokeSignal++
                                }
                                false
                            }
                        } else {
                            Modifier
                        }
                    ),
            ) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        androidx.media3.ui.PlayerView(ctx).apply {
                            keepScreenOn = true
                            player = if (isFullScreen) exoPlayer else null
                            useController = false
                            setShutterBackgroundColor(android.graphics.Color.BLACK)
                            setKeepContentOnPlayerReset(false)
                            resizeMode = liveTvResizeMode
                        }
                    },
                    update = { view ->
                        view.keepScreenOn = true
                        val targetPlayer = if (isFullScreen) exoPlayer else null
                        if (view.player !== targetPlayer) {
                            view.player = targetPlayer
                        }
                        view.resizeMode = liveTvResizeMode
                    },
                    onRelease = { view -> view.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
                if (isFullScreen && !fullscreenGuideOpen && !quickZapOpen) {
                    val categoryTitle = playingChannel?.source?.group?.takeIf { it.isNotBlank() }
                        ?: visibleEnrichedState.value.tree.byId(selectedCategoryId)?.label
                        ?: selectedCategoryId

                    FullscreenHud(
                        channel = playingDisplayChannel,
                        nowNext = currentNowNext,
                        pokeSignal = hudPokeSignal,
                        categoryName = categoryTitle,
                        clockFormat = clockFormat,
                        isCatchupMode = playingCatchupProgram != null,
                        isPlaying = if (playingCatchupProgram != null) playerPlayWhenReady else playerIsPlaying,
                        isBuffering = playerIsBuffering,
                        playbackPositionMs = playerPositionMs,
                        playbackDurationMs = playerDurationMs,
                        onBackClick = if (isTouchDevice) {
                            {
                                if (playingCatchupProgram != null) {
                                    returnCatchupToLive()
                                } else {
                                    exitFullScreenPlayback()
                                }
                            }
                        } else {
                            null
                        },
                        onGuideClick = { openFullscreenGuide() },
                        onPlayPauseClick = {
                            if (playingCatchupProgram != null) {
                                toggleCatchupPlayback()
                            } else {
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                    playerPlayWhenReady = false
                                } else {
                                    exoPlayer.playWhenReady = true
                                    exoPlayer.play()
                                    playerPlayWhenReady = true
                                }
                                hudPokeSignal++
                            }
                        },
                        onRewindClick = {
                            val currentNow = currentNowNext?.now
                            val currentElapsed = if (currentNow != null && currentNow.startUtcMillis > 0L) {
                                (System.currentTimeMillis() - currentNow.startUtcMillis).coerceAtLeast(0L)
                            } else {
                                playerPositionMs
                            }
                            seekToPosition((currentElapsed - 10_000L).coerceAtLeast(0L))
                        },
                        onFastForwardClick = {
                            val currentNow = currentNowNext?.now
                            val currentElapsed = if (currentNow != null && currentNow.startUtcMillis > 0L) {
                                (System.currentTimeMillis() - currentNow.startUtcMillis).coerceAtLeast(0L)
                            } else {
                                playerPositionMs
                            }
                            seekToPosition(currentElapsed + 10_000L)
                        },
                        onGoLiveClick = { returnCatchupToLive() },
                        onSeekToPosition = { targetMs ->
                            seekToPosition(targetMs)
                        },
                        onChannelListClick = {
                            fullscreenSettingsOpen = false
                            quickZapOpen = true
                            isHudVisible = false
                        },
                        settingsVisible = fullscreenSettingsOpen,
                        pictureModeLabel = when (liveTvResizeMode) {
                            AspectRatioFrameLayout.RESIZE_MODE_FILL -> stringResource(R.string.player_aspect_stretch)
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> stringResource(R.string.player_aspect_crop)
                            else -> when (liveTvAspectMode) {
                                LiveTvAspectMode.AUTO -> stringResource(R.string.player_aspect_auto)
                                else -> stringResource(R.string.player_aspect_fit)
                            }
                        },
                        streamBadges = listOfNotNull(
                            formatLiveVideoBadge(currentVideoFormat),
                            formatLiveFpsBadge(currentVideoFormat),
                        ),
                        streamInfoLines = listOf(
                            stringResource(R.string.live_player_protocol) to if (lastPreparedIsHls) "HLS" else "MPEG-TS",
                            stringResource(R.string.live_player_resolution) to currentVideoFormat?.let { format ->
                                if (format.width > 0 && format.height > 0) "${format.width} × ${format.height}" else "-"
                            }.orEmpty().ifBlank { "-" },
                            stringResource(R.string.live_player_video_codec) to (
                                currentVideoFormat?.codecs
                                    ?: currentVideoFormat?.sampleMimeType?.substringAfterLast('/')
                                    ?: "-"
                                ),
                            stringResource(R.string.live_player_audio_codec) to (
                                formatLiveAudioDetails(currentAudioFormat) ?: "-"
                                ),
                        ),
                        onSettingsClick = {
                            fullscreenSettingsOpen = true
                            hudPokeSignal++
                        },
                        onSettingsDismiss = {
                            fullscreenSettingsOpen = false
                            hudPokeSignal++
                        },
                        onReloadClick = {
                            fullscreenSettingsOpen = false
                            reloadCurrentLiveStream()
                            hudPokeSignal++
                        },
                        onPictureModeClick = {
                            liveTvAspectMode = when (liveTvAspectMode) {
                                LiveTvAspectMode.AUTO -> LiveTvAspectMode.FIT
                                LiveTvAspectMode.FIT -> LiveTvAspectMode.STRETCH
                                LiveTvAspectMode.STRETCH -> LiveTvAspectMode.CROP
                                LiveTvAspectMode.CROP -> LiveTvAspectMode.AUTO
                            }
                            hudPokeSignal++
                        },
                        onPipClick = {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                activity?.enterPictureInPictureMode(
                                    PictureInPictureParams.Builder()
                                        .setAspectRatio(Rational(16, 9))
                                        .build()
                                )
                            }
                        },
                        onVisibilityChanged = { isHudVisible = it },
                        modifier = Modifier,
                    )
                }
                FullscreenGuideOverlay(
                    visible = isFullScreen && fullscreenGuideOpen,
                    channel = (guideChannel ?: playingChannel)?.let {
                        it.copy(quality = it.displayQuality(playbackQuality))
                    },
                    guide = guideForChannel(guideChannel ?: playingChannel),
                    selectedProgram = playingCatchupProgram,
                    isTouchDevice = isTouchDevice,
                    clockFormat = clockFormat,
                    onDismiss = {
                        fullscreenGuideOpen = false
                        if (guideOpenedFromQuickZap) {
                            guideOpenedFromQuickZap = false
                            quickZapOpen = true
                        } else {
                            hudPokeSignal++
                        }
                    },
                    onProgramSelect = { program ->
                        val target = guideChannel ?: playingChannel
                        guideOpenedFromQuickZap = false
                        playProgramInFullscreen(program, target)
                    },
                    onLeftClick = {
                        fullscreenGuideOpen = false
                        quickZapOpen = true
                    },
                    modifier = Modifier,
                )
                QuickZapOverlay(
                    visible = isFullScreen && quickZapOpen,
                    currentChannel = playingChannel,
                    channels = filteredChannels,
                    nowNextMap = state.snapshot.nowNext,
                    categoriesTree = visibleEnrichedState.value.tree,
                    selectedCategoryId = selectedCategoryId,
                    onCategorySelected = { selectedCategoryId = it },
                    onDismiss = {
                        quickZapOpen = false
                        hudPokeSignal++
                    },
                    onChannelSelect = { channel ->
                        playingChannelId = channel.id
                        focusedChannelId = channel.id
                        epgPrefetchAnchorId = channel.id
                        playingCatchupProgram = null
                        catchupPlaybackOffsetMs = 0L
                        quickZapOpen = false
                        rememberedChannelByCategory[selectedCategoryId] = channel.id
                        hudPokeSignal++
                    },
                    onRightClick = { channel ->
                        guideChannel = channel
                        quickZapOpen = false
                        guideOpenedFromQuickZap = true
                        fullscreenGuideOpen = true
                    }
                )
            }
        }

        LaunchedEffect(isFullScreen, fullscreenGuideOpen, quickZapOpen, playingCatchupProgram) {
            if (isFullScreen && !fullscreenGuideOpen && !quickZapOpen) {
                delay(50L)
                runCatching { fsFocus.requestFocus() }
            }
        }

        // Some blocked sources stay in BUFFERING without emitting a player error.
        // Rebuild the media item so prepare is not a no-op on an already prepared player.
        LaunchedEffect(lastPreparedStreamUrl, playingChannelId, playingCatchupProgram, lastPreparedCatchupOffsetMs) {
            val prepared = lastPreparedStreamUrl ?: return@LaunchedEffect
            var attempt = 0
            while (true) {
                delay(15_000L)
                if (!playerIsBuffering || exoPlayer.playbackState != Player.STATE_BUFFERING || lastPreparedStreamUrl != prepared) {
                    return@LaunchedEffect
                }
                attempt++
                playbackDiagnostic = PlaybackDiagnostic(
                    title = context.getString(R.string.live_diag_retrying_source),
                    detail = context.getString(
                        R.string.live_diag_attempt_preparing,
                        attempt,
                        context.getString(R.string.live_diag_preparing_source),
                    ),
                    severity = PlaybackDiagnosticSeverity.Warning,
                )
                prepareStream(
                    stream = prepared,
                    isHls = lastPreparedIsHls,
                    headers = lastPreparedHeaders,
                    resetRetry = false,
                    initialPositionMs = if (playingCatchupProgram != null) {
                        playingChannel?.source?.catchupInSegmentSeekOffset(catchupPlaybackOffsetMs) ?: 0L
                    } else {
                        0L
                    },
                    drmInfo = lastPreparedDrmInfo,
                    forcePrepare = true,
                )
            }
        }

        // Top bar only shows when NOT in full-screen playback.
        // Fade with the fullscreen progress so it doesn't pop in/out — looks
        // natural next to the grow animation below.
        if (showTopBar && fsProgress < 1f) {
            Box(modifier = Modifier.graphicsLayer { alpha = 1f - fsProgress }) {
                AppTopBar(
                    selectedItem = SidebarItem.TV,
                    isFocused = topBarZoneActive,
                    focusedIndex = if (topBarZoneActive) topBarFocusIndex else -1,
                    profile = currentProfile,
                    profileCount = 1,
                )
            }
        }

        AnimatedVisibility(
            visible = searchOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            SearchOverlay(
                channels = remember(allDisplayChannels, hiddenChannelSet) {
                    if (hiddenChannelSet.isEmpty()) allDisplayChannels
                    else allDisplayChannels.filterNot { it.id in hiddenChannelSet }
                },
                nowNext = effectiveGuideNowNext,
                guideProvider = { ids ->
                    viewModel.iptvRepository.indexedGuideWindow(
                        ids,
                        guideClockMillis - VisibleGuidePastWindowMs,
                        guideClockMillis + VisibleGuideFutureWindowMs,
                    )
                },
                searchProvider = { query ->
                    viewModel.iptvRepository
                        .pagedSearchChannels(query, limit = 200)
                        .asSequence()
                        .filterNot { channel -> isAdultGroup(channel.group, channel.name) }
                        .filterNot { channel -> channel.id in hiddenChannelSet }
                        .filterNot { channel ->
                            val playlistId = channel.id.substringBefore(':')
                            val groupKey = com.arflix.tv.data.model.PlaylistGroupKey
                                .build(playlistId, channel.group.ifBlank { "Ungrouped" })
                            groupKey in hiddenGroupSet
                        }
                        .mapIndexed { index, channel -> channel.enrichForFastStartup(index + 1) }
                        .toList()
                },
                onDismiss = { searchOpen = false },
                onPick = { channel ->
                    selectedCategoryId = bestCategoryIdForChannel(channel, visibleEnrichedState.value.tree)
                    playingChannelId = channel.id
                    focusedChannelId = channel.id
                    epgPrefetchAnchorId = channel.id
                    searchOpen = false
                    focusChannelList(channel.id)
                },
            )
        }

        if (!searchOpen) {
            val pickerChannel = variantPickerChannel
            VariantPickerOverlay(
                channel = pickerChannel,
                variants = pickerChannel?.let { variantGroups[variantGroupKey(it)] }.orEmpty(),
                onDismiss = { variantPickerChannel = null },
                onPick = { playVariant(it) },
            )
            channelMenuTarget?.let { target ->
                ChannelContextMenu(
                    channel = target,
                    isFavorite = target.id in favSet,
                    hasVariants = variantCountFor(target, variantGroups) > 1,
                    canMove = isChannelOrderCategory(selectedCategoryId),
                    inHiddenChannels = selectedCategoryId == HIDDEN_CHANNELS_CATEGORY_ID,
                    horizontal = useNetflixLayout,
                    onToggleFavorite = { viewModel.toggleFavoriteChannel(target.id) },
                    onOpenVariants = { openVariantPicker(target) },
                    onMoveToTop = { viewModel.moveChannelToTop(target.id, filteredChannels.map { it.id }) },
                    onMoveUp = { viewModel.moveChannelUp(target.id, filteredChannels.map { it.id }) },
                    onMoveDown = { viewModel.moveChannelDown(target.id, filteredChannels.map { it.id }) },
                    onToggleHidden = { viewModel.toggleHiddenChannel(target.id) },
                    onDismiss = { channelMenuTarget = null },
                    onReorder = { reorderState.target = LiveReorderTarget.Channel(target.id) },
                )
            }
        }

        if (reorderState.target != null) {
            LiveReorderHint(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp),
            )
        }

        ChannelNumberOverlay(
            buffer = channelNumberBuffer,
            matchCount = channelNumberMatchCount,
            exactChannelName = channelNumberExactName,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = contentTopPadding + 24.dp, end = 32.dp),
        )

        PlaybackDiagnosticBanner(
            diagnostic = playbackDiagnostic,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (isFullScreen) 72.dp else 24.dp),
        )
    }
    }
    liveTvContent()
    }
    liveTvPlayerContent()
    }
    liveTvInteractionContent()
    }
    CompositionLocalProvider(LocalShowChannelNumbers provides preferences.showChannelNumbers) {
        liveTvGuideContent()
    }
}

/** State bundle of the enriched channel list + category tree. */
data class EnrichedChannels(
    val all: List<EnrichedChannel>,
    val tree: LiveCategoryTree,
    val index: LiveCategoryIndex = LiveCategoryIndex.Empty,
) {
    companion object {
        val Empty = EnrichedChannels(
            all = emptyList(),
            tree = LiveCategoryTree(
                top = emptyList(),
                global = LiveSection("global", "GLOBAL", emptyList()),
                countries = LiveSection("countries", "COUNTRIES", emptyList()),
                adult = LiveSection("adult", "ADULT", emptyList()),
            ),
        )
    }
}

private fun LiveCategoryTree.countForCategory(categoryId: String): Int? {
    fun Sequence<LiveCategory>.findCount(): Int? {
        for (category in this) {
            if (category.id == categoryId) return category.count
            val childCount = category.children.asSequence().findCount()
            if (childCount != null) return childCount
        }
        return null
    }
    return sequenceOf(
        top.asSequence(),
        global.categories.asSequence(),
        countries.categories.asSequence(),
        adult.categories.asSequence(),
        hidden.categories.asSequence(),
    ).flatten().findCount()
}

private val IptvGroupPipeSpacingRegex = Regex("""\s*\|\s*""")
private val IptvGroupWhitespaceRegex = Regex("""\s+""")

private fun looseIptvGroupKey(group: String?): String {
    return group.orEmpty()
        .trim()
        .replace(IptvGroupPipeSpacingRegex, "|")
        .replace(IptvGroupWhitespaceRegex, " ")
        .lowercase()
}

private fun compactIptvGroupKey(group: String?): String {
    return group.orEmpty()
        .lowercase()
        .filter { it.isLetterOrDigit() }
}

private fun classifyPlaybackError(error: PlaybackException): String {
    httpResponseCode(error)?.let { return "provider returned HTTP $it" }
    val name = error.errorCodeName.lowercase()
    return when {
        "timeout" in name -> "network timeout"
        "network" in name || "io" in name -> "network or provider error"
        "parser" in name || "manifest" in name -> "stream format issue"
        "decoder" in name || "audio" in name || "video" in name -> "device codec issue"
        else -> "source did not start"
    }
}

private fun classifyPlaybackErrorRes(error: PlaybackException): Int {
    httpResponseCode(error)?.let { return R.string.live_error_http_provider }
    val name = error.errorCodeName.lowercase()
    return when {
        "timeout" in name -> R.string.live_error_network_timeout
        "network" in name || "io" in name -> R.string.live_error_network_provider
        "parser" in name || "manifest" in name -> R.string.live_error_stream_format
        "decoder" in name || "audio" in name || "video" in name -> R.string.live_error_device_codec
        else -> R.string.live_error_source_not_started
    }
}

private data class LiveTvBufferProfile(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
    val backBufferMs: Int,
)

private fun buildLiveTvBufferProfile(
    memoryClassMb: Int,
    isLowRamDevice: Boolean,
): LiveTvBufferProfile {
    // Live-TV-appropriate buffering. The previous profile (96-160MB target,
    // 120-150s max buffer) treated a live stream like a VOD download: ExoPlayer's
    // buffer chunks are Java-heap byte arrays, so on a 384MB-capped TV box the
    // player alone could consume most of the heap — measured at 306-341MB with
    // 0% free, OOM-crashing the Live TV page during navigation. Live playback
    // only ever needs a ~30s safety window; smaller targets also start channels
    // faster and stop the initial bandwidth burn that caused early buffering.
    val heapMb = memoryClassMb.coerceAtLeast(256)
    val constrained = isLowRamDevice || heapMb <= 384
    val targetMb = if (constrained) 32 else 48

    return LiveTvBufferProfile(
        minBufferMs = 15_000,
        maxBufferMs = 30_000,
        bufferForPlaybackMs = 1_000,
        bufferForPlaybackAfterRebufferMs = if (constrained) 2_500 else 3_000,
        targetBufferBytes = targetMb * 1024 * 1024,
        backBufferMs = 5_000,
    )
}

private fun httpResponseCode(error: PlaybackException): Int? {
    var cause: Throwable? = error
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            return cause.responseCode
        }
        cause = cause.cause
    }
    return null
}

private fun redactPlaybackUrl(url: String): String {
    val withoutQuerySecrets = LiveTvScreenRegexes.QUERY_SECRETS
        .replace(url) { match -> "${match.groupValues[1]}***" }

    return LiveTvScreenRegexes.IPTV_URL_REDACT_REGEX
        .replace(withoutQuerySecrets) { match ->
            "${match.groupValues[1]}***/***${match.groupValues[4]}"
        }
        .take(260)
}

private tailrec fun Context.findActivity(): Activity? {
    return when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
