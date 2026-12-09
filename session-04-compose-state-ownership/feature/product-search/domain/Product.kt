package feature.productsearch.domain

import androidx.compose.runtime.Immutable

/**
 * Immutable domain/UI-ready product model.
 * Marked `@Immutable` (or using only val primitives) so the Compose compiler treats it as stable
 * and can skip recomposing unchanged rows in a 5,000-item LazyColumn.
 */
@Immutable
data class Product(
    val id: String,
    val name: String,
    val category: ProductCategory,
    val formattedPrice: String
)

enum class ProductCategory(val displayName: String) {
    ALL("All"),
    ELECTRONICS("Electronics"),
    BOOKS("Books"),
    ACCESSORIES("Accessories")
}
