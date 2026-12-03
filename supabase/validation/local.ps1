param(
    [Parameter(Mandatory)]
    [ValidateSet('Start', 'Test', 'Stop')]
    [string] $Action
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$work = Join-Path $root '.rentora-local\foundation-validation'
$dir = Join-Path $work 'supabase'
$configPath = Join-Path $dir 'config.jsonc'
$cli = Join-Path $root '.rentora-local\cli\node_modules\.bin\supabase.cmd'
$projectId = 'rentora-foundation-validation'
$dbContainer = "supabase_db_$projectId"
if (-not (Test-Path -LiteralPath $cli)) {
    throw 'Install the project-local Supabase CLI documented in README.md.'
}

if ($Action -in @('Start', 'Test')) {
    $migrationDir = Join-Path $dir 'migrations'
    $functionDir = Join-Path $dir 'functions\foundation-health'
    New-Item -ItemType Directory -Force -Path $migrationDir, $functionDir | Out-Null
    if (-not (Test-Path -LiteralPath $configPath)) {
        $config = Get-Content -Raw (Join-Path $root 'supabase\config.jsonc') | ConvertFrom-Json -AsHashtable
        $config.project_id = $projectId
        $config.api.schemas = @('public', 'api')
        $config.realtime.enabled = $true
        $config.storage.enabled = $true
        $config.edge_runtime.enabled = $true
        $config | ConvertTo-Json -Depth 30 | Set-Content -LiteralPath $configPath -Encoding utf8NoBOM
    }
}

if (-not (Test-Path -LiteralPath $configPath)) {
    throw 'Validation configuration does not exist.'
}
$existing = Get-Content -Raw -LiteralPath $configPath | ConvertFrom-Json
if ($existing.project_id -cne $projectId) {
    throw 'This command only operates on the isolated validation project.'
}

switch ($Action) {
    'Start' {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'db\20261203000100_foundation_fixture.sql') -Destination $migrationDir -Force
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'functions\foundation-health\index.ts') -Destination $functionDir -Force
        & $cli start --workdir $work -x studio,postgres-meta,imgproxy,logflare,vector,supavisor --output json | Out-Null
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        Write-Output 'Validation stack ready on http://127.0.0.1:54321.'
    }
    'Test' {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'db\20261203000100_foundation_fixture.sql') -Destination $migrationDir -Force
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'functions\foundation-health\index.ts') -Destination $functionDir -Force
        & $cli migration up --workdir $work
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        # The migration role cannot delegate privileges on the managed auth schema.
        $authGrant = @'
grant usage on schema auth to rentora_validation_command;
grant execute on function auth.uid() to rentora_validation_command;
'@
        & docker exec $dbContainer psql -X -q -v ON_ERROR_STOP=1 -U supabase_admin -d postgres -c $authGrant
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        $raw = & $cli status --output json --workdir $work 2>$null
        if ($LASTEXITCODE -ne 0) { throw 'The isolated validation stack is not running.' }
        $status = ($raw -join "`n") | ConvertFrom-Json
        $url = [Uri]$status.API_URL
        if ($url.Scheme -ne 'http' -or $url.Host -ne '127.0.0.1' -or $url.Port -ne 54321) {
            throw 'Unexpected validation endpoint. Only the local test API is supported.'
        }
        if ($status.PUBLISHABLE_KEY -notmatch '^sb_publishable_') {
            throw 'Required local publishable key is unavailable.'
        }
        $credentials = @{
            url = $url.AbsoluteUri.TrimEnd('/')
            publishableKey = $status.PUBLISHABLE_KEY
            dbContainer = $dbContainer
        } | ConvertTo-Json -Compress
        $credentials | & node (Join-Path $PSScriptRoot 'local.mjs')
        exit $LASTEXITCODE
    }
    'Stop' {
        & $cli stop --workdir $work --no-backup
        exit $LASTEXITCODE
    }
}
