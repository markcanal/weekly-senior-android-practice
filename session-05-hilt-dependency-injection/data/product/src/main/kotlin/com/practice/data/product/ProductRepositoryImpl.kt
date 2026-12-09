package com.practice.data.product

import com.practice.core.domain.model.Product
import com.practice.core.domain.repository.ProductRepository
import com.practice.core.network.api.ProductApi
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

interface ProductDao {
    suspend fun getCachedProducts(): List<Product>
    suspend fun replaceAll(products: List<Product>)
}

/**
 * Unscoped stateless repository coordinating ProductApi and ProductDao.
 * Both underlying infrastructure dependencies are backed by @Singleton pools/DBs.
 */
class ProductRepositoryImpl @Inject constructor(
    private val api: ProductApi,
    private val dao: ProductDao
) : ProductRepository {

    override suspend fun fetchProducts(): Result<List<Product>> =
        try {
            val remote = api.getProducts().map { dto ->
                Product(id = dto.id, name = dto.name, priceUsd = dto.priceUsd)
            }
            dao.replaceAll(remote)
            Result.success(remote)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val cached = dao.getCachedProducts()
            if (cached.isNotEmpty()) {
                Result.success(cached)
            } else {
                Result.failure(e)
            }
        }
}
