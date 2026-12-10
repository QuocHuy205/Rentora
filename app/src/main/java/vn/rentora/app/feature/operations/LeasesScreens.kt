package vn.rentora.app.feature.operations

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import vn.rentora.app.R
import vn.rentora.app.feature.account.readLocalPhoto
import vn.rentora.app.feature.account.rememberAccountAvatar
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraFeedback
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.designsystem.RentoraStatusLabel
import vn.rentora.core.designsystem.RentoraTextField
import vn.rentora.core.designsystem.RentoraTheme
import vn.rentora.core.designsystem.RentoraTone

@Composable
internal fun LeaseAndMaintenanceScreen(
    page: OperationsPage,
    state: OperationsUiState,
    host: Boolean,
    canSeeFinance: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
    onClaimInvite: (String) -> String?,
) {
    when (page) {
        OperationsPage.Leases -> LeaseList(state, host, onNavigate, onAction, onBack)
        OperationsPage.LeaseDetail -> LeaseDetails(state.lease, host, canSeeFinance, onNavigate, onBack)
        OperationsPage.AddLease -> AddLease(state.feedback, host, onAction, onBack)
        OperationsPage.Invite -> LeaseInvite(state, host, onNavigate, onAction, onBack, onClaimInvite)
        OperationsPage.Agreement -> LeaseAgreement(state, host, onNavigate, onAction, onBack)
        OperationsPage.AgreementHistory -> AgreementHistory(state, onBack)
        OperationsPage.CreateAgreement -> CreateAgreement(state, host, onAction, onBack)
        OperationsPage.Handover -> LeaseHandover(state, host, onAction, onBack)
        OperationsPage.Maintenance -> MaintenanceList(state, host, onNavigate, onAction, onBack)
        OperationsPage.MaintenanceDetail -> MaintenanceDetails(state, host, onAction, onBack)
        OperationsPage.NewMaintenance -> NewMaintenance(state, host, onAction, onBack)
        else -> Unit
    }
}

private enum class LeaseFilter { All, Handover, External, History }

@Composable
private fun LeaseList(
    state: OperationsUiState,
    host: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(LeaseFilter.All) }
    val leases = state.leases
    val current = leases.filter { it.status != LeaseStatus.Ended }
    val history = leases.filter { it.status == LeaseStatus.Ended }
    val handover = current.filter { it.status == LeaseStatus.AwaitingHandover }
    val external = current.filterNot(OperationLease::linked)
    val filters = if (host) LeaseFilter.entries else listOf(LeaseFilter.All, LeaseFilter.History)
    val labels = mapOf(
        LeaseFilter.All to stringResource(R.string.ops_lease_filter_all, current.size),
        LeaseFilter.Handover to stringResource(R.string.ops_lease_filter_handover, handover.size),
        LeaseFilter.External to stringResource(R.string.ops_lease_filter_external, external.size),
        LeaseFilter.History to stringResource(R.string.ops_lease_filter_history),
    )
    val visible = when (filter) {
        LeaseFilter.All -> current
        LeaseFilter.Handover -> handover
        LeaseFilter.External -> external
        LeaseFilter.History -> history
    }

    LeaseFrame(
        title = if (host) R.string.ops_lease_title else R.string.ops_lease_renter_tab,
        onBack = onBack.takeIf { host },
        actions = {
            if (host) LeaseTopAction(R.string.ops_lease_create) { onNavigate(OperationsPage.AddLease) }
        },
        underHeader = {
            LeaseChips(filters, filter, label = { labels.getValue(it) }, onSelect = { filter = it })
        },
    ) {
        if (visible.isEmpty()) {
            RentoraFeedback(
                title = stringResource(if (host) R.string.ops_lease_empty_host else R.string.ops_lease_empty_renter),
                message = stringResource(if (host) R.string.ops_lease_empty_host_hint else R.string.ops_lease_empty_renter_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        visible.forEach { lease ->
            fun open(destination: OperationsPage) {
                onAction(OperationsAction.SelectLease(lease.id))
                onNavigate(destination)
            }
            val agreementVersion = if (host && lease.status == LeaseStatus.Active) state.currentAgreementFor(lease)?.version else null
            val hold = if (host && lease.status == LeaseStatus.AwaitingHandover) {
                state.leaseHolds.lastOrNull { it.leaseId == lease.id }
            } else null
            LeaseListCard(lease, host, agreementVersion, hold, onOpen = ::open)
        }
        if (!host && filter == LeaseFilter.All) {
            LeaseAction(R.string.ops_lease_invite_redeem, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.Invite)
            }
        }
    }
}

@Composable
private fun LeaseListCard(
    lease: OperationLease,
    host: Boolean,
    agreementVersion: Int?,
    hold: OperationLeaseHold?,
    onOpen: (OperationsPage) -> Unit,
) {
    val waiting = lease.status == LeaseStatus.AwaitingHandover
    val pendingTerms = lease.status == LeaseStatus.PendingTerms
    val active = lease.status == LeaseStatus.Active
    val summary = when {
        lease.status == LeaseStatus.Draft -> stringResource(R.string.ops_lease_draft_date, lease.since)
        waiting || pendingTerms -> stringResource(R.string.ops_lease_reserved_date, lease.since)
        !lease.linked -> stringResource(R.string.ops_lease_external_hint)
        else -> stringResource(R.string.ops_lease_started_at, lease.property, lease.since)
    }
    LeaseCard {
        Row(
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = RentoraSizes.touchTarget)
                .clickable(role = Role.Button, onClick = { onOpen(OperationsPage.LeaseDetail) }),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.ops_lease_occupant_room, lease.occupant, lease.room),
                    style = MaterialTheme.typography.titleMedium,
                )
                LeaseSecondary(summary)
            }
            LeaseStateLabel(lease.status)
        }
        LeaseDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (waiting) {
                    LeaseSecondary(stringResource(R.string.ops_lease_pending_handover))
                    when (hold?.status) {
                        LeaseHoldStatus.Confirmed -> LeaseSecondary(stringResource(R.string.ops_lease_hold_confirmed, lease.room))
                        LeaseHoldStatus.Held -> LeaseSecondary(stringResource(R.string.ops_lease_hold_deadline, HoldDeadlineDisplay.format(hold.expiresAt)))
                        else -> Unit
                    }
                } else {
                    Text(stringResource(R.string.ops_lease_monthly_rent, leaseMoney(lease.rent)), style = MaterialTheme.typography.labelLarge)
                    agreementVersion?.let { LeaseSecondary(stringResource(R.string.ops_lease_version, it)) }
                }
            }
            val (label, destination) = when {
                waiting -> R.string.ops_lease_handover to OperationsPage.Handover
                pendingTerms -> R.string.ops_lease_agreement to OperationsPage.Agreement
                host && lease.canLinkExternal() -> R.string.ops_lease_invite_link to OperationsPage.Invite
                active && host -> R.string.ops_lease_agreement to OperationsPage.Agreement
                else -> R.string.ops_lease_details to OperationsPage.LeaseDetail
            }
            TextButton(onClick = { onOpen(destination) }) { Text(stringResource(label)) }
        }
    }
}

@Composable
private fun LeaseDetails(
    lease: OperationLease?,
    host: Boolean,
    canSeeFinance: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onBack: () -> Unit,
) {
    LeaseFrame(R.string.ops_lease_details_title, onBack) {
        if (lease == null) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        LeaseCard {
            Row(horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small)) {
                Column(Modifier.weight(1f)) {
                    LeaseHeading(stringResource(R.string.ops_lease_occupant_room, lease.occupant, lease.room))
                    LeaseSecondary(lease.property)
                }
                LeaseStateLabel(lease.status)
            }
            LeaseDivider()
            val startLabel = if (lease.status == LeaseStatus.Active || lease.status == LeaseStatus.Ended) R.string.ops_lease_start_date
            else R.string.ops_lease_expected_start
            LeaseData(startLabel, lease.since)
            LeaseData(R.string.ops_lease_monthly_rent_label, leaseMoney(lease.rent))
        }
        if (lease.status == LeaseStatus.Draft) {
            LeaseSecondary(stringResource(R.string.ops_lease_draft_no_hold))
        }
        LeaseAction(R.string.ops_lease_agreement, kind = RentoraButtonKind.Outlined) {
            onNavigate(OperationsPage.Agreement)
        }
        if (host && lease.canLinkExternal()) {
            LeaseAction(R.string.ops_lease_invite_link, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.Invite)
            }
        }
        if (lease.status == LeaseStatus.AwaitingHandover) {
            LeaseAction(R.string.ops_lease_handover, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.Handover)
            }
        }
        if (canSeeFinance && (lease.status == LeaseStatus.Active || lease.status == LeaseStatus.Ended)) {
            LeaseAction(R.string.ops_lease_invoices, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.Invoices)
            }
        }
        if (lease.status == LeaseStatus.Active) {
            for ((title, route) in listOf(
                R.string.ops_lease_maintenance to OperationsPage.Maintenance,
                R.string.ops_lease_renew to OperationsPage.Renewal,
                R.string.ops_lease_checkout to OperationsPage.Checkout,
            )) {
                LeaseAction(title, kind = RentoraButtonKind.Outlined) { onNavigate(route) }
            }
        } else if (canSeeFinance && lease.status == LeaseStatus.Ended) {
            LeaseAction(R.string.operations_settlement, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.Settlement)
            }
        }
    }
}

@Composable
private fun AddLease(
    feedback: OperationFeedback?,
    host: Boolean,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    var occupant by remember { mutableStateOf("") }
    var room by rememberSaveable { mutableStateOf("") }
    var property by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf("") }
    var rent by rememberSaveable { mutableStateOf("") }
    var external by rememberSaveable { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val amount = rent.toLongOrNull() ?: 0L
    val startsOn = parseOperationDate(date)
    val canSubmit = occupant.isNotBlank() && room.isNotBlank() && property.isNotBlank() && startsOn != null && amount in 1..MaxMoney
    LeaseReturnAfterSave(submitted, feedback, onBack)
    LeaseFrame(
        title = R.string.ops_lease_create,
        onBack = onBack,
        footer = {
            if (host) LeaseAction(R.string.ops_lease_create, enabled = canSubmit) {
                startsOn ?: return@LeaseAction
                submitted = true
                onAction(OperationsAction.AddLease(occupant.trim(), property.trim(), room.trim(), startsOn, amount, !external))
            }
        },
    ) {
        if (!host) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        LeaseInput(R.string.ops_lease_person, occupant) { occupant = it.take(100) }
        LeaseInput(R.string.ops_lease_property, property) { property = it.take(100) }
        LeaseInput(R.string.ops_lease_room, room) { room = it.take(32) }
        LeaseInput(R.string.ops_lease_start_date_input, date) { date = it.take(10) }
        if (date.length == 10 && startsOn == null) LeaseSecondary(stringResource(R.string.operations_date_invalid))
        LeaseInput(R.string.ops_lease_monthly_rent_label, rent, numeric = true) { rent = it.take(15).filter(Char::isDigit) }
        LeaseCheck(stringResource(R.string.ops_lease_external_tenant), external, onToggle = { external = it })
    }
}

@Composable
private fun LeaseInvite(
    state: OperationsUiState,
    host: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
    onClaimInvite: (String) -> String?,
) {
    val lease = state.lease?.takeIf { host && it.canLinkExternal() }
    val invitation = lease?.id?.let(state.invitations::get)
    var value by remember(lease?.id) { mutableStateOf(invitation?.intendedEmail.orEmpty()) }
    var claimedLeaseId by rememberSaveable { mutableStateOf<String?>(null) }
    var claimFailed by rememberSaveable { mutableStateOf(false) }
    val claimedLease = state.leases.firstOrNull { it.id == claimedLeaseId }
    LeaseFrame(
        title = if (host) R.string.ops_lease_invite_link else R.string.ops_lease_invite_redeem,
        onBack = onBack,
        footer = {
            if (lease != null) {
                LeaseAction(R.string.ops_lease_invite_send, enabled = value.contains('@')) {
                    onAction(OperationsAction.SendInvite(lease.id, value))
                }
            } else if (!host && claimedLease == null) {
                LeaseAction(R.string.ops_lease_invite_submit, enabled = value.isNotBlank()) {
                    val linkedId = onClaimInvite(value)
                    claimFailed = linkedId == null
                    claimedLeaseId = linkedId
                    if (linkedId != null) value = ""
                }
            }
        },
    ) {
        if (!host) {
            if (claimedLease != null) {
                RentoraFeedback(
                    title = stringResource(R.string.ops_lease_invite_claimed),
                    message = stringResource(R.string.ops_lease_invite_claimed_message, claimedLease.room),
                    modifier = Modifier.fillMaxWidth(),
                    tone = RentoraTone.Success,
                )
                LeaseAction(R.string.ops_lease_details, kind = RentoraButtonKind.Outlined) {
                    onAction(OperationsAction.SelectLease(claimedLease.id))
                    onNavigate(OperationsPage.LeaseDetail)
                }
            } else {
                LeaseSecondary(stringResource(R.string.ops_lease_invite_code_hint))
                LeaseInput(R.string.ops_lease_invite_code, value) {
                    value = it.take(80)
                    claimFailed = false
                }
                if (claimFailed) {
                    RentoraFeedback(
                        title = stringResource(R.string.ops_lease_invite_unavailable),
                        message = stringResource(R.string.ops_lease_invite_unavailable_help),
                        modifier = Modifier.fillMaxWidth(),
                        tone = RentoraTone.Error,
                    )
                }
            }
        } else if (lease != null) {
            LeaseHeading(lease.occupant)
            LeaseSecondary(stringResource(R.string.ops_lease_invite_message, lease.room))
            LeaseInput(R.string.ops_lease_invite_email, value, keyboardType = KeyboardType.Email) {
                value = it.take(254)
            }
            invitation?.takeIf { it.intendedEmail == value.normalizedInviteEmail() }?.let { active ->
                val code = active.code ?: return@let
                RentoraFeedback(
                    title = stringResource(R.string.ops_lease_invite_sent),
                    message = stringResource(R.string.ops_lease_invite_mock_code, code),
                    modifier = Modifier.fillMaxWidth(),
                    tone = RentoraTone.Success,
                )
                LeaseSecondary(stringResource(R.string.ops_lease_invite_deadline, HoldDeadlineDisplay.format(active.expiresAt)))
            }
        } else {
            LeaseUnavailable()
        }
    }
}

@Composable
private fun LeaseAgreement(
    state: OperationsUiState,
    host: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val lease = state.lease
    val latest = state.agreement
    val hold = state.leaseHold
    var showRelease by rememberSaveable(hold?.id) { mutableStateOf(false) }
    var showRecordAcceptance by rememberSaveable(hold?.id, latest?.version) { mutableStateOf(false) }
    LeaseFrame(R.string.ops_lease_agreement_title, onBack) {
        if (lease == null) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        val agreement = if (lease.status == LeaseStatus.Active || lease.status == LeaseStatus.Ended) {
            state.currentAgreement
        } else latest?.takeUnless {
            it.status == AgreementStatus.Accepted && hold != null &&
                (hold.status == LeaseHoldStatus.Released || hold.agreementVersion != it.version)
        }
        val canRespond = hold?.status == LeaseHoldStatus.Held && agreement?.status == AgreementStatus.Proposed &&
            hold.agreementVersion == agreement.version
        if (lease.status != LeaseStatus.Active && lease.status != LeaseStatus.Ended) LeaseHoldBanner(lease, hold)
        if (host && lease.status == LeaseStatus.Draft) {
            LeaseAction(if (hold == null) R.string.ops_lease_hold_start else R.string.ops_lease_hold_restart) {
                onAction(OperationsAction.StartLeaseHold(lease.id))
            }
        }
        if (agreement == null) {
            RentoraFeedback(
                title = stringResource(R.string.ops_lease_no_agreement),
                message = stringResource(R.string.ops_lease_no_agreement_message),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            AgreementSummary(agreement)
            RentoraStatusLabel(stringResource(agreement.status.label), agreement.status.tone)
            if (!host && canRespond) {
                LeaseAction(R.string.ops_lease_accept_agreement) {
                    onAction(OperationsAction.DecideAgreement(agreement.version, true))
                }
                LeaseAction(R.string.ops_lease_decline_agreement, kind = RentoraButtonKind.Outlined) {
                    onAction(OperationsAction.DecideAgreement(agreement.version, false))
                }
            }
            if (host && !lease.linked && canRespond) {
                LeaseAction(R.string.ops_lease_record_external_acceptance) { showRecordAcceptance = true }
            }
        }
        if (latest != null) {
            LeaseAction(R.string.ops_lease_history, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.AgreementHistory)
            }
        }
        if (host && lease.status == LeaseStatus.PendingTerms && hold?.status == LeaseHoldStatus.Held && agreement?.status != AgreementStatus.Proposed) {
            LeaseAction(R.string.ops_lease_create_agreement) { onNavigate(OperationsPage.CreateAgreement) }
        }
        if (lease.status == LeaseStatus.AwaitingHandover || (host && lease.status == LeaseStatus.PendingTerms)) {
            val actionLabel = if (lease.status == LeaseStatus.AwaitingHandover) R.string.ops_lease_handover else R.string.ops_lease_prepare_handover
            LeaseAction(actionLabel, kind = RentoraButtonKind.Outlined) {
                onNavigate(OperationsPage.Handover)
            }
        }
        if (host && hold != null && (lease.status == LeaseStatus.PendingTerms || lease.status == LeaseStatus.AwaitingHandover)) {
            LeaseAction(R.string.ops_lease_hold_release, kind = RentoraButtonKind.Outlined) { showRelease = true }
            if (showRelease) LeaseNoteDialog(R.string.ops_lease_hold_release, R.string.ops_lease_hold_release_reason, { showRelease = false }) { reason ->
                showRelease = false
                onAction(OperationsAction.ReleaseLeaseHold(lease.id, hold.id, reason))
            }
        }
        if (showRecordAcceptance && canRespond) {
            LeaseNoteDialog(R.string.ops_lease_record_external_acceptance, R.string.ops_lease_external_acceptance_note, { showRecordAcceptance = false }) { note ->
                showRecordAcceptance = false
                onAction(OperationsAction.RecordExternalAcceptance(lease.id, agreement.version, note))
            }
        }
    }
}

@Composable
private fun AgreementHistory(state: OperationsUiState, onBack: () -> Unit) {
    LeaseFrame(R.string.ops_lease_history, onBack) {
        val versions = state.agreements.filter { it.leaseId == state.selectedLeaseId }.sortedByDescending { it.version }
        if (versions.isEmpty()) LeaseUnavailable()
        versions.forEach {
            AgreementSummary(it)
            RentoraStatusLabel(stringResource(it.status.label), it.status.tone)
        }
    }
}

@Composable
private fun CreateAgreement(
    state: OperationsUiState,
    host: Boolean,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val lease = state.lease
    var rent by rememberSaveable(lease?.id) { mutableStateOf(lease?.rent?.toString().orEmpty()) }
    var deposit by rememberSaveable(lease?.id) { mutableStateOf(state.agreement?.deposit?.toString().orEmpty()) }
    var lastDay by rememberSaveable(lease?.id) { mutableStateOf("") }
    var term by rememberSaveable(lease?.id) { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val rentAmount = rent.toLongOrNull()
    val depositAmount = deposit.toLongOrNull()
    val startsOn = lease?.plannedStartOn
    val parsedLastDay = parseOperationDate(lastDay)
    val validPeriod = startsOn != null && parsedLastDay != null && parsedLastDay >= startsOn
    val canOffer = host && lease?.status == LeaseStatus.PendingTerms && state.leaseHold?.status == LeaseHoldStatus.Held &&
        state.agreement?.status != AgreementStatus.Proposed
    LeaseReturnAfterSave(submitted, state.feedback, onBack)
    LeaseFrame(
        title = R.string.ops_lease_create_agreement,
        onBack = onBack,
        footer = {
            if (canOffer) {
                LeaseAction(
                    R.string.ops_lease_propose_agreement,
                    enabled = rentAmount != null && rentAmount in 1..MaxMoney &&
                        depositAmount != null && depositAmount in 0..MaxMoney && validPeriod,
                ) {
                    if (rentAmount != null && depositAmount != null && parsedLastDay != null) {
                        submitted = true
                        onAction(OperationsAction.ProposeAgreement(rentAmount, depositAmount, term.trim(), parsedLastDay))
                    }
                }
            }
        },
    ) {
        if (!canOffer || startsOn == null) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        LeaseInput(R.string.ops_lease_monthly_rent_label, rent, numeric = true) { rent = it.take(15).filter(Char::isDigit) }
        LeaseInput(R.string.ops_lease_deposit, deposit, numeric = true) { deposit = it.take(15).filter(Char::isDigit) }
        LeaseData(R.string.ops_lease_start_date, startsOn.operationDateLabel())
        LeaseInput(R.string.ops_lease_last_day_input, lastDay) { lastDay = it.take(10) }
        if (lastDay.length == 10 && !validPeriod) LeaseSecondary(stringResource(R.string.operations_date_invalid))
        LeaseInput(R.string.ops_lease_terms_note, term) { term = it.take(160) }
    }
}

@Composable
private fun LeaseHandover(
    state: OperationsUiState,
    host: Boolean,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val lease = state.lease
    val agreement = state.agreement
    val hold = state.leaseHold
    val accepted = hold?.status == LeaseHoldStatus.Confirmed && agreement?.status == AgreementStatus.Accepted &&
        hold.agreementVersion == agreement.version
    val metersRecorded = lease != null && state.hasInitialMeters(lease.id)
    var keysAccepted by rememberSaveable(hold?.id, host) { mutableStateOf(false) }
    var externalNote by rememberSaveable(hold?.id) { mutableStateOf("") }
    val acknowledged = hold?.renterAcknowledged == true
    val keysChecked = lease?.status == LeaseStatus.Active || keysAccepted || (!host && acknowledged)
    val ready = accepted && metersRecorded && keysAccepted && if (lease.linked) acknowledged else externalNote.isNotBlank()
    LeaseFrame(
        title = R.string.ops_lease_agreement_title,
        onBack = onBack,
        footer = {
            if (lease?.status == LeaseStatus.AwaitingHandover && hold != null) {
                if (host) {
                    LeaseAction(
                        if (ready) R.string.ops_lease_confirm_handover else R.string.ops_lease_not_ready,
                        enabled = ready,
                    ) { onAction(OperationsAction.ConfirmHandover(lease.id, hold.id, keysAccepted, externalNote)) }
                } else if (!acknowledged) {
                    LeaseAction(R.string.ops_lease_acknowledge_handover, enabled = accepted && keysAccepted) {
                        onAction(OperationsAction.AcknowledgeHandover(lease.id, hold.id, keysAccepted))
                    }
                }
            }
        },
    ) {
        if (lease == null) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        LeaseHoldBanner(lease, hold)
        if (agreement != null && (accepted || agreement.status == AgreementStatus.Proposed)) AgreementSummary(agreement)
        LeaseDivider(Modifier.padding(vertical = RentoraSpacing.content))
        LeaseHeading(stringResource(R.string.ops_lease_handover_checklist))
        LeaseCheck(
            text = if (accepted) stringResource(R.string.ops_lease_terms_accepted, agreement.version)
            else stringResource(R.string.ops_lease_terms_pending),
            checked = accepted,
        )
        if (host) {
            LeaseCheck(
                text = stringResource(if (metersRecorded) R.string.ops_lease_meters_recorded else R.string.ops_lease_meters_pending),
                checked = metersRecorded,
            )
            if (!metersRecorded && (lease.status == LeaseStatus.PendingTerms || lease.status == LeaseStatus.AwaitingHandover)) {
                LeaseInitialMeters(lease, onAction)
            }
        }
        LeaseCheck(
            text = stringResource(if (keysChecked) R.string.ops_lease_keys_confirmed else R.string.ops_lease_keys_toggle),
            checked = keysChecked,
            onToggle = if (accepted && lease.status == LeaseStatus.AwaitingHandover && (host || !acknowledged)) ({ keysAccepted = it }) else null,
        )
        if (lease.linked && lease.status == LeaseStatus.AwaitingHandover) {
            LeaseCheck(
                text = stringResource(if (acknowledged) R.string.ops_lease_renter_handover_confirmed else R.string.ops_lease_renter_handover_pending),
                checked = acknowledged,
            )
        }
        if (host && !lease.linked && lease.status == LeaseStatus.AwaitingHandover) {
            LeaseInput(R.string.ops_lease_external_handover_note, externalNote, multiline = true) { externalNote = it.take(160) }
        }
        if (lease.status == LeaseStatus.Active) {
            RentoraStatusLabel(stringResource(R.string.ops_lease_handover_completed), RentoraTone.Success)
        }
    }
}

@Composable
private fun LeaseInitialMeters(lease: OperationLease, onAction: (OperationsAction) -> Unit) {
    var electricity by rememberSaveable(lease.id) { mutableStateOf("") }
    var water by rememberSaveable(lease.id) { mutableStateOf("") }
    val electricityValue = electricity.toIntOrNull()
    val waterValue = water.toIntOrNull()
    LeaseInput(R.string.ops_lease_initial_electricity, electricity, numeric = true) { electricity = it.filter(Char::isDigit).take(9) }
    LeaseInput(R.string.ops_lease_initial_water, water, numeric = true) { water = it.filter(Char::isDigit).take(9) }
    LeaseAction(R.string.ops_lease_record_initial_meters, enabled = electricityValue != null && waterValue != null, kind = RentoraButtonKind.Outlined) {
        if (electricityValue != null && waterValue != null) {
            onAction(OperationsAction.RecordInitialMeters(lease.id, electricityValue, waterValue))
        }
    }
}

@Composable
internal fun LeaseNoteDialog(title: Int, label: Int, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { LeaseInput(label, note, multiline = true) { note = it.take(160) } },
        confirmButton = {
            TextButton(onClick = { onSubmit(note) }, enabled = note.isNotBlank()) { Text(stringResource(R.string.operations_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.market_close)) } },
    )
}

private val HoldDeadlineDisplay = DateTimeFormatter.ofPattern("HH:mm · dd/MM/uuuu").withZone(ZoneId.of("Asia/Ho_Chi_Minh"))

@Composable
private fun LeaseHoldBanner(lease: OperationLease, hold: OperationLeaseHold?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shape = RentoraShapes.card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(RentoraSpacing.content),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ops_lease_hold_status), style = MaterialTheme.typography.bodySmall)
                Text(
                    text = stringResource(
                        when {
                            lease.status == LeaseStatus.Active -> R.string.ops_lease_hold_complete
                            hold?.status == LeaseHoldStatus.Confirmed -> R.string.ops_lease_hold_confirmed
                            hold?.status == LeaseHoldStatus.Held -> R.string.ops_lease_hold_pending
                            hold?.status == LeaseHoldStatus.Released -> R.string.ops_lease_hold_released
                            hold?.status == LeaseHoldStatus.Expired -> R.string.ops_lease_hold_expired
                            else -> R.string.ops_lease_hold_missing
                        },
                        lease.room,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (hold?.status == LeaseHoldStatus.Held) {
                    Text(stringResource(R.string.ops_lease_hold_deadline, HoldDeadlineDisplay.format(hold.expiresAt)), style = MaterialTheme.typography.bodySmall)
                }
                if (lease.status == LeaseStatus.AwaitingHandover) {
                    Text(stringResource(R.string.ops_lease_hold_planned, lease.since), style = MaterialTheme.typography.bodySmall)
                }
            }
            LeaseGlyph(R.drawable.ops_lease_hold_lock, tint = colors.primary)
        }
    }
}

@Composable
private fun AgreementSummary(agreement: OperationAgreement) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { LeaseHeading(stringResource(R.string.ops_lease_terms_heading)) }
        RentoraStatusLabel(stringResource(R.string.ops_lease_version, agreement.version), RentoraTone.Success)
    }
    LeaseCard(tinted = true) {
        LeaseData(R.string.ops_lease_monthly_rent_label, leaseMoney(agreement.rent))
        LeaseData(R.string.ops_lease_deposit, leaseMoney(agreement.deposit))
        val period = agreement.period
        if (period != null) {
            LeaseData(R.string.ops_lease_term, stringResource(R.string.operations_period, period.startsOn.operationDateLabel(), period.lastDay.operationDateLabel()))
            if (agreement.term.isNotBlank()) LeaseData(R.string.ops_lease_terms_note, agreement.term)
        } else if (agreement.term.isNotBlank()) {
            LeaseData(R.string.ops_lease_term, agreement.term)
        }
    }
}

private val AgreementStatus.label: Int
    get() = when (this) {
        AgreementStatus.Draft -> R.string.ops_lease_agreement_draft
        AgreementStatus.Proposed -> R.string.ops_lease_agreement_proposed
        AgreementStatus.Accepted -> R.string.ops_lease_agreement_accepted
        AgreementStatus.Declined -> R.string.ops_lease_agreement_declined
        AgreementStatus.Superseded -> R.string.ops_lease_agreement_superseded
        AgreementStatus.Expired -> R.string.ops_lease_agreement_expired
    }

private val AgreementStatus.tone: RentoraTone
    get() = when (this) {
        AgreementStatus.Draft, AgreementStatus.Superseded -> RentoraTone.Neutral
        AgreementStatus.Proposed -> RentoraTone.Information
        AgreementStatus.Accepted -> RentoraTone.Success
        AgreementStatus.Declined, AgreementStatus.Expired -> RentoraTone.Error
    }

@Composable
private fun MaintenanceList(
    state: OperationsUiState,
    host: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf<TicketStatus?>(null) }
    val tickets = state.tickets
    val filters = listOf(null) + TicketStatus.entries
    val visible = tickets.filter { filter == null || it.status == filter }
    LeaseFrame(
        title = R.string.ops_lease_maintenance,
        onBack = onBack,
        actions = {
            IconButton(onClick = { onNavigate(OperationsPage.NewMaintenance) }) {
                LeaseGlyph(
                    icon = R.drawable.ops_lease_maintenance_add,
                    tint = MaterialTheme.colorScheme.primary,
                    description = stringResource(R.string.ops_lease_ticket_create),
                )
            }
        },
        underHeader = {
            LeaseChips(filters, filter, label = { status ->
                if (status == null) stringResource(R.string.ops_lease_filter_all, tickets.size)
                else stringResource(R.string.ops_lease_ticket_filter_count, stringResource(status.filterLabel), tickets.count { it.status == status })
            }, onSelect = { filter = it })
        },
    ) {
        if (visible.isEmpty()) {
            RentoraFeedback(
                title = stringResource(R.string.ops_lease_ticket_empty),
                message = stringResource(R.string.ops_lease_ticket_empty_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        visible.forEach { ticket ->
            fun details() {
                onAction(OperationsAction.SelectTicket(ticket.id))
                onNavigate(OperationsPage.MaintenanceDetail)
            }
            fun update(status: TicketStatus) {
                onAction(OperationsAction.SelectTicket(ticket.id))
                onAction(OperationsAction.UpdateTicket(ticket.id, ticket.version, status))
            }
            MaintenanceCard(ticket, state.ticketTransitions(ticket, host), ::details, ::update)
        }
    }
}

@Composable
private fun MaintenanceCard(
    ticket: OperationTicket,
    allowed: List<TicketStatus>,
    onOpen: () -> Unit,
    onUpdate: (TicketStatus) -> Unit,
) {
    LeaseCard {
        TicketHeading(ticket, onOpen)
        when (ticket.status) {
            TicketStatus.Submitted -> {
                TicketDescription(ticket = ticket, compact = true)
                LeaseDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
                ) {
                    RentoraButton(
                        text = stringResource(R.string.ops_lease_ticket_reply),
                        onClick = onOpen,
                        modifier = Modifier.weight(1f),
                        minHeight = RentoraSizes.touchTarget,
                        kind = RentoraButtonKind.Outlined,
                    )
                    if (TicketStatus.Acknowledged in allowed) {
                        RentoraButton(
                            text = stringResource(R.string.ops_lease_ticket_start),
                            onClick = { onUpdate(TicketStatus.Acknowledged) },
                            modifier = Modifier.weight(1f),
                            minHeight = RentoraSizes.touchTarget,
                        )
                    }
                }
            }
            TicketStatus.Acknowledged, TicketStatus.InProgress -> {
                val visit = ticket.visitLabel
                if (visit != null) {
                    val colors = MaterialTheme.colorScheme
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .background(colors.surfaceVariant, RentoraShapes.control)
                            .padding(horizontal = RentoraSpacing.medium, vertical = RentoraSpacing.small),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
                    ) {
                        LeaseGlyph(R.drawable.ops_lease_maintenance_tool, tint = colors.onSurfaceVariant)
                        Text(visit, style = MaterialTheme.typography.bodySmall)
                    }
                }
                LeaseDivider()
                val next = allowed.firstOrNull { it == TicketStatus.InProgress || it == TicketStatus.Resolved }
                TicketFooter(
                    caption = ticketByline(ticket),
                    label = next?.let { ticket.transitionLabel(it) } ?: R.string.ops_lease_details,
                    onClick = if (next == null) onOpen else ({ onUpdate(next) }),
                )
            }
            TicketStatus.Resolved, TicketStatus.Closed, TicketStatus.Canceled -> {
                LeaseDivider()
                val status = stringResource(ticket.status.label)
                val latest = ticket.timeline.filterIsInstance<TicketEvent.Transition>().lastOrNull()
                TicketFooter(
                    caption = if (latest == null) status else stringResource(R.string.ops_lease_ticket_status_time, status, HoldDeadlineDisplay.format(latest.at)),
                    label = R.string.ops_lease_ticket_history,
                    onClick = onOpen,
                )
            }
        }
    }
}

@Composable
private fun TicketHeading(ticket: OperationTicket, onOpen: (() -> Unit)? = null) {
    val location = listOf("#${ticket.id.removePrefix("#")}", ticket.room, ticket.property)
        .filter(String::isNotBlank).joinToString(" · ")
    Row(
        modifier = Modifier.fillMaxWidth().then(if (onOpen == null) Modifier else Modifier
            .defaultMinSize(minHeight = RentoraSizes.touchTarget).clickable(role = Role.Button, onClick = onOpen)),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
    ) {
        Column(Modifier.weight(1f)) {
            LeaseSecondary(location)
            Text(ticket.title, style = MaterialTheme.typography.titleMedium)
        }
        RentoraStatusLabel(stringResource(ticket.status.label), ticket.status.tone)
    }
}

@Composable
private fun TicketDescription(ticket: OperationTicket, compact: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        verticalAlignment = Alignment.Top,
    ) {
        if (compact) TicketImage(ticket, Modifier.size(72.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny),
        ) {
            Text(
                text = ticket.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val byline = ticketByline(ticket)
            if (byline.isNotEmpty()) LeaseSecondary(byline)
        }
    }
}

@Composable
private fun TicketImage(ticket: OperationTicket, modifier: Modifier) {
    val bitmap = rememberAccountAvatar(ticket.attachmentUri)
    val description = stringResource(R.string.ops_lease_ticket_photo, ticket.room)
    if (bitmap != null) {
        Image(bitmap, description, modifier.clip(RentoraShapes.card), contentScale = ContentScale.Crop)
    } else if (ticket.hasFixturePhoto) {
        Image(
            painterResource(R.drawable.ops_lease_maintenance_sample),
            description,
            modifier.clip(RentoraShapes.card),
            contentScale = ContentScale.Crop,
        )
    }
}

private fun ticketByline(ticket: OperationTicket): String {
    val opened = ticket.timeline.firstOrNull()?.at?.let(HoldDeadlineDisplay::format) ?: ticket.dateLabel
    return listOf(ticket.author, opened).filter(String::isNotBlank).joinToString(" · ")
}

@Composable
private fun TicketFooter(caption: String, label: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { LeaseSecondary(caption) }
        TextButton(onClick = onClick) { Text(stringResource(label)) }
    }
}

@Composable
private fun MaintenanceDetails(
    state: OperationsUiState,
    host: Boolean,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val ticket = state.ticket
    var reply by rememberSaveable(ticket?.id) { mutableStateOf("") }
    var replyingToVersion by remember(ticket?.id) { mutableStateOf<Int?>(null) }
    var decision by remember(ticket?.id) { mutableStateOf<OperationsAction.UpdateTicket?>(null) }
    LaunchedEffect(ticket?.version, state.feedback, replyingToVersion) {
        val submittedVersion = replyingToVersion ?: return@LaunchedEffect
        if (ticket != null && ticket.version > submittedVersion) {
            val addedReply = ticket.timeline.lastOrNull() as? TicketEvent.Reply
            val expectedActor = if (host) TicketActor.Host else TicketActor.Renter
            if (addedReply?.actor == expectedActor && addedReply.text == reply.trim()) reply = ""
            replyingToVersion = null
        } else if (state.feedback != null && state.feedback != OperationFeedback.Saved) {
            replyingToVersion = null
        }
    }
    LeaseFrame(R.string.ops_lease_ticket_details, onBack) {
        if (ticket == null) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        LeaseCard {
            TicketHeading(ticket)
            TicketDescription(ticket, compact = false)
            TicketImage(ticket, Modifier.fillMaxWidth().height(180.dp))
        }
        if (ticket.visitLabel != null) {
            RentoraFeedback(
                title = stringResource(R.string.ops_lease_ticket_appointment),
                message = ticket.visitLabel,
                modifier = Modifier.fillMaxWidth(),
                tone = RentoraTone.Information,
            )
        }
        LeaseHeading(stringResource(R.string.ops_lease_ticket_timeline))
        LeaseCard {
            if (ticket.timeline.isEmpty()) LeaseSecondary(stringResource(ticket.status.label))
            ticket.timeline.forEachIndexed { index, entry ->
                if (index > 0) LeaseDivider()
                val actor = stringResource(if (entry.actor == TicketActor.Host) R.string.ops_lease_ticket_actor_host else R.string.ops_lease_ticket_actor_renter)
                LeaseSecondary(stringResource(R.string.ops_lease_ticket_status_time, actor, HoldDeadlineDisplay.format(entry.at)))
                when (entry) {
                    is TicketEvent.Transition -> {
                        val label = if (entry.previous == TicketStatus.Resolved && entry.status == TicketStatus.InProgress) {
                            R.string.ops_lease_ticket_reopened
                        } else entry.status.label
                        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
                        entry.reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                    is TicketEvent.Reply -> Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (state.canReplyToTicket(ticket, host)) {
            LeaseInput(R.string.ops_lease_ticket_reply, reply, multiline = true) { reply = it.take(500) }
            LeaseAction(R.string.ops_lease_ticket_reply_send, enabled = reply.isNotBlank() && replyingToVersion == null, kind = RentoraButtonKind.Outlined) {
                replyingToVersion = ticket.version
                onAction(OperationsAction.ReplyToTicket(ticket.id, ticket.version, reply))
            }
        }
        for (next in state.ticketTransitions(ticket, host)) {
            val outlined = next == TicketStatus.Canceled || (ticket.status == TicketStatus.Resolved && next == TicketStatus.InProgress)
            LeaseAction(ticket.transitionLabel(next), kind = if (outlined) RentoraButtonKind.Outlined else RentoraButtonKind.Primary) {
                val action = OperationsAction.UpdateTicket(ticket.id, ticket.version, next)
                if (outlined || next == TicketStatus.Closed) decision = action else onAction(action)
            }
        }
    }
    val pending = decision ?: return
    if (pending.status == TicketStatus.Closed) {
        AlertDialog(
            onDismissRequest = { decision = null },
            title = { Text(stringResource(R.string.ops_lease_ticket_close)) },
            text = { Text(stringResource(R.string.ops_lease_ticket_close_help)) },
            confirmButton = { TextButton(onClick = { decision = null; onAction(pending) }) { Text(stringResource(R.string.operations_confirm)) } },
            dismissButton = { TextButton(onClick = { decision = null }) { Text(stringResource(R.string.market_close)) } },
        )
    } else {
        val title = if (pending.status == TicketStatus.Canceled) R.string.ops_lease_ticket_cancel else R.string.ops_lease_ticket_reopen
        LeaseNoteDialog(title, R.string.ops_lease_ticket_reason, { decision = null }) { reason ->
            decision = null
            onAction(pending.copy(reason = reason))
        }
    }
}

private fun OperationTicket.transitionLabel(next: TicketStatus): Int = when (next) {
    TicketStatus.Acknowledged -> R.string.ops_lease_ticket_start
    TicketStatus.InProgress -> if (status == TicketStatus.Resolved) R.string.ops_lease_ticket_reopen else R.string.ops_lease_ticket_begin
    TicketStatus.Resolved -> R.string.ops_lease_ticket_complete
    TicketStatus.Closed -> R.string.ops_lease_ticket_close
    TicketStatus.Canceled -> R.string.ops_lease_ticket_cancel
    TicketStatus.Submitted -> R.string.ops_lease_ticket_submitted
}

@Composable
private fun NewMaintenance(
    state: OperationsUiState,
    host: Boolean,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val available = state.leases.filter { it.status != LeaseStatus.Ended }
    var leaseId by rememberSaveable { mutableStateOf(state.lease?.id ?: available.firstOrNull()?.id) }
    val lease = available.firstOrNull { it.id == leaseId } ?: available.firstOrNull()
    var title by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf("") }
    var attachment by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var checkingPhoto by remember { mutableStateOf(false) }
    var invalidPhoto by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val originalSelectedTicket = remember { state.selectedTicketId }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) {
            checkingPhoto = true
            invalidPhoto = false
            scope.launch {
                val photo = readLocalPhoto(resolver, uri)
                if (photo == null) {
                    invalidPhoto = true
                } else {
                    preview = photo
                    attachment = uri.toString()
                }
                checkingPhoto = false
            }
        }
    }
    val canSubmit = lease != null && title.isNotBlank() && details.isNotBlank() && !checkingPhoto && !invalidPhoto && !submitted
    LaunchedEffect(submitted, state.selectedTicketId, state.feedback) {
        if (submitted && state.feedback == OperationFeedback.Saved && state.selectedTicketId != originalSelectedTicket) {
            onBack()
        } else if (submitted && state.feedback != null && state.feedback != OperationFeedback.Saved) {
            submitted = false
        }
    }
    LeaseFrame(
        title = R.string.ops_lease_ticket_create,
        onBack = onBack,
        footer = {
            LeaseAction(R.string.ops_lease_ticket_send, enabled = canSubmit) {
                if (lease != null) {
                    submitted = true
                    onAction(OperationsAction.CreateTicket(title.trim(), details.trim(), lease.id, attachment))
                }
            }
        },
    ) {
        if (lease == null) {
            LeaseUnavailable()
            return@LeaseFrame
        }
        LeaseHeading(stringResource(R.string.ops_lease_room))
        val leaseLabels = available.associateWith { choice ->
            if (host) stringResource(R.string.ops_lease_occupant_room, choice.property, choice.room) else choice.room
        }
        LeaseChips(available, lease, label = { leaseLabels.getValue(it) }, onSelect = { leaseId = it.id })
        LeaseInput(R.string.ops_lease_ticket_title, title) { title = it.take(120) }
        LeaseInput(R.string.ops_lease_ticket_description, details, multiline = true) { details = it.take(1000) }
        LeaseAction(R.string.ops_lease_ticket_attach, enabled = !checkingPhoto, kind = RentoraButtonKind.Outlined) {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
        if (invalidPhoto) {
            RentoraFeedback(
                title = stringResource(R.string.ops_lease_ticket_attachment_error),
                message = stringResource(R.string.ops_lease_ticket_attachment_retry),
                tone = RentoraTone.Error,
            )
        }
        preview?.let { photo ->
            Image(
                bitmap = photo,
                contentDescription = stringResource(R.string.ops_lease_ticket_attached),
                modifier = Modifier.fillMaxWidth().height(144.dp).clip(RentoraShapes.image),
                contentScale = ContentScale.Crop,
            )
        }
        if (attachment != null || invalidPhoto) {
            LeaseAction(R.string.ops_lease_ticket_remove_attachment, enabled = !checkingPhoto, kind = RentoraButtonKind.Text) {
                attachment = null
                preview = null
                invalidPhoto = false
            }
        }
    }
}

private val TicketStatus.label: Int
    get() = when (this) {
        TicketStatus.Submitted -> R.string.ops_lease_ticket_submitted
        TicketStatus.Acknowledged -> R.string.ops_lease_ticket_acknowledged
        TicketStatus.InProgress -> R.string.ops_lease_ticket_in_progress
        TicketStatus.Resolved -> R.string.ops_lease_ticket_resolved
        TicketStatus.Closed -> R.string.ops_lease_ticket_closed
        TicketStatus.Canceled -> R.string.ops_lease_ticket_canceled
    }

private val TicketStatus.filterLabel: Int get() = if (this == TicketStatus.Submitted) R.string.ops_lease_ticket_filter_new else label

private val TicketStatus.tone: RentoraTone
    get() = when (this) {
        TicketStatus.Submitted, TicketStatus.Acknowledged -> RentoraTone.Information
        TicketStatus.InProgress -> RentoraTone.Warning
        TicketStatus.Resolved -> RentoraTone.Success
        TicketStatus.Closed, TicketStatus.Canceled -> RentoraTone.Neutral
    }

@Composable
private fun LeaseFrame(
    title: Int,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    underHeader: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                Box(
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (onBack == null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = RentoraSpacing.page),
                            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(title),
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                            )
                            actions()
                        }
                    } else {
                        Text(
                            stringResource(title),
                            modifier = Modifier.padding(horizontal = 64.dp, vertical = RentoraSpacing.small)
                                .semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = RentoraSpacing.small),
                        ) {
                            LeaseGlyph(R.drawable.account_back, description = stringResource(R.string.ops_lease_back))
                        }
                        Row(Modifier.align(Alignment.CenterEnd).padding(end = RentoraSpacing.small), content = actions)
                    }
                }
                LeaseDivider()
                if (underHeader != null) {
                    underHeader()
                    LeaseDivider()
                }
            }
        },
        bottomBar = {
            if (footer != null) {
                Column {
                    LeaseDivider()
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = RentoraSpacing.content, vertical = RentoraSpacing.medium),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.widthIn(max = 520.dp).fillMaxWidth()) { footer() }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 552.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = RentoraSpacing.page, vertical = RentoraSpacing.section),
                verticalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
                content = content,
            )
        }
    }
}

@Composable
private fun <T> LeaseChips(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
            .padding(horizontal = RentoraSpacing.page, vertical = RentoraSpacing.tiny),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                modifier = Modifier.defaultMinSize(minWidth = RentoraSizes.touchTarget, minHeight = RentoraSizes.touchTarget)
                    .clip(RentoraShapes.control)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(option) }),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = if (active) colors.primary else colors.surface,
                    contentColor = if (active) colors.onPrimary else colors.onSurface,
                    shape = RentoraShapes.control,
                    border = if (active) null else BorderStroke(1.dp, colors.outline),
                ) {
                    Text(
                        text = label(option),
                        modifier = Modifier.padding(horizontal = RentoraSpacing.medium, vertical = RentoraSpacing.small),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun LeaseTopAction(label: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RentoraShapes.control,
        color = colors.primary,
        contentColor = colors.onPrimary,
        modifier = Modifier.defaultMinSize(minHeight = 40.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = RentoraSpacing.medium, vertical = RentoraSpacing.small),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LeaseGlyph(R.drawable.ops_lease_create)
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun LeaseCheck(text: String, checked: Boolean, onToggle: ((Boolean) -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    Row(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = RentoraSizes.touchTarget)
            .then(if (onToggle == null) Modifier else Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onToggle)),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val appearance = if (checked) Modifier.background(colors.primary, shape)
        else Modifier.border(1.dp, RentoraTheme.colors.inputOutline, shape)
        Box(Modifier.size(22.dp).then(appearance), contentAlignment = Alignment.Center) {
            if (checked) LeaseGlyph(R.drawable.account_checked, tint = colors.onPrimary)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LeaseCard(tinted: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RentoraShapes.card,
        color = if (tinted) colors.surfaceContainerLow else colors.surface,
        border = BorderStroke(1.dp, colors.outline),
    ) {
        Column(
            modifier = Modifier.padding(RentoraSpacing.content),
            verticalArrangement = Arrangement.spacedBy(if (tinted) RentoraSpacing.tiny else RentoraSpacing.small),
            content = content,
        )
    }
}

@Composable
private fun LeaseData(label: Int, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
    ) {
        Text(
            stringResource(label),
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
    }
}

@Composable
private fun LeaseAction(
    label: Int,
    enabled: Boolean = true,
    kind: RentoraButtonKind = RentoraButtonKind.Primary,
    onClick: () -> Unit,
) {
    RentoraButton(
        text = stringResource(label),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        kind = kind,
    )
}

@Composable
private fun LeaseInput(
    label: Int,
    value: String,
    numeric: Boolean = false,
    multiline: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    RentoraTextField(
        value = value,
        onValueChange = onChange,
        label = stringResource(label),
        modifier = Modifier.fillMaxWidth(),
        singleLine = !multiline,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else keyboardType),
    )
}

@Composable
private fun LeaseHeading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun LeaseSecondary(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LeaseGlyph(
    icon: Int,
    description: String? = null,
    tint: Color = LocalContentColor.current,
) {
    Icon(painterResource(icon), contentDescription = description, tint = tint)
}

@Composable
private fun LeaseDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = MaterialTheme.colorScheme.outline)
}

@Composable
private fun LeaseUnavailable() {
    RentoraFeedback(
        title = stringResource(R.string.ops_lease_unavailable),
        message = stringResource(R.string.ops_lease_unavailable_hint),
        modifier = Modifier.fillMaxWidth(),
        tone = RentoraTone.Warning,
    )
}

@Composable
private fun LeaseStateLabel(status: LeaseStatus) {
    val (label, tone) = when (status) {
        LeaseStatus.Draft -> R.string.ops_lease_draft to RentoraTone.Neutral
        LeaseStatus.PendingTerms -> R.string.ops_lease_waiting_terms to RentoraTone.Information
        LeaseStatus.AwaitingHandover -> R.string.ops_lease_waiting to RentoraTone.Information
        LeaseStatus.Active -> R.string.ops_lease_active to RentoraTone.Success
        LeaseStatus.Ended -> R.string.ops_lease_ended to RentoraTone.Neutral
    }
    RentoraStatusLabel(stringResource(label), tone)
}

@Composable
private fun LeaseReturnAfterSave(submitted: Boolean, feedback: OperationFeedback?, onBack: () -> Unit) {
    LaunchedEffect(submitted, feedback) {
        if (submitted && feedback == OperationFeedback.Saved) onBack()
    }
}

@Composable
private fun leaseMoney(amount: Long): String {
    val number = remember(amount) { NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) }
    return stringResource(R.string.ops_lease_money, number)
}
