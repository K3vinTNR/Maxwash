package org.umn.maxwash.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal object Migration2To3 : Migration(2, 3) {
    private val uuid = """lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' ||
        substr(hex(randomblob(2)), 2) || '-' || substr('89ab', 1 + abs(random() % 4), 1) ||
        substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6)))"""
    private val syncColumns = """userId TEXT NOT NULL, updatedAt INTEGER NOT NULL,
        isDeleted INTEGER NOT NULL DEFAULT 0, syncState TEXT NOT NULL DEFAULT 'PENDING'"""

    override fun migrate(db: SupportSQLiteDatabase) {
        // Snapshot the old graph before rebuilding it. Drop children first with foreign keys enabled.
        db.execSQL("CREATE TEMP TABLE old_orders AS SELECT $uuid AS uuid, * FROM orders")
        db.execSQL("CREATE UNIQUE INDEX old_orders_id ON old_orders(id)")
        for (table in listOf("receipts", "status_events", "notifications")) {
            db.execSQL("CREATE TEMP TABLE old_$table AS SELECT * FROM $table")
            db.execSQL("DROP TABLE $table")
        }
        db.execSQL("CREATE INDEX old_status_events_order ON old_status_events(orderId)")
        db.execSQL("CREATE UNIQUE INDEX old_receipts_order ON old_receipts(orderId)")
        db.execSQL("DROP TABLE orders")

        db.execSQL("ALTER TABLE customers ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE customers ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE customers ADD COLUMN syncState TEXT NOT NULL DEFAULT 'PENDING'")

        createTables(db)
        copyRows(db)
        SyncOutbox.enqueueMigratedRows(db)
        for (table in listOf("notifications", "status_events", "receipts", "orders")) {
            db.execSQL("DROP TABLE old_$table")
        }
    }

    private fun createTables(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE orders (
            id TEXT NOT NULL PRIMARY KEY, orderCode TEXT NOT NULL, serviceId TEXT NOT NULL,
            weightKg REAL NOT NULL, createdAt INTEGER NOT NULL, outletId TEXT NOT NULL,
            status TEXT NOT NULL, total INTEGER NOT NULL, estimatedCollectionAt INTEGER NOT NULL,
            pickupAddress TEXT, pickupLat REAL, pickupLng REAL, pickupStartsAt INTEGER, pickupEndsAt INTEGER,
            pickupNotes TEXT, clothingNotes TEXT, pickedUpAt INTEGER, paymentStatus TEXT NOT NULL, $syncColumns,
            FOREIGN KEY (userId) REFERENCES customers(id) ON DELETE CASCADE,
            FOREIGN KEY (outletId) REFERENCES outlets(id), FOREIGN KEY (serviceId) REFERENCES services(id)
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_orders_orderCode ON orders(orderCode)")
        for (column in listOf("userId", "outletId", "serviceId")) {
            db.execSQL("CREATE INDEX index_orders_$column ON orders($column)")
        }

        db.execSQL("""CREATE TABLE receipts (
            id TEXT NOT NULL PRIMARY KEY, orderId TEXT NOT NULL, number TEXT NOT NULL,
            orderedAt INTEGER NOT NULL, paidAt INTEGER, outletName TEXT NOT NULL, outletAddress TEXT NOT NULL,
            customerName TEXT NOT NULL, customerPhone TEXT NOT NULL, customerEmail TEXT NOT NULL, customerAddress TEXT NOT NULL,
            serviceName TEXT NOT NULL, weightKg REAL NOT NULL, pricePerKg INTEGER NOT NULL,
            fragrance TEXT NOT NULL, clothingNotes TEXT NOT NULL, subtotal INTEGER NOT NULL, detergent INTEGER NOT NULL,
            discount INTEGER NOT NULL, promoCode TEXT NOT NULL, paymentMethod TEXT NOT NULL, total INTEGER NOT NULL,
            $syncColumns, FOREIGN KEY (orderId) REFERENCES orders(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_receipts_orderId ON receipts(orderId)")
        db.execSQL("CREATE INDEX index_receipts_userId ON receipts(userId)")

        db.execSQL("""CREATE TABLE order_status_history (
            id TEXT NOT NULL PRIMARY KEY, orderId TEXT NOT NULL, previousStatus TEXT, status TEXT NOT NULL,
            occurredAt INTEGER NOT NULL, $syncColumns, FOREIGN KEY (orderId) REFERENCES orders(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX index_order_status_history_orderId ON order_status_history(orderId)")
        db.execSQL("CREATE INDEX index_order_status_history_userId ON order_status_history(userId)")

        db.execSQL("""CREATE TABLE notifications (
            id TEXT NOT NULL PRIMARY KEY, orderId TEXT NOT NULL, title TEXT NOT NULL, message TEXT NOT NULL,
            createdAt INTEGER NOT NULL, isRead INTEGER NOT NULL, statusHistoryId TEXT, $syncColumns,
            FOREIGN KEY (orderId) REFERENCES orders(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE UNIQUE INDEX index_notifications_orderId_statusHistoryId ON notifications(orderId, statusHistoryId)")
        db.execSQL("CREATE INDEX index_notifications_userId ON notifications(userId)")

        db.execSQL("""CREATE TABLE sync_outbox (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, userId TEXT NOT NULL, entityType TEXT NOT NULL,
            entityId TEXT NOT NULL, operation TEXT NOT NULL, payloadJson TEXT NOT NULL, createdAt INTEGER NOT NULL,
            retryCount INTEGER NOT NULL, lastError TEXT, FOREIGN KEY (userId) REFERENCES customers(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX index_sync_outbox_userId ON sync_outbox(userId)")
    }

    private fun copyRows(db: SupportSQLiteDatabase) {
        // The original order code remains visible. Only the existing receipt can supply old payment details.
        db.execSQL("""INSERT INTO orders (id, orderCode, serviceId, weightKg, createdAt, outletId, status, total,
            estimatedCollectionAt, pickupAddress, clothingNotes, paymentStatus, userId, updatedAt)
            SELECT o.uuid, o.id, o.serviceId, o.weightKg, o.createdAt, o.outletId, o.status, o.total,
                o.estimatedCollectionAt, nullif(r.customerAddress, ''), r.clothingNotes,
                CASE WHEN r.orderId IS NULL THEN 'UNKNOWN' WHEN r.paidAt IS NULL THEN 'UNPAID' ELSE 'PAID' END,
                o.customerId, max(o.createdAt, coalesce(
                    (SELECT max(h.occurredAt) FROM old_status_events h WHERE h.orderId = o.id), o.createdAt))
            FROM old_orders o LEFT JOIN old_receipts r ON r.orderId = o.id""")
        db.execSQL("""INSERT INTO receipts (id, orderId, number, orderedAt, paidAt, outletName, outletAddress,
            customerName, customerPhone, customerEmail, customerAddress, serviceName, weightKg, pricePerKg, fragrance,
            clothingNotes, subtotal, detergent, discount, promoCode, paymentMethod, total, userId, updatedAt)
            SELECT $uuid, o.uuid, r.number, r.orderedAt, r.paidAt, r.outletName, r.outletAddress,
                r.customerName, r.customerPhone, r.customerEmail, r.customerAddress, r.serviceName, r.weightKg,
                r.pricePerKg, r.fragrance, r.clothingNotes, r.subtotal, r.detergent, r.discount, r.promoCode,
                r.paymentMethod, r.total, o.customerId, coalesce(r.paidAt, r.orderedAt)
            FROM old_receipts r LEFT JOIN old_orders o ON o.id = r.orderId""")
        db.execSQL("""INSERT INTO order_status_history (id, orderId, status, occurredAt, userId, updatedAt)
            SELECT $uuid, o.uuid, h.status, h.occurredAt, o.customerId, h.occurredAt
            FROM old_status_events h LEFT JOIN old_orders o ON o.id = h.orderId""")
        db.execSQL("""INSERT INTO notifications (id, orderId, title, message, createdAt, isRead, userId, updatedAt)
            SELECT $uuid, o.uuid, n.title, n.message, n.createdAt, n.isRead, o.customerId, n.createdAt
            FROM old_notifications n LEFT JOIN old_orders o ON o.id = n.orderId""")
    }
}
