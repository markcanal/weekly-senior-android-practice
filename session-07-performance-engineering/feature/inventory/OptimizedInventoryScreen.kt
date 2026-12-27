package com.practice.feature.inventory

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Immutable, pre-formatted presentation row model.
 * Moving string formatting and stock-badge computation out of composition
 * avoids per-frame allocations during fast scrolling.
 */
@Immutable
data class InventoryRowUiModel(
    val id: String,
    val name: String,
    val quantityLabel: String,
    val isLowStock: Boolean,
    val thumbnailUrl: String
)

/**
 * Refactored high-performance inventory list replacing synchronous
 * `expensiveImageTransformation(product.imageUrl)` inside LazyColumn.
 *
 * Key optimizations:
 * 1. Stable `key = { it.id }` preserves item identity on updates/reordering.
 * 2. `contentType = { "inventory_row" }` enables node reuse across rows.
 * 3. Async image slot delegates decode, resize, transformation, caching, and
 *    cancellation to an image loader (e.g., Coil `AsyncImage`) off the main thread.
 * 4. `derivedStateOf` prevents recomposing the screen on every scrolled pixel.
 */
@Composable
fun OptimizedInventoryScreen(
    rows: List<InventoryRowUiModel>,
    onProductClicked: (String) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    thumbnailContent: @Composable (imageUrl: String, contentDescription: String, modifier: Modifier) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val showScrollToTop by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex > 4 }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                items = rows,
                key = { row -> row.id },
                contentType = { "inventory_row" }
            ) { row ->
                InventoryRowItem(
                    row = row,
                    onClick = { onProductClicked(row.id) },
                    thumbnailContent = thumbnailContent
                )
            }
        }

        if (showScrollToTop) {
            FloatingActionButton(
                onClick = { coroutineScope.launch { listState.animateScrollToItem(0) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Text(text = "Top")
            }
        }
    }
}

@Composable
private fun InventoryRowItem(
    row: InventoryRowUiModel,
    onClick: () -> Unit,
    thumbnailContent: @Composable (String, String, Modifier) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // In production: Coil AsyncImage with explicit size(56.dp), crossfade(false)
            // for fast flings, memoryCacheKey = row.thumbnailUrl, and bitmap pooling.
            thumbnailContent(
                row.thumbnailUrl,
                row.name,
                Modifier.size(56.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.name,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = row.quantityLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (row.isLowStock) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
