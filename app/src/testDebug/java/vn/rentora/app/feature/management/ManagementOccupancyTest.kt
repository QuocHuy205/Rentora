package vn.rentora.app.feature.management

import java.time.Instant
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.rentora.app.feature.operations.LeaseStatus
import vn.rentora.app.feature.operations.ManagedRoomRef
import vn.rentora.app.feature.operations.OperationsAction
import vn.rentora.app.feature.operations.ParticipantLeaseId
import vn.rentora.app.feature.operations.createOperationsState
import vn.rentora.app.feature.operations.reduceOperations
import vn.rentora.app.feature.operations.sameRoomAs

class ManagementOccupancyTest {
    @Test
    fun checkoutUpdatesTheRoomAndKpiAndImmediatelyAllowsAnotherLease() = runBlocking {
        val leases = MutableStateFlow(createOperationsState(Now))
        val repository = managementRepository(enableOperations = true, leaseState = leases)
        assertFalse(repository.snapshot().canCreateLeaseFor(KimHoa, Studio, Rent, 2))

        val selected = leases.value.copy(selectedLeaseId = ParticipantLeaseId)
        val active = selected.copy(leases = selected.leases.map { lease ->
            if (lease.id == ParticipantLeaseId) lease.copy(status = LeaseStatus.Active) else lease
        })
        leases.value = active
        val before = repository.snapshot()
        assertEquals(ManagementRoomStatus.Occupied, before.studio.status)
        assertFalse(before.canCreateLeaseFor(KimHoa, Studio, Rent, 2))
        val afterEmitted = async(start = CoroutineStart.UNDISPATCHED) {
            repository.state.first { it.studio.status == ManagementRoomStatus.Available }
        }

        val proposed = reduceOperations(active, OperationsAction.ProposeCheckout(ParticipantLeaseId, "2027-01-30", ""), host = false, now = Now)
        val scheduled = reduceOperations(proposed, OperationsAction.ScheduleCheckout(ParticipantLeaseId, 1), host = true, now = Now)
        val acknowledged = reduceOperations(scheduled, OperationsAction.AcknowledgeCheckout(ParticipantLeaseId, 1), host = false, now = Now)
        leases.value = reduceOperations(
            acknowledged, OperationsAction.FinishOccupancy(ParticipantLeaseId, 1, handoverComplete = true), host = true, now = Now,
        )

        val after = repository.snapshot()
        assertTrue(after.canCreateLeaseFor(KimHoa, Studio, Rent, 2))
        assertFalse(after.canCreateLeaseFor(KimHoa, Studio, Rent, 3))
        assertFalse(after.copy(hostAccess = false).canCreateLeaseFor(KimHoa, Studio, Rent, 2))
        assertEquals(before.rooms.count { it.status == ManagementRoomStatus.Occupied } - 1,
            after.rooms.count { it.status == ManagementRoomStatus.Occupied })
        assertEquals(after, withTimeout(5_000) { afterEmitted.await() })
        assertEquals(ManagementMessage.Saved, repository.apply(ManagementUiAction.ArchiveRoom(Studio, after.studio.version)).message)
        assertEquals(ManagementRoomStatus.Archived, repository.snapshot().studio.status)
    }

    @Test
    fun sameRoomCodeInAnotherHouseDoesNotShareOccupancy() = runBlocking {
        val leases = MutableStateFlow(createOperationsState(Now))
        val repository = managementRepository(leaseState = leases)
        val input = ManagementRoomInput(CauGiay, Studio, 3, ManagementRoomType.Studio, 28, 2, Rent, Rent, ManagementRoomStatus.Available)
        assertEquals(ManagementMessage.Saved, repository.apply(ManagementUiAction.SaveRoom(null, input)).message)
        val otherRoom = repository.snapshot().rooms.single { it.houseId == CauGiay && it.code == Studio }
        val ownLease = leases.value.leases.first { it.id == ParticipantLeaseId }.copy(status = LeaseStatus.Ended)
        val otherLease = ownLease.copy(id = "other-lease", status = LeaseStatus.Active, managedRoom = ManagedRoomRef(CauGiay, otherRoom.id))
        leases.value = leases.value.copy(leases = listOf(ownLease, otherLease))

        assertFalse(ownLease.sameRoomAs(otherLease))
        val result = repository.snapshot()
        assertTrue(result.canCreateLeaseFor(KimHoa, Studio, Rent, 2))
        assertFalse(result.canCreateLeaseFor(CauGiay, otherRoom.id, Rent, 2))
        assertEquals(ManagementRoomStatus.Occupied, result.rooms.single { it.id == otherRoom.id }.status)
    }

    @Test
    fun overrideStatusesAndUnknownRoomsArePreservedWhileReservationsBlockArchive() = runBlocking {
        val leases = MutableStateFlow(createOperationsState(Now))
        val repository = managementRepository(leaseState = leases)
        val room = repository.snapshot().rooms.single { it.id == "P.204" }
        assertEquals(ManagementMessage.Saved, repository.apply(ManagementUiAction.ArchiveRoom(room.id, room.version)).message)
        val fixture = leases.value.leases.first { it.id == ParticipantLeaseId }
        val initialCauGiayRoom = repository.snapshot().rooms.single { it.id == "P.202" }
        leases.value = leases.value.copy(leases = listOf(
            fixture.copy(id = "maintenance", status = LeaseStatus.Active, managedRoom = ManagedRoomRef(KimHoa, "P.101")),
            fixture.copy(id = "archived", status = LeaseStatus.Active, managedRoom = ManagedRoomRef(KimHoa, room.id)),
            fixture.copy(id = "unbound", room = "P.202", status = LeaseStatus.Ended, managedRoom = null),
            fixture.copy(id = "held", status = LeaseStatus.AwaitingHandover, managedRoom = ManagedRoomRef(CauGiay, "P.102")),
        ))

        val projected = repository.snapshot()
        assertEquals(ManagementRoomStatus.Maintenance, projected.rooms.single { it.id == "P.101" }.status)
        assertEquals(ManagementRoomStatus.Archived, projected.rooms.single { it.id == room.id }.status)
        assertEquals(initialCauGiayRoom, projected.rooms.single { it.id == initialCauGiayRoom.id })
        val held = projected.rooms.single { it.id == "P.102" }
        assertEquals(ManagementRoomStatus.Available, held.status)
        assertTrue(held.hasLeaseReservation)
        assertFalse(projected.canCreateLeaseFor(CauGiay, held.id, held.rent, 1))
        assertEquals(ManagementMessage.Occupied, repository.apply(ManagementUiAction.ArchiveRoom(held.id, held.version)).message)
    }

    private val ManagementUiState.studio get() = rooms.single { it.houseId == KimHoa && it.id == Studio }

    private companion object {
        const val KimHoa = "kim-hoa"
        const val CauGiay = "cau-giay"
        const val Studio = "P.301"
        const val Rent = 4_200_000L
        val Now: Instant = Instant.parse("2027-01-30T03:00:00Z")
    }
}
