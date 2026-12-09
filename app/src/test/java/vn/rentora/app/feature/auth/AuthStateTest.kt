package vn.rentora.app.feature.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthStateTest {
    @Test
    fun expiredSessionAndVerifiedStatesCanOnlyBeRestoredInTheMock() {
        listOf(AuthPage.SessionExpired, AuthPage.EmailVerified, AuthPage.PasswordChanged).forEach { page ->
            assertEquals(AuthPage.SignIn, restoreAuthPage(page, false, "", AuthEmailPurpose.Verification))
            assertEquals(page, restoreAuthPage(page, true, "", AuthEmailPurpose.Verification))
        }
    }

    @Test
    fun recoveryCannotRestoreNewPasswordWithoutARecoveryAddressAndPurpose() {
        val address = "rentora-test@example.invalid"
        assertEquals(AuthPage.SignUp, restoreAuthPage(AuthPage.NewPassword, true, address, AuthEmailPurpose.Verification))
        assertEquals(AuthPage.ForgotPassword, restoreAuthPage(AuthPage.NewPassword, true, "", AuthEmailPurpose.Recovery))
        assertEquals(AuthPage.NewPassword, restoreAuthPage(AuthPage.NewPassword, true, address, AuthEmailPurpose.Recovery))
    }

    @Test
    fun emptyAndWeakPasswordsHaveDifferentMessagesAndSignInDoesNotRecheckStrength() {
        assertEquals(AuthFieldError.PasswordRequired, authPasswordError(AuthPage.SignUp, ""))
        assertEquals(AuthFieldError.WeakPassword, authPasswordError(AuthPage.NewPassword, "lettersOnly"))
        assertNull(authPasswordError(AuthPage.NewPassword, "lettersAnd1"))
        assertNull(authPasswordError(AuthPage.SignIn, "legacy"))
        assertNull(authPasswordError(AuthPage.ForgotPassword, ""))
    }
}
