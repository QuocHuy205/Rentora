param(
    [ValidateSet('Start','Prepare','Test','Regression','Catalog','Stop')][string] $Action='Test',
    [ValidateSet('a','b')][string] $Lane='a',
    [switch] $Upgrade,
    [switch] $SkipRegression,
    [switch] $Compatibility
)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$false
$root=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$cli=Join-Path $root '.rentora-local/cli/node_modules/.bin/supabase.cmd'
$project=if(!$Compatibility){"rentora-db09-$Lane"}elseif($Lane -eq 'a'){'rentora-db09-e'}else{'rentora-db09-d'}
$work=Join-Path $root ".rentora-local/database-validation/$project"
$dir=Join-Path $work 'supabase'
$configPath=Join-Path $dir 'config.jsonc'
$container="supabase_db_$project"
$port=if($Lane -eq 'a'){56831}else{56931}
if(Test-Path $configPath){
    if((Get-Content -Raw $configPath|ConvertFrom-Json).project_id -cne $project){throw 'Unexpected local project'}
}
if($Action -eq 'Start'){
    New-Item -ItemType Directory -Force $dir|Out-Null
    $config=Get-Content -Raw (Join-Path $root 'supabase/config.jsonc')|ConvertFrom-Json -AsHashtable
    $config.project_id=$project
    $config.api.port=$port
    $config.db.port=$port+1
    $config.db.shadow_port=$port-1
    $config.local_smtp.port=$port+3
    $config.realtime.enabled=$true
    $config.storage.enabled=$true
    $config.edge_runtime.enabled=$true
    $config.functions=@{'finalize-media'=@{verify_jwt=$false};'get-media-url'=@{verify_jwt=$false}}
    $config.auth.mfa=@{max_enrolled_factors=10;totp=@{enroll_enabled=$true;verify_enabled=$true}}
    $config|ConvertTo-Json -Depth 20|Set-Content $configPath -Encoding utf8NoBOM
    Copy-Item -LiteralPath (Join-Path $root 'supabase/functions') -Destination $dir -Recurse -Force
    & $cli start --workdir $work -x studio,postgres-meta,imgproxy,logflare,vector,supavisor --output json 1>$null 2>$null
    if($LASTEXITCODE -ne 0){throw 'Local startup failed'}
    Write-Output "PASS local project $project ready with Realtime/Storage/Edge"
}
if(!(Test-Path $configPath)){throw 'Start the isolated project first'}
function Sql([string]$Text,[string]$User='postgres'){
    $result=$Text|& docker exec -i $container psql -XAtq -v ON_ERROR_STOP=1 -U $User -d postgres
    if($LASTEXITCODE -ne 0){throw 'Local SQL step failed'}
    return ($result -join "`n")
}
function Migrate([switch]$Baseline,[switch]$ExpectNoop){
    $migrationDir=Join-Path $dir 'migrations'
    New-Item -ItemType Directory -Force $migrationDir|Out-Null
    $legacyMarker=Join-Path $work 'compatibility-baseline.txt'
    $files=Get-ChildItem (Join-Path $root 'supabase/migrations') -Filter '*.sql'
    if($Baseline -and $Compatibility){
        if(Test-Path $legacyMarker){
            if((Sql "select count(*) from supabase_migrations.schema_migrations where version<'20261219005900';") -ne '58'){
                throw 'Existing compatibility lane must have the complete DB-09 baseline'
            }
            return
        }
        foreach($file in ($files | Where-Object Name -lt '20261219005900')){
            $original=& git -C $root show "eb8b44e:supabase/migrations/$($file.Name)"
            if($LASTEXITCODE -ne 0){throw 'Cannot recover the original DB-09 migration from Git'}
            $original | Set-Content (Join-Path $migrationDir $file.Name) -Encoding utf8NoBOM
        }
        'eb8b44e'|Set-Content $legacyMarker -Encoding utf8NoBOM
    }elseif(Test-Path $legacyMarker){
        $files | Where-Object Name -ge '20261219005900' | Copy-Item -Destination $migrationDir
    }else{
        $files | Where-Object{!$Baseline -or $_.Name -lt '20261219005300'} | Copy-Item -Destination $migrationDir
    }
    $result=& $cli migration up --workdir $work --output-format json --log-level none
    if($LASTEXITCODE -ne 0){$result;throw 'Migration failed'}
    $data=($result -join "`n")|ConvertFrom-Json
    $applied=@($data.applied).Count
    if($ExpectNoop -and $applied -ne 0){throw 'Migrations changed after the tests. Prepare and run the tests again.'}
    Write-Output "PASS migration up: $applied applied"
}
if($Action -eq 'Stop'){
    & $cli stop --workdir $work --log-level none
    if($LASTEXITCODE -ne 0){throw 'Stop failed'}
}
if($Action -eq 'Catalog'){
    Sql (Get-Content -Raw (Join-Path $PSScriptRoot 'catalog.sql')) 'supabase_admin'
}
if($Action -eq 'Prepare'){
    $providerFingerprint=@'
select md5(string_agg(item,'' order by item)) from (
  select nspname||coalesce(nspacl::text,'') as item from pg_namespace where nspname in ('auth','storage','realtime')
  union all
  select p.oid::regprocedure::text||pg_get_functiondef(p.oid)||coalesce(p.proacl::text,'') from pg_proc p
    where p.oid in ('auth.uid()'::regprocedure,'auth.jwt()'::regprocedure,'realtime.send(jsonb,text,text,boolean)'::regprocedure)
) provider;
'@
    if($Compatibility){$providerBefore=Sql $providerFingerprint}
    if($Compatibility -and !$Upgrade){
        $parity=Sql "select (current_user='postgres' and not rolsuper and rolbypassrls and not has_schema_privilege(current_user,'auth','USAGE WITH GRANT OPTION') and not pg_has_role(current_user,'supabase_auth_admin','SET'))::int from pg_roles where rolname=current_user;"
        if($parity -ne '1'){throw 'Fresh local executor does not match the tested Hosted Auth privilege restrictions'}
        Write-Output 'PASS fresh postgres Auth privilege parity'
        $foundationUser=[guid]::NewGuid().ToString()
        Sql "insert into auth.users(id,email,email_confirmed_at) values('$foundationUser','db09-foundation-$foundationUser@example.test',statement_timestamp());"|Out-Null
        $foundationSnapshot="select md5(row(id,email,email_confirmed_at)::text) from auth.users where id='$foundationUser';"
        $foundationBefore=Sql $foundationSnapshot
    }
    if($Upgrade){
        Migrate -Baseline
        if($Compatibility){
            Sql 'grant usage on schema auth to rentora_identity_read,rentora_identity_command;grant execute on function auth.uid(),auth.jwt() to rentora_identity_read,rentora_identity_command;' 'supabase_admin'|Out-Null
        }
        $seed=[guid]::NewGuid().ToString()
        $property=[guid]::NewGuid().ToString()
        $membership=[guid]::NewGuid().ToString()
        $room=[guid]::NewGuid().ToString()
        $listing=[guid]::NewGuid().ToString()
        $applicant=[guid]::NewGuid().ToString()
        $tenancy=[guid]::NewGuid().ToString()
        $invoice=[guid]::NewGuid().ToString()
        $receipt=[guid]::NewGuid().ToString()
        $deposit=[guid]::NewGuid().ToString()
        $ticket=[guid]::NewGuid().ToString()
        Sql @"
begin;
insert into auth.users(id,email,email_confirmed_at) values('$seed','db09-upgrade-$seed@example.test',statement_timestamp()),
 ('$applicant','db09-upgrade-$applicant@example.test',statement_timestamp());
insert into private.areas(code,name) values('db09_upgrade','Synthetic upgrade area') on conflict do nothing;
insert into private.properties(id,area_code,name,address_exact,status,owner_membership_id,created_by)
select '$property','db09_upgrade','Synthetic baseline','Synthetic address','active','$membership',id from private.accounts where auth_user_id='$seed';
insert into private.property_memberships(id,property_id,account_id,role,status,can_manage_rooms,can_manage_listings,can_manage_finances,granted_by)
select '$membership','$property',id,'owner','active',true,true,true,id from private.accounts where auth_user_id='$seed';
insert into private.rooms(id,property_id,code,name,floor,room_type,capacity,area_m2,status,created_by)
select '$room','$property','UPGRADE','Synthetic room',1,'studio',2,20,'active',id from private.accounts where auth_user_id='$seed';
insert into private.listings(id,property_id,room_id,created_by,title,description,rent_vnd,deposit_vnd,status,published_at,expires_at,content_hash)
select '$listing','$property','$room',id,'Synthetic baseline listing','Synthetic text',1000000,0,'published',statement_timestamp(),statement_timestamp()+interval '1 day',extensions.digest('synthetic','sha256')
from private.accounts where auth_user_id='$seed';
insert into private.favorites(account_id,listing_id)
select id,'$listing' from private.accounts where auth_user_id='$seed';
insert into private.reports(property_id,listing_id,reporter_id,reason_code)
select '$property','$listing',id,'other' from private.accounts where auth_user_id='$seed';
$(Get-Content -Raw -Encoding UTF8 (Join-Path $root 'supabase/tests/db07/fixtures.sql'))
select pg_temp.db07_seed_active('$tenancy','$property','$room',h.id,a.id,'2023-01-01','2025-01-01','{"schema_version":1,"items":[]}')
from private.accounts h cross join private.accounts a where h.auth_user_id='$seed' and a.auth_user_id='$applicant';
insert into private.invoices(id,tenancy_id,room_id,agreement_version_id,period_start_on,period_end_on,due_on,total_vnd,source_snapshot,source_hash)
select '$invoice',id,room_id,current_agreement_version_id,'2023-02-01','2023-03-01','2023-03-05',3000000,'{"fixture":true}',extensions.digest('{"fixture":true}','sha256')
from private.tenancies where id='$tenancy';
insert into private.invoice_items(invoice_id,position,kind,label,pricing_mode,quantity,unit_price_vnd,amount_vnd)
values('$invoice',1,'rent','Synthetic rent','fixed',1,3000000,3000000);
update private.invoices set status='issued',issued_at=clock_timestamp(),version=2 where id='$invoice';
insert into private.payments(id,invoice_id,tenancy_id,client_receipt_id,recorded_by,amount_vnd,method,paid_at)
select '$receipt','$invoice','$tenancy',gen_random_uuid(),id,1000000,'cash',clock_timestamp() from private.accounts where auth_user_id='$seed';
insert into private.deposit_entries(id,tenancy_id,actor_account_id,kind,direction,amount_vnd,method)
select '$deposit','$tenancy',id,'receipt',1,1500000,'cash' from private.accounts where auth_user_id='$seed';
insert into private.billing_revisions values('$tenancy',3,2,1);
insert into private.maintenance_requests(id,tenancy_id,opened_by,title,description)
select '$ticket','$tenancy',id,'Synthetic upgrade ticket','Synthetic repair' from private.accounts where auth_user_id='$applicant';
insert into private.maintenance_timeline(ticket_id,tenancy_id,version,actor_account_id,side,kind,to_status)
select '$ticket','$tenancy',1,id,'tenant','transition','open' from private.accounts where auth_user_id='$applicant';
commit;
"@ | Out-Null
        $snapshot="select md5(row(t.id,v.terms_hash,i.id,i.status,i.source_hash,i.total_vnd,l.amount_vnd,p.id,p.amount_vnd,d.id,d.amount_vnd,b.money_revision,b.deposit_revision,m.id,m.status,mt.version,mt.to_status,a.auth_user_id,pr.version)::text) from private.tenancies t join private.accounts a on a.id=t.tenant_account_id join private.profiles pr on pr.account_id=a.id join private.agreement_versions v on v.id=t.current_agreement_version_id join private.invoices i on i.tenancy_id=t.id join private.invoice_items l on l.invoice_id=i.id join private.payments p on p.invoice_id=i.id join private.deposit_entries d on d.tenancy_id=t.id join private.billing_revisions b on b.tenancy_id=t.id join private.maintenance_requests m on m.tenancy_id=t.id join private.maintenance_timeline mt on mt.ticket_id=m.id where t.id='$tenancy';"
        $before=Sql $snapshot
    }
    Migrate
    if($Compatibility -and !$Upgrade){
        if(!$foundationBefore -or $foundationBefore -cne (Sql $foundationSnapshot) -or
            (Sql "select count(*) from private.accounts a join private.profiles p on p.account_id=a.id where a.auth_user_id='$foundationUser';") -ne '1'){
            throw 'Preexisting Auth identity or bootstrap was changed unexpectedly'
        }
        Sql "update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id='$foundationUser';delete from auth.users where id='$foundationUser';"|Out-Null
        Write-Output 'PASS preexisting Foundation Auth fixture preserved and bootstrapped'
    }
    if($Upgrade){
        if(!$before -or $before -cne (Sql $snapshot)){throw 'Existing baseline identity or business history changed during upgrade'}
        if($Compatibility){
            Sql 'revoke execute on function auth.uid(),auth.jwt() from rentora_identity_read,rentora_identity_command;revoke usage on schema auth from rentora_identity_read,rentora_identity_command;' 'supabase_admin'|Out-Null
        }
        Sql "update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id in ('$seed','$applicant');delete from auth.users where id in ('$seed','$applicant');" | Out-Null
        Write-Output 'PASS upgrade preserved Auth link, profile, terms, invoice lines, receipt, deposit, revisions and maintenance history'
    }
    if($Compatibility -and !$Upgrade){
        if($providerBefore -cne (Sql $providerFingerprint)){throw 'Provider schema ACL or helper definitions changed'}
        Write-Output 'PASS provider schema ACL and Auth/Realtime function fingerprints preserved'
    }
    Sql "alter role authenticator set pgrst.db_schemas='api';notify pgrst,'reload config';notify pgrst,'reload schema';"|Out-Null
    if((Sql "select count(*) from _realtime.tenants where external_id='realtime-dev';") -ne '1'){throw 'Unexpected local Realtime tenant'}
    Sql "update _realtime.tenants set private_only=true where external_id='realtime-dev';" 'supabase_admin'|Out-Null
}
if($Action -in @('Test','Regression')){
    $raw=& $cli status --workdir $work --output json 2>$null
    if($LASTEXITCODE -ne 0){throw 'Local status failed'}
    $settings=($raw -join "`n")|ConvertFrom-Json
    if($settings.API_URL -cne "http://127.0.0.1:$port"){throw 'Unexpected API endpoint'}
    $credentials=@{url=$settings.API_URL;publishableKey=$settings.PUBLISHABLE_KEY;serverKey=$settings.SECRET_KEY;container=$container}|ConvertTo-Json -Compress
    if($Action -eq 'Test'){
        Sql (Get-Content -Raw (Join-Path $PSScriptRoot 'security.sql')) 'supabase_admin'
        $credentials|& node (Join-Path $PSScriptRoot 'acceptance.mjs')
        if($LASTEXITCODE -ne 0){throw 'DB-09 API acceptance failed'}
    }
    if($Action -eq 'Regression' -or !$SkipRegression){
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db02/security.sql')) 'supabase_admin'
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db03/security.sql')) 'supabase_admin'
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db04/security.sql')) 'supabase_admin'
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db05/security.sql')) 'supabase_admin'
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db06/security.sql')) 'supabase_admin'
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db07/security.sql')) 'supabase_admin'
        Sql (Get-Content -Raw (Join-Path $root 'supabase/tests/db08/security.sql')) 'supabase_admin'
        foreach($suite in @('db02/identity.mjs','db03/property.mjs','db04/publication.mjs','db05/communication.mjs','db06/tenancy.mjs','db07/billing.mjs','db08/operations.mjs')){
            $credentials|& node (Join-Path $root "supabase/tests/$suite")
            if($LASTEXITCODE -ne 0){throw "Regression failed: $suite"}
        }
    }
    Migrate -ExpectNoop
}
