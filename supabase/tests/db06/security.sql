begin;
do $$
declare relation regclass; role_name text; routine record;
begin
  foreach relation in array array['private.external_contacts','private.tenancies','private.room_allocations','private.tenancy_settings',
    'private.tenancy_invitations','private.agreement_versions','private.agreement_acceptances','private.handover_events',
    'private.handover_confirmations','private.room_meters','private.meter_readings','private.tenancy_initial_readings']::regclass[] loop
    if not (select relrowsecurity from pg_class where oid=relation) then raise exception 'Missing RLS on %',relation; end if;
    foreach role_name in array array['anon','authenticated','service_role'] loop
      if has_table_privilege(role_name,relation,'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,TRIGGER,REFERENCES')
        or has_any_column_privilege(role_name,relation,'SELECT,INSERT,UPDATE,REFERENCES') then
        raise exception 'Unexpected direct grant on % for %',relation,role_name;
      end if;
    end loop;
  end loop;
  if exists(select 1 from pg_roles where rolname='rentora_tenancy' and (rolcanlogin or rolbypassrls or rolsuper))
     or pg_has_role('authenticated','rentora_tenancy','MEMBER') then raise exception 'Runtime role escalation'; end if;
  for routine in select p.oid,p.proname,p.prosecdef,p.proconfig from pg_proc p
    join pg_namespace n on n.oid=p.pronamespace where n.nspname='api' and p.proowner='rentora_tenancy'::regrole loop
    if not routine.prosecdef or not ('search_path=""'=any(routine.proconfig)) or has_function_privilege('anon',routine.oid,'EXECUTE') then
      raise exception 'Unsafe routine %',routine.proname;
    end if;
    if routine.proname in ('expire_tenancy_holds','set_tenancy_invite_digest','expire_renewal','expire_initial_agreement','expire_tenancy_invitation','claim_invitation_email','prepare_invitation_email','finish_invitation_email') then
      if has_function_privilege('authenticated',routine.oid,'EXECUTE') or not has_function_privilege('service_role',routine.oid,'EXECUTE') then
        raise exception 'Worker privilege %',routine.proname;
      end if;
    elsif not has_function_privilege('authenticated',routine.oid,'EXECUTE') then raise exception 'Missing explicit grant %',routine.proname; end if;
  end loop;
  if has_column_privilege('rentora_tenancy','auth.users','email','SELECT')
     or not has_column_privilege('rentora_identity_read','auth.users','email','SELECT')
     or has_function_privilege('authenticated','private.current_verified_email_matches(text)','EXECUTE') then raise exception 'Unsafe Auth email grant'; end if;
  if not exists(select 1 from pg_constraint where conrelid='private.room_allocations'::regclass and contype='x')
     or not exists(select 1 from pg_constraint where conname='current_agreement_scope' and convalidated)
     or not exists(select 1 from pg_indexes where schemaname='private' and indexname='tenancy_actual_occupancy')
     or exists(select 1 from pg_publication_tables where schemaname='private') then raise exception 'Missing invariant or private CDC'; end if;
end $$;
rollback;
select 'PASS DB-06 SQL grants, RLS, Auth helper, constraints and CDC boundaries';
