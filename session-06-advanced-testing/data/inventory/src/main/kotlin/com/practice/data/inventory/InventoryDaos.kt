package com.practice.data.inventory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY id ASC")
    suspend fun getAll(): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :productId LIMIT 1")
    suspend fun getById(productId: String): ProductEntity?

    @Query("SELECT * FROM products ORDER BY id ASC")
    fun observeAll(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE quantity <= low_stock_threshold ORDER BY id ASC")
    fun observeLowStock(): Flow<List<ProductEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProductEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ProductEntity>)

    @Update
    suspend fun update(entity: ProductEntity): Int

    @Query(
        """
        UPDATE products
        SET quantity = :quantity,
            updated_at_epoch_ms = :updatedAtEpochMs,
            local_mutation_seq = :localMutationSeq,
            last_reconciliation_gen = :reconciliationGen
        WHERE id = :productId
        """
    )
    suspend fun applyLocalQuantityUpdate(
        productId: String,
        quantity: Int,
        updatedAtEpochMs: Long,
        localMutationSeq: Long,
        reconciliationGen: Long
    ): Int

    @Query(
        """
        UPDATE products
        SET server_revision = CASE WHEN :serverRevision > server_revision THEN :serverRevision ELSE server_revision END,
            last_synced_operation_seq = CASE WHEN :opSeq > last_synced_operation_seq THEN :opSeq ELSE last_synced_operation_seq END,
            last_reconciliation_gen = :reconciliationGen
        WHERE id = :productId
        """
    )
    suspend fun recordOperationAcknowledgement(
        productId: String,
        opSeq: Long,
        serverRevision: Long,
        reconciliationGen: Long
    ): Int
}

@Dao
interface PendingStockOperationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: PendingStockOperationEntity): Long

    @Query("SELECT * FROM pending_stock_operations ORDER BY sequence_number ASC")
    suspend fun getAllOrdered(): List<PendingStockOperationEntity>

    @Query("SELECT * FROM pending_stock_operations ORDER BY sequence_number ASC")
    fun observeAllOrdered(): Flow<List<PendingStockOperationEntity>>

    @Query("SELECT * FROM pending_stock_operations WHERE status IN ('FAILED_PERMANENT', 'CONFLICT') ORDER BY sequence_number ASC")
    fun observeBlockedOperations(): Flow<List<PendingStockOperationEntity>>

    @Query("SELECT * FROM pending_stock_operations WHERE operation_id = :operationId LIMIT 1")
    suspend fun getByOperationId(operationId: String): PendingStockOperationEntity?

    @Query("SELECT * FROM pending_stock_operations WHERE product_id = :productId AND status != 'SYNCED' ORDER BY sequence_number ASC")
    suspend fun getUnresolvedForProduct(productId: String): List<PendingStockOperationEntity>

    @Query("SELECT COUNT(*) FROM pending_stock_operations WHERE product_id = :productId AND status != 'SYNCED'")
    suspend fun countUnresolvedForProduct(productId: String): Int

    @Query("SELECT DISTINCT product_id FROM pending_stock_operations WHERE status != 'SYNCED'")
    suspend fun getProductIdsWithUnresolvedOps(): List<String>

    /**
     * Strict per-product FIFO head selection (P1-003):
     * returns the single lowest-sequence unresolved operation for each product.
     */
    @Query(
        """
        SELECT o.* FROM pending_stock_operations o
        INNER JOIN (
            SELECT product_id, MIN(sequence_number) AS min_seq
            FROM pending_stock_operations
            WHERE status != 'SYNCED'
            GROUP BY product_id
        ) head ON o.product_id = head.product_id AND o.sequence_number = head.min_seq
        ORDER BY o.sequence_number ASC
        """
    )
    suspend fun getHeadOperationPerProduct(): List<PendingStockOperationEntity>

    /**
     * Atomic conditional claim (P1-002, P1-009):
     * succeeds ONLY if the row is eligible (PENDING or FAILED_RETRYABLE with expired backoff),
     * unowned (claim_token IS NULL), and has NO earlier unresolved op for the same product.
     */
    @Query(
        """
        UPDATE pending_stock_operations
        SET status = 'IN_PROGRESS',
            claim_token = :claimToken,
            owner_instance_id = :ownerInstanceId,
            attempt_count = attempt_count + 1
        WHERE operation_id = :operationId
          AND claim_token IS NULL
          AND (
              status = 'PENDING'
              OR (status = 'FAILED_RETRYABLE' AND next_retry_at_epoch_ms <= :nowEpochMs)
          )
          AND NOT EXISTS (
              SELECT 1 FROM pending_stock_operations earlier
              WHERE earlier.product_id = pending_stock_operations.product_id
                AND earlier.status != 'SYNCED'
                AND earlier.sequence_number < pending_stock_operations.sequence_number
          )
        """
    )
    suspend fun tryClaimOperation(
        operationId: String,
        claimToken: String,
        ownerInstanceId: String,
        nowEpochMs: Long
    ): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET status = 'SYNCED',
            claim_token = NULL,
            owner_instance_id = NULL,
            last_error = NULL
        WHERE operation_id = :operationId
          AND status = 'IN_PROGRESS'
          AND claim_token = :claimToken
        """
    )
    suspend fun markSyncedIfClaimed(
        operationId: String,
        claimToken: String
    ): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET status = 'FAILED_RETRYABLE',
            claim_token = NULL,
            owner_instance_id = NULL,
            next_retry_at_epoch_ms = :nextRetryAtEpochMs,
            last_error = :errorMessage
        WHERE operation_id = :operationId
          AND status = 'IN_PROGRESS'
          AND claim_token = :claimToken
        """
    )
    suspend fun markRetryableIfClaimed(
        operationId: String,
        claimToken: String,
        nextRetryAtEpochMs: Long,
        errorMessage: String
    ): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET status = :terminalStatus,
            claim_token = NULL,
            owner_instance_id = NULL,
            last_error = :errorMessage,
            conflict_server_quantity = :serverQuantity,
            conflict_server_revision = :serverRevision
        WHERE operation_id = :operationId
          AND status = 'IN_PROGRESS'
          AND claim_token = :claimToken
        """
    )
    suspend fun markTerminalIfClaimed(
        operationId: String,
        claimToken: String,
        terminalStatus: String,
        errorMessage: String,
        serverQuantity: Int? = null,
        serverRevision: Long? = null
    ): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET status = 'SYNCED',
            claim_token = NULL,
            owner_instance_id = NULL,
            last_error = :resolutionNote
        WHERE operation_id = :operationId
          AND status IN ('FAILED_PERMANENT', 'CONFLICT')
        """
    )
    suspend fun markResolved(
        operationId: String,
        resolutionNote: String
    ): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET operation_id = :newOperationId,
            requested_quantity = :correctedQuantity,
            status = 'PENDING',
            attempt_count = 0,
            next_retry_at_epoch_ms = :nowEpochMs,
            last_error = NULL,
            claim_token = NULL,
            owner_instance_id = NULL,
            conflict_server_quantity = NULL,
            conflict_server_revision = NULL
        WHERE operation_id = :oldOperationId
          AND status IN ('FAILED_PERMANENT', 'CONFLICT')
        """
    )
    suspend fun requeueWithCorrection(
        oldOperationId: String,
        newOperationId: String,
        correctedQuantity: Int,
        nowEpochMs: Long
    ): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET status = 'PENDING',
            claim_token = NULL,
            owner_instance_id = NULL
        WHERE status = 'IN_PROGRESS'
          AND (owner_instance_id IS NULL OR owner_instance_id NOT IN (:activeOwnerIds))
        """
    )
    suspend fun recoverAbandonedWithExclusion(activeOwnerIds: List<String>): Int

    @Query(
        """
        UPDATE pending_stock_operations
        SET status = 'PENDING',
            claim_token = NULL,
            owner_instance_id = NULL
        WHERE status = 'IN_PROGRESS'
        """
    )
    suspend fun recoverAllInProgress(): Int

    @Query("SELECT MIN(next_retry_at_epoch_ms) FROM pending_stock_operations WHERE status = 'FAILED_RETRYABLE'")
    suspend fun earliestRetryAt(): Long?
}

@Dao
interface SyncMetadataDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun ensureInitialized(entity: SyncMetadataEntity = SyncMetadataEntity())

    @Query("SELECT * FROM sync_metadata WHERE id = 1 LIMIT 1")
    suspend fun get(): SyncMetadataEntity?

    @Query(
        """
        UPDATE sync_metadata
        SET local_mutation_counter = local_mutation_counter + 1,
            reconciliation_generation = reconciliation_generation + 1
        WHERE id = 1
        """
    )
    suspend fun bumpLocalMutationAndGeneration()

    @Query("UPDATE sync_metadata SET reconciliation_generation = reconciliation_generation + 1 WHERE id = 1")
    suspend fun bumpReconciliationGeneration()

    @Query("UPDATE sync_metadata SET last_refresh_order = :refreshOrder WHERE id = 1 AND :refreshOrder > last_refresh_order")
    suspend fun advanceLastRefreshOrder(refreshOrder: Long)
}
