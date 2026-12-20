begin;
do $$
declare relation regclass; role_name text; routine record;
begin
  foreach relation in array array['private.notifications','private.device_installations','private.notification_outbox',
    'private.conversations','private.conversation_members','private.messages','private.viewing_appointments',
    'private.viewing_slots','private.rental_requests','private.communication_settings']::regclass[] loop
    if not (select relrowsecurity from pg_class where oid=relation) then raise exception 'RLS missing'; end if;
    foreach role_name in array array['anon','authenticated','service_role'] loop
      if has_table_privilege(role_name,relation,'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,TRIGGER,REFERENCES')
        or has_any_column_privilege(role_name,relation,'SELECT,INSERT,UPDATE,REFERENCES') then
        raise exception 'Unexpected direct grant on % for %',relation,role_name;
      end if;
    end loop;
  end loop;
  if exists(select 1 from pg_roles where rolname='rentora_communication' and (rolcanlogin or rolbypassrls or rolsuper))
     or pg_has_role('authenticated','rentora_communication','MEMBER') then raise exception 'Runtime role escalation'; end if;
  for routine in select p.oid,p.proname,p.prosecdef,p.proconfig,p.proowner from pg_proc p
    join pg_namespace n on n.oid=p.pronamespace where n.nspname='api' and p.proowner='rentora_communication'::regrole loop
    if not routine.prosecdef or not ('search_path=""'=any(routine.proconfig))
      or has_function_privilege('anon',routine.oid,'EXECUTE') then raise exception 'Unsafe function %',routine.proname; end if;
    if routine.proname in ('claim_notification_outbox','get_notification_delivery','finish_notification_outbox',
        'get_consented_push_delivery','invalidate_installation','expire_viewing','expire_rental_request','close_conversation') then
      if has_function_privilege('authenticated',routine.oid,'EXECUTE')
        or not has_function_privilege('service_role',routine.oid,'EXECUTE') then raise exception 'Worker grant %',routine.proname; end if;
    elsif not has_function_privilege('authenticated',routine.oid,'EXECUTE') then
      raise exception 'Missing explicit client grant %',routine.proname;
    end if;
  end loop;
  if not exists(select 1 from pg_constraint where conname='report_message_scope' and contype='f' and convalidated)
    or not exists(select 1 from pg_constraint where conrelid='private.viewing_slots'::regclass and contype='x')
    or exists(select 1 from pg_publication_tables where schemaname='private') then
    raise exception 'Missing scope/exclusion constraint or private CDC is exposed';
  end if;
  if not exists(select 1 from _realtime.tenants where external_id='realtime-dev' and private_only) then
    raise exception 'Local Realtime private-only configuration missing';
  end if;
end $$;
set local role authenticated;
do $$
begin
  begin
    insert into realtime.messages(topic,event,payload,private,extension)
      values('conversation:00000000-0000-0000-0000-000000000000','invalidate','{}',true,'broadcast');
    raise exception 'Client publish succeeded';
  exception when insufficient_privilege then null; end;
end $$;
reset role;
rollback;
select 'PASS DB-05 SQL grants, RLS, worker signatures, foreign keys and private Broadcast';
