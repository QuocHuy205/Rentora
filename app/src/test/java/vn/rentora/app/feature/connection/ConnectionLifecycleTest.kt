package vn.rentora.app.feature.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectionLifecycleTest {
    @Test
    fun conflictingRescheduleKeepsOriginalReservation() {
        val model = ConnectionViewModel()
        assertEquals(ViewingDecision.Applied, model.updateViewing("LX-2048", ConnectionMode.Host, ViewingAction.Confirm))
        val newSlot = model.state.value.viewings.first { it.id == "LX-2048" }.proposal
        val previousSlot = model.state.value.viewings.first { it.id == "LX-2047" }.confirmedAt

        assertEquals("LX-2047", model.propose("minh", "LX-2047", ConnectionMode.Renter, newSlot, ""))
        assertEquals(ViewingDecision.Conflict, model.updateViewing("LX-2047", ConnectionMode.Host, ViewingAction.Confirm))

        val result = model.state.value.viewings.first { it.id == "LX-2047" }
        assertEquals(previousSlot, result.confirmedAt)
        assertEquals(ViewingStatus.Pending, result.status)
    }

    @Test
    fun proposingPartyCannotConfirmAndOnlyHostResolvesAfterSlot() {
        val model = ConnectionViewModel()

        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2048", ConnectionMode.Renter, ViewingAction.Confirm))
        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2047", ConnectionMode.Host, ViewingAction.Complete))
        assertEquals(ViewingDecision.Unavailable, model.updateViewing("LX-2046", ConnectionMode.Renter, ViewingAction.MarkNoShow))
        assertEquals(ViewingDecision.Applied, model.updateViewing("LX-2046", ConnectionMode.Host, ViewingAction.MarkNoShow))
        assertEquals(ViewingStatus.NoShow, model.state.value.viewings.first { it.id == "LX-2046" }.status)
    }

    @Test
    fun unavailableConversationAndExpiredRequestCannotBeChanged() {
        val model = ConnectionViewModel()

        assertFalse(model.send("tuan", ConnectionMode.Renter, "Tin nhắn mới"))
        assertFalse(model.send("access-revoked", ConnectionMode.Renter, "Tin nhắn mới"))
        assertNull(model.state.value.conversation("access-revoked", ConnectionMode.Renter))

        model.decideRequest("RQ-2047", ConnectionMode.Host, RequestStatus.Approved)
        model.decideRequest("RQ-2047", ConnectionMode.Renter, RequestStatus.Withdrawn)
        assertEquals(RequestStatus.Expired, model.state.value.requests.first { it.id == "RQ-2047" }.status)
    }
}
