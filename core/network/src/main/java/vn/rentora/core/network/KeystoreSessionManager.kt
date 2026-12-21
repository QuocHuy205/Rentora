package vn.rentora.core.network

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.util.Log
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.user.UserSession
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal class KeystoreSessionManager(context: Context, endpoint: String) : SessionManager {
    private val storage = KeystoreAuthFile(context, endpoint, "session")
    internal val storageId get() = storage.storageId

    override suspend fun saveSession(session: UserSession) = storage.write(Json.encodeToString(session))

    override suspend fun loadSession(): UserSession {
        val payload = storage.read() ?: throw NoSessionFoundException()
        return try {
            Json.decodeFromString<UserSession>(payload)
        } catch (_: SerializationException) {
            storage.delete()
            throw NoSessionFoundException()
        }
    }

    override suspend fun deleteSession() = storage.delete()
}

internal class KeystoreAuthFile(context: Context, endpoint: String, purpose: String) {
    internal val storageId = Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(endpoint.trimEnd('/').encodeToByteArray()),
        Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
    )
    private val keyAlias = "rentora.supabase.$purpose.$storageId"
    private val file = AtomicFile(File(context.noBackupFilesDir, "supabase-$purpose-$storageId"))
    private val mutex = Mutex()

    suspend fun write(value: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val cipher = Cipher.getInstance(CipherTransformation)
            val key = loadKeyStore().getKey(keyAlias, null) as? SecretKey ?: generateKey()
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == IvSize)
            val payload = byteArrayOf(FormatVersion) + cipher.iv +
                cipher.doFinal(value.encodeToByteArray())

            val stream = file.startWrite()
            try {
                stream.write(payload)
            } catch (error: IOException) {
                file.failWrite(stream)
                throw error
            }
            file.finishWrite(stream)
            if (!file.readFully().contentEquals(payload)) {
                throw IOException("Could not commit the encrypted session")
            }
        }
    }

    suspend fun read(): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val payload = try {
                file.readFully()
            } catch (_: FileNotFoundException) {
                return@withLock null
            }
            if (payload.size < 1 + IvSize + TagBits / 8 || payload[0] != FormatVersion) {
                return@withLock discardUnreadableRecord()
            }
            try {
                val key = loadKeyStore().getKey(keyAlias, null) as? SecretKey
                    ?: throw GeneralSecurityException("Key unavailable")
                val cipher = Cipher.getInstance(CipherTransformation)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TagBits, payload, 1, IvSize))
                val plaintext = cipher.doFinal(payload, 1 + IvSize, payload.size - 1 - IvSize)
                plaintext.decodeToString()
            } catch (_: GeneralSecurityException) {
                discardUnreadableRecord()
            }
        }
    }

    suspend fun delete() = withContext(Dispatchers.IO) {
        mutex.withLock {
            deleteStoredSession()
        }
    }

    private fun deleteStoredSession() {
        file.delete()
        // openRead also checks for a recoverable legacy backup.
        try {
            file.openRead().close()
        } catch (missing: FileNotFoundException) {
            if (file.baseFile.exists()) throw IOException("Could not remove session", missing)
            return
        }
        throw IOException("Could not remove session")
    }

    private fun discardUnreadableRecord(): Nothing? {
        deleteStoredSession()
        // Replace an invalidated key before the next successful sign-in.
        runCatching { loadKeyStore().deleteEntry(keyAlias) }
        Log.w("RentoraSession", "SESSION_UNREADABLE")
        return null
    }

    private fun loadKeyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generateKey(): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }

    private companion object {
        const val CipherTransformation = "AES/GCM/NoPadding"
        const val FormatVersion: Byte = 1
        const val IvSize = 12
        const val TagBits = 128
    }
}
