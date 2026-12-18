package com.arflix.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncStatus
import com.arflix.tv.ui.theme.ArflixTypography

/** Why the cloud is not working right now, as far as the user needs to know. */
enum class CloudNoticeKind { SESSION_LOST, UNREACHABLE, RECONNECTING }

/**
 * Null while everything is fine, or when the user never connected a cloud account. A lost session only counts when
 * the server rejected the saved login ([sessionLost]); a deliberate sign-out stays quiet. A realtime reconnect is only
 * worth a hint when it takes longer than a moment ([reconnectingForLong]).
 */
fun resolveCloudNotice(
    authState: AuthState,
    sessionLost: Boolean,
    syncStatus: CloudSyncStatus,
    reconnectingForLong: Boolean,
): CloudNoticeKind? = when {
    authState is AuthState.NotAuthenticated && sessionLost -> CloudNoticeKind.SESSION_LOST
    authState is AuthState.Error -> CloudNoticeKind.UNREACHABLE
    authState is AuthState.Authenticated && syncStatus == CloudSyncStatus.RECONNECTING && reconnectingForLong ->
        CloudNoticeKind.RECONNECTING
    else -> null
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun CloudConnectionNotice(kind: CloudNoticeKind, modifier: Modifier = Modifier) {
    val problem = kind != CloudNoticeKind.RECONNECTING
    val tint = if (problem) Color(0xFFFF8778) else Color(0xFFF2B84B)
    // Same inset and distance as Toast, so every notification sits at the same spot above the bottom bar.
    val bottomBarOffset = appBottomBarOverlayOffset()
    AppNotificationSurface(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 16.dp, end = 16.dp, bottom = 20.dp + bottomBarOffset),
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tint.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (kind == CloudNoticeKind.SESSION_LOST) Icons.Default.Close else Icons.Default.Info,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
        },
    ) {
        Text(
            text = stringResource(
                when (kind) {
                    CloudNoticeKind.SESSION_LOST -> R.string.cloud_notice_session_lost
                    CloudNoticeKind.UNREACHABLE -> R.string.cloud_notice_unreachable
                    CloudNoticeKind.RECONNECTING -> R.string.cloud_notice_reconnecting
                },
            ),
            style = ArflixTypography.body,
            color = Color.White,
        )
    }
}
