package com.arflix.tv.ui.components

import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class CloudLockStateTest {
    private val signedIn = AuthState.Authenticated("user", "a@example.com", null)

    private fun lock(auth: AuthState, lost: Boolean = false, sync: CloudSyncStatus = CloudSyncStatus.NOT_SIGNED_IN, realtime: Boolean = true) =
        resolveCloudLockState(auth, lost, sync, realtime)

    @Test
    fun `signed in with a live connection is the closed green lock`() {
        assertEquals(CloudLockState.CONNECTED, lock(signedIn, sync = CloudSyncStatus.CONNECTED))
    }

    @Test
    fun `signed in while the connection is being built is amber, also right after the start`() {
        assertEquals(CloudLockState.CONNECTING, lock(signedIn, sync = CloudSyncStatus.RECONNECTING))
        assertEquals(CloudLockState.CONNECTING, lock(signedIn, sync = CloudSyncStatus.NOT_SIGNED_IN, realtime = true))
        assertEquals(CloudLockState.CONNECTING, lock(AuthState.Loading))
    }

    @Test
    fun `a build without a live connection counts the saved login as connected`() {
        assertEquals(CloudLockState.CONNECTED, lock(signedIn, sync = CloudSyncStatus.NOT_SIGNED_IN, realtime = false))
    }

    @Test
    fun `a rejected login or an unreachable server is a problem, a deliberate sign-out is not`() {
        assertEquals(CloudLockState.PROBLEM, lock(AuthState.NotAuthenticated, lost = true))
        assertEquals(CloudLockState.PROBLEM, lock(AuthState.Error("offline")))
        assertEquals(CloudLockState.NOT_CONNECTED, lock(AuthState.NotAuthenticated, lost = false))
    }
}
