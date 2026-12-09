package vn.rentora.app.feature.operations

import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal val BillingPeriodFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/uuuu")
private val BillingPeriodPattern = Regex("(?:0[1-9]|1[0-2])/20[0-9]{2}")

internal fun String.billingPeriodOrNull(): YearMonth? =
    trim().takeIf(BillingPeriodPattern::matches)?.let { YearMonth.parse(it, BillingPeriodFormat) }

internal fun OperationsUiState.lastIssuedPeriod(leaseId: String? = null): YearMonth? = invoices.asSequence()
    .filter { it.status != InvoiceStatus.Draft && (leaseId == null || it.leaseId == leaseId) }
    .mapNotNull { it.period.billingPeriodOrNull() }
    .maxOrNull()

internal val MeterKind.billingRate: Long get() = when (this) {
    MeterKind.Electricity -> 3_800L
    MeterKind.Water -> 25_000L
}

private fun OperationMeter.activeCharge() = MeterChargeLine(id, kind, start, current, kind.billingRate)

internal fun OperationMeter.cycleCharges(): List<MeterChargeLine> = closedCycleCharges + activeCharge()

internal fun OperationsUiState.billingAgreement(lease: OperationLease, period: YearMonth): OperationAgreement? {
    val month = LeaseTerm(period.atDay(1), period.plusMonths(1).atDay(1))
    val anchor = maxOf(month.startsOn, lease.plannedStartOn ?: month.startsOn)
    val agreementsInMonth = agreements.filter {
        it.leaseId == lease.id && it.status == AgreementStatus.Accepted && it.period?.overlaps(month) == true
    }
    // A billing month split across accepted terms requires a proration policy.
    val term = agreementsInMonth.mapNotNull(OperationAgreement::period).distinct().singleOrNull() ?: return null
    if (anchor < term.startsOn || anchor >= term.endsBefore) return null
    return agreementsInMonth.maxByOrNull(OperationAgreement::version)
}

internal fun OperationsUiState.meteredInvoiceSnapshot(agreement: OperationAgreement): MeteredInvoiceSnapshot? {
    val leaseMeters = meters.filter { it.leaseId == agreement.leaseId }.sortedBy { it.kind.ordinal }
    if (leaseMeters.size != MeterKind.entries.size ||
        leaseMeters.map(OperationMeter::kind).toSet().size != MeterKind.entries.size ||
        leaseMeters.any { !it.recordedInCycle }
    ) return null
    return MeteredInvoiceSnapshot(agreement.version, leaseMeters.flatMap(OperationMeter::cycleCharges))
}

internal fun OperationsUiState.storeReading(action: OperationsAction.StoreReading): OperationsUiState {
    val meter = meter ?: return failure(OperationFeedback.Unavailable)
    if (meter != action.meter || leases.none { it.id == meter.leaseId && it.status == LeaseStatus.Active }) {
        return failure(OperationFeedback.Conflict)
    }
    if (action.value < 0 || (!action.replacedMeter && action.value < meter.current)) return failure(OperationFeedback.Invalid)
    if (action.value == meter.current && meter.recordedInCycle && !action.replacedMeter) return saved()
    val history = (meter.history + meter.current).takeLast(24)
    val next = if (action.replacedMeter) {
        meter.copy(
            id = operationId(),
            start = action.value,
            current = action.value,
            history = history,
            recordedInCycle = false,
            closedCycleCharges = meter.cycleCharges(),
        )
    } else {
        meter.copy(current = action.value, history = history, recordedInCycle = true)
    }
    return copy(meters = meters.map { if (it == meter) next else it }, selectedMeterId = next.id).saved()
}

internal fun OperationsUiState.draftInvoice(action: OperationsAction.DraftInvoice): OperationsUiState {
    val target = lease?.takeIf { it.status == LeaseStatus.Active && (action.leaseId == null || it.id == action.leaseId) }
        ?: return failure(OperationFeedback.Unavailable)
    val period = action.period.billingPeriodOrNull() ?: return failure(OperationFeedback.Invalid)
    if (action.rent !in 1..MaxMoney || action.service !in 0..MaxMoney || action.utilities !in 0..MaxMoney) {
        return failure(OperationFeedback.Invalid)
    }
    val canonicalPeriod = period.format(BillingPeriodFormat)
    val leaseInvoices = invoices.filter { it.leaseId == target.id }
    val existing = leaseInvoices.firstOrNull { it.period == canonicalPeriod }
    if (existing != null && existing.status != InvoiceStatus.Draft || action.draftId != null && existing?.id != action.draftId) {
        return failure(OperationFeedback.BillingPeriodConflict)
    }

    val metered = meters.any { it.leaseId == target.id }
    val snapshot = if (metered) {
        if (lastIssuedPeriod(target.id)?.let { period <= it } == true || leaseInvoices.any { it.status == InvoiceStatus.Draft && it.id != existing?.id }) {
            return failure(OperationFeedback.BillingPeriodConflict)
        }
        val agreement = billingAgreement(target, period) ?: return failure(OperationFeedback.BillingAgreementConflict)
        val fresh = meteredInvoiceSnapshot(agreement) ?: return failure(OperationFeedback.IncompleteMeterReadings)
        if (fresh != action.meteredSnapshot || fresh.total != action.utilities || agreement.rent != action.rent) {
            return failure(OperationFeedback.StaleMeteredInvoice)
        }
        fresh
    } else {
        if (action.meteredSnapshot != null || existing?.meteredSnapshot != null) return failure(OperationFeedback.StaleMeteredInvoice)
        null
    }

    if (existing != null) {
        val updated = existing.copy(rent = action.rent, service = action.service, utilities = action.utilities, meteredSnapshot = snapshot)
        if (action.draftId == null && updated != existing) return failure(OperationFeedback.BillingPeriodConflict)
        return copy(invoices = invoices.map { if (it == existing) updated else it }, selectedInvoiceId = existing.id).saved()
    }
    val draft = OperationInvoice(
        operationId(), target.id, target.room, canonicalPeriod, action.rent, action.service, action.utilities,
        InvoiceStatus.Draft, meteredSnapshot = snapshot,
    )
    return copy(invoices = invoices + draft, selectedInvoiceId = draft.id).saved()
}

internal fun OperationsUiState.issueInvoice(expected: OperationInvoice): OperationsUiState {
    val draft = invoice ?: return failure(OperationFeedback.Unavailable)
    if (expected.status != InvoiceStatus.Draft || draft != expected) return failure(OperationFeedback.Conflict)
    val target = leases.firstOrNull { it.id == draft.leaseId && it.status == LeaseStatus.Active }
        ?: return failure(OperationFeedback.Unavailable)
    val metered = draft.meteredSnapshot
    if (metered != null) {
        val period = draft.period.billingPeriodOrNull() ?: return failure(OperationFeedback.Invalid)
        if (lastIssuedPeriod(target.id)?.let { period <= it } == true) return failure(OperationFeedback.BillingPeriodConflict)
        val agreement = billingAgreement(target, period) ?: return failure(OperationFeedback.BillingAgreementConflict)
        if (metered != meteredInvoiceSnapshot(agreement) || agreement.rent != draft.rent) {
            return failure(OperationFeedback.StaleMeteredInvoice)
        }
    } else if (meters.any { it.leaseId == draft.leaseId }) {
        return failure(OperationFeedback.StaleMeteredInvoice)
    }
    val updatedMeters = if (metered == null) meters else meters.map {
        if (it.leaseId == target.id) it.copy(start = it.current, recordedInCycle = false, closedCycleCharges = emptyList()) else it
    }
    return copy(
        invoices = invoices.map { if (it.id == draft.id) it.copy(status = InvoiceStatus.Issued) else it },
        meters = updatedMeters,
    ).recordLedgerChange(target.id)
}
