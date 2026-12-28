package com.practice.feature.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.practice.core.domain.inventory.BlockedQueueStatus
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.PendingStockOperation
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.QuantityValidationResult
import com.practice.core.domain.inventory.RawQuantityError
import com.practice.core.domain.inventory.ResolutionAction
import com.practice.core.domain.inventory.ResolutionResult
import com.practice.core.domain.inventory.StockUpdateError
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.domain.inventory.SynchronizationGateway
import com.practice.core.domain.inventory.validateQuantityInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InventoryUiState(
    val products: List<Product> = emptyList(),
    val lowStockProducts: List<Product> = emptyList(),
    val syncOperations: List<PendingStockOperation> = emptyList(),
    val blockedQueueStatus: BlockedQueueStatus = BlockedQueueStatus(emptyList()),
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val lastOperationId: String? = null,
    val errorMessage: String? = null
) {
    val hasPendingSync: Boolean
        get() = syncOperations.any {
            it.status == SyncStatus.PENDING ||
                it.status == SyncStatus.IN_PROGRESS ||
                it.status == SyncStatus.FAILED_RETRYABLE
        }
}

private data class TransientUiState(
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val lastOperationId: String? = null,
    val errorMessage: String? = null
)

/**
 * Hilt-free presentation ViewModel depending strictly on `:core:domain` contracts.
 *
 * Raw negative quantities are rejected via [validateQuantityInput] *before* calling
 * [InventoryRepository.updateStock] (P1-005, P2-006).
 */
class InventoryViewModel(
    private val repository: InventoryRepository,
    private val syncGateway: SynchronizationGateway
) : ViewModel() {

    private val transientState = MutableStateFlow(TransientUiState())

    val uiState: StateFlow<InventoryUiState> = combine(
        repository.observeProducts(),
        repository.observeLowStockProducts(),
        repository.observeSyncOperations(),
        repository.observeBlockedQueueStatus(),
        transientState
    ) { products, lowStock, ops, blocked, transient ->
        InventoryUiState(
            products = products,
            lowStockProducts = lowStock,
            syncOperations = ops,
            blockedQueueStatus = blocked,
            isLoading = transient.isLoading,
            isSyncing = transient.isSyncing,
            lastOperationId = transient.lastOperationId,
            errorMessage = transient.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = InventoryUiState()
    )

    fun loadProducts() {
        viewModelScope.launch {
            transientState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                when (val result = repository.getProducts()) {
                    is DomainResult.Success -> {
                        transientState.update { it.copy(isLoading = false) }
                    }
                    is DomainResult.Failure -> {
                        transientState.update {
                            it.copy(isLoading = false, errorMessage = result.message)
                        }
                    }
                }
            } catch (ce: CancellationException) {
                transientState.update { it.copy(isLoading = false) }
                throw ce
            }
        }
    }

    /**
     * Validates raw integer input at the presentation/domain boundary before
     * invoking [InventoryRepository.updateStock] (P1-005).
     */
    fun onUpdateStock(productId: ProductId, rawQuantity: Int) {
        val validation = validateQuantityInput(rawQuantity)
        if (validation is QuantityValidationResult.Invalid) {
            val message = when (val error = validation.error) {
                is RawQuantityError.Negative ->
                    "Quantity must be non-negative (received ${error.rawValue})"
            }
            transientState.update { it.copy(errorMessage = message) }
            return
        }

        val validQuantity = (validation as QuantityValidationResult.Valid).quantity
        viewModelScope.launch {
            transientState.update { it.copy(errorMessage = null) }
            when (val result = repository.updateStock(productId, validQuantity)) {
                is StockUpdateResult.AcceptedLocally -> {
                    transientState.update {
                        it.copy(lastOperationId = result.operationId)
                    }
                }
                is StockUpdateResult.Rejected -> {
                    val message = when (val reason = result.reason) {
                        is StockUpdateError.ProductNotFound ->
                            "Product not found: ${reason.productId.value}"
                        is StockUpdateError.PersistenceFailed -> reason.message
                    }
                    transientState.update { it.copy(errorMessage = message) }
                }
            }
        }
    }

    fun onRetrySyncClicked() {
        viewModelScope.launch {
            transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            try {
                val summary = syncGateway.synchronize(SyncTrigger.MANUAL)
                val errorMessage = when {
                    summary.conflictCount > 0 ->
                        "${summary.conflictCount} stock conflict(s) require resolution"
                    summary.permanentFailureCount > 0 ->
                        "${summary.permanentFailureCount} update(s) permanently rejected"
                    summary.retryableFailureCount > 0 ->
                        "${summary.retryableFailureCount} update(s) pending retry"
                    else -> null
                }
                transientState.update {
                    it.copy(isSyncing = false, errorMessage = errorMessage)
                }
            } catch (ce: CancellationException) {
                transientState.update { it.copy(isSyncing = false) }
                throw ce
            }
        }
    }

    fun onResolveBlockedOperation(operationId: String, action: ResolutionAction) {
        viewModelScope.launch {
            when (val result = syncGateway.resolveOperation(operationId, action)) {
                is ResolutionResult.Resolved -> {
                    transientState.update { it.copy(errorMessage = null) }
                }
                is ResolutionResult.NotFound -> {
                    transientState.update { it.copy(errorMessage = "Operation not found: ${result.operationId}") }
                }
                is ResolutionResult.InvalidState -> {
                    transientState.update {
                        it.copy(errorMessage = "Operation ${result.operationId} is not blocked (${result.currentStatus})")
                    }
                }
            }
        }
    }
}
