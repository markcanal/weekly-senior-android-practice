package com.practice.data.inventory

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android instrumentation migration test verifying `MIGRATION_1_2` on a real Android SQLite runtime.
 */
@RunWith(AndroidJUnit4::class)
class InventoryMigrationInstrumentedTest {

    private val dbName = "instrumented-migration-inventory.db"

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        InventoryDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun migrate1To2_preservesExistingInventoryAndCreatesOutbox() = runTest {
        migrationHelper.createDatabase(dbName, 1).apply {
            execSQL(
                """
                INSERT INTO products (id, name, quantity, low_stock_threshold, updated_at_epoch_ms)
                VALUES ('P001', 'Thermal Printer', 25, 5, 1700000000000)
                """.trimIndent()
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            dbName,
            2,
            true,
            InventoryDatabase.MIGRATION_1_2
        )

        migrated.query("SELECT id, quantity, server_revision FROM products WHERE id = 'P001'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("P001", c.getString(0))
            assertEquals(25, c.getInt(1))
            assertEquals(0L, c.getLong(2))
        }
        migrated.close()

        val roomDb = Room.databaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            InventoryDatabase::class.java,
            dbName
        )
            .addMigrations(InventoryDatabase.MIGRATION_1_2)
            .build()
        try {
            assertEquals(1, roomDb.productDao().getAll().size)
        } finally {
            roomDb.close()
        }
    }
}
