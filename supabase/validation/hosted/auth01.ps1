param([ValidatePattern('^emulator-\d+$')][string] $Emulator)

$ErrorActionPreference = 'Stop'
$project = 'mzrzxqsmdwnvkjgwejve'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$cli = Join-Path $root '.rentora-local/cli/node_modules/@supabase/cli-windows-x64/bin/supabase.exe'
$response = (& $cli projects list --output-format json 2>$null | Out-String) | ConvertFrom-Json
$projects = $response.projects ?? $response
if ($LASTEXITCODE -ne 0 -or @($projects | Where-Object {
    $_.id -eq $project -and $_.name -eq 'Rentora-Dev' -and $_.status -eq 'ACTIVE_HEALTHY'
}).Count -ne 1) { throw 'Rentora-Dev is not confirmed active.' }

$response = (& $cli projects api-keys "--remote=$project" --reveal --output-format json 2>$null | Out-String) | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Unable to read Rentora-Dev credentials.' }
$keys = $response.keys ?? $response.api_keys ?? $response
$values = @($keys | ForEach-Object { $_.api_key ?? $_.apiKey ?? $_.key })
$publishable = @($values | Where-Object { $_ -like 'sb_publishable_*' })
$secret = @($values | Where-Object { $_ -like 'sb_secret_*' })
if ($publishable.Count -ne 1 -or $secret.Count -ne 1) { throw 'Expected one publishable and one secret key.' }

$adb = $null
if ($Emulator) {
    $sdk = $env:ANDROID_HOME
    if (-not $sdk) { $sdk = 'D:/SDK' }
    $adb = Join-Path $sdk 'platform-tools/adb.exe'
    $avd = & $adb -s $Emulator emu avd name 2>$null | Select-Object -First 1
    if ($LASTEXITCODE -ne 0 -or $avd -ne 'Rentora_Auth01_API_33') {
        throw 'Expected the dedicated AUTH-01 AVD.'
    }
    if ((& $adb -s $Emulator get-state 2>$null) -ne 'device') { throw 'ADB for the test AVD is unavailable.' }
}

@{
    project = $project
    root = $root
    cli = $cli
    publishable = $publishable[0]
    secret = $secret[0]
    adb = $adb
    emulator = $Emulator
} | ConvertTo-Json -Compress | node (Join-Path $PSScriptRoot 'auth01.mjs')
if ($LASTEXITCODE -ne 0) { throw 'AUTH-01 assertions or cleanup failed.' }
