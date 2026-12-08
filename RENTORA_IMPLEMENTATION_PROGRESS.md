# Rentora — Tiến độ triển khai

## Baseline và thiết kế

Foundation đã chốt tại `69c0a4f`, kế thừa bằng chứng nghiệm thu `c57d84a`. Hosted Email Auth E2E vẫn **DEFERRED UNTIL AUTHENTICATION IMPLEMENTATION**. Phép thử đầu cuối Signup, Verification, Password Recovery và Android Callback cần hộp thư thử đủ điều kiện và phải giữ Confirm email. [Biên bản Foundation](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại)

Thiết kế Android dùng trang W1 (`0:1`). Đã kiểm kê 47 frame cấp trang, đọc Design Context và ảnh tham chiếu theo nhóm màn hình. Figma có 29 biến primitive và 17 biến semantic, với Light và Dark. Giá trị primary đối chiếu lần lượt là `#285DAB` và `#8CB4F4`. Plugin API ghi nhận 0 điểm bắt đầu prototype và 0 node có liên kết prototype. Điều hướng theo đặc tả hệ thống. [Figma W1](https://www.figma.com/design/5wsmv993yjNPk9B80VtqGO/Untitled?node-id=0-1) · [Điều hướng và kiểm kê màn hình](RENTORA_SYSTEM_DESIGN.md#19-screen-inventory--navigation)

**Lộ trình trạng thái mỗi nhóm** — NOT STARTED → UI IMPLEMENTED → UI VERIFIED → MOCK FUNCTIONAL → BACKEND IMPLEMENTED → DATA INTEGRATED → TESTED → COMPLETED. `UI IMPLEMENTED` ghi nhận giao diện chính có trong mã Compose. Cột còn lại ghi các biến thể, tương tác hoặc bằng chứng vẫn cần hoàn thành. Trạng thái cao hơn cần bằng chứng chạy tương ứng.

## S01–S22

| Màn hình | Frame W1 | Trạng thái | Phạm vi có trong mã và phần cần hoàn thiện |
| --- | --- | --- | --- |
| S01 Khám phá và tìm kiếm | `40:1353`, `48:3090`, `48:2943` | UI IMPLEMENTED | Danh sách tin, nhập từ khóa, kết quả/rỗng, tải lại, truy cập chi tiết. Kiểm từng trạng thái khi mất mạng, cuộn và khôi phục vị trí. |
| S02 Bộ lọc và địa bàn | `40:1237` | UI IMPLEMENTED | Lọc địa bàn, khoảng giá, loại phòng, diện tích, tiện ích và sắp xếp. Đối chiếu giá nhập, đặt lại và khả năng đọc trên màn nhỏ. Dùng danh sách theo quyết định bản đồ OD-01a. |
| S03 Chi tiết phòng và ảnh | `40:1102`, `40:1061` | UI IMPLEMENTED | Chi tiết, thư viện, xem ảnh lớn, phí cố định/ước tính, cọc riêng và nút tác vụ qua auth gate. Kiểm hiển thị khi ảnh thiếu, tin hết hiệu lực và điều hướng quay lại. |
| S04 Authentication | `40:299`, `41:1482`, `41:1551`, `41:1583`, `41:1615`, `41:1651`, `48:3165`, `48:3219`, `48:3234`, `49:3290` | UI IMPLEMENTED | Form và trạng thái đăng nhập, đăng ký, hộp thư, recovery, xác minh, link/phiên hết hạn với tương tác Debug. Kiểm chuyển tiếp sau đăng nhập và nhập liệu; Hosted E2E thuộc giai đoạn Authentication. |
| S05 Tài khoản | `40:375`, `48:3002`, `48:2780`, `48:2817`, `48:2860`, `48:2907`, `48:3059` | UI IMPLEMENTED | Guest và tài khoản mẫu, hồ sơ, giao diện, thông báo, quyền riêng tư, chuyển chế độ và yêu cầu xóa. Kiểm đường đi, khôi phục cài đặt và phản hồi từng thao tác. |
| S06 Phòng đã lưu | `40:162`, `48:3177` | UI IMPLEMENTED | Danh sách, trạng thái trống, mục không còn khả dụng và bỏ lưu. Kiểm chuyển từ khách sang đăng nhập, xử lý tải/lỗi và đường quay lại. |
| S07 Tổng quan chủ trọ | `40:876` | UI IMPLEMENTED | Tổng quan, chọn nhà, chỉ số và tác vụ theo phạm vi. Kiểm cả biến thể MVP 1–3, kết nối tác vụ và trường hợp chưa có nhà hoặc mất quyền. |
| S08 Nhà và phòng | `40:487`, `40:697` | UI IMPLEMENTED | Quản lý nhà, phòng, form, thành viên, lọc và lưu trữ. Kiểm hành động theo quyền, xung đột và trạng thái có người thuê. |
| S09 Tin đăng | `40:605`, `40:787` | UI IMPLEMENTED | Danh sách và trạng thái tin, soạn, phí, ảnh, xem trước, nháp và gửi duyệt mẫu. Kiểm vòng đời từ chối/chỉnh sửa/gửi lại và đối chiếu preview với projection S03. |
| S10 Inbox | `40:214` | UI IMPLEMENTED | Hub Hội thoại, Lịch xem, Yêu cầu cùng biến thể người thuê/chủ trọ. Kiểm bộ lọc chưa đọc, mục trống và quay lại đúng tab. |
| S11 Hội thoại | `40:80` | UI IMPLEMENTED | Nội dung phòng, gửi và gửi lại tin mẫu, thẻ tác vụ. Có trạng thái đang gửi, hội thoại đóng và mất quyền. Kiểm tương tác và trạng thái thị giác tương ứng trên AVD. |
| S12 Lịch xem | `40:2`, `41:2079` | UI IMPLEMENTED | Có đề xuất giờ, chi tiết, xác nhận theo vai trò, đổi lịch, hủy, xung đột, hoàn thành, vắng mặt và hết hạn trong dữ liệu mẫu. Kiểm từng thao tác trên AVD. |
| S13 Yêu cầu thuê | `41:1952`, `41:2135` | UI IMPLEMENTED | Form, chi tiết, quyết định theo vai trò và trạng thái hết hạn. Cần kiểm đường đi sang hồ sơ thuê khi đủ điều kiện. |
| S14 Hồ sơ thuê | `41:2196` | UI IMPLEMENTED | Danh sách, chi tiết, tạo hồ sơ, khách ngoài và màn liên kết. Kiểm đường đi từ hai vai trò và các trạng thái lời mời. |
| S15 Điều khoản, giữ phòng và bàn giao | `41:2278` | UI IMPLEMENTED | Điều khoản, lịch sử phiên bản, chấp nhận/từ chối và bàn giao mẫu. Kiểm giữ phòng hết hạn, xung đột phiên bản và điều kiện kích hoạt. |
| S16 Điện nước và kỳ thu | `41:2342` | UI IMPLEMENTED | Công tơ, chỉ số và lịch sử, đổi công tơ, tạo kỳ và hóa đơn nháp mẫu. Kiểm đơn vị, sai chỉ số, trùng kỳ và quyền. |
| S17 Hóa đơn, khoản thu và tiền cọc | `41:1677` | UI IMPLEMENTED | Danh sách/chi tiết, nháp/phát hành, báo chuyển tiền, ghi nhận hoặc đảo khoản thu và sổ cọc. Kiểm vai trò, trả một phần, giới hạn còn phải trả và số dư cọc độc lập. |
| S18 Bảo trì | `41:1800` | UI IMPLEMENTED | Danh sách, tạo và xem yêu cầu, ảnh, tiến độ và phản hồi mẫu. Kiểm thao tác theo vai trò và dữ liệu khi mất quyền. |
| S19 Gia hạn, trả phòng và đối soát | `43:8`, `41:1876`, `43:84` | UI IMPLEMENTED | Đề xuất gia hạn, bàn giao lại, kết thúc chiếm dụng và đối soát mẫu. Đặc tả yêu cầu công nợ hóa đơn và số dư cọc riêng, nên bố cục đối soát thể hiện hai số dư độc lập. Kiểm snapshot thay đổi và xác nhận theo từng hồ sơ. |
| S20 Thông báo | `41:2008` | UI IMPLEMENTED | Inbox cá nhân, đánh dấu đã đọc và điều hướng mẫu. Kiểm đích bị thu hồi và đích không còn khả dụng. |
| S21 Báo cáo và xác minh | `40:1009`, `49:3248` | UI IMPLEMENTED | Gửi, danh sách và chi tiết báo cáo, trạng thái xác minh mẫu. Kiểm đích tin, quyền xem báo cáo và phản hồi gửi lỗi. |
| S22 Tác vụ moderator | Chưa có frame công khai cho ứng dụng | NOT STARTED | Queue/case, chứng cứ, step-up và audit là contract kiểm duyệt trong phạm vi MVP. Chưa triển khai tác vụ backend. |

## Checkpoint bàn giao

| Checkpoint | Trạng thái | Bằng chứng hoặc điều kiện hoàn tất |
| --- | --- | --- |
| 1. Project & Figma Audit | Hoàn thành lượt kiểm kê | Đã đối chiếu mã nền tảng, tài liệu và W1. Bảng S01–S22 ghi phạm vi và khoảng trống. |
| 2. Design System Implementation | Đang triển khai | Có theme sáng/tối, Inter cục bộ, token, biểu tượng, nút, trường, phản hồi và thanh điều hướng dùng chung trong `:core:designsystem`. Có Compose Preview cho Khám phá và Tài khoản khách. Rà tiếp các thành phần chuyên biệt và biến thể trợ năng. |
| 3. MVP 1 UI Implementation | Đang triển khai | Có mã màn hình S01–S09 và S21. Cần nghiệm thu các biến thể và tác vụ chính theo bảng. |
| 4. MVP 2 UI Implementation | Đang triển khai | Có mã màn hình S10–S13 và S20. Cần kiểm hai vai trò cùng trạng thái ưu tiên. |
| 5. MVP 3 UI Implementation | Đang triển khai | Có mã màn hình S14–S19 và các điểm nối với quản lý. Cần kiểm nghiệp vụ mẫu và các trạng thái biên. |
| 6. UI Integration with Mock Data | Đang triển khai | Có điều hướng Compose và nguồn dữ liệu theo variant Debug. Kiểm được liên màn ở ba MVP, deep link Debug tới tin công khai và fallback khi ID lạ. Cần kiểm các biến thể còn lại và bổ sung Android App Links ở giai đoạn tích hợp. |
| 7. UI Quality Assurance | Kiểm một phần | Đã chạy trên AVD và chụp các luồng đại diện ở chế độ sáng/tối và chiều rộng 360/390/412dp. Cần kiểm đủ các ảnh tham chiếu, biến thể lỗi, TalkBack và Reduced Motion. |
| 8. UI Implementation Complete | Chưa đạt | Chỉ chốt khi toàn bộ UI cần thiết hoàn thành, luồng chính chạy với dữ liệu mẫu, các trạng thái quan trọng và thành phần dùng chung được kiểm, build qua và luồng chính chạy ổn định. |
| 9. Database & Backend Implementation | Chưa bắt đầu | Sau checkpoint 8. Ở migration đầu tiên, đối chiếu quyền mặc định của `public` và explicit grants cho các contract `api`. Test local trước Hosted Dev. |
| 10. Authentication Integration | Chưa bắt đầu | Tích hợp Auth thật, kiểm hồi quy Debug Google OAuth và hoàn thành Hosted Email Auth E2E theo biên bản Foundation. |
| 11. Real Data Integration | Chưa bắt đầu | Tích hợp nguồn thật qua repository, pagination, cache theo tài khoản và các luồng MVP trên Hosted Dev. |
| 12. FCM & Realtime Integration | Chưa bắt đầu | Kiểm subscription, token, điều hướng và quyền người nhận với dữ liệu nghiệp vụ. Kế thừa bằng chứng fixture Foundation. |
| 13. Functional Testing | Chưa bắt đầu | Nghiệm thu AC-01–AC-12 trên chức năng thật, nhiều vai trò và trường hợp xung đột. |
| 14. Security & Performance Review | Chưa bắt đầu | Kiểm quyền liên tài khoản/nhà, thông tin riêng tư, secret, cache, lỗi mạng, hiệu năng và trợ năng. |
| 15. Application Finalization | Chưa bắt đầu | Kiểm đủ chức năng và chất lượng, đóng gói APK Debug, cập nhật hướng dẫn vận hành và ghi hạn chế còn lại. |

## Bằng chứng UI trên AVD

Ngày 08/12/2026, `Rentora_Validation_API_33` chạy APK Debug. Các kiểm tra dưới đây dùng dữ liệu mẫu.

| Phép kiểm | Kết quả |
| --- | --- |
| MVP 1 | Khách mở Khám phá, lọc Cầu Giấy còn một tin, mở chi tiết, bấm lưu, đăng nhập Google mô phỏng và trở về đúng tin ở trạng thái đã lưu. Tài khoản đổi sang giao diện tối và mở Tổng quan chủ trọ. |
| MVP 2 | Từ chế độ cho thuê, mở Tin nhắn, chuyển giữa Lịch xem và Yêu cầu, thanh điều hướng chính vẫn hiển thị. |
| MVP 3 | Từ Tổng quan chủ trọ, mở Hồ sơ thuê, chọn bản ghi và đi tới danh sách hóa đơn. |
| Deep link Debug | Mở tin hợp lệ từ `rentora-ui://market/listing/bach-khoa`. ID lạ hiện trạng thái tin không còn khả dụng. |
| Kích thước và nhập liệu | Khám phá hiển thị ở 360dp, 390dp, 412dp và ở cỡ chữ 130%. AVD 664dp hiện navigation rail. Bàn phím gửi từ khóa `studio` và trả đúng một kết quả. |
| Unit tests | 10 ca chạy qua, gồm tìm kiếm tiếng Việt và lọc giá, lifecycle hội thoại/lịch xem và ranh giới hồ sơ thuê, khoản thu, cọc, đối soát. |
| Gradle | `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug` và `:app:compileReleaseKotlin` đều qua. Lint có 0 lỗi và 26 cảnh báo. |

Ảnh được lưu tại `.rentora-local/ui-evidence/`. Đã đối chiếu mẫu Khám phá, kết quả tìm kiếm, đăng nhập và tài khoản với ảnh W1. Các biến thể chưa được đối chiếu vẫn thuộc checkpoint UI Quality Assurance.
