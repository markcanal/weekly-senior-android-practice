package feature.productsearch.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import feature.productsearch.domain.ProductCategory

/**
 * Reusable, state-hoisted search input + category filter control.
 *
 * Owns zero internal state; receives values and emits events upward.
 */
@Composable
fun ProductSearchField(
    query: String,
    selectedCategory: ProductCategory,
    isFilterExpanded: Boolean,
    onQueryChanged: (String) -> Unit,
    onFilterExpandedChange: (Boolean) -> Unit,
    onCategorySelected: (ProductCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChanged,
            modifier = Modifier.weight(1f),
            singleLine = true,
            label = { Text("Search products (${selectedCategory.displayName})") },
            leadingIcon = {
                Icon(imageVector = Icons.Default.Search, contentDescription = null)
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChanged("") }) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear search"
                        )
                    }
                }
            }
        )

        Box {
            IconButton(onClick = { onFilterExpandedChange(true) }) {
                Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = "Filter by category"
                )
            }

            DropdownMenu(
                expanded = isFilterExpanded,
                onDismissRequest = { onFilterExpandedChange(false) }
            ) {
                ProductCategory.entries.forEach { category ->
                    DropdownMenuItem(
                        text = { Text(category.displayName) },
                        onClick = { onCategorySelected(category) }
                    )
                }
            }
        }
    }
}
