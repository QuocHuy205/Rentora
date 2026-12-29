package vn.rentora.core.network

import android.content.Context
import io.github.jan.supabase.auth.auth

class GoogleOAuthProbe(connection: SupabaseConnection) {
    private val auth = checkNotNull(connection.client).auth

    suspend fun checkGoogleIdentity(context: Context, userId: String, accountId: String, repeat: Boolean) {
        val user = auth.retrieveUserForCurrentSession()
        check(user.id == userId && user.emailConfirmedAt != null)
        check(user.identities.orEmpty().any { it.provider == "google" })
        check(auth.codeVerifierCache.loadCodeVerifier() == null)
        val marker = KeystoreAuthFile(context, "auth03-validation", "identity")
        val pair = "$userId/$accountId"
        if (repeat) {
            val prior = marker.read()
            marker.delete()
            check(prior == pair)
        } else marker.write(pair)
    }

    suspend fun verifyRestoredSession() {
        auth.awaitInitialization()
        val session = checkNotNull(auth.currentSessionOrNull())
        check(auth.retrieveUserForCurrentSession().id == session.user?.id)
        val restored = auth.sessionManager.loadSession()
        check(restored.refreshToken == session.refreshToken)
        auth.refreshCurrentSession()
        val refreshed = checkNotNull(auth.currentSessionOrNull())
        check(refreshed.user?.id == session.user?.id && refreshed.refreshToken != session.refreshToken)
        check(auth.sessionManager.loadSession().refreshToken == refreshed.refreshToken)
    }
}
