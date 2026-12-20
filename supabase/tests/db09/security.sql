begin;
do $$
declare routine record; relation record; role_name name; column_name name;
begin
  foreach role_name in array array['anon','authenticated','service_role']::name[] loop
    if has_schema_privilege(role_name,'private','CREATE')
       or (role_name<>'authenticated' and has_schema_privilege(role_name,'private','USAGE')) then
      raise exception 'Unexpected private schema privilege for %',role_name;
    end if;
    if exists(select 1 from pg_roles where rolname like 'rentora\_%' escape '\' and pg_has_role(role_name,oid,'MEMBER')) then
      raise exception 'Unexpected runtime role membership for %',role_name;
    end if;
  end loop;
  if exists(select 1 from pg_roles where rolname like 'rentora\_%' escape '\'
    and (rolsuper or rolbypassrls or rolcanlogin or rolcreaterole or rolreplication)) then raise exception 'Unsafe owner role'; end if;
  if not exists(select 1 from pg_db_role_setting settings join pg_roles r on r.oid=settings.setrole
    where r.rolname='authenticator' and 'pgrst.db_schemas=api'=any(settings.setconfig)) then raise exception 'Unexpected exposed schemas'; end if;
  if exists(select 1 from pg_publication_tables where schemaname='private') then raise exception 'Business CDC exposed'; end if;
  for relation in select c.oid,c.relname,c.relrowsecurity from pg_class c join pg_namespace n on n.oid=c.relnamespace
    where n.nspname='private' and c.relkind in ('r','p') loop
    if not relation.relrowsecurity then raise exception 'Missing RLS on %',relation.relname; end if;
    foreach role_name in array array['anon','authenticated','service_role']::name[] loop
      if has_table_privilege(role_name,relation.oid,'INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')
        or has_any_column_privilege(role_name,relation.oid,'INSERT,UPDATE,REFERENCES') then
        raise exception 'Direct grant for % on %',role_name,relation.relname;
      end if;
      for column_name in select attname from pg_attribute where attrelid=relation.oid and attnum>0 and not attisdropped loop
        if has_column_privilege(role_name,relation.oid,column_name,'SELECT') and not (
          (role_name in ('anon','authenticated') and
            (relation.relname in ('areas','amenities') or (relation.relname='listings' and column_name='id')))
          or (role_name='authenticated' and (
            (relation.relname='accounts' and column_name in ('id','status','deletion_request_id','created_at','updated_at','version'))
            or relation.relname='profiles'
            or (relation.relname='favorites' and column_name in ('account_id','listing_id','created_at'))))) then
          raise exception 'Unexpected private SELECT grant for % on %.%',role_name,relation.relname,column_name;
        end if;
      end loop;
    end loop;
  end loop;
  for routine in select p.*,r.rolname from pg_proc p join pg_namespace n on n.oid=p.pronamespace
    join pg_roles r on r.oid=p.proowner where n.nspname='api' loop
    if not routine.prosecdef or not coalesce('search_path=""'=any(routine.proconfig),false)
      or routine.rolname not like 'rentora\_%' escape '\'
      or exists(select 1 from aclexplode(coalesce(routine.proacl,acldefault('f',routine.proowner)))
        where grantee=0 and privilege_type='EXECUTE') then raise exception 'Unsafe signature %',routine.oid::regprocedure; end if;
    if has_function_privilege('service_role',routine.oid,'EXECUTE') and
      (has_function_privilege('anon',routine.oid,'EXECUTE') or has_function_privilege('authenticated',routine.oid,'EXECUTE')) then
      raise exception 'Mixed service/client privileges %',routine.oid::regprocedure;
    end if;
  end loop;
  if exists(select 1 from pg_constraint c join pg_namespace n on n.oid=c.connamespace
    where n.nspname='private' and c.contype in ('f','x') and not c.convalidated) then raise exception 'Unvalidated scope constraint'; end if;
end $$;
rollback;
select 'PASS DB-09 final owner, scope, grants/RLS, EXECUTE and private CDC inventory';
