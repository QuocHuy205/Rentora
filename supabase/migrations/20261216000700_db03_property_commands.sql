begin;
grant rentora_property_command to current_user with set true,inherit false;
grant create on schema private,api to rentora_property_command;

-- Replaced by dependent migrations before they enable archive alongside their
-- resources. Never infer occupancy or obligations from a client room status.
create function private.assert_property_archive_ready(p_property_id uuid,p_room_id uuid) returns void
language plpgsql set search_path='' as $$
begin
 if to_regclass('private.listings') is not null or to_regclass('private.room_allocations') is not null
 or to_regclass('private.tenancies') is not null or to_regclass('private.invoices') is not null then
   raise exception using errcode='PT409',message='ARCHIVE_GUARD_UPGRADE_REQUIRED';
 end if;
end $$;
revoke all on function private.assert_property_archive_ready(uuid,uuid) from public,anon,authenticated;

-- Internal policy engine, never executable by clients. Typed wrappers below
-- fix operation/payload shape; no dynamic SQL or client-chosen actor/role.
create function private.dispatch_property_command(p_operation text,p_property_id uuid,p_resource_id uuid,p_payload jsonb,p_expected_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare
 v_actor uuid;v_property uuid:=p_property_id;v_resource uuid:=p_resource_id;v_member uuid;
 v_prop private.properties;v_room private.rooms;v_transfer private.property_transfers;
 v_prior private.operation_keys;v_hash bytea;v_result jsonb;v_status text;v_version bigint;v_kind text;
 v_cap text;v_target uuid;v_phase text;v_owner uuid;v_active boolean;
begin
 v_actor:=private.current_account_id();
 if v_actor is null then raise exception using errcode='PT403',message='FORBIDDEN';end if;
 if p_key is null or p_expected_version is null or p_operation not in ('create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property') then
   raise exception using errcode='PT422',message='INVALID_INPUT';end if;
 -- One idempotency gate, before any aggregate row locks. Row-lock order stays
 -- property -> memberships (UUID order) -> room/transfer.
 perform pg_advisory_xact_lock(hashtextextended(v_actor::text||':'||p_operation||':'||p_key::text,0));
 v_hash:=extensions.digest(jsonb_build_array(p_property_id,p_resource_id,p_payload,p_expected_version)::text,'sha256');
 select * into v_prior from private.operation_keys where actor_account_id=v_actor and operation=p_operation and key=p_key;
 if found and v_prior.payload_hash<>v_hash then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH';end if;
 if p_operation='create_property' and v_prior.key is not null then v_property:=(v_prior.result->>'resource_id')::uuid;end if;
 if p_operation<>'create_property' or v_prior.key is not null then
   select * into v_prop from private.properties where id=v_property for update;
   if not found then raise exception using errcode='PT404',message='NOT_FOUND';end if;
   perform id from private.property_memberships where property_id=v_property and status='active' order by id for update;
 end if;
 if private.current_account_id() is distinct from v_actor then raise exception using errcode='PT403',message='FORBIDDEN';end if;
 v_cap:=case when p_operation='save_room' or (p_operation='archive_asset' and p_payload->>'kind'='room') then 'rooms' else 'owner' end;
 v_phase:=p_payload->>'phase';
 if p_operation='transfer_property' then
   if not private.property_aal2() then raise exception using errcode='PT403',message='STEP_UP_REQUIRED';end if;
   if v_phase in ('accept','decline') then
     select * into v_transfer from private.property_transfers where id=p_resource_id and property_id=v_property for update;
     if not found or v_transfer.to_account_id<>v_actor then raise exception using errcode='PT404',message='NOT_FOUND';end if;
   elsif v_phase not in ('propose','cancel') or v_phase is null then raise exception using errcode='PT422',message='INVALID_INPUT';
   elsif not private.is_property_member(v_property,'owner') then raise exception using errcode='PT404',message='NOT_FOUND';end if;
 elsif p_operation<>'create_property' or v_prior.key is not null then
   if not private.is_property_member(v_property,v_cap) then raise exception using errcode='PT404',message='NOT_FOUND';end if;
 end if;
 if v_prior.key is not null then return v_prior.result||jsonb_build_object('replayed',true);end if;
 if p_operation<>'create_property' and v_prop.status='archived' then raise exception using errcode='PT409',message='INVALID_TRANSITION';end if;

 if p_operation in ('create_property','update_property') then
   if p_payload->>'name' is null or length(btrim(p_payload->>'name')) not between 1 and 150
   or p_payload->>'address' is null or length(btrim(p_payload->>'address')) not between 1 and 500
   or coalesce(p_payload->>'status','') not in ('draft','active')
   or not exists(select 1 from private.areas where code=p_payload->>'area' and is_active) then
     raise exception using errcode='PT422',message='INVALID_INPUT';end if;
   if p_operation='create_property' then
     if p_expected_version<>0 then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
     v_property:=gen_random_uuid();v_member:=gen_random_uuid();
     insert into private.properties(id,area_code,name,address_exact,status,owner_membership_id,created_by)
       values(v_property,p_payload->>'area',btrim(p_payload->>'name'),btrim(p_payload->>'address'),p_payload->>'status',v_member,v_actor);
     insert into private.property_memberships(id,property_id,account_id,role,status,can_manage_rooms,can_manage_listings,can_manage_finances,granted_by)
       values(v_member,v_property,v_actor,'owner','active',true,true,true,v_actor);
     v_version:=1;v_status:=p_payload->>'status';
   else
     if v_prop.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
     update private.properties set name=btrim(p_payload->>'name'),address_exact=btrim(p_payload->>'address'),area_code=p_payload->>'area',
       status=p_payload->>'status',version=version+1,updated_at=statement_timestamp() where id=v_property returning version,status into v_version,v_status;
   end if;
   v_resource:=v_property;v_kind:='property';
 elsif p_operation='save_room' then
   if coalesce(length(btrim(p_payload->>'code')),0) not between 1 and 40 or coalesce(length(btrim(p_payload->>'name')),0) not between 1 and 150
    or coalesce(p_payload->>'type','') not in ('room','studio','apartment') or coalesce(p_payload->>'status','') not in ('draft','active','out_of_service')
    or coalesce((p_payload->>'floor')::integer,-1)<0 or coalesce((p_payload->>'capacity')::integer,0) not between 1 and 100
    or coalesce((p_payload->>'area')::numeric,0)<=0 or (p_payload->>'area')::numeric>99999.99
    or (p_payload->>'area')::numeric<>round((p_payload->>'area')::numeric,2)
    or (p_payload->>'status'='out_of_service' and coalesce(length(btrim(p_payload->>'reason')),0) not between 1 and 500) then
      raise exception using errcode='PT422',message='INVALID_INPUT';end if;
   if v_resource is null then
     if p_expected_version<>0 then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
     v_resource:=gen_random_uuid();
     insert into private.rooms(id,property_id,code,name,floor,room_type,capacity,area_m2,status,out_of_service_reason,out_of_service_on,created_by)
       values(v_resource,v_property,btrim(p_payload->>'code'),btrim(p_payload->>'name'),(p_payload->>'floor')::smallint,p_payload->>'type',
       (p_payload->>'capacity')::smallint,(p_payload->>'area')::numeric,p_payload->>'status',
       case when p_payload->>'status'='out_of_service' then btrim(p_payload->>'reason') end,
       case when p_payload->>'status'='out_of_service' then (statement_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date end,v_actor);
     v_version:=1;v_status:=p_payload->>'status';
   else
     select * into v_room from private.rooms where id=v_resource and property_id=v_property for update;
     if not found then raise exception using errcode='PT404',message='NOT_FOUND';end if;
     if v_room.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
     if v_room.status='archived' then raise exception using errcode='PT409',message='INVALID_TRANSITION';end if;
     update private.rooms set code=btrim(p_payload->>'code'),name=btrim(p_payload->>'name'),floor=(p_payload->>'floor')::smallint,
       room_type=p_payload->>'type',capacity=(p_payload->>'capacity')::smallint,area_m2=(p_payload->>'area')::numeric,status=p_payload->>'status',
       out_of_service_reason=case when p_payload->>'status'='out_of_service' then btrim(p_payload->>'reason') end,
       out_of_service_on=case when p_payload->>'status'='out_of_service' then coalesce(v_room.out_of_service_on,(statement_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date) end,
       version=version+1,updated_at=statement_timestamp() where id=v_resource returning version,status into v_version,v_status;
   end if;
   v_kind:='room';
 elsif p_operation='change_property_membership' then
   if v_prop.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
   v_target:=(p_payload->>'account')::uuid;v_active:=(p_payload->>'active')::boolean;
   if v_target is null or v_active is null or v_target=v_actor or not exists(select 1 from private.accounts where id=v_target and status='active')
    or p_payload->>'rooms' is null or p_payload->>'listings' is null or p_payload->>'finance' is null then raise exception using errcode='PT422',message='INVALID_INPUT';end if;
   if exists(select 1 from private.property_memberships where property_id=v_property and account_id=v_target and is_active_owner) then
     raise exception using errcode='PT403',message='FORBIDDEN';end if;
   select id into v_member from private.property_memberships where property_id=v_property and account_id=v_target and status='active';
   if v_member is not null then update private.property_memberships set status='revoked',revoked_at=statement_timestamp() where id=v_member;end if;
   if v_active then
     v_member:=gen_random_uuid();
     insert into private.property_memberships(id,property_id,account_id,role,status,can_manage_rooms,can_manage_listings,can_manage_finances,granted_by)
       values(v_member,v_property,v_target,'manager','active',(p_payload->>'rooms')::boolean,(p_payload->>'listings')::boolean,(p_payload->>'finance')::boolean,v_actor);
   elsif v_member is null then raise exception using errcode='PT404',message='NOT_FOUND';end if;
   update private.properties set version=version+1,updated_at=statement_timestamp() where id=v_property returning version into v_version;
   v_resource:=v_member;v_kind:='membership';v_status:=case when v_active then 'active' else 'revoked' end;
 elsif p_operation='transfer_property' then
   if v_prop.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
   if v_phase='propose' then
     v_target:=(p_payload->>'recipient')::uuid;
     if v_target is null or v_target=v_actor or not exists(select 1 from private.accounts where id=v_target and status='active')
      or coalesce(p_payload->>'previous_mode','') not in ('revoke','manager')
      or p_payload->>'rooms' is null or p_payload->>'listings' is null or p_payload->>'finance' is null
      or (p_payload->>'previous_mode'='revoke' and ((p_payload->>'rooms')::boolean or (p_payload->>'listings')::boolean or (p_payload->>'finance')::boolean)) then
       raise exception using errcode='PT422',message='INVALID_INPUT';end if;
     update private.property_transfers set status='canceled',resolved_at=statement_timestamp() where property_id=v_property and status='pending';
     v_resource:=gen_random_uuid();
     insert into private.property_transfers(id,property_id,from_membership_id,from_account_id,to_account_id,previous_owner_mode,previous_rooms,previous_listings,previous_finances,status,property_version)
       values(v_resource,v_property,v_prop.owner_membership_id,v_actor,v_target,p_payload->>'previous_mode',
       (p_payload->>'rooms')::boolean,(p_payload->>'listings')::boolean,(p_payload->>'finance')::boolean,'pending',v_prop.version+1);
     v_status:='pending';
   else
     if v_phase='cancel' then
       select * into v_transfer from private.property_transfers where id=v_resource and property_id=v_property for update;
       if not found then raise exception using errcode='PT404',message='NOT_FOUND';end if;
     end if;
     if v_transfer.status<>'pending' then raise exception using errcode='PT409',message='INVALID_TRANSITION';end if;
     if v_phase='accept' then
       if v_transfer.property_version<>v_prop.version or v_prop.owner_membership_id<>v_transfer.from_membership_id
        or not exists(select 1 from private.accounts where id=v_transfer.from_account_id and status='active') then
         raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
       update private.property_memberships set status='revoked',revoked_at=statement_timestamp()
        where property_id=v_property and status='active' and account_id in(v_transfer.from_account_id,v_actor);
       v_owner:=gen_random_uuid();
       insert into private.property_memberships(id,property_id,account_id,role,status,can_manage_rooms,can_manage_listings,can_manage_finances,granted_by)
        values(v_owner,v_property,v_actor,'owner','active',true,true,true,v_actor);
       if v_transfer.previous_owner_mode='manager' then
         insert into private.property_memberships(property_id,account_id,role,status,can_manage_rooms,can_manage_listings,can_manage_finances,granted_by)
          values(v_property,v_transfer.from_account_id,'manager','active',v_transfer.previous_rooms,v_transfer.previous_listings,v_transfer.previous_finances,v_actor);
       end if;
       update private.properties set owner_membership_id=v_owner where id=v_property;
       v_status:='accepted';
     else v_status:='canceled';end if;
     update private.property_transfers set status=v_status,resolved_at=statement_timestamp() where id=v_resource;
   end if;
   update private.properties set version=version+1,updated_at=statement_timestamp() where id=v_property returning version into v_version;
   v_kind:='transfer';
 elsif p_operation='archive_asset' then
   if p_payload->>'kind'='room' then
     select * into v_room from private.rooms where id=v_resource and property_id=v_property for update;
     if not found then raise exception using errcode='PT404',message='NOT_FOUND';end if;
     if v_room.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
     if v_room.status='archived' then raise exception using errcode='PT409',message='INVALID_TRANSITION';end if;
     perform private.assert_property_archive_ready(v_property,v_resource);
     update private.rooms set status='archived',version=version+1,updated_at=statement_timestamp() where id=v_resource returning version into v_version;
     v_kind:='room';
   elsif p_payload->>'kind'='property' and v_resource=v_property then
     if v_prop.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT';end if;
     perform id from private.rooms where property_id=v_property order by id for update;
     perform private.assert_property_archive_ready(v_property,null);
     update private.rooms set status='archived',version=version+1,updated_at=statement_timestamp() where property_id=v_property and status<>'archived';
     update private.property_transfers set status='canceled',resolved_at=statement_timestamp() where property_id=v_property and status='pending';
     update private.properties set status='archived',version=version+1,updated_at=statement_timestamp() where id=v_property returning version into v_version;
     v_kind:='property';
   else raise exception using errcode='PT422',message='INVALID_INPUT';end if;
   v_status:='archived';
 end if;
 v_result:=jsonb_build_object('resource_id',v_resource,'status',v_status,'version',v_version,'committed_at',statement_timestamp(),'replayed',false);
 insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result) values(v_actor,p_operation,p_key,v_hash,v_result);
 insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
 values(v_actor,p_operation,v_actor,v_version,p_key,v_property,v_kind,v_resource,case when v_kind='room' then v_resource end);
 return v_result;
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;
revoke all on function private.dispatch_property_command(text,uuid,uuid,jsonb,bigint,uuid) from public,anon,authenticated;

create function api.create_property(p_name text,p_area_code text,p_address_exact text,p_idempotency_key uuid,p_status text default 'active') returns jsonb language sql security definer set search_path='' as $$
 select private.dispatch_property_command('create_property',null,null,jsonb_build_object('name',p_name,'area',p_area_code,'address',p_address_exact,'status',p_status),0,p_idempotency_key)
$$;
revoke all on function api.create_property(text,text,text,uuid,text) from public,anon,authenticated;
grant execute on function api.create_property(text,text,text,uuid,text) to authenticated;
create function api.update_property(p_property_id uuid,p_name text,p_area_code text,p_address_exact text,p_status text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language sql security definer set search_path='' as $$
 select private.dispatch_property_command('update_property',p_property_id,null,jsonb_build_object('name',p_name,'area',p_area_code,'address',p_address_exact,'status',p_status),p_expected_version,p_idempotency_key)
$$;
revoke all on function api.update_property(uuid,text,text,text,text,bigint,uuid) from public,anon,authenticated;
grant execute on function api.update_property(uuid,text,text,text,text,bigint,uuid) to authenticated;
create function api.save_room(p_property_id uuid,p_room_id uuid,p_code text,p_name text,p_floor smallint,p_room_type text,p_capacity smallint,p_area_m2 numeric,p_status text,p_reason text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language sql security definer set search_path='' as $$
 select private.dispatch_property_command('save_room',p_property_id,p_room_id,jsonb_build_object('code',p_code,'name',p_name,'floor',p_floor,'type',p_room_type,'capacity',p_capacity,'area',p_area_m2,'status',p_status,'reason',p_reason),p_expected_version,p_idempotency_key)
$$;
revoke all on function api.save_room(uuid,uuid,text,text,smallint,text,smallint,numeric,text,text,bigint,uuid) from public,anon,authenticated;
grant execute on function api.save_room(uuid,uuid,text,text,smallint,text,smallint,numeric,text,text,bigint,uuid) to authenticated;
create function api.archive_asset(p_property_id uuid,p_kind text,p_asset_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language sql security definer set search_path='' as $$
 select private.dispatch_property_command('archive_asset',p_property_id,p_asset_id,jsonb_build_object('kind',p_kind),p_expected_version,p_idempotency_key)
$$;
revoke all on function api.archive_asset(uuid,text,uuid,bigint,uuid) from public,anon,authenticated;
grant execute on function api.archive_asset(uuid,text,uuid,bigint,uuid) to authenticated;
create function api.change_property_membership(p_property_id uuid,p_account_id uuid,p_active boolean,p_can_manage_rooms boolean,p_can_manage_listings boolean,p_can_manage_finances boolean,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language sql security definer set search_path='' as $$
 select private.dispatch_property_command('change_property_membership',p_property_id,null,jsonb_build_object('account',p_account_id,'active',p_active,'rooms',p_can_manage_rooms,'listings',p_can_manage_listings,'finance',p_can_manage_finances),p_expected_version,p_idempotency_key)
$$;
revoke all on function api.change_property_membership(uuid,uuid,boolean,boolean,boolean,boolean,bigint,uuid) from public,anon,authenticated;
grant execute on function api.change_property_membership(uuid,uuid,boolean,boolean,boolean,boolean,bigint,uuid) to authenticated;
create function api.transfer_property(p_property_id uuid,p_phase text,p_transfer_id uuid,p_recipient_id uuid,p_previous_owner_mode text,p_previous_rooms boolean,p_previous_listings boolean,p_previous_finances boolean,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language sql security definer set search_path='' as $$
 select private.dispatch_property_command('transfer_property',p_property_id,p_transfer_id,jsonb_build_object('phase',p_phase,'recipient',p_recipient_id,'previous_mode',p_previous_owner_mode,'rooms',p_previous_rooms,'listings',p_previous_listings,'finance',p_previous_finances),p_expected_version,p_idempotency_key)
$$;
revoke all on function api.transfer_property(uuid,text,uuid,uuid,text,boolean,boolean,boolean,bigint,uuid) from public,anon,authenticated;
grant execute on function api.transfer_property(uuid,text,uuid,uuid,text,boolean,boolean,boolean,bigint,uuid) to authenticated;
alter function private.assert_property_archive_ready(uuid,uuid) owner to rentora_property_command;
alter function private.dispatch_property_command(text,uuid,uuid,jsonb,bigint,uuid) owner to rentora_property_command;
alter function api.create_property(text,text,text,uuid,text) owner to rentora_property_command;
alter function api.update_property(uuid,text,text,text,text,bigint,uuid) owner to rentora_property_command;
alter function api.save_room(uuid,uuid,text,text,smallint,text,smallint,numeric,text,text,bigint,uuid) owner to rentora_property_command;
alter function api.archive_asset(uuid,text,uuid,bigint,uuid) owner to rentora_property_command;
alter function api.change_property_membership(uuid,uuid,boolean,boolean,boolean,boolean,bigint,uuid) owner to rentora_property_command;
alter function api.transfer_property(uuid,text,uuid,uuid,text,boolean,boolean,boolean,bigint,uuid) owner to rentora_property_command;
revoke create on schema private,api from rentora_property_command;
revoke rentora_property_command from current_user;
notify pgrst,'reload schema';
commit;
