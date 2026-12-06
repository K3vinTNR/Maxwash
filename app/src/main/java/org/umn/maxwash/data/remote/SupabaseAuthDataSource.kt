package org.umn.maxwash.data.remote

import io.ktor.http.HttpMethod
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import org.umn.maxwash.data.auth.AccountBackend
import org.umn.maxwash.data.auth.AccountProfile
import org.umn.maxwash.data.auth.AccountSession

@Serializable
private data class SignupMetadata(@SerialName("full_name") val fullName: String, val phone: String)

@Serializable
private data class PasswordCredentials(val email: String, val password: String, val data: SignupMetadata? = null)

@Serializable
private data class RefreshCredentials(@SerialName("refresh_token") val refreshToken: String)

@Serializable
private data class AuthUserDto(
    val id: String,
    val email: String?,
    @SerialName("email_confirmed_at") val confirmedAt: String? = null
)

@Serializable
private data class AuthResponseDto(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    val user: AuthUserDto? = null,
    val id: String? = null,
    val email: String? = null
) {
    fun session(now: Long): AccountSession {
        val access = accessToken?.takeIf { it.isNotBlank() }
        val refresh = refreshToken?.takeIf { it.isNotBlank() }
        val expiration = expiresIn?.takeIf { it in 1..86_400 }?.let { now + it * 1000 }
            ?: expiresAt?.takeIf { it in 1..(Long.MAX_VALUE / 1000) }?.times(1000)
        val identity = user
        if (access == null || refresh == null || expiration == null ||
            identity == null || identity.id.isBlank() || identity.email.isNullOrBlank()) {
            throw SupabaseFailure("Server tidak mengembalikan sesi akun yang lengkap.")
        }
        return AccountSession(identity.id, identity.email, identity.confirmedAt != null, access, refresh, expiration)
    }

    fun signupSession(now: Long): AccountSession? {
        if (accessToken != null || refreshToken != null) return session(now)
        if (!id.isNullOrBlank() || user != null) return null
        throw SupabaseFailure("Server tidak mengembalikan hasil registrasi yang valid.")
    }
}

internal class SupabaseAuthDataSource(
    private val http: SupabaseHttp,
    private val data: SupabaseRemoteDataSource,
    private val now: () -> Long = System::currentTimeMillis
) : AccountBackend {
    override suspend fun signIn(email: String, password: String): AccountSession =
        token("password", supabaseJson.encodeToString(PasswordCredentials(email, password)))

    override suspend fun signUp(email: String, password: String, name: String, phone: String): AccountSession? =
        http.read<AuthResponseDto>("/auth/v1/signup", HttpMethod.Post,
            jsonBody = supabaseJson.encodeToString(PasswordCredentials(email, password, SignupMetadata(name, phone))))
            .signupSession(now())

    override suspend fun refresh(refreshToken: String): AccountSession =
        token("refresh_token", supabaseJson.encodeToString(RefreshCredentials(refreshToken)))

    private suspend fun token(grant: String, jsonBody: String): AccountSession =
        http.read<AuthResponseDto>("/auth/v1/token", HttpMethod.Post, query = mapOf("grant_type" to grant),
            jsonBody = jsonBody).session(now())

    override suspend fun signOut(accessToken: String) {
        http.request("/auth/v1/logout", HttpMethod.Post, token = accessToken, query = mapOf("scope" to "local"))
    }

    override suspend fun profile(session: AccountSession): AccountProfile = data.profile(session).toAccountProfile()
}
