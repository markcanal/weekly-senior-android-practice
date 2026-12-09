package core.domain.auth.repository

import core.domain.auth.model.EmailAddress
import core.domain.auth.model.User
import core.domain.auth.result.DomainResult
import core.domain.auth.result.SignInResult

/**
 * Parameters for email/password authentication.
 */
data class SignInEmailPasswordParams(
    val email: EmailAddress,
    val password: String
)

/**
 * Domain boundary contract for authentication operations.
 *
 * Design considerations:
 * 1. [signInEmailPassword] returns `DomainResult<User>`:
 *    A successful sign-in operation contractually guarantees a non-null [User].
 *    Returning `DomainResult<User?>` would be an antipattern because it introduces
 *    an invalid state: "Success, but user is null".
 *
 * 2. [signInWithGoogle] returns `SignInResult`:
 *    Interactive federated sign-in introduces three distinct outcomes:
 *    Success, Cancelled (user dismissed modal), and Failure.
 *
 * 3. [getCurrentUser] returns `DomainResult<User?>`:
 *    Querying the current session can legitimately produce `null` (user is not logged in).
 *    Nullness represents an unauthenticated session state, which is distinct from a [Failure]
 *    (e.g., Keystore decryption crash or disk I/O error).
 *
 * 4. [signOut] returns `DomainResult<Unit>`:
 *    Sign out either succeeds or fails due to network/storage cleanup errors.
 */
interface AuthRepository {

    /**
     * Authenticates with email and password.
     * Guaranteed to produce a valid [User] on success.
     */
    suspend fun signInEmailPassword(params: SignInEmailPasswordParams): DomainResult<User>

    /**
     * Initiates Google Sign-In via Credential Manager or OAuth.
     * Explicitly models Success, User Cancellation, and Authentication Failure.
     */
    suspend fun signInWithGoogle(): SignInResult

    /**
     * Inspects current authentication state.
     * - Success(User): Authenticated session exists.
     * - Success(null): No active session (valid state).
     * - Failure: Technical error occurred reading session/keystore.
     */
    suspend fun getCurrentUser(): DomainResult<User?>

    /**
     * Invalidates current user session and clears stored tokens.
     */
    suspend fun signOut(): DomainResult<Unit>
}
