package vn.rentora.app.feature.operations

internal data class OperationsHostScope(
    val managedProperties: Set<String>,
    val financeProperties: Set<String>,
    val availableRooms: Set<ManagedRoomRef>,
) {
    fun canOpen(page: OperationsPage): Boolean =
        (if (page.requiresHostFinance) financeProperties else managedProperties).isNotEmpty()

    fun canSeeFinance(lease: OperationLease?): Boolean = financeProperties.containsProperty(lease?.managedRoomRef?.propertyId)
}

private fun Set<String>.containsProperty(id: String?): Boolean = id != null && id in this

private val OperationsPage.requiresHostFinance: Boolean
    get() = when (this) {
        OperationsPage.Utilities, OperationsPage.Meter, OperationsPage.Reading, OperationsPage.UtilityCycle,
        OperationsPage.Invoices, OperationsPage.InvoiceDetail, OperationsPage.PaymentRecord, OperationsPage.Deposit,
        OperationsPage.Settlement -> true
        else -> false
    }

internal fun OperationsUiState.projectForHost(scope: OperationsHostScope, page: OperationsPage): OperationsUiState {
    val allowedProperties = if (page.requiresHostFinance) scope.financeProperties else scope.managedProperties
    val visibleLeases = leases.filter { allowedProperties.containsProperty(it.managedRoomRef?.propertyId) }
    val leaseIds = visibleLeases.map(OperationLease::id).toSet()
    val financeIds = visibleLeases.filter(scope::canSeeFinance).map(OperationLease::id).toSet()
    val operatingIds = visibleLeases.filter { scope.managedProperties.containsProperty(it.managedRoomRef?.propertyId) }.map(OperationLease::id).toSet()
    val visibleMeters = meters.filter { it.leaseId in financeIds }
    val visibleInvoices = invoices.filter { it.leaseId in financeIds }
    val invoiceIds = visibleInvoices.map(OperationInvoice::id).toSet()
    val visiblePayments = payments.filter { it.invoiceId in invoiceIds }
    val paymentIds = visiblePayments.map(OperationPayment::id).toSet()
    val visibleTickets = tickets.filter { it.leaseId in operatingIds }
    return copy(
        leases = visibleLeases,
        agreements = agreements.filter { it.leaseId in leaseIds },
        leaseHolds = leaseHolds.filter { it.leaseId in operatingIds },
        meters = visibleMeters,
        invoices = visibleInvoices,
        payments = visiblePayments,
        paymentReversals = paymentReversals.filterKeys { it in paymentIds },
        deposits = deposits.filter { it.leaseId in financeIds },
        tickets = visibleTickets,
        selectedLeaseId = selectedLeaseId?.takeIf { it in leaseIds },
        selectedMeterId = selectedMeterId?.takeIf { id -> visibleMeters.any { it.id == id } },
        selectedInvoiceId = selectedInvoiceId?.takeIf { it in invoiceIds },
        selectedTicketId = selectedTicketId?.takeIf { id -> visibleTickets.any { it.id == id } },
        checkouts = checkouts.filterKeys { it in operatingIds },
        settlements = settlements.filterKeys { it in financeIds },
        settlementHistory = settlementHistory.filterKeys { it in financeIds },
        ledgerRevisions = ledgerRevisions.filterKeys { it in financeIds },
        invitations = invitations.filterKeys { it in operatingIds },
    )
}

internal fun OperationsHostScope.permits(action: OperationsAction, state: OperationsUiState): Boolean {
    fun propertyOf(leaseId: String?) = state.leases.firstOrNull { it.id == leaseId }?.managedRoomRef?.propertyId
    fun manages(leaseId: String?) = managedProperties.containsProperty(propertyOf(leaseId))
    fun finances(leaseId: String?) = financeProperties.containsProperty(propertyOf(leaseId))
    fun invoiceAllowed(id: String?) = finances(state.invoices.firstOrNull { it.id == id }?.leaseId)
    fun meterAllowed(id: String) = finances(state.meters.firstOrNull { it.id == id }?.leaseId)
    fun ticketAllowed(id: String) = manages(state.tickets.firstOrNull { it.id == id }?.leaseId)

    return when (action) {
        OperationsAction.DismissFeedback -> true
        is OperationsAction.SelectLease -> manages(action.id) || finances(action.id)
        is OperationsAction.SelectInvoice -> action.id == null || invoiceAllowed(action.id)
        is OperationsAction.SelectMeter -> meterAllowed(action.id)
        is OperationsAction.SelectTicket -> ticketAllowed(action.id)
        is OperationsAction.AddLease -> action.managedRoom?.let { it.propertyId in managedProperties && it in availableRooms } == true
        is OperationsAction.SendInvite -> manages(action.leaseId)
        is OperationsAction.StartLeaseHold -> manages(action.leaseId)
        is OperationsAction.ReleaseLeaseHold -> manages(action.leaseId)
        is OperationsAction.ProposeAgreement -> manages(state.selectedLeaseId)
        is OperationsAction.RecordExternalAcceptance -> manages(action.leaseId)
        is OperationsAction.RecordInitialMeters -> manages(action.leaseId)
        is OperationsAction.ConfirmHandover -> manages(action.leaseId)
        is OperationsAction.StoreReading -> meterAllowed(action.meter.id)
        is OperationsAction.DraftInvoice -> finances(action.leaseId ?: state.selectedLeaseId) &&
            (action.draftId == null || invoiceAllowed(action.draftId))
        is OperationsAction.IssueInvoice -> invoiceAllowed(action.invoice.id)
        is OperationsAction.RejectTransferReport -> invoiceAllowed(action.invoiceId)
        is OperationsAction.RecordPayment -> invoiceAllowed(action.invoiceId)
        is OperationsAction.ReversePayment -> invoiceAllowed(state.payments.firstOrNull { it.id == action.paymentId }?.invoiceId)
        is OperationsAction.RecordDeposit -> finances(action.leaseId)
        is OperationsAction.ReverseDeposit -> finances(action.leaseId)
        is OperationsAction.CreateTicket -> manages(action.leaseId)
        is OperationsAction.UpdateTicket -> ticketAllowed(action.ticketId)
        is OperationsAction.ReplyToTicket -> ticketAllowed(action.ticketId)
        is OperationsAction.ProposeRenewal -> manages(action.leaseId)
        is OperationsAction.RecordExternalRenewalAcceptance -> manages(action.leaseId)
        is OperationsAction.ProposeCheckout -> manages(action.leaseId)
        is OperationsAction.ScheduleCheckout -> manages(action.leaseId)
        is OperationsAction.FinishOccupancy -> manages(action.leaseId)
        is OperationsAction.PrepareSettlement -> finances(action.leaseId)
        is OperationsAction.RecordExternalSettlement -> finances(action.leaseId)
        is OperationsAction.ClaimInvite, is OperationsAction.DecideAgreement, is OperationsAction.DecideRenewal,
        is OperationsAction.ReportTransfer, is OperationsAction.AcknowledgeHandover, is OperationsAction.AcknowledgeCheckout,
        is OperationsAction.ConfirmSettlement -> false
    }
}
