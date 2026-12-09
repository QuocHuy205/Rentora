package vn.rentora.app.feature.connection

import android.app.DatePickerDialog
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import vn.rentora.app.BuildConfig
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes

@Composable
fun ConnectionScreen(
    route: ConnectionRoute,
    mode: ConnectionMode,
    mockEnabled: Boolean,
    onNavigate: (ConnectionRoute) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenListing: (String) -> Unit = {},
    model: ConnectionViewModel = viewModel(),
    onOpenRentalHandoff: ((RentalRequestHandoff) -> Boolean)? = null,
    onOpenOperationsNotice: ((OperationsNoticeTarget) -> Boolean)? = null,
    unpublishedListingIds: Set<String> = emptySet(),
) {
    val enabled = BuildConfig.DEBUG && mockEnabled
    val state by model.state.collectAsStateWithLifecycle()
    val latestUnpublishedListingIds by rememberUpdatedState(unpublishedListingIds)
    val data = if (enabled) state else ConnectionData(today = state.today)
    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            key(route) {
                when (route) {
                    is ConnectionRoute.Inbox -> ConnectionInboxPage(route.tab, mode, data, onNavigate)
                    is ConnectionRoute.Chat -> {
                        val conversation = data.conversation(route.id, mode)
                        if (conversation == null) {
                            ConnectionUnavailable(onBack, accessRevoked = data.accessRevokedFor(route.id, mode))
                        } else {
                            ConnectionChatPage(
                                conversation, mode, data, model, onNavigate, onBack, onOpenListing,
                                listingIsPublic = conversation.listing.id !in unpublishedListingIds,
                            )
                        }
                    }
                    is ConnectionRoute.ProposeViewing -> {
                        val conversation = data.conversation(route.conversationId, mode)
                        val current = data.viewings.find { it.id == route.viewingId && it.conversationId == route.conversationId }
                        if (conversation == null ||
                            (route.viewingId == null && (conversation.access != ConversationAccess.Open || conversation.listing.id in unpublishedListingIds)) ||
                            (route.viewingId != null && current?.canReschedule(data.referenceTime) != true)
                        ) {
                            ConnectionUnavailable(onBack)
                        } else {
                            ProposeViewingPage(
                                conversation, current, mode, data.referenceTime, onBack,
                                onSubmit = { dateTime, note ->
                                    if (route.viewingId == null && conversation.listing.id in latestUnpublishedListingIds) false
                                    else model.propose(route.conversationId, route.viewingId, mode, dateTime, note)?.also {
                                        onNavigate(ConnectionRoute.Viewing(it))
                                    } != null
                                },
                            )
                        }
                    }
                    is ConnectionRoute.Viewing -> {
                        val appointment = data.viewings.find { it.id == route.id }
                        val conversation = appointment?.let { data.conversation(it.conversationId, mode) }
                        if (appointment == null || conversation == null) {
                            ConnectionUnavailable(onBack)
                        } else {
                            ViewingDetailPage(
                                appointment, conversation, mode, data.referenceTime, onBack, onOpenListing,
                                onReschedule = { onNavigate(ConnectionRoute.ProposeViewing(conversation.id, appointment.id)) },
                                onAction = { action, slot -> model.updateViewing(appointment.id, mode, action, expectedProposal = slot) },
                            )
                        }
                    }
                    is ConnectionRoute.CreateRentalRequest -> {
                        val conversation = data.conversation(route.conversationId, mode)
                        if (conversation == null || conversation.access != ConversationAccess.Open ||
                            mode != ConnectionMode.Renter || conversation.listing.id in unpublishedListingIds
                        ) {
                            ConnectionUnavailable(onBack)
                        } else {
                            CreateRentalRequestPage(conversation, data.today, onBack) { date, occupancy, term, note ->
                                if (conversation.listing.id in latestUnpublishedListingIds) false
                                else model.createRequest(conversation.id, mode, date, occupancy, term, note)?.also {
                                    onNavigate(ConnectionRoute.RentalRequest(it))
                                } != null
                            }
                        }
                    }
                    is ConnectionRoute.RentalRequest -> {
                        val request = data.requests.find { it.id == route.id }
                        val conversation = request?.let { data.conversation(it.conversationId, mode) }
                        if (request == null || conversation == null) {
                            ConnectionUnavailable(onBack)
                        } else {
                            val handoff = data.rentalHandoff(request.id, mode)
                            RentalRequestDetailPage(
                                request, conversation, mode, onBack,
                                onDecision = { model.decideRequest(request.id, mode, it) },
                                onCreateLease = if (handoff != null && onOpenRentalHandoff != null) {
                                    { onOpenRentalHandoff(handoff) }
                                } else null,
                            )
                        }
                    }
                    ConnectionRoute.Notifications -> ConnectionNotificationsPage(
                        data, mode, model, onNavigate, onBack, onOpenOperationsNotice,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ConnectionTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    end: @Composable RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) {
                ConnectionIcon(R.drawable.auth_back, stringResource(R.string.connection_back), tintInDark = true)
            }
        }
        val centered = onBack != null
        Text(
            text = title,
            color = scheme.onSurface,
            style = if (centered) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier
                .align(if (centered) Alignment.Center else Alignment.CenterStart)
                .padding(horizontal = if (centered) 72.dp else 16.dp, vertical = 10.dp)
                .semantics { heading() },
        )
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically, content = end)
    }
    HorizontalDivider(color = scheme.outline)
}

@Composable
internal fun ConnectionIcon(
    @DrawableRes asset: Int,
    description: String? = null,
    size: Dp = 24.dp,
    tintInDark: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Image(
        painter = painterResource(asset),
        contentDescription = description,
        modifier = Modifier.size(size),
        colorFilter = if (tintInDark && scheme.surface.luminance() < 0.5f) ColorFilter.tint(scheme.onSurface) else null,
    )
}

@Composable
internal fun ConnectionImage(
    @DrawableRes asset: Int?,
    modifier: Modifier,
    circle: Boolean = false,
) {
    val shape = if (circle) CircleShape else RentoraShapes.control
    if (asset != null) {
        Image(painterResource(asset), null, modifier.clip(shape), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun ConnectionOutlinedButton(@StringRes title: Int, onClick: () -> Unit, modifier: Modifier = Modifier, destructive: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = RentoraSizes.button),
        shape = RentoraShapes.control,
        border = BorderStroke(1.dp, scheme.outline),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = if (destructive) scheme.error else scheme.onSurface),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable
internal fun ConnectionTextButton(@StringRes title: Int, onClick: () -> Unit, modifier: Modifier = Modifier, icon: @Composable (() -> Unit)? = null) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = RentoraSizes.touchTarget), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            icon?.invoke()
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
        }
    }
}

@Composable
internal fun ConnectionBadge(@StringRes label: Int) {
    Surface(shape = RentoraShapes.control, color = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            stringResource(label),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
        )
    }
}

@Composable
internal fun ConnectionEmpty(@StringRes label: Int, @StringRes description: Int? = null) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            description?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ConnectionUnavailable(onBack: () -> Unit, accessRevoked: Boolean = false) {
    val title = if (accessRevoked) R.string.connection_access_revoked else R.string.connection_unavailable
    ConnectionTopBar(stringResource(title), onBack)
    ConnectionEmpty(title, R.string.connection_unavailable_description)
}

@Composable
internal fun ConnectionConfirmDialog(
    @StringRes title: Int,
    @StringRes message: Int,
    onDismiss: () -> Unit,
    @StringRes confirmLabel: Int = title,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(message)) },
        confirmButton = { ConnectionTextButton(confirmLabel, onConfirm) },
        dismissButton = { ConnectionTextButton(R.string.connection_dismiss, onDismiss) },
    )
}

@Composable
internal fun ConnectionDateDialog(initial: LocalDate, minDate: LocalDate, onSelect: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val confirm = stringResource(R.string.connection_confirm_date)
    val dismiss = stringResource(R.string.connection_dismiss)
    DisposableEffect(context, initial, minDate, confirm, dismiss) {
        val dialog = DatePickerDialog(
            context,
            { _, year, month, day -> onSelect(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth,
        )
        dialog.datePicker.minDate = minDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        dialog.getButton(DatePickerDialog.BUTTON_POSITIVE).text = confirm
        dialog.getButton(DatePickerDialog.BUTTON_NEGATIVE).text = dismiss
        onDispose {
            dialog.setOnDismissListener(null)
            dialog.dismiss()
        }
    }
}

private val DisplayDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val ShortDate = DateTimeFormatter.ofPattern("dd/MM")
private val DisplayTime = DateTimeFormatter.ofPattern("HH:mm")

internal fun LocalDate.displayDate() = format(DisplayDate)
internal fun LocalDate.shortDate() = format(ShortDate)
internal fun LocalTime.displayTime() = format(DisplayTime)
internal fun LocalDateTime.displayWhen() = "${toLocalTime().displayTime()} · ${toLocalDate().displayDate()}"

@get:StringRes
internal val ViewingStatus.label: Int get() = when (this) {
    ViewingStatus.Pending -> R.string.connection_pending
    ViewingStatus.Confirmed -> R.string.connection_confirmed
    ViewingStatus.Canceled -> R.string.connection_canceled
    ViewingStatus.Completed -> R.string.connection_viewing_completed
    ViewingStatus.NoShow -> R.string.connection_viewing_no_show
    ViewingStatus.Expired -> R.string.connection_viewing_expired
}

@get:StringRes
internal val RequestStatus.label: Int get() = when (this) {
    RequestStatus.Submitted -> R.string.connection_request_submitted
    RequestStatus.Approved -> R.string.connection_request_approved
    RequestStatus.Declined -> R.string.connection_request_declined
    RequestStatus.Withdrawn -> R.string.connection_request_withdrawn
    RequestStatus.Expired -> R.string.connection_request_expired
    RequestStatus.Converted -> R.string.connection_request_converted
}

@get:StringRes
internal val LeaseTerm.label: Int get() = when (this) {
    LeaseTerm.SixMonths -> R.string.connection_six_months
    LeaseTerm.TwelveMonths -> R.string.connection_twelve_months
    LeaseTerm.Flexible -> R.string.connection_flexible_term
}
