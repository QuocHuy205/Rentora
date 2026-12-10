package vn.rentora.app.feature.operations

import java.time.Instant

internal fun OperationsUiState.proposeCheckout(
    scopedLease: OperationLease?,
    action: OperationsAction.ProposeCheckout,
): OperationsUiState {
    val target = scopedLease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.AccessDenied)
    val date = parseOperationDate(action.date) ?: return failure(OperationFeedback.Invalid)
    if (target.plannedStartOn?.let { date < it } == true || action.note.length > 500) return failure(OperationFeedback.Invalid)
    val previous = checkouts[target.id]
    if (target.status != LeaseStatus.Active || previous?.version != action.expectedVersion ||
        (previous != null && previous.status != CheckoutStatus.Proposed)
    ) return failure(OperationFeedback.Conflict)
    val proposal = CheckoutProposal(date.toString(), action.note.trim(), CheckoutStatus.Proposed, version = (previous?.version ?: 0) + 1)
    return copy(checkouts = checkouts + (target.id to proposal)).saved()
}

internal fun OperationsUiState.scheduleCheckout(action: OperationsAction.ScheduleCheckout): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId && it.status == LeaseStatus.Active }
        ?: return failure(OperationFeedback.Unavailable)
    val pending = checkouts[target.id]?.takeIf { it.version == action.expectedVersion }
        ?: return failure(OperationFeedback.Conflict)
    return when (pending.status) {
        CheckoutStatus.Proposed -> copy(checkouts = checkouts + (target.id to pending.copy(status = CheckoutStatus.Scheduled))).saved()
        CheckoutStatus.Scheduled -> saved()
        CheckoutStatus.OccupancyEnded -> failure(OperationFeedback.Conflict)
    }
}

internal fun OperationsUiState.acknowledgeCheckout(
    scopedLease: OperationLease?,
    action: OperationsAction.AcknowledgeCheckout,
    now: Instant,
): OperationsUiState {
    val target = scopedLease?.takeIf { it.id == action.leaseId && it.linked }
        ?: return failure(OperationFeedback.AccessDenied)
    val pending = checkouts[target.id]?.takeIf { it.version == action.expectedVersion }
        ?: return failure(OperationFeedback.Conflict)
    if (pending.renterAcknowledgedAt != null && pending.status != CheckoutStatus.Proposed) return saved()
    if (target.status != LeaseStatus.Active || pending.status != CheckoutStatus.Scheduled) return failure(OperationFeedback.Conflict)
    return copy(checkouts = checkouts + (target.id to pending.copy(renterAcknowledgedAt = now))).saved()
}

internal fun OperationsUiState.finishOccupancy(action: OperationsAction.FinishOccupancy, now: Instant): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    val pending = checkouts[target.id]?.takeIf { it.version == action.expectedVersion }
        ?: return failure(OperationFeedback.Conflict)
    if (!action.handoverComplete) return failure(OperationFeedback.Conflict)
    val evidence = action.externalEvidence?.trim()
    if (target.linked) {
        if (evidence != null || pending.renterAcknowledgedAt == null) return failure(OperationFeedback.Conflict)
    } else if (evidence.isNullOrEmpty() || evidence.length > MaxExternalEvidence) {
        return failure(OperationFeedback.Invalid)
    }
    if (target.status == LeaseStatus.Ended && pending.status == CheckoutStatus.OccupancyEnded && pending.externalEvidence == evidence) return saved()
    if (target.status != LeaseStatus.Active || pending.status != CheckoutStatus.Scheduled) return failure(OperationFeedback.Conflict)

    val finished = pending.copy(status = CheckoutStatus.OccupancyEnded, externalEvidence = evidence, finishedAt = now)
    return copy(
        leases = leases.map { if (it.id == target.id) it.copy(status = LeaseStatus.Ended) else it },
        agreements = agreements.map {
            if (it.leaseId == target.id && it.renewsVersion != null && it.status == AgreementStatus.Proposed) {
                it.copy(status = AgreementStatus.Superseded)
            } else it
        },
        checkouts = checkouts + (target.id to finished),
        leaseHolds = leaseHolds.map {
            if (it.leaseId == target.id && it.status == LeaseHoldStatus.Confirmed) it.copy(status = LeaseHoldStatus.Released) else it
        },
    ).saved()
}

internal fun OperationsUiState.prepareSettlement(leaseId: String, expected: SettlementSnapshot?): OperationsUiState {
    val target = lease?.takeIf { it.id == leaseId && it.status == LeaseStatus.Ended }
        ?: return failure(OperationFeedback.Conflict)
    val previous = settlements[target.id]
    if (previous != null && previous.terms() == settlementSnapshot(target.id, previous.version)) {
        return if (expected == null || expected == previous.terms()) saved() else failure(OperationFeedback.Conflict)
    }
    val snapshot = previewSettlement(target.id)
    if (expected != null && expected != snapshot) return failure(OperationFeedback.Conflict)
    val history = if (previous == null) settlementHistory
    else settlementHistory + (target.id to (settlementHistory[target.id].orEmpty() + previous))
    return copy(settlements = settlements + (target.id to snapshot), settlementHistory = history).saved()
}

internal fun OperationsUiState.recordExternalSettlement(action: OperationsAction.RecordExternalSettlement): OperationsUiState {
    val target = lease?.takeIf { it.id == action.leaseId } ?: return failure(OperationFeedback.Unavailable)
    if (target.linked) return failure(OperationFeedback.AccessDenied)
    val evidence = action.evidence.trim()
    if (evidence.isEmpty() || evidence.length > MaxExternalEvidence) return failure(OperationFeedback.Invalid)
    return confirmSettlement(target, action.expected, evidence)
}

internal fun OperationsUiState.confirmSettlement(
    target: OperationLease,
    expected: SettlementSnapshot,
    externalEvidence: String? = null,
): OperationsUiState {
    if (target.status != LeaseStatus.Ended) return failure(OperationFeedback.Conflict)
    val pending = settlements[target.id] ?: return failure(OperationFeedback.Unavailable)
    if (pending.terms() != expected) return failure(OperationFeedback.Conflict)
    if (pending.confirmed) return if (pending.externalEvidence == externalEvidence) saved() else failure(OperationFeedback.Conflict)
    if (expected != settlementSnapshot(target.id, expected.version)) return failure(OperationFeedback.Conflict)
    val confirmed = pending.copy(confirmed = true, externalEvidence = externalEvidence)
    return copy(settlements = settlements + (target.id to confirmed)).saved()
}

private fun SettlementSnapshot.terms() = copy(confirmed = false, externalEvidence = null)

internal fun OperationsUiState.previewSettlement(leaseId: String): SettlementSnapshot =
    settlementSnapshot(leaseId, (settlements[leaseId]?.version ?: 0) + 1)

private fun OperationsUiState.settlementSnapshot(leaseId: String, version: Int) = SettlementSnapshot(
    due = invoices.filter { it.leaseId == leaseId && it.status != InvoiceStatus.Draft }.sumOf(OperationInvoice::outstanding),
    refundableDeposit = deposits.filter { it.leaseId == leaseId }.sumOf(DepositEntry::amount),
    ledgerRevision = ledgerRevisions[leaseId] ?: 0,
    version = version,
)

private const val MaxExternalEvidence = 160
