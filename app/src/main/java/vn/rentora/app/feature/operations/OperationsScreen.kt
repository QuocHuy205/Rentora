package vn.rentora.app.feature.operations

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.presentation.MarketMessage
import vn.rentora.core.designsystem.RentoraSymbol

@Composable
internal fun OperationsScreen(
    page: OperationsPage,
    host: Boolean,
    mockEnabled: Boolean,
    model: OperationsViewModel,
    onNavigate: (OperationsPage) -> Unit,
    onBack: () -> Unit,
    hostScope: OperationsHostScope?,
    onAction: (OperationsAction) -> Unit,
) {
    val source by model.uiState.collectAsStateWithLifecycle()
    val state = if (hostScope == null) source.visibleTo(host) else source.projectForHost(hostScope, page)
    val canSeeFinance = !host || hostScope?.canSeeFinance(state.lease) == true
    val messages = remember { SnackbarHostState() }
    val feedback = state.feedback?.let { stringResource(it.label()) }
    LaunchedEffect(feedback) {
        if (feedback != null) {
            messages.showSnackbar(feedback)
            onAction(OperationsAction.DismissFeedback)
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (!mockEnabled) {
            MarketMessage(
                RentoraSymbol.Info, stringResource(R.string.operations_unavailable), stringResource(R.string.operations_unavailable_help),
                stringResource(R.string.nav_return), onBack,
            )
        } else when (page) {
            OperationsPage.Leases, OperationsPage.LeaseDetail, OperationsPage.AddLease, OperationsPage.Invite,
            OperationsPage.Agreement, OperationsPage.AgreementHistory, OperationsPage.CreateAgreement,
            OperationsPage.Handover, OperationsPage.Maintenance, OperationsPage.MaintenanceDetail,
            OperationsPage.NewMaintenance -> LeaseAndMaintenanceScreen(page, state, host, canSeeFinance, onNavigate, onAction, onBack) { code ->
                model.claimInvite(code, host)
            }

            OperationsPage.Utilities, OperationsPage.Meter, OperationsPage.Reading, OperationsPage.UtilityCycle,
            OperationsPage.Invoices, OperationsPage.InvoiceDetail, OperationsPage.PaymentRecord,
            OperationsPage.Deposit -> FinanceScreen(page, state, host, onNavigate, onAction, onBack)

            OperationsPage.Renewal, OperationsPage.Checkout, OperationsPage.Settlement -> {
                val businessDate by model.businessDate.collectAsStateWithLifecycle()
                LifecycleScreen(
                    page, state, host, canSeeFinance, onNavigate, onAction, onBack, businessDate,
                    checkoutReadings = if (page == OperationsPage.Checkout && host) {
                        source.meters.filter { it.leaseId == state.lease?.id }.associate { it.kind to it.current }
                    } else emptyMap(),
                )
            }
        }
        SnackbarHost(messages, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

private fun OperationFeedback.label(): Int = when (this) {
    OperationFeedback.Saved -> R.string.operations_saved
    OperationFeedback.AccessDenied -> R.string.nav_access_denied_title
    OperationFeedback.Invalid -> R.string.operations_invalid
    OperationFeedback.Conflict -> R.string.operations_conflict
    OperationFeedback.Unavailable -> R.string.operations_unavailable
    OperationFeedback.HoldExpired -> R.string.ops_lease_error_hold_expired
    OperationFeedback.RoomUnavailable -> R.string.ops_lease_error_room_unavailable
    OperationFeedback.RoomStillOccupied -> R.string.ops_lease_error_room_still_occupied
    OperationFeedback.RenewalScheduleConflict -> R.string.operations_renewal_schedule_conflict
    OperationFeedback.IncompleteMeterReadings -> R.string.finance_cycle_incomplete_readings
    OperationFeedback.StaleMeteredInvoice -> R.string.finance_invoice_refresh_readings
    OperationFeedback.BillingPeriodConflict -> R.string.finance_period_conflict
    OperationFeedback.BillingAgreementConflict -> R.string.finance_period_agreement_conflict
}
