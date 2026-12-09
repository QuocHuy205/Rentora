package vn.rentora.app.feature.connection

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraShapes

private val ViewingTimes = listOf("09:00", "10:30", "14:30", "16:00", "18:30", "19:30").map(LocalTime::parse)
private val UnavailableTime = LocalTime.of(16, 0)

@Composable
internal fun ProposeViewingPage(
    conversation: Conversation,
    current: ViewingAppointment?,
    mode: ConnectionMode,
    now: LocalDateTime,
    onBack: () -> Unit,
    onSubmit: (LocalDateTime, String) -> Boolean,
) {
    val today = now.toLocalDate()
    val colors = MaterialTheme.colorScheme
    var dateText by rememberSaveable { mutableStateOf((current?.proposal?.toLocalDate() ?: today).toString()) }
    var timeText by rememberSaveable { mutableStateOf((current?.proposal?.toLocalTime() ?: LocalTime.of(14, 30)).toString()) }
    var note by rememberSaveable { mutableStateOf(if (current?.proposedBy == mode) current.note else "") }
    var picker by rememberSaveable { mutableStateOf(false) }
    var submissionError by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.parse(dateText)
    val time = LocalTime.parse(timeText)
    val canSubmit = time != UnavailableTime && !date.atTime(time).isBefore(now)
    ConnectionFormLayout(
        title = R.string.connection_propose,
        onBack = onBack,
        bottom = {
            RentoraButton(
                text = stringResource(R.string.connection_send_viewing_proposal),
                onClick = { submissionError = !onSubmit(LocalDateTime.of(date, time), note) },
                modifier = Modifier.fillMaxWidth(),
                enabled = canSubmit,
            )
        },
    ) {
        ConnectionListingCard(conversation.listing, filled = true)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.connection_pick_date), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                ConnectionTextButton(R.string.connection_other_date, onClick = { picker = true }) {
                    ConnectionIcon(R.drawable.connection_calendar_blue, size = 18.dp, tintInDark = true)
                }
            }
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0L..2L).forEach { offset ->
                    val option = today.plusDays(offset)
                    val label = if (offset == 0L) stringResource(R.string.connection_today) else option.weekday()
                    ConnectionOption(
                        value = option.shortDate(),
                        selected = option == date,
                        onClick = { dateText = option.toString(); submissionError = false },
                        modifier = Modifier.weight(1f),
                        secondary = label,
                        height = 56.dp,
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.connection_pick_time), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.connection_suggested_times), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ViewingTimes.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { option ->
                            ConnectionOption(
                                value = option.displayTime(),
                                selected = option == time,
                                onClick = { timeText = option.toString(); submissionError = false },
                                modifier = Modifier.weight(1f),
                                enabled = option != UnavailableTime && !date.atTime(option).isBefore(now),
                            )
                        }
                    }
                }
            }
        }
        ConnectionNoteInput(note, { note = it.take(500) }, R.string.connection_note_optional, R.string.connection_viewing_note_hint)
        if (submissionError) Text(stringResource(R.string.connection_viewing_slot_error), color = colors.error, style = MaterialTheme.typography.bodyMedium)
        Surface(modifier = Modifier.fillMaxWidth(), color = colors.primaryContainer, shape = RentoraShapes.control) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.connection_proposed_time), style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
                    val dateLabel = if (date == today) stringResource(R.string.connection_today) + ", " + date.displayDate() else date.displayDate()
                    Text(
                        stringResource(R.string.connection_time_context, time.displayTime(), dateLabel),
                        style = MaterialTheme.typography.titleMedium.copy(lineHeight = 22.sp),
                    )
                }
                Surface(color = colors.surface, shape = RentoraShapes.control) {
                    Text(stringResource(R.string.connection_unsent), Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.bodySmall, color = colors.primary)
                }
            }
        }
    }
    if (picker) {
        ConnectionDateDialog(date, today, onSelect = { dateText = it.toString(); submissionError = false }, onDismiss = { picker = false })
    }
}

@Composable
internal fun ViewingDetailPage(
    appointment: ViewingAppointment,
    conversation: Conversation,
    mode: ConnectionMode,
    now: LocalDateTime,
    onBack: () -> Unit,
    onOpenListing: (() -> Unit)?,
    onReschedule: () -> Unit,
    onAction: (ViewingAction, LocalDateTime) -> ViewingDecision,
) {
    val colors = MaterialTheme.colorScheme
    val listing = conversation.listing
    val canConfirm = appointment.canConfirm(mode, now)
    val canReschedule = appointment.canReschedule(now)
    val canResolve = appointment.canResolve(mode, now)
    var pendingDecision by rememberSaveable { mutableStateOf<Pair<ViewingAction, LocalDateTime>?>(null) }
    var decisionError by rememberSaveable { mutableStateOf<ViewingDecision?>(null) }
    fun applyDecision(action: ViewingAction, slot: LocalDateTime) {
        decisionError = onAction(action, slot).takeUnless { it == ViewingDecision.Applied }
    }
    val errorLabel = when (decisionError) {
        ViewingDecision.Conflict -> if (appointment.confirmedAt == null) R.string.connection_viewing_conflict
            else R.string.connection_viewing_conflict_keep_slot
        ViewingDecision.Unavailable -> R.string.connection_viewing_unavailable_action
        else -> null
    }
    ConnectionFormLayout(
        title = R.string.connection_viewing_details,
        onBack = onBack,
        bottom = if (canResolve || canReschedule || errorLabel != null) ({
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (errorLabel != null) {
                    Text(
                        stringResource(errorLabel),
                        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                        color = colors.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (canResolve) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionOutlinedButton(
                            R.string.connection_mark_no_show,
                            { pendingDecision = ViewingAction.MarkNoShow to appointment.proposal },
                            Modifier.weight(1f),
                        )
                        RentoraButton(
                            text = stringResource(R.string.connection_mark_completed),
                            onClick = { pendingDecision = ViewingAction.Complete to appointment.proposal },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else if (canReschedule) {
                    if (canConfirm) RentoraButton(
                        text = stringResource(R.string.connection_confirm_viewing),
                        onClick = { applyDecision(ViewingAction.Confirm, appointment.proposal) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionOutlinedButton(R.string.connection_adjust_viewing, onReschedule, Modifier.weight(1f))
                        ConnectionOutlinedButton(
                            R.string.connection_cancel_viewing,
                            { pendingDecision = ViewingAction.Cancel to appointment.proposal },
                            Modifier.weight(1f),
                            destructive = true,
                        )
                    }
                }
            }
        }) else null,
    ) {
        ConnectionCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                ConnectionBadge(appointment.status.label)
                Text(stringResource(R.string.connection_viewing_code, appointment.id), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(appointment.proposal.displayWhen(), style = MaterialTheme.typography.headlineLarge)
            val dateLabel = if (appointment.proposal.toLocalDate() == now.toLocalDate()) stringResource(R.string.connection_today) else appointment.proposal.toLocalDate().displayDate()
            val room = stringResource(R.string.connection_room_context, listing.room, listing.property)
            Text(stringResource(R.string.connection_time_context, dateLabel, room), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (appointment.status == ViewingStatus.Pending && appointment.confirmedAt != null) {
                Text(
                    stringResource(R.string.connection_previous_viewing, appointment.confirmedAt.displayWhen()),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ConnectionListingCard(listing, detail = true, onClick = onOpenListing)
            if (onOpenListing == null) {
                Text(
                    stringResource(R.string.market_listing_unavailable),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HorizontalDivider(color = colors.outline)
            ConnectionKeyValue(R.string.connection_proposed_by, conversation.nameOf(appointment.proposedBy))
            ConnectionKeyValue(R.string.connection_note, appointment.note.ifBlank { stringResource(R.string.connection_no_note) })
        }
        ConnectionHistory {
            HistoryLine(
                stringResource(R.string.connection_history_viewing_proposed, appointment.proposal.toLocalTime().displayTime()),
                appointment.createdAt,
            )
            appointment.acceptedAt?.let { acceptedAt ->
                HistoryLine(
                    stringResource(
                        R.string.connection_history_viewing_confirmed,
                        (appointment.confirmedAt ?: appointment.proposal).toLocalTime().displayTime(),
                    ),
                    acceptedAt,
                )
            }
            appointment.resolvedAt?.let { resolvedAt ->
                HistoryLine(stringResource(appointment.status.label), resolvedAt)
            }
        }
    }
    pendingDecision?.let { (action, slot) ->
        val prompt = when (action) {
            ViewingAction.Cancel -> R.string.connection_cancel_viewing to R.string.connection_cancel_viewing_confirm
            ViewingAction.Complete -> R.string.connection_mark_completed to R.string.connection_mark_completed_confirm
            ViewingAction.MarkNoShow -> R.string.connection_mark_no_show to R.string.connection_mark_no_show_confirm
            ViewingAction.Confirm -> return@let
        }
        val confirmLabel = if (action == ViewingAction.MarkNoShow) R.string.connection_confirm_no_show else prompt.first
        ConnectionConfirmDialog(prompt.first, prompt.second, { pendingDecision = null }, confirmLabel = confirmLabel) {
            pendingDecision = null
            applyDecision(action, slot)
        }
    }
}

@Composable
internal fun CreateRentalRequestPage(
    conversation: Conversation,
    today: LocalDate,
    onBack: () -> Unit,
    onSubmit: (LocalDate, Int, LeaseTerm, String) -> Boolean,
) {
    val sampleIntro = stringResource(R.string.connection_intro_example)
    var dateText by rememberSaveable { mutableStateOf(today.plusDays(8).toString()) }
    var occupancy by rememberSaveable { mutableIntStateOf(1) }
    var termName by rememberSaveable { mutableStateOf(LeaseTerm.SixMonths.name) }
    var note by rememberSaveable { mutableStateOf(sampleIntro) }
    var showDate by rememberSaveable { mutableStateOf(false) }
    var chooseOccupancy by rememberSaveable { mutableStateOf(false) }
    var submissionError by rememberSaveable { mutableStateOf(false) }
    val date = LocalDate.parse(dateText)
    val term = LeaseTerm.valueOf(termName)
    val colors = MaterialTheme.colorScheme
    ConnectionFormLayout(
        title = R.string.connection_request,
        onBack = onBack,
        bottom = {
            RentoraButton(
                text = stringResource(R.string.connection_send_request),
                onClick = { submissionError = !onSubmit(date, occupancy, term, note) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        ConnectionListingCard(conversation.listing, filled = true, deposit = true, detail = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.connection_move_in), style = MaterialTheme.typography.bodyMedium)
                ConnectionSelectionField(date.displayDate(), { showDate = true })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.connection_occupancy), style = MaterialTheme.typography.bodyMedium)
                Box {
                    ConnectionSelectionField(stringResource(R.string.connection_people, occupancy), { chooseOccupancy = true }, dropdown = true)
                    DropdownMenu(expanded = chooseOccupancy, onDismissRequest = { chooseOccupancy = false }) {
                        (1..6).forEach { people ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.connection_people, people)) },
                                onClick = { occupancy = people; chooseOccupancy = false; submissionError = false },
                            )
                        }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.connection_term), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LeaseTerm.entries.forEach { option ->
                    ConnectionOption(
                        value = stringResource(option.label),
                        selected = term == option,
                        onClick = { termName = option.name },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        ConnectionNoteInput(note, { note = it.take(1_000) }, R.string.connection_intro, R.string.connection_intro_hint, multiline = true)
        ConnectionInfoNotice(R.string.connection_request_notice)
        if (submissionError) Text(stringResource(R.string.connection_form_error), color = colors.error, style = MaterialTheme.typography.bodyMedium)
    }
    if (showDate) ConnectionDateDialog(date, today, onSelect = { dateText = it.toString(); submissionError = false }, onDismiss = { showDate = false })
}

@Composable
internal fun RentalRequestDetailPage(
    request: RentalRequest,
    conversation: Conversation,
    mode: ConnectionMode,
    onBack: () -> Unit,
    onDecision: (RequestStatus, RequestStatus) -> Boolean,
    onCreateLease: (() -> Boolean)?,
) {
    val colors = MaterialTheme.colorScheme
    val listing = conversation.listing
    val host = mode == ConnectionMode.Host
    val canDecide = request.status == RequestStatus.Submitted || (!host && request.status == RequestStatus.Approved)
    var pendingStatus by rememberSaveable(request.id) { mutableStateOf<RequestStatus?>(null) }
    var decisionRejected by rememberSaveable(request.id) { mutableStateOf(false) }
    var confirmHandoff by rememberSaveable(request.id) { mutableStateOf(false) }
    var handoffFailed by rememberSaveable(request.id) { mutableStateOf(false) }
    ConnectionFormLayout(
        title = R.string.connection_request_details,
        onBack = onBack,
        bottom = when {
            onCreateLease != null -> ({
                RentoraButton(
                    text = stringResource(R.string.connection_create_lease),
                    onClick = { confirmHandoff = true },
                    modifier = Modifier.fillMaxWidth(),
                )
            })
            canDecide -> ({
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (host) {
                        ConnectionOutlinedButton(R.string.connection_decline, { pendingStatus = request.status }, destructive = true)
                        RentoraButton(
                            text = stringResource(R.string.connection_approve),
                            onClick = { decisionRejected = !onDecision(request.status, RequestStatus.Approved) },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        ConnectionOutlinedButton(R.string.connection_withdraw, { pendingStatus = request.status }, Modifier.fillMaxWidth(), destructive = true)
                    }
                }
            })
            else -> null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ConnectionBadge(request.status.label)
            if (decisionRejected) {
                Text(
                    stringResource(R.string.connection_request_decision_changed),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = colors.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(request.applicant, style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.connection_request_context, request.room ?: listing.room, listing.property),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        ConnectionCard {
            ConnectionKeyValue(R.string.connection_move_in, request.moveIn.displayDate())
            ConnectionKeyValue(R.string.connection_occupancy, stringResource(R.string.connection_people, request.occupancy))
            ConnectionKeyValue(R.string.connection_detail_term, stringResource(request.term.label))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.connection_request_note), style = MaterialTheme.typography.titleMedium)
            Text(request.note.ifBlank { stringResource(R.string.connection_no_note) }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        ConnectionInfoNotice(when {
            request.status == RequestStatus.Expired -> R.string.connection_request_expired_notice
            request.status == RequestStatus.Converted -> R.string.connection_request_converted_notice
            host -> R.string.connection_approval_notice
            else -> R.string.connection_request_notice
        })
        if (handoffFailed && onCreateLease != null) {
            Text(stringResource(R.string.connection_create_lease_failed), color = colors.error, style = MaterialTheme.typography.bodyMedium)
        }
        ConnectionHistory {
            HistoryLine(stringResource(R.string.connection_request_created), request.createdAt)
            val decision = if (request.status == RequestStatus.Converted) RequestStatus.Approved else request.status
            request.decidedAt?.let { HistoryLine(stringResource(decision.label), it) }
            request.convertedAt?.let { HistoryLine(stringResource(R.string.connection_request_converted), it) }
        }
    }
    if (confirmHandoff && onCreateLease != null) {
        ConnectionConfirmDialog(
            R.string.connection_create_lease,
            R.string.connection_create_lease_confirm,
            onDismiss = { confirmHandoff = false },
            confirmLabel = R.string.connection_confirm_create_lease,
        ) {
            confirmHandoff = false
            handoffFailed = !onCreateLease()
        }
    }
    pendingStatus?.let { expected ->
        ConnectionConfirmDialog(
            if (host) R.string.connection_decline else R.string.connection_withdraw,
            if (host) R.string.connection_decline_confirm else R.string.connection_withdraw_confirm,
            onDismiss = { pendingStatus = null },
        ) {
            pendingStatus = null
            decisionRejected = !onDecision(expected, if (host) RequestStatus.Declined else RequestStatus.Withdrawn)
        }
    }
}

@Composable
private fun ConnectionFormLayout(
    @StringRes title: Int,
    onBack: () -> Unit,
    bottom: (@Composable () -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().imePadding()) {
        ConnectionTopBar(stringResource(title), onBack)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            content = content,
        )
        if (bottom != null) {
            HorizontalDivider(color = colors.outline)
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) { bottom() }
        }
    }
}

@Composable
private fun ConnectionListingCard(
    listing: ConnectionListing,
    filled: Boolean = false,
    deposit: Boolean = false,
    detail: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val color = if (filled) scheme.background else scheme.surface
    val border = BorderStroke(1.dp, scheme.outline)
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ConnectionImage(if (detail) listing.detailImage else listing.image, Modifier.size(if (onClick == null) 64.dp else 56.dp))
            Column(Modifier.weight(1f)) {
                Text(listing.title, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 22.sp))
                val context = if (deposit) {
                    stringResource(R.string.connection_price_deposit, listing.monthlyPrice, listing.monthlyPrice.substringBefore("/"))
                } else {
                    stringResource(R.string.connection_price_context, listing.monthlyPrice, listing.area)
                }
                Text(context, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp))
            }
            if (onClick != null) ConnectionIcon(R.drawable.connection_chevron, size = 20.dp, tintInDark = true)
        }
    }
    if (onClick != null) Surface(onClick = onClick, shape = RentoraShapes.control, color = color, border = border, content = content)
    else Surface(shape = RentoraShapes.control, color = color, border = border, content = content)
}

@Composable
private fun ConnectionCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RentoraShapes.control, color = colors.background, border = BorderStroke(1.dp, colors.outline)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun ConnectionOption(
    value: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    enabled: Boolean = true,
    height: Dp = 48.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val color = when {
        selected -> scheme.primary
        enabled -> scheme.surface
        else -> scheme.surfaceVariant
    }
    val foreground = if (selected) scheme.onPrimary else scheme.onSurface
    Surface(
        modifier = modifier.heightIn(min = height).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = RentoraShapes.control,
        color = color,
        border = if (selected) null else BorderStroke(1.dp, scheme.outline),
        contentColor = foreground,
    ) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            secondary?.let {
                Text(it, color = if (selected) foreground else scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            Text(
                value,
                color = if (enabled) foreground else scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, lineHeight = 20.sp),
                textAlign = TextAlign.Center,
                textDecoration = if (enabled) null else TextDecoration.LineThrough,
            )
        }
    }
}

@Composable
private fun ConnectionNoteInput(
    value: String,
    onEdit: (String) -> Unit,
    @StringRes label: Int,
    @StringRes hint: Int,
    multiline: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value,
            onEdit,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = { Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium) },
            singleLine = !multiline,
            minLines = if (multiline) 2 else 1,
            maxLines = if (multiline) 5 else 1,
            shape = RentoraShapes.control,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = colors.outline,
                unfocusedPlaceholderColor = colors.onSurfaceVariant,
            ),
        )
    }
}

@Composable
private fun ConnectionSelectionField(value: String, onClick: () -> Unit, dropdown: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RentoraShapes.control,
        border = BorderStroke(1.dp, colors.outline),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (dropdown) ConnectionIcon(R.drawable.connection_drop_down, tintInDark = true)
        }
    }
}

@Composable
private fun ConnectionKeyValue(@StringRes name: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(name), Modifier.weight(0.43f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(0.57f), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.End)
    }
}

@Composable
private fun ConnectionInfoNotice(@StringRes message: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), shape = RentoraShapes.control, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ConnectionIcon(R.drawable.connection_info, size = 20.dp, tintInDark = true)
            Text(stringResource(message), style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp))
        }
    }
}

@Composable
private fun ConnectionHistory(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text(stringResource(R.string.connection_history), style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun HistoryLine(title: String, timestamp: LocalDateTime) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).background(colors.primary, CircleShape))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp))
            Text(
                stringResource(R.string.connection_time_context, timestamp.toLocalDate().displayDate(), timestamp.toLocalTime().displayTime()),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LocalDate.weekday() = if (dayOfWeek == DayOfWeek.SUNDAY) stringResource(R.string.connection_sunday)
else stringResource(R.string.connection_weekday, dayOfWeek.value + 1)
