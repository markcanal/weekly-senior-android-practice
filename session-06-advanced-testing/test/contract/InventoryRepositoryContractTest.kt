package com.practice.test.contract

import com.practice.core.domain.inventory.InventoryRepository
import com.practice.core.domain.inventory.Product
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reusable behavioral contract test suite for [InventoryRepository].
 *
 * Subclass this test for every repository implementation (in-memory fake,
 * offline-first Room-backed repository, etc.) to guarantee consumers see
 * identical semantics regardless of backing storage.
 */
abstract class InventoryRepositoryContractTest {

    protected val p1 = Product(
        id = ProductId("P001"),
        name = "USB-C Dock",
        quantity = Quantity(20),
        lowStockThreshold = Quantity(5)
    )
    protected val p2 = Product(
        id = ProductId("P002"),
        name = "Mechanical Keyboard",
        quantity = Quantity(3),
        lowStockThreshold = Quantity(5)
    )

    /**
     * Must return a fresh, isolated repository instance pre-seeded with [initialProducts].
     */
    protected abstract fun createRepository(initialProducts: List<Product>): InventoryRepository

    @Test
    fun `contract 1 - getProducts returns seeded domain products without duplicates`() = runTest {
        val repo = createRepository(listOf(p1, p2))

        val products = repo.getProducts().getOrThrow()

        assertEquals(2, products.size)
        assertEquals(setOf(p1.id, p2.id), products.map { it.id }.toSet())
    }

    @Test
    fun `contract 2 - successful updateStock is immediately visible on subsequent getProducts`() = runTest {
        val repo = createRepository(listOf(p1, p2))

        val result = repo.updateStock(p1.id, Quantity(8))
        assertTrue(result.isSuccess)

        val updated = repo.getProducts().getOrThrow().first { it.id == p1.id }
        assertEquals(Quantity(8), updated.quantity)
    }

    @Test
    fun `contract 3 - updating unknown product fails without mutating existing records`() = runTest {
        val repo = createRepository(listOf(p1))

        val result = repo.updateStock(ProductId("UNKNOWN"), Quantity(10))
        assertTrue(result.isFailure)

        val products = repo.getProducts().getOrThrow()
        assertEquals(1, products.size)
        assertEquals(p1.id, products.first().id)
        assertEquals(p1.quantity, products.first().quantity)
    }

    @Test
    fun `contract 4 - observeLowStockProducts emits items at or below threshold`() = runTest {
        val atThreshold = p1.copy(id = ProductId("P003"), quantity = Quantity(5), lowStockThreshold = Quantity(5))
        val repo = createRepository(listOf(p1, p2, atThreshold))

        val lowStock = repo.observeLowStockProducts().first()

        assertEquals(setOf(p2.id, atThreshold.id), lowStock.map { it.id }.toSet())
    }

    @Test
    fun `contract 5 - observeLowStockProducts reacts when stock crosses threshold down and back up`() = runTest {
        val repo = createRepository(listOf(p1, p2))

        // Drop P001 below threshold -> both P001 and P002 are low stock.
        repo.updateStock(p1.id, Quantity(2)).getOrThrow()
        val afterDrop = repo.observeLowStockProducts().first()
        assertEquals(setOf(p1.id, p2.id), afterDrop.map { it.id }.toSet())

        // Restock P002 above threshold -> only P001 remains low stock.
        repo.updateStock(p2.id, Quantity(12)).getOrThrow()
        val afterRestock = repo.observeLowStockProducts().first()
        assertEquals(listOf(p1.id), afterRestock.map { it.id })
    }
}
