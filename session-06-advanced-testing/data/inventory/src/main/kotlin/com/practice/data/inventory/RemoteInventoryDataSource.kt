package com.practice.data.inventory

import com.practice.core.domain.inventory.PendingStockOperation
import com.practice.core.domain.inventory.Product

/**
 * Infrastructure-layer remote contract living inside `:data:inventory`.
 * Never exposed to `:core:domain` or `:feature:inventory`.
 */
interface RemoteInventoryDataSource {
    suspend fun fetchProducts(): List<RemoteProductSnapshot>
    suspend fun submitStockUpdate(operation: PendingStockOperation): RemoteStockUpdateResponse
}

data class RemoteProductSnapshot(
    val id: String,
    val name: String,
    val quantity: Int,
    val lowStockThreshold: Int,
    val updatedAtEpochMs: Long,
    val serverRevision: Long
) {
    fun toEntity(reconciliationGen: Long): ProductEntity = ProductEntity(
        id = id,
        name = name,
        quantity = quantity,
        lowStockThreshold = lowStockThreshold,
        updatedAtEpochMs = updatedAtEpochMs,
        localMutationSeq = 0L,
        lastSyncedOperationSeq = 0L,
        serverRevision = serverRevision,
        lastReconciliationGen = reconciliationGen
    )
}

sealed interface RemoteStockUpdateResponse {
    data class Acknowledged(
        val operationId: String,
        val serverQuantity: Int,
        val serverRevision: Long,
        val duplicateOfPriorOperation: Boolean = false
    ) : RemoteStockUpdateResponse

    data class RetryableFailure(
        val code: Int,
        val message: String
    ) : RemoteStockUpdateResponse

    data class PermanentFailure(
        val code: Int,
        val message: String
    ) : RemoteStockUpdateResponse

    data class Conflict(
        val code: Int = 409,
        val serverQuantity: Int,
        val serverRevision: Long,
        val message: String
    ) : RemoteStockUpdateResponse
}

/**
 * Optional hook allowing repository contract/integration tests to simulate
 * disk errors or coroutine suspension right before local commit.
 */
interface LocalWriteInterceptor {
    suspend fun beforeWrite()
}
