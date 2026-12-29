package vn.rentora.app.validation

import android.app.Instrumentation
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import vn.rentora.app.BuildConfig
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.core.network.AuthRedirectResult
import vn.rentora.core.network.EmailAuthResult
import vn.rentora.core.network.GoogleOAuthProbe
import vn.rentora.core.network.GoogleStatus
import vn.rentora.core.network.authRedirect

internal suspend fun Instrumentation.runAuth03(mode: String) {
    val entry = EntryPointAccessors.fromApplication(targetContext.applicationContext, ValidationEntryPoint::class.java)
    val auth = entry.interactiveAuth()
    val accounts = entry.sessions().accounts
    val stale = "$authRedirect?code=synthetic-expired"
    if (mode == "auth03_first" || mode == "auth03_repeat") {
        check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
        val active = accounts.state.first { it.session is AccountSession.Active }.session as AccountSession.Active
        check(active.authUserId != active.identity.accountId)
        check(auth.startGoogle() == EmailAuthResult.Busy)
        check(auth.handleRedirect(stale) == AuthRedirectResult.Ignored)
        check(accounts.state.value.session == active)
        GoogleOAuthProbe(entry.connection()).checkGoogleIdentity(
            targetContext, active.authUserId, active.identity.accountId, mode == "auth03_repeat",
        )
        if (mode == "auth03_first") {
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
        }
        return
    }

    check(BuildConfig.RENTORA_ENVIRONMENT == "local")
    accounts.state.first { it.session == AccountSession.Guest }
    when (mode) {
        "auth03_begin" -> {
            check(auth.startGoogle("Favorites") == EmailAuthResult.Accepted)
            check(auth.startGoogle() == EmailAuthResult.Busy)
            check(auth.handleRedirect("$authRedirect?code=invalid&type=recovery") == AuthRedirectResult.Ignored)
            check(auth.sendRecovery("ignored@example.test") == EmailAuthResult.Busy)
            check(auth.google.value == GoogleStatus.Waiting)
        }
        "auth03_cancel" -> {
            check(!auth.restoreRecovery())
            check(auth.google.value == GoogleStatus.Waiting)
            check(auth.cancelGoogle() == EmailAuthResult.Accepted)
            check(auth.google.value == GoogleStatus.Idle)
            check(auth.handleRedirect(stale) == AuthRedirectResult.Ignored)
        }
        "auth03_denied", "auth03_failure", "auth03_offline" -> {
            check(auth.startGoogle() == EmailAuthResult.Accepted)
            val (url, status) = when (mode) {
                "auth03_denied" -> "$authRedirect?error=access_denied" to GoogleStatus.Cancelled
                "auth03_failure" -> "$authRedirect?error=server_error" to GoogleStatus.Failed
                else -> stale to GoogleStatus.Unavailable
            }
            check(auth.handleRedirect(url) == AuthRedirectResult.Application)
            check(auth.google.value == status)
            check(auth.handleRedirect(url) == AuthRedirectResult.Ignored)
        }
        else -> error("Unknown AUTH-03 validation")
    }
    check(accounts.state.value.session == AccountSession.Guest)
    check(auth.googleReturn.value == null && auth.landing.value == null)
}
