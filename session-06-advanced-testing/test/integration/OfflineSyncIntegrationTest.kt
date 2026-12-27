package com.practice.test.integration

import com.practice.core.domain.inventory.InventoryException
import com.practice.core.domain.inventory.PendingStockUpdate
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.SyncOutcome
import com.practice.core.domain.inventory.SyncStatus
import com.practice.data.inventory.InMemoryLocalInventoryDataSource
import com.practice.data.inventory.OfflineFirstInventoryRepository
import com.practice.data.inventory.RemoteInventoryDataSource
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class ControllableRemoteInventoryDataSource(
    initialProducts: List<Product>
) : RemoteInventoryDataSource {

    val serverProducts = initialProducts.associateBy { it.id }.toMutableMap()
    val appliedIdempotencyKeys = mutableSetOf<String>()
    val receivedUpdates = mutableListOf<PendingStockUpdate>()

    var isOffline: Boolean = false
    var nextSubmitError: Throwable? = null
    var submitGate: CompletableDeferred<Unit>? = null

    override suspend fun fetchProducts(): List<Product> {
        if (isOffline) throw IOException("No network connection")
        return serverProducts.values.toList()
    }

    override suspend fun submitStockUpdate(update: PendingStockUpdate) {
        submitGate?.await()
        if (isOffline) throw IOException("Connection lost mid-sync")
        nextSubmitError?.let { error ->
            nextSubmitError = null
            throw error
        }

        receivedUpdates.add(update)
        // Server-side idempotency guard prevents duplicate application on retry.
        if (appliedIdempotencyKeys.add(update.idempotencyKey)) {
            val current = serverProducts[update.productId]
                ?: throw InventoryException.ServerRejected(404, "Product missing on server")
            serverProducts[update.productId] = current.copy(
                quantity = update.quantity,
                syncStatus = SyncStatus.SYNCED
            )
        }
    }
}

/**
 * Integration tests covering the full offline write -> durable pending queue -> reconnect ->
 * server ACK -> local SYNCED lifecycle, plus failure preservation and cancellation propagation.
 */
class OfflineSyncIntegrationTest {

    private val initialProduct = Product(
        id = ProductId("P001"),
        name = "Thermal Printer",
        quantity = Quantity(20),
        lowStockThreshold = Quantity(5),
        syncStatus = SyncStatus.SYNCED
    )

    @Test
    fun `offline stock update persists as pending and syncs cleanly when connectivity returns`() = runTest {
        val local = InMemoryLocalInventoryDataSource(listOf(initialProduct))
        val remote = ControllableRemoteInventoryDataSource(listOf(initialProduct))
        var nextKey = 1
        val repo = OfflineFirstInventoryRepository(
            local = local,
            remote = remote,
            clockEpochMs = { 1_700_000_000_000L },
            idempotencyKeyGenerator = { "idem-${nextKey++}" }
        )

        // 1. Network drops.
        remote.isOffline = true

        // 2. Stock update succeeds locally as PENDING_SYNC.
        val updateResult = repo.updateStock(ProductId("P001"), Quantity(4))
        assertTrue(updateResult.isSuccess)
        assertEquals(1, repo.pendingUpdateCount())

        val pendingProduct = repo.getProducts().getOrThrow().first { it.id == ProductId("P001") }
        assertEquals(Quantity(4), pendingProduct.quantity)
        assertEquals(SyncStatus.PENDING_SYNC, pendingProduct.syncStatus)

        // 3. Network returns and sync runs.
        remote.isOffline = false
        val outcome = repo.syncPendingUpdates()

        assertEquals(SyncOutcome.Complete(syncedCount = 1), outcome)
        assertEquals(0, repo.pendingUpdateCount())
        assertEquals("idem-1", remote.receivedUpdates.single().idempotencyKey)
        assertEquals(Quantity(4), remote.serverProducts[ProductId("P001")]?.quantity)

        val syncedProduct = repo.getProducts().getOrThrow().first { it.id == ProductId("P001") }
        assertEquals(SyncStatus.SYNCED, syncedProduct.syncStatus)
    }

    @Test
    fun `partial failure leaves retryable update pending and marks permanent 4xx as failed`() = runTest {
        val p2 = initialProduct.copy(id = ProductId("P002"), name = "Barcode Scanner")
        val local = InMemoryLocalInventoryDataSource(listOf(initialProduct, p2))
        val remote = ControllableRemoteInventoryDataSource(listOf(initialProduct, p2))
        var keyIndex = 1
        val repo = OfflineFirstInventoryRepository(
            local = local,
            remote = remote,
            clockEpochMs = { 1_700_000_000_000L },
            idempotencyKeyGenerator = { "idem-${keyIndex++}" }
        )

        repo.updateStock(ProductId("P001"), Quantity(15)).getOrThrow()
        repo.updateStock(ProductId("P002"), Quantity(9)).getOrThrow()

        // First call returns permanent HTTP 409 Conflict; second succeeds.
        remote.nextSubmitError = InventoryException.ServerRejected(409, "Version conflict")
        val outcome = repo.syncPendingUpdates()

        assertEquals(
            SyncOutcome.PartialFailure(
                syncedCount = 1,
                failedKeys = listOf("idem-1"),
                retryableCount = 0
            ),
            outcome
        )
        assertEquals(0, repo.pendingUpdateCount())

        val products = repo.getProducts().getOrThrow().associateBy { it.id }
        assertEquals(SyncStatus.SYNC_FAILED, products[ProductId("P001")]?.syncStatus)
        assertEquals(SyncStatus.SYNCED, products[ProductId("P002")]?.syncStatus)
    }

    @Test
    fun `local storage failure returns failure without mutating observable low-stock flow`() = runTest {
        val local = InMemoryLocalInventoryDataSource(listOf(initialProduct))
        val remote = ControllableRemoteInventoryDataSource(listOf(initialProduct))
        val repo = OfflineFirstInventoryRepository(local = local, remote = remote)

        local.failNextWrite = IllegalStateException("SQLite disk full")
        val result = repo.updateStock(ProductId("P001"), Quantity(1))

        assertTrue(result.isFailure)
        assertTrue(repo.observeLowStockProducts().first().isEmpty())
        assertEquals(0, repo.pendingUpdateCount())
    }

    @Test
    fun `coroutine cancellation during sync propagates CancellationException`() = runTest {
        val local = InMemoryLocalInventoryDataSource(listOf(initialProduct))
        val remote = ControllableRemoteInventoryDataSource(listOf(initialProduct))
        val gate = CompletableDeferred<Unit>()
        remote.submitGate = gate
        val repo = OfflineFirstInventoryRepository(local = local, remote = remote)

        repo.updateStock(ProductId("P001"), Quantity(2)).getOrThrow()

        val syncJob = async { repo.syncPendingUpdates() }
        testScheduler.runCurrent()
        syncJob.cancel(CancellationException("Worker stopped"))

        var caughtCancellation = false
        try {
            syncJob.await()
        } catch (_: CancellationException) {
            caughtCancellation = true
        }

        assertTrue(caughtCancellation)
        assertEquals(1, repo.pendingUpdateCount())
    }
}
