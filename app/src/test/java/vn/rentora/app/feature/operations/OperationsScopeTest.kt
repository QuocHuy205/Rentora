package vn.rentora.app.feature.operations

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OperationsScopeTest {
    @Test
    fun renterCannotReadOrTargetAnotherLeaseWithTheSameRoomLabel() {
        val initial = fixture()
        val renter = initial.visibleTo(host = false)

        assertEquals(listOf(ParticipantLeaseId), renter.leases.map(OperationLease::id))
        assertEquals(listOf("own-invoice"), renter.invoices.map(OperationInvoice::id))
        assertEquals(listOf("own-ticket"), renter.tickets.map(OperationTicket::id))

        val anotherInvoice = reduceOperations(initial, OperationsAction.SelectInvoice("other-invoice"), host = false)
        assertNull(anotherInvoice.selectedInvoiceId)
        val anotherTicket = reduceOperations(initial, OperationsAction.SelectTicket("other-ticket"), host = false)
        assertNull(anotherTicket.selectedTicketId)
        val attempt = reduceOperations(initial, OperationsAction.CreateTicket("Title", "Details", OtherLease), host = false)
        assertEquals(OperationFeedback.AccessDenied, attempt.feedback)
        assertEquals(initial.tickets, attempt.tickets)
    }

    @Test
    fun sameRoomAndPeriodAcrossLeasesKeepSeparateInvoices() {
        val initial = fixture().copy(selectedLeaseId = OtherLease)
        val action = OperationsAction.DraftInvoice("01/2027", 100, 25, 15)
        val first = reduceOperations(initial, action, host = true)
        val second = reduceOperations(first.copy(selectedLeaseId = ParticipantLeaseId), action, host = true)

        assertEquals(OperationFeedback.Saved, second.feedback)
        assertEquals(
            setOf(OtherLease, ParticipantLeaseId),
            second.invoices.filter { it.period == action.period }.map(OperationInvoice::leaseId).toSet(),
        )
    }

    @Test
    fun paymentsAndDepositsApplyTheSameSubmissionOnce() {
        val initial = fixture()
        val payment = OperationsAction.RecordPayment("own-invoice", "payment", 0, 30, OperationPaymentMethod.Cash)
        val paid = reduceOperations(initial, payment, host = true)
        val replayed = reduceOperations(paid, payment, host = true)
        assertEquals(30L, replayed.invoice?.received)
        assertEquals(1, replayed.payments.size)

        val stale = reduceOperations(replayed, payment.copy(submissionId = "stale"), host = true)
        assertEquals(OperationFeedback.Conflict, stale.feedback)
        assertEquals(replayed.payments, stale.payments)

        val refund = OperationsAction.RecordDeposit(ParticipantLeaseId, "refund", 50, -40)
        val refunded = reduceOperations(replayed, refund, host = true)
        val refundReplay = reduceOperations(refunded, refund, host = true)
        assertEquals(10L, refundReplay.deposits.filter { it.leaseId == ParticipantLeaseId }.sumOf(DepositEntry::amount))
        assertEquals(1, refundReplay.deposits.count { it.id == refund.submissionId })
        assertEquals(30L, refundReplay.invoice?.received)

        val overRefund = reduceOperations(refundReplay, refund.copy(submissionId = "over", expectedBalance = 10, amount = -11), host = true)
        assertEquals(OperationFeedback.Conflict, overRefund.feedback)
        assertEquals(refundReplay.deposits, overRefund.deposits)
    }

    @Test
    fun switchingLeasePreservesTheExistingProposalAndPreventsCrossLeaseCheckout() {
        val initial = fixture()
        val renewed = reduceOperations(initial, OperationsAction.ProposeRenewal(ParticipantLeaseId, 1, LocalDate.of(2027, 1, 15), 100), host = true)
        val proposed = reduceOperations(renewed, OperationsAction.ProposeCheckout(ParticipantLeaseId, "2026-12-31", ""), host = true)
        val scheduled = reduceOperations(proposed, OperationsAction.ScheduleCheckout(ParticipantLeaseId, 1), host = true)
        val other = reduceOperations(scheduled, OperationsAction.SelectLease(OtherLease), host = true)

        assertNull(other.renewal)
        assertNull(other.checkout)
        val finish = OperationsAction.FinishOccupancy(ParticipantLeaseId, 1, handoverComplete = true)
        val attemptedClose = reduceOperations(other, finish, host = true)
        assertEquals(LeaseStatus.Active, attemptedClose.lease?.status)

        val switchedBack = reduceOperations(attemptedClose, OperationsAction.SelectLease(ParticipantLeaseId), host = true)
        assertEquals(AgreementStatus.Proposed, switchedBack.renewal?.status)
        assertEquals(CheckoutStatus.Scheduled, switchedBack.checkout?.status)
        val acknowledged = reduceOperations(switchedBack, OperationsAction.AcknowledgeCheckout(ParticipantLeaseId, 1), host = false)
        assertEquals(LeaseStatus.Ended, reduceOperations(acknowledged, finish, host = true).lease?.status)
    }

    @Test
    fun settlementSnapshotRejectsSameTotalAfterReceiptAndReversal() {
        val closed = fixture(LeaseStatus.Ended)
        val prepare = OperationsAction.PrepareSettlement(ParticipantLeaseId)
        val prepared = reduceOperations(closed, prepare, host = true)
        assertEquals(100L, prepared.settlement?.due)
        assertEquals(50L, prepared.settlement?.refundableDeposit)

        val payment = OperationsAction.RecordPayment("own-invoice", "receipt", 0, 30, OperationPaymentMethod.BankTransfer)
        val paid = reduceOperations(prepared, payment, host = true)
        val reversed = reduceOperations(paid, OperationsAction.ReversePayment("receipt"), host = true)
        assertEquals(100L, reversed.invoice?.outstanding)
        val originalConfirmation = OperationsAction.ConfirmSettlement(ParticipantLeaseId, prepared.settlement!!)
        val staleConfirmation = reduceOperations(reversed, originalConfirmation, host = false)
        assertEquals(OperationFeedback.Conflict, staleConfirmation.feedback)
        assertFalse(staleConfirmation.settlement?.confirmed ?: true)

        val refreshed = reduceOperations(staleConfirmation, prepare, host = true)
        val freshConfirmation = OperationsAction.ConfirmSettlement(ParticipantLeaseId, refreshed.settlement!!)
        assertEquals(true, reduceOperations(refreshed, freshConfirmation, host = false).settlement?.confirmed)
    }

    private fun fixture(participantStatus: LeaseStatus = LeaseStatus.Active) = OperationsUiState(
        leases = listOf(
            OperationLease(ParticipantLeaseId, "Tenant", "House A", RoomLabel, "01/01/2026", 100, participantStatus,
                currentAgreementVersion = 1, renterAccountId = mockInviteRecipient().accountId),
            OperationLease(OtherLease, "Other tenant", "House B", RoomLabel, "01/01/2026", 200, LeaseStatus.Active),
        ),
        agreements = listOf(OperationAgreement(ParticipantLeaseId, 1, 100, 50, "", AgreementStatus.Accepted, period = Period)),
        leaseHolds = listOf(OperationLeaseHold("own-hold", ParticipantLeaseId, Instant.EPOCH, LeaseHoldStatus.Confirmed, agreementVersion = 1, period = Period)),
        invoices = listOf(
            OperationInvoice("own-invoice", ParticipantLeaseId, RoomLabel, "12/2026", 100, 0, 0, InvoiceStatus.Issued),
            OperationInvoice("other-invoice", OtherLease, RoomLabel, "12/2026", 200, 0, 0, InvoiceStatus.Issued),
        ),
        deposits = listOf(
            DepositEntry("own-deposit", ParticipantLeaseId, RoomLabel, 50),
            DepositEntry("other-deposit", OtherLease, RoomLabel, 500),
        ),
        tickets = listOf(
            OperationTicket("own-ticket", ParticipantLeaseId, "Own ticket", "", RoomLabel, TicketStatus.Submitted),
            OperationTicket("other-ticket", OtherLease, "Other ticket", "", RoomLabel, TicketStatus.Submitted),
        ),
        selectedLeaseId = ParticipantLeaseId,
        selectedInvoiceId = "own-invoice",
    )

    private companion object {
        const val OtherLease = "lease-other"
        const val RoomLabel = "P.301"
        val Period = LeaseTerm(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))
    }
}
