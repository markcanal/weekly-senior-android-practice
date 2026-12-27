package com.practice.test.contract

import com.practice.core.domain.inventory.InventoryException
import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.PendingStockUpdate
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.data.inventory.InMemoryLocalInventoryDataSource
import com.practice.data.inventory.OfflineFirstInventoryRepository
import com.practice.data.inventory.RemoteInventoryDataSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * Lightweight fake used by ViewModel unit tests. Running it through the shared
 * [InventoryRepositoryContractTest] ensures it never drifts from production behavior.
 */
class FakeInventoryRepository(
    initialProducts: List<Product>
) : InventoryRepository {

    private val state = MutableStateFlow(initialProducts.associateBy { it.id })

    override suspend fun getProducts(): Result<List<Product>> =
        Result.success(state.value.values.toList())

    override suspend fun updateStock(productId: ProductId, quantity: Quantity): Result<Unit> {
        val current = state.value[productId]
            ?: return Result.failure(InventoryException.ProductNotFound(productId))
        state.value = state.value + (productId to current.copy(quantity = quantity))
        return Result.success(Unit)
    }

    override fun observeLowStockProducts(): Flow<List<Product>> =
        state.asStateFlow().map { map ->
            map.values.filter { it.isLowStock }.sortedBy { it.id.value }
        }
}

class FakeInventoryRepositoryContractTest : InventoryRepositoryContractTest() {
    override fun createRepository(initialProducts: List<Product>): InventoryRepository =
        FakeInventoryRepository(initialProducts)
}

class OfflineFirstInventoryRepositoryContractTest : InventoryRepositoryContractTest() {
    override fun createRepository(initialProducts: List<Product>): InventoryRepository {
        val local = InMemoryLocalInventoryDataSource(initialProducts)
        val noOpRemote = object : RemoteInventoryDataSource {
            override suspend fun fetchProducts(): List<Product> = initialProducts
            override suspend fun submitStockUpdate(update: PendingStockUpdate) = Unit
        }
        return OfflineFirstInventoryRepository(
            local = local,
            remote = noOpRemote,
            clockEpochMs = { 1_700_000_000_000L }
        )
    }
}
