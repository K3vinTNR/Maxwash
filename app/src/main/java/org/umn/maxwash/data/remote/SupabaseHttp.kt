package org.umn.maxwash.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.ktor.util.network.UnresolvedAddressException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI

internal val supabaseJson = Json { ignoreUnknownKeys = true }

internal class SupabaseConfig(url: String, val publishableKey: String, val tablePrefix: String = "") {
    private val uri = runCatching { URI(url.trim()) }.getOrNull()
    val origin = uri?.takeIf {
        it.scheme == "https" && it.host != null && it.userInfo == null &&
            it.path in listOf("", "/") && it.query == null && it.fragment == null
    }?.let { "${it.scheme}://${it.authority}" }
    val configured get() = origin != null && publishableKey.isNotBlank()
}

internal fun createSupabaseClient() = HttpClient(Android) {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        requestTimeoutMillis = 12_000
        connectTimeoutMillis = 6_000
        socketTimeoutMillis = 10_000
    }
}

internal class SupabaseFailure(
    message: String,
    val status: Int? = null,
    val code: String? = null,
    val retryable: Boolean = false,
    val reason: String? = null
) : IllegalArgumentException(message) {
    val revokedRefreshToken get() = status in setOf(401, 403) ||
        code in setOf("refresh_token_not_found", "refresh_token_already_used", "session_not_found",
            "session_expired", "bad_jwt", "user_not_found", "invalid_grant")
}

@Serializable
private data class ErrorDto(
    val code: JsonPrimitive? = null,
    val error_code: String? = null,
    val error: String? = null,
    val message: String? = null
)

internal class SupabaseHttp(private val config: SupabaseConfig, private val client: HttpClient) {
    fun tablePath(table: String): String = "/rest/v1/${config.tablePrefix}$table"

    suspend inline fun <reified T> read(
        path: String,
        method: HttpMethod = HttpMethod.Get,
        token: String? = null,
        query: Map<String, String> = emptyMap(),
        jsonBody: String? = null
    ): T {
        val text = request(path, method, token, query, jsonBody)
        if (text.isBlank()) throw SupabaseFailure("Server mengirim respons kosong. Coba lagi.", retryable = true)
        return try {
            supabaseJson.decodeFromString<T>(text)
        } catch (_: SerializationException) {
            throw SupabaseFailure("Format respons server tidak sesuai. Coba lagi.", retryable = true)
        }
    }

    suspend fun request(
        path: String,
        method: HttpMethod,
        token: String? = null,
        query: Map<String, String> = emptyMap(),
        jsonBody: String? = null
    ): String {
        if (!config.configured) throw SupabaseFailure("Supabase belum dikonfigurasi pada build ini.")
        val url = requireNotNull(config.origin) + path
        try {
            val response = client.request(url) {
                this.method = method
                header("apikey", config.publishableKey)
                accept(ContentType.Application.Json)
                if (token != null) bearerAuth(token)
                query.forEach { (key, value) -> this.url.parameters.append(key, value) }
                if (jsonBody != null) setBody(TextContent(jsonBody, ContentType.Application.Json))
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) throw responseFailure(response.status.value, body)
            return body
        } catch (_: HttpRequestTimeoutException) {
            throw SupabaseFailure("Server terlalu lama merespons. Coba lagi.", retryable = true)
        } catch (_: SocketTimeoutException) {
            throw SupabaseFailure("Server terlalu lama merespons. Coba lagi.", retryable = true)
        } catch (_: UnresolvedAddressException) {
            throw SupabaseFailure("Supabase tidak dapat dijangkau. Periksa koneksi.", retryable = true)
        } catch (_: IOException) {
            throw SupabaseFailure("Gagal terhubung. Periksa koneksi internet.", retryable = true)
        }
    }

    private fun responseFailure(status: Int, body: String): SupabaseFailure {
        val error = runCatching { supabaseJson.decodeFromString<ErrorDto>(body) }.getOrNull()
        val code = error?.error_code ?: error?.code?.takeIf { it.isString }?.contentOrNull ?: error?.error
        val reason = when {
            code == "23505" && error?.message?.contains("\"${config.tablePrefix}orders_order_code_key\"") == true ->
                "ORDER_CODE_TAKEN"
            code == "42501" && error?.message == "OPERATOR_REQUIRED" -> "OPERATOR_REQUIRED"
            code == "P0002" && error?.message == "ORDER_NOT_FOUND" -> "ORDER_NOT_FOUND"
            code == "23514" && error?.message in setOf("ORDER_ALREADY_PICKED_UP", "ORDER_CANCELLED",
                "LEGACY_ORDER_READ_ONLY", "PICKUP_DETAILS_REQUIRED", "ORDER_STATUS_CHANGED", "ORDER_STATUS_FINAL") -> error?.message
            else -> null
        }
        val message = when {
            code == "invalid_credentials" -> "Email atau kata sandi tidak cocok."
            code == "email_not_confirmed" -> "Konfirmasi email terlebih dahulu, lalu masuk kembali."
            code in setOf("user_already_exists", "email_exists") -> "Email sudah terdaftar. Silakan masuk."
            code == "weak_password" -> "Gunakan kata sandi yang lebih kuat."
            reason == "ORDER_ALREADY_PICKED_UP" -> "Pesanan sudah dijemput."
            reason == "ORDER_CANCELLED" -> "Pesanan sudah dibatalkan."
            reason == "LEGACY_ORDER_READ_ONLY" -> "Pesanan lama hanya dapat dilihat."
            reason == "PICKUP_DETAILS_REQUIRED" -> "Periksa alamat dan jadwal penjemputan."
            reason == "OPERATOR_REQUIRED" -> "Akses Operator sudah tidak tersedia untuk akun ini."
            reason == "ORDER_NOT_FOUND" -> "Pesanan sudah tidak tersedia."
            reason == "ORDER_STATUS_CHANGED" -> "Status pesanan sudah berubah. Periksa status terbaru sebelum melanjutkan."
            reason == "ORDER_STATUS_FINAL" -> "Pesanan sudah berada pada tahap terakhir."
            code == "PGRST202" && error?.message?.contains("maxwash_operator_orders") == true ->
                "Terapkan migrasi Operator pada Supabase sebelum membuka antrean."
            code == "PGRST202" && error?.message?.contains("maxwash_operator_order_details") == true ->
                "Terapkan migrasi rincian Operator pada Supabase untuk membuka rincian pesanan."
            status == 429 -> "Terlalu banyak percobaan. Coba lagi beberapa saat."
            status == 401 || status == 403 -> "Akses ditolak. Silakan masuk kembali."
            status >= 500 -> "Layanan Supabase sedang bermasalah. Coba lagi."
            else -> "Server menolak permintaan (HTTP $status)."
        }
        return SupabaseFailure(message, status, code, retryable = status == 429 || status >= 500, reason = reason)
    }
}
