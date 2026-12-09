package feature.productsearch.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import feature.productsearch.domain.ProductCategory
import feature.productsearch.presentation.components.ProductSearchContent
import feature.productsearch.presentation.components.ProductSearchField

/**
 * Stateless UI screen following Unidirectional Data Flow (UDF).
 *
 * Easily previewable and testable in Compose UI tests without a ViewModel or Repository.
 * Keeps strictly local presentation state ([isFilterExpanded]) inside the Composable rather
 * than polluting the ViewModel.
 */
@Composable
fun ProductSearchScreen(
    state: ProductSearchUiState,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onQueryChanged: (String) -> Unit,
    onCategorySelected: (ProductCategory) -> Unit,
    onRetryClicked: () -> Unit,
    onProductClicked: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Purely temporary presentation state: does NOT belong in ViewModel or survive process death
    var isFilterExpanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            ProductSearchField(
                query = state.query,
                selectedCategory = state.selectedCategory,
                isFilterExpanded = isFilterExpanded,
                onQueryChanged = onQueryChanged,
                onFilterExpandedChange = { isFilterExpanded = it },
                onCategorySelected = { category ->
                    isFilterExpanded = false
                    onCategorySelected(category)
                }
            )

            ProductSearchContent(
                contentState = state.contentState,
                onRetryClicked = onRetryClicked,
                onProductClicked = onProductClicked,
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 12.dp)
            )
        }
    }
}
