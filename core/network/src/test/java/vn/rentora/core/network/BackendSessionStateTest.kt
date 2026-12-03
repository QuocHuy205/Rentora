package vn.rentora.core.network

import io.github.jan.supabase.auth.status.SessionStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class BackendSessionStateTest {
    @Test
    fun restoringSessionIsNotTreatedAsSignedOut() {
        assertEquals(BackendSessionState.Initializing, SessionStatus.Initializing.toBackendState())
    }

    @Test
    fun absentOrSignedOutSessionExposesSameUiState() {
        assertEquals(BackendSessionState.SignedOut, SessionStatus.NotAuthenticated().toBackendState())
        assertEquals(BackendSessionState.SignedOut, SessionStatus.NotAuthenticated(isSignOut = true).toBackendState())
    }
}
