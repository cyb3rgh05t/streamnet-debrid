package com.arflix.tv.ui.screens.home

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the TV Home shows the "For you" billboard. Kept on this device only (no cloud sync) and
 * off by default, so Home stays as it was until someone switches it on in Settings > Interface.
 */
object HomeBillboardPrefs {
    private const val FILE = "home_billboard"
    private const val KEY_ENABLED = "enabled"
    private val state = MutableStateFlow(false)
    @Volatile private var loaded = false

    fun enabled(context: Context): StateFlow<Boolean> {
        load(context)
        return state.asStateFlow()
    }

    fun set(context: Context, enabled: Boolean) {
        load(context)
        state.value = enabled
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled).apply()
    }

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            state.value = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)
            loaded = true
        }
    }
}
