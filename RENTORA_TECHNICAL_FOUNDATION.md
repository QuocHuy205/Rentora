# Rentora — Nền tảng kỹ thuật

**Cập nhật** 03/12/2026, giờ Việt Nam. **Trạng thái** Đã duyệt nền tảng và triển khai Project Setup trong workspace Rentora. Phạm vi kiểm chứng và các việc cần tài khoản nằm ở mục 21–24.

[Rentora System Design](RENTORA_SYSTEM_DESIGN.md) là đặc tả nghiệp vụ đích, gồm phạm vi MVP, ERD, phân quyền, hợp đồng API và tiêu chí triển khai. Tài liệu nền tảng tiếp tục là nguồn cho kiến trúc và cấu hình đã triển khai. Schema và các API nghiệp vụ trong đặc tả chưa được áp dụng.

## 1. Executive Summary

Rentora dùng Kotlin, Compose, Material 3 và Hilt. Clean Architecture xác định ranh giới nghiệp vụ. MVVM và UDF điều khiển trạng thái giao diện. Feature-first xác định chủ sở hữu mã nguồn. Khởi tạo ba module có trách nhiệm rõ ràng, sau đó mở rộng theo lát cắt có chức năng và test.

Supabase phụ trách danh tính, dữ liệu nghiệp vụ, tệp và Realtime. PostgreSQL là nguồn nghiệp vụ có thẩm quyền. Repository dùng Room làm nguồn quan sát cục bộ đối với tập dữ liệu được phép cache. Firebase phụ trách FCM và Crashlytics. Edge Functions gửi FCM HTTP v1 từ sự kiện đã commit trong PostgreSQL.

Project hiện dùng JDK 17, AGP 9.2.1, Gradle 9.9.3, Kotlin 2.4.21, compileSdk 37, targetSdk 36 và minSdk 26. Ba module giữ nguyên, với quản lý phiên trong network và màn hình kiểm chứng trong app. Supabase local dùng PostgreSQL 17, Auth và Mailpit. Android đã kết nối Hosted Dev qua HTTPS và nhận FCM từ Firebase Dev. Kết quả nghiệm thu và phần còn chờ được ghi ở mục 22.3–22.4.

## 2. Project Overview

| Phạm vi | Định hướng |
| --- | --- |
| Sản phẩm | Rental marketplace và quản lý nhà trọ, greenfield, Android Native, thị trường Việt Nam, mặc định tiếng Việt. |
| Người thuê | Tìm và xem phòng, liên hệ, đặt lịch, gửi yêu cầu thuê và theo dõi quá trình thuê. |
| Chủ trọ | Đăng tin, quản lý nhà/phòng, khách thuê, yêu cầu thuê, hóa đơn và doanh thu. |
| Quản trị viên | Kiểm duyệt, xử lý vi phạm và quản trị qua một web client tương lai. |
| Giai đoạn hiện tại | Phân tích sản phẩm đến hành trình và ranh giới nghiệp vụ. Project Setup chỉ triển khai nền tảng và màn hình kiểm chứng. Schema chi tiết và tính năng thuộc giai đoạn sau. |

### 2.1 Nhu cầu ở Việt Nam và sản phẩm tham chiếu

Người thuê cần biết phòng còn trống khi nào, vị trí có phù hợp với tuyến đi lại, tổng chi phí hàng tháng, khoản phải trả khi vào ở và chủ thể nào có quyền cho thuê. Chi phí nên phân biệt tiền thuê cố định, điện/nước theo chỉ số hoặc khoán, phí chung, tiền cọc và khoản trả trước. Người thuê cần xem được dữ liệu chưa khai báo, căn cứ ước tính, điều kiện hoàn cọc và mốc cập nhật giá. Mức sử dụng điện nước giả định phải hiện cạnh tổng ước tính. Khoản thu một lần hiển thị riêng. Chia sẻ địa chỉ chính xác theo chính sách của tin và người đăng. Khuyến nghị của Chợ Tốt về xem phòng, đối chiếu chủ nhà và hỏi giá điện nước trước cọc cho thấy các thông tin Rentora cần trình bày sớm. Đây là suy luận sản phẩm từ nguồn công khai, còn cần phỏng vấn ở các địa bàn mục tiêu. [Chợ Tốt — Mẹo khi thuê phòng](https://trogiupios.chotot.com/nguoi-mua/meo-khi-thue-phong/)

Chủ trọ cần biết phòng nào còn trống, đang giữ chỗ hay đang thuê, lịch xem nào đã xác nhận, kỳ tiền nào đã thu và đầu việc bảo trì nào đang chờ. Nhiều chủ có khách đến qua giới thiệu hoặc kênh khác. Rentora cần cho nhập hồ sơ thuê thủ công với dữ liệu tối thiểu, sau đó cho mời người thuê liên kết khi họ đồng ý. Chủ trọ có thể bắt đầu ở quản lý nhà/phòng mà chưa đăng tin. Dùng kiểm tra thực địa để kiểm chứng cách chủ trọ hiện giữ sổ điện nước, giấy cọc và xác nhận chuyển khoản.

| Tham chiếu | Quan sát và ứng dụng cho Rentora |
| --- | --- |
| Chợ Tốt | Tin phòng và hướng dẫn xác minh người cho thuê, địa chỉ, phụ phí và điều kiện cọc. Rentora bổ sung trường có cấu trúc và kênh báo cáo theo tin. [Hướng dẫn thuê phòng](https://trogiupios.chotot.com/nguoi-mua/meo-khi-thue-phong/) |
| Batdongsan.com.vn | Chuyên mục cho thuê nhà trọ/phòng trọ tổ chức khám phá theo loại bất động sản và địa bàn. Rentora áp dụng bộ lọc phục vụ tìm phòng với thông tin phí cụ thể. [Chuyên mục phòng trọ](https://batdongsan.com.vn/cho-thue-nha-tro-phong-tro) |
| Airbnb | Bản đồ và bộ lọc theo ngân sách, chi tiết cấu phần giá. Rentora áp dụng cho khu vực tìm kiếm và giá tháng, tách cọc và phí biến đổi. [Tìm kiếm](https://www.airbnb.com/help/article/252) · [Chi tiết giá](https://www.airbnb.com/help/article/125) |
| Zillow Rental Manager | Liên kết tin, lịch xem, yêu cầu và giai đoạn quản lý thuê. Rentora giữ luồng bắt đầu từ khách có sẵn và ghi nhận tiền thu bên ngoài trong MVP. [Rental Manager](https://www.zillow.com/rental-manager/) · [Renter Hub](https://www.zillow.com/rent/renter-hub/) |

### 2.2 Hành trình và điều hướng

| Hành trình | Luồng và điểm rẽ |
| --- | --- |
| Guest tìm phòng | Mở Khám phá, chọn địa bàn, danh sách hoặc bản đồ, lọc ngân sách, ngày có thể ở, tiện ích và quy định. Xem thông tin công khai, giá và trạng thái tin trước khi đăng nhập. Ghi nhớ đích khi cần đăng nhập để nhắn, đặt lịch, gửi yêu cầu hoặc lưu nhiều thiết bị. Cho gửi báo cáo qua luồng có chống spam được duyệt. Định vị là tùy chọn, luôn có chọn địa bàn thủ công. |
| Người thuê | Từ tin sang chat hoặc đặt lịch. Hai bên có thể xác nhận, đổi hoặc hủy. Gửi yêu cầu trực tiếp nếu đã xem ngoài app, trao đổi điều khoản, chấp nhận đúng phiên bản thỏa thuận và ghi nhận bàn giao. Sau bàn giao theo dõi kỳ thu, trạng thái đã trả và bảo trì. Cuối kỳ gia hạn hoặc trả phòng, đối soát cọc và đánh giá sau khi hồ sơ đủ điều kiện. |
| Chủ trọ | Chuyển sang chế độ Cho thuê, tạo nhà/phòng, nhập cách tính phí, rồi đăng tin khi phòng phù hợp. Duyệt lịch, yêu cầu và thỏa thuận. Có thể ghi nhận khách đến ngoài Rentora và tạo hồ sơ thuê trực tiếp. Theo dõi kỳ thu, chứng từ bên ngoài, bảo trì, gia hạn/trả phòng và đăng lại khi phòng trống. |
| Kiểm duyệt | Tin pending được đánh giá theo quy định, hồ sơ xác minh và báo cáo có audit. Phân biệt badge xác minh tin với xác minh chủ thể. Nếu ẩn tin vì vi phạm, đóng hoặc chuyển luồng tiếp nhận mới theo policy, giữ hồ sơ thuê đang hoạt động có quyền truy cập hợp lệ. Admin Web là hạng mục sau. |

Điều hướng mục tiêu của người thuê gồm **Khám phá**, **Tin nhắn**, **Đang thuê** và **Tài khoản**. Chế độ cho thuê gồm **Tổng quan**, **Nhà và phòng**, **Tin nhắn** và **Tài khoản**, với lịch xem/yêu cầu và khoản thu truy cập từ tổng quan hoặc ngữ cảnh phòng. Guest vào Khám phá mặc định. Chế độ UI là tùy chọn tài khoản/thiết bị, không cấp quyền. Backend xác minh quyền từ membership, quyền sở hữu, trạng thái tài nguyên và quan hệ thuê. Một tài khoản có thể là người thuê ở một nhà và chủ/quản lý ở nhà khác. Việc đổi chế độ giữ được đích điều hướng hợp lệ và không mang cache riêng sang scope khác.

### 2.3 Ranh giới nghiệp vụ và trạng thái

| Phân hệ | Thực thể và vòng đời đề xuất | Quan hệ và ranh giới quyết định |
| --- | --- | --- |
| Tài sản | Nhà là địa điểm quản lý. Phòng là đơn vị có thể thuê, có trạng thái trống, giữ chỗ, có khách hoặc bảo trì. | Một nhà có nhiều phòng. Có thể quản lý phòng khi không có tin công khai. Trạng thái khả dụng được kiểm ở server khi chấp nhận yêu cầu hoặc bàn giao. |
| Khám phá và tin đăng | Tin có nháp, chờ duyệt, công khai, tạm ẩn, hết hạn hoặc bị từ chối. | Tin liên kết phòng, phạm vi giá và thời hạn công bố. Điều chỉnh giá tin không sửa điều khoản thuê đã được chấp nhận. |
| Kết nối | Hội thoại theo ngữ cảnh tin/phòng. Lịch xem có đề xuất, xác nhận, đổi lịch, đã xem, hủy và vắng mặt. | Nhắn tin và lịch là hai lối vào độc lập. Private access giới hạn theo người tham gia, audit khi xử lý báo cáo. |
| Yêu cầu và thỏa thuận | Yêu cầu nháp, gửi, rút, từ chối, hết hạn hoặc chấp thuận. Thỏa thuận được phiên bản hóa với đề xuất, chấp nhận hoặc thay thế. | Chấp nhận yêu cầu không tự đánh dấu đã bàn giao. Điều khoản được duyệt theo phiên bản, snapshot giá/cọc/phí. Các lệnh cạnh tranh cần transaction và kiểm điều kiện hiện hành. |
| Quản lý thuê | Hồ sơ thuê có chờ bàn giao, đang thuê, chờ kết thúc, đã kết thúc hoặc đã hủy. Gia hạn tạo mốc/điều khoản mới. | Có thể bắt đầu từ yêu cầu hoặc khách bên ngoài. Mỗi phòng chỉ có các kỳ thuê đồng thời nếu mô hình thuê theo người đã được thiết kế và kiểm quyền riêng. |
| Kỳ thu và thanh toán | Hóa đơn có nháp, phát hành, trả một phần, đã trả, hủy hoặc điều chỉnh. Quá hạn tính từ hạn trả và số dư. | Kiểm lịch sử bằng chứng ghi nhận tiền mặt/chuyển khoản ngoài app, tránh ghi đè khoản đã chốt. Xử lý thanh toán điện tử là công việc sau. |
| Bảo trì và uy tín | Sự cố mở, tiếp nhận, đang xử lý, hoàn tất hoặc đóng. Báo cáo mới, đang xem xét, đã xử lý. Đánh giá sau quan hệ đã xác thực. | Hình ảnh và chứng từ theo quyền hồ sơ. Duyệt và audit theo policy; hệ thống không tự bảo đảm quyền sở hữu, pháp lý hợp đồng hoặc hoàn cọc. |

**MVP sản phẩm.** Ưu tiên guest discovery và minh bạch chi phí, hồ sơ nhà/phòng/tin, email và Google qua Supabase, chat một-một, lịch xem, yêu cầu thuê, phiên bản điều khoản tối thiểu, bàn giao, quản lý khách ngoài, kỳ thu và ghi nhận đã thu, yêu cầu bảo trì, trả phòng cơ bản và báo cáo/kiểm duyệt vận hành. Danh sách, khu vực, ngân sách và tiện ích là đường tìm chính. Bản đồ vào lát cắt MVP nếu đo được chất lượng địa chỉ, chi phí và quota chấp nhận được; có fallback theo khu vực. Gia hạn ban đầu có thể ghi nhận bằng điều khoản mới trên hồ sơ hiện tại. Đánh giá, chữ ký số, thanh toán thật, tự động đối soát, quản lý nhiều chủ, Admin Web hoàn chỉnh và mở rộng tích hợp bản đồ là các phần sau MVP. Phạm vi Project Setup chỉ chứng minh skeleton, cấu hình và khả năng test.

**Thước đo và câu hỏi cần kiểm chứng.** Theo dõi tỷ lệ xem chi phí chi tiết, liên hệ sau khi xem tin, lịch xem được xác nhận, thời gian chủ cập nhật phòng trống, tỷ lệ kỳ thu được ghi nhận và báo cáo xác minh. Trước thiết kế schema, phỏng vấn người thuê/chủ tại địa bàn thử nghiệm để xác định kiểu tính điện nước, số người/phòng, cách hoàn cọc, mức chi tiết địa chỉ và điều kiện ghi nhận khách bên ngoài.

## 3. Architecture Decisions

| Quyết định | Lý do và hệ quả | Trạng thái |
| --- | --- | --- |
| Clean Architecture, MVVM, UDF, feature-first, Repository, Hilt | Tách policy, IO, vòng đời UI và composition root. UiState và UiAction là kiểu Kotlin thường. | Đã chốt |
| Supabase Auth và PostgreSQL có RLS | Supabase Auth là nguồn định danh. Thiết kế đích ánh xạ Auth UID sang khóa tài khoản nghiệp vụ để kiểm quyền theo nhà, hồ sơ và hội thoại, đồng thời bảo toàn tham chiếu khi xóa danh tính Auth. | Đã chốt |
| Data API, RPC và Edge Functions | Dùng API cho dữ liệu đơn giản theo RLS, RPC cho lệnh nguyên tử, Edge cho I/O và tác vụ cần credential. | Đã chốt |
| Firebase FCM và Crashlytics | Firebase làm nhiệm vụ phân phối push và theo dõi crash. Performance tùy thuộc nhu cầu đo lường. | Đã chốt |
| Online-first và local cache | UI đọc cache phù hợp và biết độ mới. Mutations nghiệp vụ cần xác nhận từ server. | Đã chốt |
| Một backend managed | Một PostgreSQL, một hệ thống auth và các dịch vụ đi kèm. Backend riêng chỉ xem xét khi số liệu vận hành cho thấy nhu cầu. | Đã chốt |
| Singapore, min API 26, target API 36, namespace `vn.rentora.app`, ba module đầu | Đã được duyệt. AAR metadata yêu cầu dùng API 37 để biên dịch. | Đã chốt cho setup |

## 4. System Architecture

### 4.1 System Context Diagram

```mermaid
flowchart LR
    T["Người thuê"] --> A["Rentora Android"]
    L["Chủ trọ"] --> A
    M["Quản trị viên"] -.-> W["Admin Web tương lai"]
    A -->|"HTTPS và WebSocket"| S["Supabase Rentora"]
    W -.->|"Supabase Auth, quyền quản trị giới hạn"| S
    S -->|"Gửi push từ Edge Functions"| F["Firebase Cloud Messaging"]
    F -->|"Push"| A
    A -->|"Crash đã giới hạn dữ liệu"| C["Firebase Crashlytics"]
    S -.->|"Email xác thực"| E["SMTP khi phát hành"]
    A -.->|"Bản đồ khi có nhu cầu"| G["Nhà cung cấp bản đồ"]
```

### 4.2 Container Diagram

```mermaid
flowchart LR
    subgraph Device["Thiết bị Android"]
        App["Ứng dụng Compose"]
        Room["Room cache"]
        Pref["DataStore tùy chọn"]
        Session["Kho phiên và Android Keystore"]
        App --> Room
        App --> Pref
        App --> Session
    end
    subgraph Supa["Supabase"]
        Auth["Supabase Auth"]
        Api["Data API"]
        Rpc["PostgreSQL Functions/RPC"]
        Pg["PostgreSQL, RLS, PostGIS"]
        Store["Storage và policy"]
        Real["Realtime kênh riêng"]
        Edge["Edge Functions"]
        Cron["Cron và outbox"]
        Auth -->|"Danh tính"| Pg
        Api -->|"SQL theo quyền phiên"| Pg
        Api --> Rpc
        Rpc --> Pg
        Store -->|"Metadata, RLS"| Pg
        Pg -->|"Sự kiện đã commit"| Real
        Pg --> Cron
        Cron -->|"Gọi worker server-to-server"| Edge
        Edge -->|"API hoặc RPC với quyền xác định"| Api
    end
    subgraph Firebase["Firebase / Google"]
        Fcm["FCM HTTP v1"]
        Crash["Crashlytics"]
    end
    App -->|"Đăng nhập, refresh"| Auth
    App -->|"Publishable key và JWT người dùng"| Api
    App -->|"HTTPS theo policy"| Store
    App <-->|"WSS và JWT"| Real
    App -->|"Endpoint cần xử lý server"| Edge
    Edge -->|"OAuth 2.0"| Fcm
    Fcm -->|"Thông báo"| App
    App --> Crash
    Web["Admin Web tương lai"] -.-> Auth
    Web -.-> Edge
```

| Ranh giới | Luồng và trách nhiệm |
| --- | --- |
| Android → Auth | Đăng nhập theo phương thức đã duyệt. OAuth dùng browser, PKCE và redirect allowlist theo môi trường. SDK điều phối refresh và đọc/ghi phiên qua adapter. |
| Android → Data API/Storage | Publishable key nhận diện dự án. JWT nhận diện người dùng. Guest chỉ đọc trường công khai được cấp. PostgreSQL kiểm tra role, grants, RLS và constraint. Storage kiểm tra quyền đối tượng và giới hạn tải. |
| Android → RPC/Edge | RPC chạy gần dữ liệu và giữ atomicity. Edge xác minh caller, thực hiện I/O và gọi API/RPC với đúng quyền. I/O bên ngoài diễn ra sau DB commit. |
| PostgreSQL → Realtime → Android | Sự kiện commit báo cache đã cũ. Client đọc lại qua API theo quyền rồi cập nhật Room. Reconnect và foreground kích hoạt đối soát. |
| PostgreSQL → Edge → FCM | Cùng transaction ghi thay đổi và sự kiện push. Dispatcher xử lý retry và token hết hiệu lực. Android mở route đã kiểm tra và tải dữ liệu theo quyền. |
| Đối tác và Admin Web | SMTP và bản đồ có cấu hình, quota riêng. Admin Web dùng Supabase Auth, MFA cho quyền cao và audit ở server. Browser admin chỉ có credential public và JWT phiên. |

Ứng dụng, browser, deep link, payload push và cache đều nằm ngoài trust boundary của server. JWT xác định danh tính trong thời hạn hiệu lực. Server xác nhận quyền theo dòng và trạng thái hiện tại. Edge có quyền nâng cao cho từng thao tác xác định và audit qua correlation ID. Khi tải tăng, đo query plan, cache hit, egress, fan-out và tuổi sự kiện trước khi mở rộng.

## 5. Android Architecture

### 5.1 Architecture Diagram

```mermaid
flowchart TB
    subgraph Presentation["Presentation · theo feature"]
        Screen["Route / Screen và Composable"]
        VM["ViewModel · UiState và UiAction"]
        Screen -->|"UiAction"| VM
        VM -->|"StateFlow"| Screen
    end
    subgraph Domain["Domain · Kotlin thuần"]
        Use["Use Case khi có quy tắc hoặc orchestration"]
        Contract["Model, lỗi và repository contract"]
        Use --> Contract
    end
    subgraph Data["Data · theo nhóm nghiệp vụ"]
        Impl["Repository implementation"]
        Remote["Remote data source, DTO"]
        Local["Local data source, Entity"]
        Impl --> Remote
        Impl --> Local
    end
    VM --> Use
    VM -->|"Tác vụ đơn giản"| Contract
    Impl -->|"Hiện thực contract, ánh xạ kiểu"| Contract
    Composition["Composition root và Hilt bindings"] --> Impl
```

### 5.2 Dependency Diagram

```mermaid
flowchart LR
    A["App và Hilt"] --> P["Presentation"]
    A --> D["Data implementation"]
    P --> O["Domain contract"]
    D --> O
    D --> N["Remote / Local adapters"]
    O --> K["Kotlin và coroutines khi contract cần Flow"]
```

Mũi tên là dependency lúc biên dịch. Lúc chạy, Hilt cung cấp implementation của contract cho ViewModel/use case. ViewModel có thể gọi repository cho tác vụ đơn giản. Tạo use case để gom quy tắc lặp, kiểm tra domain hoặc phối hợp nhiều repository. Tạo interface tại ranh giới module, IO hoặc nơi có hai implementation thực sự hữu ích. Server lặp validation quan trọng.

### 5.3 Data Flow Diagram

```mermaid
flowchart LR
    UI["Composable"] -->|"UiAction"| VM["ViewModel"]
    VM -->|"Đọc, refresh hoặc submit"| R["Repository"]
    R -->|"Truy vấn / lệnh"| API["Supabase"]
    API -->|"Response hoặc lỗi đã ánh xạ"| R
    R -->|"Ghi cache nguyên tử"| DB["Room"]
    DB -->|"Flow dữ liệu cache"| R
    R -->|"Model và tình trạng refresh"| VM
    VM -->|"StateFlow UiState"| UI
    RT["Realtime, foreground hoặc refresh"] -->|"Invalidation gộp"| R
```

| Phần | Trách nhiệm và tổ chức |
| --- | --- |
| Presentation | Route thu `StateFlow` bằng `collectAsStateWithLifecycle()` và cung cấp navigation callback. Screen nhận immutable UiState và callback UiAction. ViewModel xử lý load/refresh/submit, expose read-only flow. Hoist state đến nơi sở hữu thấp nhất. |
| Sự kiện UI | Route xử lý điều hướng trực tiếp từ click khi kết quả đã biết. Kết quả nghiệp vụ ảnh hưởng điều hướng hoặc snackbar được phản ánh trong state có ID và acknowledgement nếu cần. Submit chống lặp tại UI và dùng idempotency khi cần ở server. |
| Khôi phục và trạng thái | `rememberSaveable` lưu trạng thái hiển thị nhỏ, `SavedStateHandle` giữ route ID và bộ lọc phù hợp. Tải lại qua repository sau process death. Loading khi chưa có dữ liệu, empty sau fetch thành công, success có nội dung, error có hành động phù hợp. Refresh lỗi giữ nội dung cũ nếu dữ liệu còn được phép hiển thị. |
| Domain | Kotlin thuần, repository contract, model, lỗi có kiểu, use case và validation thuần khi cần. Dependency vào Android, Compose, Supabase và Firebase bị chặn ở classpath domain. |
| Data | Repository điều phối nguồn và freshness. Remote adapter đóng gói SDK, DTO internal. Local adapter đóng gói Room/DataStore, DAO và entity dùng nội bộ. Mapper ở ranh giới. Chuyển lỗi mạng/DB/auth thành lỗi có kiểu, lan truyền cancellation. |
| Coroutine và lifecycle | ViewModel scope cho tác vụ màn hình. Inject dispatcher tại nơi có blocking IO/CPU hoặc cần scheduler test. Application scope có SupervisorJob cho session và điều phối sống cùng process. Đóng collector theo phiên, graph hoặc lifecycle. WorkManager cho việc cần vượt process. |
| Giao tiếp và trạng thái app | App root giữ session `Initializing`, `SignedOut`, `SignedIn` và nav graph. Feature công bố route/graph nhận ID và callbacks. App host điều phối giữa feature. Trạng thái chia sẻ tới từ repository chung. SDK client, DB và ViewModel có scope DI riêng. |

[Kiến trúc Android](https://developer.android.com/topic/architecture) · [UI events](https://developer.android.com/topic/architecture/ui-layer/events) · [Lưu trạng thái Compose](https://developer.android.com/develop/ui/compose/state-saving) · [Navigation Compose](https://developer.android.com/develop/ui/compose/navigation) · [Coroutines](https://developer.android.com/kotlin/coroutines/coroutines-best-practices)

## 6. Project Structure

Project hiện có `:app`, `:core:designsystem` và `:core:network`. App phụ thuộc trực tiếp hai core modules. Hai core module độc lập. Supabase CLI nằm ở thư mục công cụ local.

```text
Rentora/
  app/                 Application, Activity, Hilt wiring, NavHost và cấu hình variant
  core/designsystem/   RentoraTheme và spacing
  core/network/        Supabase Auth, Ktor, session state, Keystore và JVM tests
  gradle/              Wrapper, Version Catalog, Gradle daemon JDK 17
  supabase/            config.jsonc cho Auth và PostgreSQL local
  RENTORA_TECHNICAL_FOUNDATION.md
  README.md
  AGENTS.md
```

Cây dưới đây mô tả vị trí dự kiến của các thành phần mở rộng.

```text
Rentora/
  app/
  gradle/                    wrapper và libs.versions.toml
  build-logic/               convention plugins khi cần
  core/
    designsystem/
    network/
    database/
    datastore/
    navigation/
    auth/
    notifications/
    testing/
  domain/                    Kotlin/JVM, nhóm theo năng lực nghiệp vụ
  data/                      repository/adapter theo năng lực nghiệp vụ
  feature/
    auth/
    marketplace/
    property/
    tenancy/
  supabase/
    config.jsonc
    migrations/
    seed.sql
    tests/database/
    functions/
  docs/                      ADR bổ sung và runbook vận hành
  .github/workflows/
  RENTORA_TECHNICAL_FOUNDATION.md
```

| Module | Loại và công nghệ | Trách nhiệm và public API | Được phụ thuộc | Khi tạo |
| --- | --- | --- | --- | --- |
| `:app` | Android application, Compose, Hilt | Composition root, manifest, app links, AppNavHost, build types, bindings và Firebase plugins. | Feature, core cần dùng, domain/data để wiring | 02–05 |
| `:core:designsystem` | Android library, Compose/Material 3 | Public theme/tokens/component dùng chung. Chi tiết hiển thị internal. | Compose/Material/AndroidX | 04 |
| `:core:network` | Android library, Hilt, Supabase/Ktor/serialization | Cấu hình truyền tải, JSON. Provider/adapter cho data và auth, SDK chỉ đi qua các adapter. | SDK và Kotlin | 05–06 |
| `:core:auth` | Android library, Hilt, Keystore | Kho phiên, restore/refresh, Auth adapter. Public session observer/hợp đồng auth, credential internal. | Network, domain nếu cần | 06 khi có Auth |
| `:core:database` | Android library, Room/KSP | DB, schema snapshots, migrations. DAO/row types trong dependency graph của data, implementation internal. | Room, Kotlin | Tập cache đầu tiên |
| `:core:datastore` | Android library, Preferences DataStore | Public flow/adapter settings có kiểu, key internal. | AndroidX/Kotlin | Khi có local settings |
| `:core:navigation` | Android library, Navigation/serialization | Route type, ID, callback và parser deep link dùng chung. | Navigation/serialization | Khi app host có hợp đồng cần tách |
| `:core:notifications` | Android library, FCM, Hilt | Channel, token coordinator, handler. Public contract đồng bộ và nội dung event dạng ID. | Auth, domain, Firebase, WorkManager khi cần | 07 khi có push |
| `:core:testing` | Kotlin/JVM, coroutine-test | Dispatcher rule, fixture/fake chia sẻ qua test configuration. Android helper ở `androidTest` của module dùng. | Domain và công cụ test | Khi đã dùng lại |
| `:domain` | Kotlin/JVM | Model, lỗi, contract, use case. Public contract cho feature/data, rule chi tiết internal. | Kotlin và coroutines theo nhu cầu | Lát cắt đầu có contract |
| `:data` | Android library, Hilt, Kotlin | Repository và mapper. Public bindings cần thiết, implementation/DTO internal. | Domain, network, auth, database, datastore | Theo lát cắt |
| `:feature:auth` | Android library, Compose/MVVM | Public route và entry point graph. Screen/VM internal khi có thể. | Domain, design system, navigation, auth khi cần | Lát cắt Auth |
| `:feature:marketplace` | Android library, Compose/MVVM | Nhóm tìm kiếm và chi tiết tin. Public graph/route/callbacks. | Domain, design system, navigation | Lát cắt marketplace |
| `:feature:property` | Android library, Compose/MVVM | Nhóm quản lý nhà/phòng và tin. Public graph/route/callbacks. | Domain, design system, navigation | Lát cắt property |
| `:feature:tenancy` | Android library, Compose/MVVM | Nhóm yêu cầu thuê và quản lý thuê. Public graph/route/callbacks. | Domain, design system, navigation | Lát cắt tenancy |
| `build-logic` | Included build, Kotlin DSL | Convention cho compile/Compose/test. Public plugin IDs. | Gradle/AGP APIs, plugin đã pin | Khi giảm lặp cấu hình |

Mỗi dòng là allowlist dependency module nội bộ. Các cạnh còn lại bị cấm. Feature không truy cập DTO, DAO, data implementation hay SDK. Core không tham chiếu app hoặc feature. App lắp ghép graph. Dùng `implementation` mặc định, `api` khi kiểu thực sự nằm trong public signature.

Application ID chính và namespace app đã chốt là `vn.rentora.app`. Variant debug tạo `vn.rentora.app.debug` và giữ nguyên namespace. Namespace thư viện theo `vn.rentora.core.network` hoặc `vn.rentora.feature.marketplace`. Package nhóm theo capability và trách nhiệm. File Kotlin PascalCase theo khai báo chính, resource dùng snake_case có tiền tố nhóm. Tiếng Việt dùng `res/values/` làm mặc định.

## 7. Module Dependency Graph

```mermaid
flowchart TD
    A[":app"] --> F[":feature:*"]
    A --> D[":data"]
    A --> DS[":core:designsystem"]
    A --> N[":core:network"]
    A -.-> NT[":core:notifications"]
    A -.-> NV[":core:navigation"]
    A -.-> AU[":core:auth"]
    F --> O[":domain"]
    F --> DS
    F -.-> NV
    F -.->|"Riêng feature auth, nếu cần"| AU
    D --> O
    D --> N
    D -.-> DB[":core:database"]
    D -.-> P[":core:datastore"]
    D -.-> AU
    AU --> N
    AU -.-> O
    NT --> O
    NT --> AU
    T[":core:testing"] -.-> O
```

Cạnh liền có hiệu lực khi hai module tương ứng tồn tại, cạnh đứt bật theo nhu cầu. App có thể phụ thuộc domain và core khác trực tiếp để wiring theo allowlist mục 6. Gradle fail khi graph build hình thành cycle. CI kiểm tra cạnh project dependency so với allowlist khi graph lớn hơn. Review thay đổi settings, catalog và dependency scope. Giải cycle bằng contract có chủ sở hữu trong domain hoặc lắp ghép tại app host. Module mới cần API hoặc ranh giới build/quyền có giá trị và code + test đi cùng.

## 8. Technology Stack

Phiên bản bên dưới là baseline ổn định theo tài liệu hoặc tag của nhà cung cấp. Các công nghệ ghi **ứng viên** nằm ngoài classpath khởi tạo và chỉ được đưa vào catalog sau khi vượt kiểm tra ở mục 9. Chi phí thư viện bên dưới là chi phí sử dụng SDK/tool, chưa tính dịch vụ đám mây, băng thông, runner và thời gian bảo trì. Đo tải bằng APK Analyzer, kích thước download Play, cold start và kích thước cache ở bản release. Tác động trong bảng là dự kiến.

| Build system | Phiên bản và mục đích | Tương thích, lợi ích, hạn chế và tác động | Khi dùng và nguồn |
| --- | --- | --- | --- |
| JDK | 17 LTS, Gradle daemon và JVM toolchain/target 17 | AGP 9.2 yêu cầu JDK 17 trở lên. Chuẩn 17 giảm lệch máy và CI. Dùng patch bảo mật đang được hỗ trợ. Miễn phí với OpenJDK, không đóng gói JDK. | 01. [AGP](https://developer.android.com/build/releases/agp-9-2-0-release-notes) · [Gradle Java](https://docs.gradle.org/9.9.3/userguide/compatibility.html) |
| AGP / R8 / Android Lint | AGP 9.2.1, R8/D8 và Android Lint đi kèm | Cùng nhánh AGP của SDK Supabase đã chọn. Built-in Kotlin, Variant API mới. Lint và R8 tốn thời gian build, shrink giúp giảm AAB, mapping cần lưu. | 03. [AGP 9.2](https://developer.android.com/build/releases/agp-9-2-0-release-notes) · [Kotlin class files và R8](https://developer.android.com/build/kotlin-support) |
| Gradle Wrapper | 9.9.3 | Bản vá bảo mật đã kiểm qua build Rentora. AGP 9.2 công bố Gradle tối thiểu và mặc định 9.4.1. KGP 2.4.21 công bố hỗ trợ đầy đủ đến Gradle 9.7.0. Bản 9.9.3 là ngoại lệ đã kiểm trên project. Wrapper pin SHA-256. | 03. [Gradle 9.9.3](https://github.com/gradle/gradle/releases/tag/v9.9.3) · [Wrapper](https://docs.gradle.org/9.9.3/userguide/gradle_wrapper.html) |
| Kotlin / Kotlin DSL | 2.4.21 cho compiler và plugins Compose/Serialization khi dùng. Kotlin DSL đi theo Wrapper | KGP nằm trong dải AGP/Gradle của JetBrains. Android dùng built-in Kotlin, module JVM thuần dùng Kotlin JVM. Kiểu an toàn và compiler plugins có chi phí build. Tránh kéo nhiều kotlin-stdlib version. | 03. [Ma trận KGP](https://kotlinlang.org/docs/gradle-configure-project.html) · [Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin) |
| SDK Android | Platform 37.0 revision 2, Build Tools 36.0.0, `compileSdk 37`, `targetSdk 36`, `minSdk 26` | Build với SDK 36 dừng ở AAR metadata của Lifecycle Compose 2.11.0 và OkHttp Android 5.5.0. Cài thêm Platform SDK 37.0, giữ target hành vi 36 và min 26. | Đã áp dụng. [Android 17 SDK](https://developer.android.com/about/versions/17/setup-sdk) · [AGP 9.2](https://developer.android.com/build/releases/agp-9-2-0-release-notes) · [Supabase min API](https://supabase.com/docs/reference/kotlin/installing) |
| Catalog và conventions | `libs.versions.toml`, Gradle 9.9.3, Kotlin DSL included build khi cần | Catalog tập trung aliases và version, BOM đồng bộ từng họ thư viện. Catalog tự nó không khóa mọi transitive dependency. Convention giảm lặp, tăng bề mặt logic build. | Catalog 03, conventions khi lặp. [Version catalogs](https://docs.gradle.org/9.9.3/userguide/version_catalogs.html) · [Convention plugins](https://docs.gradle.org/9.9.3/userguide/sharing_build_logic_between_subprojects.html) |
| KSP | KSP2 2.3.10 cho Hilt và Room khi bật compiler | Release ghi sửa tương thích Kotlin 2.4 và built-in Kotlin AGP 9. Code generation ảnh hưởng CI, processor chỉ thuộc compile classpath. Cặp processor cần smoke test. | 04–05 rồi Room theo feature. [KSP 2.3.10](https://github.com/google/ksp/releases/tag/2.3.10) · [Hilt KSP](https://dagger.dev/dev-guide/ksp.html) |

| Android và dữ liệu | Phiên bản, mục đích | Lợi ích, giới hạn và tác động | Khi dùng và nguồn |
| --- | --- | --- | --- |
| Compose BOM / Material 3 | BOM 2026.04.01 và Material 3 theo BOM | BOM đã resolve Compose 1.11.0 và Material 3 1.4.0 cho SDK 37.0. Compose 1.12 yêu cầu compileSdk 37 và AGP 9.1.2 trở lên. Đo recomposition và startup trên thiết bị. | 03–04. [Compose tháng 4](https://developer.android.com/blog/posts/whats-new-in-the-jetpack-compose-april-26-release) · [Ngưỡng compile SDK của Compose 1.12](https://developer.android.com/blog/posts/what-s-new-in-the-jetpack-compose-august-26-release) · [BOM mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping) |
| Lifecycle / ViewModel | 2.11.0, `lifecycle-runtime-compose`, `viewmodel-compose` và SavedState khi dùng | Khớp dòng Lifecycle ở tag SDK. Thu theo vòng đời, phục hồi bằng ID. Giới hạn collector và tránh giữ Activity. | 04–05. [Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) |
| Navigation Compose | 2.9.7 | Stable đã dùng cho hai route nội bộ. Bổ sung typed routes, plugin serialization và app links theo nhu cầu nghiệp vụ. | Đã dùng. [Navigation](https://developer.android.com/jetpack/androidx/releases/navigation) |
| Coroutines / Flow / StateFlow | 1.11.0, bản contract Kotlin theo tag Supabase. `coroutines-test` cùng version | Structured concurrency, cancellation và virtual time. Chi phí collector/dispatcher tăng theo fan-out. Flow/StateFlow thuộc coroutines. | 05, test 09. [Coroutines](https://github.com/Kotlin/kotlinx.coroutines/releases) · [Catalog SDK](https://raw.githubusercontent.com/supabase/supabase-kt/3.9.0/gradle/libs.versions.toml) |
| Hilt | Dagger Hilt 2.61, cùng version plugin/runtime/compiler | DI compile time và scopes. Hilt plugin từ dòng 2.59.2 yêu cầu AGP 9. Sinh code ảnh hưởng build, tránh scope khi không cần. Xác nhận KSP và graph minified. Nếu cần `hiltViewModel`, dùng AndroidX Hilt 1.3.0 sau kiểm tra graph. | 04–05. [Dagger](https://github.com/google/dagger/releases) · [AndroidX Hilt](https://developer.android.com/jetpack/androidx/releases/hilt) |
| Kotlinx Serialization | Compiler plugin 2.4.21 và JSON runtime 1.11.0 | Tách version plugin/runtime. Khớp tag SDK. Generated adapter, quản trị field name, defaults, lỗi schema và minified build. | 05–06. [Serialization](https://github.com/Kotlin/kotlinx.serialization/releases) · [Catalog SDK](https://raw.githubusercontent.com/supabase/supabase-kt/3.9.0/gradle/libs.versions.toml) |
| Supabase Kotlin | BOM 3.9.0, Auth và PostgREST trước | SDK Kotlin do cộng đồng duy trì trong repo Supabase. Tag khớp Kotlin, AGP, Ktor và có thay đổi giảm lộ credential qua log. Chỉ thêm Storage, Realtime, Functions khi có use case. SDK có chi phí phụ thuộc, WebSocket và dữ liệu về sau. | 05–06. [Release/tag](https://github.com/supabase/supabase-kt/releases/tag/3.9.0) · [Cài đặt](https://supabase.com/docs/reference/kotlin/installing) |
| Ktor Client | 3.6.0, một engine OkHttp hỗ trợ WebSocket | Cùng version mà tag SDK khai báo. Dùng connection pool, timeout, retries có chính sách. Ktor 3.6.0 là pin ban đầu theo upstream SDK, rà security advisory và test cả cụm khi đổi patch. | 05–06. [Ktor engines](https://ktor.io/docs/client-engines.html) · [Ktor releases](https://github.com/ktorio/ktor/releases) |
| Room | 2.8.5, KSP compiler/Room plugin cùng bản | Ứng viên stable, dòng 2.8 yêu cầu minSdk 23. Cache có query và migration test, tốn lưu trữ/IO và cần giới hạn kích thước. | Feature cần cache. [Room](https://developer.android.com/jetpack/androidx/releases/room) |
| Preferences DataStore | 1.2.1 cho preferences nhỏ | Ứng viên stable, ghi nhất quán bất đồng bộ. Một instance mỗi file, chỉ settings, tránh token hoặc tập dữ liệu quan hệ. | Khi có settings. [DataStore](https://developer.android.com/jetpack/androidx/releases/datastore) |
| Paging 3 | 3.4.2, ứng viên `paging-compose` và `room-paging` khi có cache phân trang | Giảm RAM và kết quả mỗi lượt. RemoteMediator chỉ khi thực sự phối hợp DB và remote key. Chi phí complexity, test mất mạng và refresh. | Khi danh sách đủ lớn. [Paging](https://developer.android.com/jetpack/androidx/releases/paging?authuser=513) |
| Coil | 3.3.0, ứng viên Coil Compose và transport OkHttp | Downsample và giới hạn cache ảnh, tái sử dụng họ transport hiện có. Tránh disk cache mặc định cho ảnh riêng tư và URL ký. Decode ảnh lớn làm tăng RAM. | Feature có ảnh. [Coil releases](https://github.com/coil-kt/coil/releases) |
| WorkManager | 2.11.1, ứng viên công việc bền sau process death | Dùng constraints, unique work và backoff. Tốn pin/khởi tạo nếu dùng sai. Dùng tác vụ sync token hoặc công việc đã có idempotency. | Khi tác vụ cần retry bền. [WorkManager](https://developer.android.com/jetpack/androidx/releases/work) |

| Firebase và bổ sung | Phiên bản và chọn lựa | Chi phí, giới hạn và tác động | Khi dùng và nguồn |
| --- | --- | --- | --- |
| Firebase BOM | 35.2.0 | Đồng bộ SDK đã chọn. Dùng module chính, tránh artifact `-ktx` riêng. Tải đến từ SDK được khai báo thay vì BOM. | 07. [Firebase release notes](https://firebase.google.com/support/release-notes/android) |
| Google Services plugin | 4.6.0 | Build-time mapping application ID tới cấu hình Firebase. Kiểm OTA package và variant. Không chuyển quyền gửi push sang app. | 07. [Firebase Android setup](https://firebase.google.com/docs/android/setup) |
| FCM | BOM 35.2.0 ánh xạ 26.0.2 | Dịch vụ no-cost, ràng buộc quota, Android GMS và permission. Giới hạn payload và lifecycle. Kiểm foreground/background. | 07. [FCM cho Android](https://firebase.google.com/docs/cloud-messaging/android/client) · [Release notes](https://firebase.google.com/support/release-notes/android) |
| Crashlytics | SDK theo BOM, plugin 3.0.8 | No-cost mobile, thêm runtime và upload mapping. Dữ liệu crash giới hạn và consent theo chính sách phát hành. | 07. [Crashlytics Android](https://firebase.google.com/docs/crashlytics/android/get-started) |
| Performance Monitoring | SDK theo BOM, plugin 2.0.2 nếu cần | No-cost SDK, instrumentation tăng build/runtime và lượng telemetry. Chỉ bật khi có chỉ số cần quan sát thực tế. | Sau khi thiết lập đường cơ sở hiệu năng. [Performance Android](https://firebase.google.com/docs/perf-mon/get-started-android) |
| Maps/định vị | Ứng viên Maps SDK Android 20.0.0 và Play Services Location 21.4.0 | PostGIS cho tìm theo bán kính ở server. Maps có SDK/network/runtime và cần billing. Dùng vị trí gần đúng khi foreground và cung cấp tìm theo địa bàn khi GMS/quyền không sẵn. | Feature bản đồ. [Maps release](https://developers.google.com/maps/documentation/android-sdk/release-notes) · [Location](https://developers.google.com/android/guides/setup) |
| Geocoding | Android `Geocoder` theo OS chỉ cho gợi ý best-effort, hoặc một API server khi cần kết quả ổn định | OS có thể thiếu backend. Có bước cho người dùng xác nhận kết quả. API Geocoding trả phí theo SKU, xét điều khoản lưu trữ, bias Việt Nam và key server. Provider còn mở. | Khi địa chỉ cần tọa độ. [Android Geocoder](https://developer.android.com/reference/android/location/Geocoder) · [Google Maps pricing](https://developers.google.com/maps/billing-and-pricing/pricing) |
| Logging | Android Log sau adapter nhỏ, log có cấu trúc ở server | API tích hợp theo OS. Debug thuận tiện, release ghi mã lỗi/khung thời gian/correlation ID. Bỏ body logs và redact đầu vào. Chi phí lưu logs/tìm kiếm ở server. | 05. [Android log disclosure](https://developer.android.com/privacy-and-security/risks/log-info-disclosure) |
| Biểu đồ | Compose Canvas và semantics nếu cần biểu đồ đơn giản. Thư viện thứ ba quyết định theo yêu cầu khi có | Đọc được qua TalkBack bằng tóm tắt dữ liệu. Cache phép đo khi cần, benchmark trên thiết bị tầm trung. Chi phí SDK ban đầu bằng 0. | Feature doanh thu. [Compose drawing](https://developer.android.com/develop/ui/compose/graphics/draw/overview) |
| Image Picker | Android Photo Picker qua Activity Result stable, Activity 1.12.4 là ứng viên cho API 36 | Không cần xin quyền đọc toàn bộ ảnh. Fallback theo contract của hệ thống. Đọc MIME/size và cân nhắc metadata, quyền URI lâu dài khi upload trì hoãn. | Feature upload. [Photo Picker](https://developer.android.com/training/data-storage/shared/photopicker) · [Activity](https://developer.android.com/jetpack/androidx/releases/activity) |
| Permissions | Activity Result APIs/AndroidX theo Android 26–36 | Quyền theo ngữ cảnh, hỗ trợ từ chối. Android 13+ hỏi quyền thông báo, không xin background location cho baseline. Không thêm thư viện quyền. | Theo feature. [Runtime permissions](https://developer.android.com/training/permissions/requesting) |

| Testing và chất lượng | Phiên bản / mục đích | Lợi ích, hạn chế và tác động | Khi dùng và nguồn |
| --- | --- | --- | --- |
| JUnit / Compose UI | JUnit 4.13.2, AndroidX Test runner 1.7.0 và ext-junit 1.3.0, `ui-test-junit4` theo Compose BOM | Một runner cho framework Android hiện tại. Instrumentation tốn emulator/CI. Dependencies chỉ ở test. | 09. [JUnit](https://github.com/junit-team/junit4/releases/tag/r4.13.2) · [AndroidX Test](https://developer.android.com/jetpack/androidx/releases/test) · [Compose tests](https://developer.android.com/develop/ui/compose/testing) |
| Turbine / Coroutine Testing | Turbine 1.2.1 và `kotlinx-coroutines-test 1.11.0` | Virtual time, test Flow có thứ tự. Ưu tiên fakes và scheduler chung. Test-only. | 09. [Turbine](https://github.com/cashapp/turbine/releases/tag/1.2.1) · [Coroutines](https://github.com/Kotlin/kotlinx.coroutines/releases) |
| MockK | Ứng viên 1.14.9, JVM test-only | Chỉ xem xét khi fake khó hơn việc quan sát tương tác. Proxy/bytecode instrument làm test phụ thuộc runtime và tăng chi phí bảo trì. | Khi có test cần native collaboration. [MockK releases](https://github.com/mockk/mockk/releases) |
| Integration / DB testing | Supabase CLI 3.5.0 stable đề xuất, local stack Docker, pgTAP theo extension thực tế, Deno test theo Edge runtime | Kiểm RLS/RPC/Edge trên stack thật. Tiêu thụ RAM/CPU/runner, dùng seed tổng hợp, test staging riêng cho feature managed. Pin CLI và xác minh Postgres major khi provisioning. | 06–09. [CLI 3.5.0](https://github.com/supabase/cli/releases/tag/v3.5.0) · [Database tests](https://supabase.com/docs/guides/local-development/testing/overview) |
| ktlint / Detekt | ktlint CLI 1.8.0 là ứng viên, kiểm grammar Kotlin 2.4 trước khi bật. Detekt stable 1.23.8 đã đối chiếu, chưa chọn tích hợp | ktlint định dạng và style độc lập khỏi classpath build. Ma trận Detekt stable 1.23.8 dùng KGP 2.0.21 và AGP 8.8.1. Chờ toolchain stable tương thích, dùng Android Lint và review cho baseline. Tăng thời gian CI, không vào APK. | ktlint khi kiểm lint smoke qua, Detekt sau. [ktlint](https://github.com/ktlint/ktlint/releases/tag/1.8.0) · [Detekt compatibility](https://detekt.dev/docs/introduction/compatibility/) |
| GitHub Actions | Hosted Linux, tham chiếu stable checkout v6, setup-java v5 và upload-artifact v4, pin full commit SHA sau xác minh | Linux cho PR, Windows kiểm Gradle/ADB ở máy dev. Runner có quota tính tiền, artifact có retention. Kiểm runtime của Actions theo tag/runner, không vào APK. | 10. [Checkout](https://github.com/actions/checkout/releases) · [Setup Java](https://github.com/actions/setup-java/releases) · [Artifacts](https://github.com/actions/upload-artifact/releases) · [Billing](https://docs.github.com/en/billing/reference/product-usage-included) |

## 9. Version Compatibility Matrix

| Cặp / cụm | Kết luận từ nguồn chính thức | Điều kiện nghiệm thu sau khi duyệt |
| --- | --- | --- |
| Studio ↔ AGP 9.2.1 | Panda 4 2025.3.4 và Quail 1 2026.1.1 hỗ trợ AGP 9.2. Máy có build AI-253.30387.90.2532.14935130 thuộc nhánh Panda 2 theo mã build. Dải Panda 2 dừng ở AGP 9.1. Lần này đã build bằng CLI. | IDE Sync đang BLOCKED trên Panda 2. Dùng Panda 4 hoặc stable tương thích, chẳng hạn Rabbit 2 2026.2.2 Patch 3. [Studio matrix](https://developer.android.com/studio/releases/index#android_gradle_plugin_and_android_studio_compatibility) |
| AGP 9.2.1 ↔ Gradle 9.9.3 ↔ JDK 17 ↔ Build Tools 36.0.0 | Gradle 9.9.3 và Zulu 17.0.21.1 đã build thật với SDK 37.0. AGP 9.2 hỗ trợ API 37.0. | Kiểm Wrapper và daemon JDK trên Windows/CI, build debug và minified release. [AGP 9.2](https://developer.android.com/build/releases/agp-9-2-0-release-notes) |
| KGP 2.4.21 ↔ AGP ↔ R8 | JetBrains liệt kê Gradle đến 9.7.0 và AGP đến 9.3.1 cho dòng 2.4.20–21. Kotlin 2.4 class files yêu cầu R8 ít nhất 9.1.29. Root khai báo Compose Compiler plugin 2.4.21. AGP built-in Kotlin tự đồng bộ KGP theo cơ chế Android công bố. | Kiểm resolved KGP và R8 đi kèm AGP. Compiler plugins cùng Kotlin, build signed/minified, kiểm metadata hoặc consumer rules nếu lỗi. [KGP](https://kotlinlang.org/docs/gradle-configure-project.html) · [D8/R8](https://developer.android.com/build/kotlin-support) · [Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin) |
| Kotlin ↔ Compose BOM ↔ Material 3 | Plugin Compose Compiler cùng Kotlin 2.4.21, BOM quản lý library. BOM 2026.04.01 dùng Compose 1.11.0. Lifecycle Compose và OkHttp quyết định ngưỡng compileSdk 37 trong graph này. | Kiểm resolved BOM, `checkDebugAarMetadata` và test Compose. [Compose compiler setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler) |
| KSP2 2.3.10 ↔ Hilt 2.61 ↔ Room 2.8.5 | KSP 2.3.10 công bố hỗ trợ các fix Kotlin 2.4 và built-in Kotlin. Hilt và Room hỗ trợ KSP. Tổ hợp ba processor/toolchain cần kiểm chứng tích hợp. | Biên dịch graph Hilt và khi bật Room biên dịch DAO/migration fixture. Tất cả type do DI xử lý sinh qua KSP. Nếu lỗi, xác định đúng cặp trước khi đổi pin. |
| Supabase 3.9.0 ↔ Ktor 3.6.0 ↔ kotlinx | Tag chính thức khai báo Kotlin 2.4.21, AGP 9.2.1, Ktor 3.6.0, coroutines và serialization 1.11.0. | Dependency insight một version mỗi họ. Smoke restore/refresh Auth, Data API, WebSocket nếu bật. Xác nhận tương thích với stack Supabase local/hosted thực tế. [SDK catalog](https://raw.githubusercontent.com/supabase/supabase-kt/3.9.0/gradle/libs.versions.toml) |
| Firebase 35.2.0 ↔ Plugins ↔ build variants | BOM/SDK và plugin stable công bố riêng. Application ID phải khớp Android app đã đăng ký ở Firebase. | Chạy Google Services cho từng variant, kiểm AAR metadata, FCM và Crashlytics release mapping. Bật Performance sau phép thử build riêng. [Firebase release notes](https://firebase.google.com/support/release-notes/android) |
| `minSdk 26` ↔ libs ↔ target 36 | Ngưỡng thiết kế theo Supabase SDK và Play. Artifact của mỗi feature phải phù hợp ngưỡng API 26. | Kiểm merged manifest/AAR metadata và chạy smoke ở API 26, 33 và 36. Khi thư viện đòi compileSdk lớn hơn, xem xét bản stable phù hợp hoặc nâng compileSdk riêng sau duyệt. |

Gradle đã resolve baseline và build codegen Hilt/KSP với compileSdk 37. Compose BOM 2026.04.01 resolve Compose 1.11.0 và Material 3 1.4.0. Ktor 3.6.0 resolve OkHttp Android 5.5.0. Firebase BOM 35.2.0 resolve Messaging 26.0.2 và Crashlytics 21.1.0. Các dependency ghi **ứng viên** chưa được thêm vào classpath. Kết quả Android, Auth và Firebase ở mục 22.

## 10. Supabase Foundation

### 10.1 Môi trường, schema và vận hành

Đã cài Supabase CLI 3.5.0 vào `.rentora-local/cli` và khởi động Docker Linux engine 29.8.2. `supabase/config.jsonc` phục vụ PostgreSQL 17, PostgREST, Auth, Kong và Mailpit, giới hạn schema Data API và yêu cầu grants tường minh cho bảng mới. Kiểm thử local dùng PostgreSQL 17.12, email confirmation và secure password change. Bộ fixture Hosted Development đã xác minh các cơ chế quyền và dịch vụ ở mục 22.4. Khi triển khai schema nghiệp vụ, đối chiếu cấu hình expose schema và grants cho từng contract `api`.

- **Provisioning.** Dùng Supabase local qua Docker và CLI 3.5.0 đã pin. Tạo một hosted development Free khi cần test trên thiết bị thật, email hoặc Realtime managed. Production tách project, credential, dữ liệu và quy trình triển khai trước khi có người dùng thật. Chọn Singapore `ap-southeast-1` sau khi duyệt xử lý dữ liệu xuyên biên giới và đo RTT p50/p95 từ nhà mạng Việt Nam. Chuyển region cần kế hoạch di chuyển project/dữ liệu.
- **PostgreSQL.** Lấy major và extensions thực tế từ hosted project khi tạo, giữ local/CI cùng major và kiểm drift. PostgreSQL 17 là baseline ứng viên nếu Dashboard/provisioning cung cấp. PostGIS chỉ enable khi có truy vấn tọa độ, dùng Geo/GiST và kiểm query plan. pgTAP cho local test. Cron, pg_net, Vault hay Queues chỉ bật khi có luồng nền cụ thể, cùng cấu hình có thể tái lập.
- **Git và migrations.** `supabase/config.jsonc` giữ cấu hình local. Khi có nghiệp vụ, thêm `migrations/` với SQL forward-only có timestamp, `seed.sql` với dữ liệu kiểm thử tổng hợp, `tests/database/` cho pgTAP, `functions/<name>/` cho Edge và test. Config managed ngoài Git có checklist vận hành, secrets giữ ở Vault/CI/Edge theo mục đích.
- **Schema.** Chỉ expose schema cần dùng qua Data API. Dùng schema `private` cho outbox, nội bộ và helper privileged. Quyền schema/table/sequence/function cấp tường minh cho `anon` và `authenticated`. Kiểm tra default privileges của project. Migration tạo bảng exposed, grants, RLS và policy trong cùng thay đổi. Views cần kiểm tra `security_invoker` và projection. Policy dùng cột quyết định quyền có index.
- **Auth và phiên.** Supabase Auth tạo ID trung tâm. Bật email verification nếu dùng email/password. Local dùng mail catcher của stack. Public beta có SMTP riêng và cấu hình sender, reset, redirect allowlist. Làm rõ chính sách logout scope, revoke, expiry, SMTP/rate limits và xóa tài khoản. Android refresh qua một SDK client/session manager. Quyền server xử lý theo JWT và dữ liệu membership.
- **Storage.** Bucket private theo mức truy cập. Policy trên `storage.objects` kiểm tra bucket, chủ thể, đối tượng và hành động SELECT/INSERT/UPDATE/DELETE. Validate size/MIME theo bucket và kiểm nội dung phù hợp khi publish. Tên/id do server hoặc app sinh ổn định, tránh thông tin cá nhân. Signed URL ngắn cho lượt xem riêng tư. Luồng upload nhiều bước dùng trạng thái pending và dọn đối tượng mồ côi có giới hạn.
- **Realtime.** Ưu tiên private Broadcast phát từ DB đã commit, policy quyền join theo user/tenant. Payload chứa metadata để yêu cầu refresh. Postgres Changes là tùy chọn cho demo nhỏ với publication hẹp và kiểm tra RLS/scale riêng. Reauthorize khi đổi token hoặc quyền, refetch để bù event mất.
- **Cron/webhooks.** Cron phù hợp batch retry push và dọn dữ liệu có chính sách. Webhook chỉ bật nếu cần thời gian phản hồi ngắn, xác thực nguồn và timeout, idempotency theo event ID. Cron quét lại sự kiện khi webhook lỗi. Tránh giữ transaction DB trong khi gọi HTTP. Worker đặt batch size, lease, checkpoint và retry.
- **Backup/observability.** Free cần logical dump bảo mật và lưu ngoài project theo lịch. Pro có daily backup 7 ngày. Sao lưu Storage objects và cấu hình cần thiết riêng, tránh PII thật trong môi trường restore thử nghiệm. Theo dõi DB CPU, disk, p95 query latency, 401/429/5xx, egress, realtime connections, outbox age và SMTP. Test restore DB, objects và auth/config cần khôi phục. RPO/RTO chốt trước beta.

### 10.2 Chọn interface backend

| Interface | Dùng khi | Chốt an toàn và nhất quán |
| --- | --- | --- |
| Data API | Query/paginate và CRUD một tài nguyên có policy rõ | Query có projection, limit, sort ổn định. RLS + grants kiểm quyền từng thao tác, `WITH CHECK` giữ owner/tenant và trạng thái hợp lệ. Constraints, unique/FK và validation kiểu chạy trên DB. |
| Database Functions / RPC | Chuyển trạng thái có điều kiện, nhiều lần ghi, SQL/PostGIS/aggregation | Invoker mặc định. Transaction DB gồm kiểm quyền, cập nhật có điều kiện và ghi outbox. Dùng constraint/lock hoặc version check cho cạnh tranh. Definer chỉ khi cần quyền thêm, schema-qualified names, search path cố định, revoke EXECUTE mặc định và grant cụ thể. |
| Edge Functions | Tích hợp ngoài, FCM, webhook, privileged workflows, kiểm rate/anti-abuse | User endpoint xác minh JWT và cấp client theo user để RLS chạy. Scheduled endpoint theo cơ chế secret server-to-server được tài liệu hỗ trợ, kiểm tra danh tính caller trong handler. Endpoint public thực sự cần allowlist logic, rate limit, schema validation. Secret elevated không reuse cho endpoint người dùng. |
| Database transaction | Có nhiều ghi hỏng một phần sẽ phá invariant, hoặc cần thay đổi và sự kiện cùng commit | Duy trì một transaction ở PostgreSQL. Với side effect ngoài, lưu ý định đã commit, gọi sau commit, retry có idempotency và cơ chế bù hoặc reconciliation khi có lỗi. |

### 10.3 Giới hạn ảnh hưởng thiết kế

Free công bố 2 active projects và tạm dừng project sau một tuần không hoạt động. Một project Free cho phép DB 500 MB, Storage 1 GB, file upload tối đa 50 MB, Auth 50.000 MAU, 5 GB egress và 5 GB cached egress là hai hạng mục được báo riêng. Realtime gồm 200 peak connections và 2 triệu message/tháng. Edge gồm 500.000 invocation/tháng. Runtime Edge công bố 256 MB bộ nhớ, 2 giây CPU và wall clock Free 150 giây, gói trả phí 400 giây. Mục 20 có dự toán, ngưỡng cảnh báo và phương án nâng cấp. Kiểm quota theo tổ chức, compute/region và Dashboard khi tạo, vì đơn vị billing khác nhau giữa các hạng mục.

[Supabase CLI](https://supabase.com/docs/guides/local-development/cli/getting-started) · [Regions](https://supabase.com/docs/guides/platform/regions) · [Local workflow](https://supabase.com/docs/guides/local-development/cli-workflows) · [RLS](https://supabase.com/docs/guides/database/postgres/row-level-security) · [Storage access](https://supabase.com/docs/guides/storage/security/access-control) · [Edge auth](https://supabase.com/docs/guides/functions/auth) · [Edge limits](https://supabase.com/docs/guides/functions/limits) · [Pricing](https://supabase.com/pricing)

## 11. Firebase Foundation

Ở setup hiện tại, `:app` khai báo Firebase BOM, Google Services, Messaging và Crashlytics theo variant. Chưa có JSON thực nên app hiển thị chưa cấu hình. Plugin chấp nhận trường hợp thiếu file có chủ đích và kiểm package nếu file tồn tại. FCM auto-init và Crashlytics collection tắt mặc định. Dispatcher, outbox và quản lý registration bên dưới thuộc thiết kế về sau.

### 11.1 Integration Diagram

```mermaid
flowchart LR
    Device["Android + FCM SDK"] -->|"Token đổi hoặc đăng nhập"| EdgeReg["Supabase API / RPC đăng ký"]
    EdgeReg -->|"User từ phiên, đăng ký theo installation"| Pg["PostgreSQL"]
    Pg -->|"Outbox và token tương ứng"| EdgeSend["Supabase Edge dispatcher"]
    Vault["Edge secrets và IAM Google"] -->|"Credential gửi server-side"| EdgeSend
    EdgeSend -->|"HTTP v1 + OAuth 2.0"| FCM["Firebase Cloud Messaging"]
    FCM --> Device
    Device -->|"Crash telemetry tối thiểu"| Crash["Firebase Crashlytics"]
```

### 11.2 Notification Sequence Diagram

```mermaid
sequenceDiagram
    participant A as Android
    participant S as Supabase API/RPC
    participant D as PostgreSQL
    participant E as Edge dispatcher
    participant F as FCM HTTP v1
    A->>S: Upsert installation qua phiên Supabase
    S->>D: Gắn registration với auth.uid()
    S->>D: Commit thay đổi và outbox trong một transaction
    E->>D: Claim batch theo lease và đọc token còn hiệu lực
    E->>F: Gửi event ID và ID đích với OAuth access token
    F-->>E: Kết quả chấp nhận hoặc lỗi
    alt Chấp nhận
        E->>D: Đánh dấu đã chấp nhận gửi
        F-->>A: Push best-effort
        A->>S: Mở route và tải lại đích theo quyền hiện tại
    else Lỗi tạm thời hoặc quota
        E->>D: Dời lần gửi theo Retry-After và backoff
    else Token hết hiệu lực
        E->>D: Vô hiệu đúng registration và token đã gửi
    end
```

- **Project và app registration.** Development dùng Firebase project Spark riêng khi Phase 07 cần test tích hợp. Production có Firebase project tách riêng trước release. Đăng ký application ID đúng theo build variant và đặt `google-services.json` theo mục 16. Dùng Firebase BOM và chỉ thêm Messaging/Crashlytics ở baseline. GMS emulator hoặc thiết bị có Google Play services dùng để thử FCM.
- **Quản lý registration.** Khi sign-in và foreground có giới hạn, đọc registration hiện tại. `onNewToken` đánh dấu đồng bộ pending và gửi khi có Supabase session. Upsert theo installation và môi trường, owner lấy từ JWT. Tạo uniqueness trên token trong cùng môi trường, cập nhật claim khi đổi tài khoản, ghi last seen và chống race token cũ ghi đè token mới. Mỗi user có thể có nhiều thiết bị.
- **Đăng xuất và đổi tài khoản.** Thu hồi liên kết thiết bị trước khi hủy phiên khi online. Khi mất mạng, chặn hiển thị thông tin riêng của phiên cũ, xóa notification đã hiện và đánh dấu đồng bộ khi có lại mạng. FCM payload chỉ có loại sự kiện và opaque ID, không chứa dữ liệu nhạy cảm. Rebind có kiểm tra phiên. Định kỳ dọn registration cũ và xử lý `UNREGISTERED`. Khi gặp `INVALID_ARGUMENT`, chỉ vô hiệu token nếu đã xác định payload hợp lệ.
- **Gửi server-side.** Edge dùng service account riêng theo môi trường và IAM giới hạn quyền gửi tới project FCM đích. Credential nằm trong Edge secrets, OAuth access token ngắn hạn được cache trong vòng đời worker. Payload tối thiểu, timeout, jitter, Retry-After và dead-letter/alert. Chấp nhận từ FCM chỉ xác nhận hệ thống nhận yêu cầu gửi. Retry có thể phát trùng. UI dùng event ID ổn định và tra dữ liệu chính thức qua Supabase.
- **Thông báo và deep linking.** Tạo channel Android API 26+ theo mục đích và để người dùng quản lý. Android 13+ xin `POST_NOTIFICATIONS` theo ngữ cảnh. Deep link map qua allowlist loại route/ID, PendingIntent immutable khi phù hợp, yêu cầu đúng phiên khi mở và kiểm tra lại quyền ở server. Hỗ trợ foreground, background, cold start và fallback khi permission bị từ chối.
- **Crashlytics.** Debug collection tắt mặc định. Test crash có chủ đích chỉ ở project dev. Release cấu hình consent/Data Safety, gửi mapping theo đúng version và project, xác minh deobfuscation. Lọc email, số điện thoại, auth token, payload, ID nhạy cảm và thông tin vị trí khỏi custom keys, logs và non-fatal reports. Đánh giá Performance riêng dựa trên chỉ số, quyền riêng tư và overhead.

[Firebase Android setup](https://firebase.google.com/docs/android/setup) · [FCM token management](https://firebase.google.com/docs/cloud-messaging/manage-tokens) · [FCM HTTP v1](https://firebase.google.com/docs/cloud-messaging/send/v1-api) · [Notifications](https://developer.android.com/develop/ui/views/notifications/notification-permission) · [Firebase Privacy](https://firebase.google.com/support/privacy/)

## 12. Data Strategy

| Loại dữ liệu | Quyết định |
| --- | --- |
| Dữ liệu có thể cache | Listing công khai, thumbnail công khai, bộ lọc lookup. Scope theo môi trường, query và account khi giá trị phụ thuộc account. Lưu timestamp, expiry, bộ cursor và thông tin cần render. |
| Dữ liệu chỉ ở local | Theme/language override, tùy chọn UI và trạng thái đã xem theo nhu cầu. DataStore cho settings nhỏ, SavedState cho trạng thái tạm có thể phục hồi. |
| Dữ liệu cần đồng bộ | Dữ liệu cache của chính feed qua invalidation và refresh. Đăng ký FCM qua unique work nếu cần. Xem xét draft local riêng sau khi có yêu cầu và chính sách xóa. |
| Bắt buộc xác minh từ server | Quyền, trạng thái khả dụng cuối cùng, chuyển trạng thái thuê, hóa đơn/thanh toán, admin và private media. Server chặn xung đột và quyết định kết quả mutation. |
| Nhạy cảm | Credential/phiên giữ trong kho phiên riêng. Tránh cache giấy tờ, liên hệ riêng, nội dung hóa đơn và vị trí chính xác. Chọn memory-only hoặc fetch mỗi khi cần sau khi đánh giá quyền. |

- **Đọc và freshness.** Với tập được cache, repository observe Room, refresh nếu thiếu/hết TTL, khi user yêu cầu, hoặc khi foreground/reconnect có invalidation. Response ghi dữ liệu và metadata/cursor trong một transaction, UI đọc lại Room. Cache có TTL đề xuất 5 phút cho search feed, 2 phút cho chi tiết công khai và 24 giờ cho lookup. Đây là giá trị khởi điểm, hiệu chỉnh theo product freshness và egress. Giữ dữ liệu cũ với timestamp và trạng thái offline khi phù hợp, xóa nếu bị thu hồi quyền hoặc vượt thời gian lưu.
- **Phân trang.** Dùng cursor/keyset với thứ tự ổn định và ID phân xử, chẳng hạn updated_at và ID. Cursor gắn bộ lọc/account và được reset khi đổi query. Merge theo ID, scope query, deduplicate. Viết page và remote keys nguyên tử khi dùng Paging RemoteMediator. Refresh generation mới ngăn response đến muộn ghi đè trang mới.
- **Timeout và retry.** Tạm đặt connect 10 giây, request dữ liệu 20 giây, media có timeout riêng theo kích thước. Retry đọc idempotent có giới hạn, backoff tăng dần kèm jitter, tôn trọng Retry-After và lifecycle. 401 có tối đa một lần refresh rồi retry an toàn. Lỗi 403, validation và conflict phản ánh về UI. POST chỉ retry nếu server có idempotency key hợp lệ.
- **Offline và xung đột.** Trạng thái kết nối giúp điều phối. Lỗi request mới quyết định kết quả. Cho xem cache công khai và ghi rõ stale, disable hoặc xác nhận online cho mutation. Khi conflict, truy xuất server version mới và yêu cầu người dùng quyết định lại. Logout/đổi user tăng session generation, hủy in-flight, tách/xóa cache cá nhân và credentials để response phiên cũ không ghi lại.
- **Subscription.** Một client Realtime, chia sẻ kênh theo scope, unsubscribe khi hết consumer hoặc đổi phiên. Gộp bursts, backoff khi reconnect, resync sau reconnect, chống trùng khi nhận cùng sự kiện. Tránh subscribe theo từng dòng trong danh sách và coi event là invalidation, quyền luôn được kiểm tra khi refetch.

[Android data layer](https://developer.android.com/topic/architecture/data-layer) · [Paging với mạng và database](https://developer.android.com/topic/libraries/architecture/paging/v3-network-db) · [Supabase Realtime authorization](https://supabase.com/docs/guides/realtime/authorization)

## 13. Security Baseline

Baseline bám OWASP MASVS về STORAGE, CRYPTO, AUTH, NETWORK, PLATFORM, CODE và PRIVACY. Thiết kế test negative theo tài nguyên và vai trò gồm guest, hai người thuê, hai chủ trọ khác tenant và quản trị. RLS là lớp kiểm tra trong PostgreSQL. Quyền truy cập cấp schema/table/function và chính sách Storage/Realtime vẫn phải được rà riêng.

| Hạng mục | Mặc định kỹ thuật và kiểm chứng |
| --- | --- |
| Authentication / RBAC | Supabase Auth xác định `sub` và session. Người dùng có thể thuộc nhiều scope tùy nghiệp vụ. Membership/owner lấy từ dữ liệu do server quản lý. Claim phân quyền chỉ từ nguồn quản trị. Với thay đổi quyền nhạy cảm, kiểm bảng membership hiện hành để tránh quyền cũ trong JWT. Admin dùng MFA và tái xác thực cho thao tác nguy hiểm. |
| JWT và phiên | SDK điều phối rotation, single-flight refresh và đồng hồ. Edge xác minh chữ ký, issuer, expiry và audience thích hợp theo hướng dẫn hiện hành, dùng JWKS/SDK khi có thể. Không tin JWT đã decode đơn thuần hoặc user ID client gửi. JWT đã cấp có thể còn hợp lệ đến expiry sau logout. Với lệnh nhạy cảm cần revoke tức thì, kiểm server-side trạng thái session/tài khoản và quyền hiện hành. |
| Secure session storage | Nghiên cứu custom session manager của SDK. Access/refresh token lưu trong file app-private loại khỏi backup, mã hóa xác thực AES-GCM bằng khóa Android Keystore, nonce mới mỗi lần ghi. Ghi nguyên tử, đồng bộ refresh và xóa phiên/notification khi sign-out. Key invalidated hoặc dữ liệu không giải mã được yêu cầu sign-in lại. Không ghi token vào Room, preferences thường, crash logs hoặc saved state. |
| Public config và secrets | Client được mang Supabase URL, publishable key, Firebase app config, OAuth client ID public và Maps key riêng nếu đã giới hạn theo package/chứng chỉ/API. Publishable key phải đi cùng grants/RLS đúng. Server giữ Supabase secret/service_role, DB password/connection string, JWT signing keys, SMTP credential, webhook secret, FCM service account và OAuth client secret. Upload keystore và password chỉ ở kho riêng/CI protected. |
| HTTPS / app links | Release chỉ HTTPS/WSS với platform trust. Cleartext/TLS ngoại lệ chỉ trong debug local và host cần thiết. Không trust-all hoặc bỏ hostname verification. App links dùng domain đã kiểm chứng bằng Digital Asset Links và SHA-256 của đúng chứng chỉ Play App Signing. OAuth PKCE, redirect allowlist và validate deep link đầu vào. |
| Validation và rate limit | Client validate để UX rõ. Server kiểm schema, kiểu, kích thước, ownership, giá trị, trạng thái và idempotency. Hạn mức theo user/IP/installation phù hợp từng endpoint. Dùng Auth rate limit và CAPTCHA nếu có lạm dụng, set page size và upload cap. RLS/constraints giới hạn direct API. Edge chỉ áp được rate limit cho luồng thực sự đi qua Edge. |
| Tệp và quyền hệ thống | Private bucket mặc định, URL ký ngắn, upload allowlist, cân nhắc EXIF vị trí và file scan khi cho phép nội dung rủi ro. Android Photo Picker và quyền foreground theo ngữ cảnh. Service/component có `exported` tối thiểu. FCM và redirect intents dùng loại route được phép. |
| Privacy và backup | Kiểm inventory dữ liệu thu thập, retention và người truy cập. Tách dữ liệu dev/production. Không đưa dữ liệu thật vào seed/test. Khai báo backup rules legacy và Android 12+ gồm cloud backup và device transfer. Loại token, DB cá nhân, khóa và URL ký rồi kiểm restore trên thiết bị. Chốt chính sách quyền riêng tư và xử lý dữ liệu xuyên biên giới trước public beta. |
| Logging và monitoring | Release logs structured theo mã lỗi, latency và correlation ID. Hạn chế access và retention. Lọc PII, credentials, body, URL ký, thông tin tài khoản. Crashlytics collection và metadata theo chính sách. Tránh gửi thông tin nhạy cảm ở exception message. |
| Xóa tài khoản và thu hồi phiên | Khi có tạo tài khoản, có luồng yêu cầu xóa trong app và URL web cho Play. Yêu cầu xác minh phù hợp, thu hồi phiên/token theo scope, vô hiệu tài khoản ngay ở bước cần thiết và lập lịch xóa/anonymize theo retention. Xử lý Storage objects thuộc user trước Auth admin delete nếu cần. Kiểm dữ liệu phụ thuộc, bảng audit và backup theo chính sách. Báo kết quả đến người dùng. |
| Supply chain và phát hành | Play App Signing, upload key được giữ riêng và dự phòng. R8/resource shrink cho release, áp dụng consumer rules tối thiểu và test code được minify. Dùng Gradle verification và Wrapper checksum, CI permissions tối thiểu, secret scanning, dependency scan và review nâng version. |

**Checklist trước khởi tạo**

- [ ] Duyệt trust boundaries, vai trò, mức public/tenant/admin và hướng quản lý identity.
- [ ] Duyệt namespace và quy tắc tách local/dev/prod. Xác định vị trí lưu secrets, người có quyền và phương án xoay khóa.
- [ ] Chốt nguyên tắc RLS/grants theo migration, phiên, backup, logs và phân loại cache. Thêm tiêu chí test quyền và xóa phiên vào roadmap.
- [ ] Duyệt quá trình thiết lập tài khoản dịch vụ, MFA cho quản trị và chi phí cloud.

**Checklist trước phát hành**

- [ ] Negative tests cho JWT hết hạn, revoke, cross-user/tenant, anon, RPC, Storage, Realtime và route từ notification. Kiểm backup/restore và xóa tài khoản.
- [ ] Kiểm secret/vulnerability scan, APK/AAB contents, merged manifest, logging, network config và database/Edge credentials. Khóa R8 và mapping theo version.
- [ ] Test tài khoản bị khóa, đổi quyền, mất mạng, đổi thiết bị, account switch và push token cũ. Kiểm rõ access token tồn tại đến expiry ở các đường phổ thông.
- [ ] Hoàn tất privacy policy, retention, Play Data Safety, account deletion URL, scope quyền hệ thống, production fixtures/monitoring và compliance review ở Việt Nam.

[OWASP MASVS](https://mas.owasp.org/MASVS/) · [Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [Network security config](https://developer.android.com/privacy-and-security/security-config) · [Backup rules](https://developer.android.com/privacy-and-security/risks/backup-best-practices) · [Supabase sessions](https://supabase.com/docs/guides/auth/sessions) · [API keys](https://supabase.com/docs/guides/getting-started/api-keys) · [User management](https://supabase.com/docs/guides/auth/managing-user-data) · [Play account deletion](https://support.google.com/googleplay/android-developer/answer/13327111) · [Luật 91/2025/QH15](https://vanban.chinhphu.vn/?classid=1&docid=214590&orggroupid=1&pageid=27160)

## 14. Core Foundation Components

| Thành phần | Trách nhiệm, vị trí và dependency | Khi và bắt buộc |
| --- | --- | --- |
| Application Config và Environment Config | Composition root `:app` giữ application ID/variant, endpoint/key public và cờ telemetry. Hilt bind config immutable vào network/auth. Công cụ Gradle, local.properties và CI env. | 03–05, bắt buộc |
| Dependency Injection | Hilt graph trong app. Bind adapter tại module sở hữu hoặc nơi composition root đã chọn. KSP tại module dùng processor. Scope singleton cho client/DB, ViewModel scope cho UI. | 04–05, bắt buộc |
| Coroutine Dispatchers | Inject dispatcher vào adapter blocking/CPU. Test dispatcher dùng chung virtual scheduler. `:app` cung cấp qualifier khi đã có consumer, adapter sở hữu cách chuyển dispatcher. | 05, theo consumer |
| Supabase Client và Ktor Client Configuration | `:core:network` giữ một Supabase client theo process/môi trường, Ktor OkHttp engine, timeout, JSON và chính sách log/retry ở một nơi. Adapter SDK tùy capability. | 05–06, bắt buộc trước Supabase |
| Session Manager và Authentication State | `:core:auth` đóng gói SDK restore, refresh và local store Keystore. Expose state rõ vòng đời, app dùng để chọn graph. | 06, bắt buộc trước Auth |
| Network Connectivity | Network adapter cho `ConnectivityManager`. Expose flow signal ở `:core:network` khi có consumer. Network error thực vẫn được ánh xạ trong repository. | Khi có refresh/offline UI |
| Logging và Correlation | Android Log sau adapter nội bộ, Edge/DB logs có schema tối thiểu. Một correlation ID cho request đa bước, filter PII. | 05, bắt buộc đối với network |
| Error Handling, Exception Mapping và Result | Domain định nghĩa failure có thể phục hồi khi có contract. Data map exception SDK/HTTP, giữ cancellation. ViewModel map thành trạng thái/action có resource ID. Dùng kiểu kết quả cho nhánh dự kiến, không bắt Throwable chung. | 05, bắt buộc theo lát cắt |
| Navigation Foundation | `:app` giữ graph và parser/callback, Navigation Compose khi có route thứ hai. `:core:navigation` khi có contract chia sẻ. State restoration và deep-link behavior test được. | 04–05, host sớm, module tùy nhu cầu |
| Theme, Design System và tokens | `:core:designsystem` dùng Material 3 theme, color roles, typography theo hệ thống và spacing scale nhỏ. Chốt API, semantics và cấu hình locale. Phong cách cụ thể chờ thiết kế. | 04, theme bắt buộc, token mở rộng theo thiết kế |
| Shared UI, Loading, Empty và Error | `:core:designsystem` chỉ giữ component đã dùng lại. Feature sở hữu copy và chính sách render state. Responsive, focus, retry và screen-reader announcement. | Khi có ít nhất một use case thực |
| Localization và Accessibility | `:app`, design system và feature dùng string resources tiếng Việt, plurals, Locale, VND và format theo ngữ cảnh. Text scaling, TalkBack, contrast, touch targets, semantics và ra/vào keyboard. Múi giờ lưu UTC và render theo ngữ cảnh Việt Nam. | Quy ước từ 04, test với từng feature |

## 15. Development Environment

| Thành phần | Kết quả kiểm tra thực tế |
| --- | --- |
| Máy và Studio | Windows 11 build 26300, 64-bit, khoảng 24 GB RAM. Android Studio build AI-253.30387.90.2532.14935130, JBR 21.0.9, thuộc nhánh 2025.3.2/Panda 2 theo mã build. Panda 2 hỗ trợ tối đa AGP 9.1. CLI build đã chạy, IDE sync cần bản Studio stable hỗ trợ AGP 9.2 như Panda 4. |
| JDK và Gradle | Zulu JDK 17.0.21.1 LTS đặt cục bộ trong `.rentora-local/jdk17`, ZIP đã đối chiếu SHA-256 Azul. Máy vẫn có JAVA_HOME D:\jdk-24. Phiên PowerShell chọn JDK 17 đã vá, daemon pin major 17. Wrapper JAR và distribution 9.9.3 đã đối chiếu SHA-256 Gradle. |
| Android SDK | D:\SDK đã có Platform 36 và Build Tools 36.0.0. AAR metadata yêu cầu cài thêm package `platforms;android-37.0` revision 2. SDK path ở local.properties đã ignore. |
| Emulator và ADB | ADB 1.0.41 / platform-tools 37.0.0, emulator 36.4.10, WHPX khả dụng. AVD API 31 dùng trong Setup. Đợt nghiệm thu dùng `Rentora_Validation_API_33` headless với ảnh Google Play x86_64. Kiểm thử thiết bị thật DEFERRED. |
| Docker và WSL2 | Docker client/daemon 29.8.2 hoạt động sau khi khởi động Docker Desktop hiện có. WSL báo Ubuntu-24.04 và docker-desktop dùng version 2. |
| Supabase CLI và Node.js | Node 24.14.1 có sẵn. Supabase CLI 3.5.0 cài riêng trong workspace với npm. PostgreSQL 17.12 hoạt động trong stack local. |
| Git và công cụ phụ | Git 2.46.0.windows.1, Firebase CLI 15.14.0 và curl có sẵn. Firebase CLI đọc được cấu hình app Dev. Git quản lý lịch sử trên nhánh `main`. |

[Studio matrix](https://developer.android.com/studio/releases/index#android_gradle_plugin_and_android_studio_compatibility) · [Android 17 SDK](https://developer.android.com/about/versions/17/setup-sdk) · [WHPX](https://developer.android.com/studio/run/emulator-acceleration) · [Docker Windows](https://docs.docker.com/desktop/setup/install/windows-install/)

## 16. Build Configuration

| Hạng mục | Thiết lập hiện tại |
| --- | --- |
| App identity và variants | Namespace và release ID vn.rentora.app, debug ID vn.rentora.app.debug. Build types debug/release chuẩn. Release giữ Supabase disabled và chưa có ký release thực tế. |
| Cấu hình debug | rentora.environment hoặc RENTORA_ENVIRONMENT nhận disabled, local hoặc dev. URL/key public lấy từ Gradle properties hoặc env. Khi bật, build kiểm loại publishable key, scheme, host/cổng và từ chối URL mang credentials/query. Cleartext debug chỉ cho 10.0.2.2, 127.0.0.1 và localhost. |
| Supabase Dev | Local dùng cổng 54321 và publishable key từ CLI. Hosted dev nhận URL HTTPS Supabase project. HTTP probe dùng chính transport SDK. Kho phiên dùng Android Keystore AES-GCM, ghi nguyên tử ở no-backup storage và scope theo endpoint. |
| Firebase | Google Services và Crashlytics plugins đã khai báo. app/src/debug/google-services.json và app/src/release/google-services.json được nhận theo variant khi có file thật. Build Debug hoạt động khi chưa có JSON và hiển thị tình trạng chưa cấu hình. Telemetry auto-init/collection tắt mặc định. |
| Dependencies | Catalog, Compose/Firebase/Supabase BOM và repos chính thức. Built-in Kotlin của AGP align với Compose plugin 2.4.21 ở root build. Wrapper dùng distribution SHA-256. |
| Local files | SDK path, cache công cụ, cấu hình Firebase và keystore nằm ngoài source control. .gitattributes chuẩn hóa line endings. |

R8, flavor, configuration cache và release signing thuộc giai đoạn sử dụng thực tế. Setup hiện kiểm Debug và hai task cấu hình manifest/Firebase cho release ở trạng thái thiếu JSON.

## 17. Coding Standards

- Tên tiếng Anh theo chức năng trong mã, Kotlin conventions, package feature-first. Quản lý dependency theo mục 6. Giữ class nhỏ theo trách nhiệm và tách IO khỏi domain.
- Immutable UiState và list bất biến với API quan sát. State hoisting, callbacks có tên theo intent, side effect trong scope Compose thích hợp và key ổn định cho lazy list. UI dựng lại được từ state và dữ liệu. Tránh tạo mutable state lồng hoặc gọi repository từ composable.
- Suspend function main-safe. Structured concurrency, cancellation lan truyền, shared flow chỉ khi có consumer và scope rõ. Dùng dispatcher/computation phù hợp. Tránh GlobalScope, runBlocking trên UI và nested launches mất quan hệ cha-con.
- Repository dùng ngôn ngữ domain, observe/read/refresh rõ trách nhiệm. DTO, entity và domain model có mapper khi cấu trúc/quyền khác. Idempotency và atomicity được ghi ở hợp đồng write. Tránh generic base repository và use case pass-through.
- Lỗi có kiểu ở ranh giới, message UI qua resources, log dựa trên mã lỗi và correlation ID. Giữ nguyên cancellation, không swallow exception. Metrics không mang token, PII hoặc payload.
- Đóng tài nguyên/stream, kiểm lifecycle collector, giới hạn pagination/cache. Resource strings mặc định tiếng Việt và dùng plurals, locale, semantics. Chạy Lint và kiểm TalkBack/scale chữ cho UI mới.
- KDoc mô tả contract, invariants, thread/transaction expectation và lý do policy. Comment giải thích trade-off, không chép lại câu lệnh. ADR khi thay đổi ranh giới hệ thống hoặc stack.
- Kotlin formatting theo `.editorconfig`. Phiên bản mới cần nguồn release, review dependency graph và test liên quan. Tránh abstraction dự phòng, module trống, event bus toàn cục và hardcode IDs/secrets.

[Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html) · [Compose state](https://developer.android.com/develop/ui/compose/state) · [Compose accessibility](https://developer.android.com/develop/ui/compose/accessibility)

## 18. Testing Strategy

| Phép thử | Hạ tầng và dữ liệu | Ngưỡng kiểm tra |
| --- | --- | --- |
| Unit / Domain / Use Case | `src/test`, JUnit, pure fake repository, clock và fixtures tổng hợp | Validation, quy tắc, lỗi và biên input khi có nghiệp vụ. Kiểm xung đột và điều kiện chuyển trạng thái. |
| ViewModel / Flow | `src/test`, coroutines-test, Main dispatcher rule và Turbine khi cần | Loading/empty/success/error, refresh khi có cache, cancellation, event acknowledgement và session generation. |
| Repository / Local | `src/test` với fake remote/local, `src/androidTest` cho Room và migrations | Hành vi cache stale/offline, pagination, chống race, lỗi parse/401/timeout. Migration giữ dữ liệu và index theo contract. |
| Compose UI / Instrumentation | JUnit4/AndroidX Test, emulator API 26/33/36 theo loại kiểm, semantics | Navigation, restored state, lỗi/retry, dark/light, scale chữ và trợ năng. Kiểm flow chính trên thiết bị thực trước release. |
| Supabase DB / RLS / RPC | `supabase/tests/database/`, pgTAP, seed xác định và ít nhất hai tenant | Test trực tiếp dưới role anon/authenticated và JWT dùng cho fixture. Cross-user read/write/delete, update owner, atomic rollback, duplicate idempotency key và Storage/Realtime auth. Dùng test elevated chỉ cho setup/teardown. |
| Integration / Auth | Supabase local Docker, hosted dev cho khác biệt managed | Sign-in, restore, refresh, expire, revoke, login sau process death, log out offline, account switching, deep links. Integration kiểm Data API/Storage/RPC trên project local được dựng lại từ migration. |
| Edge / FCM | Deno tests cạnh function, fake OAuth/FCM, một vòng E2E ở dev có GMS | JWT hoặc service caller, retry/429, token invalid, duplicate dispatch, mất mạng. Crashlytics test dev và xác nhận mapping release. |
| Security / Smoke / Release | Negative matrix, dependency/secret scan, signed minified app qua Play track | Data Safety, permissions, verify app links, backup/restore, quyền nhạy cảm, startup và thao tác chính. Kiểm 16 KB page size nếu AAB có native binaries hoặc Play yêu cầu kiểm tương thích. |

Fake mặc định cho repository, clock, scheduler và transport. Mock dùng khi hành vi tương tác là yêu cầu cụ thể. Fixture không chứa dữ liệu thật, chạy độc lập thứ tự và reset state được. PR fail khi lint/build/unit test lỗi, thay đổi database thiếu policy tests, hoặc có secret/dependency finding nghiêm trọng chưa xử lý. Release cần E2E luồng trọng yếu trên đúng artifact đã ký, QA thiết bị, kiểm migration/restore và runbook xử lý sự cố. Coverage là tín hiệu bổ sung, điều kiện chính là các đường quyền, lỗi và consistency đã được test.

[Android testing](https://developer.android.com/training/testing) · [Compose testing](https://developer.android.com/develop/ui/compose/testing) · [Supabase testing](https://supabase.com/docs/guides/local-development/testing/overview) · [16 KB page size](https://developer.android.com/guide/practices/page-sizes)

## 19. Git & CI/CD Strategy

Phần này là định hướng cho giai đoạn quản lý mã nguồn và phát hành sau. Project Setup hiện tại thêm quy tắc ignore và line endings vào workspace monorepo. Workflow, GitHub Actions, remote, push, production deployment, ký release và Play Release nằm ngoài phạm vi nghiệm thu lần này.

Một monorepo private chứa Android, Supabase migrations/functions, tài liệu và workflows. Dùng `main` được bảo vệ và branch ngắn theo nhu cầu, squash merge theo Conventional Commits. PR gồm mục đích, tác động dependency/database/security, kết quả test và ảnh/screen recording nếu thay đổi UI. Với dự án cá nhân, required status checks và checklist tự review đủ nhẹ. Bật reviewer bổ sung khi có người cùng quản trị. Tag `vMAJOR.MINOR.PATCH` và release notes tiếng Việt cho người dùng. `versionName` theo SemVer và `versionCode` tăng đơn điệu.

| Pipeline | Chạy và cổng chất lượng | Artifact/quyền |
| --- | --- | --- |
| PR nhanh | Wrapper verification, Gradle build debug, Android Lint, JVM tests, dependency và secret scan. Chạy UI smoke nếu thay đổi Android nhạy cảm. Bổ sung ktlint khi pin qua smoke. | Linux runner, `contents: read`, dependency/cache kiểm soát, debug APK nội bộ theo nhu cầu. |
| PR database/Edge | Khi thay đổi `supabase/`: dựng lại local stack từ lịch sử migration, seed tổng hợp, pgTAP, RPC/RLS, Edge tests. Kiểm drift và dry-run ở dev theo workflow có quyền. | Local services và credentials test. PR từ fork không dùng secrets và không chạy code chưa tin cậy trên job privileged. |
| Release/tag | Lint/test cần thiết, dependency verification, build AAB release với R8, ký ở job protected. Upload Play internal testing, xác minh mapping và smoke bản qua Play. Dùng closed testing hoặc production rollout có kiểm soát sau duyệt. | AAB, mapping, changelog, version metadata, kết quả test, dependency report. Giữ mapping và provenance theo tuổi thọ release. |
| Migration | PR kèm migration forward, tests và ghi tác động lock/backfill/quyền. Expand trước, release app tương thích với clients cũ và mới, theo dõi, rồi contract sau. Thử restore và lên lịch riêng cho thay đổi lớn. | Production deploy dùng GitHub Environment protected hoặc thao tác thủ công có log, chỉ một job database mỗi môi trường. DB backup trước thay đổi rủi ro. Revert app và forward-fix/restore database theo runbook. |

Pin SHA của actions và khóa permission, dùng dependency updater với PR review. Khi repo private thiếu tính năng GitHub Code Security, dùng scanner độc lập đã pin và chọn phiên bản khi triển khai. Scan secrets cả commit và artifact, scan dependency JVM và Edge dựa trên graph/lockfile. Giới hạn deploy và secrets ở môi trường đã được cấp quyền. Báo cáo bậc severity đi cùng quyết định xử lý, ngoại lệ có owner và thời hạn.

Trình tự release là kiểm policy Play và tag, deploy server tương thích ngược, ký AAB, xác minh internal track, hoàn tất điều kiện closed track nếu áp dụng, phát hành có rollout và theo dõi Crashlytics/DB. Tài khoản Play cá nhân mới thuộc diện yêu cầu cần 12 tester opt-in liên tục 14 ngày cho closed testing trước khi xin production access. Xác minh danh tính và package trong Play Console trước phát hành.

[GitHub Actions security](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions) · [Dependency review](https://docs.github.com/en/code-security/concepts/supply-chain-security/dependency-review) · [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756) · [Play testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465) · [Android developer verification](https://developer.android.com/developer-verification) · [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) · [SemVer](https://semver.org/)

## 20. Cost and Risk Assessment

### 20.1 Dự toán

Đơn vị USD, theo trang giá ngày đối chiếu. Dự toán là chi phí nền tảng, trước thuế, tỷ giá, công sức, domain, SMTP, backup object và Maps. Rà lại Dashboard theo tổ chức, plan và region trước khi chọn ngân sách.

| Tình huống | Dự toán và giả định | Điểm tính phí |
| --- | --- | --- |
| Phát triển cá nhân | **0 USD/tháng** nếu chạy local, Docker Desktop đủ điều kiện sử dụng miễn phí, GitHub trong allowance và khi cần có một Supabase dev Free cùng Firebase Spark. | RAM/dung lượng cho Docker và emulator, CI private compute/artifact sau allowance, SMTP nếu test email bên ngoài. |
| Portfolio/demo | **0 USD/tháng** nếu dùng workload nhỏ trên Free/Spark, ảnh nén, dữ liệu demo và không cần SLA. **25 USD một lần** nếu mở Play Console. | Free có thể pause. Phí domain, SMTP, geocoding, Play registration và lưu backup nếu sử dụng. |
| Vận hành nhỏ | **Từ 25 USD/tháng** cho một Supabase Pro với một Micro project trong compute credit mặc định. Dev local hoặc Free nếu phù hợp. Cùng tổ chức Pro có project Micro bổ sung từ **10 USD/tháng**, khi đó baseline có thể từ **35 USD/tháng**. | SMTP, domain, Storage, egress, compute, Realtime, Edge, backup objects và Maps. Firebase FCM, Crashlytics mobile và Performance Monitoring là no-cost, quota/terms vẫn áp dụng. |

| Hạng mục | Free / Spark | Pro hoặc tính phí |
| --- | --- | --- |
| Supabase Core | Free có 500 MB DB, 1 GB file, 50.000 Auth MAU, 5 GB egress và 5 GB cached egress. | Pro gồm 8 GB disk/project, 100 GB file, 100.000 MAU, 250 GB egress và 250 GB cached egress. Sau phần gồm sẵn, lần lượt công bố 0,125 USD/GB disk, 0,0213 USD/GB file, 0,00325 USD/MAU, 0,09 USD/GB egress và 0,03 USD/GB cached egress. |
| Realtime và Edge | 200 peak connections, 2 triệu messages và 500.000 Edge invocations. | 500 peak connections, 5 triệu messages, 2 triệu invocation. Overage theo bảng giá và cấu hình spend cap. Edge/runtime limits vẫn áp dụng. |
| Backup | Free dùng logical dumps theo lịch và backup objects riêng. | Managed daily 7 ngày Pro. PITR bắt đầu từ 100 USD/tháng cho 7 ngày theo bảng giá, có thể cần compute tương ứng. Tính riêng backup Storage và xác nhận điều kiện PITR. |
| CI | GitHub Free theo bảng hiện hành gồm 12 USD compute/tháng và 500 MB Actions storage cho tài khoản Free, mức Linux 2-core chuẩn 0,006 USD/phút. | Runner ngoài allowance và storage/caches theo billing. Đặt budgets, retention ngắn và path filters. |
| FCM và email | HTTP v1 mặc định 600.000 message/phút/project cho downstream, xem quota thực trong Cloud Console. SMTP mặc định của Supabase chỉ gửi tới thành viên tổ chức đã được thêm vào dự án và công bố ngưỡng 2 email/giờ cho project. | FCM no-cost. Email production dự toán theo provider và volume đã chọn. Giữ retry phân tán và theo dõi 429. [Supabase SMTP](https://supabase.com/docs/guides/auth/auth-smtp) |
| Maps và Geocoding | Hoãn SDK/billing tới feature. Geocoding có free cap 10.000 events/tháng theo SKU Essentials trong bảng toàn cầu. | Từ 5 USD/1.000 events ở bậc Geocoding trả phí đầu tiên theo global list, kiểm lại SKU và market. Hạn chế key, quota và địa bàn request. |

Ví dụ sizing **1.000 MAU × 20 lượt tìm/tháng × 8 thumbnail/lượt × 80 KB** cho khoảng **12,8 GB transfer ảnh/tháng** trước cache client, chưa tính full-size, API và revalidation. Riêng **1.000 listing × 4 ảnh × 250 KB** đã gần **1 GB Storage**. Đây là giả định workload để thấy ảnh có thể vượt Free dù DB còn nhỏ. Ở 60% và 80% allowance nội bộ, chủ dự án xem lại tỷ lệ cache hit, thumbnail, retention và khả năng nâng gói. Spend cap ở Supabase Pro chỉ áp dụng các hạng mục được tài liệu billing liệt kê, cần đặt cảnh báo riêng cho phần còn lại.

[Supabase Pricing](https://supabase.com/pricing) · [Spend cap](https://supabase.com/docs/guides/platform/spend-cap) · [Firebase Pricing](https://firebase.google.com/pricing) · [FCM quotas](https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas) · [GitHub included usage](https://docs.github.com/en/billing/reference/product-usage-included) · [Runner pricing](https://docs.github.com/en/billing/reference/actions-runner-pricing) · [Docker license](https://docs.docker.com/subscription-billing/desktop-license) · [Google Maps pricing](https://developers.google.com/maps/billing-and-pricing/pricing) · [Play registration](https://support.google.com/googleplay/android-developer/answer/6112435)

### 20.2 Danh mục rủi ro

Ảnh hưởng và khả năng là ước tính cho giai đoạn đầu. Chủ dự án quản lý risk register, bổ sung owner cụ thể khi phát triển nhóm.

| Rủi ro | Ảnh hưởng / khả năng | Phòng ngừa | Xử lý và điều kiện đổi kiến trúc |
| --- | --- | --- | --- |
| Toolchain không tương thích | Cao / Trung bình | Pin baseline, AAR metadata, build release trên Windows/CI. | Truy cặp gây lỗi, chọn patch stable tương thích. Điều chỉnh compile SDK hoặc branch AGP nếu không còn patch bảo mật phù hợp. |
| Dependency conflict | Cao / Trung bình | BOM, dependency insight, một engine và một coroutine line. | Hạ hoặc nâng pin theo nhóm có test, tránh force toàn graph. Tách adapter khi một SDK thường xuyên xung đột với phần khác. |
| Over-engineering | Trung bình / Cao | Ba module đầu, tách khi có owner/consumer. | Gộp abstraction trùng. Tách module khi có coupling hoặc thời gian build đo được. |
| Vendor lock-in | Trung bình / Trung bình | SQL migrations, adapter, domain không có SDK, backup/restore drill. | Đánh giá chuyển khi chi phí, điều khoản dữ liệu hoặc giới hạn lâu dài vượt ngưỡng đã duyệt. |
| Supabase service limits | Cao / Trung bình | Theo dõi active users, egress, DB, compute, runtime và quota. | Giảm payload/cache, xử lý data lifecycle hoặc nâng gói. Thêm worker khi workload Edge không đáp ứng dù đã tối ưu. |
| Firebase integration | Trung bình / Trung bình | Variant isolation và test GMS, token lifecycle, release mapping. | Sửa mapping, xoay credential, rebind thiết bị. Thay kênh phân phối khi đối tượng mục tiêu thiếu GMS đáng kể. |
| Realtime scalability | Cao / Trung bình | Private topics theo scope, debounce invalidation, unsubscribe và đo fan-out. | Giới hạn subscription, chuyển sang refetch có SLA phù hợp hoặc thay pipeline khi peak quota/lag tái diễn. |
| PostgreSQL performance | Cao / Trung bình | Query projection, index theo RLS và search, cursor, `EXPLAIN (ANALYZE, BUFFERS)` trên dữ liệu test. | Tối ưu query/index, backfill theo batch. Read replica hoặc search service chỉ khi số liệu sau tối ưu vẫn vượt SLO. |
| Security misconfiguration | Rất cao / Trung bình | Tests negative, least privilege, policy-as-migration, review grants và secret scanning. | Thu hồi quyền, cô lập đường truy cập, xoay credential và điều tra. Chuyển route qua server nếu RLS khó biểu diễn hoặc cần enforcement tập trung. |
| Android lifecycle | Trung bình / Cao | Lifecycle-aware collection, saved IDs và kiểm process death. | Dọn subscription/scope, retry đúng lifecycle. Chọn WorkManager nếu công việc cần sống qua process. |
| Data consistency | Cao / Trung bình | Constraints, transaction, idempotency, version checks, atomic cache writes. | Đối soát và replay từ outbox, xử lý stale UI. Đưa nhiều ghi phân tán về một RPC hoặc triển khai reconciliation bền nếu cần. |
| Build performance | Trung bình / Trung bình | Measure cold/warm, KSP theo module, cache đúng. | Điều tra hotspot, tối ưu task và convention rồi tách theo đồ thị build nếu cần. |
| Cloud cost | Cao / Trung bình | Dự toán băng thông, quota alerts, billing caps theo loại tài nguyên. | Giới hạn upload/traffic, tăng plan có dự toán. Chuyển CDN hoặc xử lý ảnh nếu egress còn chi phối. |
| Bảo trì và nâng cấp | Cao / Trung bình | ADR, runbook, release notes và nâng theo nhóm. | Cô lập adapter hoặc thay library khi thiếu bản vá, maintainer hoặc test tương thích nhiều lần. |

## 21. Project Setup Roadmap

Roadmap đã thu hẹp cho Project Setup. Phase 10 của kế hoạch cũ dành cho CI/CD và remote được dời sang giai đoạn sau. Production infrastructure, ký thật, Play Release, Admin Web, thanh toán thật, UI/UX chi tiết, code nghiệp vụ, schema đầy đủ, microservices và backend server riêng cũng nằm ngoài đợt này.

| Phase | Công việc trong đợt setup | Đầu ra và phép thử |
| --- | --- | --- |
| 01 — Environment Verification | Kiểm JDK, SDK, Studio, Docker, WSL, ADB và AVD. | JDK daemon 17, WHPX và Linux daemon có bằng chứng. Studio CLI build đã thực hiện, IDE sync cần bản tương thích. |
| 02 — Project Initialization | Giữ tài liệu, tạo Android Native root và các ID được duyệt. | Root Gradle, app Kotlin/Compose, manifest và resource tiếng Việt. |
| 03 — Gradle and Build Configuration | Wrapper, Catalog, SDK levels và config theo môi trường. | Gradle 9.9.3, checksum xác nhận, compile SDK 37 sau kiểm metadata. |
| 04 — Module Foundation | Ba module theo hướng phụ thuộc đã duyệt. | App, design system và network trong graph Hilt. |
| 05 — Core Architecture Foundation | App root, UDF/StateFlow, theme, nav, client Auth và kho phiên. | Hai route kiểm chứng và trạng thái Auth. |
| 06 — Supabase Infrastructure Setup | CLI local, PostgreSQL, Auth và Mailpit. Hosted dev theo tài khoản. | config.jsonc, kiểm health, email verification, đăng nhập/refresh/recovery. |
| 07 — Firebase Foundation | Firebase BOM, Messaging, Crashlytics và plugins theo variant. | Debug chạy khi thiếu JSON. Hosted config và đường truyền FCM/crash chờ tài khoản. |
| 08 — Security and Environment Configuration | Validate public config, giới hạn debug cleartext, backup exclusions, mã hóa phiên và telemetry off mặc định. | Kiểm cấu hình source, manifest và artifact. |
| 09 — Testing Foundation | JUnit cho session mapping, Lint và smoke emulator. | Kết quả cụ thể ở mục 22. |
| 11 — Technical Foundation Verification | Tổng hợp build, test, log, dependency graph và tài liệu. | Handoff cho thiết kế nghiệp vụ, Google và Firebase dev có hướng dẫn trong README. |

## 22. Foundation Finalization và nghiệm thu

### 22.1 Rà soát và sửa lỗi ngày 03/12/2026

| Mức độ | Phát hiện | Kết quả xử lý |
| --- | --- | --- |
| Critical / High | Gradle 9.4.1 nằm trong dải bị ảnh hưởng của các advisory về build và Wrapper. | Nâng riêng Wrapper lên 9.9.3, đối chiếu checksum JAR lẫn distribution với Gradle, chạy build và kiểm thử lại với catalog cũ. [Critical](https://github.com/gradle/gradle/security/advisories/GHSA-3cfg-jpcr-gfp3) · [High](https://github.com/gradle/gradle/security/advisories/GHSA-xwqc-3h47-hg64) · [Checksums](https://gradle.org/release-checksums/#v9.9.3) |
| High | JDK patch 17.0.17 trên PATH cũ bỏ lỡ các bản vá sau đó. Supabase Auth 3.9.0 treo ở `Initializing` khi người dùng mở app với kho phiên trống. | Chọn JDK 17.0.21.1 đã xác minh trong phạm vi project. Khôi phục phiên chủ động qua cùng SDK, chuyển rõ sang `SignedOut` khi chưa có phiên, giữ verifier PKCE. Smoke từ kho trống đã qua. [Azul CVEs](https://docs.azul.com/core/cve) · [Auth SDK 3.9.0](https://github.com/supabase-community/supabase-kt/blob/3.9.0/Auth/src/commonMain/kotlin/io/github/jan/supabase/auth/AuthImpl.kt) |
| Medium | Chỉ dựa vào `allowBackup=false` có thể để lại đường truyền dữ liệu giữa thiết bị trên một số máy. Lỗi IO khi đọc có thể bị xử lý như phiên hỏng. | Loại mọi miền tệp, database và preferences khỏi backup/transfer. Giữ phiên AES-256-GCM trong no-backup, xác nhận ghi/xóa `AtomicFile`, phân biệt lỗi IO và dữ liệu không giải mã được. [Android Auto Backup](https://developer.android.com/identity/data/autobackup) |
| Low | 14 cảnh báo Lint trước nghiệm thu. | Cảnh báo Wrapper đã hết. Còn 13 gồm 1 target API, 2 AGP, 6 dependency, 3 phiên bản mới và 1 launcher icon. Giữ target 36 và các pin ứng dụng. Icon thuộc UI/UX. |

Đối chiếu dependency đã resolve với OSV không thấy advisory khớp trong truy vấn 212 tọa độ Maven, gồm 168 tọa độ thuộc runtime đã kiểm. Gradle Wrapper và JDK được kiểm riêng theo advisory nhà phát hành. Dependency graph giữ ba module, không có Firebase Auth, Firestore hoặc Storage. Kiểm snapshot Git và manifest theo cấu hình Debug/Release, khóa elevated, Firebase JSON và đường dẫn SDK nằm ngoài tập source.

### 22.2 Kết quả kiểm thử nền tảng

| Kiểm chứng | Trạng thái và bằng chứng |
| --- | --- |
| Android build, Hilt/KSP, dependency, Lint và unit tests | **PASS** — `assembleDebug`, `assembleDebugAndroidTest`, `lintDebug`, `testDebugUnitTest`; 2/2 unit test đạt, 0 lỗi và 13 cảnh báo. `processReleaseMainManifest` và `processReleaseGoogleServices` cũng đạt khi chưa có Firebase JSON. |
| Supabase Local và SQL migration | **PASS** — `supabase/validation/local.ps1` áp migration fixture lên PostgreSQL 17.12 mới, chạy 14 phép thử rồi dọn volume. Data API đọc đúng scope, RPC kiểm quyền tài chính, rollback, idempotency, bất biến khoản thu, race kỳ thuê và lịch xem mỗi cặp chỉ một giao dịch thành công. Storage private upload/download và từ chối tài khoản khác, Realtime private join/broadcast/leave, Edge yêu cầu JWT người dùng. Chi tiết ở mục 20.2 tài liệu thiết kế hệ thống. |
| Auth email/recovery ở backend | **PASS** — đăng ký, xác minh qua Mailpit, đăng nhập, refresh rotation, recovery, đổi mật khẩu và đăng nhập lại. Callback link về Android chờ luồng Auth. |
| Android với tài khoản thật trên local fixture | **PASS** — AVD API 33 qua ADB reverse, đăng nhập đúng, từ chối mật khẩu sai và email chưa xác minh, refresh rotation và xác nhận ciphertext AES-GCM với key không export được trong Android Keystore. |
| Android lifecycle và cô lập phiên | **PASS** — kill tiến trình rồi đọc lại phiên bằng key thực trong tiến trình mới, đăng xuất xóa tệp và refresh token cũ bị từ chối, đổi sang tài khoản B rồi đối chiếu danh tính trên server và tệp riêng. Ngắt ADB reverse cho thấy Auth Health thất bại mà phiên còn hiệu lực vẫn lưu, kết nối lại nhận đúng tài khoản. Refresh với phiên bị thu hồi bị từ chối. Log mẫu của tiến trình thử không có JWT, email hay mật khẩu fixture. |
| Access token hết hạn | **PASS** — Supabase fixture cấp JWT 60 giây, app bị dừng hơn 60 giây rồi mở tiến trình mới. SDK làm mới phiên từ Keystore và lấy đúng danh tính từ backend. |
| Android runtime và quyền thông báo | **PASS** — launch, điều hướng giữa hai màn kiểm chứng, đổi sáng/tối, kiểm Auth Health và trạng thái Firebase chưa cấu hình. AVD API 33 xác nhận trạng thái cấp/từ chối `POST_NOTIFICATIONS`, tạo channel và post thông báo cục bộ khi quyền được cấp. AVD API 31 đã chạy các smoke cơ bản trong Setup. |
| Hosted Supabase và Google OAuth | **BLOCKED** — cần Project URL/publishable key thật, OAuth provider, URL allowlist và callback PKCE Android. Hướng dẫn thiết lập ở README. |
| Firebase SDK khi chưa có file dev | **PASS** — biến thể Debug cài và chạy trên Google Play AVD API 33, instrumentation xác nhận danh sách FirebaseApp rỗng như cấu hình. |
| FCM và Crashlytics | **BLOCKED** — thiếu Spark project, config Debug và quyền bật telemetry thử. Token, foreground/background push, Crashlytics test report và Edge → FCM HTTP v1 chờ cả cấu hình client và danh tính gửi ở server. |
| Gradle Sync trong Android Studio | **BLOCKED** — Studio Panda 2 hiện tại chỉ hỗ trợ đến AGP 9.1. Build CLI với AGP 9.2.1 đã qua. |
| Thiết bị Android thật | **DEFERRED** — nghiệm thu đợt này dùng AVD. |

Bộ instrumentation nằm trong source set `androidTest` và dùng probe trong `debug`. Dữ liệu đăng nhập tổng hợp được nạp qua stdin vào no-backup storage trên AVD thử và xóa sau test. Fixture có source tại `supabase/validation`, được chép vào workdir `.rentora-local/` khi chạy. Thư mục migration nghiệp vụ độc lập với fixture.

Kết luận **GO cho UI/UX** dựa trên bản Debug chạy trên AVD, khóa phiên đã kiểm chứng và các quyết định nghiệp vụ đã chốt. Hosted Auth, Google OAuth và Firebase tiếp tục bị chặn ở cổng tích hợp của từng lát cắt. Làm lại IDE Sync trên Android Studio hỗ trợ AGP 9.2. UI/UX chi tiết, kiểm thử thiết bị thật và triển khai nghiệp vụ thuộc các giai đoạn sau.

### 22.3 Kiểm chứng Cloud Development sau nghiệm thu nền tảng

Kết quả ban đầu trong bảng được bổ sung bởi lượt nghiệm thu ngày 04/12/2026 ở mục 22.4.

| Hạng mục | Trạng thái | Bằng chứng | Vấn đề còn tồn tại | Hành động cần thực hiện |
| --- | --- | --- | --- | --- |
| Supabase Hosted và chuyển môi trường | PASS | Gradle user properties chọn Dev, Project URL HTTPS và publishable key hợp lệ. AVD API 33 gọi Auth Health qua cùng SDK. Chuyển Dev → Local → Dev thành công. Dev từ chối HTTP cục bộ. Auth Health thất bại khi bật chế độ máy bay và đạt khi kết nối lại. | Region và plan cần quyền quản trị. | Đối chiếu Project/Organization Settings trong Supabase Dashboard. |
| Cấu hình Hosted Auth | PASS | `/auth/v1/settings` HTTP 200. Email và Google bật, cho phép đăng ký, yêu cầu xác minh email, tắt anonymous sign-in. | Email signup, verification và recovery đầu cuối cần hộp thư thử. | Chạy các bước Email Auth trong README với hộp thư kiểm thử. |
| Supabase Data API | PASS ở mức gateway | Truy cập quan hệ thăm dò không tồn tại trả `404 PGRST205`. REST root với publishable key trả `401`. | Chưa kiểm dữ liệu hợp lệ, RLS và explicit grants trên Hosted Development. | Dùng tài khoản thử và fixture riêng khi có quyền SQL. Kiểm cấu hình tự cấp quyền trên Dashboard trước migration. |
| Supabase Realtime và Storage | PASS ở mức kết nối | WSS join/leave thành công. Storage Status và bucket endpoint phản hồi HTTP 200. | Chưa tải tệp thử hoặc kiểm policy Storage/Realtime private trên Hosted Development. | Tạo bucket/topic thử riêng và chạy đối chiếu giữa hai tài khoản khi được cấp quyền. |
| Hosted RPC và Edge Functions | BLOCKED | Endpoint Edge fixture trả HTTP 404 trên Dev, fixture này đã qua kiểm thử ở Local. | Kết nối không xác thực được RPC hoặc Edge nghiệp vụ. | Cấp quyền triển khai và dọn fixture. Dùng danh tính gửi FCM riêng qua Edge secrets khi kiểm Edge → FCM HTTP v1. |
| OAuth Google → Supabase | PASS đầu cuối trên Debug | Sau khi sửa Authorized redirect URIs, Google đã chấp nhận callback HTTPS của Hosted Dev. Lượt đăng nhập bằng Chrome gốc trên Android 15 hoàn tất và Rentora đổi mã PKCE thành công. | Cấu hình Release vẫn thuộc lát cắt Auth. | Dùng callback Release đã xác minh khi triển khai Google OAuth cho Release. |
| OAuth Supabase → Android | PASS đầu cuối trên Debug | Chrome nhân bản trong hồ sơ `999` từng không mở được callback. Lượt chạy lại bằng Chrome gốc trong hồ sơ `0` nhận callback và lưu phiên. ADB xác nhận màn hình vẫn hiện **Đã có phiên đăng nhập** sau cold start. Probe `google_restore` đối chiếu đúng tài khoản trên Supabase Dev, làm mới và xác nhận token mới được lưu trong kho mã hóa. | Kiểm trên các thiết bị và cấu hình Release khác thuộc cổng phát hành. | Dùng Chrome gốc khi kiểm thử trên điện thoại có ứng dụng kép. |
| Firebase App và chứng chỉ | PASS ở mức khởi tạo | File variant Debug khớp `vn.rentora.app.debug`; Google Services task và FirebaseApp trên AVD đều qua. `signingReport` trả SHA-1 và SHA-256. Firebase CLI đọc được app. | Console chưa có fingerprint. Browser OAuth dùng Web client. | Đăng ký fingerprint khi tính năng Android tương ứng cần đối chiếu chữ ký. |
| FCM đến AVD | PASS | Lấy token thật một lần. FCM HTTP v1 trả 200, app nhận foreground và hệ thống đăng background. Khi từ chối quyền, hệ thống không đăng thông báo. Thu hồi token và xóa kênh thử. | Đường gửi từ Edge vẫn chờ danh tính server. | Kiểm lại với Edge khi được cấp quyền và cấu hình secrets. |
| Crashlytics | PASS | Bộ kiểm thử giữ tiến trình sống trong lúc gửi báo cáo một lần. Endpoint Crashlytics trả HTTP 200. API chính thức xác nhận issue `3f8f46a41e7d0121d6b72808c2cdc310` và đúng sự kiện lỗi tổng hợp trong app Debug. | Collection tự động vẫn tắt. | Dùng issue ID để đối chiếu trong Firebase Console khi cần. |
| Build và IDE | PASS | Android Studio Rabbit 2 2026.2.2 Patch 3 bản portable đã đối chiếu SHA-256. IDE ghi `onSuccess`, `onImportFinished`, hoàn tất Gradle Sync trong 2 phút 2 giây. Gradle nhận `:app`, `:core:designsystem` và `:core:network`. Build Debug sau Sync qua, cài và mở MainActivity trên AVD API 33. | Studio Panda 2 vẫn có thể dùng cho dự án khác. | Dùng bản portable và JDK 17 đã cấu hình riêng cho Rentora. |
| Điện thoại thật cho OAuth | PASS | Cài và chạy Rentora Debug trên điện thoại Android 15 có Google Play Services. Hoàn tất Google OAuth, khôi phục phiên và refresh token. | Các phép thử FCM và Crashlytics của đợt này dùng AVD. | Giữ kết quả điện thoại thật làm bằng chứng cho OAuth Debug. |

### 22.4 Nghiệm thu các hạng mục Cloud Dev còn lại

| Hạng mục ngày 04/12/2026 | Trạng thái | Bằng chứng | Ảnh hưởng và thời điểm xử lý |
| --- | --- | --- | --- |
| Project, Region và gói | **PASS** | CLI xác nhận `Rentora-Dev` đang `ACTIVE_HEALTHY` tại Singapore (`ap-southeast-1`), khớp project ref trong cấu hình Android Dev. Management API xác nhận tổ chức dùng gói `free`. PostgreSQL `17.12`. | Dùng cấu hình Dev hiện tại. |
| Cấu hình Hosted Auth và Data API | **PASS** | Email, signup, Confirm email và Google bật. Allowlist có `vn.rentora.app.debug://auth/callback`. Data API expose `public`, `graphql_public`, giới hạn 1.000 dòng mỗi response. PostgreSQL có default table ACL trong `public` cho `anon` và `authenticated`. | Khi triển khai migration nghiệp vụ đầu tiên, đối chiếu quyền mặc định của schema `public` trên Hosted Dev và xác minh explicit grants cho từng contract `api`. |
| Migration fixture, Data API và RLS | **PASS** | Áp SQL fixture bằng CLI, đăng nhập bằng hai tài khoản tổng hợp. Explicit grants từ chối khách. RLS giới hạn dữ liệu theo tài khoản. Gỡ fixture SQL và xác nhận schema, view, RPC và policy thử đã được dọn. | Giữ bộ thử quyền theo từng contract nghiệp vụ. |
| Storage và Realtime riêng | **PASS** | Chủ tệp tải lên và tải xuống đúng nội dung. Tài khoản kia bị từ chối đọc. Thành viên hợp lệ vào Private Channel và nhận broadcast. Tài khoản kia bị từ chối vào. Đã xóa tệp, bucket, policy thử và cả hai tài khoản tổng hợp. | Điều kiện quyền cụ thể được kiểm theo tính năng. |
| RPC, transaction, idempotency và Edge Auth | **PASS** | Tài khoản sai quyền bị từ chối. Gọi lại với cùng khóa giữ một giao dịch. Lỗi có chủ đích không lưu thay đổi. Edge health từ chối khi thiếu phiên và chấp nhận JWT của người dùng đã đăng nhập. Đã xóa hàm Edge thử. | Các cổng nghiệp vụ vẫn theo mục 20.1 tài liệu thiết kế hệ thống. |
| Hosted Edge → FCM HTTP v1 → AVD | **PASS** | Firebase Dev `rentora-bf16a`, API FCM HTTP v1, scope `firebase.messaging` và quyền `cloudmessaging.messages.create` được kiểm trên danh tính tạm. Lúc đầu FCM trả `403 IAM_PERMISSION_DENIED`. Với cùng quyền, lần thăm dò `validate_only` sau đó trả HTTP 400 như dự kiến cho giá trị thử không hợp lệ. FCM chấp nhận lượt gửi thật và app ghi nhận nhận foreground trên `Rentora_Validation_API_33`. Đã xóa Edge Function, ba Edge secrets, khóa, IAM binding, service account, custom role và token/kênh AVD. | Lượt Hosted tái hiện độ trễ IAM của quyền vừa cấp. Bằng chứng lượt Local trước chỉ có HTTP 403. [FCM HTTP v1](https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages/send) · [Google IAM](https://docs.cloud.google.com/iam/docs/access-change-propagation) |
| Hosted Email Signup, Verification, Password Recovery và Android Callback | **DEFERRED** | Dev dùng SMTP mặc định, giới hạn 2 email/giờ và chỉ gửi đến thành viên team. Địa chỉ duy nhất đủ điều kiện đã gắn với tài khoản Google OAuth đã nghiệm thu. Hai tài khoản tổng hợp của fixture dùng xác nhận qua API quản trị cho phép thử quyền. | Chủ dự án đã chấp nhận hoãn. Bắt buộc hoàn tất cả bốn phép thử đầu cuối khi triển khai Authentication với hộp thư thử đủ điều kiện. Giữ Confirm email và các yêu cầu bảo mật đã chốt. [Supabase SMTP](https://supabase.com/docs/guides/auth/auth-smtp) |

Chủ dự án đã chốt Foundation dựa trên kết quả nghiệm thu tại commit `c57d84a`. Toàn bộ kết quả **PASS** được kế thừa.

| Hạng mục | Trạng thái chốt |
| --- | --- |
| Project Setup | **COMPLETED** |
| Business & System Design | **COMPLETED** |
| Foundation Finalization | **CLOSED** |
| Cloud Development Integration | **ACCEPTED WITH DEFERRED ITEM** |
| Hosted Email Auth E2E | **DEFERRED UNTIL AUTHENTICATION IMPLEMENTATION** |
| UI/UX Readiness | **GO** |

## 23. Architecture Decision Records

| ADR | Quyết định và trạng thái | Lý do và hệ quả | Điều kiện xem lại |
| --- | --- | --- | --- |
| ADR-001 | Clean Architecture + MVVM/UDF, feature-first, Hilt. Đã chốt. | Dependencies hướng vào contract, test domain độc lập, state dự đoán được. Chi phí thêm mapping/DI khi vượt ranh giới. | Khi một lớp không đem lại khả năng kiểm thử hoặc cô lập cần thiết. |
| ADR-002 | Supabase là backend và identity, PostgreSQL là nghiệp vụ. Đã chốt. | Nhất quán quyền và transaction. Phụ thuộc quota/managed services. | Quota, chính sách dữ liệu hoặc SLO có số liệu sau tối ưu. |
| ADR-003 | Firebase FCM và Crashlytics. Đã chốt cho setup. | Android push và crash reporting, danh tính vẫn thống nhất ở Supabase. Tăng telemetry/privacy surface. | GMS hoặc đánh giá telemetry ảnh hưởng tập người dùng. |
| ADR-004 | Online-first + Room cache có giới hạn. Đã chốt. | Đọc nhanh hơn và vẫn xác minh server cho mutation/quyền. Quản lý invalidation/TTL. | Yêu cầu chính thức về ghi offline và cơ chế giải xung đột. |
| ADR-005 | AGP 9.2.1 / Kotlin 2.4.21 / Gradle 9.9.3 / compile 37, target 36, min 26. Đã triển khai. | AAR metadata yêu cầu Platform 37.0 để giữ Lifecycle Compose, Ktor/OkHttp và target hành vi API 36. | Security advisory hoặc đổi dependency/target. |
| ADR-006 | Monorepo với app, design system và network. Đã triển khai. | Root giữ backend config và Android. Module mới cần consumer rõ ràng. | Release cadence hoặc chi phí build/coupling có số liệu. |
| ADR-007 | Supabase local đã kiểm chứng. Hosted dev ưu tiên Singapore Free và Firebase dev Spark. | Local đủ cho email và recovery. Hosted và Google provider cần tài khoản và config riêng. | Trước khi tạo hosted project hoặc nhận dữ liệu thật. |
| ADR-008 | RPC cho ghi nguyên tử, outbox và Edge cho push. Đề xuất. | Commit business state cùng sự kiện, có retry mà không giữ transaction khi gọi FCM. Cần quản lý duplicate và dead-letter. | Push SLO hoặc outbox throughput vượt runtime/quota. |

## 24. Open Technical Decisions

| Điểm còn mở | Hướng xử lý |
| --- | --- |
| IDE sync | Rabbit 2 Patch 3 portable và Gradle JDK 17 đã Sync, nhận đủ ba module và chạy Debug trên AVD. |
| Hosted Supabase dev | Singapore Free, Hosted Auth config và fixture Data API, Storage, Realtime, RPC và Edge đã qua. Hosted Email Auth đầu cuối là **DEFERRED** và phải hoàn tất khi triển khai Authentication. |
| Google Auth và App Links | Google OAuth Debug đã qua phép thử đầu cuối bằng tài khoản thử trên Android 15. Chốt App Link cho Release trong lát cắt Auth. |
| Firebase dev | JSON Debug, FCM trực tiếp, Crashlytics và Hosted Edge → FCM đã qua. Cấu hình danh tính gửi của tính năng push thuộc mốc triển khai tính năng. |
| Model nghiệp vụ | Baseline nghiệp vụ đã chốt ở mục 22 tài liệu thiết kế hệ thống. Các migration nghiệp vụ và test quyền theo lát cắt nằm ở mốc triển khai. |
| Kiểm thử rộng hơn | Mở rộng ma trận API/thiết bị ở giai đoạn sau. OAuth, Firebase và HTTPS hosted chờ cấu hình riêng. |
| Production, Maps và chi phí | Chốt provider, ngân sách, quyền riêng tư, retention, SLO và quy trình phát hành khi đến mốc phù hợp. |

Trạng thái chốt Foundation, bằng chứng kiểm thử và hạng mục hoãn được ghi tại mục 22.4.

## 25. Official References

| Chủ đề | Nguồn chính thức |
| --- | --- |
| Android Architecture, UI, Compose | [Android Architecture](https://developer.android.com/topic/architecture) · [Data layer](https://developer.android.com/topic/architecture/data-layer) · [Compose BOM](https://developer.android.com/develop/ui/compose/bom) · [Compose Compiler](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler) · [AndroidX stable](https://developer.android.com/jetpack/androidx/versions/stable-channel) |
| Build và Kotlin | [AGP 9.2 release notes](https://developer.android.com/build/releases/agp-9-2-0-release-notes) · [Studio/AGP](https://developer.android.com/studio/releases/index#android_gradle_plugin_and_android_studio_compatibility) · [Gradle](https://docs.gradle.org/9.9.3/userguide/compatibility.html) · [KGP compatibility](https://kotlinlang.org/docs/gradle-configure-project.html) · [KSP releases](https://github.com/google/ksp/releases) · [Dagger releases](https://github.com/google/dagger/releases) |
| Supabase SDK và local | [Kotlin SDK tag](https://github.com/supabase/supabase-kt/releases/tag/3.9.0) · [Kotlin SDK catalog](https://raw.githubusercontent.com/supabase/supabase-kt/3.9.0/gradle/libs.versions.toml) · [CLI releases](https://github.com/supabase/cli/releases) · [Local development](https://supabase.com/docs/guides/local-development/cli-workflows) · [Ktor engines](https://ktor.io/docs/client-engines.html) |
| Supabase security/vận hành | [RLS](https://supabase.com/docs/guides/database/postgres/row-level-security) · [Database functions](https://supabase.com/docs/guides/database/functions) · [Edge auth](https://supabase.com/docs/guides/functions/auth) · [Auth SMTP](https://supabase.com/docs/guides/auth/auth-smtp) · [Cron](https://supabase.com/docs/guides/cron) · [PostGIS](https://supabase.com/docs/guides/database/extensions/postgis) · [Backups](https://supabase.com/docs/guides/platform/backups) · [Pricing](https://supabase.com/pricing) |
| Firebase | [Android SDK releases](https://firebase.google.com/support/release-notes/android) · [FCM HTTP v1](https://firebase.google.com/docs/cloud-messaging/send/v1-api) · [Token management](https://firebase.google.com/docs/cloud-messaging/manage-tokens) · [Crashlytics](https://firebase.google.com/docs/crashlytics/android/get-started) · [Pricing](https://firebase.google.com/pricing) |
| Security và quyền riêng tư | [Android Security](https://developer.android.com/privacy-and-security/security-tips) · [OWASP MASVS](https://mas.owasp.org/MASVS/) · [Google Play user data](https://support.google.com/googleplay/android-developer/answer/10144311) · [Luật Bảo vệ dữ liệu cá nhân](https://vanban.chinhphu.vn/?classid=1&docid=214590&orggroupid=1&pageid=27160) |
| Development và release | [Docker Windows](https://docs.docker.com/desktop/setup/install/windows-install/) · [GitHub Actions](https://docs.github.com/en/actions) · [Play target API](https://support.google.com/googleplay/android-developer/answer/11926878) · [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756) · [Play testing](https://support.google.com/googleplay/android-developer/answer/14151465) |
