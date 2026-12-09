package core.data.auth

import core.domain.auth.model.EmailAddress
import core.domain.auth.model.User
import core.domain.auth.model.UserId
import core.domain.auth.repository.AuthRepository
import core.domain.auth.repository.SignInEmailPasswordParams
import core.domain.auth.result.AuthError
import core.domain.auth.result.DomainError
import core.domain.auth.result.DomainResult
import core.domain.auth.result.SignInResult
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Mock representation of Firebase exceptions for demonstration purposes.
 * In a real multi-module Android project, these classes are provided by:
 * com.google.firebase:firebase-auth
 * and are isolated strictly inside the `:core:data` module.
 */
sealed class FirebaseAuthException(message: String) : Exception(message) {
    class InvalidCredentialsException : FirebaseAuthException("ERROR_INVALID_CREDENTIAL")
    class UserDisabledException : FirebaseAuthException("ERROR_USER_DISABLED")
    class UserNotFoundException : FirebaseAuthException("ERROR_USER_NOT_FOUND")
    class UserCollisionException : FirebaseAuthException("ERROR_EMAIL_ALREADY_IN_USE")
}

class GoogleSignInCancelledException : Exception("User cancelled the Google Sign-In intent")

/**
 * Concrete implementation living in `:core:data`.
 * Acts as the anti-corruption layer / error boundary.
 */
class FirebaseAuthRepositoryImpl : AuthRepository {

    override suspend fun signInEmailPassword(
        params: SignInEmailPasswordParams
    ): DomainResult<User> {
        return try {
            // Simulated Firebase SDK invocation:
            // val authResult = firebaseAuth.signInWithEmailAndPassword(params.email.value, params.password).await()
            val user = User(
                id = UserId("firebase-uid-12345"),
                email = params.email,
                displayName = "Jane Doe"
            )
            DomainResult.Success(user)
        } catch (e: Throwable) {
            DomainResult.Failure(e.toDomainAuthError())
        }
    }

    override suspend fun signInWithGoogle(): SignInResult {
        return try {
            // Simulated Credential Manager / Google Sign-In intent launch
            val user = User(
                id = UserId("google-uid-67890"),
                email = EmailAddress("google.user@example.com"),
                displayName = "Google User"
            )
            SignInResult.Success(user)
        } catch (e: GoogleSignInCancelledException) {
            // Business outcome: intentional user cancellation
            SignInResult.Cancelled
        } catch (e: Throwable) {
            SignInResult.Failure(e.toDomainAuthError())
        }
    }

    override suspend fun getCurrentUser(): DomainResult<User?> {
        return try {
            // Simulated check of current Firebase user
            val currentUser = User(
                id = UserId("firebase-uid-12345"),
                email = EmailAddress("jane.doe@example.com"),
                displayName = "Jane Doe"
            )
            // If firebaseAuth.currentUser is null, returns DomainResult.Success(null)
            DomainResult.Success(currentUser)
        } catch (e: Throwable) {
            DomainResult.Failure(DomainError.Unexpected(e.message ?: "Failed to read cached user session", e))
        }
    }

    override suspend fun signOut(): DomainResult<Unit> {
        return try {
            // firebaseAuth.signOut()
            DomainResult.Success(Unit)
        } catch (e: Throwable) {
            DomainResult.Failure(DomainError.Unexpected("Failed to sign out", e))
        }
    }

    /**
     * Translates low-level infrastructure exceptions into strongly-typed domain errors.
     * Prevents infrastructure leakage across the module boundary.
     */
    private fun Throwable.toDomainAuthError(): AuthError {
        return when (this) {
            is FirebaseAuthException.InvalidCredentialsException -> AuthError.InvalidCredentials(cause = this)
            is FirebaseAuthException.UserDisabledException -> AuthError.AccountDisabled(cause = this)
            is FirebaseAuthException.UserNotFoundException -> AuthError.UserNotFound(cause = this)
            is FirebaseAuthException.UserCollisionException -> AuthError.UserCollision(cause = this)
            is SocketTimeoutException -> AuthError.Network(DomainError.Network.Timeout(cause = this))
            is IOException -> AuthError.Network(DomainError.Network.NoConnectivity(cause = this))
            else -> AuthError.Unknown(message = message ?: "Unexpected authentication failure", cause = this)
        }
    }
}
