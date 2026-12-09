package test.core.domain.auth

import core.domain.auth.model.EmailAddress
import core.domain.auth.model.User
import core.domain.auth.model.UserId
import core.domain.auth.result.AuthError
import core.domain.auth.result.DomainError
import core.domain.auth.result.DomainResult
import core.domain.auth.result.SignInResult
import core.domain.auth.result.getOrElse
import core.domain.auth.result.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthDomainTest {

    @Test
    fun `UserId enforces non-blank invariant`() {
        val valid = UserId.createOrNull("user-12345")
        assertNotNull(valid)
        assertEquals("user-12345", valid?.value)

        val blank = UserId.createOrNull("   ")
        assertNull(blank)

        val empty = UserId.createOrNull("")
        assertNull(empty)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `UserId direct constructor throws on blank`() {
        UserId("   ")
    }

    @Test
    fun `EmailAddress enforces structural format invariant`() {
        val valid = EmailAddress.createOrNull("engineer@company.com")
        assertNotNull(valid)
        assertEquals("engineer@company.com", valid?.value)

        assertNull(EmailAddress.createOrNull("not-an-email"))
        assertNull(EmailAddress.createOrNull("missing-tld@domain"))
        assertNull(EmailAddress.createOrNull("@domain.com"))
        assertNull(EmailAddress.createOrNull("user@.com"))
        assertFalse(EmailAddress.isValid("invalid-email"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `EmailAddress direct constructor throws on invalid format`() {
        EmailAddress("invalid-email")
    }

    @Test
    fun `DomainResult covariance allows Nothing failure to satisfy any T`() {
        val failure: DomainResult<Nothing> = DomainResult.Failure(
            AuthError.InvalidCredentials()
        )

        // Covariance demonstration: DomainResult<Nothing> can be safely assigned to DomainResult<User>
        val userResult: DomainResult<User> = failure

        assertTrue(userResult is DomainResult.Failure)
        val extractedError = (userResult as DomainResult.Failure).error
        assertTrue(extractedError is AuthError.InvalidCredentials)
    }

    @Test
    fun `DomainResult functional transformations work seamlessly`() {
        val user = User(
            id = UserId("id-1"),
            email = EmailAddress("test@example.com")
        )
        val successResult: DomainResult<User> = DomainResult.Success(user)

        val mappedId = successResult.map { it.id.value }
        assertEquals(DomainResult.Success("id-1"), mappedId)

        val fallback = successResult.getOrElse { "fallback" }
        assertEquals(user, fallback)
    }

    @Test
    fun `SignInResult distinguishes Success, Cancelled, and Failure states`() {
        val user = User(
            id = UserId("id-100"),
            email = EmailAddress("hello@domain.com")
        )

        val success: SignInResult = SignInResult.Success(user)
        val cancelled: SignInResult = SignInResult.Cancelled
        val failure: SignInResult = SignInResult.Failure(AuthError.AccountDisabled())

        assertTrue(success is SignInResult.Success)
        assertEquals(user, (success as SignInResult.Success).user)

        assertTrue(cancelled is SignInResult.Cancelled)

        assertTrue(failure is SignInResult.Failure)
        assertTrue((failure as SignInResult.Failure).error is AuthError.AccountDisabled)
    }
}
