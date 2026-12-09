package core.domain.auth.result

/**
 * Root domain error abstraction.
 *
 * All domain errors are strongly-typed representations of failure modes.
 * Crucially, they DO NOT expose infrastructure-specific exceptions (like FirebaseAuthException).
 */
sealed interface DomainError {
    val message: String
    val cause: Throwable?

    /**
     * Common infrastructure/network errors that can occur across features.
     */
    sealed interface Network : DomainError {
        data class NoConnectivity(
            override val message: String = "Network connection is unavailable",
            override val cause: Throwable? = null
        ) : Network

        data class Timeout(
            override val message: String = "Network request timed out",
            override val cause: Throwable? = null
        ) : Network

        data class ServerError(
            val code: Int,
            override val message: String = "Server returned error code $code",
            override val cause: Throwable? = null
        ) : Network
    }

    /**
     * Unexpected technical error (e.g. SQLite corruption, unhandled platform runtime exception).
     */
    data class Unexpected(
        override val message: String = "An unexpected error occurred",
        override val cause: Throwable? = null
    ) : DomainError
}

/**
 * Authentication-specific domain errors.
 *
 * Implements [DomainError] so they can be returned wherever a generic [DomainError] is accepted,
 * while allowing auth-specific callers to exhaustively handle auth-specific failures.
 */
sealed interface AuthError : DomainError {

    data class InvalidCredentials(
        override val message: String = "Invalid email or password",
        override val cause: Throwable? = null
    ) : AuthError

    data class AccountDisabled(
        override val message: String = "This account has been disabled or suspended",
        override val cause: Throwable? = null
    ) : AuthError

    data class UserNotFound(
        override val message: String = "No user found with the provided credentials",
        override val cause: Throwable? = null
    ) : AuthError

    data class UserCollision(
        override val message: String = "An account already exists with this email",
        override val cause: Throwable? = null
    ) : AuthError

    data class Network(
        val networkError: DomainError.Network
    ) : AuthError, DomainError by networkError

    data class Unknown(
        override val message: String = "Authentication failed unexpectedly",
        override val cause: Throwable? = null
    ) : AuthError
}
