begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy;
create table private.agreement_versions (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null references private.tenancies(id),
  allocation_id uuid not null,
  version_no integer not null check(version_no>0),
  kind text not null default 'initial' check(kind in ('initial','renewal','amendment')),
  status text not null default 'offered' check(status in ('offered','accepted','declined','superseded','expired')),
  term_start_on date not null,
  term_end_on date not null check(term_end_on>term_start_on),
  rent_vnd bigint not null check(rent_vnd between 1 and 1000000000000),
  deposit_vnd bigint not null check(deposit_vnd between 0 and 1000000000000),
  billing_day smallint not null check(billing_day between 1 and 31),
  fee_terms jsonb not null check(jsonb_typeof(fee_terms)='object'),
  terms_note text check(length(terms_note)<=2000),
  terms_hash bytea not null check(octet_length(terms_hash)=32),
  offered_at timestamptz not null default clock_timestamp(),
  expires_at timestamptz not null,
  accepted_at timestamptz,
  unique(tenancy_id,version_no),
  unique(tenancy_id,id),
  foreign key(tenancy_id,allocation_id) references private.room_allocations(tenancy_id,id),
  check(expires_at>offered_at),
  check((status='accepted')=(accepted_at is not null))
);
create unique index agreement_open_offer on private.agreement_versions(tenancy_id) where status='offered';
alter table private.tenancies add constraint current_agreement_scope foreign key(id,current_agreement_version_id)
  references private.agreement_versions(tenancy_id,id);
alter table private.agreement_versions enable row level security;
revoke all on private.agreement_versions from public,anon,authenticated,service_role;
grant select,insert on private.agreement_versions to rentora_tenancy;
grant update(status,accepted_at) on private.agreement_versions to rentora_tenancy;
create policy tenancy_read on private.agreement_versions for select to rentora_tenancy using(true);
create policy tenancy_insert on private.agreement_versions for insert to rentora_tenancy with check(true);
create policy tenancy_transition on private.agreement_versions for update to rentora_tenancy using(status='offered') with check(status<>'offered');

create function private.guard_agreement_snapshot() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.status<>'offered' or new.status not in ('accepted','declined','superseded','expired')
    or (to_jsonb(old)-array['status','accepted_at']) is distinct from (to_jsonb(new)-array['status','accepted_at']) then
    raise exception using errcode='23514',message='AGREEMENT_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger agreement_snapshot_immutable before update or delete on private.agreement_versions
  for each row execute function private.guard_agreement_snapshot();
revoke all on function private.guard_agreement_snapshot() from public,anon,authenticated;

set local role rentora_tenancy;
alter default privileges revoke execute on functions from public,anon,authenticated,service_role;
create function private.tenancy_actor() returns uuid language plpgsql stable set search_path='' as $$
declare actor uuid:=private.current_account_id();
begin
  if actor is null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  return actor;
end $$;
create function private.tenancy_side(p_property uuid,p_tenant uuid) returns text language sql stable set search_path='' as $$
  select case when p_tenant=private.current_account_id() then 'tenant'
    when private.is_property_member(p_property,'rooms') then 'host' end
$$;
create function private.tenancy_actor_lock() returns uuid language plpgsql set search_path='' as $$
declare actor uuid:=private.tenancy_actor();
begin
  perform id from private.accounts where id=actor for update;
  return private.tenancy_actor();
end $$;
create function private.lock_tenancy(p_id uuid,p_side text default null) returns private.tenancies
language plpgsql set search_path='' as $$
declare item private.tenancies; side text;
begin
  select * into item from private.tenancies where id=p_id;
  side:=private.tenancy_side(item.property_id,item.tenant_account_id);
  if side is null or (p_side is not null and side<>p_side) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(item.property_id,item.room_id);
  select * into item from private.tenancies where id=p_id for update;
  perform private.tenancy_actor_lock();
  side:=private.tenancy_side(item.property_id,item.tenant_account_id);
  if side is null or (p_side is not null and side<>p_side) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return item;
end $$;
create function private.tenancy_parent_active(p_property uuid,p_room uuid) returns boolean language sql stable set search_path='' as $$
  select exists(select 1 from private.properties p join private.rooms r on r.property_id=p.id
     where p.id=p_property and r.id=p_room and p.status='active' and r.status='active')
$$;
create function private.tenancy_audit(p_actor uuid,p_operation text,p_target uuid,p_version bigint,p_key uuid,
 p_property uuid,p_room uuid,p_kind text,p_id uuid) returns void language sql set search_path='' as $$
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,room_id,resource_kind,resource_id)
  values(p_actor,p_operation,p_target,p_version,p_key,p_property,p_room,p_kind,p_id)
$$;
create function private.tenancy_receipt(p_actor uuid,p_operation text,p_key uuid,p_hash bytea,p_id uuid,p_status text,p_version bigint,
 p_property uuid,p_room uuid,p_kind text,p_extra jsonb default '{}') returns jsonb language plpgsql set search_path='' as $$
declare result jsonb;
begin
  result:=jsonb_build_object('resource_id',p_id,'status',p_status,'version',p_version,'committed_at',clock_timestamp(),'replayed',false)||p_extra;
  insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result) values(p_actor,p_operation,p_key,p_hash,result);
  perform private.tenancy_audit(p_actor,p_operation,p_actor,p_version,p_key,p_property,p_room,p_kind,p_id);
  return result;
end $$;
create function private.notify_tenancy(t private.tenancies,p_actor uuid) returns void language plpgsql set search_path='' as $$
declare recipient uuid; event uuid:=gen_random_uuid();
begin
  select m.account_id into recipient from private.properties p join private.property_memberships m
    on (m.property_id,m.id)=(p.id,p.owner_membership_id) where p.id=t.property_id and m.status='active';
  if t.tenant_account_id is distinct from p_actor then
    perform private.enqueue_notification(t.tenant_account_id,event,'tenancy_changed',t.id,t.version);
  end if;
  if recipient is distinct from p_actor then
    perform private.enqueue_notification(recipient,event,'tenancy_changed',t.id,t.version);
  end if;
end $$;
create function private.expire_locked_tenancy_holds(p_room uuid) returns integer language plpgsql set search_path='' as $$
declare expired private.room_allocations; cutoff timestamptz:=clock_timestamp(); affected integer:=0;
begin
  for expired in
    update private.room_allocations set state='expired',released_at=cutoff
      where room_id=p_room and state='held' and hold_expires_at<=cutoff returning *
  loop
    update private.agreement_versions set status='expired' where allocation_id=expired.id and status='offered';
    affected:=affected+1;
  end loop;
  return affected;
end $$;
create function api.expire_tenancy_holds(p_property_id uuid,p_room_id uuid) returns integer
language plpgsql security definer set search_path='' as $$
begin
  if p_property_id is null or p_room_id is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  perform private.publication_lock(p_property_id,p_room_id);
  return private.expire_locked_tenancy_holds(p_room_id);
end $$;
create function private.create_tenancy_hold(t private.tenancies,p_start date,p_end date) returns private.room_allocations
language plpgsql set search_path='' as $$
declare hold private.room_allocations; ttl interval; today date:=(clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date;
begin
  if p_start is null or p_end is null or not isfinite(p_start) or not isfinite(p_end) or p_start<today or p_end<=p_start then
    raise exception using errcode='PT422',message='INVALID_RANGE';
  end if;
  if not private.tenancy_parent_active(t.property_id,t.room_id) then raise exception using errcode='PT409',message='ROOM_UNAVAILABLE'; end if;
  if p_start=today and exists(select 1 from private.tenancies where room_id=t.room_id and status in ('active','ending')) then
    raise exception using errcode='PT409',message='ROOM_STILL_OCCUPIED';
  end if;
  select hold_ttl into strict ttl from private.tenancy_settings;
  insert into private.room_allocations(tenancy_id,room_id,start_on,end_on,hold_expires_at)
    values(t.id,t.room_id,p_start,p_end,clock_timestamp()+ttl) returning * into hold;
  return hold;
exception when exclusion_violation then raise exception using errcode='PT409',message='ALLOCATION_OVERLAP';
end $$;
create function api.start_tenancy(p_property_id uuid,p_room_id uuid,p_request_id uuid,p_contact_id uuid,
 p_start_on date,p_end_on date,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid; t private.tenancies; hold private.room_allocations; hash bytea; prior jsonb; renter uuid;
begin
  if not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_room_id is null or num_nonnulls(p_request_id,p_contact_id)<>1 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  perform private.publication_lock(p_property_id,p_room_id);
  actor:=private.tenancy_actor_lock();
  if not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  hash:=extensions.digest(jsonb_build_array(p_property_id,p_room_id,p_request_id,p_contact_id,p_start_on,p_end_on)::text,'sha256');
  prior:=private.publication_replay(actor,'start_tenancy',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if p_request_id is not null then
    select renter_account_id into renter from private.rental_requests r where r.id=p_request_id and r.property_id=p_property_id and r.room_id=p_room_id
      and r.status='approved' and r.expires_at>clock_timestamp()
      and exists(select 1 from private.accounts a where a.id=r.renter_account_id and a.status='active') for update;
    if not found then raise exception using errcode='PT409',message='REQUEST_UNAVAILABLE'; end if;
  elsif not exists(select 1 from private.external_contacts where id=p_contact_id and property_id=p_property_id and archived_at is null) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  perform private.expire_locked_tenancy_holds(p_room_id);
  insert into private.tenancies(property_id,room_id,source_request_id,external_contact_id,tenant_account_id,linked_at)
    values(p_property_id,p_room_id,p_request_id,p_contact_id,renter,case when renter is not null then clock_timestamp() end) returning * into t;
  hold:=private.create_tenancy_hold(t,p_start_on,p_end_on);
  if p_request_id is not null then
    update private.rental_requests set status='converted',version=version+1 where id=p_request_id;
    if not found then raise exception using errcode='PT409',message='REQUEST_UNAVAILABLE'; end if;
  end if;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'start_tenancy',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('hold_id',hold.id,'hold_expires_at',hold.hold_expires_at));
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;
create function api.rehold_tenancy(p_tenancy_id uuid,p_start_on date,p_end_on date,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  hold private.room_allocations; hash bytea; prior jsonb;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_start_on,p_end_on,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'rehold_tenancy',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  perform private.expire_locked_tenancy_holds(t.room_id);
  if t.status<>'pending_terms' or exists(select 1 from private.room_allocations where tenancy_id=t.id and state in ('held','confirmed')) then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  hold:=private.create_tenancy_hold(t,p_start_on,p_end_on);
  update private.agreement_versions set status='superseded' where tenancy_id=t.id and status='offered';
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'rehold_tenancy',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('hold_id',hold.id,'hold_expires_at',hold.hold_expires_at));
end $$;
create function private.release_or_cancel_tenancy(p_operation text,p_tenancy_id uuid,p_reason text,p_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  hash bytea; prior jsonb; cancel boolean:=p_operation='cancel_pre_handover';
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_reason,p_version)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if cancel and (p_reason is null or length(btrim(p_reason)) not between 1 and 500) then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if t.status<>'pending_terms' and (not cancel or t.status<>'pending_handover') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  perform private.expire_locked_tenancy_holds(t.room_id);
  update private.room_allocations set state='released',released_at=clock_timestamp() where tenancy_id=t.id and state in ('held','confirmed');
  if not found and not cancel then raise exception using errcode='PT409',message='HOLD_UNAVAILABLE'; end if;
  update private.agreement_versions set status='superseded' where tenancy_id=t.id and status='offered';
  update private.tenancies set status=case when cancel then 'canceled' else status end,
    cancel_reason=case when cancel then btrim(p_reason) end,version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,p_operation,p_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy');
end $$;
create function api.release_tenancy_hold(p_tenancy_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
  select private.release_or_cancel_tenancy('release_tenancy_hold',p_tenancy_id,null,p_expected_version,p_idempotency_key)
$$;
create function api.cancel_pre_handover(p_tenancy_id uuid,p_reason text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
  select private.release_or_cancel_tenancy('cancel_pre_handover',p_tenancy_id,p_reason,p_expected_version,p_idempotency_key)
$$;

grant execute on function api.start_tenancy(uuid,uuid,uuid,uuid,date,date,uuid),api.rehold_tenancy(uuid,date,date,bigint,uuid),
 api.release_tenancy_hold(uuid,bigint,uuid),api.cancel_pre_handover(uuid,text,bigint,uuid) to authenticated;
grant execute on function api.expire_tenancy_holds(uuid,uuid) to service_role;
reset role;
revoke create on schema private,api from rentora_tenancy;
revoke rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
