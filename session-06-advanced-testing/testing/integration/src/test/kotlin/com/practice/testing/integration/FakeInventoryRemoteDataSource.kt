package com.practice.testing.integration

import com.practice.core.domain.inventory.PendingStockOperation
import com.practice.data.inventory.RemoteInventoryDataSource
import com.practice.data.inventory.RemoteProductSnapshot
import com.practice.data.inventory.RemoteStockUpdateResponse
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

/**
 * Simulated remote server living in `:testing:integration` (P2-004, P1-018).
 *
 * Implements an explicit **simulated** server contract:
 * - Tracks `appliedOperations` keyed by `operationId` to model idempotent deduplication.
 * - Maintains monotonic `serverRevision` per product.
 * - Enforces optimistic concurrency checks when [enforceOptimisticConcurrency] is `true`
 *   (default): returns HTTP 409 `Conflict` if `operation.baseServerRevision != current.serverRevision`.
 * - Supports fault injection: offline mode, lost acknowledgement (applies mutation THEN throws IOException),
 *   permanent 4xx rejection, HTTP 409 conflict, controllable suspend gates, and custom fetch hooks.
 *
 * NOTE: End-to-end duplicate prevention and optimistic concurrency in production depend on
 * the real backend implementing equivalent idempotency and revision-check guarantees.
 */
class FakeInventoryRemoteDataSource(
    initialSnapshots: List<RemoteProductSnapshot> = emptyList(),
    var enforceOptimisticConcurrency: Boolean = true
) : RemoteInventoryDataSource {

    private val products = initialSnapshots.associateBy { it.id }.toMutableMap()
    private val appliedOperations = linkedMapOf<String, RemoteStockUpdateResponse.Acknowledged>()

    val submittedOperationIds = mutableListOf<String>()
    val appliedMutationCountByProduct = mutableMapOf<String, Int>()

    var isOffline: Boolean = false
    var loseNextAckAfterCommit: Boolean = false
    var nextSubmitResponse: RemoteStockUpdateResponse? = null
    val nextSubmitResponseByProduct = mutableMapOf<String, RemoteStockUpdateResponse>()
    var submitGate: CompletableDeferred<Unit>? = null
    var fetchGate: CompletableDeferred<Unit>? = null
    var customFetchHook: (suspend () -> List<RemoteProductSnapshot>)? = null
    var onBeforeSubmit: (suspend (PendingStockOperation) -> Unit)? = null

    override suspend fun fetchProducts(): List<RemoteProductSnapshot> {
        fetchGate?.await()
        customFetchHook?.let { return it() }
        if (isOffline) throw IOException("Remote unreachable (offline)")
        return products.values.sortedBy { it.id }
    }

    override suspend fun submitStockUpdate(
        operation: PendingStockOperation
    ): RemoteStockUpdateResponse {
        onBeforeSubmit?.invoke(operation)
        submitGate?.await()

        submittedOperationIds.add(operation.operationId)

        if (isOffline) {
            throw IOException("Remote unreachable (offline)")
        }

        nextSubmitResponseByProduct.remove(operation.productId.value)?.let { scripted ->
            return scripted
        }

        nextSubmitResponse?.let { scripted ->
            nextSubmitResponse = null
            return scripted
        }

        // Simulated server-side idempotency check.
        val existingAck = appliedOperations[operation.operationId]
        if (existingAck != null) {
            return existingAck.copy(duplicateOfPriorOperation = true)
        }

        val current = products[operation.productId.value]
            ?: return RemoteStockUpdateResponse.PermanentFailure(
                code = 404,
                message = "Product ${operation.productId.value} does not exist on server"
            )

        if (enforceOptimisticConcurrency && operation.baseServerRevision != current.serverRevision) {
            return RemoteStockUpdateResponse.Conflict(
                code = 409,
                serverQuantity = current.quantity,
                serverRevision = current.serverRevision,
                message = "Revision mismatch: expected ${operation.baseServerRevision}, current ${current.serverRevision}"
            )
        }

        val nextRevision = current.serverRevision + 1
        products[operation.productId.value] = current.copy(
            quantity = operation.requestedQuantity.value,
            serverRevision = nextRevision
        )
        appliedMutationCountByProduct[operation.productId.value] =
            (appliedMutationCountByProduct[operation.productId.value] ?: 0) + 1

        val ack = RemoteStockUpdateResponse.Acknowledged(
            operationId = operation.operationId,
            serverQuantity = operation.requestedQuantity.value,
            serverRevision = nextRevision
        )
        appliedOperations[operation.operationId] = ack

        if (loseNextAckAfterCommit) {
            loseNextAckAfterCommit = false
            throw IOException("Connection reset after server committed mutation")
        }

        return ack
    }

    fun getServerSnapshot(productId: String): RemoteProductSnapshot? = products[productId]

    fun setServerSnapshot(snapshot: RemoteProductSnapshot) {
        products[snapshot.id] = snapshot
    }

    fun wasApplied(operationId: String): Boolean = operationId in appliedOperations
}
