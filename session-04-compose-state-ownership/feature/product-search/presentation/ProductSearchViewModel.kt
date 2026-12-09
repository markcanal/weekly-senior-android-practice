package feature.productsearch.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import feature.productsearch.domain.ProductCategory
import feature.productsearch.domain.SearchProductsUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private data class SearchCriteria(
    val query: String,
    val category: ProductCategory
)

/**
 * ViewModel owning application search state, asynchronous search coordination,
 * and process-recreation state restoration via [SavedStateHandle].
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ProductSearchViewModel(
    private val searchProductsUseCase: SearchProductsUseCase,
    private val savedStateHandle: SavedStateHandle,
    debounceMillis: Long = DEFAULT_DEBOUNCE_MS
) : ViewModel() {

    companion object {
        private const val KEY_QUERY = "product_search_query"
        private const val KEY_CATEGORY = "product_search_category"
        const val DEFAULT_DEBOUNCE_MS = 300L
    }

    // Restorable inputs surviving configuration changes & process death
    private val queryFlow: StateFlow<String> =
        savedStateHandle.getStateFlow(KEY_QUERY, "")

    private val categoryFlow: StateFlow<ProductCategory> =
        savedStateHandle.getStateFlow(KEY_CATEGORY, ProductCategory.ALL)

    // Allows manual retry without altering the current query
    private val retryTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // One-off effects channel (buffered so rapid taps aren't dropped)
    private val _effects = Channel<ProductSearchEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /**
     * Debounced, latest-wins search pipeline:
     * 1. `debounce`: Waits for typing pause so intermediate keystrokes don't spam the backend.
     * 2. `distinctUntilChanged`: Prevents duplicate network calls if query didn't effectively change.
     * 3. `flatMapLatest`: Cancels any in-flight search (e.g., slow 3s 'a' request) immediately
     *    when a newer query (e.g., 'android') arrives, guaranteeing stale responses NEVER overwrite newer results.
     */
    private val debouncedCriteriaFlow = combine(
        queryFlow.debounce { query -> if (query.isBlank()) 0L else debounceMillis },
        categoryFlow
    ) { query, category ->
        SearchCriteria(query.trim(), category)
    }.distinctUntilChanged()

    private val searchContentFlow = merge(
        debouncedCriteriaFlow,
        // Sample current StateFlow values strictly on manual retry so future keystrokes remain debounced
        retryTrigger.map {
            SearchCriteria(queryFlow.value.trim(), categoryFlow.value)
        }
    ).flatMapLatest { criteria ->
        flow {
            if (criteria.query.isEmpty()) {
                emit(SearchContentState.Idle)
                return@flow
            }

            emit(SearchContentState.Loading)

            val result = searchProductsUseCase(criteria.query, criteria.category)
            val nextState = result.fold(
                onSuccess = { products ->
                    if (products.isEmpty()) SearchContentState.Empty
                    else SearchContentState.Content(products)
                },
                onFailure = { throwable ->
                    SearchContentState.Error(
                        message = throwable.message ?: "Unable to load products. Please try again."
                    )
                }
            )
            emit(nextState)
        }
    }

    /**
     * Combines synchronous input state (`queryFlow`, `categoryFlow`) with async `searchContentFlow`.
     *
     * Crucial UX detail: `queryFlow` is NOT debounced before reaching `uiState`, so the TextField
     * reflects every keystroke instantaneously with zero input lag while network calls remain debounced.
     */
    val uiState: StateFlow<ProductSearchUiState> = combine(
        queryFlow,
        categoryFlow,
        searchContentFlow
    ) { query, category, contentState ->
        ProductSearchUiState(
            query = query,
            selectedCategory = category,
            contentState = contentState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProductSearchUiState(
            query = queryFlow.value,
            selectedCategory = categoryFlow.value
        )
    )

    fun onQueryChanged(newQuery: String) {
        savedStateHandle[KEY_QUERY] = newQuery
    }

    fun onCategorySelected(category: ProductCategory) {
        savedStateHandle[KEY_CATEGORY] = category
    }

    fun onRetryClicked() {
        retryTrigger.tryEmit(Unit)
    }

    fun onProductClicked(productId: String) {
        viewModelScope.launch {
            _effects.send(ProductSearchEffect.NavigateToDetail(productId))
        }
    }
}
