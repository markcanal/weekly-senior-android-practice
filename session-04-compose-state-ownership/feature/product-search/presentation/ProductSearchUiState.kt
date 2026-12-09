package feature.productsearch.presentation

import androidx.compose.runtime.Immutable
import feature.productsearch.domain.Product
import feature.productsearch.domain.ProductCategory

/**
 * Immutable UI state contract owned by [ProductSearchViewModel].
 *
 * Notice what is intentionally EXCLUDED from this state:
 * - Filter dropdown expanded boolean -> Local presentation concern kept inside Composable.
 * - LazyColumn scroll position -> UI-specific scroll state kept via `rememberLazyListState()`.
 */
@Immutable
data class ProductSearchUiState(
    val query: String = "",
    val selectedCategory: ProductCategory = ProductCategory.ALL,
    val contentState: SearchContentState = SearchContentState.Idle
)

/**
 * Mutually exclusive content states eliminate impossible UI combinations
 * (e.g. simultaneously showing `isLoading = true`, an error banner, and stale results).
 */
@Immutable
sealed interface SearchContentState {
    data object Idle : SearchContentState
    data object Loading : SearchContentState
    data object Empty : SearchContentState
    data class Content(val products: List<Product>) : SearchContentState
    data class Error(val message: String) : SearchContentState
}

/**
 * One-off UI effects that must NOT be modeled as persistent screen state.
 */
sealed interface ProductSearchEffect {
    data class NavigateToDetail(val productId: String) : ProductSearchEffect
    data class ShowSnackbar(val message: String) : ProductSearchEffect
}
