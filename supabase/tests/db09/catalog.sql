select format('%I.%I(%s)',n.nspname,p.proname,pg_get_function_identity_arguments(p.oid)) as signature,
  r.rolname as owner,
  case when has_function_privilege('anon',p.oid,'EXECUTE') then 'yes' else '-' end as anon,
  case when has_function_privilege('authenticated',p.oid,'EXECUTE') then 'yes' else '-' end as authenticated,
  case when has_function_privilege('service_role',p.oid,'EXECUTE') then 'yes' else '-' end as service
from pg_proc p join pg_namespace n on n.oid=p.pronamespace join pg_roles r on r.oid=p.proowner
where n.nspname='api'
union all
select format('%I.%I [%s]',n.nspname,c.relname,c.relkind),r.rolname,
  case when has_table_privilege('anon',c.oid,'SELECT') then 'yes' else '-' end,
  case when has_table_privilege('authenticated',c.oid,'SELECT') then 'yes' else '-' end,
  case when has_table_privilege('service_role',c.oid,'SELECT') then 'yes' else '-' end
from pg_class c join pg_namespace n on n.oid=c.relnamespace join pg_roles r on r.oid=c.relowner
where n.nspname='api' and c.relkind in ('v','m','r','p')
order by 1;
