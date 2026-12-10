package org.umn.maxwash.data.sync

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.auth.AccountSession
import org.umn.maxwash.data.auth.SupabaseAuthRepository
import org.umn.maxwash.data.local.RemoteParentPending
import org.umn.maxwash.data.local.OperatorOrdersTable
import org.umn.maxwash.data.local.RoomSyncStore
import org.umn.maxwash.data.local.SyncOutboxEntity
import org.umn.maxwash.data.remote.*
import java.util.Locale
import java.util.UUID

internal enum class PassResult { COMPLETE, RETRY }

internal class SyncEngine(
    private val local: RoomSyncStore,
    private val remote: SupabaseRemoteDataSource,
    private val auth: SupabaseAuthRepository
) {
    suspend fun sync(uid: String): PassResult {
        try {
            // A persisted work request must prove it still belongs to the signed-in account.
            auth.sessionForRequest(uid)
            repeat(100) {
                val entry = local.next(uid)
                if (entry == null) {
                    pull(uid)
                    local.completed(uid)
                    return PassResult.COMPLETE
                }
                try {
                    push(uid, entry)
                } catch (failure: SupabaseFailure) {
                    if (failure.reason == SupabaseAuthRepository.SESSION_ENDED) return PassResult.COMPLETE
                    if (failure.code == "PGRST202") {
                        local.reportFailure(uid, "Skema Supabase belum lengkap. Terapkan migrasi backend MAXWASH.")
                        return PassResult.RETRY
                    }
                    local.failed(entry, failure.message.orEmpty(), terminal = !failure.retryable)
                    if (failure.retryable) return PassResult.RETRY
                } catch (_: IllegalArgumentException) {
                    local.failed(entry, "Antrean perubahan tidak dapat dibaca.", terminal = true)
                } catch (_: IllegalStateException) {
                    local.failed(entry, "Data pendukung perubahan lokal tidak lengkap.", terminal = true)
                }
            }
            pull(uid)
            local.completed(uid)
            return if (local.next(uid) != null) PassResult.RETRY else PassResult.COMPLETE
        } catch (failure: SupabaseFailure) {
            if (failure.reason == SupabaseAuthRepository.SESSION_ENDED) return PassResult.COMPLETE
            if (failure.reason == "OPERATOR_REQUIRED") local.operatorOrders.revokeAccess(uid)
            local.reportFailure(uid, failure.message.orEmpty())
            return PassResult.RETRY
        } catch (_: RemoteParentPending) {
            // A parent may have arrived on the server after its page was fetched.
            return PassResult.RETRY
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            local.reportFailure(uid, "Sinkronisasi belum selesai. Aplikasi akan mencoba lagi.")
            return PassResult.RETRY
        }
    }

    private suspend fun push(uid: String, entry: SyncOutboxEntity) {
        when (entry.entityType) {
            "ORDER" -> {
                if (entry.operation == "UPSERT") {
                    val upload = local.prepareOrder(uid, entry)
                    val result = sendOrder(uid, upload.payload, upload.archive)
                    local.orderAccepted(uid, entry, result, upload)
                } else {
                    val operation = OrderMutation.valueOf(entry.operation)
                    val result = authorized(uid) { remote.mutateOrder(it, operation, entry.orderChangePayload(uid)) }
                    local.orderAccepted(uid, entry, result, null)
                }
            }
            "PROFILE" -> {
                val result = authorized(uid) { remote.updateProfile(it, entry.remotePayload(uid)) }
                local.profileAccepted(uid, entry, result)
            }
            "NOTIFICATION" -> {
                val result = authorized(uid) { remote.markNotificationRead(it, entry.remotePayload(uid)) }
                local.notificationAccepted(uid, entry, result)
            }
            else -> error("Unexpected outbox entity")
        }
    }

    private suspend fun sendOrder(uid: String, original: JsonObject, archive: Boolean): OrderDto {
        var body = original
        repeat(4) { attempt ->
            try {
                return authorized(uid) { session ->
                    if (archive) remote.importLegacy(session, body)
                    else remote.mutateOrder(session, OrderMutation.CHECKOUT, body)
                }
            } catch (failure: SupabaseFailure) {
                if (failure.reason != "ORDER_CODE_TAKEN" || attempt == 3) throw failure
                val replacement = "MW-" + UUID.randomUUID().toString().replace("-", "").take(12).uppercase(Locale.ROOT)
                val currentOrder = body.getValue("order").jsonObject
                body = JsonObject(body + ("order" to JsonObject(currentOrder + ("order_code" to JsonPrimitive(replacement)))))
            }
        }
        error("Order retry limit was not enforced")
    }

    private suspend fun pull(uid: String) {
        pullPages(uid, "outlets", remote::outlets, OutletDto::syncVersion, local::saveOutlets)
        pullPages(uid, "services", remote::services, ServiceDto::syncVersion, local::saveServices)
        pullPages(uid, "fragrances", remote::fragrances, FragranceDto::syncVersion, local::saveFragrances)
        pullPages(uid, "promotions", remote::promotions, PromotionDto::syncVersion, local::savePromotions)
        val profile = authorized(uid, remote::profile)
        local.page(uid, "profiles", profile.syncVersion) { local.saveProfile(uid, profile) }
        if (profile.role == AccountRole.OPERATOR) {
            pullPages(uid, OperatorOrdersTable, remote::operatorOrders, OperatorOrderDto::syncVersion) {
                local.operatorOrders.save(uid, it)
            }
            local.operatorOrders.markLoaded(uid)
            local.operatorOrders.saveSummary(uid, authorized(uid, remote::operatorSummary))
            return
        }
        pullPages(uid, "orders", remote::orders, OrderDto::syncVersion) { local.saveOrders(uid, it) }
        pullPages(uid, "order_status_history", remote::history, StatusHistoryDto::syncVersion) { local.saveHistory(uid, it) }
        pullPages(uid, "receipts", remote::receipts, ReceiptDto::syncVersion) { local.saveReceipts(uid, it) }
        pullPages(uid, "notifications", remote::notifications, NotificationDto::syncVersion) { local.saveNotifications(uid, it) }
    }

    private suspend fun <T> pullPages(
        uid: String, table: String, fetch: suspend (AccountSession, Long) -> List<T>,
        version: (T) -> Long, save: suspend (List<T>) -> Unit
    ) {
        var after = local.cursor(uid, table)
        do {
            val items = authorized(uid) { fetch(it, after) }
            if (items.isEmpty()) return
            val next = items.maxOf(version)
            check(next > after)
            local.page(uid, table, next) { save(items) }
            after = next
        } while (items.size == 100)
    }

    private suspend fun <T> authorized(uid: String, call: suspend (AccountSession) -> T): T =
        auth.withAuthorizedSession(uid, call)
}
