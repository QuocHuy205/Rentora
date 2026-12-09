package vn.rentora.app.feature.operations

import java.net.URI
import java.net.URISyntaxException
import java.time.Instant

internal fun OperationsUiState.createTicket(
    scope: OperationsUiState,
    action: OperationsAction.CreateTicket,
    host: Boolean,
    renter: MockInviteRecipient?,
    now: Instant,
): OperationsUiState {
    val lease = scope.leases.firstOrNull { it.id == action.leaseId && it.status != LeaseStatus.Ended }
        ?: return failure(OperationFeedback.AccessDenied)
    val title = action.title.trim()
    val description = action.description.trim()
    val attachment = action.attachmentUri
    if (title.length !in 1..120 || description.length !in 1..1000 || (attachment != null && !attachment.isContentUri())) {
        return failure(OperationFeedback.Invalid)
    }
    val ticket = OperationTicket(
        operationId(), lease.id, title, description, lease.room, TicketStatus.Submitted,
        property = lease.property, author = if (host) "" else lease.occupant, attachmentUri = attachment,
        openedByAccountId = renter?.accountId?.takeUnless { host },
        timeline = listOf(TicketEvent.Transition(now, ticketActor(host), TicketStatus.Submitted)),
    )
    return copy(tickets = listOf(ticket) + tickets, selectedTicketId = ticket.id).saved()
}

internal fun OperationsUiState.updateTicket(
    scope: OperationsUiState,
    action: OperationsAction.UpdateTicket,
    host: Boolean,
    renter: MockInviteRecipient?,
    now: Instant,
): OperationsUiState {
    val ticket = scope.tickets.firstOrNull { it.id == action.ticketId } ?: return failure(OperationFeedback.AccessDenied)
    if (scope.selectedTicketId != ticket.id || ticket.version != action.expectedVersion || action.status !in ticket.status.nextStates) {
        return failure(OperationFeedback.Conflict)
    }
    if (action.status !in scope.ticketTransitions(ticket, host, renter)) return failure(OperationFeedback.AccessDenied)
    val reason = action.reason?.trim()?.takeIf(String::isNotEmpty)
    val reasonRequired = action.status == TicketStatus.Canceled || (ticket.status == TicketStatus.Resolved && action.status == TicketStatus.InProgress)
    if ((reasonRequired && reason == null) || (reason != null && reason.length > 160)) return failure(OperationFeedback.Invalid)

    val event = TicketEvent.Transition(now, ticketActor(host), action.status, ticket.status, reason)
    val updated = ticket.copy(status = action.status, version = ticket.version + 1, timeline = ticket.timeline + event)
    return copy(tickets = tickets.map { if (it.id == ticket.id) updated else it }).saved()
}

internal fun OperationsUiState.replyToTicket(
    scope: OperationsUiState,
    action: OperationsAction.ReplyToTicket,
    host: Boolean,
    renter: MockInviteRecipient?,
    now: Instant,
): OperationsUiState {
    val ticket = scope.tickets.firstOrNull { it.id == action.ticketId } ?: return failure(OperationFeedback.AccessDenied)
    if (scope.selectedTicketId != ticket.id || ticket.version != action.expectedVersion) return failure(OperationFeedback.Conflict)
    if (!scope.canWorkOnTicket(ticket, host, renter)) return failure(OperationFeedback.AccessDenied)
    if (!ticket.status.isOngoing) return failure(OperationFeedback.Conflict)
    val reply = action.text.trim()
    if (reply.length !in 1..500) return failure(OperationFeedback.Invalid)

    val event = TicketEvent.Reply(now, ticketActor(host), reply)
    val updated = ticket.copy(version = ticket.version + 1, timeline = ticket.timeline + event)
    return copy(tickets = tickets.map { if (it.id == ticket.id) updated else it }).saved()
}

internal fun OperationsUiState.ticketTransitions(
    ticket: OperationTicket,
    host: Boolean,
    renter: MockInviteRecipient? = mockInviteRecipient(),
): List<TicketStatus> {
    if (!canWorkOnTicket(ticket, host, renter)) return emptyList()
    if (host || ticket.status == TicketStatus.Resolved) return ticket.status.nextStates
    return ticket.status.nextStates.filter { it == TicketStatus.Canceled && ticket.openedByAccountId == renter?.accountId }
}

internal fun OperationsUiState.canReplyToTicket(ticket: OperationTicket, host: Boolean): Boolean =
    ticket.status.isOngoing && canWorkOnTicket(ticket, host, mockInviteRecipient())

private fun OperationsUiState.canWorkOnTicket(ticket: OperationTicket, host: Boolean, renter: MockInviteRecipient?): Boolean {
    val lease = leases.firstOrNull { it.id == ticket.leaseId } ?: return false
    return host || (renter != null && lease.status != LeaseStatus.Ended && lease.linked &&
        (lease.renterAccountId ?: lease.requestOrigin?.applicantId) == renter.accountId)
}

private fun ticketActor(host: Boolean) = if (host) TicketActor.Host else TicketActor.Renter

private fun String.isContentUri(): Boolean = try {
    val uri = URI(this)
    uri.scheme == "content" && !uri.rawAuthority.isNullOrBlank()
} catch (_: URISyntaxException) {
    false
}

private val TicketStatus.isOngoing get() = this == TicketStatus.Submitted || this == TicketStatus.Acknowledged || this == TicketStatus.InProgress

private val TicketStatus.nextStates get() = when (this) {
    TicketStatus.Submitted -> listOf(TicketStatus.Acknowledged, TicketStatus.Canceled)
    TicketStatus.Acknowledged -> listOf(TicketStatus.InProgress, TicketStatus.Canceled)
    TicketStatus.InProgress -> listOf(TicketStatus.Resolved)
    TicketStatus.Resolved -> listOf(TicketStatus.Closed, TicketStatus.InProgress)
    TicketStatus.Closed, TicketStatus.Canceled -> emptyList()
}
