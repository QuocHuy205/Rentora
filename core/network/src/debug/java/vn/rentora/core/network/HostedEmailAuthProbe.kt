package vn.rentora.core.network

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.exceptions.RestException

/** Exercises email PKCE with a disposable Hosted Dev user on the validation AVD. */
class HostedEmailAuthProbe(connection: SupabaseConnection, private val interactiveAuth: SupabaseInteractiveAuth) {
    private val auth = checkNotNull(connection.client).auth

    suspend fun signUp(address: String, initialPassword: String) {
        auth.awaitInitialization()
        check(auth.currentSessionOrNull() == null)
        check(interactiveAuth.register(address, initialPassword) == EmailAuthResult.Accepted)
        check(auth.currentSessionOrNull() == null)
        check(!auth.codeVerifierCache.loadCodeVerifier().isNullOrBlank())
        expectDenied(address, initialPassword)
    }

    suspend fun verifyAndSignIn(address: String, initialPassword: String) {
        requireCallbackSession(address)
        auth.signOut()
        signIn(address, initialPassword)
        requireCallbackSession(address)
    }

    suspend fun recover(address: String) {
        requireCallbackSession(address)
        auth.signOut()
        check(interactiveAuth.sendRecovery(address) == EmailAuthResult.Accepted)
        check(!auth.codeVerifierCache.loadCodeVerifier().isNullOrBlank())
    }

    suspend fun resetAndSignIn(address: String, oldPassword: String, newPassword: String) {
        check(oldPassword != newPassword)
        check(interactiveAuth.restoreRecovery())
        check(interactiveAuth.updatePassword(newPassword) == EmailAuthResult.Accepted)
        expectDenied(address, oldPassword)
        signIn(address, newPassword)
        requireCallbackSession(address)
        auth.signOut()
    }

    private suspend fun requireCallbackSession(address: String) {
        auth.awaitInitialization()
        check(auth.retrieveUserForCurrentSession().email.equals(address, ignoreCase = true))
    }

    private suspend fun signIn(address: String, passphrase: String) {
        auth.signInWith(Email) {
            email = address
            password = passphrase
        }
    }

    private suspend fun expectDenied(address: String, passphrase: String) {
        try {
            signIn(address, passphrase)
        } catch (failure: RestException) {
            check(failure.statusCode in 400..499)
            check(auth.currentSessionOrNull() == null)
            return
        }
        error("Expected Hosted Auth to reject these credentials")
    }
}
