-- Assertions run against a disposable local project. No reset and no committed test objects.
begin;
set local role postgres;
\o /dev/null
create function pg_temp.assert_ok(value boolean,label text) returns void language plpgsql as $$
begin if value is distinct from true then raise exception 'FAIL %',label; end if; end $$;
grant execute on function pg_temp.assert_ok(boolean,text) to anon,authenticated;
select pg_temp.assert_ok((select count(*)=6 and bool_and(relrowsecurity) from pg_class c join pg_namespace n on n.oid=c.relnamespace
    where n.nspname='private' and c.relname in ('accounts','profiles','system_role_assignments','operation_keys','audit_events','identity_outbox')), 'all identity tables use RLS');
select pg_temp.assert_ok((select count(*)=3 and bool_and(not rolcanlogin and not rolsuper and not rolbypassrls and not rolinherit)
    from pg_roles where rolname in ('rentora_identity_read','rentora_identity_command','rentora_identity_bootstrap')), 'least privilege function roles');
select pg_temp.assert_ok(not exists(select 1 from pg_auth_members m join pg_roles r on r.oid=m.roleid
    where r.rolname like 'rentora_identity_%' and (m.member<>'postgres'::regrole or m.inherit_option or m.set_option)),
    'no client membership or runtime delegation; creator admin-only membership is allowed');
select pg_temp.assert_ok((select bool_and(p.proconfig @> array['search_path=""']) from pg_proc p join pg_namespace n on n.oid=p.pronamespace
    where n.nspname in ('private','api') and (p.proname in ('self_account_id','current_account_id','bootstrap_auth_identity','upsert_profile','request_account_deletion'))), 'fixed definer search path');
select pg_temp.assert_ok(not exists(select 1 from pg_proc p join pg_class c on c.relname in ('accounts','profiles') join pg_namespace n on n.oid=p.pronamespace
    where n.nspname in ('api','private') and p.proname in ('self_account_id','upsert_profile','request_account_deletion') and p.proowner=c.relowner), 'definers do not own identity tables');
select pg_temp.assert_ok(has_function_privilege('authenticated','api.upsert_profile(text,text,bigint,uuid)','execute')
    and has_function_privilege('authenticated','api.request_account_deletion(boolean,bigint,uuid)','execute')
    and not has_function_privilege('anon','api.upsert_profile(text,text,bigint,uuid)','execute')
    and not has_function_privilege('authenticated','private.bootstrap_auth_identity()','execute'), 'explicit RPC and service execution grants');
select pg_temp.assert_ok(not has_column_privilege('authenticated','private.accounts','auth_user_id','select')
    and not has_table_privilege('authenticated','private.profiles','update')
    and not has_table_privilege('authenticated','private.accounts','truncate')
    and not has_table_privilege('authenticated','private.system_role_assignments','select'), 'no identity, role, or write grants');
select pg_temp.assert_ok(not has_table_privilege('authenticated','auth.users','select')
    and not has_column_privilege('authenticated','auth.users','email','select')
    and not has_column_privilege('anon','auth.users','email','select')
    and not has_table_privilege('anon','auth.sessions','select')
    and not has_schema_privilege('rentora_identity_read','auth','usage')
    and not has_schema_privilege('rentora_identity_command','auth','usage')
    and not has_any_column_privilege('rentora_identity_read','auth.users','select')
    and not has_any_column_privilege('rentora_identity_read','auth.sessions','select'), 'provider reads use private adapters with no direct grants');
select pg_temp.assert_ok(not has_schema_privilege('anon','public','create') and not has_schema_privilege('authenticated','api','create')
    and not has_schema_privilege('authenticated','private','create'), 'no client DDL');
create table public.db02_default_probe(id bigint);
create sequence public.db02_default_sequence;
create function public.db02_default_function() returns integer language sql as 'select 1';
select pg_temp.assert_ok(not has_table_privilege('anon','public.db02_default_probe','select,insert,update,delete,truncate,references,trigger,maintain')
    and not has_table_privilege('authenticated','public.db02_default_probe','select,insert,update,delete,truncate,references,trigger,maintain')
    and not has_sequence_privilege('anon','public.db02_default_sequence','select,update,usage')
    and not has_sequence_privilege('authenticated','public.db02_default_sequence','select,update,usage')
    and not has_function_privilege('anon','public.db02_default_function()','execute')
    and not has_function_privilege('authenticated','public.db02_default_function()','execute'), 'creator defaults closed on new public objects');
set session authorization authenticator;
set local role anon;
do $$ begin
    begin perform * from api.me; raise exception 'anonymous read allowed'; exception when insufficient_privilege then null; end;
    begin perform api.upsert_profile('Denied',null,1,gen_random_uuid()); raise exception 'anonymous RPC allowed'; exception when insufficient_privilege then null; end;
    begin execute 'set local role rentora_identity_command'; raise exception 'role escalation allowed'; exception when insufficient_privilege then null; end;
end $$;
set local role authenticated;
do $$ begin
    if exists(select 1 from api.me) then raise exception 'missing JWT sees identity'; end if;
    begin perform auth_user_id from private.accounts; raise exception 'Auth ID exposed'; exception when insufficient_privilege then null; end;
    begin insert into private.system_role_assignments(account_id,role) values(gen_random_uuid(),'moderator'); raise exception 'role escalation allowed'; exception when insufficient_privilege then null; end;
    begin update private.profiles set display_name='Spoof'; raise exception 'direct profile update allowed'; exception when insufficient_privilege then null; end;
    begin execute 'set local role rentora_identity_read'; raise exception 'helper role escalation allowed'; exception when insufficient_privilege then null; end;
    begin perform private.auth_verified_subject(null); raise exception 'private Auth adapter directly callable'; exception when insufficient_privilege then null; end;
    begin perform private.auth_request_uid(); raise exception 'private Auth adapter directly callable'; exception when insufficient_privilege then null; end;
    begin perform private.auth_recent_proof(); raise exception 'private Auth adapter directly callable'; exception when insufficient_privilege then null; end;
end $$;
reset role;
reset session authorization;
rollback;
\o
select 'PASS DB-02 catalog, creator defaults, anon/authenticated grants, RLS without JWT and role escalation assertions' as result;
