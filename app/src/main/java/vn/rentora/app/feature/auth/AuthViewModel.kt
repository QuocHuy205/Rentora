package vn.rentora.app.feature.auth

import android.util.Patterns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.rentora.app.BuildConfig

enum class AuthPage {
    SignIn,
    SignUp,
    ForgotPassword,
    CheckEmail,
    NewPassword,
    PasswordChanged,
    Authenticating,
    LinkExpired,
    SessionExpired,
    EmailVerified,
}

internal enum class AuthEmailPurpose { Verification, Recovery }

internal enum class AuthFieldError { EmailRequired, InvalidEmail, PasswordRequired, WeakPassword }

internal data class AuthUiState(
    val page: AuthPage,
    val email: String,
    val emailPurpose: AuthEmailPurpose,
    val emailError: AuthFieldError? = null,
    val passwordError: AuthFieldError? = null,
    val showEmailPreview: Boolean = false,
    val showResendNotice: Boolean = false,
    val signedIn: Boolean = false,
)

internal class AuthViewModel(
    initialPage: AuthPage,
    mockEnabled: Boolean,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    val canSimulate = BuildConfig.DEBUG && mockEnabled
    private val mutableState = MutableStateFlow(
        AuthUiState(
            page = savedState.get<String>("auth_page")?.let(AuthPage::valueOf) ?: initialPage,
            email = savedState.get<String>("auth_email").orEmpty(),
            emailPurpose = savedState.get<String>("auth_email_purpose")?.let(AuthEmailPurpose::valueOf)
                ?: AuthEmailPurpose.Verification,
        ),
    )
    val state = mutableState.asStateFlow()

    private var pendingSimulation: Job? = null

    fun editEmail(value: String) {
        savedState["auth_email"] = value
        mutableState.update { it.copy(email = value, emailError = null, showResendNotice = false) }
    }

    fun clearPasswordError() {
        mutableState.update { it.copy(passwordError = null) }
    }

    fun navigateTo(page: AuthPage) {
        pendingSimulation?.cancel()
        savedState["auth_page"] = page.name
        showPage(page)
    }

    private fun showPage(page: AuthPage) {
        mutableState.update {
            it.copy(
                page = page,
                emailError = null,
                passwordError = null,
                showEmailPreview = false,
                showResendNotice = false,
                signedIn = false,
            )
        }
    }

    fun submit(password: String) {
        if (!canSimulate) return
        val current = state.value
        val emailError = when {
            current.page == AuthPage.NewPassword -> null
            current.email.isBlank() -> AuthFieldError.EmailRequired
            !Patterns.EMAIL_ADDRESS.matcher(current.email.trim()).matches() -> AuthFieldError.InvalidEmail
            else -> null
        }
        val passwordError = when (current.page) {
            AuthPage.SignIn -> AuthFieldError.PasswordRequired.takeIf { password.isBlank() }
            AuthPage.SignUp, AuthPage.NewPassword -> AuthFieldError.WeakPassword.takeUnless {
                password.length >= 8 && password.any(Char::isLetter) && password.any(Char::isDigit)
            }
            else -> null
        }
        if (emailError != null || passwordError != null) {
            mutableState.update { it.copy(emailError = emailError, passwordError = passwordError) }
            return
        }

        when (current.page) {
            AuthPage.SignIn -> signIn()
            AuthPage.SignUp -> checkEmail(AuthEmailPurpose.Verification)
            AuthPage.ForgotPassword -> checkEmail(AuthEmailPurpose.Recovery)
            AuthPage.NewPassword -> simulateThen(AuthPage.PasswordChanged)
            else -> Unit
        }
    }

    fun signInWithGoogle() {
        if (canSimulate) signIn()
    }

    fun openEmailPreview() {
        if (canSimulate) mutableState.update { it.copy(showEmailPreview = true) }
    }

    fun dismissEmailPreview() {
        mutableState.update { it.copy(showEmailPreview = false) }
    }

    fun followEmailLink() {
        if (!canSimulate) return
        val destination = when (state.value.emailPurpose) {
            AuthEmailPurpose.Verification -> AuthPage.EmailVerified
            AuthEmailPurpose.Recovery -> AuthPage.NewPassword
        }
        simulateThen(destination)
    }

    fun resend() {
        if (!canSimulate) return
        val purpose = state.value.emailPurpose
        if (state.value.page == AuthPage.LinkExpired) {
            if (state.value.email.isBlank()) {
                navigateTo(
                    if (purpose == AuthEmailPurpose.Recovery) AuthPage.ForgotPassword else AuthPage.SignUp,
                )
                return
            }
            navigateTo(AuthPage.CheckEmail)
        }
        mutableState.update { it.copy(showResendNotice = true) }
    }

    fun consumeSignedIn() {
        mutableState.update { it.copy(signedIn = false) }
    }

    private fun checkEmail(purpose: AuthEmailPurpose) {
        savedState["auth_email_purpose"] = purpose.name
        mutableState.update { it.copy(emailPurpose = purpose) }
        simulateThen(AuthPage.CheckEmail)
    }

    private fun signIn() = simulateThen(destination = null)

    private fun simulateThen(destination: AuthPage?) {
        pendingSimulation?.cancel()
        showPage(AuthPage.Authenticating)
        pendingSimulation = viewModelScope.launch {
            delay(800)
            pendingSimulation = null
            if (destination == null) {
                mutableState.update { it.copy(signedIn = true) }
            } else {
                navigateTo(destination)
            }
        }
    }
}
