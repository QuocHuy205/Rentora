package vn.rentora.app.feature.connection

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import vn.rentora.app.R

internal fun initialConnectionData(): ConnectionData {
    val today = LocalDate.of(2026, 12, 7)
    val participants = setOf(ConnectionMode.Renter, ConnectionMode.Host)
    val hosts = setOf(ConnectionMode.Host)
    val renters = setOf(ConnectionMode.Renter)
    val studio = ConnectionListing(
        id = "bach-khoa",
        title = "Studio ban công, ĐH Bách Khoa",
        monthlyPrice = "4.200.000 đ/tháng",
        area = "Hai Bà Trưng",
        room = "P.301",
        property = "Nhà trọ Kim Hoa",
        image = R.drawable.rentora_room_bach_khoa,
        detailImage = R.drawable.connection_room_bach_khoa_details,
        managedRoom = ManagedRentalRoom("kim-hoa", "P.301", 4_200_000),
    )
    val note = "Em là sinh viên năm 4 ĐH Bách Khoa, sinh hoạt gọn gàng và muốn thuê ở lâu dài."
    val minh = Conversation(
        id = "minh",
        listing = studio,
        hostName = "Chú Minh",
        renterName = "Nguyễn Minh Anh",
        preview = "Chiều nay 14:30 cháu qua xem phòng P.301 nhé.",
        timeLabel = "10:42",
        subtitle = "Studio ban công thoáng · P.301",
        roles = participants,
        unread = 2,
        avatar = R.drawable.connection_portrait_minh,
        renterAccountId = "demo-account-minh",
        messages = listOf(
            ConnectionMessage(
                "1", ConnectionMode.Renter,
                "Cháu chào chú ạ. Phòng Studio ban công 4,2 triệu còn trống từ 15/12 đúng không ạ?",
                LocalTime.of(10, 35), Delivery.Seen,
            ),
            ConnectionMessage(
                "2", ConnectionMode.Host,
                "Đúng rồi cháu, phòng P.301 đang dọn dẹp lại, 15/12 vào ở được ngay.",
                LocalTime.of(10, 38),
            ),
            ConnectionMessage(
                "3", ConnectionMode.Renter,
                "Dạ chiều nay 14:30\ncháu qua xem phòng ạ.",
                LocalTime.of(10, 42), Delivery.Failed,
            ),
        ),
    )
    val hoa = Conversation(
        id = "hoa",
        listing = ConnectionListing(
            "cau-giay", "Phòng trọ khép kín, ngõ 68 Cầu Giấy", "3.500.000 đ/tháng",
            "Cầu Giấy", "P.105", "Nhà trọ Cầu Giấy",
        ),
        hostName = "Cô Hoa",
        renterName = "Nguyễn Minh Anh",
        preview = "Phòng này có chỗ để xe máy miễn phí dưới tầng 1 ạ.",
        timeLabel = "Hôm qua",
        subtitle = "Phòng trọ khép kín, ngõ 68 Cầu Giấy",
        roles = renters,
    )
    val tuan = Conversation(
        id = "tuan",
        listing = ConnectionListing(
            "hoang-cau", "Căn hộ mini bếp riêng, gần hồ Hoàng Cầu", "5.400.000 đ/tháng",
            "Đống Đa", "P.202", "Căn hộ Hoàng Cầu",
        ),
        hostName = "Anh Tuấn",
        renterName = "Nguyễn Minh Anh",
        preview = "Bạn: Dạ em cảm ơn anh, để em cân nhắc thêm ạ.",
        timeLabel = "04/12",
        subtitle = "Căn hộ mini bếp riêng, gần hồ Hoàng Cầu",
        roles = renters,
        messages = listOf(
            ConnectionMessage("1", ConnectionMode.Renter, "Dạ em cảm ơn anh, để em cân nhắc thêm ạ.", LocalTime.of(17, 10)),
        ),
        access = ConversationAccess.Closed,
    )
    val minhKhai = tuan.copy(
        id = "minh-khai",
        listing = ConnectionListing(
            "minh-khai", "Căn hộ mini bếp riêng, thang máy Minh Khai", "4.600.000 đ/tháng",
            "Hai Bà Trưng", "P.203", "Căn hộ Minh Khai",
        ),
        preview = "",
        timeLabel = "",
        subtitle = "Căn hộ mini bếp riêng, thang máy Minh Khai",
        messages = emptyList(),
        access = ConversationAccess.Open,
    )
    val bao = Conversation(
        id = "bao",
        listing = studio.copy(room = "P.302", managedRoom = ManagedRentalRoom("kim-hoa", "P.302", 3_800_000)),
        hostName = "Chú Minh",
        renterName = "Trần Quốc Bảo",
        preview = note,
        timeLabel = "09:40",
        subtitle = "Studio ban công thoáng · P.302",
        roles = hosts,
        renterAccountId = "demo-account-bao",
    )
    val linh = bao.copy(
        id = "linh",
        listing = studio.copy(id = "listing-204", room = "P.204", managedRoom = ManagedRentalRoom("kim-hoa", "P.204", 4_200_000)),
        renterName = "Ngô Hải Linh",
        preview = "",
        timeLabel = "",
        subtitle = "",
        renterAccountId = "demo-account-linh",
    )
    val proposedAt = LocalDateTime.of(today, LocalTime.of(14, 30))
    val reservedAt = LocalDateTime.of(today, LocalTime.of(18, 30))
    val earlier = today.minusDays(1).atTime(14, 30)
    val earlierSent = earlier.minusHours(3)
    val revoked = minh.copy(id = "access-revoked", preview = "", unread = 0, messages = emptyList(), access = ConversationAccess.Revoked)
    return ConnectionData(
        today = today,
        conversations = listOf(minh, hoa, tuan, bao, minhKhai, revoked, linh),
        viewings = listOf(
            ViewingAppointment(
                "LX-2048", minh.id, ConnectionMode.Renter, proposedAt,
                "Đi xem cùng 1 người bạn", LocalDateTime.of(today, LocalTime.of(10, 15)),
            ),
            ViewingAppointment(
                "LX-2047", minh.id, ConnectionMode.Renter, reservedAt,
                "", LocalDateTime.of(today, LocalTime.of(10, 10)), ViewingStatus.Confirmed, reservedAt,
                acceptedAt = today.atTime(10, 20),
            ),
            ViewingAppointment(
                "LX-2046", minh.id, ConnectionMode.Renter, earlier,
                "", earlierSent, ViewingStatus.Confirmed, earlier, acceptedAt = earlierSent.plusMinutes(15),
            ),
            ViewingAppointment(
                "LX-2045", minh.id, ConnectionMode.Renter, earlier.minusDays(1),
                "", earlierSent.minusDays(1), ViewingStatus.Expired, resolvedAt = earlier.minusDays(1),
            ),
            ViewingAppointment(
                "LX-2044", minh.id, ConnectionMode.Renter, earlier.minusDays(2),
                "", earlierSent.minusDays(2), ViewingStatus.Completed, earlier.minusDays(2),
                acceptedAt = earlierSent.minusDays(2).plusMinutes(15), resolvedAt = earlier.minusDays(2).plusMinutes(ViewingMinutes),
            ),
            ViewingAppointment(
                "LX-2043", minh.id, ConnectionMode.Renter, earlier.minusDays(3),
                "", earlierSent.minusDays(3), ViewingStatus.NoShow, earlier.minusDays(3),
                acceptedAt = earlierSent.minusDays(3).plusMinutes(15), resolvedAt = earlier.minusDays(3).plusMinutes(ViewingMinutes),
            ),
            ViewingAppointment(
                "LX-2042", minh.id, ConnectionMode.Renter, reservedAt.plusMinutes(15),
                "", LocalDateTime.of(today, LocalTime.of(10, 30)),
            ),
        ),
        requests = listOf(
            RentalRequest(
                "RQ-2048", bao.id, bao.renterName, "P.302", today.plusDays(8), 1, LeaseTerm.SixMonths,
                note, LocalDateTime.of(today, LocalTime.of(9, 40)),
                applicantAccountId = bao.renterAccountId,
                managedRoom = bao.listing.managedRoom,
            ),
            RentalRequest(
                "RQ-2046", linh.id, linh.renterName, "P.204", today.plusDays(10), 2, LeaseTerm.SixMonths,
                "", today.atTime(8, 30), RequestStatus.Approved, today.atTime(9, 0),
                applicantAccountId = linh.renterAccountId,
                managedRoom = linh.listing.managedRoom,
            ),
            RentalRequest(
                "RQ-2047", minh.id, minh.renterName, "P.301", today.plusDays(10), 1, LeaseTerm.SixMonths,
                "", earlierSent.minusDays(5), RequestStatus.Expired, earlier,
            ),
        ),
        notices = listOf(
            ConnectionNotice(
                "invoice-issued", NoticeType.Invoice, "Hóa đơn tháng 12 đã phát hành",
                "Hóa đơn tháng 12/2026 của P.301 đã sẵn sàng để xem.", "5 phút trước",
                OperationsNoticeTarget.Invoice("inv-301-12"), renters,
            ),
            ConnectionNotice(
                "maintenance-in-progress", NoticeType.Maintenance, "Đang xử lý yêu cầu bảo trì",
                "Yêu cầu sửa máy lạnh của P.301 đang được xử lý.", "10 phút trước",
                OperationsNoticeTarget.Maintenance("ticket-301"), renters,
            ),
            ConnectionNotice(
                "viewing-confirmed", NoticeType.Viewing, "Lịch xem phòng đã xác nhận",
                "Chú Minh xác nhận lịch xem P.301 lúc 18:30 hôm nay.", "15 phút trước",
                ConnectionRoute.Viewing("LX-2047"), participants,
            ),
            ConnectionNotice(
                "invoice-transfer-reported", NoticeType.Invoice, "Có báo chuyển khoản cho P.302",
                "Người thuê đã báo chuyển khoản cho hóa đơn tháng 12/2026.", "30 phút trước",
                OperationsNoticeTarget.Invoice("inv-302-12"), hosts,
            ),
            ConnectionNotice(
                "lease-awaiting-handover", NoticeType.LeaseHandover, "P.301 đang chờ bàn giao",
                "Xem hồ sơ bàn giao P.301 để theo dõi tiến độ.", "45 phút trước",
                OperationsNoticeTarget.LeaseHandover("lease-301"), renters,
            ),
            ConnectionNotice(
                "request-submitted", NoticeType.Request, "Yêu cầu thuê mới cho P.302",
                "Trần Quốc Bảo muốn chuyển vào từ 15/12 (1 người).", "1 giờ trước",
                ConnectionRoute.RentalRequest(), hosts,
            ),
            ConnectionNotice(
                "listing-review", NoticeType.Review, "Tin P.204 đang chờ duyệt",
                "Tin đăng đang được kiểm duyệt trước khi hiển thị.", "08:15 hôm nay", null, hosts,
            ),
            ConnectionNotice(
                "listing-unavailable", NoticeType.Unavailable, "Tin phòng không còn khả dụng",
                "Nội dung liên quan đã bị ẩn hoặc bạn không còn quyền truy cập.", "Hôm qua", null, participants,
                unread = false, today = false,
            ),
            ConnectionNotice(
                "connection-access-revoked", NoticeType.Unavailable, "Quyền truy cập hội thoại đã thay đổi",
                "Bạn không còn quyền mở hội thoại này.", "Hôm qua", ConnectionRoute.Chat(revoked.id), participants,
                unread = false, today = false,
            ),
        ),
    )
}
