package org.umn.maxwash.data.local

import androidx.room.withTransaction

internal class MaxwashLocalDataSource(private val database: MaxwashDatabase) {
    val dao = database.dao()

    fun observeChanges() = database.invalidationTracker.createFlow(
        "customers", "orders", "order_status_history", "notifications", "outlets", "services",
        "app_session", "fragrances", "promotions", "receipts", "metadata", "sync_outbox"
    )

    fun observeQueue() = database.invalidationTracker.createFlow("sync_outbox", "metadata")

    fun observeAlertChanges() = database.invalidationTracker.createFlow("app_session", "customers", "notifications", "metadata")

    fun observeOperatorChanges() = database.invalidationTracker.createFlow("app_session", "customers", "operator_orders", "metadata")

    suspend fun <T> transaction(block: suspend () -> T): T = database.withTransaction(block)

    fun enqueue(entity: SyncEntity, id: String, operation: String = entity.initialOperation) {
        val db = database.openHelper.writableDatabase
        check(db.inTransaction()) { "Outbox writes must be part of a Room transaction" }
        SyncOutbox.enqueue(db, entity, id, operation)
    }

    fun snapshot(entity: SyncEntity, id: String): String =
        SyncOutbox.snapshot(database.openHelper.writableDatabase, entity, id)
}
