package vn.rentora.app.feature.operations

import java.time.Duration
import java.time.Instant
import java.util.Locale

internal data class MockInviteRecipient(val accountId: String, val verifiedEmail: String)

private val MockInviteLifetime = Duration.ofHours(48)
private val InviteEmail = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

internal fun OperationsUiState.issueLeaseInvite(action: OperationsAction.SendInvite, now: Instant): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId && it.canLinkExternal() }
        ?: return failure(OperationFeedback.Unavailable)
    val email = action.address.normalizedInviteEmail()
    if (email.length > 254 || !InviteEmail.matches(email)) return failure(OperationFeedback.Invalid)

    val existing = invitations[target.id]
    if (existing?.intendedEmail == email && existing.isOpen(now)) return saved()
    val code = generateSequence { operationId().replace("-", "").take(12).uppercase(Locale.ROOT) }
        .first { candidate -> invitations.values.none { it.code == "REN-$candidate" } }
    val invite = OperationLeaseInvitation(target.id, email, "REN-$code", now.plus(MockInviteLifetime))
    return copy(invitations = invitations + (target.id to invite)).saved()
}

internal fun OperationsUiState.claimLeaseInvite(code: String, renter: MockInviteRecipient?, now: Instant): OperationsUiState {
    if (renter == null) return failure(OperationFeedback.Unavailable)
    val presented = code.trim().uppercase(Locale.ROOT)
    val invite = invitations.values.singleOrNull { it.code == presented && it.isOpen(now) }
        ?: return failure(OperationFeedback.Unavailable)
    val target = leases.firstOrNull { it.id == invite.leaseId && it.canLinkExternal() }
        ?: return failure(OperationFeedback.Unavailable)
    if (invite.intendedEmail != renter.verifiedEmail.normalizedInviteEmail()) return failure(OperationFeedback.Unavailable)

    return copy(
        leases = leases.map { if (it == target) it.copy(linked = true, renterAccountId = renter.accountId) else it },
        invitations = invitations + (target.id to invite.copy(code = null, claimedBy = renter.accountId)),
        selectedLeaseId = target.id,
        selectedMeterId = null,
        selectedInvoiceId = null,
        selectedTicketId = null,
    ).saved()
}

internal fun String.normalizedInviteEmail(): String = trim().lowercase(Locale.ROOT)

internal fun OperationLease.canLinkExternal(): Boolean =
    !linked && renterAccountId == null && requestOrigin == null && status != LeaseStatus.Ended

private fun OperationLeaseInvitation.isOpen(now: Instant): Boolean =
    code != null && claimedBy == null && now < expiresAt
