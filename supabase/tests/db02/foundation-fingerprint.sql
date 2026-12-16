-- Hash only fixture definitions/ACL/policies, never fixture data or credentials.
with objects as (
    select 'relation:'||n.nspname||'.'||c.relname as key,
        jsonb_build_object('kind',c.relkind,'owner',c.relowner,'acl',c.relacl::text,'rls',c.relrowsecurity,
          'columns',(select jsonb_agg(jsonb_build_array(attname,atttypid,attnotnull,attacl::text) order by attnum)
                     from pg_attribute where attrelid=c.oid and attnum>0 and not attisdropped),
          'constraints',(select jsonb_agg(pg_get_constraintdef(oid) order by conname) from pg_constraint where conrelid=c.oid),
          'view',case when c.relkind='v' then pg_get_viewdef(c.oid) end) as value
    from pg_class c join pg_namespace n on n.oid=c.relnamespace
    where n.nspname in ('private','api') and c.relname like 'validation_%' and c.relkind in ('r','v')
    union all
    select 'function:'||p.oid::regprocedure::text,
        jsonb_build_object('definition',pg_get_functiondef(p.oid),'owner',p.proowner,'acl',p.proacl::text)
    from pg_proc p join pg_namespace n on n.oid=p.pronamespace
    where n.nspname in ('private','api') and p.proname like 'validation_%'
    union all
    select 'policy:'||polname,jsonb_build_object('table',polrelid,'roles',polroles,'using',pg_get_expr(polqual,polrelid),'check',pg_get_expr(polwithcheck,polrelid))
    from pg_policy where polname like 'validation_%'
)
select count(*)::text||':'||md5(string_agg(key||value::text,'' order by key)) from objects;
