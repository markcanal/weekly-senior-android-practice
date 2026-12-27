package com.practice.feature.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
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
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class InventoryViewModel(
    private val repository: InventoryRepository
) : ViewModel() {

    private val productsState = MutableStateFlow<List<Product>>(emptyList())
    private val isLoadingState = MutableStateFlow(false)
    private val errorState = MutableStateFlow<String?>(null)

    val uiState: StateFlow<InventoryUiState> = combine(
        productsState,
        repository.observeLowStockProducts(),
        isLoadingState,
        errorState
    ) { products, lowStock, isLoading, error ->
        InventoryUiState(
            products = products,
            lowStockProducts = lowStock,
            isLoading = isLoading,
            errorMessage = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = InventoryUiState()
    )

    fun loadProducts() {
        viewModelScope.launch {
            isLoadingState.update { true }
            errorState.update { null }
            repository.getProducts()
                .onSuccess { items ->
                    productsState.update { items }
                }
                .onFailure { error ->
                    errorState.update { error.message ?: "Unable to load inventory" }
                }
            isLoadingState.update { false }
        }
    }

    fun updateStock(productId: ProductId, quantity: Quantity) {
        viewModelScope.launch {
            errorState.update { null }
            repository.updateStock(productId, quantity)
                .onSuccess {
                    // Reload from the repository SSOT so UI always reflects persisted state.
                    repository.getProducts().onSuccess { refreshed ->
                        productsState.update { refreshed }
                    }
                }
                .onFailure { error ->
                    errorState.update { error.message ?: "Unable to update stock" }
                }
        }
    }
}
