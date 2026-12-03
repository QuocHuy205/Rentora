package vn.rentora.app.validation

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle
import android.os.Process
import com.google.firebase.FirebaseApp
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import vn.rentora.app.BuildConfig
import vn.rentora.core.network.FoundationAuthProbe

class FoundationValidationRunner : Instrumentation() {
    private var mode: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        mode = arguments?.getString("mode")
        start()
    }

    override fun onStart() {
        val report = Bundle().apply { putInt("app_pid", Process.myPid()) }
        try {
            runBlocking {
                withTimeout(100_000) {
                    when (mode) {
                        "firebase_unconfigured" -> check(FirebaseApp.getApps(targetContext).isEmpty())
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
        val entryPoint = EntryPointAccessors.fromApplication(
            targetContext.applicationContext,
            ValidationEntryPoint::class.java,
        )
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
