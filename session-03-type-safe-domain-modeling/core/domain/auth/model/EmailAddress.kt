package core.domain.auth.model

/**
 * Type-safe representation of an email address.
 *
 * Enforces structural format invariants at construction time without incurring
 * wrapper allocation overhead in monomorphic call paths via `@JvmInline`.
 */
@JvmInline
value class EmailAddress(val value: String) {
    init {
        require(EMAIL_REGEX.matches(value)) { "Invalid email address format: '$value'" }
    }

    companion object {
        // Standard structural email validation pattern
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        /**
         * Smart constructor returning null when validation fails instead of throwing IllegalArgumentException.
         */
        fun createOrNull(raw: String): EmailAddress? {
            val trimmed = raw.trim()
            return if (EMAIL_REGEX.matches(trimmed)) {
                EmailAddress(trimmed)
            } else {
                null
            }
        }

        fun isValid(raw: String): Boolean = EMAIL_REGEX.matches(raw.trim())
    }
}
