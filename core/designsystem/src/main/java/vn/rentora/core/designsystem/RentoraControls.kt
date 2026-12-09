package vn.rentora.core.designsystem

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId

enum class RentoraButtonKind { Primary, Secondary, Outlined, Text, Destructive }

@Composable
fun RentoraDateDialog(
    initial: LocalDate,
    minimum: LocalDate,
    confirmLabel: String,
    cancelLabel: String,
    onSelect: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val selectDate by rememberUpdatedState(onSelect)
    val dismissDate by rememberUpdatedState(onDismiss)
    DisposableEffect(context, initial, minimum, confirmLabel, cancelLabel) {
        val start = initial.coerceAtLeast(minimum)
        val dialog = DatePickerDialog(
            context,
            { _, year, month, day -> selectDate(LocalDate.of(year, month + 1, day)) },
            start.year, start.monthValue - 1, start.dayOfMonth,
        )
        dialog.datePicker.minDate = minimum.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        dialog.setOnDismissListener { dismissDate() }
        dialog.show()
        dialog.getButton(DatePickerDialog.BUTTON_POSITIVE).text = confirmLabel
        dialog.getButton(DatePickerDialog.BUTTON_NEGATIVE).text = cancelLabel
        onDispose {
            dialog.setOnDismissListener(null)
            dialog.dismiss()
        }
    }
}

@Composable
fun RentoraButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: RentoraButtonKind = RentoraButtonKind.Primary,
    loading: Boolean = false,
    minHeight: Dp = RentoraSizes.button,
    leadingIcon: RentoraSymbol? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = RentoraTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val buttonBackground = when (kind) {
        RentoraButtonKind.Primary -> if (pressed) colors.primaryPressed else scheme.primary
        RentoraButtonKind.Secondary -> scheme.primaryContainer
        RentoraButtonKind.Destructive -> scheme.error
        RentoraButtonKind.Outlined, RentoraButtonKind.Text -> Color.Transparent
    }
    val buttonForeground = when (kind) {
        RentoraButtonKind.Primary -> scheme.onPrimary
        RentoraButtonKind.Secondary -> scheme.onPrimaryContainer
        RentoraButtonKind.Destructive -> scheme.onError
        RentoraButtonKind.Outlined, RentoraButtonKind.Text -> scheme.primary
    }
    val displayedBackground = if (enabled || buttonBackground == Color.Transparent) {
        buttonBackground
    } else {
        colors.disabledContainer
    }
    val contentColor = if (enabled) buttonForeground else colors.disabledContent
    val loadingDescription = if (loading) stringResource(R.string.rentora_design_loading) else null
    val border = if (kind == RentoraButtonKind.Outlined) {
        BorderStroke(1.dp, if (enabled) colors.inputOutline else scheme.outline)
    } else {
        null
    }

    Surface(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minWidth = RentoraSizes.touchTarget, minHeight = maxOf(minHeight, RentoraSizes.touchTarget))
            .semantics {
                role = Role.Button
                loadingDescription?.let { stateDescription = it }
            },
        enabled = enabled && !loading,
        shape = RentoraShapes.control,
        color = displayedBackground,
        contentColor = contentColor,
        border = border,
        interactionSource = source,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = RentoraSpacing.content, vertical = RentoraSpacing.medium),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = contentColor,
                    strokeWidth = 2.dp,
                )
            } else if (leadingIcon != null) {
                RentoraIcon(leadingIcon, contentDescription = null)
            }
            Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun RentoraIconButton(
    symbol: RentoraSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minWidth = RentoraSizes.touchTarget, minHeight = RentoraSizes.touchTarget),
        enabled = enabled,
    ) {
        RentoraIcon(symbol, contentDescription)
    }
}

@Composable
fun RentoraTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    singleLine: Boolean = true,
    leadingIcon: RentoraSymbol? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    minHeight: Dp = RentoraSizes.authControl,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.defaultMinSize(minHeight = minHeight),
        label = { Text(label) },
        placeholder = if (placeholder != null) ({ Text(placeholder) }) else null,
        supportingText = if (supportingText != null) ({ Text(supportingText) }) else null,
        leadingIcon = if (leadingIcon != null) ({ RentoraIcon(leadingIcon, contentDescription = null) }) else null,
        trailingIcon = trailingIcon,
        shape = RentoraShapes.control,
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = RentoraTheme.colors.inputOutline,
            focusedBorderColor = scheme.primary,
            errorBorderColor = scheme.error,
            unfocusedPlaceholderColor = scheme.onSurfaceVariant,
            focusedPlaceholderColor = scheme.onSurfaceVariant,
        ),
    )
}

@Composable
fun RentoraPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var visible by rememberSaveable { mutableStateOf(false) }
    RentoraTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = modifier,
        enabled = enabled,
        isError = isError,
        supportingText = supportingText,
        leadingIcon = RentoraSymbol.Lock,
        trailingIcon = {
            RentoraIconButton(
                symbol = if (visible) RentoraSymbol.VisibilityOff else RentoraSymbol.Visibility,
                contentDescription = stringResource(
                    if (visible) R.string.rentora_design_hide_password else R.string.rentora_design_show_password,
                ),
                onClick = { visible = !visible },
                enabled = enabled,
            )
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
            autoCorrectEnabled = false,
        ),
        keyboardActions = keyboardActions,
    )
}

@Composable
fun RentoraSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    onSearch: (() -> Unit)? = null,
) {
    RentoraTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = modifier,
        placeholder = placeholder,
        leadingIcon = RentoraSymbol.Search,
        trailingIcon = if (value.isNotEmpty()) {
            {
                RentoraIconButton(
                    symbol = RentoraSymbol.Close,
                    contentDescription = stringResource(R.string.rentora_design_clear_search),
                    onClick = { onValueChange("") },
                )
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = if (onSearch != null) ({ onSearch() }) else null),
    )
}
