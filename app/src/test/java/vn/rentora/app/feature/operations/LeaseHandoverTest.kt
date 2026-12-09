package vn.rentora.app.feature.operations

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaseHandoverTest {
    private val now = Instant.parse("2026-12-08T08:00:00Z")
    private val offer = OperationsAction.ProposeAgreement(4_200_000, 4_200_000, "", LocalDate.of(2027, 6, 7))

    @Test
    fun draftDoesNotReserveRoomAndHoldRejectsAnotherLeaseForSameHouseAndRoom() {
        val draft = draft()
        val anotherDraft = draft.lease!!.copy(id = "second")
        val otherHouse = anotherDraft.copy(id = "other-house-lease", property = "Nhà khác")
        val multiple = draft.copy(leases = draft.leases + anotherDraft + otherHouse)
        val held = apply(multiple, OperationsAction.StartLeaseHold(ParticipantLeaseId))
        assertEquals(LeaseHoldStatus.Held, held.leaseHold?.status)
        assertEquals(now.plusSeconds(86_400), held.leaseHold?.expiresAt)
        assertEquals(LeaseStatus.PendingTerms, held.lease?.status)

        val sameRoom = apply(held.copy(selectedLeaseId = anotherDraft.id), OperationsAction.StartLeaseHold(anotherDraft.id))
        assertEquals(OperationFeedback.RoomUnavailable, sameRoom.feedback)
        assertEquals(held.leaseHolds, sameRoom.leaseHolds)
        val differentRoom = apply(held.copy(selectedLeaseId = otherHouse.id), OperationsAction.StartLeaseHold(otherHouse.id))
        assertEquals(OperationFeedback.Saved, differentRoom.feedback)
    }

    @Test
    fun expiryAtTheDeadlineRevokesTheOfferedVersionAndReholdCreatesNewVersion() {
        val offered = offer(draft())
        val held = offered.leaseHold!!
        val expired = apply(offered, OperationsAction.DecideAgreement(1, true), host = false, at = held.expiresAt)
        assertEquals(OperationFeedback.HoldExpired, expired.feedback)
        assertEquals(LeaseStatus.Draft, expired.lease?.status)
        assertEquals(LeaseHoldStatus.Expired, expired.leaseHold?.status)
        assertEquals(AgreementStatus.Expired, expired.agreement?.status)

        val reheld = apply(expired, OperationsAction.StartLeaseHold(ParticipantLeaseId), at = held.expiresAt)
        val reoffered = apply(reheld, offer, at = held.expiresAt)
        assertEquals(2, reoffered.agreement?.version)
        assertFalse(held.id == reoffered.leaseHold?.id)
        val stale = apply(reoffered, OperationsAction.DecideAgreement(1, true), host = false, at = held.expiresAt)
        assertEquals(OperationFeedback.Conflict, stale.feedback)
    }

    @Test
    fun confirmedAllocationAndMetersStillRequireBothLinkedHandoverChecksAndVacancy() {
        val offered = offer(draft())
        val hold = offered.leaseHold!!
        val complete = OperationsAction.ConfirmHandover(ParticipantLeaseId, hold.id, true)
        val confirmed = apply(offered, OperationsAction.DecideAgreement(1, true), host = false)
        assertEquals(LeaseStatus.AwaitingHandover, confirmed.lease?.status)
        assertEquals(LeaseHoldStatus.Confirmed, confirmed.leaseHold?.status)
        assertEquals(OperationFeedback.Conflict, apply(confirmed, complete).feedback)

        val isolated = OperationMeter("other-electricity", "another-lease", "P.001", MeterKind.Electricity, 10, 10)
        val withMeters = apply(confirmed.copy(meters = listOf(isolated)), OperationsAction.RecordInitialMeters(ParticipantLeaseId, 0, 5))
        val oldDeadlinePassed = hold.expiresAt.plusSeconds(1)
        assertEquals(OperationFeedback.Conflict, apply(withMeters, complete, at = oldDeadlinePassed).feedback)
        val acknowledged = apply(withMeters, OperationsAction.AcknowledgeHandover(ParticipantLeaseId, hold.id, true), host = false, at = oldDeadlinePassed)
        assertTrue(acknowledged.leaseHold?.renterAcknowledged == true)

        val other = acknowledged.lease!!.copy(id = "overstaying-lease", status = LeaseStatus.Active)
        val blocked = apply(acknowledged.copy(leases = acknowledged.leases + other), complete, at = oldDeadlinePassed)
        assertEquals(OperationFeedback.RoomStillOccupied, blocked.feedback)
        assertEquals(LeaseStatus.AwaitingHandover, blocked.lease?.status)
        val wrongHold = apply(acknowledged, complete.copy(holdId = "old-hold"), at = oldDeadlinePassed)
        assertEquals(OperationFeedback.Conflict, wrongHold.feedback)
        val active = apply(acknowledged, complete, at = oldDeadlinePassed)
        assertEquals(LeaseStatus.Active, active.lease?.status)
    }

    @Test
    fun releaseFreezesAcceptedTermsForHistoryAndPreventsActivation() {
        val offered = offer(draft())
        val hold = offered.leaseHold!!
        val confirmed = apply(offered, OperationsAction.DecideAgreement(1, true), host = false)
        val released = apply(confirmed, OperationsAction.ReleaseLeaseHold(ParticipantLeaseId, hold.id, "Người thuê đổi kế hoạch"))
        assertEquals(LeaseStatus.Draft, released.lease?.status)
        assertEquals(LeaseHoldStatus.Released, released.leaseHold?.status)
        assertEquals(AgreementStatus.Accepted, released.agreement?.status)
        assertEquals("Người thuê đổi kế hoạch", released.leaseHold?.releaseReason)
        assertEquals(OperationFeedback.Conflict, apply(released, OperationsAction.ConfirmHandover(ParticipantLeaseId, hold.id, true)).feedback)
    }

    @Test
    fun confirmedCheckoutReleasesAllocationAndMakesRoomAvailableForNextDraft() {
        val confirmed = apply(offer(draft()), OperationsAction.DecideAgreement(1, true), host = false)
        val current = confirmed.lease!!.copy(status = LeaseStatus.Active)
        val checkout = CheckoutProposal("2026-12-08", "", CheckoutStatus.Scheduled)
        val active = confirmed.copy(leases = listOf(current), checkouts = mapOf(current.id to checkout))
        val incoming = ApprovedLeaseRequest(
            "next-request", "next-renter", "Người thuê tiếp theo", "house", current.property,
            "room", current.room, LocalDate.of(2026, 12, 9), current.rent,
        )
        assertEquals(OperationFeedback.Conflict, active.createDraftFromRequest(incoming, host = true).feedback)
        val finish = OperationsAction.FinishOccupancy(ParticipantLeaseId, checkout.version, handoverComplete = true)
        assertEquals(LeaseHoldStatus.Confirmed, apply(active, finish.copy(handoverComplete = false)).leaseHold?.status)

        val acknowledged = apply(active, OperationsAction.AcknowledgeCheckout(ParticipantLeaseId, checkout.version), host = false)
        val ended = apply(acknowledged, finish)
        assertEquals(LeaseStatus.Ended, ended.lease?.status)
        assertEquals(active.leaseHold?.id, ended.leaseHold?.id)
        assertEquals(LeaseHoldStatus.Released, ended.leaseHold?.status)
        assertEquals(AgreementStatus.Accepted, ended.agreement?.status)
        val newDraft = ended.createDraftFromRequest(incoming, host = true)
        assertEquals(incoming, newDraft.lease?.requestOrigin)
        assertEquals(LeaseStatus.Draft, newDraft.lease?.status)
        assertEquals(LeaseHoldStatus.Held, apply(newDraft, OperationsAction.StartLeaseHold(newDraft.lease!!.id)).leaseHold?.status)

        val endedWithLegacyMarker = ended.copy(leaseHolds = active.leaseHolds)
        assertEquals(OperationFeedback.Saved, endedWithLegacyMarker.createDraftFromRequest(incoming, host = true).feedback)
    }

    @Test
    fun initialMetersAreAtomicScopedAndIdempotent() {
        val draft = draft()
        val readBoth = OperationsAction.RecordInitialMeters(ParticipantLeaseId, 0, 8)
        assertEquals(OperationFeedback.AccessDenied, apply(draft, readBoth, host = false).feedback)
        assertTrue(apply(draft, readBoth.copy(leaseId = "another-lease")).meters.isEmpty())
        assertTrue(apply(draft, readBoth.copy(water = -1)).meters.isEmpty())

        val stored = apply(draft, readBoth)
        assertEquals(setOf(MeterKind.Electricity, MeterKind.Water), stored.meters.map(OperationMeter::kind).toSet())
        assertTrue(stored.meters.all { it.leaseId == ParticipantLeaseId && it.start == it.current })
        assertEquals(stored.meters, apply(stored, readBoth).meters)
        val changed = apply(stored, readBoth.copy(water = 9))
        assertEquals(OperationFeedback.Conflict, changed.feedback)
        assertEquals(stored.meters, changed.meters)
    }

    @Test
    fun externalTenantEvidenceIsRequiredSeparatelyForAgreementAndHandover() {
        val external = draft(linked = false)
        val offered = offer(external)
        val accepted = OperationsAction.RecordExternalAcceptance(ParticipantLeaseId, 1, "Đã đồng ý trực tiếp")
        assertEquals(OperationFeedback.Invalid, apply(offered, accepted.copy(note = "")).feedback)
        val confirmed = apply(offered, accepted)
        assertEquals(accepted.note, confirmed.agreement?.externalAcceptanceNote)
        val withMeters = apply(confirmed, OperationsAction.RecordInitialMeters(ParticipantLeaseId, 0, 0))
        val complete = OperationsAction.ConfirmHandover(ParticipantLeaseId, withMeters.leaseHold!!.id, true)
        assertEquals(OperationFeedback.Conflict, apply(withMeters, complete).feedback)
        val active = apply(withMeters, complete.copy(externalNote = "Đã bàn giao tại phòng"))
        assertEquals(LeaseStatus.Active, active.lease?.status)
        assertEquals("Đã bàn giao tại phòng", active.leaseHold?.externalHandoverNote)
    }

    private fun draft(linked: Boolean = true) = OperationsUiState(
        leases = listOf(OperationLease(
            ParticipantLeaseId, "Người thuê thử", "Nhà thử", "P.001", "08/12/2026", 4_200_000, LeaseStatus.Draft, linked,
            plannedStartOn = LocalDate.of(2026, 12, 8), renterAccountId = mockInviteRecipient().accountId.takeIf { linked },
        )),
        selectedLeaseId = ParticipantLeaseId,
    )

    private fun offer(draft: OperationsUiState) = apply(apply(draft, OperationsAction.StartLeaseHold(ParticipantLeaseId)), offer)

    private fun apply(state: OperationsUiState, action: OperationsAction, host: Boolean = true, at: Instant = now) =
        reduceOperations(state, action, host, now = at)
}
