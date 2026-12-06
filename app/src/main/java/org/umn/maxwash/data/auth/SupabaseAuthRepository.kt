package org.umn.maxwash.data.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.umn.maxwash.data.remote.SupabaseFailure
import java.util.Locale

internal class SupabaseAuthRepository(
    private val backend: AccountBackend,
    private val sessions: SessionStore,
    private val cache: AccountCache,
    private val scope: CoroutineScope,
    private val onLegacyLinked: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis
) : AccountAuth {
    private val mutex = Mutex()
    private val active = MutableStateFlow<String?>(null)
    val activeUserId = active.asStateFlow()

    override suspend fun restore() = mutex.withLock {
        val stored = sessions.read()
        if (stored == null) {
            cache.clearActiveAccount()
            active.value = null
        } else if (cache.hasProfile(stored.userId)) {
            cache.activate(stored, profile = null)
            active.value = stored.userId
            if (stored.expiresAt <= now() + 60_000) {
                scope.launch {
                    try {
                        sessionForRequest(stored.userId)
                    } catch (_: SupabaseFailure) {
                        // A temporary backend failure must not hide the local cache.
                    }
                }
            }
        } else {
            val current = freshSession(stored)
            cache.activate(current, backend.profile(current))
            active.value = current.userId
        }
    }

    override suspend fun login(email: String, password: String) = mutex.withLock {
        activate(backend.signIn(email.trim().lowercase(Locale.ROOT), password))
    }

    override suspend fun register(name: String, phone: String, email: String, password: String): RegistrationOutcome =
        mutex.withLock {
            val session = backend.signUp(email.trim().lowercase(Locale.ROOT), password, name.trim(), phone)
                ?: return@withLock RegistrationOutcome.CHECK_EMAIL
            activate(session)
            RegistrationOutcome.SIGNED_IN
        }

    private suspend fun activate(session: AccountSession) {
        val profile = try {
            backend.profile(session)
        } catch (error: SupabaseFailure) {
            if (!error.retryable || !cache.hasProfile(session.userId)) throw error
            null
        }
        sessions.write(session)
        cache.activate(session, profile)
        active.value = session.userId
    }

    override suspend fun logout() = mutex.withLock {
        val signedIn = sessions.read()
        sessions.clear()
        cache.clearActiveAccount()
        active.value = null
        if (signedIn != null) {
            scope.launch {
                try {
                    backend.signOut(signedIn.accessToken)
                } catch (_: SupabaseFailure) {
                    // The local session is already closed, including when the device is offline.
                }
            }
        }
        Unit
    }

    override suspend fun canLinkLegacy(): Boolean = mutex.withLock {
        val session = sessions.read() ?: return@withLock false
        session.verifiedEmail && cache.canLinkLegacy(session)
    }

    override suspend fun linkLegacy(password: String) = mutex.withLock {
        val session = sessions.read()
        require(session?.verifiedEmail == true) { "Konfirmasi email akun terlebih dahulu." }
        require(cache.linkLegacy(session, password)) { "Kata sandi akun lokal tidak cocok atau data sudah ditautkan." }
        onLegacyLinked(session.userId)
    }

    suspend fun sessionForRequest(userId: String, rejectedToken: String? = null): AccountSession = mutex.withLock {
        val current = sessions.read()?.takeIf { it.userId == userId }
            ?: throw SupabaseFailure("Sesi akun berakhir. Silakan masuk kembali.", reason = SESSION_ENDED)
        freshSession(current, rejectedToken)
    }

    suspend fun <T> withAuthorizedSession(userId: String, request: suspend (AccountSession) -> T): T {
        val session = sessionForRequest(userId)
        return try {
            request(session)
        } catch (failure: SupabaseFailure) {
            if (failure.status != 401) throw failure
            request(sessionForRequest(userId, rejectedToken = session.accessToken))
        }
    }

    private suspend fun freshSession(current: AccountSession, rejectedToken: String? = null): AccountSession {
        if (current.expiresAt > now() + 60_000 && current.accessToken != rejectedToken) return current
        val renewed = try {
            backend.refresh(current.refreshToken)
        } catch (error: SupabaseFailure) {
            if (error.revokedRefreshToken) {
                sessions.clear()
                cache.clearActiveAccount()
                active.value = null
                throw SupabaseFailure("Sesi akun berakhir. Silakan masuk kembali.", reason = SESSION_ENDED)
            }
            throw error
        }
        if (renewed.userId != current.userId) {
            sessions.clear()
            cache.clearActiveAccount()
            active.value = null
            throw SupabaseFailure("Sesi akun tidak sesuai. Silakan masuk kembali.", reason = SESSION_ENDED)
        }
        sessions.write(renewed)
        return renewed
    }

    companion object {
        const val SESSION_ENDED = "SESSION_ENDED"
    }
}
