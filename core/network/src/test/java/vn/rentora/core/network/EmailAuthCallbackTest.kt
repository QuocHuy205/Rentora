package vn.rentora.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailAuthCallbackTest {
    @Test fun acceptsOnlyTheExpectedDestinationAndSingleCode() {
        val value = parseEmailAuthCallback("$emailAuthRedirect?code=sample-123")
        assertTrue(value is EmailAuthCallback.Code)
        assertEquals("sample-123", (value as EmailAuthCallback.Code).value)
        listOf(
            "https://auth/callback?code=sample",
            "vn.rentora.app.debug://other/callback?code=sample",
            "vn.rentora.app.debug://auth:443/callback?code=sample",
            "vn.rentora.app.debug://other@auth/callback?code=sample",
            "vn.rentora.app.debug://auth/callback/other?code=sample",
            "$emailAuthRedirect?code=one&code=two",
            "$emailAuthRedirect?code=one&type=recovery",
            "$emailAuthRedirect?code=one#sb",
            "$emailAuthRedirect?code=%2F",
            "$emailAuthRedirect?code=",
            "$emailAuthRedirect#access_token=sample",
        ).forEach { assertEquals(EmailAuthCallback.Invalid, parseEmailAuthCallback(it)) }
    }

    @Test fun providerErrorCannotSupplyAnAuthorizationCode() {
        assertEquals(EmailAuthCallback.Rejected, parseEmailAuthCallback("$emailAuthRedirect?error_code=otp_expired#sb"))
        assertEquals(EmailAuthCallback.Rejected, parseEmailAuthCallback("$emailAuthRedirect#error=access_denied&error_code=otp_expired"))
        assertEquals(EmailAuthCallback.Invalid, parseEmailAuthCallback("$emailAuthRedirect?code=one&error_code=otp_expired"))
        assertEquals(EmailAuthCallback.Invalid, parseEmailAuthCallback("$emailAuthRedirect?error_code=otp_expired#refresh_token=sample"))
    }

    @Test fun authErrorsAreTypedWithoutTheirProviderDescriptions() {
        assertEquals(EmailAuthResult.InvalidCredentials, emailAuthFailure(400, "invalid_credentials"))
        assertEquals(EmailAuthResult.VerificationRequired, emailAuthFailure(400, "email_not_confirmed"))
        assertEquals(EmailAuthResult.RateLimited, emailAuthFailure(429, "over_email_send_rate_limit"))
        assertEquals(EmailAuthResult.InvalidPassword, emailAuthFailure(422, "same_password", recovery = true))
        assertEquals(EmailAuthResult.Unavailable, emailAuthFailure(503, null))
        assertEquals(EmailAuthResult.LinkRejected, emailAuthFailure(403, "session_not_found", recovery = true))
    }
}
