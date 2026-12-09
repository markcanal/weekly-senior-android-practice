package core.domain.auth.result

import core.domain.auth.model.User

/**
 * Outcome model specifically designed for interactive third-party sign-in flows (e.g., Google Sign-In).
 *
 * Why a dedicated sealed interface instead of [DomainResult<User>]?
 * User cancellation (e.g. dismissing the Google One Tap dialog or pressing the Android back button)
 * is an intentional user decision, NOT a system failure or an exception. Modeling cancellation
 * as an error causes false alerts in error tracking (Crashlytics/Sentry), unnecessary retry logic,
 * or inappropriate "Error: Login Failed" snackbars.
 */
sealed interface SignInResult {

    /**
     * User successfully authenticated and a valid [User] domain model is produced.
     */
    data class Success(val user: User) : SignInResult

    /**
     * User intentionally dismissed or cancelled the OAuth/Credential Manager prompt.
     * Presentation layers should silently abort or reset UI without displaying an error state.
     */
    data object Cancelled : SignInResult

    /**
     * An actual operational or credential failure occurred.
     */
    data class Failure(val error: AuthError) : SignInResult
}
