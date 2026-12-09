package feature.productsearch.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import feature.productsearch.presentation.SearchContentState

/**
 * Exhaustive state renderer handling Idle, Loading, Empty, Content, and Error states.
 */
@Composable
fun ProductSearchContent(
    contentState: SearchContentState,
    onRetryClicked: () -> Unit,
    onProductClicked: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        when (contentState) {
            SearchContentState.Idle -> {
                Text(
                    text = "Type a keyword to search products",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SearchContentState.Loading -> {
                CircularProgressIndicator()
            }

            SearchContentState.Empty -> {
                Text(
                    text = "No matching products found",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            is SearchContentState.Error -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = contentState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Button(onClick = onRetryClicked) {
                        Text("Retry")
                    }
                }
            }

            is SearchContentState.Content -> {
                ProductList(
                    products = contentState.products,
                    onProductClicked = onProductClicked,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
