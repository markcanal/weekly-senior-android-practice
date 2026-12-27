package com.practice.testing.integration

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.practice.core.domain.inventory.Product
import com.practice.core.testing.FakeClock
import com.practice.core.testing.FakeOperationIdGenerator
import com.practice.data.inventory.InventoryDatabase
import com.practice.data.inventory.LocalWriteInterceptor
import com.practice.data.inventory.OfflineFirstInventoryRepository
import com.practice.data.inventory.ProductEntity
import com.practice.testing.contract.InventoryRepositoryContractTest
import com.practice.testing.fixtures.FakeInventoryRepository
import kotlinx.coroutines.CompletableDeferred
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Executes the shared contract test suite (`CT-01..CT-04`, `CT-06..CT-12`) against
 * the pure-JVM [FakeInventoryRepository].
 */
class FakeInventoryRepositoryContractTest : InventoryRepositoryContractTest() {
    override suspend fun createRepositoryHandle(
        initialProducts: List<Product>
    ): RepositoryHandle {
        val fake = FakeInventoryRepository(
            initialProducts = initialProducts,
            clock = FakeClock(),
            idGenerator = FakeOperationIdGenerator("fake-ct")
        )
        return RepositoryHandle(
            repository = fake,
            triggerNextWriteFailure = { msg -> fake.failNextWriteError = msg },
            suspendNextWrite = { gate -> fake.updateStockGate = gate }
        )
    }
}

/**
 * Executes the exact same shared contract test suite against the REAL Room-backed
 * [OfflineFirstInventoryRepository] via Robolectric (in-memory SQLite).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RoomInventoryRepositoryContractTest : InventoryRepositoryContractTest() {

    override suspend fun createRepositoryHandle(
        initialProducts: List<Product>
    ): RepositoryHandle {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            InventoryDatabase::class.java
        )
            .allowMainThreadQueries()
            .build()

        if (initialProducts.isNotEmpty()) {
            db.productDao().upsertAll(initialProducts.map { ProductEntity.fromDomain(it) })
        }

        var failMessage: String? = null
        var suspendGate: CompletableDeferred<Unit>? = null

        val interceptor = object : LocalWriteInterceptor {
            override suspend fun beforeWrite() {
                suspendGate?.await()
                failMessage?.let { msg ->
                    failMessage = null
                    throw IllegalStateException(msg)
                }
            }
        }

        val repo = OfflineFirstInventoryRepository(
            database = db,
            clock = FakeClock(),
            idGenerator = FakeOperationIdGenerator("room-ct"),
            writeInterceptor = interceptor
        )

        return RepositoryHandle(
            repository = repo,
            triggerNextWriteFailure = { msg -> failMessage = msg },
            suspendNextWrite = { gate -> suspendGate = gate },
            close = { db.close() }
        )
    }
}
