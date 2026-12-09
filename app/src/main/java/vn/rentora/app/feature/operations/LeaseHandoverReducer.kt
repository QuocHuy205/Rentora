package vn.rentora.app.feature.operations

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

internal val MockHoldDuration: Duration = Duration.ofHours(24)

internal fun OperationsUiState.expireLeaseHolds(now: Instant): OperationsUiState {
    val due = leaseHolds.filter { it.status == LeaseHoldStatus.Held && !it.expiresAt.isAfter(now) }
    if (due.isEmpty()) return this
    val byLease = due.associateBy(OperationLeaseHold::leaseId)
    val expiredIds = due.map(OperationLeaseHold::id).toSet()
    return copy(
        leaseHolds = leaseHolds.map { if (it.id in expiredIds) it.copy(status = LeaseHoldStatus.Expired) else it },
        leases = leases.map {
            if (it.id in byLease && it.status == LeaseStatus.PendingTerms) it.copy(status = LeaseStatus.Draft) else it
        },
        agreements = agreements.map {
            if (it.status == AgreementStatus.Proposed && byLease[it.leaseId]?.agreementVersion == it.version) {
                it.copy(status = AgreementStatus.Expired)
            } else it
        },
    )
}

internal fun OperationsUiState.startLeaseHold(
    leaseId: String,
    now: Instant,
    canReserveRoom: (ApprovedLeaseRequest) -> Boolean,
): OperationsUiState {
    val target = lease?.takeIf { it.id == leaseId } ?: return failure(OperationFeedback.Unavailable)
    if (target.status != LeaseStatus.Draft || leaseHold?.status.reservesRoom()) return failure(OperationFeedback.Conflict)
    if (target.requestOrigin?.let(canReserveRoom) == false || roomReservedForAnotherLease(target)) {
        return failure(OperationFeedback.RoomUnavailable)
    }

    val hold = OperationLeaseHold(operationId(), leaseId, now.plus(MockHoldDuration))
    return copy(
        leases = leases.map { if (it == target) it.copy(status = LeaseStatus.PendingTerms) else it },
        leaseHolds = leaseHolds + hold,
    ).saved()
}

internal fun OperationsUiState.releaseLeaseHold(action: OperationsAction.ReleaseLeaseHold): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    val hold = leaseHold?.takeIf { it.id == action.holdId } ?: return failure(OperationFeedback.Conflict)
    if (hold.status == LeaseHoldStatus.Expired) return failure(OperationFeedback.HoldExpired)
    if ((target.status != LeaseStatus.PendingTerms && target.status != LeaseStatus.AwaitingHandover) || !hold.status.reservesRoom()) {
        return failure(OperationFeedback.Conflict)
    }
    val reason = action.reason.trim()
    if (reason.isEmpty() || reason.length > 160) return failure(OperationFeedback.Invalid)
    return copy(
        leases = leases.map { if (it == target) it.copy(status = LeaseStatus.Draft, currentAgreementVersion = null) else it },
        leaseHolds = leaseHolds.map { if (it == hold) it.copy(status = LeaseHoldStatus.Released, releaseReason = reason) else it },
        agreements = agreements.map {
            if (it.leaseId == target.id && it.version == hold.agreementVersion && it.status == AgreementStatus.Proposed) {
                it.copy(status = AgreementStatus.Superseded)
            } else it
        },
    ).saved()
}

internal fun OperationsUiState.proposeLeaseAgreement(action: OperationsAction.ProposeAgreement): OperationsUiState {
    val target = lease ?: return failure(OperationFeedback.Unavailable)
    val hold = leaseHold
    if (hold?.status == LeaseHoldStatus.Expired) return failure(OperationFeedback.HoldExpired)
    if (hold?.status != LeaseHoldStatus.Held || target.status != LeaseStatus.PendingTerms || agreement?.status == AgreementStatus.Proposed) {
        return failure(OperationFeedback.Conflict)
    }
    val term = action.term.trim()
    val startsOn = target.plannedStartOn ?: return failure(OperationFeedback.Invalid)
    if (action.rent !in 1..MaxMoney || action.deposit !in 0..MaxMoney ||
        term.length > 160 || action.lastDay < startsOn || action.lastDay == LocalDate.MAX
    ) {
        return failure(OperationFeedback.Invalid)
    }
    val version = (agreement?.version ?: 0) + 1
    val period = LeaseTerm(startsOn, action.lastDay.plusDays(1))
    val proposed = OperationAgreement(target.id, version, action.rent, action.deposit, term, AgreementStatus.Proposed, period = period)
    return copy(
        agreements = agreements + proposed,
        leaseHolds = leaseHolds.map { if (it == hold) it.copy(agreementVersion = version, period = period) else it },
    ).saved()
}

internal fun OperationsUiState.decideHeldAgreement(
    target: OperationLease?,
    offered: OperationAgreement?,
    version: Int,
    accept: Boolean,
    externalAcceptanceNote: String? = null,
): OperationsUiState {
    if (target == null) return failure(OperationFeedback.Unavailable)
    val hold = leaseHold
    if (hold?.status == LeaseHoldStatus.Expired) return failure(OperationFeedback.HoldExpired)
    if (hold?.status != LeaseHoldStatus.Held || target.status != LeaseStatus.PendingTerms || hold.agreementVersion != version ||
        offered?.status != AgreementStatus.Proposed || offered.version != version
    ) return failure(OperationFeedback.Conflict)

    if (!accept) return copy(agreements = agreements.map { if (it == offered) it.copy(status = AgreementStatus.Declined) else it }).saved()
    if (roomReservedForAnotherLease(target)) return failure(OperationFeedback.RoomUnavailable)
    return copy(
        leases = leases.map {
            if (it == target) it.copy(status = LeaseStatus.AwaitingHandover, rent = offered.rent, currentAgreementVersion = version) else it
        },
        agreements = agreements.map {
            if (it == offered) it.copy(status = AgreementStatus.Accepted, externalAcceptanceNote = externalAcceptanceNote) else it
        },
        leaseHolds = leaseHolds.map { if (it == hold) it.copy(status = LeaseHoldStatus.Confirmed) else it },
    ).saved()
}

internal fun OperationsUiState.recordExternalAcceptance(action: OperationsAction.RecordExternalAcceptance): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    if (target.linked) return failure(OperationFeedback.AccessDenied)
    val note = action.note.trim()
    if (note.isEmpty() || note.length > 160) return failure(OperationFeedback.Invalid)
    return decideHeldAgreement(target, agreement, action.version, accept = true, externalAcceptanceNote = note)
}

internal fun OperationsUiState.recordInitialMeters(action: OperationsAction.RecordInitialMeters): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    if (target.status != LeaseStatus.PendingTerms && target.status != LeaseStatus.AwaitingHandover && target.status != LeaseStatus.Draft) {
        return failure(OperationFeedback.Conflict)
    }
    if (action.electricity < 0 || action.water < 0) return failure(OperationFeedback.Invalid)
    val existing = meters.filter { it.leaseId == target.id }
    val electricity = existing.singleOrNull { it.kind == MeterKind.Electricity }
    val water = existing.singleOrNull { it.kind == MeterKind.Water }
    if (existing.isNotEmpty()) {
        return if (electricity?.opening == action.electricity && water?.opening == action.water) saved() else failure(OperationFeedback.Conflict)
    }
    val entries = listOf(
        OperationMeter(operationId(), target.id, target.room, MeterKind.Electricity, action.electricity, action.electricity),
        OperationMeter(operationId(), target.id, target.room, MeterKind.Water, action.water, action.water),
    )
    return copy(meters = meters + entries).saved()
}

internal fun OperationsUiState.hasInitialMeters(leaseId: String): Boolean =
    meters.filter { it.leaseId == leaseId }.map(OperationMeter::kind).toSet().containsAll(MeterKind.entries)

internal fun OperationsUiState.acknowledgeHandover(
    action: OperationsAction.AcknowledgeHandover,
    target: OperationLease?,
): OperationsUiState {
    if (target?.id != action.leaseId) return failure(OperationFeedback.AccessDenied)
    val hold = leaseHoldForHandover(target, action.holdId) ?: return failure(OperationFeedback.Conflict)
    if (!action.checklistComplete) return failure(OperationFeedback.Invalid)
    return copy(leaseHolds = leaseHolds.map { if (it == hold) it.copy(renterAcknowledged = true) else it }).saved()
}

internal fun OperationsUiState.confirmHandover(action: OperationsAction.ConfirmHandover): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    val hold = leaseHoldForHandover(target, action.holdId) ?: return failure(OperationFeedback.Conflict)
    val externalNote = action.externalNote?.trim().orEmpty()
    val hasAcceptance = if (target.linked) hold.renterAcknowledged else externalNote.isNotEmpty() && externalNote.length <= 160
    if (!action.checklistComplete || !hasAcceptance || !hasInitialMeters(target.id)) return failure(OperationFeedback.Conflict)
    if (leases.any { it.id != target.id && it.status == LeaseStatus.Active && it.sameRoomAs(target) }) {
        return failure(OperationFeedback.RoomStillOccupied)
    }
    if (roomReservedForAnotherLease(target)) return failure(OperationFeedback.RoomUnavailable)
    return copy(
        leases = leases.map { if (it == target) it.copy(status = LeaseStatus.Active) else it },
        leaseHolds = leaseHolds.map {
            if (it == hold && !target.linked) it.copy(externalHandoverNote = externalNote) else it
        },
    ).saved()
}

private fun OperationsUiState.leaseHoldForHandover(target: OperationLease, holdId: String): OperationLeaseHold? =
    leaseHold?.takeIf {
        it.id == holdId && it.leaseId == target.id && it.status == LeaseHoldStatus.Confirmed &&
            target.status == LeaseStatus.AwaitingHandover && agreement?.status == AgreementStatus.Accepted &&
            it.agreementVersion == agreement?.version
    }

internal fun OperationsUiState.roomReservedForAnotherLease(target: OperationLease): Boolean = leases.any { other ->
    other.id != target.id && other.sameRoomAs(target) && reservesRoom(other)
}

internal fun OperationsUiState.reservesRoom(lease: OperationLease): Boolean =
    lease.status != LeaseStatus.Ended && (lease.status == LeaseStatus.Active || lease.status == LeaseStatus.AwaitingHandover ||
        leaseHolds.any { it.leaseId == lease.id && it.status.reservesRoom() })

internal fun OperationLease.sameRoomAs(other: OperationLease): Boolean {
    val key = managedRoomRef
    val otherKey = other.managedRoomRef
    return if (key != null && otherKey != null) key == otherKey
    else property.equals(other.property, ignoreCase = true) && room.equals(other.room, ignoreCase = true)
}

private fun LeaseHoldStatus?.reservesRoom(): Boolean = this == LeaseHoldStatus.Held || this == LeaseHoldStatus.Confirmed
