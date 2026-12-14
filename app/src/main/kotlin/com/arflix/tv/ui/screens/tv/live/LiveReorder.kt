package com.arflix.tv.ui.screens.tv.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R

/** The category or channel that is being moved in Live TV's rearrange mode. */
internal sealed interface LiveReorderTarget {
    data class Category(val categoryId: String, val playlistId: String?, val groupName: String) : LiveReorderTarget
    data class Channel(val channelId: String) : LiveReorderTarget
}

@Stable
internal class LiveReorderState {
    var target by mutableStateOf<LiveReorderTarget?>(null)

    // The release of the key that ended the mode must not reach the item (a sidebar row would select itself).
    var swallowKeyUp = false
    val categoryId: String? get() = (target as? LiveReorderTarget.Category)?.categoryId
    val channelId: String? get() = (target as? LiveReorderTarget.Channel)?.channelId
}

/**
 * While the rearrange mode is on, the D-pad moves the item (up/left = earlier, down/right = later)
 * and OK or Back ends the mode. Every key is consumed so the focus cannot wander off the item.
 */
internal fun Modifier.liveReorderKeys(state: LiveReorderState, onMove: (Int) -> Unit): Modifier =
    onPreviewKeyEvent { ev ->
        val isDoneKey = ev.key == Key.DirectionCenter || ev.key == Key.Enter ||
            ev.key == Key.Back || ev.key == Key.Escape
        if (state.swallowKeyUp && !isDoneKey) state.swallowKeyUp = false
        if (state.swallowKeyUp && isDoneKey) {
            if (ev.type == KeyEventType.KeyUp) state.swallowKeyUp = false
            return@onPreviewKeyEvent true
        }
        if (state.target == null) return@onPreviewKeyEvent false
        when (ev.key) {
            Key.DirectionUp, Key.DirectionLeft -> {
                if (ev.type == KeyEventType.KeyDown) onMove(-1)
                true
            }
            Key.DirectionDown, Key.DirectionRight -> {
                if (ev.type == KeyEventType.KeyDown) onMove(1)
                true
            }
            Key.DirectionCenter, Key.Enter, Key.Back, Key.Escape -> {
                if (ev.type == KeyEventType.KeyDown) {
                    state.target = null
                    state.swallowKeyUp = true
                }
                true
            }
            else -> false
        }
    }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun LiveReorderHint(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(LiveColors.PanelRaised, RoundedCornerShape(999.dp))
            .border(1.5.dp, LiveColors.Accent.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.live_reorder_hint),
            style = LiveType.CellTitle.copy(color = LiveColors.Fg, fontSize = 13.sp),
        )
    }
}
