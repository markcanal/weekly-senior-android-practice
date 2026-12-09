package feature.productsearch.domain

/**
 * Pure domain contract for searching products.
 *
 * Notice: No Compose Composable ever touches this or a Repository directly.
 */
interface ProductRepository {
    suspend fun search(query: String, category: ProductCategory): List<Product>
}

class SearchProductsUseCase(
    private val repository: ProductRepository
) {
    suspend operator fun invoke(
        query: String,
        category: ProductCategory
    ): Result<List<Product>> {
        return try {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                Result.success(emptyList())
            } else {
                Result.success(repository.search(trimmed, category))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Crucial: Never swallow CancellationException in structured concurrency!
            // flatMapLatest relies on CancellationException to cancel stale in-flight requests.
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
