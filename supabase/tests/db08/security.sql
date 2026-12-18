begin;
do $$
declare relation regclass; role_name text; routine record;
begin
  foreach relation in array array['private.allocation_adjustments','private.maintenance_requests','private.maintenance_timeline',
    'private.checkout_schedules','private.move_out_proposals','private.move_out_confirmations','private.tenancy_final_readings','private.settlements']::regclass[] loop
    if not (select relrowsecurity from pg_class where oid=relation) then raise exception 'Missing RLS on %',relation; end if;
    foreach role_name in array array['anon','authenticated','service_role'] loop
      if has_table_privilege(role_name,relation,'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,TRIGGER,REFERENCES')
        or has_any_column_privilege(role_name,relation,'SELECT,INSERT,UPDATE,REFERENCES') then
        raise exception 'Unexpected direct grant on % for %',relation,role_name;
      end if;
    end loop;
  end loop;
  for routine in select p.oid,p.proname,p.prosecdef,p.proconfig from pg_proc p
    join pg_namespace n on n.oid=p.pronamespace where n.nspname='api' and p.proname in
    ('open_maintenance','transition_maintenance','get_maintenance','list_maintenance','offer_renewal','expire_renewal',
      'schedule_checkout','withdraw_checkout','prepare_move_out','confirm_move_out','get_checkout','propose_settlement',
      'finalize_settlement','get_settlement','list_settlements','begin_operations_evidence','property_stats') loop
    if not routine.prosecdef or not ('search_path=""'=any(routine.proconfig))
       or has_function_privilege('anon',routine.oid,'EXECUTE') then raise exception 'Routine ACL: %',routine.proname; end if;
    if has_function_privilege('service_role',routine.oid,'EXECUTE') is distinct from (routine.proname='expire_renewal')
      or has_function_privilege('authenticated',routine.oid,'EXECUTE') is distinct from (routine.proname<>'expire_renewal') then
      raise exception 'Unexpected service/client route grant: %',routine.proname;
    end if;
  end loop;
  if pg_has_role('authenticated','rentora_tenancy','MEMBER') or pg_has_role('authenticated','rentora_finance','MEMBER') or
    not exists(select 1 from pg_constraint where conname='agreement_accepted_terms_exclude' and convalidated) or
    exists(select 1 from pg_publication_tables where schemaname='private') then raise exception 'Role or invariant boundary'; end if;
end $$;
rollback;
select 'PASS DB-08 SQL grants, RLS, renewal exclusion and immutable scope boundaries';
