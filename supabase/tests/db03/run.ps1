param([ValidateSet('Start','Test','Stop')][string]$Action='Test',[ValidateSet('a','b')][string]$Lane='a',[switch]$Upgrade)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$false
$root=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$cli=Join-Path $root '.rentora-local/cli/node_modules/.bin/supabase.cmd'
$project="rentora-db03-$Lane"
$work=Join-Path $root ".rentora-local/database-validation/$project"
$configPath=Join-Path $work 'supabase/config.jsonc'
$container="supabase_db_$project"
$port=if($Lane -eq 'a'){55631}else{55731}
if(Test-Path $configPath){if((Get-Content -Raw $configPath|ConvertFrom-Json).project_id -cne $project){throw 'Unexpected local project'}}
if($Action -eq 'Start'){
    if(!(Test-Path $configPath)){
        New-Item -ItemType Directory -Force (Split-Path $configPath)|Out-Null
        $c=Get-Content -Raw (Join-Path $root 'supabase/config.jsonc')|ConvertFrom-Json -AsHashtable
        $c.project_id=$project;$c.api.port=$port;$c.db.port=$port+1;$c.db.shadow_port=$port-1;$c.local_smtp.port=$port+3
        $c|ConvertTo-Json -Depth 20|Set-Content $configPath -Encoding utf8NoBOM
    }
    # Only synthetic local users: exercise real TOTP challenge/verify AAL2.
    $c=Get-Content -Raw $configPath|ConvertFrom-Json -AsHashtable
    $c.auth.mfa=@{max_enrolled_factors=10;totp=@{enroll_enabled=$true;verify_enabled=$true}}
    $c|ConvertTo-Json -Depth 20|Set-Content $configPath -Encoding utf8NoBOM
    & $cli start --workdir $work -x studio,postgres-meta,storage-api,realtime,imgproxy,logflare,vector,edge-runtime,supavisor --output json 1>$null 2>$null
    if($LASTEXITCODE -ne 0){throw 'Local startup failed'}
    Write-Output "PASS local project $project ready"
}
if(!(Test-Path $configPath)){throw 'Start the isolated project first'}
function Sql([string]$Text,[string]$User='postgres'){
    $r=$Text|& docker exec -i $container psql -XAtq -v ON_ERROR_STOP=1 -U $User -d postgres
    if($LASTEXITCODE -ne 0){throw 'Local SQL step failed'}
    return ($r -join "`n")
}
function Migrate([switch]$Baseline){
    $dir=Join-Path $work 'supabase/migrations';New-Item -ItemType Directory -Force $dir|Out-Null
    Get-ChildItem (Join-Path $root 'supabase/migrations') -Filter '*.sql'|Where-Object{!$Baseline -or $_.Name -lt '20261216000600'}|Copy-Item -Destination $dir
    $r=& $cli migration up --workdir $work --output-format json --log-level none 2>$null
    if($LASTEXITCODE -ne 0){$r;throw 'Migration failed'}
    $d=($r -join "`n")|ConvertFrom-Json
    Write-Output "PASS migration up: $(@($d.applied).Count) applied"
}
if($Action -eq 'Stop'){
    & $cli stop --workdir $work --log-level none
    if($LASTEXITCODE -ne 0){throw 'Stop failed'}
}
if($Action -eq 'Test'){
    if($Upgrade){
        Migrate -Baseline
        $seed=[guid]::NewGuid().ToString()
        Sql "insert into auth.users(id,email,email_confirmed_at) values('$seed','db03-upgrade-$seed@example.test',statement_timestamp());"|Out-Null
        $before=Sql "select md5(row(p.display_name,p.phone_e164,p.version,a.id,a.auth_user_id,a.status,a.version)::text) from private.accounts a join private.profiles p on p.account_id=a.id where a.auth_user_id='$seed';"
    }
    Migrate
    if($Upgrade){
        $after=Sql "select md5(row(p.display_name,p.phone_e164,p.version,a.id,a.auth_user_id,a.status,a.version)::text) from private.accounts a join private.profiles p on p.account_id=a.id where a.auth_user_id='$seed';"
        if(!$before -or $before -cne $after){throw 'DB-02 identity changed during upgrade'}
        Sql "update private.accounts set status='closed',closed_at=statement_timestamp() where auth_user_id='$seed';update private.accounts set auth_user_id=null where auth_user_id='$seed';delete from auth.users where id='$seed';"|Out-Null
        Write-Output 'PASS DB-02 existing identity preserved across upgrade'
    }
    Sql 'grant usage on schema auth to rentora_identity_read,rentora_identity_command;grant execute on function auth.uid(),auth.jwt() to rentora_identity_read,rentora_identity_command;' 'supabase_admin'|Out-Null
    Sql "alter role authenticator set pgrst.db_schemas='api';notify pgrst,'reload config';notify pgrst,'reload schema';"|Out-Null
    Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db02/security.sql')) 'supabase_admin'
    Sql (Get-Content -Raw (Join-Path $PSScriptRoot 'security.sql')) 'supabase_admin'
    $raw=& $cli status --workdir $work --output json 2>$null
    if($LASTEXITCODE -ne 0){throw 'Local status failed'}
    $s=($raw -join "`n")|ConvertFrom-Json
    if($s.API_URL -cne "http://127.0.0.1:$port"){throw 'Unexpected API endpoint'}
    $credentials=@{url=$s.API_URL;publishableKey=$s.PUBLISHABLE_KEY;serverKey=$s.SECRET_KEY;container=$container}|ConvertTo-Json -Compress
    $credentials|& node (Join-Path $PSScriptRoot 'property.mjs')
    if($LASTEXITCODE -ne 0){throw 'DB-03 API regression failed'}
    $credentials|& node (Join-Path $root 'supabase/tests/db02/identity.mjs')
    if($LASTEXITCODE -ne 0){throw 'DB-02 regression failed'}
    Migrate
}
