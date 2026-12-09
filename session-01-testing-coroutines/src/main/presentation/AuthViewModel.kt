package presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import presentation.dependencies.GetCurrentUserUseCase
import presentation.dependencies.NoParams
import presentation.dependencies.PushTokenProvider
import presentation.dependencies.RegisterTokenUseCase

/**
 * Production-ready ViewModel implementing the Session 1 practical challenge.
 */
class AuthViewModel(
    private val getCurrentUserUseCase: GetCurrentUserUseCase,
    private val pushTokenProvider: PushTokenProvider,
    private val registerTokenUseCase: RegisterTokenUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    /**
     * Loads the current user and registers push token if authenticated.
     */
    fun loadCurrentUser() {
        viewModelScope.launch {
            val user = getCurrentUserUseCase(NoParams)

            _state.update { state ->
                state.copy(currentUser = user)
            }

            if (user != null) {
                pushTokenProvider.getToken()?.let { token ->
                    registerTokenUseCase(token)
                }
            }
        }
    }
}
