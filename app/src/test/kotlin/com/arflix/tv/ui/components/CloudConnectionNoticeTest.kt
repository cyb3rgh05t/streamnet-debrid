package com.arflix.tv.ui.components

import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloudConnectionNoticeTest {
    private val signedIn = AuthState.Authenticated("user-1", "user@example.com", null)

    @Test
    fun `a rejected login is reported until the user signs in again`() {
        assertEquals(
            CloudNoticeKind.SESSION_LOST,
            resolveCloudNotice(AuthState.NotAuthenticated, sessionLost = true, CloudSyncStatus.NOT_SIGNED_IN, false),
        )
    }

    @Test
    fun `a deliberate sign-out or a never connected cloud stays quiet`() {
        assertNull(resolveCloudNotice(AuthState.NotAuthenticated, sessionLost = false, CloudSyncStatus.NOT_SIGNED_IN, false))
        assertNull(resolveCloudNotice(AuthState.Loading, sessionLost = true, CloudSyncStatus.NOT_SIGNED_IN, false))
    }

    @Test
    fun `a failed session check is reported as unreachable`() {
        assertEquals(
            CloudNoticeKind.UNREACHABLE,
            resolveCloudNotice(AuthState.Error("down"), sessionLost = false, CloudSyncStatus.NOT_SIGNED_IN, false),
        )
    }

    @Test
    fun `a realtime reconnect is only reported when it lasts`() {
        assertNull(resolveCloudNotice(signedIn, false, CloudSyncStatus.RECONNECTING, reconnectingForLong = false))
        assertEquals(
            CloudNoticeKind.RECONNECTING,
            resolveCloudNotice(signedIn, false, CloudSyncStatus.RECONNECTING, reconnectingForLong = true),
        )
        assertNull(resolveCloudNotice(signedIn, false, CloudSyncStatus.CONNECTED, reconnectingForLong = true))
    }
}
