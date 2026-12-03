package vn.rentora.app.validation

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class FirebaseValidationService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        if (token.isNotBlank()) Log.i("RentoraCloudSmoke", "FCM registration token changed")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["rentora_validation"] == "foreground") {
            Log.i("RentoraCloudSmoke", "FCM foreground message received")
        }
    }
}
