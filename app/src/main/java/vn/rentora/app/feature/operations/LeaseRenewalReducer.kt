package vn.rentora.app.feature.operations

import java.time.LocalDate

internal fun OperationsUiState.proposeRenewal(action: OperationsAction.ProposeRenewal): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId && it.status == LeaseStatus.Active }
        ?: return failure(OperationFeedback.Unavailable)
    val current = currentAgreement ?: return failure(OperationFeedback.Unavailable)
    val currentPeriod = current.period ?: return failure(OperationFeedback.Unavailable)
    if (action.currentVersion != current.version || renewal?.status == AgreementStatus.Proposed) {
        return failure(OperationFeedback.Conflict)
    }
    if (action.rent !in 1..MaxMoney || action.lastDay < currentPeriod.endsBefore || action.lastDay == LocalDate.MAX) {
        return failure(OperationFeedback.Invalid)
    }
    val nextPeriod = LeaseTerm(currentPeriod.endsBefore, action.lastDay.plusDays(1))
    if (allocationFor(current) == null) return failure(OperationFeedback.Conflict)
    if (renewalOverlaps(target, nextPeriod)) return failure(OperationFeedback.RenewalScheduleConflict)
    val offered = OperationAgreement(
        leaseId = target.id,
        version = (agreement?.version ?: current.version) + 1,
        rent = action.rent,
        deposit = current.deposit,
        term = current.term,
        status = AgreementStatus.Proposed,
        period = nextPeriod,
        renewsVersion = current.version,
    )
    return copy(agreements = agreements + offered).saved()
}

internal fun OperationsUiState.recordExternalRenewalAcceptance(
    action: OperationsAction.RecordExternalRenewalAcceptance,
): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    if (target.linked) return failure(OperationFeedback.AccessDenied)
    val note = action.note.trim()
    if (note.isEmpty() || note.length > 160) return failure(OperationFeedback.Invalid)
    return decideRenewal(target.id, action.version, accept = true, evidence = note)
}

internal fun OperationsUiState.decideRenewal(
    leaseId: String,
    version: Int,
    accept: Boolean,
    evidence: String? = null,
): OperationsUiState {
    val target = lease?.takeIf { it.id == leaseId && it.status == LeaseStatus.Active }
        ?: return failure(OperationFeedback.Unavailable)
    val current = currentAgreement ?: return failure(OperationFeedback.Conflict)
    val offered = renewal?.takeIf {
        it.version == version && it.renewsVersion == current.version && it.status == AgreementStatus.Proposed
    } ?: return failure(OperationFeedback.Conflict)

    if (!accept) return copy(agreements = agreements.map {
        if (it == offered) it.copy(status = AgreementStatus.Declined) else it
    }).saved()

    val nextPeriod = offered.period?.takeIf { it.startsOn == current.period?.endsBefore }
        ?: return failure(OperationFeedback.Conflict)
    val allocation = allocationFor(current) ?: return failure(OperationFeedback.Conflict)
    val allocationPeriod = allocation.period ?: return failure(OperationFeedback.Conflict)
    if (renewalOverlaps(target, nextPeriod)) return failure(OperationFeedback.RenewalScheduleConflict)

    return copy(
        leases = leases.map { if (it.id == target.id) it.copy(currentAgreementVersion = version) else it },
        agreements = agreements.map {
            if (it == offered) it.copy(status = AgreementStatus.Accepted, externalAcceptanceNote = evidence) else it
        },
        leaseHolds = leaseHolds.map {
            if (it == allocation) {
                it.copy(agreementVersion = version, period = LeaseTerm(allocationPeriod.startsOn, nextPeriod.endsBefore))
            } else it
        },
    ).saved()
}

private fun OperationsUiState.allocationFor(current: OperationAgreement): OperationLeaseHold? {
    val currentPeriod = current.period ?: return null
    return leaseHolds.singleOrNull {
        it.leaseId == current.leaseId && it.status == LeaseHoldStatus.Confirmed && it.agreementVersion == current.version &&
            it.period != null && it.period.startsOn <= currentPeriod.startsOn && it.period.endsBefore == currentPeriod.endsBefore
    }
}

private fun OperationsUiState.renewalOverlaps(target: OperationLease, nextPeriod: LeaseTerm): Boolean = leases.any { other ->
    if (other.id == target.id || other.status == LeaseStatus.Ended || !other.sameRoomAs(target)) return@any false
    val reservations = leaseHolds.filter {
        it.leaseId == other.id && (it.status == LeaseHoldStatus.Held || it.status == LeaseHoldStatus.Confirmed)
    }
    if (reservations.isEmpty()) other.status == LeaseStatus.Active || other.status == LeaseStatus.AwaitingHandover
    else reservations.any { it.period?.overlaps(nextPeriod) != false }
}
