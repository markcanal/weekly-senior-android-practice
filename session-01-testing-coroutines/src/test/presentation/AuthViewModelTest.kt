package presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import presentation.dependencies.User
import presentation.fakes.FakeGetCurrentUserUseCase
import presentation.fakes.FakePushTokenProvider
import presentation.fakes.FakeRegisterTokenUseCase

/**
 * Deterministic unit tests for [AuthViewModel] covering Scenarios A through D.
 *
 * Demonstrates:
 * 1. Zero real-world delays (no Thread.sleep or delay()).
 * 2. Complete control of virtual time and dispatcher queue via [MainDispatcherRule].
 * 3. Testing state publication decoupled from background completion via [CompletableDeferred].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var getCurrentUserUseCase: FakeGetCurrentUserUseCase
    private lateinit var pushTokenProvider: FakePushTokenProvider
    private lateinit var registerTokenUseCase: FakeRegisterTokenUseCase
    private lateinit var viewModel: AuthViewModel

    private val testUser = User(id = "user-101", email = "alex@company.com")
    private val testToken = "fcm-token-xyz-987"

    @Before
    fun setUp() {
        getCurrentUserUseCase = FakeGetCurrentUserUseCase()
        pushTokenProvider = FakePushTokenProvider()
        registerTokenUseCase = FakeRegisterTokenUseCase()

        viewModel = AuthViewModel(
            getCurrentUserUseCase = getCurrentUserUseCase,
            pushTokenProvider = pushTokenProvider,
            registerTokenUseCase = registerTokenUseCase
        )
    }

    @Test
    fun `Test A - When user is unauthenticated, currentUser remains null and push token is not registered`() = runTest {
        // Given
        getCurrentUserUseCase.userToReturn = null

        // When
        viewModel.loadCurrentUser()
        advanceUntilIdle()

        // Then: verify observable state and dependency boundaries
        assertNull(viewModel.state.value.currentUser)
        assertEquals(1, getCurrentUserUseCase.callCount)
        assertEquals(0, pushTokenProvider.callCount)
        assertEquals(0, registerTokenUseCase.callCount)
    }

    @Test
    fun `Test B - When user is authenticated but token is null, state publishes user and registration is not called`() = runTest {
        // Given
        getCurrentUserUseCase.userToReturn = testUser
        pushTokenProvider.tokenToReturn = null

        // When
        viewModel.loadCurrentUser()
        advanceUntilIdle()

        // Then
        assertEquals(testUser, viewModel.state.value.currentUser)
        assertEquals(1, getCurrentUserUseCase.callCount)
        assertEquals(1, pushTokenProvider.callCount)
        assertEquals(0, registerTokenUseCase.callCount)
    }

    @Test
    fun `Test C - When user is authenticated and token exists, state publishes user and registers token`() = runTest {
        // Given
        getCurrentUserUseCase.userToReturn = testUser
        pushTokenProvider.tokenToReturn = testToken

        // When
        viewModel.loadCurrentUser()
        advanceUntilIdle()

        // Then
        assertEquals(testUser, viewModel.state.value.currentUser)
        assertEquals(1, getCurrentUserUseCase.callCount)
        assertEquals(1, pushTokenProvider.callCount)
        assertEquals(1, registerTokenUseCase.callCount)
        assertEquals(listOf(testToken), registerTokenUseCase.registeredTokens)
    }

    @Test
    fun `Test D - State publication does not wait for push token registration to complete`() = runTest {
        // Given
        getCurrentUserUseCase.userToReturn = testUser
        pushTokenProvider.tokenToReturn = testToken

        // Introduce a controlled suspension gate that keeps registerTokenUseCase suspended
        val suspensionGate = CompletableDeferred<Unit>()
        registerTokenUseCase.suspensionGate = suspensionGate

        // When: initiate the operation
        viewModel.loadCurrentUser()

        // Advance until all unblocked coroutine work completes.
        // The coroutine will execute past state.update { ... }, fetch the token,
        // invoke registerTokenUseCase, and pause at suspensionGate.await().
        advanceUntilIdle()

        // Then: The UI state MUST already reflect the authenticated user
        assertEquals(
            "UI state must be observable immediately even if subsequent background tasks are suspended",
            testUser,
            viewModel.state.value.currentUser
        )
        // Verify token registration was invoked, but has NOT yet completed adding to registeredTokens
        assertEquals(1, registerTokenUseCase.callCount)
        assertTrue(
            "Token registration must still be pending completion",
            registerTokenUseCase.registeredTokens.isEmpty()
        )

        // Clean up / complete the suspended background work
        suspensionGate.complete(Unit)
        advanceUntilIdle()

        // Now token registration completes
        assertEquals(listOf(testToken), registerTokenUseCase.registeredTokens)
    }
}
