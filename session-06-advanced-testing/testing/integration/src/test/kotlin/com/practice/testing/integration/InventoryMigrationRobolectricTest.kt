package com.practice.testing.integration

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.testing.FakeClock
import com.practice.core.testing.FakeOperationIdGenerator
import com.practice.data.inventory.InventoryDatabase
import com.practice.data.inventory.OfflineFirstInventoryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Room v1 -> v2 schema migration verification executed via Robolectric + [MigrationTestHelper].
 *
 * Uses the exported schema files (`1.json` and `2.json`) under `:data:inventory/schemas/`.
 * Complemented by `InventoryMigrationInstrumentedTest` in `:data:inventory/src/androidTest/`
 * for real Android device/emulator SQLite verification.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class InventoryMigrationRobolectricTest {

    private val testDbName = "migration-test-inventory.db"

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        InventoryDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun `MIG-01 - migration preserves v1 products and quantities and validates v2 schema`() {
        migrationHelper.createDatabase(testDbName, 1).apply {
            execSQL(
                """
                INSERT INTO products (id, name, quantity, low_stock_threshold, updated_at_epoch_ms)
                VALUES ('P001', 'Thermal Printer', 25, 5, 1700000000000)
                """.trimIndent()
            )
            execSQL(
                """
                INSERT INTO products (id, name, quantity, low_stock_threshold, updated_at_epoch_ms)
                VALUES ('P002', 'Receipt Paper', 3, 5, 1700000000500)
                """.trimIndent()
            )
            close()
        }

        // runMigrationsAndValidate checks EVERY table, column, type, nullability, default, index, and FK against 2.json!
        val migratedDb = migrationHelper.runMigrationsAndValidate(
            testDbName,
            2,
            true,
            InventoryDatabase.MIGRATION_1_2
        )

        migratedDb.query("SELECT id, name, quantity, low_stock_threshold, server_revision, local_mutation_seq FROM products ORDER BY id ASC").use { cursor ->
            assertEquals(2, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals("P001", cursor.getString(0))
            assertEquals("Thermal Printer", cursor.getString(1))
            assertEquals(25, cursor.getInt(2))
            assertEquals(5, cursor.getInt(3))
            assertEquals(0L, cursor.getLong(4))
            assertEquals(0L, cursor.getLong(5))

            assertTrue(cursor.moveToNext())
            assertEquals("P002", cursor.getString(0))
            assertEquals(3, cursor.getInt(2))
        }

        // Verify sync_metadata row was initialized and required indexes exist.
        migratedDb.query("SELECT local_mutation_counter, reconciliation_generation FROM sync_metadata WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0L, cursor.getLong(0))
            assertEquals(0L, cursor.getLong(1))
        }

        val indexes = mutableSetOf<String>()
        migratedDb.query("SELECT name FROM sqlite_master WHERE type = 'index'").use { cursor ->
            while (cursor.moveToNext()) indexes.add(cursor.getString(0))
        }
        assertTrue(indexes.contains("index_products_name"))
        assertTrue(indexes.contains("index_pending_stock_operations_operation_id"))
        assertTrue(indexes.contains("index_pending_stock_operations_product_id_status_sequence_number"))

        migratedDb.close()
    }

    @Test
    fun `MIG-02 - migrated database supports reading legacy inventory and persisting new stock operations`() = runTest {
        migrationHelper.createDatabase(testDbName, 1).apply {
            execSQL(
                """
                INSERT INTO products (id, name, quantity, low_stock_threshold, updated_at_epoch_ms)
                VALUES ('P001', 'Scanner', 14, 5, 1700000000000)
                """.trimIndent()
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            testDbName,
            2,
            true,
            InventoryDatabase.MIGRATION_1_2
        ).close()

        val roomDb = Room.databaseBuilder(
            ApplicationProvider.getApplicationContext(),
            InventoryDatabase::class.java,
            testDbName
        )
            .addMigrations(InventoryDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            val repo = OfflineFirstInventoryRepository(
                database = roomDb,
                clock = FakeClock(),
                idGenerator = FakeOperationIdGenerator("mig-op")
            )
            val legacy = (repo.getProducts() as DomainResult.Success).data
            assertEquals(1, legacy.size)
            assertEquals(Quantity(14), legacy.single().quantity)

            val update = repo.updateStock(ProductId("P001"), Quantity(9))
            assertTrue(update is StockUpdateResult.AcceptedLocally)
            assertEquals(1, repo.observeSyncOperations().first().size)
        } finally {
            roomDb.close()
        }
    }
}
