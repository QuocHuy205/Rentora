package vn.rentora.app.feature.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.rentora.app.navigation.ProtectedAction
import vn.rentora.app.navigation.googleDestination
import vn.rentora.app.navigation.safeGoogleDestination
import vn.rentora.core.network.GoogleStatus

class GoogleReturnTest {
    @Test fun safeRoutesRoundTrip() {
        for (action in listOf(ProtectedAction.Notifications, ProtectedAction.Favorites, ProtectedAction.Reports)) {
            assertEquals(action to null, googleDestination(safeGoogleDestination(action, null)))
        }
        for (action in listOf(ProtectedAction.Chat, ProtectedAction.Viewing, ProtectedAction.Request, ProtectedAction.Report)) {
            assertEquals(action to "room-7", googleDestination(safeGoogleDestination(action, "room-7")))
        }
    }

    @Test fun sensitiveActionsAndUnknownDestinationsAreNeverReplayed() {
        assertNull(safeGoogleDestination(ProtectedAction.Favorite, "room-7"))
        listOf("Favorite", "Favorite/room-7", "Chat", "Chat/../private", "Reports/a", "https://example.test",
            "Request/?submit=true", "Report/room#7", "Dashboard").forEach { assertNull(googleDestination(it)) }
    }

    @Test fun googleFeedbackHasNoRawProviderDetails() {
        assertNull(googleFeedback(GoogleStatus.Waiting))
        assertNull(googleFeedback(GoogleStatus.Idle))
        assertEquals(AuthFeedback.GoogleCancelled, googleFeedback(GoogleStatus.Cancelled))
        assertEquals(AuthFeedback.GoogleFailed, googleFeedback(GoogleStatus.Failed))
        assertEquals(AuthFeedback.Retry, googleFeedback(GoogleStatus.Unavailable))
    }
}
