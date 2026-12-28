package com.practice.testing.fixtures

import com.practice.core.domain.inventory.BlockedQueueStatus
import com.practice.core.domain.inventory.Clock
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.OperationIdGenerator
import com.practice.core.domain.inventory.PendingStockOperation
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.RefreshSummary
import com.practice.core.domain.inventory.ResolutionAction
import com.practice.core.domain.inventory.ResolutionResult
import com.practice.core.domain.inventory.StockUpdateError
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.SyncSummary
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.domain.inventory.SynchronizationGateway
import com.practice.core.domain.inventory.normalizeSearchQuery
import com.practice.core.testing.FakeClock
import com.practice.core.testing.FakeOperationIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * Domain-level in-memory [InventoryRepository] fake (P2-004).
 *
 * Lives in `:testing:inventory-fixtures` (depends strictly on `:core:domain` + `:core:testing`,
 * zero Android/Room dependencies). Verified against the shared contract test suite alongside
 * the real Room-backed repository.
 */
class FakeInventoryRepository(
    initialProducts: List<Product> = emptyList(),
    private val clock: Clock = FakeClock(),
    private val idGenerator: OperationIdGenerator = FakeOperationIdGenerator()
) : InventoryRepository {

    private val productsState = MutableStateFlow(initialProducts.associateBy { it.id })
    private val opsState = MutableStateFlow<List<PendingStockOperation>>(emptyList())
    private var nextSequence = 0L

    var failNextGetError: String? = null
    var failNextWriteError: String? = null
    var updateStockGate: CompletableDeferred<Unit>? = null
    var getProductsGate: CompletableDeferred<Unit>? = null
    var updateStockCallCount: Int = 0
        private set

    override suspend fun getProducts(): DomainResult<List<Product>> {
        getProductsGate?.await()
        failNextGetError?.let { message ->
            failNextGetError = null
            return DomainResult.Failure(message)
        }
        return DomainResult.Success(productsState.value.values.sortedBy { it.id.value })
    }

    override suspend fun searchProducts(query: String): DomainResult<List<Product>> {
        val normalized = normalizeSearchQuery(query)
        val matches = productsState.value.values
            .filter { it.matchesNormalizedQuery(normalized) }
            .sortedBy { it.id.value }
        return DomainResult.Success(matches)
    }

    override suspend fun updateStock(productId: ProductId, quantity: Quantity): StockUpdateResult {
        updateStockCallCount++
        updateStockGate?.await()
        failNextWriteError?.let { message ->
            failNextWriteError = null
            return StockUpdateResult.Rejected(StockUpdateError.PersistenceFailed(message))
        }

        val current = productsState.value[productId]
            ?: return StockUpdateResult.Rejected(StockUpdateError.ProductNotFound(productId))

        val seq = ++nextSequence
        val opId = idGenerator.nextId()
        val now = clock.nowEpochMs()

        val op = PendingStockOperation(
            sequenceNumber = seq,
            operationId = opId,
            productId = productId,
            requestedQuantity = quantity,
            status = SyncStatus.PENDING,
            attemptCount = 0,
            createdAtEpochMs = now,
            nextRetryAtEpochMs = now,
            baseServerRevision = current.serverRevision
        )
        val updated = current.copy(
            quantity = quantity,
            updatedAtEpochMs = now,
            localMutationSeq = seq
        )
        productsState.value = productsState.value + (productId to updated)
        opsState.value = opsState.value + op
        return StockUpdateResult.AcceptedLocally(operationId = opId, sequenceNumber = seq)
    }

    override fun observeProducts(): Flow<List<Product>> =
        productsState.asStateFlow().map { it.values.sortedBy { p -> p.id.value } }

    override fun observeLowStockProducts(): Flow<List<Product>> =
        productsState.asStateFlow().map { map ->
            map.values.filter { it.isLowStock }.sortedBy { it.id.value }
        }

    override fun observeSyncOperations(): Flow<List<PendingStockOperation>> =
        opsState.asStateFlow()

    override fun observeBlockedQueueStatus(): Flow<BlockedQueueStatus> =
        opsState.asStateFlow().map { ops ->
            BlockedQueueStatus(ops.filter { it.isBlockedTerminal })
        }

    fun seedProducts(products: List<Product>) {
        productsState.value = products.associateBy { it.id }
    }

    fun setOperations(operations: List<PendingStockOperation>) {
        opsState.value = operations
    }
}

/**
 * Controllable domain-level [SynchronizationGateway] fake for deterministic ViewModel tests.
 */
class ControlledSynchronizationGateway : SynchronizationGateway {
    val recordedTriggers = mutableListOf<SyncTrigger>()
    val recordedResolutions = mutableListOf<Pair<String, ResolutionAction>>()

    var nextSyncSummary: SyncSummary? = null
    var nextRefreshResult: DomainResult<RefreshSummary> =
        DomainResult.Success(RefreshSummary(0, 0, 0, 0))
    var syncGate: CompletableDeferred<Unit>? = null
    var refreshGate: CompletableDeferred<Unit>? = null

    override suspend fun synchronize(trigger: SyncTrigger): SyncSummary {
        recordedTriggers.add(trigger)
        syncGate?.await()
        return nextSyncSummary ?: SyncSummary(trigger = trigger)
    }

    override suspend fun refreshFromRemote(): DomainResult<RefreshSummary> {
        refreshGate?.await()
        return nextRefreshResult
    }

    override suspend fun resolveOperation(
        operationId: String,
        action: ResolutionAction
    ): ResolutionResult {
        recordedResolutions.add(operationId to action)
        return ResolutionResult.Resolved(operationId = operationId, productId = ProductId("P001"))
    }
}

object InventoryTestData {
    val usbDock = Product(
        id = ProductId("P001"),
        name = "USB-C Dock",
        quantity = Quantity(20),
        lowStockThreshold = Quantity(5),
        updatedAtEpochMs = 1_700_000_000_000L,
        serverRevision = 1L
    )

    val keyboard = Product(
        id = ProductId("P002"),
        name = "Mechanical Keyboard",
        quantity = Quantity(3),
        lowStockThreshold = Quantity(5),
        updatedAtEpochMs = 1_700_000_000_000L,
        serverRevision = 1L
    )
}
