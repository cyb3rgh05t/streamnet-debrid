package com.arflix.tv.ui.screens.tv.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.data.model.IptvNowNext

/** Fullscreen channel list for touch screens: category chips on top, a scrollable list, a tap plays. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TouchChannelSheet(
    visible: Boolean,
    currentChannel: EnrichedChannel?,
    channels: List<EnrichedChannel>,
    nowNextMap: Map<String, IptvNowNext>,
    categories: List<LiveCategory>,
    selectedCategoryId: String,
    onCategorySelected: (String) -> Unit,
    onDismiss: () -> Unit,
    onChannelSelect: (EnrichedChannel) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 4 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 4 },
        modifier = modifier.fillMaxSize(),
    ) {
        val channelState = rememberLazyListState()
        val categoryState = rememberLazyListState()
        val shape = RoundedCornerShape(18.dp)
        LaunchedEffect(selectedCategoryId, channels.size) {
            val index = channels.indexOfFirst { it.id == currentChannel?.id }
            channelState.scrollToItem((index - 1).coerceAtLeast(0))
        }
        LaunchedEffect(Unit) {
            val index = categories.indexOfFirst { it.id == selectedCategoryId }
            if (index > 0) categoryState.scrollToItem(index - 1)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxHeight()
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(8.dp)
                    .clip(shape)
                    .border(1.dp, LiveColors.Accent.copy(alpha = 0.34f), shape)
                    .background(LiveColors.PanelDeep.copy(alpha = 0.98f))
                    // Taps inside the panel must not reach the dismiss layer behind it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LazyRow(
                        state = categoryState,
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        itemsIndexed(categories, key = { index, cat -> "${cat.id}#$index" }) { _, cat ->
                            val active = cat.id == selectedCategoryId
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (active) LiveColors.Accent else LiveColors.PanelRaised)
                                    .clickable { onCategorySelected(cat.id) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = liveCategoryLabel(cat.label),
                                    style = LiveType.CatLabel.copy(color = if (active) LiveColors.Bg else LiveColors.Fg),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = LiveColors.Fg,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onDismiss)
                            .padding(8.dp),
                    )
                }
                LazyColumn(
                    state = channelState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(channels, key = { index, ch -> "${ch.id}#$index" }) { _, ch ->
                        TouchChannelRow(
                            channel = ch,
                            nowNext = nowNextMap[ch.id],
                            isCurrent = ch.id == currentChannel?.id,
                            onClick = { onChannelSelect(ch) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun TouchChannelRow(
    channel: EnrichedChannel,
    nowNext: IptvNowNext?,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(LiveDims.CardRadius)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .border(if (isCurrent) 2.dp else 0.dp, if (isCurrent) LiveColors.Accent else Color.Transparent, shape)
            .background(LiveColors.PanelRaised)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChannelLogo(channel = channel, size = 36.dp, showBackground = false)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = channel.name,
                style = LiveType.ChannelName.copy(color = LiveColors.Fg, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val now = nowNext?.now
            if (now != null) {
                Text(
                    text = now.title,
                    style = LiveType.CellTitle.copy(color = LiveColors.FgDim, fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LinearProgressIndicator(
                    progress = { progressOf(now) ?: 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(1.5.dp)),
                    color = LiveColors.Accent,
                    trackColor = LiveColors.Divider,
                )
            }
        }
    }
}
