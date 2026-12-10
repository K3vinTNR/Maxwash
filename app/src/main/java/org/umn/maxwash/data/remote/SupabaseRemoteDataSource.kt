package org.umn.maxwash.data.remote

import io.ktor.http.HttpMethod
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import org.umn.maxwash.data.auth.AccountSession
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.OperatorOrderDetails
import org.umn.maxwash.data.OperatorSummary

@Serializable
private data class MutationRequest(
    @SerialName("p_operation") val operation: String,
    @SerialName("p_payload") val payload: JsonObject
)

@Serializable
private data class ArchiveRequest(@SerialName("p_payload") val payload: JsonObject)

@Serializable
private data class OperatorPageRequest(@SerialName("p_after_version") val afterVersion: Long)

@Serializable
private data class AdvanceOrderRequest(
    @SerialName("p_order_id") val id: String,
    @SerialName("p_expected_status") val expectedStatus: String
)

internal enum class OrderMutation { CHECKOUT, EDIT_PICKUP, CANCEL_ORDER }

internal class SupabaseRemoteDataSource(private val http: SupabaseHttp) {
    suspend fun profile(session: AccountSession): ProfileDto =
        http.read<List<ProfileDto>>(http.tablePath("profiles"), token = session.accessToken,
            query = mapOf("id" to "eq.${session.userId}", "limit" to "1"))
            .singleOrNull { it.id == session.userId }
            ?: throw SupabaseFailure("Profil akun Supabase belum tersedia. Periksa skema lalu coba lagi.")

    suspend fun orders(session: AccountSession, after: Long = 0) = page<OrderDto>("orders", session, after, owned = true)
    suspend fun history(session: AccountSession, after: Long = 0) = page<StatusHistoryDto>("order_status_history", session, after, owned = true)
    suspend fun receipts(session: AccountSession, after: Long = 0) = page<ReceiptDto>("receipts", session, after, owned = true)
    suspend fun notifications(session: AccountSession, after: Long = 0) = page<NotificationDto>("notifications", session, after, owned = true)
    suspend fun outlets(session: AccountSession, after: Long = 0) = page<OutletDto>("outlets", session, after)
    suspend fun services(session: AccountSession, after: Long = 0) = page<ServiceDto>("services", session, after)
    suspend fun fragrances(session: AccountSession, after: Long = 0) = page<FragranceDto>("fragrances", session, after)
    suspend fun promotions(session: AccountSession, after: Long = 0) = page<PromotionDto>("promotions", session, after)

    suspend fun mutateOrder(session: AccountSession, operation: OrderMutation, payload: JsonObject): OrderDto =
        mutate(session, operation.name, payload)

    suspend fun updateProfile(session: AccountSession, payload: JsonObject): ProfileDto =
        mutate(session, "UPDATE_PROFILE", payload)

    suspend fun markNotificationRead(session: AccountSession, payload: JsonObject): NotificationDto =
        mutate(session, "MARK_NOTIFICATION_READ", payload)

    suspend fun importLegacy(session: AccountSession, payload: JsonObject): OrderDto =
        http.read("/rest/v1/rpc/maxwash_import_legacy", HttpMethod.Post, token = session.accessToken,
            jsonBody = supabaseJson.encodeToString(ArchiveRequest(payload)))

    suspend fun operatorOrders(session: AccountSession, after: Long): List<OperatorOrderDto> =
        http.read("/rest/v1/rpc/maxwash_operator_orders", HttpMethod.Post, token = session.accessToken,
            jsonBody = supabaseJson.encodeToString(OperatorPageRequest(after)))

    suspend fun operatorSummary(session: AccountSession): OperatorSummary =
        http.read("/rest/v1/rpc/maxwash_operator_summary", token = session.accessToken)

    suspend fun operatorOrderDetails(session: AccountSession, id: String): OperatorOrderDetails =
        http.read("/rest/v1/rpc/maxwash_operator_order_details", token = session.accessToken,
            query = mapOf("p_order_id" to id))

    suspend fun advanceOrder(session: AccountSession, id: String, expected: LaundryStatus): OperatorOrderDto =
        http.read("/rest/v1/rpc/maxwash_advance_order", HttpMethod.Post, token = session.accessToken,
            jsonBody = supabaseJson.encodeToString(AdvanceOrderRequest(id, expected.name)))

    private suspend inline fun <reified T> page(
        table: String, session: AccountSession, after: Long, owned: Boolean = false
    ): List<T> =
        http.read(http.tablePath(table), token = session.accessToken,
            query = buildMap {
                put("sync_version", "gt.$after")
                put("order", "sync_version.asc")
                put("limit", "100")
                if (owned) put("user_id", "eq.${session.userId}")
            })

    private suspend inline fun <reified T> mutate(session: AccountSession, operation: String, payload: JsonObject): T =
        http.read("/rest/v1/rpc/maxwash_mutate", HttpMethod.Post, token = session.accessToken,
            jsonBody = supabaseJson.encodeToString(MutationRequest(operation, payload)))
}
