package vn.rentora.app.feature.operations

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaintenanceReducerTest {
    private val renter = MockInviteRecipient("sample-renter", "renter@example.com")
    private val other = MockInviteRecipient("other-renter", "other@example.com")
    private val openedAt = Instant.parse("2026-12-09T01:00:00Z")
    private val ownedLease = lease("own", renter)
    private val foreignLease = lease("foreign", other)
    private val ownedTicket = ticket("own-ticket", ownedLease, renter)
    private val foreignTicket = ticket("foreign-ticket", foreignLease, other)
    private val initial = OperationsUiState(
        leases = listOf(ownedLease, foreignLease),
        tickets = listOf(ownedTicket, foreignTicket),
        selectedTicketId = ownedTicket.id,
    )

    @Test
    fun hostAndRenterAdvanceOneTicketAndKeepDatedHistory() {
        val acknowledged = initial.transition(TicketStatus.Acknowledged, at = 60)
        val working = acknowledged.transition(TicketStatus.InProgress, at = 120)
        val replied = working.submit(OperationsAction.ReplyToTicket(ownedTicket.id, 3, " Đã gọi thợ "), at = 180)
        val resolved = replied.transition(TicketStatus.Resolved, at = 240)
        val reopened = resolved.transition(TicketStatus.InProgress, host = false, reason = " Vẫn còn rò ", at = 300)
        val closed = reopened.transition(TicketStatus.Resolved, at = 360).transition(TicketStatus.Closed, host = false, at = 420)

        assertEquals(OperationFeedback.Saved, closed.feedback)
        val timeline = requireNotNull(closed.ticket).timeline
        assertEquals(TicketStatus.Closed, closed.ticket?.status)
        assertEquals(8, closed.ticket?.version)
        assertEquals(
            listOf(TicketStatus.Submitted, TicketStatus.Acknowledged, TicketStatus.InProgress, TicketStatus.Resolved,
                TicketStatus.InProgress, TicketStatus.Resolved, TicketStatus.Closed),
            timeline.filterIsInstance<TicketEvent.Transition>().map(TicketEvent.Transition::status),
        )
        assertEquals(TicketEvent.Reply(openedAt.plusSeconds(180), TicketActor.Host, "Đã gọi thợ"), timeline[3])
        assertEquals(
            TicketEvent.Transition(openedAt.plusSeconds(300), TicketActor.Renter, TicketStatus.InProgress, TicketStatus.Resolved, "Vẫn còn rò"),
            timeline[5],
        )
        assertEquals(openedAt.plusSeconds(420), timeline.last().at)
        assertEquals(foreignTicket, closed.tickets.last())
        val reply = closed.submit(OperationsAction.ReplyToTicket(ownedTicket.id, 8, "Thử gửi lại"), host = false)
        assertEquals(OperationFeedback.Conflict, reply.feedback)
        assertEquals(closed.tickets, reply.tickets)
    }

    @Test
    fun staleUpdateAndReplyCannotOverwriteNewerHistory() {
        val acknowledged = initial.transition(TicketStatus.Acknowledged)
        assertEquals(OperationFeedback.Saved, acknowledged.feedback)
        val staleTransition = acknowledged.submit(OperationsAction.UpdateTicket(ownedTicket.id, 1, TicketStatus.InProgress))
        val staleReply = acknowledged.submit(OperationsAction.ReplyToTicket(ownedTicket.id, 1, "Đã nhận"))
        for (result in listOf(staleTransition, staleReply)) {
            assertEquals(OperationFeedback.Conflict, result.feedback)
            assertEquals(acknowledged.tickets, result.tickets)
        }
    }

    @Test
    fun tenantCannotSendToForeignOrEndedLeasesEvenWhenRoomLabelsMatch() {
        val action = OperationsAction.UpdateTicket(foreignTicket.id, 1, TicketStatus.Acknowledged)
        val denied = initial.copy(selectedTicketId = foreignTicket.id).submit(action, host = false)
        assertEquals(OperationFeedback.AccessDenied, denied.feedback)
        val foreignCreate = initial.submit(OperationsAction.CreateTicket("Leak", "Check tap", foreignLease.id), host = false)
        assertEquals(OperationFeedback.AccessDenied, foreignCreate.feedback)
        val ended = initial.copy(leases = listOf(ownedLease.copy(status = LeaseStatus.Ended), foreignLease))
        val deniedReply = ended.submit(OperationsAction.ReplyToTicket(ownedTicket.id, 1, "Đã sửa"), host = false)
        assertEquals(OperationFeedback.AccessDenied, deniedReply.feedback)
        assertEquals(initial.tickets, deniedReply.tickets)
        assertEquals(listOf(ownedTicket), ended.visibleTo(host = false, renter).tickets)
    }

    @Test
    fun cancellationRequiresReasonAndTenantMustBeTheOpeningParty() {
        assertEquals(OperationFeedback.Invalid, initial.transition(TicketStatus.Canceled, host = false, reason = " ").feedback)
        val canceled = initial.transition(TicketStatus.Canceled, host = false, reason = " Đã hết rò ")
        assertEquals(OperationFeedback.Saved, canceled.feedback)
        assertEquals(TicketStatus.Canceled, canceled.ticket?.status)
        val owner = requireNotNull(canceled.ticket)
        assertEquals("Đã hết rò", (owner.timeline.last() as TicketEvent.Transition).reason)
        assertTrue(canceled.visibleTo(host = false, renter).ticketTransitions(owner, host = false, renter).isEmpty())

        val createdByHost = ownedTicket.copy(openedByAccountId = null)
        val reset = initial.copy(tickets = listOf(createdByHost, foreignTicket))
        assertEquals(OperationFeedback.AccessDenied, reset.transition(TicketStatus.Canceled, host = false, reason = "Đã xử lý").feedback)
        assertEquals(OperationFeedback.Saved, reset.transition(TicketStatus.Canceled, reason = "Đã xử lý").feedback)
        assertFalse(TicketStatus.InProgress in initial.ticketTransitions(ownedTicket, host = true, renter))
    }

    @Test
    fun createUsesLeaseScopeAndAcceptsOnlyContentAttachments() {
        val action = OperationsAction.CreateTicket(" Vòi nước ", " Mô tả ", ownedLease.id, "content://test.provider/picture/1")
        val created = initial.submit(action, host = false, at = 15)
        assertEquals(OperationFeedback.Saved, created.feedback)
        val ticket = requireNotNull(created.ticket)
        assertEquals(ownedLease.id, ticket.leaseId)
        assertEquals(ownedLease.property, ticket.property)
        assertEquals("Vòi nước", ticket.title)
        assertEquals("Mô tả", ticket.description)
        assertEquals(renter.accountId, ticket.openedByAccountId)
        assertEquals(action.attachmentUri, ticket.attachmentUri)
        assertEquals(listOf(TicketEvent.Transition(openedAt.plusSeconds(15), TicketActor.Renter, TicketStatus.Submitted)), ticket.timeline)
        val invalid = initial.submit(action.copy(attachmentUri = "content:///without-authority"), host = false)
        assertEquals(OperationFeedback.Invalid, invalid.feedback)
        assertEquals(initial.tickets, invalid.tickets)
    }

    private fun OperationsUiState.transition(next: TicketStatus, host: Boolean = true, reason: String? = null, at: Long = 60) =
        submit(OperationsAction.UpdateTicket(ownedTicket.id, requireNotNull(ticket).version, next, reason), host, at)

    private fun OperationsUiState.submit(action: OperationsAction, host: Boolean = true, at: Long = 60) =
        reduceOperations(this, action, host = host, renter = renter, now = openedAt.plusSeconds(at))

    private fun lease(id: String, recipient: MockInviteRecipient) = OperationLease(
        id, "Người thuê mẫu", "Nhà $id", "P.301", "01/12/2026", 4_200_000, LeaseStatus.Active, renterAccountId = recipient.accountId,
    )

    private fun ticket(id: String, lease: OperationLease, recipient: MockInviteRecipient) = OperationTicket(
        id, lease.id, "Vòi nước bị rò", "Cần kiểm tra", lease.room, TicketStatus.Submitted,
        openedByAccountId = recipient.accountId,
        timeline = listOf(TicketEvent.Transition(openedAt, TicketActor.Renter, TicketStatus.Submitted)),
    )
}
