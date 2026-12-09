package com.practice.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.practice.core.domain.model.AuthSession
import com.practice.core.domain.model.ExternalAuthResult
import com.practice.core.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AuthUiState(
    val session: AuthSession = AuthSession(userId = "", isSignedIn = false),
    val isSigningIn: Boolean = false,
    val errorMessage: String? = null
)

sealed interface AuthEffect {
    data object RequestExternalSignIn : AuthEffect
}

/**
 * Pure presentation ViewModel depending only on :core:domain contracts.
 * Never holds an Activity or @ActivityScoped dependency—instead emits a one-shot
 * AuthEffect so the Activity/Composable UI invokes ExternalAuthLauncher safely.
 */
@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _effects = MutableSharedFlow<AuthEffect>(extraBufferCapacity = 1)
    val effects: SharedFlow<AuthEffect> = _effects.asSharedFlow()

    val uiState: StateFlow<AuthUiState> = authRepository.observeSession()
        .map { session -> AuthUiState(session = session) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AuthUiState()
        )

    fun onSignInClicked() {
        _effects.tryEmit(AuthEffect.RequestExternalSignIn)
    }

    fun onExternalAuthResult(result: ExternalAuthResult) {
        when (result) {
            is ExternalAuthResult.Success -> {
                viewModelScope.launch {
                    authRepository.signInWithToken(result.authCode)
                }
            }
            ExternalAuthResult.Cancelled -> Unit
            is ExternalAuthResult.Failure -> Unit
        }
    }

    fun onSignOutClicked() {
        viewModelScope.launch {
            authRepository.signOut()
        }
    }
}
