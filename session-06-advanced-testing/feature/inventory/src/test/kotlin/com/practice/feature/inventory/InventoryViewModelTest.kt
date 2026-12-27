package com.practice.feature.inventory

import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.ResolutionAction
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.SyncSummary
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.testing.FakeClock
import com.practice.core.testing.FakeOperationIdGenerator
import com.practice.core.testing.MainDispatcherRule
import com.practice.testing.fixtures.ControlledSynchronizationGateway
import com.practice.testing.fixtures.FakeInventoryRepository
import com.practice.testing.fixtures.InventoryTestData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Deterministic, Hilt-free unit tests for [InventoryViewModel].
 *
 * Uses `runTest(mainDispatcherRule.testDispatcher)` so every coroutine executes on one
 * shared `TestCoroutineScheduler` with zero wall-clock delays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InventoryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var repository: FakeInventoryRepository
    private lateinit var syncGateway: ControlledSynchronizationGateway
    private lateinit var viewModel: InventoryViewModel

    @Before
    fun setUp() {
        repository = FakeInventoryRepository(
            initialProducts = listOf(InventoryTestData.usbDock, InventoryTestData.keyboard),
            clock = FakeClock(),
            idGenerator = FakeOperationIdGenerator("vm-op")
        )
        syncGateway = ControlledSynchronizationGateway()
        viewModel = InventoryViewModel(repository, syncGateway)
    }

    @Test
    fun `VM-01 - initial loading transitions to false when products load succeeds`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            val gate = CompletableDeferred<Unit>()
            repository.getProductsGate = gate

            viewModel.loadProducts()
            runCurrent()

            assertTrue(viewModel.uiState.value.isLoading)

            gate.complete(Unit)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals(2, viewModel.uiState.value.products.size)
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `VM-02 - empty inventory emits empty product list without error`() =
        runTest(mainDispatcherRule.testDispatcher) {
            repository.seedProducts(emptyList())
            backgroundScope.launch { viewModel.uiState.collect() }

            viewModel.loadProducts()
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.products.isEmpty())
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `VM-03 - loading failure surfaces error message and clears isLoading`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            repository.failNextGetError = "SQLite read error"

            viewModel.loadProducts()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals("SQLite read error", viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `VM-04 - CT-05 raw negative quantity is rejected before calling repository`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            runCurrent()

            viewModel.onUpdateStock(InventoryTestData.usbDock.id, rawQuantity = -4)
            advanceUntilIdle()

            assertEquals(0, repository.updateStockCallCount)
            assertEquals(
                "Quantity must be non-negative (received -4)",
                viewModel.uiState.value.errorMessage
            )
            val unchanged = viewModel.uiState.value.products.first { it.id == InventoryTestData.usbDock.id }
            assertEquals(Quantity(20), unchanged.quantity)
        }

    @Test
    fun `VM-05 - valid local stock update publishes new quantity and pending sync status`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            runCurrent()

            viewModel.onUpdateStock(InventoryTestData.usbDock.id, rawQuantity = 3)
            advanceUntilIdle()

            val updated = viewModel.uiState.value.products.first { it.id == InventoryTestData.usbDock.id }
            assertEquals(Quantity(3), updated.quantity)
            assertEquals("vm-op-1", viewModel.uiState.value.lastOperationId)
            assertTrue(viewModel.uiState.value.hasPendingSync)
            assertTrue(viewModel.uiState.value.lowStockProducts.any { it.id == InventoryTestData.usbDock.id })
        }

    @Test
    fun `VM-06 - manual sync failure surfaces retryable or conflict error`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            syncGateway.nextSyncSummary = SyncSummary(
                trigger = SyncTrigger.MANUAL,
                conflictCount = 1
            )

            viewModel.onRetrySyncClicked()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isSyncing)
            assertEquals(listOf(SyncTrigger.MANUAL), syncGateway.recordedTriggers)
            assertEquals("1 stock conflict(s) require resolution", viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `VM-07 - persistence rejection surfaces error without changing product quantity`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            runCurrent()
            repository.failNextWriteError = "Disk full"

            viewModel.onUpdateStock(InventoryTestData.usbDock.id, rawQuantity = 9)
            advanceUntilIdle()

            assertEquals("Disk full", viewModel.uiState.value.errorMessage)
            val unchanged = viewModel.uiState.value.products.first { it.id == InventoryTestData.usbDock.id }
            assertEquals(Quantity(20), unchanged.quantity)
            assertFalse(viewModel.uiState.value.hasPendingSync)
        }

    @Test
    fun `VM-08 - rapid sequential stock updates preserve latest accepted quantity`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            runCurrent()

            viewModel.onUpdateStock(InventoryTestData.usbDock.id, rawQuantity = 18)
            viewModel.onUpdateStock(InventoryTestData.usbDock.id, rawQuantity = 12)
            viewModel.onUpdateStock(InventoryTestData.usbDock.id, rawQuantity = 7)
            advanceUntilIdle()

            val updated = viewModel.uiState.value.products.first { it.id == InventoryTestData.usbDock.id }
            assertEquals(Quantity(7), updated.quantity)
            assertEquals(3, viewModel.uiState.value.syncOperations.size)
            assertEquals(
                listOf(Quantity(18), Quantity(12), Quantity(7)),
                viewModel.uiState.value.syncOperations.map { it.requestedQuantity }
            )
        }

    @Test
    fun `VM-09 - retry recovery clears previous error message when sync succeeds`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            syncGateway.nextSyncSummary = SyncSummary(
                trigger = SyncTrigger.MANUAL,
                retryableFailureCount = 1
            )
            viewModel.onRetrySyncClicked()
            advanceUntilIdle()
            assertEquals("1 update(s) pending retry", viewModel.uiState.value.errorMessage)

            syncGateway.nextSyncSummary = SyncSummary(
                trigger = SyncTrigger.MANUAL,
                syncedCount = 1
            )
            viewModel.onRetrySyncClicked()
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `VM-10 - resolving blocked operation delegates to SynchronizationGateway`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            viewModel.onResolveBlockedOperation("op-42", ResolutionAction.AcceptServerState)
            advanceUntilIdle()

            assertEquals(
                listOf("op-42" to ResolutionAction.AcceptServerState),
                syncGateway.recordedResolutions
            )
            assertNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `VM-11 - cancelled load clears isLoading instead of leaving UI stuck`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            val gate = CompletableDeferred<Unit>()
            repository.getProductsGate = gate

            viewModel.loadProducts()
            runCurrent()
            assertTrue(viewModel.uiState.value.isLoading)

            // Cancelling the deferred completes with cancellation, simulating upstream cancellation.
            gate.cancel()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
        }

    @Test
    fun `VM-12 - deterministic replacement for flawed Thread-sleep test`() =
        runTest(mainDispatcherRule.testDispatcher) {
            backgroundScope.launch { viewModel.uiState.collect() }
            runCurrent()

            viewModel.onUpdateStock(ProductId("P001"), rawQuantity = 10)
            advanceUntilIdle()

            val updated = viewModel.uiState.value.products.firstOrNull { it.id == ProductId("P001") }
            assertEquals(Quantity(10), updated?.quantity)
            assertEquals(1, viewModel.uiState.value.syncOperations.size)
            assertEquals(SyncStatus.PENDING, viewModel.uiState.value.syncOperations.single().status)
            assertTrue(repository.getProducts() is DomainResult.Success)
        }
}
