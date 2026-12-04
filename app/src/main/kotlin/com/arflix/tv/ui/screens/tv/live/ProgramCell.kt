package com.arflix.tv.ui.screens.tv.live

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.model.IptvProgram
import com.arflix.tv.util.LocalDeviceType
import kotlin.math.roundToInt

internal fun shouldShowEpgLiveBadge(
    isNow: Boolean,
    narrowCell: Boolean,
    isTouchDevice: Boolean,
): Boolean = isNow && !narrowCell && !isTouchDevice

/**
 * A single EPG program cell placed inside a row with an absolute offset.
 * Width is determined by duration × px/min (handled by caller).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun ProgramCell(
    program: IptvProgram,
    clockTickMillis: Long,
    width: androidx.compose.ui.unit.Dp,
    // Where the cell starts inside the row and how wide the visible part of the row is. With the scroll
    // offset the title is kept inside the visible part of the cell; null keeps it across the whole cell.
    cellOffset: androidx.compose.ui.unit.Dp = 0.dp,
    viewportWidth: androidx.compose.ui.unit.Dp = width,
    scrollOffsetPx: (() -> Int)? = null,
    isNow: Boolean,
    isPast: Boolean,
    isFocusTarget: Boolean,
    focusable: Boolean = true,
    isCatchupSupported: Boolean = false,
    onClick: () -> Unit,
    onFocused: () -> Unit = {},
    onMoveLeft: () -> Boolean = { false },
    onMoveRight: () -> Boolean = { false },
    onMoveUp: () -> Boolean = { false },
    onMoveDown: () -> Boolean = { false },
    rowHeight: androidx.compose.ui.unit.Dp = LiveDims.EpgRowHeight,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val deviceType = LocalDeviceType.current
    val isTouchDevice = deviceType.isTouchDevice()
    val currentOnClick by rememberUpdatedState(onClick)
    val density = LocalDensity.current
    // Visible part of the cell packed as start/end px. Cells that are fully inside or outside the viewport
    // keep the same value while scrolling, so only cells at the viewport edge are laid out again per frame.
    val visibleSpan: State<Long>? = if (scrollOffsetPx == null) {
        null
    } else {
        remember(scrollOffsetPx, width, cellOffset, viewportWidth, density) {
            derivedStateOf {
                val cellPx = with(density) { width.toPx() }
                val offsetPx = with(density) { cellOffset.toPx() }
                val scroll = scrollOffsetPx().toFloat()
                val start = (scroll - offsetPx).coerceIn(0f, cellPx).roundToInt()
                val end = (scroll + with(density) { viewportWidth.toPx() } - offsetPx).coerceIn(0f, cellPx).roundToInt()
                (start.toLong() shl 32) or (end.toLong() and 0xFFFFFFFFL)
            }
        }
    }
    val narrowCell = width < 92.dp
    var focused by remember { mutableStateOf(false) }
    val baseBg = when {
        isNow -> LiveColors.FocusBg
        else -> LiveColors.Panel
    }
    val bg = if (focused) LiveColors.PanelRaised else baseBg
    val borderColor = when {
        focused -> LiveColors.FocusRing
        isNow -> LiveColors.Accent.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    val borderWidth = 1.dp
    // State objects, read in the graphics layer: the 90 ms focus tween no longer recomposes the cell per frame.
    val scaleState: State<Float>? = if (focusable) {
        animateFloatAsState(
            targetValue = if (focused) 1.008f else 1f,
            animationSpec = tween(durationMillis = 90),
            label = "program-cell-scale",
        )
    } else {
        null
    }
    val staticAlpha = if (isPast && !isCatchupSupported) 0.55f else 1f
    val alphaState: State<Float>? = if (focusable) {
        animateFloatAsState(
            targetValue = if (isPast && !focused && !isCatchupSupported) 0.55f else 1f,
            animationSpec = tween(durationMillis = 90),
            label = "program-cell-alpha",
        )
    } else {
        null
    }
    Box(
        modifier = modifier
            .height(rowHeight)
            .width(width)
            // Outer gutter was 3dp×2 + inner 10dp×2 = 26dp of horizontal
            // overhead. On a 60dp min-width block that left only ~34dp for
            // text + badges, which the LIVE pill alone consumed — leaving
            // blocks visually empty. Total horizontal overhead is now 8dp.
            .padding(horizontal = 1.dp, vertical = 3.dp)
            // One layer for scale and alpha; ModulateAlpha avoids an offscreen buffer per dimmed cell.
            .graphicsLayer {
                val s = scaleState?.value ?: 1f
                scaleX = s
                scaleY = s
                alpha = alphaState?.value ?: staticAlpha
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .then(
                if (focusable && focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .then(
                if (focusable) {
                    Modifier.onFocusChanged {
                        focused = it.hasFocus
                        if (it.hasFocus) onFocused()
                    }
                } else {
                    Modifier
                }
            )
            .border(
                width = borderWidth,
                color = borderColor,
                shape = RoundedCornerShape(LiveDims.CellRadius),
            )
            .clip(RoundedCornerShape(LiveDims.CellRadius))
            .background(bg)
            .then(if (focusable) Modifier.focusable() else Modifier)
            .then(
                if (focusable) {
                    Modifier.onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (ev.key) {
                            Key.DirectionLeft -> onMoveLeft()
                            Key.DirectionRight -> onMoveRight()
                            Key.DirectionUp -> onMoveUp()
                            Key.DirectionDown -> onMoveDown()
                            Key.DirectionCenter, Key.Enter -> {
                                onClick()
                                true
                            }
                            else -> false
                        }
                    }
                } else {
                    Modifier
                }
            )
            .then(
                if (focusable || isTouchDevice) {
                    Modifier.pointerInput(Unit) { detectTapGestures(onTap = { currentOnClick() }) }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .pinnedTitleLayout(width, visibleSpan)
        ) {
            Text(
                text = program.title,
                style = LiveType.CellTitle.copy(color = LiveColors.Fg, fontSize = 11.sp),
                maxLines = if (narrowCell) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * Keeps a cell's title inside the part of the cell that is visible in the scrolling row. The scroll
 * offset is read while measuring, so scrolling re-measures the title but does not recompose the grid.
 * A title narrower than [MinPinnedTitleWidth] is not shown.
 */
private fun Modifier.pinnedTitleLayout(
    cellWidth: androidx.compose.ui.unit.Dp,
    visibleSpan: State<Long>?,
): Modifier = layout { measurable, constraints ->
    // Everything is computed in the content area, i.e. inside the cell's own padding.
    val cellPx = cellWidth.toPx()
    val availablePx = constraints.maxWidth.toFloat()
    val padPx = ((cellPx - availablePx) / 2f).coerceAtLeast(0f)
    val minTitlePx = MinPinnedTitleWidth.toPx()
    var inset = 0f
    var right = availablePx
    val span = visibleSpan?.value
    if (span != null) {
        val visibleStart = (span shr 32).toInt().toFloat()
        val visibleEnd = (span and 0xFFFFFFFFL).toInt().toFloat()
        // A title pinned to the left edge of the viewport keeps the gap a cell's own title has.
        if (visibleStart > 0f) inset = (visibleStart + PinnedTitleGap.toPx() - padPx).coerceAtLeast(0f)
        right = (visibleEnd - padPx).coerceAtMost(availablePx)
    }
    inset = inset.coerceAtMost((availablePx - minTitlePx).coerceAtLeast(0f))
    val titleWidth = (right - inset).coerceAtLeast(0f)
    if (titleWidth <= minTitlePx) {
        layout(0, 0) {}
    } else {
        val widthPx = titleWidth.roundToInt()
        val placeable = measurable.measure(
            Constraints(minWidth = widthPx, maxWidth = widthPx, minHeight = 0, maxHeight = constraints.maxHeight)
        )
        layout(placeable.width, placeable.height) { placeable.place(inset.roundToInt(), 0) }
    }
}

private val MinPinnedTitleWidth = 18.dp
private val PinnedTitleGap = 8.dp

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun Badge(label: String, fg: Color, bg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(label, style = LiveType.Badge.copy(color = fg, fontSize = 9.sp))
    }
}
