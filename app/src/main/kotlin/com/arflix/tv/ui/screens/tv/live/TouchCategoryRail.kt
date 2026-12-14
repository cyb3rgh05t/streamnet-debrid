package com.arflix.tv.ui.screens.tv.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.ui.components.ArvioMenuDialog
import com.arflix.tv.ui.components.ArvioMenuEntry

private data class TouchCategoryRailItem(
    val id: String,
    val label: String,
    val count: Int,
    val playlistId: String? = null,
    val groupName: String? = null,
    val hidden: Boolean = false,
)

/** Long-press menu of a playlist group: move or hide it, or bring a hidden one back. */
@Composable
internal fun GroupCategoryMenuDialog(
    label: String,
    playlistId: String?,
    groupName: String,
    hidden: Boolean,
    onHide: (String?, String) -> Unit,
    onUnhide: (String?, String) -> Unit,
    onMoveUp: (String?, String) -> Unit,
    onMoveToTop: (String?, String) -> Unit,
    onMoveDown: (String?, String) -> Unit,
    onDismiss: () -> Unit,
    // Starts the rearrange mode, which replaces the single-step moves.
    onReorder: ((String?, String) -> Unit)? = null,
) {
    val entries = if (hidden) {
        listOf(
            ArvioMenuEntry(stringResource(R.string.live_menu_unhide_category), Icons.Filled.Visibility) {
                onDismiss()
                onUnhide(playlistId, groupName)
            },
        )
    } else {
        buildList {
            add(ArvioMenuEntry(stringResource(R.string.live_menu_move_start), Icons.Filled.KeyboardArrowLeft) {
                onDismiss()
                onMoveToTop(playlistId, groupName)
            })
            if (onReorder != null) {
                add(ArvioMenuEntry(stringResource(R.string.live_menu_reorder), Icons.Filled.SwapHoriz) {
                    onDismiss()
                    onReorder(playlistId, groupName)
                })
            } else {
                add(ArvioMenuEntry(stringResource(R.string.live_menu_move_left), Icons.Filled.KeyboardArrowLeft) {
                    onDismiss()
                    onMoveUp(playlistId, groupName)
                })
                add(ArvioMenuEntry(stringResource(R.string.live_menu_move_right), Icons.Filled.KeyboardArrowRight) {
                    onDismiss()
                    onMoveDown(playlistId, groupName)
                })
            }
            add(ArvioMenuEntry(stringResource(R.string.live_menu_hide_category), Icons.Filled.VisibilityOff) {
                onDismiss()
                onHide(playlistId, groupName)
            })
        }
    }
    ArvioMenuDialog(title = label, entries = entries, onDismiss = onDismiss)
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TouchCategoryRail(
    tree: LiveCategoryTree,
    selectedId: String,
    onSelect: (String) -> Unit,
    onOpenSearch: () -> Unit,
    focusRequester: FocusRequester? = null,
    focusSelectedCategorySignal: Int = 0,
    onFocused: () -> Unit = {},
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    onHideCategory: (String?, String) -> Unit = { _, _ -> },
    onUnhideCategory: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryUp: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryToTop: (String?, String) -> Unit = { _, _ -> },
    onMoveCategoryDown: (String?, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val items = rememberTouchRailItems(tree, selectedId)
    var menuItem by remember { mutableStateOf<TouchCategoryRailItem?>(null) }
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
            )
        }
    }
    val focusTargetId = items.firstOrNull { it.id == selectedId }?.id ?: items.firstOrNull()?.id
    LaunchedEffect(focusSelectedCategorySignal, selectedId, items) {
        if (focusSelectedCategorySignal > 0 && focusTargetId != null) {
            runCatching { focusRequester?.requestFocus() }
        }
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        item(key = "search") {
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LiveColors.PanelRaised)
                    .clickable(onClick = onOpenSearch)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.search),
                    tint = LiveColors.FgDim,
                )
                Text(
                    text = stringResource(R.string.live_label_search_channels),
                    style = LiveType.CatLabel.copy(color = LiveColors.Fg),
                )
            }
        }

        itemsIndexed(items, key = { index, item -> "${item.id}#$index" }) { index, item ->
            val active = selectedId == item.id
            val focusTarget = focusRequester != null && item.id == focusTargetId
            var focused by remember(item.id) { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .height(38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        when {
                            active -> LiveColors.Accent
                            focused -> LiveColors.PanelRaised
                            else -> LiveColors.PanelDeep
                        }
                    )
                    .border(
                        width = if (focused) 2.dp else 1.dp,
                        color = when {
                            focused -> LiveColors.FocusRing
                            active -> LiveColors.Accent.copy(alpha = 0.72f)
                            else -> LiveColors.Accent.copy(alpha = 0.42f)
                        },
                        shape = RoundedCornerShape(999.dp),
                    )
                    .then(if (focusTarget) Modifier.focusRequester(focusRequester) else Modifier)
                    .onFocusChanged {
                        focused = it.hasFocus
                        if (it.hasFocus) onFocused()
                    }
                    .focusable(enabled = focusRequester != null)
                    .onKeyEvent { event ->
                        if (focusRequester == null || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> {
                                val previous = items.getOrNull(index - 1)
                                if (previous != null) onSelect(previous.id) else onOpenSearch()
                                true
                            }
                            Key.DirectionRight -> {
                                items.getOrNull(index + 1)?.let { onSelect(it.id) }
                                true
                            }
                            Key.DirectionUp -> {
                                onMoveUp()
                                true
                            }
                            Key.DirectionDown -> {
                                onMoveDown()
                                true
                            }
                            Key.DirectionCenter, Key.Enter -> {
                                onSelect(item.id)
                                true
                            }
                            else -> false
                        }
                    }
                    .combinedClickable(
                        onClick = {
                            val groupName = item.groupName
                            if (item.hidden && groupName != null) onUnhideCategory(item.playlistId, groupName)
                            else onSelect(item.id)
                        },
                        onLongClick = if (item.groupName != null) ({ menuItem = item }) else null,
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (item.hidden || item.id == HIDDEN_CHANNELS_CATEGORY_ID) {
                        Icon(
                            imageVector = Icons.Filled.VisibilityOff,
                            contentDescription = null,
                            tint = LiveColors.FgDim,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    Text(
                        text = item.label,
                        style = LiveType.CatLabel.copy(
                            color = if (active) LiveColors.Bg else LiveColors.Fg,
                        ),
                    )
                    if (item.count > 0) {
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = formatCount(item.count),
                            style = LiveType.NumberMono.copy(
                                color = if (active) LiveColors.Bg.copy(alpha = 0.82f) else LiveColors.FgMute,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberTouchRailItems(
    tree: LiveCategoryTree,
    selectedId: String,
): List<TouchCategoryRailItem> {
    val base = buildList {
        tree.top.forEach { add(TouchCategoryRailItem(it.id, liveCategoryLabel(it.label), it.count)) }
        tree.global.categories.forEach {
            add(TouchCategoryRailItem(it.id, liveCategoryLabel(it.label), it.count, it.playlistId, it.playlistGroupName))
        }
        tree.countries.categories.forEach { add(TouchCategoryRailItem(it.id, liveCategoryLabel(it.label), it.count)) }
        tree.adult.categories.forEach { add(TouchCategoryRailItem(it.id, liveCategoryLabel(it.label), it.count)) }
    }.distinctBy { it.id }.toMutableList()

    val selected = tree.byId(selectedId)
    if (selected != null && base.none { it.id == selectedId }) {
        base.add(0, TouchCategoryRailItem(selected.id, liveCategoryLabel(selected.label), selected.count))
    }

    return base
}
