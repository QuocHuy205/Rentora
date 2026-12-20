begin;
set local role postgres;
\o /dev/null
create function pg_temp.assert_ok(p_ok boolean,p_label text) returns void language plpgsql as $$
begin if p_ok is distinct from true then raise exception 'FAIL %',p_label; end if; end $$;
select pg_temp.assert_ok((select count(*)=11 and bool_and(c.relrowsecurity) from pg_class c join pg_namespace n on n.oid=c.relnamespace
  where n.nspname='private' and c.relname in('listings','listing_fees','listing_amenities','listing_photos','media_assets','favorites','reports','verification_cases','moderation_decisions','moderation_scopes','market_cursor_key')),'RLS all DB-04 tables');
select pg_temp.assert_ok((select not rolcanlogin and not rolbypassrls and not rolinherit and not rolsuper from pg_roles where rolname='rentora_publication'),'privilege role');
select pg_temp.assert_ok(not exists(select 1 from pg_auth_members where roleid='rentora_publication'::regrole and (member<>'postgres'::regrole or set_option or inherit_option)),'no runtime membership');
select pg_temp.assert_ok(not has_table_privilege('authenticated','private.media_assets','select,insert,update,delete')
 and not has_table_privilege('authenticated','private.reports','select,insert,update,delete')
 and not has_table_privilege('anon','private.listings','select')
 and has_column_privilege('anon','private.listings','id','select')
 and not has_column_privilege('anon','private.listings','property_id','select'),'minimum column grants');
select pg_temp.assert_ok(not has_function_privilege('authenticated',coalesce(to_regprocedure('api.complete_media(uuid,uuid,text,integer,text,boolean,uuid)'),to_regprocedure('api.complete_media(uuid,uuid,text,integer,text,boolean)')),'execute')
 and not has_function_privilege('anon','api.media_storage_target(uuid)','execute')
 and not has_function_privilege('authenticated','api.reserve_media_signature(uuid)','execute')
 and not has_column_privilege('rentora_publication','private.media_assets','uploader_account_id','update')
 and not has_column_privilege('rentora_publication','private.listings','room_id','update')
 and not has_function_privilege('authenticated','private.listing_payload(uuid)','execute')
 and has_function_privilege('service_role',coalesce(to_regprocedure('api.complete_media(uuid,uuid,text,integer,text,boolean,uuid)'),to_regprocedure('api.complete_media(uuid,uuid,text,integer,text,boolean)')),'execute'),'service-only media and no internal projection grant');
select pg_temp.assert_ok((select count(*)=3 and bool_and(not public and file_size_limit=5242880) from storage.buckets
  where id in('listing-media','moderation-media','profile-media')),'private size-bound buckets');
select pg_temp.assert_ok(not exists(select 1 from pg_proc p join pg_namespace n on n.oid=p.pronamespace
  where p.proowner='rentora_publication'::regrole and p.prosecdef and (not (p.proconfig @> array['search_path=""']) or n.nspname not in('api','private'))),'fixed definer search path');
select pg_temp.assert_ok(not exists(select 1 from pg_class where relnamespace='private'::regnamespace and relowner='rentora_publication'::regrole),'definer role owns no tables');
set session authorization authenticator;
set local role anon;
do $$ begin
  perform id from api.listing_detail;
  begin perform api.moderation_queue(); raise exception 'anon queue access'; exception when insufficient_privilege then null; end;
end $$;
set local role authenticated;
do $$ begin
  begin perform api.media_storage_target(gen_random_uuid()); raise exception 'privileged media lookup'; exception when insufficient_privilege then null; end;
  begin execute 'set local role rentora_publication'; raise exception 'role escalation'; exception when insufficient_privilege then null; end;
end $$;
reset role;reset session authorization;
rollback;
\o
select 'PASS DB-04 catalog, client roles, private Storage and least privilege';
