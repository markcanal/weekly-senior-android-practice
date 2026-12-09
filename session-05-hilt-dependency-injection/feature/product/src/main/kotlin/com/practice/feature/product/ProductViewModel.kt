package com.practice.feature.product

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.practice.core.domain.model.Product
import com.practice.core.domain.repository.AuthRepository
import com.practice.core.domain.repository.ProductRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProductUiState(
    val products: List<Product> = emptyList(),
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Feature ViewModel depending strictly on :core:domain interfaces.
 * Zero dependency on :data:*, :core:network, MainActivity, or Hilt test harnesses.
 */
@HiltViewModel
class ProductViewModel @Inject constructor(
    private val productRepository: ProductRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProductUiState())
    val uiState: StateFlow<ProductUiState> = _uiState.asStateFlow()

    init {
        authRepository.observeSession()
            .onEach { session ->
                _uiState.update { it.copy(isAuthenticated = session.isSignedIn) }
            }
            .launchIn(viewModelScope)

        refreshProducts()
    }

    fun refreshProducts() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            productRepository.fetchProducts()
                .onSuccess { items ->
                    _uiState.update { it.copy(products = items, isLoading = false) }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = error.message ?: "Failed to load products"
                        )
                    }
                }
        }
    }
}
