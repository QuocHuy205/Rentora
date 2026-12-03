# Rentora

Nền tảng Android Native cho tìm và quản lý phòng trọ tại Việt Nam. Bản hiện tại có màn hình kiểm chứng khởi động, điều hướng, Hilt và trạng thái dịch vụ. Các luồng nghiệp vụ được mô tả trong [tài liệu nền tảng](RENTORA_TECHNICAL_FOUNDATION.md).

## Build và chạy trên Windows

1. Mở thư mục root trong Android Studio stable hỗ trợ AGP 9.2 và SDK Platform 37.0. Bản Panda 2 trên máy chỉ hỗ trợ đến AGP 9.1. Dùng Panda 4 hoặc bản stable tương thích trong [bảng Android Studio](https://developer.android.com/studio/releases/index#android_gradle_plugin_and_android_studio_compatibility). Chọn JDK 17 tại **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK**. Gradle daemon của project đã pin Java 17.
2. Trong SDK Manager, cài **Android SDK Platform 37.0** nếu SDK hiện tại chưa có. Build Tools 36.0.0 là mặc định của AGP 9.2. `targetSdk` vẫn là 36 và `minSdk` là 26.
3. Chọn variant **debug** và chạy cấu hình **app** trên Emulator/AVD. Dùng ảnh hệ thống **Google Play** cho Firebase. Màn hình **Trạng thái dịch vụ** hiển thị cấu hình Supabase và Firebase. Thiết bị thật thuộc đợt kiểm thử sau.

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

Lần nghiệm thu dùng Zulu JDK 17.0.21.1 trong `.rentora-local/jdk17/`. Nếu dùng bản này, chọn thư mục chứa `bin/java.exe` làm `JAVA_HOME`. Lần đầu build cần kết nối Gradle Distributions, Google Maven, Maven Central và Gradle Plugin Portal. APK debug nằm ở `app/build/outputs/apk/debug/app-debug.apk`. Application ID là `vn.rentora.app.debug`. Mặc định app chạy với Supabase bị tắt và vẫn khởi động khi thiếu cấu hình Firebase.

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
$env:RENTORA_ENVIRONMENT = 'local'
$env:RENTORA_SUPABASE_URL = 'http://127.0.0.1:54321'
$env:RENTORA_SUPABASE_PUBLISHABLE_KEY = $status.PUBLISHABLE_KEY
.\gradlew.bat :app:assembleDebug
adb -s $avd install -r app/build/outputs/apk/debug/app-debug.apk
```

Trong app, mở **Trạng thái dịch vụ → Kiểm tra kết nối Auth**. Phép thử dùng cùng HTTP client của Supabase SDK. Nếu Health lỗi, kiểm tra stack bằng `& $cli status` và tunnel bằng `adb -s $avd reverse --list`. Khi kết thúc, gỡ tunnel bằng `adb -s $avd reverse --remove tcp:54321`.

Để trở về chế độ chưa kết nối, xóa ba biến môi trường trên khỏi phiên PowerShell hoặc đặt `RENTORA_ENVIRONMENT=disabled` rồi build lại. Nếu chạy từ IDE, dùng Gradle properties tương ứng `rentora.environment`, `rentora.supabaseUrl`, `rentora.supabasePublishableKey` trong Gradle user home của máy. Gradle ưu tiên properties rồi tới biến môi trường.

Stack mặc định phục vụ Auth và Mailpit. Để kiểm Storage, Realtime, Edge và PostgreSQL bằng fixture tổng hợp, dừng stack mặc định để giải phóng cổng rồi chạy các lệnh sau trong PowerShell 7. Script tạo project `rentora-foundation-validation` riêng. Lệnh `Stop` xóa volume của project thử nghiệm.

```powershell
.\supabase\validation\local.ps1 Start
try {
    .\supabase\validation\local.ps1 Test
} finally {
    .\supabase\validation\local.ps1 Stop
}
```

## Kết nối dịch vụ dev khi có tài khoản

### Supabase và Google Auth

1. Trong Supabase Dashboard, chọn **New project**, tạo project dev riêng trên **Free** tại **Southeast Asia (Singapore)**. Lấy **Project URL** từ **Connect** và **Publishable key** (`sb_publishable_…`) từ **Settings → API Keys**.
2. Đặt `RENTORA_ENVIRONMENT=dev`, `RENTORA_SUPABASE_URL=https://<project-ref>.supabase.co` và `RENTORA_SUPABASE_PUBLISHABLE_KEY` trong phiên build riêng. Build lại, cài APK vào AVD và mở **Trạng thái dịch vụ → Kiểm tra kết nối Auth** để xác nhận HTTPS.
3. Tại **Authentication → Sign In / Providers**, bật Email và **Confirm email**. Dùng tài khoản thử nghiệm trong nhóm project với SMTP mặc định. Cấu hình SMTP riêng nếu cần thử người nhận ngoài nhóm. Đăng ký **Site URL** và redirect thực ở **Authentication → URL Configuration** khi luồng email có URL đích.
4. Với browser OAuth, vào **Google Auth Platform → Audience**, đặt **External / Testing** và thêm tài khoản thử. Tại **Clients**, tạo **Web application** với **Authorized redirect URI** đúng theo Dashboard, `https://<project-ref>.supabase.co/auth/v1/callback`. Trong **Supabase Authentication → Sign In / Providers → Google**, bật provider và nhập Web client ID và secret trực tiếp vào Dashboard.
5. Callback của Google về Supabase và URL trả về Android là hai bước. Luồng Android hiện chọn PKCE. Đăng ký URL trả về của app trong Supabase sau khi App Link và handler trao đổi code được cấu hình ở lát cắt Auth. Chạy thử browser → Google → Supabase → Android bằng tài khoản thử trước khi đánh dấu OAuth hoàn thành.

[Supabase Google provider](https://supabase.com/docs/guides/auth/social-sign-in/auth-google) · [Supabase SMTP](https://supabase.com/docs/guides/auth/auth-smtp)

### Firebase dev

1. Tạo Firebase project **Spark** dành cho dev. Đăng ký Android app có package **`vn.rentora.app.debug`**.
2. Tải cấu hình thật và đặt tại `app/src/debug/google-services.json`. Giữ riêng config theo variant và để Google Services kiểm khớp package. Không dùng file ở root của module để áp chung cho hai variant.
3. Chạy `.\gradlew.bat :app:processDebugGoogleServices :app:assembleDebug`, cài lên AVD Google Play và mở **Trạng thái dịch vụ**. Dòng Firebase đã khởi tạo xác nhận SDK đọc được cấu hình. FCM auto-init và Crashlytics collection tắt mặc định trong manifest.
4. Khi đã được phép bật telemetry thử, lấy FCM token trên AVD, gửi một test message trong Firebase Console và kiểm foreground, background và trạng thái từ chối quyền thông báo. Kích hoạt test crash có kiểm soát, mở lại app và đợi báo cáo xuất hiện trong Crashlytics. Khôi phục cài đặt collection và quyền thử sau khi chạy.
5. Khi kiểm Edge → FCM HTTP v1, bật API trong project gửi, cấp quyền gửi cho danh tính server riêng và đặt credential vào Supabase Edge secrets. Gọi bằng sự kiện tổng hợp và ghi nhận kết quả gửi lẫn nhận trên AVD.

Firebase chỉ tích hợp Messaging và Crashlytics. Supabase publishable key và Firebase app config là cấu hình client. Giữ service-role key, secret key, account credentials, khóa ký và FCM sender credentials ở kênh server hoặc kho secrets phù hợp.

[Firebase Android setup](https://firebase.google.com/docs/android/setup) · [FCM HTTP v1](https://firebase.google.com/docs/cloud-messaging/auth-server) · [Crashlytics test report](https://firebase.google.com/docs/crashlytics/test-implementation) · [Supabase API keys](https://supabase.com/docs/guides/getting-started/api-keys)
