package com.arflix.tv.util

import com.arflix.tv.BuildConfig

/**
 * Application constants.
 *
 * API keys come from ignored local secrets or CI environment values, not from
 * committed source.
 */
object Constants {
    val CLOUD_BACKEND_URL: String
        get() = BuildConfig.CLOUD_BACKEND_URL.trim().trimEnd('/')
    val VOD_REQUEST_BASE_URL: String
        get() = BuildConfig.VOD_REQUEST_BASE_URL.trim().trimEnd('/')
    val VOD_REQUEST_API_KEY: String
        get() = VODWISHARR_API_KEY
    val CLOUD_SYNC_ENABLED: Boolean
        get() = BuildConfig.ENABLE_CLOUD_SYNC && (CLOUD_BACKEND_URL.startsWith("https://") || CLOUD_BACKEND_URL.startsWith("http://"))

    // Proxy URLs used by backend-capable flows.
    val TMDB_PROXY_URL: String get() = "$CLOUD_BACKEND_URL/tmdb-proxy"
    val SIMKL_PROXY_URL: String get() = "$CLOUD_BACKEND_URL/simkl-proxy"
    val TV_AUTH_START_URL: String get() = "$CLOUD_BACKEND_URL/tv-auth-start"
    val TV_AUTH_STATUS_URL: String get() = "$CLOUD_BACKEND_URL/tv-auth-status"
    val TV_AUTH_POLL_URL: String get() = "$CLOUD_BACKEND_URL/tv-auth-poll"
    val TV_AUTH_COMPLETE_URL: String get() = "$CLOUD_BACKEND_URL/tv-auth-complete"
    val DISCORD_AUTH_START_URL: String get() = "$CLOUD_BACKEND_URL/discord-auth-start"
    val DISCORD_AUTH_STATUS_URL: String get() = "$CLOUD_BACKEND_URL/discord-auth-status"
    val AUTH_LOGIN_URL: String get() = "$CLOUD_BACKEND_URL/auth-login"
    val AUTH_REFRESH_URL: String get() = "$CLOUD_BACKEND_URL/auth-refresh"
    val AUTH_PASSWORD_START_URL: String get() = "$CLOUD_BACKEND_URL/auth-password-start"
    val CLOUD_AUTH_EMAIL_URL: String get() = "$CLOUD_BACKEND_URL/cloud-auth-email"
    val ACCOUNT_SYNC_PULL_URL: String get() = "$CLOUD_BACKEND_URL/account-sync-pull"
    val ACCOUNT_SYNC_PUSH_URL: String get() = "$CLOUD_BACKEND_URL/account-sync-push"
    val ACCOUNT_SYNC_REVISION_URL: String get() = "$CLOUD_BACKEND_URL/account-sync-revision"
    val ACCOUNT_SYNC_EVENTS_URL: String get() = "$CLOUD_BACKEND_URL/account-sync-events"
    val ACCOUNT_SYNC_CURSOR_URL: String get() = "$CLOUD_BACKEND_URL/account-sync-cursor"
    val ACCOUNT_SYNC_DELTA_URL: String get() = "$CLOUD_BACKEND_URL/account-sync-delta"
    val APP_USAGE_EVENT_URL: String get() = "$CLOUD_BACKEND_URL/app-usage-event"

    // API base URLs.
    const val TMDB_BASE_URL = "https://api.themoviedb.org/3/"
    const val TRAKT_API_URL = "https://api.trakt.tv/"
    const val SIMKL_BASE_URL = "https://api.simkl.com/"
    // MDBList is an optional per-profile alternative to Trakt. Auth is a static
    // API key passed as an `?apikey=` query parameter (no OAuth), so no client
    // secret needs to ship in the APK.
    const val MDBLIST_API_URL = "https://api.mdblist.com/"

    private fun usableSecret(value: String): String =
        value.takeUnless { candidate ->
            candidate.isBlank() || candidate.startsWith("your-", ignoreCase = true)
        } ?: ""

    // Optional local direct-call credentials. Release builds should use the Edge
    // Function proxies so these values do not have to be shipped in the client.
    val TMDB_API_KEY: String get() = usableSecret(BuildConfig.TMDB_API_KEY)
    val TRAKT_CLIENT_ID: String get() = usableSecret(BuildConfig.TRAKT_CLIENT_ID)
    val TRAKT_CLIENT_SECRET: String
        get() = usableSecret(BuildConfig.TRAKT_CLIENT_SECRET)
    val SIMKL_CLIENT_ID: String get() = usableSecret(BuildConfig.SIMKL_CLIENT_ID)
    val TVDB_API_KEY: String get() = usableSecret(BuildConfig.TVDB_API_KEY)
    val FANART_API_KEY: String get() = usableSecret(BuildConfig.FANART_API_KEY)
    val VODWISHARR_API_KEY: String get() = usableSecret(BuildConfig.VODWISHARR_API_KEY)
    val VODWISHARR_API_URL: String
        get() = "${VOD_REQUEST_BASE_URL}/api/v1/"

    // Image URLs - tuned for TV quality with smooth scrolling/perf.
    const val IMAGE_BASE = "https://image.tmdb.org/t/p/w780"
    const val IMAGE_BASE_LARGE = "https://image.tmdb.org/t/p/w1280"
    const val BACKDROP_BASE = "https://image.tmdb.org/t/p/w1280"
    // Full quality for hero and detail backdrops; loading speed is handled by
    // preloading and disk caching instead of resolution downgrade.
    const val BACKDROP_BASE_LARGE = "https://image.tmdb.org/t/p/original"
    const val LOGO_BASE = "https://image.tmdb.org/t/p/w500"
    const val LOGO_BASE_LARGE = "https://image.tmdb.org/t/p/original"


    // Progress thresholds.
    const val WATCHED_THRESHOLD = 90
    const val MIN_PROGRESS_THRESHOLD = 1
    // Any playback beyond the first second is enough to show Continue Watching.
    const val MEANINGFUL_POSITION_SECONDS = 1L
    // Minimum visible progress-bar width (%) once a real session is meaningful,
    // so a sub-1% resume still renders as a thin sliver instead of an empty bar.
    const val MIN_VISIBLE_PROGRESS_PERCENT = 2
    const val MAX_PROGRESS_ENTRIES = 50
    const val MAX_CONTINUE_WATCHING = 50

    // Preferences keys.
    const val PREFS_NAME = "arflix_prefs"
    const val PREF_DEFAULT_SUBTITLE = "default_subtitle"
    const val PREF_AUTO_PLAY_NEXT = "auto_play_next"
    const val PREF_TRAKT_TOKEN = "trakt_token"
}

/**
 * Language code mappings.
 */
object LanguageMap {
    private val ISO_LANG_MAP = mapOf(
        "ar" to "Arabic", "ara" to "Arabic",
        "bn" to "Bengali", "ben" to "Bengali",
        "zh" to "Chinese", "chi" to "Chinese", "zho" to "Chinese",
        "nl" to "Dutch", "nld" to "Dutch", "dut" to "Dutch",
        "en" to "English", "eng" to "English",
        "fr" to "French", "fre" to "French", "fra" to "French",
        "de" to "German", "ger" to "German", "deu" to "German",
        "gu" to "Gujarati", "guj" to "Gujarati",
        "hi" to "Hindi", "hin" to "Hindi",
        "it" to "Italian", "ita" to "Italian",
        "ja" to "Japanese", "jpn" to "Japanese",
        "kn" to "Kannada", "kan" to "Kannada",
        "ko" to "Korean", "kor" to "Korean",
        "ml" to "Malayalam", "mal" to "Malayalam",
        "mr" to "Marathi", "mar" to "Marathi",
        "pl" to "Polish", "pol" to "Polish",
        "pt" to "Portuguese", "por" to "Portuguese",
        "pa" to "Punjabi", "pan" to "Punjabi",
        "ru" to "Russian", "rus" to "Russian",
        "es" to "Spanish", "spa" to "Spanish",
        "sv" to "Swedish", "swe" to "Swedish",
        "ta" to "Tamil", "tam" to "Tamil",
        "te" to "Telugu", "tel" to "Telugu",
        "th" to "Thai", "tha" to "Thai",
        "tr" to "Turkish", "tur" to "Turkish"
    )

    fun getLanguageName(code: String): String {
        return ISO_LANG_MAP[code.lowercase()] ?: code.uppercase()
    }
}
