package com.arflix.tv.ui.screens.login

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arflix.tv.R
import com.arflix.tv.data.repository.AuthRepository
import com.arflix.tv.data.repository.AuthState
import com.arflix.tv.data.repository.CloudSyncRepository
import com.arflix.tv.data.repository.EmailConfirmationRequiredException
import com.arflix.tv.data.repository.StreamRepository
import com.arflix.tv.util.AuthEmailValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    // Not an error: the backend asked to confirm the email address first (link in a mail).
    val notice: String? = null,
    val authState: AuthState = AuthState.Loading,
    val loginReady: Boolean = false
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val streamRepository: StreamRepository,
    private val cloudSyncRepository: CloudSyncRepository
) : ViewModel() {
    private var lastSignUpAttemptMs: Long = 0L

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        // Observe auth state
        viewModelScope.launch {
            authRepository.authState.collect { authState ->
                _uiState.update { it.copy(authState = authState) }
            }
        }
    }

    fun signIn(email: String, password: String) {
        val normalizedEmail = AuthEmailValidator.normalize(email)
        AuthEmailValidator.validate(normalizedEmail, rejectDisposable = false)?.let { messageRes ->
            val message = context.getString(messageRes)
            _uiState.update { it.copy(error = message) }
            return
        }
        if (password.isBlank()) {
            val message = context.getString(R.string.login_error_enter_password)
            _uiState.update { it.copy(error = message) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            val result = authRepository.signIn(normalizedEmail, password)

            // Full cloud restore after successful login — not just addons.
            // The previous flow only called syncAddonsFromCloud(), so catalogs,
            // IPTV favorites, watchlist, and other cloud-backed state never came
            // down on a fresh login. This is why TV-side changes weren't visible
            // on the phone even after logout/login.
            if (result.isSuccess) {
                runCatching {
                    cloudSyncRepository.pullFromCloud(
                        pushPendingLocalFirst = false,
                        forceApplyRemote = true,
                    )
                }
                runCatching { streamRepository.syncAddonsFromCloud() }
            }

            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    error = result.exceptionOrNull()?.takeUnless { it is EmailConfirmationRequiredException }?.message,
                    notice = (result.exceptionOrNull() as? EmailConfirmationRequiredException)?.message,
                    loginReady = result.isSuccess
                )
            }
        }
    }

    fun signUp(email: String, password: String) {
        val normalizedEmail = AuthEmailValidator.normalize(email)
        AuthEmailValidator.validate(normalizedEmail)?.let { messageRes ->
            val message = context.getString(messageRes)
            _uiState.update { it.copy(error = message) }
            return
        }
        if (password.isBlank()) {
            val message = context.getString(R.string.login_error_enter_password)
            _uiState.update { it.copy(error = message) }
            return
        }

        if (password.length < 6) {
            val message = context.getString(R.string.login_error_password_short)
            _uiState.update { it.copy(error = message) }
            return
        }
        val now = System.currentTimeMillis()
        val remainingCooldownMs = 60_000L - (now - lastSignUpAttemptMs)
        if (remainingCooldownMs > 0L) {
            val seconds = ((remainingCooldownMs + 999L) / 1000L).coerceAtLeast(1L)
            val message = context.getString(R.string.login_error_wait_seconds, seconds)
            _uiState.update { it.copy(error = message) }
            return
        }
        lastSignUpAttemptMs = now

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            val result = authRepository.signUp(normalizedEmail, password)

            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    error = result.exceptionOrNull()?.takeUnless { it is EmailConfirmationRequiredException }?.message,
                    notice = (result.exceptionOrNull() as? EmailConfirmationRequiredException)?.message
                )
            }
        }
    }

    fun onLoginNavigationHandled() {
        _uiState.update { it.copy(loginReady = false) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null, notice = null) }
    }

}
