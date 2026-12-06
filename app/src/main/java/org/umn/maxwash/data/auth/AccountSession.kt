package org.umn.maxwash.data.auth

import kotlinx.serialization.Serializable
import org.umn.maxwash.data.AccountRole

@Serializable
data class AccountSession(
    val userId: String,
    val email: String,
    val verifiedEmail: Boolean,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long
) {
    override fun toString() = "AccountSession(userId=$userId, expiresAt=$expiresAt)"
}

enum class RegistrationOutcome { SIGNED_IN, CHECK_EMAIL }

interface AccountAuth {
    suspend fun restore()
    suspend fun login(email: String, password: String)
    suspend fun register(name: String, phone: String, email: String, password: String): RegistrationOutcome
    suspend fun logout()
    suspend fun canLinkLegacy(): Boolean
    suspend fun linkLegacy(password: String)
}

internal interface SessionStore {
    suspend fun read(): AccountSession?
    suspend fun write(session: AccountSession)
    suspend fun clear()
}

internal data class AccountProfile(
    val userId: String,
    val name: String,
    val phone: String,
    val address: String,
    val fragrance: String,
    val notes: String,
    val notificationEnabled: Boolean,
    val outletId: String?,
    val updatedAt: Long,
    val role: AccountRole = AccountRole.CUSTOMER
)

internal interface AccountBackend {
    suspend fun signIn(email: String, password: String): AccountSession
    suspend fun signUp(email: String, password: String, name: String, phone: String): AccountSession?
    suspend fun refresh(refreshToken: String): AccountSession
    suspend fun signOut(accessToken: String)
    suspend fun profile(session: AccountSession): AccountProfile
}

internal interface AccountCache {
    suspend fun hasProfile(userId: String): Boolean
    suspend fun activate(session: AccountSession, profile: AccountProfile?)
    suspend fun clearActiveAccount()
    suspend fun canLinkLegacy(session: AccountSession): Boolean
    suspend fun linkLegacy(session: AccountSession, password: String): Boolean
}
