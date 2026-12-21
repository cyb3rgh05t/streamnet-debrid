package com.arflix.tv.ui.screens.player

/**
 * One-shot message from the player to the screen it returns to (for example "no source found"),
 * where the player itself is already gone and cannot show it. A message that nobody picked up
 * within [MAX_AGE_MS] is dropped, so it never shows up on an unrelated visit later.
 */
object PlaybackNotice {
    private const val MAX_AGE_MS = 15_000L

    private var message: String? = null
    private var postedAtMs = 0L

    @Synchronized
    fun post(text: String, nowMs: Long = System.currentTimeMillis()) {
        message = text
        postedAtMs = nowMs
    }

    @Synchronized
    fun take(nowMs: Long = System.currentTimeMillis()): String? {
        val current = message
        message = null
        return current?.takeIf { nowMs - postedAtMs in 0..MAX_AGE_MS }
    }
}
