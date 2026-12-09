package feature.productsearch.presentation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stateful Route composable connecting [ProductSearchViewModel] to the stateless [ProductSearchScreen].
 *
 * Responsibilities:
 * 1. Lifecycle-aware state collection (`collectAsStateWithLifecycle`) so upstream flows stop
 *    collecting when the app goes to background (`STOPPED`).
 * 2. Safe one-off effect handling tied to `Lifecycle.State.STARTED` + `Dispatchers.Main.immediate`
 *    so navigation/snackbar events are never lost or executed when the UI is stopped.
 */
@Composable
fun ProductSearchRoute(
    viewModel: ProductSearchViewModel,
    onNavigateToProductDetail: (String) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnNavigate by rememberUpdatedState(onNavigateToProductDetail)

    LaunchedEffect(viewModel.effects, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                viewModel.effects.collect { effect ->
                    when (effect) {
                        is ProductSearchEffect.NavigateToDetail -> {
                            currentOnNavigate(effect.productId)
                        }
                        is ProductSearchEffect.ShowSnackbar -> {
                            snackbarHostState.showSnackbar(effect.message)
                        }
                    }
                }
            }
        }
    }

    ProductSearchScreen(
        state = uiState,
        snackbarHostState = snackbarHostState,
        onQueryChanged = viewModel::onQueryChanged,
        onCategorySelected = viewModel::onCategorySelected,
        onRetryClicked = viewModel::onRetryClicked,
        onProductClicked = viewModel::onProductClicked
    )
}
