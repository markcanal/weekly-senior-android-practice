package com.practice.data.inventory

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room database evolved from Version 1 (`products` only) to Version 2
 * (adds transactional outbox `pending_stock_operations`, `sync_metadata`, and
 * reconciliation columns on `products`).
 *
 * Destructive migration is intentionally NOT enabled.
 */
@Database(
    entities = [
        ProductEntity::class,
        PendingStockOperationEntity::class,
        SyncMetadataEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class InventoryDatabase : RoomDatabase() {
    abstract fun productDao(): ProductDao
    abstract fun pendingOperationDao(): PendingStockOperationDao
    abstract fun syncMetadataDao(): SyncMetadataDao

    companion object {
        const val DATABASE_NAME = "inventory.db"

        /**
         * Preserves all Version 1 products and quantities while adding sync columns,
         * indexes, foreign key constraints, and the `pending_stock_operations` outbox.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `products` ADD COLUMN `local_mutation_seq` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `last_synced_operation_seq` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `server_revision` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `last_reconciliation_gen` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_name` ON `products` (`name`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_stock_operations` (
                        `sequence_number` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `operation_id` TEXT NOT NULL,
                        `product_id` TEXT NOT NULL,
                        `requested_quantity` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `attempt_count` INTEGER NOT NULL,
                        `created_at_epoch_ms` INTEGER NOT NULL,
                        `next_retry_at_epoch_ms` INTEGER NOT NULL,
                        `base_server_revision` INTEGER NOT NULL,
                        `last_error` TEXT,
                        `claim_token` TEXT,
                        `owner_instance_id` TEXT,
                        `conflict_server_quantity` INTEGER,
                        `conflict_server_revision` INTEGER,
                        FOREIGN KEY(`product_id`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_stock_operations_operation_id` ON `pending_stock_operations` (`operation_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_stock_operations_product_id_status_sequence_number` ON `pending_stock_operations` (`product_id`, `status`, `sequence_number`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_metadata` (
                        `id` INTEGER NOT NULL,
                        `local_mutation_counter` INTEGER NOT NULL DEFAULT 0,
                        `reconciliation_generation` INTEGER NOT NULL DEFAULT 0,
                        `last_refresh_order` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `sync_metadata` (`id`, `local_mutation_counter`, `reconciliation_generation`, `last_refresh_order`) VALUES (1, 0, 0, 0)"
                )
            }
        }
    }
}
