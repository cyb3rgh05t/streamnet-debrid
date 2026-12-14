package com.arflix.tv.ui.screens.tv.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.model.IptvNowNext
import com.arflix.tv.data.model.IptvProgram
import com.arflix.tv.ui.focus.arvioDpadFocusGroup
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val EpgPastWindowMinutes = 2 * 60
// Past 48h + future 48h: the guide shows a full ±48h span so users can scroll back
// for catch-up and forward to plan. The SQLite guide index keeps a wider window
// (past 48h / future 96h) so this data is already available without a refetch.
private const val EpgFutureWindowMinutes = 10 * 60
private const val CompactEpgPastWindowMinutes = 90
private const val CompactEpgFutureWindowMinutes = 6 * 60
private const val ChannelWindowPrefetchThreshold = 10

enum class EpgGridFocusMode {
    ChannelList,
    Epg,
}

/** Soft separator lines of the classic guide (header, channel column); the shared tokens are too strong here. */
@Composable
private fun epgSeparatorColor(): Color = LiveColors.Divider.copy(alpha = 0.16f)

private val FullGuideRenderWindow = GuideRenderWindow(0, Int.MAX_VALUE)

// The default bring-into-view spring needs about 25 frames per focus step; a short tween keeps held keys responsive.
@OptIn(ExperimentalFoundationApi::class)
private object EpgBringIntoViewSpec : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 140, easing = FastOutSlowInEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailingEdge = offset + size
        return when {
            offset >= 0f && trailingEdge <= containerSize -> 0f
            offset < 0f && trailingEdge > containerSize -> 0f
            kotlin.math.abs(offset) < kotlin.math.abs(trailingEdge - containerSize) -> offset
            else -> trailingEdge - containerSize
        }
    }
}

/**
 * EPG grid per spec §3.4.
 * Window: (now - 1h rounded to :30) → +9h = 10h wide.
 * Constants: 5dp/min, 150dp per 30min, rows 84dp tall.
 * Scroll sync: header ↔ body (horizontal) + channel column ↔ body (vertical).
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EpgGrid(
    channels: List<EnrichedChannel>,
    channelWindowOffset: Int = 0,
    totalChannelCount: Int = channels.size,
    clockTickMillis: Long,
    nowNext: Map<String, IptvNowNext>,
    epgLoadingChannelIds: Set<String> = emptySet(),
    epgAttemptedChannelIds: Set<String> = emptySet(),
    isGuideBackfillLoading: Boolean = false,
    hasGuideSource: Boolean = true,
    selectedChannelId: String?,
    // Channel that is currently playing, as a grid (display) id. Gets a persistent marker.
    playingChannelId: String? = null,
    focusSelectedChannelSignal: Int,
    focusEpgSignal: Int = 0,
    focusMode: EpgGridFocusMode = EpgGridFocusMode.ChannelList,
    scrollResetKey: String = "",
    onChannelSelect: (EnrichedChannel, IptvProgram?) -> Unit,
    onProgramSelect: (EnrichedChannel, IptvProgram?) -> Unit = onChannelSelect,
    onChannelFocused: (EnrichedChannel) -> Unit = {},
    onChannelFavoriteToggle: (String) -> Unit,
    favorites: Set<String>,
    variantCountFor: (EnrichedChannel) -> Int = { 1 },
    onOpenVariants: (EnrichedChannel) -> Unit = {},
    onChannelMenu: ((EnrichedChannel) -> Unit)? = null,
    compact: Boolean = false,
    gridFocused: Boolean = false,
    backHandlingEnabled: Boolean = true,
    // Rearrange mode: this channel keeps the focus while the list reorders under it.
    reorderChannelId: String? = null,
    onMoveLeftFromChannels: () -> Unit = {},
    onEnterEpg: (EnrichedChannel) -> Unit = {},
    onExitEpg: (EnrichedChannel?) -> Unit = {},
    onRequestPreviousChannels: () -> Unit = {},
    onRequestNextChannels: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val pxPerMin = if (compact) 96f / 30f else LiveDims.EpgPxPerMinute.toFloat()
    val selectedChannelFocusRequester = remember { FocusRequester() }
    val firstChannelFocusRequester = remember { FocusRequester() }
    val headerHeight = if (compact) 32.dp else LiveDims.EpgHeaderHeight
    val channelColumnWidth = if (compact) 164.dp else LiveDims.EpgChannelColWidth
    val halfHourWidth = (pxPerMin * 30f).dp
    val rowHeight = if (compact) 52.dp else LiveDims.EpgRowHeight
    val channelFocusRequesters = remember { LinkedHashMap<String, FocusRequester>() }
    val programFocusRequesters = remember { LinkedHashMap<String, List<FocusRequester>>() }
    val programFocusTargets = remember { LinkedHashMap<String, List<ProgramFocusTarget>>() }
    val channelIndexById = remember(channels) {
        HashMap<String, Int>(channels.size).apply {
            channels.forEachIndexed { index, channel -> put(channel.id, index) }
        }
    }
    val channelWindowIdentity = remember(channels) {
        listOf(
            channels.size.toString(),
            channels.firstOrNull()?.id.orEmpty(),
            channels.lastOrNull()?.id.orEmpty(),
        ).joinToString("|")
    }
    val selectedChannel = selectedChannelId?.let { id -> channelIndexById[id]?.let { index -> channels.getOrNull(index) } }
    val safeTotalChannelCount = totalChannelCount.coerceAtLeast(channels.size)
    // A single LazyListState handles vertical scrolling for both channels and EPG.
    val channelListState = rememberLazyListState()
    // The committed selection lags a held D-pad key, so a sliding window must keep the focus where the user is.
    // Only D-pad moves set this id: after a slide Compose parks the focus on the first row, and that stray
    // focus event must not become the anchor.
    val lastFocusedId = remember { arrayOfNulls<String>(1) }
    val shiftFocusId = remember { arrayOfNulls<String>(1) }
    val shiftRequestedAt = remember { longArrayOf(0L) }
    // Rows above the focused one in the viewport; the slid window is scrolled so the focus stays on that line.
    val shiftRowsAbove = remember { intArrayOf(0) }
    fun noteWindowShift() {
        shiftFocusId[0] = lastFocusedId[0]
        shiftRequestedAt[0] = android.os.SystemClock.uptimeMillis()
        val firstVisible = channelListState.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: 0
        val focusedRow = lastFocusedId[0]?.let(channelIndexById::get) ?: firstVisible
        shiftRowsAbove[0] = (focusedRow - firstVisible).coerceAtLeast(0)
    }
    val requestPrevious = {
        noteWindowShift()
        onRequestPreviousChannels()
    }
    val requestNext = {
        noteWindowShift()
        onRequestNextChannels()
    }
    fun requestMoreRowsIfNeeded(rowIdx: Int) {
        if (rowIdx <= ChannelWindowPrefetchThreshold && channelWindowOffset > 0) {
            requestPrevious()
        }
        val absoluteAfter = channelWindowOffset + rowIdx
        if (
            channels.isNotEmpty() &&
            channels.lastIndex - rowIdx <= ChannelWindowPrefetchThreshold &&
            absoluteAfter < safeTotalChannelCount - 1
        ) {
            requestNext()
        }
    }

    val pastWindowMinutes = if (compact) CompactEpgPastWindowMinutes else EpgPastWindowMinutes
    val futureWindowMinutes = if (compact) CompactEpgFutureWindowMinutes else EpgFutureWindowMinutes
    val windowStartMillis = remember(clockTickMillis, pastWindowMinutes) {
        roundedGuideWindowStart(clockTickMillis, pastWindowMinutes)
    }
    val windowEndMillis = remember(windowStartMillis, futureWindowMinutes) {
        windowStartMillis + (pastWindowMinutes + futureWindowMinutes) * 60L * 1000L
    }
    val slotCount = remember(windowStartMillis, windowEndMillis) {
        (((windowEndMillis - windowStartMillis) / 60_000L) / 30L).toInt().coerceAtLeast(1)
    }
    val slots = remember(windowStartMillis, slotCount) { buildHalfHourSlots(windowStartMillis, slotCount) }

    // Shared horizontal scroll state between header and body rows.
    val hScroll = rememberScrollState()
    // Scroll-dependent visuals read the offset in layout/placement through this provider; reading
    // hScroll.value in composition recomposed every visible row on each scroll step.
    val hScrollPx = remember(hScroll) { { hScroll.value } }
    var didPositionInitialSelection by remember(scrollResetKey) { mutableStateOf(false) }
    var activeChannelFocusId by remember(scrollResetKey) {
        mutableStateOf(
            lastFocusedId[0]?.takeIf { shiftFocusId[0] != null && it in channelIndexById } ?: selectedChannelId
        )
    }
    var activeChannelFocusIndex by remember(scrollResetKey) { mutableIntStateOf(0) }
    var pendingChannelFocusId by remember(scrollResetKey) { mutableStateOf<String?>(null) }
    var focusJob by remember { mutableStateOf<Job?>(null) }
    val refocusAfterShift = remember { booleanArrayOf(false) }
    val refocusTargetId = remember { arrayOfNulls<String>(1) }
    val shiftGuardUntil = remember { longArrayOf(0L) }

    LaunchedEffect(scrollResetKey, channelWindowIdentity) {
        if (channels.isEmpty() || reorderChannelId != null) return@LaunchedEffect
        // A window that slid because of our own request keeps the row the user is on now, not the lagging selection.
        val shiftId = lastFocusedId[0]?.takeIf {
            shiftFocusId[0] != null && it in channelIndexById &&
                android.os.SystemClock.uptimeMillis() - shiftRequestedAt[0] < 1500L
        }
        shiftFocusId[0] = null
        refocusAfterShift[0] = shiftId != null
        // Rows are keyed anew after a slide and Compose parks the focus on the first one; the target is set before
        // the scroll below suspends, and focus events on other rows are redirected for a moment.
        refocusTargetId[0] = shiftId
        shiftGuardUntil[0] = if (shiftId != null) android.os.SystemClock.uptimeMillis() + 800L else 0L
        val anchorId = shiftId ?: selectedChannelId
        val selectedIndex = anchorId?.let(channelIndexById::get) ?: 0
        // After a slide the focused row keeps its line in the viewport instead of jumping to the top.
        channelListState.scrollToItem(if (shiftId != null) (selectedIndex - shiftRowsAbove[0]).coerceAtLeast(0) else selectedIndex)
        activeChannelFocusId = anchorId
            ?.takeIf { it in channelIndexById }
            ?: channels.firstOrNull()?.id
        activeChannelFocusIndex = selectedIndex.coerceIn(0, channels.lastIndex)
        pendingChannelFocusId = null
        didPositionInitialSelection = true
    }

    val scope = rememberCoroutineScope()
    val lastRevealAtMs = remember { longArrayOf(0L) }
    suspend fun revealRow(rowIdx: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        // A held D-pad key fires every ~30-60 ms and each step cancels the previous animation; a short
        // tween keeps the list on the pace of the focus instead of lagging behind it.
        val fastRepeat = now - lastRevealAtMs[0] < 140L
        lastRevealAtMs[0] = now
        val layout = channelListState.layoutInfo
        val visible = layout.visibleItemsInfo
        val row = visible.firstOrNull { it.index == rowIdx }
        // Scroll only by the part that is missing, animated: a snap to the row's top edge made every
        // step past the viewport edge look like the whole list jumping by one row.
        val delta: Float? = when {
            row != null -> {
                // Keep one row of margin on both sides so the neighbour is already composed: focus can only
                // move to a composed row, and a row that first has to be scrolled in made every step at the
                // viewport edge take several frames longer than the steps inside it.
                val above = if (rowIdx > 0) row.size else 0
                val below = if (rowIdx < channels.lastIndex) row.size else 0
                val hiddenAbove = layout.viewportStartOffset - (row.offset - above)
                val hiddenBelow = (row.offset + row.size + below) - layout.viewportEndOffset
                when {
                    hiddenAbove > 0 -> -hiddenAbove.toFloat()
                    hiddenBelow > 0 -> hiddenBelow.toFloat()
                    else -> 0f
                }
            }
            visible.isNotEmpty() && rowIdx == visible.first().index - 1 -> {
                val first = visible.first()
                (first.offset - first.size - layout.viewportStartOffset).toFloat()
            }
            visible.isNotEmpty() && rowIdx == visible.last().index + 1 -> {
                val last = visible.last()
                (last.offset + last.size * 2 - layout.viewportEndOffset).toFloat()
            }
            else -> null
        }
        when {
            delta == null -> channelListState.scrollToItem(rowIdx)
            // Held key: one instant step per row; an animation per step restarted before it finished and felt slow.
            delta != 0f && fastRepeat -> channelListState.scrollBy(delta)
            delta != 0f -> channelListState.animateScrollBy(
                value = delta,
                animationSpec = tween(durationMillis = 80, easing = FastOutSlowInEasing),
            )
        }
    }

    fun requestProgramFocus(rowIdx: Int, targetIdx: Int): Boolean {
        val channel = channels.getOrNull(rowIdx) ?: return false
        requestMoreRowsIfNeeded(rowIdx)
        focusJob?.cancel()
        focusJob = scope.launch {
            // Scroll runs alongside the focus request; waiting for it would delay focus by the whole
            // animation and let a quick OK press land on the previous row.
            launch { revealRow(rowIdx) }
            repeat(10) { attempt ->
                val requesters = programFocusRequesters[channel.id].orEmpty()
                val requester = requesters.getOrNull(targetIdx.coerceIn(0, (requesters.size - 1).coerceAtLeast(0)))
                if (requester != null && runCatching { requester.requestFocus() }.isSuccess) {
                    return@launch
                }
                if (attempt < 9) delay(16L)
            }
        }
        return true
    }

    fun nearestProgramIndex(rowIdx: Int, anchorStartMin: Int): Int? {
        val channel = channels.getOrNull(rowIdx) ?: return null
        val targets = programFocusTargets[channel.id].orEmpty()
        if (targets.isEmpty()) return null
        return targets
            .withIndex()
            .minByOrNull { (_, target) -> target.distanceTo(anchorStartMin) }
            ?.index
    }

    fun requestNearestProgramFocus(rowIdx: Int, anchorStartMin: Int): Boolean {
        val targetIdx = nearestProgramIndex(rowIdx, anchorStartMin) ?: return false
        return requestProgramFocus(rowIdx, targetIdx)
    }

    fun keepChannelFocus(rowIdx: Int): Boolean {
        val channel = channels.getOrNull(rowIdx) ?: return true
        requestMoreRowsIfNeeded(rowIdx)
        activeChannelFocusId = channel.id
        lastFocusedId[0] = channel.id
        activeChannelFocusIndex = rowIdx
        pendingChannelFocusId = channel.id
        onChannelFocused(channel)
        focusJob?.cancel()
        focusJob = scope.launch {
            launch { revealRow(rowIdx) }
            repeat(10) { attempt ->
                val requester = channelFocusRequesters[channel.id] ?: when {
                    rowIdx == 0 -> firstChannelFocusRequester
                    channel.id == selectedChannelId -> selectedChannelFocusRequester
                    else -> null
                }
                if (requester != null && runCatching { requester.requestFocus() }.isSuccess) {
                    pendingChannelFocusId = null
                    return@launch
                }
                if (attempt < 9) delay(16L)
            }
            pendingChannelFocusId = null
        }
        return true
    }

    fun moveChannelFocus(delta: Int): Boolean {
        val anchorId = activeChannelFocusId ?: selectedChannelId
        val anchorIdx = anchorId?.let(channelIndexById::get)
            ?: selectedChannelId?.let(channelIndexById::get)
            ?: activeChannelFocusIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
        val targetIdx = anchorIdx + delta
        return when {
            targetIdx < 0 -> {
                requestPrevious()
                true
            }
            targetIdx >= channels.size -> {
                requestNext()
                true
            }
            else -> keepChannelFocus(targetIdx)
        }
    }

    // After a window slide the rows are keyed anew and the focus is gone; put it back on the row it was on.
    LaunchedEffect(scrollResetKey, channelWindowIdentity) {
        if (!refocusAfterShift[0]) return@LaunchedEffect
        refocusAfterShift[0] = false
        val target = refocusTargetId[0]?.let(channelIndexById::get)
        if (target == null || !gridFocused || focusMode != EpgGridFocusMode.ChannelList) {
            pendingChannelFocusId = null
            return@LaunchedEffect
        }
        keepChannelFocus(target)
    }

    val reorderIndex = reorderChannelId?.let { channelIndexById[it] }
    LaunchedEffect(reorderChannelId, reorderIndex) {
        if (reorderIndex != null) keepChannelFocus(reorderIndex)
    }

    // Scroll the grid to the active channel whenever the selection changes
    // from outside (e.g. search result picked). Uses a keyed LaunchedEffect
    // on both selection and channel list identity so a late-arriving list
    // still lands on the right row.
    LaunchedEffect(selectedChannelId, channelWindowIdentity) {
        if (didPositionInitialSelection) return@LaunchedEffect
        val id = selectedChannelId?.takeIf { it in channelIndexById }
            ?: channels.firstOrNull()?.id
            ?: return@LaunchedEffect
        val idx = channelIndexById[id] ?: return@LaunchedEffect
        channelListState.scrollToItem(idx)
        activeChannelFocusId = id
        activeChannelFocusIndex = idx
        didPositionInitialSelection = true
    }

    var handledSelectedFocusSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(focusSelectedChannelSignal, selectedChannelId, channelWindowIdentity) {
        if (focusSelectedChannelSignal == 0) return@LaunchedEffect
        if (handledSelectedFocusSignal == focusSelectedChannelSignal) return@LaunchedEffect
        val id = selectedChannelId?.takeIf { it in channelIndexById }
            ?: channels.firstOrNull()?.id
            ?: return@LaunchedEffect
        val idx = channelIndexById[id] ?: return@LaunchedEffect
        keepChannelFocus(idx)
        handledSelectedFocusSignal = focusSelectedChannelSignal
    }

    LaunchedEffect(scrollResetKey, channelWindowIdentity, activeChannelFocusId) {
        if (gridFocused && focusMode == EpgGridFocusMode.ChannelList && channels.isNotEmpty() &&
            activeChannelFocusId != null && activeChannelFocusId !in channelIndexById
        ) {
            keepChannelFocus(activeChannelFocusIndex.coerceAtMost(channels.lastIndex))
        }
    }

    BackHandler(enabled = backHandlingEnabled && gridFocused) {
        if (focusMode == EpgGridFocusMode.Epg) {
            onExitEpg(selectedChannel)
            runCatching { selectedChannelFocusRequester.requestFocus() }
        } else {
            onMoveLeftFromChannels()
        }
    }

    var handledEpgFocusSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(focusEpgSignal, selectedChannelId, channelWindowIdentity, windowStartMillis) {
        if (focusEpgSignal == 0) return@LaunchedEffect
        if (handledEpgFocusSignal == focusEpgSignal) return@LaunchedEffect
        val id = selectedChannelId?.takeIf { it in channelIndexById }
            ?: channels.firstOrNull()?.id
            ?: return@LaunchedEffect
        val idx = channelIndexById[id] ?: return@LaunchedEffect
        val nowMin = ((clockTickMillis - windowStartMillis) / 60_000L).toInt()
        repeat(30) {
            if (requestNearestProgramFocus(idx, nowMin)) {
                handledEpgFocusSignal = focusEpgSignal
                return@LaunchedEffect
            }
            delay(30L)
        }
        keepChannelFocus(idx)
        handledEpgFocusSignal = focusEpgSignal
    }

    LaunchedEffect(windowStartMillis, channels.size, compact) {
        repeat(20) { attempt ->
            with(density) {
                val nowOffsetMin = ((clockTickMillis - windowStartMillis) / 60_000L).toInt()
                val targetPx = (nowOffsetMin * pxPerMin).dp.toPx().toInt() - 30.dp.toPx().toInt()
                hScroll.scrollTo(targetPx.coerceIn(0, hScroll.maxValue.coerceAtLeast(0)))
            }
            if (hScroll.maxValue > 0) return@LaunchedEffect
            if (attempt < 19) delay(50L)
        }
    }

    LaunchedEffect(channelListState, channels.size, channelWindowOffset, safeTotalChannelCount) {
        snapshotFlow {
            val visibleItems = channelListState.layoutInfo.visibleItemsInfo
            val first = visibleItems.firstOrNull()?.index ?: 0
            val last = visibleItems.lastOrNull()?.index ?: 0
            first to last
        }
            .distinctUntilChanged()
            .collect { (first, last) ->
                if (first <= ChannelWindowPrefetchThreshold && channelWindowOffset > 0) {
                    requestPrevious()
                }
                if (
                    channels.isNotEmpty() &&
                    channels.lastIndex - last <= ChannelWindowPrefetchThreshold &&
                    channelWindowOffset + last < safeTotalChannelCount - 1
                ) {
                    requestNext()
                }
            }
    }

    // Body is not re-indented to keep the diff small.
    CompositionLocalProvider(LocalBringIntoViewSpec provides EpgBringIntoViewSpec) {
    Column(
        modifier = modifier.fillMaxSize().background(LiveColors.Bg),
    ) {
        // ─── Header row ─────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(headerHeight)
                .background(LiveColors.PanelDeep),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Sticky channel-column label + current CH indicator
            Row(
                modifier = Modifier
                    .width(channelColumnWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.live_label_channels), style = LiveType.SectionTag.copy(color = LiveColors.FgMute))
                    Text(safeTotalChannelCount.toString(),
                        style = LiveType.NumberMono.copy(color = LiveColors.FgDim))
                }
            }
            // Divider
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(epgSeparatorColor())
            )
            // Scrolling time ruler with NOW pill pinned to the current minute.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(hScroll),
            ) {
                Row {
                    slots.forEach { slot ->
                        Box(
                            modifier = Modifier
                                .width(halfHourWidth)
                                .fillMaxHeight()
                                .padding(start = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = slot.label,
                                style = LiveType.TimeMono.copy(color = LiveColors.FgDim),
                            )
                        }
                    }
                }
                // Cyan "NOW hh:mm" pill hovering above the now-line inside the header.
                if (clockTickMillis in windowStartMillis until windowEndMillis) {
                    val nowMin = ((clockTickMillis - windowStartMillis) / 60_000L).toInt()
                    val nowOffset = (nowMin * pxPerMin).dp
                    Box(
                        modifier = Modifier
                            .offset(x = nowOffset, y = 6.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(LiveColors.Accent)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.live_label_now_time, formatClock(clockTickMillis)),
                            style = LiveType.Badge.copy(color = LiveColors.Bg),
                        )
                    }
                }
            }
        }

        // Thin divider under header
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(epgSeparatorColor()),
        )

        // ─── Body ───────────────────────────────────────────────────
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val totalWidth = halfHourWidth * slots.size
            val viewportWidth = (maxWidth - channelColumnWidth - 1.dp).coerceAtLeast(0.dp)
            val renderWindow by remember(hScroll, density, viewportWidth, pxPerMin) {
                derivedStateOf {
                    guideRenderWindow(
                        scrollPx = hScroll.value,
                        viewportPx = with(density) { viewportWidth.toPx() },
                        pixelsPerMinute = with(density) { pxPerMin.dp.toPx() },
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown || (ev.key != Key.Back && ev.key != Key.Escape)) {
                            return@onKeyEvent false
                        }
                        if (focusMode == EpgGridFocusMode.Epg) {
                            onExitEpg(selectedChannel)
                            runCatching { selectedChannelFocusRequester.requestFocus() }
                        } else {
                            onMoveLeftFromChannels()
                        }
                        true
                    }
            ) {
                LazyColumn(
                    state = channelListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .arvioDpadFocusGroup()
                ) {
                    itemsIndexed(
                        channels,
                        key = { index, ch -> "${ch.id}#$index" },
                        contentType = { _, _ -> "channelRowAndPrograms" }
                    ) { idx, ch ->
                        val channelFocusRequester = remember(ch.id) { FocusRequester() }
                        val locallyFocused by remember(ch.id) {
                            derivedStateOf {
                                ch.id == activeChannelFocusId && focusMode == EpgGridFocusMode.ChannelList
                            }
                        }
                        DisposableEffect(ch.id, channelFocusRequester) {
                            channelFocusRequesters[ch.id] = channelFocusRequester
                            onDispose {
                                if (channelFocusRequesters[ch.id] === channelFocusRequester) {
                                    channelFocusRequesters.remove(ch.id)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                        ) {
                            // 1. Channel item (fixed width, doesn't scroll horizontally)
                            ChannelRow(
                                channel = ch,
                                // While the list has the focus only the focused row is highlighted; the selection
                                // lags a held key and would leave a second highlighted row behind.
                                isActive = if (gridFocused && focusMode == EpgGridFocusMode.ChannelList) locallyFocused else ch.id == selectedChannelId,
                                isPlaying = ch.id == playingChannelId,
                                clockTickMillis = clockTickMillis,
                                nowNext = nowNext[ch.id],
                                isFavorite = ch.id in favorites,
                                stripe = idx % 2 == 1,
                                onClick = { onChannelSelect(ch, null) },
                                onFocused = {
                                    val guardId = refocusTargetId[0]
                                    if (guardId != null) {
                                        if (ch.id == guardId || android.os.SystemClock.uptimeMillis() >= shiftGuardUntil[0]) {
                                            refocusTargetId[0] = null
                                        } else {
                                            channelIndexById[guardId]?.let { keepChannelFocus(it) }
                                            return@ChannelRow
                                        }
                                    }
                                    val pendingId = pendingChannelFocusId
                                    if (pendingId != null && pendingId != ch.id) {
                                        return@ChannelRow
                                    }
                                    pendingChannelFocusId = null
                                    activeChannelFocusId = ch.id
                                    requestMoreRowsIfNeeded(idx)
                                    onChannelFocused(ch)
                                },
                                onMoveLeft = onMoveLeftFromChannels,
                                onMoveRight = {
                                    val nowMin = ((clockTickMillis - windowStartMillis) / 60_000L).toInt()
                                    onEnterEpg(ch)
                                    // Program cells only become focusable once the zone is EPG, so the first
                                    // attempt usually misses. The focus-signal effect keeps retrying until
                                    // they exist; falling back to the channel here fought with that retry
                                    // and made entering the grid feel stuck.
                                    requestNearestProgramFocus(idx, nowMin)
                                    true
                                },
                                onMoveUp = { moveChannelFocus(-1) },
                                onMoveDown = { moveChannelFocus(+1) },
                                onFavoriteToggle = { onChannelFavoriteToggle(ch.id) },
                                variantCount = variantCountFor(ch),
                                onOpenVariants = { onOpenVariants(ch) },
                                onLongPress = onChannelMenu?.let { menu -> { menu(ch) } },
                                rowHeight = rowHeight,
                                compact = compact,
                                forceFocused = gridFocused && locallyFocused,
                                modifier = Modifier
                                    .width(channelColumnWidth)
                                    .background(LiveColors.PanelDeep)
                                    .focusRequester(channelFocusRequester)
                                    .then(if (idx == 0) Modifier.focusRequester(firstChannelFocusRequester) else Modifier)
                                    .then(if (ch.id == selectedChannelId) Modifier.focusRequester(selectedChannelFocusRequester) else Modifier),
                            )

                            // 2. Vertical Divider
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(epgSeparatorColor())
                            )

                            // 3. EPG programs row (scrolls horizontally using the shared hScroll)
                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                val viewportWidth = maxWidth
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .horizontalScroll(hScroll)
                                ) {
                                val rowPrograms = remember(
                                    ch.id,
                                    nowNext[ch.id],
                                    windowStartMillis,
                                    windowEndMillis,
                                ) {
                                    programsInWindow(nowNext[ch.id], windowStartMillis, windowEndMillis)
                                }
                                val isGuideLoading = hasGuideSource &&
                                    rowPrograms.isEmpty() &&
                                    (
                                        ch.id in epgLoadingChannelIds ||
                                            isGuideBackfillLoading
                                        )
                                val guideAttempted = ch.id in epgAttemptedChannelIds
                                val rowHasGuideIdentity = !ch.source.epgId.isNullOrBlank() ||
                                    !ch.source.tvgName.isNullOrBlank()
                                val placeholderTitle = when {
                                    isGuideLoading -> stringResource(R.string.live_placeholder_loading_guide)
                                    !rowHasGuideIdentity -> stringResource(R.string.live_empty_no_programme)
                                    hasGuideSource && guideAttempted -> stringResource(R.string.live_placeholder_no_guide_matched)
                                    hasGuideSource -> stringResource(R.string.live_placeholder_guide_pending)
                                    else -> stringResource(R.string.live_placeholder_no_guide_source)
                                }
                                ProgramsRow(
                                    channel = ch,
                                    programs = rowPrograms,
                                    placeholderTitle = placeholderTitle,
                                    noProgrammeData = stringResource(R.string.live_empty_no_programme),
                                    clockTickMillis = clockTickMillis,
                                    windowStartMillis = windowStartMillis,
                                    windowEndMillis = windowEndMillis,
                                    totalWidth = totalWidth,
                                    pxPerMin = pxPerMin,
                                    scrollOffsetPx = hScrollPx,
                                    viewportWidth = viewportWidth,
                                    stripe = idx % 2 == 1,
                                    isActive = ch.id == selectedChannelId && focusMode == EpgGridFocusMode.Epg,
                                    epgMode = focusMode == EpgGridFocusMode.Epg,
                                    rowHeight = rowHeight,
                                    // ProgramsRow ignores the window in EPG mode; reading it there would still recompose every row
                                    // each time the scroll crosses a half-hour boundary.
                                    renderWindow = if (focusMode == EpgGridFocusMode.Epg) FullGuideRenderWindow else renderWindow,
                                    onClick = { program ->
                                        onExitEpg(ch)
                                        onProgramSelect(ch, program)
                                        keepChannelFocus(idx)
                                    },
                                    onFocused = {
                                        if (focusMode == EpgGridFocusMode.Epg) {
                                            onChannelFocused(ch)
                                        }
                                    },
                                    onMoveVertically = { targetRowIdx, anchorStartMin ->
                                        requestNearestProgramFocus(targetRowIdx, anchorStartMin)
                                    },
                                    onMoveLeftFromStart = {
                                        onExitEpg(ch)
                                        keepChannelFocus(idx)
                                        true
                                    },
                                    rowIdx = idx,
                                    focusRequesters = programFocusRequesters,
                                    focusTargets = programFocusTargets,
                                )
                                }
                            }
                        }
                    }
                }

                // NOW line across full body
                if (clockTickMillis in windowStartMillis until windowEndMillis) {
                    val nowMin = ((clockTickMillis - windowStartMillis) / 60_000L).toInt()
                    GridNowLine(
                        nowMin = nowMin,
                        pxPerMin = pxPerMin,
                        channelColumnWidth = channelColumnWidth,
                        scrollOffsetPx = hScrollPx,
                    )
                }
            }
        }
    }
    }
}

/** Full-height NOW marker; follows the horizontal scroll in the draw phase so scrolling does not recompose. */
@Composable
private fun GridNowLine(
    nowMin: Int,
    pxPerMin: Float,
    channelColumnWidth: Dp,
    scrollOffsetPx: () -> Int,
) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(2.dp)
            .graphicsLayer {
                val insideGridPx = (nowMin * pxPerMin).dp.toPx() - scrollOffsetPx()
                translationX = (channelColumnWidth + 1.dp).toPx() + insideGridPx
                // Scrolled out to the left, the line would otherwise sit over the channel column.
                alpha = if (insideGridPx >= 0f) 1f else 0f
            }
            .background(LiveColors.Accent),
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ProgramsRow(
    channel: EnrichedChannel,
    programs: List<IptvProgram>,
    placeholderTitle: String,
    noProgrammeData: String,
    clockTickMillis: Long,
    windowStartMillis: Long,
    windowEndMillis: Long,
    totalWidth: Dp,
    pxPerMin: Float,
    scrollOffsetPx: () -> Int,
    viewportWidth: Dp,
    stripe: Boolean,
    isActive: Boolean,
    epgMode: Boolean,
    rowHeight: Dp,
    renderWindow: GuideRenderWindow,
    onClick: (IptvProgram?) -> Unit,
    onFocused: () -> Unit,
    onMoveVertically: (rowIdx: Int, anchorStartMin: Int) -> Boolean,
    onMoveLeftFromStart: () -> Boolean,
    rowIdx: Int,
    focusRequesters: MutableMap<String, List<FocusRequester>>,
    focusTargets: MutableMap<String, List<ProgramFocusTarget>>,
) {
    val nowMillis = clockTickMillis
    Box(
        modifier = Modifier
            .width(totalWidth)
            .height(rowHeight)
            .clipToBounds()
            .background(
                when {
                    isActive -> LiveColors.FocusBg
                    stripe -> LiveColors.RowStripe
                    else -> Color.Transparent
                }
            ),
    ) {
        // Placement geometry (cell offsets/widths + gap placeholders) does NOT depend
        // on the clock, so it is keyed only on the programmes and window. This stops the
        // whole row's layout from being rebuilt on every 30s clock tick — the recompute
        // storm that made dpad navigation hitch. The now/past state is derived cheaply
        // per render from `nowMillis` via ProgramPlacement.isNow()/isPast(), and the
        // placeholder anchor refreshes whenever `windowStartMillis` rounds forward.
        val placements = remember(programs, placeholderTitle, noProgrammeData, windowStartMillis, windowEndMillis) {
            buildProgramPlacements(programs, windowStartMillis, windowEndMillis, nowMillis, placeholderTitle, noProgrammeData)
        }
        val focusablePlacementIndices = remember(placements, channel.catchupDays, nowMillis, epgMode) {
            if (!epgMode) return@remember emptyList()
            placements.mapIndexedNotNull { index, placement ->
                val canFocus = placement.canFocus(channel, nowMillis)
                if (canFocus) index else null
            }
        }
        val focusableIndexByPlacementIndex = remember(focusablePlacementIndices) {
            focusablePlacementIndices
                .withIndex()
                .associate { (focusIndex, placementIndex) -> placementIndex to focusIndex }
        }
        val rowFocusRequesters = remember(channel.id, focusablePlacementIndices.size) {
            List(focusablePlacementIndices.size) { FocusRequester() }
        }
        val rowFocusTargets = remember(placements, focusablePlacementIndices) {
            focusablePlacementIndices.mapNotNull { index ->
                placements.getOrNull(index)?.let { placement ->
                    ProgramFocusTarget(placement.startMin, placement.endMin)
                }
            }
        }
        DisposableEffect(channel.id, rowFocusRequesters, rowFocusTargets) {
            focusRequesters[channel.id] = rowFocusRequesters
            focusTargets[channel.id] = rowFocusTargets
            onDispose {
                if (focusRequesters[channel.id] === rowFocusRequesters) {
                    focusRequesters.remove(channel.id)
                }
                if (focusTargets[channel.id] === rowFocusTargets) {
                    focusTargets.remove(channel.id)
                }
            }
        }
        if (placements.isNotEmpty()) {
            placements.forEachIndexed { placementIndex, placement ->
                if (!epgMode && !renderWindow.intersects(placement.startMin, placement.endMin)) {
                    return@forEachIndexed
                }
                val offset = (placement.startMin * pxPerMin).dp
                val width = (placement.durationMin * pxPerMin).dp
                val isCatchupSupported = placement.isCatchupSupported(channel, nowMillis)
                val focusableIndex = focusableIndexByPlacementIndex[placementIndex] ?: -1
                val isFocusable = focusableIndex >= 0
                val placementIsNow = placement.isNow(nowMillis)
                val placementIsPast = placement.isPast(nowMillis)
                ProgramCell(
                    program = placement.program,
                    clockTickMillis = clockTickMillis,
                    width = width,
                    cellOffset = offset,
                    viewportWidth = viewportWidth,
                    scrollOffsetPx = scrollOffsetPx,
                    isNow = placementIsNow,
                    isPast = placementIsPast,
                    isFocusTarget = placementIsNow,
                    focusable = isFocusable,
                    isCatchupSupported = isCatchupSupported,
                    onClick = {
                        if (placementIsPast && isCatchupSupported) {
                            onClick(placement.program)
                        } else if (!placementIsPast) {
                            onClick(null)
                        }
                    },
                    onFocused = onFocused,
                    onMoveLeft = {
                        if (focusableIndex > 0) {
                            runCatching { rowFocusRequesters[focusableIndex - 1].requestFocus() }
                            true
                        } else {
                            onMoveLeftFromStart()
                        }
                    },
                    onMoveRight = {
                        if (focusableIndex in 0 until rowFocusRequesters.lastIndex) {
                            runCatching { rowFocusRequesters[focusableIndex + 1].requestFocus() }
                            true
                        } else {
                            false
                        }
                    },
                    onMoveUp = {
                        onMoveVertically(rowIdx - 1, placement.startMin)
                    },
                    onMoveDown = {
                        onMoveVertically(rowIdx + 1, placement.startMin)
                    },
                    rowHeight = rowHeight,
                    focusRequester = rowFocusRequesters.getOrNull(focusableIndex),
                    modifier = Modifier.offset(x = offset),
                )
            }
        }
    }
}

private data class TimeSlot(val millis: Long, val label: String, val isNow: Boolean)

private fun buildHalfHourSlots(startMillis: Long, count: Int): List<TimeSlot> {
    val out = ArrayList<TimeSlot>(count)
    val now = System.currentTimeMillis()
    for (i in 0 until count) {
        val t = startMillis + i * 30L * 60_000L
        val isNow = now in t..(t + 30L * 60_000L - 1)
        out += TimeSlot(t, formatClock(t), isNow)
    }
    return out
}

private fun roundedGuideWindowStart(nowMillis: Long, pastWindowMinutes: Int): Long {
    val halfHourMs = 30L * 60_000L
    val roundedNow = nowMillis - (nowMillis % halfHourMs)
    return roundedNow - pastWindowMinutes * 60_000L
}

private fun programsInWindow(
    item: IptvNowNext?,
    start: Long,
    end: Long,
): List<IptvProgram> {
    if (item == null) return emptyList()
    val buf = ArrayList<IptvProgram>(16)
    fun add(p: IptvProgram?) {
        if (p == null) return
        if (p.endUtcMillis > start && p.startUtcMillis < end) buf.add(p)
    }
    item.recent.forEach(::add)
    add(item.now)
    add(item.next)
    add(item.later)
    item.upcoming.forEach(::add)
    return buf.distinctBy { Triple(it.startUtcMillis, it.endUtcMillis, it.title) }
        .sortedBy { it.startUtcMillis }
}

private data class ProgramPlacement(
    val program: IptvProgram,
    val startMin: Int,
    val durationMin: Int,
    val startMillis: Long,
    val endMillis: Long,
    val isPlaceholder: Boolean = false,
) {
    val endMin: Int get() = startMin + durationMin
    fun isNow(nowMs: Long): Boolean = nowMs in startMillis until endMillis
    fun isPast(nowMs: Long): Boolean = endMillis <= nowMs
}

private data class ProgramFocusTarget(val startMin: Int, val endMin: Int) {
    fun distanceTo(anchorStartMin: Int): Int = when {
        anchorStartMin < startMin -> startMin - anchorStartMin
        anchorStartMin > endMin -> anchorStartMin - endMin
        else -> 0
    }
}

private fun ProgramPlacement.isCatchupSupported(channel: EnrichedChannel, nowMillis: Long): Boolean {
    if (program.catchupAvailable == true) return true
    val days = effectiveCatchupDays(channel)
    return days > 0 &&
        !isPlaceholder &&
        program.startUtcMillis >= nowMillis - days * 24L * 60L * 60_000L
}

private fun effectiveCatchupDays(channel: EnrichedChannel): Int {
    val explicitDays = channel.catchupDays.coerceIn(0, 7)
    if (explicitDays > 0) return explicitDays
    val source = channel.source
    val hasCatchupMetadata = !source.catchupType.isNullOrBlank() || !source.catchupSource.isNullOrBlank()
    if (hasCatchupMetadata) return 7
    if (source.streamUrl.contains("/timeshift/", ignoreCase = true)) return 7
    if (source.xtreamStreamId != null || source.streamUrl.contains("/live/", ignoreCase = true)) return 2
    return 0
}

private fun ProgramPlacement.canFocus(channel: EnrichedChannel, nowMillis: Long): Boolean =
    !isPlaceholder && (!isPast(nowMillis) || isCatchupSupported(channel, nowMillis))

private fun buildProgramPlacements(
    programs: List<IptvProgram>,
    windowStartMillis: Long,
    windowEndMillis: Long,
    nowMillis: Long,
    placeholderTitle: String = "",
    noProgrammeData: String = placeholderTitle,
): List<ProgramPlacement> {
    val placements = mutableListOf<ProgramPlacement>()
    var cursor = windowStartMillis
    val gapTitle = if (programs.isEmpty()) placeholderTitle else noProgrammeData

    programs.forEach { program ->
        // 1. Fill gap before this program
        if (program.startUtcMillis > cursor) {
            val gapEnd = minOf(program.startUtcMillis, windowEndMillis)
            if (gapEnd > cursor) {
                addPlaceholderPlacement(
                    placements = placements,
                    title = gapTitle,
                    gapStart = cursor,
                    gapEnd = gapEnd,
                    windowStartMillis = windowStartMillis,
                    nowMillis = nowMillis,
                )
                cursor = gapEnd
            }
        }

        if (cursor >= windowEndMillis) return@forEach

        // 2. Add the actual program
        val clampedStart = maxOf(program.startUtcMillis, windowStartMillis, cursor)
        val clampedEnd = minOf(program.endUtcMillis, windowEndMillis)
        if (clampedEnd > clampedStart) {
            placements += ProgramPlacement(
                program = program,
                startMin = ((clampedStart - windowStartMillis) / 60_000L).toInt(),
                durationMin = ((clampedEnd - clampedStart) / 60_000L).toInt().coerceAtLeast(1),
                startMillis = clampedStart,
                endMillis = clampedEnd,
            )
            cursor = clampedEnd
        }
    }

    // 3. Fill trailing gap
    if (cursor < windowEndMillis) {
        addPlaceholderPlacement(
            placements = placements,
            title = gapTitle,
            gapStart = cursor,
            gapEnd = windowEndMillis,
            windowStartMillis = windowStartMillis,
            nowMillis = nowMillis,
        )
    }

    return placements
}

private fun addPlaceholderPlacement(
    placements: MutableList<ProgramPlacement>,
    title: String,
    gapStart: Long,
    gapEnd: Long,
    windowStartMillis: Long,
    nowMillis: Long,
) {
    if (gapEnd <= gapStart) return
    val anchor = nowMillis.coerceIn(gapStart, gapEnd - 1L)
    val preferredStart = anchor - 30L * 60_000L
    val placeholderStart = preferredStart
        .coerceAtLeast(gapStart)
        .coerceAtMost((gapEnd - 1L).coerceAtLeast(gapStart))
    val placeholderEnd = minOf(
        gapEnd,
        maxOf(placeholderStart + 60L * 60_000L, anchor + 30L * 60_000L)
    )
    placements += ProgramPlacement(
        program = IptvProgram(title, startUtcMillis = placeholderStart, endUtcMillis = placeholderEnd),
        startMin = ((placeholderStart - windowStartMillis) / 60_000L).toInt(),
        durationMin = ((placeholderEnd - placeholderStart) / 60_000L).toInt().coerceAtLeast(1),
        startMillis = placeholderStart,
        endMillis = placeholderEnd,
        isPlaceholder = true,
    )
}

