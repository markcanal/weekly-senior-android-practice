package com.practice.testing.contract

import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.StockUpdateError
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.domain.inventory.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reusable repository contract test suite executed against both:
 * 1. [FakeInventoryRepository] (in-memory domain fake)
 * 2. [OfflineFirstInventoryRepository] (real Room-backed persistence)
 *
 * Invalid raw quantities and `Quantity(-1)` invariants are intentionally tested
 * at the domain/ViewModel boundaries (`CT-05` / `CT-05b`, P1-005 & P2-006) rather than here.
 */
abstract class InventoryRepositoryContractTest {

    protected val p1 = Product(
        id = ProductId("P001"),
        name = "USB-C Dock",
        quantity = Quantity(20),
        lowStockThreshold = Quantity(5),
        serverRevision = 1L
    )
    protected val p2 = Product(
        id = ProductId("P002"),
        name = "Mechanical Keyboard",
        quantity = Quantity(3),
        lowStockThreshold = Quantity(5),
        serverRevision = 1L
    )

    data class RepositoryHandle(
        val repository: InventoryRepository,
        val triggerNextWriteFailure: ((String) -> Unit)? = null,
        val suspendNextWrite: ((CompletableDeferred<Unit>) -> Unit)? = null,
        val close: () -> Unit = {}
    )

    /**
     * Implementations must return a fresh, isolated repository instance seeded with [initialProducts].
     */
    protected abstract suspend fun createRepositoryHandle(
        initialProducts: List<Product>
    ): RepositoryHandle

    @Test
    fun `CT-01 - retrieve existing products returns valid domain models`() = runTest {
        val handle = createRepositoryHandle(listOf(p1, p2))
        try {
            val result = handle.repository.getProducts()
            assertTrue(result is DomainResult.Success)
            val products = (result as DomainResult.Success).data
            assertEquals(setOf(p1.id, p2.id), products.map { it.id }.toSet())
            assertEquals(Quantity(20), products.first { it.id == p1.id }.quantity)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-02 - empty inventory returns empty list`() = runTest {
        val handle = createRepositoryHandle(emptyList())
        try {
            val result = handle.repository.getProducts()
            assertEquals(DomainResult.Success(emptyList<Product>()), result)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-03 - update known product persists and emits committed state`() = runTest {
        val handle = createRepositoryHandle(listOf(p1, p2))
        try {
            val update = handle.repository.updateStock(p1.id, Quantity(8))
            assertTrue(update is StockUpdateResult.AcceptedLocally)

            val products = (handle.repository.getProducts() as DomainResult.Success).data
            assertEquals(Quantity(8), products.first { it.id == p1.id }.quantity)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-04 - update unknown product returns ProductNotFound without mutating existing records`() = runTest {
        val handle = createRepositoryHandle(listOf(p1))
        try {
            val update = handle.repository.updateStock(ProductId("UNKNOWN"), Quantity(10))
            assertEquals(
                StockUpdateResult.Rejected(StockUpdateError.ProductNotFound(ProductId("UNKNOWN"))),
                update
            )
            val products = (handle.repository.getProducts() as DomainResult.Success).data
            assertEquals(1, products.size)
            assertEquals(p1.quantity, products.first().quantity)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-06 - quantity at or below threshold appears in low-stock observation`() = runTest {
        val atThreshold = p1.copy(id = ProductId("P003"), quantity = Quantity(5), lowStockThreshold = Quantity(5))
        val handle = createRepositoryHandle(listOf(p1, p2, atThreshold))
        try {
            val lowStock = handle.repository.observeLowStockProducts().first()
            assertEquals(setOf(p2.id, atThreshold.id), lowStock.map { it.id }.toSet())
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-07 - restocking above threshold removes product from low-stock observation`() = runTest {
        val handle = createRepositoryHandle(listOf(p1, p2))
        try {
            assertTrue(handle.repository.updateStock(p2.id, Quantity(12)) is StockUpdateResult.AcceptedLocally)
            val lowStock = handle.repository.observeLowStockProducts().first()
            assertTrue(lowStock.none { it.id == p2.id })
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-08 - offline update returns AcceptedLocally only after creating pending operation`() = runTest {
        val handle = createRepositoryHandle(listOf(p1))
        try {
            val result = handle.repository.updateStock(p1.id, Quantity(7))
            assertTrue(result is StockUpdateResult.AcceptedLocally)
            val accepted = result as StockUpdateResult.AcceptedLocally
            val ops = handle.repository.observeSyncOperations().first()
            assertEquals(1, ops.size)
            assertEquals(accepted.operationId, ops.single().operationId)
            assertEquals(SyncStatus.PENDING, ops.single().status)
            assertEquals(Quantity(7), ops.single().requestedQuantity)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-09 - local write failure returns PersistenceFailed without mutating state`() = runTest {
        val handle = createRepositoryHandle(listOf(p1))
        try {
            val trigger = handle.triggerNextWriteFailure ?: return@runTest
            trigger("Simulated disk failure")

            val result = handle.repository.updateStock(p1.id, Quantity(1))
            assertTrue(result is StockUpdateResult.Rejected)
            assertTrue((result as StockUpdateResult.Rejected).reason is StockUpdateError.PersistenceFailed)

            val products = (handle.repository.getProducts() as DomainResult.Success).data
            assertEquals(Quantity(20), products.first { it.id == p1.id }.quantity)
            assertTrue(handle.repository.observeSyncOperations().first().isEmpty())
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-10 - search normalization produces consistent matches on same local dataset`() = runTest {
        val handle = createRepositoryHandle(listOf(p1, p2))
        try {
            val a = (handle.repository.searchProducts("  usb-c   dock ") as DomainResult.Success).data
            val b = (handle.repository.searchProducts("USB-C DOCK") as DomainResult.Success).data
            assertEquals(a.map { it.id }, b.map { it.id })
            assertEquals(listOf(p1.id), a.map { it.id })
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-11 - coroutine cancellation propagates CancellationException`() = runTest {
        val handle = createRepositoryHandle(listOf(p1))
        try {
            val suspendHook = handle.suspendNextWrite ?: return@runTest
            val gate = CompletableDeferred<Unit>()
            suspendHook(gate)

            val job = async { handle.repository.updateStock(p1.id, Quantity(4)) }
            testScheduler.runCurrent()
            job.cancel(CancellationException("Caller cancelled"))

            var caughtCancellation = false
            try {
                job.await()
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
            assertTrue("Expected CancellationException to propagate", caughtCancellation)
        } finally {
            handle.close()
        }
    }

    @Test
    fun `CT-12 - fixture isolation guarantees previous test mutations do not leak`() = runTest {
        val first = createRepositoryHandle(listOf(p1))
        try {
            assertTrue(first.repository.updateStock(p1.id, Quantity(1)) is StockUpdateResult.AcceptedLocally)
        } finally {
            first.close()
        }

        val second = createRepositoryHandle(listOf(p1))
        try {
            val products = (second.repository.getProducts() as DomainResult.Success).data
            assertEquals(Quantity(20), products.first { it.id == p1.id }.quantity)
            assertTrue(second.repository.observeSyncOperations().first().isEmpty())
        } finally {
            second.close()
        }
    }
}
