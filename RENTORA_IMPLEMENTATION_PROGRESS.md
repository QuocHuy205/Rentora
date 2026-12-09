# Rentora — Tiến độ triển khai

## Baseline và thiết kế

Foundation đã chốt tại `69c0a4f`, kế thừa bằng chứng nghiệm thu `c57d84a`. Hosted Email Auth E2E vẫn **DEFERRED UNTIL AUTHENTICATION IMPLEMENTATION**. Phép thử đầu cuối Signup, Verification, Password Recovery và Android Callback cần hộp thư thử đủ điều kiện và phải giữ Confirm email. [Biên bản Foundation](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại)

Thiết kế Android dùng trang W1 (`0:1`). Đã kiểm kê 47 frame cấp trang, đọc Design Context và ảnh tham chiếu theo nhóm màn hình. Figma có 29 biến primitive và 17 biến semantic, với Light và Dark. Giá trị primary đối chiếu lần lượt là `#285DAB` và `#8CB4F4`. Plugin API ghi nhận 0 điểm bắt đầu prototype và 0 node có liên kết prototype. Điều hướng theo đặc tả hệ thống. [Figma W1](https://www.figma.com/design/5wsmv993yjNPk9B80VtqGO/Untitled?node-id=0-1) · [Điều hướng và kiểm kê màn hình](RENTORA_SYSTEM_DESIGN.md#19-screen-inventory--navigation)

**Lộ trình trạng thái mỗi nhóm** — NOT STARTED → UI IMPLEMENTED → UI VERIFIED → MOCK FUNCTIONAL → BACKEND IMPLEMENTED → DATA INTEGRATED → TESTED → COMPLETED. `UI IMPLEMENTED` ghi nhận giao diện chính có trong mã Compose. Cột còn lại ghi các biến thể, tương tác hoặc bằng chứng vẫn cần hoàn thành. Trạng thái cao hơn cần bằng chứng chạy tương ứng.

## S01–S22

| Màn hình | Frame W1 | Trạng thái | Phạm vi có trong mã và phần cần hoàn thiện |
| --- | --- | --- | --- |
| S01 Khám phá và tìm kiếm | `40:1353`, `48:3090`, `48:2943` | UI IMPLEMENTED | Danh sách, nhập từ khóa, lọc, kết quả/rỗng và tải lại. Giữ danh sách khi mất mạng và cho thử lại. Cần kiểm tải lần đầu, lỗi khi chưa có dữ liệu và khôi phục vị trí cuộn. |
| S02 Bộ lọc và địa bàn | `40:1237` | UI IMPLEMENTED | Lọc địa bàn, khoảng giá, loại phòng, diện tích, tiện ích và sắp xếp. Đối chiếu giá nhập, đặt lại và khả năng đọc trên màn nhỏ. Dùng danh sách theo quyết định bản đồ OD-01a. |
| S03 Chi tiết phòng và ảnh | `40:1102`, `40:1061` | UI IMPLEMENTED | Chi tiết, thư viện, xem ảnh lớn, phí cố định/ước tính, cọc riêng và nút tác vụ qua auth gate. Kiểm hiển thị khi ảnh thiếu, tin hết hiệu lực và điều hướng quay lại. |
| S04 Authentication | `40:299`, `41:1482`, `41:1551`, `41:1583`, `41:1615`, `41:1651`, `48:3165`, `48:3219`, `48:3234`, `49:3290` | UI IMPLEMENTED | Đăng nhập, đăng ký, hộp thư mẫu, xác minh, đặt lại mật khẩu, liên kết và phiên hết hạn. Tiến trình hiển thị theo thao tác. Xác minh mẫu vẫn yêu cầu đăng nhập. Hosted Email Auth E2E thuộc giai đoạn Authentication. |
| S05 Tài khoản | `40:375`, `48:3002`, `48:2780`, `48:2817`, `48:2860`, `48:2907`, `48:3059` | UI IMPLEMENTED | Guest và tài khoản mẫu, hồ sơ, giao diện, thông báo, quyền riêng tư, chuyển chế độ và yêu cầu xóa. Kiểm đường đi, khôi phục cài đặt và phản hồi từng thao tác. |
| S06 Phòng đã lưu | `40:162`, `48:3177` | UI IMPLEMENTED | Danh sách, tải/lỗi/rỗng, mục không còn khả dụng và bỏ lưu. AVD đã kiểm tin đã rút vẫn có trong danh sách, màn hình rỗng sau khi bỏ lưu hết và nút Khám phá chuyển sang chế độ tìm phòng khi mở từ Tài khoản chủ trọ. |
| S07 Tổng quan chủ trọ | `40:876` | UI IMPLEMENTED | Tổng quan, chọn nhà, chỉ số và tác vụ theo phạm vi. KPI thay đổi khi phòng trả được xác nhận. Cần kiểm thêm trường hợp chưa có nhà hoặc mất quyền. |
| S08 Nhà và phòng | `40:487`, `40:697` | UI IMPLEMENTED | Quản lý nhà, phòng, form, thành viên, lọc và lưu trữ. Dữ liệu mẫu đối chiếu trạng thái chiếm dụng theo đúng ID nhà/phòng và chặn thao tác khi còn phân bổ. Đã kiểm phòng trở về Trống và có thể tạo hồ sơ nháp mới sau trả phòng. |
| S09 Tin đăng | `40:605`, `40:787` | UI IMPLEMENTED | Danh sách, soạn, phí, ảnh, xem trước, nháp và gửi duyệt mẫu. Dùng chung bảng chi phí với S03 và hiện rõ dữ kiện còn thiếu ở bản nháp. AVD đã kiểm đường quay lại giữa các màn, chỉnh sửa P.208 bị từ chối để gửi duyệt lại và tạm ẩn tin P.301. |
| S10 Inbox | `40:214` | UI IMPLEMENTED | Hub Hội thoại, Lịch xem, Yêu cầu cùng biến thể người thuê/chủ trọ. Kiểm bộ lọc chưa đọc, mục trống và quay lại đúng tab. |
| S11 Hội thoại | `40:80` | UI IMPLEMENTED | Nội dung phòng, gửi và gửi lại tin mẫu, thẻ tác vụ. Đã kiểm gửi lại tin lỗi, gửi tin mới và hội thoại đóng chỉ đọc trên AVD. Cần kiểm thêm mất quyền trong khi đang mở hội thoại. |
| S12 Lịch xem | `40:2`, `41:2079` | UI IMPLEMENTED | Đề xuất giờ, xác nhận, đổi lịch, hủy, xung đột, hoàn thành, vắng mặt và hết hạn. Thông báo xung đột nằm cạnh nút thao tác, giờ đã xác nhận vẫn có hiệu lực nếu đề xuất giờ mới thất bại. |
| S13 Yêu cầu thuê | `41:1952`, `41:2135` | UI IMPLEMENTED | Form, chi tiết, quyết định theo vai trò, hết hạn. Hồ sơ nháp chỉ tạo sau khi kiểm phòng, giá và sức chứa. Đã kiểm người thuê gửi và rút yêu cầu, cùng nhánh chủ trọ duyệt nhưng không thể tạo hồ sơ cho phòng đang có phân bổ. |
| S14 Hồ sơ thuê | `41:2196` | UI IMPLEMENTED | Danh sách, chi tiết, tạo hồ sơ và liên kết khách ngoài. Lời mời mẫu gắn với hồ sơ và email người nhận, có thời hạn 48 giờ và dùng một lần. Đã kiểm tạo, mở đúng hồ sơ và từ chối dùng lại trên AVD. |
| S15 Điều khoản, giữ phòng và bàn giao | `41:2278` | UI IMPLEMENTED | Giữ phòng 24 giờ, hết hạn, giữ lại, xác nhận một phiên bản điều khoản và kiểm chỉ số đầu kỳ, xác nhận của các bên, phòng trống khi bàn giao. Dữ liệu mẫu kiểm hết hạn bằng thời gian điều khiển trong JVM. |
| S16 Điện nước và kỳ thu | `41:2342` | UI IMPLEMENTED | Giữ mốc đầu kỳ qua nhiều lần nhập, giữ lượng đã dùng từ công tơ thay thế và ghi nhận cả khi chỉ số không đổi. Lưu chỉ số và đơn giá vào hóa đơn nháp, kiểm trùng kỳ và điều khoản áp dụng, rồi chuyển mốc khi phát hành. |
| S17 Hóa đơn, khoản thu và tiền cọc | `41:1677` | UI IMPLEMENTED | Danh sách/chi tiết, nháp/phát hành, báo chuyển tiền với chứng từ ảnh hoặc PDF, ghi nhận hoặc đảo khoản thu và sổ cọc. AVD đã kiểm báo với ảnh mẫu, chủ trọ thấy loại chứng từ và số dư giữ nguyên khi chờ đối chiếu. Bản mẫu chỉ giữ loại chứng từ. Cần kiểm thêm PDF và giới hạn ghi nhận/hoàn cọc trên AVD. |
| S18 Bảo trì | `41:1800` | UI IMPLEMENTED | Tạo yêu cầu, ảnh, tiếp nhận, xử lý, phản hồi, hoàn thành, mở lại, đóng và hủy theo vai trò. Lịch sử giữ mốc thời gian, vai trò, lý do và nội dung. Đã kiểm luồng chủ trọ đến lúc đóng phiếu trên AVD. Ca JVM từ chối thao tác trên phiên bản cũ và hồ sơ ngoài phạm vi. |
| S19 Gia hạn, trả phòng và đối soát | `43:8`, `41:1876`, `43:84` | UI IMPLEMENTED | Gia hạn lưu phiên bản mới và giữ lịch sử. Trả phòng cần xác nhận của hai bên hoặc căn cứ riêng cho khách ngoài. Chỉ giải phóng phân bổ sau đủ điều kiện. Đối soát hiển thị công nợ và cọc riêng theo AC-11, xác nhận trên đúng đề xuất, giữ lịch sử khi số dư thay đổi. AVD đã kiểm hồ sơ liên kết và khách ngoài. Xung đột phiên bản và sổ đã thay đổi có ca JVM. |
| S20 Thông báo | `41:2008` | UI IMPLEMENTED | Inbox cá nhân, đánh dấu đã đọc, mở hóa đơn, bảo trì và bàn giao tại đúng bản ghi. AVD đã kiểm thông báo cũ bị chặn khi quyền mở hội thoại đã bị thu hồi. |
| S21 Báo cáo và xác minh | `40:1009`, `49:3248` | UI IMPLEMENTED | Người thuê gửi báo cáo từ chi tiết tin và mở lại đúng tin, lý do trong Tài khoản. Chủ trọ hủy trình chọn tệp, rồi chọn ảnh mẫu và gửi hồ sơ sang Chờ xem xét. Cần kiểm nhánh gửi lỗi và các trạng thái hồ sơ sau khi gửi. |
| S22 Tác vụ moderator | Chưa có frame công khai cho ứng dụng | NOT STARTED | Queue/case, chứng cứ, step-up và audit là contract kiểm duyệt trong giai đoạn backend. Phạm vi MVP không có phân hệ moderator công khai hoặc Admin Web hoàn chỉnh. |

## Checkpoint bàn giao

| Checkpoint | Trạng thái | Bằng chứng hoặc điều kiện hoàn tất |
| --- | --- | --- |
| 1. Project & Figma Audit | Hoàn thành lượt kiểm kê | Đã đối chiếu mã nền tảng, tài liệu và W1. Bảng S01–S22 ghi phạm vi và khoảng trống. |
| 2. Design System Implementation | Đang triển khai | Có theme sáng/tối, Inter cục bộ, token, biểu tượng, nút, trường, phản hồi và thanh điều hướng dùng chung trong `:core:designsystem`. Có Compose Preview cho Khám phá và Tài khoản khách. Rà tiếp các thành phần chuyên biệt và biến thể trợ năng. |
| 3. MVP 1 UI Implementation | Đang triển khai | Có mã màn hình S01–S09 và S21. Cần nghiệm thu các biến thể và tác vụ chính theo bảng. |
| 4. MVP 2 UI Implementation | Đang triển khai | Có mã màn hình S10–S13 và S20. Cần kiểm hai vai trò cùng trạng thái ưu tiên. |
| 5. MVP 3 UI Implementation | Đang triển khai | Có mã màn hình S14–S19 và các điểm nối với quản lý. Cần kiểm nghiệp vụ mẫu và các trạng thái biên. |
| 6. UI Integration with Mock Data | Đang triển khai | Có điều hướng Compose và nguồn dữ liệu theo variant Debug. Kiểm được liên màn ở ba MVP, deep link Debug tới tin công khai và fallback khi ID lạ. Cần kiểm các biến thể còn lại và bổ sung Android App Links ở giai đoạn tích hợp. |
| 7. UI Quality Assurance | Kiểm một phần | Đã chạy trên AVD ở chế độ sáng/tối, chiều rộng 360/390/412dp và với hiệu ứng hệ thống tắt. Cần kiểm tiếp các biến thể lỗi, đối chiếu các ảnh tham chiếu còn lại và xác minh TalkBack bằng thao tác thực. |
| 8. UI Implementation Complete | Chưa đạt | Chỉ chốt khi toàn bộ UI cần thiết hoàn thành, luồng chính chạy với dữ liệu mẫu, các trạng thái quan trọng và thành phần dùng chung được kiểm, build qua và luồng chính chạy ổn định. |
| 9. Database & Backend Implementation | Chưa bắt đầu | Sau checkpoint 8. Ở migration đầu tiên, đối chiếu quyền mặc định của `public` và explicit grants cho các contract `api`. Test local trước Hosted Dev. |
| 10. Authentication Integration | Chưa bắt đầu | Tích hợp Auth thật, kiểm hồi quy Debug Google OAuth và hoàn thành Hosted Email Auth E2E theo biên bản Foundation. |
| 11. Real Data Integration | Chưa bắt đầu | Tích hợp nguồn thật qua repository, pagination, cache theo tài khoản và các luồng MVP trên Hosted Dev. |
| 12. FCM & Realtime Integration | Chưa bắt đầu | Kiểm subscription, token, điều hướng và quyền người nhận với dữ liệu nghiệp vụ. Kế thừa bằng chứng fixture Foundation. |
| 13. Functional Testing | Chưa bắt đầu | Nghiệm thu AC-01–AC-12 trên chức năng thật, nhiều vai trò và trường hợp xung đột. |
| 14. Security & Performance Review | Chưa bắt đầu | Kiểm quyền liên tài khoản/nhà, thông tin riêng tư, secret, cache, lỗi mạng, hiệu năng và trợ năng. |
| 15. Application Finalization | Chưa bắt đầu | Kiểm đủ chức năng và chất lượng, đóng gói APK Debug, cập nhật hướng dẫn vận hành và ghi hạn chế còn lại. |

## Bằng chứng UI trên AVD

Ngày 08–10/12/2026, `Rentora_Validation_API_33` chạy APK Debug. Các kiểm tra dưới đây dùng dữ liệu mẫu.

| Phép kiểm | Kết quả |
| --- | --- |
| MVP 1 | Khách mở Khám phá, lọc Cầu Giấy còn một tin, mở chi tiết, bấm lưu, đăng nhập Google mô phỏng và trở về đúng tin ở trạng thái đã lưu. Tắt Wi-Fi và dữ liệu di động rồi kéo làm mới giữ danh sách và hiện trạng thái ngoại tuyến. Bật lại mạng và bấm thử lại khôi phục trạng thái bình thường. Chủ trọ đổi giao diện tối, mở chi tiết P.204 và mở form xác minh từ Tài khoản. Chi tiết mẫu S03 và bản xem trước S09 có cùng tổng mặc định 4.830.000 đ với đầu vào phí tương ứng. Bản xem trước tin chưa đủ phí hiện thiếu dữ kiện và nút Quay lại bảo toàn từng bước. |
| Xác thực mô phỏng | Đăng ký, mở hộp thư mẫu, xác minh, yêu cầu đặt lại mật khẩu, mở link hết hạn, gửi lại và lưu mật khẩu mới. Mô phỏng hết phiên chủ trọ và đăng nhập lại về chế độ tìm phòng. |
| Báo cáo tin | Người thuê gửi báo cáo ảnh hoặc mô tả sai lệch từ tin Cầu Giấy. Báo cáo hiện Chờ xem xét. Mở lại từ lịch sử Tài khoản hiển thị đúng tin và lý do. |
| Phòng đã lưu | Đăng nhập mẫu giữ đúng mục đích mở danh sách. Khi bỏ hai tin đang công bố, mục còn lại hiện tin không còn khả dụng. Bỏ mục này hiển thị trạng thái rỗng. |
| Vòng đời tin đăng | Chủ trọ chỉnh P.208 rồi gửi duyệt lại. Khi chủ trọ tạm ẩn tin P.301, tin biến mất khỏi Khám phá và mục đã lưu chuyển sang không còn khả dụng. Người thuê vẫn gửi được tin nhắn trong hội thoại đã có và thấy lịch đã xác nhận. Các thao tác tạo kết nối mới từ tin đó bị ẩn. |
| MVP 2 | Người thuê gửi lại tin lỗi, gửi tin mới và xem hội thoại đã đóng ở chế độ chỉ đọc. Chủ trọ chuyển giữa Lịch xem và Yêu cầu trong Tin nhắn, giữ thanh điều hướng chính. Xác nhận giờ trùng báo lỗi và giữ đề xuất. Ghi nhận vắng mặt cập nhật trạng thái và ẩn tác vụ đã kết thúc. |
| Yêu cầu thuê | Người thuê gửi yêu cầu P.301. Chủ trọ duyệt được yêu cầu nhưng không thể tạo hồ sơ khi phòng còn phân bổ. Người thuê mở lại đúng yêu cầu và rút thành công. |
| MVP 3 | Từ Tổng quan chủ trọ, mở Hồ sơ thuê, chọn bản ghi và đi tới danh sách hóa đơn. Yêu cầu đã duyệt của Linh mở hồ sơ nháp P.204, sau đó chủ trọ mới giữ phòng 24 giờ. Ba thông báo người thuê mở đúng hóa đơn, phiếu bảo trì và bàn giao P.301. P.301 hiện **Kỳ thuê đã kích hoạt** sau khi người thuê và chủ trọ lần lượt xác nhận bàn giao. Lời mời của P.102 mở đúng hồ sơ và bị từ chối khi lần thứ hai dùng cùng mã. |
| Điều hướng và gia hạn | Quay lại từ bàn giao P.301 trả về đúng Chi tiết kỳ thuê. Chủ trọ gửi đề xuất v1.2, người thuê xác nhận từ 15/06/2027 đến hết 14/12/2027. Lịch sử giữ cả v1.1 và v1.2. |
| Trả phòng và đối soát | P.301 giữ chiếm dụng khi người thuê chưa xác nhận. Sau xác nhận, chủ trọ kết thúc chiếm dụng và gửi đề xuất lần 1. Người thuê mở lại hồ sơ từ Lịch sử và xác nhận công nợ 4.540.000 đ cùng cọc riêng 4.200.000 đ. Với khách ngoài P.201, chủ trọ nhập riêng căn cứ bàn giao và căn cứ khách đồng ý đối soát. |
| Cho thuê lại | Sau trả phòng P.301, Tổng quan còn 12/16 phòng đang thuê và có 3 phòng trống. Chi tiết đúng P.301 hiện Trống. Yêu cầu mới được duyệt tạo được hồ sơ nháp cho P.301. Hồ sơ nháp chưa giữ phòng. |
| Điện nước và thực nhận | P.301 nhập lần lượt 1.350 và 1.360 kWh từ mốc kỳ 1.340 kWh. Bản nháp và hóa đơn giữ 20 kWh, phí 76.000 đ, cùng chỉ số nước 47 → 47. Mốc điện chuyển sang 1.360 kWh sau phát hành. Ghi nhận 1.000.000 đ làm số tiền còn phải trả giảm từ 4.276.000 đ xuống 3.276.000 đ và hiện **Đã thanh toán một phần**. Đảo khoản khôi phục 4.276.000 đ và giữ bút toán đã đảo trong lịch sử. |
| Báo chuyển tiền và đảo khoản | Người thuê chọn ảnh mẫu cho hóa đơn `inv-301-12`. Hóa đơn chờ đối chiếu, đã thực nhận 0 đ và còn phải trả 4.540.000 đ. Chủ trọ thấy loại chứng từ trên đúng hóa đơn và ghi nhận riêng 1.000.000 đ, đưa số dư về 3.540.000 đ. Nút xác nhận đảo khoản chỉ bật khi có lý do. Sau khi đảo, số dư trở về 4.540.000 đ và lịch sử giữ khoản đã đảo cùng lý do. |
| Gửi hồ sơ xác minh mẫu | Chủ trọ hủy trình chọn tệp và nút gửi vẫn bị khóa. Chọn ảnh tổng hợp rồi gửi làm hồ sơ chuyển sang **Chờ xem xét** và nút gửi biến mất. |
| Bảo trì | Chủ trọ tiếp nhận, bắt đầu xử lý, phản hồi, hoàn thành, mở lại với lý do và đóng cùng phiếu P.302. Lịch sử hiển thị ở 360dp và 664dp với cỡ chữ 130%. Thanh điều hướng dọc hiện ở 664dp. |
| Deep link Debug | Mở tin hợp lệ từ `rentora-ui://market/listing/bach-khoa`. ID lạ hiện trạng thái tin không còn khả dụng. |
| Kích thước và nhập liệu | Khám phá hiển thị ở 360dp, 390dp, 412dp và ở cỡ chữ 130%. AVD 664dp hiện navigation rail. Bàn phím gửi từ khóa `studio` và trả đúng một kết quả. Khám phá, Bộ lọc và Tài khoản mở được khi đặt ba mức hiệu ứng hệ thống về 0. |
| Unit tests | 64 ca chạy qua. Phạm vi gồm tìm kiếm, tin đã lưu và tin tạm ẩn, xác thực mẫu, lịch xem, phạm vi thông báo, tạo hồ sơ từ yêu cầu, giữ phòng, bàn giao, lời mời, gia hạn, ước tính, công tơ và kỳ hóa đơn, báo chuyển tiền, khoản thu, cọc, bảo trì, trả phòng, đối soát và đồng bộ trạng thái phòng. |
| Gradle | `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug` và `:app:compileReleaseKotlin` đều qua. Lint có 0 lỗi và 25 cảnh báo. |

Ảnh được lưu tại `.rentora-local/ui-evidence/`. Đã đối chiếu mẫu Khám phá, kết quả tìm kiếm, đăng nhập, tài khoản, tổng quan chủ trọ, quản lý tin, hội thoại, lịch xem, bàn giao, hóa đơn, điện nước và bảo trì với W1. Tổng quan tính KPI theo fixture hiện hành. Danh sách tin hiển thị ảnh của P.301 từ tài nguyên W1 đã có và hiện ô ảnh trống cho mục chưa có ảnh. Các biến thể còn lại vẫn thuộc checkpoint UI Quality Assurance.
