-- Read-only, no user rows or credentials. Also suitable for a Hosted --read-only query.
select current_setting('server_version') as server_version, current_user as creator;
select nspname, pg_get_userbyid(nspowner) as owner, nspacl::text as schema_acl
from pg_namespace where nspname in ('public','api','private','auth') order by 1;
select pg_get_userbyid(defaclrole) as creator, coalesce(n.nspname,'GLOBAL') as schema,
       defaclobjtype as kind, defaclacl::text as default_acl
from pg_default_acl d left join pg_namespace n on n.oid=d.defaclnamespace
where n.nspname in ('public','api','private') or defaclnamespace=0 order by 1,2,3;
select n.nspname as schema, c.relname as object, c.relkind as kind, c.relrowsecurity as rls,
       c.relacl::text as acl from pg_class c join pg_namespace n on n.oid=c.relnamespace
where n.nspname in ('public','api','private') and c.relkind in ('r','v','S') order by 1,2;
select n.nspname as schema, p.proname, pg_get_function_identity_arguments(p.oid) as signature,
       pg_get_userbyid(p.proowner) as owner, p.prosecdef as definer, p.proconfig, p.proacl::text as acl
from pg_proc p join pg_namespace n on n.oid=p.pronamespace
where n.nspname in ('public','api','private') order by 1,2;
select rolname, rolcanlogin, rolsuper, rolbypassrls, rolinherit from pg_roles
where rolname in ('anon','authenticated','authenticator','postgres') or rolname like 'rentora_%' order by 1;
select rolname, unnest(rolconfig) as setting from pg_roles
where rolname='authenticator' and exists (select 1 from unnest(rolconfig) s where s like 'pgrst.db_schemas=%');
select to_regclass('supabase_migrations.schema_migrations') is not null as has_migration_history;
