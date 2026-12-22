package com.arflix.tv.ui.screens.home

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.test
import com.arflix.tv.ui.screens.settings.SettingsUiState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

class HomeProfilePreferencesTest {

    @Test
    fun `billboard is off by default and follows the stored choice per profile`() {
        assertThat(readHomeProfilePreferences(mutablePreferencesOf(), "primary").homeBillboard).isFalse()
        assertThat(HomeUiState().homeBillboard).isFalse()
        assertThat(SettingsUiState().homeBillboard).isFalse()

        val stored = mutablePreferencesOf(
            booleanPreferencesKey("profile_primary_home_billboard") to true,
            booleanPreferencesKey("profile_secondary_home_billboard") to false,
        )
        assertThat(readHomeProfilePreferences(stored, "primary").homeBillboard).isTrue()
        assertThat(readHomeProfilePreferences(stored, "secondary").homeBillboard).isFalse()
    }

    @Test
    fun `settings and Home agree on enabled scrolling when no value is stored`() {
        val preferences = readHomeProfilePreferences(mutablePreferencesOf(), "primary")
        assertThat(preferences.smoothScrolling).isTrue()
        assertThat(SettingsUiState().smoothScrolling).isEqualTo(preferences.smoothScrolling)
        assertThat(HomeUiState().smoothScrolling).isEqualTo(preferences.smoothScrolling)
    }

    @Test
    fun `saved scrolling choice stays isolated by profile and changes live`() = runTest {
        val profileId = MutableStateFlow("primary")
        val preferences = MutableStateFlow<Preferences>(mutablePreferencesOf(
            booleanPreferencesKey("profile_primary_smooth_scrolling") to true,
            booleanPreferencesKey("profile_secondary_smooth_scrolling") to false,
        ))
        observeHomeProfilePreferences(profileId, preferences).test {
            assertThat(awaitItem().smoothScrolling).isTrue()
            profileId.value = "secondary"
            assertThat(awaitItem().smoothScrolling).isFalse()
            profileId.value = "primary"
            assertThat(awaitItem().smoothScrolling).isTrue()
            preferences.value = mutablePreferencesOf(
                booleanPreferencesKey("profile_primary_smooth_scrolling") to false,
                booleanPreferencesKey("profile_secondary_smooth_scrolling") to false,
            )
            assertThat(awaitItem().smoothScrolling).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `delayed cloud restore enables trailer autoplay without recreating Home`() = runTest {
        val profileId = MutableStateFlow("primary")
        val preferences = MutableStateFlow<Preferences>(mutablePreferencesOf())

        observeHomeProfilePreferences(profileId, preferences).test {
            assertThat(awaitItem().trailerAutoPlay).isFalse()

            preferences.value = mutablePreferencesOf(
                booleanPreferencesKey("profile_primary_trailer_auto_play") to true
            )

            assertThat(awaitItem().trailerAutoPlay).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `profile switch reads only the selected profile settings`() = runTest {
        val profileId = MutableStateFlow("primary")
        val preferences = MutableStateFlow<Preferences>(
            mutablePreferencesOf(
                booleanPreferencesKey("profile_primary_trailer_auto_play") to true,
                booleanPreferencesKey("profile_secondary_trailer_auto_play") to false,
                stringPreferencesKey("profile_primary_trailer_delay_seconds") to "5",
                stringPreferencesKey("profile_secondary_trailer_delay_seconds") to "1"
            )
        )

        observeHomeProfilePreferences(profileId, preferences).test {
            val primary = awaitItem()
            assertThat(primary.trailerAutoPlay).isTrue()
            assertThat(primary.trailerDelaySeconds).isEqualTo(5)

            profileId.value = "secondary"

            val secondary = awaitItem()
            assertThat(secondary.trailerAutoPlay).isFalse()
            assertThat(secondary.trailerDelaySeconds).isEqualTo(1)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `missing settings preserve Home defaults`() {
        val settings = readHomeProfilePreferences(mutablePreferencesOf(), "primary")

        assertThat(settings.trailerAutoPlay).isFalse()
        assertThat(settings.trailerSoundEnabled).isFalse()
        assertThat(settings.trailerDelaySeconds).isEqualTo(2)
        assertThat(settings.trailerInCards).isTrue()
        assertThat(settings.showBudget).isTrue()
        assertThat(settings.showCertification).isTrue()
        assertThat(settings.autoScrollHomeOverview).isFalse()
        assertThat(settings.clockFormat).isEqualTo("24h")
        assertThat(settings.smoothScrolling).isTrue()
        assertThat(settings.contentLanguage).isEqualTo("en-US")
    }

    @Test
    fun `missing profile language uses last app language`() {
        val settings = readHomeProfilePreferences(
            mutablePreferencesOf(
                stringPreferencesKey("last_app_language") to "ar-SA"
            ),
            "primary"
        )

        assertThat(settings.contentLanguage).isEqualTo("ar-SA")
    }

    @Test
    fun `description mode updates live and stays isolated per profile`() = runTest {
        val profileId = MutableStateFlow("primary")
        val preferences = MutableStateFlow<Preferences>(mutablePreferencesOf())
        observeHomeProfilePreferences(profileId, preferences).test {
            assertThat(awaitItem().autoScrollHomeOverview).isFalse()
            preferences.value = mutablePreferencesOf(
                booleanPreferencesKey("profile_primary_auto_scroll_home_overview") to true
            )
            assertThat(awaitItem().autoScrollHomeOverview).isTrue()
            profileId.value = "secondary"
            assertThat(awaitItem().autoScrollHomeOverview).isFalse()
            profileId.value = "primary"
            assertThat(awaitItem().autoScrollHomeOverview).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `profile language overrides last app language`() {
        val settings = readHomeProfilePreferences(
            mutablePreferencesOf(
                stringPreferencesKey("last_app_language") to "ar-SA",
                stringPreferencesKey("profile_primary_content_language") to "iw-IL"
            ),
            "primary"
        )

        assertThat(settings.contentLanguage).isEqualTo("iw-IL")
    }

    @Test
    fun `logo cache is reusable only for the current content language`() {
        assertThat(isLogoCacheLanguageCurrent("de-DE", "de_de")).isTrue()
        assertThat(isLogoCacheLanguageCurrent("iw-IL", "he-IL")).isTrue()
        assertThat(isLogoCacheLanguageCurrent("en-US", "de-DE")).isFalse()
        assertThat(isLogoCacheLanguageCurrent(null, "de-DE")).isFalse()
    }
}
