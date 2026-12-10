package org.umn.maxwash.data.local

import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.umn.maxwash.data.remote.*
import org.umn.maxwash.data.sync.mergePulledOrder
import org.umn.maxwash.data.sync.remotePayload
import org.umn.maxwash.data.AccountRole

internal data class QueueProgress(val pending: Int = 0, val failure: String? = null, val lastSyncAt: Long? = null)

internal data class OrderUpload(
    val payload: JsonObject,
    val archive: Boolean,
    val history: List<StatusEventEntity>,
    val receipt: ReceiptEntity?,
    val notifications: List<NotificationEntity>
)

internal class RemoteParentPending : Exception()

internal class RoomSyncStore(private val local: MaxwashLocalDataSource) {
    private val dao get() = local.dao
    private val orderAlerts = LocalOrderAlerts(local)
    val operatorOrders = OperatorOrderStore(local)

    suspend fun account(uid: String) = dao.customer(uid)

    fun observe(uid: String) = local.observeQueue().map {
        local.transaction {
            val queue = dao.activeQueue(uid, dao.linkedLegacyAccounts(uid))
            QueueProgress(
                pending = queue.count { !it.terminalFailure },
                failure = queue.lastOrNull { it.terminalFailure }?.lastError ?: dao.metadata(errorKey(uid)),
                lastSyncAt = dao.metadata("sync-last:$uid")?.toLongOrNull()
            )
        }
    }

    suspend fun next(uid: String) = local.transaction { dao.nextAction(uid, dao.linkedLegacyAccounts(uid)) }

    suspend fun prepareOrder(uid: String, entry: SyncOutboxEntity): OrderUpload = local.transaction {
        check(entry.userId == uid || entry.userId in dao.linkedLegacyAccounts(uid))
        val graph = checkNotNull(dao.orderWithDetails(entry.entityId))
        check(graph.order.sync.userId == entry.userId)
        val receipt = graph.receipts.singleOrNull()
        val archive = entry.userId != uid || graph.order.isLegacy || receipt == null ||
            graph.order.pickupAddress.isNullOrBlank() || graph.order.pickupStartsAt == null

        fun snapshot(entity: SyncEntity, id: String) = remotePayload(entity.name, local.snapshot(entity, id), uid)

        if (archive) {
            OrderUpload(buildJsonObject {
                put("order", snapshot(SyncEntity.ORDER, graph.order.id))
                put("receipt", receipt?.let { snapshot(SyncEntity.RECEIPT, it.id) } ?: JsonNull)
                put("history", JsonArray(graph.history.map { snapshot(SyncEntity.STATUS_HISTORY, it.id) }))
                put("notifications", JsonArray(graph.notifications.map { snapshot(SyncEntity.NOTIFICATION, it.id) }))
            }, true, graph.history, receipt, graph.notifications)
        } else {
            val initial = graph.history.single { it.status == "RECEIVED" }
            val notice = graph.notifications.single { it.statusHistoryId == initial.id }
            OrderUpload(buildJsonObject {
                put("order", entry.remotePayload(uid))
                put("receipt", snapshot(SyncEntity.RECEIPT, requireNotNull(receipt).id))
                put("initial_history_id", initial.id)
                put("initial_notification_id", notice.id)
            }, false, listOf(initial), receipt, listOf(notice))
        }
    }

    suspend fun orderAccepted(uid: String, entry: SyncOutboxEntity, response: OrderDto, upload: OrderUpload?) =
        local.transaction {
            check(response.userId == uid && response.id == entry.entityId)
            val existing = checkNotNull(dao.orderRow(response.id))
            check(existing.sync.userId == entry.userId)
            dao.deleteOutbox(listOf(entry.id))
            if (upload == null) {
                val resolved = dao.rejectedOrderChanges(uid).filter { it.entityId == entry.entityId && it.id < entry.id }
                if (resolved.isNotEmpty()) dao.deleteOutbox(resolved.map { it.id })
            }
            val remaining = dao.entityQueue(uid, "ORDER", response.id)
            dao.saveOrders(listOf(mergePulledOrder(existing, response.toEntity(), remaining)))

            if (upload != null) {
                dao.saveHistory(upload.history.map { it.copy(sync = it.sync.copy(userId = uid, syncState = SyncState.SYNCED)) })
                for (event in upload.history) removeInserts(entry.userId, "STATUS_HISTORY", event.id)
                upload.receipt?.let { receipt ->
                    dao.saveReceipts(listOf(receipt.copy(sync = receipt.sync.copy(userId = uid, syncState = SyncState.SYNCED))))
                    removeInserts(entry.userId, "RECEIPT", receipt.id)
                }
                for (old in upload.notifications) {
                    val current = checkNotNull(dao.notificationRow(old.id))
                    val noticeQueue = dao.entityQueue(entry.userId, "NOTIFICATION", old.id)
                    val needsRead = current.isRead && (noticeQueue.any { it.operation == "MARK_READ" } ||
                        (!upload.archive && current.isRead) || (upload.archive && !old.isRead))
                    dao.saveNotifications(listOf(current.copy(
                        sync = current.sync.copy(userId = uid, syncState = if (needsRead) SyncState.PENDING else SyncState.SYNCED),
                        type = if (upload.archive) "LEGACY" else "ORDER_CREATED"
                    )))
                    if (entry.userId != uid) {
                        dao.deleteOutbox(noticeQueue.map { it.id })
                        if (needsRead) local.enqueue(SyncEntity.NOTIFICATION, old.id, "MARK_READ")
                    } else {
                        removeInserts(uid, "NOTIFICATION", old.id)
                        if (needsRead && noticeQueue.none { it.operation == "MARK_READ" }) {
                            local.enqueue(SyncEntity.NOTIFICATION, old.id, "MARK_READ")
                        }
                    }
                }
                if (entry.userId != uid) {
                    dao.deleteOutbox(dao.entityQueue(entry.userId, "ORDER", response.id).map { it.id })
                }
            }
        }

    private suspend fun removeInserts(owner: String, kind: String, id: String) {
        dao.deleteOutbox(dao.entityQueue(owner, kind, id).filter { it.operation == "INSERT" }.map { it.id })
    }

    suspend fun profileAccepted(uid: String, entry: SyncOutboxEntity, response: ProfileDto) = local.transaction {
        check(response.id == uid && entry.userId == uid)
        dao.deleteOutbox(listOf(entry.id))
        saveProfile(uid, response)
    }

    suspend fun notificationAccepted(uid: String, entry: SyncOutboxEntity, response: NotificationDto) = local.transaction {
        check(response.userId == uid && response.id == entry.entityId)
        dao.deleteOutbox(listOf(entry.id))
        saveNotifications(uid, listOf(response))
    }

    suspend fun failed(entry: SyncOutboxEntity, message: String, terminal: Boolean) = local.transaction {
        dao.updateOutbox(entry.copy(lastError = message, retryCount = entry.retryCount + 1, terminalFailure = terminal))
        if (terminal && entry.entityType == "ORDER") {
            dao.orderRow(entry.entityId)?.takeIf { it.sync.userId == entry.userId }?.let { order ->
                dao.saveOrders(listOf(order.copy(sync = order.sync.copy(syncState = SyncState.FAILED))))
                dao.deleteMetadata(syncCursorKey(entry.userId, "orders"))
            }
        }
    }

    suspend fun cursor(uid: String, table: String): Long = dao.metadata(syncCursorKey(uid, table))?.toLongOrNull() ?: 0

    suspend fun page(uid: String, table: String, maxVersion: Long, apply: suspend () -> Unit) = local.transaction {
        apply()
        if (maxVersion > cursor(uid, table)) dao.saveMetadata(MetadataEntity(syncCursorKey(uid, table), maxVersion.toString()))
    }

    suspend fun saveOutlets(items: List<OutletDto>) = dao.saveOutlets(items.map { it.toEntity().withCurrentCatalogDetails() })
    suspend fun saveServices(items: List<ServiceDto>) = dao.saveServices(items.map { it.toEntity() })
    suspend fun saveFragrances(items: List<FragranceDto>) = dao.saveFragrances(items.map { it.toEntity() })
    suspend fun savePromotions(items: List<PromotionDto>) = dao.savePromotions(items.map { it.toEntity() })

    suspend fun saveProfile(uid: String, remote: ProfileDto) {
        check(remote.id == uid)
        val cached = dao.customer(uid)?.takeIf { it.authBacked } ?: throw RemoteParentPending()
        val remaining = dao.entityQueue(uid, "PROFILE", uid)
        val pending = remaining.any { !it.terminalFailure }
        if (cached.role == AccountRole.OPERATOR && remote.role != AccountRole.OPERATOR) operatorOrders.clear(uid)
        if (pending && cached.updatedAt > remote.updatedAt) {
            if (cached.role != remote.role) dao.updateCustomer(cached.copy(role = remote.role))
            return
        }
        val outlet = remote.outletId?.takeIf { dao.hasOutlet(it) }
        dao.updateCustomer(cached.copy(
            name = remote.fullName.ifBlank { cached.name }, phone = remote.phone, email = remote.email,
            address = remote.address, fragrance = remote.fragrance, notes = remote.notes,
            notificationEnabled = remote.notificationEnabled, outletId = outlet, updatedAt = remote.updatedAt,
            role = remote.role,
            syncState = when {
                pending -> SyncState.PENDING
                remaining.isNotEmpty() -> SyncState.FAILED
                else -> SyncState.SYNCED
            }
        ))
    }

    suspend fun saveOrders(uid: String, items: List<OrderDto>) {
        for (remote in items) {
            check(remote.userId == uid)
            if (!dao.hasService(remote.serviceId) || !dao.hasOutlet(remote.outletId)) throw RemoteParentPending()
            val localOrder = dao.orderRow(remote.id)
            if (localOrder != null && localOrder.sync.userId != uid) continue
            val result = mergePulledOrder(localOrder, remote.toEntity(), dao.entityQueue(uid, "ORDER", remote.id))
            dao.saveOrders(listOf(result))
        }
    }

    suspend fun saveHistory(uid: String, items: List<StatusHistoryDto>) {
        items.forEach { checkOwner(uid, it.userId, it.orderId) }
        dao.saveHistory(items.map { it.toEntity() })
    }

    suspend fun saveReceipts(uid: String, items: List<ReceiptDto>) {
        for (remote in items) {
            checkOwner(uid, remote.userId, remote.orderId)
            val stored = dao.receiptRow(remote.orderId)
            val remoteEntity = remote.toEntity()
            val receipt = if (stored?.id == remote.id) stored.copy(sync = remoteEntity.sync) else remoteEntity
            dao.saveReceipts(listOf(receipt))
        }
    }

    suspend fun saveNotifications(uid: String, items: List<NotificationDto>) {
        for (remote in items) {
            checkOwner(uid, remote.userId, remote.orderId)
            val old = dao.notificationRow(remote.id)
            val pending = dao.entityQueue(uid, "NOTIFICATION", remote.id).any { !it.terminalFailure && it.operation == "MARK_READ" }
            val item = remote.toEntity()
            val merged = item.copy(
                isRead = item.isRead || (old?.isRead == true && pending),
                sync = item.sync.copy(syncState = if (pending) SyncState.PENDING else SyncState.SYNCED)
            )
            dao.saveNotifications(listOf(merged))
            if (old == null) orderAlerts.enqueue(merged)
        }
    }

    private suspend fun checkOwner(uid: String, rowOwner: String, orderId: String) {
        check(rowOwner == uid)
        if (dao.orderRow(orderId)?.sync?.userId != uid) throw RemoteParentPending()
    }

    suspend fun completed(uid: String) = local.transaction {
        dao.saveMetadata(MetadataEntity("sync-last:$uid", System.currentTimeMillis().toString()))
        dao.deleteMetadata(errorKey(uid))
    }

    suspend fun reportFailure(uid: String, message: String) = dao.saveMetadata(MetadataEntity(errorKey(uid), message))

    private fun errorKey(uid: String) = "sync-error:$uid"
}
