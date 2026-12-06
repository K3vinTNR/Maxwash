package org.umn.maxwash.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [CustomerEntity::class, OutletEntity::class, ServiceEntity::class,
        OrderEntity::class, StatusEventEntity::class, NotificationEntity::class,
        SessionEntity::class, MetadataEntity::class, FragranceEntity::class, PromotionEntity::class,
        ReceiptEntity::class, SyncOutboxEntity::class, OperatorOrderEntity::class],
    version = 6, exportSchema = true
)
abstract class MaxwashDatabase : RoomDatabase() {
    abstract fun dao(): MaxwashDao

    companion object {
        const val NAME = "maxwash.db"
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // No historic payment method or paid state can be inferred from a laundry status.
                db.execSQL("""CREATE TABLE IF NOT EXISTS `receipts` (
                    `orderId` TEXT NOT NULL, `number` TEXT NOT NULL, `orderedAt` INTEGER NOT NULL, `paidAt` INTEGER,
                    `outletName` TEXT NOT NULL, `outletAddress` TEXT NOT NULL,
                    `customerName` TEXT NOT NULL, `customerPhone` TEXT NOT NULL, `customerEmail` TEXT NOT NULL, `customerAddress` TEXT NOT NULL,
                    `serviceName` TEXT NOT NULL, `weightKg` REAL NOT NULL, `pricePerKg` INTEGER NOT NULL,
                    `fragrance` TEXT NOT NULL, `clothingNotes` TEXT NOT NULL,
                    `subtotal` INTEGER NOT NULL, `detergent` INTEGER NOT NULL, `discount` INTEGER NOT NULL, `promoCode` TEXT NOT NULL,
                    `paymentMethod` TEXT NOT NULL, `total` INTEGER NOT NULL,
                    PRIMARY KEY(`orderId`), FOREIGN KEY(`orderId`) REFERENCES `orders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )""".trimIndent())
            }
        }
        val MIGRATION_2_3: Migration = Migration2To3
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE customers ADD COLUMN authBacked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("DROP INDEX index_customers_email")
                db.execSQL("DROP INDEX index_customers_phone")
                db.execSQL("CREATE INDEX index_customers_email ON customers(email)")
                db.execSQL("CREATE INDEX index_customers_phone ON customers(phone)")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("outlets", "services", "fragrances", "promotions")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN isActive INTEGER NOT NULL DEFAULT 1")
                }
                db.execSQL("ALTER TABLE orders ADD COLUMN isLegacy INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE notifications ADD COLUMN type TEXT")
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN terminalFailure INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE customers ADD COLUMN role TEXT NOT NULL DEFAULT 'CUSTOMER'")
                db.execSQL("""CREATE TABLE `operator_orders` (
                    `operatorId` TEXT NOT NULL, `id` TEXT NOT NULL, `orderCode` TEXT NOT NULL,
                    `serviceId` TEXT NOT NULL, `outletId` TEXT NOT NULL, `status` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL, `pickupStartsAt` INTEGER, `pickupEndsAt` INTEGER, `pickedUpAt` INTEGER,
                    `isCancelled` INTEGER NOT NULL, `syncVersion` INTEGER NOT NULL, PRIMARY KEY(`operatorId`, `id`),
                    FOREIGN KEY(`operatorId`) REFERENCES `customers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)
                """.trimIndent())
            }
        }
        @Volatile private var instance: MaxwashDatabase? = null

        fun getInstance(context: Context): MaxwashDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, MaxwashDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .build().also { instance = it }
        }
    }
}
