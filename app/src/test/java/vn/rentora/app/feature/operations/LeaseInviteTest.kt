package vn.rentora.app.feature.operations

import java.time.Duration
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaseInviteTest {
    private val renter = MockInviteRecipient("renter-1", "renter@example.com")
    private val otherRenter = MockInviteRecipient("renter-2", "other@example.com")
    private val now = Instant.parse("2026-12-09T00:00:00Z")
    private val target = externalLease("target", "House A")
    private val foreign = externalLease("foreign", "House B").copy(linked = true, renterAccountId = otherRenter.accountId)
    private val existing = externalLease("already-linked", "House C").copy(linked = true, renterAccountId = renter.accountId)
    private val initial = OperationsUiState(
        leases = listOf(target, foreign, existing),
        invoices = listOf(invoice(target), invoice(foreign), invoice(existing)),
        selectedLeaseId = target.id,
        selectedInvoiceId = foreign.id,
    )

    @Test
    fun claimLinksOnlyTheExactExternalLeaseAndConsumesTheCode() {
        val issued = issue(initial, " RENTER@example.com ")
        val invite = issued.invitations.getValue(target.id)
        val code = requireNotNull(invite.code)
        assertEquals(renter.verifiedEmail, invite.intendedEmail)
        assertEquals(now.plus(Duration.ofHours(48)), invite.expiresAt)
        assertTrue(issued.visibleTo(host = false, renter = renter).invitations.isEmpty())

        val staleSelection = issued.copy(selectedLeaseId = foreign.id)
        val linked = claim(staleSelection, " ${code.lowercase(Locale.ROOT)} ")
        assertEquals(OperationFeedback.Saved, linked.feedback)
        assertEquals(target.id, linked.selectedLeaseId)
        assertEquals(target.copy(linked = true, renterAccountId = renter.accountId), linked.lease)
        assertEquals(foreign, linked.leases.single { it.id == foreign.id })
        assertEquals(renter.accountId, linked.invitations.getValue(target.id).claimedBy)
        assertNull(linked.invitations.getValue(target.id).code)
        assertNull(linked.selectedInvoiceId)
        assertEquals(listOf(target.id, existing.id), linked.visibleTo(host = false, renter = renter).leases.map(OperationLease::id))
        assertEquals(listOf(target.id, existing.id), linked.visibleTo(host = false, renter = renter).invoices.map(OperationInvoice::leaseId))
        assertEquals(listOf(foreign.id), linked.visibleTo(host = false, renter = otherRenter).leases.map(OperationLease::id))

        assertUnavailable(linked, claim(linked, code))
    }

    @Test
    fun invalidWrongRecipientHostAndExpiredCodeHaveSameFailure() {
        val issued = issue(initial)
        val invite = issued.invitations.getValue(target.id)
        val code = requireNotNull(invite.code)
        assertUnavailable(issued, claim(issued, "REN-UNKNOWN"))
        assertUnavailable(issued, claim(issued, code, recipient = otherRenter))
        assertUnavailable(issued, claim(issued, code, recipient = null))
        assertUnavailable(issued, claim(issued, code, host = true))
        assertUnavailable(issued, claim(issued, code, at = invite.expiresAt))
        assertFalse(issued.visibleTo(host = false, renter = renter).leases.any { it.id == target.id })
    }

    @Test
    fun outstandingInviteSurvivesRetryAndReissueForNewAddressInvalidatesOldCode() {
        val first = issue(initial)
        val firstInvite = first.invitations.getValue(target.id)
        val retry = issue(first, " RENTER@EXAMPLE.COM ", at = now.plusSeconds(4))
        assertEquals(firstInvite, retry.invitations.getValue(target.id))

        val reissued = issue(retry, otherRenter.verifiedEmail)
        val newCode = requireNotNull(reissued.invitations.getValue(target.id).code)
        assertNotEquals(firstInvite.code, newCode)
        assertUnavailable(reissued, claim(reissued, requireNotNull(firstInvite.code)))
        assertUnavailable(reissued, claim(reissued, newCode))
        assertEquals(OperationFeedback.Saved, claim(reissued, newCode, recipient = otherRenter).feedback)

        val replacement = issue(first, at = firstInvite.expiresAt)
        assertNotEquals(firstInvite.code, replacement.invitations.getValue(target.id).code)
    }

    @Test
    fun changingLeaseOwnershipOrEndingLeaseBeforeClaimKeepsLinkClosed() {
        val issued = issue(initial)
        val code = requireNotNull(issued.invitations.getValue(target.id).code)
        for (changedTarget in listOf(target.copy(status = LeaseStatus.Ended), target.copy(linked = true, renterAccountId = otherRenter.accountId))) {
            val changed = issued.copy(leases = listOf(changedTarget, foreign, existing))
            assertUnavailable(changed, claim(changed, code))
        }
        val wrongSelection = initial.copy(selectedLeaseId = foreign.id)
        assertUnavailable(wrongSelection, issue(wrongSelection))
        val invalidAddress = issue(initial, "incomplete@")
        assertEquals(OperationFeedback.Invalid, invalidAddress.feedback)
        assertTrue(invalidAddress.invitations.isEmpty())
        val renterIssue = reduceOperations(initial, OperationsAction.SendInvite(target.id, renter.verifiedEmail), host = false, now = now, renter = renter)
        assertEquals(OperationFeedback.AccessDenied, renterIssue.feedback)
    }

    private fun issue(state: OperationsUiState, email: String = renter.verifiedEmail, at: Instant = now) =
        reduceOperations(state, OperationsAction.SendInvite(target.id, email), host = true, now = at, renter = renter)

    private fun claim(
        state: OperationsUiState,
        code: String,
        recipient: MockInviteRecipient? = renter,
        host: Boolean = false,
        at: Instant = now,
    ) = reduceOperations(state, OperationsAction.ClaimInvite(code), host, at, renter = recipient)

    private fun assertUnavailable(before: OperationsUiState, after: OperationsUiState) {
        assertEquals(OperationFeedback.Unavailable, after.feedback)
        assertEquals(before.copy(feedback = OperationFeedback.Unavailable), after)
    }

    private fun externalLease(id: String, property: String) =
        OperationLease(id, "Room occupant", property, "P.102", "20/12/2026", 3_200_000, LeaseStatus.Draft, linked = false)

    private fun invoice(lease: OperationLease) =
        OperationInvoice(lease.id, lease.id, lease.room, "12/2026", lease.rent, 0, 0, InvoiceStatus.Issued)
}
