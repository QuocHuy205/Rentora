package vn.rentora.app.validation

import android.app.Instrumentation
import android.net.LocalServerSocket
import android.os.Bundle
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.rentora.app.BuildConfig
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.auth.ProfileSaveResult
import vn.rentora.core.network.FoundationAuthProbe

internal suspend fun Instrumentation.runAuth01(mode: String, socketName: String?) {
    check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
    val entry = EntryPointAccessors.fromApplication(targetContext.applicationContext, ValidationEntryPoint::class.java)
    val accounts = entry.sessions().accounts
    val probe = FoundationAuthProbe(targetContext, entry.connection(), entry.configuration())
    probe.initialize()

    suspend fun active() = accounts.state.first { it.session is AccountSession.Active }.session as AccountSession.Active

    when (mode) {
        "auth01_guest" -> {
            accounts.state.first { it.session == AccountSession.Guest }
            probe.verifyFixtureLogout()
        }
        "auth01_sign_in" -> {
            val fixture = readAuthFixture(socketName, "auth01")
            probe.openFixtureSession(fixture.credential())
            val session = active()
            check(session.authUserId == fixture.getString("authId"))
            check(session.identity.accountId == fixture.getString("accountId"))
            check(!session.identity.profileComplete)
            check(accounts.saveProfile("Rentora Auth Fixture", null) == ProfileSaveResult.Saved)
            accounts.state.first { (it.session as? AccountSession.Active)?.identity?.profileComplete == true }
        }
        "auth01_restore" -> {
            val session = active()
            check(session.identity.name == "Rentora Auth Fixture")
            probe.rotateFixtureSession()
            accounts.state.first { (it.session as? AccountSession.Active)?.identity?.profileComplete == true }
        }
        "auth01_offline" -> accounts.state.first { it.session == AccountSession.Unavailable }
        "auth01_switch" -> {
            val fixture = readAuthFixture(socketName, "auth01")
            val previous = active()
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
            probe.verifyFixtureLogout()
            probe.openFixtureSession(fixture.credential())
            val next = active()
            check(next.authUserId == fixture.getString("authId") && next.authUserId != previous.authUserId)
            check(next.identity.accountId == fixture.getString("accountId") && next.identity.accountId != previous.identity.accountId)
            check(!next.identity.profileComplete)
        }
        "auth01_restricted" -> {
            val restricted = accounts.state.first { it.session is AccountSession.Restricted }.session as AccountSession.Restricted
            check(!restricted.pendingDeletion)
            check(accounts.saveProfile("Restricted fixture", null) == ProfileSaveResult.Denied)
        }
        "auth01_revoked" -> {
            accounts.state.first { it.session == AccountSession.Ended }
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
            probe.verifyFixtureLogout()
        }
        else -> error("Unknown AUTH-01 validation")
    }
}

internal suspend fun Instrumentation.readAuthFixture(socketName: String?, lane: String): JSONObject = withContext(Dispatchers.IO) {
    val name = checkNotNull(socketName)
    check(name.matches(Regex("rentora-${Regex.escape(lane)}-[a-f0-9]{32}")))
    LocalServerSocket(name).use { server ->
        sendStatus(2, Bundle().apply { putString("fixture_ready", "true") })
        server.accept().use { socket ->
            socket.soTimeout = 10_000
            JSONObject(checkNotNull(socket.inputStream.bufferedReader().readLine()))
        }
    }
}

private fun JSONObject.credential() = FoundationAuthProbe.Credential(
    getString("email"), getString("password"), getString("authId"),
)
