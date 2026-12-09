package org.umn.maxwash

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.umn.maxwash.data.auth.*
import org.umn.maxwash.data.remote.*
import java.io.IOException

class SupabaseAuthTest {
    private val session = AccountSession("a3000000-0000-4000-8000-000000000001", "owner@example.test", true,
        "old-access", "old-refresh", 10_000_000)
    private val base = SupabaseConfig("https://example.test/", "sb_publishable_mock")

    @Test fun passwordLoginAndProfileReadUseExpectedEndpointsAndHeaders() = runBlocking {
        val engine = MockEngine { request ->
            assertEquals("sb_publishable_mock", request.headers["apikey"])
            when (request.url.encodedPath) {
                "/auth/v1/token" -> {
                    assertEquals("password", request.url.parameters["grant_type"])
                    assertNull(request.headers[HttpHeaders.Authorization])
                    val sent = supabaseJson.parseToJsonElement((request.body as TextContent).text).jsonObject
                    assertEquals(session.email, sent["email"]?.jsonPrimitive?.contentOrNull)
                    respond("""{"access_token":"access","refresh_token":"refresh","expires_in":3600,
                        "user":{"id":"${session.userId}","email":"${session.email}","email_confirmed_at":"2026-12-06T00:00:00Z"}}""")
                }
                "/rest/v1/profiles" -> {
                    assertEquals("Bearer access", request.headers[HttpHeaders.Authorization])
                    assertEquals("eq.${session.userId}", request.url.parameters["id"])
                    respond("""[{"id":"${session.userId}","role":"CUSTOMER","full_name":"Pelanggan","phone":"",
                        "email":"${session.email}","address":"","fragrance":"","notes":"","notification_enabled":true,
                        "outlet_id":null,"updated_at":0,"sync_version":1}]""")
                }
                else -> error("Unexpected route ${request.url.encodedPath}")
            }
        }
        HttpClient(engine).use { client ->
            val http = SupabaseHttp(base, client)
            val auth = SupabaseAuthDataSource(http, SupabaseRemoteDataSource(http)) { 1000 }
            val actual = auth.signIn(session.email, "password-fixture")
            assertEquals(session.userId, actual.userId)
            assertTrue(actual.verifiedEmail)
            assertEquals(3_601_000L, actual.expiresAt)
            assertEquals("Pelanggan", auth.profile(actual).name)
        }
    }

    @Test fun legacyProjectPrefixesTableRequestsAndRecognizesOrderCodeConflicts() = runBlocking {
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/rest/v1/maxwash_v2_services" -> respond("[]")
                "/rest/v1/rpc/maxwash_mutate" -> respond(
                    """{"code":"23505","message":"duplicate key violates unique constraint \"maxwash_v2_orders_order_code_key\""}""",
                    HttpStatusCode.Conflict
                )
                else -> error("Unexpected route ${request.url.encodedPath}")
            }
        }
        HttpClient(engine).use { client ->
            val http = SupabaseHttp(SupabaseConfig("https://example.test", "sb_publishable_mock", "maxwash_v2_"), client)
            val data = SupabaseRemoteDataSource(http)
            assertTrue(data.services(session).isEmpty())
            val failure = runCatching { data.mutateOrder(session, OrderMutation.CHECKOUT, buildJsonObject {}) }
                .exceptionOrNull() as SupabaseFailure
            assertEquals("ORDER_CODE_TAKEN", failure.reason)
        }
    }

    @Test fun signupWithEmailConfirmationReturnsNoSessionAndSendsProfileMetadata() = runBlocking {
        val engine = MockEngine { request ->
            assertEquals("/auth/v1/signup", request.url.encodedPath)
            val body = supabaseJson.parseToJsonElement((request.body as TextContent).text).jsonObject
            assertEquals("Sari", body["data"]?.jsonObject?.get("full_name")?.jsonPrimitive?.content)
            respond("""{"id":"${session.userId}","email":"${session.email}","identities":[]}""")
        }
        HttpClient(engine).use { client ->
            val http = SupabaseHttp(base, client)
            assertNull(SupabaseAuthDataSource(http, SupabaseRemoteDataSource(http))
                .signUp(session.email, "password-fixture", "Sari", "081234567890"))
        }
    }

    @Test fun goTrueErrorWithNumericCodeAndEmptyAndOfflineResponsesAreDistinguished() = runBlocking {
        var call = 0
        val engine = MockEngine {
            when (++call) {
                1 -> respond("""{"code":400,"error_code":"email_not_confirmed","msg":"Email not confirmed"}""",
                    HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/json"))
                2 -> respond("")
                else -> throw IOException("offline")
            }
        }
        HttpClient(engine).use { client ->
            val http = SupabaseHttp(base, client)
            val auth = SupabaseAuthDataSource(http, SupabaseRemoteDataSource(http))
            val confirmation = runCatching { auth.signIn(session.email, "password-fixture") }.exceptionOrNull() as SupabaseFailure
            assertEquals("email_not_confirmed", confirmation.code)
            val empty = runCatching { auth.signIn(session.email, "password-fixture") }.exceptionOrNull() as SupabaseFailure
            assertTrue(empty.message.orEmpty().contains("respons kosong"))
            val offline = runCatching { auth.signIn(session.email, "password-fixture") }.exceptionOrNull() as SupabaseFailure
            assertTrue(offline.retryable)
            assertTrue(offline.message.orEmpty().contains("koneksi internet"))
        }
    }

    @Test fun restoreUsesSameCachedUidAndRefreshIsSingleFlight() = runBlocking {
        val store = FakeStore(session)
        val cache = FakeCache(setOf(session.userId))
        var refreshCalls = 0
        val refreshed = session.copy(accessToken = "new-access", refreshToken = "new-refresh")
        val backend = FakeBackend {
            refreshCalls++
            refreshed
        }
        val auth = SupabaseAuthRepository(backend, store, cache, this) { 1000 }
        auth.restore()
        assertEquals(session.userId, cache.activeUid)
        val first = async { auth.sessionForRequest(session.userId, session.accessToken) }
        val second = async { auth.sessionForRequest(session.userId, session.accessToken) }
        assertEquals(refreshed, first.await())
        assertEquals(refreshed, second.await())
        assertEquals(1, refreshCalls)
        assertTrue(runCatching { auth.sessionForRequest("different-owner") }.isFailure)
    }

    @Test fun transientRefreshLeavesCacheButRevokedRefreshClosesLocalSession() = runBlocking {
        val store = FakeStore(session)
        val cache = FakeCache(setOf(session.userId))
        var failure = SupabaseFailure("offline", retryable = true)
        val auth = SupabaseAuthRepository(FakeBackend { throw failure }, store, cache, this) { 1000 }
        auth.restore()
        assertTrue(runCatching { auth.sessionForRequest(session.userId, session.accessToken) }.isFailure)
        assertEquals(session, store.value)
        assertEquals(session.userId, cache.activeUid)
        failure = SupabaseFailure("revoked", 400, "refresh_token_not_found")
        assertTrue(runCatching { auth.sessionForRequest(session.userId, session.accessToken) }.isFailure)
        assertNull(store.value)
        assertNull(cache.activeUid)
    }

    @Test fun signOutClosesLocalSessionEvenWhenServerIsOffline() = runBlocking {
        val store = FakeStore(session)
        val cache = FakeCache(setOf(session.userId))
        val backend = FakeBackend(signOutCall = {
            assertEquals(session.accessToken, it)
            throw SupabaseFailure("offline", retryable = true)
        }) { error("Unexpected refresh") }
        val auth = SupabaseAuthRepository(backend, store, cache, this) { 1000 }
        auth.restore()
        auth.logout()
        assertNull(store.value)
        assertNull(cache.activeUid)
    }

    private class FakeStore(var value: AccountSession?) : SessionStore {
        override suspend fun read() = value
        override suspend fun write(session: AccountSession) { value = session }
        override suspend fun clear() { value = null }
    }

    private class FakeCache(private val users: Set<String>) : AccountCache {
        var activeUid: String? = null
        override suspend fun hasProfile(userId: String) = userId in users
        override suspend fun activate(session: AccountSession, profile: AccountProfile?) { activeUid = session.userId }
        override suspend fun clearActiveAccount() { activeUid = null }
        override suspend fun canLinkLegacy(session: AccountSession) = false
        override suspend fun linkLegacy(session: AccountSession, password: String) = false
    }

    private class FakeBackend(
        private val signOutCall: (String) -> Unit = {},
        private val refreshCall: () -> AccountSession
    ) : AccountBackend {
        override suspend fun signIn(email: String, password: String) = error("Unexpected login")
        override suspend fun signUp(email: String, password: String, name: String, phone: String) = error("Unexpected signup")
        override suspend fun refresh(refreshToken: String) = refreshCall()
        override suspend fun signOut(accessToken: String) = signOutCall(accessToken)
        override suspend fun profile(session: AccountSession) = error("Cached session must not fetch profile")
    }
}
