package com.arflix.tv.data.api

import com.google.gson.Gson
import com.google.gson.JsonParseException

internal data class YoutubeGuestSession(val apiKey: String, val visitorData: String)

/**
 * Reads the logged-out bootstrap data (API key and visitor id) from YouTube's `sw.js_data` response. With the visitor
 * id attached, YouTube treats the requests as an ordinary anonymous visit instead of asking for a bot check.
 * No account, cookies or browser runtime are involved.
 */
internal fun parseYoutubeGuestSession(payload: String): YoutubeGuestSession? = try {
    val json = payload.trimStart().removePrefix(")]}'").trimStart()
    val root = Gson().fromJson(json, List::class.java)
    // Configuration is at [0][2], with the API key at [1] and the device info at [0][0][13].
    val envelope = root?.getOrNull(0) as? List<*>
    val config = envelope?.getOrNull(2) as? List<*>
    val devices = config?.getOrNull(0) as? List<*>
    val device = devices?.getOrNull(0) as? List<*>
    val apiKey = (config?.getOrNull(1) as? String)?.takeIf { it.isNotBlank() }
    val visitor = (device?.getOrNull(13) as? String)?.takeIf { it.isNotBlank() }
    if (apiKey != null && visitor != null) YoutubeGuestSession(apiKey, visitor) else null
} catch (_: JsonParseException) {
    null
}
