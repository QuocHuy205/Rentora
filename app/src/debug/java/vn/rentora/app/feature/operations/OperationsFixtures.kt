package vn.rentora.app.feature.operations

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

private val DemoRenter = MockInviteRecipient("demo-account-minh", "minhanh@example.com")
private val StudioTerm = LeaseTerm(LocalDate.of(2026, 12, 15), LocalDate.of(2027, 6, 15))
private val Room302Term = LeaseTerm(LocalDate.of(2026, 7, 1), LocalDate.of(2027, 1, 1))
private val LanTerm = LeaseTerm(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 3, 1))

internal fun mockInviteRecipient(): MockInviteRecipient = DemoRenter

internal fun createOperationsState(now: Instant, scenario: String? = null) = OperationsUiState(
    leases = listOf(
        OperationLease("lease-302", "Lê Văn Hùng", "Nhà trọ Kim Hoa", "P.302", "01/07/2026", 3_800_000, LeaseStatus.Active,
            plannedStartOn = Room302Term.startsOn, currentAgreementVersion = 2, managedRoom = ManagedRoomRef("kim-hoa", "P.302")),
        OperationLease("lease-201", "Phạm Thị Lan", "Nhà trọ Kim Hoa", "P.201", "01/09/2026", 3_500_000, LeaseStatus.Active,
            linked = false, plannedStartOn = LanTerm.startsOn, currentAgreementVersion = 1, managedRoom = ManagedRoomRef("kim-hoa", "P.201")),
        OperationLease(ParticipantLeaseId, "Nguyễn Minh Anh", "Nhà trọ Kim Hoa", "P.301", "15/12/2026", 4_200_000, LeaseStatus.AwaitingHandover,
            renterAccountId = DemoRenter.accountId, plannedStartOn = StudioTerm.startsOn, currentAgreementVersion = 1,
            managedRoom = ManagedRoomRef("kim-hoa", "P.301")),
        OperationLease("lease-102-invite", "Nguyễn Minh Anh", "Nhà trọ Cầu Giấy", "P.102", "20/12/2026", 3_200_000, LeaseStatus.Draft,
            linked = false, plannedStartOn = LocalDate.of(2026, 12, 20), managedRoom = ManagedRoomRef("cau-giay", "P.102")),
    ),
    agreements = listOf(
        OperationAgreement("lease-302", 1, 3_800_000, 3_800_000, "", AgreementStatus.Accepted, period = Room302Term),
        OperationAgreement("lease-302", 2, 3_800_000, 3_800_000, "", AgreementStatus.Accepted, period = Room302Term),
        OperationAgreement("lease-201", 1, 3_500_000, 3_500_000, "", AgreementStatus.Accepted, period = LanTerm),
        OperationAgreement(ParticipantLeaseId, 1, 4_200_000, 4_200_000, "", AgreementStatus.Accepted, period = StudioTerm),
    ),
    leaseHolds = listOf(
        OperationLeaseHold("hold-301", ParticipantLeaseId, now.plus(Duration.ofHours(2)), LeaseHoldStatus.Confirmed, agreementVersion = 1, period = StudioTerm),
        OperationLeaseHold("hold-302", "lease-302", now, LeaseHoldStatus.Confirmed, agreementVersion = 2, period = Room302Term),
        OperationLeaseHold("hold-201", "lease-201", now, LeaseHoldStatus.Confirmed, agreementVersion = 1, period = LanTerm),
    ),
    meters = listOf(
        OperationMeter("meter-301-electricity", ParticipantLeaseId, "P.301", MeterKind.Electricity, 1_340, 1_340, listOf(1_180, 1_260), opening = 1_260),
        OperationMeter("meter-301-water", ParticipantLeaseId, "P.301", MeterKind.Water, 47, 47, listOf(39, 43), opening = 43),
        OperationMeter("meter-302-electricity", "lease-302", "P.302", MeterKind.Electricity, 2_345, 2_345, listOf(2_190, 2_275), opening = 2_275),
        OperationMeter("meter-302-water", "lease-302", "P.302", MeterKind.Water, 69, 69, listOf(63, 66), opening = 66),
    ),
    invoices = listOf(
        OperationInvoice("inv-302-12", "lease-302", "P.302", "12/2026", 3_800_000, 150_000, 259_000, InvoiceStatus.TransferReported),
        OperationInvoice("inv-301-12", ParticipantLeaseId, "P.301", "12/2026", 4_200_000, 150_000, 190_000, InvoiceStatus.Issued),
        OperationInvoice("inv-201-12", "lease-201", "P.201", "12/2026", 3_500_000, 120_000, 200_000, InvoiceStatus.Draft),
    ),
    deposits = listOf(DepositEntry("deposit-302", "lease-302", "P.302", 3_800_000), DepositEntry("deposit-301", ParticipantLeaseId, "P.301", 4_200_000)),
    tickets = listOf(
        OperationTicket(
            "ticket-301", ParticipantLeaseId, "Máy lạnh phòng ngủ không mát",
            "Máy lạnh chạy nhưng phòng vẫn nóng sau 30 phút.", "P.301", TicketStatus.InProgress,
            property = "Nhà trọ Kim Hoa", author = "Nguyễn Minh Anh", visitLabel = "Ngày mai, 09:00",
            openedByAccountId = DemoRenter.accountId, version = 3,
            timeline = ticketTimeline(now, TicketActor.Renter, 6, TicketStatus.Acknowledged, TicketStatus.InProgress),
        ),
        OperationTicket(
            "ticket-302", "lease-302", "Vòi nước nhà tắm bị rò", "Vòi nước nhỏ giọt khi đã khóa.",
            "P.302", TicketStatus.Submitted, property = "Nhà trọ Kim Hoa", author = "Lê Văn Hùng", hasFixturePhoto = true,
            timeline = ticketTimeline(now, TicketActor.Renter, 24),
        ),
        OperationTicket(
            "ticket-201", "lease-201", "Đèn hành lang không sáng", "Đã thay bóng và kiểm tra công tắc.",
            "P.201", TicketStatus.Resolved, property = "Nhà trọ Kim Hoa", author = "Phạm Thị Lan", version = 4,
            timeline = ticketTimeline(now, TicketActor.Host, 72, TicketStatus.Acknowledged, TicketStatus.InProgress, TicketStatus.Resolved),
        ),
    ),
    selectedLeaseId = "lease-302",
    selectedMeterId = "meter-301-electricity",
    selectedInvoiceId = "inv-302-12",
).let { state ->
    if (scenario == "operations-hold-expired") state.withExpiringHold(now) else state
}

private fun OperationsUiState.withExpiringHold(now: Instant): OperationsUiState {
    val target = leases.first { it.id == "lease-102-invite" }
    val period = LeaseTerm(LocalDate.of(2026, 12, 20), LocalDate.of(2027, 6, 20))
    val proposal = OperationAgreement(target.id, 1, target.rent, target.rent, "Giữ yên tĩnh sau 22 giờ.", AgreementStatus.Proposed, period = period)
    val hold = OperationLeaseHold("hold-102-expiring", target.id, now.plusSeconds(2), agreementVersion = proposal.version, period = period)
    return copy(
        leases = leases.map { if (it.id == target.id) it.copy(status = LeaseStatus.PendingTerms) else it },
        agreements = agreements + proposal,
        leaseHolds = leaseHolds + hold,
    )
}

private fun ticketTimeline(now: Instant, openedBy: TicketActor, hoursAgo: Long, vararg updates: TicketStatus): List<TicketEvent> {
    val openedAt = now.minus(Duration.ofHours(hoursAgo))
    val statuses = listOf(TicketStatus.Submitted) + updates
    return statuses.mapIndexed { index, status ->
        TicketEvent.Transition(
            openedAt.plus(Duration.ofHours(index.toLong())),
            if (index == 0) openedBy else TicketActor.Host,
            status,
            statuses.getOrNull(index - 1),
        )
    }
}
