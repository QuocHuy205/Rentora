param(
    [ValidateSet('Start','Test','Stop')][string] $Action = 'Test',
    [ValidatePattern('^emulator-\d+$')][string] $Emulator = 'emulator-5562'
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$work = Join-Path $root '.rentora-local/auth02-validation'
$dir = Join-Path $work 'supabase'
$file = Join-Path $dir 'config.jsonc'
$cli = Join-Path $root '.rentora-local/cli/node_modules/.bin/supabase.cmd'
$name = 'rentora-auth02-validation'

if ($Action -eq 'Start') {
    if (!(Test-Path -LiteralPath $file)) {
        New-Item -ItemType Directory -Force (Join-Path $dir 'migrations') | Out-Null
        $config = Get-Content -Raw (Join-Path $root 'supabase/config.jsonc') | ConvertFrom-Json -AsHashtable
        $config.project_id = $name
        $config.auth.additional_redirect_urls = @('vn.rentora.app.debug://auth/callback')
        $config.auth.email.max_frequency = '1s'
        $config.api.schemas = @('api')
        $config | ConvertTo-Json -Depth 20 | Set-Content -LiteralPath $file
    }
}
if (!(Test-Path -LiteralPath $file) -or (Get-Content -Raw -LiteralPath $file | ConvertFrom-Json).project_id -cne $name) {
    throw 'Expected the isolated AUTH-02 project.'
}

switch ($Action) {
    'Start' {
        Get-ChildItem (Join-Path $root 'supabase/migrations/20261216000[1-5]00*.sql') |
            Copy-Item -Destination (Join-Path $dir 'migrations')
        & $cli start --workdir $work -x studio,postgres-meta,imgproxy,logflare,vector,supavisor,storage-api,realtime,edge-runtime --output json 2>$null | Out-Null
        if ($LASTEXITCODE) { throw 'Could not start the AUTH-02 stack.' }
        'AUTH-02 local stack and Mailpit are ready.'
    }
    'Test' {
        $config = (& $cli status --workdir $work --output json 2>$null | Out-String) | ConvertFrom-Json
        if ($LASTEXITCODE -or $config.API_URL -ne 'http://127.0.0.1:54321') {
            throw 'Could not verify the local AUTH-02 endpoint.'
        }
        $sdk = $env:ANDROID_HOME ?? 'D:/SDK'
        $adb = Join-Path $sdk 'platform-tools/adb.exe'
        $device = & $adb -s $Emulator emu avd name 2>$null | Select-Object -First 1
        if ($device -ne 'Rentora_Auth02_API_33') { throw 'Expected the dedicated AUTH-02 AVD.' }
        $existing = @(& $adb -s $Emulator reverse --list | Where-Object { $_ -match '\btcp:54321\s' })
        if ($existing.Count -and $existing -notmatch '\btcp:54321\s+tcp:54321\s*$') {
            throw 'The AVD loopback port is already mapped to another target.'
        }
        $created = $false
        try {
            if (!$existing.Count) {
                & $adb -s $Emulator reverse tcp:54321 tcp:54321 | Out-Null
                if ($LASTEXITCODE) { throw 'Could not reach the local Auth endpoint from the AVD.' }
                $created = $true
            }
            @{ adb = $adb; serial = $Emulator; project = $name } | ConvertTo-Json -Compress |
                node (Join-Path $PSScriptRoot 'auth02-local.mjs')
            if ($LASTEXITCODE) { throw 'AUTH-02 local test or cleanup failed.' }
        } finally {
            if ($created) { & $adb -s $Emulator reverse --remove tcp:54321 | Out-Null }
        }
    }
    'Stop' {
        & $cli stop --workdir $work
        if ($LASTEXITCODE) { throw 'Could not stop the isolated AUTH-02 stack.' }
    }
}
