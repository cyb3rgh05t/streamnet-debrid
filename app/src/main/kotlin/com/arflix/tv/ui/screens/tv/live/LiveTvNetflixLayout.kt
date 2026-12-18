@file:Suppress("UnsafeOptInUsageError")

package com.arflix.tv.ui.screens.tv.live

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.arflix.tv.R
import com.arflix.tv.ui.components.ArvioMenuDialog
import com.arflix.tv.ui.components.ArvioMenuEntry
import com.arflix.tv.data.model.IptvNowNext
import com.arflix.tv.data.model.IptvProgram
import com.arflix.tv.ui.components.LoadingIndicator
import com.arflix.tv.ui.components.SkeletonBox
import com.arflix.tv.ui.focus.arvioManualBringIntoViewBoundary
import com.arflix.tv.ui.screens.home.animateHomeScrollDelta
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

// Netflix-style Live TV layout for TV mode only. Touch layout stays in LiveTvScreen.

private val HeroHeight = 260.dp          // smaller hero → more room for channel rail
private val CategoryRowHeight = 48.dp
// Same card width as the Home rails (210 dp). This layout cancels the global TV UI size, so the Home
// value is scaled by that factor to end up exactly as wide on screen as a Home card.
private const val HomeCardWidthDp = 210f
private const val HomeCardSpacingDp = 14f
// Wie die Home-Rail: die fokussierte Karte sitzt im ersten Slot, die vorige lugt links im Rand heraus.
private val ChannelRailStartPadding = 40.dp

// Both rows position themselves (focus effects + animateHomeScrollDelta). Compose's default bring-into-view
// would additionally spring-scroll every focused item towards a fixed pivot, which made the active category jump
// when focus returned from the channels and made the channel tiles settle back and forth after a stop.
@OptIn(ExperimentalFoundationApi::class)
private object NoAutoScrollBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@Composable
private fun channelCardWidth() =
    (HomeCardWidthDp * com.arflix.tv.util.LocalTvUiScaleFactor.current.coerceAtLeast(0.1f)).dp

@Composable
private fun channelCardSpacing() =
    (HomeCardSpacingDp * com.arflix.tv.util.LocalTvUiScaleFactor.current.coerceAtLeast(0.1f)).dp
private val HeroCornerRadius = 18.dp
private val CardCornerRadius = 14.dp
private const val HeroUpcomingMax = 2
private const val SearchChipId = "@search"

/**
 * Channel the rail should anchor on for the open category: the playing channel if it is listed here,
 * else the one remembered for the category, else the last focused one, else the first. The scroll
 * position must not win over the playing channel when the user returns to the active category.
 */
internal fun resolveNetflixAnchorChannelId(
    playingId: String?,
    rememberedId: String?,
    focusedId: String?,
    indexById: Map<String, Int>,
    firstId: String?,
): String? =
    listOf(playingId, rememberedId, focusedId).firstOrNull { it != null && it in indexById } ?: firstId

private data class NetflixCategoryItem(
    val id: String,
    val label: String,
    val count: Int,
    val playlistId: String? = null,
    val groupName: String? = null,
    val hidden: Boolean = false,
)

/** Categories the Netflix chip row can show (a subset of what the classic sidebar offers). */
internal fun netflixSelectableCategoryIds(tree: LiveCategoryTree): Set<String> = buildSet {
    tree.top.forEach { add(it.id) }
    tree.global.categories.forEach { add(it.id) }
    tree.countries.categories.forEach { add(it.id) }
    tree.adult.categories.forEach { add(it.id) }
}

/**
 * Category the Netflix layout should show as active. The saved selection can come from the classic
 * layout (country / genre sub-entries such as "DE-news") which has no chip here; without a chip no
 * category looks active and focus lands on the search chip.
 */
internal fun netflixCategoryFor(
    selectedId: String,
    tree: LiveCategoryTree,
    channel: EnrichedChannel?,
): String {
    val selectable = netflixSelectableCategoryIds(tree)
    if (selectable.isEmpty() || selectedId in selectable) return selectedId
    channel?.let { bestCategoryIdForChannel(it, tree) }
        ?.takeIf { it in selectable }
        ?.let { return it }
    if ("all" in selectable) return "all"
    return tree.global.categories.firstOrNull()?.id ?: tree.top.firstOrNull()?.id ?: selectedId
}

internal fun liveTvPreviewOutputEnabled(isFullScreen: Boolean, fullscreenProgress: Float): Boolean =
    !isFullScreen && fullscreenProgress <= 0f

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LiveTvNetflixLayout(
    tree: LiveCategoryTree,
    selectedCategoryId: String,
    hiddenGroups: Set<String>,
    groupOrder: List<String>,
    channels: List<EnrichedChannel>,
    playingChannelId: String?,
    focusedChannelId: String?,
    playingChannel: EnrichedChannel?,
    nowNextMap: Map<String, IptvNowNext>,
    favoriteSet: Set<String>,
    exoPlayer: ExoPlayer,
    guideClockMillis: Long,
    variantCountFor: (EnrichedChannel) -> Int,
    isFullScreen: Boolean,
    previewVideoEnabled: Boolean = true,
    isBuffering: Boolean = false,
    isLoadingChannels: Boolean = false,
    lookupBackdrop: suspend (IptvProgram) -> String? = { null },
    lookupLogo: suspend (IptvProgram) -> String? = { null },
    titleTextSize: String = "Normal",
    descriptionTextSize: String = "Normal",
    onSelectCategory: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onCategoryFocused: () -> Unit,
    onChannelFocused: (EnrichedChannel) -> Unit,
    onChannelSelected: (EnrichedChannel) -> Unit,
    onFavoriteToggle: (String) -> Unit,
    onOpenVariants: (EnrichedChannel) -> Unit,
    onChannelMenu: (EnrichedChannel) -> Unit = {},
    onHideCategory: (String?, String) -> Unit = { _, _ -> },
    onUnhideCategory: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryUp: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryToTop: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryDown: (String?, String) -> Unit = { _, _ -> },
    onMoveUpFromCategory: () -> Unit,
    onMoveDownToChannels: () -> Unit,
    onOpenFullscreen: () -> Unit,
    focusSelectedChannelSignal: Int,
    focusSelectedCategorySignal: Int,
    categoryFocusRequester: FocusRequester,
    reorderCategoryId: String? = null,
    reorderChannelId: String? = null,
    onStartReorderCategory: ((String, String?, String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Cancel the global TV UI size so this layout keeps its 100 % proportions
    // (smaller UI sizes would otherwise leave large empty areas here).
    val tvUiScale = com.arflix.tv.util.LocalTvUiScaleFactor.current
    val currentDensity = LocalDensity.current
    val layoutDensity = remember(currentDensity, tvUiScale) {
        if (tvUiScale == 1f || tvUiScale <= 0f) {
            currentDensity
        } else {
            Density(
                density = currentDensity.density / tvUiScale,
                fontScale = currentDensity.fontScale,
            )
        }
    }
    CompositionLocalProvider(LocalDensity provides layoutDensity) {
    var railEntrySignal by remember { mutableIntStateOf(0) }
    var chipEntrySignal by remember { mutableIntStateOf(0) }
    var railFocusPending by remember { mutableStateOf(false) }
    val heroFocusRequester = remember { FocusRequester() }
    var previewChannelId by remember { mutableStateOf(focusedChannelId ?: playingChannelId) }
    LaunchedEffect(channels, focusedChannelId, playingChannelId) {
        if (channels.none { it.id == previewChannelId }) {
            previewChannelId = focusedChannelId?.takeIf { id -> channels.any { it.id == id } }
                ?: playingChannelId?.takeIf { id -> channels.any { it.id == id } }
                ?: channels.firstOrNull()?.id
        }
    }
    val previewChannel = if (channels.isEmpty()) {
        null
    } else {
        channels.firstOrNull { it.id == previewChannelId } ?: playingChannel
    }
    val previewNowNext = previewChannel?.let { nowNextMap[it.id] }
    // The selected category decides the fallback artwork (country flag / category art), not just
    // each channel's own guessed country.
    val selectedCategoryName = remember(tree, selectedCategoryId) { tree.byId(selectedCategoryId)?.label }
    val selectedCountryCode = remember(tree, selectedCategoryId) { tree.countryCodeForCategory(selectedCategoryId) }
    // The category chips (and their counts) come from the snapshot, but the channel window of the selected
    // category is built asynchronously afterwards. While it is missing although the category has channels,
    // this is still loading, not "empty". Gives up after a while so a truly broken window does not shimmer forever.
    val selectedCategoryCount = remember(tree, selectedCategoryId) { tree.byId(selectedCategoryId)?.count ?: 0 }
    val channelWindowPending = channels.isEmpty() && selectedCategoryCount > 0
    var channelWindowPendingExpired by remember(selectedCategoryId) { mutableStateOf(false) }
    LaunchedEffect(selectedCategoryId, channelWindowPending) {
        channelWindowPendingExpired = false
        if (channelWindowPending) {
            delay(10_000L)
            channelWindowPendingExpired = true
        }
    }
    val showChannelsLoading = isLoadingChannels || (channelWindowPending && !channelWindowPendingExpired)
    val emptyCategoryMessage = when {
        channels.isNotEmpty() -> null
        showChannelsLoading -> stringResource(R.string.live_loading_channels)
        selectedCategoryId == "fav" -> stringResource(R.string.live_empty_no_favorites)
        else -> stringResource(R.string.live_empty_no_channels_category)
    }
    val previewFallbackArtwork = remember(
        previewChannel?.source,
        selectedCountryCode,
        selectedCategoryName,
    ) {
        previewChannel?.let { channel ->
            liveChannelFallbackArtwork(channel.source, selectedCountryCode, selectedCategoryName)
        }
    }
    val previewBackdropUrl by produceState<String?>(
        initialValue = null,
        previewChannel?.id,
        previewNowNext?.now?.startUtcMillis,
        previewNowNext?.now?.endUtcMillis,
        previewNowNext?.now?.title,
        previewNowNext?.now?.description,
    ) {
        value = null
        val program = previewNowNext?.now?.takeIf { it.title.isNotBlank() } ?: return@produceState
        delay(200L)
        value = lookupBackdrop(program)
    }
    val previewProgramLogoUrl by produceState<String?>(
        initialValue = null,
        previewChannel?.id,
        previewNowNext?.now?.startUtcMillis,
        previewNowNext?.now?.endUtcMillis,
        previewNowNext?.now?.title,
        previewNowNext?.now?.description,
    ) {
        value = null
        val program = previewNowNext?.now?.takeIf { it.title.isNotBlank() } ?: return@produceState
        delay(200L)
        value = lookupLogo(program)
    }
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(HeroHeight)
                .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true),
                contentAlignment = Alignment.Center,
            ) {
                HeroVideoCard(
                    exoPlayer = exoPlayer,
                    channel = playingChannel,
                    isFullScreen = isFullScreen,
                    videoOutputEnabled = previewVideoEnabled,
                    isBuffering = isBuffering,
                    focusRequester = heroFocusRequester,
                    onClick = onOpenFullscreen,
                    onMoveUp = onMoveUpFromCategory,
                    onMoveDown = { runCatching { categoryFocusRequester.requestFocus() } },
                    modifier = Modifier.fillMaxSize(),
                )
                if (showChannelsLoading && channels.isEmpty()) {
                    LoadingIndicator(size = 40.dp)
                }
            }
            HeroInfoPanel(
                channel = previewChannel,
                clockTickMillis = guideClockMillis,
                nowNext = previewNowNext,
                isFavorite = previewChannel?.id?.let { it in favoriteSet } == true,
                backdropUrl = previewBackdropUrl,
                fallbackBackdropUrl = previewFallbackArtwork?.assetPath,
                programLogoUrl = previewProgramLogoUrl,
                titleTextSize = titleTextSize,
                descriptionTextSize = descriptionTextSize,
                emptyMessage = emptyCategoryMessage,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }

        NetflixCategoryChipRow(
            tree = tree,
            hiddenGroups = hiddenGroups,
            groupOrder = groupOrder,
            selectedId = selectedCategoryId,
            onSelect = onSelectCategory,
            onOpenSearch = onOpenSearch,
            onFocused = onCategoryFocused,
            onMoveUp = { runCatching { heroFocusRequester.requestFocus() } },
            onMoveDown = {
                onMoveDownToChannels()
                railFocusPending = true
                railEntrySignal += 1
            },
            focusRequester = categoryFocusRequester,
            focusSelectedCategorySignal = focusSelectedCategorySignal,
            chipEntrySignal = chipEntrySignal,
            onHideCategory = onHideCategory,
            onUnhideCategory = onUnhideCategory,
            onMoveCategoryUp = onMoveCategoryUp,
            onMoveCategoryToTop = onMoveCategoryToTop,
            onMoveCategoryDown = onMoveCategoryDown,
            reorderCategoryId = reorderCategoryId,
            onStartReorder = onStartReorderCategory,
            modifier = Modifier
                .fillMaxWidth()
                .height(CategoryRowHeight),
        )

        NetflixChannelRail(
            channels = channels,
            playingChannelId = playingChannelId,
            focusedChannelId = focusedChannelId,
            nowNextMap = nowNextMap,
            favoriteSet = favoriteSet,
            clockTickMillis = guideClockMillis,
            selectedCountryCode = selectedCountryCode,
            selectedCategoryName = selectedCategoryName,
            lookupBackdrop = lookupBackdrop,
            onChannelFocused = { channel ->
                previewChannelId = channel.id
                onChannelFocused(channel)
            },
            onChannelSelected = onChannelSelected,
            onFavoriteToggle = onFavoriteToggle,
            variantCountFor = variantCountFor,
            onOpenVariants = onOpenVariants,
            onChannelMenu = onChannelMenu,
            onMoveUp = { chipEntrySignal += 1 },
            focusSelectedChannelSignal = focusSelectedChannelSignal,
            railEntrySignal = railEntrySignal,
            railFocusPending = railFocusPending,
            onRailFocusSettled = { railFocusPending = false },
            emptyMessage = emptyCategoryMessage,
            isLoading = showChannelsLoading,
            reorderChannelId = reorderChannelId,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 8.dp, bottom = 4.dp),
        )
    }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroVideoCard(
    exoPlayer: ExoPlayer,
    channel: EnrichedChannel?,
    isFullScreen: Boolean,
    videoOutputEnabled: Boolean,
    isBuffering: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // SurfaceView instead of TextureView: video frames go to their own hardware layer and no longer
    // depend on the UI thread finishing its frame, so scrolling the channel rail cannot starve them.
    val surfaceViewRef = remember { mutableStateOf<android.view.SurfaceView?>(null) }
    var firstFrameRendered by remember(exoPlayer, videoOutputEnabled) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }

    DisposableEffect(exoPlayer, videoOutputEnabled, surfaceViewRef.value) {
        val surfaceView = surfaceViewRef.value
        firstFrameRendered = false
        if (videoOutputEnabled && surfaceView != null) {
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    firstFrameRendered = true
                }

                override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                    firstFrameRendered = false
                }
            }
            exoPlayer.addListener(listener)
            exoPlayer.setVideoSurfaceView(surfaceView)
            onDispose {
                exoPlayer.removeListener(listener)
                runCatching { exoPlayer.clearVideoSurfaceView(surfaceView) }
            }
        } else {
            onDispose { }
        }
    }
    // Covers the video (channel logo on black) until the first frame has been rendered.
    val coverAlpha by animateFloatAsState(
        targetValue = if (videoOutputEnabled && firstFrameRendered) 0f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "hero-video-cover",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(HeroCornerRadius))
            .background(Color.Black)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) LiveColors.FocusRing else Color.Transparent,
                shape = RoundedCornerShape(HeroCornerRadius),
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> {
                        onMoveUp()
                        true
                    }
                    Key.DirectionDown -> { onMoveDown(); true }
                    Key.DirectionCenter, Key.Enter -> { onClick(); true }
                    else -> false
                }
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                android.view.SurfaceView(ctx).also { sv ->
                    surfaceViewRef.value = sv
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (coverAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = coverAlpha }
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (channel != null) {
                    ChannelLogo(channel = channel, size = 72.dp, showBackground = false)
                }
            }
        }
        if (isBuffering && !isFullScreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                LoadingIndicator(size = 44.dp, color = LiveColors.Accent, strokeWidth = 3.dp)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroInfoPanel(
    channel: EnrichedChannel?,
    clockTickMillis: Long,
    nowNext: IptvNowNext?,
    isFavorite: Boolean,
    backdropUrl: String?,
    fallbackBackdropUrl: String?,
    programLogoUrl: String?,
    titleTextSize: String,
    descriptionTextSize: String,
    emptyMessage: String?,
    modifier: Modifier = Modifier,
) {
    val effectiveBackdropUrl = backdropUrl?.takeIf { it.isNotBlank() }
        ?: fallbackBackdropUrl?.takeIf { it.isNotBlank() }
    val backgroundLogoUrl = remember(channel?.logo) { safeChannelLogoUrl(channel?.logo) }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(HeroCornerRadius))
            .background(LiveColors.PanelDeep),
    ) {
        if (channel != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                channel.brandBg.copy(alpha = 0.72f),
                                LiveColors.PanelDeep,
                            )
                        )
                    )
            )
        }
        if (!effectiveBackdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = effectiveBackdropUrl, contentDescription = null, contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                // alpha as an image parameter: no offscreen layer for the large backdrop.
                alpha = 0.55f,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (!backgroundLogoUrl.isNullOrBlank()) {
            AsyncImage(
                model = backgroundLogoUrl,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                alpha = 0.26f,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.16f
                        scaleY = 1.16f
                    },
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(colors = listOf(
                LiveColors.PanelDeep.copy(alpha = 0.55f),
                LiveColors.PanelDeep.copy(alpha = 0.85f),
                LiveColors.PanelDeep.copy(alpha = 0.95f),
            ))
        ))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val group = channel?.source?.group?.takeIf { it.isNotBlank() }
                Column(modifier = Modifier.weight(1f)) {
                    channel?.name?.takeIf { it.isNotBlank() }?.let { channelName ->
                        Text(
                            text = channelName,
                            style = LiveType.ChannelName.copy(
                                color = LiveColors.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!group.isNullOrBlank()) {
                        Text(
                            text = liveCategoryLabel(group),
                            style = LiveType.SectionTag.copy(color = LiveColors.FgDim, fontSize = 9.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (isFavorite) {
                    Icon(imageVector = Icons.Filled.Star, contentDescription = null,
                        tint = LiveColors.Accent, modifier = Modifier.size(13.dp))
                }
                if (channel != null) {
                    ChannelLogo(
                        channel = channel,
                        size = 36.dp,
                        showBackground = false,
                        imagePadding = 1.dp,
                    )
                } else {
                    Spacer(Modifier.size(36.dp))
                }
            }

            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(LiveColors.Divider))

            val nowProgram = nowNext?.now
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (emptyMessage == null) {
                    Text(text = stringResource(R.string.live_badge_now), style = LiveType.SectionTag.copy(color = LiveColors.Accent))
                }
                if (!programLogoUrl.isNullOrBlank() && emptyMessage == null && nowProgram != null) {
                    AsyncImage(
                        model = programLogoUrl,
                        contentDescription = nowProgram.title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        modifier = Modifier.width(260.dp).height(32.dp),
                    )
                } else {
                    Text(
                        text = emptyMessage
                            ?: nowProgram?.title
                            ?: stringResource(R.string.live_empty_no_programme),
                        style = LiveType.ProgramTitle.copy(
                            color = LiveColors.Fg,
                            fontSize = liveTvInfoTitleFontSize(titleTextSize)
                        ),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                val desc = nowProgram?.description?.trim().orEmpty().ifBlank {
                    if (emptyMessage == null && nowProgram == null) {
                        stringResource(R.string.live_empty_no_programme_description)
                    } else {
                        ""
                    }
                }
                if (desc.isNotBlank()) {
                    Text(
                        text = desc,
                        style = LiveType.BodySynopsis.copy(
                            color = LiveColors.FgDim,
                            fontSize = liveTvInfoDescriptionFontSize(descriptionTextSize)
                        ),
                        maxLines = liveTvInfoDescriptionMaxLines(descriptionTextSize),
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (nowProgram != null) {
                    val progress = ((clockTickMillis - nowProgram.startUtcMillis).toFloat() /
                        (nowProgram.endUtcMillis - nowProgram.startUtcMillis).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    val minsLeft = ((nowProgram.endUtcMillis - clockTickMillis) / 60_000L).coerceAtLeast(0L)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${formatClock(nowProgram.startUtcMillis)} – ${formatClock(nowProgram.endUtcMillis)}",
                            style = LiveType.TimeMono.copy(color = LiveColors.FgMute),
                        )
                        if (minsLeft > 0L) {
                            Text("·", style = LiveType.TimeMono.copy(color = LiveColors.FgMute))
                            Text(stringResource(R.string.live_label_minutes_left, minsLeft), style = LiveType.TimeMono.copy(color = LiveColors.Accent))
                        }
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        color = LiveColors.Accent,
                        trackColor = LiveColors.Panel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp)),
                    )
                }
            }

            val upcoming = remember(nowNext) { collectUpcoming(nowNext).take(HeroUpcomingMax) }
            if (upcoming.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.live_label_upcoming).uppercase(),
                        style = LiveType.SectionTag.copy(color = LiveColors.Accent, fontSize = 8.sp),
                    )
                    upcoming.forEach { program ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = formatClock(program.startUtcMillis),
                                style = LiveType.TimeMono.copy(color = LiveColors.FgDim, fontSize = 9.sp),
                                modifier = Modifier.width(40.dp),
                            )
                            Text(
                                text = program.title,
                                style = LiveType.CellTitle.copy(color = LiveColors.Fg, fontSize = 9.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val startsInMinutes = ((program.startUtcMillis - clockTickMillis) / 60_000L)
                                .coerceAtLeast(0L)
                            Text(
                                text = stringResource(R.string.live_label_starts_in_min, startsInMinutes),
                                style = LiveType.TimeMono.copy(color = LiveColors.Accent, fontSize = 8.sp),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

private fun collectUpcoming(nowNext: IptvNowNext?): List<IptvProgram> {
    if (nowNext == null) return emptyList()
    val list = ArrayList<IptvProgram>(6)
    nowNext.next?.let(list::add)
    nowNext.later?.let(list::add)
    list.addAll(nowNext.upcoming)
    return list.distinctBy { it.startUtcMillis to it.title }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NetflixCategoryChipRow(
    tree: LiveCategoryTree,
    hiddenGroups: Set<String>,
    groupOrder: List<String>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onFocused: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    focusRequester: FocusRequester,
    focusSelectedCategorySignal: Int,
    chipEntrySignal: Int,
    onHideCategory: (String?, String) -> Unit = { _, _ -> },
    onUnhideCategory: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryUp: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryToTop: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryDown: (String?, String) -> Unit = { _, _ -> },
    reorderCategoryId: String? = null,
    onStartReorder: ((String, String?, String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val items = rememberNetflixCategoryItems(tree, hiddenGroups, groupOrder)
    var menuItem by remember { mutableStateOf<NetflixCategoryItem?>(null) }
    menuItem?.let { target ->
        val groupName = target.groupName
        if (groupName != null) {
            GroupCategoryMenuDialog(
                label = target.label,
                playlistId = target.playlistId,
                groupName = groupName,
                hidden = target.hidden,
                onHide = onHideCategory,
                onUnhide = onUnhideCategory,
                onMoveUp = onMoveCategoryUp,
                onMoveToTop = onMoveCategoryToTop,
                onMoveDown = onMoveCategoryDown,
                onDismiss = { menuItem = null },
                onReorder = onStartReorder?.let { start -> { playlistId, group -> start(target.id, playlistId, group) } },
            )
        }
    }
    val listState = rememberLazyListState()
    val selectedCategoryIndex = remember(items, selectedId) {
        items.indexOfFirst { it.id == selectedId }
    }
    // Index des fokussierten Chips (0 = Suche); beim Verlassen der Leiste wieder offen.
    var focusedChipIndex by remember { mutableIntStateOf(-1) }
    // Set while focus is handed to the active chip from outside; a chip already in view must not slide then.
    var entryFocusPending by remember { mutableStateOf(false) }
    // Rearrange mode: the moved chip keeps the focus; the focus effect below slides it into the first slot.
    val reorderChipRequester = remember { FocusRequester() }
    // Chip that held the focus when it went down to the channels; Up returns there so the row stays put.
    var lastChipId by remember { mutableStateOf<String?>(null) }
    val returnChipRequester = remember { FocusRequester() }
    val reorderChipIndex = reorderCategoryId?.let { id -> items.indexOfFirst { it.id == id } } ?: -1
    LaunchedEffect(reorderCategoryId, reorderChipIndex) {
        if (reorderChipIndex < 0) return@LaunchedEffect
        focusedChipIndex = reorderChipIndex + 1
        repeat(20) {
            if (runCatching { reorderChipRequester.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50L)
        }
    }
    // The row only scrolls when the focused chip would leave the screen, and then by the missing part.
    // Sliding every focused chip into the first slot made the first step to the right and the second step to
    // the left shift the whole row by several chips.
    // Full width of the row; the layout info's viewport size leaves out the (very wide) end padding.
    var rowWidthPx by remember { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val chipScope = rememberCoroutineScope()
    // Item offsets are relative to the padded content start, not to the row's edge.
    val edgeMarginPx = with(LocalDensity.current) { ChannelRailStartPadding.roundToPx() }
    var stepping by remember { mutableStateOf(false) }
    // Focus search cannot reach a chip that is not composed yet: scroll it in first, then move focus.
    val stepChip: (Int) -> Boolean = step@{ dir ->
        val current = focusedChipIndex
        val target = current + dir
        if (current < 0 || target < 0 || target > items.size) return@step false
        if (stepping) return@step true
        val info = listState.layoutInfo
        if (info.visibleItemsInfo.any { it.index == target }) return@step false
        val currentItem = info.visibleItemsInfo.firstOrNull { it.index == current }
        val step = ((currentItem?.size ?: 200) + info.mainAxisItemSpacing).toFloat()
        stepping = true
        chipScope.launch {
            try {
                listState.animateHomeScrollDelta(deltaPx = if (dir > 0) step else -step, durationMillis = 120)
                withFrameNanos { }
                focusManager.moveFocus(if (dir > 0) FocusDirection.Right else FocusDirection.Left)
            } finally {
                stepping = false
            }
        }
        true
    }
    LaunchedEffect(focusedChipIndex) {
        val target = focusedChipIndex
        if (target < 0) return@LaunchedEffect
        entryFocusPending = false
        if (rowWidthPx <= 0) return@LaunchedEffect
        repeat(3) {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            val item = visible.firstOrNull { it.index == target }
            val minEdge = 0
            val maxEdge = rowWidthPx - 2 * edgeMarginPx
            val delta = when {
                item != null && item.offset < minEdge -> (item.offset - minEdge).toFloat()
                item != null && item.offset + item.size > maxEdge -> (item.offset + item.size - maxEdge).toFloat()
                item != null -> 0f
                visible.isEmpty() -> {
                    runCatching { listState.scrollToItem(target) }
                    return@LaunchedEffect
                }
                // Focus can reach a chip that is not laid out yet: step by the neighbour's width, or snap back.
                target > visible.last().index -> (visible.last().size + info.mainAxisItemSpacing).toFloat()
                else -> {
                    runCatching { listState.scrollToItem(target) }
                    return@LaunchedEffect
                }
            }
            if (delta == 0f) return@LaunchedEffect
            listState.animateHomeScrollDelta(deltaPx = delta, durationMillis = 150)
        }
    }
    // The active chip always sits in the first slot when the layout appears (home, fullscreen
    // return, settings) or the selection changes. While the user browses the row (a chip has
    // focus) the focus effect above owns the scroll position, so item-count updates must not
    // pull it back.
    var activeChipAligned by remember { mutableStateOf(false) }
    LaunchedEffect(selectedCategoryIndex, items.size) {
        if (selectedCategoryIndex < 0) return@LaunchedEffect
        if (focusedChipIndex >= 0) return@LaunchedEffect
        val target = selectedCategoryIndex + 1 // +1: the search chip comes first
        if (!activeChipAligned) {
            activeChipAligned = true
            runCatching { listState.scrollToItem(target) }
        } else {
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            if (item == null) {
                runCatching { listState.scrollToItem(target) }
            } else {
                listState.animateHomeScrollDelta(
                    deltaPx = item.offset.toFloat(),
                    durationMillis = 150,
                )
            }
        }
    }
    // Focus the chip only for a signal raised after this row appeared. A leftover signal from an
    // earlier visit used to pull focus off the channel rail when coming back from fullscreen.
    var handledCategorySignal by remember { mutableIntStateOf(focusSelectedCategorySignal) }
    // The requester sits on the selected chip only; when that chip was scrolled out of the row it
    // is not composed, so scroll it back before asking for focus.
    suspend fun focusSelectedChip() {
        if (selectedCategoryIndex >= 0) {
            val target = selectedCategoryIndex + 1
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                runCatching { listState.scrollToItem(target) }
            }
        }
        entryFocusPending = true
        repeat(20) {
            if (runCatching { focusRequester.requestFocus() }.isSuccess) return
            delay(50L)
        }
        entryFocusPending = false
    }
    LaunchedEffect(focusSelectedCategorySignal) {
        if (focusSelectedCategorySignal != handledCategorySignal) {
            handledCategorySignal = focusSelectedCategorySignal
            focusSelectedChip()
        }
    }
    var handledChipEntry by remember { mutableIntStateOf(chipEntrySignal) }
    LaunchedEffect(chipEntrySignal) {
        if (chipEntrySignal != handledChipEntry) {
            handledChipEntry = chipEntrySignal
            val returnIndex = when (val id = lastChipId) {
                null -> -1
                SearchChipId -> 0
                else -> items.indexOfFirst { it.id == id }.let { if (it >= 0) it + 1 else -1 }
            }
            // Only a chip that is still composed can take the focus without scrolling the row.
            if (returnIndex >= 0 && listState.layoutInfo.visibleItemsInfo.any { it.index == returnIndex }) {
                entryFocusPending = true
                repeat(20) {
                    if (runCatching { returnChipRequester.requestFocus() }.isSuccess) return@LaunchedEffect
                    delay(50L)
                }
                entryFocusPending = false
            } else {
                focusSelectedChip()
            }
        }
    }
    // When focus leaves the chip row, bring the active chip back into view so the row does not
    // stay scrolled to wherever the user browsed. Not when leaving downwards into the channel rail:
    // that animation ran at the same moment the rail snapped and made the pills jump on every
    // Down press. Coming back up, focusSelectedChip() scrolls the active chip into view itself.
    var rowFocused by remember { mutableStateOf(false) }
    var rowWasFocused by remember { mutableStateOf(false) }
    var leavingDownward by remember { mutableStateOf(false) }
    LaunchedEffect(focusedChipIndex) {
        // Any focus move inside the row means the Down press did not hand focus to the rail.
        if (focusedChipIndex >= 0) leavingDownward = false
    }
    LaunchedEffect(rowFocused) {
        if (rowFocused) {
            rowWasFocused = true
        } else if (rowWasFocused) {
            rowWasFocused = false
            if (selectedCategoryIndex < 0) return@LaunchedEffect
            if (leavingDownward) {
                leavingDownward = false
                // Down into the rail: the row must not move at all; any scroll here made the pills jump
                // sideways on every Down press, and Up returns to the chip that was left.
                return@LaunchedEffect
            }
            val target = selectedCategoryIndex + 1
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            if (item == null) {
                runCatching { listState.animateScrollToItem(target) }
            } else {
                listState.animateHomeScrollDelta(
                    deltaPx = item.offset.toFloat(),
                    durationMillis = 150,
                )
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScrollBringIntoViewSpec) {
    BoxWithConstraints(modifier = modifier.arvioManualBringIntoViewBoundary()) {
        LazyRow(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { rowWidthPx = it.width }
                .onFocusChanged {
                    rowFocused = it.hasFocus
                    if (!it.hasFocus) focusedChipIndex = -1
                },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(
                start = ChannelRailStartPadding,
                end = (maxWidth - ChannelRailStartPadding - 120.dp).coerceAtLeast(0.dp),
            ),
            verticalAlignment = Alignment.CenterVertically,
            userScrollEnabled = false,
        ) {
            item(key = "search") {
                NetflixChip(
                    label = stringResource(R.string.live_label_search_channels),
                    count = null, isSelected = false,
                    onFocused = { focusedChipIndex = 0; lastChipId = SearchChipId; onFocused() }, onClick = onOpenSearch,
                    onKeyMoveUp = { leavingDownward = false; onMoveUp() },
                    onKeyMoveDown = { leavingDownward = true; onMoveDown() },
                    onKeyMoveSide = stepChip,
                    focusRequester = if (selectedCategoryIndex < 0) focusRequester else null,
                    extraFocusRequester = if (lastChipId == SearchChipId) returnChipRequester else null,
                    iconContent = {
                        Icon(imageVector = Icons.Filled.Search, contentDescription = null,
                            tint = LiveColors.FgDim, modifier = Modifier.size(13.dp))
                    },
                )
            }
            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                NetflixChip(
                    label = item.label, count = item.count, isSelected = item.id == selectedId,
                    onFocused = { focusedChipIndex = index + 1; lastChipId = item.id; onFocused() },
                    onClick = {
                        val groupName = item.groupName
                        if (item.hidden && groupName != null) onUnhideCategory(item.playlistId, groupName)
                        else {
                            // Focus goes on to the channel rail, like a Down press.
                            leavingDownward = true
                            onSelect(item.id)
                        }
                    },
                    onLongClick = if (item.groupName != null) ({ menuItem = item }) else null,
                    onKeyMoveUp = { leavingDownward = false; onMoveUp() },
                    onKeyMoveDown = { leavingDownward = true; onMoveDown() },
                    onKeyMoveSide = stepChip,
                    focusRequester = if (item.id == selectedId) focusRequester else null,
                    extraFocusRequester = when (item.id) {
                        reorderCategoryId -> reorderChipRequester
                        lastChipId -> returnChipRequester
                        else -> null
                    },
                    iconContent = when {
                        item.id == "fav" -> {
                            {
                                Icon(imageVector = Icons.Filled.Star, contentDescription = null,
                                    tint = LiveColors.FgDim, modifier = Modifier.size(13.dp))
                            }
                        }
                        item.hidden || item.id == HIDDEN_CHANNELS_CATEGORY_ID -> {
                            {
                                Icon(imageVector = Icons.Filled.VisibilityOff, contentDescription = null,
                                    tint = LiveColors.FgDim, modifier = Modifier.size(13.dp))
                            }
                        }
                        else -> null
                    },
                )
            }
        }
    }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NetflixChip(
    label: String, count: Int?, isSelected: Boolean,
    onFocused: () -> Unit, onClick: () -> Unit,
    onKeyMoveUp: () -> Unit, onKeyMoveDown: () -> Unit,
    onKeyMoveSide: (Int) -> Boolean,
    focusRequester: FocusRequester?,
    iconContent: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    extraFocusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var centerLongPressHandled by remember { mutableStateOf(false) }
    val bg = when {
        focused -> LiveColors.PanelRaised
        isSelected -> LiveColors.Accent.copy(alpha = 0.32f)
        else -> LiveColors.Panel
    }
    val fg = when { focused -> LiveColors.Fg; isSelected -> LiveColors.Fg; else -> LiveColors.FgDim }
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(width = if (focused) 2.dp else 1.dp,
                color = if (focused) LiveColors.Accent else LiveColors.Accent.copy(alpha = 0.42f),
                shape = RoundedCornerShape(999.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (extraFocusRequester != null) Modifier.focusRequester(extraFocusRequester) else Modifier)
            .onFocusChanged { focused = it.hasFocus; if (it.hasFocus) onFocused() }
            // Held OK / Menu opens the category menu; the click then fires on key release instead.
            .then(
                if (onLongClick == null) Modifier else Modifier.onPreviewKeyEvent { ev ->
                    val isCenterKey = ev.key == Key.DirectionCenter || ev.key == Key.Enter
                    when {
                        ev.type == KeyEventType.KeyDown && ev.key == Key.Menu -> {
                            onLongClick(); true
                        }
                        isCenterKey && ev.type == KeyEventType.KeyDown -> {
                            if (ev.nativeKeyEvent.repeatCount >= 1 && !centerLongPressHandled) {
                                centerLongPressHandled = true
                                onLongClick()
                            }
                            true
                        }
                        isCenterKey && ev.type == KeyEventType.KeyUp -> {
                            if (centerLongPressHandled) centerLongPressHandled = false else onClick()
                            true
                        }
                        else -> false
                    }
                }
            )
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.DirectionUp -> { onKeyMoveUp(); true }
                    Key.DirectionDown -> { onKeyMoveDown(); true }
                    Key.DirectionRight -> onKeyMoveSide(1)
                    Key.DirectionLeft -> onKeyMoveSide(-1)
                    Key.DirectionCenter, Key.Enter -> { onClick(); true }
                    else -> false
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (iconContent != null) iconContent()
        Text(text = label, style = LiveType.CatLabel.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null && count > 0) {
            Text(text = count.toString(), style = LiveType.NumberMono.copy(color = fg.copy(alpha = 0.7f)))
        }
    }
}

@Composable
private fun rememberNetflixCategoryItems(
    tree: LiveCategoryTree,
    hiddenGroups: Set<String>,
    groupOrder: List<String>,
): List<NetflixCategoryItem> {
    // Resolve labels at Composable scope before entering remember.
    val allTop = tree.top.map { it to liveCategoryLabel(it.label) }
    val orderedGlobal = remember(tree.global.categories, hiddenGroups, groupOrder) {
        val orderByKey = groupOrder.withIndex().associate { (index, key) -> key to index }
        tree.global.categories
            .withIndex()
            .filter { (_, category) ->
                val playlistId = category.playlistId
                val groupName = category.playlistGroupName
                playlistId == null || groupName == null ||
                    com.arflix.tv.data.model.PlaylistGroupKey.build(playlistId, groupName) !in hiddenGroups
            }
            .sortedWith(
                compareBy<IndexedValue<LiveCategory>> { (_, category) ->
                    val playlistId = category.playlistId
                    val groupName = category.playlistGroupName
                    if (playlistId == null || groupName == null) {
                        Int.MAX_VALUE
                    } else {
                        orderByKey[com.arflix.tv.data.model.PlaylistGroupKey.build(playlistId, groupName)]
                            ?: Int.MAX_VALUE
                    }
                }.thenBy { it.index }
            )
            .map { it.value }
    }
    val allGlobal = orderedGlobal.map { it to liveCategoryLabel(it.label) }
    val allCountries = tree.countries.categories.map { it to liveCategoryLabel(it.label) }
    val allAdult = tree.adult.categories.map { it to liveCategoryLabel(it.label) }
    return remember(tree, orderedGlobal) {
        buildList {
            allTop.forEach { (cat, label) -> add(NetflixCategoryItem(cat.id, label, cat.count)) }
            allGlobal.forEach { (cat, label) ->
                add(NetflixCategoryItem(cat.id, label, cat.count, cat.playlistId, cat.playlistGroupName))
            }
            allCountries.forEach { (cat, label) -> add(NetflixCategoryItem(cat.id, label, cat.count)) }
            allAdult.forEach { (cat, label) -> add(NetflixCategoryItem(cat.id, label, cat.count)) }
        }.distinctBy { it.id }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NetflixChannelRail(
    channels: List<EnrichedChannel>,
    playingChannelId: String?,
    focusedChannelId: String?,
    nowNextMap: Map<String, IptvNowNext>,
    favoriteSet: Set<String>,
    clockTickMillis: Long,
    selectedCountryCode: String?,
    selectedCategoryName: String?,
    lookupBackdrop: suspend (IptvProgram) -> String?,
    onChannelFocused: (EnrichedChannel) -> Unit,
    onChannelSelected: (EnrichedChannel) -> Unit,
    onFavoriteToggle: (String) -> Unit,
    variantCountFor: (EnrichedChannel) -> Int,
    onOpenVariants: (EnrichedChannel) -> Unit,
    onChannelMenu: (EnrichedChannel) -> Unit,
    onMoveUp: () -> Unit,
    focusSelectedChannelSignal: Int,
    railEntrySignal: Int,
    railFocusPending: Boolean,
    onRailFocusSettled: () -> Unit,
    emptyMessage: String?,
    isLoading: Boolean = false,
    reorderChannelId: String? = null,
    modifier: Modifier = Modifier,
) {
    if (channels.isEmpty()) {
        if (isLoading) {
            NetflixChannelSkeletonRail(modifier = modifier)
            return
        }
        Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
            Text(text = emptyMessage ?: stringResource(R.string.live_empty_no_channels_category),
                style = LiveType.CatLabel.copy(color = LiveColors.FgMute),
                modifier = Modifier.padding(horizontal = 32.dp))
        }
        return
    }
    val listState = rememberLazyListState()
    val focusRequesters = remember { LinkedHashMap<String, FocusRequester>() }
    val anchorId = focusedChannelId ?: playingChannelId
    val anchorIndex = remember(channels, anchorId) {
        channels.indexOfFirst { it.id == anchorId }.takeIf { it >= 0 } ?: 0
    }
    // rememberUpdatedState: anchorIndex NOT in key set → browsing never re-triggers a scroll snap.
    val latestAnchorIndex by rememberUpdatedState(anchorIndex)
    val channelWindowKey = remember(channels) {
        "${channels.size}:${channels.firstOrNull()?.id.orEmpty()}:${channels.lastOrNull()?.id.orEmpty()}"
    }
    // Index der zuletzt fokussierten Karte; nach einem Kategoriewechsel wieder offen.
    var focusedIndex by remember(channelWindowKey) { mutableIntStateOf(-1) }
    val density = LocalDensity.current
    val cardSpanPx = with(density) { (channelCardWidth() + channelCardSpacing()).toPx().coerceAtLeast(1f) }
    LaunchedEffect(channelWindowKey) {
        // While a channel is being moved, the rail follows it instead of jumping back to the playing one.
        if (reorderChannelId != null) return@LaunchedEffect
        runCatching { listState.scrollToItem(latestAnchorIndex.coerceAtLeast(0)) }
    }
    // Fokussierte Karte immer in den ersten Slot schieben, damit links und rechts sichtbar weitergeht.
    LaunchedEffect(focusedIndex) {
        val target = focusedIndex
        if (target < 0 || target >= channels.size) return@LaunchedEffect
        val first = listState.firstVisibleItemIndex
        val offset = listState.firstVisibleItemScrollOffset
        if (target == first && offset <= 1) return@LaunchedEffect
        if (abs(target - first) > 7) {
            listState.scrollToItem(target)
            return@LaunchedEffect
        }
        listState.animateHomeScrollDelta(
            deltaPx = (target - first) * cardSpanPx - offset,
            durationMillis = 150,
        )
        if (listState.firstVisibleItemIndex != target || abs(listState.firstVisibleItemScrollOffset) > 6) {
            listState.scrollToItem(target)
        }
    }
    // keepRailPosition: entering from the chip row lands on the card the user left (already at the first slot)
    // instead of scrolling back to the playing channel.
    suspend fun requestAnchorFocus(keepRailPosition: Boolean = false): Boolean {
        val index = focusedIndex.takeIf { keepRailPosition && it in channels.indices }
            ?: latestAnchorIndex.coerceAtLeast(0)
        val id = channels.getOrNull(index)?.id
        // Focus the anchor where the rail already shows it. The old unconditional snap to the first slot moved
        // the rail away from its resting position and the focus effect moved it back, which disposed and
        // recomposed about four cards (each with image painters) on every Down press.
        val composedNow = id?.let { focusRequesters[it] }
        if (composedNow != null && runCatching { composedNow.requestFocus() }.isSuccess) return true
        runCatching { listState.scrollToItem(index) }
        // Then retry; a wait before the first attempt made every Down press feel laggy.
        repeat(40) {
            val req = id?.let { focusRequesters[it] }
            if (req != null && runCatching { req.requestFocus() }.isSuccess) {
                return true
            }
            delay(50L)
        }
        return false
    }
    LaunchedEffect(focusSelectedChannelSignal) {
        if (focusSelectedChannelSignal > 0) requestAnchorFocus()
    }
    val reorderIndex = reorderChannelId?.let { id -> channels.indexOfFirst { it.id == id } } ?: -1
    LaunchedEffect(reorderChannelId, reorderIndex) {
        if (reorderIndex < 0) return@LaunchedEffect
        focusedIndex = reorderIndex
        repeat(20) {
            val requester = reorderChannelId?.let { focusRequesters[it] }
            if (requester != null && runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50L)
        }
    }
    LaunchedEffect(railEntrySignal, railFocusPending, channelWindowKey) {
        if (railFocusPending && requestAnchorFocus(keepRailPosition = true)) {
            onRailFocusSettled()
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScrollBringIntoViewSpec) {
    BoxWithConstraints(modifier = modifier.arvioManualBringIntoViewBoundary()) {
        // Ende so breit, dass auch die letzte Karte in den ersten Slot rutschen kann.
        val railEndPadding = (maxWidth - ChannelRailStartPadding - channelCardWidth())
            .coerceAtLeast(channelCardWidth() + 30.dp)
        LazyRow(
            state = listState, modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(channelCardSpacing()),
            contentPadding = PaddingValues(start = ChannelRailStartPadding, end = railEndPadding),
            verticalAlignment = Alignment.CenterVertically,
            userScrollEnabled = false,
        ) {
            itemsIndexed(channels, key = { _, ch -> ch.id }) { index, ch ->
                val requester = remember(ch.id) { FocusRequester() }
                DisposableEffect(ch.id, requester) {
                    focusRequesters[ch.id] = requester
                    onDispose { if (focusRequesters[ch.id] === requester) focusRequesters.remove(ch.id) }
                }
                NetflixChannelCard(
                    channel = ch,
                    nowNext = nowNextMap[ch.id],
                    clockTickMillis = clockTickMillis,
                    isPlaying = ch.id == playingChannelId,
                    isFavorite = ch.id in favoriteSet,
                    selectedCountryCode = selectedCountryCode,
                    selectedCategoryName = selectedCategoryName,
                    lookupBackdrop = lookupBackdrop,
                    onFocused = {
                        focusedIndex = index
                        onChannelFocused(ch)
                    },
                    onClick = { onChannelSelected(ch) },
                    onLongPress = { onChannelMenu(ch) },
                    onKeyMoveUp = onMoveUp,
                    modifier = Modifier.focusRequester(requester),
                )
            }
        }
    }
    }
}

@Composable
private fun NetflixChannelSkeletonRail(modifier: Modifier = Modifier) {
    LazyRow(
        modifier = modifier,
        userScrollEnabled = false,
        horizontalArrangement = Arrangement.spacedBy(channelCardSpacing()),
        contentPadding = PaddingValues(start = ChannelRailStartPadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(count = 8, key = { "skeleton_$it" }) {
            SkeletonBox(
                modifier = Modifier
                    .width(channelCardWidth())
                    .aspectRatio(16f / 9f),
                shape = RoundedCornerShape(8.dp),
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NetflixChannelCard(
    channel: EnrichedChannel,
    nowNext: IptvNowNext?,
    clockTickMillis: Long,
    isPlaying: Boolean,
    isFavorite: Boolean,
    selectedCountryCode: String?,
    selectedCategoryName: String?,
    lookupBackdrop: suspend (IptvProgram) -> String?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onKeyMoveUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var centerLongPressHandled by remember { mutableStateOf(false) }
    val now = nowNext?.now
    val progress = now?.let {
        ((clockTickMillis - it.startUtcMillis).toFloat() /
            (it.endUtcMillis - it.startUtcMillis).coerceAtLeast(1L)).coerceIn(0f, 1f)
    } ?: 0f
    val minsLeft = now?.let { ((it.endUtcMillis - clockTickMillis) / 60_000L).coerceAtLeast(0L) }
    val backgroundLogoUrl = remember(channel.logo) { safeChannelLogoUrl(channel.logo) }
    val fallbackArtwork = remember(channel.source, selectedCountryCode, selectedCategoryName) {
        liveChannelFallbackArtwork(channel.source, selectedCountryCode, selectedCategoryName)
    }

    // Async artwork for the current program; shared with Home through MediaRepository.
    val cardBackdropUrl by produceState<String?>(
        initialValue = null,
        channel.id,
        now?.startUtcMillis,
        now?.endUtcMillis,
        now?.title,
        now?.description,
    ) {
        value = null
        val program = now?.takeIf { it.title.isNotBlank() } ?: return@produceState
        delay(200L)
        value = lookupBackdrop(program)
    }

    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .width(channelCardWidth())
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(when {
                focused -> LiveColors.PanelRaised
                isPlaying -> LiveColors.FocusBg
                else -> LiveColors.PanelDeep
            })
            .border(
                width = if (focused) 1.5.dp else if (isPlaying) 1.dp else 0.dp,
                color = when {
                    focused -> LiveColors.FocusRing
                    isPlaying -> LiveColors.Accent.copy(alpha = 0.55f)
                    else -> Color.Transparent
                },
                shape = shape,
            )
            .onFocusChanged { focused = it.hasFocus; if (it.hasFocus) onFocused() }
            // No separate .focusable(): combinedClickable is already focusable. A second focus
            // target made the first OK press only move focus instead of clicking.
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                    onKeyMoveUp(); return@onPreviewKeyEvent true
                }
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Menu) {
                    onLongPress(); return@onPreviewKeyEvent true
                }
                val isCenterKey = ev.key == Key.DirectionCenter || ev.key == Key.Enter
                if (isCenterKey && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount >= 1) {
                    if (!centerLongPressHandled) {
                        centerLongPressHandled = true
                        onLongPress()
                    }
                    return@onPreviewKeyEvent true
                }
                if (isCenterKey && ev.type == KeyEventType.KeyUp && centerLongPressHandled) {
                    centerLongPressHandled = false
                    return@onPreviewKeyEvent true
                }
                false
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            channel.brandBg.copy(alpha = 0.72f),
                            LiveColors.PanelDeep,
                        )
                    )
                )
        )
        if (!cardBackdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = cardBackdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.52f,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (cardBackdropUrl.isNullOrBlank() && fallbackArtwork?.assetPath != null) {
            AsyncImage(
                model = fallbackArtwork.assetPath,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.58f,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (cardBackdropUrl.isNullOrBlank() && fallbackArtwork == null && !backgroundLogoUrl.isNullOrBlank()) {
            AsyncImage(
                model = backgroundLogoUrl,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                alpha = 0.26f,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.16f
                        scaleY = 1.16f
                    },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Color.Black.copy(
                        alpha = if (cardBackdropUrl.isNullOrBlank() && fallbackArtwork == null) 0.22f else 0.12f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.52f to LiveColors.PanelDeep.copy(alpha = 0.52f),
                        1f to LiveColors.PanelDeep.copy(alpha = 0.98f),
                    )
                )
        )
        if (!backgroundLogoUrl.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isFavorite) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = null,
                        tint = LiveColors.Accent,
                        modifier = Modifier.size(13.dp),
                    )
                }
                AsyncImage(
                    model = backgroundLogoUrl,
                    contentDescription = channel.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(if (!cardBackdropUrl.isNullOrBlank()) 38.dp else 58.dp),
                )
            }
        } else if (isFavorite) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = LiveColors.Accent,
                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).size(13.dp),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .background(LiveColors.LiveRed, RoundedCornerShape(3.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            Text(
                text = stringResource(R.string.live_badge_live),
                style = LiveType.Badge.copy(color = Color.White, fontSize = 7.sp),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (LocalShowChannelNumbers.current) {
                    Text(
                        text = channel.displayNumber(),
                        style = LiveType.NumberMono.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp),
                        maxLines = 1,
                    )
                }
                Text(
                    text = channel.name,
                    style = LiveType.ChannelName.copy(
                        color = LiveColors.Accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(
                text = now?.title ?: stringResource(R.string.live_status_guide_pending),
                style = LiveType.ProgramTitle.copy(color = Color.White, fontSize = 9.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (now != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = formatClock(now.startUtcMillis),
                        style = LiveType.TimeMono.copy(color = Color.White.copy(alpha = 0.58f), fontSize = 7.sp),
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        color = LiveColors.Accent,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.weight(1f).height(2.dp).clip(RoundedCornerShape(99.dp)),
                    )
                    if (minsLeft != null && minsLeft > 0L) {
                        Text(
                            text = stringResource(R.string.live_label_minutes_left, minsLeft),
                            style = LiveType.TimeMono.copy(color = LiveColors.Accent, fontSize = 7.sp),
                        )
                    }
                }
            }
            val nextTitle = nowNext?.next?.title
            if (!nextTitle.isNullOrBlank()) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = LiveColors.Accent, fontWeight = FontWeight.Bold)) {
                            append(stringResource(R.string.live_badge_next))
                        }
                        append("  ")
                        withStyle(SpanStyle(color = Color.White.copy(alpha = 0.62f))) {
                            append(nextTitle)
                        }
                    },
                    style = LiveType.CellTitle.copy(fontSize = 7.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
