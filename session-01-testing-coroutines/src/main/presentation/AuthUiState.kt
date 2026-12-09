package presentation

import presentation.dependencies.User

/**
 * Immutable UI State representing authentication presentation logic.
 */
data class AuthUiState(
    val currentUser: User? = null,
    val isLoading: Boolean = false
)
