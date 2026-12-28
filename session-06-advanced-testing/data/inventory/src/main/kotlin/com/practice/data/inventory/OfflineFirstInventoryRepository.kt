package com.practice.data.inventory

import androidx.room.withTransaction
import com.practice.core.domain.inventory.BlockedQueueStatus
import com.practice.core.domain.inventory.Clock
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.OperationIdGenerator
import com.practice.core.domain.inventory.PendingStockOperation
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.StockUpdateError
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.normalizeSearchQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Room-backed offline-first implementation of [InventoryRepository].
 *
 * Persistence guarantees:
 * - Local SQLite database is the observable single source of truth.
 * - Product quantity updates and pending outbox operations commit inside ONE Room transaction.
 * - If any step fails, the entire transaction rolls back (never reports false success).
 * - Coroutine cancellation always rethrows [CancellationException].
 */
class OfflineFirstInventoryRepository(
    private val database: InventoryDatabase,
    private val clock: Clock,
    private val idGenerator: OperationIdGenerator,
    private val writeInterceptor: LocalWriteInterceptor? = null,
    private val afterProductUpdateHook: (suspend () -> Unit)? = null,
    private val onLocalMutationCommitted: (() -> Unit)? = null,
    private val onNotificationError: ((Throwable) -> Unit)? = null
) : InventoryRepository {

    private val productDao = database.productDao()
    private val operationDao = database.pendingOperationDao()
    private val metadataDao = database.syncMetadataDao()

    override suspend fun getProducts(): DomainResult<List<Product>> = try {
        val entities = productDao.getAll()
        DomainResult.Success(entities.map { it.toDomain() })
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        DomainResult.Failure(e.message ?: "Failed to read products from local database", e)
    }

    override suspend fun searchProducts(query: String): DomainResult<List<Product>> = try {
        val normalized = normalizeSearchQuery(query)
        val matches = productDao.getAll()
            .map { it.toDomain() }
            .filter { it.matchesNormalizedQuery(normalized) }
        DomainResult.Success(matches)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: Exception) {
        DomainResult.Failure(e.message ?: "Failed to search products in local database", e)
    }

    override suspend fun updateStock(
        productId: ProductId,
        quantity: Quantity
    ): StockUpdateResult {
        val result = try {
            database.withTransaction {
                writeInterceptor?.beforeWrite()

                val existing = productDao.getById(productId.value)
                    ?: return@withTransaction StockUpdateResult.Rejected(
                        StockUpdateError.ProductNotFound(productId)
                    )

                metadataDao.ensureInitialized()
                metadataDao.bumpLocalMutationAndGeneration()
                val metadata = metadataDao.get()
                    ?: error("SyncMetadata row missing after initialization")

                val now = clock.nowEpochMs()
                val operationId = idGenerator.nextId()

                val updatedRows = productDao.applyLocalQuantityUpdate(
                    productId = productId.value,
                    quantity = quantity.value,
                    updatedAtEpochMs = now,
                    localMutationSeq = metadata.localMutationCounter,
                    reconciliationGen = metadata.reconciliationGeneration
                )
                if (updatedRows != 1) {
                    error("Expected 1 product row updated for ${productId.value}, got $updatedRows")
                }

                // Hook used strictly by IT-05 to verify atomic rollback on mid-transaction failure.
                afterProductUpdateHook?.invoke()

                val seq = operationDao.insert(
                    PendingStockOperationEntity(
                        operationId = operationId,
                        productId = productId.value,
                        requestedQuantity = quantity.value,
                        status = SyncStatus.PENDING.name,
                        attemptCount = 0,
                        createdAtEpochMs = now,
                        nextRetryAtEpochMs = now,
                        baseServerRevision = existing.serverRevision
                    )
                )

                StockUpdateResult.AcceptedLocally(
                    operationId = operationId,
                    sequenceNumber = seq
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            return StockUpdateResult.Rejected(
                StockUpdateError.PersistenceFailed(
                    message = e.message ?: "Failed to persist stock update atomically",
                    cause = e
                )
            )
        }

        if (result is StockUpdateResult.AcceptedLocally) {
            // P2-008: post-commit notification failures must never convert a committed
            // local write into a persistence failure or trigger duplicate retries.
            try {
                onLocalMutationCommitted?.invoke()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                onNotificationError?.invoke(t)
            }
        }
        return result
    }

    override fun observeProducts(): Flow<List<Product>> =
        productDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeLowStockProducts(): Flow<List<Product>> =
        productDao.observeLowStock().map { rows -> rows.map { it.toDomain() } }

    override fun observeSyncOperations(): Flow<List<PendingStockOperation>> =
        operationDao.observeAllOrdered().map { rows -> rows.map { it.toDomain() } }

    override fun observeBlockedQueueStatus(): Flow<BlockedQueueStatus> =
        operationDao.observeBlockedOperations().map { rows ->
            BlockedQueueStatus(rows.map { it.toDomain() })
        }
}
