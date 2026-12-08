package vn.rentora.app.feature.operations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.presentation.NumberInput
import vn.rentora.app.feature.marketplace.presentation.formatNumber
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.designsystem.RentoraTopAppBar

@Composable
internal fun LifecycleScreen(
    page: OperationsPage,
    state: OperationsUiState,
    host: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val lease = state.lease
    val title = stringResource(when (page) {
        OperationsPage.Renewal -> R.string.operations_renewal
        OperationsPage.Checkout -> R.string.operations_checkout
        else -> R.string.operations_settlement
    })
    var wantsRenewal by rememberSaveable(lease?.id) { mutableStateOf(false) }
    var wantsCheckout by rememberSaveable(lease?.id) { mutableStateOf(false) }
    var inspected by rememberSaveable(lease?.id) { mutableStateOf(false) }
    var readings by rememberSaveable(lease?.id) { mutableStateOf(false) }
    var keysReturned by rememberSaveable(lease?.id) { mutableStateOf(false) }
    val readyToEnd = inspected && readings && keysReturned
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { RentoraTopAppBar(title = title, onBack = onBack) },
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
                                    if (host && lease.status == LeaseStatus.Active && state.renewal?.status != RenewalStatus.Proposed) {
                                        LifecycleButton(R.string.operations_send_renewal) { wantsRenewal = true }
                                    } else if (!host && state.renewal?.status == RenewalStatus.Proposed) {
                                        LifecycleButton(R.string.operations_confirm) { onAction(OperationsAction.DecideRenewal(true)) }
                                        RentoraButton(stringResource(R.string.operations_decline), { onAction(OperationsAction.DecideRenewal(false)) }, Modifier.fillMaxWidth(), kind = RentoraButtonKind.Outlined)
                                    }
                                }
                                OperationsPage.Checkout -> when (state.checkout?.status) {
                                    null -> if (lease.status == LeaseStatus.Active) LifecycleButton(R.string.operations_propose_checkout) { wantsCheckout = true }
                                    CheckoutStatus.Proposed -> if (host) LifecycleButton(R.string.operations_schedule_checkout) { onAction(OperationsAction.ScheduleCheckout) }
                                    CheckoutStatus.Scheduled -> if (host) LifecycleButton(
                                        if (readyToEnd) R.string.operations_finish_checkout else R.string.operations_checkout_not_ready,
                                        enabled = readyToEnd,
                                    ) { onAction(OperationsAction.FinishOccupancy(readyToEnd)) }
                                    CheckoutStatus.OccupancyEnded -> LifecycleButton(R.string.operations_settlement) { onNavigate(OperationsPage.Settlement) }
                                }
                                OperationsPage.Settlement -> {
                                    val snapshot = state.settlement
                                    val revision = state.ledgerRevisions[lease.id] ?: 0
                                    val needsPreparation = snapshot == null || snapshot.ledgerRevision != revision
                                    if (needsPreparation && host && lease.status == LeaseStatus.Ended) {
                                        LifecycleButton(R.string.operations_prepare_settlement) { onAction(OperationsAction.PrepareSettlement) }
                                    } else if (snapshot != null && !snapshot.confirmed) {
                                        LifecycleButton(R.string.operations_confirm_settlement) { onAction(OperationsAction.ConfirmSettlement) }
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
                LifecycleCard(emphasized = true) {
                    Text(stringResource(R.string.operations_lease_label, lease.occupant, lease.room), style = MaterialTheme.typography.titleMedium)
                    Text(state.agreement?.term ?: lease.since, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (page) {
                    OperationsPage.Renewal -> RenewalSummary(state.renewal)
                    OperationsPage.Checkout -> {
                        val checkout = state.checkout
                        val status = checkout?.status
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Text(stringResource(R.string.operations_checkout_checklist), style = MaterialTheme.typography.titleLarge)
                        if (checkout != null) {
                            Text(stringResource(R.string.operations_checkout_date, checkout.date))
                            if (checkout.note.isNotBlank()) Text(checkout.note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (status == CheckoutStatus.Scheduled && host) {
                            ChecklistRow(R.string.operations_inspect_room, inspected) { inspected = it }
                            ChecklistRow(R.string.operations_close_readings, readings) { readings = it }
                            ChecklistRow(R.string.operations_recover_keys, keysReturned) { keysReturned = it }
                        } else {
                            Text(stringResource(when (status) {
                                CheckoutStatus.Proposed -> R.string.operations_checkout_pending
                                CheckoutStatus.Scheduled -> R.string.operations_checkout_scheduled
                                CheckoutStatus.OccupancyEnded -> R.string.operations_checkout_ended
                                null -> R.string.operations_checkout_empty
                            }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OperationsPage.Settlement -> SettlementSummary(state.settlement, lease)
                    else -> Unit
                }
            }
        }
    }

    if (wantsRenewal && lease != null) {
        LifecycleDateDialog(
            title = R.string.operations_send_renewal,
            rent = lease.rent,
            onDismiss = { wantsRenewal = false },
            onSend = { date, value, _ -> onAction(OperationsAction.ProposeRenewal(date, value)); wantsRenewal = false },
        )
    }
    if (wantsCheckout) {
        LifecycleDateDialog(
            title = R.string.operations_propose_checkout,
            rent = null,
            onDismiss = { wantsCheckout = false },
            onSend = { date, _, note -> onAction(OperationsAction.ProposeCheckout(date, note)); wantsCheckout = false },
        )
    }
}

@Composable
private fun RenewalSummary(renewal: RenewalProposal?) {
    LifecycleCard {
        Text(stringResource(R.string.operations_renewal_proposal), style = MaterialTheme.typography.titleMedium)
        if (renewal == null) {
            Text(stringResource(R.string.operations_renewal_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(stringResource(R.string.operations_renewal_terms, renewal.endDate, formatNumber(renewal.rent)))
            Text(stringResource(when (renewal.status) {
                RenewalStatus.Proposed -> R.string.operations_renewal_pending
                RenewalStatus.Accepted -> R.string.operations_renewal_accepted
                RenewalStatus.Declined -> R.string.operations_renewal_declined
            }), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SettlementSummary(snapshot: SettlementSnapshot?, lease: OperationLease) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    Text(stringResource(R.string.operations_settlement_summary), style = MaterialTheme.typography.titleLarge)
    LifecycleCard(emphasized = true) {
        if (snapshot == null) {
            Text(stringResource(if (lease.status == LeaseStatus.Ended) R.string.operations_settlement_waiting else R.string.operations_settlement_not_ready))
        } else {
            SettlementLine(R.string.operations_debt, snapshot.due)
            SettlementLine(R.string.operations_refundable_deposit, snapshot.refundableDeposit)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Text(stringResource(if (snapshot.confirmed) R.string.operations_settlement_confirmed else R.string.operations_settlement_pending), color = MaterialTheme.colorScheme.primary)
        }
    }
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
private fun ChecklistRow(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(stringResource(label))
    }
}

@Composable
private fun LifecycleButton(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    RentoraButton(stringResource(label), onClick, Modifier.fillMaxWidth(), enabled = enabled)
}

@Composable
private fun LifecycleDateDialog(title: Int, rent: Long?, onDismiss: () -> Unit, onSend: (String, Long, String) -> Unit) {
    var date by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf(rent?.toString().orEmpty()) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(date, { date = it.take(10) }, label = { Text(stringResource(R.string.operations_date_input)) }, singleLine = true)
                if (rent != null) NumberInput(amount, { amount = it }, R.string.operations_new_rent)
                else OutlinedTextField(note, { note = it.take(500) }, label = { Text(stringResource(R.string.operations_checkout_note)) })
            }
        },
        confirmButton = {
            TextButton(enabled = date.length == 10 && (rent == null || (amount.toLongOrNull() ?: 0) > 0), onClick = {
                onSend(date, amount.toLongOrNull() ?: 0, note)
            }) { Text(stringResource(R.string.operations_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.market_close)) } },
    )
}
