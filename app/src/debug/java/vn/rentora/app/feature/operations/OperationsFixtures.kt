package vn.rentora.app.feature.operations

import java.time.Duration
import java.time.Instant

internal fun createOperationsState(now: Instant) = OperationsUiState(
    leases = listOf(
        OperationLease("lease-302", "Lê Văn Hùng", "Nhà trọ Kim Hoa", "P.302", "01/07/2026", 3_800_000, LeaseStatus.Active),
        OperationLease("lease-201", "Phạm Thị Lan", "Nhà trọ Kim Hoa", "P.201", "01/09/2026", 3_500_000, LeaseStatus.Active, linked = false),
        OperationLease(ParticipantLeaseId, "Nguyễn Minh Anh", "Nhà trọ Kim Hoa", "P.301", "15/12/2026", 4_200_000, LeaseStatus.AwaitingHandover),
    ),
    agreements = listOf(
        OperationAgreement("lease-302", 1, 3_800_000, 3_800_000, "01/07/2026 – 31/12/2026", AgreementStatus.Accepted),
        OperationAgreement("lease-302", 2, 3_800_000, 3_800_000, "01/07/2026 – 31/12/2026", AgreementStatus.Accepted),
        OperationAgreement(ParticipantLeaseId, 1, 4_200_000, 4_200_000, "15/12/2026 – 14/06/2027", AgreementStatus.Accepted),
    ),
    leaseHolds = listOf(
        OperationLeaseHold("hold-301", ParticipantLeaseId, now.plus(Duration.ofHours(2)), LeaseHoldStatus.Confirmed, agreementVersion = 1),
    ),
    meters = listOf(
        OperationMeter("meter-301-electricity", ParticipantLeaseId, "P.301", MeterKind.Electricity, 1_260, 1_340, listOf(1_180, 1_260)),
        OperationMeter("meter-301-water", ParticipantLeaseId, "P.301", MeterKind.Water, 43, 47, listOf(39, 43)),
        OperationMeter("meter-302-electricity", "lease-302", "P.302", MeterKind.Electricity, 2_275, 2_345, listOf(2_190, 2_275)),
        OperationMeter("meter-302-water", "lease-302", "P.302", MeterKind.Water, 66, 69, listOf(63, 66)),
    ),
    invoices = listOf(
        OperationInvoice("inv-302-12", "lease-302", "P.302", "12/2026", 3_800_000, 150_000, 259_000, InvoiceStatus.TransferReported),
        OperationInvoice("inv-301-12", ParticipantLeaseId, "P.301", "12/2026", 4_200_000, 150_000, 190_000, InvoiceStatus.Issued),
        OperationInvoice("inv-201-12", "lease-201", "P.201", "12/2026", 3_500_000, 120_000, 200_000, InvoiceStatus.Draft),
    ),
    deposits = listOf(DepositEntry("deposit-302", "lease-302", "P.302", 3_800_000), DepositEntry("deposit-301", ParticipantLeaseId, "P.301", 4_200_000)),
    tickets = listOf(
        OperationTicket("ticket-301", ParticipantLeaseId, "Máy lạnh phòng ngủ không mát", "Máy lạnh chạy nhưng phòng vẫn nóng sau 30 phút.", "P.301", TicketStatus.InProgress, "Nhà trọ Kim Hoa", "Nguyễn Minh Anh", "Hôm nay, 08:30", "Ngày mai, 09:00"),
        OperationTicket("ticket-302", "lease-302", "Vòi nước nhà tắm bị rò", "Vòi nước nhỏ giọt khi đã khóa.", "P.302", TicketStatus.Submitted, "Nhà trọ Kim Hoa", "Lê Văn Hùng", "Hôm qua, 17:45"),
        OperationTicket("ticket-201", "lease-201", "Đèn hành lang không sáng", "Đã thay bóng và kiểm tra công tắc.", "P.201", TicketStatus.Resolved, "Nhà trọ Kim Hoa", "Phạm Thị Lan", "05/12/2026"),
    ),
    selectedLeaseId = "lease-302",
    selectedMeterId = "meter-301-electricity",
    selectedInvoiceId = "inv-302-12",
    invitationCode = "RENTORA-2026",
)
