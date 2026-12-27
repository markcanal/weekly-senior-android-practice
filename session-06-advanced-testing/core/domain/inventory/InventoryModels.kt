package com.practice.core.domain.inventory

@JvmInline
value class ProductId(val value: String) {
    init {
        require(value.isNotBlank()) { "ProductId must not be blank" }
    }
}

@JvmInline
value class Quantity(val value: Int) {
    init {
        require(value >= 0) { "Quantity must be non-negative, got $value" }
    }
}

enum class SyncStatus {
    SYNCED,
    PENDING_SYNC,
    SYNC_FAILED
}

data class Product(
    val id: ProductId,
    val name: String,
    val quantity: Quantity,
    val lowStockThreshold: Quantity = Quantity(5),
    val syncStatus: SyncStatus = SyncStatus.SYNCED
) {
    val isLowStock: Boolean
        get() = quantity.value <= lowStockThreshold.value
}

data class PendingStockUpdate(
    val idempotencyKey: String,
    val productId: ProductId,
    val quantity: Quantity,
    val createdAtEpochMs: Long,
    val retryCount: Int = 0
)

sealed interface SyncOutcome {
    data class Complete(val syncedCount: Int) : SyncOutcome
    data class PartialFailure(
        val syncedCount: Int,
        val failedKeys: List<String>,
        val retryableCount: Int
    ) : SyncOutcome
}

sealed class InventoryException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause) {
    class ProductNotFound(productId: ProductId) :
        InventoryException("Product not found: ${productId.value}")

    class StorageFailure(message: String, cause: Throwable? = null) :
        InventoryException(message, cause)

    class NetworkUnavailable(cause: Throwable? = null) :
        InventoryException("Network unavailable", cause)

    class ServerRejected(val code: Int, message: String) :
        InventoryException("Server rejected update ($code): $message")
}
