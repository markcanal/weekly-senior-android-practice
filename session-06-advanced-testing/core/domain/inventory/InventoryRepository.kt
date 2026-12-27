package com.practice.core.domain.inventory

import kotlinx.coroutines.flow.Flow

/**
 * Architectural boundary between inventory presentation/domain logic and data sources.
 *
 * All implementations must satisfy the shared [InventoryRepositoryContractTest] suite:
 * - Read-after-write consistency on successful [updateStock].
 * - Unknown products fail without mutating existing records.
 * - Storage failures never report success or emit rejected values.
 * - [observeLowStockProducts] emits reactively when stock crosses the threshold in either direction.
 * - Coroutine cancellation propagates cleanly (never wrapped in Result.failure).
 */
interface InventoryRepository {
    suspend fun getProducts(): Result<List<Product>>

    suspend fun updateStock(
        productId: ProductId,
        quantity: Quantity
    ): Result<Unit>

    fun observeLowStockProducts(): Flow<List<Product>>
}

/**
 * Optional extension capability implemented by offline-first repositories
 * that persist a durable pending mutation queue and replay it on reconnect.
 */
interface SyncableInventoryRepository : InventoryRepository {
    suspend fun syncPendingUpdates(): SyncOutcome
    suspend fun pendingUpdateCount(): Int
}
