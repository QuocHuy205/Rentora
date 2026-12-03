package vn.rentora.core.network

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google

class GoogleOAuthProbe(connection: SupabaseConnection) {
    private val auth = checkNotNull(connection.client).auth

    suspend fun openBrowser() {
        auth.awaitInitialization()
        auth.signInWith(Google, redirectUrl = RedirectUrl)
    }

    suspend fun exchangeCode(code: String) {
        auth.awaitInitialization()
        auth.exchangeCodeForSession(code)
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

    companion object {
        const val RedirectUrl = "vn.rentora.app.debug://auth/callback"
    }
}
