package vn.rentora.app.feature.operations

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutReducerTest {
    @Test
    fun linkedMoveOutRequiresScopedAcknowledgementOnTheScheduledVersion() {
        val initial = fixture()
        val proposed = apply(initial, propose, host = false)
        val changed = apply(proposed, propose.copy(date = "2027-01-29", expectedVersion = 1))
        assertEquals(OperationFeedback.Conflict, apply(changed, OperationsAction.ScheduleCheckout(ParticipantLeaseId, 1)).feedback)
        val scheduled = apply(changed, OperationsAction.ScheduleCheckout(ParticipantLeaseId, 2))
        val acknowledge = OperationsAction.AcknowledgeCheckout(ParticipantLeaseId, 2)
        val finish = OperationsAction.FinishOccupancy(ParticipantLeaseId, 2, handoverComplete = true)

        assertEquals(OperationFeedback.AccessDenied, apply(scheduled, acknowledge).feedback)
        val outsider = MockInviteRecipient("another-account", "outsider@example.invalid")
        assertEquals(OperationFeedback.AccessDenied, reduceOperations(scheduled, acknowledge, host = false, renter = outsider).feedback)
        assertEquals(OperationFeedback.Conflict, apply(scheduled, acknowledge.copy(expectedVersion = 1), host = false).feedback)
        assertEquals(OperationFeedback.Conflict, apply(scheduled, finish.copy(externalEvidence = "Ghi thay người thuê")).feedback)

        val acknowledged = apply(scheduled, acknowledge, host = false)
        assertEquals(Now, acknowledged.checkout?.renterAcknowledgedAt)
        assertEquals(LeaseStatus.Active, acknowledged.lease?.status)
        assertEquals(LeaseHoldStatus.Confirmed, acknowledged.leaseHold?.status)
        assertEquals(OperationFeedback.Conflict, apply(acknowledged, finish.copy(handoverComplete = false)).feedback)
        assertEquals(OperationFeedback.AccessDenied, apply(acknowledged, finish, host = false).feedback)
        assertEquals(OperationFeedback.Conflict, apply(acknowledged, finish.copy(expectedVersion = 1)).feedback)

        val closed = apply(acknowledged, finish)
        assertEquals(LeaseStatus.Ended, closed.lease?.status)
        assertEquals(LeaseHoldStatus.Released, closed.leaseHold?.status)
        assertEquals(Now, closed.checkout?.finishedAt)
        assertEquals(closed, apply(closed, finish))
        assertEquals(initial.invoices, closed.invoices)
        assertEquals(initial.deposits, closed.deposits)
    }

    @Test
    fun externalMoveOutRequiresEvidenceSeparateFromTheSchedulingNote() {
        val proposed = apply(fixture(linked = false), propose.copy(note = "Lịch người thuê báo"))
        val scheduled = apply(proposed, OperationsAction.ScheduleCheckout(ParticipantLeaseId, 1))
        val finish = OperationsAction.FinishOccupancy(ParticipantLeaseId, 1, handoverComplete = true)

        assertEquals(OperationFeedback.Invalid, apply(scheduled, finish).feedback)
        assertEquals(OperationFeedback.Invalid, apply(scheduled, finish.copy(externalEvidence = "x".repeat(161))).feedback)
        assertEquals(OperationFeedback.AccessDenied, apply(scheduled, OperationsAction.AcknowledgeCheckout(ParticipantLeaseId, 1), host = false).feedback)
        val closed = apply(scheduled, finish.copy(externalEvidence = "  Đã ký biên bản giao chìa khóa  "))
        assertEquals(LeaseStatus.Ended, closed.lease?.status)
        assertEquals("Lịch người thuê báo", closed.checkout?.note)
        assertEquals("Đã ký biên bản giao chìa khóa", closed.checkout?.externalEvidence)
        assertNull(closed.checkout?.renterAcknowledgedAt)
    }

    @Test
    fun linkedSettlementRejectsHostAndStaleSnapshotsAndPreservesPreviouslyConfirmedVersion() {
        val prepared = apply(fixture(status = LeaseStatus.Ended), prepare)
        val offered = prepared.settlement!!
        val confirm = OperationsAction.ConfirmSettlement(ParticipantLeaseId, offered)

        assertEquals(OperationFeedback.AccessDenied, apply(prepared, confirm).feedback)
        assertEquals(OperationFeedback.AccessDenied, apply(prepared, OperationsAction.RecordExternalSettlement(ParticipantLeaseId, offered, "Không có quyền")).feedback)
        assertEquals(OperationFeedback.Conflict, apply(prepared, confirm.copy(expected = offered.copy(due = 1L)), host = false).feedback)
        val confirmed = apply(prepared, confirm, host = false)
        val original = confirmed.settlement!!
        assertTrue(original.confirmed)
        assertEquals(confirmed, apply(confirmed, confirm, host = false))

        val paid = apply(confirmed, OperationsAction.RecordPayment("invoice", "receipt", 0, 25, OperationPaymentMethod.Cash))
        val reoffered = apply(paid, prepare)
        assertEquals(2, reoffered.settlement?.version)
        assertEquals(75L, reoffered.settlement?.due)
        assertEquals(50L, reoffered.settlement?.refundableDeposit)
        assertEquals(listOf(original), reoffered.settlementHistory[ParticipantLeaseId])
        assertEquals(OperationFeedback.Conflict, apply(reoffered, confirm, host = false).feedback)
        assertFalse(reoffered.settlement!!.confirmed)
    }

    @Test
    fun externalSettlementRequiresHostEvidenceAndKeepsSeparateLedgers() {
        val prepared = apply(fixture(linked = false, status = LeaseStatus.Ended), prepare)
        val offered = prepared.settlement!!
        val record = OperationsAction.RecordExternalSettlement(ParticipantLeaseId, offered, "")

        assertEquals(OperationFeedback.AccessDenied, apply(prepared, record, host = false).feedback)
        assertEquals(OperationFeedback.Invalid, apply(prepared, record).feedback)
        val confirmed = apply(prepared, record.copy(evidence = " Đã ký biên bản đối soát "))
        assertTrue(confirmed.settlement!!.confirmed)
        assertEquals("Đã ký biên bản đối soát", confirmed.settlement?.externalEvidence)
        assertEquals(prepared.invoices, confirmed.invoices)
        assertEquals(prepared.deposits, confirmed.deposits)
        assertEquals(prepared.ledgerRevisions, confirmed.ledgerRevisions)
        assertTrue(confirmed.visibleTo(host = false).settlements.isEmpty())
    }

    @Test
    fun settlementPublishRejectsAmountsThatDifferFromThePreview() {
        val fixture = fixture(status = LeaseStatus.Ended)
        val draft = fixture.invoices.single().copy(id = "draft", rent = 200, status = InvoiceStatus.Draft)
        val initial = fixture.copy(invoices = fixture.invoices + draft)
        val preview = initial.previewSettlement(ParticipantLeaseId)
        assertEquals(100L, preview.due)
        assertEquals(50L, preview.refundableDeposit)

        val paid = apply(initial, OperationsAction.RecordPayment("invoice", "receipt", 0, 25, OperationPaymentMethod.Cash))
        val outdatedPublish = apply(paid, prepare.copy(expected = preview))
        assertEquals(OperationFeedback.Conflict, outdatedPublish.feedback)
        assertNull(outdatedPublish.settlement)

        val current = paid.previewSettlement(ParticipantLeaseId)
        val action = prepare.copy(expected = current)
        val published = apply(paid, action)
        assertEquals(75L, current.due)
        assertEquals(50L, current.refundableDeposit)
        assertEquals(current, published.settlement)
        assertEquals(published, apply(published, action))
    }

    private fun fixture(linked: Boolean = true, status: LeaseStatus = LeaseStatus.Active) = OperationsUiState(
        leases = listOf(OperationLease(
            ParticipantLeaseId, "Người thuê mẫu", "Nhà trọ mẫu", "P.301", "01/01/2027", 100L, status, linked,
            plannedStartOn = LocalDate.of(2027, 1, 1), renterAccountId = mockInviteRecipient().accountId.takeIf { linked },
        )),
        leaseHolds = listOf(OperationLeaseHold("hold", ParticipantLeaseId, Now, LeaseHoldStatus.Confirmed)),
        invoices = listOf(OperationInvoice("invoice", ParticipantLeaseId, "P.301", "01/2027", 100L, 0L, 0L, InvoiceStatus.Issued)),
        deposits = listOf(DepositEntry("deposit", ParticipantLeaseId, "P.301", 50L)),
        selectedLeaseId = ParticipantLeaseId,
        selectedInvoiceId = "invoice",
    )

    private fun apply(state: OperationsUiState, action: OperationsAction, host: Boolean = true) =
        reduceOperations(state, action, host, Now)

    private companion object {
        val Now = Instant.parse("2027-01-30T03:00:00Z")
        val propose = OperationsAction.ProposeCheckout(ParticipantLeaseId, "2027-01-30", "")
        val prepare = OperationsAction.PrepareSettlement(ParticipantLeaseId)
    }
}
