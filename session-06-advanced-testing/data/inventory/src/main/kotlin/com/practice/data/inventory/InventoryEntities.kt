package com.practice.data.inventory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.practice.core.domain.inventory.PendingStockOperation
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.SyncStatus

@Entity(
    tableName = "products",
    indices = [Index(value = ["name"])]
)
data class ProductEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val quantity: Int,
    @ColumnInfo(name = "low_stock_threshold")
    val lowStockThreshold: Int,
    @ColumnInfo(name = "updated_at_epoch_ms")
    val updatedAtEpochMs: Long,
    @ColumnInfo(name = "local_mutation_seq", defaultValue = "0")
    val localMutationSeq: Long = 0L,
    @ColumnInfo(name = "last_synced_operation_seq", defaultValue = "0")
    val lastSyncedOperationSeq: Long = 0L,
    @ColumnInfo(name = "server_revision", defaultValue = "0")
    val serverRevision: Long = 0L,
    @ColumnInfo(name = "last_reconciliation_gen", defaultValue = "0")
    val lastReconciliationGen: Long = 0L
) {
    fun toDomain(): Product = Product(
        id = ProductId(id),
        name = name,
        quantity = Quantity(quantity),
        lowStockThreshold = Quantity(lowStockThreshold),
        updatedAtEpochMs = updatedAtEpochMs,
        localMutationSeq = localMutationSeq,
        lastSyncedOperationSeq = lastSyncedOperationSeq,
        serverRevision = serverRevision
    )

    companion object {
        fun fromDomain(product: Product, reconciliationGen: Long = 0L): ProductEntity =
            ProductEntity(
                id = product.id.value,
                name = product.name,
                quantity = product.quantity.value,
                lowStockThreshold = product.lowStockThreshold.value,
                updatedAtEpochMs = product.updatedAtEpochMs,
                localMutationSeq = product.localMutationSeq,
                lastSyncedOperationSeq = product.lastSyncedOperationSeq,
                serverRevision = product.serverRevision,
                lastReconciliationGen = reconciliationGen
            )
    }
}

@Entity(
    tableName = "pending_stock_operations",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["product_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["operation_id"], unique = true),
        Index(value = ["product_id", "status", "sequence_number"])
    ]
)
data class PendingStockOperationEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "sequence_number")
    val sequenceNumber: Long = 0L,
    @ColumnInfo(name = "operation_id")
    val operationId: String,
    @ColumnInfo(name = "product_id")
    val productId: String,
    @ColumnInfo(name = "requested_quantity")
    val requestedQuantity: Int,
    val status: String,
    @ColumnInfo(name = "attempt_count")
    val attemptCount: Int,
    @ColumnInfo(name = "created_at_epoch_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "next_retry_at_epoch_ms")
    val nextRetryAtEpochMs: Long,
    @ColumnInfo(name = "base_server_revision")
    val baseServerRevision: Long,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
    @ColumnInfo(name = "claim_token")
    val claimToken: String? = null,
    @ColumnInfo(name = "owner_instance_id")
    val ownerInstanceId: String? = null,
    @ColumnInfo(name = "conflict_server_quantity")
    val conflictServerQuantity: Int? = null,
    @ColumnInfo(name = "conflict_server_revision")
    val conflictServerRevision: Long? = null
) {
    fun toDomain(): PendingStockOperation = PendingStockOperation(
        sequenceNumber = sequenceNumber,
        operationId = operationId,
        productId = ProductId(productId),
        requestedQuantity = Quantity(requestedQuantity),
        status = SyncStatus.valueOf(status),
        attemptCount = attemptCount,
        createdAtEpochMs = createdAtEpochMs,
        nextRetryAtEpochMs = nextRetryAtEpochMs,
        baseServerRevision = baseServerRevision,
        lastError = lastError,
        claimToken = claimToken,
        ownerInstanceId = ownerInstanceId
    )
}

@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey
    val id: Int = 1,
    @ColumnInfo(name = "local_mutation_counter", defaultValue = "0")
    val localMutationCounter: Long = 0L,
    @ColumnInfo(name = "reconciliation_generation", defaultValue = "0")
    val reconciliationGeneration: Long = 0L,
    @ColumnInfo(name = "last_refresh_order", defaultValue = "0")
    val lastRefreshOrder: Long = 0L
)
