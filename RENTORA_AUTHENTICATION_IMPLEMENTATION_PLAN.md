# Kế hoạch tích hợp Authentication

Áp dụng cho Rentora-Dev. Foundation đã đóng. Backend Hosted có 59 migration, 144 hợp đồng API và 12 nhóm nghiệm thu đại diện đạt. [Tiến độ](RENTORA_IMPLEMENTATION_PROGRESS.md) và [thiết kế hệ thống](RENTORA_SYSTEM_DESIGN.md) ghi bằng chứng và các hợp đồng đã duyệt.

| Mốc | Phạm vi | Điều kiện nghiệm thu |
| --- | --- | --- |
| AUTH-01 | Dùng Supabase Kotlin Auth và Keystore hiện có. Xác minh phiên với Auth và đọc `api.me`. Lưu hồ sơ qua `api.upsert_profile` với version và khóa idempotency. Gắn điều hướng và trạng thái riêng tư với vòng đời phiên. | Kiểm khởi động, khôi phục, refresh, hết hạn/thu hồi, lỗi mạng, hồ sơ thiếu, tài khoản hạn chế, chuyển tài khoản và khởi tạo lại tiến trình. AVD và JWT Dev thật xác nhận ranh giới Auth user / Rentora account. |
| AUTH-02 | Đăng ký, xác minh, đăng nhập bằng email, khôi phục mật khẩu và callback Android. | Dùng hộp thư đủ điều kiện nhận thư thật trên Dev và kiểm toàn bộ đường đi. Xác nhận hộp thư đủ điều kiện với SMTP mặc định hoặc quyết định SMTP riêng trước nghiệm thu. Giữ Confirm email. Fixture xác nhận bằng Admin chỉ phục vụ kiểm thử phiên. |
| AUTH-03 | Đưa Google OAuth, PKCE, xử lý callback, Android App Links và liên kết danh tính vào luồng ứng dụng. | Kiểm callback hợp lệ, sai, hết hạn và phát lại. Xác minh App Links cho đúng variant. Liên kết dựa trên phiên và bằng chứng provider theo hợp đồng đã duyệt. |
| AUTH-04 | Vòng đời tài khoản, luồng bảo mật còn lại và nghiệm thu Authentication. | Kiểm từng quyền theo trạng thái, AAL2 khi hợp đồng yêu cầu, thu hồi phiên, cách ly dữ liệu và AC-02. Ghi từng giới hạn còn lại trước khi sang Real Data Integration. |

Supabase là nguồn phiên và định danh. Điều hướng riêng tư chỉ mở sau khi backend trả tài khoản active. Hồ sơ chưa điền có thể hoàn tất qua RPC hiện có. Phiên chưa xác minh hoặc lỗi mạng vẫn truy cập khám phá công khai. Chế độ Người thuê/Chủ trọ chỉ chọn giao diện. Kho dữ liệu nghiệp vụ tiếp tục dùng mock, còn màn hình xem/sửa hồ sơ dùng dữ liệu Dev trong phiên thật. Smoke bằng tài khoản tổng hợp riêng, với credential quản trị chỉ ở máy kiểm thử.

AUTH-01 theo dõi trạng thái của một SDK client. SDK tự refresh và lưu bản xoay token bằng Keystore hiện có. App kiểm Auth user và `api.me` qua mạng với token của đúng phiên phát sinh yêu cầu. Đăng xuất xóa phiên trên thiết bị trước, rồi yêu cầu thu hồi phiên từ xa nếu kết nối cho phép. Điều hướng riêng tư và thao tác chờ xác thực được quản lý trong bộ nhớ theo vòng đời phiên. [Session status](https://supabase.com/docs/reference/kotlin/auth-onauthstatechange) · [Retrieve user](https://supabase.com/docs/reference/kotlin/auth-getuser) · [Session lifecycle](https://supabase.com/docs/guides/auth/sessions)
