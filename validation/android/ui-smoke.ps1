param(
    [ValidateSet('launch','market','savedRooms','savedFromAccount','offline','notices','revokedNotice','account','management','previewCosts','listingReview','listingPause','verification','verificationSubmission','report','connection','chat','viewingStates','requestReview','handoff','moveIn','invite','renewal','checkout','externalCheckout','relet','meterCycle','transferEvidence','maintenance','operations','mockEmail','sessionExpiry','widths','deepLinks','adaptivity','opsAdaptivity','keyboard','reducedMotion')]
    [string] $Phase = 'launch',

    [string] $AndroidSdk = $env:ANDROID_HOME,

    [ValidatePattern('^emulator-\d+$')]
    [string] $Device = 'emulator-5556'
)

$ErrorActionPreference = 'Stop'
if (-not $AndroidSdk) { throw 'Set ANDROID_HOME or provide -AndroidSdk.' }
$adb = Join-Path $AndroidSdk 'platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adb -PathType Leaf)) { throw 'Android SDK adb unavailable.' }
$package = 'vn.rentora.app.debug'
$activity = "$package/vn.rentora.app.MainActivity"
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
$artifact = Join-Path $root '.rentora-local\ui-evidence'
New-Item -ItemType Directory -Path $artifact -Force | Out-Null

function Invoke-Adb([string[]] $Command) {
    $output = & $adb -s $device @Command
    if ($LASTEXITCODE -ne 0) { throw "ADB $($Command[0]) failed, exit $LASTEXITCODE" }
    $output
}

$name = @(Invoke-Adb @('emu','avd','name'))[0]
if ($name.Trim() -ne 'Rentora_Validation_API_33') { throw 'Unexpected device' }

function Get-Tree {
    $source = '/data/local/tmp/rentora-ui.xml'
    $savedEncoding = [Console]::OutputEncoding
    try {
        [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
        for ($attempt = 0; $attempt -lt 5; $attempt++) {
            $output = & $adb -s $device shell uiautomator dump --compressed $source 2>$null
            if (($output -join ' ') -match 'dumped to:') {
                try {
                    $data = (Invoke-Adb @('exec-out','cat',$source)) -join "`n"
                    return [xml]$data
                } finally {
                    Invoke-Adb @('shell','rm','-f',$source) | Out-Null
                }
            }
            Start-Sleep -Milliseconds 900
        }
    } finally { [Console]::OutputEncoding = $savedEncoding }
    throw 'AVD UI tree could not be dumped after launch'
}

function Get-Visible([string] $Label, [switch] $Contains, [switch] $Tappable) {
    $tree = Get-Tree
    $nodes = $tree.SelectNodes('//node')
    $matchingNodes = if ($Contains) {
        $nodes | Where-Object { $_.GetAttribute('text').Contains($Label) -or $_.GetAttribute('content-desc').Contains($Label) }
    } else {
        $nodes | Where-Object { $_.GetAttribute('text') -ceq $Label -or $_.GetAttribute('content-desc') -ceq $Label }
    }
    $matchingNodes | Where-Object { $_ -and (!$Tappable -or $_.SelectSingleNode('ancestor-or-self::node[@clickable="true" and @enabled="true"]')) } | Select-Object -First 1
}

function Ensure-Visible([string] $Label, [switch] $Contains, [switch] $Tappable) {
    $node = $null
    for ($attempt = 0; $attempt -lt 3 -and $null -eq $node; $attempt++) {
        $node = Get-Visible $Label -Contains:$Contains -Tappable:$Tappable
        if ($null -eq $node) { Start-Sleep -Milliseconds 250 }
    }
    if ($null -eq $node) {
        $tree = Get-Tree
        $labels = @($tree.SelectNodes('//node') | ForEach-Object { $_.GetAttribute('text'); $_.GetAttribute('content-desc') } | Where-Object { $_ } | Select-Object -Unique -First 25)
        throw "Missing visible control '$Label'. Visible labels: $($labels -join ', ')"
    }
    return $node
}

function Ensure-Hidden([string] $Label, [switch] $Contains, [switch] $Tappable) {
    if ($null -ne (Get-Visible $Label -Contains:$Contains -Tappable:$Tappable)) { throw "Unexpected visible control '$Label'" }
}

function Tap-Label([string] $Label, [switch] $Contains, [switch] $Tappable) {
    $node = Ensure-Visible $Label -Contains:$Contains -Tappable:$Tappable
    Tap-Node $node $Label
}

function Tap-Node($Node, [string] $Label) {
    $box = [regex]::Matches($Node.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
    if (@($box).Count -ne 4) { throw "Bad bounds for $Label" }
    $x = [int](($box[0] + $box[2]) / 2)
    $y = [int](($box[1] + $box[3]) / 2)
    Invoke-Adb @('shell','input','tap',("$x"),("$y")) | Out-Null
}

function Back { Invoke-Adb @('shell','input','keyevent','4') | Out-Null }

function Get-WindowOverride([string] $Setting) {
    $line = Invoke-Adb @('shell','wm',$Setting) | Where-Object { $_ -match "^Override ${Setting}: " } | Select-Object -First 1
    if ($line) { $line.Substring($line.IndexOf(':') + 1).Trim() } else { 'reset' }
}

function Swipe-Up {
    Invoke-Adb @('shell','input','swipe','525','1695','525','650','470') | Out-Null
}

function Scroll-To([string] $Label, [switch] $Contains, [switch] $TowardStart) {
    for ($attempt = 0; $attempt -lt 4; $attempt++) {
        if ($null -ne (Get-Visible $Label -Contains:$Contains)) { return }
        if ($TowardStart) { Invoke-Adb @('shell','input','swipe','525','650','525','1695','470') | Out-Null }
        else { Swipe-Up }
    }
    $null = Ensure-Visible $Label -Contains:$Contains
}

function Complete-CheckoutChecklist {
    foreach ($label in @(
        'Đã kiểm tra hiện trạng phòng và nội thất',
        'Đã chốt chỉ số điện, nước cuối kỳ',
        'Đã thu hồi chìa khóa và thẻ gửi xe'
    )) {
        Scroll-To $label
        Tap-Label $label
    }
}

function Tap-FieldBelowLabel([string] $Label) {
    Scroll-To $Label
    $nodes = (Get-Tree).SelectNodes('//node')
    $heading = $nodes | Where-Object { $_.GetAttribute('text') -ceq $Label } | Select-Object -First 1
    if (!$heading) { throw "Missing field label '$Label'" }
    $labelBounds = [regex]::Matches($heading.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
    $field = $nodes | Where-Object {
        if ($_.GetAttribute('class') -ne 'android.widget.EditText') { return $false }
        $bounds = [regex]::Matches($_.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
        return $bounds[1] -ge $labelBounds[3] -and $bounds[1] -le $labelBounds[3] + 48
    } | Select-Object -First 1
    if (!$field) { throw "Missing input below '$Label'" }
    Tap-Node $field $Label
}

function Select-ListingFilter([string] $Label) {
    foreach ($towardStart in @($false,$true)) {
        for ($attempt = 0; $attempt -lt 3; $attempt++) {
            if ($null -ne (Get-Visible $Label)) { Tap-Label $Label; return }
            $row = (Get-Tree).SelectSingleNode('//node[@class="android.widget.HorizontalScrollView" and @scrollable="true"]')
            if (!$row) { throw 'Missing horizontal listing filters' }
            $bounds = [regex]::Matches($row.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
            $left = $bounds[0] + 48
            $right = $bounds[2] - 48
            $middle = [int](($bounds[1] + $bounds[3]) / 2)
            $start, $end = if ($towardStart) { $left, $right } else { $right, $left }
            Invoke-Adb @('shell','input','swipe',"$start","$middle","$end","$middle",'420') | Out-Null
        }
    }
    Tap-Label $Label
}

function Use-DocumentFixture([scriptblock] $Check) {
    $source = Join-Path $artifact 'S01-discover-393dp.png'
    if (!(Test-Path -LiteralPath $source -PathType Leaf)) { throw 'Run launch to capture the synthetic discovery image first' }
    $file = 'Rentora-UI-' + [Guid]::NewGuid().ToString('N').Substring(0,8) + '.png'
    $devicePath = '/sdcard/Download/' + $file
    Invoke-Adb @('push',$source,$devicePath) | Out-Null
    try {
        Invoke-Adb @('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d',"file://$devicePath") | Out-Null
        & $Check $file
    } finally {
        Invoke-Adb @('shell','rm','-f',$devicePath) | Out-Null
    }
}

function Select-DeviceDocument([string] $Label, [string] $FileName) {
    Tap-Label $Label
    if ($null -eq (Get-Visible $FileName)) {
        Tap-Label 'Show roots'
        Tap-Label 'Downloads'
    }
    Tap-Label $FileName
}

function Test-PaymentReversal([string] $Outstanding) {
    Scroll-To 'Đảo bút toán'
    Tap-Label 'Đảo bút toán'
    $null = Ensure-Visible 'Đảo khoản thu này?'
    Ensure-Hidden 'Xác nhận' -Tappable
    $field = (Get-Tree).SelectSingleNode('//node[@class="android.widget.EditText" and @enabled="true"]')
    if (!$field) { throw 'Missing reversal reason field' }
    Tap-Node $field 'Lý do đảo khoản thu'
    Invoke-Adb @('shell','input','text','QA%sdoi%schieu') | Out-Null
    Back
    Tap-Label 'Xác nhận' -Tappable
    Scroll-To 'Đã đảo bút toán'
    $null = Ensure-Visible 'Lý do đảo khoản thu: QA doi chieu'
    Capture 'S17-payment-reversed-393dp'
    Scroll-To 'Chưa thanh toán' -TowardStart
    $null = Ensure-Visible $Outstanding
}

function Capture([string] $Name) {
    $launch = [Diagnostics.ProcessStartInfo]::new($adb)
    foreach($item in @('-s',$device,'exec-out','screencap','-p')){ [void]$launch.ArgumentList.Add($item) }
    $launch.RedirectStandardOutput = $true
    $launch.UseShellExecute = $false
    $launch.CreateNoWindow = $true
    $worker = [Diagnostics.Process]::Start($launch)
    $path = Join-Path $artifact "$Name.png"
    $stream = [IO.File]::Create($path)
    try { $worker.StandardOutput.BaseStream.CopyTo($stream) } finally { $stream.Dispose() }
    $worker.WaitForExit()
    if ($worker.ExitCode -ne 0 -or (Get-Item -LiteralPath $path).Length -lt 1500) { throw 'Screenshot failed' }
    Write-Output "CAPTURE $Name"
}

switch ($Phase) {
    'launch' {
        $apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'
        Invoke-Adb @('install','-r',$apk) | Out-Null
        Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
        Invoke-Adb @('shell','am','start','-W','-n',$activity) | Select-String 'Status|Activity'
        $null = Ensure-Visible 'Phòng mới đăng'
        $null = Ensure-Visible 'Tài khoản'
        Capture 'S01-discover-393dp'
        'PASS guest first draw'
    }
    'market' {
        Tap-Label 'Bộ lọc tìm kiếm'
        $null = Ensure-Visible 'Giá thuê hàng tháng'
        Capture 'S02-filter-393dp'
        Tap-Label 'Cầu Giấy'
        Tap-Label 'Xem 1 phòng phù hợp'
        $null = Ensure-Visible '1 phòng phù hợp'
        $null = Ensure-Visible 'Phòng trọ khép kín yên tĩnh' -Contains
        Capture 'S01-filtered-result-393dp'
        Tap-Label 'Phòng trọ khép kín yên tĩnh' -Contains
        $null = Ensure-Visible 'Chi tiết phòng'
        Capture 'S03-listing-393dp'
        Tap-Label 'Lưu phòng'
        $null = Ensure-Visible 'Chào mừng trở lại'
        Capture 'S04-login-393dp'
        Tap-Label 'Tiếp tục với Google'
        $null = Ensure-Visible 'Chi tiết phòng'
        $null = Ensure-Visible 'Bỏ lưu'
        'PASS filter, details and protected favorite resume after mock sign-in'
    }
    'savedRooms' {
        Tap-Label 'Phòng đã lưu'
        Tap-Label 'Tiếp tục với Google'
        $null = Ensure-Visible 'Phòng đã lưu (3)'
        foreach ($entry in @(
            @('Studio ban công thoáng, gần ĐH Bách Khoa', 'Phòng đã lưu (2)'),
            @('Phòng trọ khép kín yên tĩnh, ngõ 68 Cầu Giấy', 'Phòng đã lưu (1)')
        )) {
            Scroll-To $entry[0] -Contains
            Tap-Label $entry[0] -Contains
            $null = Ensure-Visible 'Chi tiết phòng'
            Tap-Label 'Bỏ lưu'
            Back
            $null = Ensure-Visible $entry[1]
        }
        $null = Ensure-Visible 'Tin không còn khả dụng'
        $null = Ensure-Visible 'Chủ trọ đã tạm ẩn hoặc tin đã hết hạn.'
        Capture 'S06-saved-listing-withdrawn-393dp'
        Tap-Label 'Bỏ lưu'
        $null = Ensure-Visible 'Chưa có phòng nào được lưu'
        Capture 'S06-saved-rooms-empty-393dp'
        Tap-Label 'Khám phá phòng ngay'
        $null = Ensure-Visible 'Phòng mới đăng'
        'PASS saved listings preserve an unavailable entry and show the true empty state after removal'
    }
    'savedFromAccount' {
        $null = Ensure-Visible 'Phòng mới đăng'
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        $null = Ensure-Visible 'Tổng quan'
        Tap-Label 'Tài khoản'
        Scroll-To 'Phòng đã lưu' -Contains
        Tap-Label 'Phòng đã lưu' -Contains
        $null = Ensure-Visible 'Chưa có phòng nào được lưu'
        Back
        $null = Ensure-Visible 'Tổng quan'
        Tap-Label 'Phòng đã lưu' -Contains
        Tap-Label 'Khám phá phòng ngay'
        $null = Ensure-Visible 'Phòng mới đăng'
        $null = Ensure-Visible 'Đang thuê'
        Ensure-Hidden 'Tổng quan'
        Capture 'S06-empty-to-renter-explore-393dp'
        'PASS Back preserves the host Account and Explore opens the renter navigation'
    }
    'offline' {
        $wifi = (Invoke-Adb @('shell','settings','get','global','wifi_on') | Select-Object -First 1).Trim()
        $mobile = (Invoke-Adb @('shell','settings','get','global','mobile_data') | Select-Object -First 1).Trim()
        if ($wifi -ne '1' -or $mobile -notin @('0','1')) { throw 'Offline check needs a connected AVD with readable network settings' }
        Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
        Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
        $null = Ensure-Visible 'Phòng mới đăng'
        try {
            Invoke-Adb @('shell','svc','wifi','disable') | Out-Null
            Invoke-Adb @('shell','svc','data','disable') | Out-Null
            for ($attempt = 0; $attempt -lt 3; $attempt++) {
                Invoke-Adb @('shell','input','swipe','525','730','525','1580','550') | Out-Null
                if ($null -ne (Get-Visible 'Đang ngoại tuyến')) { break }
            }
            $null = Ensure-Visible 'Đang ngoại tuyến'
            $null = Ensure-Visible 'Phòng mới đăng'
            Capture 'S01-cached-offline-393dp'
        } finally {
            Invoke-Adb @('shell','svc','wifi','enable') | Out-Null
            if ($mobile -eq '1') { Invoke-Adb @('shell','svc','data','enable') | Out-Null }
        }
        for ($attempt = 0; $attempt -lt 3; $attempt++) {
            Tap-Label 'Thử lại'
            if ($null -eq (Get-Visible 'Đang ngoại tuyến')) { break }
        }
        Ensure-Hidden 'Đang ngoại tuyến'
        $null = Ensure-Visible 'Phòng mới đăng'
        'PASS refresh preserves cached listings while offline and reconnects on retry'
    }
    'account' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tài khoản'
        $null = Ensure-Visible 'Nguyễn Minh Anh'
        Capture 'S05-account-393dp'
        Tap-Label 'Giao diện' -Contains
        Tap-Label 'Giao diện Tối'
        Capture 'S05-dark-393dp'
        Back
        Tap-Label 'Chuyển'
        $null = Ensure-Visible 'Tổng quan'
        Capture 'S07-dashboard-dark-393dp'
        'PASS mock account, dark preference and host navigation'
    }
    'connection' {
        Tap-Label 'Tin nhắn'
        $null = Ensure-Visible 'Hội thoại'
        Tap-Label 'Lịch xem'
        $null = Ensure-Visible 'Tài khoản'
        $null = Ensure-Visible 'Lịch xem'
        Capture 'S10-host-viewings-dark-393dp'
        Tap-Label 'Yêu cầu'
        $null = Ensure-Visible 'Tài khoản'
        $null = Ensure-Visible 'Trần Quốc Bảo' -Contains
        Capture 'S10-host-requests-dark-393dp'
        'PASS Connection hub changes tab while preserving main navigation'
    }
    'chat' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tin nhắn'
        Tap-Label 'Hội thoại'
        Tap-Label 'Chú Minh' -Contains
        $null = Ensure-Visible 'Gửi thất bại'
        Tap-Label 'Thử lại'
        Ensure-Hidden 'Gửi thất bại'
        $null = Ensure-Visible 'Dạ chiều nay 14:30' -Contains
        Tap-Label 'Nhắn tin cho Chú Minh' -Contains
        Invoke-Adb @('shell','input','text','Kiem%stra%shoi%sthoai%smau') | Out-Null
        Back
        Tap-Label 'Gửi tin nhắn'
        $null = Ensure-Visible 'Kiem tra hoi thoai mau'
        Capture 'S11-renter-chat-send-393dp'
        Back
        Scroll-To 'Anh Tuấn' -Contains
        Tap-Label 'Anh Tuấn' -Contains
        $null = Ensure-Visible 'Hội thoại đã đóng. Bạn vẫn có thể xem lịch sử.'
        Ensure-Hidden 'Gửi tin nhắn'
        Capture 'S11-closed-chat-393dp'
        Back
        'PASS message retry, sending and read-only closed conversation'
    }
    'management' {
        Tap-Label 'Nhà và phòng'
        $null = Ensure-Visible 'Nhà & phòng'
        $null = Ensure-Visible 'Danh sách phòng' -Contains
        Capture 'S08-host-properties-393dp'
        Scroll-To 'P.204 · Studio' -Contains
        Tap-Label 'P.204 · Studio' -Contains
        $null = Ensure-Visible 'Chi tiết phòng'
        Capture 'S08-host-room-393dp'
        Back
        Tap-Label 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin'
        $null = Ensure-Visible 'Quản lý tin đăng'
        Capture 'S09-host-listings-393dp'
        Tap-Label 'Tạo tin'
        $null = Ensure-Visible 'Soạn tin đăng'
        Tap-Label 'Xem trước'
        $null = Ensure-Visible 'Bản xem trước · Chỉ người quản lý có thể xem'
        Back
        $null = Ensure-Visible 'Soạn tin đăng'
        Back
        Back
        'PASS host house/room and listing management, including system Back from preview to the editor'
    }
    'verification' {
        Tap-Label 'Tài khoản'
        Scroll-To 'Xác minh chủ trọ'
        Tap-Label 'Xác minh chủ trọ'
        $null = Ensure-Visible 'Chưa gửi hồ sơ'
        $null = Ensure-Visible 'Chọn chứng từ'
        Capture 'S21-host-verification-393dp'
        Back
        Tap-Label 'Tổng quan'
        'PASS host can open the S21 verification editor from Account'
    }
    'verificationSubmission' {
        Tap-Label 'Tài khoản'
        Scroll-To 'Xác minh chủ trọ'
        Tap-Label 'Xác minh chủ trọ'
        $null = Ensure-Visible 'Chưa gửi hồ sơ'
        Ensure-Hidden 'Gửi hồ sơ xác minh' -Tappable
        Tap-Label 'Chọn chứng từ'
        $null = Ensure-Visible 'Show roots'
        Back
        $null = Ensure-Visible 'Chọn chứng từ'
        Ensure-Hidden 'Gửi hồ sơ xác minh' -Tappable
        Use-DocumentFixture {
            param($file)
            Select-DeviceDocument 'Chọn chứng từ' $file
            $null = Ensure-Visible 'Đã chọn chứng từ'
            Tap-Label 'Gửi hồ sơ xác minh' -Tappable
            $null = Ensure-Visible 'Chờ xem xét'
            Ensure-Hidden 'Gửi hồ sơ xác minh'
            Capture 'S21-verification-submitted-393dp'
        }
        Back
        Tap-Label 'Tổng quan'
        'PASS cancelling the file picker preserves the form, and a synthetic document lets the host submit for review'
    }
    'previewCosts' {
        $null = Ensure-Visible 'Chi tiết phòng'
        Back
        Tap-Label 'Quay lại'
        Tap-Label 'Studio ban công thoáng, gần ĐH Bách Khoa' -Contains
        Scroll-To 'Ước tính chi phí hàng tháng'
        Scroll-To '4.830.000 đ' -Contains
        $null = Ensure-Visible '4.830.000 đ' -Contains
        Capture 'S03-public-costs-393dp'
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin'
        Scroll-To 'Xem trước'
        Tap-Label 'Xem trước'
        $null = Ensure-Visible 'vị trí xấp xỉ' -Contains
        Scroll-To 'Ước tính chi phí hàng tháng'
        Scroll-To '4.830.000 đ' -Contains
        $null = Ensure-Visible '4.830.000 đ' -Contains
        Capture 'S09-preview-costs-393dp'
        Back
        $null = Ensure-Visible 'Quản lý tin đăng'
        Tap-Label 'Tạo tin'
        Tap-Label 'Xem trước'
        Scroll-To 'Chưa có dữ liệu'
        $null = Ensure-Visible 'Cần đủ tiền thuê và các mức phí để tính tổng.'
        Capture 'S09-preview-missing-costs-393dp'
        Back
        $null = Ensure-Visible 'Soạn tin đăng'
        Back
        $null = Ensure-Visible 'Quản lý tin đăng'
        Back
        'PASS S09 and S03 share the estimate, incomplete draft shows missing fees, and Back restores listing stack'
    }
    'listingReview' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin'
        $null = Ensure-Visible 'Quản lý tin đăng'
        Select-ListingFilter 'Bị từ chối (1)'
        $null = Ensure-Visible 'Phòng tầng 2 gần ĐH Bách Khoa'
        $null = Ensure-Visible 'Bổ sung quy định sinh hoạt trước khi gửi duyệt lại.'
        Capture 'S09-listing-rejected-393dp'
        Tap-Label 'Chỉnh sửa'
        $null = Ensure-Visible 'Soạn tin đăng'
        Tap-FieldBelowLabel 'Quy định'
        Invoke-Adb @('shell','input','text','QA%sgiu%syen%stinh%sban%sdem') | Out-Null
        Back
        Tap-Label 'Gửi duyệt đăng tin'
        $null = Ensure-Visible 'Quản lý tin đăng'
        Select-ListingFilter 'Chờ duyệt (2)'
        Scroll-To 'Phòng tầng 2 gần ĐH Bách Khoa'
        $null = Ensure-Visible 'Chờ duyệt'
        Capture 'S09-listing-resubmitted-393dp'
        Back
        'PASS host edits a rejected fixture and resubmits it to review without publishing'
    }
    'listingPause' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin'
        Select-ListingFilter 'Đang đăng (2)'
        $null = Ensure-Visible 'Studio ban công, ĐH Bách Khoa' -Contains
        Tap-Label 'Tùy chọn tin đăng'
        Tap-Label 'Tạm ẩn'
        Select-ListingFilter 'Tạm ẩn (1)'
        $null = Ensure-Visible 'Studio ban công, ĐH Bách Khoa' -Contains
        $null = Ensure-Visible 'Tạm ẩn'
        Capture 'S09-host-listing-paused-393dp'
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        if ($null -ne (Get-Visible '1 phòng phù hợp' -Contains)) { Tap-Label 'Quay lại' }
        $null = Ensure-Visible 'Phòng mới đăng'
        Ensure-Hidden 'Studio ban công thoáng, gần ĐH Bách Khoa' -Contains
        $null = Ensure-Visible 'Phòng trọ khép kín yên tĩnh' -Contains
        Tap-Label 'Phòng đã lưu'
        $null = Ensure-Visible 'Phòng đã lưu (3)'
        $withdrawnRows = @((Get-Tree).SelectNodes('//node') | Where-Object { $_.GetAttribute('text') -ceq 'Tin không còn khả dụng' })
        if ($withdrawnRows.Count -ne 2) { throw 'Favorites did not preserve both unavailable listings' }
        $null = Ensure-Visible 'Phòng trọ khép kín yên tĩnh' -Contains
        Capture 'S06-paused-listing-still-saved-393dp'
        Back
        Tap-Label 'Tin nhắn'
        Tap-Label 'Hội thoại'
        Tap-Label 'Chú Minh' -Contains
        $null = Ensure-Visible 'Tin không còn khả dụng'
        $null = Ensure-Visible 'Lịch xem phòng đã xác nhận'
        Ensure-Hidden 'Xem tin'
        Ensure-Hidden 'Đề xuất lịch xem phòng'
        Ensure-Hidden 'Tùy chọn cuộc trò chuyện'
        Tap-Label 'Nhắn tin cho Chú Minh' -Contains
        Invoke-Adb @('shell','input','text','QA%shoi%sthoai%scu') | Out-Null
        Back
        Tap-Label 'Gửi tin nhắn'
        $null = Ensure-Visible 'QA hoi thoai cu'
        Capture 'S11-paused-listing-existing-conversation-393dp'
        Back
        'PASS pausing hides public intake, keeps saved IDs and leaves an existing conversation usable'
    }
    'report' {
        $null = Ensure-Visible 'Chi tiết phòng'
        Tap-Label 'Báo cáo tin'
        $null = Ensure-Visible 'Báo cáo tin đăng'
        $null = Ensure-Visible 'Phòng trọ khép kín yên tĩnh' -Contains
        Tap-Label 'Hình ảnh hoặc mô tả sai lệch'
        Tap-Label 'Gửi báo cáo'
        $null = Ensure-Visible 'Chi tiết báo cáo'
        $null = Ensure-Visible 'Phòng trọ khép kín yên tĩnh' -Contains
        $null = Ensure-Visible 'Chờ xem xét'
        Capture 'S21-renter-report-received-393dp'
        Back
        $null = Ensure-Visible 'Báo cáo tin đăng'
        Back
        $null = Ensure-Visible 'Chi tiết phòng'
        Back
        Tap-Label 'Tài khoản'
        Scroll-To 'Báo cáo đã gửi'
        Tap-Label 'Báo cáo đã gửi'
        $null = Ensure-Visible 'Lịch sử báo cáo'
        Tap-Label 'Phòng trọ khép kín yên tĩnh' -Contains
        $null = Ensure-Visible 'Chi tiết báo cáo'
        $null = Ensure-Visible 'Lý do: Hình ảnh hoặc mô tả sai lệch'
        Back
        Back
        'PASS a renter report keeps the correct listing and reason when reopened from Account'
    }
    'handoff' {
        Tap-Label 'Tin nhắn'
        Tap-Label 'Yêu cầu'
        Scroll-To 'Ngô Hải Linh' -Contains
        Tap-Label 'Ngô Hải Linh' -Contains
        Scroll-To 'Tạo hồ sơ thuê'
        Tap-Label 'Tạo hồ sơ thuê'
        Tap-Label 'Xác nhận tạo hồ sơ'
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        $null = Ensure-Visible 'Hồ sơ nháp'
        $null = Ensure-Visible 'Chưa giữ phòng' -Contains
        Capture 'S13-S14-request-draft-393dp'
        Scroll-To 'Điều khoản'
        Tap-Label 'Điều khoản'
        $null = Ensure-Visible 'Điều khoản & Bàn giao'
        $null = Ensure-Visible 'Chưa giữ P.204'
        Tap-Label 'Giữ phòng trong 24 giờ'
        $null = Ensure-Visible 'Đang giữ P.204'
        $null = Ensure-Visible 'Giữ đến' -Contains
        Capture 'S15-request-room-held-393dp'
        Back
        Back
        $null = Ensure-Visible 'Đã tạo hồ sơ' -Contains
        Back
        'PASS approved request creates a scoped draft, with a 24-hour hold only after the host starts it'
    }
    'requestReview' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Khám phá'
        if ($null -ne (Get-Visible '1 phòng phù hợp' -Contains)) { Tap-Label 'Quay lại' }
        Tap-Label 'Studio ban công thoáng, gần ĐH Bách Khoa' -Contains
        Tap-Label 'Yêu cầu thuê'
        $null = Ensure-Visible 'Yêu cầu thuê phòng'
        Tap-Label 'Gửi yêu cầu thuê'
        $null = Ensure-Visible 'Chi tiết yêu cầu thuê'
        $null = Ensure-Visible 'Mới gửi'
        Back
        $null = Ensure-Visible 'Yêu cầu thuê phòng'
        Back
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Tap-Label 'Tin nhắn'
        Tap-Label 'Yêu cầu'
        Tap-Label 'Nguyễn Minh Anh' -Contains
        $null = Ensure-Visible 'Mới gửi'
        Tap-Label 'Duyệt yêu cầu'
        $null = Ensure-Visible 'Đã duyệt'
        Tap-Label 'Tạo hồ sơ thuê'
        Tap-Label 'Xác nhận tạo hồ sơ'
        Scroll-To 'Chưa thể tạo hồ sơ thuê' -Contains
        Capture 'S13-room-unavailable-393dp'
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Tap-Label 'Tin nhắn'
        Tap-Label 'Yêu cầu'
        Tap-Label 'Studio' -Contains
        $null = Ensure-Visible 'Đã duyệt'
        Tap-Label 'Rút yêu cầu' -Tappable
        Tap-Label 'Rút yêu cầu' -Tappable
        $null = Ensure-Visible 'Đã rút'
        Capture 'S13-renter-request-withdrawn-393dp'
        Back
        'PASS renter submits, host approves but cannot create a dossier for allocated P.301, and renter withdraws the same request'
    }
    'viewingStates' {
        Tap-Label 'Tin nhắn'
        Tap-Label 'Lịch xem'
        Scroll-To '18:45' -Contains
        Tap-Label '18:45' -Contains
        $null = Ensure-Visible 'Mã lịch #LX-2042'
        Scroll-To 'Xác nhận lịch xem'
        Tap-Label 'Xác nhận lịch xem'
        $null = Ensure-Visible 'Phòng đã có lịch xem trùng giờ. Hãy đề xuất giờ khác.'
        $null = Ensure-Visible 'Xác nhận lịch xem'
        Capture 'S12-viewing-conflict-393dp'
        Back
        Invoke-Adb @('shell','input','swipe','525','680','525','1560','450') | Out-Null
        Scroll-To '14:30 · 06/12' -Contains
        Tap-Label '14:30 · 06/12' -Contains
        $null = Ensure-Visible 'Mã lịch #LX-2046'
        Scroll-To 'Ghi nhận vắng mặt'
        Tap-Label 'Ghi nhận vắng mặt'
        Tap-Label 'Xác nhận vắng mặt'
        $null = Ensure-Visible 'Vắng mặt'
        Ensure-Hidden 'Ghi nhận vắng mặt'
        Capture 'S12-viewing-no-show-393dp'
        Back
        'PASS viewing conflict preserves the proposal and no-show removes terminal actions'
    }
    'operations' {
        Tap-Label 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        $null=Ensure-Visible 'Lê Văn Hùng' -Contains
        Capture 'S14-host-leases-dark-393dp'
        Tap-Label 'Lê Văn Hùng' -Contains
        $null=Ensure-Visible 'Chi tiết kỳ thuê'
        Scroll-To 'Hóa đơn'
        Tap-Label 'Hóa đơn'
        $null=Ensure-Visible 'Hóa đơn' -Contains
        Capture 'S17-host-invoices-dark-393dp'
        'PASS host dashboard to lease detail and invoices'
    }
    'moveIn' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tài khoản'
        Tap-Label 'Mở thông báo'
        Scroll-To 'P.301 đang chờ bàn giao' -Contains
        Tap-Label 'P.301 đang chờ bàn giao' -Contains
        $null = Ensure-Visible 'Điều kiện bàn giao'
        Scroll-To 'Xác nhận đã bàn giao chìa khóa và tiền cọc'
        Tap-Label 'Xác nhận đã bàn giao chìa khóa và tiền cọc'
        Tap-Label 'Xác nhận đã nhận bàn giao'
        $null = Ensure-Visible 'Người thuê đã xác nhận bàn giao'
        Capture 'S15-renter-acknowledged-393dp'
        Back
        Back
        Tap-Label 'Chuyển'
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Nguyễn Minh Anh · P.301' -Contains
        Tap-Label 'Nguyễn Minh Anh · P.301' -Contains
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        Tap-Label 'Bàn giao'
        $null = Ensure-Visible 'Người thuê đã xác nhận bàn giao'
        $null = Ensure-Visible 'Đã ghi nhận chỉ số điện, nước ban đầu'
        $null = Ensure-Visible 'Chưa đủ điều kiện bàn giao'
        Scroll-To 'Xác nhận đã bàn giao chìa khóa và tiền cọc'
        Tap-Label 'Xác nhận đã bàn giao chìa khóa và tiền cọc'
        Tap-Label 'Xác nhận bàn giao'
        $null = Ensure-Visible 'Kỳ thuê đã kích hoạt'
        Capture 'S15-host-handover-complete-393dp'
        'PASS both parties confirm P.301 handover and the host activates the same lease'
    }
    'invite' {
        Tap-Label 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Nguyễn Minh Anh · P.102' -Contains
        Tap-Label 'Nguyễn Minh Anh · P.102' -Contains
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        Tap-Label 'Mời liên kết'
        Tap-Label 'Email người thuê' -Contains
        Invoke-Adb @('shell','input','text','minhanh@example.com') | Out-Null
        Back
        Tap-Label 'Tạo lời mời'
        $notice = Ensure-Visible 'Mã dùng thử:' -Contains
        $code = [regex]::Match($notice.GetAttribute('text') + $notice.GetAttribute('content-desc'), 'REN-[0-9A-F]{12}')
        if (!$code.Success) { throw 'The Debug invitation code did not appear' }
        Back
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        Back
        $null = Ensure-Visible 'Hồ sơ thuê'
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Tap-Label 'Đang thuê'
        Scroll-To 'Xác nhận lời mời liên kết'
        Tap-Label 'Xác nhận lời mời liên kết' -Tappable
        Tap-Label 'Mã lời mời' -Contains
        Invoke-Adb @('shell','input','text',$code.Value) | Out-Null
        Back
        Tap-Label 'Xác nhận liên kết'
        $null = Ensure-Visible 'Đã liên kết hồ sơ thuê'
        Tap-Label 'Xem chi tiết'
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        $null = Ensure-Visible 'Nguyễn Minh Anh · P.102' -Contains
        Capture 'S14-renter-linked-lease-393dp'
        Back
        Back
        Scroll-To 'Xác nhận lời mời liên kết'
        Tap-Label 'Xác nhận lời mời liên kết' -Tappable
        Tap-Label 'Mã lời mời' -Contains
        Invoke-Adb @('shell','input','text',$code.Value) | Out-Null
        Back
        Tap-Label 'Xác nhận liên kết'
        $null = Ensure-Visible 'Không thể dùng lời mời này'
        Ensure-Hidden 'Xem chi tiết'
        Back
        'PASS one-time invitation links only the intended dossier and reusing it is rejected'
    }
    'renewal' {
        $null = Ensure-Visible 'Kỳ thuê đã kích hoạt'
        Back
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        $null = Ensure-Visible 'Đang thuê'
        Scroll-To 'Gia hạn'
        Tap-Label 'Gia hạn'
        $null = Ensure-Visible 'Gia hạn kỳ thuê'
        Tap-Label 'Gửi đề xuất gia hạn'
        Tap-Label 'Ngày cuối kỳ (YYYY-MM-DD)' -Contains
        Invoke-Adb @('shell','input','text','2027-12-14') | Out-Null
        Back
        Tap-Label 'Xác nhận'
        $null = Ensure-Visible 'Chờ người thuê xác nhận'
        $null = Ensure-Visible 'Phiên bản v1.2'
        Capture 'S19-host-renewal-proposed-393dp'
        Back
        Back
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Tap-Label 'Đang thuê'
        Tap-Label 'Nguyễn Minh Anh · P.301' -Contains
        Scroll-To 'Gia hạn'
        Tap-Label 'Gia hạn'
        Tap-Label 'Chấp nhận điều khoản gia hạn'
        Tap-Label 'Xác nhận' -Tappable
        Scroll-To 'Đã chốt điều khoản gia hạn'
        $null = Ensure-Visible 'Từ 15/06/2027 đến hết 14/12/2027'
        Capture 'S19-renter-renewal-accepted-393dp'
        Scroll-To 'Lịch sử phiên bản'
        Tap-Label 'Lịch sử phiên bản' -Tappable
        $null = Ensure-Visible 'Phiên bản v1.2'
        $null = Ensure-Visible 'Phiên bản v1.1'
        Capture 'S19-renewal-history-393dp'
        'PASS host proposes and renter accepts version two on the same lease while version one remains available'
    }
    'checkout' {
        if ($null -ne (Get-Visible 'Kỳ thuê đã kích hoạt')) {
            Back
            Scroll-To 'Trả phòng'
            Tap-Label 'Trả phòng'
        }
        $null = Ensure-Visible 'Bàn giao lại & trả phòng'
        if ($null -ne (Get-Visible 'Đề xuất ngày trả phòng')) {
            Tap-Label 'Đề xuất ngày trả phòng'
            Tap-Label 'Ngày (YYYY-MM-DD)' -Contains
            Invoke-Adb @('shell','input','text','2027-01-30') | Out-Null
            Back
            Tap-Label 'Xác nhận' -Tappable
        }
        Tap-Label 'Xác nhận ngày trả phòng'
        Complete-CheckoutChecklist
        $null = Ensure-Visible 'Đang chờ người thuê xác nhận bàn giao.'
        $null = Ensure-Visible 'Chưa đủ điều kiện trả phòng'
        Ensure-Hidden 'Xác nhận đã bàn giao lại'
        Capture 'S19-checkout-awaiting-renter-393dp'
        Back
        Back
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Tap-Label 'Đang thuê'
        Tap-Label 'Nguyễn Minh Anh · P.301' -Contains
        Scroll-To 'Trả phòng'
        Tap-Label 'Trả phòng'
        Tap-Label 'Xác nhận đã bàn giao phòng'
        $null = Ensure-Visible 'Người thuê đã xác nhận bàn giao phòng.'
        Ensure-Hidden 'Xác nhận đã bàn giao lại'
        Capture 'S19-checkout-renter-acknowledged-393dp'
        Back
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Tap-Label 'Nguyễn Minh Anh · P.301' -Contains
        Scroll-To 'Trả phòng'
        Tap-Label 'Trả phòng'
        $null = Ensure-Visible 'Người thuê đã xác nhận bàn giao phòng.'
        Complete-CheckoutChecklist
        Tap-Label 'Xác nhận đã bàn giao lại'
        $null = Ensure-Visible 'Đã kết thúc chiếm dụng phòng' -Contains
        Tap-Label 'Đối soát & tiền cọc'
        Tap-Label 'Gửi đề xuất đối soát'
        $null = Ensure-Visible 'Chờ xác nhận đề xuất'
        Ensure-Hidden 'Xác nhận đề xuất đối soát'
        Back
        Back
        Back
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Tap-Label 'Đang thuê'
        Tap-Label 'Lịch sử'
        Tap-Label 'Nguyễn Minh Anh · P.301' -Contains
        $null = Ensure-Visible 'Đã kết thúc'
        $null = Ensure-Visible 'Hóa đơn'
        Ensure-Hidden 'Trả phòng'
        Tap-Label 'Đối soát & tiền cọc'
        $null = Ensure-Visible 'Đề xuất lần 1'
        $null = Ensure-Visible 'Công nợ hóa đơn'
        $null = Ensure-Visible '4.540.000 đ'
        $null = Ensure-Visible 'Số dư cọc riêng'
        $null = Ensure-Visible '4.200.000 đ'
        Tap-Label 'Xác nhận đề xuất đối soát'
        $null = Ensure-Visible 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.'
        Capture 'S19-checkout-settlement-confirmed-393dp'
        'PASS both parties confirm checkout before release, and the renter confirms the versioned settlement with two separate balances'
    }
    'externalCheckout' {
        if ($null -ne (Get-Visible 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.')) {
            Back
            Back
            Tap-Label 'Tài khoản'
            Tap-Label 'Chuyển'
        }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Phạm Thị Lan · P.201' -Contains
        Tap-Label 'Phạm Thị Lan · P.201' -Contains
        Scroll-To 'Trả phòng'
        Tap-Label 'Trả phòng'
        Tap-Label 'Đề xuất ngày trả phòng'
        Tap-Label 'Ngày (YYYY-MM-DD)' -Contains
        Invoke-Adb @('shell','input','text','2027-01-30') | Out-Null
        Back
        Tap-Label 'Xác nhận' -Tappable
        Tap-Label 'Xác nhận ngày trả phòng'
        Complete-CheckoutChecklist
        Tap-Label 'Ghi nhận bàn giao khách ngoài' -Tappable
        $null = Ensure-Visible 'Căn cứ nhận lại phòng' -Contains
        Ensure-Hidden 'Xác nhận' -Tappable
        Tap-Label 'Căn cứ nhận lại phòng' -Contains
        Invoke-Adb @('shell','input','text','QA%sbien%sban%stra%sphong') | Out-Null
        Back
        Tap-Label 'Xác nhận' -Tappable
        $null = Ensure-Visible 'Căn cứ bàn giao: QA bien ban tra phong'
        Capture 'S19-external-checkout-evidence-393dp'
        Tap-Label 'Đối soát & tiền cọc'
        Tap-Label 'Gửi đề xuất đối soát'
        Tap-Label 'Ghi nhận đối soát khách ngoài' -Tappable
        $null = Ensure-Visible 'Căn cứ khách ngoài đồng ý đối soát' -Contains
        Ensure-Hidden 'Xác nhận' -Tappable
        Tap-Label 'Căn cứ khách ngoài đồng ý đối soát' -Contains
        Invoke-Adb @('shell','input','text','QA%sdong%sy%sdoi%ssoat') | Out-Null
        Back
        Tap-Label 'Xác nhận' -Tappable
        $null = Ensure-Visible 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.'
        $null = Ensure-Visible 'Căn cứ xác nhận: QA dong y doi soat'
        Capture 'S19-external-settlement-evidence-393dp'
        'PASS host records distinct evidence for external checkout and settlement'
    }
    'relet' {
        $null = Ensure-Visible 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.'
        Back
        Back
        Tap-Label 'Khám phá'
        if ($null -ne (Get-Visible '1 phòng phù hợp' -Contains)) { Tap-Label 'Quay lại' }
        Tap-Label 'Studio ban công thoáng, gần ĐH Bách Khoa' -Contains
        Tap-Label 'Yêu cầu thuê'
        Tap-Label 'Gửi yêu cầu thuê'
        $null = Ensure-Visible 'Mới gửi'
        Back
        Back
        Back
        Tap-Label 'Tài khoản'
        Tap-Label 'Chuyển'
        Scroll-To '12/16' -TowardStart
        $null = Ensure-Visible '3 trống' -Contains
        Capture 'S07-occupancy-after-checkout-393dp'
        Tap-Label 'Nhà và phòng'
        Tap-Label 'Trống (' -Contains
        Scroll-To 'P.301 · Studio' -Contains
        Tap-Label 'P.301 · Studio' -Contains
        $null = Ensure-Visible 'Chi tiết phòng'
        $null = Ensure-Visible 'Trống'
        Capture 'S08-room-available-after-checkout-393dp'
        Back
        Tap-Label 'Tin nhắn'
        Tap-Label 'Yêu cầu'
        Tap-Label 'Nguyễn Minh Anh' -Contains
        $null = Ensure-Visible 'Mới gửi'
        Tap-Label 'Duyệt yêu cầu'
        $null = Ensure-Visible 'Đã duyệt'
        Tap-Label 'Tạo hồ sơ thuê'
        Tap-Label 'Xác nhận tạo hồ sơ'
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        $null = Ensure-Visible 'Nguyễn Minh Anh · P.301' -Contains
        $null = Ensure-Visible 'Hồ sơ nháp'
        $null = Ensure-Visible 'Chưa giữ phòng' -Contains
        Capture 'S13-room-relet-draft-393dp'
        'PASS checkout updates the dashboard and room, then the next approved request creates a draft without holding P.301'
    }
    'meterCycle' {
        if ($null -ne (Get-Visible 'Kỳ thuê đã kích hoạt')) {
            Back
            Back
            Back
            $null = Ensure-Visible 'Tổng quan'
            Scroll-To 'Điện nước và kỳ thu'
            Tap-Label 'Điện nước và kỳ thu'
            $null = Ensure-Visible 'Điện nước & Kỳ thu'
            Scroll-To 'P.301 · Nguyễn Minh Anh' -Contains
            Tap-Label 'Công tơ điện'
            $null = Ensure-Visible 'Nhập chỉ số'
            foreach ($reading in @(@('1340','1350','1.350 kWh'), @('1350','1360','1.360 kWh'))) {
                Tap-Label $reading[0] -Contains
                Invoke-Adb @('shell','input','keyevent','123','67','67','67','67') | Out-Null
                Invoke-Adb @('shell','input','text',$reading[1]) | Out-Null
                Back
                Tap-Label 'Lưu chỉ số'
                $null = Ensure-Visible $reading[2]
            }
            Back
            Tap-Label 'Công tơ nước'
            $null = Ensure-Visible '47 m³'
            Tap-Label 'Lưu chỉ số'
            Back
        }
        $null = Ensure-Visible 'Điện nước & Kỳ thu'
        $null = Ensure-Visible '1.340 → 1.360 (+20 kWh)'
        $null = Ensure-Visible '47 → 47 (+0 m³)'
        Tap-Label 'Tạo kỳ thu mới'
        $null = Ensure-Visible '01/2027' -Contains
        Scroll-To '1.340 → 1.360 (+20 kWh)'
        $null = Ensure-Visible '76.000 đ'
        $null = Ensure-Visible '47 → 47 (+0 m³)'
        Capture 'S16-cycle-preview-393dp'
        Tap-Label 'Tạo hóa đơn nháp'
        Scroll-To 'Xem hóa đơn nháp'
        Tap-Label 'Xem hóa đơn nháp'
        $null = Ensure-Visible 'Chi tiết hóa đơn'
        $invoiceHeading = Ensure-Visible 'HĐ #' -Contains
        if ($invoiceHeading.GetAttribute('text') -cnotmatch '^HĐ #[0-9A-F]{8}$') { throw 'Invoice detail did not show the compact reference' }
        Scroll-To 'Chỉ số theo điều khoản v1.1'
        Scroll-To '1.340 → 1.360 (+20 kWh)'
        Capture 'S17-metered-invoice-draft-393dp'
        Scroll-To 'Phát hành hóa đơn'
        Tap-Label 'Phát hành hóa đơn'
        Tap-Label 'Xác nhận' -Tappable
        Scroll-To 'Ghi nhận thu ngoài app'
        Ensure-Hidden 'Phát hành hóa đơn'
        Tap-Label 'Ghi nhận thu ngoài app'
        $null = Ensure-Visible 'Khoản thu thực tế'
        Tap-Label '4.276.000'
        Invoke-Adb @('shell','input','keyevent','123','67','67','67','67','67','67','67','67','67') | Out-Null
        Invoke-Adb @('shell','input','text','1000000') | Out-Null
        Back
        Tap-Label 'Xác nhận thực nhận'
        $null = Ensure-Visible '3.276.000 đ'
        Back
        Invoke-Adb @('shell','input','swipe','525','650','525','1695','410') | Out-Null
        $null = Ensure-Visible 'Đã thanh toán một phần'
        Scroll-To '1.000.000 đ'
        Capture 'S17-partial-payment-393dp'
        Test-PaymentReversal '4.276.000 đ'
        Back
        Back
        Scroll-To 'Kỳ trước: 1.360 kWh'
        Capture 'S16-baseline-after-issue-393dp'
        'PASS metered invoice keeps readings, shows partial payment and reversal, and advances the billing baseline on issue'
    }
    'transferEvidence' {
        if ($null -eq (Get-Visible 'Tổng quan')) {
            if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
            if ($null -eq (Get-Visible 'Thông báo')) {
                Tap-Label 'Tài khoản'
                Tap-Label 'Mở thông báo'
            }
            Scroll-To 'Hóa đơn tháng 12 đã phát hành' -Contains
            Tap-Label 'Hóa đơn tháng 12 đã phát hành' -Contains
            $null = Ensure-Visible 'Chi tiết hóa đơn'
            $null = Ensure-Visible 'HĐ #inv-301-12'
            Scroll-To 'Báo đã chuyển tiền'
            Tap-Label 'Báo đã chuyển tiền'
            $null = Ensure-Visible 'Bạn đã chuyển tiền ngoài ứng dụng?'
            Ensure-Hidden 'Gửi báo đã chuyển tiền' -Tappable
            Tap-Label 'Chọn chứng từ'
            $null = Ensure-Visible 'Show roots'
            Back
            $null = Ensure-Visible 'Chọn chứng từ'
            Ensure-Hidden 'Gửi báo đã chuyển tiền' -Tappable
            Use-DocumentFixture {
                param($file)
                Select-DeviceDocument 'Chọn chứng từ' $file
                $null = Ensure-Visible 'Chứng từ chuyển tiền: Ảnh'
                Tap-Label 'Gửi báo đã chuyển tiền' -Tappable
            }
            Scroll-To 'Đã báo chuyển tiền. Đang chờ chủ trọ đối chiếu.'
            $null = Ensure-Visible '0 đ'
            $null = Ensure-Visible '4.540.000 đ'
            Ensure-Hidden 'Báo đã chuyển tiền' -Tappable
            Capture 'S17-transfer-reported-393dp'
            Back
            Back
            Tap-Label 'Chuyển'
        }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê' -TowardStart
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Lê Văn Hùng' -Contains
        Tap-Label 'Lê Văn Hùng' -Contains
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        Scroll-To 'Hóa đơn'
        Tap-Label 'Hóa đơn'
        Scroll-To 'HĐ #inv-301-12'
        Tap-Label 'HĐ #inv-301-12'
        $null = Ensure-Visible 'Chi tiết hóa đơn'
        $null = Ensure-Visible 'Chờ xác nhận'
        Scroll-To 'Chứng từ chuyển tiền: Ảnh'
        Scroll-To 'Ghi nhận thu ngoài app'
        Tap-Label 'Ghi nhận thu ngoài app'
        $null = Ensure-Visible 'Khoản thu thực tế'
        $null = Ensure-Visible 'Chứng từ chuyển tiền: Ảnh'
        Capture 'S17-host-transfer-review-393dp'
        Tap-Label '4.540.000'
        Invoke-Adb @('shell','input','keyevent','123','67','67','67','67','67','67','67','67','67') | Out-Null
        Invoke-Adb @('shell','input','text','1000000') | Out-Null
        Back
        Tap-Label 'Xác nhận thực nhận'
        $null = Ensure-Visible '3.540.000 đ'
        Back
        Scroll-To 'Đã thanh toán một phần' -TowardStart
        Ensure-Hidden 'Chờ xác nhận'
        Scroll-To '1.000.000 đ'
        Capture 'S17-transfer-actual-receipt-393dp'
        'PASS transfer evidence stays pending with no money posted until the host records actual receipt'
        Test-PaymentReversal '4.540.000 đ'
        Back
        Back
        Back
        Back
        $null = Ensure-Visible 'Tổng quan'
        'PASS reversal requires a reason and restores the outstanding balance with that reason in history'
    }
    'maintenance' {
        if ($null -ne (Get-Visible 'Điện nước & Kỳ thu')) { Back }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Bảo trì'
        Tap-Label 'Bảo trì'
        $null = Ensure-Visible 'Yêu cầu bảo trì'
        Scroll-To 'Vòi nước nhà tắm bị rò' -Contains
        Tap-Label 'Vòi nước nhà tắm bị rò' -Contains
        $null = Ensure-Visible 'Chi tiết bảo trì'
        $null = Ensure-Visible 'Mới tiếp nhận'
        Scroll-To 'Tiếp nhận xử lý'
        Tap-Label 'Tiếp nhận xử lý'
        Scroll-To 'Đã tiếp nhận'
        Scroll-To 'Bắt đầu xử lý'
        Tap-Label 'Bắt đầu xử lý'
        Scroll-To 'Đang xử lý'
        Scroll-To 'Phản hồi'
        Tap-Label 'Phản hồi'
        Invoke-Adb @('shell','input','text','QA%sgui%sphan%shoi') | Out-Null
        Back
        Tap-Label 'Gửi phản hồi'
        $null = Ensure-Visible 'QA gui phan hoi'
        Scroll-To 'Đánh dấu hoàn thành'
        Tap-Label 'Đánh dấu hoàn thành'
        Scroll-To 'Mở lại yêu cầu'
        Tap-Label 'Mở lại yêu cầu'
        Tap-Label 'Lý do' -Contains
        Invoke-Adb @('shell','input','text','QA%stiep%stuc%skiem%stra') | Out-Null
        Back
        Tap-Label 'Xác nhận' -Tappable
        Scroll-To 'Đã mở lại'
        $null = Ensure-Visible 'QA tiep tuc kiem tra'
        Capture 'S18-maintenance-reopened-393dp'
        Scroll-To 'Đánh dấu hoàn thành'
        Tap-Label 'Đánh dấu hoàn thành'
        Scroll-To 'Đóng yêu cầu'
        Tap-Label 'Đóng yêu cầu'
        Tap-Label 'Xác nhận' -Tappable
        Scroll-To 'Đã đóng'
        Ensure-Hidden 'Đánh dấu hoàn thành'
        Ensure-Hidden 'Mở lại yêu cầu'
        Capture 'S18-maintenance-closed-393dp'
        Back
        $null = Ensure-Visible 'Yêu cầu bảo trì'
        Back
        'PASS host acknowledges, starts, resolves, reopens and closes the same maintenance ticket with reason and history'
    }
    'notices' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tài khoản'
        Tap-Label 'Mở thông báo'
        foreach ($entry in @(
            @{ Notice = 'Hóa đơn tháng 12 đã phát hành'; Target = 'Chi tiết hóa đơn'; Asset = 'invoice' },
            @{ Notice = 'Đang xử lý yêu cầu bảo trì'; Target = 'Chi tiết bảo trì'; Asset = 'maintenance' },
            @{ Notice = 'P.301 đang chờ bàn giao'; Target = 'Điều kiện bàn giao'; Asset = 'handover' }
        )) {
            Scroll-To $entry.Notice -Contains
            Tap-Label $entry.Notice -Contains
            $null = Ensure-Visible $entry.Target
            Capture "S20-$($entry.Asset)-notice-393dp"
            Back
            $null = Ensure-Visible 'Thông báo'
        }
        Back
        'PASS renter notices open their assigned invoice, maintenance and handover details'
    }
    'revokedNotice' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tài khoản'
        Tap-Label 'Mở thông báo'
        Scroll-To 'Quyền truy cập hội thoại đã thay đổi' -Contains
        Tap-Label 'Quyền truy cập hội thoại đã thay đổi' -Contains
        $null = Ensure-Visible 'Bạn không còn quyền mở hội thoại này.'
        Ensure-Hidden 'Gửi tin nhắn'
        Ensure-Hidden 'Đề xuất lịch xem phòng'
        Capture 'S20-conversation-access-revoked-393dp'
        Tap-Label 'Đóng'
        $null = Ensure-Visible 'Thông báo'
        Back
        'PASS an earlier notification cannot expose a conversation after access is revoked'
    }
    'sessionExpiry' {
        Tap-Label 'Tài khoản'
        Scroll-To 'Mô phỏng phiên hết hạn'
        Tap-Label 'Mô phỏng phiên hết hạn'
        $null = Ensure-Visible 'Phiên đăng nhập đã hết hạn'
        Capture 'S04-mock-session-expired-393dp'
        Tap-Label 'Đăng nhập lại'
        $null = Ensure-Visible 'Chào mừng trở lại'
        Tap-Label 'Tiếp tục với Google'
        $null = Ensure-Visible 'Nguyễn Minh Anh'
        Ensure-Hidden 'Đang ở chế độ Cho thuê'
        'PASS Debug session expiry clears host mode and allows mock sign-in again'
    }
    'mockEmail' {
        $email = 'ui-fixture@example.com'
        $samplePassword = 'Rentora1' + (Get-Random -Minimum 100000 -Maximum 999999)
        Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
        Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
        Tap-Label 'Tài khoản'
        Tap-Label 'Tạo tài khoản mới'
        $null = Ensure-Visible 'Tạo tài khoản'
        Tap-Label 'ten@example.com' -Contains
        Invoke-Adb @('shell','input','text',$email) | Out-Null
        Back
        Tap-Label 'Nhập mật khẩu' -Contains
        Invoke-Adb @('shell','input','text',$samplePassword) | Out-Null
        Back
        Tap-Label 'Tạo tài khoản' -Tappable
        $null = Ensure-Visible 'Kiểm tra hộp thư'
        Tap-Label 'Mở ứng dụng email'
        Tap-Label 'Xác minh email'
        $null = Ensure-Visible 'Xác minh email thành công'
        Capture 'S04-mock-email-verified-393dp'
        Tap-Label 'Đăng nhập ngay'
        Tap-Label 'Quên mật khẩu?'
        if ($null -eq (Get-Visible $email -Contains)) {
            Tap-Label 'ten@example.com' -Contains
            Invoke-Adb @('shell','input','text',$email) | Out-Null
            Back
        }
        Tap-Label 'Gửi liên kết'
        Tap-Label 'Mở ứng dụng email'
        Tap-Label 'Xem liên kết hết hạn'
        $null = Ensure-Visible 'Liên kết đã hết hạn'
        Tap-Label 'Gửi lại liên kết mới'
        Tap-Label 'Mở ứng dụng email'
        Tap-Label 'Mở liên kết đặt lại'
        $null = Ensure-Visible 'Mật khẩu mới'
        Tap-Label 'Nhập mật khẩu mới' -Contains
        Invoke-Adb @('shell','input','text',$samplePassword) | Out-Null
        Back
        Tap-Label 'Lưu mật khẩu'
        $null = Ensure-Visible 'Đã lưu mật khẩu mới'
        Capture 'S04-mock-password-reset-393dp'
        Tap-Label 'Đăng nhập ngay'
        $null = Ensure-Visible 'Chào mừng trở lại'
        'PASS Debug signup, verification, expired recovery link, resend and password reset'
    }
    'widths' {
        $originalSize = Get-WindowOverride 'size'
        try {
            Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
            Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
            foreach ($entry in @(@('990x2240','360'), @('1073x2431','390'), @('1133x2569','412'))) {
                Invoke-Adb @('shell','wm','size',$entry[0]) | Out-Null
                $null = Ensure-Visible 'Tài khoản'
                Capture "current-$($entry[1])dp"
            }
        } finally { Invoke-Adb @('shell','wm','size',$originalSize) | Out-Null }
        'PASS shell visible in 360dp, 390dp and 412dp width profiles'
    }
    'deepLinks' {
        foreach ($entry in @(@('bach-khoa','Chi tiết phòng'), @('unknown','Tin không còn khả dụng'))) {
            Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
            Invoke-Adb @('shell','am','start','-W','-a','android.intent.action.VIEW','-d',"rentora-ui://market/listing/$($entry[0])",'-p',$package) | Out-Null
            $null = Ensure-Visible $entry[1]
        }
        'PASS Debug link for a public listing and fallback for unknown ID'
    }
    'adaptivity' {
        $originalFont = (Invoke-Adb @('shell','settings','get','system','font_scale') | Select-Object -First 1).Trim()
        $originalDensity = Get-WindowOverride 'density'
        try {
            Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
            Invoke-Adb @('shell','wm','density','260') | Out-Null
            Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
            $railItem = Ensure-Visible 'Tài khoản'
            $bounds = [regex]::Matches($railItem.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
            if ($bounds[2] -gt 260) { throw 'Account navigation did not appear in the start rail' }
            Capture 'adaptive-rail-664dp'
            Invoke-Adb @('shell','wm','density','reset') | Out-Null
            Invoke-Adb @('shell','settings','put','system','font_scale','1.3') | Out-Null
            $null = Ensure-Visible 'Phòng mới đăng'
            $null = Ensure-Visible 'Tài khoản'
            Capture 'discover-font130-393dp'
        } finally {
            Invoke-Adb @('shell','wm','density',$originalDensity) | Out-Null
            if ($originalFont -eq 'null') { Invoke-Adb @('shell','settings','delete','system','font_scale') | Out-Null }
            else { Invoke-Adb @('shell','settings','put','system','font_scale',$originalFont) | Out-Null }
        }
        'PASS navigation rail at 664dp and main controls at font scale 1.30'
    }
    'opsAdaptivity' {
        $null = Ensure-Visible 'Tổng quan'
        $oldFont = (Invoke-Adb @('shell','settings','get','system','font_scale') | Select-Object -First 1).Trim()
        $oldSize = Get-WindowOverride 'size'
        $oldDensity = Get-WindowOverride 'density'
        try {
            Invoke-Adb @('shell','wm','size','990x2240') | Out-Null
            Invoke-Adb @('shell','settings','put','system','font_scale','1.3') | Out-Null
            Scroll-To 'Bảo trì'
            Tap-Label 'Bảo trì'
            $null = Ensure-Visible 'Yêu cầu bảo trì'
            Scroll-To 'Vòi nước nhà tắm bị rò' -Contains
            Tap-Label 'Vòi nước nhà tắm bị rò' -Contains
            $null = Ensure-Visible 'Chi tiết bảo trì'
            Scroll-To 'Lịch sử xử lý'
            Capture 'S18-maintenance-360dp-font130'
            Invoke-Adb @('shell','wm','size',$oldSize) | Out-Null
            Invoke-Adb @('shell','wm','density','260') | Out-Null
            $null = Ensure-Visible 'Chi tiết bảo trì'
            Capture 'S18-maintenance-664dp-font130'
            Back
            Back
            $railItem = Ensure-Visible 'Nhà và phòng'
            $bounds = [regex]::Matches($railItem.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
            if ($bounds[2] -gt 260) { throw 'Dashboard tab did not appear in the start rail' }
        } finally {
            Invoke-Adb @('shell','wm','size',$oldSize) | Out-Null
            Invoke-Adb @('shell','wm','density',$oldDensity) | Out-Null
            if ($oldFont -eq 'null') { Invoke-Adb @('shell','settings','delete','system','font_scale') | Out-Null }
            else { Invoke-Adb @('shell','settings','put','system','font_scale',$oldFont) | Out-Null }
        }
        'PASS maintenance history and host navigation at 360dp, tablet width and font scale 1.30'
    }
    'keyboard' {
        Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
        Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
        Tap-Label 'Tìm quận, phường, trường học' -Contains
        Invoke-Adb @('shell','input','text','studio') | Out-Null
        Capture 'S01-search-ime-393dp'
        Invoke-Adb @('shell','input','keyevent','66') | Out-Null
        $null = Ensure-Visible '1 phòng phù hợp'
        $null = Ensure-Visible 'Studio ban công thoáng' -Contains
        'PASS keyboard submits a room keyword search'
    }
    'reducedMotion' {
        $keys = @('window_animation_scale','transition_animation_scale','animator_duration_scale')
        $previous = @{}
        foreach ($key in $keys) {
            $previous[$key] = (Invoke-Adb @('shell','settings','get','global',$key) | Select-Object -First 1).Trim()
        }
        try {
            foreach ($key in $keys) { Invoke-Adb @('shell','settings','put','global',$key,'0') | Out-Null }
            Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
            Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
            Tap-Label 'Bộ lọc tìm kiếm'
            $null = Ensure-Visible 'Giá thuê hàng tháng'
            Back
            $null = Ensure-Visible 'Phòng mới đăng'
            Tap-Label 'Tài khoản'
            $null = Ensure-Visible 'Đăng nhập Rentora'
            Capture 'S05-reduced-motion-393dp'
        } finally {
            foreach ($key in $keys) {
                if ($previous[$key] -eq 'null') { Invoke-Adb @('shell','settings','delete','global',$key) | Out-Null }
                else { Invoke-Adb @('shell','settings','put','global',$key,$previous[$key]) | Out-Null }
            }
        }
        'PASS core navigation works with system animation scales set to zero'
    }
}
