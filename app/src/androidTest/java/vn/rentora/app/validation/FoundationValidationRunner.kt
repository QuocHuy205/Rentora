package vn.rentora.app.validation

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle
import android.os.Process
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.messaging.FirebaseMessaging
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import vn.rentora.app.BuildConfig
import vn.rentora.core.network.FoundationAuthProbe
import vn.rentora.core.network.GoogleOAuthProbe
import vn.rentora.core.network.HostedEmailAuthProbe

class FoundationValidationRunner : Instrumentation() {
    private var mode: String? = null
    private var fixtureSocket: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        mode = arguments?.getString("mode")
        fixtureSocket = arguments?.getString("fixture_socket")
        start()
    }

    override fun onStart() {
        val report = Bundle().apply { putInt("app_pid", Process.myPid()) }
        try {
            runBlocking {
                withTimeout(if (mode == "mvp_owner") 240_000 else 100_000) {
                    when (mode) {
                        "firebase_unconfigured" -> check(FirebaseApp.getApps(targetContext).isEmpty())
                        "cloud_health" -> check(BuildConfig.RENTORA_ENVIRONMENT == "dev" &&
                            entryPoint().connection().checkAuthHealth())
                        "cloud_offline" -> check(BuildConfig.RENTORA_ENVIRONMENT == "dev" &&
                            !entryPoint().connection().checkAuthHealth())
                        "auth01_guest", "auth01_sign_in", "auth01_restore", "auth01_offline",
                        "auth01_switch", "auth01_restricted", "auth01_revoked" -> runAuth01(mode.orEmpty(), fixtureSocket)
                        "auth02_signup", "auth02_resend", "auth02_rejected", "auth02_confirm",
                        "auth02_recover", "auth02_recovery_callback", "auth02_update", "auth02_login" ->
                            runAuth02(mode.orEmpty(), fixtureSocket)
                        "auth03_begin", "auth03_cancel", "auth03_denied", "auth03_failure", "auth03_offline",
                        "auth03_first", "auth03_repeat" -> runAuth03(mode.orEmpty())
                        "auth04_profile", "auth04_avatar", "auth04_delete", "auth04_password", "auth04_revoked" ->
                            runAuth04(mode.orEmpty(), fixtureSocket)
                        "mvp_owner", "mvp_public", "mvp_favorites", "mvp_revoked", "mvp_archive", "mvp_offline",
                        "mvp_rooms", "mvp_finance" ->
                            runMarketplace(mode.orEmpty(), fixtureSocket)
                        "local_health" -> check(BuildConfig.RENTORA_ENVIRONMENT == "local" &&
                            entryPoint().connection().checkAuthHealth())
                        "google_restore" -> GoogleOAuthProbe(entryPoint().connection()).verifyRestoredSession()
                        "hosted_email_signup", "hosted_email_verify",
                        "hosted_email_recover", "hosted_email_reset" -> verifyHostedEmail()
                        "firebase_configured" -> check(FirebaseApp.getApps(targetContext).size == 1)
                        "firebase_token" -> registerFirebaseTestToken()
                        "firebase_cleanup" -> cleanFirebaseTestState()
                        "firebase_crash" -> forceFirebaseTestCrash()
                        "firebase_send_crash" -> submitFirebaseTestCrash()
                        "notification_denied" -> verifyNotification(granted = false)
                        "notification_granted" -> verifyNotification(granted = true)
                        else -> verifyAuth()
                    }
                }
            }
            report.putString("validation", "PASS")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Exception) {
            // Auth exception messages can contain endpoint data. Report the type only.
            report.putString("validation", "FAIL")
            report.putString("failure_type", failure.javaClass.simpleName)
            report.putString("failure_at", failure.stackTrace.firstOrNull {
                it.className.startsWith("vn.rentora.")
            }?.let { "${it.methodName}:${it.lineNumber}" })
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private suspend fun verifyAuth() {
        check(BuildConfig.RENTORA_ENVIRONMENT == "local")
        // The host injects disposable fixture credentials over stdin into no-backup storage.
        val fixtures = JSONObject(File(targetContext.noBackupFilesDir, "foundation-validation.json").readText())
        val entryPoint = entryPoint()
        val probe = FoundationAuthProbe(targetContext, entryPoint.connection(), entryPoint.configuration())
        probe.initialize()
        when (mode) {
            "sign_in" -> probe.signIn(fixtures.credential("a"), fixtures.credential("unverified"))
            "restore_switch" -> probe.switchAccount(fixtures.credential("a"), fixtures.credential("b"))
            "offline" -> probe.assertOffline(fixtures.credential("b"))
            "reconnected" -> probe.verifyRestored(fixtures.credential("b"))
            "revoked" -> probe.rejectRevokedThenClear(fixtures.credential("b"))
            "expired" -> probe.validateExpired(fixtures.credential("a"))
            else -> error("Unknown validation mode")
        }
    }

    private fun entryPoint() = EntryPointAccessors.fromApplication(
        targetContext.applicationContext,
        ValidationEntryPoint::class.java,
    )

    private suspend fun verifyHostedEmail() {
        check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
        val file = File(targetContext.noBackupFilesDir, "hosted-email-validation.json")
        val credentials = JSONObject(file.readText())
        val address = credentials.getString("email")
        val entry = entryPoint()
        val probe = HostedEmailAuthProbe(entry.connection(), entry.interactiveAuth())
        try {
            when (mode) {
                "hosted_email_signup" -> probe.signUp(address, credentials.getString("password"))
                "hosted_email_verify" -> probe.verifyAndSignIn(address, credentials.getString("password"))
                "hosted_email_recover" -> probe.recover(address)
                "hosted_email_reset" -> probe.resetAndSignIn(
                    address, credentials.getString("password"), credentials.getString("newPassword"),
                )
            }
        } finally {
            if (mode == "hosted_email_reset") file.delete()
        }
    }

    private fun registerFirebaseTestToken() {
        check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
        val messaging = FirebaseMessaging.getInstance()
        check(!messaging.isAutoInitEnabled)
        val token = Tasks.await(messaging.token, 30, TimeUnit.SECONDS)
        check(token.isNotBlank())
        File(targetContext.noBackupFilesDir, "foundation-fcm-token").writeText(token)
        targetContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("rentora_cloud_smoke", "Kiểm chứng FCM", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun cleanFirebaseTestState() {
        val messaging = FirebaseMessaging.getInstance()
        try {
            Tasks.await(messaging.deleteToken(), 30, TimeUnit.SECONDS)
        } finally {
            File(targetContext.noBackupFilesDir, "foundation-fcm-token").delete()
            targetContext.getSystemService(NotificationManager::class.java)
                .deleteNotificationChannel("rentora_cloud_smoke")
        }
        check(!messaging.isAutoInitEnabled)
    }

    private fun forceFirebaseTestCrash() {
        check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
        FirebaseCrashlytics.getInstance()
        runOnMainSync { error("Rentora Development synthetic Crashlytics verification") }
    }

    private suspend fun submitFirebaseTestCrash() {
        check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
        val crashlytics = FirebaseCrashlytics.getInstance()
        check(crashlytics.didCrashOnPreviousExecution())
        check(Tasks.await(crashlytics.checkForUnsentReports(), 20, TimeUnit.SECONDS))
        crashlytics.sendUnsentReports()
        // The runner can terminate the app process at finish; keep it alive for the async upload.
        delay(30_000)
    }

    private fun JSONObject.credential(name: String): FoundationAuthProbe.Credential {
        val value = getJSONObject(name)
        return FoundationAuthProbe.Credential(value.getString("email"), value.getString("password"), value.getString("id"))
    }

    private fun verifyNotification(granted: Boolean) {
        val manager = targetContext.getSystemService(NotificationManager::class.java)
        val channelId = "foundation_validation"
        val notificationId = 481
        manager.createNotificationChannel(
            NotificationChannel(channelId, "Kiểm chứng nền tảng", NotificationManager.IMPORTANCE_DEFAULT),
        )
        try {
            check(manager.getNotificationChannel(channelId) != null)
            check(manager.areNotificationsEnabled() == granted)
            if (granted) {
                manager.notify(
                    notificationId,
                    Notification.Builder(targetContext, channelId)
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle("Kiểm chứng Rentora")
                        .build(),
                )
                check(manager.activeNotifications.any { it.id == notificationId })
            }
        } finally {
            manager.cancel(notificationId)
            manager.deleteNotificationChannel(channelId)
        }
    }
}
