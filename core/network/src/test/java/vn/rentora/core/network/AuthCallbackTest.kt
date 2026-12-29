package vn.rentora.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthCallbackTest {
    @Test fun acceptsOnlyTheExpectedDestinationAndSingleCode() {
        val value = parseAuthCallback("$authRedirect?code=sample-123")
        assertTrue(value is AuthCallback.Code)
        assertEquals("sample-123", (value as AuthCallback.Code).value)
        listOf(
            "https://auth/callback?code=sample",
            "vn.rentora.app.debug://other/callback?code=sample",
            "vn.rentora.app.debug://auth:443/callback?code=sample",
            "vn.rentora.app.debug://other@auth/callback?code=sample",
            "vn.rentora.app.debug://auth/callback/other?code=sample",
            "$authRedirect?code=one&code=two",
            "$authRedirect?code=one&type=recovery",
            "$authRedirect?code=one#sb",
            "$authRedirect?code=%2F",
            "$authRedirect?code=",
            "$authRedirect#access_token=sample",
        ).forEach { assertEquals(AuthCallback.Invalid, parseAuthCallback(it)) }
    }

    @Test fun providerErrorCannotSupplyAnAuthorizationCode() {
        assertEquals(AuthCallback.Rejected, parseAuthCallback("$authRedirect?error_code=otp_expired#sb"))
        assertEquals(AuthCallback.Rejected, parseAuthCallback("$authRedirect#error=access_denied&error_code=otp_expired"))
        assertEquals(AuthCallback.Invalid, parseAuthCallback("$authRedirect?code=one&error_code=otp_expired"))
        assertEquals(AuthCallback.Invalid, parseAuthCallback("$authRedirect?error_code=otp_expired#refresh_token=sample"))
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
