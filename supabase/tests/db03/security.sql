begin;
set local role postgres;
\o /dev/null
create function pg_temp.assert_ok(v boolean,n text) returns void language plpgsql as $$
begin if v is distinct from true then raise exception 'FAIL %',n;end if;end $$;
select pg_temp.assert_ok((select count(*)=6 and bool_and(relrowsecurity) from pg_class c join pg_namespace n on n.oid=c.relnamespace
 where n.nspname='private' and c.relname in('areas','amenities','properties','property_memberships','rooms','property_transfers')),'RLS all DB-03 tables');
select pg_temp.assert_ok((select count(*)=2 and bool_and(not rolcanlogin and not rolsuper and not rolbypassrls and not rolinherit)
 from pg_roles where rolname in('rentora_property_read','rentora_property_command')),'restricted roles');
select pg_temp.assert_ok(not exists(select 1 from pg_auth_members m join pg_roles r on r.oid=m.roleid
 where r.rolname like 'rentora_property_%' and (m.member<>'postgres'::regrole or m.inherit_option or m.set_option)),'no runtime role delegation');
select pg_temp.assert_ok(not has_table_privilege('authenticated','private.properties','select,insert,update,delete,truncate')
 and not has_table_privilege('authenticated','private.property_memberships','select,insert,update,delete')
 and not has_table_privilege('anon','private.rooms','select'),'no direct resource grants');
select pg_temp.assert_ok(not has_column_privilege('rentora_property_read','private.profiles','phone_e164','select'),'roster helper cannot read private phone');
select pg_temp.assert_ok(not has_function_privilege('authenticated','private.dispatch_property_command(text,uuid,uuid,jsonb,bigint,uuid)','execute')
 and not has_function_privilege('anon','api.get_property(uuid)','execute'),'internal dispatcher and scoped reads restricted');
select pg_temp.assert_ok(has_function_privilege('rentora_property_read','private.current_account_id()','execute')
 and has_function_privilege('rentora_property_command','private.current_account_id()','execute'),'identity owner delegated actual helper execute');
select pg_temp.assert_ok((select bool_and(p.proconfig @> array['search_path=""'] and p.proowner<>c.relowner)
 from pg_proc p join pg_namespace n on n.oid=p.pronamespace cross join pg_class c
 where c.oid='private.properties'::regclass and n.nspname in('api','private') and p.prosecdef
 and p.proname in('is_property_member','property_command_scope','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property','get_property','list_properties','list_rooms','room_references','get_property_members','list_property_transfers')),'business definers fixed path and not table owner');
select pg_temp.assert_ok((select p.prosecdef and p.proowner='postgres'::regrole and p.proconfig @> array['search_path=""']
 from pg_proc p where p.oid='private.property_aal2()'::regprocedure),'AAL2 request adapter fixed path and postgres owner');
select pg_temp.assert_ok((select condeferrable and condeferred from pg_constraint where conrelid='private.properties'::regclass and conname='property_active_owner_fk'),'deferred owner FK');
select pg_temp.assert_ok(exists(select 1 from pg_constraint where conrelid='private.audit_events'::regclass and conname='audit_room_scope_fk'),'scoped room composite FK');
insert into private.areas(code,parent_code,name,is_active) values('db03_sql',null,'Synthetic',true),('db03_sql_hidden',null,'Hidden',false);
insert into private.amenities(code,label,is_active) values('db03_sql','Synthetic',true),('db03_sql_hidden','Hidden',false);
do $$ begin
 begin
  insert into private.areas(code,parent_code,name) values('db03_cycle_a',null,'A'),('db03_cycle_b','db03_cycle_a','B');
  update private.areas set parent_code='db03_cycle_b' where code='db03_cycle_a';
  set constraints private.areas_lineage immediate;
  raise exception 'area cycle allowed';
 exception when check_violation then null;end;
end $$;
set session authorization authenticator;
set local role anon;
do $$ begin
 if (select count(*) from api.areas where code in('db03_sql','db03_sql_hidden'))<>1 then raise exception 'inactive area leaked';end if;
 if (select count(*) from api.amenities where code in('db03_sql','db03_sql_hidden'))<>1 then raise exception 'inactive amenity leaked';end if;
 begin perform api.get_property(gen_random_uuid());raise exception 'anon scoped read';exception when insufficient_privilege then null;end;
 begin insert into private.areas(code,name) values('bad','Bad');raise exception 'catalog write';exception when insufficient_privilege then null;end;
end $$;
set local role authenticated;
do $$ begin
 begin perform * from private.properties;raise exception 'base table read';exception when insufficient_privilege then null;end;
 begin execute 'set local role rentora_property_command';raise exception 'role escalation';exception when insufficient_privilege then null;end;
 begin perform private.dispatch_property_command('create_property',null,null,'{}',0,gen_random_uuid());raise exception 'generic dispatch accessible';exception when insufficient_privilege then null;end;
end $$;
reset role;reset session authorization;
rollback;
\o
select 'PASS DB-03 catalog/RLS/grants/default boundaries, hierarchy and actual client-role assertions';
