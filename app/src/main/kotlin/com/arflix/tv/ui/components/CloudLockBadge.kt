package com.arflix.tv.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arflix.tv.R
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncStatus

/** What the lock next to the profile avatar shows about the cloud. */
enum class CloudLockState {
    /** Signed in and the live connection is up: the lock is closed and green. */
    CONNECTED,

    /** Signed in, the live connection is being (re)built: closed and amber. */
    CONNECTING,

    /** No cloud account in use (never signed in, or signed out on purpose): open and grey. */
    NOT_CONNECTED,

    /** The cloud should work but does not (login rejected, server not reachable): open and red. */
    PROBLEM,
}

/** Provided once at the top of the app, so every screen with an avatar shows the same lock without extra parameters. */
val LocalCloudLockState = staticCompositionLocalOf { CloudLockState.NOT_CONNECTED }

/**
 * [realtimeEnabled] says whether this build keeps a live connection at all. Without one (the self-hosted build) a
 * signed-in app never reports a connection, so the saved login is all there is to show.
 */
fun resolveCloudLockState(
    authState: AuthState,
    sessionLost: Boolean,
    syncStatus: CloudSyncStatus,
    realtimeEnabled: Boolean,
): CloudLockState = when {
    authState is AuthState.Authenticated -> when (syncStatus) {
        CloudSyncStatus.CONNECTED -> CloudLockState.CONNECTED
        CloudSyncStatus.RECONNECTING -> CloudLockState.CONNECTING
        CloudSyncStatus.NOT_SIGNED_IN -> if (realtimeEnabled) CloudLockState.CONNECTING else CloudLockState.CONNECTED
    }
    authState is AuthState.Loading -> CloudLockState.CONNECTING
    authState is AuthState.Error -> CloudLockState.PROBLEM
    authState is AuthState.NotAuthenticated && sessionLost -> CloudLockState.PROBLEM
    else -> CloudLockState.NOT_CONNECTED
}

fun cloudLockDescriptionRes(state: CloudLockState): Int = when (state) {
    CloudLockState.CONNECTED -> R.string.cloud_lock_connected
    CloudLockState.CONNECTING -> R.string.cloud_lock_connecting
    CloudLockState.NOT_CONNECTED -> R.string.cloud_lock_not_connected
    CloudLockState.PROBLEM -> R.string.cloud_lock_problem
}

private fun cloudLockColor(state: CloudLockState): Color = when (state) {
    CloudLockState.CONNECTED -> Color(0xFF68D89B)
    CloudLockState.CONNECTING -> Color(0xFFF2B84B)
    CloudLockState.NOT_CONNECTED -> Color.White.copy(alpha = 0.45f)
    CloudLockState.PROBLEM -> Color(0xFFFF8778)
}

@Composable
fun CloudLockBadge(
    modifier: Modifier = Modifier,
    state: CloudLockState = LocalCloudLockState.current,
    size: Dp = 16.dp,
) {
    val closed = state == CloudLockState.CONNECTED || state == CloudLockState.CONNECTING
    Icon(
        imageVector = if (closed) Icons.Filled.Lock else Icons.Filled.LockOpen,
        contentDescription = stringResource(cloudLockDescriptionRes(state)),
        tint = cloudLockColor(state),
        modifier = modifier.size(size),
    )
}
