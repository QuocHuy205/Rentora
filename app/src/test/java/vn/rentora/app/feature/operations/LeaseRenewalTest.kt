package vn.rentora.app.feature.operations

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeaseRenewalTest {
    @Test
    fun acceptingNewVersionExtendsSameAllocationWithoutChangingOldTermsOrInvoices() {
        val original = fixture()
        val offered = apply(original, offer)
        assertEquals(AgreementStatus.Proposed, offered.renewal?.status)
        assertEquals(1, offered.renewal?.renewsVersion)
        assertEquals(1, offered.currentAgreement?.version)
        assertEquals(original.leaseHolds, offered.leaseHolds)

        val accepted = apply(offered, OperationsAction.DecideRenewal(ParticipantLeaseId, 2, true), host = false)
        assertEquals(OperationFeedback.Saved, accepted.feedback)
        assertEquals(original.lease?.id, accepted.lease?.id)
        assertEquals(2, accepted.currentAgreement?.version)
        assertEquals(AgreementStatus.Accepted, accepted.renewal?.status)
        assertEquals(4_500_000L, accepted.currentAgreement?.rent)
        assertEquals(LeaseTerm(date("2027-07-01"), date("2028-01-01")), accepted.currentAgreement?.period)
        assertEquals(LeaseTerm(date("2027-01-01"), date("2028-01-01")), accepted.leaseHold?.period)
        assertEquals(original.leaseHold?.id, accepted.leaseHold?.id)
        assertEquals(original.agreements.single(), accepted.agreements.first())
        assertEquals(original.invoices, accepted.invoices)
    }

    @Test
    fun staleVersionsAndUnscopedUserCannotAcceptAndDecliningDoesNotExtendLease() {
        val original = fixture()
        assertEquals(OperationFeedback.Conflict, apply(original, offer.copy(currentVersion = 0)).feedback)
        assertEquals(OperationFeedback.Invalid, apply(original, offer.copy(lastDay = initialPeriod.lastDay)).feedback)
        val offered = apply(original, offer)
        val decision = OperationsAction.DecideRenewal(ParticipantLeaseId, 2, true)
        assertEquals(OperationFeedback.AccessDenied, apply(offered, decision).feedback)
        assertEquals(OperationFeedback.AccessDenied, apply(offered, decision.copy(leaseId = "other"), host = false).feedback)
        assertEquals(OperationFeedback.Conflict, apply(offered, decision.copy(version = 1), host = false).feedback)

        val declined = apply(offered, decision.copy(accept = false), host = false)
        assertEquals(AgreementStatus.Declined, declined.renewal?.status)
        assertEquals(original.currentAgreement, declined.currentAgreement)
        assertEquals(original.leaseHolds, declined.leaseHolds)
        assertEquals(OperationFeedback.Conflict, apply(declined, decision, host = false).feedback)
        assertEquals(3, apply(declined, offer).renewal?.version)
    }

    @Test
    fun adjacentAllocationIsAllowedButAConcurrentOverlapLeavesTheWholeDraftUnchanged() {
        val original = fixture()
        val nextLease = original.lease!!.copy(id = "next", status = LeaseStatus.AwaitingHandover, renterAccountId = null)
        val nextAllocation = OperationLeaseHold(
            "future", nextLease.id, Instant.EPOCH, LeaseHoldStatus.Confirmed,
            period = LeaseTerm(date("2028-01-01"), date("2028-07-01")),
        )
        val adjacent = original.copy(leases = original.leases + nextLease, leaseHolds = original.leaseHolds + nextAllocation)
        val offered = apply(adjacent, offer)
        val accept = OperationsAction.DecideRenewal(ParticipantLeaseId, 2, true)
        assertEquals(OperationFeedback.Saved, apply(offered, accept, host = false).feedback)

        val overlaps = nextAllocation.copy(period = LeaseTerm(date("2027-11-01"), date("2028-07-01")))
        val changed = offered.copy(leaseHolds = original.leaseHolds + overlaps)
        val blocked = apply(changed, accept, host = false)
        assertEquals(OperationFeedback.RenewalScheduleConflict, blocked.feedback)
        assertEquals(changed.agreements, blocked.agreements)
        assertEquals(changed.leaseHolds, blocked.leaseHolds)
        assertEquals(original.currentAgreement, blocked.currentAgreement)
        val unknownPeriod = adjacent.copy(leaseHolds = original.leaseHolds + nextAllocation.copy(period = null))
        assertEquals(OperationFeedback.RenewalScheduleConflict, apply(unknownPeriod, offer).feedback)
    }

    @Test
    fun externalAcceptanceRequiresHostEvidence() {
        val external = apply(fixture(linked = false), offer)
        val decision = OperationsAction.RecordExternalRenewalAcceptance(ParticipantLeaseId, 2, "  Đã đồng ý trực tiếp  ")
        assertEquals(OperationFeedback.AccessDenied, apply(external, decision, host = false).feedback)
        assertEquals(OperationFeedback.Invalid, apply(external, decision.copy(note = " ")).feedback)
        val accepted = apply(external, decision)
        assertEquals(AgreementStatus.Accepted, accepted.renewal?.status)
        assertEquals("Đã đồng ý trực tiếp", accepted.renewal?.externalAcceptanceNote)
        assertNull(accepted.agreements.first().externalAcceptanceNote)
        val linked = apply(fixture(), offer)
        assertEquals(OperationFeedback.AccessDenied, apply(linked, decision).feedback)
    }

    private fun fixture(linked: Boolean = true) = OperationsUiState(
        leases = listOf(OperationLease(
            ParticipantLeaseId, "Nguyễn Minh Anh", "Nhà mẫu", "P.301", "01/01/2027", 4_200_000, LeaseStatus.Active, linked,
            plannedStartOn = initialPeriod.startsOn, currentAgreementVersion = 1,
            renterAccountId = mockInviteRecipient().accountId.takeIf { linked },
        )),
        agreements = listOf(OperationAgreement(
            ParticipantLeaseId, 1, 4_200_000, 4_200_000, "Gửi xe tầng một", AgreementStatus.Accepted, period = initialPeriod,
        )),
        leaseHolds = listOf(OperationLeaseHold(
            "hold-301", ParticipantLeaseId, Instant.EPOCH, LeaseHoldStatus.Confirmed, agreementVersion = 1, period = initialPeriod,
        )),
        invoices = listOf(OperationInvoice("inv-301", ParticipantLeaseId, "P.301", "01/2027", 4_200_000, 0, 0, InvoiceStatus.Issued)),
        selectedLeaseId = ParticipantLeaseId,
    )

    private fun apply(state: OperationsUiState, action: OperationsAction, host: Boolean = true) = reduceOperations(state, action, host)
    private fun date(value: String) = LocalDate.parse(value)

    private val initialPeriod = LeaseTerm(date("2027-01-01"), date("2027-07-01"))
    private val offer = OperationsAction.ProposeRenewal(ParticipantLeaseId, 1, date("2027-12-31"), 4_500_000)
}
