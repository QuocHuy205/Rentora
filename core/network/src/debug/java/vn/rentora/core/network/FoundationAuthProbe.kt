package vn.rentora.core.network

import android.content.Context
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.exceptions.RestException
import java.io.File
import java.security.KeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Exercises the app's actual Auth client and session storage with disposable local accounts. */
class FoundationAuthProbe(
    private val context: Context,
    private val connection: SupabaseConnection,
    configuration: NetworkConfiguration,
) {
    data class Credential(val email: String, val password: String, val id: String)

    private val auth = checkNotNull(connection.client).auth
    private val store = KeystoreSessionManager(context, (configuration as NetworkConfiguration.Supabase).endpoint)
    private val sessionFile = File(context.noBackupFilesDir, "supabase-session-${store.storageId}")

    suspend fun initialize() = auth.awaitInitialization()

    suspend fun openFixtureSession(credential: Credential) {
        signInWith(credential)
        assertIdentity(credential)
        assertEncryptedStorage(credential)
    }

    suspend fun rotateFixtureSession() {
        val previous = checkNotNull(auth.currentSessionOrNull()).refreshToken
        auth.refreshCurrentSession()
        check(previous != checkNotNull(auth.currentSessionOrNull()).refreshToken)
    }

    suspend fun verifyFixtureLogout() = assertCleared()

    suspend fun signIn(verified: Credential, unverified: Credential) {
        check(connection.checkAuthHealth())
        check(auth.currentSessionOrNull() == null)
        expectAuthRejection { signInWith(verified.copy(password = verified.password + "-wrong")) }
        expectAuthRejection { signInWith(unverified) }
        check(auth.currentSessionOrNull() == null)
        signInWith(verified)
        assertIdentity(verified)
        val before = checkNotNull(auth.currentSessionOrNull()).refreshToken
        auth.refreshCurrentSession()
        check(before != checkNotNull(auth.currentSessionOrNull()).refreshToken)
        assertEncryptedStorage(verified)
    }

    suspend fun switchAccount(previous: Credential, next: Credential) {
        assertIdentity(previous)
        assertEncryptedStorage(previous)
        val refreshToken = checkNotNull(auth.currentSessionOrNull()).refreshToken
        auth.signOut()
        assertCleared()
        expectAuthRejection { auth.refreshSession(refreshToken) }
        signInWith(next)
        assertIdentity(next)
        assertEncryptedStorage(next)
    }

    suspend fun assertOffline(expected: Credential) {
        check(!connection.checkAuthHealth())
        check(auth.currentSessionOrNull()?.user?.id == expected.id)
        assertEncryptedStorage(expected)
    }

    suspend fun verifyRestored(expected: Credential) {
        assertIdentity(expected)
        assertEncryptedStorage(expected)
    }

    suspend fun rejectRevokedThenClear(expected: Credential) {
        val session = auth.currentSessionOrNull()
        if (session != null) {
            check(session.user?.id == expected.id)
            expectAuthRejection { auth.refreshCurrentSession() }
            auth.clearSession()
        }
        assertCleared()
    }

    suspend fun validateExpired(expected: Credential) {
        // The host waits for the backend-issued JWT to expire before starting this process.
        assertIdentity(expected)
        assertEncryptedStorage(expected)
    }

    private suspend fun signInWith(credential: Credential) {
        auth.signInWith(Email) {
            email = credential.email
            password = credential.password
        }
    }

    private suspend fun assertIdentity(expected: Credential) {
        check(auth.currentSessionOrNull()?.user?.id == expected.id)
        check(auth.retrieveUserForCurrentSession().id == expected.id)
        check(connection.sessionState.first() == BackendSessionState.SignedIn)
    }

    private suspend fun assertEncryptedStorage(credential: Credential) {
        val session = checkNotNull(auth.currentSessionOrNull())
        val restored = store.loadSession()
        check(restored.user?.id == credential.id && restored.refreshToken == session.refreshToken)
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            .getKey("rentora.supabase.session.${store.storageId}", null)
        check(key != null && key.encoded == null)
        val ciphertext = sessionFile.readBytes().decodeToString()
        check(listOf(credential.email, credential.password, session.accessToken, session.refreshToken)
            .none(ciphertext::contains))
    }

    private suspend fun assertCleared() {
        check(auth.currentSessionOrNull() == null)
        check(connection.sessionState.first() == BackendSessionState.SignedOut)
        check(!sessionFile.exists())
    }

    private suspend fun expectAuthRejection(block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: RestException) {
            check(error.statusCode in 400..499)
            return
        }
        error("Expected an Auth rejection")
    }
}
