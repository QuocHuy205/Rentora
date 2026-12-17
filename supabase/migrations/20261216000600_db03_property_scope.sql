begin;
create role rentora_property_read nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
create role rentora_property_command nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant rentora_property_read,rentora_property_command,rentora_identity_read to current_user with set true,inherit false;
grant usage,create on schema private,api to rentora_property_read,rentora_property_command;
grant create on schema private to rentora_identity_read;
grant usage on schema extensions to rentora_property_command;
grant execute on function extensions.digest(text,text) to rentora_property_command;
grant execute on function private.current_account_id() to rentora_property_read,rentora_property_command;

create table private.areas (
 code text primary key check(length(code) between 1 and 64 and code=btrim(code)),
 parent_code text references private.areas(code) on delete restrict,
 name text not null check(length(btrim(name)) between 1 and 150),
 is_active boolean not null default true,sort_key text not null default '',check(parent_code<>code)
);
create function private.check_area_lineage() returns trigger language plpgsql set search_path='' as $$
begin
 if exists(with recursive path as (
   select code,parent_code,array[code] as seen,false as cycle from private.areas where code=new.code
   union all select a.code,a.parent_code,p.seen||a.code,a.code=any(p.seen)
   from path p join private.areas a on a.code=p.parent_code where not p.cycle
 ) select 1 from path where cycle) then raise exception using errcode='23514',message='AREA_CYCLE'; end if;
 return null;
end $$;
revoke all on function private.check_area_lineage() from public,anon,authenticated;
create constraint trigger areas_lineage after insert or update on private.areas deferrable initially deferred for each row execute function private.check_area_lineage();
create table private.amenities (
 code text primary key check(code ~ '^[a-z][a-z0-9_]{0,63}$'),
 label text not null check(length(btrim(label)) between 1 and 100),is_active boolean not null default true
);
create table private.properties (
 id uuid primary key default gen_random_uuid(),
 area_code text not null references private.areas(code) on delete restrict,
 name text not null check(length(btrim(name)) between 1 and 150),
 address_exact text not null check(length(btrim(address_exact)) between 1 and 500),
 status text not null check(status in ('draft','active','archived')),
 owner_membership_id uuid not null,owner_guard boolean not null default true check(owner_guard),
 created_by uuid not null references private.accounts(id) on delete restrict,
 created_at timestamptz not null default statement_timestamp(),updated_at timestamptz not null default statement_timestamp(),
 version bigint not null default 1 check(version>0)
);
create table private.property_memberships (
 id uuid primary key default gen_random_uuid(),property_id uuid not null references private.properties(id) on delete restrict,
 account_id uuid not null references private.accounts(id) on delete restrict,
 role text not null check(role in ('owner','manager')),status text not null check(status in ('active','revoked')),
 can_manage_rooms boolean not null default false,can_manage_listings boolean not null default false,can_manage_finances boolean not null default false,
 granted_by uuid not null references private.accounts(id) on delete restrict,
 granted_at timestamptz not null default statement_timestamp(),revoked_at timestamptz,
 is_active_owner boolean generated always as (role='owner' and status='active') stored,
 unique(property_id,id),unique(property_id,id,is_active_owner),
 check((status='revoked')=(revoked_at is not null)),check(revoked_at>=granted_at),
 check(not(role='owner' and status='active') or (can_manage_rooms and can_manage_listings and can_manage_finances))
);
create unique index membership_current_unique on private.property_memberships(property_id,account_id) where status='active';
create unique index membership_owner_unique on private.property_memberships(property_id) where is_active_owner;
create index membership_account_scope on private.property_memberships(account_id,property_id) where status='active';
alter table private.properties add constraint property_active_owner_fk foreign key(id,owner_membership_id,owner_guard)
 references private.property_memberships(property_id,id,is_active_owner) deferrable initially deferred;
create table private.rooms (
 id uuid primary key default gen_random_uuid(),property_id uuid not null references private.properties(id) on delete restrict,
 code text not null check(length(btrim(code)) between 1 and 40),code_normalized text generated always as(lower(btrim(code))) stored,
 name text not null check(length(btrim(name)) between 1 and 150),floor smallint not null default 0 check(floor>=0),
 room_type text not null check(room_type in ('room','studio','apartment')),
 capacity smallint not null check(capacity between 1 and 100),area_m2 numeric(7,2) not null check(area_m2>0),
 status text not null check(status in ('draft','active','out_of_service','archived')),
 out_of_service_reason text,out_of_service_on date,
 created_by uuid not null references private.accounts(id) on delete restrict,
 created_at timestamptz not null default statement_timestamp(),updated_at timestamptz not null default statement_timestamp(),
 version bigint not null default 1 check(version>0),unique(property_id,id),unique(property_id,code_normalized),
 check(status<>'out_of_service' or (out_of_service_reason is not null and length(btrim(out_of_service_reason))>0 and out_of_service_on is not null))
);
create table private.property_transfers (
 id uuid primary key default gen_random_uuid(),property_id uuid not null references private.properties(id) on delete restrict,
 from_membership_id uuid not null,from_account_id uuid not null references private.accounts(id) on delete restrict,
 to_account_id uuid not null references private.accounts(id) on delete restrict,
 previous_owner_mode text not null check(previous_owner_mode in ('revoke','manager')),
 previous_rooms boolean not null,previous_listings boolean not null,previous_finances boolean not null,
 status text not null check(status in ('pending','accepted','canceled')),property_version bigint not null,
 created_at timestamptz not null default statement_timestamp(),resolved_at timestamptz,
 foreign key(property_id,from_membership_id) references private.property_memberships(property_id,id) on delete restrict,
 check(from_account_id<>to_account_id),check((status='pending')=(resolved_at is null)),
 check(previous_owner_mode='manager' or not(previous_rooms or previous_listings or previous_finances))
);
create unique index transfer_pending_unique on private.property_transfers(property_id) where status='pending';
create index transfer_recipient on private.property_transfers(to_account_id,property_id);

alter table private.operation_keys drop constraint operation_keys_operation_check;
alter table private.operation_keys add constraint operation_keys_operation_check check(operation in
 ('upsert_profile','request_account_deletion','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property'));
alter table private.audit_events drop constraint audit_events_action_check;
alter table private.audit_events add constraint audit_events_action_check check(action in
 ('account_created','profile_updated','account_deletion_requested','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property'));
alter table private.audit_events add column property_id uuid references private.properties(id) on delete restrict,
 add column resource_kind text check(resource_kind in ('property','room','membership','transfer')),
 add column resource_id uuid,add column room_id uuid;
alter table private.audit_events add constraint audit_room_scope_fk foreign key(property_id,room_id) references private.rooms(property_id,id) on delete restrict;
alter table private.audit_events add constraint audit_property_resource_check check
 ((property_id is null and resource_kind is null and resource_id is null and room_id is null)
 or (property_id is not null and resource_kind is not null and resource_id is not null));
create index audit_property_time on private.audit_events(property_id,created_at,id) where property_id is not null;

alter table private.areas enable row level security;
alter table private.amenities enable row level security;
alter table private.properties enable row level security;
alter table private.property_memberships enable row level security;
alter table private.rooms enable row level security;
alter table private.property_transfers enable row level security;
revoke all on private.areas,private.amenities,private.properties,private.property_memberships,private.rooms,private.property_transfers from public,anon,authenticated;
grant select on private.areas,private.amenities,private.properties,private.property_memberships,private.rooms,private.property_transfers to rentora_property_read;
create policy area_reader on private.areas for select to rentora_property_read using(true);
create policy amenity_reader on private.amenities for select to rentora_property_read using(true);
create policy property_reader on private.properties for select to rentora_property_read using(true);
create policy membership_reader on private.property_memberships for select to rentora_property_read using(true);
create policy room_reader on private.rooms for select to rentora_property_read using(true);
create policy transfer_reader on private.property_transfers for select to rentora_property_read using(true);
grant select(id,status) on private.accounts to rentora_property_command;
create policy property_command_account_read on private.accounts for select to rentora_property_command using(status='active');
grant select(account_id,display_name) on private.profiles to rentora_property_read;
create function private.is_property_member(p_property_id uuid,p_capability text) returns boolean
language sql stable security definer set search_path='' as $$
 select exists(select 1 from private.property_memberships m where m.property_id=p_property_id
 and m.account_id=private.current_account_id() and m.status='active' and case p_capability
 when 'summary' then true when 'owner' then m.role='owner' when 'members' then m.role='owner'
 when 'property' then m.role='owner' when 'rooms' then m.can_manage_rooms
 when 'listings' then m.can_manage_listings when 'finance' then m.can_manage_finances else false end)
$$;
create function private.property_command_scope(p_property_id uuid) returns boolean
language sql stable security definer set search_path='' as $$
 select private.is_property_member(p_property_id,'summary')
 or exists(select 1 from private.property_transfers t where t.property_id=p_property_id and private.current_account_id() in(t.from_account_id,t.to_account_id))
 or exists(select 1 from private.properties p where p.id=p_property_id and p.created_by=private.current_account_id()
   and not exists(select 1 from private.property_memberships m where m.property_id=p.id and m.is_active_owner))
$$;
create function private.property_aal2() returns boolean language sql stable security definer set search_path='' as $$
 select coalesce(auth.jwt()->>'aal'='aal2',false)
$$;
revoke all on function private.is_property_member(uuid,text),private.property_command_scope(uuid),private.property_aal2() from public,anon,authenticated;
grant execute on function private.is_property_member(uuid,text),private.property_command_scope(uuid) to rentora_property_command,rentora_property_read;
grant execute on function private.property_aal2() to rentora_property_command;
create policy property_reader_profile on private.profiles for select to rentora_property_read using(
 exists(select 1 from private.property_memberships m where m.account_id=profiles.account_id and private.is_property_member(m.property_id,'members'))
);
grant select on private.areas,private.amenities to anon,authenticated,rentora_property_command;
create policy area_public on private.areas for select to anon,authenticated using(is_active);
create policy amenity_public on private.amenities for select to anon,authenticated using(is_active);
create policy area_command on private.areas for select to rentora_property_command using(is_active);
create policy amenity_command on private.amenities for select to rentora_property_command using(is_active);
create view api.areas with(security_invoker=true) as select code,parent_code,name,sort_key from private.areas where is_active;
create view api.amenities with(security_invoker=true) as select code,label from private.amenities where is_active;
revoke all on api.areas,api.amenities from public,anon,authenticated;
grant select on api.areas,api.amenities to anon,authenticated;

grant select,insert on private.properties,private.rooms,private.property_memberships,private.property_transfers to rentora_property_command;
grant update(name,area_code,address_exact,status,owner_membership_id,updated_at,version) on private.properties to rentora_property_command;
grant update(code,name,floor,room_type,capacity,area_m2,status,out_of_service_reason,out_of_service_on,updated_at,version) on private.rooms to rentora_property_command;
grant update(status,revoked_at) on private.property_memberships to rentora_property_command;
grant update(status,resolved_at) on private.property_transfers to rentora_property_command;
create policy property_command_select on private.properties for select to rentora_property_command using(private.property_command_scope(id));
create policy property_command_insert on private.properties for insert to rentora_property_command with check(created_by=private.current_account_id());
create policy property_command_update on private.properties for update to rentora_property_command using(private.property_command_scope(id)) with check(private.property_command_scope(id));
create policy room_command_select on private.rooms for select to rentora_property_command using(private.property_command_scope(property_id));
create policy room_command_insert on private.rooms for insert to rentora_property_command with check(private.property_command_scope(property_id) and created_by=private.current_account_id());
create policy room_command_update on private.rooms for update to rentora_property_command using(private.property_command_scope(property_id)) with check(private.property_command_scope(property_id));
create policy member_command_select on private.property_memberships for select to rentora_property_command using(private.property_command_scope(property_id));
create policy member_command_insert on private.property_memberships for insert to rentora_property_command with check(private.property_command_scope(property_id) and granted_by=private.current_account_id());
create policy member_command_update on private.property_memberships for update to rentora_property_command using(private.property_command_scope(property_id)) with check(private.property_command_scope(property_id));
create policy transfer_command_select on private.property_transfers for select to rentora_property_command using(private.property_command_scope(property_id));
create policy transfer_command_insert on private.property_transfers for insert to rentora_property_command with check(private.is_property_member(property_id,'owner') and from_account_id=private.current_account_id());
create policy transfer_command_update on private.property_transfers for update to rentora_property_command using(private.property_command_scope(property_id)) with check(private.property_command_scope(property_id));
grant select,insert on private.operation_keys to rentora_property_command;
create policy property_operation_read on private.operation_keys for select to rentora_property_command using(actor_account_id=private.current_account_id());
create policy property_operation_insert on private.operation_keys for insert to rentora_property_command with check(actor_account_id=private.current_account_id());
grant insert on private.audit_events to rentora_property_command;
create policy property_audit_insert on private.audit_events for insert to rentora_property_command with check(
 actor_account_id=private.current_account_id() and target_account_id=actor_account_id and property_id is not null
 and (private.is_property_member(property_id,'summary') or (action='transfer_property' and resource_kind='transfer'
 and exists(select 1 from private.property_transfers t where t.id=audit_events.resource_id and t.property_id=audit_events.property_id
 and t.to_account_id=private.current_account_id() and t.status='canceled')))
 and action in ('create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property'));

create function api.list_properties(p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_items jsonb;
begin
 if private.current_account_id() is null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
 if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
 select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into v_items from (
 select p.id,p.name,p.area_code,p.status,p.version,m.role,m.can_manage_rooms,m.can_manage_listings,m.can_manage_finances
 from private.properties p join private.property_memberships m on m.property_id=p.id
 where m.account_id=private.current_account_id() and m.status='active' and (p_after is null or p.id>p_after)
 order by p.id limit p_limit) x;
 return jsonb_build_object('items',v_items,'next_cursor',case when jsonb_array_length(v_items)=p_limit then v_items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
create function api.get_property(p_property_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare v jsonb;
begin
 if not private.is_property_member(p_property_id,'summary') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 select jsonb_build_object('id',id,'name',name,'area_code',area_code,'status',status,'version',version) into v from private.properties where id=p_property_id;
 if private.is_property_member(p_property_id,'rooms') then
   v:=v||(select jsonb_build_object('address_exact',address_exact) from private.properties where id=p_property_id);
 end if;
 return v;
end $$;
create function api.list_rooms(p_property_id uuid,p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_items jsonb;
begin
 if not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
 select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into v_items from (
 select id,property_id,code,name,floor,room_type,capacity,area_m2,status,out_of_service_reason,out_of_service_on,version
 from private.rooms where property_id=p_property_id and (p_after is null or id>p_after) order by id limit p_limit) x;
 return jsonb_build_object('items',v_items,'next_cursor',case when jsonb_array_length(v_items)=p_limit then v_items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
create function api.room_references(p_property_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
begin
 if not(private.is_property_member(p_property_id,'rooms') or private.is_property_member(p_property_id,'listings')) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 return (select coalesce(jsonb_agg(jsonb_build_object('id',id,'code',code,'name',name,'status',status) order by code_normalized,id),'[]') from private.rooms where property_id=p_property_id);
end $$;
create function api.get_property_members(p_property_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
begin
 if not private.is_property_member(p_property_id,'members') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
 return(select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'account_id',m.account_id,'display_name',p.display_name,'role',m.role,'status',m.status,
 'can_manage_rooms',m.can_manage_rooms,'can_manage_listings',m.can_manage_listings,'can_manage_finances',m.can_manage_finances) order by m.granted_at,m.id),'[]')
 from private.property_memberships m left join private.profiles p on p.account_id=m.account_id where m.property_id=p_property_id);
end $$;
create function api.list_property_transfers() returns jsonb language sql stable security definer set search_path='' as $$
 select coalesce(jsonb_agg(jsonb_build_object('id',t.id,'property_id',t.property_id,'property_name',p.name,'from_account_id',t.from_account_id,
 'to_account_id',t.to_account_id,'status',t.status,'property_version',t.property_version,'previous_owner_mode',t.previous_owner_mode,
 'previous_rooms',t.previous_rooms,'previous_listings',t.previous_listings,'previous_finances',t.previous_finances) order by t.created_at,t.id),'[]')
 from private.property_transfers t join private.properties p on p.id=t.property_id
 where private.current_account_id() in (t.from_account_id,t.to_account_id)
$$;

revoke all on function api.list_properties(uuid,integer),api.get_property(uuid),api.list_rooms(uuid,uuid,integer),api.room_references(uuid),api.get_property_members(uuid),api.list_property_transfers() from public,anon,authenticated;
grant execute on function api.list_properties(uuid,integer),api.get_property(uuid),api.list_rooms(uuid,uuid,integer),api.room_references(uuid),api.get_property_members(uuid),api.list_property_transfers() to authenticated;
alter function private.is_property_member(uuid,text) owner to rentora_property_read;
alter function private.property_command_scope(uuid) owner to rentora_property_read;
alter function private.property_aal2() owner to rentora_identity_read;
alter function api.list_properties(uuid,integer) owner to rentora_property_read;
alter function api.get_property(uuid) owner to rentora_property_read;
alter function api.list_rooms(uuid,uuid,integer) owner to rentora_property_read;
alter function api.room_references(uuid) owner to rentora_property_read;
alter function api.get_property_members(uuid) owner to rentora_property_read;
alter function api.list_property_transfers() owner to rentora_property_read;
revoke create on schema private,api from rentora_property_read,rentora_property_command;
revoke create on schema private from rentora_identity_read;
revoke rentora_property_read,rentora_property_command,rentora_identity_read from current_user;
notify pgrst,'reload schema';
commit;
