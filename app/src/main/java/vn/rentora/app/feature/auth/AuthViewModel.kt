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
internal enum class AuthEmailNotice { Resent, VerificationRequired }
internal enum class AuthWork { SigningIn, SendingEmail, CheckingLink, ChangingPassword }

internal enum class AuthFieldError { EmailRequired, InvalidEmail, PasswordRequired, WeakPassword }

internal class MockEmailVerification(private val savedState: SavedStateHandle) {
    private var pending: List<String>
        get() = savedState.get<ArrayList<String>>("rentora.mock.unverified_email").orEmpty()
        set(value) { savedState["rentora.mock.unverified_email"] = ArrayList(value) }

    fun start(email: String) { pending = (pending + email.lowercase()).distinct() }

    fun requiresVerification(email: String): Boolean = email.lowercase() in pending

    fun complete(email: String) { pending = pending - email.lowercase() }
}

internal data class AuthUiState(
    val page: AuthPage,
    val email: String,
    val emailPurpose: AuthEmailPurpose,
    val emailError: AuthFieldError? = null,
    val passwordError: AuthFieldError? = null,
    val showEmailPreview: Boolean = false,
    val emailNotice: AuthEmailNotice? = null,
    val work: AuthWork? = null,
    val signedIn: Boolean = false,
) {
    val visiblePage: AuthPage get() = if (work == null) page else AuthPage.Authenticating
}

internal class AuthViewModel(
    initialPage: AuthPage,
    mockEnabled: Boolean,
    private val savedState: SavedStateHandle,
    private val verification: MockEmailVerification,
) : ViewModel() {
    val canSimulate = BuildConfig.DEBUG && mockEnabled
    private val restoredEmail = savedState.get<String>("auth_email").orEmpty()
    private val restoredPurpose = AuthEmailPurpose.entries.firstOrNull { it.name == savedState.get<String>("auth_email_purpose") }
        ?: AuthEmailPurpose.Verification
    private val restoredPage = AuthPage.entries.firstOrNull { it.name == savedState.get<String>("auth_page") }
        ?: initialPage
    private val mutableState = MutableStateFlow(
        AuthUiState(
            page = restoreAuthPage(restoredPage, canSimulate, restoredEmail, restoredPurpose),
            email = restoredEmail,
            emailPurpose = restoredPurpose,
        ),
    )
    val state = mutableState.asStateFlow()

    private var pendingSimulation: Job? = null

    fun editEmail(value: String) {
        savedState["auth_email"] = value
        mutableState.update { it.copy(email = value, emailError = null, emailNotice = null) }
    }

    fun clearPasswordError() {
        mutableState.update { it.copy(passwordError = null) }
    }

    fun navigateTo(page: AuthPage) {
        if (!page.isEntryPage) return
        cancelWork()
        showPage(page)
    }

    fun cancelWork() {
        pendingSimulation?.cancel()
        pendingSimulation = null
        mutableState.update { it.copy(work = null) }
    }

    private fun showPage(page: AuthPage, emailNotice: AuthEmailNotice? = null, signedIn: Boolean = false) {
        savedState["auth_page"] = page.name
        mutableState.update {
            it.copy(
                page = page,
                emailError = null,
                passwordError = null,
                showEmailPreview = false,
                emailNotice = emailNotice,
                work = null,
                signedIn = signedIn,
            )
        }
    }

    fun submit(password: String) {
        if (!canSimulate) return
        val current = state.value
        if (current.work != null || (!current.page.isEntryPage && current.page != AuthPage.NewPassword)) return
        val email = current.email.trim()
        val emailError = when {
            current.page == AuthPage.NewPassword -> null
            email.isEmpty() -> AuthFieldError.EmailRequired
            !Patterns.EMAIL_ADDRESS.matcher(email).matches() -> AuthFieldError.InvalidEmail
            else -> null
        }
        val passwordError = authPasswordError(current.page, password)
        if (emailError != null || passwordError != null) {
            mutableState.update { it.copy(emailError = emailError, passwordError = passwordError) }
            return
        }

        editEmail(email)
        when (current.page) {
            AuthPage.SignIn -> {
                if (verification.requiresVerification(email)) {
                    setEmailPurpose(AuthEmailPurpose.Verification)
                    showPage(AuthPage.CheckEmail, emailNotice = AuthEmailNotice.VerificationRequired)
                } else signIn()
            }
            AuthPage.SignUp -> checkEmail(AuthEmailPurpose.Verification)
            AuthPage.ForgotPassword -> checkEmail(AuthEmailPurpose.Recovery)
            AuthPage.NewPassword -> simulate(AuthWork.ChangingPassword) { showPage(AuthPage.PasswordChanged) }
            else -> Unit
        }
    }

    fun signInWithGoogle() {
        if (canSimulate && (state.value.page == AuthPage.SignIn || state.value.page == AuthPage.SignUp)) signIn()
    }

    fun openEmailPreview() {
        val current = state.value
        if (canSimulate && current.page == AuthPage.CheckEmail && current.work == null) {
            mutableState.update { it.copy(showEmailPreview = true) }
        }
    }

    fun dismissEmailPreview() {
        mutableState.update { it.copy(showEmailPreview = false) }
    }

    fun followEmailLink() {
        val current = state.value
        if (!canSimulate || current.page != AuthPage.CheckEmail || !current.showEmailPreview) return
        simulate(AuthWork.CheckingLink) {
            when (current.emailPurpose) {
                AuthEmailPurpose.Verification -> {
                    verification.complete(current.email)
                    showPage(AuthPage.EmailVerified)
                }
                AuthEmailPurpose.Recovery -> showPage(AuthPage.NewPassword)
            }
        }
    }

    fun expireEmailLink() {
        val current = state.value
        if (canSimulate && current.page == AuthPage.CheckEmail && current.showEmailPreview) {
            showPage(AuthPage.LinkExpired)
        }
    }

    fun resend() {
        val current = state.value
        if (!canSimulate || (current.page != AuthPage.CheckEmail && current.page != AuthPage.LinkExpired)) return
        if (current.email.isBlank()) {
            navigateTo(current.emailPurpose.entryPage)
            return
        }
        simulate(AuthWork.SendingEmail) {
            showPage(AuthPage.CheckEmail, emailNotice = AuthEmailNotice.Resent)
        }
    }

    fun consumeSignedIn() {
        mutableState.update { it.copy(signedIn = false) }
    }

    private fun checkEmail(purpose: AuthEmailPurpose) {
        simulate(AuthWork.SendingEmail) {
            setEmailPurpose(purpose)
            if (purpose == AuthEmailPurpose.Verification) {
                verification.start(state.value.email)
            }
            showPage(AuthPage.CheckEmail)
        }
    }

    private fun setEmailPurpose(purpose: AuthEmailPurpose) {
        savedState["auth_email_purpose"] = purpose.name
        mutableState.update { it.copy(emailPurpose = purpose) }
    }

    private fun signIn() = simulate(AuthWork.SigningIn) { showPage(state.value.page, signedIn = true) }

    private fun simulate(work: AuthWork, onComplete: () -> Unit) {
        if (state.value.work != null) return
        mutableState.update { it.copy(work = work, showEmailPreview = false, emailNotice = null) }
        pendingSimulation = viewModelScope.launch {
            delay(800)
            pendingSimulation = null
            onComplete()
        }
    }
}

private val AuthPage.isEntryPage: Boolean
    get() = this == AuthPage.SignIn || this == AuthPage.SignUp || this == AuthPage.ForgotPassword

private val AuthEmailPurpose.entryPage: AuthPage
    get() = if (this == AuthEmailPurpose.Verification) AuthPage.SignUp else AuthPage.ForgotPassword

internal fun restoreAuthPage(page: AuthPage, canSimulate: Boolean, email: String, purpose: AuthEmailPurpose): AuthPage = when {
    !canSimulate && !page.isEntryPage -> AuthPage.SignIn
    page == AuthPage.Authenticating -> AuthPage.SignIn
    page == AuthPage.NewPassword && purpose != AuthEmailPurpose.Recovery -> purpose.entryPage
    (page == AuthPage.CheckEmail || page == AuthPage.NewPassword) && email.isBlank() -> purpose.entryPage
    else -> page
}

internal fun authPasswordError(page: AuthPage, password: String): AuthFieldError? = when (page) {
    AuthPage.SignIn, AuthPage.SignUp, AuthPage.NewPassword -> when {
        password.isBlank() -> AuthFieldError.PasswordRequired
        page != AuthPage.SignIn && (password.length < 8 || password.none(Char::isLetter) || password.none(Char::isDigit)) -> AuthFieldError.WeakPassword
        else -> null
    }
    else -> null
}
