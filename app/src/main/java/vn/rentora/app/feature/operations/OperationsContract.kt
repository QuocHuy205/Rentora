package vn.rentora.app.feature.operations

enum class OperationsPage {
    Leases, LeaseDetail, AddLease, Invite, Agreement, AgreementHistory, CreateAgreement, Handover,
    Utilities, Meter, Reading, UtilityCycle, Invoices, InvoiceDetail, PaymentRecord, Deposit,
    Maintenance, MaintenanceDetail, NewMaintenance, Renewal, Checkout, Settlement,
}

enum class LeaseStatus { AwaitingHandover, Active, Ended }

enum class AgreementStatus { Draft, Proposed, Accepted, Declined }

enum class TicketStatus { Submitted, InProgress, Resolved }

enum class InvoiceStatus { Draft, Issued, TransferReported, Paid }

enum class MeterKind { Electricity, Water }

enum class OperationPaymentMethod { Cash, BankTransfer }

enum class OperationFeedback { Saved, AccessDenied, Invalid, Conflict, Unavailable }

data class OperationLease(
    val id: String,
    val occupant: String,
    val property: String,
    val room: String,
    val since: String,
    val rent: Long,
    val status: LeaseStatus,
    val linked: Boolean = true,
)

data class OperationAgreement(
    val leaseId: String,
    val version: Int,
    val rent: Long,
    val deposit: Long,
    val term: String,
    val status: AgreementStatus,
)

data class OperationMeter(val id: String, val leaseId: String, val room: String, val kind: MeterKind, val start: Int, val current: Int, val history: List<Int> = emptyList())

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
) {
    val total: Long get() = rent + service + utilities
    val outstanding: Long get() = total - received
}

data class OperationPayment(val id: String, val invoiceId: String, val amount: Long, val reversed: Boolean = false, val method: OperationPaymentMethod = OperationPaymentMethod.BankTransfer)

data class DepositEntry(val id: String, val leaseId: String, val room: String, val amount: Long)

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
    val replies: List<String> = emptyList(),
)

enum class RenewalStatus { Proposed, Accepted, Declined }

data class RenewalProposal(val endDate: String, val rent: Long, val status: RenewalStatus)

enum class CheckoutStatus { Proposed, Scheduled, OccupancyEnded }

data class CheckoutProposal(val date: String, val note: String, val status: CheckoutStatus)

data class SettlementSnapshot(val due: Long, val refundableDeposit: Long, val ledgerRevision: Long, val confirmed: Boolean = false)

data class OperationsUiState(
    val leases: List<OperationLease> = emptyList(),
    val agreements: List<OperationAgreement> = emptyList(),
    val meters: List<OperationMeter> = emptyList(),
    val invoices: List<OperationInvoice> = emptyList(),
    val payments: List<OperationPayment> = emptyList(),
    val deposits: List<DepositEntry> = emptyList(),
    val tickets: List<OperationTicket> = emptyList(),
    val selectedLeaseId: String? = null,
    val selectedMeterId: String? = null,
    val selectedInvoiceId: String? = null,
    val selectedTicketId: String? = null,
    val renewals: Map<String, RenewalProposal> = emptyMap(),
    val checkouts: Map<String, CheckoutProposal> = emptyMap(),
    val settlements: Map<String, SettlementSnapshot> = emptyMap(),
    val ledgerRevisions: Map<String, Long> = emptyMap(),
    val feedback: OperationFeedback? = null,
    val invitationCode: String? = null,
) {
    val lease: OperationLease? get() = leases.firstOrNull { it.id == selectedLeaseId }
    val agreement: OperationAgreement? get() = agreements.filter { it.leaseId == selectedLeaseId }.maxByOrNull { it.version }
    val meter: OperationMeter? get() = meters.firstOrNull { it.id == selectedMeterId }
    val invoice: OperationInvoice? get() = invoices.firstOrNull { it.id == selectedInvoiceId }
    val ticket: OperationTicket? get() = tickets.firstOrNull { it.id == selectedTicketId }
    val renewal: RenewalProposal? get() = renewals[selectedLeaseId]
    val checkout: CheckoutProposal? get() = checkouts[selectedLeaseId]
    val settlement: SettlementSnapshot? get() = settlements[selectedLeaseId]
}

sealed interface OperationsAction {
    data class SelectLease(val id: String) : OperationsAction
    data class AddLease(val occupant: String, val property: String, val room: String, val date: String, val rent: Long, val linked: Boolean) : OperationsAction
    data class SendInvite(val address: String) : OperationsAction
    data class ClaimInvite(val code: String) : OperationsAction
    data class ProposeAgreement(val rent: Long, val deposit: Long, val term: String) : OperationsAction
    data class DecideAgreement(val version: Int, val accept: Boolean) : OperationsAction
    data class ConfirmHandover(val checklistComplete: Boolean) : OperationsAction
    data class SelectMeter(val id: String) : OperationsAction
    data class StoreReading(val value: Int, val replacedMeter: Boolean = false) : OperationsAction
    data class DraftInvoice(val period: String, val rent: Long, val service: Long, val utilities: Long) : OperationsAction
    data class SelectInvoice(val id: String) : OperationsAction
    data object IssueInvoice : OperationsAction
    data object ReportTransfer : OperationsAction
    data object RejectTransferReport : OperationsAction
    data class RecordPayment(val invoiceId: String, val submissionId: String, val expectedReceived: Long, val amount: Long, val method: OperationPaymentMethod) : OperationsAction
    data class ReversePayment(val paymentId: String) : OperationsAction
    data class RecordDeposit(val leaseId: String, val submissionId: String, val expectedBalance: Long, val amount: Long) : OperationsAction
    data class SelectTicket(val id: String) : OperationsAction
    data class CreateTicket(val title: String, val description: String, val leaseId: String, val attachmentUri: String? = null) : OperationsAction
    data class UpdateTicket(val status: TicketStatus) : OperationsAction
    data class ReplyToTicket(val text: String) : OperationsAction
    data class ProposeRenewal(val date: String, val rent: Long) : OperationsAction
    data class DecideRenewal(val accept: Boolean) : OperationsAction
    data class ProposeCheckout(val date: String, val note: String) : OperationsAction
    data object ScheduleCheckout : OperationsAction
    data class FinishOccupancy(val handoverComplete: Boolean) : OperationsAction
    data object PrepareSettlement : OperationsAction
    data object ConfirmSettlement : OperationsAction
    data object DismissFeedback : OperationsAction
}
