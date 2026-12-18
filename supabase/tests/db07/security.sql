begin;
do $$
declare relation regclass; role_name text; routine record;
begin
  foreach relation in array array['private.billing_revisions','private.invoices','private.invoice_items','private.invoice_reading_sources',
    'private.payment_claims','private.payments','private.payment_reversals','private.deposit_entries','private.meter_replacements']::regclass[] loop
    if not (select relrowsecurity from pg_class where oid=relation) then raise exception 'Missing RLS on %',relation; end if;
    foreach role_name in array array['anon','authenticated','service_role'] loop
      if has_table_privilege(role_name,relation,'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,TRIGGER,REFERENCES')
        or has_any_column_privilege(role_name,relation,'SELECT,INSERT,UPDATE,REFERENCES') then
        raise exception 'Unexpected direct grant on % for %',relation,role_name;
      end if;
    end loop;
  end loop;
  if exists(select 1 from pg_roles where rolname='rentora_finance' and (rolcanlogin or rolbypassrls or rolsuper))
    or pg_has_role('authenticated','rentora_finance','MEMBER') then raise exception 'Finance runtime role warning'; end if;
  for routine in select p.oid,p.proname,p.prosecdef,p.proconfig from pg_proc p
    join pg_namespace n on n.oid=p.pronamespace where n.nspname='api' and p.proowner='rentora_finance'::regrole loop
    if not routine.prosecdef or not ('search_path=""'=any(routine.proconfig))
      or has_function_privilege('anon',routine.oid,'EXECUTE') or has_function_privilege('service_role',routine.oid,'EXECUTE')
      or not has_function_privilege('authenticated',routine.oid,'EXECUTE') then raise exception 'Routine ACL: %',routine.proname; end if;
  end loop;
  if not exists(select 1 from pg_constraint where conrelid='private.invoices'::regclass and contype='x')
     or not exists(select 1 from pg_constraint where conname='payment_claim_proof_scope' and convalidated)
     or exists(select 1 from pg_publication_tables where schemaname='private') then raise exception 'Constraint or CDC boundary'; end if;
end $$;
set local role authenticated;
do $$
begin
  begin perform count(*) from private.payments; raise exception 'Client read unexpectedly allowed';
  exception when insufficient_privilege then null; end;
end $$;
reset role;
rollback;
select 'PASS DB-07 SQL grants, RLS, proof integrity, exclusion and CDC boundaries';
