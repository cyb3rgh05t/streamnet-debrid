package com.arflix.tv.data.repository

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CloudPullRevisionGateTest {

    @Test
    fun skipsOnlyWhenTheCloudStillHoldsTheVerifiedRevisionOfTheSameUser() {
        val gate = CloudPullRevisionGate()
        gate.markVerified("user-1", 7L)

        assertThat(gate.canSkip("user-1", 7L)).isTrue()
        assertThat(gate.canSkip("user-1", 8L)).isFalse()
        assertThat(gate.canSkip("user-2", 7L)).isFalse()
    }

    @Test
    fun neverSkipsWithoutAKnownRevisionOrAfterReset() {
        val gate = CloudPullRevisionGate()

        assertThat(gate.canSkip("user-1", 7L)).isFalse()
        gate.markVerified("user-1", 7L)
        assertThat(gate.canSkip("user-1", null)).isFalse()
        gate.reset()
        assertThat(gate.canSkip("user-1", 7L)).isFalse()
    }

    @Test
    fun anUnknownRevisionClearsWhatWasVerifiedBefore() {
        val gate = CloudPullRevisionGate()
        gate.markVerified("user-1", 7L)
        gate.markVerified("user-1", null)

        assertThat(gate.canSkip("user-1", 7L)).isFalse()
    }
}
