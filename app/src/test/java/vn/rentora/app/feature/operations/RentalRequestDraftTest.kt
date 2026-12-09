package vn.rentora.app.feature.operations

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RentalRequestDraftTest {
    private val approved = ApprovedLeaseRequest(
        requestId = "RQ-fixture",
        applicantId = "tenant-fixture",
        applicantName = "Người thuê thử",
        propertyId = "house-fixture",
        propertyName = "Nhà thử",
        roomId = "room-fixture",
        roomLabel = "P.001",
        moveIn = LocalDate.of(2026, 12, 17),
        monthlyRent = 4_200_000,
    )

    @Test
    fun approvedRequestCreatesOneDraftWithoutHoldOrLedgerEntries() {
        val first = OperationsUiState().createDraftFromRequest(approved, host = true)
        val second = first.createDraftFromRequest(approved, host = true)

        assertEquals(OperationFeedback.Saved, second.feedback)
        assertEquals(first.lease?.id, second.lease?.id)
        assertEquals(LeaseStatus.Draft, second.leases.single().status)
        assertTrue(second.agreements.isEmpty())
        assertTrue(second.leaseHolds.isEmpty())
        assertTrue(second.invoices.isEmpty())
        assertTrue(second.deposits.isEmpty())
    }

    @Test
    fun occupiedRoomAndUnprivilegedActorCannotCreateDraft() {
        val occupied = OperationLease(
            id = "existing", occupant = "Người đang thuê", property = approved.propertyName,
            room = approved.roomLabel, since = "01/12/2026", rent = approved.monthlyRent, status = LeaseStatus.Active,
        )
        val state = OperationsUiState(leases = listOf(occupied))

        val denied = state.createDraftFromRequest(approved, host = false)
        assertEquals(OperationFeedback.AccessDenied, denied.feedback)
        assertEquals(listOf(occupied), denied.leases)

        val blocked = state.createDraftFromRequest(approved, host = true)
        assertEquals(OperationFeedback.Conflict, blocked.feedback)
        assertEquals(listOf(occupied), blocked.leases)
    }

    @Test
    fun holdingRechecksCurrentManagedRoomAvailabilityAndPreservesApplicantScope() {
        val mine = approved.copy(applicantId = "demo-account-minh", occupants = 2)
        val draft = OperationsUiState().createDraftFromRequest(mine, host = true)
        val id = draft.lease!!.id
        assertEquals(listOf(id), draft.visibleTo(host = false).leases.map(OperationLease::id))
        assertTrue(OperationsUiState().createDraftFromRequest(approved, host = true).visibleTo(host = false).leases.isEmpty())

        val blocked = reduceOperations(draft, OperationsAction.StartLeaseHold(id), host = true, canReserveRoom = { current ->
            assertEquals(mine, current)
            false
        })
        assertEquals(OperationFeedback.RoomUnavailable, blocked.feedback)
        assertEquals(LeaseStatus.Draft, blocked.lease?.status)
        assertTrue(blocked.leaseHolds.isEmpty())
    }
}
