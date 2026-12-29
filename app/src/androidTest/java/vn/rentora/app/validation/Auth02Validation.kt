package vn.rentora.app.validation

import android.app.Instrumentation
import android.content.Intent
import androidx.core.net.toUri
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import vn.rentora.app.BuildConfig
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.core.network.EmailAuthResult
import vn.rentora.core.network.EmailFlow
import vn.rentora.core.network.EmailLanding
import vn.rentora.core.network.FoundationAuthProbe

internal suspend fun Instrumentation.runAuth02(mode: String, socket: String?) {
    check(BuildConfig.RENTORA_ENVIRONMENT == "local")
    val entry = EntryPointAccessors.fromApplication(targetContext.applicationContext, ValidationEntryPoint::class.java)
    val interactiveAuth = entry.interactiveAuth()
    val accounts = entry.sessions().accounts
    val data = readAuthFixture(socket, "auth02")
    val email = data.getString("email")
    val password = data.getString("password")
    when (mode) {
        "auth02_signup" -> {
            accounts.state.first { it.session == AccountSession.Guest }
            check(interactiveAuth.register(email, password) == EmailAuthResult.Accepted)
            check(interactiveAuth.signIn(email, password) == EmailAuthResult.VerificationRequired)
            check(interactiveAuth.resend(email, EmailFlow.Verification) == EmailAuthResult.RateLimited)
            check(accounts.state.value.session == AccountSession.Guest)
        }
        "auth02_resend" -> check(interactiveAuth.resend(email, EmailFlow.Verification) == EmailAuthResult.Accepted)
        "auth02_rejected" -> {
            interactiveAuth.handleRedirect(data.getString("callback"))
            check(interactiveAuth.landing.value == EmailLanding.LinkExpired)
            accounts.state.first { it.session == AccountSession.Guest }
            check(interactiveAuth.updatePassword(data.getString("replacement")) == EmailAuthResult.LinkRejected)
        }
        "auth02_confirm" -> {
            deliverEmailCallback(data.getString("callback"))
            val established = accounts.state.first { it.session is AccountSession.Active }.session as AccountSession.Active
            check(established.identity.email == email)
            check(established.authUserId != established.identity.accountId)
            interactiveAuth.handleRedirect(data.getString("callback"))
            val current = accounts.state.value.session as AccountSession.Active
            check(current.authUserId == established.authUserId && current.identity.accountId == established.identity.accountId)
        }
        "auth02_recover" -> {
            accounts.state.first { it.session is AccountSession.Active }
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
            check(interactiveAuth.signIn(email, password) == EmailAuthResult.Accepted)
            accounts.state.first { it.session is AccountSession.Active }
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
            check(interactiveAuth.sendRecovery(email) == EmailAuthResult.Accepted)
        }
        "auth02_recovery_callback" -> {
            deliverEmailCallback(data.getString("callback"))
            // The production landing might already have been consumed by MainActivity.
            while (!interactiveAuth.restoreRecovery()) delay(100)
            check(accounts.state.value.session == AccountSession.Guest)
            check(interactiveAuth.signIn(email, password) == EmailAuthResult.Busy)
            check(interactiveAuth.startGoogle() == EmailAuthResult.Busy)
        }
        "auth02_update" -> {
            check(interactiveAuth.restoreRecovery())
            check(accounts.state.value.session !is AccountSession.Active)
            check(interactiveAuth.updatePassword(data.getString("replacement")) == EmailAuthResult.Accepted)
            check(interactiveAuth.updatePassword(data.getString("replacement")) == EmailAuthResult.LinkRejected)
        }
        "auth02_login" -> {
            check(interactiveAuth.signIn(email, password) == EmailAuthResult.InvalidCredentials)
            check(interactiveAuth.signIn(email, data.getString("replacement")) == EmailAuthResult.Accepted)
            val current = accounts.state.first { it.session is AccountSession.Active }.session as AccountSession.Active
            check(current.identity.email == email && current.authUserId == data.getString("authId"))
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
            FoundationAuthProbe(targetContext, entry.connection(), entry.configuration()).verifyFixtureLogout()
        }
        else -> error("Unknown AUTH-02 validation")
    }
}

private suspend fun Instrumentation.deliverEmailCallback(url: String) = withContext(Dispatchers.IO) {
    val activity = startActivitySync(Intent(targetContext, GoogleOAuthValidationActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    runOnMainSync { callActivityOnNewIntent(activity, Intent(Intent.ACTION_VIEW, url.toUri())) }
}
