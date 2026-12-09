package com.practice.feature.product

import com.practice.core.domain.model.AuthSession
import com.practice.core.domain.model.Product
import com.practice.core.domain.repository.AuthRepository
import com.practice.core.domain.repository.ProductRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val testDispatcher: TestDispatcher = UnconfinedTestDispatcher()
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

private class FakeProductRepository(
    private var result: Result<List<Product>>
) : ProductRepository {

    constructor(products: List<Product>) : this(Result.success(products))

    override suspend fun fetchProducts(): Result<List<Product>> = result

    fun setNextResult(next: Result<List<Product>>) {
        result = next
    }
}

private class FakeAuthRepository(
    initialSignedIn: Boolean = false
) : AuthRepository {

    private val sessionFlow = MutableStateFlow(
        AuthSession(
            userId = if (initialSignedIn) "user-1" else "",
            isSignedIn = initialSignedIn
        )
    )

    override fun observeSession(): Flow<AuthSession> = sessionFlow.asStateFlow()

    override suspend fun signInWithToken(token: String): Result<AuthSession> {
        val next = AuthSession(userId = "user-1", isSignedIn = true)
        sessionFlow.value = next
        return Result.success(next)
    }

    override suspend fun signOut() {
        sessionFlow.value = AuthSession(userId = "", isSignedIn = false)
    }
}

/**
 * Pure JVM unit test verifying ProductViewModel without Hilt, Robolectric,
 * or any :data / :core:network dependencies.
 */
class ProductViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `loads products and reflects authenticated state without Hilt`() = runTest {
        val fakeProductRepo = FakeProductRepository(
            products = listOf(Product("p1", "Keyboard", 99.0))
        )
        val fakeAuthRepo = FakeAuthRepository(initialSignedIn = true)

        val viewModel = ProductViewModel(
            productRepository = fakeProductRepo,
            authRepository = fakeAuthRepo
        )

        val state = viewModel.uiState.value
        assertEquals(1, state.products.size)
        assertEquals("Keyboard", state.products.first().name)
        assertTrue(state.isAuthenticated)
        assertFalse(state.isLoading)
    }

    @Test
    fun `updates authenticated state when user signs out`() = runTest {
        val fakeProductRepo = FakeProductRepository(products = emptyList())
        val fakeAuthRepo = FakeAuthRepository(initialSignedIn = true)

        val viewModel = ProductViewModel(
            productRepository = fakeProductRepo,
            authRepository = fakeAuthRepo
        )
        assertTrue(viewModel.uiState.value.isAuthenticated)

        fakeAuthRepo.signOut()
        assertFalse(viewModel.uiState.value.isAuthenticated)
    }

    @Test
    fun `exposes error message when product fetch fails`() = runTest {
        val fakeProductRepo = FakeProductRepository(
            result = Result.failure(IllegalStateException("Network offline"))
        )
        val fakeAuthRepo = FakeAuthRepository(initialSignedIn = false)

        val viewModel = ProductViewModel(
            productRepository = fakeProductRepo,
            authRepository = fakeAuthRepo
        )

        val state = viewModel.uiState.value
        assertEquals("Network offline", state.errorMessage)
        assertTrue(state.products.isEmpty())
        assertFalse(state.isLoading)
    }
}
