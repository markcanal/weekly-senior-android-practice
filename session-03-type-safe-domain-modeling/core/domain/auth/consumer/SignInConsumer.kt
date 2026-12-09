package core.domain.auth.consumer

import core.domain.auth.repository.AuthRepository
import core.domain.auth.result.AuthError
import core.domain.auth.result.SignInResult

/**
 * Presentation/UseCase consumer demonstrating compile-time exhaustive outcome handling.
 */
class SignInConsumer(
    private val authRepository: AuthRepository
) {

    suspend fun handleGoogleSignInClick(
        onNavigateToHome: () -> Unit,
        onShowInvalidCredentialsError: () -> Unit,
        onShowAccountDisabledError: () -> Unit,
        onShowNetworkError: () -> Unit,
        onShowGenericError: (String) -> Unit,
        onDismissUi: () -> Unit
    ) {
        when (val result = authRepository.signInWithGoogle()) {
            is SignInResult.Success -> {
                // Happy path: result.user is guaranteed non-null and type-safe
                onNavigateToHome()
            }

            SignInResult.Cancelled -> {
                // Intentional user dismissal: Reset loading indicator without showing error banner
                onDismissUi()
            }

            is SignInResult.Failure -> {
                // Sub-branch exhaustive matching on AuthError hierarchy
                when (val error = result.error) {
                    is AuthError.InvalidCredentials -> onShowInvalidCredentialsError()
                    is AuthError.AccountDisabled -> onShowAccountDisabledError()
                    is AuthError.UserNotFound -> onShowInvalidCredentialsError()
                    is AuthError.UserCollision -> onShowGenericError("Account already registered with another provider")
                    is AuthError.Network -> onShowNetworkError()
                    is AuthError.Unknown -> onShowGenericError(error.message)
                }
            }
        }
    }
}
