package org.umn.maxwash.data.local

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject

internal enum class SyncEntity(val table: String, val columns: String, val initialOperation: String) {
    PROFILE("customers", "id, id AS userId, name, phone, email, address, fragrance, notes, notificationEnabled, outletId, updatedAt, isDeleted", "UPSERT"),
    ORDER("orders", """id, userId, orderCode, serviceId, weightKg, createdAt, outletId, status, total,
        estimatedCollectionAt, pickupAddress, pickupLat, pickupLng, pickupStartsAt, pickupEndsAt,
        pickupNotes, clothingNotes, pickedUpAt, paymentStatus, updatedAt, isDeleted""", "UPSERT"),
    STATUS_HISTORY("order_status_history", "id, userId, orderId, previousStatus, status, occurredAt, updatedAt, isDeleted", "INSERT"),
    RECEIPT("receipts", """id, userId, orderId, number, orderedAt, paidAt, outletName, outletAddress,
        customerName, customerPhone, customerEmail, customerAddress, serviceName, weightKg,
        pricePerKg, fragrance, clothingNotes, subtotal, detergent, discount, promoCode,
        paymentMethod, total, updatedAt, isDeleted""", "INSERT"),
    NOTIFICATION(
        "notifications", "id, userId, orderId, title, message, createdAt, isRead, statusHistoryId, updatedAt, isDeleted", "INSERT"
    )
}

/** Stores a snapshot of the persisted row in the same transaction as the mutation. */
internal object SyncOutbox {
    private val booleanColumns = setOf("isDeleted", "isRead", "notificationEnabled")

    fun enqueue(db: SupportSQLiteDatabase, entity: SyncEntity, id: String, operation: String = entity.initialOperation) {
        db.query("SELECT ${entity.columns} FROM ${entity.table} WHERE id = ?", arrayOf(id)).use { row ->
            check(row.moveToFirst()) { "Cannot enqueue a missing ${entity.table} row" }
            insert(db, entity, operation, payload(row))
        }
    }

    fun snapshot(db: SupportSQLiteDatabase, entity: SyncEntity, id: String): String =
        db.query("SELECT ${entity.columns} FROM ${entity.table} WHERE id = ?", arrayOf(id)).use { row ->
            check(row.moveToFirst()) { "Missing ${entity.table} row" }
            payload(row).toString()
        }

    fun enqueueMigratedRows(db: SupportSQLiteDatabase) {
        for (entity in SyncEntity.entries) {
            db.query("SELECT ${entity.columns} FROM ${entity.table} ORDER BY updatedAt, id").use { rows ->
                while (rows.moveToNext()) insert(db, entity, entity.initialOperation, payload(rows))
            }
        }
    }

    private fun payload(row: Cursor): JSONObject {
        val payload = JSONObject()
        for (index in 0 until row.columnCount) {
            val name = row.getColumnName(index)
            val value = when {
                row.isNull(index) -> JSONObject.NULL
                name in booleanColumns -> row.getInt(index) != 0
                row.getType(index) == Cursor.FIELD_TYPE_INTEGER -> row.getLong(index)
                row.getType(index) == Cursor.FIELD_TYPE_FLOAT -> row.getDouble(index)
                else -> row.getString(index)
            }
            payload.put(name, value)
        }
        return payload
    }

    private fun insert(db: SupportSQLiteDatabase, entity: SyncEntity, operation: String, payload: JSONObject) {
        db.execSQL(
            """INSERT INTO sync_outbox (userId, entityType, entityId, operation, payloadJson, createdAt, retryCount)
                VALUES (?, ?, ?, ?, ?, ?, 0)""",
            arrayOf(payload.getString("userId"), entity.name, payload.getString("id"), operation,
                payload.toString(), payload.getLong("updatedAt"))
        )
    }
}
