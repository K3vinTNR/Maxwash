package org.umn.maxwash.data.local

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.OperatorOrder
import org.umn.maxwash.data.OperatorQueue
import org.umn.maxwash.data.OperatorSummary
import org.umn.maxwash.data.auth.SupabaseAuthRepository
import org.umn.maxwash.data.remote.OperatorOrderDto
import org.umn.maxwash.data.remote.SupabaseFailure
import org.umn.maxwash.data.remote.supabaseJson

internal const val OperatorOrdersTable = "operator_orders"
internal fun syncCursorKey(uid: String, table: String) = "sync-cursor:$uid:$table"

internal class OperatorOrderStore(private val local: MaxwashLocalDataSource) {
    private val dao get() = local.dao

    fun observe(uid: String) = local.observeOperatorChanges().map {
        local.transaction {
            if (!isActiveOperator(uid)) OperatorQueue() else OperatorQueue(
                orders = dao.operatorOrders(uid).map { it.toModel() },
                hasSnapshot = dao.metadata(loadedKey(uid)) != null,
                summary = dao.metadata(summaryKey(uid))?.let { supabaseJson.decodeFromString<OperatorSummary>(it) }
            )
        }
    }.distinctUntilChanged()

    suspend fun order(uid: String, id: String): OperatorOrder = local.transaction {
        requireActive(uid)
        requireNotNull(dao.operatorOrder(uid, id)) { "Pesanan tidak tersedia di daftar Operator." }.toModel()
    }

    suspend fun save(uid: String, rows: List<OperatorOrderDto>) = local.transaction {
        requireActive(uid)
        val changed = rows.filter { remote ->
            val saved = dao.operatorOrder(uid, remote.id)
            saved == null || remote.syncVersion > saved.syncVersion
        }
        dao.saveOperatorOrders(changed.map {
            OperatorOrderEntity(uid, it.id, it.orderCode, it.serviceId, it.outletId, it.status, it.createdAt,
                it.pickupStartsAt, it.pickupEndsAt, it.pickedUpAt, it.isCancelled, it.syncVersion)
        })
    }

    suspend fun markLoaded(uid: String) = local.transaction {
        requireActive(uid)
        if (dao.metadata(loadedKey(uid)) == null) dao.saveMetadata(MetadataEntity(loadedKey(uid), "1"))
    }

    suspend fun saveSummary(uid: String, summary: OperatorSummary) = local.transaction {
        requireActive(uid)
        val key = summaryKey(uid)
        val value = supabaseJson.encodeToString(summary)
        if (dao.metadata(key) != value) dao.saveMetadata(MetadataEntity(key, value))
    }

    suspend fun clear(uid: String) = local.transaction {
        dao.deleteOperatorOrders(uid)
        dao.deleteMetadata(loadedKey(uid))
        dao.deleteMetadata(summaryKey(uid))
        dao.deleteMetadata(syncCursorKey(uid, OperatorOrdersTable))
    }

    suspend fun revokeAccess(uid: String) = local.transaction {
        if (dao.session()?.customerId == uid) {
            dao.customer(uid)?.takeIf { it.role == AccountRole.OPERATOR }?.let {
                dao.updateCustomer(it.copy(role = AccountRole.CUSTOMER))
            }
        }
        clear(uid)
    }

    private suspend fun isActiveOperator(uid: String): Boolean = dao.session()?.customerId == uid &&
        dao.customer(uid)?.let { it.authBacked && it.role == AccountRole.OPERATOR } == true

    private suspend fun requireActive(uid: String) {
        if (!isActiveOperator(uid)) {
            throw SupabaseFailure("Sesi Operator sudah berubah.", reason = SupabaseAuthRepository.SESSION_ENDED)
        }
    }

    private fun loadedKey(uid: String) = "operator-orders-loaded:$uid"
    private fun summaryKey(uid: String) = "operator-summary:$uid"
}

private fun OperatorOrderEntity.toModel() = OperatorOrder(id, orderCode, serviceId, outletId,
    LaundryStatus.valueOf(status), createdAt, pickupStartsAt, pickupEndsAt, pickedUpAt, isCancelled)
