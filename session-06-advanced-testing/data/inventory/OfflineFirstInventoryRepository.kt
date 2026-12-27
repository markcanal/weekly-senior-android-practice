package com.practice.data.inventory

import com.practice.core.domain.inventory.InventoryException
import com.practice.core.domain.inventory.PendingStockUpdate
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.SyncOutcome
import com.practice.core.domain.inventory.SyncableInventoryRepository
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * Offline-first repository coordinating local single-source-of-truth storage
 * with a remote API and durable idempotent sync queue.
 *
 * Notice every catch block explicitly rethrows [CancellationException] so
 * structured concurrency is never broken.
 */
class OfflineFirstInventoryRepository(
    private val local: LocalInventoryDataSource,
    private val remote: RemoteInventoryDataSource,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val idempotencyKeyGenerator: () -> String = { UUID.randomUUID().toString() }
) : SyncableInventoryRepository {

    override suspend fun getProducts(): Result<List<Product>> = try {
        val localItems = local.getAll()
        if (localItems.isNotEmpty()) {
            Result.success(localItems)
        } else {
            val remoteItems = remote.fetchProducts()
            local.upsertAll(remoteItems)
            Result.success(local.getAll())
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: IOException) {
        Result.failure(InventoryException.NetworkUnavailable(e))
    } catch (e: Exception) {
        Result.failure(InventoryException.StorageFailure(e.message ?: "Failed to load inventory", e))
    }

    override suspend fun updateStock(
        productId: ProductId,
        quantity: Quantity
    ): Result<Unit> = try {
        val pending = PendingStockUpdate(
            idempotencyKey = idempotencyKeyGenerator(),
            productId = productId,
            quantity = quantity,
            createdAtEpochMs = clockEpochMs()
        )
        local.applyLocalStockUpdate(
            productId = productId,
            quantity = quantity,
            pendingUpdate = pending
        )
        Result.success(Unit)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: InventoryException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(InventoryException.StorageFailure(e.message ?: "Failed to persist stock update", e))
    }

    override fun observeLowStockProducts(): Flow<List<Product>> = local.observeLowStock()

    override suspend fun syncPendingUpdates(): SyncOutcome {
        val pending = local.getPendingUpdates()
        var synced = 0
        var retryableFailures = 0
        val failedKeys = mutableListOf<String>()

        for (update in pending) {
            try {
                remote.submitStockUpdate(update)
                local.markSynced(update.idempotencyKey, update.productId)
                synced++
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: InventoryException.ServerRejected) {
                val retryable = e.code >= 500 || e.code == 429
                local.markSyncFailed(update.idempotencyKey, update.productId, retryable = retryable)
                failedKeys.add(update.idempotencyKey)
                if (retryable) retryableFailures++
            } catch (_: IOException) {
                local.markSyncFailed(update.idempotencyKey, update.productId, retryable = true)
                failedKeys.add(update.idempotencyKey)
                retryableFailures++
            }
        }

        return if (failedKeys.isEmpty()) {
            SyncOutcome.Complete(syncedCount = synced)
        } else {
            SyncOutcome.PartialFailure(
                syncedCount = synced,
                failedKeys = failedKeys,
                retryableCount = retryableFailures
            )
        }
    }

    override suspend fun pendingUpdateCount(): Int = local.getPendingUpdates().size
}
