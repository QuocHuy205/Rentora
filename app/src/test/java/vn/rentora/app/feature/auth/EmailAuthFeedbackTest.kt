package vn.rentora.app.feature.auth

import org.junit.Assert.assertEquals
import org.junit.Test
import vn.rentora.core.network.EmailAuthResult

class EmailAuthFeedbackTest {
    @Test fun credentialErrorsDoNotExposeProviderCode() {
        assertEquals(AuthFeedback.Credentials, authFeedback(EmailAuthResult.InvalidCredentials))
        assertEquals(AuthFeedback.Credentials, authFeedback(EmailAuthResult.VerificationRequired))
    }

    @Test fun recoverableFailuresHaveActionableFeedback() {
        assertEquals(AuthFeedback.RateLimit, authFeedback(EmailAuthResult.RateLimited))
        assertEquals(AuthFeedback.Retry, authFeedback(EmailAuthResult.Unavailable))
        assertEquals(AuthFeedback.Password, authFeedback(EmailAuthResult.InvalidPassword))
    }
}
