# Rentora

Ứng dụng Android Native cho tìm và quản lý phòng trọ tại Việt Nam. Bản Debug mở ở Khám phá với dữ liệu mẫu để kiểm các luồng của ba MVP. [Tiến độ triển khai](RENTORA_IMPLEMENTATION_PROGRESS.md) · [Đặc tả nghiệp vụ](RENTORA_SYSTEM_DESIGN.md)

Foundation Finalization đã **CLOSED** theo kết quả nghiệm thu tại `c57d84a`. Project Setup và Business & System Design đã hoàn tất, UI/UX Readiness là **GO**. Cloud Development Integration được chấp nhận với một hạng mục hoãn. [Trạng thái chốt Foundation](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại)

## Build và chạy trên Windows

1. Mở thư mục root trong Android Studio stable hỗ trợ AGP 9.2 và SDK Platform 37.0. Đợt nghiệm thu dùng **Rabbit 2 2026.2.2 Patch 3** bản ZIP của Google. Bản portable nằm trong `.rentora-local/studio-rabbit2/`. Gradle dùng JDK 17 theo `.gradle/config.properties` của project. Khi mở ở máy khác, chọn JDK 17 trong **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK**, rồi dùng **Sync Project with Gradle Files**. [Bảng tương thích Android Studio](https://developer.android.com/studio/releases/index#android_gradle_plugin_and_android_studio_compatibility)
2. Trong SDK Manager, cài **Android SDK Platform 37.0** nếu SDK hiện tại chưa có. Build Tools 36.0.0 là mặc định của AGP 9.2. `targetSdk` vẫn là 36 và `minSdk` là 26.
3. Chọn variant **debug** và chạy cấu hình **app** trên Emulator/AVD. Launcher hiển thị **Rentora · UI mẫu**. Vào **Tài khoản** để đăng nhập mẫu hoặc mở **Trạng thái dịch vụ** để kiểm cấu hình Supabase và Firebase. Dùng ảnh hệ thống **Google Play** khi chạy kiểm thử Firebase.

Từ PowerShell, điều chỉnh hai đường dẫn cho máy đang dùng. Các biến bên dưới chỉ có hiệu lực trong phiên lệnh.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Zulu\zulu-17'
$env:ANDROID_HOME = 'D:\SDK'
.\gradlew.bat --version
.\gradlew.bat :app:assembleDebug lintDebug testDebugUnitTest
adb devices
$avd = 'emulator-5556' # Thay bằng serial AVD đã chọn.
adb -s $avd install -r app/build/outputs/apk/debug/app-debug.apk
adb -s $avd shell am start -n vn.rentora.app.debug/vn.rentora.app.MainActivity
```

Lần nghiệm thu dùng Zulu JDK 17.0.21.1 trong `.rentora-local/jdk17/`. Nếu dùng bản này, chọn thư mục chứa `bin/java.exe` làm `JAVA_HOME`. Lần đầu build cần kết nối Gradle Distributions, Google Maven, Maven Central và Gradle Plugin Portal. APK Debug nằm ở `app/build/outputs/apk/debug/app-debug.apk`. Application ID là `vn.rentora.app.debug`. Các luồng UI mẫu dùng nguồn dữ liệu của variant Debug. Phần kiểm chứng kết nối mặc định chạy với Supabase bị tắt và vẫn khởi động khi thiếu cấu hình Firebase.

Để kiểm lại các luồng UI mẫu, dùng PowerShell 7 và AVD `Rentora_Validation_API_33`. Chạy `launch` rồi `market` để đăng nhập mẫu với vai trò người thuê. Từ đó, chạy `notices` để kiểm thông báo, `moveIn` để bàn giao P.301 từ hai vai trò hoặc `account` để chuyển sang chủ trọ. Từ chế độ chủ trọ, các pha `management`, `verification`, `connection`, `viewingStates`, `handoff` và `operations` kiểm các màn theo vai trò. `sessionExpiry` cần mở từ thanh điều hướng của một phiên đã đăng nhập mẫu. `offline`, `mockEmail`, `widths`, `deepLinks`, `adaptivity`, `keyboard` và `reducedMotion` tự mở lại ứng dụng sau khi cài APK. Script xác nhận đúng AVD, ghi ảnh tại `.rentora-local/ui-evidence` và khôi phục các cài đặt AVD đã đổi trong quá trình kiểm.

```powershell
pwsh -NoProfile -File .\validation\android\ui-smoke.ps1 -Phase launch -Device emulator-5556
```

Để kiểm liền bản xem trước, lời mời, bàn giao và gia hạn, chạy lần lượt `launch`, `market`, `previewCosts`, `invite`, `moveIn` và `renewal` trên cùng AVD. `previewCosts` chuyển sang chủ trọ, `invite` trở lại người thuê. `moveIn` kích hoạt P.301 để `renewal` có thể tạo và xác nhận điều khoản mới. Chuỗi `launch`, `market`, `report` kiểm gửi báo cáo và mở lại từ lịch sử Tài khoản.

Chuỗi `launch`, `market`, `moveIn`, `meterCycle`, `maintenance`, `opsAdaptivity` kiểm điện nước, hóa đơn, thu và đảo khoản, vòng đời phiếu bảo trì và bố cục với chữ 130%. `chat` và `requestReview` có thể chạy khi đang ở chế độ người thuê sau `market`.

Chuỗi `launch`, `market`, `moveIn`, `checkout`, `relet` kiểm xác nhận trả phòng của hai bên, đối soát hai số dư riêng, cập nhật Tổng quan và tạo hồ sơ nháp mới cho đúng phòng đã trả. `externalCheckout` kiểm căn cứ bàn giao và căn cứ xác nhận đối soát của khách ngoài từ chế độ chủ trọ hoặc ngay sau `checkout`.

Chuỗi `launch`, `savedRooms`, `savedFromAccount`, `revokedNotice` kiểm trạng thái rỗng, chuyển từ Tài khoản chủ trọ sang Khám phá và chặn mở hội thoại đã mất quyền. Từ Tổng quan chủ trọ, `listingReview` kiểm gửi lại tin bị từ chối, còn `listingPause` kiểm việc tạm ẩn và hành vi của phòng đã lưu cùng hội thoại cũ.

Chạy tiếp `transferEvidence` từ phiên người thuê để kiểm chọn ảnh, chờ đối chiếu, chủ trọ ghi nhận thực nhận và đảo khoản có lý do. Sau đó chạy `verificationSubmission` từ Tổng quan chủ trọ để kiểm gửi hồ sơ xác minh. Cả hai pha dùng ảnh tổng hợp của lần `launch` và xóa bản sao trên AVD sau khi chọn.

`transferPdf` chạy cùng luồng với PDF tổng hợp. Từ Tổng quan chủ trọ, `depositLedger` kiểm chặn hoàn quá số dư và ghi nhận hoàn cọc, rồi `depositReversal` kiểm bút toán đảo và đối chiếu hóa đơn riêng. `coldMarketplace` kiểm lỗi tải khi chưa có cache, thử lại và thư viện ảnh. Script khôi phục Wi-Fi và dữ liệu di động sau lượt thử.

Để mở dữ liệu cho trạng thái UI cụ thể, dùng `launch` với `-Scenario` trong bản Debug. Chẳng hạn, chọn `connection-error`, chạy `mockSignIn`, rồi `inboxError` để kiểm thử lại Inbox. Dùng `management-verification-submit-error`, chạy `mockSignIn` và `hostMode`, rồi `verificationRetry` để kiểm giữ form khi gửi lỗi. Gọi `launch` không kèm `-Scenario` để trở về dữ liệu mẫu mặc định.

Chạy `listingDraftPhoto` sau `launch`, `mockSignIn` và `hostMode` để kiểm nháp có ảnh. Dùng `management-listing-expired` ở bước `launch`, rồi chạy `mockSignIn`, `hostMode` và `listingExpired` để kiểm gửi duyệt lại tin hết hạn.

Các pha `viewingProposal`, `noticeBadge`, `maintenanceVisual` và `renewalPreview` chụp và kiểm bổ sung trạng thái W1. Xem kết quả **UI IMPLEMENTATION COMPLETE**, bảng đối chiếu 47 frame và đường dẫn bằng chứng trong [tiến độ triển khai](RENTORA_IMPLEMENTATION_PROGRESS.md#đối-chiếu-47-frame-w1).

## Supabase local

Cần Docker Desktop Linux engine hoạt động và Node.js 20 trở lên khi cài CLI qua npm. CLI pin ở **3.5.0**. Cài cục bộ vào thư mục đã được Git ignore.

```powershell
npm.cmd install --prefix .rentora-local/cli supabase@3.5.0 --no-audit --no-fund
$cli = '.\.rentora-local\cli\node_modules\.bin\supabase.cmd'
& $cli start -x studio,postgres-meta,storage-api,realtime,imgproxy,logflare,vector,edge-runtime,supavisor --output json | Out-Null
```

Stack local có PostgreSQL 17, Auth, PostgREST, Kong và Mailpit. Dùng API cổng 54321 và Mailpit tại [localhost:54324](http://127.0.0.1:54324). Cấu hình email yêu cầu xác minh và chạy được luồng recovery ở backend. Stack CLI hiện publish các cổng trên interface máy host. Chạy với dữ liệu kiểm thử trên mạng tin cậy và dùng `& $cli stop` khi xong.

Cấp URL và publishable key thực của stack đang chạy. Cách đã kiểm chứng trên Emulator là ADB reverse và URL `http://127.0.0.1:54321`. Chọn serial AVD trước khi thao tác. Emulator có route tới máy host có thể dùng `http://10.0.2.2:54321` trực tiếp.

```powershell
$status = (& $cli status --output json 2>$null | Out-String) | ConvertFrom-Json
adb -s $avd reverse tcp:54321 tcp:54321
$env:GRADLE_USER_HOME = Join-Path (Get-Location).Path '.rentora-local\gradle'
$env:RENTORA_ENVIRONMENT = 'local'
$env:RENTORA_SUPABASE_URL = 'http://127.0.0.1:54321'
$env:RENTORA_SUPABASE_PUBLISHABLE_KEY = $status.PUBLISHABLE_KEY
.\gradlew.bat :app:assembleDebug
adb -s $avd install -r app/build/outputs/apk/debug/app-debug.apk
```

Trong app, mở **Trạng thái dịch vụ → Kiểm tra kết nối Auth**. Phép thử dùng cùng HTTP client của Supabase SDK. Nếu Health lỗi, kiểm tra stack bằng `& $cli status` và tunnel bằng `adb -s $avd reverse --list`. Khi kết thúc, gỡ tunnel bằng `adb -s $avd reverse --remove tcp:54321`.

Gradle ưu tiên `rentora.environment`, `rentora.supabaseUrl`, `rentora.supabasePublishableKey` từ Gradle properties. Phiên Local dùng Gradle user home riêng để cấu hình Dev trong thư mục người dùng không ghi đè ba biến môi trường Local. Để thử `disabled`, đặt `RENTORA_ENVIRONMENT=disabled` trong chính phiên Local rồi build lại. Đóng phiên đó trước khi quay lại cấu hình Dev của IDE.

Stack mặc định phục vụ Auth và Mailpit. Để kiểm Storage, Realtime, Edge và PostgreSQL bằng fixture tổng hợp, dừng stack mặc định để giải phóng cổng rồi chạy các lệnh sau trong PowerShell 7. Script tạo project `rentora-foundation-validation` riêng. Lệnh `Stop` xóa volume của project thử nghiệm.

```powershell
.\supabase\validation\local.ps1 Start
try {
    .\supabase\validation\local.ps1 Test
} finally {
    .\supabase\validation\local.ps1 Stop
}
```

## Backend nghiệp vụ — DB-02 local

Migration nghiệp vụ ở `supabase/migrations/`. Bộ thử [DB-02](supabase/tests/db02/run.ps1) dùng project local riêng, không reset database hoặc thay cấu hình/fixture Foundation. Chạy bằng PowerShell 7 với Docker Desktop và CLI đã pin ở trên:

```powershell
.\supabase\tests\db02\run.ps1 -Action Start -Lane a
.\supabase\tests\db02\run.ps1 -Action Test -Lane a
.\supabase\tests\db02\run.ps1 -Action Start -Lane b -WithFoundation
.\supabase\tests\db02\run.ps1 -Action Test -Lane b -WithFoundation
.\supabase\tests\db02\run.ps1 -Action Stop -Lane a
.\supabase\tests\db02\run.ps1 -Action Stop -Lane b
```

Hai project `rentora-db02-a/b` dùng API 55431/55531, PostgreSQL 55432/55532. Lane b bật Storage/Realtime local chỉ để nạp đủ fixture gốc cho test tương thích; không chạy lại nghiệm thu Foundation. Stop giữ volume. Test đóng/unlink account tổng hợp rồi xóa đúng Auth user đã tạo; lịch sử bất biến tổng hợp được giữ trong volume local. Không dùng runner này cho Hosted.

Runner expose riêng `api` trong cluster thử sau migration. Role nghiệp vụ dùng adapter `private` để kiểm Auth hiện hành, với quyền EXECUTE tường minh. Hosted deploy và runtime chờ lượt riêng. [Bằng chứng DB-02](RENTORA_IMPLEMENTATION_PROGRESS.md#db-02--security-baseline--identity) · [Tương thích Hosted](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#tuong-thich-hosted)

## Backend nghiệp vụ — DB-03 local

[G02 và contract nhà/phòng](RENTORA_SYSTEM_DESIGN.md#154-g02--ma-trận-quyền-nhà-đã-chốt-tại-db-03) đã triển khai local; [bằng chứng DB-03](RENTORA_IMPLEMENTATION_PROGRESS.md#db-03--property--permission-scope). Dùng hai project mới, không reset hoặc áp lên Hosted:

```powershell
.\supabase\tests\db03\run.ps1 -Action Start -Lane a
.\supabase\tests\db03\run.ps1 -Action Test -Lane a -Upgrade
.\supabase\tests\db03\run.ps1 -Action Start -Lane b
.\supabase\tests\db03\run.ps1 -Action Test -Lane b
.\supabase\tests\db03\run.ps1 -Action Stop -Lane a
.\supabase\tests\db03\run.ps1 -Action Stop -Lane b
```

Project rentora-db03-a/b dùng API 55631/55731, database 55632/55732. Lane a kiểm upgrade từ DB-02 có identity; lane b full chain. Runner chạy SQL/DB-03 API và regression identity DB-02. TOTP chỉ bật cho synthetic users trong config local riêng để kiểm signed AAL2 thật; token/secret chỉ truyền trong bộ nhớ, không log. Stop giữ volume. Cleanup archive tài sản của lượt thử trước khi đóng/unlink account, xóa đúng Auth user của lượt; giữ audit/business history. Không chạy lại Foundation/UI/preflight hoặc thay cấu hình cloud.

## Backend nghiệp vụ — DB-04 local

DB-04 dùng project riêng có Auth TOTP, Storage private và Edge. Lane a kiểm upgrade có dữ liệu DB-03. Lane b cài từ database mới. [Contract](RENTORA_SYSTEM_DESIGN.md#1621-db-04--publication-media-và-moderation) · [Bằng chứng](RENTORA_IMPLEMENTATION_PROGRESS.md#db-04--publication-media--moderation)

```powershell
.\supabase\tests\db04\run.ps1 -Action Start -Lane a
.\supabase\tests\db04\run.ps1 -Action Test -Lane a -Upgrade
.\supabase\tests\db04\run.ps1 -Action Start -Lane b
.\supabase\tests\db04\run.ps1 -Action Test -Lane b
.\supabase\tests\db04\run.ps1 -Action Stop -Lane a
.\supabase\tests\db04\run.ps1 -Action Stop -Lane b
```

API ở 55831/55931, database ở 55832/55932. Runner kiểm DB-04 và regression DB-02/03 trong cluster riêng. `-SkipRegression` dùng khi chỉ kiểm lại Edge/DB-04. Edge tải các dependency npm đã pin khi cần. Fixture dọn đúng path tổng hợp qua Storage API và giữ volume khi dừng. Hosted deployment có checklist riêng trong kế hoạch.

## Backend nghiệp vụ — DB-05 local

Dùng PowerShell 7, Node 24 và Docker Desktop. Lane a nâng cấp dữ liệu tổng hợp DB-04, đối chiếu listing/report/favorite và owner trước/sau. Lane b cài từ database mới. Chạy `Prepare` một lần cho mỗi stack mới và chạy lại khi có migration mới. [Contract DB-05](RENTORA_SYSTEM_DESIGN.md#1631-db-05--contract-local-của-kết-nối-và-sự-kiện)

```powershell
.\supabase\tests\db05\run.ps1 Start a
.\supabase\tests\db05\run.ps1 Prepare a -Upgrade
.\supabase\tests\db05\run.ps1 Test a
.\supabase\tests\db05\run.ps1 Start b
.\supabase\tests\db05\run.ps1 Prepare b
.\supabase\tests\db05\run.ps1 Test b
.\supabase\tests\db05\run.ps1 Stop a
.\supabase\tests\db05\run.ps1 Stop b
```

Project `rentora-db05-a/b` dùng API 56031/56131 và database 56032/56132. Runner cấu hình Realtime private-only cho tenant local, kiểm JWT, Data API, WebSocket, Storage, Edge và hồi quy DB-02–04. Dùng `-SkipRegression` khi chỉ kiểm lại DB-05. `Stop` giữ volume, fixture không reset database. Việc bật Realtime private-only trên Hosted thuộc lượt triển khai riêng.

## Backend nghiệp vụ — DB-06 local

Dùng PowerShell 7, Node 24 và Docker Desktop. Lane a tạo dữ liệu DB-05 trước khi áp DB-06 rồi so hash. Lane b bắt đầu từ database mới. [Contract DB-06](RENTORA_SYSTEM_DESIGN.md#1641-db-06--contract-và-persistence)

```powershell
.\supabase\tests\db06\run.ps1 Start a
.\supabase\tests\db06\run.ps1 Prepare a -Upgrade
.\supabase\tests\db06\run.ps1 Test a
.\supabase\tests\db06\run.ps1 Start b
.\supabase\tests\db06\run.ps1 Prepare b
.\supabase\tests\db06\run.ps1 Test b
.\supabase\tests\db06\run.ps1 Stop a
.\supabase\tests\db06\run.ps1 Stop b
```

Project `rentora-db06-a/b` dùng API 56231/56331 và database 56232/56332. `Prepare` cấu hình helper Auth và Realtime private-only cho tenant local. Suite dùng JWT, Storage/Edge với PDF tổng hợp, WebSocket thật và hồi quy DB-02–05. Lời mời dùng digest fixture và claim qua Data API. DB-09 phụ trách kênh giao email. `-SkipRegression` dùng khi kiểm lại DB-06. `Stop` giữ volume và lịch sử nghiệp vụ.

## Backend nghiệp vụ — DB-07 local

Dùng PowerShell 7, Node 24 và Docker Desktop. Lane a tạo hồ sơ DB-06 đang ở, lưu fingerprint điều khoản/bàn giao/chỉ số đầu, rồi áp DB-07 và so lại. Lane b cài từ database mới. [Quy tắc và contract DB-07](RENTORA_SYSTEM_DESIGN.md#1642-db-07--quy-tắc-và-contract-tài-chính)

```powershell
.\supabase\tests\db07\run.ps1 Start a
.\supabase\tests\db07\run.ps1 Prepare a -Upgrade
.\supabase\tests\db07\run.ps1 Test a
.\supabase\tests\db07\run.ps1 Start b
.\supabase\tests\db07\run.ps1 Prepare b
.\supabase\tests\db07\run.ps1 Test b
.\supabase\tests\db07\run.ps1 Stop a
.\supabase\tests\db07\run.ps1 Stop b
```

Project `rentora-db07-a/b` dùng API 56431/56531 và database 56432/56532. Dùng `-SkipRegression` khi chỉ kiểm lại DB-07 hoặc action `Regression` để kiểm DB-02–06. Runner sử dụng JWT, ảnh/PDF Storage–Edge và Realtime private-only. `Stop` giữ volume và lịch sử, dữ liệu fixture được giới hạn trong hai project local.

## Backend nghiệp vụ — DB-08 local

Dùng PowerShell 7, Node 24 và Docker Desktop. Lane a kiểm nâng cấp dữ liệu DB-07 gồm invoice đã phát hành, dòng hóa đơn, khoản thực thu, cọc và revision. Lane b cài từ database mới. [Contract DB-08](RENTORA_SYSTEM_DESIGN.md#1643-db-08--contract-vòng-đời-và-đối-soát)

```powershell
.\supabase\tests\db08\run.ps1 Start a
.\supabase\tests\db08\run.ps1 Prepare a -Upgrade
.\supabase\tests\db08\run.ps1 Test a
.\supabase\tests\db08\run.ps1 Start b
.\supabase\tests\db08\run.ps1 Prepare b
.\supabase\tests\db08\run.ps1 Test b
.\supabase\tests\db08\run.ps1 Stop a
.\supabase\tests\db08\run.ps1 Stop b
```

Hai project `rentora-db08-a/b` dùng API 56631/56731 và database 56632/56732. `Test` chạy nghiệm thu DB-08 và hồi quy DB-02–07. `-SkipRegression` chỉ chạy DB-08. Runner dùng JWT, Storage/Edge và Realtime private-only. `Stop` giữ volume và lịch sử tổng hợp.

## Backend nghiệp vụ — DB-09 local

Dùng PowerShell 7, Node 24 và Docker Desktop. Lane a cài mới ở cổng API 56831. Lane b áp DB-08 trước, tạo dữ liệu tổng hợp, sau đó nâng cấp ở cổng 56931 và so fingerprint lịch sử. Chạy `Prepare -Upgrade` một lần cho lane b mới. Hai lane dùng JWT, Data API, Edge, Storage và Realtime local.

```powershell
./supabase/tests/db09/run.ps1 -Action Start -Lane a
./supabase/tests/db09/run.ps1 -Action Prepare -Lane a
./supabase/tests/db09/run.ps1 -Action Test -Lane a
./supabase/tests/db09/run.ps1 -Action Start -Lane b
./supabase/tests/db09/run.ps1 -Action Prepare -Lane b -Upgrade
./supabase/tests/db09/run.ps1 -Action Test -Lane b
```

`Test` chạy kiểm kê quyền, nhóm DB-09 và hồi quy DB-02–08. Để kiểm riêng, dùng `-SkipRegression` hoặc `-Action Regression`. `-Action Catalog` in quyền hợp đồng và `-Action Stop` dừng lane chỉ định, giữ volume. Test dùng transports tổng hợp và đặt lại allowlist push sau chạy. [Nghiệm thu và runbook Hosted](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#17-db-09--backend-integration-acceptance)

**Tương thích Hosted Dev** dùng adapter `private` cho Auth và Realtime. Để tái lập từ đầu, dùng runner trên với `-Compatibility` cho cả `Start`, `Prepare` và `Test`. Lane a cài mới 59 version. Lane b nạp nguyên 58 version tại `eb8b44e` từ Git, tạo dữ liệu tổng hợp rồi áp riêng `05900`. Trên Hosted, checklist triển khai, điểm phục hồi và smoke vẫn cần xác nhận trong lượt được phê duyệt riêng. [Chiến lược migration và DDL](RENTORA_DATABASE_IMPLEMENTATION_PLAN.md#tuong-thich-hosted)

**Rentora-Dev Hosted** đã áp 59 migration và rerun báo 0 migration. Data API chỉ expose `api`. Ba bucket media private, Realtime private-only và hai Edge media đã cấu hình. Bản sao phục hồi Auth nằm ngoài Git. Trạng thái nghiệm thu, giới hạn worker và các cổng email/FCM nằm trong báo cáo triển khai. [Bằng chứng triển khai](RENTORA_IMPLEMENTATION_PROGRESS.md#hosted-auth-recovery-va-trien-khai)

## Authentication trên Dev

AUTH-01 dùng lại Supabase Auth PKCE và Android Keystore. Khi khởi động hoặc đổi phiên, app xác minh Auth user và đọc `api.me` trước khi mở màn hình riêng tư. Hồ sơ và ảnh đại diện dùng API, Storage riêng tư và Edge của Dev. Các màn hình MVP 1 dùng dữ liệu Dev như mô tả bên dưới. Chế độ Người thuê/Chủ trọ chỉ đổi giao diện. Debug có thể chạy UI demo khi cấu hình `disabled` hoặc mở một kịch bản QA.

Chạy unit test với `.\gradlew.bat :app:testDebugUnitTest :core:network:testDebugUnitTest`. Script `supabase/validation/hosted/auth01.ps1` kiểm Auth/Data API trên Rentora-Dev bằng fixture tổng hợp và xác minh dọn tài khoản. Để kiểm AVD, cài APK Debug môi trường `dev` và APK kiểm thử lên AVD riêng `Rentora_Auth01_API_33`. Truyền serial của thiết bị qua `-Emulator emulator-<port>`. Credential tổng hợp đến APK kiểm thử qua socket tạm trong bộ nhớ. Credential quản trị chỉ dùng ở máy chạy script.

AUTH-02 tích hợp đăng ký, đăng nhập, gửi lại email xác minh và đổi mật khẩu từ email khôi phục. Debug dùng URL PKCE hiện có `vn.rentora.app.debug://auth/callback`. Mở link trên AVD hoặc thiết bị đã gửi yêu cầu để ứng dụng tìm được verifier. Sau khi đặt lại mật khẩu, đăng nhập bằng mật khẩu mới.

Để lặp lại nghiệm thu local, chạy `supabase/validation/auth02-local.ps1 -Action Start`. Build và cài APK Debug môi trường `local` trỏ tới `http://127.0.0.1:54321` cùng APK instrumentation trên AVD `Rentora_Auth02_API_33`. Chạy `supabase/validation/auth02-local.ps1 -Action Test -Emulator emulator-<port>`. Script đọc email từ Mailpit, đi qua callback Android và dọn đúng user cùng email tổng hợp đã tạo. Dùng `-Action Stop` để dừng stack cô lập.

Nghiệm thu Hosted Email Auth cần hộp thư được chủ dự án cho phép và chưa gắn với tài khoản Rentora hiện có. SMTP mặc định của Supabase chỉ gửi cho thành viên nhóm dự án và có quota 2 email mỗi giờ trên toàn project. Đăng ký và recovery cần một email mỗi luồng. Nếu thử gửi lại, dành lượt gửi ở cửa sổ quota tiếp theo. [Điều kiện nghiệm thu còn lại](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md#nghiệm-thu-email-và-liên-kết-trên-hosted) · [Giới hạn SMTP](https://supabase.com/docs/guides/auth/testing-auth-flows)

### Kiểm tra S05 và vòng đời tài khoản trên Dev

Cài APK Debug `dev` và APK instrumentation cùng bản build trên AVD riêng `Rentora_Auth04_API_33` ở trạng thái khách. Dùng Supabase CLI đã đăng nhập và thay `<port>` bằng cổng AVD.

```powershell
.\supabase\validation\hosted\auth01.ps1 -Auth04 -Emulator emulator-<port>
```

Script kiểm đúng dự án và AVD, tạo hai người dùng tổng hợp, thử hồ sơ và avatar, đợi hơn 5 phút để kiểm yêu cầu xóa với AMR cũ rồi xác thực lại bằng mật khẩu. Ca thứ hai đổi mật khẩu, kiểm hạn chế và thu hồi phiên. Thêm `-SessionOnly` để chỉ chạy phần mật khẩu và phiên với một fixture. Script dọn ảnh và Auth user do lượt thử tạo, giữ lịch sử tài khoản. Không dùng tài khoản cá nhân. [Phạm vi AUTH-04](RENTORA_AUTHENTICATION_IMPLEMENTATION_PLAN.md#auth-04-và-ranh-giới-phase-02)

### Google trên Android Debug

Với APK `dev`, từ Khám phá chọn **Phòng đã lưu → Tiếp tục với Google**. Dùng Chrome trong cùng hồ sơ Android. Sau khi Google xác nhận, cho phép mở Rentora. App kiểm tra người dùng và `api.me` trước khi mở Phòng đã lưu. Nếu đóng trình duyệt giữa chừng, chọn **Hủy và quay lại đăng nhập** để hủy giao dịch, rồi bắt đầu lượt mới. Không chia sẻ URL trả về. Mỗi lượt mới dùng verifier mới, vì vậy hãy hoàn tất liên kết email đang chờ trước khi chuyển phương thức.

Để kiểm thử tự động, dùng hai APK cùng môi trường trên AVD riêng. Lệnh cho từng ca là `adb -s $avd shell am instrument -w -e mode $mode vn.rentora.app.debug.test/vn.rentora.app.validation.FoundationValidationRunner`.

- **Local** dùng AVD AUTH-02, endpoint loopback đã dừng và không còn reverse cổng 54321. Chạy lần lượt `auth03_begin`, `auth03_cancel`, `auth03_denied`, `auth03_failure`, `auth03_offline`. Hai lần chạy đầu kiểm khôi phục giao dịch sau khi đổi tiến trình. Các lỗi dùng callback tổng hợp.
- **Dev** dùng AVD AUTH-01. Sau đăng nhập Google thật với tài khoản thử được phép, chạy `auth03_first`. Ca này kiểm tra phiên, lưu tạm cặp ID mã hóa trong kho no-backup của AVD và đăng xuất phiên trên thiết bị. Đăng nhập lại bằng cùng tài khoản, chạy `auth03_repeat` để so sánh hai ID và xóa mốc đối chiếu.

**HTTPS App Links chưa được xác minh.** Release cần domain do dự án kiểm soát, chứng chỉ Play App Signing và `https://<domain>/.well-known/assetlinks.json` cho `vn.rentora.app`. Khi có đủ điều kiện, thêm đúng route HTTPS vào manifest với `autoVerify`, parser và allowlist Supabase theo variant. Kiểm tra bằng `adb shell pm get-app-links vn.rentora.app` và mở link thật từ ngoài app. Custom scheme chỉ dùng trên Debug. [Xác minh App Links](https://developer.android.com/training/app-links/verify-android-applinks)

## Dữ liệu thật MVP 1 trên Dev

S01–S03, S06–S09 và S21 dùng Data API, Storage riêng và Edge hiện có. Xem [hợp đồng, cache và phạm vi từng màn hình](RENTORA_REAL_DATA_INTEGRATION_PLAN.md). S07 chỉ hiện số liệu được cấp từ `property_stats`. Chức năng liên lạc, thuê và tài chính chi tiết vẫn thuộc các giai đoạn tiếp theo. Danh mục hoặc tin trống trên Dev có thể là kết quả đúng. App không tự chèn dữ liệu mẫu.

Để kiểm tra, cấu hình Debug `dev`, dùng JDK 17, PowerShell 7, Node và Supabase CLI đã đăng nhập với quyền tạo và dọn fixture Rentora-Dev. Dùng AVD thử riêng `Rentora_Auth04_API_33` đang đăng xuất, không chứa dữ liệu cá nhân. Ví dụ với serial `emulator-5566` sau khi đối chiếu tên AVD và cài cả hai APK Debug vừa build.

```powershell
.\supabase\validation\hosted\auth01.ps1 -Marketplace -Emulator emulator-5566
```

Script kiểm đích, tạo tạm ba tài khoản, địa bàn và tiện ích riêng, dùng moderator tổng hợp AAL2 giới hạn theo nhà để duyệt hai tin thử có thời hạn ngắn. Trong lúc chạy, tin tổng hợp có thể xuất hiện trên Dev. Script tắt rồi khôi phục mạng AVD để kiểm tra Room. Đừng đóng AVD hoặc cho máy ngủ giữa lượt. Kiểm tra kết quả dọn Auth, quyền tạm, danh mục, đối tượng staged và việc ẩn tin. Lịch sử giao dịch, audit và chứng từ đã gắn được giữ theo chính sách. Không dùng reset hoặc xóa hàng loạt. Nếu lượt chạy ngắt sau khi đã lưu trữ và thu hồi quyền, `-RecoverMarketplace` chỉ dùng riêng với mã chính xác của nhóm đã kiểm tra, không nhận serial.

## Kết nối dịch vụ dev khi có tài khoản

### Supabase và Google Auth

1. Trong Supabase Dashboard, chọn **New project**, tạo project dev riêng trên **Free** tại **Southeast Asia (Singapore)**. Lấy **Project URL** từ **Connect** và **Publishable key** (`sb_publishable_…`) từ **Settings → API Keys**.
2. Đặt `RENTORA_ENVIRONMENT=dev`, `RENTORA_SUPABASE_URL=https://<project-ref>.supabase.co` và `RENTORA_SUPABASE_PUBLISHABLE_KEY` trong phiên build riêng. Build lại, cài APK vào AVD và mở **Trạng thái dịch vụ → Kiểm tra kết nối Auth** để xác nhận HTTPS.
3. Tại **Authentication → Sign In / Providers**, bật Email và **Confirm email**. Dùng tài khoản thử nghiệm trong nhóm project với SMTP mặc định. Cấu hình SMTP riêng nếu cần thử người nhận ngoài nhóm. Đăng ký **Site URL** và redirect thực ở **Authentication → URL Configuration** khi luồng email có URL đích.
4. Với browser OAuth, vào **Google Auth Platform → Audience**, đặt **External / Testing** và thêm tài khoản thử. Tại **Clients**, tạo **Web application** với **Authorized redirect URI** đúng theo Dashboard, `https://<project-ref>.supabase.co/auth/v1/callback`. Trong **Supabase Authentication → Sign In / Providers → Google**, bật provider và nhập Web client ID và secret trực tiếp vào Dashboard. Nếu Google báo `redirect_uri_mismatch`, đối chiếu URI từng ký tự trên chính Web client có ID đang khai báo trong Supabase. Lưu cấu hình và bắt đầu một lượt đăng nhập mới trên Android.
5. Trong Supabase **Authentication → URL Configuration → Redirect URLs**, thêm chính xác `vn.rentora.app.debug://auth/callback`. Đây là URI kỹ thuật của bản Debug. Google Cloud vẫn dùng `https://<project-ref>.supabase.co/auth/v1/callback`. Để kiểm trên AVD, cài APK Dev và mở Activity kiểm chứng bằng lệnh sau.

   ```powershell
   adb -s $avd shell am start -n vn.rentora.app.debug/vn.rentora.app.validation.GoogleOAuthValidationActivity
   ```

   Chọn **Thử đăng nhập Google** và dùng tài khoản thử đã có trong **Google Auth Platform → Audience → Test users** khi project ở chế độ Testing. App hiển thị **Đã đổi mã PKCE và lưu phiên Supabase** khi callback thành công. Đóng tiến trình, mở lại màn hình Rentora và xác nhận **Đã có phiên đăng nhập**. Bản Release sẽ cần App Link đã xác minh ở lát cắt Auth.

6. Kiểm Hosted Email Auth bằng hộp thư thử đủ điều kiện nhận email từ Dev. Xác nhận lần đăng nhập đầu bị chặn trước khi mở email xác minh, sau đó đăng nhập lại. Kiểm link recovery mở callback Android đã khai báo và mật khẩu mới dùng được. Xem điều kiện hộp thư ở phần **Kiểm chứng Hosted Dev**.

[Supabase Google provider](https://supabase.com/docs/guides/auth/social-sign-in/auth-google) · [Supabase SMTP](https://supabase.com/docs/guides/auth/auth-smtp)

### Kiểm chứng Hosted Dev

Đăng nhập Supabase CLI bằng tài khoản có quyền trên project Dev. CLI lưu thông tin đăng nhập tại máy đang dùng.

```powershell
$cli = '.\.rentora-local\cli\node_modules\.bin\supabase.cmd'
& $cli login
& $cli projects list
.\supabase\validation\hosted\run-db.ps1 -ProjectRef '<project-ref>'
```

Chạy runner bằng PowerShell 7. Runner đối chiếu project ref với URL Dev đang cấu hình, kiểm tên tài nguyên còn trống, áp và gỡ SQL fixture. Hai tài khoản tổng hợp dùng để kiểm Data API, explicit grants, RLS, RPC, Storage và Realtime riêng. Edge health kiểm JWT với Supabase Auth. Kết quả Hosted, gồm region, gói và cấu hình hiện hành, nằm ở [mục 22.4 tài liệu nền tảng](RENTORA_TECHNICAL_FOUNDATION.md#224-nghiệm-thu-các-hạng-mục-cloud-dev-còn-lại).

**Hosted Email Auth E2E — DEFERRED UNTIL AUTHENTICATION IMPLEMENTATION.** Lúc nghiệm thu, SMTP mặc định của Rentora Dev chỉ gửi tới địa chỉ thuộc team và giới hạn 2 email mỗi giờ. Hộp thư duy nhất của team đã gắn với tài khoản Google OAuth trên Dev. Khi triển khai Authentication, bắt buộc kiểm đầu cuối Signup, Verification, Password Recovery và Android Callback bằng hộp thư thử đủ điều kiện. Giữ Confirm email và các yêu cầu bảo mật đã chốt. [Giới hạn SMTP Supabase](https://supabase.com/docs/guides/auth/auth-smtp)

Khi triển khai migration nghiệp vụ đầu tiên, đối chiếu quyền mặc định của schema `public` trên Hosted Dev và xác minh explicit grants cho từng contract `api`. [Quyền PostgreSQL, RLS và RPC](RENTORA_SYSTEM_DESIGN.md#151-postgresql-grants-rls-và-rpc)

### Firebase dev

1. Tạo Firebase project **Spark** dành cho dev. Đăng ký Android app có package **`vn.rentora.app.debug`**.
2. Tải cấu hình thật và đặt tại `app/src/debug/google-services.json`. Giữ riêng config theo variant và để Google Services kiểm khớp package. Không dùng file ở root của module để áp chung cho hai variant.
3. Chạy `.\gradlew.bat :app:processDebugGoogleServices :app:assembleDebug`, cài lên AVD Google Play và mở **Trạng thái dịch vụ**. Dòng Firebase đã khởi tạo xác nhận SDK đọc được cấu hình. FCM auto-init và Crashlytics collection tắt mặc định trong manifest.
4. Khi đã được phép chạy telemetry thử, dùng AVD lấy token một lần và gửi FCM HTTP v1 tới đúng token đó. Kiểm foreground, background và trạng thái từ chối quyền thông báo, rồi thu hồi token. Khi thử Crashlytics, mở lại app sau lỗi tổng hợp và gửi báo cáo một lần. Xác nhận mục **Crashlytics** của app Debug có sự kiện `Rentora Development synthetic Crashlytics verification`. Giữ collection tự động tắt.
5. Khi kiểm Edge → FCM HTTP v1, xác nhận FCM API đã bật. Tạo danh tính gửi riêng và custom role chỉ có `cloudmessaging.messages.create`. Fixture `supabase/validation/hosted/functions/rentora-fcm-smoke` xác thực người gọi bằng secret tạm và lấy token AVD từ Edge secrets. Khi Google trả `IAM_PERMISSION_DENIED` ngay sau khi cấp quyền, dùng `validate_only` để chờ quyền có hiệu lực trước khi gửi push. Sau kiểm thử, thu hồi khóa và xóa quyền tạm, danh tính gửi, function, Edge secrets và token AVD. [FCM HTTP v1](https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages/send) · [Độ trễ IAM](https://docs.cloud.google.com/iam/docs/access-change-propagation)

6. Đối chiếu chứng chỉ khi cần tại **Firebase Console → Project settings → Your apps → Android** bằng `.\gradlew.bat :app:signingReport`. Browser OAuth dùng Web client và callback Supabase. Thêm fingerprint tại đây nếu tính năng Android tương ứng yêu cầu.

Firebase chỉ tích hợp Messaging và Crashlytics. Supabase publishable key và Firebase app config là cấu hình client. Giữ service-role key, secret key, account credentials, khóa ký và FCM sender credentials ở kênh server hoặc kho secrets phù hợp.

[Firebase Android setup](https://firebase.google.com/docs/android/setup) · [FCM HTTP v1](https://firebase.google.com/docs/cloud-messaging/auth-server) · [Crashlytics test report](https://firebase.google.com/docs/crashlytics/test-implementation) · [Supabase API keys](https://supabase.com/docs/guides/getting-started/api-keys)
