package org.umn.maxwash

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.umn.maxwash.ui.components.syncNotice
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.local.OrderEntity
import org.umn.maxwash.data.local.SyncMetadata
import org.umn.maxwash.data.local.SyncOutboxEntity
import org.umn.maxwash.data.local.SyncState
import org.umn.maxwash.data.sync.mergePulledOrder
import org.umn.maxwash.data.sync.orderChangePayload
import org.umn.maxwash.data.sync.remotePayload

class SyncRulesTest {
    private val order = OrderEntity("order", "MW-BASE", "SVC-001", 2.0, 1000, "OUT-001",
        "RECEIVED", 14000, 1200, pickupAddress = "Jalan Awal", paymentStatus = "PAID", sync = SyncMetadata("owner", 1000))
    private val edit = SyncOutboxEntity(userId = "owner", entityType = "ORDER", entityId = "order",
        operation = "EDIT_PICKUP", payloadJson = "{}", createdAt = 1100)

    @Test fun indicatorIsQuietOnlineAndConfirmsOnlyChangesMadeOffline() {
        val online = listOf(SyncStage.PENDING, SyncStage.SYNCING, SyncStage.SYNCED)
        online.forEach { assertNull(syncNotice(SyncStatus(it, pending = 1), offlineChanges = 0)) }
        assertEquals("Offline", syncNotice(SyncStatus(SyncStage.OFFLINE), 0)?.label)
        assertTrue(syncNotice(SyncStatus(SyncStage.OFFLINE, pending = 2), 2)!!.detail!!.startsWith("2 perubahan"))
        assertEquals(listOf("Online kembali", "Online kembali", "Online · Tersinkron"),
            online.map { syncNotice(SyncStatus(it), offlineChanges = 1)?.label })
        assertEquals("Pembaruan gagal", syncNotice(SyncStatus(SyncStage.FAILED, detail = "Ditolak"), 0)?.label)
    }

    @Test fun pullKeepsNewerPendingPickupAndUpdatesServerFields() {
        val cached = order.copy(pickupAddress = "Jalan Baru", sync = order.sync.copy(updatedAt = 1100))
        val server = order.copy(orderCode = "MW-SERVER")
        val merged = mergePulledOrder(cached, server, listOf(edit))
        assertEquals("Jalan Baru", merged.pickupAddress)
        assertEquals("MW-SERVER", merged.orderCode)
        assertEquals(SyncState.PENDING, merged.sync.syncState)
    }

    @Test fun equalTimestampUsesTheServerAddress() {
        val cached = order.copy(pickupAddress = "Jalan Lokal")
        val merged = mergePulledOrder(cached, order, listOf(edit))
        assertEquals("Jalan Awal", merged.pickupAddress)
    }

    @Test fun rejectedCancellationRestoresThePickedUpServerOrderAndSignalsFailure() {
        val rejected = order.copy(sync = order.sync.copy(updatedAt = 1100, isDeleted = true))
        val server = order.copy(status = "PROCESSING", pickedUpAt = 1001)
        val merged = mergePulledOrder(rejected, server, listOf(edit.copy(terminalFailure = true)))
        assertEquals("PROCESSING", merged.status)
        assertFalse(merged.sync.isDeleted)
        assertEquals(SyncState.FAILED, merged.sync.syncState)
    }

    @Test fun acceptedServerTombstoneWinsOverPendingPickupEdit() {
        val cached = order.copy(pickupAddress = "Jalan Lokal", sync = order.sync.copy(updatedAt = 1100))
        val merged = mergePulledOrder(cached, order.copy(sync = order.sync.copy(isDeleted = true)), listOf(edit))
        assertTrue(merged.sync.isDeleted)
        assertEquals(order.pickupAddress, merged.pickupAddress)
    }

    @Test fun pendingCancellationStaysVisibleEvenWhenCheckoutAcknowledgementIsNewer() {
        val cached = order.copy(sync = order.sync.copy(updatedAt = 1100, isDeleted = true))
        val server = order.copy(sync = order.sync.copy(updatedAt = 1200))
        val merged = mergePulledOrder(cached, server, listOf(edit.copy(operation = "CANCEL_ORDER")))
        assertTrue(merged.sync.isDeleted)
        assertEquals(SyncState.PENDING, merged.sync.syncState)
    }

    @Test fun orderChangePayloadsOnlySendFieldsAllowedByTheOperation() {
        val entry = edit.copy(payloadJson = """{"id":"order","updatedAt":1100,"pickupAddress":"Jalan Baru",
            "pickupLat":null,"pickupLng":null,"status":"RECEIVED","paymentStatus":"PAID"}""")
        assertEquals(setOf("id", "updated_at", "pickup_address", "pickup_lat", "pickup_lng"), entry.orderChangePayload("owner").keys)
        assertEquals(setOf("id", "updated_at"), entry.copy(operation = "CANCEL_ORDER").orderChangePayload("owner").keys)
    }

    @Test fun payloadUsesTheAuthenticatedUidAndDatabaseColumnNames() {
        val profile = edit.copy(entityType = "PROFILE",
            payloadJson = """{"id":"old","userId":"old","name":"Sari","notificationEnabled":true,"updatedAt":1100}""")
        val payload = profile.remotePayload("owner")
        assertEquals("owner", payload["user_id"]?.jsonPrimitive?.content)
        assertEquals("Sari", payload["full_name"]?.jsonPrimitive?.content)
        assertEquals("true", payload["notification_enabled"]?.jsonPrimitive?.content)
        assertEquals("1100", payload["updated_at"]?.jsonPrimitive?.content)
        assertFalse(payload.containsKey("userId"))
    }
}
