package vn.rentora.app.feature.operations

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UtilityInvoiceReducerTest {
    @Test
    fun multipleReadingsAccumulateFromTheCycleStartAndZeroWaterCounts() {
        val first = fixture().read(MeterKind.Electricity, 120)
        val second = first.read(MeterKind.Electricity, 140)
        assertNull(second.meteredInvoiceSnapshot(second.agreements.single()))
        val ready = second.read(MeterKind.Water, 45)
        val snapshot = ready.meteredInvoiceSnapshot(ready.agreements.single())!!

        assertEquals(listOf(40L, 0L), snapshot.charges.map(MeterChargeLine::quantity))
        assertEquals(152_000L, snapshot.total)
        assertTrue(ready.meters.all(OperationMeter::recordedInCycle))
        assertEquals(100, ready.meters.first().start)
        val drafted = ready.apply(ready.draftAction())
        assertEquals(snapshot, drafted.invoice?.meteredSnapshot)
        assertEquals(ready.meters, drafted.meters)
    }

    @Test
    fun replacedMeterUsageStaysInTheSameInvoice() {
        val before = fixture().read(MeterKind.Electricity, 140).read(MeterKind.Water, 45)
        val reset = before.read(MeterKind.Electricity, 5, replace = true)
        assertNotEquals(before.meters.first().id, reset.meters.first().id)
        assertFalse(reset.meters.first().recordedInCycle)
        assertNull(reset.meteredInvoiceSnapshot(reset.agreements.single()))

        val ready = reset.read(MeterKind.Electricity, 8)
        val invoice = ready.apply(ready.draftAction()).invoice!!
        assertEquals(listOf(40L, 3L, 0L), invoice.meteredSnapshot?.charges?.map(MeterChargeLine::quantity))
        assertEquals(163_400L, invoice.utilities)
    }

    @Test
    fun draftRetryIsIdempotentAndCannotOpenAnotherMeteredPeriod() {
        val ready = fixture().read(MeterKind.Electricity, 120).read(MeterKind.Water, 45)
        val action = ready.draftAction()
        val draft = ready.apply(action)
        val replay = draft.apply(action)
        val anotherPeriod = draft.apply(action.copy(period = "02/2027"))

        assertEquals(OperationFeedback.Saved, replay.feedback)
        assertEquals(draft.invoices, replay.invoices)
        assertEquals(OperationFeedback.BillingPeriodConflict, anotherPeriod.feedback)
        assertEquals(draft.invoices, anotherPeriod.invoices)
    }

    @Test
    fun issuanceRejectsStaleDraftThenFreezesLinesAndAdvancesOnlyItsMeters() {
        val ready = fixture().read(MeterKind.Electricity, 120).read(MeterKind.Water, 45)
        val draft = ready.apply(ready.draftAction())
        val newer = draft.read(MeterKind.Electricity, 140)
        val stale = newer.apply(OperationsAction.IssueInvoice(draft.invoice!!))
        assertEquals(OperationFeedback.StaleMeteredInvoice, stale.feedback)
        assertEquals(newer.meters, stale.meters)
        assertEquals(InvoiceStatus.Draft, stale.invoice?.status)

        val updated = newer.apply(newer.draftAction(draft.invoice?.id))
        val issued = updated.apply(OperationsAction.IssueInvoice(updated.invoice!!))
        assertEquals(InvoiceStatus.Issued, issued.invoice?.status)
        assertEquals(updated.invoice?.meteredSnapshot, issued.invoice?.meteredSnapshot)
        assertEquals(listOf(140, 45), issued.meters.map(OperationMeter::start))
        assertFalse(issued.meters.any(OperationMeter::recordedInCycle))
        val next = issued.read(MeterKind.Electricity, 150).read(MeterKind.Water, 45)
        assertEquals(listOf(10L, 0L), next.meteredInvoiceSnapshot(next.agreements.single())?.charges?.map(MeterChargeLine::quantity))
        assertEquals(OperationFeedback.BillingPeriodConflict, next.apply(next.draftAction()).feedback)
        assertEquals(issued.invoice?.meteredSnapshot, next.invoice?.meteredSnapshot)
    }

    @Test
    fun billingUsesTheTermAtThePeriodAndRejectsAnUnsplitMidMonthChange() {
        val initial = fixture()
        val previous = initial.agreements.single().copy(period = term(2027, 1, 1, 2027, 2, 1))
        val renewal = previous.copy(version = 2, rent = 5_000_000, period = term(2027, 2, 1, 2027, 4, 1))
        val pending = renewal.copy(version = 3, status = AgreementStatus.Proposed, period = term(2027, 1, 5, 2027, 3, 1))
        val lease = initial.leases.single().copy(currentAgreementVersion = renewal.version)
        val state = initial.copy(agreements = listOf(previous, renewal, pending), leases = listOf(lease))

        assertEquals(previous, state.billingAgreement(lease, "01/2027".billingPeriodOrNull()!!))
        assertEquals(renewal, state.billingAgreement(lease, "02/2027".billingPeriodOrNull()!!))
        val midMonth = state.copy(agreements = listOf(previous.copy(period = term(2027, 1, 1, 2027, 1, 15)), renewal.copy(period = term(2027, 1, 15, 2027, 4, 1))))
        assertNull(midMonth.billingAgreement(lease, "01/2027".billingPeriodOrNull()!!))
    }

    private fun OperationsUiState.read(kind: MeterKind, value: Int, replace: Boolean = false): OperationsUiState {
        val current = meters.single { it.kind == kind }
        return apply(OperationsAction.SelectMeter(current.id)).apply(OperationsAction.StoreReading(current, value, replace))
    }

    private fun OperationsUiState.draftAction(draftId: String? = null): OperationsAction.DraftInvoice {
        val agreement = agreements.single()
        val snapshot = meteredInvoiceSnapshot(agreement)!!
        return OperationsAction.DraftInvoice("01/2027", agreement.rent, 150_000, snapshot.total, agreement.leaseId, draftId, snapshot)
    }

    private fun OperationsUiState.apply(action: OperationsAction): OperationsUiState = reduceOperations(this, action, host = true)

    private fun fixture() = OperationsUiState(
        leases = listOf(OperationLease(LeaseId, "Người thuê mẫu", "Nhà mẫu", "P.101", "01/01/2027", 4_200_000, LeaseStatus.Active, currentAgreementVersion = 1)),
        agreements = listOf(OperationAgreement(LeaseId, 1, 4_200_000, 0, "", AgreementStatus.Accepted, period = term(2027, 1, 1, 2027, 4, 1))),
        meters = listOf(OperationMeter("electricity", LeaseId, "P.101", MeterKind.Electricity, 100, 100), OperationMeter("water", LeaseId, "P.101", MeterKind.Water, 45, 45)),
        selectedLeaseId = LeaseId,
    )

    private fun term(startYear: Int, startMonth: Int, startDay: Int, endYear: Int, endMonth: Int, endDay: Int) =
        LeaseTerm(LocalDate.of(startYear, startMonth, startDay), LocalDate.of(endYear, endMonth, endDay))

    private companion object {
        const val LeaseId = "utility-lease"
    }
}
