# Rentora — Thiết kế nghiệp vụ và hệ thống

Cập nhật ngày 03/12/2026, giờ Việt Nam. Đặc tả nghiệp vụ đã chốt cho UI/UX, thiết kế migration và triển khai từng lát cắt. Mục 20 phân biệt bằng chứng nền tảng, fixture local và tiêu chí kiểm thử schema sản phẩm. Mục 22 giữ các quyết định phụ thuộc thị trường, chi phí, pháp lý hoặc vận hành. [Nền tảng đã kiểm chứng](RENTORA_TECHNICAL_FOUNDATION.md) · [Cách chạy project](README.md) · [Quy tắc phát triển](AGENTS.md)

## 1. Product Scope

Rentora giúp khách tìm phòng rõ chi phí, liên hệ đúng người quản lý và tiếp tục xử lý quá trình thuê trong cùng hồ sơ. Chủ trọ dùng được phần quản lý phòng và khách hiện có dù chưa từng đăng tin trên Rentora. Hành trình có nhiều điểm vào. Người thuê có thể gửi yêu cầu sau khi xem phòng bên ngoài, còn chủ có thể tạo hồ sơ cho khách từ kênh khác.

| Phân hệ | Giá trị và ranh giới |
| --- | --- |
| Tìm phòng | Khách xem tin công khai, địa bàn, khoảng giá, tiện ích, ảnh được duyệt và trạng thái khả dụng dự kiến. Cọc, tiền thuê tháng, phí cố định và phí theo mức dùng được trình bày riêng. |
| Kết nối | Hội thoại, lịch xem và yêu cầu thuê có vòng đời riêng. Việc đồng ý yêu cầu mở bước thỏa thuận. Quyền giữ phòng phát sinh khi hệ thống tạo thành công một phân bổ có thời hạn. |
| Quản lý thuê | Nhà là phạm vi quản lý. Phòng là đơn vị cho thuê. Tin là nội dung công bố về phòng. Hồ sơ thuê theo dõi người thuê, điều khoản, bàn giao, điện nước, hóa đơn, tiền đã nhận và bảo trì. |
| Uy tín và vận hành | Báo cáo, xử lý nội dung, xác minh theo chứng cứ và audit. Tiền mặt hoặc chuyển khoản ngoài app chỉ được ghi nhận. Chữ ký điện tử, giao dịch thanh toán thật và Admin Web thuộc Expansion. |

MVP dùng phòng làm đơn vị chiếm dụng, với tối đa một hồ sơ chiếm dụng mỗi phòng tại cùng thời điểm. Số người ở mô tả hồ sơ thuê và làm căn cứ tính phí theo người khi điều khoản cho phép. Cùng một tài khoản có thể tìm phòng và quản lý nhà theo quyền của từng tài nguyên. Khám phá là điểm vào mặc định, khách được tìm và xem thông tin phòng công khai trước khi đăng nhập. Việc bật bản đồ phụ thuộc dữ liệu địa bàn, chi phí và quyền riêng tư ở mục 22.

## 2. Actors & Permissions

| Actor | Năng lực | Phạm vi và điều kiện |
| --- | --- | --- |
| Guest | Khám phá, tìm và xem chi tiết công khai. | Role DB `anon` chỉ đọc projection công khai. Khi đăng nhập có thể tiếp tục hành động đã chọn. |
| Authenticated User | Cập nhật hồ sơ mình, yêu thích, đổi chế độ UI, báo cáo, khởi tạo nghiệp vụ phù hợp. | Supabase JWT hợp lệ và tài khoản nghiệp vụ hoạt động. Email phải xác minh ở các hành động ghi cần có người chịu trách nhiệm. |
| Tenant / người tìm phòng | Nhắn tin, đề xuất lịch và gửi yêu cầu của mình. Sau khi gắn với hồ sơ thuê, xem điều khoản, hóa đơn, gửi xác nhận đã chuyển tiền, yêu cầu bảo trì và phản hồi bàn giao. | Quyền trước thuê đi theo chính người tạo hoặc thành viên hội thoại. Quyền sau thuê đi theo `tenancies.tenant_account_id` đã xác nhận. |
| Landlord / người quản lý | Quản lý tài sản, tin, lịch và hồ sơ thuê trong quyền được giao. Ghi nhận thực thu khi có quyền tài chính. | Membership `manager` đang hoạt động tại đúng nhà. Quyền tài chính yêu cầu grant `can_manage_finances`. Manager không có quyền đổi chủ hoặc tự nâng quyền. |
| Property Owner | Quản lý nhà và cấp/thu hồi membership hoặc chuyển chủ theo quy trình. | Một membership `owner` hiện hành cho mỗi nhà chưa archive. Khi tạo nhà, server cấp quyền tài chính trực tiếp cho owner đầu tiên trong cùng giao dịch. Chuyển chủ cần sự chấp nhận của chủ mới và xác thực tăng cường. |
| Admin | Kiểm duyệt tin, xử lý báo cáo và xem đúng chứng cứ của vụ việc, áp dụng biện pháp phù hợp. | Quyền hệ thống cấp từ server, xác thực AAL2 cho tác vụ nhạy cảm và audit theo vụ việc. Quyền không phát sinh từ membership. |
| Server-side Service | Hết hạn lịch/hold, gửi email/push, xử lý tệp, đối soát và tác vụ vận hành. | Danh tính máy riêng, quyền chức năng tối thiểu, thư mục khóa server-side. Endpoint người dùng vẫn chạy theo ngữ cảnh người dùng. |

Supabase Auth là nguồn danh tính. DB ánh xạ `auth.uid()` sang một khóa tài khoản nghiệp vụ ổn định. Quyền hệ thống, membership tại nhà, liên kết tenant và thành viên hội thoại là dữ liệu riêng. Chế độ Tìm phòng/Cho thuê chỉ quyết định nhóm tác vụ và điều hướng. Chi tiết từng tài nguyên ở mục 14.

## 3. Functional Requirements

| ID | Yêu cầu | Tiêu chí hành vi | Đợt |
| --- | --- | --- | --- |
| FR-01 | Auth và hồ sơ | Email/password có xác minh và recovery. Google đi qua Supabase Auth. Chặn tài khoản bị hạn chế ở tác vụ ghi. Đổi chế độ không yêu cầu đăng xuất. | MVP 1 |
| FR-02 | Khám phá và giá | Khách tìm theo địa bàn, giá, ngày dự kiến, tiện ích và loại phòng. Chi tiết tách tiền thuê theo tháng, cọc, phí cố định và phí biến đổi. Mức ước tính có căn cứ và nhãn riêng với khoản thực tế. | MVP 1 |
| FR-03 | Vị trí và yêu thích | Chọn địa bàn thủ công khi không cấp quyền định vị. Sắp xếp/phân trang nhất quán. Sync yêu thích theo tài khoản. Bản đồ chỉ nhận tọa độ xấp xỉ. | MVP 1. Bản đồ có điều kiện |
| FR-04 | Quản lý nhà, phòng và tin | Chủ tạo và sửa trong phạm vi membership. Tin trải qua nháp, gửi duyệt, công bố và ẩn/hết hạn. Giá tin cập nhật riêng với hồ sơ thuê. | MVP 1 |
| FR-05 | Báo cáo và kiểm duyệt | Duyệt tin lần đầu và khi thay đổi nội dung trọng yếu. Ghi quyết định có lý do. Phân biệt xác minh tài khoản, chủ trọ và tin. Chỉ hiển thị badge khi quy trình và chứng cứ phù hợp còn hiệu lực. Guest đăng nhập để báo cáo. | MVP 1 cơ bản, mở rộng ở MVP 2–3 |
| FR-06 | Liên hệ và chat | Hội thoại một-một theo ngữ cảnh phòng, tin nhắn văn bản, dùng cursor, trạng thái đã đọc và tải bù khi kết nối lại. | MVP 2 |
| FR-07 | Lịch xem | Cả hai bên đề xuất, xác nhận, đổi lịch hoặc hủy theo quyền. Khi đổi lịch, giờ đã được xác nhận vẫn hiệu lực tới khi chấp nhận giờ mới. | MVP 2 |
| FR-08 | Yêu cầu thuê | Gửi, duyệt, từ chối, rút, hết hạn. Người gửi xem trạng thái và lý do được chia sẻ. Chuyển thành hồ sơ thuê tối đa một lần sau khi MVP 3 khả dụng. | MVP 2 |
| FR-09 | Thông báo | Inbox nghiệp vụ nhận sự kiện đã commit. Push khi thiết bị đã đăng ký và người dùng cho phép. Mở notification phải kiểm lại quyền. | MVP 2, bổ sung sự kiện ở MVP 3 |
| FR-10 | Thỏa thuận và bàn giao | Tạo hồ sơ sau bước kiểm quyền, mở hold mặc định 24 giờ theo cấu hình server, chấp nhận đúng phiên bản và bàn giao sau kiểm tra chiếm dụng thực tế. | MVP 3 |
| FR-11 | Khách ngoài Rentora | Chủ nhập liên hệ tối thiểu theo phạm vi nhà, tạo hồ sơ và ghi nguồn thỏa thuận bên ngoài. Người thuê có thể liên kết đúng hồ sơ sau khi tự xác nhận lời mời. | MVP 3 |
| FR-12 | Điện nước và kỳ thu | Ghi điện/nước theo chỉ số, phí khoán hoặc theo số người khi áp dụng. Phát hành hóa đơn VND với dòng tính rõ ràng. Người thuê chỉ báo đã chuyển tiền. Người có grant tài chính ghi tiền đã thực nhận bằng tiền mặt hoặc chuyển khoản ngoài app. Cọc ở sổ riêng. | MVP 3 |
| FR-13 | Bảo trì, gia hạn và trả phòng | Tạo ticket, theo dõi tiến độ, đề xuất kỳ gia hạn, trả phòng và đối soát số dư/cọc. Ghi nhận bàn giao và thời điểm dừng quyền truy cập. | MVP 3 |
| FR-14 | Tổng quan và báo cáo | Tổng hợp tỷ lệ sử dụng phòng, lịch xem, công nợ và số tiền đã ghi nhận theo nhà và khoảng thời gian. Chỉ chia sẻ số liệu theo quyền. | MVP 1 có số tin và phòng. MVP 3 triển khai số liệu thuê |
| FR-15 | Đánh giá và quản trị mở rộng | Đánh giá sau quan hệ thuê đủ điều kiện, khiếu nại, hàng đợi duyệt nâng cao, Admin Web và tích hợp thanh toán theo dự án riêng. | Expansion |

## 4. Non-functional Requirements

| Thuộc tính | Mục tiêu và cách đo |
| --- | --- |
| Bảo mật | Mỗi tài nguyên mới có test guest, hai tài khoản, hai nhà, membership bị thu hồi và service. Role client không có cách thực hiện trực tiếp lệnh thay đổi trạng thái. Mọi lỗi từ chối không tiết lộ tài nguyên của người khác. |
| Toàn vẹn | Hai giao dịch tranh cùng phòng/khoảng chỉ có một phân bổ hiệu lực. Retry cùng khóa trả cùng kết quả ghi. Số dư, thỏa thuận, bút toán và nhật ký trạng thái giữ được nguồn. |
| Hiệu năng | Mục tiêu ban đầu đo trên Supabase dev và dữ liệu tổng hợp 20.000 tin công khai, 100.000 tin nhắn và 20 truy vấn đồng thời. Search page 20 tin p95 API dưới 600 ms, lệnh DB thường p95 dưới 800 ms, chưa tính tải ảnh/đối tác. Kiểm query plan, áp dụng keyset và đo lại sau pilot. |
| Mất mạng | Cho xem snapshot công khai còn hạn và hiển thị thời điểm cập nhật. Giữ nội dung form khi thao tác thất bại. Lệnh nhạy cảm cần server xác nhận. Sau reconnect, tải bù theo cursor và đối soát lệnh chưa rõ kết quả. |
| Tính quan sát | Ghi request ID, lệnh, latency, lỗi đã chuẩn hóa và số lần retry. Theo dõi tuổi outbox và tỷ lệ push lỗi. Không ghi token, địa chỉ chính xác, dữ liệu thanh toán hoặc nội dung chat vào log vận hành. |
| Quyền riêng tư | Dữ liệu công khai có projection định danh rõ. Có vòng đời dữ liệu, quy trình xóa và yêu cầu giữ hợp lệ. Duyệt xử lý dữ liệu cá nhân, retention và xuyên biên giới trước pilot dữ liệu thật. |
| Khả năng sử dụng | Tiếng Việt mặc định, VND, hiển thị Asia/Ho_Chi_Minh, thời điểm nghiệp vụ nhất quán với backend dùng TIMESTAMPTZ. Có luồng khi người dùng không cấp vị trí/thông báo. UI/UX sau làm rõ loading, rỗng, lỗi, xác nhận thành công, trợ năng và bàn phím. |
| Khôi phục | Mục tiêu pilot đề xuất RPO 24 giờ và RTO 4 giờ cho nghiệp vụ. Cần diễn tập phục hồi DB và vật thể Storage, giữ projection và số dư đối soát được. Quota, gói dịch vụ và cam kết RPO/RTO phải được duyệt trước sử dụng dữ liệu thật. |

[Luật Bảo vệ dữ liệu cá nhân](https://vanban.chinhphu.vn/?classid=1&docid=214590&orggroupid=1&pageid=27160) · [Nghị định 356/2025/NĐ-CP](https://vanban.chinhphu.vn/?docid=216387&pageid=27160)

## 5. User Journey & Business Flow

| Hành trình | Luồng chính | Nhánh có giá trị |
| --- | --- | --- |
| Guest | Khám phá → lọc → chi tiết → so sánh tổng chi phí → đăng nhập khi có ý định liên hệ. | Đổi địa bàn bằng tay. Tin vừa bị ẩn trả trạng thái không còn khả dụng và quay về kết quả. Đăng nhập xong quay lại đúng tin nếu còn quyền. |
| Người thuê | Tìm tin → chat hoặc đặt lịch → gửi yêu cầu → xem điều khoản → xác nhận đúng phiên bản → nhận bàn giao → theo dõi kỳ thu/bảo trì → gia hạn hoặc trả phòng. | Xem phòng ở ngoài app rồi gửi yêu cầu. Được mời liên kết hồ sơ hiện có sau xác minh. Từ chối điều khoản giữ quyền tiếp tục trao đổi. |
| Chủ trọ | Chuyển chế độ → tạo nhà/phòng → đăng tin → nhận liên hệ → duyệt yêu cầu → thỏa thuận/bàn giao → kỳ thu/bảo trì → trả phòng. | Tạo hồ sơ khách ngoài bỏ qua tin và yêu cầu. Phòng đang có khách vẫn có thể lên lịch công bố kỳ trống sau, theo policy. |
| Quản trị | Nhận hàng đợi → nhận xử lý → xem chứng cứ phạm vi vụ việc → xác minh/ẩn/khôi phục → thông báo và audit. | Báo cáo trùng quy về vụ việc đang mở. Tranh chấp tiền thuê liên quan sổ ghi nhận và chứng cứ, Admin không tự sửa sổ thu. |

```mermaid
flowchart LR
    G[Khách xem tin công khai] --> S[Đăng nhập và trở lại đích]
    S --> C[Chat]
    S --> V[Lịch xem]
    S --> R[Yêu cầu thuê]
    C -.-> V
    C -.-> R
    V -.-> R
    R --> A[Duyệt yêu cầu]
    A --> H[Khởi tạo hồ sơ và giữ phòng]
    E[Chủ ghi nhận khách bên ngoài] --> H
    H --> P[Thỏa thuận đúng phiên bản]
    P --> I[Bàn giao]
    I --> T[Trong kỳ thuê]
    T --> N[Gia hạn có kiểm tra lịch]
    N --> T
    T --> O[Trả phòng]
    O --> Q[Đối soát và đóng số dư]
```

Lịch xem có thể tồn tại độc lập với thỏa thuận. Hồ sơ trả phòng kết thúc quyền chiếm dụng khi bàn giao lại được xác nhận. Thu hồi công nợ và đối soát tiền cọc tiếp tục theo chính sách truy cập lịch sử. Tạm ẩn một tin dừng tiếp nhận mới từ listing đó. Hội thoại, lịch và hồ sơ đang mở xử lý theo trạng thái riêng và quyền hiện tại.

## 6. Use Cases

| UC | Actor và tiền điều kiện | Thành công | Ngoại lệ chính |
| --- | --- | --- | --- |
| UC-01 Tìm và lưu phòng | Guest hoặc người đăng nhập; tin công khai. | Đổi bộ lọc, xem phí và lưu yêu thích sau xác thực. | Permission vị trí bị từ chối có chọn địa bàn. Trang rỗng có xóa bộ lọc. Tin stale refetch theo ID. |
| UC-02 Đăng nhập và hồi phục | Có email/Google phù hợp hoặc liên kết callback hợp lệ. | Profile sẵn sàng, trả về đích hợp lệ và lưu phiên an toàn. | Link hết hạn, email chưa xác minh, callback đã dùng, session revoked và lỗi mạng có đường thử lại riêng. |
| UC-03 Quản lý nhà/phòng và công bố tin | Owner/manager hoạt động trong nhà. | Phòng và tin có ID riêng, ảnh đã duyệt, giá minh bạch và tin công bố theo review. | Sai scope, trùng mã phòng, tin trùng phòng, draft stale, tệp chưa xử lý. |
| UC-04 Liên hệ | Tài khoản đủ điều kiện, tin còn nhận liên hệ. | Mở lại hội thoại hoạt động hoặc tạo kênh mới theo phòng. Gửi tin có ID chống trùng. | Chủ cũ mất membership, tin bị khóa, đã vượt hạn mức gửi. |
| UC-05 Đặt hoặc đổi lịch | Hai bên có quyền trên phòng/lịch. | Một giờ được xác nhận. Giờ cũ được thay nguyên tử khi cả hai đồng ý. | Lịch chồng, đề xuất hết hạn, phụ thuộc lịch cũ hoặc trạng thái appointment. |
| UC-06 Gửi và duyệt yêu cầu thuê | Applicant không thuộc phía quản lý của cùng phòng, định danh hợp lệ. | Ghi nhu cầu ngày ở, số người và quyết định duyệt/từ chối. | Yêu cầu đang mở đã có, phòng/tin dừng nhận, rút cạnh tranh với duyệt. |
| UC-07 Chốt và bàn giao | Yêu cầu được duyệt hoặc khách ngoài hợp lệ, phòng chưa xung đột. | Tạo hold, ký nhận phiên bản điều khoản đúng phạm vi và bàn giao. | Hết hold, hai người tranh cùng phòng, người cũ chưa trả phòng, phiên bản đã thay. |
| UC-08 Mời khách ngoài | Quản lý có hồ sơ hoạt động phù hợp và thông tin liên hệ có căn cứ. | Khách tự chọn xác nhận lời mời, chỉ liên kết đúng hồ sơ. | Email xác minh sai, token dùng rồi/hết hạn, tài khoản đích khác đã được liên kết. |
| UC-09 Lập hóa đơn và ghi nhận tiền | Hồ sơ đã bàn giao hoặc nghiệp vụ đối soát còn mở. | Hóa đơn có dòng chi tiết và khoản thực nhận được ghi đúng một lần. | Chỉ số đảo, hóa đơn trùng kỳ, ghi quá số dư, tenant chỉ báo đã trả. |
| UC-10 Bảo trì | Tenant trong hồ sơ hoặc quản lý đúng nhà. | Ticket có trạng thái, nội dung và lịch sử xử lý. | Ticket đã đóng, hồ sơ hết quyền gửi mới, tệp sai quyền. |
| UC-11 Gia hạn và trả phòng | Hồ sơ đang hoạt động, hai bên phù hợp. | Gia hạn mở phiên bản mới hoặc trả phòng thành công và tạo đối soát. | Gia hạn trùng phân bổ khác, ngày bàn giao thực tế bất thường, đối soát chưa cân. |
| UC-12 Báo cáo, xác minh và thống kê | Người dùng xác thực, Admin có quyền vụ việc, quản lý đúng nhà. | Báo cáo có mã, quyết định có audit, số liệu chỉ trong scope. | Vụ việc đã xử lý, người duyệt có xung đột quyền lợi, token admin chưa đạt AAL2. |

## 7. Business Rules

| Quy tắc | Invariant và cách cưỡng chế |
| --- | --- |
| BR-01 Danh tính và quyền | Một ánh xạ Auth còn hiệu lực cho mỗi tài khoản. Một owner hiện hành cho mỗi nhà chưa archive. Quyền quản lý và quyền tài chính lấy từ membership cấp tường minh tại đúng nhà. Thay đổi mode không đổi vai trò. Backend không tin account ID, owner ID, membership hoặc thuộc tính tài chính do client tự khai. |
| BR-02 Nhà, phòng, tin | Phòng thuộc một nhà. Tin tham chiếu cố định phòng cùng nhà. Tối đa một tin trạng thái `published` cho mỗi phòng trong MVP. Sửa tin không thay trạng thái vận hành phòng hoặc phân bổ thuê. Khi phòng ra khỏi kinh doanh, hệ thống chặn thao tác tiếp nhận mới, kể cả từ khách đã mở tin. |
| BR-03 Xuất bản và địa chỉ | Công bố khi nhà/phòng cho phép, giá và media hợp lệ, tin đã qua duyệt lần đầu hoặc lần sửa trọng yếu. Guest nhận khu vực và điểm xấp xỉ. Host chỉ chia sẻ địa chỉ chính xác khi lịch confirmed và có cấp quyền, hoặc viewer có quyền trên hồ sơ thuê tương ứng. |
| BR-04 Giá | Tiền thuê theo tháng và ghi số VND nguyên. Điều khoản có thể gồm phí cố định, điện/nước theo chỉ số, phí khoán hoặc phí theo số người và khoản một lần. Tin công khai ghi căn cứ ước tính và đánh dấu khi thiếu dữ kiện. Hóa đơn thực tế dùng điều khoản có hiệu lực, số người hoặc chỉ số tương ứng. |
| BR-05 Hội thoại và lịch xem | Thành viên hội thoại và membership còn hiệu lực mới được gửi. Tin nhắn khớp `client_message_id` đã nhận cùng người gửi trả cùng kết quả. Hai lịch xem đã xác nhận của cùng phòng không chồng thời gian. |
| BR-06 Yêu cầu | Một yêu cầu mở cho mỗi cặp applicant/phòng. Duyệt biểu thị đồng ý đi tiếp, chưa có hold. Chuyển hồ sơ tối đa một lần và kiểm lại phòng cùng quyền khi chuyển. |
| BR-07 Phân bổ và chiếm dụng | Phân bổ đang giữ hoặc cam kết của cùng phòng không giao nhau theo ngày `[start_on,end_on)`. Server đặt hold mặc định 24 giờ, đọc cấu hình tại lúc tạo và lưu mốc hết hạn cho từng lần giữ. Bàn giao kiểm chiếm dụng thực tế dưới khóa phòng. Khách cũ ở quá hạn ngăn bàn giao mới dù hai khoảng kế hoạch không giao nhau. |
| BR-08 Điều khoản | Đề xuất mới tăng phiên bản. Chấp nhận gắn đúng version/hash và bên xác nhận. Điều khoản đã đóng băng không UPDATE. Gia hạn tạo version và đổi phân bổ tại cùng giao dịch chốt, có xử lý xung đột. |
| BR-09 Khách ngoài | Lưu liên hệ tối thiểu theo từng nhà. Link mời dùng một lần, scope một hồ sơ, xác minh tài khoản đích. Chấp nhận ngoài app ghi nguồn và bằng chứng được phép, không tạo hành vi xác nhận hộ tài khoản người thuê. |
| BR-10 Kỳ thu | Chỉ số điện/nước đi theo công tơ và kỳ. Số đã dùng không âm. Đổi/reset đồng hồ giữ mốc liên tục theo quy tắc. Dòng hóa đơn đã phát hành bất biến và tổng khớp dòng. Kỳ hủy có quan hệ phát hành lại. |
| BR-11 Thanh toán và cọc | Người thuê chỉ báo đã chuyển và gửi chứng từ. Người có quyền tài chính xác nhận khoản tiền thực nhận bằng tiền mặt hoặc chuyển khoản ngoài app. Sổ cọc ghi nhận thu, hoàn và đảo bút toán cọc riêng. Đối soát hiển thị khoản cọc còn giữ và công nợ, không tự đánh dấu hóa đơn đã trả. Bù trừ cọc trực tiếp vào hóa đơn cần contract riêng ở Expansion. |
| BR-12 Trả phòng | Trả phòng xác nhận quyền chiếm dụng kết thúc. Đối soát vẫn giữ các khoản chưa xử lý. Chốt đối soát theo version với tổng bút toán đã khóa. Điều chỉnh sau đó phải có bút toán hoặc phiên bản tiếp theo có dấu vết. |
| BR-13 Báo cáo và xác minh | Mỗi xử lý nhạy cảm gắn report/case, tác nhân, lý do, thời điểm, kết quả và quyền admin đang hiệu lực. Email/OAuth đã xác minh thuộc danh tính đăng nhập và không cấp badge xác minh chủ trọ hoặc tin. Badge chủ trọ theo hồ sơ nhà, badge tin theo hồ sơ tin, mỗi loại có chứng cứ, scope và hiệu lực riêng. |
| BR-14 Time, retry và audit | Server kiểm trạng thái, version, quyền và khoảng ngày sau khi khóa hàng. Retry cùng key và payload trả cùng kết quả đã commit. Từ chối cùng key khác payload. Sự kiện/outbox được ghi cùng transaction và xử lý sau commit. |
| BR-15 Thông báo và đánh giá | Inbox là nguồn trạng thái thông báo nghiệp vụ. FCM hỗ trợ phát tín hiệu, deep link luôn kiểm phiên và quyền. Chỉ tài khoản có quan hệ thuê đủ điều kiện mới được gửi đánh giá. Review nâng cao thuộc Expansion. |

## 8. State Machines

Các chuyển đổi dưới đây là allowlist. Lệnh ngoài allowlist trả lỗi trạng thái. Ký hiệu `A → B` chỉ được áp dụng khi actor, điều kiện và đầu vào hợp lệ. Mọi lệnh có tranh chấp dùng version hoặc điều kiện update được kiểm trên server. Các trạng thái hiển thị dẫn xuất được mô tả riêng.

### 8.1 Tài khoản, nhà, phòng và tin

| Thực thể và tập trạng thái | Chuyển đổi, chủ thể và đầu vào | Kết quả, ngoại lệ và cạnh tranh |
| --- | --- | --- |
| Tài khoản `active, restricted, pending_deletion, closed`. Auth riêng có unverified, verified, recovery. | Supabase xác minh và tạo account lần đầu. Admin cấp quyền phù hợp chuyển active/restricted qua quyết định có lý do. Chủ thể xác thực lại để yêu cầu xóa, service đóng sau xử lý retention. | Unique ánh xạ Auth và account. Chặn ghi khi restricted/pending, thu hồi session phù hợp. Không suy luận tài khoản hoạt động chỉ từ JWT. Xử lý bàn giao quyền sở hữu, account bị khóa và vòi yêu cầu trùng theo cùng key. |
| Membership `active, revoked`. Vai trò owner/manager. System grants quản lý riêng. | Owner mời/cấp hoặc thu hồi quyền manager. Thêm quyền tài chính qua grant riêng. Chuyển chủ cần owner hiện tại và chủ mới chấp nhận. | Khóa nhà trước khi sửa membership. Trong một giao dịch cấp quyền cho chủ mới, đồng thời thu hồi hoặc hạ quyền chủ cũ theo quyết định bàn giao. Luôn giữ đúng một owner hoạt động ở nhà chưa archive. Cập nhật quyền, vô hiệu cache cũ và giữ audit. |
| Nhà `draft, active, archived`. | Owner/manager tạo nháp, kích hoạt sau khi có trường bắt buộc. Owner archive khi không còn phân bổ/chiếm dụng/hồ sơ tài chính cần vận hành. | Trả ID/version. Khóa nhà khi archive và khi thay membership. Đóng tin nhận mới theo transaction/policy. Nhà đã archive giữ dữ liệu lịch sử có quyền. |
| Phòng `draft, active, out_of_service, archived`. Occupancy dẫn xuất từ mục 8.3. | Quản lý tạo và kích hoạt. Đưa ra khỏi kinh doanh với lý do và ngày hiệu lực, quay lại active sau xử lý. Archive cần phòng trống, không phân bổ hiệu lực. | Khóa phòng với các lệnh allocate/archive. Khi phòng đang thuê, ghi sự cố bảo trì qua ticket, giữ trạng thái thuê. Phòng out_of_service chặn phân bổ mới. Mã phòng trùng trong nhà bị từ chối. |
| Tin `draft, in_review, published, paused, expired, rejected, removed, archived`. | Quản lý submit nháp đã đủ giá/ảnh, Admin hoặc quy trình duyệt được cấp quyền publish/reject. Quản lý pause/archived. Service expire. Admin có audit remove/cho phép đưa lại qua review. | Kiểm private/public projection. Tin bị expired/removed không tự phục hồi. Thay đổi nội dung trọng yếu của tin public đưa tin về review và tạm dừng công bố. Khóa phòng/tin và unique tin published. Re-submit có version và kiểm asset. |

### 8.2 Hội thoại, lịch xem và yêu cầu thuê

| Thực thể và tập trạng thái | Chuyển đổi, chủ thể và đầu vào | Kết quả, ngoại lệ và cạnh tranh |
| --- | --- | --- |
| Hội thoại `open, closed`. | Người có quyền liên hệ mở theo tin/phòng. Server đóng khi mất thành viên chủ đạo, report enforcement hoặc theo policy. Thành viên hoạt động gửi văn bản và cập nhật mốc đọc. | Resume hội thoại mở cùng người/phòng. Seq tăng theo transaction khóa hội thoại. Đóng chặn gửi thêm, lịch sử theo quyền. Thông tin gửi nhiều lần dùng khóa tin nhắn. |
| Lịch xem `proposed, confirmed, completed, canceled, no_show, expired`. Slot `proposed, confirmed, superseded, canceled, expired`. | Hai bên tạo proposal thời điểm/độ dài. Bên còn lại confirm đúng slot/version. Có thể đề xuất mới khi lịch confirmed. Hai bên hủy theo quyền, host ghi kết quả sau giờ hẹn và bên còn lại được phản hồi. Service hết hạn proposal và hẹn chưa xác nhận. | Thay slot cũ và xác nhận slot mới trong một transaction. Conflict giữ nguyên slot cũ. Chặn xác nhận proposal tự tạo, proposal hết hạn hoặc duplicate. Hủy cả proposal và slot còn hiệu lực. |
| Yêu cầu thuê `submitted, approved, declined, withdrawn, expired, converted`. | Người thuê submit từ tin đủ điều kiện, nhập ngày và số người, rút trước khi convert. Quản lý duyệt/từ chối đúng phòng. Service expire. Tạo hồ sơ thành công chuyển approved → converted. | Unique một request mở/renter/phòng và khóa khi approve/withdraw/convert. Approved không phát sinh quyền vào ở. Xung đột khi convert giữ nguyên approved nếu giao dịch không commit. |

### 8.3 Điều khoản, phân bổ và hồ sơ thuê

| Thực thể và tập trạng thái | Chuyển đổi, chủ thể và đầu vào | Kết quả, ngoại lệ và cạnh tranh |
| --- | --- | --- |
| Phiên bản điều khoản `draft, offered, accepted, declined, superseded, expired`. | Host tạo/sửa draft và gửi snapshot. Hai bên xác nhận đúng version/hash, hoặc host ghi đồng ý bên ngoài có chứng cứ cho hồ sơ khách ngoài. Bên nhận từ chối. Host thay proposal chưa chốt. Service hết hạn. | Payload khóa khi offered. Unique xác nhận mỗi bên/version. Chấp nhận cuối cùng khóa phòng, hồ sơ và version, kiểm hold còn hạn hoặc kỳ gia hạn còn trống, rồi chốt. Bản đã accepted giữ trạng thái lịch sử, hiệu lực hiện tại qua con trỏ trong hồ sơ. |
| Phân bổ `held, confirmed, released, expired`. | Quản lý mở hồ sơ từ request approved hoặc khách ngoài và cung cấp khoảng ngày thuê. Server tính `hold_expires_at` từ cấu hình, mặc định 24 giờ, rồi xác nhận phân bổ khi điều khoản ban đầu được chấp nhận. Hủy, hết giờ giữ, trả phòng và đổi kỳ giải phóng hoặc điều chỉnh theo quy tắc. | Tối đa một dòng held/confirmed mỗi hồ sơ. Khóa phòng, đo giờ server sau khi có khóa, hết hạn hold cũ rồi kiểm exclusion. Bản ghi expired/released giữ lịch sử. Thao tác giữ lại khi chưa chốt tạo một dòng mới và yêu cầu đề xuất mới. |
| Hồ sơ thuê `pending_terms, pending_handover, active, ending, ended, canceled`. | Tạo pending_terms và hold. Chốt điều khoản → pending_handover. Hai bên xác nhận bàn giao hoặc host ghi bàn giao khách ngoài có căn cứ → active. Hẹn trả → ending. Xác nhận nhận lại phòng → ended. Hủy trước bàn giao có lý do và release. | Bàn giao lock phòng và kiểm người cũ đã trả, ngày dự kiến, eligibility và version. Overstay giữ chiếm dụng. Trả phòng mở đối soát, chưa đồng nghĩa đã trả cọc. Gia hạn giữ tenancy ID, mở rộng kỳ nếu exclusion cho phép. Hủy lịch trả trước khi bàn giao lại có thể đưa ending → active theo duyệt của hai bên. |

```mermaid
stateDiagram-v2
    [*] --> pending_terms
    pending_terms --> pending_handover: Dieu khoan duoc chap nhan
    pending_terms --> canceled: Huy ho so
    pending_handover --> active: Xac nhan ban giao
    pending_handover --> canceled: Huy truoc ban giao
    active --> ending: Hen tra phong
    ending --> active: Rut hen tra da duoc chap nhan
    ending --> ended: Xac nhan nhan lai phong
    ended --> [*]
    canceled --> [*]
```

Trả trước hạn cắt phần kỳ chưa sử dụng qua lệnh trả phòng, giữ `released_at` và snapshot lịch cũ trong audit. Với bàn giao/trả cùng ngày, khoảng dự kiến không được lưu thành range rỗng. Nếu trả trước ngày bắt đầu vì hủy trước bàn giao thì giải phóng cả phân bổ. Nếu cư trú qua ngày dự kiến, chặn bàn giao mới đến lúc xác nhận phòng đã được bàn giao lại.

### 8.4 Hóa đơn, thanh toán, bảo trì và báo cáo

| Thực thể và tập trạng thái | Chuyển đổi, chủ thể và đầu vào | Kết quả, ngoại lệ và cạnh tranh |
| --- | --- | --- |
| Hóa đơn `draft, issued, void`. `unpaid, partial, paid, overdue` dẫn xuất. | Quản lý tạo nháp từ điều khoản/kỳ/chỉ số, sửa dòng trước phát hành. Issue khóa tổng. Void có lý do và điều kiện số đã ghi nhận bằng 0. Thay thế dùng bản đã void. | Khóa hóa đơn khi issue/void/post. Đảm bảo tổng dòng, kỳ hợp lệ và unique hóa đơn sống. Số dư bằng tổng trừ bút toán ròng. Overdue là cờ độc lập theo ngày và số dư. |
| Thanh toán `pending_review, posted, rejected, canceled`, với `reversed` dẫn xuất. | Tenant chỉ báo chuyển khoản và có thể rút khai báo trước duyệt. Người có quyền tài chính xác nhận số thực nhận hoặc ghi trực tiếp tiền mặt/chuyển khoản ngoài app. Sai sót được sửa bằng bút toán đảo có lý do. | Khóa hóa đơn và khoản thu, kiểm số dư và trạng thái issued. Tenant không có quyền post. Đảo toàn bộ một lần bằng bản ghi riêng, khoản gốc bất biến. |
| Đối soát `open, offered, finalized, superseded`. | Host lập từ công nợ/cọc và nhập khoản khấu trừ có lý do. Tenant xác nhận bản đề xuất hoặc host ghi nhận xử lý khách ngoài theo chứng cứ. | Chốt theo version và snapshot ledger dưới lock. Nếu còn khoản trả/hoàn, trình bày số dư và bút toán rõ. Sửa bản đã chốt qua bản thay thế và audit. Chốt đối soát không cập nhật ngược occupancy. |
| Bảo trì `open, acknowledged, in_progress, resolved, closed, canceled`. | Tenant đúng tenancy hoặc host tạo. Quản lý nhận và cập nhật tiến độ. Tenant hoặc host theo policy đóng, phản hồi mở lại từ resolved trước khi closed. | Không đổi room/tenancy trên ticket cũ. Tệp và ghi chú xử lý theo quyền. Race nhận/đóng trả version conflict, có timeline. |
| Báo cáo `submitted, in_review, resolved, dismissed`. Xác minh `pending, verified, rejected, expired, revoked`. | Người xác thực gửi báo cáo với loại và mục tiêu. Admin nhận, quyết định và ghi lý do. Quản lý gửi hồ sơ xác minh; Admin có MFA duyệt hoặc thu hồi. | Dedupe báo cáo mở cùng người/mục tiêu/lý do. Lock khi claim để tránh hai kết quả. Nội dung bị ẩn liền với mutation và event. Badge công khai chỉ thể hiện phạm vi kiểm chứng và hiệu lực, tệp chứng minh luôn riêng tư. |

## 9. Feature Dependencies

```mermaid
flowchart TD
    AU[Auth va Profile] --> PR[Nha va Phong]
    PR --> LI[Tin va Kiem duyet]
    LI --> SE[Tim kiem va Chi tiet cong khai]
    SE --> FV[Yeu thich]
    AU --> FV
    SE --> CH[Chat va Lich xem]
    SE --> RQ[Yeu cau thue]
    CH --> NS[Thong bao]
    RQ --> NS
    PR --> EX[Khach ngoai]
    RQ --> TEN[Phan bo, Thoa thuan, Ho so thue]
    EX --> TEN
    TEN --> BI[Chi so, Hoa don va Thanh toan]
    TEN --> MT[Bao tri]
    TEN --> CL[Gia han va Tra phong]
    BI --> CL
    CL --> ST[Doi soat va Thong ke]
    TEN --> RV[Danh gia]
```

Auth là điều kiện của phần ghi theo tài khoản, guest discovery chỉ phụ thuộc projection công khai và nội dung được duyệt. Chat và lịch xem có thể triển khai độc lập với request khi cùng điều kiện quyền. Xử lý thu tiền phụ thuộc hồ sơ thuê đã bàn giao và phiên bản điều khoản có hiệu lực. Thông báo mở rộng danh mục sự kiện theo MVP. Phân bổ phòng thuộc MVP 3 và có thể kiểm thử DB trước khi nối màn hình.

## 10. MVP & Development Priorities

| Mốc | Đầu ra khả dụng | Thứ tự và cổng chuyển |
| --- | --- | --- |
| MVP 1 — Rental Marketplace | Auth/profile, guest discovery, tin/ảnh/tiện ích/giá, favorite, nhà/phòng, report và thao tác duyệt vận hành giới hạn. Bản đồ chỉ đưa vào nếu đạt điều kiện. | Identity, RLS và membership → nhà/phòng → soạn/duyệt tin → projection và tìm → favorite và report. Có test cross-account trước khi bật đọc công khai. |
| MVP 2 — Rental Connection | Chat một-một, lịch xem, yêu cầu thuê và thông báo theo sự kiện. | Chat và cursor → slot có kiểm tra xung đột → request → inbox và push sau khi có config. Chứng minh reconnect, chống trùng và truy cập báo cáo theo scope. |
| MVP 3 — Property Management | Khách ngoài, thỏa thuận phiên bản, giữ chỗ 24 giờ theo cấu hình server, bàn giao, kỳ thu/thực nhận tiền mặt hoặc chuyển khoản ngoài app, bảo trì, gia hạn/trả phòng/đối soát. Tiền cọc ghi riêng. | Phân bổ transaction và test cạnh tranh → khách và điều khoản → bàn giao → billing → bảo trì → kết thúc và số liệu. |
| Expansion | Thanh toán tự động, bù trừ cọc trực tiếp vào sổ hóa đơn, chữ ký số khi có yêu cầu, review nâng cao, Admin Web và mô hình chia giường. | Chọn theo kết quả pilot và chi phí. Xác nhận điều kiện pháp lý, vận hành và riêng tư với từng luồng. |

**Thước đo theo mốc.** MVP 1 theo dõi lượt xem chi tiết phí và tỷ lệ phản hồi từ kết quả tìm. MVP 2 đo tỷ lệ lịch đã xác nhận, yêu cầu được xử lý và độ trễ đồng bộ. MVP 3 đo hồ sơ được kích hoạt, tỷ lệ kỳ thu được ghi nhận, thời gian đối soát và số xung đột phòng bị từ chối đúng. Tránh tạo dữ liệu cá nhân mới chỉ phục vụ đo lường nếu tín hiệu tổng hợp đã đủ.

## 11. Database Design

### 11.1 Schema và các nguồn dữ liệu

| Schema | Mục đích | Mức truy cập đích |
| --- | --- | --- |
| `auth` | Danh tính, mật khẩu, OAuth, xác minh và phiên do Supabase quản lý. | Qua Supabase Auth hoặc tác vụ quản trị có quyền. Business dùng FK nullable đến bảng người dùng Auth. |
| `private` | Bảng nghiệp vụ, chính sách và helper cấp quyền, evidence, audit, idempotency, outbox. | Không có trong danh sách schema PostgREST expose. Các bảng áp RLS và grant tường minh theo vai trò sử dụng. |
| `api` | Read projections và RPC có tên rõ. | Chỉ expose schema này cho nghiệp vụ khi có migration đầu tiên. Guest chỉ thấy projection/RPC search công khai. |
| `storage`, `realtime`, `extensions` | Object metadata và policy, private channels, extension được duyệt. | Qua API dịch vụ tương ứng. PostGIS và btree_gist hướng PostgreSQL 17, enable tại migration của feature cần chúng. |

Hiện `supabase/config.jsonc` expose `public` cho foundation, đã tắt tự cấp quyền bảng mới. Chuyển sang `api` ở lát cắt backend đầu tiên và chỉ sau khi có grants, RLS và test ở local/dev. PostgreSQL là nguồn dữ liệu nghiệp vụ duy nhất. Firebase giữ trách nhiệm phân phối push và Crashlytics. Quan hệ quyền đi theo ID của từng nhà, phòng, tài khoản và hồ sơ thuê.

### 11.2 Phân lớp dữ liệu và vòng đời

| Nhóm | Hiển thị và lưu giữ |
| --- | --- |
| Công khai | Chỉ tin published phù hợp thời hạn, giá quảng cáo, tiện ích, khu vực xấp xỉ và ảnh đủ điều kiện. Ẩn khỏi API khi quyền công khai bị thu hồi. Bản đã xuất bản có thể giữ riêng cho audit. |
| Riêng tư nghiệp vụ | Membership, địa chỉ chính xác, lịch, hồ sơ thuê, ticket và hóa đơn chỉ theo quan hệ hiện tại hoặc quyền lịch sử được chỉ định. Sau trả phòng người thuê giữ quyền đọc điều khoản/sổ của mình trong hạn, quyền tạo ticket mới chấm dứt. |
| Nhạy cảm và case | Chứng từ, bản chứng minh và liên hệ ngoài được chỉ định reader tối thiểu. Chỉ thu trường phục vụ nghiệp vụ. Không đưa evidence vào log/Realtime/cache public. |
| Tạm thời | Đề xuất cấu hình khởi điểm gồm staged media hết hạn khoảng 24 giờ, lời mời 48 giờ, idempotency online 7 × 24 giờ và inbox mặc định 90 ngày. Các thời hạn là tham số đề xuất để kiểm thử, cần chốt theo pilot. Chống ghi trùng quan trọng vẫn tồn tại bằng FK/unique/version sau khi dọn idempotency keys. |
| Hóa đơn, thỏa thuận, audit và backup | Giữ theo lịch dữ liệu được chủ sản phẩm và pháp chế duyệt trước pilot dữ liệu thật. Tách hạn operational/audit và accounting. Legal hold hợp lệ tạm dừng dọn. Backup có lịch hết hạn và khi restore cần áp lại danh sách đã xóa hoặc hạn chế. |

Xóa tài khoản đi qua xác thực lại, ngừng quyền, thu hồi phiên/FCM, dọn thông tin hồ sơ tự quản lý và unlink Auth theo chính sách giữ dữ liệu. Giữ khóa tham chiếu tài khoản đã ẩn danh cho hồ sơ chung trong thời hạn phù hợp. Không cho Auth delete cascade xóa hóa đơn hay nội dung thỏa thuận đã chấp nhận. Khi có nghĩa vụ hoặc dữ liệu giữ theo quy định, trả trạng thái xử lý và chỉ giữ phần cần thiết. Dữ liệu Storage cần dọn riêng theo liên kết ownership trước khi xóa user Auth nếu dịch vụ yêu cầu.

[Supabase Securing your API](https://supabase.com/docs/guides/api/securing-your-api) · [Supabase Auth user management](https://supabase.com/docs/guides/auth/managing-user-data)

## 12. ERD & Data Dictionary

### 12.1 ERD tổng thể

```mermaid
erDiagram
    AUTH_USERS o|--o| ACCOUNTS : authenticates
    ACCOUNTS ||--o| PROFILES : describes
    ACCOUNTS ||--o{ PROPERTY_MEMBERSHIPS : joins
    PROPERTIES ||--o{ PROPERTY_MEMBERSHIPS : grants
    PROPERTIES ||--o{ ROOMS : contains
    ROOMS ||--o{ LISTINGS : advertised_as
    LISTINGS ||--o{ FAVORITES : saved_as
    ROOMS ||--o{ CONVERSATIONS : contextualizes
    ROOMS ||--o{ VIEWING_APPOINTMENTS : viewed_by
    ROOMS ||--o{ RENTAL_REQUESTS : requested_for
    ROOMS ||--o{ TENANCIES : used_by
    RENTAL_REQUESTS o|--o| TENANCIES : originates
    EXTERNAL_CONTACTS o|--o{ TENANCIES : contact_for
    TENANCIES ||--o{ ROOM_ALLOCATIONS : reserves
    TENANCIES ||--o{ AGREEMENT_VERSIONS : documents
    TENANCIES ||--o{ HANDOVER_EVENTS : records
    TENANCIES ||--o{ INVOICES : billed_by
    INVOICES ||--o{ PAYMENTS : receipted_by
    TENANCIES ||--o{ DEPOSIT_ENTRIES : accounts_for
    TENANCIES ||--o{ MAINTENANCE_REQUESTS : maintained_by
    TENANCIES ||--o{ SETTLEMENTS : reconciled_by
    ACCOUNTS ||--o{ NOTIFICATIONS : receives
    ACCOUNTS ||--o{ REPORTS : submits
    ACCOUNTS ||--o{ DEVICE_INSTALLATIONS : registers
```

### 12.2 ERD theo nhóm nghiệp vụ

```mermaid
erDiagram
    ACCOUNTS ||--o{ SYSTEM_ROLE_ASSIGNMENTS : authorized_by
    ACCOUNTS ||--o{ PROPERTY_MEMBERSHIPS : participates
    AREAS o|--o{ AREAS : contains
    AREAS ||--o{ PROPERTIES : locates
    AREAS o|--o{ LISTINGS : publicly_locates
    PROPERTIES ||--o{ ROOMS : has
    ROOMS ||--o{ LISTINGS : advertised_as
    LISTINGS ||--o{ LISTING_FEES : quotes
    LISTINGS ||--o{ LISTING_PHOTOS : displays
    MEDIA_ASSETS ||--o{ LISTING_PHOTOS : references
    ACCOUNTS ||--o{ MEDIA_ASSETS : stages
    AMENITIES ||--o{ LISTING_AMENITIES : describes
    LISTINGS ||--o{ LISTING_AMENITIES : offers
    LISTINGS ||--o{ FAVORITES : bookmarked
    ACCOUNTS ||--o{ FAVORITES : saves
```

```mermaid
erDiagram
    ACCOUNTS ||--o{ CONVERSATION_MEMBERS : joins
    ROOMS ||--o{ CONVERSATIONS : contextualizes
    LISTINGS o|--o{ CONVERSATIONS : starts_from
    CONVERSATIONS ||--o{ CONVERSATION_MEMBERS : has
    CONVERSATION_MEMBERS ||--o{ MESSAGES : sends
    ROOMS ||--o{ VIEWING_APPOINTMENTS : scheduled_for
    ACCOUNTS ||--o{ VIEWING_APPOINTMENTS : requests
    VIEWING_APPOINTMENTS ||--o{ VIEWING_SLOTS : proposes
    ACCOUNTS ||--o{ VIEWING_SLOTS : proposes
    ROOMS ||--o{ RENTAL_REQUESTS : applied_to
    ACCOUNTS ||--o{ RENTAL_REQUESTS : submits
    LISTINGS o|--o{ RENTAL_REQUESTS : originates
```

```mermaid
erDiagram
    PROPERTIES ||--o{ EXTERNAL_CONTACTS : manages
    ACCOUNTS o|--o{ TENANCIES : rents
    EXTERNAL_CONTACTS o|--o{ TENANCIES : contact_for
    ROOMS ||--o{ TENANCIES : occupied_under
    RENTAL_REQUESTS o|--o| TENANCIES : originates
    TENANCIES ||--o{ TENANCY_INVITATIONS : links_through
    TENANCIES ||--o{ ROOM_ALLOCATIONS : reserves
    TENANCIES ||--o{ AGREEMENT_VERSIONS : versions
    AGREEMENT_VERSIONS ||--o{ AGREEMENT_ACCEPTANCES : accepted_by
    TENANCIES ||--o{ HANDOVER_EVENTS : changes_possession
    TENANCIES ||--o{ MAINTENANCE_REQUESTS : receives
    ROOMS ||--o{ ROOM_METERS : measured_by
    ROOM_METERS ||--o{ METER_READINGS : records
    TENANCIES ||--o{ INVOICES : billed_under
    INVOICES ||--o{ INVOICE_ITEMS : lists
    AGREEMENT_VERSIONS ||--o{ INVOICES : prices
    INVOICES ||--o{ PAYMENTS : receives
    PAYMENTS ||--o| PAYMENT_REVERSALS : corrects
    TENANCIES ||--o{ DEPOSIT_ENTRIES : deposits
    TENANCIES ||--o{ SETTLEMENTS : reconciles
    SETTLEMENTS o|--o{ DEPOSIT_ENTRIES : justifies
```

```mermaid
erDiagram
    ACCOUNTS ||--o{ NOTIFICATIONS : receives
    NOTIFICATIONS ||--o| NOTIFICATION_OUTBOX : queues
    ACCOUNTS ||--o{ DEVICE_INSTALLATIONS : logs_in_on
    ACCOUNTS ||--o{ REPORTS : reports
    LISTINGS o|--o{ REPORTS : may_target
    MESSAGES o|--o{ REPORTS : may_target
    REVIEWS o|--o{ REPORTS : may_target
    PROPERTIES ||--o{ VERIFICATION_CASES : verifies
    ACCOUNTS o|--o{ VERIFICATION_CASES : host_subject
    LISTINGS o|--o{ VERIFICATION_CASES : listing_subject
    REPORTS o|--o{ MODERATION_DECISIONS : decides
    VERIFICATION_CASES o|--o{ MODERATION_DECISIONS : decides
    LISTINGS o|--o{ MODERATION_DECISIONS : decides
    TENANCIES ||--o{ REVIEWS : qualifies
    ACCOUNTS o|--o{ AUDIT_EVENTS : attributed_to
    ACCOUNTS ||--o{ OPERATION_KEYS : retries
```

ERD thể hiện các quan hệ chính. Các khóa scope, FK nguồn và cách giới hạn điều kiện được đặc tả bên dưới. `AUTH_USERS` là `auth.users` do Supabase cung cấp. Những bảng còn lại nằm ở `private` trong thiết kế đích. Đợt ghi trong từ điển là thời điểm cần tạo bảng, chưa phải trạng thái triển khai.

### 12.3 Quy ước kiểu và audit

- `id` là `UUID` do server sinh trừ khóa text/cặp cột ghi rõ. Trường `*_id` là UUID và dùng FK đến bảng đã nêu. Trường có `?` cho phép null theo nhánh nghiệp vụ. FK lịch sử mặc định RESTRICT hoặc SET NULL có chủ đích. CASCADE chỉ dùng cho liên kết phụ thuộc không giữ lịch sử, ví dụ favorite khi dọn tài khoản theo quy trình.
- `*_vnd` là `BIGINT` VND. Phép cộng/nhân trung gian dùng `NUMERIC` rồi kiểm giới hạn trước khi chuyển BIGINT. Chỉ số và số lượng dùng `NUMERIC(14,3)`. `*_on` dùng `DATE` theo lịch Việt Nam, `*_at` dùng `TIMESTAMPTZ`. Trạng thái/loại dùng `TEXT` với CHECK allowlist và thay đổi qua migration.
- Aggregate có thể sửa dùng `created_at, updated_at TIMESTAMPTZ`, `created_by UUID?` và `version BIGINT` tăng từ server. Bút toán, audit, bản chấp nhận bất biến có thời gian và actor tạo, không cần `updated_at` hoặc version chung. Idempotency/audit/outbox giữ correlation để đối soát. Con số giới hạn chi tiết theo mục 13.
- Mã vị trí là danh mục `TEXT` có bản ghi tên, tình trạng, quan hệ cấp trên. Địa chỉ chính xác là riêng tư. Listing chỉ có area công khai và `GEOGRAPHY(Point,4326)?` làm thô theo chính sách. Kiểm tra không truyền ngược tọa độ gốc vào JSON, URL, EXIF hoặc đối tượng trả về.

### 12.4 Identity, tài sản, công bố và ảnh

| Bảng, đợt và trách nhiệm | Trường chính, khóa và điều kiện | Visibility và vòng đời |
| --- | --- | --- |
| `accounts` · 1 · identity nghiệp vụ | `id` PK, `auth_user_id?` FK Auth UNIQUE, `status`, `restricted_at?`, `deletion_requested_at?`, `closed_at?`. User đang hoạt động cần ánh xạ Auth. | Riêng. Có thể giữ business ID đã unlink để đối chiếu lịch sử theo retention. |
| `profiles` · 1 · hồ sơ tự quản lý | `account_id` PK/FK, `display_name TEXT`, `avatar_asset_id?`, `phone_e164? TEXT`, `profile_status`. Quyền CTA không phụ thuộc trường phone. | Cá nhân. Chỉ tên hiển thị/avatar được duyệt ở context hợp lệ. PII riêng retention tài khoản. |
| `system_role_assignments` · 1 · quyền hệ thống | `id`, `account_id`, `role` như moderator/support-admin, `granted_at`, `granted_by?`, `revoked_at?`. Unique assignment hiện hành mỗi người/role. | Quản trị giới hạn, audit. Repo client không tự ghi. |
| `identity_outbox` · DB-02 · yêu cầu xử lý identity | `id UUID` là mã công việc, `account_id UNIQUE` FK, `kind=account_deletion_requested`, `created_at`. Account giữ `deletion_request_id` tham chiếu công việc bằng FK deferred. | Ghi cùng transaction đặt pending, audit và operation key. Service-only, chưa có worker/purge trong DB-02; bổ sung retention/legal hold và xử lý nghĩa vụ ở Authentication. Không thay notification_outbox của MVP 2. |
| `areas` · 1 · danh mục địa bàn | `code TEXT` PK, `parent_code? TEXT` FK self, `name TEXT`, `is_active BOOL`, `sort_key TEXT`. Kiểm lineage khi import. | Công khai projection theo danh mục. Giữ mã cũ khi cần đọc hồ sơ lịch sử. |
| `properties` · 1 · nhà | `id`, `area_code TEXT` FK, `name TEXT`, `address_exact TEXT`, `status`, `owner_membership_id`, `owner_guard=true`, version/audit. FK deferred `(id,owner_membership_id,owner_guard)` tới membership cùng nhà đang active/owner. Múi giờ nghiệp vụ mặc định toàn hệ thống. | Private theo nhà; giữ owner pointer khi archive để đọc lịch sử. |
| `property_memberships` · 1 · quyền theo nhà | `id`, `property_id`, `account_id`, `role owner/manager`, `status active/revoked`, ba BOOL độc lập `can_manage_rooms`, `can_manage_listings`, `can_manage_finances` mặc định false, `granted_by/granted_at/revoked_at`. Unique membership active nhà/người và partial unique active owner/nhà; generated is_active_owner phục vụ FK owner. Active owner bắt buộc cả ba grant true do server cấp rõ ở create/transfer. | G02 tại §15.4. Thay capability tạo grant mới, revoke bản cũ; không sửa mất lịch sử. Không có client tự sửa role/capability. |
| `rooms` · 1 · phòng vật lý | `id`, `property_id`, `code/name`, `floor SMALLINT`, `room_type`, `capacity SMALLINT`, `area_m2 NUMERIC(7,2)` dương, `status`, `out_of_service_reason/on?`, version. Unique `(property_id,id)` và lower(trim(code)) theo nhà. | Full projection cần rooms; listings chỉ room reference tối thiểu. Occupied dẫn xuất từ tenancy sau này, không nhận status này từ client. Giá/cọc thuộc listing/terms, không lưu vào phòng vật lý. |
| `property_transfers` · DB-03 · xác nhận chuyển owner | `id,property_id,from_membership_id,from_account_id,to_account_id`, previous_owner_mode revoke/manager cùng ba capability rõ, status pending/accepted/canceled, property_version snapshot, created/resolved_at. Composite FK nguồn membership cùng nhà; một pending/nhà. | Chỉ hai bên thấy proposal/receipt tối thiểu; AAL2, accept đúng recipient và version, giữ nguyên intent. Không tự đặt thời hạn ownership từ hold thuê 24h. OD-04a về chứng cứ thực tế vẫn phải chốt trước dữ liệu thật. |
| `listings` · 1 · tin | `id`, `property_id`, `room_id`, `title/description TEXT`, `room_type TEXT`, `rent_vnd, deposit_vnd`, `area_code_public? TEXT`, `public_point?`, `advertised_available_from_on?`, `status`, `published_at?, expires_at?`. Room FK có scope. | Công khai các trường chọn lọc khi published, private phần draft. Mốc khả dụng là thông tin quảng cáo. |
| `listing_fees` · 1 · giá phụ công bố | `id`, `listing_id`, `kind`, `label TEXT`, `cadence`, `pricing_mode`, `amount_vnd?`, `unit_label? TEXT`, `position SMALLINT`. Mức chưa biết dùng cờ trạng thái và amount null, không gán 0. | Công khai theo tin. Thay đổi cùng workflow tin. |
| `amenities`, `listing_amenities` · 1 · facet tiện ích | `amenities(code TEXT PK, label TEXT, is_active BOOL)`. Bảng nối `(listing_id, amenity_code TEXT)` PK/FK. | Danh mục công khai, liên kết theo quyền tin. |
| `media_assets` · 1 · vòng đời vật thể | `id`, `uploader_account_id`, `purpose`, `bucket_id TEXT`, `object_name TEXT`, `state`, `bytes BIGINT?`, `mime TEXT?`, `expires_at?`, `sha256 BYTEA?`. Unique bucket/path. `staged, ready, rejected, deleted`. | Riêng. Quyền xem qua liên kết tài nguyên, không dựa riêng vào uploader. Dọn tệp mồ côi và staging hết hạn. |
| `listing_photos` · 1 · ảnh tin | `id`, `listing_id`, `asset_id`, `position SMALLINT`, `alt_text? TEXT`. Unique tin/vị trí và tin/asset. Chỉ attach asset đúng loại/quyền, đã ready. | Projection media ID theo trạng thái tin. Tệp private và URL ngắn hạn. |
| `favorites` · 1 · lưu tin | PK `(account_id, listing_id)`, FK cả hai, `created_at`. | Chỉ account mình. Tin ngừng công bố hiển thị trạng thái không khả dụng, tránh join tên/ảnh đã bị thu hồi. |

### 12.5 Chat, lịch, yêu cầu và thuê

| Bảng, đợt và trách nhiệm | Trường chính, khóa và điều kiện | Visibility và vòng đời |
| --- | --- | --- |
| `conversations` · 2 · ngữ cảnh chat | `id, property_id, room_id, source_listing_id?, opened_by`, `status`, `last_message_seq BIGINT`, `last_message_at?`. FK nguồn đối chiếu scope. | Member hiện hành theo policy. Unique mở theo phòng/người khởi tạo. Giữ lịch sử có quyền. |
| `conversation_members` · 2 · participant | PK `(conversation_id, account_id)`, `side`, `joined_at`, `left_at?`, `last_read_seq BIGINT`. Một đại diện mỗi bên khi hội thoại mở trong MVP. | Thành viên trong scope theo row policy, mốc đọc monotone. |
| `messages` · 2 · tin nhắn | `id`, `conversation_id, sender_account_id` FK composite member, `seq BIGINT`, `client_message_id UUID`, `body TEXT`, `sent_at`, `hidden_at?`. Unique conversation/seq và conversation/sender/client ID. | Member được phép. Nội dung lịch sử có hạn lưu giữ. Ẩn một tin nhắn có audit và chính sách giữ evidence. |
| `viewing_appointments` · 2 · vòng đời lịch | `id, property_id, room_id, renter_account_id, source_listing_id?`, `status`, `share_exact_address BOOL`, `cancel_reason? TEXT`, `closed_at?`. | Chỉ tenant tương ứng và quản lý cùng nhà. Projection hướng dẫn đường kiểm quyền. |
| `viewing_slots` · 2 · đề xuất giờ | `id, appointment_id, room_id, proposer_account_id`, `starts_at, ends_at`, `state`, `expires_at?`, `confirmed_at?`. Range `tstzrange` sinh từ giờ. FK room của lịch và exclusion slot confirmed. | Theo lịch. Lưu thay đổi và hết hạn. |
| `rental_requests` · 2 · đăng ký thuê | `id, property_id, room_id, renter_account_id, source_listing_id?`, `desired_start_on, desired_end_on?`, `occupants SMALLINT`, `note? TEXT`, `status`, `decision_by?`, `decision_at?, expires_at`, `reason_public? TEXT`. | Người gửi và quản lý cùng nhà. Nguồn có thể tồn tại sau khi tin ẩn. |
| `external_contacts` · 3 · khách ngoài | `id, property_id`, `name TEXT`, `phone_e164? TEXT`, `email_normalized? TEXT`, `archived_at?`. Giữ liên hệ tối thiểu, không auto-merge theo số điện thoại. | Chỉ host khu vực nhà tương ứng, PII riêng. |
| `tenancies` · 3 · aggregate hồ sơ | `id, property_id, room_id, source_request_id?, external_contact_id?, tenant_account_id?, current_agreement_version_id?`, `status`. Unique source request nếu có. Cần ít nhất tenant hoặc external contact. Cả hai chỉ sau luồng liên kết đã xác nhận. | Quản lý nhà và tenant đúng hồ sơ, không trả external contact của người khác. |
| `tenancy_invitations` · 3 · lời mời link | `id, tenancy_id, created_by`, `intended_email TEXT`, `token_digest? BYTEA` UNIQUE, `expires_at, accepted_at?, revoked_at?`, `accepted_by?`, `delivery_state`, `attempts INT, available_at, claim_until?`. Tối đa một lời mời chưa kết thúc per tenancy theo lệnh. | Row kiêm hàng đợi email khi khách chưa có account ID. Token plaintext chỉ có trong email hợp lệ, không log hoặc lưu DB. Dọn dữ liệu tạm theo retention. |
| `room_allocations` · 3 · lịch có hiệu lực | `id, tenancy_id, room_id`, `start_on,end_on`, `stay DATERANGE` sinh, `state`, `hold_expires_at?, confirmed_at?, released_at?`. Hold bắt buộc mốc hết hạn do server cấp, mặc định 24 giờ. FK scope, một phân bổ hiệu lực mỗi hồ sơ và exclusion theo phòng/range. | Private. Guest chỉ thấy khả dụng quảng cáo được làm thô từ projection. Lịch cũ giữ audit. |
| `agreement_versions` · 3 · điều khoản | `id, tenancy_id`, `version_no INT`, `kind initial/renewal/amendment`, `status`, `term_start_on, term_end_on`, `rent_vnd, deposit_vnd`, `billing_day SMALLINT`, `fee_terms JSONB`, `terms_note? TEXT`, `terms_hash BYTEA?`, `offered_at?, expires_at?, accepted_at?`. Unique tenancy/version. `fee_terms` versioned schema với kind/unit/cách tính và giới hạn số dòng. | Snapshot nghiệp vụ bất biến từ offered, cho đúng tenant/host. Current pointer cùng tenancy. |
| `agreement_acceptances` · 3 · xác nhận từng bên | PK `(agreement_version_id, side)`, `actor_account_id, evidence_asset_id?`, `method`, `accepted_at`, `terms_hash BYTEA`. Method online hoặc recorded_external, lưu dấu vết người ghi. | Cùng quyền điều khoản, evidence theo scope. |
| `handover_events` · 3 · dấu vết giao phòng | `id, tenancy_id, actor_account_id, evidence_asset_id?`, `kind`, `effective_at, revoked_at?`, `method`, `actor_side`, `notes? TEXT`. Mỗi loại/bên tối đa một xác nhận hiệu lực trên cùng hồ sơ. Bên thứ hai xác nhận cùng mốc và kind ở lệnh chốt. | Cho đúng hồ sơ. Nếu đề xuất sai trước khi chốt, lệnh thu hồi ghi audit và tạo xác nhận mới. |

### 12.6 Kỳ thu, bảo trì, uy tín và delivery

| Bảng, đợt và trách nhiệm | Trường chính, khóa và điều kiện | Visibility và vòng đời |
| --- | --- | --- |
| `room_meters` · 3 · đồng hồ | `id, room_id`, `utility_kind`, `unit_label TEXT`, `serial? TEXT`, `opened_on, closed_on?`, `opening_value NUMERIC`, `previous_meter_id?`. Unique công tơ đang dùng mỗi phòng/loại. | Host quản lý, tenant xem chỉ số liên quan kỳ của mình. |
| `meter_readings` · 3 · chỉ số | `id, meter_id, recorded_by`, `read_on`, `value NUMERIC`, `supersedes_id?`, `superseded_at?`, `recorded_at`. Unique reading effective mỗi meter/date. | Lịch sử không ghi đè số đã được dùng ở hóa đơn. |
| `invoices` · 3 · hóa đơn nghiệp vụ | `id, tenancy_id, agreement_version_id, supersedes_id?`, `kind`, `period_start_on, period_end_on, due_on`, `status draft/issued/void`, `total_vnd, issued_at?, voided_at?, void_reason? TEXT`. Unique kỳ còn hiệu lực và kind. | Host và tenant có quyền. Draft chỉ host. Giữ theo retention nghiệp vụ. |
| `invoice_items` · 3 · dòng hóa đơn | `id, invoice_id, from_reading_id?, to_reading_id?`, `kind`, `label TEXT`, `quantity NUMERIC`, `unit_price_vnd`, `amount_vnd`, `position SMALLINT`. Cặp reading bắt buộc khi tính theo đồng hồ, lưu đơn giá dưới đúng phiên bản điều khoản. | Bất biến sau phát hành. Cùng phạm vi hóa đơn. |
| `payments` · 3 · khai báo và bút toán thu | `id, invoice_id, submitted_by, recorded_by?, proof_asset_id?`, `amount_vnd`, `method cash/bank_transfer`, `paid_at?`, `posted_at?`, `state pending_review/posted/rejected/canceled`, `external_reference? TEXT`, `client_receipt_id UUID`. Unique invoice/client ID. Tenant chỉ được tạo khai báo `bank_transfer/pending_review`. | Host và tenant theo hóa đơn. Chứng từ riêng. Trạng thái reversed dẫn xuất từ bảng đảo. |
| `payment_reversals` · 3 · bút toán đảo | `payment_id` PK/FK, `reversed_by`, `reversed_at`, `reason TEXT`. Chỉ toàn phần và một lần, số tiền lấy từ bản posted gốc. | Cùng quyền đọc khoản thu. Chỉ host có quyền tài chính ghi. |
| `deposit_entries` · 3 · sổ cọc | `id, tenancy_id, settlement_id?, actor_account_id`, `kind receipt/refund/reversal`, `method? cash/bank_transfer`, `amount_vnd` dương, `posted_at`, `reference? TEXT`, `reverses_entry_id?`. Thu/hoàn lưu phương thức đã xác nhận. Scope settlement đúng tenancy, số dư cọc không âm và một đảo mỗi bút toán gốc. | Riêng theo tenancy, tách khỏi thực thu tiền thuê và số dư hóa đơn. |
| `maintenance_requests` · 3 · ticket | `id, tenancy_id, opened_by, assigned_to?, asset_id?`, `title, description TEXT`, `priority`, `status`, `closed_at?`. Timeline trạng thái qua audit projection đã lọc. | Host, tenant liên quan. Chứng cứ riêng theo ticket. |
| `settlements` · 3 · đối soát | `id, tenancy_id, proposed_by, accepted_by?`, `revision_no INT`, `status`, `invoice_due_vnd, deposit_balance_vnd, deductions_vnd, net_due_vnd` có dấu, `ledger_snapshot JSONB` phiên bản/các ID nguồn, `finalized_at?`. Unique tenancy/revision, tối đa một bản finalized hiệu lực. `deductions_vnd` là khoản đã nằm trong hóa đơn, không cộng lần hai vào số dư. | Scope hồ sơ, bất biến khi chốt. Snapshot giữ căn cứ sau thay đổi sổ. |
| `notifications` · 2 · inbox | `id, account_id`, `event_id UUID`, `kind`, `resource_kind`, `resource_id UUID`, `created_at, read_at?`. Unique account/event/kind. Resource reference là con trỏ điều hướng, vẫn kiểm quyền khi mở. | Chỉ người nhận. Lưu tối thiểu, dọn theo retention. |
| `device_installations` · 2 · thiết bị FCM | `id, account_id`, `installation_id UUID`, `fcm_token TEXT`, `token_fingerprint BYTEA`, `app_variant TEXT`, `last_seen_at, revoked_at?`, `generation BIGINT`. Unique đang hoạt động theo app variant và installation/token fingerprint. | Service-only token. RPC self đăng ký/thu hồi, response không trả token. |
| `notification_outbox` · 2 · giao FCM | `id, notification_id` FK UNIQUE, `state`, `attempts INT`, `available_at, claim_until?, last_error_code? TEXT, delivered_at?`. Mỗi retry cùng event ID. Claim theo lease. | Service-only. TTL theo vận hành, không chứa nội dung nhạy cảm. |
| `reports` · 1, thêm đích theo mốc · báo cáo | `id, reporter_id, evidence_asset_id?`, `target_kind`, đúng một trong `listing_id?, message_id?, review_id?`, `reason_code, note? TEXT`, `status, assigned_to?, closed_at?`. | Người gửi thấy trạng thái của mình. Admin đúng scope thấy chứng cứ, mục tiêu không biết người báo cáo. |
| `verification_cases` · 1 · xác minh theo chứng cứ | `id, submitted_by, property_id, subject_account_id?, listing_id?, evidence_asset_id?`, `scope host/listing, state, expires_at?, decided_by?, decided_at?`. Host case gắn chủ trọ hiện hành và nhà, listing case gắn tin thuộc nhà. Một case mở theo tài nguyên/phạm vi. | Private. Public projection xác minh riêng theo scope, còn hiệu lực và đúng chủ/tin hiện tại. Xác minh email/OAuth thuộc Auth. |
| `moderation_decisions` · 1 · xử lý case hoặc tin | `id, actor_account_id`, đúng một `report_id?, verification_case_id?, listing_id?`, `action, reason_code, internal_note? TEXT, resolved_at`. Các quyết định nối tiếp được append. | Admin scoped. Trả thông báo đã lọc cho chủ thể bị tác động. |
| `reviews` · Expansion · đánh giá xác thực | `id, tenancy_id, reviewer_account_id`, `rating SMALLINT` 1–5, `body TEXT`, `state`, `published_at?`. Unique tenancy/reviewer, cần tenancy ended đủ điều kiện. | Công khai phiên bản đã duyệt với tên hiển thị phù hợp. Quan hệ thuê gốc vẫn riêng tư. |
| `audit_events` · 1 · audit | `id, actor_account_id?, property_id?`, `action, resource_kind, resource_id UUID, request_id UUID, occurred_at, metadata JSONB`. Allowlist keys, không sao chép PII, token hoặc full body. | Service/Admin đúng scope. Business timeline đọc projection riêng. Append-only và retention được duyệt. |
| `operation_keys` · 1 · idempotency | PK `(account_id, operation, idempotency_key UUID)`, `request_hash BYTEA`, `result_ref?, result_version? BIGINT, outcome_code TEXT, created_at, expires_at`. Result giữ mã/ID/version đã commit. | Service qua RPC, không đọc trực tiếp từ client. Dọn theo TTL sau khi có bảo vệ chống trùng bền. |

## 13. Constraints & Indexes

| Invariant / query | Cấu trúc và giao dịch dự kiến | Kiểm thử bắt buộc |
| --- | --- | --- |
| Phòng không chồng kỳ | `CHECK start_on < end_on`. Generated range `daterange(start_on,end_on,'[)')`. Extension `btree_gist`, exclusion GiST theo cùng `room_id` và `stay &&` cho held/confirmed. Unique từng tenure hiệu lực. Transaction lock dòng phòng, expire hold tới hạn rồi insert/confirm/extend. Không dùng `now()` trong predicate index. | Hai transaction cùng phòng/khoảng chỉ một thành công. Kỳ liền kề hợp lệ. Expiry đồng thời, cùng phòng khác tenant, gia hạn trùng kỳ sau và retry sau mất phản hồi. |
| Chiếm dụng thực tế | Partial unique `tenancies(room_id)` với `status IN ('active','ending')`. Handover lock phòng rồi khóa hồ sơ và phiên bản, kiểm actual time, phân bổ và trạng thái phòng. | Một người ở quá hạn chặn bàn giao người mới. Sau trả phòng, bàn giao mới phải kiểm lại trạng thái và lịch. |
| Tài nguyên cùng scope | FK composite cho phòng của nhà, khách ngoài của nhà, listing/request của phòng, phân bổ/lịch theo đúng phòng và agreement hiện hành cùng tenancy. Lệnh kiểm reading cùng meter/room và evidence cùng purpose trước attach. | Thử ghép request, khách ngoài, chứng từ hoặc room/property thuộc hai nhà khác nhau. FK hoặc server từ chối nguyên giao dịch. |
| Lịch xem confirmed | Exclude `room_id WITH =, slot WITH &&` cho trạng thái confirmed. Unique một slot confirmed và một đề xuất active mỗi lịch. Khóa lịch và xác nhận proposal có version. | Hai ứng viên xác nhận slot trùng, chọn đúng một. Đổi lịch thất bại vẫn giữ giờ cũ. |
| Unique nghiệp vụ | Unique partial owner hiện hành theo nhà, mã phòng theo nhà, tin published theo phòng, yêu cầu `submitted/approved` theo renter/phòng, nguồn request trên tenancy, seq chat và idempotency. Các lệnh thật kiểm hết hạn trước ghi. | Retry, double tap, deadlock retry, edit stale, chuyển chủ giữ owner cuối. |
| Khoản thu | Check tiền không âm theo trường, payment/deposit > 0, số người/công suất hợp lệ. Hóa đơn sống unique `(tenancy_id,kind,period_start_on)`. Khóa invoice và đọc posted net trước khi ghi. Tổng dòng và invoice khớp trong transaction. Dedupe theo receipt ID và mã giao dịch ngoài hệ thống nếu xác định duy nhất được. Định danh đảo theo payment PK. | Ghi hai khoản đồng thời vượt dư, nhập lại một chứng từ có mã duy nhất, đảo hai lần, không void khi có tiền đã thu, không sửa dòng đã issue. |
| Khoảng/kỳ/điện nước | Invoice kỳ bình thường không chồng theo tenancy và kind nếu hỗ trợ kỳ tùy biến. Check kỳ và due date phù hợp. Lock meter khi nhập và xác thực reading trước/sau. Sửa reading đã dùng bằng điều chỉnh tài chính, không xóa. | Chỉ số đảo, năm nhuận, ngày 29–31, rollover/reset, cùng kỳ do hai máy tạo. |
| Cursor và RLS | B-tree cho các FK sử dụng thường xuyên. `property_memberships(account_id,property_id)` partial active, reverse `(property_id,account_id)`; `tenancies(tenant_account_id,status,id)`; `conversation_members(account_id,conversation_id)`; `messages(conversation_id,seq DESC)`; `notifications(account_id,created_at DESC,id DESC)`; kiểm access path của policy. | EXPLAIN ANALYZE bằng DB staging/lokal có fixture lớn và role phù hợp. Kiểm tránh N+1 và permission join quét bảng lớn. |
| Tìm tin và bản đồ | Index partial published cho `(area_code_public,published_at DESC,id DESC)`, `(area_code_public,rent_vnd,id)`; bảng nối tiện ích có reverse index. Kiểu `geography` với GiST và `ST_DWithin` đơn vị mét nếu bật search radius. Sort gần cần tie-break ID và cursor theo filter. | Dữ liệu có giá bằng nhau không gây trùng trang. Tọa độ xấp xỉ và range limit. Đo hiệu năng trước thêm full-text/trigram. |
| Tác vụ nền | Outbox index `(available_at,id)` partial theo pending/retry và index lease cần dọn. Queue claim dùng `FOR UPDATE SKIP LOCKED`. Holds có `(hold_expires_at,room_id)` partial held. Report queue theo `status,created_at,id`. | Hai worker không claim đồng thời cùng lease còn hạn, worker chết có thể claim lại, app dedupe theo event ID. |

Thứ tự khóa thống nhất cho lệnh nhiều aggregate là nhà → membership cấp quyền → phòng → hồ sơ thuê hoặc lịch hẹn → phiên bản/slot → hóa đơn → bút toán. Có thể lọc quyền trước khi khóa nhưng phải kiểm lại sau khi đã khóa nhà và membership. Cùng thứ tự áp dụng cho chuyển chủ, thu hồi quyền và dọn hold. Lệnh có nhiều nhà/phòng khóa các ID theo thứ tự cố định trong mỗi lớp. Ánh xạ `23P01` theo ngữ cảnh phòng hoặc slot, `23505` theo constraint đã định danh. Với `40001` hoặc `40P01`, retry có giới hạn toàn giao dịch bằng cùng idempotency key.

Ví dụ minh họa cú pháp khóa lịch. Tên constraint và migration sẽ được kiểm ở lát cắt MVP 3.

```sql
-- Minh họa, chưa áp dụng cho database hiện tại
EXCLUDE USING gist (room_id WITH =, stay WITH &&)
WHERE (state IN ('held', 'confirmed'))
```

[PostgreSQL Range Types](https://www.postgresql.org/docs/17/rangetypes.html) · [btree_gist](https://www.postgresql.org/docs/17/btree-gist.html) · [Explicit Locking](https://www.postgresql.org/docs/17/explicit-locking.html) · [Retry khi serialization failure](https://www.postgresql.org/docs/17/mvcc-serialization-failure-handling.html) · [PostGIS ST_DWithin](https://postgis.net/docs/ST_DWithin.html)

## 14. Authorization Matrix

Ký hiệu **—** nghĩa là mặc định từ chối. Quyền liên quan đến tài nguyên cộng theo quan hệ thực tế và không vượt các điều kiện ở mục 8. `Authenticated` trong bảng là quyền cơ bản chưa có quan hệ; quyền Tenant/Landlord/Owner là bổ sung cho đúng scope. Thực hiện ghi theo RPC trừ tài nguyên có Data API mutation được nêu rõ.

| Tài nguyên và hành động | Guest | Authenticated User | Tenant | Landlord | Owner | Admin | Service |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Tin công khai, khu vực, ảnh công khai đủ điều kiện: đọc | Projection | Projection | Projection | Projection + nội bộ nhà mình | Nội bộ nhà mình | Case được giao + projection | Reconcile và expiry |
| Hồ sơ bản thân: đọc/sửa/xóa yêu cầu | — | Của mình | Của mình | Của mình | Của mình | Chỉ dữ liệu tối thiểu cho case | Đồng bộ identity và xóa theo retention |
| Membership: đọc/cấp/thu hồi | — | Xem grant của mình | — | Xem quyền của mình | Quản lý nhà mình, chuyển chủ có xác nhận | Chỉ điều tra theo case | Membership maintenance đã duyệt |
| Nhà/phòng: đọc/ghi/archive | — | Tạo nhà và được cấp owner qua RPC | Chỉ projection trong hồ sơ | Sửa theo quyền, archive phòng khi đủ điều kiện | Quản lý toàn nhà và archive nhà | Metadata trong case | Tác vụ trạng thái nội bộ giới hạn |
| Tin và xác minh: tạo/sửa/submit/ẩn/xóa | — | — | — | Soạn, submit, pause/archive theo nhà | Như manager | Review/publish/reject/remove/verify trong scope | Expire và gỡ projection |
| Yêu thích: đọc và đặt trạng thái lưu | — | Dòng của mình | Dòng của mình | Dòng của mình | Dòng của mình | — | Dọn theo retention |
| Hội thoại/tin nhắn: mở/đọc/gửi | — | Mở từ tin nếu đủ điều kiện | Member đúng hội thoại | Member và membership còn hiệu lực | Member và membership còn hiệu lực | Chỉ excerpt mục tiêu đã bị report trong case | Delivery metadata, tác vụ hết hạn |
| Lịch xem: đề xuất/confirm/hủy | — | Tạo từ tin đủ điều kiện | Lịch của mình | Quản lý lịch đúng nhà | Quản lý đúng nhà | Metadata cần thiết của case | Expire |
| Yêu cầu thuê: gửi/duyệt/rút | — | Gửi yêu cầu của mình | Đọc/rút của mình khi hợp lệ | Duyệt/từ chối đúng nhà | Duyệt/từ chối đúng nhà | Chỉ metadata case | Expire |
| Khách ngoài/invite: ghi/claim | — | Claim đúng lời mời đã xác minh | Claim và xem tenancy được link | Quản lý liên hệ/invite đúng nhà | Quản lý đúng nhà | — trừ case có căn cứ | Gửi lời mời/expire |
| Tenancy, agreement và handover: đọc/chốt | — | — | Đọc/phản hồi phần mình | Tạo, offer, chấp nhận phía chủ và bàn giao | Như manager | Xem hạn chế theo case | Expiry và đối soát hệ thống |
| Hóa đơn, meter, tiền, cọc: đọc/ghi | — | — | Đọc phần thuộc hồ sơ mình, báo đã chuyển | Đọc/ghi đúng nhà khi có grant tài chính | Đọc/ghi đúng nhà khi có grant tài chính | Chỉ trích xuất đã duyệt theo case | Job phát hành nếu được cấp riêng về sau |
| Ticket, gia hạn, trả phòng/đối soát | — | — | Tạo/phản hồi và xác nhận phía mình | Quản lý đúng nhà | Quản lý đúng nhà | Chỉ case liên quan | Lịch nhắc và tác vụ thời hạn |
| Thông báo, token và read receipt | — | Đọc/mark inbox mình, quản lý installation của mình | Như authenticated | Như authenticated | Như authenticated | — | Gửi push, thu hồi token invalid |
| Báo cáo và đánh giá | Đọc review published khi bật | Gửi và đọc trạng thái report của mình | Review đủ điều kiện sau thuê | Báo cáo của mình, phản hồi review nếu có quyền | Như landlord | Xử lý case/verify có AAL2 | Dọn spam/rate-limited job phù hợp |
| Audit, số liệu và queue | — | — | Timeline đã lọc của hồ sơ mình | Thống kê đúng nhà, phần tài chính yêu cầu grant | Thống kê đúng nhà, phần tài chính yêu cầu grant | Audit vụ việc được giao, thao tác hệ thống đúng quyền | Outbox, audit write và cleanup |

## 15. RLS & Storage Policies Design

### 15.1 PostgreSQL Grants, RLS và RPC

1. Mặc định bảng nghiệp vụ nằm trong `private`. Revoke grant mặc định từ `PUBLIC`, `anon` và `authenticated` cho bảng, sequence và EXECUTE function. Chặn CREATE schema từ client. Áp dụng default privileges cho role tạo migration và audit grant hiện hữu. Chỉ cấp schema `api` và các đối tượng theo đúng entry point.
2. Public views là allowlist cột. Với `security_invoker = true`, vai trò gọi cần SELECT tối thiểu cho cột nền và policy SELECT trên hàng đủ điều kiện. Giữ `private` ngoài exposure, kiểm view lồng và cột JSON dẫn xuất. Guest có thể đọc listing published có expiry hợp lệ, topic public chỉ chứa dữ liệu niêm yết. Read helper cần tham chiếu nhà/phòng dùng hàm trả boolean/minimal projection đã xét quyền, tránh grant địa chỉ hoặc profile riêng tư cho guest.
3. Scoped views dùng `current_account_id()`, `is_property_member(property_id,capability)`, `is_tenancy_party(tenancy_id)` và `is_conversation_member(conversation_id)` ở `private`. Helper dùng danh tính trong Auth context, kiểm account active theo hành động và trả false khi không có danh tính. Để tránh RLS vòng lặp trên bảng nguồn quyền, cân nhắc helper definer nhỏ do role NOLOGIN, NOBYPASSRLS chuyên đọc cột quyền sở hữu. Grant SELECT và policy chính sách chỉ cho role đó, không cấp role cho client.
4. Read RPC ưu tiên invoker. Lệnh nhiều bảng dùng definer khi không thể cấp DML trực tiếp cho client. Chủ function là role ít quyền, không dùng owner bảng. Mỗi role lệnh có grants trên đúng bảng/cột và RLS riêng khi cần, không dùng BYPASSRLS. Function định danh actor và scope trước khi đọc chi tiết hoặc ghi, có `search_path = ''`, schema-qualify, không SQL động theo chuỗi client. Quản lý quyền EXECUTE ngay trong migration, revoke định mặc định từ `PUBLIC`; explicit grant RPC theo tên và signature. Thao tác service không cấp PUBLIC/anon/authenticated.
5. RLS SELECT dùng `USING` cho hàng được xem. INSERT dùng `WITH CHECK` cho hàng mới. UPDATE cần cả `USING` cho hàng cũ và `WITH CHECK` cho hàng mới, kết hợp column grants/constraint ngăn đổi owner hoặc scope. Với favorite, policy DELETE dùng `USING` và grant DELETE chỉ cho role của RPC đã cấp quyền. Audit, tiền, điều khoản và hàng đã công bố dùng lệnh riêng. Không grant `TRUNCATE` hoặc table ownership cho vai trò client.
6. Admin RPC kiểm role hệ thống hiện tại và `aal2` cho công việc nhạy cảm, thêm kiểm vụ việc, lý do, audit. Edge của người dùng xác minh JWT và gọi RPC/vận hành Storage sau kiểm capability. Dispatcher dùng identity service theo scope riêng. Service-role key chỉ nằm phía server khi thực sự cần và không dùng để thực hiện proxy tùy ý thay cho user RLS.

| Nhóm bảng | SELECT dự kiến | INSERT / UPDATE / DELETE |
| --- | --- | --- |
| Accounts/profiles | Self hoặc projection tối thiểu trong quan hệ hợp lệ. `accounts` tra qua helper, không trả Auth UID cho client. | Profile update qua RPC/allowlist fields. Identity link và state qua Auth/service. Delete qua quy trình tài khoản. |
| Nhà, phòng, tin và ảnh | Host theo active membership. Tenant đúng lease xem projection địa chỉ/quyền cần thiết. Guest chỉ tin/giá/ảnh đã publish. Columns public/private theo projection. | Mutations qua RPC xác minh nhà/phòng và dữ liệu. Không client UPDATE trực tiếp trạng thái, chuyển scope hoặc xóa resource có lịch sử. |
| Favorites | Own. | Chỉ RPC `set_favorite`. Role lệnh có INSERT/DELETE và policy hạn chế own, INSERT còn kiểm tin công khai, DELETE vẫn cho khi tin đã ẩn. Không UPDATE. Gửi lại cùng trạng thái là no-op. |
| Chat, lịch và yêu cầu | Member/participant hiện hành và đúng property. Request applicant same identity hoặc host đúng nhà. | RPC lấy actor từ phiên. Realtime chỉ invalidation. Từ chối spoof sender, update seq client gửi, thuê chéo nhà hoặc ghi đè proposer. |
| Tenancy, agreement, finance và ticket | Tenant đã link đúng hồ sơ hoặc host theo quyền. Hóa đơn, khoản thu và cọc yêu cầu membership tài chính cho phía quản lý. Chứng từ qua service cấp URL scope. | Chỉ RPC và lệnh service. Người thuê chỉ báo đã chuyển, người có grant tài chính mới ghi posted/reversed. Bút toán đã vào sổ giữ bất biến. |
| Reports, case và audit | Self report status đã lọc, Admin theo vụ việc, audit raw service-only. | Submit/report/decide qua RPC. Audit events append-only từ transaction, truy cập chứng cứ có audit riêng. |
| Inbox, device, outbox và idempotency | Inbox own, server không expose token thực, outbox/key service-only. | Mark read và register/revoke qua RPC. Service claim, retry và append inbox. |

[Row Security Policies](https://www.postgresql.org/docs/17/ddl-rowsecurity.html) · [Invoking roles và CREATE VIEW](https://www.postgresql.org/docs/17/sql-createview.html) · [CREATE FUNCTION và SECURITY DEFINER](https://www.postgresql.org/docs/17/sql-createfunction.html) · [Supabase RLS](https://supabase.com/docs/guides/database/postgres/row-level-security) · [Supabase securing API](https://supabase.com/docs/guides/api/securing-your-api) · [Supabase Edge Function auth](https://supabase.com/docs/guides/functions/auth) · [Supabase MFA](https://supabase.com/docs/guides/auth/auth-mfa)

Fixture xác nhận helper definer gọi `auth.uid()` cần quyền `USAGE` trên schema `auth` và `EXECUTE` đúng hàm theo quyền của role chạy helper. Ở local, migration bằng `postgres` không cấp được quyền schema `auth`. Quản trị viên có thẩm quyền trên schema đã cấp riêng quyền thiếu cho role lệnh `NOLOGIN` của fixture. Hosted Dev hiện expose `public` và `graphql_public`. Khi triển khai migration nghiệp vụ đầu tiên, đối chiếu quyền mặc định của schema `public`, kiểm cấu hình expose `api`, xác minh explicit grants cho từng contract `api` và kiểm quyền helper với role triển khai trên Hosted Dev. Nếu cần một helper khác, kiểm nguồn identity từ JWT do gateway xác minh và chạy lại các phép thử revoke, guest và chéo nhà.

### 15.2 Storage và đường đọc file

| Bucket private | INSERT và finalize | SELECT và xóa |
| --- | --- | --- |
| `listing-media` | Host được cấp upload intent hữu hạn, path chuẩn theo scope và random asset ID. Policy kiểm đúng staged row, host còn quyền, loại bucket và hết hạn. Finalize kiểm dung lượng, MIME thực, metadata, bỏ EXIF cần thiết và ready trước khi attach. | Guest chỉ yêu cầu URL ngắn hạn cho asset ready gắn tin công khai. Host đúng nhà xem bản nháp. Tạm ẩn/rút quyền chặn mint URL mới. URL đã ký còn hiệu lực đến TTL nên chọn TTL ngắn. |
| `tenancy-media` | Tenant/host đúng hồ sơ/ticket/hóa đơn theo purpose. Review upload và finalize trước khi dùng làm bằng chứng. | Cấp URL sau khi kiểm viewer theo đúng relation và purpose. Không phát qua Realtime/FCM. Cleanup chỉ khi asset mồ côi hoặc đủ điều kiện retention. |
| `moderation-media` | Uploader là người báo cáo/chủ hồ sơ xác minh đã được cấp intent. Áp size/MIME/quota và kiểm quyền case. | Admin đúng case và AAL2 đọc chứng cứ. Chủ thể bị report chỉ xem thông tin đã lọc theo policy. Audit truy cập/chuyển quyền, dọn theo case retention. |

INSERT của app dùng `storage.objects` policy `WITH CHECK`. Không cấp quyền list bucket, upsert/overwrite, copy/direct delete. Cấp signed URL ở Edge có route riêng, xác thực tùy theo loại projection, reauthorize bằng RPC trước khi mint. Cấm gửi path tùy ý từ client vào thao tác ký. Bản gốc upload và bản phục vụ có thể dùng path khác nhau để kiểm nội dung. Giới hạn byte và quota là cổng chuẩn trước cất tệp, sau đó kiểm nội dung lại ở finalize. Remove quyền thì dừng ký và rút projection, dọn vật thể qua Storage API với task có quyền.

[Supabase Storage Access Control](https://supabase.com/docs/guides/storage/security/access-control) · [Supabase Realtime Authorization](https://supabase.com/docs/guides/realtime/authorization)

### 15.3 Tình huống kiểm quyền trọng yếu

- Guest đoán UUID tin nháp, phòng, địa chỉ hoặc Storage path thì nhận dữ liệu rỗng/lỗi không tiết lộ. Khi tin bị ẩn, guest không còn list/mint URL mới.
- Tenant A gửi ID invoice hoặc tenancy của B. RLS và lệnh kiểm độc lập đều từ chối. Thử chèn `account_id`, `property_id`, `sender_account_id` của người khác vào payload.
- Chủ X có quyền ở nhà A nhưng đoán phòng/tin ở nhà B. Kiểm composite FK và membership khi chuyển stage, kể cả Admin không có case liên quan.
- Một host mất membership hoặc người dùng rời hội thoại. Refetch/read/send và mint URL mới bị từ chối. Kênh Realtime có thể giữ quyền join cũ tới khi refresh nên payload tuyệt đối tối thiểu và phải re-check ở endpoint payload thực tế.
- Tenant cố post/reverse thanh toán, người dùng cơ bản gọi admin/worker RPC hoặc Storage API upsert vào tệp chứng cứ. Mọi đường đều bị từ chối và không tạo side effect.

### 15.4 G02 — Ma trận quyền nhà đã chốt tại DB-03

Hộp sửa thành viên có ba công tắc độc lập. Mock cấp cả ba quyền khi tạo owner, còn `operationsHostScope()` tính riêng quyền vận hành phòng và quyền tài chính. Theo BR-01/OD-04, backend lấy quyền từ membership hiện hành tại đúng property, với account đủ điều kiện DB-02. Mode UI và role moderator độc lập với quyền nhà. [Hộp sửa thành viên](app/src/main/java/vn/rentora/app/feature/management/ManagementProperties.kt) · [Domain contract](app/src/main/java/vn/rentora/app/feature/management/ManagementContract.kt) · [Mock](app/src/debug/java/vn/rentora/app/feature/management/ManagementDemo.kt) · [Operations scope](app/src/main/java/vn/rentora/app/feature/management/ManagementViewModel.kt)

| Action / projection | Owner | Manager | Phạm vi và mapping mock |
| --- | --- | --- | --- |
| Tạo nhà | User verified/active có thể tạo | User verified/active có thể tạo | Người tạo thành owner với ba grant explicit true cùng commit, không xét mode UI. |
| Header/chọn nhà | Có | Membership active, kể cả ba capability false | Chỉ id/name/area/status/version và capability của mình. Không có địa chỉ chính xác hoặc danh sách thành viên. |
| Đọc địa chỉ và phòng đầy đủ; tạo/sửa/out_of_service/archive phòng | Có grant rooms true | Chỉ can_manage_rooms | Map canManageRooms. Chỉ sửa room cùng property; không tự đổi property_id hoặc gửi Occupied. |
| Room reference cho chọn phòng soạn tin | Có | rooms hoặc listings | Chỉ id/code/name/status; không mở full room/private address cho listings-only. |
| Tin đăng và công bố (DB-04) | Có grant listings true | Chỉ can_manage_listings | Map canManageListings; không suy ra từ rooms hay finance. Chưa triển khai listings ở DB-03. |
| Tài chính (DB-07/08) | Có grant finance true | Chỉ can_manage_finances | Map **canViewFinance → quyền quản lý tài chính**, gồm đọc, ghi thực nhận, đảo khoản, cọc/đối soát theo contract; không đổi thành read-only. Không có finance RPC trong DB-03. |
| Sửa thông tin/archive nhà | Có | Không | canEdit suy ra owner; archive nhà atomically archive phòng, giữ lịch sử và owner pointer. |
| Roster, cấp/đổi/thu hồi manager | Có | Không, kể cả có cả ba capability | canManageMembers suy ra owner. Không sửa chính owner qua lệnh manager; không có input role tùy ý. Roster chỉ account ID/display name/role/grants, không Auth UID/phone. |
| Propose/cancel chuyển chủ | Owner hiện tại + AAL2 | Không | Accept/decline chỉ recipient + AAL2. Hai bên phải hiện hành/đúng intent; không tự chuyển quyền bằng caller owner_id. |

`is_property_member(property_id, capability)` chỉ kiểm grant tương ứng hoặc owner cho action quản trị; capability không có OR owner ngầm để bỏ qua finance flag. Archived giữ quyền đọc lịch sử, nhưng command chặn mutation. Owner luôn có ba grant true được constraint bảo vệ; chuyển chủ phải chọn revoke chủ cũ hoặc cấp manager với ba cờ explicit (có thể tất cả false).

Thứ tự row lock nhà → membership theo UUID → room/transfer; kiểm lại actor/capability sau khi khóa. Gate advisory cho actor/operation/key diễn ra trước row locks để serialize idempotency, không thay thứ tự aggregate. Unique active owner bảo đảm tối đa một; owner pointer FK deferred bảo đảm ít nhất một khi commit, kể cả SQL privileged. Bản archived giữ cùng invariant để giữ lịch sử. [PostgreSQL constraints](https://www.postgresql.org/docs/17/ddl-constraints.html)

Tách role NOLOGIN/NOBYPASSRLS đọc/lệnh, không sở hữu bảng. Read RPC definer trả allowlist theo scope; client không SELECT trực tiếp properties/memberships/rooms/transfers. Property reader chỉ được SELECT account_id/display_name từ profiles, không phone; policy bổ sung cho role đó không mở RLS profile của authenticated. Identity helper EXECUTE phải do đúng owner rentora_identity_read cấp; không coi GRANT thành công khi creator chỉ có EXECUTE mà thiếu grant option. Không thêm quyền schema auth cho property roles: tái sử dụng helper DB-02.

## 16. Data API, RPC & Edge Function Contracts

### 16.1 Giao ước chung

- **Đọc** qua Supabase Data API trên schema `api` hoặc read RPC khi cần filter nhiều điều kiện, bán kính hoặc aggregate. Phân trang theo keyset với `limit` mặc định 20, tối đa 50 ở danh sách công khai. Response `items, next_cursor?, fetched_at`. Cursor opaque, gắn sort, filter và môi trường. Cursor hết hiệu lực hoặc không khớp khởi động lại trang đầu.
- **Ghi** qua PostgREST RPC. Command nhận ID, trường nghiệp vụ, `expected_version` khi chỉnh sửa aggregate và `idempotency_key UUID` cho lệnh có side effect. Không lấy quyền từ các trường caller gửi. Kết quả chuẩn `resource_id, status, version?, committed_at, replayed` và dữ liệu dẫn xuất tối thiểu khi cần. Thời điểm dùng đồng hồ server sau khi cần khóa. Version snapshot của điều khoản dùng kèm `terms_hash`.
- **Idempotency.** Một transaction kiểm actor, quyền và khoá logic, ghi key/hash, thực hiện lệnh, ghi audit/outbox cùng kết quả đã commit. Retry cùng key/payload kiểm lại quyền trước khi trả kết quả cũ. Khác payload trả `IDEMPOTENCY_MISMATCH`. Tránh lưu full request/response có PII trong key store. Tin nhắn và bút toán dùng định danh nghiệp vụ độc lập với TTL.
- **Xung đột/mất mạng.** Mặc định không cập nhật UI theo giả định lệnh nhạy cảm đã commit. Khi mất phản hồi, giữ dữ liệu form và key, retry cùng payload hoặc refetch theo resource/client ID. Nếu version đã thay đổi, tải lại và yêu cầu xác nhận lại. Khi server reject tài nguyên ngoài scope, đọc ra `NOT_FOUND` hoặc lỗi tương đương để hạn chế lộ tồn tại.
- **Chuyển lỗi.** Lỗi nghiệp vụ từ RPC trả mã an toàn theo HTTP đã quy ước. Ví dụ PostgREST custom SQLSTATE `PT409` có thể truyền `ROOM_UNAVAILABLE` trong trường `message` đã kiểm. Edge dùng HTTP và mã cùng tập. App chỉ map mã đã định nghĩa, với lỗi còn lại dùng thông báo chung và request ID. Test không phản chiếu raw SQL/headers/payload nhạy cảm.

| HTTP | Mã dùng trong contract | Hành vi Android |
| --- | --- | --- |
| 400/422 | `INVALID_INPUT`, `INVALID_CURSOR`, `INVALID_PERIOD`, `MEDIA_REJECTED` | Gắn lỗi đúng trường hoặc reset cursor. Không retry nguyên trạng. |
| 401 | `AUTH_REQUIRED`, `SESSION_EXPIRED` | Refresh single-flight một lần khi phù hợp, sau đó đăng nhập lại nếu cần. Giữ đích hợp lệ, không log token. |
| 403 | `EMAIL_VERIFICATION_REQUIRED`, `FORBIDDEN`, `STEP_UP_REQUIRED`, `ACCOUNT_RESTRICTED` | Điều hướng xác minh hoặc step-up nếu áp dụng. Xóa projection riêng khi quyền bị thu hồi. |
| 404 | `NOT_FOUND`, `LISTING_UNAVAILABLE` | Hiện tài nguyên không còn khả dụng và cập nhật danh sách. |
| 409 | `VERSION_CONFLICT`, `INVALID_TRANSITION`, `ROOM_UNAVAILABLE`, `ROOM_STILL_OCCUPIED`, `SLOT_CONFLICT`, `HOLD_EXPIRED`, `AMOUNT_EXCEEDS_BALANCE`, `IDEMPOTENCY_MISMATCH`, `LEDGER_CHANGED` | Tải trạng thái mới. Hiện nguyên nhân nghiệp vụ phù hợp và giữ form. Lệnh sửa payload dùng key mới. |
| 429/503 | `RATE_LIMITED`, `TEMPORARY_UNAVAILABLE` | Backoff theo Retry-After khi có, thêm jitter và giới hạn lần retry. |
| Transport | `OFFLINE`, `TIMEOUT`, `UNREACHABLE` do app map | Giữ context phù hợp, đánh dấu stale. Lệnh đã gửi nhưng chưa nhận response dùng key cũ để đối soát. |

[PostgREST custom errors](https://docs.postgrest.org/en/stable/references/errors.html) · [Supabase securing API](https://supabase.com/docs/guides/api/securing-your-api)

### 16.2 MVP 1 — Identity, khám phá, quản lý tin và báo cáo

| Interface / contract | Actor và request → response | Validation, giao dịch và xử lý lỗi |
| --- | --- | --- |
| Supabase Auth email/Google | Guest gửi email/password hoặc thực hiện Google OAuth qua Supabase. Xác minh và reset dùng callback đã allowlist. Trả `Session` Supabase hoặc trạng thái chờ xác minh. | PKCE/redirect validation ở client. Auth xử lý token/signature/expiry. Tạo account idempotent theo auth.uid() sau sign-in hợp lệ. Không tự link danh tính chỉ từ thông tin email nhập tay. |
| `GET api.me` / `upsert_profile` | User đọc account/profile và sửa danh sách trường cho phép với expected version. Trả summary/account scope và version. | Account active, độ dài tên, phone/avatar đúng quyền. Lưu profile/account bootstrap theo unique Auth link. Mode UI lưu local, không chuyển quyền. |
| `request_account_deletion` | User tái xác thực, xác nhận yêu cầu → mã công việc và status. | RPC đặt pending và ghi audit/outbox. Service chạy unlink/dọn theo retention và trạng thái nghĩa vụ. Repeat cùng key trả mã đã tạo. |
| `search_listings` / `GET api.listing_detail` | Guest/user. `area_codes, rent_min/max?, room_type?, amenity_codes?, desired_start_on?, sort, cursor, limit, center/radius?` → page projection. Chi tiết theo listing ID. | Limit khu vực/bán kính/result size, search chỉ dùng bản published đủ hiệu lực, không lọc theo địa chỉ riêng. Response không lộ owner IDs không cần thiết. Tin không công khai trả unavailable. |
| `GET api.my_favorites` / `set_favorite` | User. `listing_id, saved: Boolean` → trạng thái mới. Projection trả tên/ảnh chỉ khi tin còn công khai, nếu tin ẩn trả reference và unavailable. | Ghi own row duy nhất và lệnh mong muốn thay vì toggle. Owner check server. Gỡ favorite được phép khi listing ẩn. Concurrent update cùng người xử lý thứ tự theo server. |
| `create_property`, `update_property`, `save_room`, `archive_asset` | User tạo nhà, host sửa theo scope. Fields gồm area, tên, địa chỉ, mã phòng, capacity, version. Trả property/room ID và state. | Create property + một owner membership với grant tài chính rõ ràng trong cùng commit. Kiểm scope, unique code và archive. Chỉnh tin qua lệnh khác. |
| `change_property_membership` / `transfer_property` | Owner đúng nhà. Payload nêu manager được cấp/thu hồi và có cấp quyền tài chính hay không. Chuyển chủ cần chủ mới chấp nhận. Trả membership state. | Khóa nhà và membership rồi kiểm quyền hiện hành. Trong cùng commit giữ đúng một owner, ghi grant của người mới và thu hồi hoặc hạ quyền người cũ theo bàn giao. Invalidate quyền cũ, ghi audit. |
| `save_listing`, `submit_listing`, `pause_listing` | Host theo nhà. Content, fees, amenities, media IDs, available date, version → ID/state. | Room đúng scope, chuẩn giá/ảnh, trạng thái cho phép. Chỉnh material fields không thay đổi kỳ thuê. Submit kiểm media ready và kích hoạt review. Pause chặn tiếp nhận mới. |
| `begin_upload`, Storage upload, Edge `finalize_media`, Edge `get_media_url` | Actor có quyền purpose. Begin trả asset ID/path cố định. Upload bytes. Finalize trả ready/rejected. URL trả expiry. | Mục 15.2. File lỗi được quarantine/dọn theo TTL. Finalize idempotent theo asset ID và bytes/hash. URL mới phải reauthorize, lặp có rate limit. |
| `submit_report`, `submit_verification`, `moderate_resource` | User báo cáo hoặc host nộp xác minh, Admin xử lý theo case. Trả ID/status và mã công khai đã lọc. | Check target theo scope, reason, size/evidence, dedupe. Decision khóa case/tin cùng mutation và audit, AAL2 khi cần. Mô hình local/dev có công cụ vận hành scope hẹp dùng JWT quản trị, giao diện Admin Web triển khai sau. |

**Contract DB-02 đã triển khai, chưa tích hợp Android/Hosted:**

- `GET api.me` là invoker view: account_id/status/account_version/deletion_request_id, display_name/phone/avatar/profile_status/profile_version của chính mình; không trả Auth UID hoặc role hệ thống. Restricted/pending có thể xem summary để biết trạng thái; closed, session bị thu hồi hoặc Auth chưa xác minh không thấy hàng. `current_account_id()` chỉ trả active account.
- `api.upsert_profile(p_display_name text, p_phone_e164 text, p_expected_version bigint, p_idempotency_key uuid)`: tên trim 1–100 ký tự, phone nullable định dạng E.164; profile version tăng server. Avatar chỉ null trong DB-02, DB-04 bổ sung media FK/validation. Không có input actor/status/mode/role.
- `api.request_account_deletion(p_confirm boolean, p_expected_version bigint, p_idempotency_key uuid)`: explicit confirm, account version và xác thực gần đây. Cửa sổ kỹ thuật 5 phút theo timestamp của AMR do Auth ký (password/OAuth hoặc MFA được hỗ trợ); không lấy `iat` mới sau refresh, không chấp nhận recovery/refresh đơn độc. Thiếu bằng chứng trả STEP_UP_REQUIRED, không bắt buộc thêm MFA cho thao tác người dùng này. [JWT claims](https://supabase.com/docs/guides/auth/jwt-fields) · [AMR và step-up](https://supabase.com/docs/guides/auth/auth-mfa)
- Hai RPC trả envelope §16.1: resource_id/status/version/committed_at/replayed. Profile dùng account ID làm resource ID; deletion dùng job ID. Replay giữ ID/version/thời điểm đã commit và đặt replayed=true, vẫn kiểm quyền hiện hành. Pending deletion chỉ cho replay đúng yêu cầu đã ghi; chưa unlink, purge hoặc bỏ qua nghĩa vụ.
- Bootstrap chạy từ Auth insert/confirmation và backfill verified identities khi migration, unique auth_user_id, không lấy quyền/tên từ raw_user_meta_data. Auth ID không được thay thế; chỉ unlink account đã closed qua quy trình service, không tái mở/rebind account closed. FK RESTRICT bảo vệ lịch sử.
- DB-02 có audit account append-only (`target_account_id`, `target_version`, `correlation_id`) và operation_keys chỉ lưu hash/result tối thiểu, chưa purge. Các trường scope resource/nhà, action và TTL trong dictionary được mở rộng ở checkpoint sử dụng chúng; không ghi body/PII vào audit. Identity outbox đảm bảo yêu cầu xóa không mất sau commit; worker thuộc Authentication.

**Contract DB-03 triển khai local:**

- Catalog `GET api.areas/amenities` là invoker views, chỉ row active cho anon/authenticated; không client write. Không seed địa bàn/tham số sản phẩm thật trong migration. Import area phải kiểm lineage và serialize transaction quản trị; constraint trigger phát hiện cycle, giữ FK lịch sử. OD-01a chưa bị chốt thay.
- Read RPC `list_properties(p_after?,p_limit?)`, `get_property(p_property_id)`, `list_rooms/room_references/get_property_members(p_property_id,p_after?,p_limit?)`, `list_property_transfers(p_after?,p_limit?)`. Collection trả items/next_cursor/fetched_at, UUID keyset, default 20/max 50. Xem roster chỉ owner; transfer chỉ hai bên và không có địa chỉ. Member khác scope nhận NOT_FOUND; header đúng nhà không đồng nghĩa có mọi action.
- `create_property(name,area_code,address_exact,idempotency_key,status=active)`; `update_property(property_id,name,area_code,address_exact,status,expected_version,idempotency_key)`; `save_room(property_id,room_id?,code,name,floor,room_type,capacity,area_m2,status,reason?,expected_version,idempotency_key)`. Tên tham số SQL có prefix p_. New resource dùng expected_version=0 (create_property cố định server); update dùng version resource. Out_of_service cần reason, ghi ngày hiệu lực hiện tại theo Việt Nam; lịch out_of_service tương lai chưa có workflow trong DB-03. Giá/cọc của form mock được kết hợp từ listing ở DB-04/Data Integration, không nhét vào rooms hoặc cắt trường UI.
- `change_property_membership(property_id,account_id,active,can_manage_rooms,can_manage_listings,can_manage_finances,expected_version,idempotency_key)` chỉ quản lý manager. Version là property version; grant/revoke history append, không tự cấp role owner hoặc grant chính mình.
- `transfer_property(property_id,phase,transfer_id?,recipient_id?,previous_owner_mode,previous_rooms,previous_listings,previous_finances,expected_version,idempotency_key)` với phase propose/accept/decline/cancel, mọi phase AAL2. Propose freeze intent/snapshot và thay pending cũ thành canceled; chưa đổi owner. Accept đúng recipient phải khớp property snapshot/current owner, revoke nguồn/manager của recipient rồi tạo owner mới và cập nhật pointer cùng commit. Chủ cũ revoke hoặc manager theo grant đã chọn. Mutation quyền/thông tin nhà sau proposal làm snapshot stale, không cho client tự sửa version để chấp nhận. Không kiểm chứng chứng cứ ngoài app thực tế trong đợt local; OD-04a giữ cổng pilot.
- `archive_asset(property_id,kind,asset_id,expected_version,idempotency_key)` kind property/room; version đúng loại. Hiện chỉ tài sản DB-03. Guard **fail closed** nếu listings/room_allocations/tenancies/invoices xuất hiện mà dependent migration chưa thay guard. DB-04 phải kiểm công bố khi archive; DB-06/07/08 phải kiểm phân bổ/occupancy/nghĩa vụ tài chính, giữ room lock, không dựa Occupied do client gửi. Không tạo trước các bảng này. Lịch sử/ledger không hard delete; deletion worker tương lai phải giải quyết ownership/nghĩa vụ trước unlink, không dựa việc request deletion đã pending.
- Mutation dùng envelope §16.1 và key/hash để giữ một kết quả và một audit cho mỗi lệnh đã commit. Replay kiểm lại actor và quyền. Hai bên được đọc lịch sử intent của mình. Replay accept/decline dành cho recipient, còn replay propose/cancel cần quyền owner hiện hành. Audit lưu property_id/resource_kind/resource_id/room_id với FK composite. Mã 409 bổ sung gồm DUPLICATE_RESOURCE và ARCHIVE_GUARD_UPGRADE_REQUIRED.

#### 16.2.1 DB-04 — Publication, media và moderation

| Contract | Actor, dữ liệu và giới hạn |
| --- | --- |
| `search_listings`, `GET api.listing_detail` | Anon/user được đọc tin published còn hạn của nhà và phòng active. Detail trả `id` và `listing` từ cùng projection với search. Search hỗ trợ địa bàn, khoảng tiền thuê, loại phòng, tiện ích giao nhau, diện tích tối thiểu và ngày vào ở quảng cáo. Sort `newest`, `lowest_rent`, `largest` dùng UUID làm tie-break. Cursor ký theo môi trường và filter, giới hạn 15 phút. Map/radius theo OD-01a. |
| Giá công bố | Tiền thuê tháng, cọc và dòng phí là các trường riêng. `monthly_known_fixed_vnd` cộng tiền thuê với phần phí tháng cố định đã biết. `has_unestimated_monthly_fees` cho biết còn phí biến đổi hoặc thiếu dữ kiện. Dòng phí ghi kỳ monthly/once và mode fixed/per_use/per_person/unknown. Mode unknown có amount null. Phí một lần và cọc nằm ngoài tổng tháng. |
| `list_managed_listings`, `get_managed_listing`, `save_listing` | G02 listings đúng nhà. Save dùng property/room/listing ID và expected version, title/description, rent/deposit, ngày quảng cáo, `fees`, `amenity_codes`, `photo_asset_ids`. Tạo nháp dùng version 0. Photo phải ready và đúng listing qua FK composite lẫn kiểm quyền. Nội dung công khai đổi khi published chuyển về in_review. Thay loại, diện tích, sức chứa phòng hoặc địa bàn nhà cũng tăng content revision và yêu cầu duyệt lại. |
| `submit_listing`, `pause_listing`, `archive_listing`, `expire_listing` | Host listings submit nháp đủ điều kiện, pause hoặc archive theo trạng thái và version. Submit lặp intent giữ một kết quả. Moderator scoped duyệt với expiry tương lai do người duyệt cung cấp. Partial unique giữ tối đa một tin published mỗi phòng. Public predicate ẩn ngay khi qua hạn. `expire_listing` service-only ghi trạng thái và audit idempotent, lịch chạy thuộc DB-09. |
| `GET api.my_favorites`, `set_favorite` | User xem và đổi trạng thái lưu của mình. Lưu mới cần tin công khai. Khi tin bị ẩn hoặc hết hạn, projection giữ listing ID và marker unavailable, với nội dung listing null. Gỡ lưu vẫn dùng được. |
| `begin_upload`, `finalize-media` | Intent nhận purpose, property/listing ID nếu áp dụng, MIME, byte và idempotency key. Server cấp bucket và `staged/<assetId>` trong 24 giờ theo tham số dev. Upload trực tiếp dùng JWT qua policy INSERT theo path, operation, actor, expiry và scope. Mỗi bucket giới hạn 5 MiB mỗi tệp, mỗi actor giữ tối đa 20 slot cho tới khi cleanup xác nhận đã xóa. Quota giữ cả staged quá hạn và rejected để tính phần vật thể chưa dọn. |
| Xử lý vật thể | Edge kiểm user JWT với Auth, lấy nguồn từ RPC theo asset ID, đọc đúng byte và MIME. JPEG/PNG được giải mã và mã hóa lại từ pixel với giới hạn 12 megapixel. JPEG encoder nhận riêng width/height/data để bỏ EXIF và comment. PDF chỉ dùng làm chứng cứ riêng, được kiểm bằng parser và giữ nguyên byte. Bản ready có path riêng và SHA-256, retry xác nhận digest trước khi commit. |
| `get-media-url`, `set_profile_avatar` | Edge nhận asset ID, hỏi quyền hiện hành trước mint mỗi lần và dùng đường dẫn ready do DB trả. URL 60 giây. Bộ đếm service-only giới hạn 60 lần cấp mỗi asset/phút ở local. Route PDF yêu cầu tải xuống. Khách xem ảnh ready đã gắn tin public. Host xem ảnh nháp theo G02, moderator xem chứng cứ đúng case/AAL2, avatar đã gắn chỉ chủ tài khoản xem. URL cũ tồn tại đến TTL. RPC avatar kiểm FK uploader, purpose/ready và expected profile version, giữ chữ ký `upsert_profile` DB-02. |
| `submit_report`, `list_my_reports` | User đủ điều kiện gửi listing ID, lý do Price/Content/Availability/Fraud/Other, ghi chú và evidence tùy chọn. Unique report mở cùng reporter/target/reason. Người gửi thấy status của mình. Owner của listing nhận trạng thái tin đã lọc theo workflow. Reporter, ghi chú nội bộ và chứng cứ nằm trong scope case. |
| `submit_verification`, `list_property_verifications` | Listings capability tại đúng nhà. Scope host chụp owner membership hiện hành. Scope listing chụp thêm version nội dung. Evidence ready đúng purpose, uploader và target. Một pending mỗi scope. Badge công khai cần verified còn hạn, đúng owner, đúng revision nếu scope listing, và tin đang đủ điều kiện public. |
| `moderation_queue`, `get_moderation_case`, `moderate_resource` | S22 dùng moderator assignment hệ thống, grant property riêng và AAL2. Report claim giới hạn người xử lý. Helper chặn chủ thể, người gửi, creator và thành viên nhà trong scope xung đột tương ứng. Quyết định listing publish/reject/remove/reopen_review, report claim/resolve/dismiss/resolve_remove và verification verify/reject/revoke cập nhật cùng transaction, expected version và audit. Nhà quản lý scope moderation theo thứ tự khóa property khi cấp hoặc thu hồi. Quyết định append-only. |

RPC nghiệp vụ dùng schema `api` và tham số có prefix `p_`. `complete_media`, `media_storage_target`, `reserve_media_signature` và `expire_listing` thuộc service. `media_upload_source` chỉ trả nguồn nhỏ nhất cho chính uploader còn quyền. `authorize_media_read` trả boolean và audit cấp quyền truy cập chứng cứ. Storage policy giới hạn INSERT cho upload thường vào path intent, đồng thời chặn read/update/delete trực tiếp trên ba bucket DB-04. [Supabase Storage access control](https://supabase.com/docs/guides/storage/security/access-control)

Archive DB-03 đóng listing và cập nhật version trong cùng transaction với nhà/phòng. Khi tài sản rời trạng thái active, trigger thu hồi khả năng công bố. Guard cho room allocations, tenancy và invoice vẫn chờ các migration phụ thuộc. Lượt deploy riêng cần giữ các prerequisite Hosted hiện có và kiểm provider permissions cho `storage.objects`, bucket ACL và Edge. `verify_jwt=false` ở cấu hình Edge local hỗ trợ route public và JWT hiện hành. Handler kiểm token riêng tư bằng Auth và thực hiện lại scope qua RPC.

OD-02a vẫn cần tiêu chuẩn chứng cứ, thời hạn badge, người duyệt và SLA trước dữ liệu thật. Policy duyệt manual dùng chứng cứ tổng hợp trong test. DB-09 nhận lịch expire và cleanup original/staged/rejected/orphan qua Storage API, dọn slot sau khi xóa vật thể, retention chứng cứ và kiểm parity. Các ngưỡng local 5 MiB, 20 slot, 24 giờ, URL 60 giây và 60 lần ký/phút/asset là cấu hình kỹ thuật dev để kiểm chặn và retry.

### 16.3 MVP 2 — Kết nối và lịch

| Interface / contract | Actor và request → response | Validation, giao dịch và xử lý lỗi |
| --- | --- | --- |
| `open_conversation`, `GET api.my_conversations`, `get_conversation_messages` | Applicant mở từ tin hợp lệ, participant đọc. `listing_id`, cursor `before_seq/after_seq` → conversation ID/page tin. | Membership đúng phía host và trạng thái tin. Unique hội thoại mở theo room/applicant. Kiểm access trước cả khi trả hội thoại cũ. |
| `send_message`, `mark_conversation_read` | Participant hoạt động gửi `conversation_id, client_message_id, text`. Trả ID/seq/sent_at. `mark_conversation_read(last_seen_seq)` trả mốc đọc. | Giới hạn body/rate, verify sender hiện tại. Lock hội thoại cấp seq và tạo row/outbox cùng commit. Mark read monotone không vượt seq commit visible. Lặp cùng ID và nội dung trả tin cũ. |
| `offer_viewing_slot`, `accept_viewing_slot`, `cancel_viewing`, `resolve_viewing` | Hai bên trong scope lịch. `appointment_id?/listing_id?, starts_at/ends_at?, proposed_slot_id?, action, expected_version, reason?` → lịch/slot summary. | Thời gian hợp lệ, timezone thông minh, đúng người xác nhận. Confirm thỏa exclusion, cập nhật old/new slot trong một commit. Cancel/expire giải phóng. Người xem chỉ nhận địa chỉ chính xác qua read route sau xác nhận và khi host bật share. |
| `get_viewing_directions` | Applicant đúng lịch đã xác nhận với quyền chia sẻ còn hiệu lực hoặc host đúng nhà. Trả địa chỉ và hướng dẫn đã cho phép. | Đọc online, không đưa vào public query/cache. Nếu hủy lịch hoặc revoke nhu cầu truy cập thì chặn ngay ở fetch mới. |
| `submit_rental_request`, `decide_rental_request`, `withdraw_rental_request` | Applicant đặt khoảng ngày/số người/note, host approve/decline với reason, applicant rút với version. Trả ID/state và mốc hết hạn. | Unique open theo applicant/room, chống tự yêu cầu phòng quản lý, khóa request khi quyết định. Approve chưa có hold. Request converted không rút qua command này. |
| `GET api.my_notifications`, `mark_notification_read`, `register_installation`, `revoke_installation` | User đọc/mark theo own. Register gửi installation ID, FCM token và variant; revoke own installation. Trả ID/generation và trạng thái, không echo token. | Khoá/fingerprint token, chặn đăng ký lặp sai variant, thu hồi binding cũ theo luật chuyển phiên. Audit event đã commit. |

#### 16.3.1 DB-05 — Contract local của kết nối và sự kiện

G02 `listings` đúng nhà cấp quyền xử lý lịch và yêu cầu thuê phía host. Hội thoại còn yêu cầu là participant được gán. Khi mở từ tin đủ điều kiện, hệ thống chọn owner active làm đại diện, tiếp tục dùng cùng thread nếu nó còn mở và đại diện còn quyền. Khi đại diện mất grant listings, hệ thống đóng thread và JWT cũ mất quyền đọc. Applicant giữ quyền đọc lịch sử và có thể mở thread mới với owner hiện hành qua tin đủ điều kiện. Địa chỉ chính xác yêu cầu xác nhận và host có grant `rooms` bật chia sẻ theo từng slot. Quyền listings riêng cho phép xử lý lịch. Quyền đọc hoặc chia sẻ địa chỉ cần grant rooms.

| Contract | Quyền, giao dịch và lỗi |
| --- | --- |
| `GET api.my_conversations`, `list_my_conversations`, `get_conversation_messages` | Inbox chỉ hiển thị thread đang có quyền, có mốc đọc và số tin nhận chưa đọc. Page trả tin theo seq tăng dần. `before_seq` lùi lịch sử, `after_seq` lấy tiếp theo sau reconnect. Không trả sender account ID, nội dung ẩn trả marker. Truy cập lại luôn xét grant và account hiện tại. |
| `open_conversation`, `send_message`, `mark_conversation_read`, service `close_conversation` | Lệnh ghi khóa nhà → membership → phòng → hội thoại, kiểm lại quyền. ID tin duy nhất theo thread/sender và nội dung khớp mới replay. Cấp seq phía server, giới hạn dev 4.000 ký tự và 30 tin/phút/sender/thread. Read cursor monotone và giới hạn bởi seq đã commit. Archive đóng intake và thread trong cùng transaction. `out_of_service` dừng intake mới, participant hiện tại vẫn trao đổi được. |
| `offer_viewing_slot`, `accept_viewing_slot`, `cancel_viewing`, `resolve_viewing`, service `expire_viewing` | Proposal mới thay proposal cũ, giữ nguyên confirmed slot cho tới khi thay thế commit. Confirm từ phía đối diện, đúng version và proposal chưa hết hạn. Exclusion theo phòng và khoảng `[start,end)`. Host ghi completed/no_show sau giờ kết thúc. Applicant phản hồi một lần. Cancel giải phóng slot. Mốc kỹ thuật dev cho proposal là 24 giờ hoặc tới giờ bắt đầu nếu sớm hơn. OD-03a giữ lead time, giờ khóa và vận hành pilot. |
| `get_viewing`, `list_viewings`, `get_viewing_directions` | Applicant hoặc host đúng nhà và grant. Chỉ route directions có địa chỉ, kiểm lịch confirmed, slot còn hiệu lực, nhà/phòng active và quyền chia sẻ. Huỷ lịch, revoke và archive chặn fetch mới. |
| `submit_rental_request`, `decide_rental_request`, `withdraw_rental_request`, `get_rental_request`, `list_rental_requests`, service `expire_rental_request` | Submit từ tin đủ điều kiện, khoảng ngày hợp lệ, dùng idempotency và unique mở theo phòng/applicant. Duyệt hoặc từ chối từ submitted. Applicant rút submitted/approved trước chuyển đổi. Mốc dev 7 ngày từ submit. Read/check action nhận biết hết hạn ngay. Service persist expiry và submit mới có thể dọn request quá hạn cùng transaction. Convert là contract DB-06 theo G06. |
| `submit_message_report`, `get_message_report_evidence`, `moderate_resource` | Participant chỉ báo tin của bên kia. Report có target message cùng property qua FK. Dedupe đúng người, mục tiêu và lý do. Bằng chứng là nội dung message server đã lưu, đọc riêng theo case, moderator scope và AAL2, có audit. Không trả danh tính reporter qua case hoặc evidence. Resolve/remove ẩn message, giữ seq và bằng chứng. Chữ ký report listing DB-04 giữ nguyên. |

**Inbox và outbox.** `GET api.my_notifications` và `list_my_notifications` có scope người nhận, kèm cursor theo thời điểm và ID. `mark_notification_read` ghi mốc lần đầu. Actor đăng ký/thu hồi cài đặt qua `register_installation`/`revoke_installation`, với variant, generation và token fingerprint phía server. Thay tài khoản trên cùng binding active cần chứng minh đang có cùng token. Phiên mới sau revoke tạo installation UUID mới. Tác vụ service dùng `claim_notification_outbox`, `get_notification_delivery`, `finish_notification_outbox` và `invalidate_installation`. Claim dùng SKIP LOCKED và lease 60 giây; chỉ lease hiện hành được ack, retry có backoff+jitter, tối đa 8 lượt. Resolve delivery kiểm lại người nhận, scope và installation active, trả token riêng cho service. Invalidate cần khớp generation và token. Các giá trị này phục vụ local dev. Quyết định consent/loại thông báo đủ điều kiện push và dispatcher vận hành thuộc OD-07a/DB-09.

**Broadcast.** Dùng private-only ở dịch vụ và RLS topic theo tài khoản hoặc participant hiện hành. Client không có quyền publish. PostgreSQL chỉ emit `id` sự kiện, `kind` và `seq` hoặc `version` qua `invalidate`. Socket có thể giữ quyền đã kiểm tại lần join. Data API kiểm lại quyền khi sync, và reconnect đăng ký lại sau refresh JWT. Không dùng CDC cho bảng private. Cài đặt private-only và quyền tạo policy/grant trên Realtime là điều kiện của lượt Hosted riêng. [Supabase Realtime Authorization](https://supabase.com/docs/guides/realtime/authorization) · [Realtime Settings](https://supabase.com/docs/guides/realtime/settings)

### 16.4 MVP 3 — Phân bổ, tài chính và vòng đời thuê

| Interface / contract | Actor và request → response | Validation, giao dịch và xử lý lỗi |
| --- | --- | --- |
| `save_external_contact`, `invite_tenancy_link`, `claim_tenancy_invite` | Host đúng nhà nhập tên/liên hệ tối thiểu, tạo invite cho đúng tenancy. User xác minh gửi bearer token → tenancy ID sau link. | ACL scope nhà, token hash và expiry, verify email hiện tại. Lock invite và tenancy, consume một lần, giữ external contact riêng. Nếu đã gắn user khác thì từ chối. Worker server gửi email sau commit. |
| `start_tenancy` / `rehold_tenancy` | Host gửi approved request ID hoặc external contact cùng `room_id, start_on, end_on` → tenancy/hold ID, `hold_expires_at` và version. | Kiểm scope, occupancy thực tế, request còn hiệu lực và exclusion dưới khóa phòng. Server tự tính hết hạn, mặc định 24 giờ. Convert request trong cùng commit. `rehold` trên hồ sơ chưa chốt sinh hold/offer mới. |
| `offer_agreement`, `accept_agreement`, `decline_agreement` | Host gửi version/date/fees đã validate. Bên có quyền gửi `agreement_version_id, terms_hash, decision`. Chứng cứ ngoài app gửi qua lệnh host riêng có method rõ. Trả status version và trạng thái hồ sơ. | Khi accept lần cuối, lock room/tenancy/version, kiểm người dùng và hold hoặc kỳ mở rộng, viết acceptance và confirm range trong một commit. Stale hash, hết hold và xung đột đổi ngày trả mã nghiệp vụ. |
| `confirm_handover`, `cancel_pre_handover`, `offer_renewal` | Host hoặc tenant đúng hồ sơ theo phase, gửi `tenancy_id, kind, effective_at, expected_version, evidence?`. Gia hạn gửi term mới và ngày mới. Trả tenancy state. | Chuyển chiếm dụng chỉ khi xác nhận đủ bên hoặc ghi nhận khách ngoài hợp lệ. Chặn nếu người cũ chưa trả. Hủy trước bàn giao giải phóng. Gia hạn khoá và cập nhật `room_allocations.stay` khi hai bên chấp nhận. |
| `record_meter_reading`; `draft_invoice`, `issue_invoice`, `void_invoice` | Quản lý đúng phạm vi gửi kỳ, ngày chốt, meter/reading, đơn giá theo version → reading/invoice status, tổng và dư. | Validate chronology công tơ, đọc mức đầu/cuối, snapshot phí, check arithmetic và unique kỳ. Issue khóa dòng. Void cần sổ posted ròng bằng 0. Trả conflict cho kỳ trùng hoặc version điều khoản không hiệu lực. |
| `submit_payment_claim`, `post_payment`, `reject_payment`, `reverse_payment` | Tenant báo đã chuyển. Người có grant tài chính duyệt theo tiền thực nhận hoặc nhập tiền mặt/chuyển khoản ngoài app. `invoice_id, client_receipt_id, amount_vnd, method, payment_id?, evidence?` → ID/state và số dư. | Khóa hóa đơn và khoản thu, kiểm issued/số dư. Tenant khai báo `bank_transfer/pending_review` và không gọi post. Đảo toàn phần một lần, bắt buộc lý do, giữ nguyên bút toán gốc. |
| `record_deposit_entry`, `reverse_deposit_entry` | Người có grant tài chính ghi thu/hoàn cọc đã thực hiện bên ngoài. `tenancy_id, amount_vnd, kind, settlement_id?, reference?` → ledger ref và số dư cọc. | Khóa hồ sơ thuê/sổ cọc. Kiểm đúng settlement, số dư không âm và đảo một lần. Lệnh này không cập nhật khoản thực nhận/số dư hóa đơn. |
| `open_maintenance`, `transition_maintenance` | Tenant/host đúng hồ sơ, input tiêu đề, mô tả, evidence và next state/version → ticket state. | Validate ACL theo lịch sử/phạm vi tạo mới, cho phép status đúng mục 8, audit timeline. Không chuyển ID phòng khi đổi trạng thái. |
| `schedule_checkout`, `confirm_handover(move_out)`, `propose_settlement`, `finalize_settlement` | Hai bên đúng hồ sơ, host chuẩn bị ngày, biên bản và đối soát. Trả ngày trả, trạng thái chiếm dụng và phiên bản đối soát. | Confirm trả phòng giải phóng chiếm dụng. Chốt đúng snapshot sau kiểm sổ dưới khóa. `net_due_vnd = invoice_due_vnd - deposit_balance_vnd` là số ròng đối chiếu, không tự bù trừ hai sổ. Khấu trừ đã nằm trong hóa đơn được tính một lần. `LEDGER_CHANGED` yêu cầu lập bản mới. |
| `property_stats`, `submit_review` | Host đọc tổng hợp theo nhà và khoảng ngày. Tenant đủ điều kiện tạo review cho lịch sử của mình khi Expansion bật. | Stats có scope và kiểm grant với số liệu tài chính. Thực thu ròng tách sổ cọc và trừ bút toán đảo. Review unique tenancy/reviewer, kiểm quan hệ và duyệt trước công khai. |

#### 16.4.1 DB-06 — Contract và persistence

G06 đã duyệt draft chuẩn bị cục bộ. Android Data Integration giữ input chưa gửi ở client, nhận tenancy ID thật sau `start_tenancy`, rồi dùng lại ID đó nếu cần `rehold_tenancy`. Server dùng `pending_terms → pending_handover → active` và cho hủy trước bàn giao. Hold và offer cũ giữ lịch sử. Duyệt request vẫn ở DB-05. Convert request và cấp hold cùng commit khi mở hồ sơ.

Các RPC client chỉ cấp authenticated. Host cần G02 rooms đúng nhà. Tenant phải liên kết và có account đủ điều kiện. Mutation kiểm quyền sau khóa nhà → membership → phòng → hồ sơ/request → đối tượng con. Tham số SQL dùng tiền tố `p_`. Lệnh ghi nhận `idempotency_key`, và mutation trên aggregate có `expected_version`. Envelope chuẩn gồm ID, status, version, timestamp và cờ replay. Lỗi không đúng scope trả NOT_FOUND, input sai trả INVALID_INPUT, stale trả VERSION_CONFLICT, lặp key khác payload trả IDEMPOTENCY_MISMATCH, xung đột lịch trả ALLOCATION_OVERLAP.

| Interface | Actor, input chính và output | Trạng thái hoặc giới hạn |
| --- | --- | --- |
| `save_external_contact(property_id,contact_id,name,phone,email,expected_version,key)`, `list_external_contacts(property_id,after,limit)` | Host, trả contact version hoặc page allowlist. | Contact cùng nhà, không auto-link. Liên hệ là PII chỉ phía host. |
| `invite_tenancy_link(tenancy_id,action,expected_version,key)` | Host issue/reissue/revoke. Trả invite ID và hạn, lấy email đích từ contact. | Hết hạn theo server, tối đa một invite mở. Reissue thu hồi link cũ. |
| `set_tenancy_invite_digest(invite_id,digest)`, `claim_tenancy_invite(token,key)` | Service riêng gắn digest trước khi gửi. Người nhận đã xác minh gửi token để nhận tenancy ID. | Match email Auth hiện hành, consume một lần và reauthorize replay. Worker email thuộc DB-09. |
| `start_tenancy(property_id,room_id,request_id,contact_id,start_on,end_on,key)`, `rehold_tenancy(tenancy_id,start_on,end_on,expected_version,key)` | Host gửi đúng một nguồn. Trả tenancy ID, hold ID/hạn và version. | Request approved còn hạn hoặc contact đúng nhà. Khoảng ngày nửa mở. Hold server 24 giờ mặc định. Rehold cùng hồ sơ pending_terms, tạo allocation mới. |
| `release_tenancy_hold(tenancy_id,expected_version,key)`, `cancel_pre_handover(tenancy_id,reason,expected_version,key)`, `expire_tenancy_holds(property_id,room_id)` | Host release/cancel. Service expiry trả số dòng. | Release chỉ hold chưa chốt. Cancel trước active giải phóng phân bổ. Confirmed giữ hiệu lực qua deadline hold cũ. |
| `offer_agreement(tenancy_id,rent_vnd,deposit_vnd,billing_day,fee_terms,terms_note,expected_version,key)` | Host lưu snapshot offered với ngày từ hold. Trả ID/version hồ sơ và hash. | Fee object có `schema_version` và `items` typed. Offer mới vô hiệu bản đang chờ, cả hai vẫn lưu lịch sử. |
| `accept_agreement(agreement_version_id,terms_hash,expected_version,key)`, `decline_agreement(...)`, `record_external_acceptance(agreement_version_id,terms_hash,evidence_asset_id,expected_version,key)` | Server xác định side. Tenant linked quyết định online, host xác nhận phía mình. Host ghi nhận phía khách ngoài bằng tài liệu riêng. | Khớp hold, hash và version. Chốt đủ hai bên làm allocation confirmed, cập nhật current pointer. Evidence ngoài app lưu method và người ghi. |
| `prepare_move_in(tenancy_id,effective_at,checklist_complete,electricity,water,expected_version,key)`, `confirm_handover(tenancy_id,handover_id,evidence_asset_id,expected_version,key)` | Host chuẩn bị checklist và hai chỉ số. Hai bên xác nhận cùng bản, hoặc host ghi nhận chứng cứ khách ngoài. | Chỉ bản hiện hành, accepted agreement, confirmed allocation. Activation, xác nhận, chỉ số, audit, occupancy và inbox/outbox cùng commit. Mỗi phòng có tối đa một tenancy active/ending. |
| `get_tenancy(tenancy_id)`, `list_tenancies(property_id,after,limit)`, `list_tenancy_agreements(tenancy_id,before_version,limit)` | Host rooms hoặc tenant đúng hồ sơ. `property_id` rỗng trả hồ sơ tenant của phiên. | Projection có phiên bản, hold và checklist đã phân quyền. Không trả email hoặc số điện thoại khách ngoài cho tenant. |
| `begin_tenancy_evidence(tenancy_id,purpose,mime,bytes,key)` | Host rooms đặt intent cho đúng tenancy, sau đó dùng Storage/Edge DB-04. | Tách purpose agreement/handover, scope và người upload. Đọc file đã gắn theo party đang có quyền qua signed URL. |

G03 phần thuê lưu proposal move-in có effective_at, hai chỉ số chuẩn bị và checklist theo version, hai dấu xác nhận append-only trên cùng proposal. Bản thay thế dùng ID mới, giữ dấu vết bản cũ. Đồng hồ điện/nước active theo phòng, opening reading gắn đúng scope; nhập lại mức chưa dùng theo thời điểm bàn giao. G03/G04 checkout, gia hạn, thay công tơ và billing giữ checkpoint sau. OD-04a giữ tiêu chí chứng cứ và vận hành hồ sơ thật. OD-05a giữ quy tắc billing.

#### 16.4.2 DB-07 — Quy tắc và contract tài chính

OD-05a đã chốt kỳ `[ngày đầu tháng, ngày đầu tháng sau)` theo ngày Việt Nam. Giá thuê đã chấp nhận 3.000.000 VND trả đúng 3.000.000 VND cho tháng 2 thường 28 ngày, tháng 2 nhuận 29 ngày, tháng 4 30 ngày và tháng 12 31 ngày, kể cả khi kết thúc vào 1/1. Phí cố định và điện nước khoán lấy trực tiếp từ điều khoản tháng. Phí theo chỉ số dùng số đọc thực tế tại hai mốc và đọc đóng/mở khi thay công tơ. Chênh 20 kWh công tơ cũ + 10 kWh công tơ mới tại 3.500 VND/kWh cho 105.000 VND. Hai dòng riêng cùng bằng 0,5 VND làm tròn thành 1 + 1 = 2 VND. Dùng NUMERIC chính xác rồi HALF_UP từng dòng trước khi cộng và kiểm giới hạn BIGINT. Người có finance phát hành tường minh. Lưu dấu giờ phát hành thực và ngày đến hạn do người gọi nhập.

Snapshot đã chấp nhận DB-06 có rate, cadence và khoảng thuê. Số người ở request là số người mong muốn. Snapshot chưa có số người tính phí đã chấp nhận theo kỳ, số tiền kỳ lẻ hoặc mốc tính phí một lần. Các kỳ thiếu dữ liệu tương ứng trả lỗi nghiệp vụ. Không dùng giá đủ tháng cho kỳ lẻ, số người request hoặc số tiền do client nhập thay căn cứ hợp đồng. Không sửa agreement đã chấp nhận. DB-07 phát hành kỳ nằm trọn trong điều khoản và bắt đầu từ ngày bàn giao trở đi. Ngày đọc là ngày Việt Nam, giới hạn bởi ngày hiện tại. Các lệnh có finance đúng nhà hoặc tenant đang liên kết theo contract.

| Contract | Input, actor và kết quả |
| --- | --- |
| `record_meter_reading(tenancy_id,meter_id,read_on,value,supersedes_id,expected_version,key)`, `replace_room_meter(tenancy_id,meter_id,read_on,closing_value,opening_value,serial,expected_version,key)`, `list_billing_meters(tenancy_id,after,limit)`, `list_meter_readings(tenancy_id,meter_id,before_on,before_id,limit)` | Finance nhập chỉ số theo thứ tự ngày hoặc thay reading chưa còn được hóa đơn hiệu lực sử dụng bằng bản mới. Bảo toàn chỉ số mở và đóng của công tơ. Thay meter đóng/mở đúng ngày trong cùng commit. Tenant đọc lịch sử từ mốc bàn giao, giữ scope hợp đồng. |
| `draft_invoice(tenancy_id,period_start_on,due_on,supersedes_id,key)`, `issue_invoice(invoice_id,expected_version,key)`, `void_invoice(invoice_id,reason,expected_version,key)`, `get_invoice(invoice_id)`, `list_invoices(tenancy_id,after,limit)` | Finance tạo bản tính từ snapshot, phát hành hoặc hủy. Issue tính lại fingerprint và kiểm nguồn ở cả khi tổng bằng nhau. Một hóa đơn tháng sống mỗi phòng/kỳ, bản thay thế chỉ tới void cùng kỳ. Void hủy các báo chuyển còn pending trong transaction khi net posted = 0. Tenant đọc bản đã từng phát hành. Paid/partial/overdue/transfer-reported dẫn xuất. |
| `begin_payment_proof(invoice_id,mime,bytes,key)`, `submit_payment_claim(invoice_id,amount_vnd,proof_asset_id,expected_version,key)`, `withdraw_payment_claim(claim_id,expected_version,key)`, `reject_payment(claim_id,reason,expected_version,key)` | Tenant linked upload và báo đã chuyển, rút trước quyết định. Finance từ chối với lý do. Scope chứng từ theo invoice, tenancy và uploader. Claim vẫn là khai báo. |
| `post_payment(invoice_id,client_receipt_id,amount_vnd,method,claim_id,paid_at,expected_version,key)`, `reverse_payment(payment_id,reason,expected_version,key)`, `list_invoice_payments(invoice_id,after,limit)` | Finance ghi thực nhận cash/bank_transfer. Claim duyệt liên kết đúng một receipt bank_transfer. Outstanding kiểm dưới khóa invoice. Đảo toàn phần một lần qua bút toán riêng. Tenant/finance đọc lịch sử liên quan theo page UUID. |
| `record_deposit_entry(tenancy_id,kind,method,amount_vnd,reference,key)`, `reverse_deposit_entry(entry_id,reason,key)`, `list_deposit_entries(tenancy_id,after,limit)` | Finance ghi thu/hoàn/đảo cọc. Dùng sign rõ, khóa cùng tenancy, trả balance và revision. Tenant đọc số dư và lịch sử. Deposit revision riêng lưu cho DB-08 và giữ nguyên invoice net posted. |

Grant API tường minh cho authenticated. Helper dùng fixed search_path và role NOLOGIN. Thứ tự khóa nhà → membership → phòng → tenancy → invoice hoặc meter, kiểm quyền lại trước replay; insert audit, operation key và sự kiện cùng transaction. Lỗi scope trả NOT_FOUND. Version hoặc fingerprint sai trả VERSION_CONFLICT hoặc STALE_DRAFT. Kỳ thiếu căn cứ trả UNSUPPORTED_PARTIAL_PERIOD hoặc UNSUPPORTED_FEE_BASIS. Nguồn chỉ số thiếu trả METER_BOUNDARY_REQUIRED. Chi tiền vượt giới hạn trả OVERPAYMENT, NEGATIVE_DEPOSIT hoặc MONEY_OVERFLOW. Ảnh/PDF chứng từ chỉ ký theo đối tượng đã gắn và quyền hiệu lực tại thời điểm yêu cầu. Sự kiện chỉ chứa ID/kind/version, yêu cầu fetch lại dữ liệu có scope.

Archive kiểm cả occupancy, hóa đơn còn dư, claim chờ và số dư cọc. Cho phép hoàn hoặc điều chỉnh cọc đã ghi khi hồ sơ bị hủy. Sau archive, khóa thao tác đảo thực thu có thể làm phát sinh lại công nợ. DB-08 kế thừa `money_revision`, `deposit_revision`, ID nguồn và bút toán đối ứng khi chụp snapshot đối soát.

#### 16.4.3 DB-08 — Contract vòng đời và đối soát

G03/G04 dùng bản ghi riêng cho timeline bảo trì, lịch trả và xác nhận, proposal bàn giao lại, biên chỉ số và phiên bản đối soát. API dùng UUID, token cursor theo UUID hoặc số revision, giới hạn page 1–100, `search_path` cố định và grant tường minh. Khóa nhà → membership → phòng → tenancy → lịch/offer/ticket/meter hoặc invoice/settlement. Writer DB-07 và finalize dùng cùng khóa tenancy. Lệnh kiểm quyền trước và sau khóa, sau đó mới replay. Kết quả ghi theo envelope ID/status/version. Lỗi scope trả NOT_FOUND, lệch phiên bản trả VERSION_CONFLICT, sai trạng thái trả INVALID_TRANSITION, clip kỳ thiếu căn cứ trả UNSUPPORTED_PARTIAL_PERIOD.

| Contract | Actor, đầu vào chính và quy tắc |
| --- | --- |
| `open_maintenance(tenancy_id,title,description,evidence,key)`, `transition_maintenance(ticket_id,action,text,evidence,expected_version,key)`, `list_maintenance(tenancy_id,after,limit)`, `get_maintenance(ticket_id,after,limit)` | Tenant đúng hồ sơ hoặc host rooms. Tạo khi active/ending. Mock Submitted map thành open. Host xử lý open→acknowledged→in_progress→resolved, có cancel ở open/acknowledged. Người thuê chỉ hủy ticket mình tạo, hoặc cùng host đóng/mở lại từ resolved. Cancel/reopen cần lý do. Reply ở open/acknowledged/in_progress. Chỉ host xử lý ticket tồn sau checkout. Tenant giữ đọc lịch sử. |
| `offer_renewal(tenancy_id,end_on,rent_vnd,expected_version,key)`, `accept_agreement`, `decline_agreement`, `record_external_acceptance`, service `expire_renewal(agreement_id)` | Host rooms đưa kỳ nối đúng hạn hiện tại, dùng phí và cọc đã thỏa thuận theo mock, gửi giá thuê mới. Dùng bằng chứng renewal riêng khi khách ngoài. Offer hết hạn ở biên bắt đầu kỳ mới, hoặc lúc checkout lấy khóa. Hai side đúng actor và version/hash. Chốt đồng thời version immutable, pointer mới và allocation extension. Billing chọn accepted version bao trọn cả kỳ, gồm kỳ lịch sử, và từ chối kỳ cắt giữa hai phiên bản. |
| `schedule_checkout(tenancy_id,date,note,expected_version,key)`, `withdraw_checkout(tenancy_id,schedule_id,expected_version,key)`, `prepare_move_out(tenancy_id,schedule_id,effective_at,checklist,readings,expected_version,key)`, `confirm_move_out(tenancy_id,proposal_id,evidence,expected_version,key)`, `get_checkout(tenancy_id,before_version,limit)` | Schedule do host rooms sau chuẩn bị, chuyển tenancy ending và supersede renewal đang chờ. Rút lịch linked cần hai phía xác nhận, external do host quản lý lịch. Bản chuẩn bị mới thay bản cũ và vô hiệu các xác nhận trước. Tenant linked phải xác nhận đúng proposal. Host external ghi chứng cứ riêng. Confirm move_out là endpoint typed riêng cùng ý nghĩa confirm_handover(move_out). |
| `propose_settlement(tenancy_id,publish,expected_version,key)`, `finalize_settlement(settlement_id,snapshot_hash,expected_version,evidence,key)`, `list_settlements(tenancy_id,before_revision,limit)`, `get_settlement(settlement_id)` | Finance host tạo open/offered sau checkout. Tenant linked xác nhận snapshot offered, hoặc finance ghi nhận khách ngoài với evidence riêng. Pending cũ superseded khi lập bản mới, finalized cũ giữ nguyên. LEDGER_CHANGED nếu revision hoặc snapshot nguồn đổi dù số tiền bằng nhau. |
| `begin_operations_evidence(tenancy_id,purpose,mime,bytes,key)`, `property_stats(property_id,from_on,to_on)` | Media private scope tenancy/uploader và chỉ ký tệp đã gắn. Purpose maintenance/renewal/checkout/settlement. Stats yêu cầu ít nhất rooms hoặc finance đúng nhà. Rooms xem số phòng thực đang có người active/ending và số phòng có lịch dự kiến riêng. Finance xem net receipts trong kỳ theo `posted_at`/reversal time, công nợ hiện tại và số dư cọc riêng. |

Move-out lấy ngày Việt Nam từ effective_at đã xác nhận, sau mốc nhận phòng và tới clock server. Checklist bắt buộc. Chỉ yêu cầu meter cho phí per_use electricity/water phát sinh trong thời gian ở, với account, meter và ngày đúng scope. Biên cuối đóng băng bằng ID reading. Kỳ đủ tháng sau checkout dùng accepted terms và reading không quá biên cuối. Khoảng phân bổ chỉ cắt nếu còn range không rỗng, giữ dải cũ trong adjustment và giải phóng đúng allocation. Final billing hiển thị `partial_period`, `terms_gap`, `billing_pending` hoặc `complete`; checkout vẫn giải phóng quyền ở. Hóa đơn, reading và người thuê kế tiếp dùng biên của mình.

Đối soát chụp checkout ID, final readings, invoice/receipt/reversal/deposit ID và money/deposit revision. Số ròng có dấu bằng invoice due trừ deposit balance. Khoản đã nằm trong hóa đơn tham gia một lần qua invoice due. Snapshot có thể được xác nhận khi còn số dư và ghi rõ trạng thái billing chưa hoàn tất. Finalized giữ lịch sử, archive vẫn kiểm nghĩa vụ hiện hành. `property_stats` dùng khoảng nửa mở ngày Việt Nam tối đa 366 ngày, đếm occupancy theo hiện trạng, net receipt theo thời điểm ghi sổ và đảo trong kỳ, outstanding là hiện trạng. Pending claim và biến động cọc đứng ngoài net receipts.

`propose_settlement` dùng revision mới nhất làm expected version, với 0 khi chưa có. `finalize_settlement` dùng version của snapshot đã gửi cùng hash. Kỳ có hóa đơn hiện hành vượt biên checkout có cờ `billing_review`. Archive chặn ticket còn mở và snapshot đang chuẩn bị/gửi, bên cạnh occupancy, nghĩa vụ tài chính và final billing.

### 16.5 Ranh giới Edge và xử lý nghiệp vụ

| Tác vụ Edge | Request → response | Cấp quyền và nhất quán |
| --- | --- | --- |
| Validate/mint media | Asset ID và hành động → status upload hoặc URL ngắn hạn. | Public route chỉ cho projection công khai. Route riêng xác minh JWT rồi kiểm actor/scopes. Xử lý binary ngoài transaction DB, finalize có idempotency, cleanup khi bước sau không commit. |
| Gửi email lời mời | Invitation ID và lease từ hàng đợi `tenancy_invitations` → accepted/retry/dead-letter. | Scope service, kiểm lời mời còn hạn/chưa dùng. Worker sinh token, commit digest rồi gửi qua email. Sau timeout nếu phải phát lại, rotate token cho lời mời chưa dùng bằng lệnh có audit và giới hạn số lần, vô hiệu link cũ. Không kéo dài hạn vì retry. |
| Dispatcher FCM | Batch theo cursor/lease → accepted/retry/permanent failure. | Service-only. Không nhận nội dung push tùy ý từ app. Validate recipient và installation generation trước dispatch, OAuth 2.0 HTTP v1, retry theo provider. |
| Scheduled maintenance | Job duyệt expiry, stale media và follow-up → số xử lý và next cursor. | Credential tác vụ riêng. DB commands giữ quyết định quyền và transaction. Job có thể gọi lại, log mã xử lý và số lượng. |

#### 16.5.1 DB-09 — Worker vận hành

- Expiry đọc ID theo hạn giờ server, giới hạn lô và gọi từng RPC theo khóa phạm vi hiện có. Hạn được kiểm trong đường đọc và lệnh nghiệp vụ. Worker chỉ chuyển trạng thái đủ điều kiện. Phân bổ confirmed, term accepted, chứng cứ và sổ đã ghi giữ lịch sử.
- Push yêu cầu event/variant trong allowlist và opt-in của generation đang hoạt động. Khi token hoặc binding thay đổi, opt-in cũ mất hiệu lực. Worker kiểm scope hiện hành ngay trước khi gửi. Kết quả FCM không còn đăng ký chỉ thu hồi đúng generation và fingerprint. Mỗi job có lease và tối đa tám lần nhận. Thất bại tạm thời được hẹn lại, lỗi vĩnh viễn hoặc hết lượt đưa vào terminal. Event ID ổn định qua retry. Sau khi nhà cung cấp nhận nhưng phía gửi mất phản hồi, cùng sự kiện có thể tới hơn một lần.
- Invitation email dùng hàng đợi riêng. Worker sinh 32 byte ngẫu nhiên, giữ token tạm trong tiến trình và gửi qua link HTTPS. PostgreSQL lưu SHA-256, lease và audit không chứa token. Retry sau timeout cấp token mới trong hạn gốc. Link mở chỉ dùng được với email Supabase Auth hiện hành đã xác minh. Giao dịch claim giữ khóa với worker để mỗi lời mời liên kết đúng một lần, giữ replay cho chính thao tác đã commit.
- Finalize và cleanup dùng lease riêng trên cùng asset. Cleanup xóa original của file ready, hoặc hai path của staging hết hạn/rejected kể cả ready mồ côi sau lần ghi gián đoạn. Worker dùng Storage API và xác nhận object đã vắng trước khi giải phóng quota. Lỗi hoặc gián đoạn giữ lease cho đến khi worker kế tiếp tiếp tục. URL private đã ký giữ TTL 60 giây, lần ký mới kiểm quyền hiện hành.
- OD-06 giữ mọi yêu cầu xóa ở trạng thái chờ xử lý retention/legal hold. OD-07a giữ cổng duyệt phạm vi gửi, consent và lịch vận hành. Hosted Email Auth E2E thuộc Authentication Integration. [Runbook và bảng quyền](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#17-db-09--backend-integration-acceptance)

## 17. Realtime & Notification Strategy

- MVP 2 bắt đầu với private Broadcast cho `conversation:<id>` và `user:<account_id>`. Kênh user gộp notifications, lịch và yêu cầu của chính user. Cấp SELECT trên `realtime.messages` cho subscriber khi extension/topic và membership/account khớp. Chặn phát Broadcast từ Android và cấu hình dịch vụ không cho public channels ở phạm vi này. Server emit qua trigger/worker chỉ để invalidation. Dùng Data API hoặc read RPC tải body/trạng thái có kiểm lại quyền.
- Event chỉ cần `event_id, kind, revision/seq?`. Gửi ID aggregate chỉ nếu cần và topic đã xác minh. Không dùng sự kiện để cho phép hành động hay ghi đè dữ liệu cục bộ chưa có version chuẩn. Realtime có thể mất/trùng/đến khác thứ tự. Sau reconnect, refresh JWT và subscribe lại, đọc tin sau cursor seq đã nhận hoặc refetch scope có version mới. Khi đổi tài khoản, hủy channels cũ trước khi mở scope mới.
- Push gửi sau commit. PostgreSQL chèn inbox và outbox cùng transaction nghiệp vụ. Dispatcher claim batch theo lease, kiểm thao tác còn hợp lệ và installation chưa revoked, gửi FCM HTTP v1 rồi ghi kết quả. Tiếp nhận FCM không xác nhận giao đến thiết bị. Retry 429/5xx với backoff/jitter, thu hồi binding invalid token theo fingerprint/generation và đưa lỗi vĩnh viễn vào trạng thái terminal.
- Android dùng deep link allowlist và mở theo `notification_id`, reauthorize khi fetch. Payload push trung tính và không chứa chat, địa chỉ, số tiền hay thông tin người ở. Device token theo cài đặt/app variant, refresh hoặc revoke theo lifecycle. Đăng xuất dọn thông báo private cũ ở thiết bị. Người không cấp permission vẫn dùng inbox trong app.

```mermaid
sequenceDiagram
    participant U as Android actor
    participant P as PostgreSQL RPC
    participant RT as Private Realtime
    participant E as Edge dispatcher
    participant F as FCM
    participant R as Android recipient
    U->>P: Command voi idempotency key
    P->>P: Verify scope, lock, update, inbox, outbox, commit
    P-->>U: Resource id, version
    P-->>RT: Invalidation event
    RT-->>R: Event id va kind
    R->>P: Doc lai voi phien hien tai
    E->>P: Claim batch va verify recipient/token
    E->>F: Push trung tinh
    F-->>E: Accepted hoac retry
    F-->>R: Push khi kha dung
    E->>P: Ket qua dispatch
```

[Supabase private channels](https://supabase.com/docs/guides/realtime/authorization) · [Supabase Broadcast](https://supabase.com/docs/guides/realtime/broadcast) · [FCM message types](https://firebase.google.com/docs/cloud-messaging/customize-messages/set-message-type) · [FCM HTTP v1](https://firebase.google.com/docs/cloud-messaging/send/v1-api)

## 18. Android Data Architecture

Giữ Clean Architecture, MVVM/UDF, Hilt và adapter Supabase trong network/data. Domain models là Kotlin thuần. Chỉ tạo repository/DAO/mapper ở lát cắt có consumer. `:app` giữ composition root và route graph. Dưới đây là hợp đồng thiết kế cho implementation sau.

| Lát cắt | Domain model và repository contract | DTO/mapper và dữ liệu cục bộ |
| --- | --- | --- |
| Auth/profile | `AccountSession`, `ActorCapabilities`, `Profile`, `AuthRepository.observeSession/signIn/recover`, `ProfileRepository.load/save`. | Map SDK session state sang state app, không trả SDK token cho UI. Token trong Keystore hiện có. App lấy context quyền theo resource. |
| Discover/favorite | `ListingSummary`, `ListingDetail`, `SearchFilter`, `PriceBreakdown`, `SearchCursor`, `ListingsRepository.search/refresh/getDetail`, `FavoritesRepository.setSaved`. | DTO projection công khai tách DTO host, VND về `Long`, ngày về kiểu miền. Room cache danh mục/summary/card ảnh công khai và local query keys khi có tải thực tế. Favorite IDs chia vùng account hoặc chỉ memory nếu chưa cần lưu. |
| Nhà/phòng/tin | `Property`, `Room`, `ListingDraft`, `PublishStatus`, `PropertyRepository.load/execute`, `ListingsManagementRepository.save/submit/pause`. | DTO private map sang fields theo quyền, không dùng schema công khai để suy diễn quyền. Load online, form chưa submit giữ UI state phù hợp, dữ liệu nhạy cảm không lưu lâu. |
| Chat và lịch | `Conversation`, `Message`, `ViewingAppointment`, `RentalRequest`, `MessagingRepository.page/send/observeInvalidations`, `ViewingRepository`, `RentalRequestRepository`. | DTO theo seq/versions. MVP 2 dùng memory cho nội dung chat/lịch và refresh chữa gap. Chỉ thêm Room cho metadata không nhạy cảm khi có nhu cầu đo được. |
| Thuê/tài chính | `Tenancy`, `TermVersion`, `AllocationStatus`, `Invoice`, `PaymentEntry`, `MaintenanceTicket`, `Settlement`. Repo chia theo owner use case `TenancyRepository`, `BillingRepository`, `MaintenanceRepository`. | DTO có trạng thái derived từ server, tránh recompute số tiền/quyền theo cache. Snapshot hóa đơn, hợp đồng, liên hệ khách ngoài, chứng từ, đường link ký luôn fetch có quyền trực tiếp. |
| Notifications/moderation | `NotificationItem`, `CaseSummary`, `NotificationRepository.observe/markRead`, `ReportRepository.submit/status`. | DTO minimal ID/status. Inbox mặc định online và refresh khi foreground; UI không lấy action quyền từ payload FCM. |

- **Room và DataStore.** PostgreSQL là nguồn sự thật. Khi có Room cho dữ liệu công khai, repository cập nhật page và remote keys nguyên tử, rồi UI quan sát cục bộ qua Flow. Cache theo `environment + filter_hash + cursor`, có fetched/expire và invalidate khi filter, grant hoặc listing đổi. Điểm khởi đầu feed 5 phút, detail 2 phút, lookup 24 giờ theo nền tảng. DataStore chỉ giữ bộ lọc công khai gần đây, mode, theme, tuỳ chọn app không nhạy cảm.
- **Pagination và refresh.** Keyset dạng server định nghĩa. Giữ cursor theo đối tượng filter đã chuẩn hóa. Đổi filter hủy công việc cũ, reset page và bỏ kết quả đến muộn. Gộp refresh từ thao tác người dùng, foreground, Realtime và retry. Với địa chỉ, tiền, thỏa thuận hoặc phân bổ, đọc lại server trước khi xác nhận.
- **Error mapping.** HTTP/mã miền sang Kotlin sealed result theo nhóm auth, access, invalid, conflict, unavailable. Cancellation truyền xuyên. `409` giữ form và hiển thị snapshot mới, offline không xếp hàng thuê/chốt tiền. Khi mạng mất sau submit, dùng cùng idempotency key để dò kết quả.
- **Session và account switching.** Đổi mode trong cùng tài khoản giữ phiên. Đổi account/project tạo session generation mới, hủy scope job và channels, dọn data caches private, DataStore account prefs và notification trước khi mở route mới. Phát hiện 401 thì refresh một lần; quyền thu hồi hoặc phiên đổi khiến callback cũ bị bỏ qua. Auth recovery chỉ nhận link đúng route/ngữ cảnh. Test Keystore thật còn là cổng của lát cắt Auth.

[Android data layer](https://developer.android.com/topic/architecture/data-layer) · [Android offline-first data layer](https://developer.android.com/topic/architecture/data-layer/offline-first)

## 19. Screen Inventory & Navigation

### 19.1 Navigation theo tác vụ

Guest vào **Khám phá** ngay. Account gate dùng chung một auth graph cho favorite, chat, lịch, yêu cầu và quản lý nhà. Giữ một đích quay lại đã allowlist kèm ID. Callback Auth hoặc push không được điều hướng trực tiếp tới payload tùy ý. Sau sign-in kiểm lại đích và quyền, fallback về root phù hợp.

Chế độ người thuê có các nhóm **Khám phá**, **Kết nối**, **Đang thuê** và **Tài khoản**. Ở MVP 1 chỉ bật nhóm đã có giá trị. Favorite có thể nằm trong Khám phá hoặc Tài khoản. Chủ trọ ưu tiên **Tổng quan**, **Nhà và phòng**, **Kết nối** và **Tài khoản**. Inbox, danh sách lịch và request có thể nằm trong một hub dùng chung. Tab count, vị trí switch và nhóm hành động thường dùng sẽ dựa vào prototype và thử tác vụ người dùng.

```mermaid
flowchart TD
    ROOT[App root]
    ROOT --> EX[Khám phá]
    EX --> D[Chi tiết tin]
    EX --> F[Tìm và lọc]
    D --> G{Cần tài khoản}
    G --> AUTH[Auth và xác minh]
    AUTH --> BACK[Kiểm quyền và quay lại đích]
    G --> CON[Kết nối]
    ROOT --> PROFILE[Tài khoản và đổi chế độ]
    PROFILE --> OWNER[Tổng quan chủ trọ]
    OWNER --> PROP[Nhà, phòng và tin]
    OWNER --> CON
    OWNER --> TEN[Hồ sơ thuê và kỳ thu]
    BACK --> CON
    ROOT --> TEN
    ROOT --> IN[Thông báo]
    IN --> BACK
```

### 19.2 Screen inventory

Quy ước cột trạng thái theo thứ tự **L** loading, **R** rỗng/chưa có dữ liệu, **E** lỗi và **S** thành công. Form dùng validate tại trường. Danh sách phân biệt no-data với không khớp bộ lọc. Terminal state từ server có lời giải thích và hành động theo quyền.

| Màn hình / nhóm | Ai, dữ liệu và hành động chính | L / R / E / S và điều hướng |
| --- | --- | --- |
| S01 Khám phá/list | Tất cả. Tin công khai, ngân sách, địa bàn, ảnh và mốc khả dụng. Tìm, lọc, mở chi tiết. | L skeleton → R đề xuất sửa bộ lọc → E retry/stale cache → S phân trang. Mở S02/S03. |
| S02 Bộ lọc và bản đồ | Tất cả. Địa bàn, phạm vi giá/phí, tiện ích và điểm xấp xỉ. Áp dụng/reset/chọn card. | L danh mục/bản đồ → R không khớp → E fallback danh sách nếu vị trí/bản đồ lỗi → S đồng bộ chế độ map/list. |
| S03 Chi tiết tin và phí | Tất cả cho public. Ảnh, phí, điều kiện, độ mới, vị trí xấp xỉ. Favorite, chat, lịch, request, report qua gate. | L chi tiết → R tin hết hiệu lực → E refetch → S dữ liệu/tác vụ phù hợp. Cọc và phí biến đổi không nhập nhằng. |
| S04 Auth và recovery | Guest/user cần xác minh. Đăng ký, login Google/email, nhập email, kiểm callback, reset mật khẩu. | L gửi nhận/callback → R chưa xác minh/gửi lại → E link hết hạn sai/đăng nhập thất bại → S kiểm và quay lại đích. Dùng chung auth graph. |
| S05 Tài khoản/settings | User, guest thấy lời mời đăng nhập. Profile, mode, dữ liệu/quyền thông báo và xóa tài khoản. | L profile → R điền tối thiểu → E giữ form → S save/đổi mode. Cấp quyền theo server. |
| S06 Yêu thích | User. Tin lưu, lịch/thời điểm lưu, marker tin không khả dụng. Mở/gỡ. | L danh sách → R mời khám phá → E retry → S lưu/gỡ có phản hồi, S03 từ mục còn công khai. |
| S07 Tổng quan chủ trọ | Host đúng nhà. Card các nhà/phòng, lịch/yêu cầu, và công nợ khi MVP 3. | L tải house scope → R tạo nhà → E retry/quyền mất → S qua S08/S12/S14/S16/S18. |
| S08 Nhà/phòng | Host, tenant đọc projection qua hồ sơ. List, chi tiết, mã phòng, trạng thái và form quản lý. | L quản lý danh sách → R thêm nhà/phòng → E conflict/quyền → S chi tiết và lịch sử. CRUD dùng form chung theo loại entity. |
| S09 Soạn/duyệt tin | Host. Giá, phí, điều kiện, tiện ích, vị trí xấp xỉ và ảnh. Xem preview, gửi duyệt, pause. | L draft/media → R tạo draft mới → E biểu mẫu/ảnh/xung đột → S trạng thái review/published. Preview dùng chung projection với S03. |
| S10 Inbox hội thoại | Participant. Thread summary, unread và room context. | L tải → R giới thiệu liên hệ → E retry → S open S11. Dùng chung cho người thuê/chủ. |
| S11 Hội thoại | Participant. Tin nhắn, trạng thái gửi/failed/seen, context phòng. | L thread → R chưa có tin → E retry cùng message ID hoặc hiện closed → S theo dõi tin mới. Hành động trong chat dẫn qua S12/S13. |
| S12 Lịch xem | Applicant/host đúng phòng. List, chi tiết, giờ xác nhận và đề xuất mới. | L lịch → R chưa có lịch → E conflict giờ → S xác nhận/đổi/hủy. Form điều chỉnh và tạo có thể dùng chung. |
| S13 Yêu cầu thuê | Applicant/host. Form ngày/số người, chi tiết quyết định, timeline. | L tải → R chưa gửi → E version/stale hoặc scope → S submitted hoặc decision đã lưu. Host dùng S07/hub kết nối. |
| S14 Hồ sơ thuê/tạo khách ngoài | Host tạo kết hợp lựa chọn source; tenant đọc hồ sơ đã link. | L tải scope → R chưa thuê → E xung đột room/contact/invite → S hồ sơ, trạng thái và đích tiếp. Người nhận link đi qua S04 rồi xác nhận. |
| S15 Điều khoản và bàn giao | Host và tenant liên quan. Điều khoản theo phiên bản, cọc, ngày vào/ra, mốc hết giữ phòng do server cấp và bằng chứng. | L version → R chưa có đề xuất → E hold expired/hash conflict hoặc phòng còn người ở → S điều khoản được chấp nhận hoặc đã bàn giao theo xác nhận server. |
| S16 Đồng hồ và kỳ thu | Host. Chỉ số, đơn vị, kỳ, tạo draft invoice. Tenant xem reading qua chi tiết invoice. | L kỳ → R chưa có dữ liệu → E số đảo/sai kỳ → S ghi nhận/hóa đơn draft. |
| S17 Hóa đơn và đối chiếu tiền | Tenant/host có quyền. Danh sách, dòng tiền, còn phải trả, khai báo khi đã chuyển. | L dữ liệu → R chưa có hóa đơn → E quá dư/phiên đã đổi → S trạng thái đã ghi nhận. Tác vụ post/reverse chỉ cho host tài chính. |
| S18 Bảo trì | Tenant/host. Form, ticket, timeline, ảnh có kiểm quyền. | L ticket → R chưa có yêu cầu → E mất quyền hoặc upload lỗi → S đã nhận/đổi trạng thái. |
| S19 Gia hạn, trả phòng, đối soát | Tenant/host liên quan. Ngày, lịch tiếp theo, số dư cọc và công nợ. | L snapshot → R chưa có đề xuất → E xung đột lịch/công nợ đổi → S xác nhận hoặc chốt đã có audit. |
| S20 Thông báo | User. Inbox cá nhân, unread, raw ID đã map. | L inbox → R chưa có → E retry/lỗi đích → S đánh dấu đọc và mở đích được authorize. |
| S21 Báo cáo/xác minh và review | User báo cáo, host nộp xác minh. Tenant đủ điều kiện review ở Expansion. | L target → R draft mới → E tệp/scope/rate → S mã báo cáo và trạng thái. Dùng chung upload module logic về sau. |
| S22 Tác vụ moderator | Admin đúng case. Queue, chi tiết case, chứng cứ và quyết định. | L queue → R đã xử lý hết → E case quyền/step-up/conflict → S audit đã tạo. MVP xác định các tác vụ, chưa phát triển Admin Web. |

## 20. Acceptance Criteria

### 20.1 Tiêu chí nghiệm thu theo mốc triển khai

| ID | Mốc và điều kiện | Phép thử dự kiến |
| --- | --- | --- |
| AC-01 | MVP 1. Guest đọc được tin công khai, không thấy tin nháp/bị ẩn hoặc địa chỉ chính xác. | RLS/API integration cho anon, JWT bình thường, tin hết hạn và ID đã lưu trước khi bị ẩn. Media không cấp signed URL mới sau khi gỡ tin. |
| AC-02 | MVP 1. Đăng nhập giữ hành trình và mode không cấp quyền. | Test email chưa xác minh, callback sai/đã dùng, resume đích sau login, JWT revoked và switch account đang tải. Kiểm Android Keystore với phiên thật và no-backup. |
| AC-03 | MVP 1. Nhà/phòng/tin tách biệt và chủ chỉ đổi tài nguyên của mình. | Hai owner ở hai nhà, người dùng đoán ID, edit tin không đổi room/occupancy, archive nhà có phòng đang thuê bị từ chối. |
| AC-04 | MVP 1. Người báo cáo chỉ xem trạng thái của mình, case xử lý có lý do và audit. | Report dedupe, Admin AAL1, actor ngoài case, thu hồi/hết hạn badge và signed URL. |
| AC-05 | MVP 2. Chat có thứ tự, gửi lặp không tạo tin mới và đổi quyền chặn dữ liệu. | Gửi đồng thời, key giống/khác body, reconnect mất sự kiện, read monotone, rời hội thoại khi vẫn giữ socket cũ. |
| AC-06 | MVP 2. Hai giờ xem confirmed cho cùng phòng không chồng. | Hai phiên confirm cùng slot time. Đổi lịch thất bại vẫn giữ lịch confirmed. Notify đến sau khi hủy phải refetch. |
| AC-07 | MVP 2. Duyệt yêu cầu không tự giữ phòng. Push và inbox không tiết lộ PII. | Approve và withdraw đồng thời, retry sau timeout, push duplicate, token revoked và mở push khi đã switch account. |
| AC-08 | MVP 3. PostgreSQL từ chối phân bổ chồng và bàn giao khi còn người ở quá hạn. | Hai giao dịch tranh cùng phòng/khoảng, hai kỳ liền kề, hold expiry trong hàng chờ khóa, renew overlap, release khi chưa bàn giao và kiểm active occupancy. |
| AC-09 | MVP 3. Chốt đúng phiên bản và link khách ngoài chỉ cho đúng hồ sơ. | Hai bên accept sau khi offer đã thay, token cũ/expired/mismatch email, retry convert request, hai user tranh một invite. |
| AC-10 | MVP 3. Hóa đơn đã phát hành bất biến, tenant không post được khoản thu. | Hai post cạnh tranh vượt dư, reverse lặp, update dòng đã issue, thiếu kỳ/công tơ sai, rounding và duplicate billing. |
| AC-11 | MVP 3. Trả phòng và đối soát nhất quán. | Dừng occupancy khi checkout commit. Thu/hoàn/đảo cọc không thay số dư hóa đơn. Tiền cọc không vào tổng thu thuê. Settlement stale trả lỗi, xác nhận đúng phiên bản và snapshot. |
| AC-12 | Tất cả. Cache và private data tuân route/auth, hệ thống chịu lỗi và có khả năng phục hồi theo mục tiêu. | Test mất mạng giữa submit/response, paging ổn định, provider timeout, kiểm logs/Storage/RLS và restore trial trước pilot. |

### 20.2 Rà soát nền tảng thực tế ngày 03/12/2026

| Hạng mục | Bằng chứng và hành động |
| --- | --- |
| Build/dependency | **PASS** — `:app:assembleDebug lintDebug testDebugUnitTest --offline` với Wrapper 9.9.3 và JDK 17.0.21.1. Hai unit test qua. Catalog và ba module giữ nguyên. |
| Android Lint `OldTargetApi` (1) | Giữ targetSdk 36 và compileSdk 37 như setup. Policy Google Play cho ứng dụng mobile mới/cập nhật đang áp API 36 theo mốc 31/08/2026. Kiểm lại ở cửa phát hành và nâng target khi có yêu cầu hoặc lý do kỹ thuật đã test. [Google Play target API](https://support.google.com/googleplay/android-developer/answer/11926878) |
| `AndroidGradlePluginVersion` (2) | Giữ hai alias AGP cùng pin. Wrapper đã được nâng riêng để vá advisory bảo mật. |
| `GradleDependency` (6) | Compose BOM, Activity Compose, ba Lifecycle artifacts và Navigation Compose có bản mới hơn theo báo cáo. Giữ baseline vì các thay đổi này không giải quyết lỗi đã tái hiện. |
| `NewerVersionAvailable` (3) | Kotlin Compose plugin, serialization và Ktor có bản mới được cảnh báo. Cảnh báo phiên bản mới không phải kết quả quét CVE. Giữ pin cho thiết kế hiện tại. |
| `MissingApplicationIcon` (1) | Bổ sung launcher icon khi có asset UI/UX. Hiện app kiểm chứng khởi động được. Không áp lint suppression. |
| Android và bảo mật | **PASS** — Keystore với phiên thật, đổi tài khoản, xác nhận cấu hình thiếu Firebase, API 33 chạy root navigation và light/dark. Backup và chuyển dữ liệu được loại theo rule, release cấm cleartext, debug giới hạn local. FCM auto-init và Crashlytics collection tắt mặc định. |
| PostgreSQL 17.12 và migration | **PASS** — hai migration fixture ở project Supabase cô lập. Hai giao dịch cạnh tranh từng tài nguyên chỉ có một kết quả thành công cho cả kỳ thuê `daterange` và lịch xem `tstzrange`. Kiểm khoảng kề nhau, rollback khi lệnh lỗi, idempotency và từ chối sửa khoản thu đã ghi. |
| Data API, quyền và tài sản | **PASS** — guest chỉ đọc projection công khai. Policy từ chối đọc chéo nhà và chặn truy cập sau khi membership bị thu hồi. RPC tài chính từ chối tenant và chỉ cho actor có grant. Storage private cho chủ thể đúng tải lên/tải xuống và từ chối tài khoản kia. Realtime private kiểm từ chối chéo, nhận broadcast và leave. Edge health có JWT người dùng. |
| Hosted Development | Lượt 04/12/2026 xác nhận fixture **PASS** cho migration, explicit grants, RLS, Storage private, Realtime Private Channels, RPC, rollback, idempotency và Edge Auth. Hosted Edge gửi FCM thành công tới AVD. Chủ dự án đã chốt Foundation và chấp nhận Cloud Development Integration với một hạng mục **DEFERRED**. Hosted Email Signup, Verification, Password Recovery và Android Callback phải được kiểm đầu cuối khi triển khai Authentication vì hộp thư hiện có và SMTP mặc định chưa đủ điều kiện. [Bằng chứng và trạng thái nghiệm thu](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại) |

Lint có **0 lỗi, 13 cảnh báo**. Kết quả fixture xác minh tính khả thi của các cơ chế dữ liệu. Mục 20.1 là tiêu chí nghiệm thu cho schema và luồng nghiệp vụ khi triển khai từng mốc.

## 21. Implementation Roadmap

| Bước | Việc thực hiện ở giai đoạn tiếp theo | Cổng trước khi sang bước sau |
| --- | --- | --- |
| 1. UI/UX MVP 1 theo tác vụ | Khi có xác nhận chuyển giai đoạn, prototype S01–S09 và form báo cáo theo baseline đã chốt. Kiểm guest-first, giá, trạng thái tin và nhóm điều hướng với người thuê/chủ. | Vị trí công khai, giá tháng và kiểm duyệt đã chốt. Giữ chế độ danh sách làm fallback và ẩn badge chưa đủ điều kiện vận hành. |
| 2. Identity, schema và quyền | Auth/profile, account link, memberships, grants, RLS và API exposure. Tái sử dụng fixture kiểm chứng cơ chế, bổ sung test cho schema của lát cắt. Chỉ chạy migration nghiệp vụ khi được chuyển sang triển khai. | AC-02/03 trên chức năng thật, negative scope tests và cấu hình môi trường dev phù hợp. Hoàn thành Hosted Email Auth đầu cuối với hộp thư thử đủ điều kiện và giữ Confirm email cùng các yêu cầu bảo mật đã chốt. |
| 3. Khép MVP 1 | Nhà/phòng/tin, media, báo cáo, projection công khai, search/detail/favorite. Tích hợp Android từng flow. | AC-01/03/04. Đo search và query plan. Bản đồ bật khi dữ liệu/quota đạt. |
| 4. Khép MVP 2 | Hội thoại/cursor, đề xuất lịch, request, inbox, Realtime và cloud push khi đủ cấu hình. | AC-05/06/07 với reconnect, token binding và quyền gần thời điểm revoke. |
| 5. MVP 3A — Phân bổ và hồ sơ | Tạo bảng và test cạnh tranh phòng trước màn hình. Tiếp theo external contact/invite, điều khoản và bàn giao. | AC-08/09, đúng nguồn khách thuê và dọn quyền khi chuyển chủ/thay tenant. |
| 6. MVP 3B — Quản lý thuê | Điện nước, kỳ thu, sổ cọc và khoản đã nhận, bảo trì, gia hạn, trả phòng và thống kê. | AC-10/11/12 với bút toán đối ứng, cảnh báo nợ, restore trial và quyền lịch sử. |
| 7. Expansion theo nhu cầu | Review, workflow xác minh nâng cao, Admin Web và thanh toán/chữ ký nếu duyệt. | Đánh giá pilot, chi phí, trách nhiệm dữ liệu và contract mới trước phát triển. |

Mỗi bước có thứ tự nghiệp vụ, test quyền backend và Android sau khi contract ổn định. Đợt chốt nền tảng dừng ở kiểm chứng kỹ thuật. Mã Kotlin nghiệp vụ, module mới, migration nghiệp vụ, Admin Web, release và deployment chỉ bắt đầu theo phạm vi giai đoạn sau.

## 22. Quyết định đã chốt và công việc còn mở

| Nhóm | Baseline đã chốt |
| --- | --- |
| OD-01 · Vị trí | Guest tìm/xem trước đăng nhập. Công khai khu vực và tọa độ tương đối. Địa chỉ chính xác chỉ chia sẻ theo hồ sơ có quyền hoặc lịch confirmed được host cho phép. |
| OD-02 · Tin và xác minh | Duyệt tin lần đầu và khi sửa nội dung trọng yếu. Xác minh tài khoản, chủ trọ và tin là ba phạm vi riêng. Badge yêu cầu chứng cứ và quy trình còn hiệu lực. |
| OD-03 · Cho thuê | Một hồ sơ chiếm dụng một phòng tại cùng thời điểm. Duyệt request chưa giữ phòng. Hold mặc định 24 giờ ở server. Exclusion/transaction giữ lịch, kiểm chiếm dụng trước bàn giao. Điều khoản đã chấp nhận giữ nguyên, gia hạn tạo phiên bản mới. |
| OD-04 · Chủ nhà và đại diện | Một owner chính, manager nhận các quyền riêng và tài chính chỉ khi grant rõ. Đổi mode không cấp quyền. Hỗ trợ khách ngoài Rentora và xác minh trước liên kết hồ sơ. |
| OD-05 · Tài chính | VND, tiền thuê tháng, phí cố định, điện nước theo chỉ số, khoán hoặc tính theo người khi áp dụng. Tách ước tính và thực tế. Hóa đơn đã phát hành bất biến, cọc có sổ riêng. MVP chỉ ghi nhận tiền mặt hoặc chuyển khoản ngoài app do người có quyền tài chính xác nhận. |
| OD-07 · Inbox, đánh giá và trải nghiệm | Inbox là nguồn nghiệp vụ, FCM là kênh push. Deep link kiểm phiên và quyền. Chỉ đánh giá sau quan hệ thuê đủ điều kiện, luồng review nâng cao ở Expansion. Mặc định tiếng Việt, hiển thị Asia/Ho_Chi_Minh, lưu thời điểm bằng TIMESTAMPTZ. |
| OD-08 · Môi trường dev | Ưu tiên local, Supabase Hosted Development riêng tại Singapore trên Free và Firebase Spark. Kiểm thử Android bằng Emulator/AVD trong đợt này. Trạng thái tích hợp và bước cần tài khoản nằm ở tài liệu nền tảng và README. |

| Vấn đề còn mở | Phương án tạm thời và lý do | Giai đoạn phải chốt và ảnh hưởng |
| --- | --- | --- |
| OD-01a Độ chi tiết địa bàn, bản đồ và chi phí | Dùng danh sách với khu vực làm thô. Chưa chọn lớp bản đồ hoặc bán kính làm thô cố định vì chưa có dữ liệu ngược định vị ở từng khu vực và dự toán quota. | Trước bật bản đồ hoặc projection tọa độ cho pilot. Ảnh hưởng S02/S03, tìm kiếm, PostGIS, quyền riêng tư và chi phí. |
| OD-02a Chứng cứ, thời hạn badge và hàng đợi duyệt | Ẩn badge nếu chưa có quy trình và chứng cứ đạt. Dùng thao tác kiểm duyệt scoped. Chưa có tiêu chuẩn chứng cứ, người duyệt và SLA pilot để chốt. | Trước công bố tin cho dữ liệu thật và bật badge. Ảnh hưởng S09/S21/S22, Storage hồ sơ và báo cáo. |
| OD-03a Lead time và giờ khóa hủy/đổi lịch xem | Server trả tác vụ khả dụng theo trạng thái, múi giờ và lịch hiện tại. Chưa áp mặc định thời hạn hủy cụ thể hoặc phạt vì chưa đo vận hành. | Trước test pilot của MVP 2. Ảnh hưởng lịch xem, message khi từ chối và notification reminders. |
| OD-04a Chứng cứ bàn giao, chuyển chủ và lời mời khách ngoài | Giữ người cấp quyền hiện tại và yêu cầu chấp nhận của người nhận. Ghi nhận ngoài app cần nguồn/chứng cứ. Chủ thể và bằng chứng chấp nhận thực tế chưa được duyệt. | Trước nhận hồ sơ khách thật hoặc mở chuyển chủ ở MVP 3. Ảnh hưởng invite, agreement, handover, membership và quyền truy cập lịch sử. |
| OD-06 Retention, legal hold và nơi xử lý dữ liệu thật | Dùng fixture tổng hợp. Chưa đặt hạn lưu pháp lý cho chat, giấy tờ, hóa đơn, hợp đồng, audit và backup. Địa bàn lưu dev chỉ là lựa chọn kỹ thuật. | Chủ sản phẩm và pháp chế chốt trước pilot thật. Ảnh hưởng Storage, xoá tài khoản, backup/restore, vận hành khiếu nại và projection lịch sử. |
| OD-07a Danh sách push và vận hành đánh giá | Inbox hoạt động với tín hiệu tối thiểu. Chờ danh sách sự kiện, consent và ngưỡng nhắc trước khi bật từng push nghiệp vụ. Chưa mở policy trả lời/khiếu nại đánh giá. | Event list trước pilot MVP 2. Policy review trước Expansion. Ảnh hưởng outbox, deep link, client state và moderation. |
| OD-08a Chi phí và khả năng phục hồi pilot | Dùng local, Free và Spark cho development trong giới hạn. RPO/RTO ở mục 4 là mục tiêu thử. Chưa có số liệu tăng trưởng, egress, budget hay diễn tập phục hồi với dữ liệu thật. | Trước pilot với dữ liệu thật hoặc nâng dịch vụ. Ảnh hưởng Storage, backup, Realtime, tải push và thời gian gián đoạn. |
