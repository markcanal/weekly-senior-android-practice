package core.domain.auth.model

/**
 * Type-safe representation of a unique user identifier.
 *
 * Prevents accidental interchange with other String primitives (e.g., EmailAddress, AuthToken).
 * Enforces non-blank, sanitized string invariants.
 */
@JvmInline
value class UserId(val value: String) {
    init {
        require(value.isNotBlank()) { "UserId cannot be blank" }
        require(value.length <= MAX_LENGTH) { "UserId cannot exceed $MAX_LENGTH characters" }
    }

    companion object {
        const val MAX_LENGTH = 128

        /**
         * Safe smart constructor returning null if validation fails without throwing an exception.
         */
        fun createOrNull(raw: String): UserId? {
            val trimmed = raw.trim()
            return if (trimmed.isNotEmpty() && trimmed.length <= MAX_LENGTH) {
                UserId(trimmed)
            } else {
                null
            }
        }
    }
}
