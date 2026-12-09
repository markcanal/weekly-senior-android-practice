package feature.productsearch.test

import androidx.lifecycle.SavedStateHandle
import feature.productsearch.domain.Product
import feature.productsearch.domain.ProductCategory
import feature.productsearch.domain.ProductRepository
import feature.productsearch.domain.SearchProductsUseCase
import feature.productsearch.presentation.ProductSearchViewModel
import feature.productsearch.presentation.SearchContentState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProductSearchViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `rapid search input cancels slow older request so stale results never overwrite latest`() = runTest {
        val slowRequestGate = CompletableDeferred<List<Product>>()
        val androidProduct = Product("p-android", "Android Phone", ProductCategory.ELECTRONICS, "$799")
        val staleProduct = Product("p-apple", "Apple Adapter", ProductCategory.ACCESSORIES, "$19")

        val fakeRepo = object : ProductRepository {
            val queriesExecuted = mutableListOf<String>()

            override suspend fun search(query: String, category: ProductCategory): List<Product> {
                queriesExecuted.add(query)
                return when (query) {
                    "a" -> slowRequestGate.await() // Simulates slow 3-second response
                    "android" -> listOf(androidProduct)
                    else -> emptyList()
                }
            }
        }

        val viewModel = ProductSearchViewModel(
            searchProductsUseCase = SearchProductsUseCase(fakeRepo),
            savedStateHandle = SavedStateHandle()
        )

        // Start collecting UI state (simulates collectAsStateWithLifecycle while screen is active)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect()
        }

        // 1. User types 'a' and pauses > 300ms so request 'a' actually starts in-flight
        viewModel.onQueryChanged("a")
        // Verify synchronous TextField state reflects 'a' immediately
        assertEquals("a", viewModel.uiState.value.query)

        advanceTimeBy(301)
        assertEquals(listOf("a"), fakeRepo.queriesExecuted)
        assertTrue(viewModel.uiState.value.contentState is SearchContentState.Loading)

        // 2. While 'a' is STILL suspended in-flight, user rapidly types "an" -> "and" -> "android"
        viewModel.onQueryChanged("an")
        advanceTimeBy(100)
        viewModel.onQueryChanged("and")
        advanceTimeBy(100)
        viewModel.onQueryChanged("android")

        // Intermediate queries "an" and "and" were skipped by debounce
        advanceTimeBy(301)

        // "android" executes and finishes; 'a' coroutine was cancelled by flatMapLatest
        advanceUntilIdle()
        assertEquals(listOf("a", "android"), fakeRepo.queriesExecuted)
        assertEquals(
            SearchContentState.Content(listOf(androidProduct)),
            viewModel.uiState.value.contentState
        )

        // 3. Even if the old 'a' network socket somehow completes late, it cannot overwrite 'android'
        slowRequestGate.complete(listOf(staleProduct))
        advanceUntilIdle()

        assertEquals("android", viewModel.uiState.value.query)
        assertEquals(
            SearchContentState.Content(listOf(androidProduct)),
            viewModel.uiState.value.contentState
        )
    }

    @Test
    fun `SavedStateHandle restores search query and category across ViewModel recreation`() = runTest {
        val restoredHandle = SavedStateHandle(
            mapOf(
                "product_search_query" to "pixel",
                "product_search_category" to ProductCategory.ELECTRONICS
            )
        )
        val expected = Product("1", "Pixel 10", ProductCategory.ELECTRONICS, "$899")
        val fakeRepo = object : ProductRepository {
            override suspend fun search(query: String, category: ProductCategory): List<Product> {
                return if (query == "pixel" && category == ProductCategory.ELECTRONICS) {
                    listOf(expected)
                } else emptyList()
            }
        }

        val viewModel = ProductSearchViewModel(
            searchProductsUseCase = SearchProductsUseCase(fakeRepo),
            savedStateHandle = restoredHandle
        )

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect()
        }

        // Restored query and category appear immediately
        assertEquals("pixel", viewModel.uiState.value.query)
        assertEquals(ProductCategory.ELECTRONICS, viewModel.uiState.value.selectedCategory)

        // After debounce, fresh results are re-fetched for the restored criteria
        advanceTimeBy(301)
        advanceUntilIdle()
        assertEquals(SearchContentState.Content(listOf(expected)), viewModel.uiState.value.contentState)
    }
}
