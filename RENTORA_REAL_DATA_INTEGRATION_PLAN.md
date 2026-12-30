# Rentora — Tích hợp dữ liệu Android

Phase 02 dùng [hợp đồng đã triển khai](supabase/tests/db09/API_PERMISSIONS.md), [quyền G02 và quy tắc nghiệp vụ](RENTORA_SYSTEM_DESIGN.md) và [phiên Phase 01](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md). Xem [cách kiểm tra Dev](README.md#dữ-liệu-thật-mvp-1-trên-dev) và [kết quả theo màn hình](RENTORA_IMPLEMENTATION_PROGRESS.md#s01s22).

## Kiến trúc và ranh giới

- `RentoraAppViewModel` nhận `SupabaseDataApi`, `RoomPublicCache` và `SelectedMedia` qua Hilt. `RentoraApp` dựng ViewModel theo vòng đời phiên. Dev dùng `DevMarketplace` và `DevManagement`. Chỉ Debug có cấu hình `disabled` hoặc kịch bản QA chỉ định mới chọn dữ liệu mẫu cho các màn này. Lỗi thật được hiển thị để thử lại.
- [DataApi.kt](core/network/src/main/java/vn/rentora/core/network/DataApi.kt) dùng lại Supabase Kotlin/Ktor, schema `api`, khóa công khai và JWT của phiên gốc khi cần. [RentoraApi.kt](app/src/main/java/vn/rentora/app/data/RentoraApi.kt) kiểm phiên trước/sau yêu cầu, tham số `p_*`, trang, kết quả lệnh và khóa lặp. Chỉ dùng `account_id` Rentora cho thành viên, tách khỏi UUID Auth. Máy chủ quyết định quyền ở từng lần đọc/ghi.
- DTO JSON được chuyển tại lớp dữ liệu sang trạng thái bất biến. Dùng UUID chuẩn, VND `Long`, tổng tài chính `BigInteger`, m² `BigDecimal`, ngày `LocalDate` và thời điểm có offset quy về cùng mốc thời gian. Khoảng thống kê tháng theo `Asia/Ho_Chi_Minh` từ đầu tháng đến trước đầu tháng kế. Trường thiếu quyền, phí chưa xác định và thông tin thiếu không được tính là số 0.
- HTTP 401/403/404, xung đột 409, sai dữ liệu hoặc con trỏ, hạn mức 429, mất mạng và lỗi dịch vụ được ánh xạ ở biên dữ liệu. Hủy coroutine được truyền tiếp. Chủ thể thay đổi, đăng xuất hoặc tài khoản bị hạn chế làm mất phạm vi cũ. Màn hình riêng đọc lại khi trở về. Phản hồi muộn không được gán cho phiên mới.

## Phase 02 · MVP 1

| Màn hình | Repository và nguồn quyết định |
| --- | --- |
| S01, S02 | `DevMarketplace` đọc `areas`, `amenities`, `search_listings`. Giữ nguyên thứ tự, truyền nguyên con trỏ và bỏ ID trùng. Thay bộ lọc hủy lượt trước. RPC chưa nhận từ khóa nên Android lọc tiêu đề và địa bàn không dấu trên các trang tải tiếp. Giá trần mở gửi null. |
| S03 | `listing_detail` công khai, ảnh qua `get-media-url`. Hiển thị diện tích, cọc, phí, tổng cố định và huy hiệu từ projection. Không suy ra địa chỉ chính xác hoặc liên hệ. Giữ cổng đăng nhập cho thao tác riêng. |
| S06 | `my_favorites` theo `listing_id` tăng dần, 50 dòng/trang. `set_favorite` rồi đọc lại. Tin ẩn còn ID để gỡ và không hiện nội dung. |
| S07 | `DevManagement` chọn nhà trong `list_properties` và chỉ đọc phần được cấp từ `property_stats`. Phòng đang hoạt động không chứng minh còn trống. Chưa mở tác vụ vận hành Phase 04. |
| S08 | `get_property`, `list_rooms` hoặc `room_references`, `get_property_members`, `create_property`, `update_property`, `save_room`, `archive_asset`, `change_property_membership`. Chủ nhà quản lý thành viên. Quyền phòng, tin, tài chính độc lập. Chỉ có quyền tin thì chỉ nhận tham chiếu phòng. |
| S09 | `list_managed_listings`, `get_managed_listing`, `save_listing`, `submit_listing`, `pause_listing`, `archive_listing`. Tạo nháp theo nhà/phòng, gắn ảnh theo thứ tự, dùng ảnh đầu làm bìa, giữ dòng phí ngoài biểu mẫu. Máy chủ xét chuyển trạng thái và duyệt lại khi sửa nội dung. |
| S21 | `submit_report`, `list_my_reports`, `submit_verification`, `list_property_verifications`. Chứng từ theo phạm vi nhà hoặc tin, chỉ hiển thị trạng thái và dữ liệu được phép. S22 thuộc backend. |

## Phân trang, lưu tạm và ghi

- Room chỉ giữ một trang đầu công khai không lọc cùng danh mục trong `noBackupFilesDir`. TTL 5 phút và lọc lại hạn tin khi đọc. Chỉ lưu trường trong danh sách cho phép, không lưu URL ký, JWT, cursor hay dữ liệu tài khoản. Đây là ảnh chụp ngoại tuyến, có thể chậm hơn thời điểm ẩn tin. Xem chi tiết và ghi cần mạng.
- Dữ liệu đã lưu, nhà, quyền, báo cáo và khóa lệnh nằm trong bộ nhớ theo phiên. Khi quyền bị từ chối, loại dữ liệu liên quan và đọc lại phạm vi. Đổi chế độ tìm phòng/cho thuê chỉ đổi giao diện. Không dùng cache quyết định quyền.
- Giữ khóa cho từng RPC và payload trong cùng thao tác, kể cả khi mất phản hồi. Chặn gửi đồng thời. Dùng phiên bản máy chủ cho lệnh tiếp theo, đọc lại khi xung đột. Nháp đã tạo được dùng tiếp nếu thay ảnh lỗi trong cùng biểu mẫu. Không có hàng đợi ghi ngoại tuyến. Sau khi mất tiến trình cần đọc lại trước khi bắt đầu lệnh mới.
- `begin_upload` cấp đường dẫn tạm có hạn, tải vào bucket riêng không ghi đè, `finalize-media` kiểm nội dung rồi mới gắn tài sản ready. Ảnh phải qua URL ký mới theo quyền hiện hành. URL đã cấp có thể còn dùng được đến khi hết hạn. Android không giữ khóa quản trị.

## Điều kiện chuyển tiếp

- **Phase 03** dùng lại biên phiên và hợp đồng trên cho hội thoại, tin nhắn, lịch xem, yêu cầu thuê và thông báo. Cần kiểm bắt kịp theo sequence, quyền Realtime riêng và đọc lại sau khi thu hồi quyền. Chưa bật gửi thật.
- **Phase 04** nối hợp đồng thuê, giữ chỗ, bàn giao, hóa đơn, thực thu, cọc, bảo trì, gia hạn, trả phòng và quyết toán. Giữ các ràng buộc giao dịch/phiên bản trong [kế hoạch DB](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md). Khi mở chuyển chủ theo OD-04a phải có AAL2 và bên nhận chấp thuận. S08 hiện chỉ quản lý thành viên.
- Trước pilot cần danh mục địa bàn đã duyệt, chính sách OD-02a/OD-04a và các điều kiện vận hành liên quan. Địa bàn và bằng chứng tổng hợp chỉ phục vụ nghiệm thu Dev. Không đổi giới hạn bản đồ OD-01a. Các hạng mục Auth hoãn, lịch worker, email mời và FCM thật theo quyết định đã ghi riêng.
