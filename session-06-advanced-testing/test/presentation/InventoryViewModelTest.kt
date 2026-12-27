package com.practice.test.presentation

import com.practice.core.domain.inventory.InventoryException
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.feature.inventory.InventoryViewModel
import com.practice.test.contract.FakeInventoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val testDispatcher: TestDispatcher = StandardTestDispatcher()
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

/**
 * Deterministic replacement for the flaky `runBlocking { ... Thread.sleep(1000) ... }` test.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InventoryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var repository: FakeInventoryRepository
    private lateinit var viewModel: InventoryViewModel

    private val p1 = Product(ProductId("P001"), "Label Printer", Quantity(4))
    private val p2 = Product(ProductId("P002"), "Card Reader", Quantity(15))

    @Before
    fun setUp() {
        repository = FakeInventoryRepository(listOf(p1, p2))
        viewModel = InventoryViewModel(repository)
    }

    @Test
    fun `updates inventory deterministically without wall-clock sleeps`() = runTest(mainDispatcherRule.testDispatcher) {
        // Keep WhileSubscribed StateFlow active throughout the test.
        backgroundScope.launch { viewModel.uiState.collect() }

        viewModel.loadProducts()
        viewModel.updateStock(ProductId("P001"), Quantity(10))
        advanceUntilIdle()

        val updated = viewModel.uiState.value.products.firstOrNull { it.id == ProductId("P001") }
        assertNotNull(updated)
        assertEquals(Quantity(10), updated?.quantity)
        // P001 crossed above threshold (5), so low-stock list must be empty.
        assertEquals(emptyList<Product>(), viewModel.uiState.value.lowStockProducts)
    }

    @Test
    fun `surfaces error without reporting false success when updateStock fails`() = runTest(mainDispatcherRule.testDispatcher) {
        val failingRepo = object : InventoryRepository {
            override suspend fun getProducts(): Result<List<Product>> = Result.success(listOf(p1))
            override suspend fun updateStock(productId: ProductId, quantity: Quantity): Result<Unit> =
                Result.failure(InventoryException.StorageFailure("Disk full"))
            override fun observeLowStockProducts(): Flow<List<Product>> = emptyFlow()
        }
        val vm = InventoryViewModel(failingRepo)
        backgroundScope.launch { vm.uiState.collect() }

        vm.loadProducts()
        advanceUntilIdle()

        vm.updateStock(ProductId("P001"), Quantity(10))
        advanceUntilIdle()

        assertEquals("Disk full", vm.uiState.value.errorMessage)
        val unchanged = vm.uiState.value.products.first { it.id == ProductId("P001") }
        assertEquals(Quantity(4), unchanged.quantity)
    }
}
