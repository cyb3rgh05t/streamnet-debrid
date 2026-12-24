package com.arflix.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.arflix.tv.ui.skin.ArvioSkin
import com.arflix.tv.ui.skin.resolveAccentColor
import com.arflix.tv.ui.theme.contrastingContentColor
import com.arflix.tv.util.LocalDeviceType

/**
 * The button of every dialog and popup, styled like the "Close app?" dialog: an accent outline with muted
 * text, filled with the accent when it is the one focused. On touch there is no focus, so the main action
 * ([isPrimary]) is the filled one and the others stay outlined.
 *
 * Dialogs that track the D-pad themselves pass [isFocused]; the button reacts to taps either way. Give
 * the buttons of one row `Modifier.weight(1f)` to share the width.
 */
@Composable
fun ArvioDialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFocused: Boolean = false,
    isPrimary: Boolean = false,
    enabled: Boolean = true,
    isDestructive: Boolean = false
) {
    val isTouch = LocalDeviceType.current.isTouchDevice()
    val colors = ArvioSkin.colors
    val accent = if (isDestructive) androidx.compose.ui.graphics.Color(0xFFEF4444) else resolveAccentColor(colors.accent)
    val shape = RoundedCornerShape(10.dp)
    var hasFocus by remember { mutableStateOf(false) }
    val filled = isFocused || hasFocus || (isTouch && isPrimary)
    Box(
        modifier = modifier
            .height(if (isTouch) 48.dp else 42.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(if (filled) accent else androidx.compose.ui.graphics.Color.Transparent, shape)
            .border(1.dp, accent, shape)
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = ArvioSkin.typography.button,
            color = when {
                filled -> contrastingContentColor(accent)
                isTouch -> colors.textPrimary
                else -> colors.textMuted
            },
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
