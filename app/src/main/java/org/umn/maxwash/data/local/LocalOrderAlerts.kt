package org.umn.maxwash.data.local

import org.umn.maxwash.data.AccountRole

internal class LocalOrderAlerts(private val local: MaxwashLocalDataSource) {
    private val dao = local.dao

    fun observeChanges() = local.observeAlertChanges()

    suspend fun enqueue(notice: NotificationEntity) {
        if (!notice.isRead && !notice.sync.isDeleted && notice.type in DeliverableTypes) {
            dao.saveMetadata(MetadataEntity(key(notice.id), "1"))
        }
    }

    suspend fun deliver(
        accountChanged: (String?, Boolean) -> Unit,
        post: (NotificationEntity) -> Unit
    ) = local.transaction {
        val account = dao.session()?.customerId?.let { dao.customer(it) }
        val enabled = account?.role == AccountRole.CUSTOMER && account.notificationEnabled
        accountChanged(account?.id, enabled)
        if (account == null) return@transaction
        for (notice in dao.pendingOrderAlerts(account.id)) {
            if (enabled && !notice.isRead && !notice.sync.isDeleted) {
                post(notice)
            }
            dao.deleteMetadata(key(notice.id))
        }
    }

    private fun key(id: String) = "system-order-alert:$id"

    private companion object {
        val DeliverableTypes = setOf("ORDER_CREATED", "STATUS_CHANGED")
    }
}
