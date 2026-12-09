package vn.rentora.app.feature.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLifecycleTest {
    @Test
    fun openingTheHostInboxConversationDoesNotReadTheRentersMessages() {
        val model = ConnectionViewModel()
        val renter = ConnectionMode.Renter
        val host = ConnectionMode.Host

        model.openChat("minh", host)
        assertEquals(2, model.state.value.conversation("minh", renter)?.unreadFor(renter))

        model.openChat("minh", renter)
        assertEquals(0, model.state.value.conversation("minh", renter)?.unreadFor(renter))
        assertEquals(0, model.state.value.conversation("minh", host)?.unreadFor(host))
    }

    @Test
    fun revokingAnOpenConversationDropsItsPrivateContentAndRejectsLaterActions() {
        val model = ConnectionViewModel()
        val renter = ConnectionMode.Renter
        val id = "minh"
        model.selectDebugScenario("connection-revoke")
        assertTrue(model.state.value.conversationsFor(renter).any { it.id == id && it.messages.isNotEmpty() })

        model.revokeDebugConversation(id, renter)

        val result = model.state.value
        assertTrue(result.accessRevokedFor(id, renter))
        assertFalse(result.conversations.any { it.id == id })
        assertFalse(result.viewings.any { it.conversationId == id })
        assertFalse(result.requests.any { it.conversationId == id })
        assertFalse(model.send(id, renter, "Bản nháp cũ"))
        assertNull(model.readNotice("viewing-confirmed", renter)?.target)
        assertTrue(result.conversationsFor(renter).any { it.id == "hoa" })
    }

    @Test
    fun conflictingRescheduleKeepsOriginalReservation() {
        val model = ConnectionViewModel()
        assertEquals(ViewingDecision.Applied, model.updateViewing("LX-2048", ConnectionMode.Host, ViewingAction.Confirm))
        val newSlot = model.state.value.viewings.first { it.id == "LX-2048" }.proposal
        val previousSlot = model.state.value.viewings.first { it.id == "LX-2047" }.confirmedAt

        assertEquals("LX-2047", model.propose("minh", "LX-2047", ConnectionMode.Renter, newSlot, ""))
        val beforeConflict = model.state.value.viewings
        assertEquals(ViewingDecision.Conflict, model.updateViewing("LX-2047", ConnectionMode.Host, ViewingAction.Confirm))

        val result = model.state.value.viewings.first { it.id == "LX-2047" }
        assertEquals(beforeConflict, model.state.value.viewings)
        assertEquals(previousSlot, result.confirmedAt)
        assertEquals(ViewingStatus.Pending, result.status)
    }

    @Test
    fun aDecisionForAnOlderSlotCannotCancelOrAcceptTheNewProposal() {
        val model = ConnectionViewModel()
        val id = "LX-2047"
        val original = model.state.value.viewings.first { it.id == id }
        val revised = original.proposal.plusHours(1)
        assertEquals(id, model.propose(original.conversationId, id, ConnectionMode.Renter, revised, ""))
        val pending = model.state.value.viewings.first { it.id == id }

        assertEquals(ViewingDecision.Unavailable, model.updateViewing(id, ConnectionMode.Host, ViewingAction.Cancel, original.proposal))
        assertEquals(ViewingDecision.Unavailable, model.updateViewing(id, ConnectionMode.Host, ViewingAction.Confirm, original.proposal))
        assertEquals(pending, model.state.value.viewings.first { it.id == id })

        assertEquals(ViewingDecision.Applied, model.updateViewing(id, ConnectionMode.Host, ViewingAction.Confirm, revised))
        assertEquals(revised, model.state.value.viewings.first { it.id == id }.confirmedAt)
    }

    @Test
    fun proposingPartyCannotConfirmAndOnlyHostResolvesAfterSlot() {
        val model = ConnectionViewModel()

        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2048", ConnectionMode.Renter, ViewingAction.Confirm))
        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2047", ConnectionMode.Host, ViewingAction.Complete))
        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2046", ConnectionMode.Renter, ViewingAction.MarkNoShow))
        assertEquals(ViewingDecision.Applied, model.updateViewing("LX-2046", ConnectionMode.Host, ViewingAction.MarkNoShow))
        val resolved = model.state.value.viewings.first { it.id == "LX-2046" }
        assertEquals(ViewingStatus.NoShow, resolved.status)
        assertEquals(model.state.value.referenceTime, resolved.resolvedAt)
        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2046", ConnectionMode.Host, ViewingAction.Complete))
        assertEquals(resolved, model.state.value.viewings.first { it.id == "LX-2046" })
    }

    @Test
    fun unavailableConversationAndExpiredRequestCannotBeChanged() {
        val model = ConnectionViewModel()

        assertFalse(model.send("tuan", ConnectionMode.Renter, "Tin nhắn mới"))
        assertFalse(model.send("access-revoked", ConnectionMode.Renter, "Tin nhắn mới"))
        assertNull(model.state.value.conversation("access-revoked", ConnectionMode.Renter))

        assertFalse(model.decideRequest("RQ-2047", ConnectionMode.Host, RequestStatus.Expired, RequestStatus.Approved))
        assertFalse(model.decideRequest("RQ-2047", ConnectionMode.Renter, RequestStatus.Expired, RequestStatus.Withdrawn))
        assertEquals(RequestStatus.Expired, model.state.value.requests.first { it.id == "RQ-2047" }.status)
    }

    @Test
    fun aStaleRequestConfirmationCannotOverrideTheCurrentDecision() {
        val model = ConnectionViewModel()
        val host = ConnectionMode.Host
        val renter = ConnectionMode.Renter
        val id = checkNotNull(model.createRequest("minh", renter, model.state.value.today.plusDays(1), 1, LeaseTerm.Flexible, ""))

        assertTrue(model.decideRequest(id, host, RequestStatus.Submitted, RequestStatus.Approved))
        assertFalse(model.decideRequest(id, renter, RequestStatus.Submitted, RequestStatus.Withdrawn))
        assertEquals(RequestStatus.Approved, model.state.value.requests.first { it.id == id }.status)
        assertTrue(model.decideRequest(id, renter, RequestStatus.Approved, RequestStatus.Withdrawn))
    }

    @Test
    fun approvedRequestConvertsOnceOnlyAfterLeaseCreationSucceeds() {
        val model = ConnectionViewModel()
        val id = "RQ-2046"
        var creations = 0
        val create: (RentalRequestHandoff) -> Boolean = {
            creations++
            assertEquals(id, it.requestId)
            assertEquals("demo-account-linh", it.applicantId)
            assertEquals("kim-hoa", it.propertyId)
            assertEquals("P.204", it.roomId)
            assertEquals(4_200_000L, it.monthlyRent)
            true
        }

        assertFalse(model.convertRentalRequest(id, ConnectionMode.Renter, create))
        assertFalse(model.convertRentalRequest(id, ConnectionMode.Host) { false })
        assertEquals(RequestStatus.Approved, model.state.value.requests.first { it.id == id }.status)
        assertTrue(model.convertRentalRequest(id, ConnectionMode.Host, create))
        assertEquals(RequestStatus.Converted, model.state.value.requests.first { it.id == id }.status)
        assertFalse(model.convertRentalRequest(id, ConnectionMode.Host, create))
        assertEquals(1, creations)
    }

    @Test
    fun approvedRequestHandoffRequiresCurrentParticipantAndManagedRoom() {
        val model = ConnectionViewModel()
        val data = model.state.value
        val id = "RQ-2046"
        val scope = data.conversations.first { it.id == "linh" }
        val others = data.conversations.filterNot { it.id == scope.id }

        assertNull(data.rentalHandoff("RQ-2048", ConnectionMode.Host))
        assertNull(data.copy(conversations = others + scope.copy(access = ConversationAccess.Revoked)).rentalHandoff(id, ConnectionMode.Host))
        assertNull(data.copy(conversations = others + scope.copy(renterAccountId = "demo-other-account")).rentalHandoff(id, ConnectionMode.Host))
        val moved = scope.listing.copy(managedRoom = ManagedRentalRoom("cau-giay", "P.204", 4_200_000))
        assertNull(data.copy(conversations = others + scope.copy(listing = moved)).rentalHandoff(id, ConnectionMode.Host))
    }

    @Test
    fun operationsNoticesResolveTypedTargetsForTheirRecipientOnly() {
        val model = ConnectionViewModel()
        val renter = ConnectionMode.Renter
        val host = ConnectionMode.Host
        val recipientNotices = mapOf(
            "invoice-issued" to OperationsNoticeTarget.Invoice("inv-301-12"),
            "maintenance-in-progress" to OperationsNoticeTarget.Maintenance("ticket-301"),
            "lease-awaiting-handover" to OperationsNoticeTarget.LeaseHandover("lease-301"),
        )

        recipientNotices.forEach { (id, target) ->
            assertNull(model.readNotice(id, host))
            assertTrue(model.state.value.noticesFor(renter).first { it.id == id }.unread)
            assertEquals(target, model.readNotice(id, renter)?.target)
            assertFalse(model.state.value.noticesFor(renter).first { it.id == id }.unread)
        }
        assertNull(model.readNotice("invoice-transfer-reported", renter))
        assertEquals(
            OperationsNoticeTarget.Invoice("inv-302-12"),
            model.readNotice("invoice-transfer-reported", host)?.target,
        )
    }

    @Test
    fun revokedNoticeHasNoDestinationWhenRead() {
        val model = ConnectionViewModel()
        val notice = model.readNotice("connection-access-revoked", ConnectionMode.Renter)

        assertEquals("connection-access-revoked", notice?.id)
        assertNull(notice?.target)
        assertEquals(ConnectionRoute.Viewing("LX-2047"), model.readNotice("viewing-confirmed", ConnectionMode.Renter)?.target)
    }
}
