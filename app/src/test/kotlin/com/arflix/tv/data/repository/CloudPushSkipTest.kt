package com.arflix.tv.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPushSkipTest {
    private val remote = """{"updatedAt":1,"revision":7,"settings":{"language":"de","autoPlay":true},"lists":[1,2,3]}"""

    @Test
    fun `content equal to the cloud is not uploaded again, whatever the key order or timestamp`() {
        val local = """{"lists":[1,2,3],"settings":{"autoPlay":true,"language":"de"},"updatedAt":99}"""
        assertTrue(shouldSkipIdenticalPush(true, local, remote, failureCount = 0))
    }

    @Test
    fun `a changed setting is uploaded`() {
        val local = """{"updatedAt":99,"settings":{"language":"en","autoPlay":true},"lists":[1,2,3]}"""
        assertFalse(shouldSkipIdenticalPush(true, local, remote, failureCount = 0))
    }

    @Test
    fun `an added, removed or reordered entry is uploaded`() {
        assertFalse(shouldSkipIdenticalPush(true, """{"settings":{"language":"de","autoPlay":true},"lists":[1,2]}""", remote, 0))
        assertFalse(shouldSkipIdenticalPush(true, """{"settings":{"language":"de","autoPlay":true},"lists":[3,2,1]}""", remote, 0))
        assertFalse(shouldSkipIdenticalPush(true, """{"settings":{"language":"de"},"lists":[1,2,3]}""", remote, 0))
    }

    @Test
    fun `an unchanged cloud since our own last upload is not uploaded again even if the server normalised it`() {
        // The server dropped fields from what we sent, so the two snapshots differ byte for byte.
        val local = """{"settings":{"language":"de"},"catalogs":[1,2,3,4]}"""
        val stored = """{"settings":{"language":"de"}}"""
        assertTrue(shouldSkipIdenticalPush(true, local, stored, 0, payloadHash = 7, lastPushedHash = 7, remoteRevision = 12, lastPushedRevision = 12))
    }

    @Test
    fun `a cloud that moved on, or a changed snapshot, is still uploaded`() {
        val local = """{"settings":{"language":"de"},"catalogs":[1,2,3,4]}"""
        val stored = """{"settings":{"language":"de"}}"""
        assertFalse(shouldSkipIdenticalPush(true, local, stored, 0, payloadHash = 7, lastPushedHash = 7, remoteRevision = 13, lastPushedRevision = 12))
        assertFalse(shouldSkipIdenticalPush(true, local, stored, 0, payloadHash = 8, lastPushedHash = 7, remoteRevision = 12, lastPushedRevision = 12))
        assertFalse(shouldSkipIdenticalPush(true, local, stored, 0, payloadHash = 7, lastPushedHash = 7, remoteRevision = null, lastPushedRevision = null))
        assertFalse(shouldSkipIdenticalPush(true, local, stored, failureCount = 1, payloadHash = 7, lastPushedHash = 7, remoteRevision = 12, lastPushedRevision = 12))
    }

    @Test
    fun `nothing is skipped without a cloud snapshot, after a failed upload, or for an explicit sync`() {
        assertFalse(shouldSkipIdenticalPush(true, remote, null, 0))
        assertFalse(shouldSkipIdenticalPush(true, remote, remote, failureCount = 2))
        assertFalse(shouldSkipIdenticalPush(skipIfIdentical = false, effectivePayload = remote, remotePayload = remote, failureCount = 0))
        assertFalse(shouldSkipIdenticalPush(true, "not json", remote, 0))
    }
}
