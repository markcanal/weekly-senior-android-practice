package com.practice.core.domain.inventory

import kotlinx.coroutines.flow.Flow

/**
 * Injectable time source so backoff, retry eligibility, and diagnostics are deterministic.
 */
fun interface Clock {
    fun nowEpochMs(): Long
}

/**
 * Injectable operation identity generator so operation IDs and claim tokens are deterministic in tests.
 */
fun interface OperationIdGenerator {
    fun nextId(): String
}

/**
 * Connectivity signal observed for scheduling automatic synchronization (P1-006).
 * Availability is strictly a scheduling hint, never proof that the remote server is reachable.
 */
interface ConnectivityMonitor {
    val isConnected: Flow<Boolean>
    fun isCurrentlyConnected(): Boolean
}

/**
 * Refined Session 6 repository contract (superseding the original `Result<Unit>` exercise signature,
 * which is documented verbatim in `docs/testing/repository-contract-testing.md`).
 *
 * Guarantees:
 * - Successful [getProducts] and [searchProducts] return valid domain models.
 * - Unknown products yield [StockUpdateResult.Rejected] with [StockUpdateError.ProductNotFound].
 * - [updateStock] accepts only validated non-negative [Quantity] instances (see [validateQuantityInput]).
 * - Offline updates return [StockUpdateResult.AcceptedLocally] strictly after atomic local commit.
 * - Failed local transactions return [StockUpdateResult.Rejected] without mutating state.
 * - [observeLowStockProducts] reflects committed local state (`quantity <= lowStockThreshold`).
 * - [searchProducts] applies [normalizeSearchQuery] consistently across connectivity states.
 * - Coroutine cancellation propagates [kotlinx.coroutines.CancellationException].
 */
interface InventoryRepository {
    suspend fun getProducts(): DomainResult<List<Product>>
    suspend fun searchProducts(query: String): DomainResult<List<Product>>
    suspend fun updateStock(productId: ProductId, quantity: Quantity): StockUpdateResult
    fun observeProducts(): Flow<List<Product>>
    fun observeLowStockProducts(): Flow<List<Product>>
    fun observeSyncOperations(): Flow<List<PendingStockOperation>>
    fun observeBlockedQueueStatus(): Flow<BlockedQueueStatus>
}

/**
 * Synchronization gateway consumed by presentation/ViewModel code without coupling it
 * to Room or WorkManager internals.
 */
interface SynchronizationGateway {
    suspend fun synchronize(trigger: SyncTrigger): SyncSummary
    suspend fun refreshFromRemote(): DomainResult<RefreshSummary>
    suspend fun resolveOperation(
        operationId: String,
        action: ResolutionAction
    ): ResolutionResult
}
