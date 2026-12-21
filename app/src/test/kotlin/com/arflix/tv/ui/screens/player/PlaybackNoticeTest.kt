package com.arflix.tv.ui.screens.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaybackNoticeTest {

    @Test
    fun noticeIsDeliveredOnceAndThenCleared() {
        PlaybackNotice.post("no source", nowMs = 1_000L)

        assertThat(PlaybackNotice.take(nowMs = 2_000L)).isEqualTo("no source")
        assertThat(PlaybackNotice.take(nowMs = 2_001L)).isNull()
    }

    @Test
    fun staleNoticeIsDropped() {
        PlaybackNotice.post("no source", nowMs = 1_000L)

        assertThat(PlaybackNotice.take(nowMs = 1_000L + 16_000L)).isNull()
    }
}
