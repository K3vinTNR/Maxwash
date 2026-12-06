package org.umn.maxwash.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DataStoreSession(context: Context, private val project: String?) : SessionStore {
    private val data = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { File(context.noBackupFilesDir, "maxwash_auth.preferences_pb") }
    )
    private val sessionKey = stringPreferencesKey("encrypted_session")

    @Serializable
    private data class StoredSession(val project: String, val session: AccountSession)

    override suspend fun read(): AccountSession? = withContext(Dispatchers.IO) {
        val encrypted = data.data.first()[sessionKey] ?: return@withContext null
        val stored = try {
            Json.decodeFromString<StoredSession>(decrypt(encrypted))
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (stored == null || stored.project != project) {
            clear()
            null
        } else stored.session
    }

    override suspend fun write(session: AccountSession) = withContext(Dispatchers.IO) {
        val encoded = Json.encodeToString(StoredSession(requireNotNull(project), session))
        val encrypted = encrypt(encoded)
        data.edit { it[sessionKey] = encrypted }
        Unit
    }

    override suspend fun clear() {
        data.edit { it.remove(sessionKey) }
    }

    private fun key(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "maxwash-auth-session"
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        if (!create) throw GeneralSecurityException("Session encryption key is unavailable")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        check(cipher.iv.size == IV_SIZE)
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
    }

    private fun decrypt(value: String): String {
        val bytes = Base64.getDecoder().decode(value)
        require(bytes.size > IV_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, bytes, 0, IV_SIZE))
        return cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).toString(Charsets.UTF_8)
    }

    private companion object {
        const val IV_SIZE = 12
    }
}
