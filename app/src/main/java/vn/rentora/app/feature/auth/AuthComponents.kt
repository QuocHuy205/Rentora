package vn.rentora.app.feature.auth

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraIcon
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes
import vn.rentora.core.designsystem.RentoraSymbol
import vn.rentora.core.designsystem.RentoraTheme

internal val AuthBodyLineHeight = 20.sp
internal val AuthCaptionLineHeight = 16.sp
private fun authHeaderHeight(width: Dp, branded: Boolean): Dp {
    val referenceHeight = if (branded) 182 else 88
    val minimum = if (branded) 160.dp else 80.dp
    return (width * (referenceHeight / 390f)).coerceAtLeast(minimum)
}

@Composable
internal fun AuthHeader(page: AuthPage, onNavigate: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val branded = page == AuthPage.SignIn || page == AuthPage.SignUp
    val close = page == AuthPage.SignIn || page == AuthPage.NewPassword || page == AuthPage.PasswordChanged
    val asset = when (page) {
        AuthPage.SignIn -> R.drawable.auth_header_sign_in
        AuthPage.SignUp -> R.drawable.auth_header_sign_up
        else -> R.drawable.auth_header_small
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(authHeaderHeight(maxWidth, branded))
                .background(Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surface))),
        ) {
        Image(
            painter = painterResource(asset),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillWidth,
            alignment = Alignment.BottomCenter,
            alpha = if (dark) 0.32f else 1f,
        )
        if (branded) {
            Column(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 68.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(if (dark) scheme.inversePrimary else scheme.primary, RentoraShapes.control),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(R.drawable.auth_logo), null, Modifier.size(24.dp))
                }
                Text(
                    text = stringResource(R.string.auth_brand),
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        lineHeight = 24.sp,
                        letterSpacing = (-0.5).sp,
                    ),
                )
            }
        }
        IconButton(
            onClick = onNavigate,
            modifier = Modifier
                .align(if (close) Alignment.TopEnd else Alignment.TopStart)
                .padding(start = 12.dp, top = 16.dp, end = 12.dp),
        ) {
            Image(
                painter = painterResource(if (close) R.drawable.auth_close else R.drawable.auth_back),
                contentDescription = stringResource(if (close) R.string.auth_close else R.string.auth_back_to_sign_in),
                modifier = Modifier.size(RentoraSizes.icon),
                colorFilter = if (dark) ColorFilter.tint(scheme.onSurface) else null,
            )
        }
        }
    }
}

@Composable
internal fun CenteredAuthPage(
    horizontalPadding: Dp,
    header: AuthPage? = null,
    onHeaderNavigate: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val topSpace = if (header == null) 0.dp else authHeaderHeight(maxWidth, branded = false)
        val viewport = (maxHeight - topSpace).coerceAtLeast(0.dp)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (header != null) {
                AuthHeader(page = header, onNavigate = onHeaderNavigate)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewport)
                    .padding(horizontal = horizontalPadding, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                content = content,
            )
        }
    }
}

@Composable
internal fun AuthStatusIcon(
    @DrawableRes asset: Int,
    neutral: Boolean,
    round: Boolean,
    loading: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (scheme.surface.luminance() < 0.5f) {
        val colors = RentoraTheme.colors
        when (asset) {
            R.drawable.auth_changed_icon, R.drawable.auth_verified_icon -> colors.success
            R.drawable.auth_expired_link_icon -> scheme.error
            R.drawable.auth_expired_session_icon -> colors.warning
            else -> scheme.primary
        }
    } else {
        Color.Unspecified
    }
    Box(
        modifier = Modifier
            .size(if (round) 64.dp else 56.dp)
            .background(
                color = if (neutral) scheme.surfaceVariant else scheme.primaryContainer,
                shape = if (round) CircleShape else RentoraShapes.control,
            )
            .semantics {
                if (loading) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(asset),
            contentDescription = null,
            modifier = Modifier.size(if (round) 32.dp else 28.dp),
            colorFilter = if (tint == Color.Unspecified) null else ColorFilter.tint(tint),
        )
    }
}

@Composable
internal fun AuthTitle(@StringRes label: Int, compact: Boolean = false) {
    val typography = MaterialTheme.typography
    Text(
        text = stringResource(label),
        color = MaterialTheme.colorScheme.onSurface,
        style = if (compact) typography.titleLarge.copy(lineHeight = 24.sp, letterSpacing = (-0.1).sp)
        else typography.headlineLarge.copy(lineHeight = 34.sp, letterSpacing = (-0.25).sp),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun AuthButton(
    @StringRes label: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
    outlined: Boolean = false,
    minHeight: Dp = RentoraSizes.authControl,
    leading: (@Composable () -> Unit)? = null,
) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = minHeight)
    val padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
    if (outlined) {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = RentoraShapes.control,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            contentPadding = padding,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                leading?.invoke()
                Text(text = stringResource(label), style = style, textAlign = TextAlign.Center)
            }
        }
    } else {
        RentoraButton(
            text = stringResource(label),
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            minHeight = minHeight,
        )
    }
}

@Composable
internal fun AuthLink(
    @StringRes label: Int,
    onClick: () -> Unit,
    neutral: Boolean = false,
    horizontalPadding: Dp = 12.dp,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = RentoraSizes.touchTarget),
        shape = RentoraShapes.control,
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 8.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (neutral) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        ),
    ) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun AuthEmailField(
    email: String,
    onEmailChanged: (String) -> Unit,
    error: AuthFieldError?,
    imeAction: ImeAction,
    onSubmit: () -> Unit = {},
) {
    AuthField(
        value = email,
        onValueChange = onEmailChanged,
        label = R.string.auth_email,
        placeholder = R.string.auth_email_placeholder,
        error = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
    )
}

@Composable
internal fun AuthPasswordField(
    password: String,
    onPasswordChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    error: AuthFieldError?,
    showHint: Boolean,
    newPassword: Boolean = false,
    onForgotPassword: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    AuthField(
        value = password,
        onValueChange = onPasswordChanged,
        label = if (newPassword) R.string.auth_new_password else R.string.auth_password,
        placeholder = if (newPassword) R.string.auth_new_password_placeholder else R.string.auth_password_placeholder,
        error = error,
        helpText = R.string.auth_password_hint.takeIf { showHint },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        labelAction = onForgotPassword,
        trailing = {
            IconButton(onClick = { visible = !visible }) {
                if (visible) {
                    RentoraIcon(
                        symbol = RentoraSymbol.VisibilityOff,
                        contentDescription = stringResource(R.string.auth_hide_password),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.auth_eye),
                        contentDescription = stringResource(R.string.auth_show_password),
                        modifier = Modifier.size(20.dp),
                        colorFilter = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant)
                        else null,
                    )
                }
            }
        },
    )
}

@Composable
private fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    @StringRes placeholder: Int,
    error: AuthFieldError?,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    @StringRes helpText: Int? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    labelAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val labelText = stringResource(label)
    val errorText = error?.let { stringResource(it.message) }
    val help = errorText ?: helpText?.let { stringResource(it) }
    val typography = MaterialTheme.typography
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        error != null -> colors.error
        focused -> colors.primary
        else -> colors.outline
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = labelText,
                color = colors.onSurface,
                style = typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                modifier = Modifier.weight(1f),
            )
            if (labelAction != null) AuthLink(R.string.auth_forgot, labelAction, horizontalPadding = 0.dp)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .semantics {
                    contentDescription = labelText
                    if (errorText != null) error(errorText)
                },
            singleLine = true,
            textStyle = typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { input ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = RentoraSizes.authControl)
                        .border(1.dp, borderColor, RentoraShapes.control)
                        .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = stringResource(placeholder),
                                color = colors.onSurfaceVariant,
                                style = typography.bodyLarge,
                            )
                        }
                        input()
                    }
                    trailing?.invoke()
                }
            },
        )
        if (help != null) {
            Text(
                text = help,
                color = if (error != null) colors.error else colors.onSurfaceVariant,
                style = typography.bodySmall.copy(lineHeight = AuthCaptionLineHeight),
            )
        }
    }
}

private val AuthFieldError.message: Int
    get() = when (this) {
        AuthFieldError.EmailRequired -> R.string.auth_email_required
        AuthFieldError.InvalidEmail -> R.string.auth_email_invalid
        AuthFieldError.PasswordRequired -> R.string.auth_password_required
        AuthFieldError.WeakPassword -> R.string.auth_password_weak
    }
