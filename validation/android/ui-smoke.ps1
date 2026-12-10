param(
    [ValidateSet(
        'launch','mockSignIn','hostMode','market','coldMarketplace','marketFilters','moveInFilter','priceSlider','savedRooms','savedFromAccount','offline','notices','revokedNotice',
        'hostOperationsNotice','revokedOperationsNotice','account','accountSettings','management','memberPermissions','managementWrites','managementEmpty','managementRevoked','managementPartialOperations',
        'previewCosts','listingReview','listingPause','listingDraftPhoto','listingExpired',
        'verification','verificationSubmission','verificationHistory','verificationRetry','report','connection','chat','inboxUnread','noticeBadge',
        'inboxError','inboxEmpty','chatRevocation','viewingProposal','viewingStates','viewingTerminal','requestReview','requestTerminal',
        'handoff','moveIn','invite','holdExpiry','renewal','renewalPreview','checkout',
        'externalCheckout','relet','meterCycle','meterReplacement','transferEvidence','transferPdf','depositLedger','depositReversal','settlementRevision','settlementPublish','maintenance',
        'renterMaintenance','maintenanceVisual','operations','mockEmail',
        'sessionExpiry','widths','deepLinks','adaptivity','opsAdaptivity','keyboard','reducedMotion'
    )]
    [string] $Phase = 'launch',

    [ValidatePattern('^(management|connection|operations)-[a-z-]+$')]
    [string] $Scenario,

    [ValidatePattern('^[a-zA-Z0-9_-]+$')]
    [string] $EvidenceSet,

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
if ($EvidenceSet) { $artifact = Join-Path $artifact $EvidenceSet }
New-Item -ItemType Directory -Path $artifact -Force | Out-Null

function Invoke-Adb([string[]] $Command) {
    $output = & $adb -s $device @Command
    if ($LASTEXITCODE -ne 0) { throw "ADB $($Command[0]) failed, exit $LASTEXITCODE" }
    $output
}

$name = @(Invoke-Adb @('emu','avd','name'))[0]
if ($name.Trim() -notin @('Rentora_Validation_API_33','Rentora_QA_Parallel_API_33')) { throw 'Unexpected device' }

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
        Scroll-To $label -Contains
        Tap-Label $label -Contains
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
        return $bounds[1] -ge $labelBounds[3] -and $bounds[1] -le $labelBounds[3] + 48 -and
            $bounds[0] -le $labelBounds[0] -and $bounds[2] -gt $labelBounds[0]
    } | Select-Object -First 1
    if (!$field) { throw "Missing input below '$Label'" }
    Tap-Node $field $Label
}

function Select-HorizontalFilter([string] $Label) {
    foreach ($towardStart in @($false,$true)) {
        for ($attempt = 0; $attempt -lt 3; $attempt++) {
            if ($null -ne (Get-Visible $Label)) { Tap-Label $Label; return }
            $row = (Get-Tree).SelectNodes('//node[@scrollable="true"]') | Where-Object {
                $box = [regex]::Matches($_.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
                ($box[2] - $box[0]) -ge 2 * ($box[3] - $box[1])
            } | Select-Object -First 1
            if (!$row) { throw 'Missing horizontal filters' }
            $bounds = [regex]::Matches($row.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
            # Start inside the row to avoid triggering Android's back gesture from a screen edge.
            $inset = [int](($bounds[2] - $bounds[0]) * 0.10)
            $left = $bounds[0] + $inset
            $right = $bounds[2] - $inset
            $middle = [int](($bounds[1] + $bounds[3]) / 2)
            $start, $end = if ($towardStart) { $left, $right } else { $right, $left }
            Invoke-Adb @('shell','input','swipe',"$start","$middle","$end","$middle",'420') | Out-Null
        }
    }
    Tap-Label $Label
}

function Use-DocumentFixture([scriptblock] $Check, [switch] $Pdf) {
    $file = 'Rentora-UI-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
    if ($Pdf) {
        $file += '.pdf'
        $source = Join-Path $artifact $file
    } else {
        $file += '.png'
        $source = Join-Path $artifact 'S01-discover-393dp.png'
        if (!(Test-Path -LiteralPath $source -PathType Leaf)) { throw 'Run launch to capture the synthetic discovery image first' }
    }
    $devicePath = '/sdcard/Download/' + $file
    try {
        if ($Pdf) {
            $objects = @(
                '<< /Type /Catalog /Pages 2 0 R >>',
                '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
                '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] >>'
            )
            $contents = "%PDF-1.4`n"
            $offsets = foreach ($index in 0..($objects.Count-1)) {
                $contents.Length.ToString('D10')
                $contents += "$($index+1) 0 obj`n$($objects[$index])`nendobj`n"
            }
            $xref = $contents.Length
            $contents += "xref`n0 4`n0000000000 65535 f `n"
            foreach ($offset in $offsets) { $contents += "$offset 00000 n `n" }
            $contents += "trailer`n<< /Size 4 /Root 1 0 R >>`nstartxref`n$xref`n%%EOF`n"
            [IO.File]::WriteAllText($source, $contents, [Text.Encoding]::ASCII)
        }
        Invoke-Adb @('push',$source,$devicePath) | Out-Null
        Invoke-Adb @('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d',"file://$devicePath") | Out-Null
        & $Check $file
    } finally {
        Invoke-Adb @('shell','rm','-f',$devicePath) | Out-Null
        if ($Pdf -and (Test-Path -LiteralPath $source)) { Remove-Item -LiteralPath $source }
    }
}

function Select-DeviceDocument([string] $Label, [string] $FileName) {
    Tap-Label $Label
    Tap-DeviceDocument $FileName
}

function Tap-DeviceDocument([string] $FileName) {
    if ($null -eq (Get-Visible $FileName)) {
        Tap-Label 'Show roots'
        Tap-Label 'Downloads'
    }
    Tap-Label $FileName
}

function Tap-DevicePhoto([string] $FileName) {
    if ($null -ne (Get-Visible 'Show roots')) {
        Tap-DeviceDocument $FileName
        return
    }
    $menu = Get-Visible 'More options' -Tappable
    if ($menu) { Tap-Node $menu 'More options' }
    if ($null -ne (Get-Visible 'Browse' -Tappable)) {
        Tap-Label 'Browse' -Tappable
        Tap-DeviceDocument $FileName
        return
    }
    if ($menu) { Back }
    $photos = @((Get-Tree).SelectNodes('//node[@content-desc]') | Where-Object { $_.'content-desc' -match '^Photo (taken|on)' })
    if ($photos.Count -ne 1) { throw 'The photo picker did not expose one unambiguous synthetic photo' }
    Tap-Node $photos[0] 'Synthetic photo'
    $add = Get-Visible 'Add (1)' -Tappable
    if ($add) { Tap-Node $add 'Add one photo' }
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
        $startApp = @('shell','am','start','-W','-n',$activity)
        if ($Scenario) { $startApp += @('--es','rentora_ui_scenario',$Scenario) }
        Invoke-Adb $startApp | Select-String 'Status|Activity'
        $null = Ensure-Visible 'Phòng mới đăng'
        $null = Ensure-Visible 'Tài khoản'
        Capture 'S01-discover-393dp'
        'PASS guest first draw'
    }
    'mockSignIn' {
        Tap-Label 'Tài khoản'
        Tap-Label 'Đăng nhập' -Tappable
        Tap-Label 'Tiếp tục với Google'
        Start-Sleep -Milliseconds 200
        Capture 'S04-authenticating-393dp'
        $null = Ensure-Visible 'Nguyễn Minh Anh'
        'PASS account mock sign-in'
    }
    'hostMode' {
        if ($null -eq (Get-Visible 'Chuyển')) { Tap-Label 'Tài khoản' }
        Tap-Label 'Chuyển'
        $null = Ensure-Visible 'Tổng quan'
        Capture 'S07-host-dashboard-393dp'
        'PASS host mode opens its dashboard'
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
    'marketFilters' {
        Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
        Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
        $null = Ensure-Visible 'Phòng mới đăng'
        Tap-Label 'Bộ lọc tìm kiếm'
        Scroll-To 'Tối thiểu (đ)'
        Tap-Label 'Tối thiểu (đ)'
        Invoke-Adb @('shell','input','text','5500000') | Out-Null
        Back
        Tap-Label 'Tối đa (đ)'
        Invoke-Adb @('shell','input','text','2500000') | Out-Null
        Back
        $null = Ensure-Visible 'Giá tối đa phải bằng hoặc cao hơn giá tối thiểu.'
        Ensure-Hidden 'Xem 0 phòng phù hợp' -Tappable
        Capture 'S02-invalid-price-range-393dp'
        Tap-Label 'Đặt lại'
        $null = Ensure-Visible 'Xem 4 phòng phù hợp' -Tappable
        Scroll-To 'Thanh Xuân' -TowardStart
        Tap-Label 'Thanh Xuân'
        Tap-Label 'Xem 0 phòng phù hợp' -Tappable
        $null = Ensure-Visible 'Không tìm thấy phòng phù hợp'
        Capture 'S01-no-filter-matches-393dp'
        Tap-Label 'Xóa tất cả bộ lọc'
        $null = Ensure-Visible 'Phòng mới đăng'

        $room = 'Căn hộ mini có bếp riêng, gần hồ Hoàng Cầu'
        Scroll-To $room -Contains
        $before = Ensure-Visible $room -Contains -Tappable
        Tap-Node $before $room
        $null = Ensure-Visible 'Chi tiết phòng'
        $null = Ensure-Visible $room -Contains
        Ensure-Hidden 'Ảnh phòng Căn hộ mini có bếp riêng' -Contains -Tappable
        Capture 'S03-detail-missing-photo-393dp'
        Back
        $after = Ensure-Visible $room -Contains -Tappable
        $beforeY = [int]([regex]::Matches($before.GetAttribute('bounds'), '\d+')[1].Value)
        $afterY = [int]([regex]::Matches($after.GetAttribute('bounds'), '\d+')[1].Value)
        if ([Math]::Abs($beforeY - $afterY) -gt 24) { throw "Returning from the room changed the listing coordinate from $beforeY to $afterY" }
        Capture 'S01-returned-scroll-393dp'
        'PASS price validation, filter reset, an empty result, a listing with no photo, and return to the same scroll position'
    }
    'moveInFilter' {
        Tap-Label 'Bộ lọc tìm kiếm'
        Scroll-To 'Chọn ngày dự kiến'
        Tap-Label 'Chọn ngày dự kiến'
        $confirmDate = (Get-Tree).SelectSingleNode('//node[@resource-id="android:id/button1" and @enabled="true"]')
        if (!$confirmDate -or $confirmDate.text -ine 'Chọn ngày') { throw 'Date picker did not expose the confirm action' }
        Tap-Node $confirmDate 'Chọn ngày'
        Scroll-To 'Bỏ ngày'
        $dateNode = (Get-Tree).SelectNodes('//node[@text]') | Where-Object { $_.text -cmatch '^\d{2}/\d{2}/\d{4}$' } | Select-Object -First 1
        if (!$dateNode) { throw 'Selected move-in date is missing' }
        $dateLabel = $dateNode.text
        $target = [DateTime]::ParseExact($dateLabel, 'dd/MM/yyyy', [Globalization.CultureInfo]::InvariantCulture)
        $scheduled = @([DateTime]::new(2026,12,15), [DateTime]::new(2027,1,1))
        $count = 2 + @($scheduled | Where-Object { $_ -le $target }).Count
        Tap-Label "Xem $count phòng phù hợp" -Tappable
        $null = Ensure-Visible "$count phòng phù hợp"
        $null = Ensure-Visible "Vào ở ngày $dateLabel"
        Capture 'S02-move-in-date-filter-393dp'
        Tap-Label "Vào ở ngày $dateLabel"
        Scroll-To 'Bỏ ngày'
        $null = Ensure-Visible $dateLabel
        Tap-Label 'Bỏ ngày'
        $null = Ensure-Visible 'Xem 4 phòng phù hợp' -Tappable
        'PASS move-in date filters availability, reopens with the selected day and clears independently'
    }
    'priceSlider' {
        Tap-Label 'Bộ lọc tìm kiếm'
        Scroll-To 'Dưới 3 triệu'
        Tap-Label 'Dưới 3 triệu'
        $null = Ensure-Visible 'Xem 0 phòng phù hợp'
        $null = Ensure-Visible '3000000'
        $description = 'Thanh trượt khoảng giá thuê'
        Scroll-To $description -TowardStart
        $slider = Ensure-Visible $description
        $bounds = [regex]::Matches($slider.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
        $window = [regex]::Matches((Get-Tree).SelectSingleNode('/hierarchy/node').GetAttribute('bounds'), '\d+') |
            ForEach-Object { [int]$_.Value }
        $left = $bounds[0] + 36
        $right = $bounds[2] - 6
        $middle = [int](($bounds[1]+$bounds[3])/2)
        $upperThumb = [int]($left + ($right-$left) * (1.5/10.5))
        $edge = $window[2] - 3
        Invoke-Adb @('shell','input','swipe',"$upperThumb","$middle","$edge","$middle",'1500') | Out-Null
        $null = Ensure-Visible 'Xem 4 phòng phù hợp'
        $activePrices = (Get-Tree).SelectNodes('//node[@class="android.widget.EditText"]') |
            Where-Object { $_.text -cmatch '^\d+$' }
        if ($activePrices) {
            Capture 'S02-price-slider-drag-diagnostic-393dp'
            throw "Open upper endpoint should leave the price fields empty. Visible values: $($activePrices.text -join ', ')"
        }
        $null = Ensure-Visible '12 tr+'
        Capture 'S02-price-slider-open-upper-limit-393dp'
        'PASS the price preset moves the slider, and dragging the upper thumb to 12 tr+ clears the maximum'
    }
    'savedRooms' {
        Tap-Label 'Phòng đã lưu'
        Tap-Label 'Tiếp tục với Google'
        $null = Ensure-Visible 'Phòng đã lưu (3)'
        Scroll-To '22 m²' -Contains
        Capture 'S06-saved-rooms-details-393dp'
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
        $null = Ensure-Visible 'Tin nhắn' -Tappable
        $null = Ensure-Visible 'Đang thuê' -Tappable
        $accountTab = Ensure-Visible 'Tài khoản'
        if (!$accountTab.SelectSingleNode('ancestor-or-self::node[@selected="true"]')) {
            throw 'The Account tab should be selected on the empty saved screen'
        }
        Capture 'S06-saved-rooms-empty-393dp'
        Tap-Label 'Tin nhắn' -Tappable
        $null = Ensure-Visible 'Hội thoại'
        Tap-Label 'Tài khoản' -Tappable
        Scroll-To 'Phòng đã lưu' -Contains
        Tap-Label 'Phòng đã lưu' -Contains
        $null = Ensure-Visible 'Chưa có phòng nào được lưu'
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
    'coldMarketplace' {
        $wifi = (Invoke-Adb @('shell','settings','get','global','wifi_on') | Select-Object -First 1).Trim()
        $mobile = (Invoke-Adb @('shell','settings','get','global','mobile_data') | Select-Object -First 1).Trim()
        if ($wifi -ne '1' -or $mobile -notin @('0','1')) { throw 'Cold load needs a connected AVD with readable network settings' }
        try {
            Invoke-Adb @('shell','svc','wifi','disable') | Out-Null
            Invoke-Adb @('shell','svc','data','disable') | Out-Null
            Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
            Invoke-Adb @('shell','am','start','-W','-n',$activity) | Out-Null
            $null = Ensure-Visible 'Chưa tải được danh sách phòng'
            Ensure-Hidden 'Phòng mới đăng'
            Tap-Label 'Thử lại'
            $null = Ensure-Visible 'Chưa tải được danh sách phòng'
            Capture 'S01-no-cache-error-393dp'
            Tap-Label 'Phòng đã lưu'
            Tap-Label 'Tiếp tục với Google'
            $null = Ensure-Visible 'Chưa tải được phòng đã lưu'
            Capture 'S06-no-cache-error-393dp'

            Invoke-Adb @('shell','am','force-stop',$package) | Out-Null
            Invoke-Adb @('shell','am','start','-W','-a','android.intent.action.VIEW','-d','rentora-ui://market/listing/bach-khoa','-p',$package) | Out-Null
            $null = Ensure-Visible 'Chưa tải được tin đăng'
            Ensure-Hidden 'Tin không còn khả dụng'
            Ensure-Hidden 'Yêu cầu thuê' -Tappable
            Capture 'S03-no-cache-error-393dp'
        } finally {
            Invoke-Adb @('shell','svc','wifi','enable') | Out-Null
            if ($mobile -eq '1') { Invoke-Adb @('shell','svc','data','enable') | Out-Null }
        }
        for ($attempt = 0; $attempt -lt 3; $attempt++) {
            if ($null -eq (Get-Visible 'Chưa tải được tin đăng')) { break }
            Tap-Label 'Thử lại'
        }
        $null = Ensure-Visible 'Studio ban công thoáng, gần ĐH Bách Khoa' -Contains
        Tap-Label 'Ảnh phòng Studio ban công thoáng' -Contains -Tappable
        $null = Ensure-Visible 'Thư viện ảnh (1)'
        $null = Ensure-Visible 'Tất cả (1)'
        Capture 'S03-gallery-populated-393dp'
        Tap-Label 'Bếp & Ban công'
        $null = Ensure-Visible 'Chưa có ảnh trong nhóm này.'
        Capture 'S03-gallery-empty-category-393dp'
        Tap-Label 'Không gian chính'
        Tap-Label 'Ảnh 1 trên 1. Không gian chính' -Tappable
        $null = Ensure-Visible '1 / 1 ảnh'
        Capture 'S03-gallery-full-photo-393dp'
        Tap-Label 'Đóng'
        Back
        $null = Ensure-Visible 'Chi tiết phòng'
        'PASS cold failures without cached listings, retry restores the correct details, and the gallery can filter and open a photo'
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
    'accountSettings' {
        Tap-Label 'Giao diện' -Contains -Tappable
        Tap-Label 'Giao diện Sáng'
        $null = Ensure-Visible 'Giao diện Sáng'
        Capture 'S05-appearance-light-393dp'
        Back
        Tap-Label 'Nguyễn Minh Anh' -Tappable
        $null = Ensure-Visible 'Chỉnh sửa hồ sơ'
        Capture 'S05-profile-393dp'
        $phoneLabel = 'Số điện thoại liên hệ'
        Tap-FieldBelowLabel $phoneLabel
        Invoke-Adb (@('shell','input','keyevent','123') + @('67')*25) | Out-Null
        Invoke-Adb @('shell','input','text','12') | Out-Null
        Back
        Scroll-To 'Nhập số điện thoại từ 9 đến 15 chữ số'
        Ensure-Hidden 'Lưu thay đổi' -Tappable
        Capture 'S05-profile-invalid-phone-393dp'
        Tap-FieldBelowLabel $phoneLabel
        Invoke-Adb @('shell','input','keyevent','123','67','67') | Out-Null
        Invoke-Adb @('shell','input','text','0903456789') | Out-Null
        Back
        Tap-Label 'Lưu thay đổi' -Tappable
        Scroll-To 'Thông báo'
        Tap-Label 'Thông báo' -Tappable
        $null = Ensure-Visible 'Cài đặt thông báo'
        Capture 'S05-notification-settings-393dp'
        Tap-Label 'Tin nhắn hội thoại' -Contains -Tappable
        $originalFont = (Invoke-Adb @('shell','settings','get','system','font_scale') | Select-Object -First 1).Trim()
        try {
            Invoke-Adb @('shell','settings','put','system','font_scale','1.15') | Out-Null
            $notice = Ensure-Visible 'Tin nhắn hội thoại' -Contains
            $checkbox = $notice.SelectSingleNode('ancestor-or-self::node[@checkable="true"][1]')
            if (!$checkbox -or $checkbox.GetAttribute('checked') -ne 'false') {
                throw 'Notification option did not remain off when Android recreated the UI'
            }
            Capture 'S05-notification-preference-retained-393dp'
        } finally {
            if ($originalFont -eq 'null') { Invoke-Adb @('shell','settings','delete','system','font_scale') | Out-Null }
            else { Invoke-Adb @('shell','settings','put','system','font_scale',$originalFont) | Out-Null }
        }
        Back
        Scroll-To 'Nguyễn Minh Anh' -TowardStart
        Tap-Label 'Nguyễn Minh Anh' -Tappable
        $null = Ensure-Visible '0903456789'
        Back
        Scroll-To 'Quyền riêng tư & Tài khoản'
        Tap-Label 'Quyền riêng tư & Tài khoản'
        $null = Ensure-Visible 'Yêu cầu xóa tài khoản'
        Capture 'S05-privacy-and-account-393dp'
        Tap-Label 'Yêu cầu xóa tài khoản'
        $null = Ensure-Visible 'Lưu ý trước khi xóa tài khoản'
        Ensure-Hidden 'Xác nhận xóa tài khoản' -Tappable
        Capture 'S05-account-deletion-gated-393dp'
        'PASS profile validation, saved contact and notification settings survive layout recreation; deletion asks for confirmation'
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
    'inboxUnread' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tin nhắn'
        Tap-Label 'Hội thoại'
        Tap-Label 'Chưa đọc (2)'
        $null = Ensure-Visible 'Chú Minh' -Contains
        Ensure-Hidden 'Cô Hoa' -Contains
        Tap-Label 'Lịch xem'
        Scroll-To '18:30 · 07/12/2026' -Contains
        Tap-Label '18:30 · 07/12/2026' -Contains
        $null = Ensure-Visible 'Mã lịch #LX-2047'
        Back
        $null = Ensure-Visible '18:30 · 07/12/2026' -Contains
        Tap-Label 'Hội thoại'
        Ensure-Hidden 'Cô Hoa' -Contains
        Tap-Label 'Chú Minh' -Contains
        $null = Ensure-Visible 'Nhắn tin cho Chú Minh' -Contains
        Back
        $null = Ensure-Visible 'Chưa đọc (0)'
        $null = Ensure-Visible 'Bạn đã đọc tất cả cuộc trò chuyện'
        Capture 'S10-unread-inbox-empty-393dp'
        Tap-Label 'Tất cả'
        $null = Ensure-Visible 'Cô Hoa' -Contains
        'PASS viewing Back restores its tab, switching preserves the unread filter, and opening the last unread chat clears it'
    }
    'inboxError' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tin nhắn'
        $null = Ensure-Visible 'Không tải được nội dung'
        Capture 'S10-inbox-error-393dp'
        Tap-Label 'Thử lại'
        $null = Ensure-Visible 'Đang tải nội dung…'
        Capture 'S10-inbox-retry-loading-393dp'
        $null = Ensure-Visible 'Chú Minh' -Contains
        Ensure-Hidden 'Không tải được nội dung'
        'PASS first inbox failure shows retry, then loads and restores the list'
    }
    'noticeBadge' {
        Tap-Label 'Tin nhắn' -Tappable
        $null = Ensure-Visible 'Chưa đọc (2)'
        Tap-Label 'Thông báo, có mục chưa đọc' -Tappable
        $null = Ensure-Visible 'Đọc hết' -Tappable
        Tap-Label 'Đọc hết' -Tappable
        Back
        $null = Ensure-Visible 'Thông báo' -Tappable
        $null = Ensure-Visible 'Chưa đọc (2)'
        Ensure-Hidden 'Thông báo, có mục chưa đọc' -Tappable
        Capture 'S10-notice-badge-cleared-393dp'
        'PASS marking notices read clears the bell without changing unread chats'
    }
    'inboxEmpty' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tin nhắn'
        foreach ($view in @(
            @('Hội thoại', 'Chưa có cuộc trò chuyện', 'chats'),
            @('Lịch xem', 'Chưa có lịch xem phòng', 'viewings'),
            @('Yêu cầu', 'Chưa có yêu cầu thuê', 'requests')
        )) {
            Tap-Label $view[0]
            $null = Ensure-Visible $view[1]
            Capture "S10-empty-$($view[2])-393dp"
        }
        Tap-Label 'Tài khoản'
        Tap-Label 'Mở thông báo'
        $null = Ensure-Visible 'Chưa có thông báo'
        Capture 'S20-notices-empty-393dp'
        'PASS all three inbox tabs and the personal notifications list show their own empty state'
    }
    'chat' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tin nhắn'
        Tap-Label 'Hội thoại'
        Capture 'S10-renter-inbox-393dp'
        Tap-Label 'Chú Minh' -Contains
        $null = Ensure-Visible 'Gửi thất bại'
        Capture 'S11-renter-chat-failed-393dp'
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
    'chatRevocation' {
        if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
        Tap-Label 'Tin nhắn'
        Tap-Label 'Hội thoại'
        Tap-Label 'Chú Minh' -Contains
        $null = Ensure-Visible 'Dạ chiều nay 14:30' -Contains
        Tap-Label 'Nhắn tin cho Chú Minh' -Contains
        Invoke-Adb @('shell','input','text','Ban%snhap%smau') | Out-Null
        Back
        $null = Ensure-Visible 'Ban nhap mau'
        Tap-Label 'Tùy chọn cuộc trò chuyện'
        Tap-Label 'Mô phỏng thu hồi quyền'
        $null = Ensure-Visible 'Không còn quyền truy cập'
        Ensure-Hidden 'Dạ chiều nay 14:30' -Contains
        Ensure-Hidden 'Ban nhap mau'
        Ensure-Hidden 'Xem tin'
        Ensure-Hidden 'Gửi tin nhắn'
        Capture 'S11-live-access-revoked-393dp'
        Back
        Ensure-Hidden 'Chú Minh' -Contains
        $null = Ensure-Visible 'Cô Hoa' -Contains
        'PASS live revocation removes private content and draft, disables actions, and removes the thread from the inbox'
    }
    'management' {
        Tap-Label 'Nhà và phòng'
        $null = Ensure-Visible 'Nhà & phòng'
        $null = Ensure-Visible 'Danh sách phòng' -Contains
        Capture 'S08-host-properties-393dp'
        Tap-Label 'Phòng' -Tappable
        $null = Ensure-Visible 'Thêm phòng mới'
        $null = Ensure-Visible 'Lưu thông tin phòng'
        Capture 'S08-room-editor-393dp'
        Back
        $null = Ensure-Visible 'Nhà & phòng'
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
    'memberPermissions' {
        Tap-Label 'Nhà và phòng'
        $null = Ensure-Visible 'Nhà & phòng'
        Tap-Label 'Nhà trọ Kim Hoa' -Tappable
        if ($null -ne (Get-Visible 'Nhà & phòng')) { Tap-Label 'Nhà trọ Kim Hoa' -Tappable }
        Scroll-To 'Thành viên và quyền'
        Tap-Label 'Mai Thu Hà' -Tappable
        $null = Ensure-Visible 'Lưu quyền' -Tappable
        $expected = [ordered]@{ 'Quản lý phòng' = 'true'; 'Quản lý tin đăng' = 'false'; 'Xem tài chính' = 'false' }
        $semantics = (Get-Tree).SelectNodes('//node[@checkable="true"]')
        if ($semantics.Count -ne $expected.Count) { throw 'Expected exactly three permission checkbox targets' }
        foreach ($key in $expected.Keys) {
            $permission = $semantics | Where-Object {
                $_.SelectNodes('descendant-or-self::node[@text or @content-desc]') | Where-Object {
                    $_.GetAttribute('text') -ceq $key -or $_.GetAttribute('content-desc') -ceq $key
                }
            }
            if (@($permission).Count -ne 1 -or $permission.GetAttribute('checked') -ne $expected[$key] -or
                $permission.GetAttribute('clickable') -ne 'true') { throw "Invalid checkbox semantics for '$key'" }
        }
        Tap-Label 'Xem tài chính' -Tappable
        $finance = Ensure-Visible 'Xem tài chính' -Tappable
        if ($null -eq $finance.SelectSingleNode('ancestor-or-self::node[@checkable="true" and @checked="true"]')) {
            throw 'The finance permission label did not toggle its checkbox'
        }
        Capture 'S08-member-permission-checkboxes-393dp'
        Tap-Label 'Hủy' -Tappable
        Tap-Label 'Mai Thu Hà' -Tappable
        $finance = Ensure-Visible 'Xem tài chính' -Tappable
        if ($null -eq $finance.SelectSingleNode('ancestor-or-self::node[@checkable="true" and @checked="false"]')) {
            throw 'Cancel persisted an unsubmitted permission change'
        }
        Tap-Label 'Hủy' -Tappable
        'PASS every member permission has one named checkbox with checked status, and cancel preserves saved grants'
    }
    'managementPartialOperations' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê' -Tappable
        $null = Ensure-Visible 'P.102' -Contains
        Ensure-Hidden 'P.301' -Contains
        Ensure-Hidden 'P.302' -Contains
        Ensure-Hidden 'P.201' -Contains
        Capture 'S14-host-partial-house-scope-393dp'
        Tap-Label 'P.102' -Contains -Tappable
        $null = Ensure-Visible 'Chi tiết kỳ thuê'
        $null = Ensure-Visible 'Nguyễn Minh Anh · P.102'
        Ensure-Hidden 'Hóa đơn' -Tappable
        Ensure-Hidden 'Sổ tiền cọc' -Contains -Tappable
        Capture 'S14-lease-without-finance-grant-393dp'
        Back
        Back
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Bảo trì'
        Tap-Label 'Bảo trì' -Tappable
        $null = Ensure-Visible 'Chưa có yêu cầu bảo trì'
        Ensure-Hidden 'Vòi nước nhà tắm bị rò'
        Back
        Scroll-To 'Điện nước và kỳ thu'
        Tap-Label 'Điện nước và kỳ thu' -Tappable
        $null = Ensure-Visible 'Điện nước & Kỳ thu'
        $null = Ensure-Visible 'P.302 · Lê Văn Hùng'
        Capture 'S16-utility-for-finance-only-property-393dp'
        Back
        $null = Ensure-Visible 'Tổng quan'
        'PASS direct host navigation scopes dossiers and financial data independently to the grants of each house'
    }
    'managementWrites' {
        $houseName = 'QA Nha mau'
        $roomName = 'QA.01 · Phòng trọ'
        $writeField = {
            param([string]$label, [string]$value, [int]$erase = 0)
            Tap-FieldBelowLabel $label
            if ($erase -gt 0) { Invoke-Adb (@('shell','input','keyevent','123') + @('67')*$erase) | Out-Null }
            Invoke-Adb @('shell','input','text',$value) | Out-Null
            Back
        }
        $pickRoomFilter = {
            param([string]$label)
            for ($attempt = 0; $attempt -lt 3; $attempt++) {
                if ($null -ne (Get-Visible $label)) { break }
                $row = (Get-Tree).SelectNodes('//node[@scrollable="true"]') | Where-Object {
                    $box = [regex]::Matches($_.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
                    ($box[2] - $box[0]) -ge 2 * ($box[3] - $box[1])
                } | Select-Object -Last 1
                if (!$row) { throw 'Missing horizontal room filters' }
                $box = [regex]::Matches($row.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
                $rowY = [int](($box[1] + $box[3]) / 2)
                $inset = [int](($box[2] - $box[0]) * 0.10)
                Invoke-Adb @('shell','input','swipe',"$($box[2] - $inset)","$rowY","$($box[0] + $inset)","$rowY",'420') | Out-Null
            }
            Tap-Label $label -Tappable
        }

        Tap-Label 'Nhà và phòng'
        $null = Ensure-Visible 'Nhà & phòng'
        Scroll-To 'P.302 · Phòng trọ'
        Tap-Label 'P.302 · Phòng trọ' -Tappable
        $null = Ensure-Visible 'Chi tiết phòng'
        $null = Ensure-Visible 'Đang thuê'
        Swipe-Up
        Ensure-Hidden 'Lưu trữ phòng' -Tappable
        Capture 'S08-occupied-room-archive-denied-393dp'
        Back
        Tap-Label 'Danh sách phòng' -Contains -Tappable
        $null = Ensure-Visible 'Chi tiết nhà'
        Scroll-To 'Lưu trữ nhà'
        Tap-Label 'Lưu trữ nhà' -Tappable
        $null = Ensure-Visible 'Mục này sẽ bị ẩn khỏi danh sách đang quản lý.'
        Tap-Label 'Lưu trữ nhà' -Tappable
        $null = Ensure-Visible 'Kết thúc hồ sơ đang thuê trước khi lưu trữ.'
        Capture 'S08-occupied-house-archive-denied-393dp'
        Back

        Tap-Label 'Thêm nhà' -Tappable
        Tap-Label 'Lưu thông tin nhà' -Tappable
        $null = Ensure-Visible 'Nhập thông tin hợp lệ.'
        & $writeField 'Tên nhà' 'QA%sNha%smau'
        & $writeField 'Địa bàn' 'QA%sPhuong%smau'
        & $writeField 'Địa chỉ chính xác' 'QA%sdia%schi%smau'
        Tap-Label 'Lưu thông tin nhà' -Tappable
        $null = Ensure-Visible 'Nhà & phòng'
        Select-HorizontalFilter $houseName
        $null = Ensure-Visible 'Danh sách phòng (0)'
        Tap-Label 'Danh sách phòng (0)' -Tappable
        $null = Ensure-Visible 'Chi tiết nhà'
        $null = Ensure-Visible 'QA dia chi mau'
        Tap-Label 'Chỉnh sửa' -Tappable
        $null = Ensure-Visible 'Chỉnh sửa nhà'
        & $writeField 'Địa chỉ chính xác' 'QA%sdia%schi%smoi' 25
        Tap-Label 'Lưu thông tin nhà' -Tappable
        $null = Ensure-Visible 'QA dia chi moi'
        Capture 'S08-house-created-edited-393dp'

        Scroll-To 'Phòng'
        Tap-Label 'Phòng' -Tappable
        $null = Ensure-Visible 'Thêm phòng mới'
        & $writeField 'Mã / Tên phòng' 'QA.01'
        & $writeField 'Tầng' '1'
        & $writeField 'Diện tích (m²)' '25'
        & $writeField 'Số người tối đa' '2'
        & $writeField 'Giá thuê gốc (đ)' '2100000'
        & $writeField 'Tiền cọc (đ)' '500000'
        Tap-Label 'Lưu thông tin phòng' -Tappable
        Scroll-To $roomName
        Tap-Label $roomName -Tappable
        $null = Ensure-Visible 'Chi tiết phòng'
        $null = Ensure-Visible 'Trống'
        Tap-Label 'Chỉnh sửa' -Tappable
        $null = Ensure-Visible 'Chỉnh sửa phòng'
        Scroll-To 'Đang bảo trì'
        Tap-Label 'Đang bảo trì' -Tappable
        Tap-Label 'Lưu thông tin phòng' -Tappable
        $null = Ensure-Visible 'Chi tiết phòng'
        $null = Ensure-Visible 'Bảo trì'
        Capture 'S08-room-created-edited-393dp'
        Back
        Back

        $null = Ensure-Visible 'Nhà & phòng'
        & $pickRoomFilter 'Bảo trì (1)'
        $null = Ensure-Visible $roomName
        Tap-Label $roomName -Tappable
        Scroll-To 'Lưu trữ phòng'
        Tap-Label 'Lưu trữ phòng' -Tappable
        $null = Ensure-Visible 'Mục này sẽ bị ẩn khỏi danh sách đang quản lý.'
        Tap-Label 'Lưu trữ phòng' -Tappable
        $null = Ensure-Visible 'Danh sách phòng (0)'
        $null = Ensure-Visible 'Chưa có phòng phù hợp'
        & $pickRoomFilter 'Đã lưu trữ (1)'
        $null = Ensure-Visible $roomName
        Capture 'S08-room-archived-history-393dp'
        Tap-Label 'Danh sách phòng (0)' -Tappable
        Scroll-To 'Lưu trữ nhà'
        Tap-Label 'Lưu trữ nhà' -Tappable
        $null = Ensure-Visible 'Mục này sẽ bị ẩn khỏi danh sách đang quản lý.'
        Tap-Label 'Lưu trữ nhà' -Tappable
        $null = Ensure-Visible 'Nhà & phòng'
        Tap-Label 'Tổng quan'
        Tap-Label 'Tất cả nhà (2)' -Tappable
        $null = Ensure-Visible 'Nhà trọ Kim Hoa' -Tappable
        $null = Ensure-Visible 'Nhà trọ Cầu Giấy' -Tappable
        Ensure-Hidden $houseName
        Back
        'PASS host creates and edits a synthetic house and room, filters and archives them, and occupied property cannot be archived'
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
    'managementEmpty' {
        Tap-Label 'Tổng quan'
        $null = Ensure-Visible 'Bạn chưa có nhà nào'
        $null = Ensure-Visible 'Thêm nhà' -Tappable
        Ensure-Hidden 'Nhà trọ Kim Hoa'
        Capture 'S07-host-empty-393dp'
        Tap-Label 'Nhà và phòng'
        $null = Ensure-Visible 'Nhà & phòng'
        $null = Ensure-Visible 'Bạn chưa có nhà nào'
        Capture 'S08-properties-empty-393dp'
        Tap-Label 'Thêm nhà' -Tappable
        $null = Ensure-Visible 'Tên nhà' -Contains
        $null = Ensure-Visible 'Lưu thông tin nhà' -Tappable
        Back
        Tap-Label 'Tổng quan'
        'PASS a host with no properties sees the empty dashboard and room list and can open the create-house form'
    }
    'managementRevoked' {
        Tap-Label 'Tổng quan'
        $null = Ensure-Visible 'Bạn không còn quyền xem thông tin này.'
        Ensure-Hidden 'Thêm nhà' -Tappable
        Ensure-Hidden 'Nhà trọ Kim Hoa' -Contains
        Ensure-Hidden 'Số 8, ngõ Kim Hoa' -Contains
        Capture 'S07-host-access-revoked-393dp'
        Tap-Label 'Nhà và phòng'
        $null = Ensure-Visible 'Bạn không còn quyền xem thông tin này.'
        Ensure-Hidden 'Thêm nhà' -Tappable
        Ensure-Hidden 'Danh sách phòng' -Contains
        Capture 'S08-properties-access-revoked-393dp'
        Tap-Label 'Tổng quan'
        'PASS a lost property scope removes private data and creation actions from dashboard and room management'
    }
    'verificationHistory' {
        Tap-Label 'Tài khoản'
        Scroll-To 'Xác minh chủ trọ'
        Tap-Label 'Xác minh chủ trọ'
        $null = Ensure-Visible 'Nhà trọ Kim Hoa'
        if ($null -ne (Get-Visible 'Đã xác minh')) {
            Ensure-Hidden 'Gửi hồ sơ xác minh' -Tappable
            Capture 'S21-verification-verified-393dp'
            Tap-Label 'Nhà trọ Kim Hoa' -Tappable
            Tap-Label 'Nhà trọ Cầu Giấy' -Tappable
            $null = Ensure-Visible 'Đã thu hồi xác minh'
            $null = Ensure-Visible 'Chứng từ của hồ sơ cần được đối chiếu lại.'
            Capture 'S21-verification-revoked-393dp'
            'PASS verified and revoked cases show distinct status for each house'
        } else {
            $null = Ensure-Visible 'Cần bổ sung'
            $null = Ensure-Visible 'Chứng từ chưa thể hiện rõ nhà được gửi xác minh.'
            Capture 'S21-verification-rejected-393dp'
            Tap-Label 'Nhà trọ Kim Hoa' -Tappable
            Tap-Label 'Nhà trọ Cầu Giấy' -Tappable
            $null = Ensure-Visible 'Đã hết hạn'
            Capture 'S21-verification-expired-393dp'
            Scroll-To 'Chọn chứng từ'
            Use-DocumentFixture {
                param($file)
                Select-DeviceDocument 'Chọn chứng từ' $file
                $null = Ensure-Visible 'Đã chọn chứng từ'
                Tap-Label 'Gửi hồ sơ xác minh' -Tappable
                $null = Ensure-Visible 'Chờ xem xét'
            }
            Scroll-To 'Nhà trọ Cầu Giấy' -TowardStart
            Tap-Label 'Nhà trọ Cầu Giấy' -Tappable
            Tap-Label 'Nhà trọ Kim Hoa' -Tappable
            $null = Ensure-Visible 'Cần bổ sung'
            Ensure-Hidden 'Chờ xem xét'
            'PASS an expired case can be sent again without modifying the other house rejected case'
        }
        Back
        Tap-Label 'Tổng quan'
    }
    'verificationRetry' {
        Tap-Label 'Tài khoản'
        Scroll-To 'Xác minh chủ trọ'
        Tap-Label 'Xác minh chủ trọ'
        $null = Ensure-Visible 'Chưa gửi hồ sơ'
        Scroll-To 'Thông tin bổ sung'
        $field = (Get-Tree).SelectSingleNode('//node[@class="android.widget.EditText" and @enabled="true"]')
        if (!$field) { throw 'Missing verification note input' }
        Tap-Node $field 'Thông tin bổ sung'
        Invoke-Adb @('shell','input','text','Ho%sso%sxac%sminh%smau') | Out-Null
        Back
        Scroll-To 'Chọn chứng từ'
        Use-DocumentFixture {
            param($file)
            Select-DeviceDocument 'Chọn chứng từ' $file
            $null = Ensure-Visible 'Đã chọn chứng từ'
            Tap-Label 'Gửi hồ sơ xác minh' -Tappable
            $null = Ensure-Visible 'Chưa gửi được hồ sơ. Thông tin đã nhập vẫn còn. Hãy thử gửi lại.'
            $null = Ensure-Visible 'Ho so xac minh mau' -Contains
            $null = Ensure-Visible 'Đã chọn chứng từ'
            Capture 'S21-verification-submit-failed-393dp'
            Tap-Label 'Gửi hồ sơ xác minh' -Tappable
            $null = Ensure-Visible 'Chờ xem xét'
            $null = Ensure-Visible 'Ho so xac minh mau' -Contains
            Ensure-Hidden 'Gửi hồ sơ xác minh' -Tappable
            Capture 'S21-verification-retried-393dp'
        }
        Back
        Tap-Label 'Tổng quan'
        'PASS a failed verification submission preserves the note and document for retry'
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
        Select-HorizontalFilter 'Bị từ chối (1)'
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
        Select-HorizontalFilter 'Chờ duyệt (2)'
        Scroll-To 'Phòng tầng 2 gần ĐH Bách Khoa'
        $null = Ensure-Visible 'Chờ duyệt'
        Capture 'S09-listing-resubmitted-393dp'
        Back
        'PASS host edits a rejected fixture and resubmits it to review without publishing'
    }
    'listingDraftPhoto' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin' -Tappable
        Tap-Label 'Tạo tin' -Tappable
        $null = Ensure-Visible 'Soạn tin đăng'
        Tap-Label 'P.302 · Nhà trọ Kim Hoa' -Tappable
        Scroll-To 'P.209 · Nhà trọ Kim Hoa'
        Tap-Label 'P.209 · Nhà trọ Kim Hoa' -Tappable
        Use-DocumentFixture {
            param($file)
            Scroll-To 'Thêm ảnh'
            Tap-Label 'Thêm ảnh' -Tappable
            Tap-DevicePhoto $file
            Scroll-To '1 / 10 ảnh' -TowardStart
            $null = Ensure-Visible 'Ảnh bìa'
            Scroll-To 'Tiêu đề tin đăng'
            Tap-FieldBelowLabel 'Tiêu đề tin đăng'
            Invoke-Adb @('shell','input','text','QA%stin%sanh%smau') | Out-Null
            Back
            Tap-Label 'Xem trước' -Tappable
            $null = Ensure-Visible 'QA tin anh mau'
            $null = Ensure-Visible 'Bản xem trước · Chỉ người quản lý có thể xem'
            Capture 'S09-listing-draft-photo-preview-393dp'
            Back
            Tap-Label 'Lưu nháp' -Tappable
            $null = Ensure-Visible 'Quản lý tin đăng'
            Select-HorizontalFilter 'Bản nháp (2)'
            Scroll-To 'QA tin anh mau'
            $draft = Ensure-Visible 'QA tin anh mau'
            $titleBounds = [regex]::Matches($draft.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
            $finish = (Get-Tree).SelectNodes('//node[@text="Hoàn thiện"]') | Where-Object {
                $buttonTop = [int][regex]::Matches($_.GetAttribute('bounds'), '\d+')[1].Value
                $buttonTop -ge $titleBounds[3]
            } | Select-Object -First 1
            if (!$finish) { throw 'No finish action visible below the new draft' }
            Tap-Node $finish 'Hoàn thiện tin P.209'
            $null = Ensure-Visible 'P.209 · Nhà trọ Kim Hoa'
            $null = Ensure-Visible '1 / 10 ảnh'
            $null = Ensure-Visible 'Ảnh bìa'
            Scroll-To 'QA tin anh mau'
            Capture 'S09-listing-draft-reopened-photo-393dp'
        }
        'PASS the correct room, title and cover photo survive saving and reopening a draft'
    }
    'listingExpired' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin' -Tappable
        Select-HorizontalFilter 'Hết hạn (1)'
        Scroll-To 'Phòng thoáng cửa sổ gần ĐH Bách Khoa'
        $null = Ensure-Visible 'Hết hạn'
        Capture 'S09-expired-listing-393dp'
        Tap-Label 'Chỉnh sửa' -Tappable
        $null = Ensure-Visible 'Soạn tin đăng'
        $null = Ensure-Visible 'P.207 · Nhà trọ Kim Hoa'
        Tap-Label 'Gửi duyệt đăng tin' -Tappable
        $null = Ensure-Visible 'Quản lý tin đăng'
        Select-HorizontalFilter 'Chờ duyệt (2)'
        $null = Ensure-Visible 'Phòng thoáng cửa sổ gần ĐH Bách Khoa'
        Capture 'S09-expired-listing-resubmitted-393dp'
        'PASS the expired listing can be edited and resubmitted as pending review'
    }
    'listingPause' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Quản lý tin'
        Tap-Label 'Quản lý tin'
        Select-HorizontalFilter 'Đang đăng (2)'
        $null = Ensure-Visible 'Studio ban công, ĐH Bách Khoa' -Contains
        Tap-Label 'Tùy chọn tin đăng'
        Tap-Label 'Tạm ẩn'
        Select-HorizontalFilter 'Tạm ẩn (1)'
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
        Tap-Label 'Lịch xem'
        Scroll-To '18:30 · 07/12/2026' -Contains
        Tap-Label '18:30 · 07/12/2026' -Contains
        $null = Ensure-Visible 'Mã lịch #LX-2047'
        Scroll-To 'Tin không còn khả dụng'
        Ensure-Hidden 'Xem tin' -Tappable
        Scroll-To 'Đổi giờ'
        Capture 'S12-paused-listing-existing-appointment-393dp'
        Back
        'PASS pausing hides public intake, keeps saved IDs and leaves an existing conversation usable'
    }
    'report' {
        $null = Ensure-Visible 'Chi tiết phòng'
        Tap-Label 'Báo cáo tin'
        $null = Ensure-Visible 'Báo cáo tin đăng'
        $null = Ensure-Visible 'Phòng trọ khép kín yên tĩnh' -Contains
        $null = Ensure-Visible '3.500.000 đ/tháng · Cầu Giấy'
        Tap-Label 'Hình ảnh hoặc mô tả sai lệch'
        $null = Ensure-Visible 'Gửi báo cáo' -Tappable
        Capture 'S21-renter-report-form-393dp'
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
        Capture 'S21-renter-report-history-393dp'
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
        Capture 'S13-renter-request-form-393dp'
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
    'requestTerminal' {
        if ($null -eq (Get-Visible 'Chế độ Cho thuê')) { Tap-Label 'Tổng quan' -Tappable }
        $null = Ensure-Visible 'Tổng quan'
        Tap-Label 'Tin nhắn'
        Tap-Label 'Yêu cầu'
        Scroll-To 'Yêu cầu đã hết hạn'
        Tap-Label 'Yêu cầu đã hết hạn' -Tappable
        $null = Ensure-Visible 'Chi tiết yêu cầu thuê'
        $null = Ensure-Visible 'Yêu cầu thuê Phòng P.301 · Nhà trọ Kim Hoa'
        Scroll-To 'Yêu cầu này đã hết hạn' -Contains
        Ensure-Hidden 'Duyệt yêu cầu' -Tappable
        Ensure-Hidden 'Từ chối' -Tappable
        Ensure-Hidden 'Tạo hồ sơ thuê' -Tappable
        Capture 'S13-request-expired-393dp'
        Back

        Scroll-To 'Trần Quốc Bảo' -TowardStart
        Tap-Label 'Trần Quốc Bảo'
        $null = Ensure-Visible 'Yêu cầu thuê Phòng P.302 · Nhà trọ Kim Hoa'
        $null = Ensure-Visible 'Mới gửi'
        Capture 'S13-host-request-pending-393dp'
        Tap-Label 'Từ chối' -Tappable
        $null = Ensure-Visible 'Bạn muốn từ chối yêu cầu thuê này?'
        Tap-Label 'Từ chối' -Tappable
        $null = Ensure-Visible 'Đã từ chối'
        Ensure-Hidden 'Duyệt yêu cầu' -Tappable
        Ensure-Hidden 'Tạo hồ sơ thuê' -Tappable
        Capture 'S13-request-declined-393dp'
        Back
        $null = Ensure-Visible 'Đã từ chối'
        'PASS expired P.301 request is read-only and declined P.302 stays declined after Back'
    }
    'viewingProposal' {
        Tap-Label 'Tin nhắn'
        Tap-Label 'Hội thoại'
        Tap-Label 'Chú Minh' -Contains
        Tap-Label 'Đề xuất lịch xem phòng' -Tappable
        $null = Ensure-Visible 'Gửi đề xuất lịch xem'
        $null = Ensure-Visible '14:30'
        Capture 'S12-viewing-proposal-393dp'
        Scroll-To 'Chưa gửi'
        Capture 'S12-viewing-proposal-preview-393dp'
        Back
        Back
        'PASS the viewing proposal shows available times and an unsent preview'
    }
    'viewingStates' {
        Tap-Label 'Tin nhắn'
        Tap-Label 'Lịch xem'
        Scroll-To '14:30 · 07/12/2026' -Contains
        Tap-Label '14:30 · 07/12/2026' -Contains
        $null = Ensure-Visible 'Mã lịch #LX-2048'
        Capture 'S12-host-viewing-pending-393dp'
        Back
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
    'viewingTerminal' {
        Tap-Label 'Tin nhắn'
        Tap-Label 'Lịch xem'
        Scroll-To '14:30 · 05/12/2026'
        Tap-Label '14:30 · 05/12/2026'
        $null = Ensure-Visible 'Mã lịch #LX-2045'
        $null = Ensure-Visible 'Đề xuất đã hết hạn'
        Ensure-Hidden 'Xác nhận lịch xem' -Tappable
        Ensure-Hidden 'Đổi giờ' -Tappable
        Ensure-Hidden 'Hủy lịch' -Tappable
        Capture 'S12-viewing-expired-393dp'
        Back

        Scroll-To '18:30 · 07/12/2026' -TowardStart
        Tap-Label '18:30 · 07/12/2026'
        $null = Ensure-Visible 'Mã lịch #LX-2047'
        $null = Ensure-Visible 'Đã xác nhận'
        Tap-Label 'Hủy lịch' -Tappable
        $null = Ensure-Visible 'Bạn muốn hủy lịch xem phòng này?'
        Tap-Label 'Hủy lịch' -Tappable
        $null = Ensure-Visible 'Đã hủy'
        Ensure-Hidden 'Đổi giờ' -Tappable
        Ensure-Hidden 'Hủy lịch' -Tappable
        Capture 'S12-viewing-canceled-393dp'
        Back
        $null = Ensure-Visible 'Đã hủy'
        'PASS expired viewing is read-only and canceled confirmed viewing stays canceled after Back'
    }
    'operations' {
        Tap-Label 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Tap-Label 'Quay lại' -Tappable
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        $null=Ensure-Visible 'Lê Văn Hùng' -Contains
        $null=Ensure-Visible 'Phiên bản v1.2'
        Scroll-To 'Đã xác nhận giữ P.301'
        Capture 'S14-host-leases-dark-393dp'
        Scroll-To 'Lê Văn Hùng' -Contains -TowardStart
        Tap-Label 'Lê Văn Hùng' -Contains
        $null=Ensure-Visible 'Chi tiết kỳ thuê'
        Scroll-To 'Hóa đơn'
        Tap-Label 'Hóa đơn'
        $null=Ensure-Visible 'Hóa đơn' -Contains
        Capture 'S17-host-invoices-dark-393dp'
        Scroll-To 'Sổ tiền cọc riêng'
        Capture 'S17-invoices-separate-deposit-393dp'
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
        Capture 'S15-host-handover-checklist-393dp'
        Scroll-To 'Xác nhận đã bàn giao chìa khóa và tiền cọc'
        Tap-Label 'Xác nhận đã bàn giao chìa khóa và tiền cọc'
        Tap-Label 'Xác nhận bàn giao'
        $null = Ensure-Visible 'Kỳ thuê đã kích hoạt'
        Capture 'S15-host-handover-complete-393dp'
        'PASS both parties confirm P.301 handover and the host activates the same lease'
    }
    'holdExpiry' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Nguyễn Minh Anh · P.102' -Contains
        Tap-Label 'Nguyễn Minh Anh · P.102' -Contains -Tappable
        Tap-Label 'Điều khoản'
        $null = Ensure-Visible 'Điều khoản & Bàn giao'
        $null = Ensure-Visible 'Hết hạn giữ P.102'
        Scroll-To 'Hết hạn'
        Ensure-Hidden 'Ghi nhận khách ngoài đồng ý' -Tappable
        Ensure-Hidden 'Xác nhận điều khoản' -Tappable
        Capture 'S15-expired-hold-393dp'
        Scroll-To 'Kiểm tra và giữ lại phòng' -TowardStart
        Tap-Label 'Kiểm tra và giữ lại phòng'
        $null = Ensure-Visible 'Đang giữ P.102'
        $null = Ensure-Visible 'Giữ đến' -Contains
        Scroll-To 'Soạn điều khoản'
        $null = Ensure-Visible 'Hết hạn'
        Capture 'S15-hold-restarted-393dp'
        'PASS an expired hold needs a fresh reservation and the old proposal stays expired'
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
        Capture 'S19-host-renewal-before-send-393dp'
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
    'renewalPreview' {
        if ($null -eq (Get-Visible 'Chế độ Cho thuê')) { Tap-Label 'Tổng quan' -Tappable }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Lê Văn Hùng · P.302' -Contains
        Tap-Label 'Lê Văn Hùng · P.302' -Contains
        Scroll-To 'Gia hạn'
        Tap-Label 'Gia hạn'
        $null = Ensure-Visible 'Gia hạn kỳ thuê'
        $remaining = (Get-Tree).SelectNodes('//node[@text]') | Where-Object { $_.text -match '^Còn \d+ ngày$|^Kết thúc hôm nay$' }
        if (!$remaining) { throw 'Current P.302 agreement did not show its remaining time' }
        Scroll-To 'Mới · v1.3'
        $null = Ensure-Visible 'Kỳ mới bắt đầu ngày 01/01/2027.'
        $null = Ensure-Visible 'Tiền thuê hiện tại 3.800.000 đ/tháng · Cọc hiện tại 3.800.000 đ'
        Capture 'S19-host-renewal-P302-before-send-393dp'
        Back
        Back
        Back
        $null = Ensure-Visible 'Tổng quan'
        'PASS renewal shows the remaining time and current terms before any proposal is sent'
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
        $null = Ensure-Visible 'Ngày trả phòng dự kiến 30/01/2027' -Contains
        Scroll-To 'Điện 1.340 kWh · Nước 47 m³' -Contains
        Capture 'S19-checkout-date-and-readings-393dp'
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
        Scroll-To 'Số dư trước khi gửi'
        $null = Ensure-Visible '4.540.000 đ'
        $null = Ensure-Visible '4.200.000 đ'
        Capture 'S19-settlement-balances-before-sending-393dp'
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
            Tap-Label '1340' -Contains
            Invoke-Adb @('shell','input','keyevent','123','67','67','67','67') | Out-Null
            Invoke-Adb @('shell','input','text','1339') | Out-Null
            Back
            Tap-Label 'Lưu chỉ số'
            $null = Ensure-Visible 'Chỉ số mới phải lớn hơn hoặc bằng chỉ số hiện tại.'
            $null = Ensure-Visible '1.340 kWh'
            Capture 'S16-lower-reading-rejected-393dp'
            $previous = '1339'
            foreach ($reading in @(@('1350','1.350 kWh'), @('1360','1.360 kWh'))) {
                Tap-Label $previous -Contains
                Invoke-Adb @('shell','input','keyevent','123','67','67','67','67') | Out-Null
                Invoke-Adb @('shell','input','text',$reading[0]) | Out-Null
                Back
                Tap-Label 'Lưu chỉ số'
                $null = Ensure-Visible $reading[1]
                $previous = $reading[0]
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
    'meterReplacement' {
        Scroll-To 'Điện nước và kỳ thu'
        Tap-Label 'Điện nước và kỳ thu' -Tappable
        $null = Ensure-Visible 'Điện nước & Kỳ thu'
        Scroll-To '2345'
        Tap-Label '2345' -Tappable
        $null = Ensure-Visible 'Nhập chỉ số'
        $setReading = {
            param([string]$current,[string]$next)
            $editor = (Get-Tree).SelectSingleNode('//node[@class="android.widget.EditText" and @enabled="true"]')
            if (!$editor -or $editor.GetAttribute('text') -ne $current) { throw "Expected meter reading editor with $current" }
            Tap-Node $editor 'Chỉ số mới'
            Invoke-Adb (@('shell','input','keyevent','123') + @('67')*$current.Length) | Out-Null
            Invoke-Adb @('shell','input','text',$next) | Out-Null
            Back
            Tap-Label 'Lưu chỉ số'
        }
        & $setReading '2345' '2365'
        $null = Ensure-Visible '2.365 kWh'
        Tap-Label 'Thay đồng hồ' -Tappable
        $null = Ensure-Visible 'Nhập chỉ số đầu của đồng hồ mới. Lượng sử dụng của đồng hồ cũ vẫn được tính trong kỳ này.'
        & $setReading '2365' '0'
        $null = Ensure-Visible '0 kWh'
        Tap-Label 'Nhập chỉ số' -Tappable
        & $setReading '0' '10'
        $null = Ensure-Visible '10 kWh'
        Back
        Scroll-To '2.345 → 2.365 (+20 kWh)'
        $null = Ensure-Visible '76.000 đ'
        Scroll-To '0 → 10 (+10 kWh)'
        $null = Ensure-Visible '38.000 đ'
        Capture 'S16-replaced-meter-keeps-both-segments-393dp'
        'PASS a replacement meter starts at zero while keeping the old meter consumption and rate in the same cycle'
    }
    { $_ -in 'transferEvidence','transferPdf' } {
        $usePdf = $Phase -eq 'transferPdf'
        $evidenceLabel = if ($usePdf) { 'Chứng từ chuyển tiền: Tệp PDF' } else { 'Chứng từ chuyển tiền: Ảnh' }
        $evidenceName = if ($usePdf) { 'pdf' } else { 'image' }
        if ($null -eq (Get-Visible 'Tổng quan')) {
            if ($null -ne (Get-Visible 'Chi tiết phòng')) { Back }
            if ($null -eq (Get-Visible 'Đọc hết')) {
                if ($null -eq (Get-Visible 'Mở thông báo')) { Tap-Label 'Tài khoản' }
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
                $null = Ensure-Visible $evidenceLabel
                Tap-Label 'Gửi báo đã chuyển tiền' -Tappable
            } -Pdf:$usePdf
            Scroll-To 'Đã báo chuyển tiền. Đang chờ chủ trọ đối chiếu.'
            $null = Ensure-Visible '0 đ'
            $null = Ensure-Visible '4.540.000 đ'
            Ensure-Hidden 'Báo đã chuyển tiền' -Tappable
            Capture "S17-transfer-reported-$evidenceName-393dp"
            Back
            Back
            Tap-Label 'Chuyển'
        }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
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
        Scroll-To $evidenceLabel
        Scroll-To 'Ghi nhận thu ngoài app'
        Tap-Label 'Ghi nhận thu ngoài app'
        $null = Ensure-Visible 'Khoản thu thực tế'
        $null = Ensure-Visible $evidenceLabel
        Capture "S17-host-transfer-review-$evidenceName-393dp"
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
    'depositLedger' {
        if ($null -ne (Get-Visible 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.')) {
            Back
            Back
            Tap-Label 'Tài khoản'
            Tap-Label 'Chuyển'
        }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Hồ sơ thuê'
        Tap-Label 'Hồ sơ thuê'
        Scroll-To 'Lê Văn Hùng' -Contains
        Tap-Label 'Lê Văn Hùng' -Contains
        Scroll-To 'Hóa đơn'
        Tap-Label 'Hóa đơn'
        Scroll-To 'Sổ tiền cọc riêng'
        Tap-Label 'Sổ tiền cọc riêng' -Tappable
        $null = Ensure-Visible 'Số dư đang giữ'
        Tap-Label 'P.302 · Lê Văn Hùng'
        Tap-Label 'P.301 · Nguyễn Minh Anh'
        $null = Ensure-Visible '4.200.000 đ'
        Tap-Label 'Hoàn cọc'
        $setAmount = {
            param([string]$value, [int]$digitsToReplace)
            $field = (Get-Tree).SelectSingleNode('//node[@class="android.widget.EditText" and @enabled="true"]')
            if (!$field) { throw 'Missing deposit amount field' }
            Tap-Node $field 'Số tiền (đ)'
            if ($digitsToReplace) {
                Invoke-Adb (@('shell','input','keyevent','123') + @('67')*$digitsToReplace) | Out-Null
            }
            Invoke-Adb @('shell','input','text',$value) | Out-Null
            Back
        }
        & $setAmount '4300000' 0
        Tap-Label 'Ghi nhận hoàn cọc'
        $null = Ensure-Visible 'Số tiền hoàn không được vượt quá số dư đang giữ.'
        $null = Ensure-Visible '4.200.000 đ'
        Capture 'S17-deposit-refund-bound-393dp'
        & $setAmount '1000000' 7
        Tap-Label 'Tiền mặt'
        Tap-Label 'Ghi nhận hoàn cọc'
        $null = Ensure-Visible '3.200.000 đ'
        Scroll-To 'Đã hoàn cọc'
        $null = Ensure-Visible '−1.000.000 đ'
        Capture 'S17-deposit-refunded-393dp'
        'PASS a scoped deposit refund records cash and rejects an amount above the held balance'
    }
    'depositReversal' {
        $null = Ensure-Visible 'Sổ tiền cọc riêng'
        $null = Ensure-Visible 'P.301 · Nguyễn Minh Anh'
        $null = Ensure-Visible '3.200.000 đ'
        Scroll-To 'Đã hoàn cọc'
        $null = Ensure-Visible '−1.000.000 đ'
        Capture 'S17-deposit-refunded-393dp'
        Scroll-To 'Đảo bút toán cọc'
        Tap-Label 'Đảo bút toán cọc' -Tappable
        $null = Ensure-Visible 'Đảo bút toán cọc này?'
        Tap-Label 'Xác nhận' -Tappable
        Scroll-To 'Bút toán đảo cọc'
        $null = Ensure-Visible '1.000.000 đ'
        Scroll-To 'Đã đảo bút toán'
        Scroll-To 'Số dư đang giữ' -TowardStart
        $null = Ensure-Visible '4.200.000 đ'
        Capture 'S17-deposit-restored-393dp'
        Back
        Scroll-To 'HĐ #inv-301-12' -TowardStart
        Tap-Label 'HĐ #inv-301-12'
        $null = Ensure-Visible 'Chi tiết hóa đơn'
        $null = Ensure-Visible 'Chưa thanh toán'
        Scroll-To 'Còn phải trả'
        $null = Ensure-Visible '0 đ'
        $null = Ensure-Visible '4.540.000 đ'
        'PASS a scoped append-only deposit reversal restores the held balance and keeps the invoice separate'
    }
    { $_ -in 'settlementRevision','settlementPublish' } {
        if ($null -ne (Get-Visible 'Sổ tiền cọc riêng')) {
            $null = Ensure-Visible '3.200.000 đ'
            Back
            Back
            Back
        }
        if ($null -ne (Get-Visible 'Tổng quan')) {
            Scroll-To 'Hồ sơ thuê'
            Tap-Label 'Hồ sơ thuê' -Tappable
        }
        $openEndedSettlement = {
            Select-HorizontalFilter 'Lịch sử'
            Scroll-To 'Đã kết thúc'
            Ensure-Hidden 'Lê Văn Hùng · P.302'
            $leaseLabel = Ensure-Visible 'Nguyễn Minh Anh · P.301' -Tappable
            $leaseCard = $leaseLabel.SelectSingleNode('ancestor-or-self::node[@clickable="true" and @enabled="true"][1]')
            Tap-Node $leaseCard 'Nguyễn Minh Anh · P.301'
            $null = Ensure-Visible 'Chi tiết kỳ thuê'
            $null = Ensure-Visible 'Nguyễn Minh Anh · P.301'
            Scroll-To 'Đối soát & tiền cọc'
            Tap-Label 'Đối soát & tiền cọc'
        }
        $switchToRenterSettlement = {
            Back
            Back
            Back
            $null = Ensure-Visible 'Tổng quan'
            Tap-Label 'Tài khoản'
            Tap-Label 'Chuyển'
            Tap-Label 'Đang thuê'
            $null = Ensure-Visible 'Lịch sử'
            & $openEndedSettlement
        }
        if ($null -ne (Get-Visible 'Chi tiết kỳ thuê')) {
            $null = Ensure-Visible 'Nguyễn Minh Anh · P.301'
            Tap-Label 'Đối soát & tiền cọc'
        } else {
            $null = Ensure-Visible 'Tạo hồ sơ'
            & $openEndedSettlement
        }
        Scroll-To 'Số dư đã thay đổi. Chủ trọ cần gửi đề xuất mới.'
        $null = Ensure-Visible 'Đề xuất lần 1'
        $null = Ensure-Visible '4.200.000 đ'
        Capture 'S19-host-settlement-stale-393dp'
        if ($Phase -eq 'settlementRevision') {
            & $switchToRenterSettlement
            Scroll-To 'Số dư đã thay đổi. Chủ trọ cần gửi đề xuất mới.'
            $null = Ensure-Visible 'Đề xuất lần 1'
            $null = Ensure-Visible '4.200.000 đ'
            Ensure-Hidden 'Xác nhận đề xuất đối soát' -Tappable
            Capture 'S19-settlement-previous-balance-393dp'
            Back
            Back
            Tap-Label 'Tài khoản'
            Tap-Label 'Chuyển'
            Scroll-To 'Hồ sơ thuê'
            Tap-Label 'Hồ sơ thuê' -Tappable
            $null = Ensure-Visible 'Tạo hồ sơ'
            & $openEndedSettlement
        }
        Tap-Label 'Gửi đề xuất đối soát'
        Scroll-To 'Đề xuất lần 2' -TowardStart
        $null = Ensure-Visible '4.540.000 đ'
        $null = Ensure-Visible '3.200.000 đ'
        Ensure-Hidden 'Số dư đã thay đổi. Chủ trọ cần gửi đề xuất mới.'
        Scroll-To 'Lịch sử đối soát'
        Tap-Label 'Lịch sử đối soát' -Tappable
        Scroll-To 'Đề xuất lần 1'
        $null = Ensure-Visible '4.200.000 đ'
        Scroll-To 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.'
        Capture 'S19-settlement-versioned-history-393dp'
        & $switchToRenterSettlement
        $null = Ensure-Visible 'Đề xuất lần 2'
        $null = Ensure-Visible '3.200.000 đ'
        Tap-Label 'Xác nhận đề xuất đối soát' -Tappable
        $null = Ensure-Visible 'Đã xác nhận đề xuất. Khoản thu và hoàn trả cần ghi nhận riêng.'
        Capture 'S19-renter-settlement-v2-confirmed-393dp'
        'PASS the host preserves the old settlement in history, and the renter confirms version two with the updated separate deposit'
    }
    'maintenanceVisual' {
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Bảo trì'
        Tap-Label 'Bảo trì' -Tappable
        $null = Ensure-Visible 'Yêu cầu bảo trì'
        $null = Ensure-Visible 'Vòi nước nhà tắm bị rò' -Contains
        Capture 'S18-host-maintenance-list-393dp'
        Back
        $null = Ensure-Visible 'Tổng quan'
        'PASS host maintenance list shows the existing tickets and returns to the dashboard'
    }
    'maintenance' {
        if ($null -ne (Get-Visible 'Điện nước & Kỳ thu')) { Back }
        $null = Ensure-Visible 'Tổng quan'
        Scroll-To 'Yêu cầu bảo trì'
        Tap-Label 'Yêu cầu bảo trì'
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
    'renterMaintenance' {
        if ($null -eq (Get-Visible 'Chi tiết kỳ thuê')) {
            $null = Ensure-Visible 'Kỳ thuê đã kích hoạt'
            Back
            Back
            Back
            Tap-Label 'Tài khoản'
            Tap-Label 'Chuyển'
            Tap-Label 'Đang thuê'
            Scroll-To 'Nguyễn Minh Anh · P.301' -Contains
            Tap-Label 'Nguyễn Minh Anh · P.301' -Contains
        }
        $null = Ensure-Visible 'Nguyễn Minh Anh · P.301' -Contains
        Scroll-To 'Yêu cầu bảo trì'
        Tap-Label 'Yêu cầu bảo trì'
        $null = Ensure-Visible 'Yêu cầu bảo trì'
        Tap-Label 'Tạo yêu cầu bảo trì' -Tappable
        Ensure-Hidden 'Gửi yêu cầu' -Tappable
        Tap-Label 'Tiêu đề yêu cầu' -Contains
        Invoke-Adb @('shell','input','text','QA%squat%sthong%sgio') | Out-Null
        Back
        Tap-Label 'Mô tả tình trạng' -Contains
        Invoke-Adb @('shell','input','text','QA%squat%skhong%schay') | Out-Null
        Back
        Scroll-To 'Thêm ảnh hiện trạng'
        Tap-Label 'Thêm ảnh hiện trạng' -Tappable
        Start-Sleep -Milliseconds 350
        Capture 'S18-android-photo-picker-393dp'
        Back
        $null = Ensure-Visible 'QA quat thong gio'
        $null = Ensure-Visible 'QA quat khong chay'
        Use-DocumentFixture {
            param($file)
            Tap-Label 'Thêm ảnh hiện trạng' -Tappable
            Tap-DevicePhoto $file
            Scroll-To 'Ảnh hiện trạng đã chọn'
            Capture 'S18-renter-maintenance-draft-photo-393dp'
            Tap-Label 'Gửi yêu cầu' -Tappable
            $null = Ensure-Visible 'Yêu cầu bảo trì'
            Scroll-To 'QA quat thong gio'
            Tap-Label 'QA quat thong gio' -Tappable
            $null = Ensure-Visible 'Chi tiết bảo trì'
            $null = Ensure-Visible 'QA quat khong chay'
            Scroll-To 'Ảnh hiện trạng phòng P.301'
            Capture 'S18-renter-maintenance-submitted-photo-393dp'
            Scroll-To 'Hủy yêu cầu'
            Tap-Label 'Hủy yêu cầu'
            Tap-Label 'Lý do' -Contains
            Invoke-Adb @('shell','input','text','QA%syeu%scau%snham') | Out-Null
            Back
            Tap-Label 'Xác nhận' -Tappable
            Scroll-To 'QA yeu cau nham'
            $null = Ensure-Visible 'Đã hủy'
            Ensure-Hidden 'Hủy yêu cầu' -Tappable
            Capture 'S18-renter-created-then-canceled-393dp'
        }
        'PASS the renter retains the draft, attaches and submits a visible photo, then cancels the new ticket with a reason'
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
    { $_ -in 'hostOperationsNotice','revokedOperationsNotice' } {
        Tap-Label 'Tài khoản'
        Tap-Label 'Mở thông báo'
        if ($Phase -eq 'hostOperationsNotice') {
            $null = Ensure-Visible 'Đọc hết'
            Capture 'S20-host-notifications-393dp'
        }
        Scroll-To 'Có báo chuyển khoản cho P.302'
        Tap-Label 'Có báo chuyển khoản cho P.302' -Tappable
        if ($Phase -eq 'revokedOperationsNotice') {
            $null = Ensure-Visible 'Nội dung liên quan đã thay đổi hoặc bạn không còn quyền truy cập.'
            Ensure-Hidden 'Chi tiết hóa đơn'
            Ensure-Hidden 'Ghi nhận thu ngoài app'
            Capture 'S20-host-invoice-notice-denied-393dp'
            'PASS the same notification cannot expose the invoice after loss of property scope'
        } else {
            $null = Ensure-Visible 'Chi tiết hóa đơn'
            $null = Ensure-Visible 'HĐ #inv-302-12'
            $null = Ensure-Visible 'Chờ xác nhận'
            Capture 'S20-host-invoice-notice-authorized-393dp'
            'PASS the host with the matching property finance grant opens the P.302 invoice'
        }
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
        $null = Ensure-Visible 'Đăng nhập Rentora'
        Capture 'S05-guest-393dp'
        Tap-Label 'Tạo tài khoản mới'
        $null = Ensure-Visible 'Tạo tài khoản'
        Capture 'S04-signup-393dp'
        Tap-Label 'ten@example.com' -Contains
        Invoke-Adb @('shell','input','text',$email) | Out-Null
        Back
        Tap-Label 'Nhập mật khẩu' -Contains
        Invoke-Adb @('shell','input','text',$samplePassword) | Out-Null
        Back
        Tap-Label 'Tạo tài khoản' -Tappable
        $null = Ensure-Visible 'Kiểm tra hộp thư'
        Capture 'S04-check-verification-mail-393dp'
        Back
        $null = Ensure-Visible 'Chào mừng trở lại'
        Tap-Label 'Đóng và tiếp tục khám phá'
        Tap-Label 'Đăng nhập' -Tappable
        Tap-Label 'ten@example.com' -Contains
        Invoke-Adb @('shell','input','text',$email) | Out-Null
        Back
        Tap-Label 'Nhập mật khẩu' -Contains
        Invoke-Adb @('shell','input','text',$samplePassword) | Out-Null
        Back
        Tap-Label 'Đăng nhập' -Tappable
        $null = Ensure-Visible 'Kiểm tra hộp thư'
        $null = Ensure-Visible 'Xác minh email trước khi đăng nhập.'
        Capture 'S04-verification-required-after-reopening-393dp'
        Tap-Label 'Mở ứng dụng email'
        Tap-Label 'Xác minh email'
        $null = Ensure-Visible 'Xác minh email thành công'
        Capture 'S04-mock-email-verified-393dp'
        $null = Ensure-Visible 'Đăng nhập ngay' -Tappable
        Tap-Label 'Bắt đầu khám phá' -Tappable
        $null = Ensure-Visible 'Phòng mới đăng'
        Ensure-Hidden 'Tin nhắn' -Tappable
        Tap-Label 'Tài khoản' -Tappable
        Tap-Label 'Đăng nhập' -Tappable
        Tap-Label 'Quên mật khẩu?'
        $null = Ensure-Visible 'Gửi liên kết'
        Capture 'S04-forgot-password-393dp'
        if ($null -eq (Get-Visible $email -Contains)) {
            Tap-Label 'ten@example.com' -Contains
            Invoke-Adb @('shell','input','text',$email) | Out-Null
            Back
        }
        Tap-Label 'Gửi liên kết'
        Tap-Label 'Mở ứng dụng email'
        Tap-Label 'Xem liên kết hết hạn'
        $null = Ensure-Visible 'Liên kết đã hết hạn'
        Capture 'S04-expired-link-393dp'
        Tap-Label 'Gửi lại liên kết mới'
        Tap-Label 'Mở ứng dụng email'
        Tap-Label 'Mở liên kết đặt lại'
        $null = Ensure-Visible 'Mật khẩu mới'
        Capture 'S04-new-password-393dp'
        Tap-Label 'Nhập mật khẩu mới' -Contains
        Invoke-Adb @('shell','input','text',$samplePassword) | Out-Null
        Back
        Tap-Label 'Lưu mật khẩu'
        $null = Ensure-Visible 'Đã lưu mật khẩu mới'
        Capture 'S04-mock-password-reset-393dp'
        Tap-Label 'Đăng nhập ngay'
        $null = Ensure-Visible 'Chào mừng trở lại'
        'PASS closing signup keeps verification required after reopening sign-in, and recovery handles expiry, resend and password reset'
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
