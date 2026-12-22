package com.arflix.tv.data.repository

/**
 * Remembers which cloud revision this device has already applied (or found identical to its own
 * state), so a pull can ask the backend for the revision alone and skip the full download when
 * nothing changed. Kept in memory only: after an app restart the first pull is a full one.
 */
internal class CloudPullRevisionGate {
    private var userId: String? = null
    private var revision: Long? = null

    @Synchronized
    fun canSkip(currentUserId: String?, remoteRevision: Long?): Boolean =
        currentUserId != null && remoteRevision != null &&
            userId == currentUserId && revision == remoteRevision

    @Synchronized
    fun markVerified(currentUserId: String?, verifiedRevision: Long?) {
        if (currentUserId == null || verifiedRevision == null) {
            reset()
            return
        }
        userId = currentUserId
        revision = verifiedRevision
    }

    @Synchronized
    fun reset() {
        userId = null
        revision = null
    }
}
