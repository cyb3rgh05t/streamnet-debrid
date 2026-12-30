package com.arflix.tv.data.repository

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.arflix.tv.R
import com.arflix.tv.util.AppLogger
import com.arflix.tv.util.Constants
import com.arflix.tv.util.AuthEmailValidator
import com.arflix.tv.util.authDataStore
import com.arflix.tv.util.detectPhysicalDeviceType
import com.arflix.tv.util.settingsDataStore
import com.arflix.tv.util.hash
import com.arflix.tv.util.sanitizeEmail
import com.google.gson.JsonParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

// authDataStore is defined in com.arflix.tv.util.DataStores to avoid duplicate DataStore instances

/**
 * User profile data from Supabase
 */
@Serializable
data class UserProfile(
    val id: String = "",
    val email: String = "",
    val trakt_token: JsonObject? = null,
    val addons: String? = null,
    val default_subtitle: String? = null,
    val auto_play_next: Boolean? = null,
    val created_at: String? = null,
    val updated_at: String? = null
)

@Serializable
private data class AccountSyncStateRow(
    val user_id: String,
    val payload: String? = null,
    val updated_at: String? = null
)

@Serializable
private data class UserSettingsAccountSyncRow(
    val settings: JsonObject? = null
)

@Serializable
private data class UserSettingsAccountSyncUpdate(
    val user_id: String,
    val settings: JsonObject
)

@Serializable
private data class UserSettingsSettingsUpdate(
    val settings: JsonObject
)

@Serializable
private data class ProfileAccountSyncRow(
    val addons: String? = null
)

@Serializable
private data class ProfileAccountSyncUpdate(
    val addons: String
)

private data class AccountSyncPayloadCandidate(
    val source: String,
    val payload: String,
    val updatedAtMillis: Long,
    val revision: Long? = null
)

internal data class AccountSyncSnapshot(
    val payload: String?,
    val revision: Long?
)

private class AccountSyncPayloadRejectedException(message: String) : Exception(message)

/**
 * The backend wants the email address confirmed first (a link in a mail; the account only exists after that, or the
 * sign-in of a still unconfirmed address). Not a failure: the login screen explains what to do.
 */
class EmailConfirmationRequiredException(message: String) : Exception(message)

/** The text for an answer of the backend that asks for the confirmation, or null for every other answer. */
internal fun emailConfirmationMessageRes(code: String?, emailSent: Boolean): Int? = when (code) {
    "email_verification_required" -> R.string.auth_email_confirmation_sent
    "email_not_verified" ->
        if (emailSent) R.string.auth_email_not_verified_sent else R.string.auth_email_not_verified_waiting
    else -> null
}

private class CloudBackendHttpException(
    val statusCode: Int,
    val responseBody: String
) : Exception("Account backend request failed: HTTP $statusCode")

internal class AccountSyncRevisionConflictException(
    val currentPayload: String?,
    val currentRevision: Long
) : Exception("Account sync revision conflict")

private fun parseJsonObject(payload: String): com.google.gson.JsonObject? {
    return runCatching { JsonParser().parse(payload).asJsonObject }.getOrNull()
}

internal fun accountSyncPayloadProfileCount(payload: String): Int? {
    val root = parseJsonObject(payload) ?: return null
    if (!root.has("profiles")) return null
    return root.get("profiles")
        ?.takeIf { !it.isJsonNull && it.isJsonArray }
        ?.asJsonArray
        ?.size()
        ?: 0
}

internal fun accountSyncPayloadScopedCoverage(payload: String): Int {
    val root = parseJsonObject(payload) ?: return 0
    val profileIds = root.get("profiles")
        ?.takeIf { !it.isJsonNull && it.isJsonArray }
        ?.asJsonArray
        ?.mapNotNull { profile ->
            profile
                ?.takeIf { !it.isJsonNull && it.isJsonObject }
                ?.asJsonObject
                ?.stringValue("id")
                ?.takeIf { it.isNotBlank() }
        }
        ?.toSet()
        .orEmpty()
    if (profileIds.isEmpty()) return 0

    val scopedKeys = listOf(
        "profileSettingsById",
        "addonsByProfile",
        "catalogsByProfile",
        "hiddenPreinstalledByProfile",
        "hiddenAddonByProfile",
        "hiddenHomeServerByProfile",
        "iptvByProfile",
        "watchlistByProfile"
    )

    return scopedKeys.sumOf { key ->
        val obj = root.getObject(key) ?: return@sumOf 0
        profileIds.count { profileId -> obj.has(profileId) }
    }
}

internal fun accountSyncPayloadRestoreRank(payload: String): Int {
    val root = parseJsonObject(payload) ?: return 0
    val profiles = root.get("profiles")
        ?.takeIf { !it.isJsonNull && it.isJsonArray }
        ?.asJsonArray
    val profileCount = if (root.has("profiles")) profiles?.size() ?: 0 else null
    val hasUsefulProfiles = when {
        profileCount == null -> false
        profileCount > 1 -> true
        profileCount == 1 -> profiles?.get(0)
            ?.takeIf { !it.isJsonNull && it.isJsonObject }
            ?.asJsonObject
            ?.let { !it.isPlaceholderCloudProfile() }
            ?: false
        else -> false
    }
    val hasConfiguredState = root.hasConfiguredAccountState()
    val hasFullSnapshotShape = root.hasFullAccountSnapshotShape()

    return when {
        profileCount != null && profileCount <= 0 -> 0
        profileCount != null && profileCount > 1 && hasFullSnapshotShape -> 80
        profileCount != null && profileCount > 1 -> 70
        (hasUsefulProfiles || hasConfiguredState) && hasFullSnapshotShape -> 50
        hasUsefulProfiles || hasConfiguredState -> 40
        profileCount == null && hasFullSnapshotShape -> 30
        profileCount == null -> 20
        else -> 10
    }
}

internal fun accountSyncPayloadSaveSucceeded(
    accountSyncSaved: Boolean,
    userSettingsSaved: Boolean,
    profileAddonsSaved: Boolean
): Boolean {
    return accountSyncSaved || userSettingsSaved || profileAddonsSaved
}

private fun accountSyncPayloadsMatch(expected: String, actual: String?): Boolean {
    if (actual.isNullOrBlank()) return false
    if (expected == actual) return true
    return runCatching {
        val expectedJson = JSONObject(expected)
        val actualJson = JSONObject(actual)
        expectedJson.remove("updatedAt")
        actualJson.remove("updatedAt")
        expectedJson.toString() == actualJson.toString()
    }.getOrDefault(false)
}

private fun safePostgrestError(body: String): String {
    if (body.isBlank()) return "empty response"
    val parsed = try { JSONObject(body) } catch (e: org.json.JSONException) { null }
    return parsed?.optString("message")?.takeIf { it.isNotBlank() }
        ?: parsed?.optString("error")?.takeIf { it.isNotBlank() }
        ?: body.take(180)
}

private fun com.google.gson.JsonObject.isPlaceholderCloudProfile(): Boolean {
    val name = stringValue("name").trim()
    val avatarId = intValue("avatarId")
    val avatarImageVersion = longValue("avatarImageVersion")
    val isKidsProfile = booleanValue("isKidsProfile")
    val isLocked = booleanValue("isLocked")
    val pin = stringValue("pin").trim()

    return name.equals("Profile 1", ignoreCase = true) &&
        avatarId == 0 &&
        avatarImageVersion <= 0L &&
        !isKidsProfile &&
        !isLocked &&
        pin.isBlank()
}

private fun com.google.gson.JsonObject.hasFullAccountSnapshotShape(): Boolean {
    return has("profileSettingsById") ||
        has("addonsByProfile") ||
        has("catalogsByProfile") ||
        has("iptvByProfile") ||
        has("watchlistByProfile")
}

private fun com.google.gson.JsonObject.hasConfiguredAccountState(): Boolean {
    if (arraySize("addons") > 0) return true
    if (stringValue("iptvM3uUrl").isNotBlank()) return true

    return objectHasNonEmptyArray("addonsByProfile") ||
        objectHasNonEmptyArray("watchlistByProfile") ||
        objectHasConfiguredIptvProfile("iptvByProfile")
}

private fun com.google.gson.JsonObject.objectHasNonEmptyArray(key: String): Boolean {
    val obj = getObject(key) ?: return false
    obj.entrySet().forEach { (_, value) ->
        if (value != null && !value.isJsonNull && value.isJsonArray && value.asJsonArray.size() > 0) {
            return true
        }
    }
    return false
}

private fun com.google.gson.JsonObject.objectHasConfiguredIptvProfile(key: String): Boolean {
    val obj = getObject(key) ?: return false
    obj.entrySet().forEach { (_, rawValue) ->
        val value = rawValue
            ?.takeIf { !it.isJsonNull && it.isJsonObject }
            ?.asJsonObject
            ?: return@forEach
        if (value.stringValue("m3uUrl").isNotBlank()) return true
        if (value.stringValue("epgUrl").isNotBlank()) return true
        if (value.arraySize("playlists") > 0) return true
        if (value.arraySize("favoriteChannels") > 0) return true
        if (value.arraySize("favoriteGroups") > 0) return true
    }
    return false
}

private fun com.google.gson.JsonObject.getObject(key: String): com.google.gson.JsonObject? {
    return get(key)
        ?.takeIf { !it.isJsonNull && it.isJsonObject }
        ?.asJsonObject
}

private fun com.google.gson.JsonObject.arraySize(key: String): Int {
    return get(key)
        ?.takeIf { !it.isJsonNull && it.isJsonArray }
        ?.asJsonArray
        ?.size()
        ?: 0
}

private fun com.google.gson.JsonObject.stringValue(key: String): String {
    return runCatching {
        get(key)
            ?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
            ?.asString
            .orEmpty()
    }.getOrDefault("")
}

private fun com.google.gson.JsonObject.intValue(key: String): Int {
    return runCatching {
        get(key)
            ?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
            ?.asInt
            ?: 0
    }.getOrDefault(0)
}

private fun com.google.gson.JsonObject.longValue(key: String): Long {
    return runCatching {
        get(key)
            ?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
            ?.asLong
            ?: 0L
    }.getOrDefault(0L)
}

private fun com.google.gson.JsonObject.booleanValue(key: String): Boolean {
    return runCatching {
        get(key)
            ?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
            ?.asBoolean
            ?: false
    }.getOrDefault(false)
}

/**
 * Authentication state
 */
sealed class AuthState {
    data object Loading : AuthState()
    data object NotAuthenticated : AuthState()
    data class Authenticated(
        val userId: String,
        val email: String,
        val profile: UserProfile?
    ) : AuthState()
    data class Error(val message: String) : AuthState()
}

internal fun resolveCloudConnectionState(authState: AuthState, hasAuthenticatedProfile: Boolean): Boolean =
    when (authState) {
        is AuthState.Authenticated -> true
        AuthState.NotAuthenticated -> false
        AuthState.Loading, is AuthState.Error -> hasAuthenticatedProfile
    }

internal fun resolveCloudStartupUserId(
    refreshRequired: Boolean,
    refreshTokenAvailable: Boolean,
    refreshSucceeded: Boolean,
    persistedUserId: String?,
    accessTokenUserId: String?,
): String? = when {
    !refreshRequired || refreshSucceeded -> persistedUserId ?: accessTokenUserId
    refreshTokenAvailable -> persistedUserId
    else -> null
}?.takeIf { it.isNotBlank() }

internal fun shouldClearRejectedCloudSession(
    rejectedRefreshToken: String,
    currentRefreshToken: String?,
): Boolean = currentRefreshToken.isNullOrBlank() || currentRefreshToken == rejectedRefreshToken

internal fun resolveCloudStartupFailureState(hasPersistedIdentity: Boolean): AuthState =
    if (hasPersistedIdentity) {
        AuthState.Error("Cloud session check temporarily unavailable")
    } else {
        AuthState.NotAuthenticated
    }

/**
 * Repository for Supabase authentication and user profile management
 */
@Singleton
class AuthRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val traktRepositoryProvider: Provider<TraktRepository>,
    private val cloudSyncRepositoryProvider: Provider<CloudSyncRepository>
) {
    private val TAG = "AuthRepository"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val accountSyncMutationMutex = Mutex()
    private val tokenRefreshMutex = Mutex()
    @Volatile private var accountSyncRevision: Long? = null
    @Volatile private var accountSyncRevisionUserId: String? = null

    /**
     * Random id of this installation. It is sent with every account-sync push so the server can tag the
     * realtime event with its origin, and the origin device can ignore the echo of its own change.
     */
    val syncSourceDeviceId: String by lazy {
        val prefs = context.getSharedPreferences("cloud_sync_device", Context.MODE_PRIVATE)
        prefs.getString("source_device_id", null)?.takeIf { it.isNotBlank() }
            ?: java.util.UUID.randomUUID().toString().also {
                prefs.edit().putString("source_device_id", it).apply()
            }
    }
    private val ACCOUNT_SYNC_PAYLOAD_KEY = "accountSyncPayload"
    private val ACCOUNT_SYNC_UPDATED_AT_KEY = "accountSyncUpdatedAt"
    private val PROFILE_SYNC_PAYLOAD_KEY = "__arvioAccountSyncPayload"
    private val PROFILE_SYNC_UPDATED_AT_KEY = "__arvioAccountSyncUpdatedAt"
    private val PROFILE_SYNC_LEGACY_ADDONS_KEY = "__arvioLegacyAddons"
    private val ACCOUNT_SYNC_SOURCE_CLOUD = "cloud_account_sync"
    private val ACCOUNT_SYNC_SOURCE_PRIMARY = "account_sync_state"
    private val ACCOUNT_SYNC_SOURCE_USER_SETTINGS = "user_settings"
    private val ACCOUNT_SYNC_SOURCE_PROFILE_ADDONS = "profile_addons"

    // DataStore keys
    private object PrefsKeys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_EMAIL = stringPreferencesKey("user_email")
    }


    // True once the server rejected the saved login (revoked or expired session) and until the user signs in again.
    // Kept on disk so the hint is still shown after an app restart; a deliberate sign-out does not set it.
    private val sessionStatePrefs by lazy { context.getSharedPreferences("cloud_session_state", Context.MODE_PRIVATE) }
    private val _cloudSessionLost by lazy { MutableStateFlow(sessionStatePrefs.getBoolean("session_lost", false)) }
    val cloudSessionLost: StateFlow<Boolean> get() = _cloudSessionLost.asStateFlow()

    private fun setCloudSessionLost(lost: Boolean) {
        if (_cloudSessionLost.value == lost) return
        _cloudSessionLost.value = lost
        sessionStatePrefs.edit().putBoolean("session_lost", lost).apply()
    }

    // Auth state
    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    // User profile
    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    /**
     * Check if user is logged in on app start
     * Note: Supabase SDK requires main thread for initialization (lifecycle observers)
     */
    suspend fun checkAuthState() {
        var hasPersistedIdentity = false
        try {
            val prefs = context.authDataStore.data.first()
            val accessToken = prefs[PrefsKeys.ACCESS_TOKEN]
            val refreshToken = prefs[PrefsKeys.REFRESH_TOKEN]
            val cachedUserId = prefs[PrefsKeys.USER_ID]
            val cachedEmail = prefs[PrefsKeys.USER_EMAIL]

            val hasAccessToken = !accessToken.isNullOrBlank()
            val hasRefreshToken = !refreshToken.isNullOrBlank()
            hasPersistedIdentity = !cachedUserId.isNullOrBlank() && (hasAccessToken || hasRefreshToken)
            if (hasPersistedIdentity) {
                _userProfile.value = UserProfile(id = cachedUserId!!, email = cachedEmail.orEmpty())
            }

            if (Constants.CLOUD_SYNC_ENABLED) {
                val shouldRefreshCloudToken = !hasAccessToken || isJwtExpired(accessToken ?: "")
                val usableAccessToken = when {
                    !shouldRefreshCloudToken -> accessToken
                    hasRefreshToken -> refreshAccessToken(force = false)
                    else -> null
                }
                // A rejected refresh clears the persisted session. Re-read after the
                // request so a stale in-memory user ID cannot authenticate it again.
                // Transient failures leave the persisted identity intact for a later retry.
                val currentPrefs = if (shouldRefreshCloudToken && hasRefreshToken) {
                    context.authDataStore.data.first()
                } else {
                    prefs
                }
                val userId = resolveCloudStartupUserId(
                    refreshRequired = shouldRefreshCloudToken,
                    refreshTokenAvailable = hasRefreshToken,
                    refreshSucceeded = !usableAccessToken.isNullOrBlank(),
                    persistedUserId = currentPrefs[PrefsKeys.USER_ID],
                    accessTokenUserId = usableAccessToken?.let { extractUserIdFromAccessToken(it) },
                )
                val email = currentPrefs[PrefsKeys.USER_EMAIL]
                    ?: cachedEmail
                    ?: usableAccessToken?.let { extractUserEmailFromAccessToken(it) }
                    ?: ""

                if (!userId.isNullOrBlank()) {
                    if (!shouldRefreshCloudToken && !usableAccessToken.isNullOrBlank() && !refreshToken.isNullOrBlank()) {
                        storeRawSessionTokens(
                            accessToken = usableAccessToken,
                            refreshToken = refreshToken,
                            userId = userId,
                            email = email
                        )
                    }
                    val profile = UserProfile(id = userId, email = email)
                    traktRepositoryProvider.get().setUserId(userId)
                    _userProfile.value = profile
                    setCloudSessionLost(false)
                    _authState.value = AuthState.Authenticated(userId, email, profile)
                } else {
                    _authState.value = AuthState.NotAuthenticated
                }
                return
            }

            _authState.value = AuthState.NotAuthenticated
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            AppLogger.e("Auth", "Cloud session check failed", e)
            _authState.value = resolveCloudStartupFailureState(hasPersistedIdentity)
        }
    }

    /**
     * Sign in with email and password
     */
    suspend fun signIn(email: String, password: String): Result<Unit> {
        val normalizedEmail = AuthEmailValidator.normalize(email)
        AuthEmailValidator.validate(normalizedEmail, rejectDisposable = false)?.let { messageRes ->
            val message = context.getString(messageRes)
            return Result.failure(Exception(message))
        }
        return try {
            AppLogger.breadcrumb("Auth", "email_sign_in_start")

            if (Constants.CLOUD_SYNC_ENABLED) {
                val tokens = signInCloudAccountSession(normalizedEmail, password)
                return signInWithSessionTokens(tokens.accessToken, tokens.refreshToken).also {
                    if (it.isSuccess) {
                        AppLogger.breadcrumb("Auth", "email_sign_in_success_cloud")
                    }
                }
            }

            val message = context.getString(R.string.auth_signin_failed)
            Result.failure(Exception(message))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is EmailConfirmationRequiredException) {
                AppLogger.breadcrumb("Auth", "email_sign_in_needs_confirmation")
                return Result.failure(e)
            }

            val message = safeErrorMessage(e, context.getString(R.string.auth_signin_failed))
            AppLogger.breadcrumb("Auth", "email_sign_in_failed ${e::class.java.simpleName}", severity = "warning")
            Result.failure(Exception(message))
        }
    }

    /**
     * Sign up with email and password
     */
    suspend fun signUp(email: String, password: String): Result<Unit> {
        val normalizedEmail = AuthEmailValidator.normalize(email)
        AuthEmailValidator.validate(normalizedEmail)?.let { messageRes ->
            val message = context.getString(messageRes)
            return Result.failure(Exception(message))
        }
        return try {
            AppLogger.breadcrumb("Auth", "email_sign_up_start")

            val tokens = createCloudAccountSession(normalizedEmail, password)
            signInWithSessionTokens(tokens.accessToken, tokens.refreshToken).also {
                if (it.isSuccess) {
                    AppLogger.breadcrumb("Auth", "email_sign_up_success")
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is EmailConfirmationRequiredException) {
                AppLogger.breadcrumb("Auth", "email_sign_up_needs_confirmation")
                return Result.failure(e)
            }

            val message = safeErrorMessage(e, context.getString(R.string.auth_signup_failed))
            AppLogger.recordException(
                throwable = e,
                context = mapOf(
                    "error_area" to "Auth",
                    "auth_flow" to "email_sign_up",
                    "auth_error" to message
                )
            )
            Result.failure(Exception(message))
        }
    }

    private data class CloudAccountSession(
        val accessToken: String,
        val refreshToken: String
    )

    private suspend fun signInCloudAccountSession(email: String, password: String): CloudAccountSession {
        return requestCloudAccountSession(
            url = Constants.AUTH_LOGIN_URL,
            email = email,
            password = password,
            defaultError = context.getString(R.string.auth_signin_failed)
        )
    }

    private suspend fun createCloudAccountSession(email: String, password: String): CloudAccountSession {
        return requestCloudAccountSession(
            url = Constants.CLOUD_AUTH_EMAIL_URL,
            email = email,
            password = password,
            defaultError = context.getString(R.string.auth_unable_create_account)
        )
    }

    private suspend fun requestCloudAccountSession(
        url: String,
        email: String,
        password: String,
        defaultError: String
    ): CloudAccountSession {
        return withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("email", email)
                .put("password", password)
                .put("device_type", detectPhysicalDeviceType(context).name.lowercase())
                .toString()

            val request = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val json = try { JSONObject(body) } catch (e: org.json.JSONException) { null }
                if (!response.isSuccessful) {
                    emailConfirmationMessageRes(json?.optString("code"), json?.optBoolean("email_sent", false) == true)
                        ?.let { throw EmailConfirmationRequiredException(context.getString(it)) }
                    val message = if (
                        response.code == 401 &&
                        json?.optString("code") != "password_setup_required"
                    ) {
                        context.getString(R.string.auth_invalid_credentials_with_signup)
                    } else {
                        cloudAuthErrorMessage(json, defaultError)
                    }
                    throw IllegalStateException(message)
                }

                val accessToken = json?.optString("access_token").orEmpty()
                val refreshToken = json?.optString("refresh_token").orEmpty()
                if (accessToken.isBlank() || refreshToken.isBlank()) {
                    throw IllegalStateException(context.getString(R.string.auth_response_incomplete))
                }
                CloudAccountSession(accessToken, refreshToken)
            }
        }
    }

    /**
     * Sign in by importing Supabase access/refresh tokens obtained from device auth flow.
     */
    suspend fun signInWithSessionTokens(
        accessToken: String,
        refreshToken: String
    ): Result<Unit> {
        return try {
            _authState.value = AuthState.Loading
            val resolvedUserId = extractUserIdFromAccessToken(accessToken)
            val resolvedEmail = extractUserEmailFromAccessToken(accessToken)
                ?: context.authDataStore.data.first()[PrefsKeys.USER_EMAIL]

            if (!resolvedUserId.isNullOrBlank()) {
                // Signing into a different account without a sign-out must not inherit the previous
                // account's local addons/settings: they would win the cloud merge and be pushed
                // into the new account.
                val previousUserId = context.authDataStore.data.first()[PrefsKeys.USER_ID]
                if (!previousUserId.isNullOrBlank() && previousUserId != resolvedUserId) {
                    AppLogger.breadcrumb("Auth", "account_switch_clear_local_state")
                    runCatching { traktRepositoryProvider.get().logout() }
                    runCatching { context.settingsDataStore.edit { prefs -> prefs.clear() } }
                }
                storeRawSessionTokens(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    userId = resolvedUserId,
                    email = resolvedEmail
                )
            }

            if (!resolvedUserId.isNullOrBlank()) {
                val profile = UserProfile(id = resolvedUserId, email = resolvedEmail ?: "")
                _userProfile.value = profile
                setCloudSessionLost(false)
                _authState.value = AuthState.Authenticated(
                    resolvedUserId,
                    resolvedEmail ?: profile.email,
                    profile
                )
                AppLogger.breadcrumb("Auth", "session_import_success")
                Result.success(Unit)
            } else {
                val message = context.getString(R.string.auth_failed_import_session)
                _authState.value = AuthState.Error(message)
                AppLogger.breadcrumb("Auth", "session_import_missing_user", severity = "warning")
                Result.failure(Exception(message))
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            val message = safeErrorMessage(e, context.getString(R.string.auth_signin_failed))
            _authState.value = AuthState.Error(message)
            AppLogger.recordException(
                throwable = e,
                context = mapOf(
                    "error_area" to "Auth",
                    "auth_flow" to "session_import",
                    "auth_error" to message
                )
            )
            Result.failure(Exception(message))
        }
    }

    /**
     * Sign out
     */
    suspend fun signOut() {
        // Push final state before signing out, but never let a slow network/cloud
        // request trap the user on the settings screen.
        withTimeoutOrNull(2_500L) {
            runCatching { cloudSyncRepositoryProvider.get().pushToCloud(force = true) }
                .onFailure { error ->
                    AppLogger.breadcrumb(
                        tag = "Auth",
                        message = "sign_out_final_push_failed ${error::class.java.simpleName}",
                        severity = "warning"
                    )
                }
        } ?: AppLogger.breadcrumb(
            tag = "Auth",
            message = "sign_out_final_push_timeout",
            severity = "warning"
        )

        runCatching { traktRepositoryProvider.get().logout() }

        // Clear ALL local data (auth + settings + user preferences)
        runCatching { context.authDataStore.edit { prefs -> prefs.clear() } }
        runCatching { context.settingsDataStore.edit { prefs -> prefs.clear() } }

        _userProfile.value = null
        // A deliberate sign-out is not a lost connection.
        setCloudSessionLost(false)
        _authState.value = AuthState.NotAuthenticated
    }

    private fun safeErrorMessage(error: Exception?, fallback: String): String {
        val rawMessage = error?.message?.streamNetBranded() ?: return fallback
        val message = rawMessage.lowercase()
        val cloudPasswordHelp =
            "Invalid email or password. If this is an existing StreamNet Cloud account, create a new password on the StreamNet Cloud authentication page and then sign in again."
        return when {
            "arvio cloud moved" in message || "StreamNet Cloud moved" in message || "password setup" in message -> rawMessage
            Constants.CLOUD_SYNC_ENABLED && "invalid email or password" in message -> cloudPasswordHelp
            "database error saving new user" in message -> context.getString(R.string.auth_account_exists)
            "settingssessionmanager" in message -> context.getString(R.string.auth_signin_retry)
            "invalid login credentials" in message -> context.getString(R.string.auth_invalid_credentials)
            "email not confirmed" in message || "confirm" in message -> context.getString(R.string.auth_verify_email)
            "user already" in message || "already registered" in message -> context.getString(R.string.auth_account_exists)
            else -> fallback
        }
    }

    /**
     * Update user profile
     */
    suspend fun updateProfile(profile: UserProfile): Result<Unit> {
        _userProfile.value = profile
        return Result.success(Unit)
    }

    /**
     * Get Trakt token from profile
     */
    fun getTraktAccessToken(): String? {
        return _userProfile.value?.trakt_token?.get("access_token")?.jsonPrimitive?.content
    }

    /**
     * Check if user has Trakt linked
     */
    fun isTraktLinked(): Boolean {
        return _userProfile.value?.trakt_token != null
    }

    /**
     * Get current user ID
     */
    fun getCurrentUserId(): String? {
        return when (val state = _authState.value) {
            is AuthState.Authenticated -> state.userId
            else -> null
        }
    }

    fun getCurrentUserEmail(): String? {
        return when (val state = _authState.value) {
            is AuthState.Authenticated -> state.email
            else -> _userProfile.value?.email
        }?.takeIf { it.isNotBlank() }
    }

    suspend fun getCurrentUserIdForSync(): String? {
        getCurrentUserId()?.takeIf { it.isNotBlank() }?.let { return it }

        if (Constants.CLOUD_SYNC_ENABLED) {
            val prefs = context.authDataStore.data.first()
            val userId = prefs[PrefsKeys.USER_ID]?.takeIf { it.isNotBlank() }
            val email = prefs[PrefsKeys.USER_EMAIL]?.takeIf { it.isNotBlank() } ?: ""
            if (!userId.isNullOrBlank()) {
                val currentProfile = _userProfile.value
                if (_authState.value !is AuthState.Authenticated) {
                    _authState.value = AuthState.Authenticated(
                        userId = userId,
                        email = email,
                        profile = currentProfile ?: UserProfile(id = userId, email = email)
                    )
                }
                return userId
            }
        }

        return context.authDataStore.data.first()[PrefsKeys.USER_ID]?.takeIf { it.isNotBlank() }
    }

    suspend fun hasValidCloudSyncSession(): Boolean {
        return !getAccessToken().isNullOrBlank()
    }

    /** Get the active account-backend access token for API calls. */
    suspend fun getAccessToken(): String? {
        val prefs = context.authDataStore.data.first()
        val cached = prefs[PrefsKeys.ACCESS_TOKEN]
        return if (!cached.isNullOrBlank() && !isJwtExpired(cached)) {
            cached
        } else {
            refreshAccessToken(force = false)
        }
    }

    suspend fun refreshAccessToken(): String? = refreshAccessToken(force = true)

    private suspend fun refreshAccessToken(
        force: Boolean,
        staleAccessToken: String? = null,
    ): String? = tokenRefreshMutex.withLock {
        val prefs = context.authDataStore.data.first()
        val currentAccessToken = prefs[PrefsKeys.ACCESS_TOKEN]
        val anotherRequestAlreadyRefreshed = staleAccessToken != null &&
            currentAccessToken != staleAccessToken &&
            !currentAccessToken.isNullOrBlank() &&
            !isJwtExpired(currentAccessToken)
        if (anotherRequestAlreadyRefreshed || (!force && !currentAccessToken.isNullOrBlank() && !isJwtExpired(currentAccessToken))) {
            return@withLock currentAccessToken
        }

        val refreshToken = prefs[PrefsKeys.REFRESH_TOKEN]
        if (refreshToken.isNullOrBlank()) return@withLock null
        refreshCloudAccessToken(refreshToken)
    }

    private suspend fun refreshCloudAccessToken(refreshToken: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(Constants.AUTH_REFRESH_URL)
                    .post(
                        JSONObject()
                            .put("refresh_token", refreshToken)
                            .toString()
                            .toRequestBody(jsonMediaType)
                    )
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        if (response.code == 401 || response.code == 403) {
                            clearInvalidCloudSession(refreshToken)
                        }
                        return@withContext null
                    }
                    val json = JSONObject(body)
                    val accessToken = json.optString("access_token")
                    val newRefreshToken = json.optString("refresh_token")
                    if (accessToken.isBlank() || newRefreshToken.isBlank()) return@withContext null
                    val user = json.optJSONObject("user")
                    val userId = user?.optString("id")?.takeIf { it.isNotBlank() }
                        ?: extractUserIdFromAccessToken(accessToken)
                    val email = user?.optString("email")?.takeIf { it.isNotBlank() }
                        ?: extractUserEmailFromAccessToken(accessToken)
                        ?: context.authDataStore.data.first()[PrefsKeys.USER_EMAIL]
                    if (userId.isNullOrBlank()) return@withContext null
                    storeRawSessionTokens(
                        accessToken = accessToken,
                        refreshToken = newRefreshToken,
                        userId = userId,
                        email = email
                    )
                    accessToken
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e

                null
            }
        }
    }

    private suspend fun clearInvalidCloudSession(rejectedRefreshToken: String) {
        var sessionCleared = false
        context.authDataStore.edit { prefs ->
            if (shouldClearRejectedCloudSession(rejectedRefreshToken, prefs[PrefsKeys.REFRESH_TOKEN])) {
                prefs.clear()
                sessionCleared = true
            }
        }
        if (!sessionCleared) return
        setCloudSessionLost(true)
        _userProfile.value = null
        _authState.value = AuthState.NotAuthenticated
        AppLogger.breadcrumb("Auth", "cloud_session_revoked", severity = "warning")
    }

    /**
     * Checks if a JWT token is expired.
     *
     * SECURITY: Tokens without an `exp` claim are considered INVALID/EXPIRED.
     * This prevents accepting tokens that never expire.
     *
     * @param token The JWT token to check
     * @param bufferSeconds Buffer time before actual expiration (default 60s)
     * @return true if expired or invalid, false if still valid
     */
    private fun isJwtExpired(token: String, bufferSeconds: Long = 60): Boolean {
        return try {
            val parts = token.split(".")
            if (parts.size < 2) return true
            val payload = String(
                Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP),
                Charsets.UTF_8
            )
            val json = JSONObject(payload)
            // SECURITY FIX: Reject tokens without exp claim
            if (!json.has("exp")) {
                return true
            }
            val exp = json.getLong("exp")
            if (exp <= 0L) {
                return true
            }
            val now = java.lang.System.currentTimeMillis() / 1000L
            exp <= now + bufferSeconds
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            true
        }
    }

    private suspend fun storeRawSessionTokens(
        accessToken: String,
        refreshToken: String,
        userId: String,
        email: String?
    ) {
        context.authDataStore.edit { prefs ->
            prefs[PrefsKeys.ACCESS_TOKEN] = accessToken
            prefs[PrefsKeys.REFRESH_TOKEN] = refreshToken
            prefs[PrefsKeys.USER_ID] = userId
            if (!email.isNullOrBlank()) {
                prefs[PrefsKeys.USER_EMAIL] = email
            }
        }
    }

    private fun extractUserIdFromAccessToken(accessToken: String): String? {
        return decodeJwtPayload(accessToken)?.optString("sub")?.takeIf { it.isNotBlank() }
    }

    private fun extractUserEmailFromAccessToken(accessToken: String): String? {
        return decodeJwtPayload(accessToken)?.optString("email")?.takeIf { it.isNotBlank() }
    }

    private fun decodeJwtPayload(token: String): JSONObject? {
        return try {
            val parts = token.split(".")
            if (parts.size < 2) return null
            val payload = String(
                Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP),
                Charsets.UTF_8
            )
            JSONObject(payload)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            null
        }
    }

    /**
     * Get addons JSON from profile
     */
    fun getAddonsFromProfile(): String? {
        return _userProfile.value?.addons
    }

    /** Load the current profile addons from local account state. */
    suspend fun getAddonsFromProfileFresh(): Result<String?> {
        if (getCurrentUserId() == null) return Result.failure(Exception("Not logged in"))
        return Result.success(_userProfile.value?.addons)
    }

    /** Save addons to the local account profile state. */
    suspend fun saveAddonsToProfile(addonsJson: String): Result<Unit> {
        val userId = getCurrentUserId() ?: return Result.failure(Exception("Not logged in"))
        val currentProfile = _userProfile.value
        val resolvedEmail = currentProfile?.email
            ?: (authState.value as? AuthState.Authenticated)?.email
            ?: ""
        _userProfile.value = (currentProfile ?: UserProfile(id = userId, email = resolvedEmail)).copy(
            id = userId,
            email = resolvedEmail,
            addons = addonsJson
        )
        return Result.success(Unit)
    }

    /**
     * Get default subtitle from profile
     */
    fun getDefaultSubtitleFromProfile(): String? {
        return _userProfile.value?.default_subtitle
    }

    /** Save default subtitle to the local account profile state. */
    suspend fun saveDefaultSubtitleToProfile(subtitle: String?): Result<Unit> {
        getCurrentUserId() ?: return Result.failure(Exception("Not logged in"))
        val currentProfile = _userProfile.value ?: return Result.failure(Exception("No profile"))
        _userProfile.value = currentProfile.copy(default_subtitle = subtitle)
        return Result.success(Unit)
    }

    /**
     * Get auto play next from profile
     */
    fun getAutoPlayNextFromProfile(): Boolean? {
        return _userProfile.value?.auto_play_next
    }

    /** Save auto play next to the local account profile state. */
    suspend fun saveAutoPlayNextToProfile(autoPlayNext: Boolean): Result<Unit> {
        getCurrentUserId() ?: return Result.failure(Exception("Not logged in"))
        val currentProfile = _userProfile.value ?: return Result.failure(Exception("No profile"))
        _userProfile.value = currentProfile.copy(auto_play_next = autoPlayNext)
        return Result.success(Unit)
    }

    suspend fun loadAccountSyncPayload(): Result<String?> = loadAccountSyncSnapshot().map { it.payload }

    internal suspend fun loadAccountSyncSnapshot(): Result<AccountSyncSnapshot> {
        val userId = getCurrentUserIdForSync() ?: return Result.failure(Exception("Not logged in"))
        return loadAccountSyncPayloadFromCloud().map { candidate ->
            AccountSyncSnapshot(
                payload = candidate?.payload,
                revision = candidate?.revision ?: accountSyncRevision.takeIf { accountSyncRevisionUserId == userId }
            )
        }
    }

    private suspend fun loadAccountSyncPayloadFromCloud(): Result<AccountSyncPayloadCandidate?> {
        return runCatching {
            val responseBody = callCloudBackend(
                url = Constants.ACCOUNT_SYNC_PULL_URL,
                body = JSONObject().toString()
            )
            val json = JSONObject(responseBody)
            val revision = json.optLong("revision", 0L).coerceAtLeast(0L)
            accountSyncRevision = revision
            accountSyncRevisionUserId = getCurrentUserIdForSync()
            val payloadValue = json.opt("payload") ?: return@runCatching null
            if (payloadValue == JSONObject.NULL) return@runCatching null
            val payload = when (payloadValue) {
                is JSONObject -> payloadValue.toString()
                is String -> payloadValue
                else -> payloadValue.toString()
            }.takeIf { it.isNotBlank() && it != "null" } ?: return@runCatching null

            AccountSyncPayloadCandidate(
                source = ACCOUNT_SYNC_SOURCE_CLOUD,
                payload = payload,
                updatedAtMillis = maxOf(
                    payloadUpdatedAtMillis(payload),
                    parseInstantMillis(json.optString("updatedAt").takeIf { it.isNotBlank() }),
                    parseInstantMillis(json.optString("payloadUpdatedAt").takeIf { it.isNotBlank() })
                ),
                revision = revision
            )
        }
    }

    suspend fun saveAccountSyncPayload(payload: String): Result<Unit> {
        val userId = getCurrentUserIdForSync()
        val expectedRevision = accountSyncRevision.takeIf { accountSyncRevisionUserId == userId }
        return saveAccountSyncPayload(payload, expectedRevision)
    }

    /** The cloud revision the last upload or download of this session left behind (null if unknown). */
    internal suspend fun currentAccountSyncRevision(): Long? {
        val userId = getCurrentUserIdForSync()
        return accountSyncRevision.takeIf { accountSyncRevisionUserId == userId }
    }

    /**
     * The revision the cloud holds right now, without downloading the snapshot. Null on any
     * failure (offline, older backend, expired session), so callers fall back to a full pull.
     */
    internal suspend fun fetchRemoteAccountSyncRevision(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val token = getAccessToken()?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val request = Request.Builder()
                .url(Constants.ACCOUNT_SYNC_REVISION_URL)
                .header("Authorization", "Bearer $token")
                .header("Cache-Control", "no-cache, no-store")
                .get()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = JSONObject(response.body?.string().orEmpty())
                if (!json.has("revision")) null else json.optLong("revision", -1L).takeIf { it >= 0L }
            }
        }.getOrNull()
    }

    internal suspend fun saveAccountSyncPayload(payload: String, expectedRevision: Long?): Result<Unit> {
        getCurrentUserIdForSync() ?: return Result.failure(Exception("Not logged in"))
        return saveAccountSyncPayloadToCloud(payload, expectedRevision)
    }

    private suspend fun saveAccountSyncPayloadToCloud(payload: String, expectedRevision: Long?): Result<Unit> {
        return try {
            val payloadValue = try { JSONObject(payload) } catch (e: org.json.JSONException) { null } ?: payload
            val userId = getCurrentUserIdForSync()
            val body = JSONObject().put("payload", payloadValue).put("sourceDeviceId", syncSourceDeviceId).apply {
                expectedRevision?.let { put("expectedRevision", it) }
            }.toString()
            val responseBody = callCloudBackend(
                url = Constants.ACCOUNT_SYNC_PUSH_URL,
                body = body
            )
            val responseJson = try { JSONObject(responseBody) } catch (e: org.json.JSONException) { null }
            if (responseJson == null || !responseJson.optBoolean("accepted", false)) {
                val reason = responseJson?.optString("reason", "invalid_response") ?: "invalid_response"
                throw AccountSyncPayloadRejectedException("Cloud sync upload rejected: $reason")
            }
            responseJson.optLong("revision", -1L)
                .takeIf { it >= 0L }
                ?.let {
                    accountSyncRevision = it
                    accountSyncRevisionUserId = userId
                }
            Result.success(Unit)
        } catch (e: CloudBackendHttpException) {
            if (e.statusCode != 409) return Result.failure(e)
            val conflictJson = runCatching { JSONObject(e.responseBody) }.getOrNull()
            val currentRevision = conflictJson?.optLong("revision", 0L)?.coerceAtLeast(0L) ?: 0L
            val currentPayloadValue = conflictJson?.optJSONObject("current")?.opt("payload")
            val currentPayload = when (currentPayloadValue) {
                null, JSONObject.NULL -> null
                is JSONObject -> currentPayloadValue.toString()
                is String -> currentPayloadValue
                else -> currentPayloadValue.toString()
            }
            accountSyncRevision = currentRevision
            accountSyncRevisionUserId = getCurrentUserIdForSync()
            Result.failure(AccountSyncRevisionConflictException(currentPayload, currentRevision))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            Result.failure(e)
        }
    }

    private suspend fun callCloudBackend(url: String, body: String): String {
        val accessToken = getAccessToken()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Session expired")
        return try {
            callCloudBackendOnce(url, body, accessToken)
        } catch (error: CloudBackendHttpException) {
            if (error.statusCode != 401) throw error
            val refreshedToken = refreshAccessToken(
                force = true,
                staleAccessToken = accessToken,
            ) ?: throw IllegalStateException("Session expired")
            callCloudBackendOnce(url, body, refreshedToken)
        }
    }

    private suspend fun callCloudBackendOnce(
        url: String,
        body: String,
        accessToken: String,
    ): String {
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .header("Cache-Control", "no-cache, no-store")
                .post(body.toRequestBody(jsonMediaType))
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw CloudBackendHttpException(response.code, responseBody)
                }
                responseBody
            }
        }
    }

    private fun cloudAuthErrorMessage(json: JSONObject?, defaultError: String): String {
        if (json == null) return defaultError
        val code = json.optString("code")
        val message = (json.optString("error").takeIf { it.isNotBlank() } ?: defaultError).streamNetBranded()
        if (code == "password_setup_required") {
            val setupError = json.optString("setup_error")
                .takeIf { it.isNotBlank() && it != "null" }
                ?.streamNetBranded()
            return if (json.optBoolean("email_sent", false)) {
                "$message Check your email to create the new password."
            } else if (!setupError.isNullOrBlank()) {
                "$message Password setup email could not be sent: $setupError"
            } else {
                message
            }
        }
        return message
    }

    private fun String.streamNetBranded(): String =
        replace("ARVIO", "StreamNet", ignoreCase = true)
            .replace("ARFLIX", "StreamNet", ignoreCase = true)

            /*
    private suspend fun callSupabaseRpc(functionName: String, body: String): String {
        val session = ensureValidSession() ?: throw IllegalStateException("Session expired")
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${Constants.SUPABASE_URL}/rest/v1/rpc/$functionName")
                .header("apikey", Constants.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Cache-Control", "no-cache, no-store")
                .post(body.toRequestBody(jsonMediaType))
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        "$functionName failed (${response.code}): ${safePostgrestError(responseBody)}"
                    )
                }
                responseBody
            }
        }
    }

    private suspend fun saveAccountSyncPayloadToAccountSyncState(userId: String, payload: String): Result<Unit> {
        return try {
            ensureValidSession()
            val updatedAt = java.time.Instant.now().toString()
            val existing = supabase.postgrest
                .from("account_sync_state")
                .select {
                    filter { eq("user_id", userId) }
                }
                .decodeSingleOrNull<AccountSyncStateRow>()

            if (existing != null) {
                supabase.postgrest
                    .from("account_sync_state")
                    .update(
                        mapOf(
                            "payload" to payload,
                            "updated_at" to updatedAt
                        )
                    ) {
                        filter { eq("user_id", userId) }
                    }
            } else {
                supabase.postgrest
                    .from("account_sync_state")
                    .insert(
                        mapOf(
                            "user_id" to userId,
                            "payload" to payload,
                            "updated_at" to updatedAt
                        )
                    )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            Result.failure(e)
        }
    }

    private suspend fun loadAccountSyncPayloadFromUserSettings(): Result<AccountSyncPayloadCandidate?> {
        val userId = getCurrentUserIdForSync() ?: return Result.failure(Exception("Not logged in"))
        return try {
            ensureValidSession()
            val row = supabase.postgrest
                .from("user_settings")
                .select {
                    filter { eq("user_id", userId) }
                }
                .decodeSingleOrNull<UserSettingsAccountSyncRow>()
            val payload = row?.settings
                ?.get(ACCOUNT_SYNC_PAYLOAD_KEY)
                ?.jsonPrimitive
                ?.contentOrNull
                ?.takeIf { it.isNotBlank() }
            val updatedAt = row?.settings
                ?.get(ACCOUNT_SYNC_UPDATED_AT_KEY)
                ?.jsonPrimitive
                ?.contentOrNull
            Result.success(
                payload?.let {
                    AccountSyncPayloadCandidate(
                        source = ACCOUNT_SYNC_SOURCE_USER_SETTINGS,
                        payload = it,
                        updatedAtMillis = maxOf(payloadUpdatedAtMillis(it), parseInstantMillis(updatedAt))
                    )
                }
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            Result.failure(e)
        }
    }

    private suspend fun saveAccountSyncPayloadToUserSettings(userId: String, payload: String): Result<Unit> {
        return try {
            ensureValidSession()
            val existingSettings = runCatching {
                supabase.postgrest
                    .from("user_settings")
                    .select {
                        filter { eq("user_id", userId) }
                    }
                    .decodeSingleOrNull<UserSettingsAccountSyncRow>()
                    ?.settings
            }.getOrNull()

            val updatedSettings = buildJsonObject {
                existingSettings?.forEach { (key, value) -> put(key, value) }
                put(ACCOUNT_SYNC_PAYLOAD_KEY, JsonPrimitive(payload))
                put(ACCOUNT_SYNC_UPDATED_AT_KEY, JsonPrimitive(java.time.Instant.now().toString()))
            }

            if (existingSettings != null) {
                supabase.postgrest
                    .from("user_settings")
                    .update(UserSettingsSettingsUpdate(settings = updatedSettings)) {
                        filter { eq("user_id", userId) }
                    }
            } else {
                supabase.postgrest
                    .from("user_settings")
                    .insert(UserSettingsAccountSyncUpdate(user_id = userId, settings = updatedSettings))
            }
            Result.success(Unit)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            Result.failure(e)
        }
    }

    private suspend fun loadAccountSyncPayloadFromProfileAddons(): Result<AccountSyncPayloadCandidate?> {
        val userId = getCurrentUserIdForSync() ?: return Result.failure(Exception("Not logged in"))
        return try {
            ensureValidSession()
            val row = supabase.postgrest
                .from("profiles")
                .select {
                    filter { eq("id", userId) }
                }
                .decodeSingleOrNull<ProfileAccountSyncRow>()
            val payload = decodeProfileAccountSyncPayload(row?.addons)?.takeIf { it.isNotBlank() }
            Result.success(
                payload?.let {
                    AccountSyncPayloadCandidate(
                        source = ACCOUNT_SYNC_SOURCE_PROFILE_ADDONS,
                        payload = it,
                        updatedAtMillis = maxOf(payloadUpdatedAtMillis(it), decodeProfileAccountSyncUpdatedAt(row?.addons))
                    )
                }
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            Result.failure(e)
        }
    }

    private suspend fun saveAccountSyncPayloadToProfileAddons(userId: String, payload: String): Result<Unit> {
        return try {
            ensureValidSession()
            val existingAddons = runCatching {
                supabase.postgrest
                    .from("profiles")
                    .select {
                        filter { eq("id", userId) }
                    }
                    .decodeSingleOrNull<ProfileAccountSyncRow>()
                    ?.addons
            }.getOrNull()

            val encoded = encodeProfileAccountSyncPayload(existingAddons, payload)
            supabase.postgrest
                .from("profiles")
                .update(ProfileAccountSyncUpdate(addons = encoded)) {
                    filter { eq("id", userId) }
                }

            val currentProfile = _userProfile.value
            val resolvedEmail = currentProfile?.email
                ?: (authState.value as? AuthState.Authenticated)?.email
                ?: ""
            _userProfile.value = (currentProfile ?: UserProfile(id = userId, email = resolvedEmail)).copy(
                id = userId,
                email = resolvedEmail,
                addons = encoded
            )
            Result.success(Unit)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e

            Result.failure(e)
        }
    }

    */

    private fun decodeProfileAccountSyncPayload(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(raw)
            obj.optString(PROFILE_SYNC_PAYLOAD_KEY).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun decodeProfileAccountSyncUpdatedAt(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return runCatching {
            val obj = JSONObject(raw)
            parseInstantMillis(obj.optString(PROFILE_SYNC_UPDATED_AT_KEY))
        }.getOrDefault(0L)
    }

    private fun payloadUpdatedAtMillis(payload: String?): Long {
        if (payload.isNullOrBlank()) return 0L
        return runCatching {
            JSONObject(payload).optLong("updatedAt", 0L)
        }.getOrDefault(0L)
    }

    private fun parseInstantMillis(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        return try {
            java.time.Instant.parse(value).toEpochMilli()
        } catch (e: IllegalArgumentException) {
            0L
        } catch (e: java.time.format.DateTimeParseException) {
            0L
        }
    }

    private fun encodeProfileAccountSyncPayload(existingAddons: String?, payload: String): String {
        val existing = existingAddons.orEmpty()
        val legacyAddons = if (
            existing.isNotBlank() &&
            decodeProfileAccountSyncPayload(existing) == null
        ) {
            existing
        } else {
            runCatching {
                JSONObject(existing).optString(PROFILE_SYNC_LEGACY_ADDONS_KEY)
            }.getOrNull().orEmpty()
        }
        return JSONObject().apply {
            put(PROFILE_SYNC_PAYLOAD_KEY, payload)
            put(PROFILE_SYNC_UPDATED_AT_KEY, java.time.Instant.now().toString())
            if (legacyAddons.isNotBlank()) put(PROFILE_SYNC_LEGACY_ADDONS_KEY, legacyAddons)
        }.toString()
    }

    suspend fun mutateAccountSyncPayload(mutator: (JSONObject) -> Unit): Result<Unit> {
        return accountSyncMutationMutex.withLock {
            val userId = getCurrentUserIdForSync() ?: return@withLock Result.failure(Exception("Not logged in"))
            val existingPayload = loadAccountSyncPayload().getOrNull().orEmpty()
            val root = if (existingPayload.isBlank()) {
                JSONObject()
            } else {
                try { JSONObject(existingPayload) } catch (e: org.json.JSONException) { JSONObject()  }
            }

            root.put("version", root.optInt("version", 1))
            root.put("userId", userId)
            mutator(root)
            root.put("updatedAt", System.currentTimeMillis())

            saveAccountSyncPayload(root.toString())
        }
    }
}
