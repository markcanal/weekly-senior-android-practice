package core.domain.auth.model

/**
 * Domain entity representing an authenticated or retrieved user.
 *
 * Uses semantic types [UserId] and [EmailAddress] to prevent positional parameter bugs.
 */
data class User(
    val id: UserId,
    val email: EmailAddress,
    val displayName: String? = null
)
