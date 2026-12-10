package vn.rentora.app.feature.operations

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import vn.rentora.app.BuildConfig

class OperationsViewModel(private val uiScenario: String? = null) : ViewModel() {
    private val clockStart = Instant.now()
    private val elapsedStart = SystemClock.elapsedRealtime()
    private fun mockNow() = clockStart.plusMillis(SystemClock.elapsedRealtime() - elapsedStart)
    private val businessZone = ZoneId.of("Asia/Ho_Chi_Minh")

    private val state = MutableStateFlow(createOperationsState(clockStart, uiScenario))
    val uiState = state.asStateFlow()
    internal val businessDate = flow {
        while (true) {
            val now = mockNow().atZone(businessZone)
            val date = now.toLocalDate()
            emit(date)
            val tomorrow = date.plusDays(1).atStartOfDay(businessZone)
            delay(Duration.between(now, tomorrow).toMillis().coerceAtLeast(1))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), clockStart.atZone(businessZone).toLocalDate())

    init {
        if (BuildConfig.DEBUG) viewModelScope.launch {
            state.map { current ->
                current.leaseHolds.filter { it.status == LeaseHoldStatus.Held }.minOfOrNull(OperationLeaseHold::expiresAt)
            }.distinctUntilChanged().collectLatest { deadline ->
                if (deadline != null) {
                    delay(Duration.between(mockNow(), deadline).toMillis().coerceAtLeast(0) + 1)
                    state.update { it.expireLeaseHolds(mockNow()) }
                }
            }
        }
    }

    internal fun submit(
        action: OperationsAction,
        hostMode: Boolean,
        hostScope: OperationsHostScope?,
        canReserveRoom: (ApprovedLeaseRequest) -> Boolean = { true },
    ) {
        if (BuildConfig.DEBUG) state.update {
            if (hostMode && hostScope == null) it.failure(OperationFeedback.AccessDenied)
            else reduceOperations(it, action, hostMode, mockNow(), canReserveRoom, hostScope = hostScope)
        }
    }

    internal fun claimInvite(code: String, hostMode: Boolean): String? {
        if (!BuildConfig.DEBUG) return null
        val now = mockNow()
        val result = state.updateAndGet { reduceOperations(it, OperationsAction.ClaimInvite(code), hostMode, now) }
        return result.selectedLeaseId?.takeIf { result.feedback == OperationFeedback.Saved }
    }

    fun resetMockState() {
        if (BuildConfig.DEBUG) state.value = createOperationsState(mockNow(), uiScenario)
    }

    internal fun openDraftFromRequest(request: ApprovedLeaseRequest, hostMode: Boolean): Boolean {
        if (!BuildConfig.DEBUG) return false
        val result = state.updateAndGet { it.expireLeaseHolds(mockNow()).createDraftFromRequest(request, hostMode) }
        return result.feedback == OperationFeedback.Saved && result.lease?.requestOrigin == request
    }
}

internal const val ParticipantLeaseId = "lease-301"

internal fun OperationsUiState.visibleTo(host: Boolean, renter: MockInviteRecipient? = mockInviteRecipient()): OperationsUiState {
    if (host) return this
    val mine = renter?.let { account ->
        leases.filter { lease -> lease.linked && (lease.renterAccountId ?: lease.requestOrigin?.applicantId) == account.accountId }
    }.orEmpty()
    val leaseIds = mine.map(OperationLease::id).toSet()
    val visibleInvoices = invoices.filter { it.leaseId in leaseIds && it.status != InvoiceStatus.Draft }
    val visibleTickets = tickets.filter { it.leaseId in leaseIds }
    return copy(
        leases = mine,
        agreements = agreements.filter { it.leaseId in leaseIds && it.status != AgreementStatus.Draft },
        leaseHolds = leaseHolds.filter { it.leaseId in leaseIds },
        meters = emptyList(),
        invoices = visibleInvoices,
        payments = emptyList(),
        paymentReversals = emptyMap(),
        deposits = emptyList(),
        tickets = visibleTickets,
        checkouts = checkouts.filterKeys { it in leaseIds },
        settlements = settlements.filterKeys { it in leaseIds },
        settlementHistory = settlementHistory.filterKeys { it in leaseIds },
        ledgerRevisions = ledgerRevisions.filterKeys { it in leaseIds },
        selectedLeaseId = selectedLeaseId?.takeIf { it in leaseIds },
        selectedMeterId = null,
        selectedInvoiceId = selectedInvoiceId.takeIf { id -> visibleInvoices.any { invoice -> invoice.id == id } },
        selectedTicketId = selectedTicketId.takeIf { id -> visibleTickets.any { it.id == id } },
        invitations = emptyMap(),
    )
}

internal fun reduceOperations(
    initial: OperationsUiState,
    action: OperationsAction,
    host: Boolean,
    now: Instant = Instant.EPOCH,
    canReserveRoom: (ApprovedLeaseRequest) -> Boolean = { true },
    renter: MockInviteRecipient? = mockInviteRecipient(),
    hostScope: OperationsHostScope? = null,
): OperationsUiState {
    val state = initial.expireLeaseHolds(now)
    val scope = state.visibleTo(host, renter)
    if (host && hostScope != null && !hostScope.permits(action, state)) return state.failure(OperationFeedback.AccessDenied)
    if (!host && action.hostOnly()) return state.failure(OperationFeedback.AccessDenied)
    return when (action) {
        OperationsAction.DismissFeedback -> state.copy(feedback = null)
        is OperationsAction.SelectLease -> state.copy(selectedLeaseId = scope.leases.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.SelectMeter -> state.copy(selectedMeterId = scope.meters.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.SelectInvoice -> state.copy(selectedInvoiceId = scope.invoices.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.SelectTicket -> state.copy(selectedTicketId = scope.tickets.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.AddLease -> state.addLease(action)
        is OperationsAction.SendInvite -> state.issueLeaseInvite(action, now)
        is OperationsAction.ClaimInvite -> state.claimLeaseInvite(action.code, renter.takeUnless { host }, now)
        is OperationsAction.StartLeaseHold -> state.startLeaseHold(action.leaseId, now, canReserveRoom)
        is OperationsAction.ReleaseLeaseHold -> state.releaseLeaseHold(action)
        is OperationsAction.ProposeAgreement -> state.proposeLeaseAgreement(action)
        is OperationsAction.DecideAgreement -> if (host) state.failure(OperationFeedback.AccessDenied)
        else state.decideHeldAgreement(scope.lease, scope.agreement, action.version, action.accept)
        is OperationsAction.RecordExternalAcceptance -> state.recordExternalAcceptance(action)
        is OperationsAction.RecordInitialMeters -> state.recordInitialMeters(action)
        is OperationsAction.AcknowledgeHandover -> if (host) state.failure(OperationFeedback.AccessDenied)
        else state.acknowledgeHandover(action, scope.lease)
        is OperationsAction.ConfirmHandover -> state.confirmHandover(action)
        is OperationsAction.StoreReading -> state.storeReading(action)
        is OperationsAction.DraftInvoice -> state.draftInvoice(action)
        is OperationsAction.IssueInvoice -> state.issueInvoice(action.invoice)
        is OperationsAction.ReportTransfer -> if (host) state.failure(OperationFeedback.AccessDenied)
        else state.reportTransfer(scope.invoice, action)
        is OperationsAction.RejectTransferReport -> state.updateTransferReport(
            state.invoices.firstOrNull { it.id == action.invoiceId }, InvoiceStatus.TransferReported, InvoiceStatus.Issued,
        )
        is OperationsAction.RecordPayment -> state.recordPayment(action)
        is OperationsAction.ReversePayment -> state.reversePayment(action, now)
        is OperationsAction.RecordDeposit -> state.recordDeposit(action)
        is OperationsAction.ReverseDeposit -> state.reverseDeposit(action)
        is OperationsAction.CreateTicket -> state.createTicket(scope, action, host, renter, now)
        is OperationsAction.UpdateTicket -> state.updateTicket(scope, action, host, renter, now)
        is OperationsAction.ReplyToTicket -> state.replyToTicket(scope, action, host, renter, now)
        is OperationsAction.ProposeRenewal -> state.proposeRenewal(action)
        is OperationsAction.DecideRenewal -> if (host || scope.lease?.id != action.leaseId) state.failure(OperationFeedback.AccessDenied)
        else state.decideRenewal(action.leaseId, action.version, action.accept)
        is OperationsAction.RecordExternalRenewalAcceptance -> state.recordExternalRenewalAcceptance(action)
        is OperationsAction.ProposeCheckout -> state.proposeCheckout(scope.lease, action)
        is OperationsAction.ScheduleCheckout -> state.scheduleCheckout(action)
        is OperationsAction.AcknowledgeCheckout -> if (host) state.failure(OperationFeedback.AccessDenied)
        else state.acknowledgeCheckout(scope.lease, action, now)
        is OperationsAction.FinishOccupancy -> state.finishOccupancy(action, now)
        is OperationsAction.PrepareSettlement -> state.prepareSettlement(action.leaseId, action.expected)
        is OperationsAction.ConfirmSettlement -> {
            val target = scope.lease?.takeIf { !host && it.id == action.leaseId && it.linked }
            if (target == null) state.failure(OperationFeedback.AccessDenied) else state.confirmSettlement(target, action.expected)
        }
        is OperationsAction.RecordExternalSettlement -> state.recordExternalSettlement(action)
    }
}

internal const val MaxMoney = 100_000_000_000_000L

private fun OperationsAction.hostOnly() = when (this) {
    is OperationsAction.AddLease, is OperationsAction.SendInvite, is OperationsAction.ProposeAgreement,
    is OperationsAction.StartLeaseHold, is OperationsAction.ReleaseLeaseHold, is OperationsAction.RecordExternalAcceptance,
    is OperationsAction.RecordInitialMeters,
    is OperationsAction.ConfirmHandover, is OperationsAction.StoreReading, is OperationsAction.DraftInvoice,
    is OperationsAction.IssueInvoice, is OperationsAction.RejectTransferReport, is OperationsAction.RecordPayment, is OperationsAction.ReversePayment,
    is OperationsAction.RecordDeposit, is OperationsAction.ReverseDeposit, is OperationsAction.ProposeRenewal,
    is OperationsAction.RecordExternalRenewalAcceptance,
    is OperationsAction.ScheduleCheckout, is OperationsAction.FinishOccupancy,
    is OperationsAction.PrepareSettlement, is OperationsAction.RecordExternalSettlement -> true
    else -> false
}

internal fun OperationsUiState.saved() = copy(feedback = OperationFeedback.Saved)
internal fun OperationsUiState.failure(feedback: OperationFeedback) = copy(feedback = feedback)
internal fun operationId() = UUID.randomUUID().toString()

internal fun OperationsUiState.createDraftFromRequest(request: ApprovedLeaseRequest, host: Boolean): OperationsUiState {
    if (!host) return failure(OperationFeedback.AccessDenied)
    if (request.requestId.isBlank() || request.applicantId.isBlank() || request.applicantName.isBlank() ||
        request.propertyId.isBlank() || request.roomId.isBlank() || request.monthlyRent !in 1..MaxMoney || request.occupants <= 0
    ) return failure(OperationFeedback.Invalid)

    val existing = leases.firstOrNull { it.requestOrigin?.requestId == request.requestId }
    if (existing != null) {
        return if (existing.requestOrigin == request && existing.status == LeaseStatus.Draft) {
            copy(selectedLeaseId = existing.id).saved()
        } else failure(OperationFeedback.Conflict)
    }

    val lease = OperationLease(
        id = operationId(),
        occupant = request.applicantName,
        property = request.propertyName,
        room = request.roomLabel,
        since = request.moveIn.operationDateLabel(),
        rent = request.monthlyRent,
        status = LeaseStatus.Draft,
        requestOrigin = request,
        plannedStartOn = request.moveIn,
    )
    if (roomReservedForAnotherLease(lease)) return failure(OperationFeedback.Conflict)
    return copy(leases = leases + lease, selectedLeaseId = lease.id).saved()
}

private fun OperationsUiState.addLease(action: OperationsAction.AddLease): OperationsUiState {
    if (action.occupant.isBlank() || action.property.isBlank() || action.room.isBlank() || action.rent <= 0) {
        return failure(OperationFeedback.Invalid)
    }
    val room = action.room.trim()
    val property = action.property.trim()
    val roomInUse = leases.any { previous ->
        val sameRoom = action.managedRoom?.let { previous.managedRoomRef == it }
            ?: (previous.room.equals(room, true) && previous.property.equals(property, true))
        sameRoom && previous.status != LeaseStatus.Ended
    }
    if (roomInUse) return failure(OperationFeedback.Conflict)
    val lease = OperationLease(
        operationId(), action.occupant.trim(), property, room, action.startsOn.operationDateLabel(),
        action.rent, LeaseStatus.Draft, action.linked, plannedStartOn = action.startsOn, managedRoom = action.managedRoom,
    )
    return copy(leases = leases + lease, selectedLeaseId = lease.id).saved()
}

private fun OperationsUiState.reportTransfer(current: OperationInvoice?, action: OperationsAction.ReportTransfer): OperationsUiState {
    if (current?.id != action.invoiceId) return failure(OperationFeedback.AccessDenied)
    if (current.received != action.expectedReceived) return failure(OperationFeedback.Conflict)
    return updateTransferReport(current, InvoiceStatus.Issued, InvoiceStatus.TransferReported, action.evidence)
}

private fun OperationsUiState.updateTransferReport(
    current: OperationInvoice?,
    from: InvoiceStatus,
    to: InvoiceStatus,
    evidence: OperationTransferEvidence? = null,
): OperationsUiState {
    if (current?.status != from) return failure(OperationFeedback.Conflict)
    val updated = current.copy(status = to, pendingTransferEvidence = evidence)
    return copy(invoices = invoices.map { if (it.id == updated.id) updated else it }).saved()
}

private fun OperationsUiState.recordPayment(action: OperationsAction.RecordPayment): OperationsUiState {
    val invoice = invoice?.takeIf { it.id == action.invoiceId } ?: return failure(OperationFeedback.Unavailable)
    val replay = payments.firstOrNull { it.id == action.submissionId }
    if (replay != null) {
        return if (replay.invoiceId == invoice.id && replay.amount == action.amount && replay.method == action.method) saved()
        else failure(OperationFeedback.Conflict)
    }
    if (invoice.status == InvoiceStatus.Draft || invoice.received != action.expectedReceived || action.amount !in 1..invoice.outstanding) {
        return failure(OperationFeedback.Conflict)
    }
    val received = invoice.received + action.amount
    val status = if (received == invoice.total) InvoiceStatus.Paid else InvoiceStatus.Issued
    val updated = invoice.copy(status = status, received = received, pendingTransferEvidence = null)
    return copy(
        invoices = invoices.map { if (it.id == updated.id) updated else it },
        payments = payments + OperationPayment(action.submissionId, invoice.id, action.amount, method = action.method),
    ).recordLedgerChange(invoice.leaseId)
}

private fun OperationsUiState.reversePayment(action: OperationsAction.ReversePayment, now: Instant): OperationsUiState {
    val reason = action.reason.trim()
    if (reason.length !in 1..PaymentReversalReasonLimit) return failure(OperationFeedback.Invalid)
    val invoice = invoice ?: return failure(OperationFeedback.Unavailable)
    val payment = payments.firstOrNull { it.id == action.paymentId && it.invoiceId == invoice.id }
        ?: return failure(OperationFeedback.Conflict)
    val existing = paymentReversals[payment.id]
    if (existing != null) return if (existing.reason == reason) saved() else failure(OperationFeedback.Conflict)
    if (payment.amount !in 1..invoice.received) return failure(OperationFeedback.Conflict)
    val status = if (invoice.status == InvoiceStatus.TransferReported) invoice.status else InvoiceStatus.Issued
    return copy(
        invoices = invoices.map { if (it.id == invoice.id) it.copy(status = status, received = it.received - payment.amount) else it },
        paymentReversals = paymentReversals + (payment.id to OperationPaymentReversal(reason, now)),
    ).recordLedgerChange(invoice.leaseId)
}

private fun OperationsUiState.recordDeposit(action: OperationsAction.RecordDeposit): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    val replay = deposits.firstOrNull { it.id == action.submissionId }
    if (replay != null) {
        return if (replay.leaseId == target.id && replay.amount == action.amount &&
            replay.method == action.method && replay.reversesEntryId == null
        ) saved() else failure(OperationFeedback.Conflict)
    }
    val balance = deposits.filter { it.leaseId == target.id }.sumOf(DepositEntry::amount)
    if (balance != action.expectedBalance || action.amount == 0L || action.amount !in -balance..(MaxMoney - balance)) {
        return failure(OperationFeedback.Conflict)
    }
    val entry = DepositEntry(action.submissionId, target.id, target.room, action.amount, action.method)
    return copy(deposits = deposits + entry).recordLedgerChange(target.id)
}

private fun OperationsUiState.reverseDeposit(action: OperationsAction.ReverseDeposit): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    val ledger = deposits.filter { it.leaseId == target.id }
    val original = ledger.firstOrNull { it.id == action.entryId && it.reversesEntryId == null }
        ?: return failure(OperationFeedback.Conflict)
    val previous = ledger.firstOrNull { it.reversesEntryId == original.id }
    if (previous != null) return if (previous.id == action.submissionId) saved() else failure(OperationFeedback.Conflict)
    val balance = ledger.sumOf(DepositEntry::amount)
    val amount = -original.amount
    if (action.expectedBalance != balance || deposits.any { it.id == action.submissionId } ||
        amount !in -balance..(MaxMoney - balance)
    ) return failure(OperationFeedback.Conflict)
    val reversal = original.copy(id = action.submissionId, amount = amount, reversesEntryId = original.id)
    return copy(deposits = deposits + reversal).recordLedgerChange(target.id)
}

internal fun OperationsUiState.recordLedgerChange(leaseId: String): OperationsUiState = copy(
    ledgerRevisions = ledgerRevisions + (leaseId to ((ledgerRevisions[leaseId] ?: 0) + 1)),
).saved()
