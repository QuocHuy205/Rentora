package vn.rentora.app.feature.operations

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.rentora.app.feature.management.bindManualLeaseRoom
import vn.rentora.app.feature.management.managementRepository
import vn.rentora.app.feature.management.operationsHostScope

class HostOperationsScopeTest {
    private val now = Instant.parse("2026-12-10T00:00:00Z")
    private val partialManagement = managementRepository(enableOperations = true, scenario = "management-partial-operations").snapshot()
    private val partial = partialManagement.operationsHostScope()

    @Test
    fun splitGrantsProjectDifferentResourcesAndRemoveStaleSelections() {
        val source = createOperationsState(now).copy(selectedTicketId = "ticket-302")
        val operations = source.projectForHost(partial, OperationsPage.Leases)
        assertEquals(setOf("lease-102-invite"), operations.leases.map(OperationLease::id).toSet())
        assertTrue(operations.tickets.isEmpty())
        assertTrue(operations.invoices.isEmpty())
        assertNull(operations.lease)
        assertNull(operations.ticket)
        assertNull(operations.invoice)

        val finance = source.projectForHost(partial, OperationsPage.Invoices)
        assertEquals(setOf("lease-301", "lease-302", "lease-201"), finance.leases.map(OperationLease::id).toSet())
        assertEquals(setOf("inv-301-12", "inv-302-12", "inv-201-12"), finance.invoices.map(OperationInvoice::id).toSet())
        assertEquals("inv-302-12", finance.invoice?.id)
        assertTrue(finance.tickets.isEmpty())
        assertFalse(partial.canSeeFinance(operations.leases.single()))
    }

    @Test
    fun permissionCheckedForActualResourceAndAction() {
        val source = createOperationsState(now)
        val maintenance = OperationsAction.CreateTicket("Báo lỗi mẫu", "Mô tả mẫu", "lease-302")
        val deniedTicket = reduceOperations(source, maintenance, host = true, now = now, hostScope = partial)
        assertEquals(OperationFeedback.AccessDenied, deniedTicket.feedback)
        assertEquals(source.tickets, deniedTicket.tickets)

        val payment = OperationsAction.RecordPayment("inv-302-12", "receipt-fixture", 0, 100_000, OperationPaymentMethod.Cash)
        val deniedPayment = reduceOperations(source, payment, host = true, now = now, hostScope = partial.copy(financeProperties = emptySet()))
        assertEquals(OperationFeedback.AccessDenied, deniedPayment.feedback)
        assertEquals(source.invoices, deniedPayment.invoices)
        val allowedPayment = reduceOperations(source, payment, host = true, now = now, hostScope = partial)
        assertEquals(OperationFeedback.Saved, allowedPayment.feedback)
        assertEquals(100_000L, allowedPayment.invoice?.received)
    }

    @Test
    fun ownerRetainsExternalLeaseAndNewAuthorizedDraftKeepsItsRoomIdentity() {
        val source = createOperationsState(now)
        val ownerManagement = managementRepository(enableOperations = true).snapshot()
        val owner = ownerManagement.operationsHostScope()
        val visible = source.projectForHost(owner, OperationsPage.Leases)
        assertTrue(visible.leases.any { it.id == "lease-201" && !it.linked })

        val input = OperationsAction.AddLease(
            "Khách mẫu", "nhà trọ kim hoa", "p.204", LocalDate.of(2027, 1, 20), 4_200_000, linked = false,
        )
        val action = ownerManagement.bindManualLeaseRoom(input)
        assertEquals(ManagedRoomRef("kim-hoa", "P.204"), action.managedRoom)
        assertEquals("Nhà trọ Kim Hoa", action.property)
        assertEquals("P.204", action.room)
        assertNull(partialManagement.bindManualLeaseRoom(action).managedRoom)
        assertNull(ownerManagement.bindManualLeaseRoom(input.copy(room = "P.302")).managedRoom)
        assertEquals(OperationFeedback.AccessDenied, reduceOperations(source, input.copy(managedRoom = ManagedRoomRef("kim-hoa", "unknown-room")), true, now, hostScope = owner).feedback)
        assertEquals(OperationFeedback.AccessDenied, reduceOperations(source, action, true, now, hostScope = partial).feedback)
        assertEquals(OperationFeedback.AccessDenied, reduceOperations(source, action.copy(managedRoom = null), true, now, hostScope = owner).feedback)
        val allowed = reduceOperations(source, action, true, now, hostScope = owner)
        assertEquals(OperationFeedback.Saved, allowed.feedback)
        assertEquals(action.managedRoom, allowed.projectForHost(owner, OperationsPage.LeaseDetail).lease?.managedRoomRef)
        assertNull(allowed.projectForHost(partial, OperationsPage.LeaseDetail).lease)
    }

    @Test
    fun archivedPropertyCannotRevealPreviouslySelectedFinancialResource() {
        val owner = managementRepository(enableOperations = true).snapshot()
        val archived = owner.copy(houses = owner.houses.map { if (it.id == "kim-hoa") it.copy(archived = true) else it })
        val before = createOperationsState(now)
        val after = before.projectForHost(archived.operationsHostScope(), OperationsPage.InvoiceDetail)
        assertEquals(setOf("lease-102-invite"), after.leases.map(OperationLease::id).toSet())
        assertTrue(after.invoices.isEmpty())
        assertTrue(after.deposits.isEmpty())
        assertNull(after.lease)
        assertNull(after.invoice)
    }
}
