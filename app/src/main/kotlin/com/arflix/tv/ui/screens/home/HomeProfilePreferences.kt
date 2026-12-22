package com.arflix.tv.ui.screens.home

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

internal data class HomeProfilePreferences(
    val trailerAutoPlay: Boolean,
    val trailerSoundEnabled: Boolean,
    val trailerDelaySeconds: Int,
    val trailerInCards: Boolean,
    val trailerCinemaMode: Boolean,
    val showBudget: Boolean,
    val showCertification: Boolean,
    val autoScrollHomeOverview: Boolean,
    val clockFormat: String,
    val smoothScrolling: Boolean,
    val homeBillboard: Boolean,
    val homeBillboardSource: String,
    val contentLanguage: String
)

internal fun readHomeProfilePreferences(
    preferences: Preferences,
    profileId: String
): HomeProfilePreferences {
    val prefix = "profile_${profileId}_"
    val fallbackLanguage = preferences[stringPreferencesKey("last_app_language")] ?: "en-US"
    val contentLang = preferences[stringPreferencesKey("${prefix}content_language")] ?: fallbackLanguage
    return HomeProfilePreferences(
        trailerAutoPlay = preferences[booleanPreferencesKey("${prefix}trailer_auto_play")] ?: false,
        trailerSoundEnabled = preferences[booleanPreferencesKey("${prefix}trailer_sound_enabled")] ?: false,
        trailerDelaySeconds = preferences[stringPreferencesKey("${prefix}trailer_delay_seconds")]
            ?.toIntOrNull() ?: 2,
        trailerInCards = preferences[booleanPreferencesKey("${prefix}trailer_in_cards")] ?: true,
        trailerCinemaMode = preferences[booleanPreferencesKey("${prefix}trailer_cinema_mode")] ?: false,
        showBudget = preferences[booleanPreferencesKey("${prefix}show_budget_on_home")] ?: true,
        showCertification = preferences[booleanPreferencesKey("${prefix}show_certification")] ?: true,
        autoScrollHomeOverview = preferences[booleanPreferencesKey("${prefix}auto_scroll_home_overview")] ?: false,
        clockFormat = preferences[stringPreferencesKey("${prefix}clock_format")] ?: "24h",
        smoothScrolling = preferences[booleanPreferencesKey("${prefix}smooth_scrolling")] ?: true,
        homeBillboard = preferences[booleanPreferencesKey("${prefix}home_billboard")] ?: false,
        homeBillboardSource = preferences[stringPreferencesKey("${prefix}home_billboard_source")]
            ?: HomeForYouSource.MIX.key,
        contentLanguage = contentLang
    )
}

internal fun observeHomeProfilePreferences(
    activeProfileId: Flow<String>,
    preferences: Flow<Preferences>
): Flow<HomeProfilePreferences> = activeProfileId
    .combine(preferences) { profileId, profilePreferences ->
        readHomeProfilePreferences(profilePreferences, profileId)
    }
    .distinctUntilChanged()
