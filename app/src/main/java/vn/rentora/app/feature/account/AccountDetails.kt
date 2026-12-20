package vn.rentora.app.feature.account

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.rentora.app.R
import vn.rentora.app.feature.auth.ProfileSaveResult
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.designsystem.RentoraTheme

@Composable
internal fun AccountAppearance(
    current: AccountThemePreference,
    onSelect: (AccountThemePreference) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AccountDetailPage(R.string.account_appearance_title, onBack, modifier) {
        DetailHeading(R.string.account_appearance_display)
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        ) {
            ThemeChoice(
                current,
                AccountThemePreference.Light,
                R.string.account_appearance_light,
                R.string.account_appearance_light_hint,
                R.drawable.account_sun,
                onSelect,
            )
            ThemeChoice(
                current,
                AccountThemePreference.Dark,
                R.string.account_appearance_dark,
                R.string.account_appearance_dark_hint,
                R.drawable.account_moon,
                onSelect,
            )
            ThemeChoice(
                current,
                AccountThemePreference.System,
                R.string.account_appearance_system,
                R.string.account_appearance_system_hint,
                R.drawable.account_device,
                onSelect,
            )
        }
    }
}

@Composable
private fun ThemeChoice(
    current: AccountThemePreference,
    choice: AccountThemePreference,
    title: Int,
    hint: Int,
    icon: Int,
    onSelect: (AccountThemePreference) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val selected = current == choice
    val accent = if (selected) colors.primary else colors.onSurfaceVariant
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RentoraShapes.card,
        color = if (selected) colors.primaryContainer else colors.surface,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outline),
    ) {
        Row(
            modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = { onSelect(choice) })
                .defaultMinSize(minHeight = 70.dp)
                .padding(RentoraSpacing.content),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountGlyph(icon, tint = accent)
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(hint),
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (selected) {
                Box(Modifier.size(22.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(7.dp).background(colors.onPrimary, CircleShape))
                }
            } else {
                Box(Modifier.size(20.dp).border(1.dp, RentoraTheme.colors.inputOutline, CircleShape))
            }
        }
    }
}

@Composable
internal fun AccountProfile(
    state: AccountUiState,
    onSave: (String, String, String?) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSaveVerified: (suspend (String, String?) -> ProfileSaveResult)? = null,
) {
    var name by rememberSaveable(state.name) { mutableStateOf(state.name) }
    var phone by rememberSaveable(state.phone) { mutableStateOf(state.phone) }
    var avatar by remember(state.avatar) { mutableStateOf(state.avatar) }
    var checkingPhoto by remember { mutableStateOf(false) }
    var invalidPhoto by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<ProfileSaveResult?>(null) }
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val photoPicker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) {
            checkingPhoto = true
            invalidPhoto = false
            scope.launch {
                invalidPhoto = readLocalPhoto(resolver, uri) == null
                if (!invalidPhoto) avatar = uri.toString()
                checkingPhoto = false
            }
        }
    }
    val nameValid = name.trim().length in 1..80
    val formattedPhone = phone.filter { it in '0'..'9' || it == '+' }
    val phoneValid = phone.isBlank() || if (onSaveVerified == null) phone.count(Char::isDigit) in 9..15
        else e164.matches(formattedPhone)

    AccountDetailPage(
        title = R.string.account_profile_title,
        onBack = onBack,
        modifier = modifier,
        footer = {
            RentoraButton(
                text = stringResource(R.string.account_profile_save),
                onClick = {
                    if (onSaveVerified == null) {
                        onSave(name, phone, avatar)
                        onBack()
                    } else {
                        saving = true
                        saveError = null
                        scope.launch {
                            val result = onSaveVerified(name.trim(), formattedPhone.ifBlank { null })
                            saving = false
                            if (result == ProfileSaveResult.Saved) onBack() else saveError = result
                        }
                    }
                },
                enabled = nameValid && phoneValid && !checkingPhoto && !saving,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AccountAvatar(rememberAccountAvatar(avatar), initials = null)
            if (onSaveVerified == null) {
                RentoraButton(
                    text = stringResource(R.string.account_profile_change_photo),
                    onClick = { photoPicker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                    kind = RentoraButtonKind.Text,
                    minHeight = RentoraSizes.touchTarget,
                    enabled = !checkingPhoto,
                )
            }
            if (invalidPhoto) {
                Text(
                    stringResource(R.string.account_profile_photo_error),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
        }
        AccountInput(
            label = stringResource(R.string.account_profile_name),
            value = name,
            onChange = { name = it.take(80) },
            errorMessage = if (name.isNotEmpty() && !nameValid) stringResource(R.string.account_profile_name_error) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        AccountInput(
            label = stringResource(R.string.account_profile_phone),
            value = phone,
            onChange = { phone = it.filter { character -> character.isDigit() || character in "+ -()." }.take(25) },
            errorMessage = if (!phoneValid) stringResource(
                if (onSaveVerified != null) R.string.auth_profile_phone_e164 else R.string.account_profile_phone_error,
            ) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        )
        val error = when (saveError) {
            ProfileSaveResult.InvalidInput -> R.string.auth_profile_invalid
            ProfileSaveResult.Conflict -> R.string.auth_profile_conflict
            ProfileSaveResult.Denied -> R.string.nav_access_denied_message
            ProfileSaveResult.Unavailable -> R.string.auth_identity_unavailable
            else -> null
        }
        if (error != null) Text(
            stringResource(error),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
        AccountInput(
            label = stringResource(R.string.account_profile_email),
            value = state.email,
            onChange = {},
            enabled = false,
        )
    }
}

private val e164 = Regex("^\\+[1-9][0-9]{7,14}$")

@Composable
internal fun rememberAccountAvatar(path: String?): ImageBitmap? {
    val resolver = LocalContext.current.contentResolver
    val image by produceState<ImageBitmap?>(null, path, resolver) {
        value = path?.let { readLocalPhoto(resolver, it.toUri()) }
    }
    return image
}

internal suspend fun readLocalPhoto(resolver: ContentResolver, uri: Uri): ImageBitmap? = withContext(Dispatchers.IO) {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null
    try {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) return@withContext null
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 640) {
            options.inSampleSize *= 2
        }
        options.inJustDecodeBounds = false
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

@Composable
internal fun AccountNotifications(
    enabledNotices: Set<AccountNotice>,
    onChange: (AccountNotice, Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AccountDetailPage(R.string.account_notification_title, onBack, modifier) {
        DetailHeading(R.string.account_notification_push)
        Column {
            NoticeRow(
                R.string.account_notification_messages,
                R.string.account_notification_messages_hint,
                AccountNotice.Messages in enabledNotices,
                onChange = { onChange(AccountNotice.Messages, it) },
            )
            AccountDivider()
            NoticeRow(
                R.string.account_notification_appointments,
                R.string.account_notification_appointments_hint,
                AccountNotice.Appointments in enabledNotices,
                onChange = { onChange(AccountNotice.Appointments, it) },
            )
            AccountDivider()
            NoticeRow(
                R.string.account_notification_invoices,
                R.string.account_notification_invoices_hint,
                AccountNotice.Invoices in enabledNotices,
                onChange = { onChange(AccountNotice.Invoices, it) },
            )
            AccountDivider()
            NoticeRow(
                R.string.account_notification_maintenance,
                R.string.account_notification_maintenance_hint,
                AccountNotice.Maintenance in enabledNotices,
                onChange = { onChange(AccountNotice.Maintenance, it) },
            )
        }
    }
}

@Composable
private fun NoticeRow(title: Int, hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .defaultMinSize(minHeight = 68.dp)
            .padding(vertical = RentoraSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        AccountCheck(checked)
    }
}

@Composable
private fun AccountCheck(checked: Boolean) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    val background = if (checked) {
        Modifier.background(colors.primary, shape)
    } else {
        Modifier.border(1.dp, RentoraTheme.colors.inputOutline, shape)
    }
    Box(Modifier.size(22.dp).then(background), contentAlignment = Alignment.Center) {
        if (checked) AccountGlyph(R.drawable.account_checked, tint = colors.onPrimary)
    }
}

@Composable
internal fun AccountPrivacy(
    onChangePassword: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AccountDetailPage(R.string.account_privacy_and_account, onBack, modifier) {
        DetailHeading(R.string.account_privacy_security)
        AccountInfoCard(R.string.account_privacy_contact, R.string.account_privacy_contact_hint)
        AccountRow(
            title = stringResource(R.string.account_privacy_password),
            icon = R.drawable.account_password,
            onClick = onChangePassword,
            outlined = true,
        )
        Spacer(Modifier.height(RentoraSpacing.medium))
        AccountDivider()
        Spacer(Modifier.height(RentoraSpacing.tiny))
        AccountSection(R.string.account_privacy_management)
        AccountRow(
            title = stringResource(R.string.account_privacy_delete_request),
            icon = R.drawable.account_delete,
            onClick = onDelete,
            outlined = true,
            destructive = true,
        )
    }
}

@Composable
internal fun AccountDeletion(
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var password by remember { mutableStateOf("") }
    var accepted by remember { mutableStateOf(false) }
    var showConfirmation by remember { mutableStateOf(false) }
    AccountDetailPage(
        title = R.string.account_delete_title,
        onBack = onBack,
        modifier = modifier,
        footer = {
            RentoraButton(
                text = stringResource(R.string.account_delete_confirm),
                onClick = { showConfirmation = true },
                modifier = Modifier.fillMaxWidth(),
                kind = RentoraButtonKind.Destructive,
                enabled = password.isNotBlank() && accepted,
            )
        },
    ) {
        AccountInfoCard(
            title = R.string.account_delete_warning,
            hint = R.string.account_delete_warning_hint,
            warning = true,
        )
        Spacer(Modifier.height(RentoraSpacing.tiny))
        AccountInput(
            label = stringResource(R.string.account_delete_password_label),
            value = password,
            onChange = { password = it },
            placeholder = stringResource(R.string.account_delete_password_placeholder),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                autoCorrectEnabled = false,
            ),
            visualTransformation = PasswordVisualTransformation(),
        )
        Row(
            modifier = Modifier.fillMaxWidth()
                .toggleable(accepted, role = Role.Checkbox, onValueChange = { accepted = it })
                .defaultMinSize(minHeight = RentoraSizes.touchTarget)
                .padding(vertical = RentoraSpacing.small),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountCheck(accepted)
            Text(stringResource(R.string.account_delete_acknowledge), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (showConfirmation) {
        AlertDialog(
            onDismissRequest = { showConfirmation = false },
            title = { Text(stringResource(R.string.account_delete_mock_title)) },
            text = { Text(stringResource(R.string.account_delete_mock_message)) },
            confirmButton = {
                RentoraButton(
                    text = stringResource(R.string.account_delete_mock_continue),
                    onClick = {
                        password = ""
                        showConfirmation = false
                        onConfirm()
                    },
                    kind = RentoraButtonKind.Destructive,
                )
            },
            dismissButton = {
                RentoraButton(
                    text = stringResource(R.string.account_cancel),
                    onClick = { showConfirmation = false },
                    kind = RentoraButtonKind.Text,
                )
            },
        )
    }
}

@Composable
internal fun AccountLegal(onBack: () -> Unit, modifier: Modifier = Modifier) {
    AccountDetailPage(R.string.account_terms_and_privacy, onBack, modifier) {
        DetailHeading(R.string.account_terms_title)
        Text(stringResource(R.string.account_terms_text), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(RentoraSpacing.small))
        DetailHeading(R.string.account_legal_privacy_title)
        Text(stringResource(R.string.account_legal_privacy_text), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AccountInfoCard(title: Int, hint: Int, warning: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceVariant,
        shape = RentoraShapes.card,
        border = if (warning) null else BorderStroke(1.dp, colors.outline),
    ) {
        Row(
            modifier = Modifier.padding(RentoraSpacing.content),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        ) {
            if (warning) AccountGlyph(R.drawable.account_warning, tint = colors.error)
            Column(verticalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny)) {
                Text(
                    stringResource(title),
                    style = if (warning) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                )
                Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AccountInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean = true,
    placeholder: String? = null,
    errorMessage: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val border = when {
        errorMessage != null -> colors.error
        focused -> colors.primary
        enabled -> RentoraTheme.colors.inputOutline
        else -> colors.outline
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                if (errorMessage != null) error(errorMessage)
            },
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
            ),
            cursorBrush = SolidColor(colors.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            interactionSource = interaction,
            decorationBox = { editor ->
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .defaultMinSize(minHeight = RentoraSizes.touchTarget)
                        .background(if (enabled) colors.surface else colors.surfaceVariant, RentoraShapes.control)
                        .border(if (focused) 2.dp else 1.dp, border, RentoraShapes.control)
                        .padding(horizontal = RentoraSpacing.medium, vertical = RentoraSpacing.small),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    editor()
                }
            },
        )
        if (errorMessage != null) {
            Text(errorMessage, style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
    }
}

@Composable
private fun AccountDetailPage(
    title: Int,
    onBack: () -> Unit,
    modifier: Modifier,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        modifier = modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                Box(
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(title),
                        modifier = Modifier.padding(horizontal = 64.dp, vertical = RentoraSpacing.small),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
                        AccountGlyph(R.drawable.account_back, description = stringResource(R.string.account_back))
                    }
                }
                AccountDivider()
            }
        },
        bottomBar = {
            if (footer != null) {
                Column {
                    AccountDivider()
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = RentoraSpacing.page, vertical = RentoraSpacing.medium),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.widthIn(max = 488.dp).fillMaxWidth()) { footer() }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = RentoraSpacing.page, vertical = RentoraSpacing.section),
                verticalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
                content = content,
            )
        }
    }
}

@Composable
private fun DetailHeading(title: Int) {
    Text(
        stringResource(title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
    )
}
