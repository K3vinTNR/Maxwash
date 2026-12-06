package org.umn.maxwash.data.sync

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.umn.maxwash.data.pickupChangeAllowed
import org.umn.maxwash.data.local.OrderEntity
import org.umn.maxwash.data.local.SyncOutboxEntity
import org.umn.maxwash.data.local.SyncState
import org.umn.maxwash.data.remote.supabaseJson

private val uppercase = Regex("[A-Z]")

internal fun SyncOutboxEntity.remotePayload(uid: String): JsonObject = remotePayload(entityType, payloadJson, uid)

internal fun SyncOutboxEntity.orderChangePayload(uid: String): JsonObject {
    val columns = when (operation) {
        "EDIT_PICKUP" -> setOf("id", "updated_at", "pickup_address", "pickup_lat", "pickup_lng",
            "pickup_starts_at", "pickup_ends_at", "pickup_notes", "clothing_notes")
        "CANCEL_ORDER" -> setOf("id", "updated_at")
        else -> error("Unexpected order change operation")
    }
    return JsonObject(remotePayload(uid).filterKeys { it in columns })
}

internal fun remotePayload(entityType: String, payload: String, uid: String): JsonObject = buildJsonObject {
    for ((key, value) in supabaseJson.parseToJsonElement(payload).jsonObject) {
        val column = when (key) {
            "name" -> if (entityType == "PROFILE") "full_name" else key
            else -> uppercase.replace(key) { "_" + it.value.lowercase() }
        }
        put(column, value)
    }
    put("user_id", JsonPrimitive(uid))
}

internal fun mergePulledOrder(
    cached: OrderEntity?,
    server: OrderEntity,
    remaining: List<SyncOutboxEntity>
): OrderEntity {
    val pending = remaining.any { !it.terminalFailure }
    val failed = remaining.any { it.terminalFailure }
    val state = when {
        pending -> SyncState.PENDING
        failed -> SyncState.FAILED
        else -> SyncState.SYNCED
    }
    val acceptsEdits = pickupChangeAllowed(server.status, server.pickedUpAt, server.sync.isDeleted, server.isLegacy)
    if (cached == null || !pending || !acceptsEdits ||
        (!cached.sync.isDeleted && cached.sync.updatedAt <= server.sync.updatedAt)) {
        return server.copy(sync = server.sync.copy(syncState = state))
    }
    return server.copy(
        pickupAddress = cached.pickupAddress, pickupLat = cached.pickupLat, pickupLng = cached.pickupLng,
        pickupStartsAt = cached.pickupStartsAt, pickupEndsAt = cached.pickupEndsAt,
        pickupNotes = cached.pickupNotes, clothingNotes = cached.clothingNotes,
        sync = cached.sync.copy(syncState = state)
    )
}
