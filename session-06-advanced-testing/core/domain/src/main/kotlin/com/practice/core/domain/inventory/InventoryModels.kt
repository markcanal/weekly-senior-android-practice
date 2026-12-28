package com.practice.core.domain.inventory

/**
 * Type-safe product identifier preventing accidental interchange with raw strings.
 */
@JvmInline
value class ProductId(val value: String) {
    init {
        require(value.isNotBlank()) { "ProductId must not be blank" }
    }

    companion object {
        fun createOrNull(raw: String): ProductId? {
            val trimmed = raw.trim()
            return if (trimmed.isNotEmpty()) ProductId(trimmed) else null
        }
    }
}

/**
 * Non-negative integer stock quantity.
 *
 * Explicit educational simplification: integer unit counts are used here rather than
 * decimal/fractional inventory units. Do not assume compatibility with decimal backends.
 */
@JvmInline
value class Quantity(val value: Int) {
    init {
        require(value >= 0) { "Quantity must be non-negative, got $value" }
    }

    companion object {
        val ZERO = Quantity(0)

        fun createOrNull(raw: Int): Quantity? =
            if (raw >= 0) Quantity(raw) else null
    }
}

/**
 * Raw-input validation error produced before constructing a domain [Quantity].
 * Keeps validation strictly at the raw-input boundary (P1-005).
 */
sealed interface RawQuantityError {
    data class Negative(val rawValue: Int) : RawQuantityError
}

sealed interface QuantityValidationResult {
    data class Valid(val quantity: Quantity) : QuantityValidationResult
    data class Invalid(val error: RawQuantityError) : QuantityValidationResult
}

fun validateQuantityInput(raw: Int): QuantityValidationResult =
    if (raw >= 0) {
        QuantityValidationResult.Valid(Quantity(raw))
    } else {
        QuantityValidationResult.Invalid(RawQuantityError.Negative(raw))
    }

/**
 * Normalized search query shared by local and remote search implementations
 * to prevent online/offline search divergence (CT-10, IT-15).
 */
fun normalizeSearchQuery(raw: String): String =
    raw.trim().lowercase().replace(Regex("\\s+"), " ")

/**
 * Domain model independent of Room entities, Retrofit DTOs, or Android types.
 */
data class Product(
    val id: ProductId,
    val name: String,
    val quantity: Quantity,
    val lowStockThreshold: Quantity,
    val updatedAtEpochMs: Long = 0L,
    val localMutationSeq: Long = 0L,
    val lastSyncedOperationSeq: Long = 0L,
    val serverRevision: Long = 0L
) {
    val isLowStock: Boolean
        get() = quantity.value <= lowStockThreshold.value

    fun matchesNormalizedQuery(normalizedQuery: String): Boolean =
        normalizedQuery.isEmpty() ||
            normalizeSearchQuery(name).contains(normalizedQuery) ||
            id.value.lowercase().contains(normalizedQuery)
}

enum class SyncStatus {
    PENDING,
    IN_PROGRESS,
    SYNCED,
    DISCARDED,
    FAILED_RETRYABLE,
    FAILED_PERMANENT,
    CONFLICT
}

enum class SyncTrigger {
    STARTUP_ONLINE,
    LOCAL_MUTATION,
    CONNECTIVITY_RESTORED,
    RETRY_BACKOFF_ELAPSED,
    MANUAL
}

sealed interface SyncFailureReason {
    data class Network(val message: String) : SyncFailureReason
    data class ServerRetryable(val code: Int, val message: String) : SyncFailureReason
    data class ServerPermanent(val code: Int, val message: String) : SyncFailureReason
    data class Conflict(
        val code: Int,
        val serverQuantity: Int?,
        val serverRevision: Long?,
        val message: String
    ) : SyncFailureReason
    data object Cancelled : SyncFailureReason
}

/**
 * Durable outbox record representing a locally accepted stock mutation.
 *
 * [sequenceNumber] is assigned monotonically by persistent storage and is the
 * sole FIFO ordering key (never [createdAtEpochMs], P1-003).
 */
data class PendingStockOperation(
    val sequenceNumber: Long,
    val operationId: String,
    val productId: ProductId,
    val requestedQuantity: Quantity,
    val status: SyncStatus,
    val attemptCount: Int,
    val createdAtEpochMs: Long,
    val nextRetryAtEpochMs: Long,
    val baseServerRevision: Long,
    val lastError: String? = null,
    val claimToken: String? = null,
    val ownerInstanceId: String? = null
) {
    val isUnresolved: Boolean
        get() = status != SyncStatus.SYNCED && status != SyncStatus.DISCARDED

    val isBlockedTerminal: Boolean
        get() = status == SyncStatus.FAILED_PERMANENT || status == SyncStatus.CONFLICT
}

sealed interface DomainResult<out T> {
    data class Success<out T>(val data: T) : DomainResult<T>
    data class Failure(val message: String, val cause: Throwable? = null) : DomainResult<Nothing>
}

sealed interface StockUpdateError {
    data class ProductNotFound(val productId: ProductId) : StockUpdateError
    data class PersistenceFailed(val message: String, val cause: Throwable? = null) : StockUpdateError
}

/**
 * Refined repository result distinguishing local persistence acceptance from rejection.
 * Invalid raw quantities are rejected earlier via [validateQuantityInput] (P1-005).
 */
sealed interface StockUpdateResult {
    data class AcceptedLocally(
        val operationId: String,
        val sequenceNumber: Long
    ) : StockUpdateResult

    data class Rejected(
        val reason: StockUpdateError
    ) : StockUpdateResult
}

/**
 * Explicit resolution options for FAILED_PERMANENT or CONFLICT head operations (P1-010).
 */
sealed interface ResolutionAction {
    /** Accepts authoritative server state for the product and resolves the blocked operation. */
    data object AcceptServerState : ResolutionAction

    /** Explicitly discards the failed local intent while leaving subsequent operations to be handled next. */
    data object DiscardLocalIntent : ResolutionAction

    /** Replaces the blocked head intent with a corrected valid quantity and re-queues it as PENDING. */
    data class RetryWithCorrectedQuantity(val correctedQuantity: Quantity) : ResolutionAction
}

sealed interface ResolutionResult {
    data class Resolved(
        val operationId: String,
        val productId: ProductId,
        val requiresRefresh: Boolean = false
    ) : ResolutionResult
    data class NotFound(val operationId: String) : ResolutionResult
    data class InvalidState(val operationId: String, val currentStatus: SyncStatus) : ResolutionResult
}

data class SyncSummary(
    val trigger: SyncTrigger,
    val claimedCount: Int = 0,
    val syncedCount: Int = 0,
    val retryableFailureCount: Int = 0,
    val permanentFailureCount: Int = 0,
    val conflictCount: Int = 0,
    val blockedCount: Int = 0,
    val alreadyProcessedCount: Int = 0,
    val earliestNextRetryAtEpochMs: Long? = null
)

data class RefreshSummary(
    val fetchedCount: Int,
    val appliedCount: Int,
    val skippedUnresolvedCount: Int,
    val skippedStaleCount: Int
)

/**
 * Read-only view of whether any product queue is blocked by a terminal error or conflict.
 */
data class BlockedQueueStatus(
    val blockedOperations: List<PendingStockOperation>
) {
    val hasBlockedOperations: Boolean
        get() = blockedOperations.isNotEmpty()

    val blockedProductIds: Set<ProductId>
        get() = blockedOperations.mapTo(linkedSetOf()) { it.productId }
}
