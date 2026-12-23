package com.arflix.tv.data.usenet

import com.google.gson.Gson
import org.json.JSONArray
import org.json.JSONObject

/**
 * Usenet settings in the cloud snapshot: top-level fields, merged per field with the "g:<name>"
 * timestamps like the other account-wide settings. The scalar names and values match the backend's
 * settings catalog, so the admin panel can set them for one account or as defaults for new ones.
 * Sizes travel as text ("300") because the catalog offers them as a list of choices.
 */
internal val USENET_CLOUD_KEYS = listOf(
    "usenetEnabled",
    "usenetServers",
    "usenetIndexers",
    "usenetMinResolution",
    "usenetMaxResolution",
    "usenetPreferredSource",
    "usenetMinSizeMb",
    "usenetMaxSizeMb",
    "usenetHideCam",
    "usenetSort",
    "usenetLanguage"
)

private val cloudGson = Gson()

// "No limit" / "no preference" travel as words: the backend catalog offers them as choices.
private const val ANY = "Any"
private const val NONE = "None"

/** "" for the word meaning "not set", the text itself otherwise. */
private fun String.unlessAny(word: String): String = if (this == word) "" else this

internal fun UsenetSettings.putCloudFields(root: JSONObject) {
    root.put("usenetEnabled", enabled)
    root.put("usenetServers", JSONArray(cloudGson.toJson(providers)))
    root.put("usenetIndexers", JSONArray(cloudGson.toJson(indexers)))
    root.put("usenetMinResolution", quality.minResolution.ifEmpty { ANY })
    root.put("usenetMaxResolution", quality.maxResolution.ifEmpty { ANY })
    root.put("usenetPreferredSource", quality.preferredSource.ifEmpty { NONE })
    root.put("usenetMinSizeMb", quality.minSizeMb.toString())
    root.put("usenetMaxSizeMb", quality.maxSizeMb.toString())
    root.put("usenetHideCam", quality.hideCam)
    root.put("usenetSort", quality.sort)
    root.put("usenetLanguage", quality.language.ifEmpty { ANY })
}

/**
 * These settings with the fields [root] carries. A field is taken when the cloud stamped it
 * ([stamped], a real change on some device or in the admin panel) or when this device still has the
 * default: an unstamped value from a device that never configured Usenet must not wipe a provider
 * entered here. Values the app does not offer are ignored.
 */
internal fun UsenetSettings.withCloudFields(root: JSONObject, stamped: Set<String>): UsenetSettings {
    val defaults = UsenetSettings()
    fun take(key: String, isDefault: Boolean) = root.has(key) && (key in stamped || isDefault)

    var next = this
    if (take("usenetEnabled", enabled == defaults.enabled)) {
        next = next.copy(enabled = root.optBoolean("usenetEnabled", enabled))
    }
    if (take("usenetServers", providers.isEmpty())) {
        parseList(root.optJSONArray("usenetServers"), Array<UsenetServerConfig>::class.java)?.let { list ->
            next = next.withProviders(list.filterNot { it.host.isBlank() })
        }
    }
    if (take("usenetIndexers", indexers.isEmpty())) {
        parseList(root.optJSONArray("usenetIndexers"), Array<NewznabIndexer>::class.java)?.let { list ->
            next = next.copy(indexers = list.filter { it.id.isNotBlank() })
        }
    }

    var quality = next.quality
    val q = defaults.quality
    val resolutions = listOf("") + UsenetQualityFilter.RESOLUTIONS
    val sources = listOf("") + UsenetSource.ALL
    val sorts = listOf(UsenetQualityFilter.SORT_QUALITY, UsenetQualityFilter.SORT_SIZE_DESC, UsenetQualityFilter.SORT_SIZE_ASC)
    if (take("usenetMinResolution", quality.minResolution == q.minResolution)) {
        root.optString("usenetMinResolution").unlessAny(ANY)?.takeIf { it in resolutions }?.let { quality = quality.copy(minResolution = it) }
    }
    if (take("usenetMaxResolution", quality.maxResolution == q.maxResolution)) {
        root.optString("usenetMaxResolution").unlessAny(ANY)?.takeIf { it in resolutions }?.let { quality = quality.copy(maxResolution = it) }
    }
    if (take("usenetPreferredSource", quality.preferredSource == q.preferredSource)) {
        root.optString("usenetPreferredSource").unlessAny(NONE)?.takeIf { it in sources }?.let { quality = quality.copy(preferredSource = it) }
    }
    if (take("usenetMinSizeMb", quality.minSizeMb == q.minSizeMb)) {
        root.opt("usenetMinSizeMb")?.toString()?.toIntOrNull()?.takeIf { it >= 0 }?.let { quality = quality.copy(minSizeMb = it) }
    }
    if (take("usenetMaxSizeMb", quality.maxSizeMb == q.maxSizeMb)) {
        root.opt("usenetMaxSizeMb")?.toString()?.toIntOrNull()?.takeIf { it >= 0 }?.let { quality = quality.copy(maxSizeMb = it) }
    }
    if (take("usenetHideCam", quality.hideCam == q.hideCam)) {
        quality = quality.copy(hideCam = root.optBoolean("usenetHideCam", quality.hideCam))
    }
    if (take("usenetSort", quality.sort == q.sort)) {
        root.optString("usenetSort").takeIf { it in sorts }?.let { quality = quality.copy(sort = it) }
    }
    if (take("usenetLanguage", quality.language == q.language)) {
        root.optString("usenetLanguage").unlessAny(ANY)
            .takeIf { it.isEmpty() || it == UsenetQualityFilter.LANGUAGE_AUTO || it in UsenetQualityFilter.LANGUAGES }
            ?.let { quality = quality.copy(language = it) }
    }
    return next.copy(quality = quality)
}

private fun <T : Any> parseList(array: JSONArray?, type: Class<Array<T>>): List<T>? {
    if (array == null) return null
    return runCatching {
        cloudGson.fromJson(array.toString(), type).toList().filterNotNull()
    }.getOrNull()
}
