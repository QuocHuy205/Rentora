param(
    [Parameter(Mandatory)]
    [ValidatePattern('^[a-z0-9]{20}$')]
    [string] $ProjectRef
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
$cli = Join-Path $root '.rentora-local\cli\node_modules\.bin\supabase.cmd'
$endpoint = "https://$ProjectRef.supabase.co"
$target = "--remote=$ProjectRef"
$healthFunction = 'rentora-hosted-health'
$work = Join-Path $root ('.rentora-local\hosted-validation\' + [guid]::NewGuid().ToString('N'))

function Invoke-Supabase([string] $Step, [string[]] $Arguments) {
    $response = (& $cli @Arguments --output-format json 2>$null | Out-String)
    if ($LASTEXITCODE -ne 0 -or $response -match '"_tag"\s*:\s*"Error"') {
        throw "$Step failed. Check the project and access."
    }
    return $response
}

$properties = Join-Path $env:USERPROFILE '.gradle\gradle.properties'
$expectedUrl = Select-String -LiteralPath $properties -Pattern '^\s*rentora\.supabaseUrl\s*[:=]\s*(\S+)\s*$'
if (@($expectedUrl).Count -ne 1 -or $expectedUrl.Matches[0].Groups[1].Value.TrimEnd('/') -cne $endpoint) {
    throw 'Target must match the configured Rentora Dev URL.'
}

$projects = Invoke-Supabase 'Read accessible projects' @('projects', 'list') | ConvertFrom-Json
$projectList = $projects.projects ?? $projects
$devProjects = @($projectList | Where-Object { ($_.id -eq $ProjectRef -or $_.ref -eq $ProjectRef -or $_.reference_id -eq $ProjectRef) -and $_.name -match 'dev' })
if ($devProjects.Count -ne 1) { throw 'Expected exactly one accessible development project.' }
"Project access verified. Region: $($devProjects[0].region)"

$query = @'
select to_regnamespace('rentora_dev_smoke') is null
    and to_regclass('public.rentora_dev_smoke_balance') is null
    and to_regprocedure('public.rentora_dev_smoke_open(uuid)') is null
    and to_regprocedure('public.rentora_dev_smoke_credit(uuid,uuid,bigint,boolean)') is null
    and not exists (select 1 from storage.buckets where id = 'rentora-hosted-smoke')
    and not exists (select 1 from pg_policies where policyname like 'rentora_hosted_smoke_%')
    as fixture_names_clear, current_setting('server_version') as postgres_version;
'@
$query = ($query -replace '\r?\n', ' ').Trim()
function Test-FixtureNames {
    $result = Invoke-Supabase 'Check fixture names' @('db', 'query', $target, '--read-only', $query)
    if ($result -notmatch '"fixture_names_clear"\s*:\s*true') { throw 'A reserved fixture name already exists or could not be checked.' }
    if ($result -match '"postgres_version"\s*:\s*"(\d+(?:\.\d+)+)') { "Hosted PostgreSQL $($Matches[1])" }
}

Test-FixtureNames
$functions = Invoke-Supabase 'List Edge functions' @('functions', 'list', $target)
if ($functions -match ('"' + [regex]::Escape($healthFunction) + '"')) { throw 'The fixture Edge function name is already in use.' }

$keys = Invoke-Supabase 'Read project keys' @('projects', 'api-keys', $target, '--reveal') | ConvertFrom-Json
$keyList = $keys.keys ?? $keys.api_keys ?? $keys
$values = @($keyList | ForEach-Object { $_.api_key ?? $_.apiKey ?? $_.key })
$publishable = @($values | Where-Object { $_ -cmatch '^sb_publishable_[A-Za-z0-9_-]+$' })
$server = @($values | Where-Object { $_ -cmatch '^sb_secret_[A-Za-z0-9_-]+$' })
if ($publishable.Count -ne 1 -or $server.Count -ne 1) { throw 'Expected one publishable key and one secret key.' }

$functionDir = Join-Path $work "supabase\functions\$healthFunction"
New-Item -ItemType Directory -Path $functionDir -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $root 'supabase\config.jsonc') -Destination (Join-Path $work 'supabase\config.jsonc')
Copy-Item -LiteralPath (Join-Path $PSScriptRoot '..\functions\foundation-health\index.ts') -Destination $functionDir

$applied = $false
$deployed = $false
try {
    # The reused probe validates the JWT with Supabase Auth inside the handler.
    Invoke-Supabase 'Deploy fixture Edge function' @('functions', 'deploy', $healthFunction, $target, '--workdir', $work, '--use-api', '--no-verify-jwt', '--yes') | Out-Null
    $deployed = $true
    Invoke-Supabase 'Apply disposable SQL migration' @('db', 'query', $target, '--yes', '--file', (Join-Path $PSScriptRoot 'db\apply.sql')) | Out-Null
    $applied = $true
    'PASS disposable database migration applied to Hosted Dev'
    @{
        url = $endpoint
        projectRef = $ProjectRef
        publishableKey = $publishable[0]
        serverKey = $server[0]
        healthFunction = $healthFunction
    } | ConvertTo-Json -Compress | node (Join-Path $PSScriptRoot 'check.mjs')
    if ($LASTEXITCODE -ne 0) { throw 'One or more Hosted Dev assertions or data cleanup steps failed.' }
} finally {
    $cleanupErrors = [System.Collections.Generic.List[string]]::new()
    if ($applied) {
        try {
            Invoke-Supabase 'Revert disposable SQL' @('db', 'query', $target, '--yes', '--file', (Join-Path $PSScriptRoot 'db\revert.sql')) | Out-Null
            Test-FixtureNames
        } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($deployed) {
        try {
            Invoke-Supabase 'Remove fixture Edge function' @('functions', 'delete', $healthFunction, $target, '--yes') | Out-Null
            $remaining = Invoke-Supabase 'Verify Edge cleanup' @('functions', 'list', $target)
            if ($remaining -match ('"' + [regex]::Escape($healthFunction) + '"')) { throw 'Fixture Edge function still exists.' }
        } catch { $cleanupErrors.Add($_.Exception.Message) }
    }
    if ($cleanupErrors.Count) { throw ('Fixture cleanup requires attention. ' + ($cleanupErrors -join ' ')) }
}
