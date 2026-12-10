package vn.rentora.app.feature.operations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.presentation.NumberInput
import vn.rentora.app.feature.marketplace.presentation.formatNumber
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraIconButton
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.designsystem.RentoraSymbol

@Composable
internal fun LifecycleScreen(
    page: OperationsPage,
    state: OperationsUiState,
    host: Boolean,
    canSeeFinance: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
    businessDate: LocalDate,
    checkoutReadings: Map<MeterKind, Int>,
) {
    val lease = state.lease
    val title = stringResource(when (page) {
        OperationsPage.Renewal -> R.string.operations_renewal
        OperationsPage.Checkout -> R.string.operations_checkout
        else -> R.string.operations_settlement
    })
    var wantsRenewal by rememberSaveable(lease?.id) { mutableStateOf(false) }
    val renewal = state.renewal
    val currentAgreement = state.currentAgreement
    var renewalDecision by rememberSaveable(lease?.id, renewal?.version) { mutableStateOf<Boolean?>(null) }
    var recordExternalRenewal by rememberSaveable(lease?.id, renewal?.version) { mutableStateOf(false) }
    val checkout = state.checkout
    val settlement = state.settlement
    val ledgerRevision = state.ledgerRevisions[lease?.id] ?: 0
    val needsSettlement = settlement == null || settlement.ledgerRevision != ledgerRevision
    val settlementPreview = lease?.takeIf {
        page == OperationsPage.Settlement && host && it.status == LeaseStatus.Ended && needsSettlement
    }?.let { state.previewSettlement(it.id) }
    var wantsCheckout by rememberSaveable(lease?.id) { mutableStateOf(false) }
    var inspected by rememberSaveable(lease?.id, checkout?.version, host) { mutableStateOf(false) }
    var readings by rememberSaveable(lease?.id, checkout?.version, host, checkoutReadings) { mutableStateOf(false) }
    var keysReturned by rememberSaveable(lease?.id, checkout?.version, host) { mutableStateOf(false) }
    var recordExternalCheckout by rememberSaveable(lease?.id, checkout?.version) { mutableStateOf(false) }
    var recordExternalSettlement by rememberSaveable(lease?.id, settlement?.version, ledgerRevision) { mutableStateOf(false) }
    val readyToEnd = inspected && readings && keysReturned
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { LifecycleHeader(title, onBack) },
        bottomBar = {
            if (lease != null) {
                Surface {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Column(
                            Modifier.fillMaxWidth().padding(RentoraSpacing.page, 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when (page) {
                                OperationsPage.Renewal -> {
                                    if (lease.status == LeaseStatus.Active && currentAgreement?.period != null) {
                                        when {
                                            host && renewal?.status != AgreementStatus.Proposed ->
                                                LifecycleButton(R.string.operations_send_renewal) { wantsRenewal = true }
                                            host && !lease.linked && renewal?.status == AgreementStatus.Proposed ->
                                                LifecycleButton(R.string.operations_renewal_external_accept) { recordExternalRenewal = true }
                                            !host && renewal?.status == AgreementStatus.Proposed -> {
                                                LifecycleButton(R.string.operations_renewal_accept) { renewalDecision = true }
                                                RentoraButton(
                                                    stringResource(R.string.operations_decline), { renewalDecision = false },
                                                    Modifier.fillMaxWidth(), kind = RentoraButtonKind.Outlined,
                                                )
                                            }
                                        }
                                    }
                                }
                                OperationsPage.Checkout -> when (checkout?.status) {
                                    null -> if (lease.status == LeaseStatus.Active) LifecycleButton(R.string.operations_propose_checkout) { wantsCheckout = true }
                                    CheckoutStatus.Proposed -> if (host) LifecycleButton(R.string.operations_schedule_checkout) {
                                        onAction(OperationsAction.ScheduleCheckout(lease.id, checkout.version))
                                    }
                                    CheckoutStatus.Scheduled -> if (!host && checkout.renterAcknowledgedAt == null) {
                                        LifecycleButton(R.string.operations_renter_acknowledge_checkout) {
                                            onAction(OperationsAction.AcknowledgeCheckout(lease.id, checkout.version))
                                        }
                                    } else if (host) {
                                        val canEnd = readyToEnd && (!lease.linked || checkout.renterAcknowledgedAt != null)
                                        val label = when {
                                            !canEnd -> R.string.operations_checkout_not_ready
                                            lease.linked -> R.string.operations_finish_checkout
                                            else -> R.string.operations_checkout_record_external
                                        }
                                        LifecycleButton(label, enabled = canEnd) {
                                            if (lease.linked) onAction(OperationsAction.FinishOccupancy(lease.id, checkout.version, readyToEnd))
                                            else recordExternalCheckout = true
                                        }
                                    }
                                    CheckoutStatus.OccupancyEnded -> if (canSeeFinance) {
                                        LifecycleButton(R.string.operations_settlement) { onNavigate(OperationsPage.Settlement) }
                                    }
                                }
                                OperationsPage.Settlement -> {
                                    if (settlementPreview != null) {
                                        LifecycleButton(R.string.operations_prepare_settlement) {
                                            onAction(OperationsAction.PrepareSettlement(lease.id, settlementPreview))
                                        }
                                    } else if (settlement != null && !settlement.confirmed && !needsSettlement) {
                                        if (!host && lease.linked) LifecycleButton(R.string.operations_confirm_settlement) {
                                            onAction(OperationsAction.ConfirmSettlement(lease.id, settlement))
                                        } else if (host && !lease.linked) LifecycleButton(R.string.operations_record_external_settlement) {
                                            recordExternalSettlement = true
                                        }
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(RentoraSpacing.page),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            if (lease == null) {
                Text(stringResource(R.string.operations_choose_lease), style = MaterialTheme.typography.titleMedium)
                LifecycleButton(R.string.operations_back_to_leases) { onNavigate(OperationsPage.Leases) }
            } else {
                LifecycleLeaseSummary(lease, currentAgreement, businessDate)
                when (page) {
                    OperationsPage.Renewal -> {
                        val nextVersion = state.agreement?.version?.plus(1)
                            ?.takeIf { host && lease.status == LeaseStatus.Active }
                        RenewalSummary(currentAgreement, renewal, lease.linked, nextVersion) {
                            onNavigate(OperationsPage.AgreementHistory)
                        }
                    }
                    OperationsPage.Checkout -> {
                        val status = checkout?.status
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Text(stringResource(R.string.operations_checkout_checklist), style = MaterialTheme.typography.titleLarge)
                        if (checkout != null) {
                            val dateLabel = parseOperationDate(checkout.date)?.operationDateLabel() ?: checkout.date
                            Text(stringResource(R.string.operations_checkout_date, dateLabel))
                            if (checkout.note.isNotBlank()) Text(checkout.note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (status == CheckoutStatus.Scheduled && lease.linked) {
                            Text(stringResource(if (checkout.renterAcknowledgedAt == null) R.string.operations_checkout_waiting_for_renter else R.string.operations_checkout_renter_acknowledged))
                        }
                        if (status == CheckoutStatus.Scheduled && host) {
                            ChecklistRow(R.string.operations_inspect_room, inspected) { inspected = it }
                            ChecklistRow(R.string.operations_close_readings, readings, checkoutReadingLabel(checkoutReadings)) { readings = it }
                            ChecklistRow(R.string.operations_recover_keys, keysReturned) { keysReturned = it }
                        } else {
                            Text(stringResource(when (status) {
                                CheckoutStatus.Proposed -> R.string.operations_checkout_pending
                                CheckoutStatus.Scheduled -> R.string.operations_checkout_scheduled
                                CheckoutStatus.OccupancyEnded -> R.string.operations_checkout_ended
                                null -> R.string.operations_checkout_empty
                            }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (status == CheckoutStatus.OccupancyEnded && host && !lease.linked) {
                                checkout.externalEvidence?.let { Text(stringResource(R.string.operations_checkout_external_record, it)) }
                            }
                        }
                    }
                    OperationsPage.Settlement -> SettlementSummary(
                        settlement, lease, ledgerRevision, state.settlementHistory[lease.id].orEmpty(), settlementPreview,
                    )
                    else -> Unit
                }
            }
        }
    }

    if (wantsRenewal && lease != null && currentAgreement?.period != null) {
        RenewalOfferDialog(
            currentAgreement,
            onDismiss = { wantsRenewal = false },
            onSend = { lastDay, rent ->
                wantsRenewal = false
                onAction(OperationsAction.ProposeRenewal(lease.id, currentAgreement.version, lastDay, rent))
            },
        )
    }
    if (lease != null && renewal?.status == AgreementStatus.Proposed) {
        renewalDecision?.let { accept ->
            RenewalDecisionDialog(renewal, accept, { renewalDecision = null }) {
                renewalDecision = null
                onAction(OperationsAction.DecideRenewal(lease.id, renewal.version, accept))
            }
        }
        if (recordExternalRenewal) {
            LeaseNoteDialog(
                R.string.operations_renewal_external_accept, R.string.operations_renewal_external_note,
                onDismiss = { recordExternalRenewal = false },
            ) { evidence ->
                recordExternalRenewal = false
                onAction(OperationsAction.RecordExternalRenewalAcceptance(lease.id, renewal.version, evidence))
            }
        }
    }
    if (wantsCheckout && lease != null && checkout == null) {
        CheckoutDateDialog(
            earliestDate = lease.plannedStartOn,
            onDismiss = { wantsCheckout = false },
            onSend = { date, note ->
                wantsCheckout = false
                onAction(OperationsAction.ProposeCheckout(lease.id, date, note))
            },
        )
    }
    if (recordExternalCheckout && host && lease != null && !lease.linked && checkout?.status == CheckoutStatus.Scheduled) {
        LeaseNoteDialog(
            R.string.operations_checkout_record_external, R.string.operations_checkout_external_evidence,
            onDismiss = { recordExternalCheckout = false },
        ) { evidence ->
            recordExternalCheckout = false
            onAction(OperationsAction.FinishOccupancy(lease.id, checkout.version, readyToEnd, evidence))
        }
    }
    if (recordExternalSettlement && host && lease != null && !lease.linked && settlement != null && !settlement.confirmed) {
        LeaseNoteDialog(
            R.string.operations_record_external_settlement, R.string.operations_external_settlement_evidence,
            onDismiss = { recordExternalSettlement = false },
        ) { evidence ->
            recordExternalSettlement = false
            onAction(OperationsAction.RecordExternalSettlement(lease.id, settlement, evidence))
        }
    }
}

@Composable
private fun LifecycleHeader(title: String, onBack: () -> Unit) {
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp), contentAlignment = Alignment.Center) {
            Text(
                title,
                Modifier.padding(horizontal = 64.dp, vertical = RentoraSpacing.small).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            RentoraIconButton(
                RentoraSymbol.Back,
                stringResource(R.string.ops_lease_back),
                onBack,
                Modifier.align(Alignment.CenterStart).padding(start = RentoraSpacing.small),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun LifecycleLeaseSummary(lease: OperationLease, agreement: OperationAgreement?, businessDate: LocalDate) {
    val period = agreement?.period
    val summary = if (period != null) {
        stringResource(R.string.operations_period, period.startsOn.operationDateLabel(), period.lastDay.operationDateLabel())
    } else agreement?.term?.takeIf(String::isNotBlank) ?: lease.since
    val remainingDays = period?.takeIf { lease.status == LeaseStatus.Active && businessDate in it.startsOn..it.lastDay }
        ?.let { ChronoUnit.DAYS.between(businessDate, it.lastDay) }
    LifecycleCard(emphasized = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.operations_lease_label, lease.occupant, lease.room), style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (remainingDays != null) {
                val label = if (remainingDays == 0L) stringResource(R.string.operations_lease_ends_today)
                else pluralStringResource(R.plurals.operations_lease_remaining_days, remainingDays.toInt(), remainingDays)
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RentoraShapes.control,
                ) {
                    Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun RenewalSummary(
    current: OperationAgreement?,
    renewal: OperationAgreement?,
    linked: Boolean,
    nextVersion: Int?,
    onHistory: () -> Unit,
) {
    val acceptedIsCurrent = renewal?.status == AgreementStatus.Accepted && renewal.version == current?.version
    LifecycleCard {
        Text(stringResource(R.string.operations_renewal_current), style = MaterialTheme.typography.titleMedium)
        if (current?.period == null) {
            Text(stringResource(R.string.operations_renewal_dates_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            RenewalTerms(current)
            if (acceptedIsCurrent) {
                Text(
                    stringResource(R.string.operations_renewal_accepted),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
    if (!acceptedIsCurrent) {
        LifecycleCard {
            val nextStart = current?.period?.endsBefore
            if (renewal == null && nextVersion != null && current != null && nextStart != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.operations_renewal_proposal), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.operations_renewal_new_version, nextVersion), style = MaterialTheme.typography.labelMedium)
                }
                Text(stringResource(R.string.operations_renewal_starts, nextStart.operationDateLabel()))
                Text(
                    stringResource(R.string.operations_renewal_current_amounts, formatNumber(current.rent), formatNumber(current.deposit)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (renewal != null) {
                Text(stringResource(R.string.operations_renewal_proposal), style = MaterialTheme.typography.titleMedium)
                RenewalTerms(renewal)
                Text(stringResource(when (renewal.status) {
                    AgreementStatus.Proposed -> if (linked) R.string.operations_renewal_pending else R.string.operations_renewal_external_pending
                    AgreementStatus.Accepted -> R.string.operations_renewal_accepted
                    AgreementStatus.Declined -> R.string.operations_renewal_declined
                    AgreementStatus.Superseded -> R.string.ops_lease_agreement_superseded
                    AgreementStatus.Expired -> R.string.ops_lease_agreement_expired
                    AgreementStatus.Draft -> R.string.ops_lease_agreement_draft
                }), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            } else {
                Text(stringResource(R.string.operations_renewal_proposal), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.operations_renewal_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (current != null) {
        RentoraButton(
            stringResource(R.string.ops_lease_history), onHistory, Modifier.fillMaxWidth(),
            kind = RentoraButtonKind.Outlined,
        )
    }
}

@Composable
private fun RenewalTerms(agreement: OperationAgreement) {
    Text(stringResource(R.string.ops_lease_version, agreement.version), style = MaterialTheme.typography.labelMedium)
    agreement.period?.let {
        Text(stringResource(R.string.operations_period, it.startsOn.operationDateLabel(), it.lastDay.operationDateLabel()))
    }
    Text(stringResource(R.string.operations_renewal_rent, formatNumber(agreement.rent)))
    Text(stringResource(R.string.operations_renewal_deposit, formatNumber(agreement.deposit)), color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (agreement.term.isNotBlank()) Text(agreement.term, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RenewalDecisionDialog(renewal: OperationAgreement, accept: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val label = if (accept) R.string.operations_renewal_accept else R.string.operations_renewal_decline
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(label)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { RenewalTerms(renewal) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.operations_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.market_close)) } },
    )
}

@Composable
private fun SettlementSummary(
    snapshot: SettlementSnapshot?,
    lease: OperationLease,
    ledgerRevision: Long,
    history: List<SettlementSnapshot>,
    preview: SettlementSnapshot?,
) {
    var showHistory by rememberSaveable(lease.id) { mutableStateOf(false) }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    Text(stringResource(R.string.operations_settlement_summary), style = MaterialTheme.typography.titleLarge)
    if (snapshot != null || preview == null) {
        LifecycleCard(emphasized = true) {
            if (snapshot == null) {
                val message = if (lease.status == LeaseStatus.Ended) R.string.operations_settlement_waiting else R.string.operations_settlement_not_ready
                Text(stringResource(message))
            } else {
                SettlementSnapshotTerms(snapshot)
                if (snapshot.ledgerRevision != ledgerRevision) {
                    Text(stringResource(R.string.operations_settlement_ledger_changed), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (preview != null) {
        LifecycleCard(emphasized = true) {
            Text(stringResource(R.string.operations_settlement_preview), style = MaterialTheme.typography.titleMedium)
            SettlementBalances(preview)
        }
    }
    if (history.isNotEmpty()) {
        TextButton(onClick = { showHistory = !showHistory }) {
            Text(stringResource(if (showHistory) R.string.operations_settlement_hide_history else R.string.operations_settlement_history))
        }
        if (showHistory) history.asReversed().forEach { previous ->
            LifecycleCard { SettlementSnapshotTerms(previous, superseded = true) }
        }
    }
}

@Composable
private fun SettlementSnapshotTerms(snapshot: SettlementSnapshot, superseded: Boolean = false) {
    Text(stringResource(R.string.operations_settlement_version, snapshot.version), style = MaterialTheme.typography.labelLarge)
    SettlementBalances(snapshot)
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    val label = when {
        snapshot.confirmed -> R.string.operations_settlement_confirmed
        superseded -> R.string.operations_settlement_superseded
        else -> R.string.operations_settlement_pending
    }
    Text(stringResource(label), color = MaterialTheme.colorScheme.primary)
    snapshot.externalEvidence?.let { Text(stringResource(R.string.operations_external_settlement_record, it)) }
}

@Composable
private fun SettlementBalances(snapshot: SettlementSnapshot) {
    SettlementLine(R.string.operations_debt, snapshot.due)
    SettlementLine(R.string.operations_refundable_deposit, snapshot.refundableDeposit)
}

@Composable
private fun SettlementLine(label: Int, amount: Long) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.market_money, formatNumber(amount)), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun LifecycleCard(emphasized: Boolean = false, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (emphasized) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        shape = RentoraShapes.card,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun ChecklistRow(label: Int, checked: Boolean, supportingText: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label))
            if (supportingText != null) {
                Text(supportingText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun checkoutReadingLabel(readings: Map<MeterKind, Int>): String? = MeterKind.entries.mapNotNull { kind ->
    val value = readings[kind] ?: return@mapNotNull null
    val electricity = kind == MeterKind.Electricity
    stringResource(
        R.string.operations_checkout_reading,
        stringResource(if (electricity) R.string.finance_electricity_short else R.string.finance_water_short),
        formatNumber(value.toLong()),
        stringResource(if (electricity) R.string.finance_electricity_unit else R.string.finance_water_unit),
    )
}.joinToString(" · ").takeIf(String::isNotEmpty)

@Composable
private fun LifecycleButton(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    RentoraButton(stringResource(label), onClick, Modifier.fillMaxWidth(), enabled = enabled)
}

@Composable
private fun RenewalOfferDialog(current: OperationAgreement, onDismiss: () -> Unit, onSend: (LocalDate, Long) -> Unit) {
    val startsOn = current.period?.endsBefore ?: return
    var date by rememberSaveable(current.leaseId, current.version) { mutableStateOf("") }
    var amount by rememberSaveable(current.leaseId, current.version) { mutableStateOf(current.rent.toString()) }
    val lastDay = parseOperationDate(date)
    val validDate = lastDay != null && lastDay >= startsOn
    val rent = amount.toLongOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.operations_send_renewal)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.operations_renewal_starts, startsOn.operationDateLabel()))
                OutlinedTextField(
                    date, { date = it.take(10) }, label = { Text(stringResource(R.string.ops_lease_last_day_input)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), isError = date.length == 10 && !validDate,
                    supportingText = if (date.length == 10 && !validDate) {
                        { Text(stringResource(R.string.operations_renewal_invalid_end, startsOn.operationDateLabel())) }
                    } else null,
                )
                NumberInput(amount, { amount = it }, R.string.operations_new_rent, Modifier.fillMaxWidth(), maxLength = 15)
            }
        },
        confirmButton = {
            TextButton(enabled = validDate && rent != null && rent in 1..MaxMoney, onClick = {
                if (lastDay != null && rent != null) onSend(lastDay, rent)
            }) { Text(stringResource(R.string.operations_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.market_close)) } },
    )
}

@Composable
private fun CheckoutDateDialog(earliestDate: LocalDate?, onDismiss: () -> Unit, onSend: (String, String) -> Unit) {
    var date by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val validDate = parseOperationDate(date)?.let { earliestDate == null || it >= earliestDate } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.operations_propose_checkout)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(date, { date = it.take(10) }, label = { Text(stringResource(R.string.operations_date_input)) }, singleLine = true)
                OutlinedTextField(note, { note = it.take(500) }, label = { Text(stringResource(R.string.operations_checkout_note)) })
            }
        },
        confirmButton = {
            TextButton(enabled = validDate, onClick = {
                onSend(date.trim(), note)
            }) { Text(stringResource(R.string.operations_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.market_close)) } },
    )
}
