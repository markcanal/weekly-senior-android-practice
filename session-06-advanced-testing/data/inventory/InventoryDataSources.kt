package com.practice.data.inventory

import com.practice.core.domain.inventory.InventoryException
import com.practice.core.domain.inventory.PendingStockUpdate
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * Abstraction representing the local persistence boundary (Room DAO + transaction runner in production).
 */
interface LocalInventoryDataSource {
    suspend fun getAll(): List<Product>
    suspend fun getById(productId: ProductId): Product?
    suspend fun upsertAll(products: List<Product>)
    fun observeLowStock(): Flow<List<Product>>

    /**
     * Atomically updates the product quantity, sets [SyncStatus.PENDING_SYNC],
     * and enqueues [PendingStockUpdate]. Mirrors Room's `database.withTransaction`.
     */
    suspend fun applyLocalStockUpdate(
        productId: ProductId,
        quantity: Quantity,
        pendingUpdate: PendingStockUpdate
    )

    suspend fun getPendingUpdates(): List<PendingStockUpdate>
    suspend fun markSynced(idempotencyKey: String, productId: ProductId)
    suspend fun markSyncFailed(idempotencyKey: String, productId: ProductId, retryable: Boolean)
}

/**
 * Abstraction representing the remote network boundary (Retrofit service in production).
 */
interface RemoteInventoryDataSource {
    suspend fun fetchProducts(): List<Product>
    suspend fun submitStockUpdate(update: PendingStockUpdate)
}

/**
 * Deterministic in-memory [LocalInventoryDataSource] for pure-JVM contract and integration tests.
 * Supports fault injection ([failNextWrite]) to verify rollback and failure-preservation guarantees.
 */
class InMemoryLocalInventoryDataSource(
    initialProducts: List<Product> = emptyList()
) : LocalInventoryDataSource {

    private val productsState = MutableStateFlow(
        initialProducts.associateBy { it.id }
    )
    private val pendingQueue = LinkedHashMap<String, PendingStockUpdate>()

    var failNextWrite: Throwable? = null

    override suspend fun getAll(): List<Product> =
        productsState.value.values.toList()

    override suspend fun getById(productId: ProductId): Product? =
        productsState.value[productId]

    override suspend fun upsertAll(products: List<Product>) {
        val next = productsState.value.toMutableMap()
        products.forEach { next[it.id] = it }
        productsState.value = next
    }

    override fun observeLowStock(): Flow<List<Product>> =
        productsState.asStateFlow().map { map ->
            map.values
                .filter { it.isLowStock }
                .sortedBy { it.id.value }
        }

    override suspend fun applyLocalStockUpdate(
        productId: ProductId,
        quantity: Quantity,
        pendingUpdate: PendingStockUpdate
    ) {
        failNextWrite?.let { error ->
            failNextWrite = null
            throw error
        }

        val current = productsState.value[productId]
            ?: throw InventoryException.ProductNotFound(productId)

        // Single atomic state replacement mirroring a DB transaction.
        val updated = current.copy(
            quantity = quantity,
            syncStatus = SyncStatus.PENDING_SYNC
        )
        pendingQueue[pendingUpdate.idempotencyKey] = pendingUpdate
        productsState.value = productsState.value + (productId to updated)
    }

    override suspend fun getPendingUpdates(): List<PendingStockUpdate> =
        pendingQueue.values.toList()

    override suspend fun markSynced(idempotencyKey: String, productId: ProductId) {
        pendingQueue.remove(idempotencyKey)
        val hasMorePendingForProduct = pendingQueue.values.any { it.productId == productId }
        val current = productsState.value[productId] ?: return
        if (!hasMorePendingForProduct) {
            productsState.value = productsState.value + (productId to current.copy(syncStatus = SyncStatus.SYNCED))
        }
    }

    override suspend fun markSyncFailed(
        idempotencyKey: String,
        productId: ProductId,
        retryable: Boolean
    ) {
        val existing = pendingQueue[idempotencyKey]
        if (existing != null) {
            if (retryable) {
                pendingQueue[idempotencyKey] = existing.copy(retryCount = existing.retryCount + 1)
            } else {
                pendingQueue.remove(idempotencyKey)
            }
        }
        val current = productsState.value[productId] ?: return
        val nextStatus = if (retryable) SyncStatus.PENDING_SYNC else SyncStatus.SYNC_FAILED
        productsState.value = productsState.value + (productId to current.copy(syncStatus = nextStatus))
    }
}
