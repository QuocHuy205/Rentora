# Rentora — Tiến độ triển khai

## Baseline và thiết kế

Foundation đã chốt tại `69c0a4f`, kế thừa bằng chứng nghiệm thu `c57d84a`. [Biên bản Foundation](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại) · [Trạng thái Authentication hiện tại](#phase-0106--authentication-finalization) · [Phase 02 trên Dev](#phase-0206--real-data-foundation--mvp-1)

Thiết kế Android dùng trang W1 (`0:1`). Đã kiểm kê 47 frame cấp trang, đọc Design Context và ảnh tham chiếu theo nhóm màn hình. Figma có 29 biến primitive và 17 biến semantic, với Light và Dark. Giá trị primary đối chiếu lần lượt là `#285DAB` và `#8CB4F4`. Plugin API ghi nhận 0 điểm bắt đầu prototype và 0 node có liên kết prototype. Điều hướng theo đặc tả hệ thống. [Figma W1](https://www.figma.com/design/5wsmv993yjNPk9B80VtqGO/Untitled?node-id=0-1) · [Điều hướng và kiểm kê màn hình](RENTORA_SYSTEM_DESIGN.md#19-screen-inventory--navigation)

**Lộ trình trạng thái mỗi nhóm** — NOT STARTED → UI IMPLEMENTED → UI VERIFIED → MOCK FUNCTIONAL → BACKEND IMPLEMENTED → DATA INTEGRATED → TESTED → COMPLETED. `UI IMPLEMENTED` ghi nhận giao diện chính có trong mã Compose. Cột còn lại ghi các biến thể, tương tác hoặc bằng chứng vẫn cần hoàn thành. Trạng thái cao hơn cần bằng chứng chạy tương ứng.

## S01–S22

| Màn hình | Frame W1 | Trạng thái | Phạm vi có trong mã và phần cần hoàn thiện |
| --- | --- | --- | --- |
| S01 Khám phá và tìm kiếm | `40:1353`, `48:3090`, `48:2943` | DATA INTEGRATED | `search_listings` theo cursor, từ khóa trên kết quả công khai, sắp xếp và tải tiếp. Có cache công khai ngắn khi ngoại tuyến. |
| S02 Bộ lọc và địa bàn | `40:1237` | DATA INTEGRATED | Danh mục `areas` và `amenities` từ Dev, giá BIGINT có cận mở, ngày vào ở, loại phòng và diện tích. AVD áp dụng địa bàn tổng hợp. |
| S03 Chi tiết phòng và ảnh | `40:1102`, `40:1061` | DATA INTEGRATED | `listing_detail` và ảnh ký. Đã kiểm giá, cọc, phí, riêng tư, ID sai và tin bị ẩn. Tác vụ kết nối thuộc Phase 03. |
| S04 Authentication | `40:299`, `41:1482`, `41:1551`, `41:1583`, `41:1615`, `41:1651`, `48:3165`, `48:3219`, `48:3234`, `49:3290` | DATA INTEGRATED | Phiên Dev và Google OAuth Hosted PASS. Email tích hợp thật, E2E local PASS. Xem phạm vi nghiệm thu [Phase 01](#phase-0106--authentication-finalization). |
| S05 Tài khoản | `40:375`, `48:3002`, `48:2780`, `48:2817`, `48:2860`, `48:2907`, `48:3059` | DATA INTEGRATED | Hồ sơ, ảnh riêng tư, đổi mật khẩu và yêu cầu xóa dùng hợp đồng thật trên Dev. Giao diện và công tắc thông báo theo phiên. Chưa chạy Google step-up với nhà cung cấp thật. |
| S06 Phòng đã lưu | `40:162`, `48:3177` | DATA INTEGRATED | `my_favorites` và `set_favorite`. Đã kiểm lưu trùng, đồng bộ, ẩn nội dung, gỡ tin và đổi tài khoản. |
| S07 Tổng quan chủ trọ | `40:876` | DATA INTEGRATED | Chọn nhà và đọc `property_stats` theo quyền. Chi tiết thuê và tài chính chờ Phase 04. |
| S08 Nhà và phòng | `40:487`, `40:697` | DATA INTEGRATED | CRUD nhà/phòng, phiên bản, lưu trữ, quyền thành viên và tham chiếu phòng theo G02. Chuyển chủ theo OD-04a. |
| S09 Tin đăng | `40:605`, `40:787` | DATA INTEGRATED | Tạo, sửa, gắn ảnh, gửi duyệt, đọc trạng thái và lưu trữ. Pause được kiểm bằng RPC chủ nhà. Chưa kiểm riêng tất cả nhánh gửi lại từ UI. |
| S10 Inbox | `40:214` | MOCK FUNCTIONAL | AVD kiểm ba tab trống, thử lại sau lỗi, Back và giữ bộ lọc. Chuông hiện chấm theo thông báo chưa đọc của chế độ hiện tại và đọc hết thông báo làm mất chấm, giữ nguyên bộ đếm hội thoại. |
| S11 Hội thoại | `40:80` | MOCK FUNCTIONAL | AVD đã kiểm gửi lại tin lỗi, gửi tin mới, hội thoại đóng chỉ đọc và thu hồi quyền ngay khi đang mở. Khi thu hồi, màn hình ẩn nội dung, tác vụ và bản nháp, đồng thời mục trao đổi biến mất khỏi Inbox. |
| S12 Lịch xem | `40:2`, `41:2079` | MOCK FUNCTIONAL | Đề xuất giờ, xác nhận, đổi lịch, hủy, xung đột, hoàn thành, vắng mặt và hết hạn. AVD kiểm giờ trùng giữ đề xuất, vắng mặt và hết hạn bỏ thao tác cũ. Lịch đã xác nhận hủy được và giữ trạng thái khi quay lại danh sách. |
| S13 Yêu cầu thuê | `41:1952`, `41:2135` | MOCK FUNCTIONAL | AVD kiểm gửi, duyệt, rút, từ chối, hết hạn và chặn tạo hồ sơ cho phòng còn phân bổ. JVM kiểm từ chối quyết định dựa trên trạng thái cũ. |
| S14 Hồ sơ thuê | `41:2196` | MOCK FUNCTIONAL | AVD kiểm về Tổng quan bằng nút Quay lại, phiên bản điều khoản v1.2 ở P.302 và trạng thái giữ P.301 trước bàn giao. Đã kiểm tạo từ yêu cầu, mở đúng hồ sơ khách ngoài, từ chối dùng lại lời mời và lọc hồ sơ theo quyền từng nhà. |
| S15 Điều khoản, giữ phòng và bàn giao | `41:2278` | MOCK FUNCTIONAL | AVD đã kiểm hai bên xác nhận bàn giao P.301 và P.102 quay về trạng thái hết hạn khi giữ phòng kết thúc. Giữ lại P.102 tạo mốc mới, đề xuất cũ vẫn hết hạn. JVM kiểm từ chối xác nhận sai phiên bản và điều kiện bàn giao. |
| S16 Điện nước và kỳ thu | `41:2342` | MOCK FUNCTIONAL | AVD chặn chỉ số thấp hơn hiện tại, giữ mốc đầu kỳ qua nhiều lần nhập và chuyển mốc sau phát hành. Khi thay công tơ P.302, cùng kỳ giữ 20 kWh ở đồng hồ cũ và tính riêng 10 kWh từ mốc 0 ở đồng hồ mới. JVM kiểm cả trùng kỳ và hóa đơn nháp. |
| S17 Hóa đơn, khoản thu và tiền cọc | `41:1677` | MOCK FUNCTIONAL | AVD đã kiểm báo chuyển tiền với cả ảnh và PDF mẫu, chủ trọ thấy loại chứng từ, ghi nhận thực nhận và đảo khoản có lý do. Sổ cọc chặn hoàn quá dư, ghi phương thức và đảo qua bút toán riêng. JVM kiểm quyền, số dư và việc gửi lặp. Bản mẫu giữ loại chứng từ trong hồ sơ chờ đối chiếu. |
| S18 Bảo trì | `41:1800` | MOCK FUNCTIONAL | AVD kiểm người thuê giữ bản nháp sau khi đóng trình chọn ảnh, đính kèm ảnh, thấy ảnh trên phiếu đã gửi và hủy kèm lý do. Chủ trọ tiếp nhận, xử lý, phản hồi, hoàn thành, mở lại rồi đóng phiếu. Ca JVM từ chối thao tác trên phiên bản cũ và hồ sơ ngoài phạm vi. |
| S19 Gia hạn, trả phòng và đối soát | `43:8`, `41:1876`, `43:84` | MOCK FUNCTIONAL | Trước khi gửi gia hạn P.302, hiện số ngày còn lại, phiên bản kế tiếp, ngày kỳ mới và giá thuê/cọc hiện tại. AVD kiểm ngày trả phòng định dạng Việt Nam, chỉ số cuối kỳ, hai số dư riêng theo AC-11, căn cứ khách ngoài và lịch sử các phiên bản đối soát. |
| S20 Thông báo | `41:2008` | MOCK FUNCTIONAL | Inbox cá nhân, đánh dấu đã đọc, mở hóa đơn, bảo trì và bàn giao tại đúng bản ghi. AVD đã kiểm thông báo hội thoại cũ và thông báo P.302 bị chặn khi quyền tương ứng bị thu hồi. Chủ trọ giữ grant tài chính mở đúng hóa đơn P.302. |
| S21 Báo cáo và xác minh | `40:1009`, `49:3248` | DATA INTEGRATED | Đã kiểm biểu mẫu báo cáo, gửi trùng, lịch sử, tải chứng từ tổng hợp và gửi xác minh nhà. Xử lý kiểm duyệt thuộc S22. |
| S22 Tác vụ moderator | Chưa có frame công khai cho ứng dụng | NOT STARTED | Queue/case, chứng cứ, step-up và audit là contract kiểm duyệt trong giai đoạn backend. Phạm vi MVP không có phân hệ moderator công khai hoặc Admin Web hoàn chỉnh. |

## Checkpoint bàn giao

| Checkpoint | Trạng thái | Bằng chứng hoặc điều kiện hoàn tất |
| --- | --- | --- |
| 1. Project & Figma Audit | Hoàn thành lượt kiểm kê | Đã đối chiếu mã nền tảng, tài liệu và W1. Bảng S01–S22 ghi phạm vi và khoảng trống. |
| 2. Design System Implementation | Hoàn thành phạm vi UI | Theme sáng/tối, Inter, token, biểu tượng, nút, trường, phản hồi, thanh điều hướng và rail dùng chung qua `:core:designsystem`. AVD kiểm thành phần ở các chiều rộng, cỡ chữ và chế độ trợ năng nêu bên dưới. |
| 3. MVP 1 UI Implementation | Đã triển khai | S01–S09 và S21 có đủ màn trong phạm vi UI. AVD đã chạy luồng tìm phòng, xác thực mô phỏng, lưu, quản lý tin và xác minh. |
| 4. MVP 2 UI Implementation | Đã triển khai | S10–S13 và S20 có đủ màn trong phạm vi UI. AVD kiểm luồng cả hai vai trò, lỗi và quyền truy cập khi quay lại từ thông báo. |
| 5. MVP 3 UI Implementation | Đã triển khai | S14–S19 có đủ màn trong phạm vi UI. AVD kiểm luồng chính và các trạng thái nghiệp vụ mẫu nêu trong bảng. |
| 6. UI Integration with Mock Data | Đã triển khai | AVD chạy điều hướng liên màn ở ba MVP, deep link Debug tới tin công khai và phản hồi khi ID lạ. Android App Links thuộc giai đoạn tích hợp. |
| 7. UI Quality Assurance | PASS | Đối chiếu đủ 47 frame W1 với ảnh AVD. Kiểm sáng/tối, chiều rộng 360/390/412/664dp, cỡ chữ 130%, tắt hiệu ứng, bàn phím và TalkBack. |
| 8. UI Implementation Complete | UI IMPLEMENTATION COMPLETE | Đủ phạm vi S01–S21 cho ba MVP. Các luồng mẫu chính và trạng thái quan trọng đã chạy trên AVD. APK Debug build đạt, 82 unit test đạt, lint 0 lỗi, và bộ đếm log Android của Rentora Debug ghi 0 crash và 0 ANR trong lượt kiểm. |
| 9. Database & Backend Implementation | DB-09 LOCAL PASS. Hosted Dev PARTIAL ở vận hành lịch | Hosted đã áp 59/59, parity 144 hợp đồng và 12 nhóm nghiệm thu Hosted đạt. Authentication Integration có thể bắt đầu trên Dev. Lịch worker và gửi live còn ngoài nghiệm thu. [DB-09](#db-09--backend-integration-acceptance) · [Kết quả Hosted](#hosted-auth-recovery-va-trien-khai) |
| 10. Authentication Integration | Phase 01 đạt điều kiện tích hợp Dev. Nghiệm thu toàn phần PARTIAL | [AUTH-04 và kiểm thử](#phase-0106--authentication-finalization) · [Kế hoạch Authentication](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md) |
| 11. Real Data Integration | Phase 02 PASS trên Dev, Phase 03 GO | [MVP 1 và nghiệm thu](#phase-0206--real-data-foundation--mvp-1) · [Kiến trúc và phạm vi tiếp theo](RENTORA_REAL_DATA_INTEGRATION_PLAN.md) |
| 12. FCM & Realtime Integration | Chưa bắt đầu | Kiểm subscription, token, điều hướng và quyền người nhận với dữ liệu nghiệp vụ. Kế thừa bằng chứng fixture Foundation. |
| 13. Functional Testing | Chưa bắt đầu | Nghiệm thu AC-01–AC-12 trên chức năng thật, nhiều vai trò và trường hợp xung đột. |
| 14. Security & Performance Review | Chưa bắt đầu | Kiểm quyền liên tài khoản/nhà, thông tin riêng tư, secret, cache, lỗi mạng, hiệu năng và trợ năng. |
| 15. Application Finalization | Chưa bắt đầu | Kiểm đủ chức năng và chất lượng, đóng gói APK Debug, cập nhật hướng dẫn vận hành và ghi hạn chế còn lại. |

## DB-01 — Backend Pre-Implementation Audit

**PASS audit · 16/12/2026 · baseline `377055d`.** Đã đối chiếu năm tài liệu nền, cấu hình Supabase, fixture Foundation, model/repository/mock và test nghiệp vụ. Chưa có migration nghiệp vụ; chưa triển khai hoặc nghiệm thu backend thật. S01–S21 vẫn MOCK FUNCTIONAL, S22 vẫn chưa triển khai và chỉ có phạm vi backend. Kế thừa Foundation/UI QA cùng 82 unit test, không chạy lại.

[Kế hoạch database](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md) map đủ MVP/S01–S22, grants/RLS, invariant, transaction và roadmap DB-02–DB-09. Các điểm cần chốt trước nhóm bị ảnh hưởng: ma trận capability thành viên (G02), hồ sơ draft chưa hold trong mock so với start_tenancy có hold của đặc tả (G06), và chính sách billing OD-05a. Hosted default ACL/role helper cần inventory trước migration đầu; audit này không gọi cloud hoặc thay dữ liệu.

**Tiếp theo: DB-02 — Security baseline & identity**, theo checklist §7 của kế hoạch: inventory quyền `public`/`api`, private schemas/command roles, account/profile và test local riêng. Chưa bắt đầu DB-02 trong lượt audit. Hosted Email Auth E2E giữ DEFERRED tới Authentication; không hạ yêu cầu Confirm email.

Kiểm tra tài liệu: Git diff/whitespace, liên kết file local và Gitleaks cho hai tài liệu thay đổi; không thay Android, config, migrations hay fixture. Không push GitHub. Kết quả và commit local được ghi trong báo cáo DB-01.

## DB-02 — Security Baseline & Identity

**Kết quả tại `8dfcbc4` · 16/12/2026: PARTIAL, implementation/test local PASS; Hosted security inventory BLOCKED.** Blocker inventory đã được xử lý trong [lượt preflight tiếp nối](#db-02--hosted-preflight-read-only); bằng chứng dưới đây giữ lịch sử nghiệm thu local. Foundation CLOSED và UI MOCK FUNCTIONAL giữ nguyên; chưa nối Android Auth/repository hoặc triển khai nhà/thuê/tài chính.

Chuỗi migration tại [supabase/migrations](supabase/migrations): `20261216000100` security/identity/bootstrap/RLS/RPC/audit/key/outbox; `00200` Auth reader policies; `00300` api namespace USAGE cho anon, không mở identity; `00400` kiểm lại status sau chờ khóa; `00500` envelope RPC/replayed theo đặc tả. Thực hiện forward-only, không reset database. [Contract cụ thể](RENTORA_SYSTEM_DESIGN.md#162-mvp-1--identity-khám-phá-quản-lý-tin-và-báo-cáo)

| Hạng mục | Trạng thái và bằng chứng thực tế |
| --- | --- |
| Inventory trước migration local | PASS. Hai project riêng rentora-db02-a/b, PostgreSQL 17.12, creator postgres. public có default table Dxtm và sequence UPDATE cho anon/authenticated; schema private/api không có trong database trống. Có inventory role/function/ACL; lane b còn đo fixture trước migration. [SQL read-only](supabase/tests/db02/inventory.sql) |
| RLS/grants/helper/default privileges | PASS. [security.sql](supabase/tests/db02/security.sql) đạt trên cả hai local: RLS 6 bảng; role không login/bypass/sở hữu bảng; fixed search_path; client không đọc Auth ID/system roles hoặc direct DML/DDL/TRUNCATE; không SET ROLE sang role helper/lệnh. Test dùng session_user authenticator với role anon/authenticated. Probe object mới bằng creator postgres xác nhận không còn mọi table privilege kể cả TRUNCATE/MAINTAIN, sequence SELECT/UPDATE/USAGE, function EXECUTE cho client; rollback probe. |
| Identity/API regression | PASS. [identity.mjs](supabase/tests/db02/identity.mjs): **11 nhóm đạt trên mỗi lane**, dùng GoTrue password login và JWT thật qua PostgREST; A/B cách ly, metadata đổi mode/role không cấp quyền, JWT sửa payload bị 401; bootstrap verified/confirmation một lần; unverified không có account. Admin confirmation là fixture, không phải Email E2E. |
| Version/transaction/concurrency/lifecycle | PASS trong 11 nhóm trên: same-key replay một commit/audit, khác payload 409, stale version 409, hai key tranh version chỉ một thắng; rollback không lưu profile/key/audit/job; retry key được. Restriction trong lúc RPC chờ account lock trả 403 và không ghi. Cùng JWT mất quyền sau restriction/ban/bỏ verification/thu hồi session; Auth ID không đổi, closed không rebind, audit không UPDATE/DELETE. |
| Deletion contract | PASS local. Confirm bắt buộc; stale AMR dù iat mới và recovery-only đều PT403 STEP_UP_REQUIRED trong SQL context authenticated. Fresh password JWT qua API tạo một job/pending, replay envelope giữ kết quả committed và cờ replayed, profile write bị chặn. Không purge; Auth user còn tồn tại cho tới cleanup tổng hợp. OAuth/Android reauth integration chưa kiểm trong DB-02. |
| Tái lập và tương thích Foundation | PASS. Lane a áp tiến dần; lane b từ database chưa có business migration, có fixture gốc, áp chuỗi versioned migration. Migration up lần sau applied=[] trên cả hai. **20** định nghĩa relation/function/policy fixture có fingerprint `106833eaceae2a76f9f4f7ffce2bf2a9` giữ nguyên qua DB-02; anon vẫn gọi được projection fixture. [Fingerprint SQL](supabase/tests/db02/foundation-fingerprint.sql). Không sửa hoặc chạy lại bộ nghiệm thu Foundation. |
| Hosted Dev | BLOCKED. CLI projects list xác nhận Rentora-Dev ref mzrzxqsmdwnvkjgwejve, Singapore, PostgreSQL 17.12 nhưng status INACTIVE; db query --read-only trả `DbQueryUnexpectedStatusError`, HTTP 400: “Database is possibly not accessible at the moment”. Không resume project, cấp grant, đổi exposure hoặc apply lên Hosted. Schema/default/function ACL và helper prerequisite Hosted **NOT VERIFIED**; phải hoàn tất trước mọi Hosted apply. |
| Cleanup | PASS local: mỗi lane còn 0 Auth user có email tổng hợp db02-…@example.test, account đã đóng/unlink và giữ lịch sử bất biến. Không xóa account/history để giả DB trống. Dừng đúng hai stack thử, giữ volume; không thay stack Foundation. |

Lệnh kiểm: `run.ps1 -Action Start/Test -Lane a`; `run.ps1 -Action Start/Test -Lane b -WithFoundation`; SQL catalog bổ sung trên cả hai; Node syntax/PowerShell parse; Git diff/secret scan trước commit. [Hướng dẫn chạy](README.md#backend-nghiệp-vụ--db-02-local). Không chạy Gradle/AVD/UI QA trong DB-02.

Quyền hẹp trên auth schema được quản trị local cấp ngoài migration vì migration role không quản trị schema provider. Các default ACL của provider creator supabase_admin giữ nguyên, không được dùng role đó tạo object nghiệp vụ mà bỏ qua inventory. [Quyết định kỹ thuật DB-02](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#9-cập-nhật-kỹ-thuật-db-02-16122026)

**Còn lại tại thời điểm `8dfcbc4`:** inventory Hosted và review prerequisite/exposure; đã hoàn tất phần đọc ở lượt tiếp nối bên dưới. Hosted apply/runtime vẫn chưa chạy. Tiếp theo DB-03 — Property & permission scope sau khi chốt G02; G06/OD-05a giữ đúng checkpoint. Hosted Email Auth E2E vẫn DEFERRED tới Authentication.

## DB-02 — Hosted Preflight (read-only)

**PASS inventory · 16/12/2026 (UTC+07).** Chủ dự án resume thủ công; CLI xác nhận Rentora-Dev ACTIVE_HEALTHY, ref mzrzxqsmdwnvkjgwejve, Singapore, PostgreSQL 17.12. Endpoint khớp cấu hình Dev. Blocker INACTIVE của lượt 8dfcbc4 đã hết.

Các SELECT catalog chạy bằng `db query --remote=… --read-only`: current_user/session_user=supabase_read_only_user, transaction_read_only=on. `projects list` và `config diff` chỉ đọc; chỉ trích metadata quyền và cấu hình API, không lưu raw output/credentials. Role đọc quản trị có BYPASSRLS: không dùng kết quả này để tuyên bố client RLS đã PASS trên Hosted. Không đọc hàng người dùng, thử DDL, deploy hoặc thay dữ liệu/cấu hình; không khởi động local hoặc chạy lại test Foundation/UI.

| Phạm vi | Kết quả thực tế |
| --- | --- |
| History/schema/grants api | Không có supabase_migrations.schema_migrations hoặc namespace supabase_migrations. private/api và 3 identity role chưa tồn tại; public/private/api không có table/view/sequence. Chưa có explicit api grants/RPC DB-02 để kiểm runtime; đây là baseline trước deploy. |
| Exposure so với local | Hosted public + graphql_public, max_rows 1000; không có override exposure trong pg_db_role_setting. Root local public/100, cluster DB-02 đã test api-only. Chưa thêm api Hosted. |
| Schema/default ACL | Client USAGE public/graphql_public/auth, không CREATE. postgres public table defaults còn Dxtm cho client; sequence defaults không còn client grant, khác local trước DB-02. Global function default còn PUBLIC EXECUTE. supabase_admin defaults vẫn rộng. Local đã harden creator postgres; không áp thay đổi nào lên Hosted. |
| Existing functions | public.rls_auto_enable SECURITY DEFINER, pg_catalog search_path, PUBLIC EXECUTE, return event_trigger; ensure_rls chỉ tác động public khi DDL. graphql_public.graphql là invoker có client EXECUTE. Không coi các hàm này là helper DB-02; giữ nguyên. |
| Roles/Auth prerequisites | anon/authenticated không login/bypass/superuser; 10 cặp membership/SET tới role đặc quyền đều false. auth.users/sessions RLS bật, không policy, client không SELECT. postgres có SELECT grant option, REFERENCES/TRIGGER nhưng không phải owner Auth, không có USAGE grant option schema auth; auth.uid/jwt invoker có PUBLIC EXECUTE hiện hữu. Cần quản trị schema cấp quyền hẹp cho helper khi deploy. |

[Kế hoạch §10](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#10-db-02-hosted-preflight--pass-inventory-16122026-utc07) ghi inventory chi tiết và prerequisite: đúng migration creator, harden defaults/explicit grants, admin cấp auth USAGE/EXECUTE cho hai role runtime, review DDL quyền provider, thêm exposure api sau khi cấu hình quyền đầy đủ. Không expose private hoặc cấp bypass để xử lý quyền.

**Kết luận:** phần pending read-only inventory hoàn tất; local PASS được kế thừa. Hosted migrations, role/helper grants và kiểm runtime sau deploy vẫn **NOT RUN**, cần lượt triển khai riêng. Chưa xác nhận Hosted backend PASS. DB-03 local tiếp theo cần chốt G02, không cần lặp DB-01. Đợt này chỉ đổi tài liệu, kiểm diff/liên kết/secret scan và tạo commit local, không push.

## DB-03 — Property & Permission Scope

**PASS local · baseline c906a7d. G02 RESOLVED** theo [ma trận trong đặc tả](RENTORA_SYSTEM_DESIGN.md#154-g02--ma-trận-quyền-nhà-đã-chốt-tại-db-03). Ba capability rooms/listings/finance tách riêng theo nhà; canViewFinance là quản lý tài chính, không read-only. Owner quản trị thành viên/nhà/chuyển chủ, không có quyền manager chung hoặc quyền từ mode. Chưa có listings/tenancy/billing/Android integration trong đợt này.

| Phạm vi | Bằng chứng thực tế |
| --- | --- |
| Migration | `20261216000600` catalog/property/membership/room/transfer/RLS/read projections/audit; `00700` typed mutation RPC và internal policy engine; `00800` delegation EXECUTE từ đúng owner helper DB-02; `00900` scoped keyset read pages và function defaults của actual creator property_read. [Migration](supabase/migrations) |
| Môi trường / tái lập | Hai project riêng rentora-db03-a/b, API 55631/55731. Lane a áp 5 migration DB-02, có verified identity/profile trước upgrade và so hash dữ liệu giữ nguyên; lane b áp đủ **9 migration** từ database mới. `migration up` cuối applied=0. Không reset database. Root config/fixture Foundation giữ nguyên. |
| SQL security | [security.sql DB-03](supabase/tests/db03/security.sql) và bộ SQL DB-02 đạt trên cả hai lane. RLS đủ 6 bảng mới, role NOLOGIN/NOINHERIT/NOBYPASSRLS không sở hữu bảng, fixed search_path, no client direct DML/table read/generic dispatcher/SET ROLE. Kiểm actual helper EXECUTE, profile reader không đọc phone, catalog inactive và lineage cycle. Context kiểm anon/authenticated dùng session authenticator. |
| JWT / capability / isolation | [property.mjs](supabase/tests/db03/property.mjs) đạt **15 nhóm mỗi lane**: 8 tổ hợp capability độc lập; cùng JWT có grant khác nhau ở hai nhà; creator/owner của nhà khác không đọc/sửa chéo; full room/address cần rooms, listings chỉ reference, finance không mở rooms/listings; roster không Auth UID/phone. Manager không quản trị membership hoặc tự sửa role/grant. |
| Lock và revoke | JWT cũ mất quyền ngay; replay sau revoke bị từ chối. Giữ property lock rồi revoke khi RPC chờ: RPC kiểm lại sau khóa, không ghi phòng/audit/key. Hai update cùng version chỉ một thắng; room code chuẩn hóa unique và state/version được kiểm. |
| Owner / transfer | Owner pointer FK composite deferred + partial unique giữ đúng một owner khi commit; privileged SQL tạo hai owner, bỏ owner hoặc ghép membership khác nhà đều bị constraint từ chối. TOTP enroll/challenge/verify **thật trên Auth local** cấp signed AAL2 cho hai bên; không sửa claim để đạt ca positive. Owner AAL1 và recipient JWT AAL1 bị chặn; manager có cả ba grant và AAL2 vẫn không chuyển chủ. Recipient đúng ID/version mới accept; stale proposal, wrong party, concurrent accept/replay và cancel-vs-accept đều đạt. Chủ cũ revoke hoặc manager theo đúng cờ explicit; lịch sử intent/membership được giữ. |
| Archive / rollback / FK | Composite FK audit property/room và transfer/property được thử chéo nhà. Lỗi sau RPC rollback room/property/owner/key/audit; key retry được. Archive property atomically archive rooms và cancel pending; room archive đúng cap/version. Create room đồng thời archive không để active child. Marker dependency trong transaction rollback xác nhận fail-closed archive guard, không tạo schema listing nghiệp vụ. |
| Pagination | Tất cả scoped collection dùng items/next_cursor/fetched_at, UUID keyset default 20/max 50. Đã kiểm cursor không lặp room và limit sai bị 422; không còn overload unpaged. |
| DB-02 regression | **11 nhóm đạt mỗi lane** trên nguyên suite identity, chỉ mở allowlist localhost/project-name để chạy trong DB-03. Bootstrap, metadata/privilege deny, RLS, version/idempotency, account restriction, session/recovery gate và deletion job không bị regress. Không chạy lại Foundation/UI hoặc Hosted preflight. |
| Cleanup | Owner archive property của lượt cuối qua RPC trước khi đóng/unlink synthetic account và dọn Auth user của lượt đó. Kiểm cuối mỗi lane ghi nhận 9 migration, 0 Auth user tổng hợp còn lại và 0 owner pointer sai. Cả hai stack DB-03 đã dừng với volume và lịch sử business/audit được giữ. |

TOTP chỉ bật trong config của hai project thử dưới .rentora-local; không bật/tắt Confirm email, thay root config hoặc Auth Hosted. Một lỗi thực tế đã sửa: migration creator có EXECUTE helper nhưng không GRANT OPTION nên GRANT có thể không hiệu lực; migration 008 cấp từ owner identity_read, có assertion catalog và API chứng minh. Không dùng bypass hoặc grant schema auth cho property roles để che lỗi.

**Giới hạn/mốc sau:** chưa import địa bàn thật, chưa nối UI/mock/repository; giá/cọc trên room form ghép từ listing ở DB-04/Data Integration. DB-04 phải thay archive guard để xét listing; DB-06/07/08 phải bổ sung phân bổ/occupancy/nghĩa vụ bất biến theo đặc tả. OD-04a chứng cứ quyền sở hữu thực tế vẫn trước pilot. G06/OD-05a/Email E2E giữ nguyên checkpoint, không chặn kết quả local DB-03. Hosted deployment/runtime **NOT RUN**; toàn bộ prerequisite §10 kế hoạch và preflight c906a7d được giữ, không truy cập lại Hosted.

Lệnh: [run.ps1](supabase/tests/db03/run.ps1) Start/Test lane a với Upgrade; Start/Test lane b full chain; kiểm syntax Node/PowerShell, diff/liên kết/secret scan trước commit. Không Gradle/AVD. **Tiếp theo DB-04**, không mở rộng sang giai đoạn đó trong lượt DB-03.

## DB-04 — Publication, Media & Moderation

**PASS local** tại baseline f613bc1. Năm migration `20261217001000`–`20261217001400` thêm schema, marketplace, moderation, media/avatar/archive và guardrail quyền/giới hạn ký. `finalize-media` và `get-media-url` chạy trên Edge Runtime với Storage thật. [Contract](RENTORA_SYSTEM_DESIGN.md#1621-db-04--publication-media-và-moderation)

| Phạm vi | Bằng chứng thực tế |
| --- | --- |
| Môi trường và migration | Local rentora-db04-a/b, cổng API 55831/55931. A áp 9 migration DB-02/03 và bảo toàn hash property/owner có dữ liệu trước upgrade, rồi áp DB-04. B áp chuỗi trên database mới. Hai lane áp tiếp guardrail `01400`, và `migration up` cuối báo 0 pending. |
| SQL và API | SQL catalog DB-04 + **14 nhóm API/security mỗi lane**. Scope G02 tách listings, anon published-only, allowlist, giá biết/không biết, cursor ký và ổn định, favorites marker, review sau edit và expiry, duplicate/replay. SQL role anon/authenticated và JWT thật qua PostgREST. |
| Storage và Edge | Upload scope/path/expiry/quota, chặn đọc trực tiếp, overwrite/copy/delete, FK attachment và staged asset chưa ready. Edge kiểm byte/MIME, loại marker metadata PNG và EXIF/comment JPEG. PDF giữ nguyên byte và đọc qua URL tải chứng cứ có scope. Avatar version/FK và upsert profile giữ contract DB-02. URL mới bị từ chối sau pause, expiry hoặc thu hồi quyền tương ứng. Kiểm giới hạn ký 429. |
| Moderation và badge | TOTP local cấp AAL2 thật. AAL1, moderator khác scope và self-moderation bị từ chối. Báo cáo dedupe, queue/claim đúng case, chứng cứ riêng, quyết định immutable. Badge hết hạn, stale revision và đổi owner đều rút khỏi public projection. |
| Transaction và tích hợp | Rollback không để audit/key rời, retry giữ kết quả. Archive đồng thời publication chốt listing archived. Phòng đổi diện tích qua DB-03 làm tin quay về review và chống duyệt version cũ. Archive nhà và listing rollback cùng nhau. Test guard DB-03 dùng version hiện hành và xác nhận mã ARCHIVE_GUARD_UPGRADE_REQUIRED để tránh nhầm với stale version. |
| Regression | SQL DB-02/03 cùng **11 nhóm DB-02** và **15 nhóm DB-03** đạt trên mỗi lane với schema hoàn chỉnh. Lượt sửa JPEG cuối kiểm lại 14 nhóm DB-04 trên cả hai lane. Foundation, UI và Hosted preflight kế thừa bằng chứng trước đó. |

Phát hiện trong lúc kiểm tra mã encoder. `jpeg-js` có thể ghi lại EXIF và comment nếu nhận nguyên object decoder. Bản cuối chuyển riêng pixel và kích thước, với fixture JPEG tổng hợp xác nhận marker vắng mặt trong bản tải qua signed URL. [Mã encoder](https://raw.githubusercontent.com/jpeg-js/jpeg-js/v0.4.4/lib/encoder.js)

Giới hạn dev và các mốc còn lại nằm trong [kế hoạch §12](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#12-db-04--publication-media--moderation). OD-01a/OD-02a giữ cổng pilot cho bản đồ và quy trình chứng cứ/badge. DB-09 xử lý lịch expiry, retention, cleanup original/staged/rejected/orphan và giải phóng quota. Hosted deployment/runtime **NOT RUN**. DB-05 là checkpoint tiếp theo.

Lệnh tái lập nằm trong [runner DB-04](supabase/tests/db04/run.ps1). Cleanup dùng Storage API cho path tổng hợp của lượt, archive nhà và đóng/unlink đúng test account. Kiểm cuối mỗi lane ghi nhận 14 migration, 0 Auth user tổng hợp, 0 Storage object trong ba bucket DB-04 và 0 listing published. Cả hai stack đã dừng và giữ volume lịch sử nghiệp vụ/audit.

## DB-05 — Communication & Event Infrastructure

**PASS local** từ baseline `5cd1190`. Chín migration `20261218001500`–`20261218002300` thêm inbox/outbox và installation, conversation/message, viewing slot, rental request, moderation đích message, private Broadcast và các guardrail. [Contract và chính sách](RENTORA_SYSTEM_DESIGN.md#1631-db-05--contract-local-của-kết-nối-và-sự-kiện)

| Phép kiểm | Bằng chứng |
| --- | --- |
| Reproducibility | `rentora-db05-a` nâng cấp từ 14 migration DB-04. Hash listing/report/favorite/owner tổng hợp khớp sau nâng cấp. `rentora-db05-b` áp từ database mới. Mỗi lane kết thúc ở 23 migration và `migration up` báo 0 pending. |
| DB-05 SQL và API | Mỗi lane đạt SQL catalog/RLS cùng **15 nhóm API/runtime**. JWT thật qua Data API, ID/seq đồng thời, cursor đọc/catch-up, expiry, hẹn kề/chồng, rollback khi đổi lịch, approve/withdraw race. Kiểm schema chưa có allocation/tenancy sau approve. AAL2 TOTP thật cho case evidence và quyết định immutable. |
| Inbox, outbox và Realtime | Lỗi cưỡng bức ở constraint trigger cuối transaction rollback business, audit, operation key, inbox và outbox. Retry cùng key chỉ có một event. Kiểm claim song song, lease hết hạn, stale ack và revoke binding. WebSocket thật chặn public join và client publish, chặn topic chéo user/thread. Server gửi đủ ba trường invalidation. Reconnect bắt kịp từ seq, JWT cũ mất quyền sau chuyển chủ ở API lẫn join mới. |
| Hồi quy | Trên mỗi lane, SQL DB-02/03/04 cùng **11 + 15 + 14 nhóm** tương ứng đều đạt. Sau migration giới hạn đóng hội thoại theo archive, chạy lại toàn bộ DB-05 trên hai lane. Ca riêng xác nhận `out_of_service` dừng intake và giữ hội thoại đang trao đổi, còn archive đóng hội thoại và giữ lịch sử. |
| Cleanup | Hai lane có 0 Auth user tổng hợp, 0 Storage object ở các bucket DB-04, 0 listing published, 0 installation active, 0 job pending/leased. Giữ volume và lịch sử nghiệp vụ/audit. |

Đã sửa lỗi kiểm token PostgreSQL bằng kiểm độ dài byte riêng với tập ký tự. Lỗi ACL khi report message được xử lý bằng helper khóa có scope và role sở hữu quyền conversation. [Runner DB-05](supabase/tests/db05/run.ps1)

Hosted deploy/runtime **NOT RUN**. DB-09 và OD-07a giữ live FCM, consent/danh mục push và worker vận hành. OD-03a giữ lead time/giờ khóa lịch trước pilot. **Tiếp theo DB-06** sau khi chốt G06, hoàn tất contract G03/G04 phần thuê và gắn conversion với hold, occupancy và archive guard. [Kế hoạch DB-05/06](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#13-db-05--communication--event-infrastructure)

## DB-06 — Tenancy, Holds & Handover

**PASS local** từ baseline `97ae6b9`. Chín migration `20261219002400`–`20261219003200` và Edge `finalize-media` hỗ trợ nghiệp vụ thuê và chứng cứ. G06 chốt draft cục bộ. Manifest G03/G04 định nghĩa persistence, chữ ký, actor, lỗi và grant của DB-06. [Contract DB-06](RENTORA_SYSTEM_DESIGN.md#1641-db-06--contract-và-persistence)

| Phép kiểm | Bằng chứng |
| --- | --- |
| Migration | `rentora-db06-a` có dữ liệu request approved, listing và owner từ baseline DB-05 trước khi áp DB-06. Hash khớp khi tiếp tục nâng cấp sau lỗi quyền schema Auth. `rentora-db06-b` bắt đầu bằng database mới. Mỗi lane đạt 32 migration, lượt cuối 0 pending. |
| Scope và link | SQL catalog/RLS cùng **12 nhóm API/Storage/Realtime trên mỗi lane**. Kiểm 8 tổ hợp G02, FK chéo nhà, unauth/unlinked, JWT cũ mất quyền replay và cấp URL. Claim kiểm email Auth hiện tại, hết hạn, revoke, cùng key replay và cạnh tranh một lần nhận. |
| Hold và điều khoản | Hai start cạnh tranh chỉ một thành công. Hold thất bại giữ request approved. Range kề hợp lệ. Release/expire giữ history và rehold cùng tenancy. Confirmed sống qua deadline cũ. Offer và acceptances bất biến, có kiểm hash/version/side. |
| Bàn giao và sự kiện | Linked cần hai bên hiện hành, khách ngoài cần PDF đã kiểm riêng theo tenancy/purpose. Người cũ còn ở sau mốc kết thúc kế hoạch chặn activation tiếp theo. Race với archive và lỗi sau outbox cho thấy occupancy, hai chỉ số, confirmation, audit và event cùng commit hoặc rollback. WebSocket thật chỉ truyền ID/kind/version và kiểm scope người nhận. |
| Hồi quy | Mỗi lane đạt SQL DB-02–05 và **55 nhóm** hồi quy, gồm 11 DB-02, 15 DB-03, 14 DB-04, 15 DB-05. DB-02 kiểm quyền cột email mới chỉ dành cho identity helper. DB-05 trên schema mới xác minh approval vẫn chưa tạo tenancy. |
| Cleanup | Mỗi lane có 0 Auth user thử, 0 Storage object ở các bucket nghiệp vụ, 0 hold/confirmed, 0 occupancy, 0 job pending/leased, 0 installation active và 0 listing published. Giữ lịch sử nghiệp vụ/audit. |

Các lỗi phát hiện khi chạy local đã được sửa, gồm quyền row lock thiếu, policy làm snapshot hết hạn trả lỗi sai, và PDF tenancy chưa có trong allowlist Edge. [Runner DB-06](supabase/tests/db06/run.ps1)

Hosted deploy/runtime **NOT RUN**. OD-04a giữ phê duyệt chứng cứ thật. DB-09 giữ kênh giao invite và worker. **Tiếp theo DB-07** sau khi chốt OD-05a, đặc tả kỳ thu/công tơ và quyền finance. DB-07 kế thừa accepted agreement, meter/readings ban đầu và guard archive. [Kế hoạch DB-06/07](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#14-db-06--tenancy-holds--handover)

## DB-07 — Billing, Actual Receipts & Deposits

**PASS local** cho trường hợp agreement DB-06 diễn đạt được, từ baseline `80d7654`. Chín migration `20261219003300`–`20261219004100` triển khai schema, meter history, invoice, actual receipt, sổ cọc, chứng từ/events, audit và guardrail. Edge `finalize-media` xác thực ảnh/PDF theo mục đích payment proof. [Quy tắc OD-05a và manifest G03/G04](RENTORA_SYSTEM_DESIGN.md#1642-db-07--quy-tắc-và-contract-tài-chính)

| Phép kiểm | Bằng chứng |
| --- | --- |
| Tái lập | `rentora-db07-a` áp 32 migration DB-06 trước, đối chiếu fingerprint khớp của tenancy active, agreement accepted/hash, handover và opening readings sau áp DB-07. `rentora-db07-b` bắt đầu từ database mới. Hai lane kết thúc 41 migration và kiểm 0 pending. |
| Kỳ thu và công tơ | Tháng 28/29/30/31 ngày, leap year và qua năm. Kiểm phí cố định/khoán, 20 + 10 kWh khi thay meter, boundary cùng ID giữa hai kỳ, HALF_UP mỗi dòng, overflow dòng/tổng. Nguồn đổi dù tổng bằng nhau vẫn làm draft stale. Void/reissue giữ snapshot cũ và một hóa đơn hiệu lực. |
| Khoản thực thu và cọc | Hai phiên tranh issue, duyệt cùng claim, ghi tiền thực nhận và hoàn cọc. Claim giữ nguyên outstanding đến khi post. Overpayment, reversal lặp, hoàn/đảo làm âm cọc bị chặn. Đảo giữ bản gốc. Code kiểm snapshot/ledger immutable qua SQL và rollback sau ghi audit/outbox. Archive chặn nghĩa vụ còn treo và chặn đảo thực thu sau archive. |
| Scope và hồi quy | Mỗi lane đạt SQL/RLS, **14 nhóm DB-07** qua JWT, Data API, Storage/Edge và Realtime, cùng **67 nhóm DB-02–06** (11 + 15 + 14 + 15 + 12). Kiểm tám tổ hợp G02, scope proof và revoked JWT cho read/replay/mint. Broadcast chỉ ID/kind/version. |
| Cleanup | Hai lane có 0 Auth user, 0 Storage object ở bucket nghiệp vụ, 0 hold/confirmed, 0 occupancy, 0 claim chờ, 0 job pending/leased, 0 installation active và 0 listing published. Giữ lịch sử tài chính, nghiệp vụ và audit trong volume test. |

Khi test phát hành, snapshot guard đã được sửa để đối chiếu ngày nguồn thay vì giá trị range sinh sau trigger. Đã bổ sung guard cho dòng đến sau issue, hoàn cọc của hồ sơ hủy và đảo thực thu sau archive. [Runner DB-07](supabase/tests/db07/run.ps1)

Hosted deploy/runtime **NOT RUN**. Kỳ lẻ, phí theo người và phí một lần trả lỗi khi agreement hiện tại thiếu căn cứ đã chấp nhận. **Tiếp theo DB-08** với đọc cuối kỳ, gia hạn và khóa snapshot công nợ/cọc, giữ hai revision tài chính, nguồn bút toán và thống kê thực thu. [Kế hoạch DB-07/08](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#15-db-07--billing-actual-receipts--deposits)

## DB-08 — Maintenance, Renewal, Checkout, Settlement & Statistics

**PASS local** từ baseline `9714949`. 11 migration `20261219004200`–`20261219005200` cập nhật vòng đời, billing theo term hiệu lực, chứng cứ, archive và thống kê. G03/G04 hoàn tất cho phạm vi này. [Contract DB-08](RENTORA_SYSTEM_DESIGN.md#1643-db-08--contract-vòng-đời-và-đối-soát)

| Phép kiểm | Bằng chứng |
| --- | --- |
| Migration | `rentora-db08-a` tạo fixture trên 41 migration DB-07. Hash invoice/dòng, thực thu, cọc và ledger revisions khớp khi tiếp tục nâng cấp. `rentora-db08-b` bắt đầu từ database mới. Cả hai đạt 52 migration, 0 pending. |
| Bảo trì và gia hạn | JWT thật kiểm transition, timeline immutable, quyền rooms và chứng cứ. Hai lệnh tranh gia hạn so với checkout hoặc giữ phòng chỉ một thắng. Range/pointer giữ nguyên khi bị xung đột hoặc bên ký trước đã mất quyền. Kỳ cũ vẫn dùng giá đã chấp nhận của kỳ đó. |
| Checkout và đối soát | Linked và external dùng xác nhận riêng. Đổi proposal giữ xác nhận cũ trong lịch sử. Checkout cùng ngày giữ range không rỗng, checkout sớm nhả occupancy dù còn nợ/cọc. Đã thử khách mới nhận phòng và kỳ cuối vẫn dùng cùng nguồn chỉ số. Lỗi sau outbox rollback cả checkout. Đối soát chạy race với issue/void/post/reverse/refund, giữ snapshot cũ và báo `LEDGER_CHANGED` dù tổng tiền bằng nhau. |
| Stats và query plan | JWT scope phân biệt rooms/finance. Overstay vẫn đếm occupancy, claim và cọc tách khỏi net receipt, có ca biên ngày Việt Nam. `EXPLAIN ANALYZE` trên fixture có thêm 800 phòng và 800 receipt ngoài phạm vi chọn `stats_property_room` ở cả hai lane. Optimizer dùng thêm `payments_tenancy_id_client_receipt_id_key` ở A, `tenancy_property_page` và `tenancy_actual_occupancy` ở B. Dữ liệu plan được rollback. |
| Kiểm thử | SQL/RLS và **17 nhóm DB-08 mỗi lane** qua JWT, Data API, Storage/Edge và WebSocket. **81 nhóm hồi quy DB-02–07 mỗi lane** (11 + 15 + 14 + 15 + 12 + 14). Revoked JWT bị chặn đọc, replay hoặc ký URL mới theo scope. |
| Cleanup | Mỗi lane có 0 Auth user tổng hợp, 0 tệp ở bucket nghiệp vụ, 0 phân bổ held/confirmed, 0 occupancy, 0 claim chờ, 0 outbox pending/leased, 0 installation active và 0 listing published. Giữ volume và lịch sử audit. |

Đã sửa lỗi phân giải biến SQL trong validation reading, kiểm lại quyền của hai bên khi gia hạn chốt, và khóa tạo nghĩa vụ đối soát mới sau archive. Giữ kỳ lẻ, phí theo người, phí một lần và kỳ cắt giữa hai điều khoản ở lỗi thiếu căn cứ. Checkout vẫn kết thúc chiếm dụng và trả trạng thái final billing còn thiếu. [Runner DB-08](supabase/tests/db08/run.ps1)

**Tiếp theo DB-09.** Giữ Hosted deploy/runtime **NOT RUN**. Hoàn tất kiểm thử xuyên checkpoint, vận hành expiry/email/FCM, đối chiếu grant/Storage/Realtime khi có lượt Hosted riêng và duyệt OD-04a trước dùng chứng cứ thật. [Kế hoạch DB-08/09](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#16-db-08--maintenance-renewal-checkout-settlement--statistics)

## DB-09 – Backend Integration Acceptance

**DB-09 LOCAL PASS cho phạm vi đã duyệt**, baseline `949c52c`. Sáu migration forward-only `20261219005300`–`20261219005800` bổ sung lựa chọn expiry, delivery lease/consent, cleanup Storage và khóa chống race. Worker Node 24 chạy theo job giới hạn, dùng transport giả lập trong local. [Runner DB-09](supabase/tests/db09/run.ps1) · [Contract và runbook Hosted](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#17-db-09--backend-integration-acceptance)

| Lane | Migration | Kiểm thử |
| --- | --- | --- |
| a · `rentora-db09-a` | Database mới. Tổng 58 migration và 0 pending khi chạy lại. | 98 nhóm DB-02–08 (11 + 15 + 14 + 15 + 12 + 14 + 17), 10 nhóm DB-09 và kiểm kê SQL. |
| b · `rentora-db09-b` | 52 migration tại DB-08 rồi nâng cấp lên 58. Fingerprint điều khoản, hóa đơn/dòng, khoản thu, cọc, revision và timeline bảo trì giữ nguyên. Lượt sau 0 pending. | 98 nhóm DB-02–08, 10 nhóm DB-09 và kiểm kê SQL. |

Hai lane đối chiếu 144 contract API cùng owner/quyền, kiểm RLS/grants, composite FK, private Broadcast và JWT cũ. Lỗi rollback trong DB-05–08 còn bảo toàn giao dịch và lịch sử. DB-09 xác minh claim song song, lease cũ vô hiệu, retry giữ event ID, dead-letter, xoay token invitation, FCM generation CAS và cleanup tiếp tục sau gián đoạn. Kế hoạch `listing_due` dùng index trên fixture 800 tin và lấy 20 dòng, khoảng 0,03 ms execution trên local. Chín lượt Data API mỗi lane có median khoảng 4 ms. Hai số đo chỉ mô tả môi trường local và query đã chạy.

### Ma trận AC-01–AC-12

| AC | Bằng chứng backend local | Phần nghiệm thu còn riêng |
| --- | --- | --- |
| AC-01 | DB-04 projection trường công khai, lọc/search cursor, favorite ẩn và ký ảnh theo scope. DB-09 guest đọc listing rồi account lưu tin. | Data API Hosted và UI với dữ liệu thật. |
| AC-02 | DB-02 hai JWT, verified/unverified, lệnh xóa cần recent Auth, restriction và session bị thu hồi. | Hosted Email Signup, Verification, Recovery và Android Callback. Tích hợp Auth và session Android nghiệp vụ. |
| AC-03 | DB-03 G02, property isolation, transfer cần hai phía và AAL2, khóa archive. DB-04–08 bổ sung dependency và lịch sử. DB-09 revoke chặn replay và ký mới bằng JWT cũ. | Smoke cùng cấu hình Hosted. |
| AC-04 | DB-04 moderator có scope/AAL2, không tự duyệt, bằng chứng riêng và badge mất hiệu lực sau hết hạn/đổi chủ. DB-09 worker materialize expiry. | OD-02a/OD-04a trước chứng cứ và quy trình pilot. |
| AC-05 | DB-05 sequence, dedup, cursor đọc, Broadcast riêng và chặn client publish. DB-09 ngắt kết nối, lấy các tin bị lỡ theo cursor, thử invalidation trễ/trùng và thu hồi quyền. | Realtime Hosted và reconnect/cache Android. |
| AC-06 | DB-05 exclusion slot, slot kề nhau và rollback đổi lịch. DB-09 expiry đề nghị đổi lịch giữ slot confirmed. | OD-03a trước pilot và kết nối Android. |
| AC-07 | DB-05 approve/withdraw race, approval chưa có hold; inbox/outbox rollback cùng giao dịch. DB-09 approve → hold qua lệnh riêng; dispatch kiểm consent/lease/generation. | OD-07a và FCM live khi được duyệt. |
| AC-08 | DB-06 hold exclusion, hết hạn, overstay; DB-08 gia hạn và giải phóng occupancy sau checkout còn công nợ. DB-09 tiếp tục bàn giao người sau, giữ confirmed qua expiry. | Smoke Hosted với fixture tổng hợp. |
| AC-09 | DB-06 hash/term bất biến, ràng buộc Auth email, claim một lần. DB-09 worker timeout, xoay token, nhầm người bị từ chối, replay sau claim. | Deliverability và link nhận lời mời trên Android, chứng cứ theo OD-04a. |
| AC-10 | DB-07 kỳ hoặc phí thiếu căn cứ trả lỗi, snapshot dòng hóa đơn bất biến, claim độc lập khoản thực thu và reversal; DB-09 chạy luồng công tơ → hóa đơn → claim → khoản thu → đảo. | UI tài chính thật và Hosted smoke. |
| AC-11 | DB-08 checkout hai bên, biên đọc cuối, đối soát theo revision, cọc/công nợ độc lập và archive guard. DB-09 checkout → final billing → settlement → bàn giao sau. | OD-04a và smoke Hosted. |
| AC-12 | DB-02–08 rollback/replay và khôi phục theo cursor. DB-09 retry provider, lease recovery, dead-letter và tiếp tục khi dọn Storage gián đoạn. | Hosted restore/RPO/RTO, thử offline/cache và retry Android. |

Tài khoản cần xóa giữ yêu cầu trong `identity_outbox`. OD-06 còn giữ chính sách retention, legal hold và purge. Cleanup tự động giới hạn các path chuẩn có asset/intent làm căn cứ. Các object không xác định được nguồn phải được đối chiếu riêng. Hosted runtime, lịch worker Hosted và provider live chưa chạy. OD-02a/OD-03a/OD-04a/OD-07a giữ cổng đã chốt. [Manifest 144 contract](supabase/tests/db09/API_PERMISSIONS.md)

<a id="hosted-dev--deployment-va-backend-acceptance"></a>

## Hosted Dev — Deployment và Backend Acceptance

**BLOCKED trước apply**, baseline `86154c5`. Lượt này dùng Supabase CLI 3.5.0 để đọc project, cấu hình và catalog. SQL chạy dưới `supabase_read_only_user` với `transaction_read_only=on`. DB-09 local vẫn PASS theo bằng chứng đã chốt.

| Phạm vi | Trạng thái và bằng chứng Hosted |
| --- | --- |
| Đích triển khai | **PASS định danh.** Rentora-Dev `mzrzxqsmdwnvkjgwejve`, ACTIVE_HEALTHY, Singapore `ap-southeast-1`, PostgreSQL `17.12`, build `17.12.0.002`. CLI đọc được project cùng sự hiện diện của publishable/server API key. Quyền truy cập API không thay thế quyền DDL trong database. |
| History và kế hoạch | **PASS đối chiếu.** Chưa có bảng migration history, schema `api`/`private`, role Rentora hoặc trùng tên ba bucket nghiệp vụ. Repo có 58 version duy nhất, có transaction marker, từ `20261216000100` đến `20261219005800`. **0/58 migration được áp** trong lượt này. CLI dry-run triển khai và rerun no-op trên Hosted chưa chạy. |
| Quyền triển khai | **BLOCKED.** `postgres` thiếu grant option để cấp `USAGE` trên `auth` và `EXECUTE` trên `auth.uid()`/`auth.jwt()`. Bảng Auth thuộc `supabase_auth_admin`. `postgres` không thừa hưởng hoặc SET được role đó và không SET được `supabase_admin`. Catalog cũng không cho thấy `postgres` kiểm soát owner của `storage.objects` hoặc `realtime.messages`. Việc áp policy tại các schema managed chưa được chứng minh. |
| Defaults và API | **PASS inventory, parity NOT RUN.** Default ACL của `postgres` trong `public` còn 12 entry cho anon/authenticated/service_role. Data API đang expose `public,graphql_public`, max rows 1000. GET `listing_detail` với profile `api` trả HTTP 406/PGRST106. Chưa tạo defaults mới, đổi exposure hay đối chiếu runtime 144 contract. |
| Foundation và Auth | **PASS kiểm tra cấu hình hiện hành.** `GET /auth/v1/settings` trả HTTP 200, `mailer_autoconfirm=false`, Google OAuth bật. Catalog còn `ensure_rls` và `public.rls_auto_enable()`. Lượt này không tạo fixture, không thay cấu hình hay dữ liệu Foundation. Hosted Email Auth E2E vẫn hoãn đến Authentication Integration. |
| Storage, Realtime, Edge và worker | **NOT RUN nghiệp vụ.** Danh sách Edge không có function triển khai, catalog không có `pg_cron`. Lượt này chưa deploy Edge, bật lịch, gọi worker hay tạo dữ liệu tổng hợp. Provider email/FCM chỉ có bằng chứng giả lập từ local DB-09. OD-06, OD-07a, OD-04a và OD-05a giữ nguyên. |

**AC-01–AC-12 Hosted đều NOT RUN.** HTTP 406 và kiểm tra Auth settings là bằng chứng tiền triển khai. Smoke qua JWT, Data API, Storage, Realtime, Edge, luồng nghiệp vụ và manual worker chờ migration và cấu hình. Android vẫn có nghiệm thu riêng.

**Authentication Integration với Hosted Dev chưa sẵn sàng tại lượt này.** Bản sửa tiếp theo thay đường cấp quyền trực tiếp bằng adapter và giữ gate xác nhận điểm phục hồi cùng runtime. [Hosted Compatibility Fix](#hosted-compatibility-fix)

## Hosted Compatibility Fix

**PASS cho sửa tương thích local**, baseline `eb8b44e`. Fresh `rentora-db09-e` dùng executor `postgres` NOSUPERUSER, không có grant option `USAGE auth` và không SET được owner Auth. Áp đủ 59 migration. Fixture Auth có trước giữ nguyên fingerprint và có đúng một account/profile sau bootstrap. ACL schema provider và định nghĩa Auth/Realtime giữ nguyên. Upgrade `rentora-db09-d` áp nguyên 58 version từ Git rồi chỉ áp `05900`. Fingerprint Auth link, profile, điều khoản, hóa đơn, thực thu, cọc và timeline bảo trì khớp sau nâng cấp.

Private adapter giữ session/subject hiện hành, email invite, AMR và AAL2. Các role Rentora thiếu quyền Auth trực tiếp và client thiếu EXECUTE trên adapter. PostgreSQL đọc lại status và policy hiện hành khi JWT bị thu hồi hoặc khi client replay. Mỗi lane đạt **98 nhóm hồi quy DB-02–08 + 10 nhóm DB-09**, kiểm kê SQL và **0 migration pending** khi chạy lại. Bao phủ JWT giả mạo hoặc lệch session, AAL2 khi chuyển chủ/kiểm duyệt, lời mời, Storage/Edge và WebSocket private. Cả hai khớp 144 chữ ký, owner và quyền API theo manifest. [Manifest](supabase/tests/db09/API_PERMISSIONS.md)

Hosted Dev giữ **0/59 version** cho chuỗi hiện tại. Chưa xác minh đường dry-run/apply với credential Hosted hoặc điểm phục hồi. Các trigger/policy cần thiết có đường được Supabase tài liệu hóa. Khi gặp lỗi quyền thực thi, ghi chính xác câu lệnh và SQLSTATE trước khi đề nghị nhà cung cấp hỗ trợ. Confirm email, Email Auth E2E, OD-06/07a và cổng gửi provider thật giữ mốc hiện hành. [Runbook và chiến lược migration](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#tuong-thich-hosted)

## Hosted Dev Deployment Retry

**BLOCKED ở cổng phục hồi Auth**, baseline `ad997ca`. Rentora-Dev `mzrzxqsmdwnvkjgwejve` đang ACTIVE_HEALTHY ở Singapore, PostgreSQL 17.12. Read-only catalog xác nhận chưa có bảng migration history, schema nghiệp vụ, role Rentora hoặc bucket trùng tên.

| Cổng | Trạng thái và bằng chứng |
| --- | --- |
| CLI và kế hoạch migration | **PASS.** CLI 3.5.0 chạy `db push --dry-run --skip-vault` với đúng ref, trả 59 file khớp chính xác thứ tự Git từ `20261216000100` đến `20261219005900`. Đây là kết quả lập kế hoạch. |
| Quyền DDL | **PASS probe.** SQL thực thi với role `postgres` tạo role NOLOGIN, FK tham chiếu `auth.users`, trigger bootstrap Auth, policy INSERT Storage và policy SELECT/INSERT Realtime trong giao dịch rollback. Truy vấn sau đó xác nhận role, schema, trigger và policy thử đã biến mất. Quyền đọc cột Auth và quyền gọi sender Realtime hiện hành cũng khớp catalog. |
| Điểm phục hồi | **BLOCKED một phần.** Dump schema-only `public` ngoài Git có hàm Foundation và SHA-256 khớp khi đọc lại. Storage có 0 bucket và 0 object. Hosted Auth có 1 user và 1 identity. CLI xác nhận 0 bản sao vật lý và PITR tắt. Cơ chế xét duyệt tự động chặn export Auth vì dữ liệu nhận dạng có thể chứa email và thông tin nhạy cảm. Chờ người dùng xác nhận bản sao Auth đã có hoặc cho phép lưu bản sao logic mã hóa cục bộ, ngoài Git. |
| Triển khai và nghiệm thu | **NOT RUN.** 0/59 migration đã áp. Rerun sau apply, parity 144 hợp đồng và AC-01–AC-12 Hosted chưa chạy. Edge list trống. Auth settings trả HTTP 200 với Confirm email và Google OAuth bật. Lượt thử lại giữ cấu hình và lịch worker hiện hành, không tạo tài khoản hay tài nguyên nghiệp vụ tổng hợp. |

**Authentication Integration với Hosted — NO-GO tại lượt thử lại.** Điểm phục hồi Auth, migration và smoke được giải quyết ở lượt tiếp theo dưới đây. Hosted Email Auth E2E và gửi email/FCM thật giữ nguyên cổng phê duyệt. [Runbook](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#17-db-09--backend-integration-acceptance)

<a id="hosted-auth-recovery-va-trien-khai"></a>

## Hosted Auth Recovery và triển khai

Baseline `7f45f64`. **Cổng phục hồi PASS. Hosted Dev PARTIAL về vận hành lịch. Authentication Integration — GO trên Dev.** Bản sao Auth logic bao phủ một user và một identity, đã kiểm quan hệ FK và SHA-256 sau giải mã. DPAPI CurrentUser giữ khóa trong hồ sơ Windows, file ngoài Git có ACL chỉ người dùng hiện tại. Tài liệu restore giữ rõ giới hạn của bản sao theo bảng, phiên và provider. Lượt này không chạy restore lên Hosted. [Runbook phục hồi](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#điểm-phục-hồi-auth-cho-lượt-triển-khai-lại)

| Phạm vi | Bằng chứng |
| --- | --- |
| Deployment | Rentora-Dev tại Singapore. **59/59 migration** commit theo thứ tự, rerun áp **0 migration**. Fingerprint Auth user, identity và hàm Foundation khớp trước/sau. |
| Quyền và cấu hình | Khớp **144 hợp đồng** về chữ ký, owner, EXECUTE/SELECT. Kiểm kê xác nhận RLS trên bảng private, fixed search path và adapter Auth ngoài quyền gọi trực tiếp của client. Data API expose `api` và trả 406 cho profile `private`. Ba bucket media private, Realtime `private_only=true`. |
| Edge | `finalize-media` và `get-media-url` ACTIVE, gateway `verify_jwt=false` đúng hai hàm theo phê duyệt. Handler finalize trả 401 khi thiếu JWT. Sign cho asset lạ trả 404. JWT thật chạy upload, finalize, ký và bị từ chối ký mới sau revoke. |
| Worker | Expiry listing, dọn Storage và phục hồi cleanup sau gián đoạn đã chạy thủ công bằng service RPC. Cron chưa bật và chưa có lịch Node worker được cấu hình. Không chạy invitation email hay push dispatcher live. SQL cuối ghi nhận 0 delivery sent. |
| Cleanup | Dọn 11 Auth user tổng hợp qua các lượt thử. Chỉ còn user và identity gốc. Không còn area test active, listing test public hoặc object staging. Giữ lịch sử cư trú, audit, sổ và 4 asset ready của fixture nghiệp vụ theo ranh giới bảo toàn chứng cứ. Confirm email và Google OAuth vẫn bật. |

### AC-01–AC-12 — 12 nhóm Hosted đã qua

| AC | Bằng chứng đại diện trên Hosted |
| --- | --- |
| AC-01 | Guest đọc projection của tin public, trường địa chỉ chính xác bị loại, favorite và tin hết hạn biến mất khỏi projection. |
| AC-02 | Admin-confirmed fixture có identity riêng, JWT thật bootstrap, anonymous bị từ chối, logout thu hồi phiên và truy cập cũ mất hiệu lực. |
| AC-03 | Hai tài khoản tách scope. Thu hồi membership chặn đọc, lặp lệnh và ký mới bằng JWT cũ. |
| AC-04 | Báo cáo tổng hợp, moderator AAL1 bị từ chối. TOTP lên AAL2 rồi claim và resolve. Account ngoài case bị từ chối. |
| AC-05 | WebSocket private nhận payload tối thiểu. Reconnect và cursor lấy tin bị lỡ. Hai lệnh song song cùng message ID chỉ tạo một tin, sai body trả 409. |
| AC-06 | Hai xác nhận song song cho slot chồng nhau chỉ tạo một slot confirmed. Đề xuất thua vẫn ở trạng thái proposed. |
| AC-07 | Approved request chưa tạo allocation. JWT khách bị từ chối ở RPC chỉ dành cho service. Gửi FCM live chưa chạy. |
| AC-08 | Chuyển yêu cầu thành hold, hai lệnh cạnh tranh cùng key giữ một allocation. Chốt điều khoản và bàn giao hai phía. |
| AC-09 | Liên kết khách ngoài qua digest tổng hợp. JWT email sai bị từ chối, đúng người nhận claim một lần và replay trả receipt cũ. |
| AC-10 | Công tơ, hóa đơn metered, payment claim, thực thu và đảo khoản thu chạy bằng Data API/Storage thật. |
| AC-11 | Cọc độc lập, bảo trì, gia hạn, checkout, hóa đơn cuối, settlement và bàn giao người tiếp theo. |
| AC-12 | Retry/idempotency, rollback slot xung đột và cleanup tiếp tục sau gián đoạn. Đọc lại bản sao Auth đạt. Khôi phục runtime đầy đủ và hành vi offline Android chưa kiểm. |

GO chỉ áp dụng cho Authentication Integration trên Rentora-Dev. Hosted Email Auth E2E, Android, chạy lịch worker và provider live có cổng riêng. [Runbook Hosted](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#17-db-09--backend-integration-acceptance)

## AUTH-01 — Authentication Core & Session Integration

Baseline `579175a`. **AUTH-01 PASS trên Rentora-Dev.** Supabase Kotlin Auth, PKCE và Android Keystore hiện có điều khiển phiên. App đọc Auth user thật rồi dùng JWT của đúng phiên gọi `api.me`. Auth user ID và Rentora account ID được quản lý riêng. Trạng thái lỗi mạng, hồ sơ thiếu, hạn chế, chờ xóa và phiên bị từ chối đều đóng lối vào màn hình riêng tư. Hồ sơ chưa hoàn tất có thể cập nhật qua `api.upsert_profile` với version và khóa idempotency.

- Đổi tài khoản, thu hồi hoặc đăng xuất làm mất hiệu lực trạng thái riêng tư và thao tác đang chờ. Kết quả của phiên cũ bị loại khi SDK đã đổi phiên. SDK điều phối refresh và ghi bản xoay token bằng Keystore. Khi offline, đăng xuất vẫn xóa phiên cục bộ. Chế độ Người thuê/Chủ trọ chỉ là lựa chọn trình bày. Nghiệp vụ tiếp tục dùng mock trong các kho dữ liệu riêng theo phiên.
- **Gradle PASS.** `:app:testDebugUnitTest` đạt 95 test, gồm 13 test AUTH-01. `:core:network:testDebugUnitTest` đạt 2 test. `:app:assembleDebug`, `:app:assembleDebugAndroidTest` và `:app:lintDebug` thành công. Hồ sơ thiếu, chờ xóa, phản hồi cũ đến trễ và lỗi xóa phiên cục bộ có kiểm thử ở lớp quản lý phiên.
- **Rentora-Dev PASS, 5 nhóm.** Hai JWT thật xác nhận trigger bootstrap, hồ sơ ban đầu chưa hoàn tất, Auth user ID khác Rentora account ID, và view `api.me` chỉ trả trường đã duyệt. Khách bị từ chối, lọc account khác trả rỗng, token được xoay, tài khoản restricted vẫn đọc được trạng thái của mình nhưng cập nhật hồ sơ trả 403. Thu hồi phiên làm JWT cũ mất quyền ngay. Script xác nhận hai Auth user tổng hợp đã được xóa và tài khoản đã được đóng. Lịch sử nghiệp vụ bất biến được giữ.
- **AVD PASS, 9 nhóm trên `Rentora_Auth01_API_33`.** Khởi động khách, khám phá và điều hướng yêu cầu đăng nhập, đăng nhập bằng fixture Dev và lưu hồ sơ, dừng tiến trình rồi khôi phục phiên và refresh, giao diện theo phiên và chuyển chế độ, khởi động offline, đăng xuất và đổi tài khoản, chặn tài khoản restricted, chặn phiên đã thu hồi và xóa phiên cục bộ. Keystore xác nhận khóa không thể xuất và phiên lưu dưới dạng mã hóa.
- **Mốc tiếp theo AUTH-02.** Triển khai đăng ký, xác minh, đăng nhập email và khôi phục mật khẩu. Nghiệm thu bằng hộp thư được phép nhận thư trên Dev hoặc SMTP riêng đã được phê duyệt. Kết quả từ tài khoản tổng hợp do Admin xác nhận chỉ chứng minh vòng đời phiên. Confirm email vẫn là yêu cầu. AUTH-03 xử lý OAuth/callback/App Links và liên kết. AUTH-04 xử lý vòng đời tài khoản và nghiệm thu bảo mật.

## AUTH-02 — Email Authentication

Baseline `75867c7`. **AUTH-02 PARTIAL.** Đã nối đăng ký, đăng nhập, xác minh và gửi lại email, khôi phục và đổi mật khẩu vào màn hình Auth hiện có. Màn hình gửi email dùng thông báo trung tính và có cooldown. App dùng callback Debug đã allowlist và chỉ nhận mã PKCE phù hợp với yêu cầu trên thiết bị. Phiên từ xác minh tiếp tục qua `api.me`. Token khôi phục có kho Keystore riêng và chỉ được dùng cho đổi mật khẩu. Khi đổi xong, người dùng đăng nhập bằng mật khẩu mới.

- **Android build PASS.** 102 unit test đạt, gồm 97 test kế thừa từ AUTH-01 và 5 test mới. `:app:assembleDebug`, `:app:assembleDebugAndroidTest` và `:app:lintDebug` thành công.
- **Local E2E PASS.** Tám ca instrumentation trên `Rentora_Auth02_API_33` cùng Supabase và Mailpit cô lập đã kiểm đăng ký, từ chối đăng nhập khi chưa xác minh, gửi lại sau cooldown và từ chối link cũ, callback xác minh và phát lại, đăng nhập đã xác minh, email khôi phục, cách ly phiên khôi phục, đổi mật khẩu sau khi dừng tiến trình và đăng nhập bằng mật khẩu mới. Mật khẩu cũ bị từ chối. Đã dọn user và thư tổng hợp.
- **Hosted SMTP readiness đã đối chiếu.** Rentora-Dev hoạt động, Email và đăng ký được bật, `mailer_autoconfirm=false`, callback Debug có trong allowlist. CLI dry-run không ghi cấu hình và không hiển thị SMTP tùy chỉnh. SMTP mặc định chỉ gửi cho email thành viên của nhóm dự án, tối đa 2 email/giờ trên toàn project. [Supabase Email Auth testing](https://supabase.com/docs/guides/auth/testing-auth-flows)
- **Hosted Email Auth E2E BLOCKED.** Cần chủ dự án xác nhận một hộp thư thử nghiệm đủ điều kiện mà chưa gắn với tài khoản Rentora hiện có. Mở lần lượt email xác minh và email khôi phục trên thiết bị khởi tạo PKCE. Các lần gửi lại, nếu cần, dùng cửa sổ quota tiếp theo. [Kế hoạch Authentication](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md)

**AUTH-03 sẵn sàng về mặt kỹ thuật.** Nghiệm thu Authentication toàn phần còn chờ Hosted Email Auth E2E.

## AUTH-03 — Google OAuth, callback và App Links

Baseline `3813910`. **PARTIAL** trên Debug Dev. Dùng lại client PKCE, Keystore và lớp xác minh phiên AUTH-01. Bộ điều phối AUTH-02 đổi tên thành `SupabaseInteractiveAuth` và dùng chung cho Google, xác minh email và recovery. Nút Google trên màn hình đăng nhập và đăng ký mở trình duyệt ngoài. Chỉ nhập phiên Google sau khi Supabase chấp nhận verifier và trả danh tính Google đã xác nhận. Quyền truy cập vẫn phụ thuộc Auth user và `api.me`. Không phát lại thao tác lưu phòng.

- **Android PASS.** 110 unit test đạt, gồm 102 test kế thừa và 8 test mới về callback, thời hạn, provider, ràng buộc email và điều hướng. Build Dev cuối với JDK 17 chạy `:app:assembleDebug :app:assembleDebugAndroidTest lintDebug testDebugUnitTest`. App có 100 test, core network có 10 test, không bỏ qua test nào. Lint app có 0 lỗi, 26 cảnh báo, 1 gợi ý. Các test AUTH-01 về chuyển tài khoản và phản hồi phiên cũ vẫn đạt.
- **Local PASS.** Trên `Rentora_Auth02_API_33`, 5 ca AUTH-03 kiểm tạo giao dịch PKCE bằng SDK, gửi trùng, callback sai, khôi phục sau đổi tiến trình, hủy và từ chối phát lại, lỗi provider tổng hợp và mất kết nối lúc đổi mã. Hồi quy AUTH-02 qua 8 ca với Supabase local và Mailpit, gồm callback thật, phát lại, phiên recovery riêng và đổi mật khẩu. Đã dọn user và thư tổng hợp. Lần đầu dùng nhầm APK instrumentation Dev trên AVD local đã bị chặn bởi kiểm tra môi trường. Chạy lại đúng cặp APK local đạt.
- **Google Hosted PARTIAL.** Trên `Rentora_Auth01_API_33`, khách bấm Phòng đã lưu → Tiếp tục với Google, Chrome mở trang đăng nhập Google cho đúng Rentora-Dev. Dừng tiến trình ứng dụng ở nền, mở lại thấy màn hình chờ. Hủy từ màn hình này quay lại đăng nhập và có thể mở Chrome lần nữa. Chưa xác nhận callback thành công, `api.me` với JWT Google mới, đích sau đăng nhập hay cặp ID qua hai lượt đăng nhập thật. Bằng chứng Debug Foundation trước đây được giữ riêng.
- **Cách ly phiên.** Sau lượt mở trình duyệt Dev, bổ sung chặn yêu cầu email trong lúc chờ Google, xử lý giao dịch hết hạn và dọn đích khi kết thúc phiên. Đã build, cài bản Dev cuối và chạy lại 13 ca local kể trên, gồm chặn Google giữa phiên recovery và chặn gửi recovery khi đang chờ Google.
- **Liên kết danh tính.** Dùng cơ chế tự động của Supabase và ràng buộc unique trên Auth user của DB-02. Unit test kiểm tra phản hồi có một hoặc hai provider. Chưa kiểm tài khoản có cả Google và email thật. Không thay đổi provider hoặc tạo tài khoản bằng cách so khớp email trên Android.
- **HTTPS App Links BLOCKED.** Android phân giải `vn.rentora.app.debug://auth/callback` tới Activity Debug. `pm get-app-links` không có host HTTPS đã xác minh. `signingReport` cho Debug có SHA-256 `87:05:B2:21:CA:27:B0:7B:14:01:AB:29:A4:BC:65:5D:D4:00:CA:CD:45:58:BD:E3:37:BA:4A:1D:C3:2C:32:5D`. Release `vn.rentora.app` có `Config: null`. Chưa có domain được duyệt, hosting Digital Asset Links hoặc fingerprint Play App Signing cho Release.

Kết quả trên ghi nhận trạng thái tại mốc `eb3691a`. Bằng chứng Hosted bổ sung nằm ở phần sau.

## Nghiệm thu Hosted AUTH-02 và AUTH-03

Baseline `eb3691a`. Rentora-Dev `ACTIVE_HEALTHY`. Đã kiểm chỉ đọc Auth settings với Google, email và signup bật, `mailer_autoconfirm=false`. Kế thừa 110 unit test và các ca local, không chạy lại. Kết quả sau đây cập nhật các giới hạn ở hai mốc trên.

- **Google OAuth Hosted PASS.** Trên `Rentora_Auth01_API_33`, khách mở Phòng đã lưu và chọn Google. Sau xác nhận Google trong Chrome, Android ghi nhận Activity callback Debug và Rentora mở đúng Phòng đã lưu. Sau đăng xuất, mở lại từ cùng đích và hoàn tất lần hai qua phiên trình duyệt. Danh sách phòng là mock, quyền đi vào màn hình dựa trên identity thật.
- **Hai ca instrumentation Dev PASS.** `auth03_first` và `auth03_repeat` mỗi lần đều khôi phục phiên, kiểm Auth user đã xác nhận có provider Google, không còn verifier, nhận đúng một hàng active từ `api.me`, chặn mở thêm lượt Google và bỏ qua callback cũ khi đã đăng nhập. Lượt đầu đăng xuất về Guest. Lượt hai so khớp cùng Auth user ID và Rentora account ID đã mã hóa rồi xóa mốc đối chiếu.
- **Đối chiếu hộp thư.** Trước lượt Google mới, hộp thư được phép chưa có Auth user. Sau hai lần đăng nhập có đúng một Auth user đã xác nhận, một identity Google, một Rentora account active và chưa có identity email. Hộp thư này không còn phù hợp để thử signup mới. Không dùng phản hồi signup trung tính làm bằng chứng giao thư.

- **AUTH-02 Hosted PARTIAL.** Sau mốc `0627a76`, chủ tài khoản cho phép thử khôi phục trên danh tính Google và cung cấp hộp thư thứ hai. Đã gửi một yêu cầu từ Quên mật khẩu trên AVD Dev. Supabase ghi nhận yêu cầu, người dùng xác nhận nhận được thư và Android ghi nhận Activity callback từ trình duyệt. Người dùng báo đã đặt mật khẩu và đăng nhập. Chưa xác minh độc lập việc đổi mật khẩu và đăng nhập bằng mật khẩu.
- **AUTH-03 PARTIAL về liên kết.** Đối chiếu sau khi mở thư cho cùng cặp ID như lượt Google. Tại thời điểm kiểm tra, Supabase có một phiên với phương thức `oauth`, không có phiên `password`. Cùng Auth user có một identity Google và chưa có hàng identity email. Các số liệu này chưa chứng minh đăng nhập được bằng cả hai phương thức. Đã đăng xuất phiên thử, kiểm tra không còn phiên và bỏ qua lượt nhập lại mật khẩu theo yêu cầu.
- **Dừng kiểm thử email theo yêu cầu.** Hộp thư thứ hai không có Auth user ở hai lần đối chiếu. Đã chuẩn bị màn hình đăng ký, chưa ghi nhận signup hay thư xác minh trên địa chỉ đó. Chưa kiểm chứng đăng ký mới, xác minh, đăng nhập mật khẩu, khôi phục đầy đủ và từ chối mật khẩu cũ trên Hosted. Không gửi lại thư, không ép xác nhận. [Kế hoạch tiếp tục khi được yêu cầu](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md#nghiệm-thu-email-và-liên-kết-trên-hosted).

Đã xóa và kiểm tra không còn mốc ID mã hóa của lượt so sánh cuối trên AVD. Không thay đổi cấu hình nhà cung cấp, không xóa tài khoản cá nhân. Lượt kiểm này kết thúc tại `303a807`.

## Phase 01/06 — Authentication Finalization

Baseline `303a807`. **Phase 02 GO trên Rentora-Dev. Nghiệm thu Authentication toàn phần PARTIAL.** S04/S05 dùng lại phiên Supabase Kotlin, Android Keystore, PKCE và `api.me`. Tại thời điểm chốt Phase 01, repository nghiệp vụ còn là mock. [Hợp đồng AUTH-04 và ranh giới Phase 02](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md#auth-04-và-ranh-giới-phase-02).

| Mốc | Bằng chứng áp dụng |
| --- | --- |
| AUTH-01 | **PASS** trên Dev. Khôi phục, xoay token, chuyển tài khoản, hạn chế và thu hồi được kiểm lại trong AUTH-04. |
| AUTH-02 | **PASS** triển khai và E2E local. Hosted **PARTIAL**. |
| AUTH-03 | **PASS** Google OAuth Hosted trên Debug. Phạm vi còn lại theo [quyết định hoãn của chủ dự án](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md#nghiệm-thu-email-và-liên-kết-trên-hosted). |
| AUTH-04 | **PASS** cho hồ sơ, avatar, xác thực lại bằng mật khẩu và vòng đời tài khoản đã kiểm trên Dev. Google step-up có mã và unit test ràng buộc phiên, **NOT RUN** với nhà cung cấp thật. Cần thao tác người dùng trong trình duyệt để nghiệm thu đường đi này. |

- **Android PASS.** JDK 17 chạy `:app:assembleDebug :app:assembleDebugAndroidTest lintDebug testDebugUnitTest`. 125/125 unit test đạt, gồm 109 app và 16 core network, tăng 15 so với baseline, không bỏ qua test nào. Lint có 0 lỗi, 25 cảnh báo và 1 gợi ý ở app, 1 cảnh báo ở core network. Kiểm lỗi mạng, xung đột phiên bản, phản hồi muộn, rời màn hình sau xác nhận, lệnh trùng, giới hạn ảnh, đường dẫn ký và giao dịch xác thực cũ.
- **AVD và Hosted PASS 8/8 nhóm** trên `Rentora_Auth04_API_33` với hai Auth user tổng hợp và JWT thật. Kiểm khách, hồ sơ chưa hoàn tất → hoàn tất, dữ liệu sai 422, phiên bản cũ hoặc đổi payload cùng khóa 409, replay đúng phiên bản. Kiểm khôi phục và refresh, upload PNG → Edge → gắn ảnh → đọc lại, từ chối đọc trực tiếp, ký cho khách hoặc tài khoản khác, gắn chéo và sai phạm vi. Mở S05 và đổi chế độ hiển thị trên AVD.
- **Quyền nhạy cảm.** Sau hơn 300 giây, backend trả 403 `STEP_UP_REQUIRED`. AVD từ chối sai chủ thể và sai mật khẩu, xác thực đúng rồi gửi lệnh riêng. `pending_deletion` có một yêu cầu, một bản ghi outbox, replay cùng ID. Từ chối sửa hồ sơ và cấp URL mới. Chuyển sang tài khoản thứ hai, đổi mật khẩu, đăng xuất, từ chối mật khẩu cũ, nhận mật khẩu mới, chặn tài khoản hạn chế và phiên bị thu hồi.
- **Hồi quy có trọng tâm.** Chạy `-SessionOnly` sau khi sửa dọn phiên bị từ chối và chạy lại sau khi tách vòng đời lệnh đã xác nhận khỏi màn hình. Mỗi lượt 3/3 nhóm đạt. Đăng nhập lại sau thu hồi không cần tự đăng xuất trước. Tài khoản hạn chế vẫn bị chặn. Đã dọn ảnh thử và Auth user của từng lượt, giữ lịch sử tài khoản và audit. Fixture do Admin xác nhận chỉ kiểm phiên và lệnh tài khoản. [Cách chạy](README.md#kiểm-tra-s05-và-vòng-đời-tài-khoản-trên-dev).

## Phase 02/06 — Real Data Foundation & MVP 1

Baseline `8968f65`. **PASS trong phạm vi tích hợp MVP 1 trên Rentora-Dev. Phase 03 GO.** [Kế hoạch và sơ đồ màn hình → API](RENTORA_REAL_DATA_INTEGRATION_PLAN.md) · [Chạy kiểm thử](README.md#dữ-liệu-thật-mvp-1-trên-dev). Không có migration hoặc thay đổi cấu hình Hosted. Giữ 59 migration và 144 hợp đồng. Dev không chuyển về mẫu khi lỗi.

- **Android** · JDK 17 chạy `:app:assembleDebug :app:assembleDebugAndroidTest lintDebug testDebugUnitTest :app:checkDebugAarMetadata` thành công. Gradle xác nhận `room-runtime-android:2.8.5`. 149/149 unit test qua (131 app, 18 core network), tăng 24, không bỏ qua. Lint 0 lỗi, 28 cảnh báo và 1 gợi ý. Unit test gồm DTO, lỗi HTTP, đường dẫn ảnh, đồng thời và hủy, khóa khi mất phản hồi, đổi ảnh nháp, dữ liệu đến trễ, kiểm phiên, ViewModel khám phá và quản lý.
- **AVD và Hosted** · [Kịch bản kiểm tra](supabase/validation/hosted/marketplace.mjs) trên `Rentora_Auth04_API_33`, API 33. Lượt cuối qua 9 nhóm kịch bản gồm chuẩn bị, đối chiếu máy chủ và [Android instrumentation](app/src/androidTest/java/vn/rentora/app/validation/MarketplaceValidation.kt), cộng 6 bước Compose cho 8 màn hình. Hai tài khoản dùng JWT của SDK, kiểm Auth user khác Rentora account qua `api.me`. Moderator fixture AAL2 chỉ xử lý tài nguyên thử của đúng nhà, không có quyền này trong Android.
- **A, B, I** · Khách đọc danh mục tổng hợp, lọc ngày, loại phòng, diện tích, giá và tiện ích, sắp xếp, qua hai trang có cursor, mở chi tiết, ảnh ký và từ chối ID sai. Kiểm không có địa chỉ riêng, ID nhà hoặc phòng trong projection. Hai tin có giá trên 32 bit, diện tích 20,75 m², kiểm tổng tiền cố định và cọc riêng. Tắt Wi-Fi và dữ liệu di động của AVD, đọc Room công khai rồi nối lại. Đã sửa đọc thời hạn có offset và đếm riêng ảnh `ready`.
- **C, E, J** · Lưu hai lần được một mục. Tài khoản khác không thấy mục lưu. Cùng thành viên lần lượt chỉ được xem tin, phòng, tài chính rồi bị thu hồi. Đã kiểm chặn đọc chéo nhà, ẩn địa chỉ/danh sách thành viên, phần thống kê ngoài quyền trả về trống, JWT cũ không đọc được tin quản lý. Sau khi chủ nhà tạm ẩn tin qua RPC, không cấp URL mới cho người đã mất quyền. Mục đã lưu chỉ còn ID và vẫn gỡ được. Không suy diễn thu hồi tức thời URL đã cấp.
- **D, F, G, H** · Android tạo, sửa và lưu trữ nhà/phòng, kiểm xung đột phiên bản, thêm quản lý, tạo và sửa nháp, tải ảnh PNG tổng hợp qua Storage/Edge, gắn và gửi duyệt, tải chứng từ xác minh nhà và kiểm lịch sử, báo cáo trùng chỉ có một hồ sơ. Chọn nhà và đối chiếu số phòng, thực thu tháng hiện hành theo quyền. Kiểm thao tác lưu trữ tin đã tạm ẩn. Các ràng buộc chặn lưu trữ vì thuê và sổ tài chính kế thừa kiểm thử DB, không tạo hợp đồng để lặp lại.
- **Phạm vi bằng chứng** · Compose kiểm S01 tìm tin trong danh sách, S02 chọn địa bàn, S03 chi tiết, S06 phòng đã lưu, S07 chọn nhà, S08 tham chiếu phòng, S09 danh sách tin, S21 biểu mẫu báo cáo. Kịch bản nhận cả hai thứ tự tin. Kiểm ghi bằng repository Android, không tuyên bố tự động bấm hết biểu mẫu hay kiểm trình chọn tệp hệ thống. Kiểm gửi lại tin bị từ chối, hết hạn hoặc tạm ẩn và thứ tự ảnh ở mức unit. Sau lượt AVD đã siết nhập số, ẩn nhãn suy đoán khi thiếu quyền và sửa nhãn hiển thị, kiểm lại bằng Gradle.
- **Dọn fixture** · Lượt cuối lưu trữ hai nhà, gỡ ba Auth user, thu hồi quyền kiểm duyệt và bỏ danh mục tổng hợp khỏi danh sách hoạt động. Lượt đầu bị ngắt khi máy ngủ đã dọn riêng theo đúng nhóm. Truy vấn cuối cả năm lượt xác nhận 0 Auth user thử, 0 nhà/tin hoạt động, 0 quyền hoặc phạm vi moderator còn hiệu lực, 0 danh mục thử hoạt động và 0 tệp staged. Giữ 10 nhà đã lưu trữ, 9 tài sản ready, lịch sử và audit theo chính sách.
- **Chưa mở** · Địa bàn thật và quy trình pilot OD-02a/OD-04a, chuyển chủ hai phía AAL2, nghiệp vụ Phase 03/04, SMTP và App Links theo quyết định Auth. Không kích hoạt gửi thật hoặc worker. S07 chỉ tích hợp phạm vi chỉ số nêu trên.

## Bằng chứng UI trên AVD

Ngày 08–10/12/2026, `Rentora_Validation_API_33` và AVD thử nghiệm tạm cùng API 33 chạy APK Debug. Các kiểm tra dưới đây dùng dữ liệu mẫu.

| Phép kiểm | Kết quả |
| --- | --- |
| MVP 1 | Khách mở Khám phá, lọc Cầu Giấy còn một tin, mở chi tiết, bấm lưu, đăng nhập Google mô phỏng và trở về đúng tin ở trạng thái đã lưu. Tắt Wi-Fi và dữ liệu di động rồi kéo làm mới giữ danh sách và hiện trạng thái ngoại tuyến. Bật lại mạng và bấm thử lại khôi phục trạng thái bình thường. Chủ trọ đổi giao diện tối, mở chi tiết P.204 và mở form xác minh từ Tài khoản. Chi tiết mẫu S03 và bản xem trước S09 có cùng tổng mặc định 4.830.000 đ với đầu vào phí tương ứng. Bản xem trước tin chưa đủ phí hiện thiếu dữ kiện và nút Quay lại bảo toàn từng bước. |
| Xác thực mô phỏng | Đăng ký, mở hộp thư mẫu, xác minh, yêu cầu đặt lại mật khẩu, mở link hết hạn, gửi lại và lưu mật khẩu mới. Mô phỏng hết phiên chủ trọ và đăng nhập lại về chế độ tìm phòng. |
| Lỗi tải khi chưa có cache | AVD mất mạng khi mở ứng dụng và mở link Debug tới tin Bách Khoa. Khám phá, Phòng đã lưu và Chi tiết tin đều hiện lỗi tải phù hợp. Bật mạng rồi thử lại mở đúng tin. Thư viện cho lọc tới nhóm trống và mở toàn màn ảnh còn lại với chỉ số `1 / 1`. |
| Bộ lọc ngày vào ở và giá | Chọn ngày trên hộp thoại Android làm thay đổi số phòng phù hợp. Mở lại Bộ lọc giữ ngày và bỏ ngày khôi phục đủ 4 phòng mẫu. Chọn Dưới 3 triệu trả 0 kết quả, sau đó kéo thanh giá đến `12 tr+` để bỏ giới hạn trên và trở lại 4 kết quả. |
| Báo cáo tin | Người thuê gửi báo cáo ảnh hoặc mô tả sai lệch từ tin Cầu Giấy. Báo cáo hiện Chờ xem xét. Mở lại từ lịch sử Tài khoản hiển thị đúng tin và lý do. |
| Phạm vi chủ trọ và xác minh | Các kịch bản Debug kiểm nhà trống, mất quyền và hồ sơ theo từng nhà. Từ hồ sơ Cầu Giấy hết hạn, chủ trọ nộp lại và hồ sơ Kim Hoa vẫn giữ trạng thái Cần bổ sung. Khi gửi mô phỏng thất bại, form giữ nguyên ghi chú và chứng từ để thử lại. |
| Tạo, sửa và lưu trữ nhà/phòng | Chủ trọ tạo và đổi tên nhà/phòng mẫu, lọc đến đúng phòng, chuyển phòng vào lịch sử rồi lưu trữ nhà. Thử lưu trữ nhà Kim Hoa hoặc phòng P.301 khi còn người thuê đều bị chặn. |
| Phòng đã lưu | Đăng nhập mẫu giữ đúng mục đích mở danh sách. Phòng Cầu Giấy hiện `22 m²` và `Vào ở ngay`. Khi bỏ hai tin đang công bố, mục còn lại giữ biểu tượng mắt gạch và nút Bỏ lưu. Bỏ mục cuối hiển thị trạng thái rỗng. |
| Vòng đời tin đăng | Chủ trọ chọn P.209 theo mã phòng và tên nhà, xem ảnh PNG trong bản xem trước, lưu nháp rồi mở lại đúng tin với tiêu đề và ảnh bìa. P.208 bị từ chối và P.207 hết hạn đều gửi lại được tới Chờ duyệt. Tạm ẩn P.301 loại tin khỏi Khám phá và chuyển mục đã lưu sang không khả dụng. Người thuê vẫn gửi được tin nhắn trong hội thoại đã có và thấy lịch đã xác nhận. |
| MVP 2 | Người thuê gửi lại tin lỗi, gửi tin mới và xem hội thoại đã đóng ở chế độ chỉ đọc. Chủ trọ chuyển giữa Lịch xem và Yêu cầu trong Tin nhắn, giữ thanh điều hướng chính. Xác nhận giờ trùng báo lỗi và giữ đề xuất. Ghi nhận vắng mặt cập nhật trạng thái và ẩn tác vụ đã kết thúc. |
| Inbox và quyền hội thoại | AVD kiểm ba tab trống, lỗi tải rồi thử lại, giữ bộ lọc chưa đọc và quay về đúng tab khi Back. Khi thu hồi quyền ngay trong hội thoại, nội dung và bản nháp biến mất, tác vụ bị chặn và Inbox bỏ mục đã mất quyền. |
| Quyền qua thông báo tài chính | Thông báo chuyển khoản P.302 mở `inv-302-12` khi tài khoản giữ grant tài chính đúng nhà. Với kịch bản thu hồi phạm vi, cùng thông báo chỉ hiện phản hồi không có quyền và chi tiết hóa đơn không mở. |
| Quyền khi mở từ Tổng quan | Khi Cầu Giấy chỉ cấp quyền vận hành và Kim Hoa chỉ cấp quyền tài chính, danh sách hồ sơ chỉ có P.102 và Bảo trì không hiện phiếu Kim Hoa. Điện nước vẫn mở P.302 và thông báo mở đúng hóa đơn `inv-302-12`. JVM kiểm chặn ghi sai nhà và dữ liệu đã mất quyền. |
| Yêu cầu thuê | Người thuê gửi yêu cầu P.301. Chủ trọ duyệt được yêu cầu nhưng không thể tạo hồ sơ khi phòng còn phân bổ. Người thuê mở lại đúng yêu cầu và rút thành công. |
| Trạng thái kết thúc kết nối | Chủ trọ xem lịch và yêu cầu hết hạn ở chế độ đọc. Hủy lịch LX-2047 và từ chối yêu cầu P.302 xong quay lại vẫn giữ đúng trạng thái. |
| MVP 3 | Từ Tổng quan chủ trọ, mở Hồ sơ thuê, chọn bản ghi và đi tới danh sách hóa đơn. Yêu cầu đã duyệt của Linh mở hồ sơ nháp P.204, sau đó chủ trọ mới giữ phòng 24 giờ. Ba thông báo người thuê mở đúng hóa đơn, phiếu bảo trì và bàn giao P.301. P.301 hiện **Kỳ thuê đã kích hoạt** sau khi người thuê và chủ trọ lần lượt xác nhận bàn giao. Lời mời của P.102 mở đúng hồ sơ và bị từ chối khi lần thứ hai dùng cùng mã. |
| Điều hướng và gia hạn | Quay lại từ bàn giao P.301 trả về đúng Chi tiết kỳ thuê. Chủ trọ gửi đề xuất v1.2, người thuê xác nhận từ 15/06/2027 đến hết 14/12/2027. Lịch sử giữ cả v1.1 và v1.2. |
| Trả phòng và đối soát | P.301 giữ chiếm dụng khi người thuê chưa xác nhận. Sau xác nhận, chủ trọ kết thúc chiếm dụng và gửi đề xuất lần 1. Người thuê mở lại hồ sơ từ Lịch sử và xác nhận công nợ 4.540.000 đ cùng cọc riêng 4.200.000 đ. Với khách ngoài P.201, chủ trọ nhập riêng căn cứ bàn giao và căn cứ khách đồng ý đối soát. |
| Ngày trả phòng, công tơ và xem trước đối soát | P.301 hiện `30/01/2027`, `Điện 1.340 kWh` và `Nước 47 m³`. Trước khi gửi đề xuất, chủ trọ thấy riêng 4.540.000 đ công nợ hóa đơn và 4.200.000 đ cọc. Sau khi gửi, người thuê xác nhận đề xuất có cùng hai số dư. |
| Đối soát khi số dư đổi | Hoàn cọc P.301 một phần làm đề xuất lần 1 hiện cảnh báo cho cả hai bên. Chủ trọ gửi lần 2 với công nợ giữ 4.540.000 đ và cọc còn 3.200.000 đ. Lịch sử giữ lần 1 ở 4.200.000 đ, và người thuê xác nhận lần 2. |
| Cho thuê lại | Sau trả phòng P.301, Tổng quan còn 12/16 phòng đang thuê và có 3 phòng trống. Chi tiết đúng P.301 hiện Trống. Yêu cầu mới được duyệt tạo được hồ sơ nháp cho P.301. Hồ sơ nháp chưa giữ phòng. |
| Điện nước và thực nhận | P.301 nhập lần lượt 1.350 và 1.360 kWh từ mốc kỳ 1.340 kWh. Bản nháp và hóa đơn giữ 20 kWh, phí 76.000 đ, cùng chỉ số nước 47 → 47. Mốc điện chuyển sang 1.360 kWh sau phát hành. Ghi nhận 1.000.000 đ làm số tiền còn phải trả giảm từ 4.276.000 đ xuống 3.276.000 đ và hiện **Đã thanh toán một phần**. Đảo khoản khôi phục 4.276.000 đ và giữ bút toán đã đảo trong lịch sử. |
| Thay công tơ giữa kỳ | P.302 giữ đoạn 2.345 → 2.365 kWh với 76.000 đ và tính riêng đoạn 0 → 10 kWh với 38.000 đ cho công tơ mới. |
| Báo chuyển tiền và đảo khoản | Người thuê chọn ảnh mẫu cho hóa đơn `inv-301-12`. Hóa đơn chờ đối chiếu, đã thực nhận 0 đ và còn phải trả 4.540.000 đ. Chủ trọ thấy loại chứng từ trên đúng hóa đơn và ghi nhận riêng 1.000.000 đ, đưa số dư về 3.540.000 đ. Nút xác nhận đảo khoản chỉ bật khi có lý do. Sau khi đảo, số dư trở về 4.540.000 đ và lịch sử giữ khoản đã đảo cùng lý do. |
| PDF và cọc riêng | Lặp luồng đối chiếu `inv-301-12` với tệp PDF tổng hợp. Sau đó AVD chặn hoàn cọc 4.300.000 đ trên số dư 4.200.000 đ. Hoàn tiền mặt 1.000.000 đ giảm cọc còn 3.200.000 đ. Bút toán đảo giữ bản gốc, khôi phục cọc 4.200.000 đ và giữ số dư hóa đơn ở 4.540.000 đ. |
| Gửi hồ sơ xác minh mẫu | Chủ trọ hủy trình chọn tệp và nút gửi vẫn bị khóa. Chọn ảnh tổng hợp rồi gửi làm hồ sơ chuyển sang **Chờ xem xét** và nút gửi biến mất. |
| Bảo trì | Người thuê P.301 đóng trình chọn ảnh vẫn giữ tiêu đề và mô tả, chọn ảnh PNG mẫu, xem ảnh trong phiếu đã gửi rồi hủy kèm lý do. Chủ trọ xử lý, phản hồi, hoàn thành, mở lại kèm lý do và đóng phiếu P.302. Lịch sử hiển thị ở 360dp và 664dp với cỡ chữ 130%. |
| Deep link Debug | Mở tin hợp lệ từ `rentora-ui://market/listing/bach-khoa`. ID lạ hiện trạng thái tin không còn khả dụng. |
| Kích thước và nhập liệu | Khám phá hiển thị ở 360dp, 390dp, 412dp và ở cỡ chữ 130%. AVD 664dp hiện navigation rail. Bàn phím gửi từ khóa `studio` và trả đúng một kết quả. Khám phá, Bộ lọc và Tài khoản mở được khi đặt ba mức hiệu ứng hệ thống về 0. |
| TalkBack và quyền thành viên | Android Accessibility Suite hiện khung tiêu điểm và dòng lời đọc `Hà Nội. Button`. TalkBack áp dụng bộ lọc Cầu Giấy để còn một phòng. Ở hộp quyền thành viên, ảnh AVD cho thấy tiêu điểm chuyển đến `Xem tài chính`, bật ô chọn rồi đóng qua `Hủy`. Cây trợ năng xác nhận ba ô quyền đều có nhãn và trạng thái. Đã khôi phục các tùy chọn và quyền thông báo của Android Accessibility Suite. |
| Unit tests | 82 ca chạy qua, gồm lọc ngày vào ở, thanh giá, lỗi tải, hội thoại theo vai trò, quyền theo từng nhà, đảo cọc và từ chối gửi đề xuất khi số dư đã đổi sau khi chủ trọ xem trước. |
| Gradle | `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug` và `:app:compileReleaseKotlin` đều qua. Lint có 0 lỗi và 23 cảnh báo. |

Ảnh được lưu tại `.rentora-local/ui-evidence/`. Đã đối chiếu Khám phá, kết quả tìm kiếm, bộ lọc giá, đăng nhập, hồ sơ tài khoản, giao diện, Phòng đã lưu, Tổng quan chủ trọ, quản lý tin, hộp thư và hội thoại, lịch xem, yêu cầu thuê, hồ sơ, bàn giao, hóa đơn, điện nước, bảo trì, trả phòng, thông báo và lịch sử báo cáo với W1. Form yêu cầu thuê giữ ảnh, các trường và nút gửi theo W1, đồng thời cho thông báo giữ phòng xuống dòng theo chiều rộng. Thông báo chủ trọ giữ cách nhóm, biểu tượng và chỉ báo chưa đọc, đồng thời có thêm phiếu chuyển khoản P.302 theo dữ liệu mẫu. Lịch sử báo cáo giữ ba thẻ W1 và thêm báo cáo vừa gửi.

## Đối chiếu 47 frame W1

Bộ ảnh `.rentora-local/ui-evidence/w1-reference/compare-01.png` đến `compare-16.png` ghép từng frame W1 với ảnh màn tương ứng từ AVD. Tên cảnh trong ảnh trùng với dấu `CAPTURE` của các lượt chạy `ui-w1-*.txt`. Các màn dài còn có ảnh sau khi cuộn, gồm phần xem trước lịch, nhóm phí và sổ cọc riêng.

| Nhóm | Số frame | Ảnh đối chiếu | Cảnh đã đối chiếu |
| --- | ---: | --- | --- |
| S01–S03 | 6 | 01–02 | Khám phá, rỗng, kết quả, bộ lọc, chi tiết và thư viện ảnh có dữ liệu. |
| S04 | 10 | 03–06 | Đăng nhập, đăng ký, quên mật khẩu, hộp thư xác minh, đặt mật khẩu, kết quả đổi mật khẩu, đang xác thực, link hết hạn, phiên hết hạn và xác minh thành công. |
| S05–S06 | 9 | 06–09 | Tài khoản, khách, hồ sơ, giao diện, thông báo, quyền riêng tư, xác nhận xóa, danh sách lưu và trạng thái lưu trống. |
| S07–S09 | 5 | 09–10 | Tổng quan, danh sách nhà/phòng, form thêm phòng, danh sách tin và soạn tin. |
| S10–S13 | 6 | 11–12 | Inbox có dữ liệu, hội thoại gửi lỗi, đề xuất lịch, lịch chờ xác nhận, form yêu cầu và yêu cầu mới gửi. |
| S14–S19 | 8 | 13–15 | Hồ sơ thuê, điều khoản và bàn giao, kỳ điện nước, hóa đơn và cọc, bảo trì, gia hạn, trả phòng và đối soát. |
| S20–S21 | 3 | 15–16 | Thông báo, form báo cáo và lịch sử báo cáo. |

Số liệu theo dữ liệu mẫu và thời điểm thử, gồm số ảnh, KPI, hạn hợp đồng và giờ còn chọn được. Android giữ thanh hệ thống, cỡ vùng chạm theo thành phần dùng chung và xuống dòng nội dung dài. Phòng đã lưu dùng thanh tiêu đề chung. Trạng thái trống ở chế độ người thuê hiển thị bốn tab với Tài khoản được chọn, và có thể điều hướng qua các tab như W1. Các hành động xác nhận giữ điều kiện nghiệp vụ, gồm yêu cầu xác nhận xóa tài khoản và hai khoản cọc/công nợ riêng theo AC-11.
