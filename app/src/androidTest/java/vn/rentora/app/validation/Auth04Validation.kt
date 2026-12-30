package vn.rentora.app.validation

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dagger.hilt.android.EntryPointAccessors
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import vn.rentora.app.BuildConfig
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.auth.ProfileSaveResult
import vn.rentora.core.network.AvatarStage
import vn.rentora.core.network.AvatarUpload
import vn.rentora.core.network.EmailAuthResult
import vn.rentora.core.network.StepUpState

internal suspend fun Instrumentation.runAuth04(mode: String, socket: String?) {
    check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
    check(BuildConfig.SUPABASE_URL.trimEnd('/') == "https://mzrzxqsmdwnvkjgwejve.supabase.co")
    val entry = EntryPointAccessors.fromApplication(targetContext.applicationContext, ValidationEntryPoint::class.java)
    val auth = entry.interactiveAuth()
    val accounts = entry.sessions().accounts
    val fixture = readAuthFixture(socket, "auth04")
    val email = fixture.getString("email")
    val password = fixture.getString("password")
    check(Regex("auth04-[0-9a-f-]{36}-[ab]@example[.]test").matches(email))

    suspend fun active(): AccountSession.Active {
        val current = accounts.state.first { it.session is AccountSession.Active }.session as AccountSession.Active
        check(current.authUserId == fixture.getString("authId") && current.identity.accountId == fixture.getString("accountId"))
        check(current.identity.email == email && current.authUserId != current.identity.accountId)
        return current
    }

    suspend fun signIn() {
        accounts.state.first { it.session == AccountSession.Guest }
        check(auth.signIn(email, password) == EmailAuthResult.Accepted)
    }

    when (mode) {
        "auth04_profile" -> {
            signIn()
            val profile = active().identity
            check(!profile.profileComplete)
            check(accounts.saveProfile(" ", null) == ProfileSaveResult.InvalidInput)
            check(accounts.saveProfile("Fixture", "123") == ProfileSaveResult.InvalidInput)
            check(accounts.saveProfile("Rentora Auth Fixture", "+84912345678", profile, fixture.getString("key")) == ProfileSaveResult.Saved)
            accounts.state.first { (it.session as? AccountSession.Active)?.identity?.profileComplete == true }
            check(accounts.saveProfile("Stale", null, profile) == ProfileSaveResult.Conflict)
            check(auth.updatePassword(password) == EmailAuthResult.Busy)
        }
        "auth04_avatar" -> {
            val profile = active().identity
            check(profile.phone == "+84912345678")
            val bytes = ByteArrayOutputStream().use {
                val image = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                image.eraseColor(0xff008866.toInt())
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
            val stages = mutableListOf<AvatarStage>()
            val result = accounts.uploadAvatar(profile, AvatarUpload(bytes, "image/png")) { stages.add(it) }
            if (result != ProfileSaveResult.Saved) {
                sendStatus(2, android.os.Bundle().apply { putString("avatar_stage", "${stages.lastOrNull()}_$result") })
                error("Upload rejected")
            }
            check(stages == AvatarStage.entries)
            accounts.state.first { (it.session as? AccountSession.Active)?.identity?.avatarId != null }
            val avatar = checkNotNull(accounts.readAvatar(active().identity))
            check(BitmapFactory.decodeByteArray(avatar, 0, avatar.size).width == 8)
        }
        "auth04_delete" -> {
            check(email.endsWith("-a@example.test"))
            val current = active()
            val profile = current.identity
            val key = fixture.getString("key")
            check(accounts.requestDeletion(profile, false, key) == ProfileSaveResult.InvalidInput)
            check(accounts.requestDeletion(profile, true, key) == ProfileSaveResult.StepUp)
            check(!auth.stepUp.verifyPassword("wrong-subject", password))
            check(!auth.stepUp.verifyPassword(current.authUserId, "incorrect-$password"))
            check(auth.stepUp.verifyPassword(current.authUserId, password))
            check(auth.stepUp.state.value == StepUpState.Verified)
            check(active().identity.accountId == profile.accountId)
            check(accounts.requestDeletion(profile, true, key) == ProfileSaveResult.Saved)
            accounts.state.first { (it.session as? AccountSession.Restricted)?.pendingDeletion == true }
            check(accounts.saveProfile("Denied", null) == ProfileSaveResult.Denied)
            check(accounts.requestDeletion(profile, true, key) == ProfileSaveResult.Denied)
            check(accounts.readAvatar(profile) == null)
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
        }
        "auth04_password" -> {
            check(email.endsWith("-b@example.test"))
            signIn()
            val current = active()
            val replacement = fixture.getString("replacement")
            check(current.identity.avatarId == null)
            check(accounts.changePassword(current.identity, replacement) == ProfileSaveResult.StepUp)
            check(auth.stepUp.verifyPassword(current.authUserId, password))
            check(accounts.changePassword(current.identity, replacement) == ProfileSaveResult.Saved)
            accounts.state.first { it.session == AccountSession.Guest }
            check(auth.signIn(email, password) == EmailAuthResult.InvalidCredentials)
            check(auth.signIn(email, replacement) == EmailAuthResult.Accepted)
            active()
        }
        "auth04_revoked" -> {
            check(email.endsWith("-b@example.test"))
            accounts.state.first { it.session == AccountSession.Ended }
            // A rejected SDK session must no longer block sign-in. No explicit logout here.
            withTimeout(15_000) {
                var result = auth.signIn(email, password)
                while (result == EmailAuthResult.Busy) {
                    delay(100)
                    result = auth.signIn(email, password)
                }
                check(result == EmailAuthResult.Accepted)
            }
            accounts.state.first { it.session == AccountSession.Restricted(false) }
            accounts.signOut()
            accounts.state.first { it.session == AccountSession.Guest }
        }
        else -> error("Unknown AUTH-04 case")
    }
}
