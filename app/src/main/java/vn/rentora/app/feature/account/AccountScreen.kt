package vn.rentora.app.feature.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes
import vn.rentora.core.designsystem.RentoraSpacing

internal enum class AccountScreen { Account, Profile, Appearance, Notifications, Privacy, DeleteAccount, ChangePassword, Legal }

internal enum class AccountThemePreference(val label: Int) {
    System(R.string.account_theme_system),
    Light(R.string.account_theme_light),
    Dark(R.string.account_theme_dark),
}

@Composable
internal fun RentoraAccountScreen(
    screen: AccountScreen,
    signedIn: Boolean,
    hostMode: Boolean,
    themePreference: AccountThemePreference,
    onThemePreferenceChange: (AccountThemePreference) -> Unit,
    onScreenChange: (AccountScreen) -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onSwitchMode: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    onSignUp: () -> Unit = onSignIn,
    onFavorites: (() -> Unit)? = null,
    onReports: (() -> Unit)? = null,
    onDiagnostics: (() -> Unit)? = null,
    onChangePassword: (() -> Unit)? = null,
    onMockDelete: (() -> Unit)? = onSignOut,
    savedCount: Int = 0,
    accountModel: AccountViewModel = viewModel(),
    verifiedProfile: AccountUiState? = null,
    onVerification: (() -> Unit)? = null,
    onSimulateSessionExpiry: (() -> Unit)? = null,
) {
    val state by accountModel.uiState.collectAsStateWithLifecycle()
    val destination = when (screen) {
        AccountScreen.Profile, AccountScreen.Notifications, AccountScreen.Privacy, AccountScreen.DeleteAccount, AccountScreen.ChangePassword ->
            if (signedIn) screen else AccountScreen.Account
        else -> screen
    }
    when (destination) {
        AccountScreen.Account -> AccountPage(
            modifier = modifier,
            signedIn = signedIn,
            onOpenNotifications = onOpenNotifications,
        ) {
            if (signedIn) {
                SignedInAccount(
                    state = verifiedProfile ?: state,
                    model = accountModel,
                    hostMode = hostMode,
                    themePreference = themePreference,
                    onScreenChange = onScreenChange,
                    onSwitchMode = onSwitchMode,
                    onFavorites = onFavorites,
                    onReports = onReports,
                    onVerification = onVerification,
                    savedCount = savedCount,
                    onSignOut = onSignOut,
                )
            } else {
                GuestAccount(onSignIn, onSignUp, onScreenChange)
            }
            if (onDiagnostics != null) {
                RentoraButton(
                    text = stringResource(R.string.account_diagnostics),
                    onClick = onDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                    kind = RentoraButtonKind.Text,
                )
            }
            if (signedIn && onSimulateSessionExpiry != null) {
                RentoraButton(
                    text = stringResource(R.string.account_debug_expire_session),
                    onClick = onSimulateSessionExpiry,
                    modifier = Modifier.fillMaxWidth(),
                    kind = RentoraButtonKind.Text,
                )
            }
        }
        AccountScreen.Appearance -> AccountAppearance(
            current = themePreference,
            onSelect = onThemePreferenceChange,
            onBack = onBack,
            modifier = modifier,
        )
        AccountScreen.Profile -> AccountProfile(
            state = verifiedProfile ?: state,
            onSave = accountModel::saveProfile,
            model = accountModel,
            onBack = onBack,
            modifier = modifier,
        )
        AccountScreen.Notifications -> AccountNotifications(
            localOnly = verifiedProfile != null,
            enabledNotices = state.enabledNotices,
            onChange = accountModel::setNotice,
            onBack = onBack,
            modifier = modifier,
        )
        AccountScreen.Privacy -> AccountPrivacy(
            onChangePassword = onChangePassword,
            onDelete = if (verifiedProfile != null || onMockDelete != null) ({ onScreenChange(AccountScreen.DeleteAccount) }) else null,
            onBack = onBack,
            modifier = modifier,
        )
        AccountScreen.DeleteAccount, AccountScreen.ChangePassword -> {
            if (verifiedProfile?.identity != null) {
                AccountSecurity(accountModel, verifiedProfile.identity, destination == AccountScreen.DeleteAccount, onBack, modifier)
            } else if (onMockDelete != null && destination == AccountScreen.DeleteAccount) {
                AccountDeletion(onConfirm = onMockDelete, onBack = onBack, modifier = modifier)
            }
        }
        AccountScreen.Legal -> AccountLegal(onBack = onBack, modifier = modifier)
    }
}

@Composable
private fun GuestAccount(
    onSignIn: () -> Unit,
    onSignUp: () -> Unit,
    onScreenChange: (AccountScreen) -> Unit,
) {
    AccountAvatar(image = null, initials = null, guest = true)
    Spacer(Modifier.height(RentoraSpacing.medium))
    Text(
        text = stringResource(R.string.account_sign_in_to_rentora),
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(RentoraSpacing.content))
    RentoraButton(
        text = stringResource(R.string.account_sign_in),
        onClick = onSignIn,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(RentoraSpacing.tiny))
    RentoraButton(
        text = stringResource(R.string.account_sign_up),
        onClick = onSignUp,
        modifier = Modifier.fillMaxWidth(),
        kind = RentoraButtonKind.Text,
    )
    Spacer(Modifier.height(RentoraSpacing.large))
    AccountDivider()
    Spacer(Modifier.height(RentoraSpacing.section))
    AccountSection(R.string.account_app_preferences)
    Spacer(Modifier.height(RentoraSpacing.small))
    AccountRow(
        title = stringResource(R.string.account_guest_appearance),
        icon = R.drawable.account_moon,
        onClick = { onScreenChange(AccountScreen.Appearance) },
        outlined = true,
    )
    Spacer(Modifier.height(RentoraSpacing.small))
    AccountRow(
        title = stringResource(R.string.account_terms_and_privacy),
        icon = R.drawable.account_legal,
        onClick = { onScreenChange(AccountScreen.Legal) },
        outlined = true,
    )
}

@Composable
private fun SignedInAccount(
    state: AccountUiState,
    model: AccountViewModel,
    hostMode: Boolean,
    themePreference: AccountThemePreference,
    onScreenChange: (AccountScreen) -> Unit,
    onSwitchMode: () -> Unit,
    onFavorites: (() -> Unit)?,
    onReports: (() -> Unit)?,
    onVerification: (() -> Unit)?,
    savedCount: Int,
    onSignOut: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val avatar = if (state.identity != null) verifiedAvatar(model, state.identity) else rememberAccountAvatar(state.avatar)
    Surface(
        onClick = { onScreenChange(AccountScreen.Profile) },
        color = colors.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(bottom = RentoraSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        ) {
            AccountAvatar(
                image = avatar,
                initials = state.name.split(' ').filter(String::isNotBlank)
                    .takeLast(2).joinToString("") { it.first().uppercase() },
                size = 56,
            )
            Column(Modifier.weight(1f)) {
                Text(state.name.ifBlank { stringResource(R.string.auth_profile_missing) }, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.account_edit_profile_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            AccountGlyph(R.drawable.account_chevron, tint = colors.onSurfaceVariant)
        }
    }
    AccountDivider()
    Spacer(Modifier.height(RentoraSpacing.section))
    ModeCard(hostMode, onSwitchMode)
    Spacer(Modifier.height(RentoraSpacing.section))
    AccountSection(R.string.account_my_activity)
    Spacer(Modifier.height(RentoraSpacing.small))
    AccountDivider()
    AccountRow(
        title = stringResource(R.string.account_saved_rooms),
        icon = R.drawable.account_heart,
        trailing = savedCount.coerceAtLeast(0).toString(),
        onClick = onFavorites,
    )
    AccountDivider()
    AccountRow(
        title = stringResource(R.string.account_sent_reports),
        icon = R.drawable.account_report,
        onClick = onReports,
    )
    AccountDivider()
    if (hostMode && onVerification != null) {
        AccountRow(
            title = stringResource(R.string.management_verification),
            icon = R.drawable.account_checked,
            onClick = onVerification,
        )
        AccountDivider()
    }
    Spacer(Modifier.height(RentoraSpacing.section))
    AccountSection(R.string.account_settings)
    Spacer(Modifier.height(RentoraSpacing.small))
    AccountDivider()
    AccountRow(
        title = stringResource(R.string.account_appearance),
        icon = R.drawable.account_appearance,
        trailing = stringResource(themePreference.label),
        onClick = { onScreenChange(AccountScreen.Appearance) },
    )
    AccountDivider()
    AccountRow(
        title = stringResource(R.string.account_notifications),
        icon = R.drawable.account_notification_settings,
        onClick = { onScreenChange(AccountScreen.Notifications) },
    )
    AccountDivider()
    AccountRow(
        title = stringResource(R.string.account_privacy_and_account),
        icon = R.drawable.account_privacy,
        onClick = { onScreenChange(AccountScreen.Privacy) },
    )
    AccountDivider()
    Spacer(Modifier.height(RentoraSpacing.large))
    Surface(
        onClick = onSignOut,
        shape = RentoraShapes.control,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outline),
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = RentoraSizes.button),
    ) {
        Box(Modifier.padding(RentoraSpacing.medium), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.account_sign_out),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun ModeCard(hostMode: Boolean, onSwitchMode: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = RentoraShapes.card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(RentoraSpacing.content),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny),
            ) {
                Text(
                    stringResource(if (hostMode) R.string.account_mode_current_host else R.string.account_mode_current_renter),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(if (hostMode) R.string.account_mode_switch_renter else R.string.account_mode_switch_host),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(if (hostMode) R.string.account_mode_renter_hint else R.string.account_mode_host_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Surface(
                onClick = onSwitchMode,
                color = colors.primary,
                contentColor = colors.onPrimary,
                shape = RentoraShapes.control,
                modifier = Modifier.defaultMinSize(minHeight = RentoraSizes.touchTarget),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = RentoraSpacing.content, vertical = RentoraSpacing.small),
                    horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountGlyph(R.drawable.account_swap)
                    Text(stringResource(R.string.account_mode_switch), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun AccountPage(
    modifier: Modifier,
    signedIn: Boolean,
    onOpenNotifications: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Scaffold(
        modifier = modifier,
        containerColor = colors.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .defaultMinSize(minHeight = if (signedIn) 72.dp else 56.dp)
                        .padding(start = RentoraSpacing.page, end = RentoraSpacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.account_title),
                        modifier = Modifier.weight(1f),
                        style = if (signedIn) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    )
                    if (signedIn) {
                        IconButton(onClick = onOpenNotifications) {
                            AccountGlyph(
                                R.drawable.account_bell,
                                description = stringResource(R.string.account_open_inbox),
                            )
                        }
                    }
                }
                if (!signedIn) AccountDivider()
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = RentoraSpacing.page)
                    .padding(top = if (signedIn) RentoraSpacing.content else RentoraSpacing.large, bottom = RentoraSpacing.section),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun AccountSection(title: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(title),
        modifier = modifier.fillMaxWidth().semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
internal fun AccountRow(
    title: String,
    icon: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    outlined: Boolean = false,
    destructive: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        shape = if (outlined) RentoraShapes.control else androidx.compose.ui.graphics.RectangleShape,
        border = if (outlined) BorderStroke(1.dp, colors.outline) else null,
    ) {
        Row(
            modifier = Modifier.defaultMinSize(minHeight = if (outlined) 52.dp else 56.dp)
                .padding(horizontal = if (outlined) RentoraSpacing.medium else 0.dp, vertical = RentoraSpacing.small),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val foreground = if (destructive) colors.error else colors.onSurface
            AccountGlyph(icon, tint = if (outlined && !destructive) colors.onSurfaceVariant else foreground)
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = if (outlined) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = foreground,
            )
            if (trailing != null) {
                Text(trailing, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (onClick != null) {
                AccountGlyph(R.drawable.account_chevron, tint = if (destructive) colors.error else colors.onSurfaceVariant)
            } else {
                Spacer(Modifier.width(RentoraSpacing.tiny))
            }
        }
    }
}

@Composable
internal fun AccountAvatar(image: ImageBitmap?, initials: String?, guest: Boolean = false, size: Int = 72) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (guest) colors.surfaceVariant else colors.primaryContainer,
        contentColor = if (guest) colors.onSurfaceVariant else colors.onPrimaryContainer,
        modifier = Modifier.size(size.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                image != null -> Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
                !initials.isNullOrBlank() -> Text(initials, style = MaterialTheme.typography.titleLarge)
                else -> AccountGlyph(
                    icon = if (guest) R.drawable.account_guest else R.drawable.account_profile,
                    tint = if (guest) colors.onSurfaceVariant else colors.primary,
                )
            }
        }
    }
}

@Composable
internal fun AccountGlyph(
    icon: Int,
    modifier: Modifier = Modifier,
    description: String? = null,
    tint: Color = androidx.compose.material3.LocalContentColor.current,
) {
    Icon(
        painter = painterResource(icon),
        contentDescription = description,
        modifier = modifier,
        tint = tint,
    )
}

@Composable
internal fun AccountDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline)
