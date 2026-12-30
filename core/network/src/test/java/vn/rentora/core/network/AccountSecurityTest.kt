package vn.rentora.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSecurityTest {
    @Test fun cancelledGoogleGrantCannotAuthorizeAnotherAttemptOrNavigation() {
        val pending = PendingRedirect(RedirectPurpose.GoogleStepUp, null, "verifier", 1, 100, attemptId = "first")
        assertTrue(pending.matchesAttempt("first"))
        assertFalse(pending.matchesAttempt("second"))
        assertFalse(pending.matchesAttempt(null))
        assertFalse(PendingRedirect(RedirectPurpose.Google, null, "digest", 1, 100, "first").matchesAttempt("first"))
        assertFalse(PendingRedirect(RedirectPurpose.GoogleStepUp, null, "digest", 1, 100, "page", "first")
            .matchesAttempt("first"))
    }

    @Test fun proofRequiresSameProviderSubjectAndOriginalSession() {
        assertTrue(matchesStepUp("a", "a", true))
        assertFalse(matchesStepUp("a", "b", true))
        assertFalse(matchesStepUp("a", "a", false))
        assertFalse(matchesStepUp(null, null, true))
    }

    @Test fun googleStepUpIsSeparateFromEmailAndExpires() {
        val pending = PendingRedirect(RedirectPurpose.GoogleStepUp, null, "verifier", 1, 100)
        assertTrue(pending.google)
        assertFalse(pending.acceptsIdentity(null, listOf("email"), true))
        assertFalse(pending.acceptsIdentity(null, listOf("google"), false))
        assertFalse(pending.validAt(100))
        assertFalse(PendingRedirect(RedirectPurpose.GoogleStepUp, "a@example.test", "digest", 1, 100).validAt(50))
    }

    @Test fun signedAvatarMustBeRelativeAndMatchExactReadyObject() {
        val asset = "00000000-0000-0000-0000-000000000001"
        val path = "/storage/v1/object/sign/profile-media/ready/$asset?token=fixture"
        assertTrue(avatarPath(asset, path))
        listOf("https://example.test$path", "/$path", path.replace("ready", "staged"),
            path.replace("profile-media", "listing-media"), path.replace(asset, asset.dropLast(1) + "2"),
            "$path&redirect=any", "$path#extra").forEach { assertFalse(avatarPath(asset, it)) }
    }

    @Test fun avatarSizeMimeAndIntentBoundaries() {
        assertFalse(AvatarUpload(byteArrayOf(), "image/jpeg").valid())
        assertFalse(AvatarUpload(ByteArray(MaxAvatarBytes + 1), "image/png").valid())
        assertFalse(AvatarUpload(byteArrayOf(1), "application/pdf").valid())
        val photo = AvatarUpload(ByteArray(MaxAvatarBytes), "image/png")
        assertTrue(photo.valid())
        assertFalse(photo.intentKey == photo.attachKey)
    }

    @Test fun ordinaryForbiddenIsNotStepUp() {
        assertEquals(IdentityFailure.Forbidden, identityFailure(403, "FORBIDDEN").kind)
        assertEquals(IdentityFailure.StepUp, identityFailure(403, "STEP_UP_REQUIRED").kind)
        assertEquals(IdentityFailure.Conflict, identityFailure(409).kind)
        assertEquals(IdentityFailure.Unavailable, identityFailure(503).kind)
    }
}
