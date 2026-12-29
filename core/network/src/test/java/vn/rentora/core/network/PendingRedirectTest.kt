package vn.rentora.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingRedirectTest {
    private val google = PendingRedirect(RedirectPurpose.Google, null, "digest", 100L, 200L)

    @Test fun pendingWindowRejectsClockRollbackAndExpiry() {
        assertFalse(google.validAt(99))
        assertTrue(google.validAt(100))
        assertTrue(google.validAt(199))
        assertFalse(google.validAt(200))
        assertFalse(PendingRedirect(RedirectPurpose.Google, null, "digest", 1, 900000).validAt(100))
    }

    @Test fun purposesCannotBeInterchanged() {
        assertFalse(PendingRedirect(RedirectPurpose.Google, "a@example.test", "digest", 1, 20).validAt(5))
        assertFalse(PendingRedirect(RedirectPurpose.Recovery, null, "digest", 1, 20).validAt(5))
        assertFalse(PendingRedirect(RedirectPurpose.Verification, "a@example.test", "digest", 1, 20, "Reports").validAt(5))
        assertFalse(PendingRedirect(RedirectPurpose.Google, null, "", 1, 20).validAt(5))
    }

    @Test fun requiresConfirmedGoogleIdentityInProviderResponse() {
        assertFalse(google.acceptsIdentity(null, listOf("email"), true))
        assertFalse(google.acceptsIdentity(null, listOf("google"), false))
        assertTrue(google.acceptsIdentity(null, listOf("google"), true))
        assertTrue(google.acceptsIdentity(null, listOf("email", "google"), true))
    }

    @Test fun emailStillRequiresMatchingRecipientEvenWithLinkedIdentity() {
        val reset = PendingRedirect(RedirectPurpose.Recovery, "a@example.test", "digest", 1, 20)
        assertFalse(reset.acceptsIdentity("b@example.test", listOf("google"), true))
        assertTrue(reset.acceptsIdentity("A@example.test", listOf("email", "google"), true))
    }

    @Test fun cancellationAndInvalidCallbackAreDistinct() {
        assertEquals(AuthCallback.Cancelled, parseAuthCallback("$authRedirect?error=access_denied"))
        assertEquals(AuthCallback.Invalid, parseAuthCallback("$authRedirect?error=access_denied&code=abc"))
        assertEquals(AuthCallback.Invalid, parseAuthCallback("$authRedirect?code=abc&provider=google"))
        assertEquals(AuthCallback.Invalid, parseAuthCallback("$authRedirect?code=abc#access_token=abc"))
        assertEquals(AuthCallback.Invalid, parseAuthCallback("$authRedirect?code=" + "a".repeat(513)))
    }
}
