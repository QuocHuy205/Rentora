package vn.rentora.app.feature.operations

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import vn.rentora.app.BuildConfig

class OperationsViewModel : ViewModel() {
    private val clockStart = Instant.now()
    private val elapsedStart = SystemClock.elapsedRealtime()
    private fun mockNow() = clockStart.plusMillis(SystemClock.elapsedRealtime() - elapsedStart)

    private val state = MutableStateFlow(createOperationsState(clockStart))
    val uiState = state.asStateFlow()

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

    fun submit(action: OperationsAction, hostMode: Boolean, canReserveRoom: (ApprovedLeaseRequest) -> Boolean = { true }) {
        if (BuildConfig.DEBUG) state.update { reduceOperations(it, action, hostMode, mockNow(), canReserveRoom) }
    }

    fun resetMockState() {
        if (BuildConfig.DEBUG) state.value = createOperationsState(mockNow())
    }

    internal fun openDraftFromRequest(request: ApprovedLeaseRequest, hostMode: Boolean): Boolean {
        if (!BuildConfig.DEBUG) return false
        val result = state.updateAndGet { it.expireLeaseHolds(mockNow()).createDraftFromRequest(request, hostMode) }
        return result.feedback == OperationFeedback.Saved && result.lease?.requestOrigin == request
    }
}

internal const val ParticipantLeaseId = "lease-301"
private const val ParticipantAccountId = "demo-account-minh"

internal fun OperationsUiState.visibleTo(host: Boolean): OperationsUiState {
    if (host) return this
    val mine = leases.filter { it.linked && (it.id == ParticipantLeaseId || it.requestOrigin?.applicantId == ParticipantAccountId) }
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
        deposits = emptyList(),
        tickets = visibleTickets,
        renewals = renewals.filterKeys { it in leaseIds },
        checkouts = checkouts.filterKeys { it in leaseIds },
        settlements = settlements.filterKeys { it in leaseIds },
        ledgerRevisions = ledgerRevisions.filterKeys { it in leaseIds },
        selectedLeaseId = selectedLeaseId?.takeIf { it in leaseIds },
        selectedMeterId = null,
        selectedInvoiceId = selectedInvoiceId.takeIf { id -> visibleInvoices.any { invoice -> invoice.id == id } },
        selectedTicketId = selectedTicketId.takeIf { id -> visibleTickets.any { it.id == id } },
        invitationCode = null,
    )
}

internal fun reduceOperations(
    initial: OperationsUiState,
    action: OperationsAction,
    host: Boolean,
    now: Instant = Instant.EPOCH,
    canReserveRoom: (ApprovedLeaseRequest) -> Boolean = { true },
): OperationsUiState {
    val state = initial.expireLeaseHolds(now)
    val scope = state.visibleTo(host)
    if (!host && action.hostOnly()) return state.failure(OperationFeedback.AccessDenied)
    return when (action) {
        OperationsAction.DismissFeedback -> state.copy(feedback = null)
        is OperationsAction.SelectLease -> state.copy(selectedLeaseId = scope.leases.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.SelectMeter -> state.copy(selectedMeterId = scope.meters.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.SelectInvoice -> state.copy(selectedInvoiceId = scope.invoices.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.SelectTicket -> state.copy(selectedTicketId = scope.tickets.firstOrNull { it.id == action.id }?.id, feedback = null)
        is OperationsAction.AddLease -> state.addLease(action)
        is OperationsAction.SendInvite -> {
            if (scope.lease?.linked != false) state.failure(OperationFeedback.Conflict)
            else if (!EmailPattern.matches(action.address.trim())) state.failure(OperationFeedback.Invalid)
            else state.saved()
        }
        is OperationsAction.ClaimInvite -> {
            if (host || state.invitationCode == null || action.code.trim() != state.invitationCode) {
                state.failure(OperationFeedback.Unavailable)
            } else state.copy(invitationCode = null).saved()
        }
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
        OperationsAction.IssueInvoice -> state.updateInvoice(scope.invoice, InvoiceStatus.Draft, InvoiceStatus.Issued)
        OperationsAction.ReportTransfer -> if (host) state.failure(OperationFeedback.AccessDenied)
        else state.updateInvoice(scope.invoice, InvoiceStatus.Issued, InvoiceStatus.TransferReported)
        OperationsAction.RejectTransferReport -> state.updateInvoice(scope.invoice, InvoiceStatus.TransferReported, InvoiceStatus.Issued)
        is OperationsAction.RecordPayment -> state.recordPayment(action)
        is OperationsAction.ReversePayment -> state.reversePayment(action.paymentId)
        is OperationsAction.RecordDeposit -> state.recordDeposit(action)
        is OperationsAction.CreateTicket -> state.createTicket(scope, action, host)
        is OperationsAction.UpdateTicket -> state.updateTicket(scope.ticket, action.status)
        is OperationsAction.ReplyToTicket -> {
            val ticket = scope.ticket ?: return state.failure(OperationFeedback.Unavailable)
            val reply = action.text.trim()
            if (reply.isEmpty() || reply.length > 500) state.failure(OperationFeedback.Invalid)
            else state.copy(tickets = state.tickets.map { if (it == ticket) it.copy(replies = it.replies + reply) else it }).saved()
        }
        is OperationsAction.ProposeRenewal -> state.proposeRenewal(scope.lease, action)
        is OperationsAction.DecideRenewal -> state.decideRenewal(scope.lease, action, host)
        is OperationsAction.ProposeCheckout -> state.proposeCheckout(scope.lease, action)
        OperationsAction.ScheduleCheckout -> state.scheduleCheckout()
        is OperationsAction.FinishOccupancy -> state.finishOccupancy(action.handoverComplete)
        OperationsAction.PrepareSettlement -> state.prepareSettlement(scope.lease)
        OperationsAction.ConfirmSettlement -> state.confirmSettlement(scope.lease)
    }
}

private val EmailPattern = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
private val InvoicePeriod = Regex("(?:0[1-9]|1[0-2])/[0-9]{4}")
private const val MaxMoney = 100_000_000_000_000L

private fun OperationsAction.hostOnly() = when (this) {
    is OperationsAction.AddLease, is OperationsAction.SendInvite, is OperationsAction.ProposeAgreement,
    is OperationsAction.StartLeaseHold, is OperationsAction.ReleaseLeaseHold, is OperationsAction.RecordExternalAcceptance,
    is OperationsAction.RecordInitialMeters,
    is OperationsAction.ConfirmHandover, is OperationsAction.StoreReading, is OperationsAction.DraftInvoice,
    OperationsAction.IssueInvoice, OperationsAction.RejectTransferReport, is OperationsAction.RecordPayment, is OperationsAction.ReversePayment,
    is OperationsAction.RecordDeposit, is OperationsAction.UpdateTicket, is OperationsAction.ProposeRenewal,
    OperationsAction.ScheduleCheckout, is OperationsAction.FinishOccupancy, OperationsAction.PrepareSettlement -> true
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
        since = request.moveIn.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),
        rent = request.monthlyRent,
        status = LeaseStatus.Draft,
        requestOrigin = request,
    )
    if (roomReservedForAnotherLease(lease)) return failure(OperationFeedback.Conflict)
    return copy(leases = leases + lease, selectedLeaseId = lease.id).saved()
}

private fun OperationsUiState.addLease(action: OperationsAction.AddLease): OperationsUiState {
    if (action.occupant.isBlank() || action.property.isBlank() || action.room.isBlank() || action.date.isBlank() || action.rent <= 0) {
        return failure(OperationFeedback.Invalid)
    }
    val room = action.room.trim()
    val property = action.property.trim()
    if (leases.any { it.room.equals(room, true) && it.property.equals(property, true) && it.status != LeaseStatus.Ended }) {
        return failure(OperationFeedback.Conflict)
    }
    val lease = OperationLease(operationId(), action.occupant.trim(), property, room, action.date.trim(), action.rent, LeaseStatus.Draft, action.linked)
    return copy(leases = leases + lease, selectedLeaseId = lease.id).saved()
}

private fun OperationsUiState.storeReading(action: OperationsAction.StoreReading): OperationsUiState {
    val meter = meter ?: return failure(OperationFeedback.Unavailable)
    if (action.value < 0 || (!action.replacedMeter && action.value < meter.current)) return failure(OperationFeedback.Conflict)
    val start = if (action.replacedMeter) action.value else meter.current
    return copy(meters = meters.map {
        if (it == meter) it.copy(start = start, current = action.value, history = (it.history + it.current).takeLast(24)) else it
    }).saved()
}

private fun OperationsUiState.draftInvoice(action: OperationsAction.DraftInvoice): OperationsUiState {
    val target = lease?.takeIf { it.status == LeaseStatus.Active } ?: return failure(OperationFeedback.Unavailable)
    val period = action.period.trim()
    if (!InvoicePeriod.matches(period) || action.rent !in 1..MaxMoney || action.service !in 0..MaxMoney || action.utilities !in 0..MaxMoney) {
        return failure(OperationFeedback.Invalid)
    }
    val existing = invoices.firstOrNull { it.leaseId == target.id && it.period == period }
    if (existing != null) {
        if (existing.id != selectedInvoiceId || existing.status != InvoiceStatus.Draft) return failure(OperationFeedback.Conflict)
        val updated = existing.copy(rent = action.rent, service = action.service, utilities = action.utilities)
        return copy(invoices = invoices.map { if (it == existing) updated else it }).saved()
    }
    val invoice = OperationInvoice(operationId(), target.id, target.room, period, action.rent, action.service, action.utilities, InvoiceStatus.Draft)
    return copy(invoices = invoices + invoice, selectedInvoiceId = invoice.id).saved()
}

private fun OperationsUiState.updateInvoice(current: OperationInvoice?, from: InvoiceStatus, to: InvoiceStatus): OperationsUiState {
    if (current?.status != from) return failure(OperationFeedback.Conflict)
    val updated = copy(invoices = invoices.map { if (it.id == current.id) it.copy(status = to) else it })
    return if (from == InvoiceStatus.Draft) updated.recordLedgerChange(current.leaseId) else updated.saved()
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
    return copy(
        invoices = invoices.map { if (it.id == invoice.id) it.copy(status = status, received = received) else it },
        payments = payments + OperationPayment(action.submissionId, invoice.id, action.amount, method = action.method),
    ).recordLedgerChange(invoice.leaseId)
}

private fun OperationsUiState.reversePayment(id: String): OperationsUiState {
    val invoice = invoice ?: return failure(OperationFeedback.Unavailable)
    val payment = payments.firstOrNull { it.id == id && it.invoiceId == invoice.id && !it.reversed }
        ?: return failure(OperationFeedback.Conflict)
    if (payment.amount !in 1..invoice.received) return failure(OperationFeedback.Conflict)
    return copy(
        invoices = invoices.map { if (it.id == invoice.id) it.copy(status = InvoiceStatus.Issued, received = it.received - payment.amount) else it },
        payments = payments.map { if (it.id == payment.id) it.copy(reversed = true) else it },
    ).recordLedgerChange(invoice.leaseId)
}

private fun OperationsUiState.recordDeposit(action: OperationsAction.RecordDeposit): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    val replay = deposits.firstOrNull { it.id == action.submissionId }
    if (replay != null) {
        return if (replay.leaseId == target.id && replay.amount == action.amount) saved() else failure(OperationFeedback.Conflict)
    }
    val balance = deposits.filter { it.leaseId == target.id }.sumOf(DepositEntry::amount)
    if (balance != action.expectedBalance || action.amount == 0L || action.amount !in -balance..(MaxMoney - balance)) {
        return failure(OperationFeedback.Conflict)
    }
    return copy(deposits = deposits + DepositEntry(action.submissionId, target.id, target.room, action.amount)).recordLedgerChange(target.id)
}

private fun OperationsUiState.createTicket(scope: OperationsUiState, action: OperationsAction.CreateTicket, host: Boolean): OperationsUiState {
    val lease = scope.leases.firstOrNull { it.id == action.leaseId && it.status != LeaseStatus.Ended }
        ?: return failure(OperationFeedback.AccessDenied)
    if (action.title.isBlank() || action.description.isBlank()) return failure(OperationFeedback.Invalid)
    val ticket = OperationTicket(
        operationId(), lease.id, action.title.trim(), action.description.trim(), lease.room, TicketStatus.Submitted,
        property = lease.property, author = if (host) "" else lease.occupant,
        attachmentUri = action.attachmentUri?.takeIf { it.startsWith("content://") },
    )
    return copy(tickets = listOf(ticket) + tickets, selectedTicketId = ticket.id).saved()
}

private fun OperationsUiState.updateTicket(ticket: OperationTicket?, status: TicketStatus): OperationsUiState {
    if (ticket == null || status.ordinal != ticket.status.ordinal + 1) return failure(OperationFeedback.Conflict)
    return copy(tickets = tickets.map { if (it == ticket) it.copy(status = status) else it }).saved()
}

private fun OperationsUiState.proposeRenewal(lease: OperationLease?, action: OperationsAction.ProposeRenewal): OperationsUiState {
    if (lease?.status != LeaseStatus.Active || !validDate(action.date) || action.rent <= 0) return failure(OperationFeedback.Invalid)
    if (renewals[lease.id]?.status == RenewalStatus.Proposed) return failure(OperationFeedback.Conflict)
    val proposal = RenewalProposal(action.date, action.rent, RenewalStatus.Proposed)
    return copy(renewals = renewals + (lease.id to proposal)).saved()
}

private fun OperationsUiState.decideRenewal(lease: OperationLease?, action: OperationsAction.DecideRenewal, host: Boolean): OperationsUiState {
    if (host || lease == null) return failure(OperationFeedback.AccessDenied)
    val proposal = renewals[lease.id]?.takeIf { lease.status == LeaseStatus.Active && it.status == RenewalStatus.Proposed }
        ?: return failure(OperationFeedback.Conflict)
    val decision = proposal.copy(status = if (action.accept) RenewalStatus.Accepted else RenewalStatus.Declined)
    return copy(renewals = renewals + (lease.id to decision)).saved()
}

private fun OperationsUiState.proposeCheckout(lease: OperationLease?, action: OperationsAction.ProposeCheckout): OperationsUiState {
    if (lease?.status != LeaseStatus.Active || !validDate(action.date)) return failure(OperationFeedback.Invalid)
    if (checkouts[lease.id]?.status == CheckoutStatus.Scheduled) return failure(OperationFeedback.Conflict)
    val proposal = CheckoutProposal(action.date, action.note.trim(), CheckoutStatus.Proposed)
    return copy(checkouts = checkouts + (lease.id to proposal)).saved()
}

private fun OperationsUiState.scheduleCheckout(): OperationsUiState {
    val lease = lease?.takeIf { it.status == LeaseStatus.Active } ?: return failure(OperationFeedback.Unavailable)
    val pending = checkouts[lease.id]?.takeIf { it.status == CheckoutStatus.Proposed } ?: return failure(OperationFeedback.Conflict)
    return copy(checkouts = checkouts + (lease.id to pending.copy(status = CheckoutStatus.Scheduled))).saved()
}

private fun OperationsUiState.finishOccupancy(complete: Boolean): OperationsUiState {
    val lease = lease?.takeIf { it.status == LeaseStatus.Active } ?: return failure(OperationFeedback.Unavailable)
    val pending = checkouts[lease.id]?.takeIf { complete && it.status == CheckoutStatus.Scheduled }
        ?: return failure(OperationFeedback.Conflict)
    return copy(
        leases = leases.map { if (it.id == lease.id) it.copy(status = LeaseStatus.Ended) else it },
        checkouts = checkouts + (lease.id to pending.copy(status = CheckoutStatus.OccupancyEnded)),
        leaseHolds = leaseHolds.map {
            if (it.leaseId == lease.id && it.status == LeaseHoldStatus.Confirmed) it.copy(status = LeaseHoldStatus.Released) else it
        },
    ).saved()
}

private fun OperationsUiState.prepareSettlement(lease: OperationLease?): OperationsUiState {
    if (lease?.status != LeaseStatus.Ended) return failure(OperationFeedback.Conflict)
    val snapshot = snapshot(lease.id)
    val previous = settlements[lease.id]
    return if (previous?.ledgerRevision == snapshot.ledgerRevision) saved()
    else copy(settlements = settlements + (lease.id to snapshot)).saved()
}

private fun OperationsUiState.confirmSettlement(lease: OperationLease?): OperationsUiState {
    if (lease?.status != LeaseStatus.Ended) return failure(OperationFeedback.Conflict)
    val pending = settlements[lease.id] ?: return failure(OperationFeedback.Unavailable)
    if (pending.copy(confirmed = false) != snapshot(lease.id)) return failure(OperationFeedback.Conflict)
    if (pending.confirmed) return saved()
    return copy(settlements = settlements + (lease.id to pending.copy(confirmed = true))).saved()
}

private fun OperationsUiState.snapshot(leaseId: String): SettlementSnapshot = SettlementSnapshot(
    due = invoices.filter { it.leaseId == leaseId && it.status != InvoiceStatus.Draft }.sumOf(OperationInvoice::outstanding),
    refundableDeposit = deposits.filter { it.leaseId == leaseId }.sumOf(DepositEntry::amount),
    ledgerRevision = ledgerRevisions[leaseId] ?: 0,
)

private fun OperationsUiState.recordLedgerChange(leaseId: String): OperationsUiState = copy(
    ledgerRevisions = ledgerRevisions + (leaseId to ((ledgerRevisions[leaseId] ?: 0) + 1)),
).saved()

private fun validDate(value: String): Boolean = runCatching { LocalDate.parse(value.trim()) }.isSuccess
