begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy;
create table private.handover_events (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null,
  room_id uuid not null,
  agreement_version_id uuid not null,
  allocation_id uuid not null,
  version_no integer not null check(version_no>0),
  prepared_by uuid not null references private.accounts(id),
  effective_at timestamptz not null check(isfinite(effective_at)),
  checklist_complete boolean not null check(checklist_complete),
  electricity numeric(14,3) not null check(electricity between 0 and 99999999999),
  water numeric(14,3) not null check(water between 0 and 99999999999),
  state text not null default 'prepared' check(state in ('prepared','superseded','confirmed')),
  created_at timestamptz not null default clock_timestamp(),
  unique(tenancy_id,version_no),
  unique(tenancy_id,id),
  foreign key(room_id,tenancy_id) references private.tenancies(room_id,id),
  foreign key(tenancy_id,agreement_version_id) references private.agreement_versions(tenancy_id,id),
  foreign key(tenancy_id,allocation_id) references private.room_allocations(tenancy_id,id)
);
create unique index move_in_prepared on private.handover_events(tenancy_id) where state='prepared';
create unique index move_in_confirmed on private.handover_events(tenancy_id) where state='confirmed';
create table private.handover_confirmations (
  handover_id uuid not null,
  tenancy_id uuid not null,
  side text not null check(side in ('host','tenant')),
  actor_account_id uuid not null references private.accounts(id),
  method text not null check(method in ('online','recorded_external')),
  evidence_asset_id uuid unique,
  confirmed_at timestamptz not null default clock_timestamp(),
  primary key(handover_id,side),
  foreign key(tenancy_id,handover_id) references private.handover_events(tenancy_id,id),
  foreign key(tenancy_id,evidence_asset_id) references private.media_assets(tenancy_id,id),
  check((method='recorded_external')=(evidence_asset_id is not null)),
  check(method<>'recorded_external' or side='host')
);
create table private.room_meters (
  id uuid primary key default gen_random_uuid(),
  room_id uuid not null references private.rooms(id),
  utility_kind text not null check(utility_kind in ('electricity','water')),
  unit_label text not null check(length(btrim(unit_label)) between 1 and 30),
  serial text check(length(serial)<=100),
  opened_on date not null,
  closed_on date check(closed_on>=opened_on),
  opening_value numeric(14,3) not null check(opening_value between 0 and 99999999999),
  previous_meter_id uuid,
  unique(room_id,id),
  unique(room_id,utility_kind,id),
  foreign key(room_id,utility_kind,previous_meter_id) references private.room_meters(room_id,utility_kind,id)
);
create unique index active_room_meter on private.room_meters(room_id,utility_kind) where closed_on is null;
create table private.meter_readings (
  id uuid primary key default gen_random_uuid(),
  meter_id uuid not null references private.room_meters(id),
  recorded_by uuid not null references private.accounts(id),
  read_on date not null,
  value numeric(14,3) not null check(value between 0 and 99999999999),
  supersedes_id uuid,
  superseded_at timestamptz,
  recorded_at timestamptz not null default clock_timestamp(),
  unique(meter_id,id),
  foreign key(meter_id,supersedes_id) references private.meter_readings(meter_id,id)
);
create unique index meter_effective_reading on private.meter_readings(meter_id,read_on) where superseded_at is null;
create table private.tenancy_initial_readings (
  tenancy_id uuid not null,
  handover_id uuid not null,
  room_id uuid not null,
  utility_kind text not null,
  meter_id uuid not null,
  reading_id uuid not null,
  primary key(tenancy_id,utility_kind),
  foreign key(room_id,tenancy_id) references private.tenancies(room_id,id),
  foreign key(tenancy_id,handover_id) references private.handover_events(tenancy_id,id),
  foreign key(room_id,utility_kind,meter_id) references private.room_meters(room_id,utility_kind,id),
  foreign key(meter_id,reading_id) references private.meter_readings(meter_id,id)
);
create trigger handover_confirmations_immutable before update or delete on private.handover_confirmations
  for each row execute function private.deny_audit_mutation();
create trigger tenancy_initial_readings_immutable before update or delete on private.tenancy_initial_readings
  for each row execute function private.deny_audit_mutation();
create function private.guard_move_in_snapshot() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.state<>'prepared' or new.state not in ('superseded','confirmed')
    or (to_jsonb(old)-'state') is distinct from (to_jsonb(new)-'state') then
    raise exception using errcode='23514',message='HANDOVER_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger handover_snapshot_immutable before update or delete on private.handover_events
  for each row execute function private.guard_move_in_snapshot();
revoke all on function private.guard_move_in_snapshot() from public,anon,authenticated;
do $$
declare t text;
begin
  foreach t in array array['handover_events','handover_confirmations','room_meters','meter_readings','tenancy_initial_readings'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select,insert on private.%I to rentora_tenancy',t);
    execute format('create policy tenancy_read on private.%I for select to rentora_tenancy using(true)',t);
    execute format('create policy tenancy_insert on private.%I for insert to rentora_tenancy with check(true)',t);
  end loop;
end $$;
grant update(state) on private.handover_events to rentora_tenancy;
create policy tenancy_transition on private.handover_events for update to rentora_tenancy using(state='prepared') with check(state<>'prepared');

set local role rentora_tenancy;
create function private.move_in_allocation(t private.tenancies) returns private.room_allocations
language plpgsql set search_path='' as $$
declare allocation private.room_allocations;
begin
  if t.status<>'pending_handover' or not private.tenancy_parent_active(t.property_id,t.room_id) then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  select a.* into allocation from private.room_allocations a join private.agreement_versions v
    on (v.tenancy_id,v.allocation_id)=(a.tenancy_id,a.id)
    where a.tenancy_id=t.id and a.state='confirmed' and v.id=t.current_agreement_version_id and v.status='accepted';
  if not found then raise exception using errcode='PT409',message='AGREEMENT_REQUIRED'; end if;
  return allocation;
end $$;
create function api.prepare_move_in(p_tenancy_id uuid,p_effective_at timestamptz,p_checklist_complete boolean,p_electricity numeric,
 p_water numeric,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  allocation private.room_allocations; proposal private.handover_events; next_version int; hash bytea; prior jsonb;
begin
  if p_effective_at is null or not isfinite(p_effective_at) or p_checklist_complete is distinct from true or p_electricity is null or p_water is null
    or p_electricity not between 0 and 99999999999 or p_water not between 0 and 99999999999
    or scale(p_electricity)>3 or scale(p_water)>3 then raise exception using errcode='PT422',message='CHECKLIST_OR_READINGS_REQUIRED'; end if;
  hash:=extensions.digest(jsonb_build_array(t.id,extract(epoch from p_effective_at),p_checklist_complete,p_electricity,p_water,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'prepare_move_in',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  allocation:=private.move_in_allocation(t);
  if not ((p_effective_at at time zone 'Asia/Ho_Chi_Minh')::date <@ allocation.stay) then
    raise exception using errcode='PT422',message='INVALID_HANDOVER_DATE';
  end if;
  update private.handover_events set state='superseded' where tenancy_id=t.id and state='prepared';
  select coalesce(max(version_no),0)+1 into next_version from private.handover_events where tenancy_id=t.id;
  insert into private.handover_events(tenancy_id,room_id,agreement_version_id,allocation_id,version_no,
    prepared_by,effective_at,checklist_complete,electricity,water)
    values(t.id,t.room_id,t.current_agreement_version_id,allocation.id,next_version,actor,p_effective_at,true,p_electricity,p_water)
    returning * into proposal;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'prepare_move_in',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('handover_id',proposal.id,'handover_version',proposal.version_no));
end $$;
create function private.record_move_in_reading(t private.tenancies,p private.handover_events,p_kind text,p_value numeric,p_actor uuid)
returns void language plpgsql set search_path='' as $$
declare meter private.room_meters; reading private.meter_readings; day date:=(p.effective_at at time zone 'Asia/Ho_Chi_Minh')::date;
begin
  select * into meter from private.room_meters where room_id=t.room_id and utility_kind=p_kind and closed_on is null;
  if not found then
    insert into private.room_meters(room_id,utility_kind,unit_label,opened_on,opening_value)
      values(t.room_id,p_kind,case when p_kind='electricity' then 'kWh' else 'm³' end,day,p_value) returning * into meter;
  end if;
  if day<meter.opened_on or p_value<meter.opening_value or exists(select 1 from private.meter_readings
      where meter_id=meter.id and superseded_at is null and (read_on>day or value>p_value)) then
    raise exception using errcode='PT409',message='INITIAL_READING_CONFLICT';
  end if;
  select * into reading from private.meter_readings where meter_id=meter.id and read_on=day and superseded_at is null;
  if found and reading.value<>p_value then raise exception using errcode='PT409',message='INITIAL_READING_CONFLICT'; end if;
  if not found then
    insert into private.meter_readings(meter_id,recorded_by,read_on,value) values(meter.id,p_actor,day,p_value) returning * into reading;
  end if;
  insert into private.tenancy_initial_readings(tenancy_id,handover_id,room_id,utility_kind,meter_id,reading_id)
    values(t.id,p.id,t.room_id,p_kind,meter.id,reading.id);
end $$;
create function api.confirm_handover(p_tenancy_id uuid,p_handover_id uuid,p_evidence_asset_id uuid,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id); actor uuid:=private.tenancy_actor(); actor_side text;
  proposal private.handover_events; allocation private.room_allocations; hash bytea; prior jsonb; external boolean; activate boolean;
begin
  actor_side:=private.tenancy_side(t.property_id,t.tenant_account_id);
  external:=t.tenant_account_id is null;
  if external then
    if actor_side<>'host' then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  elsif p_evidence_asset_id is not null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  hash:=extensions.digest(jsonb_build_array(t.id,p_handover_id,p_evidence_asset_id,p_expected_version,actor_side)::text,'sha256');
  prior:=private.publication_replay(actor,'confirm_handover',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  allocation:=private.move_in_allocation(t);
  select * into proposal from private.handover_events where id=p_handover_id and tenancy_id=t.id and state='prepared'
    and allocation_id=allocation.id and agreement_version_id=t.current_agreement_version_id and checklist_complete;
  if not found then raise exception using errcode='PT409',message='HANDOVER_UNAVAILABLE'; end if;
  if external and not private.ready_tenancy_evidence(p_evidence_asset_id,t.id,actor,'handover_evidence') then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  end if;
  insert into private.handover_confirmations(handover_id,tenancy_id,side,actor_account_id,method,evidence_asset_id)
    values(proposal.id,t.id,actor_side,actor,case when external then 'recorded_external' else 'online' end,p_evidence_asset_id);
  activate:=external or (select count(*) from private.handover_confirmations where handover_id=proposal.id)=2;
  if activate then
    if exists(select 1 from private.tenancies where room_id=t.room_id and id<>t.id and status in ('active','ending')) then
      raise exception using errcode='PT409',message='ROOM_STILL_OCCUPIED';
    end if;
    if proposal.effective_at>clock_timestamp() or not ((clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date <@ allocation.stay) then
      raise exception using errcode='PT409',message='INVALID_HANDOVER_DATE';
    end if;
    perform private.record_move_in_reading(t,proposal,'electricity',proposal.electricity,proposal.prepared_by);
    perform private.record_move_in_reading(t,proposal,'water',proposal.water,proposal.prepared_by);
    update private.handover_events set state='confirmed' where id=proposal.id;
  end if;
  update private.tenancies set version=version+1,status=case when activate then 'active' else status end,
    activated_at=case when activate then clock_timestamp() end where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'confirm_handover',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('handover_id',proposal.id,'activated',activate));
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_CONFIRMATION';
end $$;
grant execute on function api.prepare_move_in(uuid,timestamptz,boolean,numeric,numeric,bigint,uuid),
 api.confirm_handover(uuid,uuid,uuid,bigint,uuid) to authenticated;
reset role;
revoke create on schema private,api from rentora_tenancy;
revoke rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
