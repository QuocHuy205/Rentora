package vn.rentora.app.feature.auth

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.delay
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraSizes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.network.SupabaseInteractiveAuth

@Composable
private fun AuthFeedbackText(feedback: AuthFeedback?) {
    val message = when (feedback) {
        AuthFeedback.Credentials -> R.string.auth_credentials_error
        AuthFeedback.Password -> R.string.auth_password_update_error
        AuthFeedback.RateLimit -> R.string.auth_rate_limit
        AuthFeedback.Retry -> R.string.auth_try_again
        AuthFeedback.GoogleFailed -> R.string.auth_google_failed
        AuthFeedback.GoogleCancelled -> R.string.auth_google_cancelled
        null -> return
    }
    Text(
        text = stringResource(message),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun AuthScreen(
    initialPage: AuthPage,
    mockEnabled: Boolean,
    verification: MockEmailVerification,
    onClose: () -> Unit,
    onExplore: () -> Unit,
    onSignedIn: () -> Unit,
    modifier: Modifier = Modifier,
    interactiveAuth: SupabaseInteractiveAuth? = null,
    returnDestination: String? = null,
) {
    val model: AuthViewModel = viewModel(
        key = "auth_${initialPage.name}_$mockEnabled",
        factory = viewModelFactory {
            initializer { AuthViewModel(initialPage, mockEnabled, createSavedStateHandle(), verification, interactiveAuth) }
        },
    )
    val state by model.state.collectAsStateWithLifecycle()
    val onMockSignedIn by rememberUpdatedState(onSignedIn)
    val goToSignIn = { model.navigateTo(AuthPage.SignIn) }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val nextEmail = model.nextEmail?.collectAsStateWithLifecycle()?.value ?: 0L
    var resendSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(nextEmail) {
        do {
            resendSeconds = (((nextEmail - System.currentTimeMillis()).coerceIn(0, 60_000) + 999) / 1000).toInt()
            if (resendSeconds > 0) delay(1_000)
        } while (resendSeconds > 0)
    }
    LaunchedEffect(state.signedIn) {
        if (state.signedIn && model.canSimulate) {
            model.consumeSignedIn()
            onMockSignedIn()
        }
    }
    BackHandler(enabled = state.visiblePage != AuthPage.SignIn) {
        if (state.work != null) model.cancelWork()
        else if (!model.canSimulate && state.page == AuthPage.NewPassword) onClose()
        else goToSignIn()
    }

    AuthCanvas(modifier) {
        key(state.page) {
            var password by remember { mutableStateOf("") }
            val submit = {
                focusManager.clearFocus()
                model.submit(password)
            }
            val editPassword: (String) -> Unit = {
                password = it
                model.clearPasswordError()
            }
            when (state.visiblePage) {
                AuthPage.SignIn, AuthPage.SignUp -> CredentialPage(
                    state = state,
                    password = password,
                    canSubmit = model.canSubmit && (state.page != AuthPage.SignUp || resendSeconds == 0),
                    googleEnabled = model.canGoogle,
                    onEmailChanged = model::editEmail,
                    onPasswordChanged = editPassword,
                    onSubmit = submit,
                    onGoogle = { model.signInWithGoogle(returnDestination) },
                    onClose = onClose,
                    onSignIn = goToSignIn,
                    onSignUp = { model.navigateTo(AuthPage.SignUp) },
                    onForgotPassword = { model.navigateTo(AuthPage.ForgotPassword) },
                )

                AuthPage.ForgotPassword, AuthPage.CheckEmail, AuthPage.NewPassword, AuthPage.PasswordChanged ->
                    RecoveryPage(
                        state = state,
                        password = password,
                        canSubmit = model.canSubmit,
                        live = !model.canSimulate,
                        resendSeconds = resendSeconds,
                        onEmailChanged = model::editEmail,
                        onPasswordChanged = editPassword,
                        onSubmit = submit,
                        onOpenEmail = {
                            if (model.canSimulate) model.openEmailPreview()
                            else try {
                                context.startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL))
                            } catch (_: ActivityNotFoundException) {
                                // The existing check-mail panel also supports opening a mailbox manually.
                            }
                        },
                        onResend = model::resend,
                        onSignIn = goToSignIn,
                        onClose = onClose,
                    )

                else -> AuthOutcomePage(
                    state = state,
                    canSubmit = model.canSubmit && resendSeconds == 0,
                    onCancelWork = if (model.canSimulate || state.work == AuthWork.Google) model::cancelWork else null,
                    onResend = model::resend,
                    onSignIn = goToSignIn,
                    onExplore = onExplore,
                )
            }
        }
    }
    if (model.canSimulate && state.showEmailPreview) {
        MockEmailDialog(
            state = state,
            onFollow = model::followEmailLink,
            onExpired = model::expireEmailLink,
            onDismiss = model::dismissEmailPreview,
        )
    }
}

@Composable
private fun AuthCanvas(
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.widthIn(max = 520.dp).fillMaxSize()) { content() }
    }
}

@Composable
private fun CredentialPage(
    state: AuthUiState,
    password: String,
    canSubmit: Boolean,
    googleEnabled: Boolean,
    onEmailChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    onGoogle: () -> Unit,
    onClose: () -> Unit,
    onSignIn: () -> Unit,
    onSignUp: () -> Unit,
    onForgotPassword: () -> Unit,
) {
    val signingIn = state.page == AuthPage.SignIn
    val action = if (signingIn) R.string.auth_sign_in else R.string.auth_create_account
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = viewportHeight),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                AuthHeader(
                    page = state.page,
                    onNavigate = if (signingIn) onClose else onSignIn,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = RentoraSpacing.auth, vertical = RentoraSpacing.small),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AuthTitle(if (signingIn) R.string.auth_sign_in_title else R.string.auth_create_account)
                    Spacer(Modifier.height(24.dp))
                    AuthButton(R.string.auth_google, onGoogle, googleEnabled, outlined = true) {
                        Image(
                            painter = painterResource(R.drawable.auth_google),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    AuthOrDivider()
                    Spacer(Modifier.height(24.dp))
                    AuthEmailField(
                        email = state.email,
                        onEmailChanged = onEmailChanged,
                        error = state.emailError,
                        imeAction = ImeAction.Next,
                    )
                    Spacer(Modifier.height(if (signingIn) 8.dp else 16.dp))
                    AuthPasswordField(
                        password = password,
                        onPasswordChanged = onPasswordChanged,
                        onSubmit = onSubmit,
                        error = state.passwordError,
                        showHint = !signingIn,
                        onForgotPassword = onForgotPassword.takeIf { signingIn },
                    )
                    AuthFeedbackText(state.failure)
                    Spacer(Modifier.height(24.dp))
                    AuthButton(action, onSubmit, canSubmit)
                    Spacer(Modifier.height(24.dp))
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(if (signingIn) R.string.auth_no_account else R.string.auth_have_account),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        AuthLink(
                            label = if (signingIn) R.string.auth_sign_up else R.string.auth_sign_in,
                            onClick = if (signingIn) onSignUp else onSignIn,
                            horizontalPadding = 8.dp,
                        )
                    }
                    if (signingIn) AuthLink(R.string.auth_continue_exploring, onClose, neutral = true)
                }
            }
            Text(
                text = stringResource(if (signingIn) R.string.auth_sign_in_legal else R.string.auth_sign_up_legal),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = AuthCaptionLineHeight),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun AuthOrDivider() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline)
        Text(
            text = stringResource(R.string.auth_or),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = AuthCaptionLineHeight),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun RecoveryPage(
    state: AuthUiState,
    password: String,
    canSubmit: Boolean,
    live: Boolean,
    resendSeconds: Int,
    onEmailChanged: (String) -> Unit,
    onPasswordChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    onOpenEmail: () -> Unit,
    onResend: () -> Unit,
    onSignIn: () -> Unit,
    onClose: () -> Unit,
) {
    val closeOnTop = state.page == AuthPage.NewPassword || state.page == AuthPage.PasswordChanged
    CenteredAuthPage(
        header = state.page,
        onHeaderNavigate = if (closeOnTop) onClose else onSignIn,
        horizontalPadding = RentoraSpacing.auth,
    ) {
        when (state.page) {
            AuthPage.ForgotPassword -> {
                AuthRecoveryHero(
                    R.drawable.auth_forgot_icon,
                    R.string.auth_forgot,
                    stringResource(R.string.auth_forgot_description),
                )
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    AuthEmailField(
                        email = state.email,
                        onEmailChanged = onEmailChanged,
                        error = state.emailError,
                        imeAction = ImeAction.Done,
                        onSubmit = onSubmit,
                    )
                    AuthFeedbackText(state.failure)
                    AuthButton(R.string.auth_send_link, onSubmit, canSubmit && resendSeconds == 0)
                }
                AuthLink(R.string.auth_back_to_sign_in, onSignIn)
            }

            AuthPage.CheckEmail -> {
                val email = state.email.trim()
                val description = stringResource(if (live) R.string.auth_check_eligible_mail else state.emailPurpose.description, email)
                AuthRecoveryHero(R.drawable.auth_mail_icon, R.string.auth_check_email, description, emphasized = email)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AuthButton(R.string.auth_open_email_app, onOpenEmail, canSubmit)
                    AuthButton(R.string.auth_resend_email, onResend, canSubmit && resendSeconds == 0, outlined = true)
                }
                if (resendSeconds > 0) Text(
                    stringResource(R.string.auth_resend_countdown, resendSeconds),
                    style = MaterialTheme.typography.bodySmall,
                )
                AuthFeedbackText(state.failure)
                Text(
                    text = stringResource(when (state.emailNotice) {
                        AuthEmailNotice.Resent -> R.string.auth_resend_notice
                        AuthEmailNotice.VerificationRequired -> R.string.auth_verification_required
                        null -> R.string.auth_spam_folder
                    }),
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = AuthCaptionLineHeight),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                AuthLink(R.string.auth_back_to_sign_in, onSignIn)
            }

            AuthPage.NewPassword -> {
                AuthRecoveryHero(
                    R.drawable.auth_reset_icon,
                    R.string.auth_new_password,
                    stringResource(R.string.auth_new_password_description),
                )
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    AuthPasswordField(
                        password = password,
                        onPasswordChanged = onPasswordChanged,
                        onSubmit = onSubmit,
                        error = state.passwordError,
                        newPassword = true,
                        showHint = true,
                    )
                    AuthFeedbackText(state.failure)
                    AuthButton(R.string.auth_save_password, onSubmit, canSubmit)
                }
            }

            AuthPage.PasswordChanged -> {
                AuthRecoveryHero(
                    R.drawable.auth_changed_icon,
                    R.string.auth_password_changed,
                    stringResource(R.string.auth_password_changed_description),
                    neutral = true,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AuthButton(R.string.auth_sign_in_now, onSignIn)
                    AuthLink(R.string.auth_continue_exploring, onClose, neutral = true)
                }
            }

            else -> Unit
        }
    }
}

@Composable
private fun AuthOutcomePage(
    state: AuthUiState,
    canSubmit: Boolean,
    onCancelWork: (() -> Unit)?,
    onResend: () -> Unit,
    onSignIn: () -> Unit,
    onExplore: () -> Unit,
) {
    val status = when (state.visiblePage) {
        AuthPage.Authenticating -> authProgressOutcome(state.work ?: return)
        AuthPage.LinkExpired -> AuthOutcome(
            R.drawable.auth_expired_link_icon, R.string.auth_link_expired,
            if (state.emailPurpose == AuthEmailPurpose.Recovery) R.string.auth_recovery_link_expired_description
            else R.string.auth_link_expired_description,
            neutral = true,
        )
        AuthPage.SessionExpired -> AuthOutcome(
            R.drawable.auth_expired_session_icon, R.string.auth_session_expired,
            R.string.auth_session_expired_description, neutral = true,
        )
        AuthPage.EmailVerified -> AuthOutcome(
            R.drawable.auth_verified_icon, R.string.auth_email_verified, R.string.auth_email_verified_description,
        )
        else -> return
    }
    CenteredAuthPage(horizontalPadding = RentoraSpacing.page) {
        AuthStatusIcon(
            asset = status.asset,
            neutral = status.neutral,
            round = true,
            loading = state.work != null,
        )
        Column(
            modifier = Modifier.widthIn(max = 300.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AuthTitle(status.title, compact = true)
            AuthDescription(stringResource(status.description))
        }
        val minHeight = RentoraSizes.touchTarget
        when (state.visiblePage) {
            AuthPage.Authenticating -> {
                val cancelLabel = if (state.page == AuthPage.SignIn) R.string.auth_cancel_sign_in else R.string.auth_cancel
                if (onCancelWork != null) AuthLink(cancelLabel, onCancelWork)
            }
            AuthPage.LinkExpired -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AuthButton(R.string.auth_resend_link, onResend, canSubmit, minHeight = minHeight)
                AuthButton(R.string.auth_back_to_sign_in, onSignIn, outlined = true, minHeight = minHeight)
            }
            AuthPage.SessionExpired -> AuthButton(R.string.auth_sign_in_again, onSignIn, minHeight = minHeight)
            AuthPage.EmailVerified -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AuthButton(R.string.auth_start_exploring, onExplore, minHeight = minHeight)
                AuthLink(R.string.auth_sign_in_now, onSignIn)
            }
            else -> Unit
        }
    }
}

private data class AuthOutcome(
    @androidx.annotation.DrawableRes val asset: Int,
    @StringRes val title: Int,
    @StringRes val description: Int,
    val neutral: Boolean = false,
)

private fun authProgressOutcome(work: AuthWork): AuthOutcome {
    val (title, description) = when (work) {
        AuthWork.SigningIn -> R.string.auth_authenticating to R.string.auth_authenticating_description
        AuthWork.Google -> R.string.auth_authenticating to R.string.auth_google_waiting
        AuthWork.SendingEmail -> R.string.auth_sending_email to R.string.auth_sending_email_description
        AuthWork.CheckingLink -> R.string.auth_checking_link to R.string.auth_checking_link_description
        AuthWork.ChangingPassword -> R.string.auth_changing_password to R.string.auth_changing_password_description
    }
    return AuthOutcome(R.drawable.auth_loading_icon, title, description)
}

@Composable
private fun MockEmailDialog(
    state: AuthUiState,
    onFollow: () -> Unit,
    onExpired: () -> Unit,
    onDismiss: () -> Unit,
) {
    val email = state.email.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auth_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(state.emailPurpose.description, email))
                AuthLink(R.string.auth_preview_expired, onExpired)
            }
        },
        confirmButton = {
            val action = if (state.emailPurpose == AuthEmailPurpose.Verification) R.string.auth_preview_verify
            else R.string.auth_preview_reset
            AuthLink(action, onFollow)
        },
        dismissButton = { AuthLink(R.string.auth_cancel, onDismiss, neutral = true) },
    )
}

private val AuthEmailPurpose.description: Int
    get() = when (this) {
        AuthEmailPurpose.Verification -> R.string.auth_check_verification_email
        AuthEmailPurpose.Recovery -> R.string.auth_check_recovery_email
    }

@Composable
private fun AuthDescription(text: String, emphasized: String? = null) {
    val style = SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
    val content = buildAnnotatedString {
        append(text)
        val start = emphasized?.let { text.indexOf(it) } ?: -1
        if (emphasized != null && start >= 0) addStyle(style, start, start + emphasized.length)
    }
    Text(
        text = content,
        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = AuthBodyLineHeight),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun AuthRecoveryHero(
    @androidx.annotation.DrawableRes asset: Int,
    @StringRes title: Int,
    description: String,
    emphasized: String? = null,
    neutral: Boolean = false,
) {
    Column(
        modifier = Modifier.widthIn(max = 300.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AuthStatusIcon(asset, neutral, round = false)
        Spacer(Modifier.height(12.dp))
        AuthTitle(title)
        Spacer(Modifier.height(8.dp))
        AuthDescription(description, emphasized)
    }
}
