# Kế hoạch tích hợp Authentication

Áp dụng cho Rentora-Dev. Foundation đã đóng. Backend Hosted có 59 migration, 144 hợp đồng API và 12 nhóm nghiệm thu đại diện đạt. [Tiến độ](RENTORA_IMPLEMENTATION_PROGRESS.md) và [thiết kế hệ thống](RENTORA_SYSTEM_DESIGN.md) ghi bằng chứng và các hợp đồng đã duyệt.

| Mốc | Phạm vi | Điều kiện nghiệm thu |
| --- | --- | --- |
| AUTH-01 | Dùng Supabase Kotlin Auth và Keystore hiện có. Xác minh phiên với Auth và đọc `api.me`. Lưu hồ sơ qua `api.upsert_profile` với version và khóa idempotency. Gắn điều hướng và trạng thái riêng tư với vòng đời phiên. | Kiểm khởi động, khôi phục, refresh, hết hạn/thu hồi, lỗi mạng, hồ sơ thiếu, tài khoản hạn chế, chuyển tài khoản và khởi tạo lại tiến trình. AVD và JWT Dev thật xác nhận ranh giới Auth user / Rentora account. |
| AUTH-02 | Đăng ký, xác minh, đăng nhập bằng email, khôi phục mật khẩu và callback Android. | Dùng hộp thư đủ điều kiện nhận thư thật trên Dev và kiểm toàn bộ đường đi. Xác nhận hộp thư đủ điều kiện với SMTP mặc định hoặc quyết định SMTP riêng trước nghiệm thu. Giữ Confirm email. Fixture xác nhận bằng Admin chỉ phục vụ kiểm thử phiên. |
| AUTH-03 | Đưa Google OAuth, PKCE, xử lý callback, Android App Links và liên kết danh tính vào luồng ứng dụng. | Kiểm callback hợp lệ, sai, hết hạn và phát lại. Xác minh App Links cho đúng variant. Liên kết dựa trên phiên và bằng chứng provider theo hợp đồng đã duyệt. |
| AUTH-04 | Vòng đời tài khoản, luồng bảo mật còn lại và nghiệm thu Authentication. | Kiểm từng quyền theo trạng thái, AAL2 khi hợp đồng yêu cầu, thu hồi phiên, cách ly dữ liệu và AC-02. Ghi từng giới hạn còn lại trước khi sang Real Data Integration. |

### AUTH-03 trên Debug Dev

`SupabaseInteractiveAuth` kế thừa bộ điều phối AUTH-02. Google dùng `getOAuthUrl` của SDK và trình duyệt ngoài. Trước khi mở trình duyệt, lưu loại luồng, dấu kiểm verifier, hạn chờ cục bộ 10 phút và đích giao diện cho phép vào Keystore-backed storage. Mã trả về chịu giới hạn riêng của [Supabase PKCE](https://supabase.com/docs/guides/auth/sessions/pkce-flow). Chỉ đổi mã một lần trên thiết bị khởi tạo. Trình xử lý dùng chung từ chối URI sai, verifier khác và giao dịch không còn hiệu lực. Đăng nhập chỉ diễn ra ở phiên khách. Xác thực lại dùng giao dịch riêng của AUTH-04. Google yêu cầu danh tính Google đã xác nhận, email kiểm tra đúng người nhận, còn recovery không nhập phiên vào SDK dùng chung.

[Supabase Auth quản lý liên kết danh tính](https://supabase.com/docs/guides/auth/auth-identity-linking). Android không so email nhập tay để gộp tài khoản và không tạo account riêng. DB-02 ràng buộc `private.accounts.auth_user_id UNIQUE` và bootstrap `ON CONFLICT DO NOTHING`. Sau khi AUTH-01 xác minh user và `api.me`, chỉ khôi phục màn hình tương ứng với đúng user. Thao tác lưu phòng cần người dùng bấm lại. Kiểm tra Google lặp lại và kiểm tra hai provider cùng một tài khoản là hai bằng chứng riêng.

**Google OAuth Hosted Dev PASS** sau `eb3691a`. Hai lượt qua trình duyệt, callback Debug và `api.me` trả cùng cặp Auth user / Rentora account qua một lần đăng xuất.

### Nghiệm thu email và liên kết trên Hosted

Chủ dự án hoãn ba hạng mục dưới đây. [Bằng chứng trước Phase 01](RENTORA_IMPLEMENTATION_PROGRESS.md#nghiệm-thu-hosted-auth-02-và-auth-03) vẫn giữ nguyên. Chỉ chạy tiếp theo yêu cầu.

| Hạng mục | Bằng chứng hiện tại và điều kiện hoàn tất |
| --- | --- |
| Email Auth E2E trên Hosted | **PARTIAL, phần còn lại DEFERRED.** Đã nhận thư recovery và ghi nhận callback. Cần hộp thư được phép, đủ điều kiện SMTP và chưa có Auth user tại thời điểm thử. Kiểm signup, nhận thư, xác minh trên Android, đăng nhập, recovery, từ chối mật khẩu cũ và chấp nhận mật khẩu mới. Giữ Confirm email. |
| Cùng tài khoản Google và mật khẩu | **PARTIAL, phần còn lại DEFERRED.** Đã chứng minh OAuth lặp lại. Cần phiên có phương thức `password` và phiên Google trên cùng cặp ID với sự cho phép của chủ tài khoản. [Supabase quản lý liên kết](https://supabase.com/docs/guides/auth/auth-identity-linking). |
| HTTPS App Links | **DEFERRED.** Cần domain thuộc dự án, Digital Asset Links với đúng package và chứng chỉ ký, Android xác minh và mở đúng đường dẫn thật. [Điều kiện xác minh](README.md#google-trên-android-debug). |

### AUTH-04 và ranh giới Phase 02

- **S05 trên Dev.** Đọc `api.me` sau khi xác minh Auth user. Hồ sơ chưa hoàn tất được sửa qua `upsert_profile`. Thiếu hàng, lỗi mạng, hạn chế hoặc phiên bị từ chối đều đóng quyền riêng tư. Khi xung đột, tải lại dữ liệu trước khi lưu. Tên và điện thoại dùng chung `profile_version` với ảnh. Mỗi bản sửa có khóa idempotency riêng.
- **Avatar.** Giới hạn JPEG/PNG 5 MiB, 12 triệu pixel. Dùng `begin_upload`, đúng đường dẫn staging trong `profile-media`, `finalize-media`, rồi `set_profile_avatar`. Chỉ đọc qua `get-media-url` cho đúng ảnh đã gắn. Cho phép hủy trước khi gắn. Dọn tệp dang dở theo vòng đời media DB-09.
- **Xác thực lại.** Mật khẩu hoặc Google PKCE cấp bằng chứng tạm thời cho đúng Auth user, phiên gốc và lần yêu cầu. Không nhập phiên này vào SDK, không lưu refresh token. Thu hồi bằng chứng sau khi dùng hoặc hủy nếu kết nối cho phép. Đổi mật khẩu cần bằng chứng mới rồi đăng xuất. Google step-up **NOT RUN** với nhà cung cấp thật. Cần người dùng thử Google được phép chọn tài khoản trong trình duyệt, kiểm đúng và sai danh tính, hủy và xác nhận không tự thực thi lệnh.
- **Yêu cầu xóa.** Người dùng xác nhận, ứng dụng gửi `request_account_deletion` với `account_version` và khóa chống lặp. Backend kiểm AMR gần nhất trong 300 giây. Không áp AAL2 mặc định cho RPC này. Nếu thiếu bằng chứng, yêu cầu xác thực rồi xác nhận lại. `pending_deletion` đóng quyền ngay. OD-06, lưu giữ bắt buộc và xử lý ngoài ứng dụng giữ nguyên.
- **Phase 02.** Repository dùng `AccountSessions.state` và `SessionSnapshot.boundary` để giới hạn vòng đời cache và công việc đang chạy. Gắn yêu cầu với phiên hiện hành, kiểm lại trước khi nhận kết quả. Phân biệt `authUserId` với `identity.accountId`. Chỉ `Active` mở chức năng riêng, quyền từng thao tác do backend quyết định. Chế độ giao diện và công tắc thông báo theo phiên không cấp quyền hoặc đồng ý nhận push. Repository nghiệp vụ vẫn dùng mock.

### Hạ tầng AUTH-01 và AUTH-02

Supabase là nguồn phiên và định danh. Điều hướng riêng tư chỉ mở sau khi backend trả tài khoản active. Hồ sơ chưa điền có thể hoàn tất qua RPC hiện có. Phiên chưa xác minh hoặc lỗi mạng vẫn truy cập khám phá công khai. Chế độ Người thuê/Chủ trọ chỉ chọn giao diện. Kho dữ liệu nghiệp vụ tiếp tục dùng mock, còn màn hình xem/sửa hồ sơ dùng dữ liệu Dev trong phiên thật. Smoke bằng tài khoản tổng hợp riêng, với credential quản trị chỉ ở máy kiểm thử.

AUTH-01 theo dõi trạng thái của một SDK client. SDK tự refresh và lưu bản xoay token bằng Keystore hiện có. App kiểm Auth user và `api.me` qua mạng với token của đúng phiên phát sinh yêu cầu. Đăng xuất xóa phiên trên thiết bị trước, rồi yêu cầu thu hồi phiên từ xa nếu kết nối cho phép. Điều hướng riêng tư và thao tác chờ xác thực được quản lý trong bộ nhớ theo vòng đời phiên. [Session status](https://supabase.com/docs/reference/kotlin/auth-onauthstatechange) · [Retrieve user](https://supabase.com/docs/reference/kotlin/auth-getuser) · [Session lifecycle](https://supabase.com/docs/guides/auth/sessions)

AUTH-02 tái sử dụng cùng Auth client và URL Debug đã allowlist. Keystore ràng buộc verifier với loại yêu cầu và email đã nhập. Callback chỉ nhận mã PKCE trên đúng URL và trao đổi với Supabase trước khi cấp phiên. Phiên xác minh đi qua AUTH-01 để kiểm `api.me`. Token khôi phục được lưu mã hóa riêng tới lúc đổi mật khẩu hoặc hết hạn. Mở màn hình đặt lại bằng token này không cấp phiên nghiệp vụ. Người dùng xác thực lại bằng mật khẩu mới sau khi hoàn tất.

Bằng chứng local gồm email Mailpit, callback và phiên SDK của ứng dụng. Điều kiện nghiệm thu Hosted là nhận thư trong hộp thư đủ điều kiện và hoàn thành hai luồng trên đúng thiết bị đã yêu cầu. SMTP mặc định chỉ gửi cho thành viên nhóm dự án và áp quota 2 email/giờ. Cần một hộp thư thử nghiệm được cho phép và chưa gắn với tài khoản Rentora hiện có. Giữ nguyên Confirm email. [Kotlin PKCE và email](https://supabase.com/docs/guides/auth/passwords?flow=pkce&queryGroups=flow) · [Kiểm thử email Hosted](https://supabase.com/docs/guides/auth/testing-auth-flows)
