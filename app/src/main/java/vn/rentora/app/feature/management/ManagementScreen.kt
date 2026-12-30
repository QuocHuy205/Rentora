package vn.rentora.app.feature.management

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraTheme

@Composable
fun ManagementScreen(
    destination: ManagementDestination,
    state: ManagementUiState,
    onNavigate: (ManagementDestination) -> Unit,
    onBack: () -> Unit,
    onAction: (ManagementUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accountDestination = destination is ManagementDestination.ReportEditor ||
        destination is ManagementDestination.ReportDetail || destination == ManagementDestination.Reports
    val allowed = if (accountDestination) state.accountAccess else state.hostAccess
    val root = destination == ManagementDestination.Dashboard || destination == ManagementDestination.Houses
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier.fillMaxSize().background(
            if (destination == ManagementDestination.Dashboard) scheme.background else scheme.surface,
        ),
        contentAlignment = Alignment.TopCenter,
    ) {
        val checking = state.catalog != null && state.refreshing
        // Retain the form (including a picker result), but do not present stale property data during reauthorization.
        val visibility = if (checking) Modifier.clearAndSetSemantics { }.layout { _, constraints ->
            layout(constraints.maxWidth, constraints.maxHeight) {}
        } else Modifier
        if (checking) ManagementLoading()
        Column(visibility.widthIn(max = 640.dp).fillMaxSize()) {
            when {
                state.busy && state.houses.isEmpty() && !allowed -> ManagementLoading()
                state.message == ManagementMessage.LoadFailed && state.houses.isEmpty() && !allowed -> {
                    if (!root) ManagementHeader(stringResource(R.string.management_dashboard), onBack)
                    ManagementEmpty(
                        title = R.string.management_error_load,
                        action = R.string.management_retry,
                        onAction = { onAction(ManagementUiAction.Retry) },
                    )
                }
                !allowed -> {
                    if (!root) ManagementHeader(stringResource(R.string.management_status_label), onBack)
                    ManagementEmpty(R.string.management_access_denied)
                }
                else -> {
                    ManagementMessages(state, onAction)
                    when (destination) {
                        ManagementDestination.Dashboard -> ManagementDashboard(state, onNavigate, onAction)
                        ManagementDestination.Houses -> ManagementHouses(state, onNavigate)
                        is ManagementDestination.HouseDetail -> HouseDetail(destination.houseId, state, onNavigate, onBack, onAction)
                        is ManagementDestination.HouseEditor -> HouseEditor(destination.houseId, state, onBack, onAction)
                        is ManagementDestination.RoomDetail -> RoomDetail(destination.roomId, state, onNavigate, onBack, onAction)
                        is ManagementDestination.RoomEditor -> RoomEditor(destination, state, onBack, onAction)
                        ManagementDestination.Listings -> ManagementListings(state, onNavigate, onBack, onAction)
                        is ManagementDestination.ListingEditor -> ListingEditor(destination, state, onBack, onAction)
                        is ManagementDestination.ListingPreview -> ListingPreview(destination, state, onBack)
                        ManagementDestination.Reports -> ManagementReports(state, onNavigate, onBack)
                        is ManagementDestination.ReportEditor -> ReportEditor(destination, state, onBack, onAction)
                        is ManagementDestination.ReportDetail -> ReportDetail(destination.reportId, state, onBack)
                        ManagementDestination.Verification -> ManagementVerificationEditor(state, onBack, onAction)
                        else -> ManagementUnavailable(onBack)
                    }
                }
            }
        }
    }
}

@Composable
private fun ManagementMessages(state: ManagementUiState, onAction: (ManagementUiAction) -> Unit) {
    if (state.offline) {
        MessageStrip(stringResource(R.string.management_offline))
    }
    if (state.refreshing) {
        MessageStrip(stringResource(R.string.management_refreshing))
    }
    state.message?.let { message ->
        val action = if (message == ManagementMessage.LoadFailed || message == ManagementMessage.Conflict) {
            R.string.management_retry
        } else {
            R.string.management_dismiss
        }
        MessageStrip(stringResource(message.text), stringResource(action)) {
            onAction(if (action == R.string.management_retry) ManagementUiAction.Retry else ManagementUiAction.DismissMessage)
        }
    }
}

@Composable
private fun MessageStrip(message: String, action: String? = null, onAction: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(scheme.primaryContainer).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message,
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = scheme.onPrimaryContainer,
            style = MaterialTheme.typography.bodySmall,
        )
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun ManagementLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
internal fun ManagementUnavailable(onBack: () -> Unit) {
    ManagementHeader(stringResource(R.string.management_status_label), onBack)
    ManagementEmpty(R.string.management_unavailable)
}

@Composable
internal fun ManagementHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    action: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(scheme.surface).heightIn(min = 56.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) ManagementIconButton(R.drawable.management_back, R.string.management_back, onBack)
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = if (onBack == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            textAlign = if (onBack == null) TextAlign.Start else TextAlign.Center,
        )
        action()
        if (onBack != null) Box(Modifier.size(0.dp))
    }
    ManagementDivider()
}

@Composable
internal fun ManagementDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline)

@Composable
internal fun ManagementIcon(
    @DrawableRes resource: Int,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    contentDescription: String? = null,
) = Icon(painterResource(resource), contentDescription, modifier, tint)

@Composable
internal fun ManagementIconButton(
    @DrawableRes resource: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    IconButton(onClick, modifier = modifier.size(48.dp), enabled = enabled) {
        ManagementIcon(resource, tint = tint, contentDescription = stringResource(label))
    }
}

@Composable
internal fun ManagementAddButton(@StringRes title: Int, onClick: () -> Unit, compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (compact) scheme.primary else scheme.onPrimary
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
        shape = RentoraShapes.control,
        color = if (compact) scheme.surface else scheme.primary,
        contentColor = tint,
        border = if (compact) BorderStroke(1.dp, scheme.outline) else null,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ManagementIcon(if (compact) R.drawable.management_add_room else R.drawable.management_add, tint = tint)
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun ManagementCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    border: Color = MaterialTheme.colorScheme.outline,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (onClick == null) {
        Surface(modifier = modifier, shape = RentoraShapes.card, color = color, border = BorderStroke(1.dp, border), content = content)
    } else {
        Surface(onClick, modifier, shape = RentoraShapes.card, color = color, border = BorderStroke(1.dp, border), content = content)
    }
}

@Composable
internal fun ManagementSection(title: String, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        trailing()
    }
}

@Composable
internal fun ManagementLink(@StringRes title: Int, onClick: () -> Unit) {
    TextButton(onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(title)) }
}

@Composable
internal fun ManagementMuted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ManagementEmpty(
    @StringRes title: Int,
    @StringRes description: Int? = null,
    @StringRes action: Int? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(title), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        description?.let {
            Text(
                stringResource(it), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        action?.let { RentoraButton(stringResource(it), onAction) }
    }
}

@Composable
internal fun ManagementForm(
    title: String,
    onBack: () -> Unit,
    action: @Composable RowScope.() -> Unit = {},
    footer: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ManagementHeader(title, onBack, action)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            content = content,
        )
        ManagementDivider()
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = footer,
        )
    }
}

@Composable
internal fun ManagementField(
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    multiline: Boolean = false,
    error: Boolean = false,
    @StringRes placeholder: Int? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val labelText = stringResource(label)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(labelText, style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = labelText },
            placeholder = placeholder?.let { { Text(stringResource(it)) } },
            textStyle = MaterialTheme.typography.bodyLarge,
            isError = error,
            singleLine = !multiline,
            minLines = if (multiline) 3 else 1,
            shape = RentoraShapes.control,
            keyboardOptions = KeyboardOptions(
                keyboardType = when {
                    label == R.string.management_room_size -> KeyboardType.Decimal
                    number -> KeyboardType.Number
                    else -> KeyboardType.Text
                },
                imeAction = if (multiline) ImeAction.Default else ImeAction.Next,
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = scheme.primary,
                unfocusedBorderColor = scheme.outlineVariant,
                unfocusedPlaceholderColor = scheme.onSurfaceVariant,
            ),
        )
        if (error) Text(stringResource(R.string.management_required), color = scheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ManagementChoice(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filledSelection: Boolean = true,
    minHeight: Dp = 48.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val fill = when {
        selected && filledSelection -> scheme.primary
        selected -> scheme.primaryContainer
        else -> scheme.surface
    }
    val color = when {
        selected && filledSelection -> scheme.onPrimary
        selected -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }
    Box(
        modifier.heightIn(min = minHeight).clip(shape).background(fill)
            .border(1.dp, if (selected) scheme.primary else scheme.outline, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ManagementChoices(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

internal enum class ManagementTone { Neutral, Blue, Success, Warning, Error }

@Composable
internal fun ManagementBadge(@StringRes label: Int, tone: ManagementTone) {
    val scheme = MaterialTheme.colorScheme
    val accents = RentoraTheme.colors
    val (fill, ink) = when (tone) {
        ManagementTone.Neutral -> scheme.surfaceVariant to scheme.onSurfaceVariant
        ManagementTone.Blue -> scheme.primaryContainer to scheme.onPrimaryContainer
        ManagementTone.Warning -> scheme.surface to accents.warning
        ManagementTone.Success -> scheme.surfaceVariant to accents.success
        ManagementTone.Error -> scheme.errorContainer to scheme.onErrorContainer
    }
    Surface(
        color = fill,
        shape = RoundedCornerShape(8.dp),
        border = if (tone == ManagementTone.Warning) BorderStroke(1.dp, ink) else null,
    ) {
        Text(stringResource(label), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = ink, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ManagementAction(
    @StringRes label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: RentoraButtonKind = RentoraButtonKind.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
) = RentoraButton(stringResource(label), onClick, modifier, enabled, kind, loading)

internal fun Long.vnd(): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(this)

private val vndInput = Regex("[0-9]+|[0-9]{1,3}([.][0-9]{3})+")
internal fun String.amountOrNull(): Long? = trim().takeIf(vndInput::matches)
    ?.replace(".", "")?.toLongOrNull()?.takeIf { it <= 1_000_000_000_000L }

internal val ManagementRoomType.label: Int
    @StringRes get() = when (this) {
        ManagementRoomType.Room -> R.string.management_room_type_basic
        ManagementRoomType.Studio -> R.string.management_room_type_studio
        ManagementRoomType.MiniApartment -> R.string.management_room_type_mini
    }

internal val ManagementRoomStatus.label: Int
    @StringRes get() = when (this) {
        ManagementRoomStatus.Available -> R.string.management_room_available
        ManagementRoomStatus.Occupied -> R.string.management_room_occupied
        ManagementRoomStatus.Maintenance -> R.string.management_room_maintenance
        ManagementRoomStatus.Archived -> R.string.management_room_archived
    }

internal val ManagementRoomStatus.tone: ManagementTone
    get() = when (this) {
        ManagementRoomStatus.Available -> ManagementTone.Blue
        ManagementRoomStatus.Occupied -> ManagementTone.Success
        ManagementRoomStatus.Maintenance -> ManagementTone.Warning
        ManagementRoomStatus.Archived -> ManagementTone.Neutral
    }

internal val ManagementListingStatus.label: Int
    @StringRes get() = when (this) {
        ManagementListingStatus.Draft -> R.string.management_listing_draft
        ManagementListingStatus.Pending -> R.string.management_listing_pending
        ManagementListingStatus.Published -> R.string.management_listing_published
        ManagementListingStatus.Rejected -> R.string.management_listing_rejected
        ManagementListingStatus.Paused -> R.string.management_listing_paused
        ManagementListingStatus.Expired -> R.string.management_listing_expired
    }

internal val ManagementListingStatus.tone: ManagementTone
    get() = when (this) {
        ManagementListingStatus.Draft, ManagementListingStatus.Paused, ManagementListingStatus.Expired -> ManagementTone.Neutral
        ManagementListingStatus.Pending -> ManagementTone.Warning
        ManagementListingStatus.Published -> ManagementTone.Success
        ManagementListingStatus.Rejected -> ManagementTone.Error
    }

private val ManagementMessage.text: Int
    @StringRes get() = when (this) {
        ManagementMessage.Quota -> R.string.market_quota
        ManagementMessage.LoadFailed -> R.string.management_error_load
        ManagementMessage.AccessRevoked -> R.string.management_access_denied
        ManagementMessage.Conflict -> R.string.management_error_conflict
        ManagementMessage.Duplicate -> R.string.management_error_duplicate
        ManagementMessage.Invalid -> R.string.management_error_invalid
        ManagementMessage.Occupied -> R.string.management_error_occupied
        ManagementMessage.VerificationSubmitFailed -> R.string.management_verification_submit_failed
        ManagementMessage.Saved -> R.string.management_saved
        ManagementMessage.Submitted -> R.string.management_submitted
    }
