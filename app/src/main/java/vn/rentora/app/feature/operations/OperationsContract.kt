package vn.rentora.app.feature.operations

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

enum class OperationsPage {
    Leases, LeaseDetail, AddLease, Invite, Agreement, AgreementHistory, CreateAgreement, Handover,
    Utilities, Meter, Reading, UtilityCycle, Invoices, InvoiceDetail, PaymentRecord, Deposit,
    Maintenance, MaintenanceDetail, NewMaintenance, Renewal, Checkout, Settlement,
}

enum class LeaseStatus { Draft, PendingTerms, AwaitingHandover, Active, Ended }

enum class AgreementStatus { Draft, Proposed, Accepted, Declined, Superseded, Expired }

enum class LeaseHoldStatus { Held, Confirmed, Released, Expired }

enum class TicketStatus { Submitted, Acknowledged, InProgress, Resolved, Closed, Canceled }

enum class TicketActor { Host, Renter }

sealed interface TicketEvent {
    val at: Instant
    val actor: TicketActor

    data class Transition(
        override val at: Instant,
        override val actor: TicketActor,
        val status: TicketStatus,
        val previous: TicketStatus? = null,
        val reason: String? = null,
    ) : TicketEvent

    data class Reply(override val at: Instant, override val actor: TicketActor, val text: String) : TicketEvent
}

enum class InvoiceStatus { Draft, Issued, TransferReported, Paid }

enum class MeterKind { Electricity, Water }

enum class OperationPaymentMethod { Cash, BankTransfer }

enum class OperationFeedback {
    Saved, AccessDenied, Invalid, Conflict, Unavailable, HoldExpired, RoomUnavailable, RoomStillOccupied, RenewalScheduleConflict,
    IncompleteMeterReadings, StaleMeteredInvoice, BillingPeriodConflict, BillingAgreementConflict,
}

data class OperationLease(
    val id: String,
    val occupant: String,
    val property: String,
    val room: String,
    val since: String,
    val rent: Long,
    val status: LeaseStatus,
    val linked: Boolean = true,
    val requestOrigin: ApprovedLeaseRequest? = null,
    val plannedStartOn: LocalDate? = null,
    val currentAgreementVersion: Int? = null,
    val renterAccountId: String? = null,
    val managedRoom: ManagedRoomRef? = null,
)

data class ManagedRoomRef(val propertyId: String, val roomId: String)

internal val OperationLease.managedRoomRef: ManagedRoomRef?
    get() = managedRoom ?: requestOrigin?.let { ManagedRoomRef(it.propertyId, it.roomId) }

data class ApprovedLeaseRequest(
    val requestId: String,
    val applicantId: String,
    val applicantName: String,
    val propertyId: String,
    val propertyName: String,
    val roomId: String,
    val roomLabel: String,
    val moveIn: LocalDate,
    val monthlyRent: Long,
    val occupants: Int = 1,
)

data class OperationLeaseInvitation(
    val leaseId: String,
    val intendedEmail: String,
    val code: String?,
    val expiresAt: Instant,
    val claimedBy: String? = null,
)

data class OperationAgreement(
    val leaseId: String,
    val version: Int,
    val rent: Long,
    val deposit: Long,
    val term: String,
    val status: AgreementStatus,
    val externalAcceptanceNote: String? = null,
    val period: LeaseTerm? = null,
    val renewsVersion: Int? = null,
)

data class LeaseTerm(val startsOn: LocalDate, val endsBefore: LocalDate) {
    val lastDay: LocalDate get() = endsBefore.minusDays(1)

    fun overlaps(other: LeaseTerm): Boolean = startsOn < other.endsBefore && other.startsOn < endsBefore
}

private val OperationDateFormat = DateTimeFormatter.ofPattern("dd/MM/uuuu")

internal fun LocalDate.operationDateLabel(): String = format(OperationDateFormat)

internal fun parseOperationDate(input: String): LocalDate? = try {
    LocalDate.parse(input.trim())
} catch (_: DateTimeParseException) {
    null
}

data class OperationLeaseHold(
    val id: String,
    val leaseId: String,
    val expiresAt: Instant,
    val status: LeaseHoldStatus = LeaseHoldStatus.Held,
    val agreementVersion: Int? = null,
    val renterAcknowledged: Boolean = false,
    val externalHandoverNote: String? = null,
    val releaseReason: String? = null,
    val period: LeaseTerm? = null,
)

data class OperationMeter(
    val id: String,
    val leaseId: String,
    val room: String,
    val kind: MeterKind,
    val start: Int,
    val current: Int,
    val history: List<Int> = emptyList(),
    val opening: Int = start,
    val recordedInCycle: Boolean = false,
    val closedCycleCharges: List<MeterChargeLine> = emptyList(),
)

data class MeterChargeLine(val meterId: String, val kind: MeterKind, val start: Int, val end: Int, val unitPrice: Long) {
    val quantity: Long get() = end.toLong() - start
    val amount: Long get() = quantity * unitPrice
}

data class MeteredInvoiceSnapshot(val agreementVersion: Int, val charges: List<MeterChargeLine>) {
    val total: Long get() = charges.sumOf(MeterChargeLine::amount)
}

enum class OperationTransferEvidence { Image, Pdf }

data class OperationInvoice(
    val id: String,
    val leaseId: String,
    val room: String,
    val period: String,
    val rent: Long,
    val service: Long,
    val utilities: Long,
    val status: InvoiceStatus,
    val received: Long = 0,
    val meteredSnapshot: MeteredInvoiceSnapshot? = null,
    val pendingTransferEvidence: OperationTransferEvidence? = null,
) {
    val total: Long get() = rent + service + utilities
    val outstanding: Long get() = total - received
}

data class OperationPayment(val id: String, val invoiceId: String, val amount: Long, val method: OperationPaymentMethod = OperationPaymentMethod.BankTransfer)

data class OperationPaymentReversal(val reason: String, val recordedAt: Instant)

internal const val PaymentReversalReasonLimit = 160

data class DepositEntry(
    val id: String,
    val leaseId: String,
    val room: String,
    val amount: Long,
    val method: OperationPaymentMethod? = null,
    val reversesEntryId: String? = null,
)

data class OperationTicket(
    val id: String,
    val leaseId: String,
    val title: String,
    val description: String,
    val room: String,
    val status: TicketStatus,
    val property: String = "",
    val author: String = "",
    val dateLabel: String = "",
    val visitLabel: String? = null,
    val hasFixturePhoto: Boolean = false,
    val attachmentUri: String? = null,
    val openedByAccountId: String? = null,
    val version: Int = 1,
    val timeline: List<TicketEvent> = emptyList(),
)

enum class CheckoutStatus { Proposed, Scheduled, OccupancyEnded }

data class CheckoutProposal(
    val date: String,
    val note: String,
    val status: CheckoutStatus,
    val version: Int = 1,
    val renterAcknowledgedAt: Instant? = null,
    val externalEvidence: String? = null,
    val finishedAt: Instant? = null,
)

data class SettlementSnapshot(
    val due: Long,
    val refundableDeposit: Long,
    val ledgerRevision: Long,
    val confirmed: Boolean = false,
    val version: Int = 1,
    val externalEvidence: String? = null,
)

data class OperationsUiState(
    val leases: List<OperationLease> = emptyList(),
    val agreements: List<OperationAgreement> = emptyList(),
    val leaseHolds: List<OperationLeaseHold> = emptyList(),
    val meters: List<OperationMeter> = emptyList(),
    val invoices: List<OperationInvoice> = emptyList(),
    val payments: List<OperationPayment> = emptyList(),
    val paymentReversals: Map<String, OperationPaymentReversal> = emptyMap(),
    val deposits: List<DepositEntry> = emptyList(),
    val tickets: List<OperationTicket> = emptyList(),
    val selectedLeaseId: String? = null,
    val selectedMeterId: String? = null,
    val selectedInvoiceId: String? = null,
    val selectedTicketId: String? = null,
    val checkouts: Map<String, CheckoutProposal> = emptyMap(),
    val settlements: Map<String, SettlementSnapshot> = emptyMap(),
    val settlementHistory: Map<String, List<SettlementSnapshot>> = emptyMap(),
    val ledgerRevisions: Map<String, Long> = emptyMap(),
    val feedback: OperationFeedback? = null,
    val invitations: Map<String, OperationLeaseInvitation> = emptyMap(),
) {
    val lease: OperationLease? get() = leases.firstOrNull { it.id == selectedLeaseId }
    val agreement: OperationAgreement? get() = agreements.filter { it.leaseId == selectedLeaseId }.maxByOrNull { it.version }
    val currentAgreement: OperationAgreement? get() = lease?.let(::currentAgreementFor)
    val leaseHold: OperationLeaseHold? get() = leaseHolds.lastOrNull { it.leaseId == selectedLeaseId }
    val meter: OperationMeter? get() = meters.firstOrNull { it.id == selectedMeterId }
    val invoice: OperationInvoice? get() = invoices.firstOrNull { it.id == selectedInvoiceId }
    val ticket: OperationTicket? get() = tickets.firstOrNull { it.id == selectedTicketId }
    val renewal: OperationAgreement? get() = agreements.filter { it.leaseId == selectedLeaseId && it.renewsVersion != null }.maxByOrNull { it.version }
    val checkout: CheckoutProposal? get() = checkouts[selectedLeaseId]
    val settlement: SettlementSnapshot? get() = settlements[selectedLeaseId]

    internal fun currentAgreementFor(lease: OperationLease): OperationAgreement? = agreements.firstOrNull {
        it.leaseId == lease.id && it.version == lease.currentAgreementVersion && it.status == AgreementStatus.Accepted
    }
}

sealed interface OperationsAction {
    data class SelectLease(val id: String) : OperationsAction
    data class AddLease(
        val occupant: String,
        val property: String,
        val room: String,
        val startsOn: LocalDate,
        val rent: Long,
        val linked: Boolean,
        val managedRoom: ManagedRoomRef? = null,
    ) : OperationsAction
    data class SendInvite(val leaseId: String, val address: String) : OperationsAction
    data class ClaimInvite(val code: String) : OperationsAction
    data class StartLeaseHold(val leaseId: String) : OperationsAction
    data class ReleaseLeaseHold(val leaseId: String, val holdId: String, val reason: String) : OperationsAction
    data class ProposeAgreement(val rent: Long, val deposit: Long, val term: String, val lastDay: LocalDate) : OperationsAction
    data class DecideAgreement(val version: Int, val accept: Boolean) : OperationsAction
    data class RecordExternalAcceptance(val leaseId: String, val version: Int, val note: String) : OperationsAction
    data class RecordInitialMeters(val leaseId: String, val electricity: Int, val water: Int) : OperationsAction
    data class AcknowledgeHandover(val leaseId: String, val holdId: String, val checklistComplete: Boolean) : OperationsAction
    data class ConfirmHandover(val leaseId: String, val holdId: String, val checklistComplete: Boolean, val externalNote: String? = null) : OperationsAction
    data class SelectMeter(val id: String) : OperationsAction
    data class StoreReading(val meter: OperationMeter, val value: Int, val replacedMeter: Boolean = false) : OperationsAction
    data class DraftInvoice(
        val period: String,
        val rent: Long,
        val service: Long,
        val utilities: Long,
        val leaseId: String? = null,
        val draftId: String? = null,
        val meteredSnapshot: MeteredInvoiceSnapshot? = null,
    ) : OperationsAction
    data class SelectInvoice(val id: String?) : OperationsAction
    data class IssueInvoice(val invoice: OperationInvoice) : OperationsAction
    data class ReportTransfer(val invoiceId: String, val expectedReceived: Long, val evidence: OperationTransferEvidence) : OperationsAction
    data class RejectTransferReport(val invoiceId: String) : OperationsAction
    data class RecordPayment(val invoiceId: String, val submissionId: String, val expectedReceived: Long, val amount: Long, val method: OperationPaymentMethod) : OperationsAction
    data class ReversePayment(val paymentId: String, val reason: String) : OperationsAction
    data class RecordDeposit(
        val leaseId: String,
        val submissionId: String,
        val expectedBalance: Long,
        val amount: Long,
        val method: OperationPaymentMethod,
    ) : OperationsAction
    data class ReverseDeposit(val leaseId: String, val entryId: String, val submissionId: String, val expectedBalance: Long) : OperationsAction
    data class SelectTicket(val id: String) : OperationsAction
    data class CreateTicket(val title: String, val description: String, val leaseId: String, val attachmentUri: String? = null) : OperationsAction
    data class UpdateTicket(val ticketId: String, val expectedVersion: Int, val status: TicketStatus, val reason: String? = null) : OperationsAction
    data class ReplyToTicket(val ticketId: String, val expectedVersion: Int, val text: String) : OperationsAction
    data class ProposeRenewal(val leaseId: String, val currentVersion: Int, val lastDay: LocalDate, val rent: Long) : OperationsAction
    data class DecideRenewal(val leaseId: String, val version: Int, val accept: Boolean) : OperationsAction
    data class RecordExternalRenewalAcceptance(val leaseId: String, val version: Int, val note: String) : OperationsAction
    data class ProposeCheckout(val leaseId: String, val date: String, val note: String, val expectedVersion: Int? = null) : OperationsAction
    data class ScheduleCheckout(val leaseId: String, val expectedVersion: Int) : OperationsAction
    data class AcknowledgeCheckout(val leaseId: String, val expectedVersion: Int) : OperationsAction
    data class FinishOccupancy(val leaseId: String, val expectedVersion: Int, val handoverComplete: Boolean, val externalEvidence: String? = null) : OperationsAction
    data class PrepareSettlement(val leaseId: String, val expected: SettlementSnapshot? = null) : OperationsAction
    data class ConfirmSettlement(val leaseId: String, val expected: SettlementSnapshot) : OperationsAction
    data class RecordExternalSettlement(val leaseId: String, val expected: SettlementSnapshot, val evidence: String) : OperationsAction
    data object DismissFeedback : OperationsAction
}
