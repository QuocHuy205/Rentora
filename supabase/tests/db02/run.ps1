param(
    [ValidateSet('Start', 'Test', 'Inventory', 'Stop')][string] $Action = 'Test',
    [ValidateSet('a', 'b')][string] $Lane = 'a',
    [switch] $WithFoundation
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$cli = Join-Path $root '.rentora-local/cli/node_modules/.bin/supabase.cmd'
$project = "rentora-db02-$Lane"
$work = Join-Path $root ".rentora-local/database-validation/$project"
$configPath = Join-Path $work 'supabase/config.jsonc'
$container = "supabase_db_$project"
$port = if ($Lane -eq 'a') { 55431 } else { 55531 }
if ($Action -eq 'Start') {
    if (Test-Path $configPath) {
        $config = Get-Content -Raw $configPath | ConvertFrom-Json -AsHashtable
        if ($config.project_id -cne $project) { throw 'Unexpected project ID' }
    } else {
        New-Item -ItemType Directory -Force (Split-Path $configPath) | Out-Null
        $config = Get-Content -Raw (Join-Path $root 'supabase/config.jsonc') | ConvertFrom-Json -AsHashtable
        $config.project_id = $project
        $config.api.port = $port
        $config.db.port = $port + 1
        $config.db.shadow_port = $port - 1
        $config.local_smtp.port = $port + 3
    }
    # PostgREST needs an existing schema to pass initial health checks.
    $config.api.schemas = @('public')
    if ($WithFoundation) { $config.storage.enabled=$true; $config.realtime.enabled=$true }
    $config | ConvertTo-Json -Depth 20 | Set-Content $configPath -Encoding utf8NoBOM
    $excluded = if ($WithFoundation) { 'studio,postgres-meta,imgproxy,logflare,vector,edge-runtime,supavisor' } else { 'studio,postgres-meta,storage-api,realtime,imgproxy,logflare,vector,edge-runtime,supavisor' }
    & $cli start --workdir $work -x $excluded --output json 1>$null 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Local startup failed; inspect Docker health without printing credentials.' }
}
if (!(Test-Path $configPath) -or (Get-Content -Raw $configPath | ConvertFrom-Json).project_id -cne $project) {
    throw 'Unexpected isolated project configuration.'
}
function Sql([string] $File, [string] $User = 'postgres') {
    Get-Content -Raw -LiteralPath $File | & docker exec -i $container psql -X -q -v ON_ERROR_STOP=1 -U $User -d postgres
    if ($LASTEXITCODE -ne 0) { throw "SQL step failed: $(Split-Path $File -Leaf)" }
}
if ($Action -in @('Start', 'Inventory')) { Sql (Join-Path $PSScriptRoot 'inventory.sql') }
if ($Action -eq 'Stop') {
    & $cli stop --workdir $work
    if ($LASTEXITCODE -ne 0) { throw 'Stop failed' }
    exit
}
if ($Action -eq 'Test') {
    if ($WithFoundation) {
        $exists = & docker exec $container psql -XAtq -U postgres -c "select to_regclass('private.validation_members') is not null"
        if ($exists -eq 'f') {
            $fixture=Get-Content -Raw (Join-Path $root 'supabase/validation/db/20261203000100_foundation_fixture.sql')
            "begin;`n$fixture`ncommit;" | & docker exec -i $container psql -Xq -v ON_ERROR_STOP=1 -U postgres -d postgres
            if ($LASTEXITCODE -ne 0) { throw 'Foundation fixture prerequisite failed (use Start -WithFoundation)' }
        }
        $fingerprintFile = Join-Path $PSScriptRoot 'foundation-fingerprint.sql'
        $before = (Get-Content -Raw $fingerprintFile | & docker exec -i $container psql -XAtq -v ON_ERROR_STOP=1 -U postgres) -join "`n"
        if ($LASTEXITCODE -ne 0 -or $before -notmatch '^\d+:[a-f0-9]{32}$') { throw 'Foundation snapshot failed' }
    }
    $migrationDir = Join-Path $work 'supabase/migrations'
    New-Item -ItemType Directory -Force $migrationDir | Out-Null
    Copy-Item (Join-Path $root 'supabase/migrations/*.sql') $migrationDir
    & $cli migration up --workdir $work 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Migration failed' }
    # auth belongs to a provider role; schema grants need its administrator.
    'grant usage on schema auth to rentora_identity_read, rentora_identity_command; grant execute on function auth.uid(), auth.jwt() to rentora_identity_read, rentora_identity_command;' |
        & docker exec -i $container psql -X -q -v ON_ERROR_STOP=1 -U supabase_admin -d postgres
    if ($LASTEXITCODE -ne 0) { throw 'Managed auth schema prerequisite failed' }
    # Only this isolated cluster: do not change the root Foundation config or Hosted.
    "alter role authenticator set pgrst.db_schemas='api'; notify pgrst,'reload config'; notify pgrst,'reload schema';" |
        & docker exec -i $container psql -X -q -v ON_ERROR_STOP=1 -U postgres -d postgres
    if ($LASTEXITCODE -ne 0) { throw 'Local API exposure failed' }
    if ($WithFoundation) {
        $after = (Get-Content -Raw $fingerprintFile | & docker exec -i $container psql -XAtq -v ON_ERROR_STOP=1 -U postgres) -join "`n"
        if ($LASTEXITCODE -ne 0 -or $before -cne $after) { throw 'Foundation object definition/ACL changed' }
        'begin; set session authorization authenticator; set local role anon; select count(*) from api.validation_listings; rollback;' |
            & docker exec -i $container psql -XAtq -v ON_ERROR_STOP=1 -U supabase_admin -d postgres
        if ($LASTEXITCODE -ne 0) { throw 'Existing Foundation public projection access changed' }
        Write-Output 'PASS Foundation fixture object/ACL fingerprints unchanged; existing public contract still callable'
    }
    Sql (Join-Path $PSScriptRoot 'security.sql') 'supabase_admin'
    $raw = & $cli status --workdir $work --output json 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Local status unavailable' }
    $status = ($raw -join "`n") | ConvertFrom-Json
    if ($status.API_URL -cne "http://127.0.0.1:$port") { throw 'Unexpected API URL' }
    @{ url=$status.API_URL; publishableKey=$status.PUBLISHABLE_KEY; serverKey=$status.SECRET_KEY; container=$container } |
        ConvertTo-Json -Compress | & node (Join-Path $PSScriptRoot 'identity.mjs')
    if ($LASTEXITCODE -ne 0) { throw 'Identity API regression failed' }
    & $cli migration up --workdir $work 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Migration history replay failed' }
}
