param(
    [ValidateSet('launch','market','account','connection','operations','widths','deepLinks','adaptivity','keyboard')]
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

function Get-Visible([string] $Label, [switch] $Contains) {
    $tree = Get-Tree
    $nodes = $tree.SelectNodes('//node')
    if ($Contains) {
        $nodes | Where-Object { $_.GetAttribute('text').Contains($Label) -or $_.GetAttribute('content-desc').Contains($Label) } | Select-Object -First 1
    } else {
        $nodes | Where-Object { $_.GetAttribute('text') -ceq $Label -or $_.GetAttribute('content-desc') -ceq $Label } | Select-Object -First 1
    }
}

function Ensure-Visible([string] $Label, [switch] $Contains) {
    $node = Get-Visible $Label -Contains:$Contains
    if ($null -eq $node) { $node = Get-Visible $Label -Contains:$Contains }
    if ($null -eq $node) {
        $tree = Get-Tree
        $labels = @($tree.SelectNodes('//node') | ForEach-Object { $_.GetAttribute('text'); $_.GetAttribute('content-desc') } | Where-Object { $_ } | Select-Object -Unique -First 25)
        throw "Missing visible control '$Label'. Visible labels: $($labels -join ', ')"
    }
    return $node
}

function Tap-Label([string] $Label, [switch] $Contains) {
    $node = Ensure-Visible $Label -Contains:$Contains
    $box = [regex]::Matches($node.GetAttribute('bounds'), '\d+') | ForEach-Object { [int]$_.Value }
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

function Scroll-To([string] $Label, [switch] $Contains) {
    for ($attempt = 0; $attempt -lt 4; $attempt++) {
        if ($null -ne (Get-Visible $Label -Contains:$Contains)) { return }
        Swipe-Up
    }
    $null = Ensure-Visible $Label -Contains:$Contains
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
    'account' {
        Back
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
}
