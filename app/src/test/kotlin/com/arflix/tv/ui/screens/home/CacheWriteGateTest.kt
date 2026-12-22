package com.arflix.tv.ui.screens.home

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CacheWriteGateTest {

    @Test
    fun identicalContentIsNotWrittenTwice() {
        val gate = CacheWriteGate()
        assertThat(gate.shouldWrite("a.json", "[1,2]", fileExists = false)).isTrue()
        gate.recordWritten("a.json", "[1,2]")

        assertThat(gate.shouldWrite("a.json", "[1,2]", fileExists = true)).isFalse()
        assertThat(gate.shouldWrite("a.json", "[1,2,3]", fileExists = true)).isTrue()
    }

    @Test
    fun aMissingFileIsAlwaysWrittenAndFilesAreTrackedSeparately() {
        val gate = CacheWriteGate()
        gate.recordWritten("a.json", "[1]")

        assertThat(gate.shouldWrite("a.json", "[1]", fileExists = false)).isTrue()
        assertThat(gate.shouldWrite("b.json", "[1]", fileExists = true)).isTrue()
        gate.forget("a.json")
        assertThat(gate.shouldWrite("a.json", "[1]", fileExists = true)).isTrue()
    }
}
