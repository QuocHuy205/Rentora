package vn.rentora.app.feature.operations

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.NumberFormat
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.designsystem.RentoraTextField
import vn.rentora.core.designsystem.RentoraTheme

@Composable
internal fun FinanceScreen(
    page: OperationsPage,
    state: OperationsUiState,
    host: Boolean,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val hostPage = page in setOf(OperationsPage.Utilities, OperationsPage.Meter, OperationsPage.Reading, OperationsPage.UtilityCycle, OperationsPage.PaymentRecord)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            if (hostPage && !host) return@Column FinanceUnavailable(onBack)
            when (page) {
                OperationsPage.Utilities -> UtilitiesPage(state, onNavigate, onAction, onBack)
                OperationsPage.Meter -> MeterPage(state.meter, onNavigate, onBack)
                OperationsPage.Reading -> ReadingPage(state.meter, onAction, onBack)
                OperationsPage.UtilityCycle -> UtilityCyclePage(state, onNavigate, onAction, onBack)
                OperationsPage.Invoices -> InvoicesPage(state, host, onNavigate, onAction, onBack)
                OperationsPage.InvoiceDetail -> InvoicePage(state, host, onNavigate, onAction, onBack)
                OperationsPage.PaymentRecord -> PaymentPage(state, onAction, onBack)
                OperationsPage.Deposit -> DepositPage(state, host, onAction, onBack)
                else -> FinanceUnavailable(onBack)
            }
        }
    }
}

private enum class MeterFilter(val label: Int) {
    Pending(R.string.finance_meter_pending), Saved(R.string.finance_meter_saved), All(R.string.finance_meter_any),
}

@Composable
private fun UtilitiesPage(state: OperationsUiState, onNavigate: (OperationsPage) -> Unit, onAction: (OperationsAction) -> Unit, onBack: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf(MeterFilter.All) }
    val activeLeases = state.leases.filter { it.status == LeaseStatus.Active }
    val rooms = state.meters.filter { meter -> activeLeases.any { it.id == meter.leaseId } }.groupBy(OperationMeter::leaseId)
    val savedRooms = rooms.count { (_, meters) -> meters.all(OperationMeter::recordedInCycle) }
    val scope = state.leases.map(OperationLease::property).distinct().singleOrNull() ?: stringResource(R.string.finance_property_rooms)
    val scheme = MaterialTheme.colorScheme
    val activeLease = state.lease?.takeIf { it.status == LeaseStatus.Active } ?: activeLeases.firstOrNull()
    val period = state.suggestedBillingPeriod(activeLease?.id)
    val startCycle = {
        activeLease?.let { onAction(OperationsAction.SelectLease(it.id)) }
        onAction(OperationsAction.SelectInvoice(null))
        onNavigate(OperationsPage.UtilityCycle)
    }
    FinanceHeader(R.string.finance_utilities, onBack, R.drawable.finance_add_cycle, R.string.finance_add_cycle, startCycle.takeIf { activeLease != null })
    Column(Modifier.weightForFinance().fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Surface(color = scheme.primaryContainer, shape = RentoraShapes.card) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.finance_utility_scope_period, scope, period), color = scheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.finance_utility_summary, savedRooms, rooms.size), style = MaterialTheme.typography.titleMedium)
                        }
                        FinanceBadge(R.string.finance_utility_open, fill = scheme.surface, ink = scheme.onPrimaryContainer)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MeterFilter.entries.forEach { value ->
                        val count = when (value) {
                            MeterFilter.Pending -> rooms.size - savedRooms
                            MeterFilter.Saved -> savedRooms
                            MeterFilter.All -> rooms.size
                        }
                        FinanceChoice(stringResource(R.string.finance_filter_num, stringResource(value.label), count), filter == value, { filter = value })
                    }
                }
            }
            val visible = rooms.entries.filter { (_, meters) ->
                when (filter) {
                    MeterFilter.Pending -> meters.any { !it.recordedInCycle }
                    MeterFilter.Saved -> meters.all(OperationMeter::recordedInCycle)
                    MeterFilter.All -> true
                }
            }
            if (visible.isEmpty()) item { FinanceEmpty(R.string.finance_meter_empty) }
            items(visible, key = { it.key }) { (leaseId, meters) ->
                val lease = state.leases.firstOrNull { it.id == leaseId }
                UtilityRoomCard(meters.first().room, lease?.occupant, meters) { meter, details ->
                    onAction(OperationsAction.SelectMeter(meter.id))
                    onNavigate(if (details) OperationsPage.Meter else OperationsPage.Reading)
                }
            }
        }
        FinanceFooter {
            FinanceAction(R.string.finance_utility_preview_draft, startCycle, Modifier.fillMaxWidth(), enabled = activeLease != null)
        }
    }
}

@Composable
private fun UtilityRoomCard(room: String, occupant: String?, meters: List<OperationMeter>, open: (OperationMeter, Boolean) -> Unit) {
    val complete = meters.all(OperationMeter::recordedInCycle)
    val scheme = MaterialTheme.colorScheme
    val total = meters.sumOf(OperationMeter::estimatedFee)
    FinanceCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(occupant?.let { stringResource(R.string.finance_room_occupant, room, it) } ?: room, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            FinanceBadge(if (complete) R.string.finance_meter_saved else R.string.finance_meter_pending, success = complete)
        }
        meters.forEach { meter ->
            if (meter.recordedInCycle) {
                Surface(onClick = { open(meter, true) }, color = scheme.surfaceVariant, shape = RentoraShapes.control) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        meter.cycleCharges().forEach { MeterChargeRow(it) }
                    }
                }
            } else {
                Surface(onClick = { open(meter, false) }, color = scheme.surfaceVariant, shape = RentoraShapes.control) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FinanceIcon(meter.kind.icon, tint = scheme.primary)
                            Text(stringResource(meter.kind.title), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            FinanceMuted(stringResource(R.string.finance_meter_previous, meter.formattedReading(meter.start)))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                FinanceMuted(stringResource(R.string.finance_reading_new))
                                Surface(shape = RentoraShapes.control, color = scheme.surface, border = BorderStroke(1.dp, scheme.outline)) {
                                    Text(meter.current.toString(), Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                FinanceMuted(stringResource(R.string.finance_meter_usage, meter.formattedReading((meter.current - meter.start).coerceAtLeast(0))))
                                Text(price(meter.estimatedFee()), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
        FinanceDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            val meter = meters.firstOrNull()
            if (meter != null) {
                TextButton({ open(meter, true) }, Modifier.weight(1f)) {
                    FinanceIcon(if (complete) R.drawable.finance_history else R.drawable.finance_reset, tint = scheme.onSurfaceVariant)
                    Text(stringResource(if (complete) R.string.finance_meter_history else R.string.finance_meter_reset), Modifier.padding(start = 4.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(stringResource(if (complete) R.string.finance_utility_total else R.string.finance_utility_estimate, price(total)), style = MaterialTheme.typography.titleSmall, color = if (complete) scheme.onSurface else scheme.primary)
        }
    }
}

@Composable
private fun MeterPage(meter: OperationMeter?, onNavigate: (OperationsPage) -> Unit, onBack: () -> Unit) {
    if (meter == null) return FinanceUnavailable(onBack)
    FinanceHeader(meter.kind.title, onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(meter.room, style = MaterialTheme.typography.headlineMedium)
        FinanceCard {
            FinanceLine(stringResource(R.string.finance_utility_latest), meter.formattedReading(meter.current))
            FinanceLine(stringResource(R.string.finance_meter_previous, meter.formattedReading(meter.start)), price(meter.estimatedFee()))
            FinanceMuted(stringResource(R.string.finance_meter_rate_label, meter.kind.billingRate.formatted(), stringResource(meter.kind.unit)))
            FinanceAction(R.string.finance_reading, { onNavigate(OperationsPage.Reading) }, Modifier.fillMaxWidth())
        }
        FinanceSection(R.string.finance_meter_history)
        FinanceCard {
            val history = meter.history + meter.current
            history.asReversed().forEachIndexed { index, reading ->
                if (index > 0) FinanceDivider()
                FinanceLine(stringResource(R.string.finance_meter_history_count, history.size - index), meter.formattedReading(reading))
            }
        }
    }
}

@Composable
private fun ReadingPage(meter: OperationMeter?, onAction: (OperationsAction) -> Unit, onBack: () -> Unit) {
    if (meter == null) return FinanceUnavailable(onBack)
    var input by rememberSaveable(meter.id, meter.current) { mutableStateOf(meter.current.toString()) }
    var replacement by rememberSaveable(meter.id) { mutableStateOf(false) }
    var validate by rememberSaveable(meter.id) { mutableStateOf(false) }
    val reading = input.trim().toIntOrNull()
    val valid = reading != null && reading >= if (replacement) 0 else meter.current
    FinanceForm(R.string.finance_reading, onBack, footer = {
        FinanceAction(R.string.finance_meter_save, {
            validate = true
            if (valid) onAction(OperationsAction.StoreReading(meter, reading, replacement))
        }, Modifier.fillMaxWidth())
    }) {
        FinanceCard {
            Text(stringResource(meter.kind.title), style = MaterialTheme.typography.titleMedium)
            FinanceLine(meter.room, meter.formattedReading(meter.current))
            FinanceDivider()
            FinanceField(input, { input = it }, R.string.finance_reading_new, error = validate && !valid, errorText = if (replacement) R.string.finance_meter_invalid_reset else R.string.finance_meter_invalid)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FinanceChoice(stringResource(R.string.finance_reading), !replacement, { replacement = false }, Modifier.weight(1f))
            FinanceChoice(stringResource(R.string.finance_reset_action), replacement, { replacement = true }, Modifier.weight(1f))
        }
        if (replacement) FinanceMuted(stringResource(R.string.finance_meter_reset_help))
    }
}

@Composable
private fun UtilityCyclePage(
    state: OperationsUiState,
    onNavigate: (OperationsPage) -> Unit,
    onAction: (OperationsAction) -> Unit,
    onBack: () -> Unit,
) {
    val leases = state.leases.filter { it.status == LeaseStatus.Active }
    val selected = leases.firstOrNull { it.id == state.selectedLeaseId }
    val metered = state.meters.any { it.leaseId == selected?.id }
    val draft = state.invoice?.takeIf { it.status == InvoiceStatus.Draft && selected?.id == it.leaseId }
        ?: state.invoices.singleOrNull { metered && it.status == InvoiceStatus.Draft && selected?.id == it.leaseId }
    var period by rememberSaveable(selected?.id, draft?.id) { mutableStateOf(draft?.period ?: state.suggestedBillingPeriod(selected?.id)) }
    val parsedPeriod = period.billingPeriodOrNull()
    val agreement = if (selected != null && parsedPeriod != null) state.billingAgreement(selected, parsedPeriod) else null
    val snapshot = if (metered && agreement != null) state.meteredInvoiceSnapshot(agreement) else null
    var rent by rememberSaveable(selected?.id, draft?.id) { mutableStateOf((draft?.rent ?: selected?.rent)?.formatted().orEmpty()) }
    var service by rememberSaveable(selected?.id, draft?.id) { mutableStateOf((draft?.service ?: 0L).formatted()) }
    var utilities by rememberSaveable(selected?.id, draft?.id) { mutableStateOf((draft?.utilities ?: 0L).formatted()) }
    var validate by rememberSaveable { mutableStateOf(false) }
    val rentValue = if (metered) agreement?.rent else rent.moneyOrNull()
    val serviceValue = service.moneyOrNull()
    val utilitiesValue = if (metered) snapshot?.total else utilities.moneyOrNull()
    val conflict = when {
        parsedPeriod == null -> R.string.finance_period_format_error
        state.invoices.any { it.leaseId == selected?.id && it.id != draft?.id && it.period.billingPeriodOrNull() == parsedPeriod } -> R.string.finance_period_conflict
        metered && state.lastIssuedPeriod(selected?.id)?.let { parsedPeriod <= it } == true -> R.string.finance_period_conflict
        metered && agreement == null -> R.string.finance_period_agreement_conflict
        else -> null
    }
    val total = if (rentValue != null && serviceValue != null && utilitiesValue != null) rentValue + serviceValue + utilitiesValue else null
    FinanceForm(if (draft == null) R.string.finance_utility_cycle else R.string.finance_invoice_edit, onBack, footer = {
        FinanceAction(if (draft == null) R.string.finance_invoice_draft else R.string.finance_invoice_edit, {
            validate = true
            if (selected != null && conflict == null && rentValue != null && rentValue > 0 && serviceValue != null && utilitiesValue != null) {
                onAction(OperationsAction.DraftInvoice(period, rentValue, serviceValue, utilitiesValue, selected.id, draft?.id, snapshot))
            }
        }, Modifier.fillMaxWidth(), enabled = selected != null)
    }) {
        if (leases.isEmpty()) {
            FinanceEmpty(R.string.finance_lease_empty)
        } else {
            if (draft == null) {
                FinanceLeasePicker(selected, leases) { onAction(OperationsAction.SelectLease(it)) }
                FinanceField(period, { period = it.take(7) }, R.string.finance_period, numeric = false, error = validate && conflict != null, errorText = conflict ?: R.string.finance_period_format_error)
            } else if (selected != null) {
                FinanceLine(stringResource(R.string.finance_scope), selected.room)
                FinanceLine(stringResource(R.string.finance_period), draft.period)
                if (conflict != null) FinanceMuted(stringResource(conflict))
                FinanceAction(R.string.finance_invoice_view_draft, {
                    onAction(OperationsAction.SelectInvoice(draft.id))
                    onNavigate(OperationsPage.InvoiceDetail)
                }, Modifier.fillMaxWidth(), kind = RentoraButtonKind.Outlined)
            }
            if (metered) {
                FinanceLine(stringResource(R.string.finance_component_rent), rentValue?.let { price(it) } ?: stringResource(R.string.finance_none))
            } else {
                FinanceField(rent, { rent = it }, R.string.finance_base_rent, error = validate && (rentValue == null || rentValue <= 0))
            }
            FinanceField(service, { service = it }, R.string.finance_service_fee, error = validate && serviceValue == null)
            if (!metered) FinanceField(utilities, { utilities = it }, R.string.finance_utility_fee, error = validate && utilitiesValue == null)
            FinanceSection(R.string.finance_invoice_preview)
            FinanceCard(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                snapshot?.let { MeterChargeRows(it) }
                if (metered && snapshot == null && agreement != null) FinanceMuted(stringResource(R.string.finance_cycle_incomplete_readings))
                if (draft?.meteredSnapshot != null && draft.meteredSnapshot != snapshot) FinanceMuted(stringResource(R.string.finance_invoice_refresh_readings))
                FinanceLine(stringResource(R.string.finance_invoice_total), total?.let { price(it) } ?: stringResource(R.string.finance_none))
            }
        }
    }
}

@Composable
private fun InvoicesPage(state: OperationsUiState, host: Boolean, onNavigate: (OperationsPage) -> Unit, onAction: (OperationsAction) -> Unit, onBack: () -> Unit) {
    val period = state.lastIssuedPeriod()?.format(BillingPeriodFormat) ?: currentFinancePeriod()
    val issued = state.invoices.filter { it.status != InvoiceStatus.Draft && it.period == period }
    val due = issued.sumOf(OperationInvoice::total)
    val received = issued.sumOf(OperationInvoice::received)
    FinanceHeader(R.string.finance_invoices, onBack, R.drawable.finance_utilities, R.string.finance_utilities, if (host) ({ onNavigate(OperationsPage.Utilities) }) else null)
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
    ) {
        if (issued.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    InvoiceMetric(Modifier.weight(1f), stringResource(R.string.finance_invoice_period_collect, period), price(due), stringResource(R.string.finance_invoice_issued_count, issued.size))
                    InvoiceMetric(Modifier.weight(1f), stringResource(R.string.finance_invoice_received), price(received), stringResource(R.string.finance_invoice_remaining_amount, price((due - received).coerceAtLeast(0))), success = true)
                }
            }
        }
        item { FinanceSection(R.string.finance_invoice_monthly, trailing = stringResource(R.string.finance_invoice_period_short, period)) }
        if (state.invoices.none { host || it.status != InvoiceStatus.Draft }) item { FinanceEmpty(R.string.finance_invoice_empty) }
        items(state.invoices.filter { host || it.status != InvoiceStatus.Draft }, key = OperationInvoice::id) { invoice ->
            val lease = state.leases.firstOrNull { it.id == invoice.leaseId }
            val open: (OperationsPage) -> Unit = { page ->
                lease?.let { onAction(OperationsAction.SelectLease(it.id)) }
                onAction(OperationsAction.SelectInvoice(invoice.id))
                onNavigate(page)
            }
            InvoiceCard(invoice, lease?.occupant, host, open) {
                onAction(OperationsAction.RejectTransferReport(invoice.id))
            }
        }
        item { FinanceDivider() }
        if (host) item { DepositOverview(state.deposits, state.leases) { onNavigate(OperationsPage.Deposit) } }
    }
}

@Composable
private fun InvoiceMetric(modifier: Modifier, label: String, amount: String, summary: String, success: Boolean = false) {
    FinanceCard(modifier.heightIn(min = 110.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        FinanceMuted(label)
        Text(amount, style = MaterialTheme.typography.titleLarge, color = if (success) RentoraTheme.colors.success else MaterialTheme.colorScheme.onSurface)
        FinanceMuted(summary)
    }
}

@Composable
private fun InvoiceCard(invoice: OperationInvoice, occupant: String?, host: Boolean, open: (OperationsPage) -> Unit, reject: () -> Unit) {
    var rejecting by rememberSaveable(invoice.id) { mutableStateOf(false) }
    val hasCollectionAction = host && (invoice.status == InvoiceStatus.Issued || invoice.status == InvoiceStatus.TransferReported)
    val detailLabel = stringResource(R.string.finance_invoice_detail)
    FinanceCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            val summary = Modifier.weight(1f)
            val summaryAction = if (hasCollectionAction) {
                summary.heightIn(min = RentoraSizes.touchTarget)
                    .clickable(onClickLabel = detailLabel, role = Role.Button) { open(OperationsPage.InvoiceDetail) }
            } else summary
            Column(summaryAction) {
                Text(occupant?.let { stringResource(R.string.finance_room_occupant, invoice.room, it) } ?: invoice.room, style = MaterialTheme.typography.titleMedium)
                FinanceMuted(stringResource(R.string.finance_invoice_id, invoice.displayReference))
            }
            FinanceBadge(invoice.statusLabel, success = invoice.status == InvoiceStatus.Paid)
        }
        if (invoice.status == InvoiceStatus.TransferReported) {
            InvoiceBreakdown(invoice)
            if (host) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FinanceAction(R.string.finance_invoice_reject, { rejecting = true }, Modifier.weight(1f), RentoraButtonKind.Outlined)
                    FinanceAction(R.string.finance_invoice_confirm, { open(OperationsPage.PaymentRecord) }, Modifier.weight(1f))
                }
            } else {
                FinanceMuted(stringResource(R.string.finance_invoice_report_pending))
                TextButton({ open(OperationsPage.InvoiceDetail) }) { Text(stringResource(R.string.finance_invoice_detail)) }
            }
        } else {
            FinanceDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(price(invoice.total), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                val label = when {
                    invoice.status == InvoiceStatus.Paid -> R.string.finance_invoice_payment_detail
                    invoice.status == InvoiceStatus.Issued && host -> R.string.finance_invoice_record
                    else -> R.string.finance_invoice_detail
                }
                TextButton({ open(if (invoice.status == InvoiceStatus.Issued && host) OperationsPage.PaymentRecord else OperationsPage.InvoiceDetail) }, Modifier.widthIn(max = 186.dp)) {
                    Text(stringResource(label), textAlign = TextAlign.Center)
                }
            }
        }
    }
    if (rejecting) FinanceConfirm(R.string.finance_invoice_reject_title, R.string.finance_invoice_reject_body, { rejecting = false }, reject)
}

@Composable
private fun InvoicePage(state: OperationsUiState, host: Boolean, onNavigate: (OperationsPage) -> Unit, onAction: (OperationsAction) -> Unit, onBack: () -> Unit) {
    val invoice = state.invoice ?: return FinanceUnavailable(onBack)
    if (!host && invoice.status == InvoiceStatus.Draft) return FinanceUnavailable(onBack)
    val lease = state.leases.firstOrNull { it.id == invoice.leaseId }
    var pendingIssue by remember(invoice.id) { mutableStateOf<OperationInvoice?>(null) }
    var reportingTransfer by rememberSaveable(invoice.id, invoice.received) { mutableStateOf(false) }
    FinanceHeader(R.string.finance_invoice_detail, onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.finance_invoice_id, invoice.displayReference), style = MaterialTheme.typography.headlineMedium)
        FinanceMuted(stringResource(R.string.finance_room_occupant, invoice.room, stringResource(R.string.finance_invoice_period_short, invoice.period)))
        FinanceBadge(invoice.statusLabel, success = invoice.status == InvoiceStatus.Paid)
        InvoiceBreakdown(invoice)
        FinanceCard {
            FinanceLine(stringResource(R.string.finance_invoice_received), price(invoice.received))
            FinanceLine(stringResource(R.string.finance_outstanding), price(invoice.outstanding.coerceAtLeast(0)))
            invoice.pendingTransferEvidence?.let { TransferEvidenceLine(it) }
        }
        when (invoice.status) {
            InvoiceStatus.Draft -> if (host) {
                if (lease != null) FinanceAction(R.string.finance_invoice_edit, { onAction(OperationsAction.SelectLease(lease.id)); onNavigate(OperationsPage.UtilityCycle) }, Modifier.fillMaxWidth(), RentoraButtonKind.Outlined)
                FinanceAction(R.string.finance_invoice_issue, { pendingIssue = invoice }, Modifier.fillMaxWidth())
            }
            InvoiceStatus.Issued, InvoiceStatus.TransferReported -> if (host) {
                FinanceAction(R.string.finance_invoice_record, { onNavigate(OperationsPage.PaymentRecord) }, Modifier.fillMaxWidth())
            } else if (invoice.status == InvoiceStatus.Issued) {
                FinanceAction(R.string.finance_invoice_report_transfer, { reportingTransfer = true }, Modifier.fillMaxWidth())
            } else {
                FinanceMuted(stringResource(R.string.finance_invoice_report_pending))
            }
            InvoiceStatus.Paid -> Unit
        }
        PaymentHistory(state.payments.filter { it.invoiceId == invoice.id }, state.paymentReversals, host, onAction)
    }
    pendingIssue?.takeIf { host && invoice.status == InvoiceStatus.Draft }?.let { pending ->
        FinanceConfirm(
            R.string.finance_invoice_issue_title,
            R.string.finance_invoice_issue_body,
            { pendingIssue = null },
        ) { onAction(OperationsAction.IssueInvoice(pending)) }
    }
    if (reportingTransfer && !host && invoice.status == InvoiceStatus.Issued) {
        TransferReportDialog(invoice, { reportingTransfer = false }) { evidence ->
            reportingTransfer = false
            onAction(OperationsAction.ReportTransfer(invoice.id, invoice.received, evidence))
        }
    }
}

@Composable
private fun TransferReportDialog(
    invoice: OperationInvoice,
    onDismiss: () -> Unit,
    onSubmit: (OperationTransferEvidence) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var evidence by rememberSaveable { mutableStateOf<OperationTransferEvidence?>(null) }
    var checking by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            evidence = null
            invalid = false
            checking = true
            scope.launch {
                evidence = withContext(Dispatchers.IO) { uri?.let { readTransferEvidence(resolver, it) } }
                invalid = evidence == null
                checking = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.finance_invoice_report_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
            ) {
                Text(stringResource(R.string.finance_invoice_id, invoice.displayReference))
                Text(stringResource(R.string.finance_invoice_report_body))
                FinanceAction(
                    if (evidence == null) R.string.finance_invoice_evidence_select else R.string.finance_invoice_evidence_replace,
                    onClick = {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("*/*")
                            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "application/pdf"))
                            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        try {
                            picker.launch(intent)
                        } catch (_: ActivityNotFoundException) {
                            invalid = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    kind = RentoraButtonKind.Outlined,
                    enabled = !checking,
                )
                evidence?.let { TransferEvidenceLine(it) }
                if (checking || invalid) {
                    Text(
                        stringResource(if (invalid) R.string.finance_invoice_evidence_error else R.string.finance_invoice_evidence_checking),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.finance_cancel)) } },
        confirmButton = {
            TextButton(onClick = { evidence?.let(onSubmit) }, enabled = evidence != null && !checking) {
                Text(stringResource(R.string.finance_invoice_evidence_submit))
            }
        },
    )
}

private fun readTransferEvidence(resolver: ContentResolver, uri: Uri): OperationTransferEvidence? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
    return try {
        val mimeType = resolver.getType(uri) ?: return null
        val kind = when {
            mimeType.startsWith("image/", ignoreCase = true) -> OperationTransferEvidence.Image
            mimeType.equals("application/pdf", ignoreCase = true) -> OperationTransferEvidence.Pdf
            else -> return null
        }
        resolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
            if (descriptor.length == 0L) null else kind
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

@Composable
private fun TransferEvidenceLine(evidence: OperationTransferEvidence) {
    val type = when (evidence) {
        OperationTransferEvidence.Image -> R.string.finance_invoice_evidence_image
        OperationTransferEvidence.Pdf -> R.string.finance_invoice_evidence_pdf
    }
    FinanceMuted(stringResource(R.string.finance_invoice_evidence_label, stringResource(type)))
}

@Composable
private fun InvoiceBreakdown(invoice: OperationInvoice) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RentoraShapes.control) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FinanceLine(stringResource(R.string.finance_component_rent), price(invoice.rent))
            FinanceLine(stringResource(R.string.finance_component_utility), price(invoice.utilities))
            invoice.meteredSnapshot?.let { MeterChargeRows(it) }
            FinanceLine(stringResource(R.string.finance_component_service), price(invoice.service))
            FinanceDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.finance_invoice_total), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(price(invoice.total), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun MeterChargeRows(snapshot: MeteredInvoiceSnapshot) {
    FinanceMuted(stringResource(R.string.finance_invoice_meter_agreement, snapshot.agreementVersion))
    snapshot.charges.forEach { MeterChargeRow(it) }
}

@Composable
private fun MeterChargeRow(line: MeterChargeLine) {
    val unit = stringResource(line.kind.unit)
    val range = stringResource(R.string.finance_meter_diff_label, line.start.formatted(), line.end.formatted(), line.quantity.formatted(), unit)
    FinanceLine(stringResource(line.kind.kindLabel), range, price(line.amount))
    FinanceMuted(stringResource(R.string.finance_meter_rate_label, line.unitPrice.formatted(), unit))
}

@Composable
private fun PaymentPage(state: OperationsUiState, onAction: (OperationsAction) -> Unit, onBack: () -> Unit) {
    val invoice = state.invoice?.takeIf { it.status != InvoiceStatus.Draft } ?: return FinanceUnavailable(onBack)
    val submissionId = rememberSaveable(invoice.id, invoice.received) { UUID.randomUUID().toString() }
    var amount by rememberSaveable(invoice.id) { mutableStateOf(invoice.outstanding.coerceAtLeast(0).formatted()) }
    var method by rememberSaveable(invoice.id) { mutableStateOf(OperationPaymentMethod.BankTransfer) }
    var validate by rememberSaveable(invoice.id) { mutableStateOf(false) }
    val value = amount.moneyOrNull()
    val valid = value != null && value in 1..invoice.outstanding
    FinanceForm(R.string.finance_payment_title, onBack, footer = {
        if (invoice.outstanding > 0) FinanceAction(R.string.finance_invoice_confirm_recorded, {
            val entered = amount.moneyOrNull()
            validate = entered == null || entered !in 1..invoice.outstanding
            if (!validate && entered != null) {
                amount = ""
                onAction(OperationsAction.RecordPayment(invoice.id, submissionId, invoice.received, entered, method))
            }
        }, Modifier.fillMaxWidth())
    }) {
        FinanceCard {
            Text(stringResource(R.string.finance_invoice_id, invoice.displayReference), style = MaterialTheme.typography.titleMedium)
            FinanceLine(stringResource(R.string.finance_outstanding), price(invoice.outstanding.coerceAtLeast(0)))
            invoice.pendingTransferEvidence?.let { TransferEvidenceLine(it) }
        }
        if (invoice.outstanding > 0) {
            FinanceMuted(stringResource(R.string.finance_payment_note))
            FinanceField(amount, { amount = it }, R.string.finance_payment_amount, error = validate && !valid, errorText = R.string.finance_payment_max)
            FinanceSection(R.string.finance_payment_channel)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OperationPaymentMethod.entries.forEach { option ->
                    FinanceChoice(stringResource(option.label), method == option, { method = option }, Modifier.weight(1f))
                }
            }
        }
        PaymentHistory(state.payments.filter { it.invoiceId == invoice.id }, state.paymentReversals, true, onAction)
    }
}

@Composable
private fun PaymentHistory(
    payments: List<OperationPayment>,
    reversals: Map<String, OperationPaymentReversal>,
    canReverse: Boolean,
    onAction: (OperationsAction) -> Unit,
) {
    var reversingId by rememberSaveable { mutableStateOf<String?>(null) }
    FinanceSection(R.string.finance_payment_title)
    if (payments.isEmpty()) FinanceMuted(stringResource(R.string.finance_payment_no_history))
    payments.forEach { payment ->
        FinanceCard {
            FinanceLine(stringResource(payment.method.label), price(payment.amount))
            val reversal = reversals[payment.id]
            if (reversal != null) {
                FinanceBadge(R.string.finance_payment_reversed)
                FinanceMuted(stringResource(R.string.finance_payment_reversal_reason_history, reversal.reason))
            } else if (canReverse) {
                FinanceAction(R.string.finance_payment_reverse, { reversingId = payment.id }, Modifier.fillMaxWidth(), RentoraButtonKind.Outlined)
            }
        }
    }
    reversingId?.takeIf { id -> canReverse && id !in reversals && payments.any { it.id == id } }?.let { id ->
        var reason by rememberSaveable(id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { reversingId = null },
            title = { Text(stringResource(R.string.finance_payment_reverse_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RentoraSpacing.medium)) {
                    Text(stringResource(R.string.finance_payment_reverse_body))
                    RentoraTextField(
                        reason, { reason = it.take(PaymentReversalReasonLimit) },
                        stringResource(R.string.finance_payment_reversal_reason), Modifier.fillMaxWidth(), singleLine = false,
                    )
                }
            },
            dismissButton = { TextButton({ reversingId = null }) { Text(stringResource(R.string.finance_cancel)) } },
            confirmButton = {
                TextButton(
                    onClick = {
                        reversingId = null
                        onAction(OperationsAction.ReversePayment(id, reason))
                    },
                    enabled = reason.isNotBlank(),
                ) { Text(stringResource(R.string.finance_confirm)) }
            },
        )
    }
}

@Composable
private fun DepositOverview(entries: List<DepositEntry>, leases: List<OperationLease>, open: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                FinanceSection(R.string.finance_deposit)
                FinanceMuted(stringResource(R.string.finance_deposit_info))
            }
            FinanceIconButton(R.drawable.finance_wallet, R.string.finance_deposit, open, MaterialTheme.colorScheme.primary)
        }
        val balances = entries.groupBy(DepositEntry::leaseId)
        FinanceCard(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            if (balances.isEmpty()) FinanceMuted(stringResource(R.string.finance_deposit_empty))
            balances.entries.forEachIndexed { index, (leaseId, ledger) ->
                if (index > 0) FinanceDivider()
                val room = ledger.first().room
                val property = leases.firstOrNull { it.id == leaseId }?.property
                val label = property?.let { stringResource(R.string.finance_room_occupant, room, it) } ?: room
                FinanceLine(label, price(ledger.sumOf(DepositEntry::amount)))
                FinanceMuted(stringResource(R.string.finance_deposit_held))
            }
        }
    }
}

@Composable
private fun DepositPage(state: OperationsUiState, host: Boolean, onAction: (OperationsAction) -> Unit, onBack: () -> Unit) {
    val selected = state.lease
    val entries = state.deposits.filter { it.leaseId == selected?.id }
    val reversedIds = entries.mapNotNull(DepositEntry::reversesEntryId).toSet()
    val held = entries.sumOf(DepositEntry::amount)
    val submissionId = rememberSaveable(selected?.id, held) { UUID.randomUUID().toString() }
    var amount by rememberSaveable(selected?.id, held) { mutableStateOf("") }
    var refund by rememberSaveable(selected?.id) { mutableStateOf(false) }
    var method by rememberSaveable(selected?.id) { mutableStateOf(OperationPaymentMethod.BankTransfer) }
    var reversingId by rememberSaveable(selected?.id) { mutableStateOf<String?>(null) }
    var validate by rememberSaveable(selected?.id) { mutableStateOf(false) }
    val value = amount.moneyOrNull()
    val amountRange = 1..(if (refund) held else MaxMoney - held)
    FinanceForm(R.string.finance_deposit, onBack, footer = {
        if (host && selected != null) FinanceAction(if (refund) R.string.finance_deposit_refund else R.string.finance_deposit_record, {
            val entered = amount.moneyOrNull()
            if (entered != null && entered in amountRange) {
                validate = false
                amount = ""
                onAction(OperationsAction.RecordDeposit(selected.id, submissionId, held, if (refund) -entered else entered, method))
            } else validate = true
        }, Modifier.fillMaxWidth())
    }) {
        FinanceMuted(stringResource(R.string.finance_deposit_info))
        if (host && state.leases.isNotEmpty()) FinanceLeasePicker(selected, state.leases) { onAction(OperationsAction.SelectLease(it)) }
        FinanceCard(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            FinanceLine(stringResource(R.string.finance_deposit_held), price(held))
        }
        if (host && selected != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceChoice(stringResource(R.string.finance_deposit_record_short), !refund, { refund = false }, Modifier.weight(1f))
                FinanceChoice(stringResource(R.string.finance_deposit_refund_short), refund, { refund = true }, Modifier.weight(1f))
            }
            FinanceField(
                amount, { amount = it }, R.string.finance_deposit_amount,
                error = validate && (value == null || value !in amountRange),
                errorText = if (refund && value != null && value > held) R.string.finance_deposit_bound else R.string.finance_amount_invalid,
            )
            FinanceSection(R.string.finance_deposit_method)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OperationPaymentMethod.entries.forEach { option ->
                    FinanceChoice(stringResource(option.label), method == option, { method = option }, Modifier.weight(1f))
                }
            }
        } else if (host) {
            FinanceMuted(stringResource(R.string.finance_deposit_scope_empty))
        }
        if (entries.isEmpty()) FinanceEmpty(R.string.finance_deposit_empty)
        entries.asReversed().forEach { entry ->
            FinanceCard {
                val label = when {
                    entry.reversesEntryId != null -> R.string.finance_deposit_entry_reversal
                    entry.amount > 0 -> R.string.finance_deposit_entry_collected
                    else -> R.string.finance_deposit_entry_refunded
                }
                FinanceLine(stringResource(label), price(entry.amount))
                entry.method?.let { FinanceMuted(stringResource(it.label)) }
                if (entry.id in reversedIds) {
                    FinanceBadge(R.string.finance_payment_reversed)
                } else if (host && entry.reversesEntryId == null) {
                    val canReverse = -entry.amount in -held..(MaxMoney - held)
                    FinanceAction(
                        R.string.finance_deposit_reverse, { reversingId = entry.id }, Modifier.fillMaxWidth(),
                        RentoraButtonKind.Outlined, enabled = canReverse,
                    )
                    if (!canReverse) FinanceMuted(stringResource(R.string.finance_deposit_reverse_bound))
                }
            }
        }
    }
    val reversing = entries.firstOrNull { it.id == reversingId && it.id !in reversedIds && it.reversesEntryId == null }
    if (host && reversing != null) {
        FinanceConfirm(R.string.finance_deposit_reverse_title, R.string.finance_deposit_reverse_body, { reversingId = null }) {
            reversingId = null
            onAction(OperationsAction.ReverseDeposit(reversing.leaseId, reversing.id, UUID.randomUUID().toString(), held))
        }
    }
}

@Composable
private fun FinanceLeasePicker(selected: OperationLease?, leases: List<OperationLease>, onSelect: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        Surface(onClick = { expanded = true }, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RentoraShapes.control, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
            Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(12.dp)) {
                FinanceMuted(stringResource(R.string.finance_scope))
                Text(selected?.let { stringResource(R.string.finance_room_occupant, it.room, it.occupant) } ?: stringResource(R.string.finance_choose_room), style = MaterialTheme.typography.titleMedium)
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            leases.forEach { lease ->
                DropdownMenuItem({ Text(stringResource(R.string.finance_room_occupant, lease.room, lease.occupant)) }, { expanded = false; onSelect(lease.id) })
            }
        }
    }
}

@Composable
private fun FinanceHeader(title: Int, onBack: () -> Unit, actionIcon: Int? = null, actionLabel: Int? = null, action: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FinanceIconButton(R.drawable.finance_back, R.string.finance_back, onBack)
        Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (action != null && actionIcon != null && actionLabel != null) {
            FinanceIconButton(actionIcon, actionLabel, action, MaterialTheme.colorScheme.primary)
        } else {
            Box(Modifier.size(48.dp))
        }
    }
    FinanceDivider()
}

@Composable
private fun FinanceIconButton(icon: Int, label: Int, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) {
    IconButton(onClick, Modifier.size(48.dp)) { FinanceIcon(icon, stringResource(label), tint) }
}

@Composable
private fun FinanceIcon(icon: Int, label: String? = null, tint: Color = MaterialTheme.colorScheme.onSurface) = Icon(painterResource(icon), label, tint = tint)

@Composable
private fun FinanceForm(title: Int, onBack: () -> Unit, footer: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        FinanceHeader(title, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
        FinanceFooter(footer)
    }
}

@Composable
private fun FinanceFooter(content: @Composable RowScope.() -> Unit) {
    FinanceDivider()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun FinanceCard(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), color = color, shape = RentoraShapes.card, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun FinanceLine(label: String, amount: String, extra: String? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (extra != null) FinanceMuted(amount)
        }
        Text(extra ?: amount, textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FinanceSection(label: Int, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (trailing != null) FinanceMuted(trailing)
    }
}

@Composable
private fun FinanceBadge(
    label: Int,
    success: Boolean = false,
    fill: Color = if (success) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
    ink: Color = if (success) RentoraTheme.colors.success else MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Surface(color = fill, shape = MaterialTheme.shapes.extraSmall) {
        Text(stringResource(label), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = ink, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun FinanceMuted(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

@Composable
private fun FinanceDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline)

@Composable
private fun FinanceAction(label: Int, onClick: () -> Unit, modifier: Modifier = Modifier, kind: RentoraButtonKind = RentoraButtonKind.Primary, enabled: Boolean = true) = RentoraButton(stringResource(label), onClick, modifier, enabled, kind)

@Composable
private fun FinanceChoice(text: String, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    RentoraButton(
        text,
        onClick,
        modifier.semantics { selected = isSelected },
        kind = if (isSelected) RentoraButtonKind.Primary else RentoraButtonKind.Outlined,
        minHeight = 48.dp,
    )
}

@Composable
private fun FinanceField(value: String, onValue: (String) -> Unit, label: Int, numeric: Boolean = true, error: Boolean = false, errorText: Int = R.string.finance_amount_invalid) {
    RentoraTextField(
        value, { onValue(it.take(18)) }, stringResource(label), Modifier.fillMaxWidth(),
        isError = error, supportingText = if (error) stringResource(errorText) else null,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
    )
}

@Composable
private fun FinanceConfirm(title: Int, body: Int, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(stringResource(title)) }, text = { Text(stringResource(body)) },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.finance_cancel)) } },
        confirmButton = { TextButton({ dismiss(); confirm() }) { Text(stringResource(R.string.finance_confirm)) } },
    )
}

@Composable
private fun FinanceUnavailable(onBack: () -> Unit) {
    FinanceHeader(R.string.finance_invoices, onBack)
    FinanceEmpty(R.string.finance_unavailable)
}

@Composable
private fun FinanceEmpty(label: Int) {
    Text(stringResource(label), Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun OperationMeter.formattedReading(reading: Int) = stringResource(R.string.finance_meter_amount_label, reading.formatted(), stringResource(kind.unit))

@Composable
private fun price(amount: Long): String = stringResource(if (amount < 0) R.string.finance_amount_negative else R.string.finance_amount, kotlin.math.abs(amount).formatted())

private fun Number.formatted() = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(this)
private fun currentFinancePeriod() = YearMonth.now(ZoneId.of("Asia/Ho_Chi_Minh")).format(BillingPeriodFormat)
private fun OperationsUiState.suggestedBillingPeriod(leaseId: String?) =
    lastIssuedPeriod(leaseId)?.plusMonths(1)?.format(BillingPeriodFormat) ?: currentFinancePeriod()
private fun String.moneyOrNull() = trim().replace(".", "").toLongOrNull()?.takeIf { it in 0..100_000_000_000_000L }
private fun OperationMeter.estimatedFee() = cycleCharges().sumOf(MeterChargeLine::amount)
private fun Modifier.weightForFinance() = this

private val MeterKind.title get() = if (this == MeterKind.Electricity) R.string.finance_electricity else R.string.finance_water
private val MeterKind.kindLabel get() = if (this == MeterKind.Electricity) R.string.finance_electricity_short else R.string.finance_water_short
private val MeterKind.icon get() = if (this == MeterKind.Electricity) R.drawable.finance_electricity else R.drawable.finance_water
private val MeterKind.unit get() = if (this == MeterKind.Electricity) R.string.finance_electricity_unit else R.string.finance_water_unit
private val OperationPaymentMethod.label get() = if (this == OperationPaymentMethod.Cash) R.string.finance_payment_cash else R.string.finance_payment_bank
private val OperationInvoice.displayReference: String
    get() = if (id.length == 36 && id[8] == '-') id.take(8).uppercase(Locale.ROOT) else id

private val OperationInvoice.statusLabel get() = when (status) {
    InvoiceStatus.Draft -> R.string.finance_invoice_draft_status
    InvoiceStatus.Issued -> if (received > 0) R.string.finance_invoice_partial_status else R.string.finance_invoice_open_status
    InvoiceStatus.TransferReported -> R.string.finance_invoice_reported_status
    InvoiceStatus.Paid -> R.string.finance_invoice_paid_status
}
