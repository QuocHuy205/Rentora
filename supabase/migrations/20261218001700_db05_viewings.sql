begin;
create extension if not exists btree_gist with schema extensions;
set local search_path=pg_catalog,extensions;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema private,api to rentora_communication;
create table private.viewing_appointments (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  room_id uuid not null,
  renter_account_id uuid not null references private.accounts(id),
  source_listing_id uuid,
  status text not null default 'proposed' check(status in ('proposed','confirmed','completed','canceled','no_show','expired')),
  version bigint not null default 1,
  cancel_reason text check(length(cancel_reason)<=500),
  resolution_response text check(length(resolution_response) between 1 and 500),
  created_at timestamptz not null default statement_timestamp(),
  closed_at timestamptz,
  unique(id,room_id),
  foreign key(property_id,room_id) references private.rooms(property_id,id),
  foreign key(property_id,room_id,source_listing_id) references private.listings(property_id,room_id,id),
  check((status not in ('proposed','confirmed'))=(closed_at is not null)),
  check(resolution_response is null or status in ('completed','no_show'))
);
create index viewing_renter on private.viewing_appointments(renter_account_id,id);
create index viewing_host on private.viewing_appointments(property_id,id);
create table private.viewing_slots (
  id uuid primary key default gen_random_uuid(),
  appointment_id uuid not null,
  room_id uuid not null,
  proposer_account_id uuid not null references private.accounts(id),
  proposer_side text not null check(proposer_side in ('applicant','host')),
  starts_at timestamptz not null,
  ends_at timestamptz not null,
  slot tstzrange generated always as (tstzrange(starts_at,ends_at,'[)')) stored,
  state text not null default 'proposed' check(state in ('proposed','confirmed','superseded','canceled','expired')),
  expires_at timestamptz not null,
  confirmed_at timestamptz,
  share_exact_address boolean not null default false,
  foreign key(appointment_id,room_id) references private.viewing_appointments(id,room_id),
  check(isfinite(starts_at) and isfinite(ends_at) and ends_at>starts_at and expires_at<=starts_at),
  exclude using gist(room_id with =,slot with &&) where (state='confirmed')
);
create unique index viewing_slot_confirmed on private.viewing_slots(appointment_id) where state='confirmed';
create unique index viewing_slot_proposed on private.viewing_slots(appointment_id) where state='proposed';
create index viewing_slot_history on private.viewing_slots(appointment_id,starts_at,id);
create table private.communication_settings (
  singleton boolean primary key default true check(singleton),
  viewing_proposal_ttl interval not null check(viewing_proposal_ttl>interval '0'),
  rental_request_ttl interval not null check(rental_request_ttl>interval '0')
);
insert into private.communication_settings values(true,interval '24 hours',interval '7 days');
alter table private.communication_settings enable row level security;
revoke all on private.communication_settings from public,anon,authenticated,service_role;
grant select on private.communication_settings to rentora_communication;
create policy communication_settings_read on private.communication_settings for select to rentora_communication using(true);

do $$
declare t text;
begin
  foreach t in array array['viewing_appointments','viewing_slots'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select,insert on private.%I to rentora_communication',t);
    execute format('create policy communication_read on private.%I for select to rentora_communication using(true)',t);
    execute format('create policy communication_insert on private.%I for insert to rentora_communication with check(true)',t);
    execute format('create policy communication_update on private.%I for update to rentora_communication using(true) with check(true)',t);
  end loop;
end $$;
grant update(status,version,cancel_reason,resolution_response,closed_at) on private.viewing_appointments to rentora_communication;
grant update(state,confirmed_at,share_exact_address) on private.viewing_slots to rentora_communication;

set local role rentora_communication;
create function private.connection_side(p_property uuid,p_renter uuid) returns text language sql stable set search_path='' as $$
  select case when private.current_account_id()=p_renter then 'applicant'
    when private.is_property_member(p_property,'listings') then 'host' end
$$;
create function private.connection_parent_active(p_property uuid,p_room uuid) returns boolean language sql stable set search_path='' as $$
  select exists(select 1 from private.properties p join private.rooms r on r.property_id=p.id and r.id=p_room
    where p.id=p_property and p.status='active' and r.status='active')
$$;
create function private.notify_connection(p_property uuid,p_renter uuid,p_side text,p_kind text,p_resource uuid,p_version bigint)
returns void language plpgsql set search_path='' as $$
declare event_id uuid:=gen_random_uuid();
begin
  if p_side is distinct from 'host' then
    perform private.enqueue_notification(private.communication_host(p_property),event_id,p_kind,p_resource,p_version);
  end if;
  if p_side is distinct from 'applicant' then
    perform private.enqueue_notification(p_renter,event_id,p_kind,p_resource,p_version);
  end if;
end $$;
create function private.lock_viewing(p_id uuid) returns private.viewing_appointments
language plpgsql set search_path='' as $$
declare appointment private.viewing_appointments;
begin
  select * into appointment from private.viewing_appointments where id=p_id;
  if not found or private.connection_side(appointment.property_id,appointment.renter_account_id) is null then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  perform private.publication_lock(appointment.property_id,appointment.room_id);
  select * into appointment from private.viewing_appointments where id=p_id for update;
  perform id from private.accounts where id=private.current_account_id() for update;
  if private.connection_side(appointment.property_id,appointment.renter_account_id) is null then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  return appointment;
end $$;

create function private.viewing_command(p_operation text,p_appointment_id uuid,p_listing_id uuid,p_slot_id uuid,
 p_starts_at timestamptz,p_ends_at timestamptz,p_share_exact_address boolean,p_action text,p_reason text,p_expected_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare actor uuid:=private.communication_actor(); appointment private.viewing_appointments; proposed private.viewing_slots;
  listing private.listings; actor_side text; now_at timestamptz; payload_hash bytea; result jsonb; prior jsonb;
  new_slot_id uuid; ttl interval;
begin
  if p_appointment_id is null then
    if p_operation<>'offer_viewing_slot' or p_expected_version is distinct from 0::bigint or p_listing_id is null then
      raise exception using errcode='PT422',message='INVALID_INPUT';
    end if;
    listing:=private.lock_public_contact(p_listing_id);
    perform id from private.accounts where id=actor for update;
    actor:=private.communication_actor();
    if private.communication_host(listing.property_id) is null then raise exception using errcode='PT409',message='HOST_UNAVAILABLE'; end if;
    actor_side:='applicant';
  else
    appointment:=private.lock_viewing(p_appointment_id);
    actor:=private.communication_actor();
    actor_side:=private.connection_side(appointment.property_id,appointment.renter_account_id);
    if p_listing_id is not null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  end if;
  if p_share_exact_address is true and actor_side<>'host' then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  if length(p_reason)>500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_appointment_id,p_listing_id,p_slot_id,
    extract(epoch from p_starts_at),extract(epoch from p_ends_at),p_share_exact_address,p_action,p_reason,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,payload_hash);
  if prior is not null then
    if p_appointment_id is null and not exists(select 1 from private.viewing_appointments where id=(prior->>'resource_id')::uuid and renter_account_id=actor) then
      raise exception using errcode='PT404',message='NOT_FOUND';
    end if;
    return prior;
  end if;
  if p_appointment_id is not null and appointment.version is distinct from p_expected_version then
    raise exception using errcode='PT409',message='VERSION_CONFLICT';
  end if;
  now_at:=clock_timestamp();
  if p_operation='offer_viewing_slot' then
    if p_starts_at is null or p_ends_at is null or not isfinite(p_starts_at) or not isfinite(p_ends_at) or p_starts_at<=now_at or p_ends_at<=p_starts_at then
      raise exception using errcode='PT422',message='INVALID_SLOT';
    end if;
    select viewing_proposal_ttl into strict ttl from private.communication_settings;
    if p_appointment_id is null then
      insert into private.viewing_appointments(property_id,room_id,renter_account_id,source_listing_id)
        values(listing.property_id,listing.room_id,actor,p_listing_id) returning * into appointment;
    elsif appointment.status not in ('proposed','confirmed') or not private.connection_parent_active(appointment.property_id,appointment.room_id) then
      raise exception using errcode='PT409',message='INVALID_TRANSITION';
    else
      if appointment.status='proposed' and not exists(select 1 from private.viewing_slots where appointment_id=appointment.id and state='proposed' and expires_at>now_at) then
        raise exception using errcode='PT409',message='APPOINTMENT_EXPIRED';
      end if;
      update private.viewing_appointments set version=version+1 where id=appointment.id returning * into appointment;
    end if;
    update private.viewing_slots set state=case when expires_at<=now_at then 'expired' else 'superseded' end
      where appointment_id=appointment.id and state='proposed';
    insert into private.viewing_slots(appointment_id,room_id,proposer_account_id,proposer_side,starts_at,ends_at,expires_at,share_exact_address)
      values(appointment.id,appointment.room_id,actor,actor_side,p_starts_at,p_ends_at,least(p_starts_at,now_at+ttl),coalesce(p_share_exact_address,false))
      returning id into new_slot_id;
  elsif p_operation='accept_viewing_slot' then
    if appointment.status not in ('proposed','confirmed') or not private.connection_parent_active(appointment.property_id,appointment.room_id) then
      raise exception using errcode='PT409',message='INVALID_TRANSITION';
    end if;
    select * into proposed from private.viewing_slots where id=p_slot_id and appointment_id=appointment.id and state='proposed' for update;
    if not found or proposed.expires_at<=now_at then raise exception using errcode='PT409',message='SLOT_UNAVAILABLE'; end if;
    if actor_side=proposed.proposer_side or actor=proposed.proposer_account_id then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
    update private.viewing_slots set state='superseded' where appointment_id=appointment.id and state='confirmed';
    update private.viewing_slots set state='confirmed',confirmed_at=now_at,
      share_exact_address=case when actor_side='host' then coalesce(p_share_exact_address,false) else proposed.share_exact_address end
      where id=proposed.id returning id into new_slot_id;
    update private.viewing_appointments set status='confirmed',version=version+1 where id=appointment.id returning * into appointment;
  elsif p_operation='cancel_viewing' then
    if appointment.status not in ('proposed','confirmed') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    update private.viewing_slots set state='canceled' where appointment_id=appointment.id and state in ('proposed','confirmed');
    update private.viewing_appointments set status='canceled',closed_at=now_at,cancel_reason=p_reason,version=version+1
      where id=appointment.id returning * into appointment;
  elsif p_operation='resolve_viewing' then
    if p_action='respond' and actor_side='applicant' and appointment.status in ('completed','no_show')
       and appointment.resolution_response is null and length(btrim(p_reason))>0 then
      update private.viewing_appointments set resolution_response=btrim(p_reason),version=version+1
        where id=appointment.id returning * into appointment;
    elsif actor_side='host' and p_action in ('completed','no_show') and appointment.status='confirmed'
      and exists(select 1 from private.viewing_slots where appointment_id=appointment.id and state='confirmed' and ends_at<=now_at) then
      update private.viewing_slots set state=case when state='confirmed' then 'superseded' else 'canceled' end
        where appointment_id=appointment.id and state in ('proposed','confirmed');
      update private.viewing_appointments set status=p_action,closed_at=now_at,version=version+1
        where id=appointment.id returning * into appointment;
    else raise exception using errcode='PT409',message='INVALID_TRANSITION';
    end if;
  end if;
  perform private.notify_connection(appointment.property_id,appointment.renter_account_id,actor_side,'viewing_changed',appointment.id,appointment.version);
  result:=jsonb_build_object('resource_id',appointment.id,'status',appointment.status,'version',appointment.version,
    'committed_at',statement_timestamp(),'replayed',false,'slot_id',new_slot_id);
  insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result)
    values(actor,p_operation,p_key,payload_hash,result);
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values(actor,p_operation,appointment.renter_account_id,appointment.version,p_key,appointment.property_id,'viewing',appointment.id,appointment.room_id);
  return result;
exception when exclusion_violation then raise exception using errcode='PT409',message='SLOT_OVERLAP';
end $$;

create function api.offer_viewing_slot(p_starts_at timestamptz,p_ends_at timestamptz,p_expected_version bigint,p_idempotency_key uuid,
 p_appointment_id uuid default null,p_listing_id uuid default null,p_share_exact_address boolean default false) returns jsonb
language sql security definer set search_path='' as $$
  select private.viewing_command('offer_viewing_slot',p_appointment_id,p_listing_id,null,p_starts_at,p_ends_at,p_share_exact_address,null,null,p_expected_version,p_idempotency_key)
$$;
create function api.accept_viewing_slot(p_appointment_id uuid,p_proposed_slot_id uuid,p_expected_version bigint,p_idempotency_key uuid,
 p_share_exact_address boolean default null) returns jsonb language sql security definer set search_path='' as $$
  select private.viewing_command('accept_viewing_slot',p_appointment_id,null,p_proposed_slot_id,null,null,p_share_exact_address,null,null,p_expected_version,p_idempotency_key)
$$;
create function api.cancel_viewing(p_appointment_id uuid,p_expected_version bigint,p_idempotency_key uuid,p_reason text default null) returns jsonb
language sql security definer set search_path='' as $$
  select private.viewing_command('cancel_viewing',p_appointment_id,null,null,null,null,null,null,p_reason,p_expected_version,p_idempotency_key)
$$;
create function api.resolve_viewing(p_appointment_id uuid,p_action text,p_expected_version bigint,p_idempotency_key uuid,p_reason text default null) returns jsonb
language sql security definer set search_path='' as $$
  select private.viewing_command('resolve_viewing',p_appointment_id,null,null,null,null,null,p_action,p_reason,p_expected_version,p_idempotency_key)
$$;

create function private.viewing_projection(a private.viewing_appointments) returns jsonb
language sql stable set search_path='' as $$
  select jsonb_build_object('id',a.id,'room_id',a.room_id,'source_listing_id',a.source_listing_id,'status',case
    when a.status='proposed' and not exists(select 1 from private.viewing_slots where appointment_id=a.id and state='proposed' and expires_at>statement_timestamp())
    then 'expired' else a.status end,'version',a.version,'closed_at',a.closed_at,'cancel_reason',a.cancel_reason,'resolution_response',a.resolution_response,
    'slots',coalesce((select jsonb_agg(jsonb_build_object('id',s.id,'starts_at',s.starts_at,'ends_at',s.ends_at,'state',
       case when s.state='proposed' and s.expires_at<=statement_timestamp() then 'expired' else s.state end,
       'proposer_side',s.proposer_side,'expires_at',s.expires_at,'confirmed_at',s.confirmed_at) order by s.starts_at,s.id)
       from private.viewing_slots s where s.appointment_id=a.id),'[]'))
$$;
create function api.get_viewing(p_appointment_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare appointment private.viewing_appointments;
begin
  select * into appointment from private.viewing_appointments where id=p_appointment_id;
  if not found or private.connection_side(appointment.property_id,appointment.renter_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return private.viewing_projection(appointment);
end $$;
create function api.list_viewings(p_property_id uuid default null,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); items jsonb;
begin
  if p_property_id is not null and not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_CURSOR'; end if;
  select coalesce(jsonb_agg(p.payload order by p.id),'[]') into items from (
    select a.id,private.viewing_projection(a) payload from private.viewing_appointments a
    where ((p_property_id is null and a.renter_account_id=actor) or a.property_id=p_property_id)
      and (p_after is null or a.id>p_after) order by a.id limit p_limit
  ) p;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
create function api.get_viewing_directions(p_appointment_id uuid) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare appointment private.viewing_appointments; actor_side text; address text;
begin
  select * into appointment from private.viewing_appointments where id=p_appointment_id;
  actor_side:=private.connection_side(appointment.property_id,appointment.renter_account_id);
  if not found or actor_side is null or appointment.status<>'confirmed'
     or not private.connection_parent_active(appointment.property_id,appointment.room_id)
     or not exists(select 1 from private.viewing_slots where appointment_id=appointment.id and state='confirmed'
          and ends_at>statement_timestamp() and (actor_side='host' or share_exact_address)) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  select address_exact into address from private.properties where id=appointment.property_id;
  return jsonb_build_object('appointment_id',appointment.id,'address_exact',address);
end $$;
create function api.expire_viewing(p_appointment_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
declare appointment private.viewing_appointments; changed boolean;
begin
  select * into appointment from private.viewing_appointments where id=p_appointment_id;
  if not found then return false; end if;
  perform private.publication_lock(appointment.property_id,appointment.room_id);
  select * into appointment from private.viewing_appointments where id=p_appointment_id for update;
  update private.viewing_slots set state='expired' where appointment_id=appointment.id and state='proposed' and expires_at<=clock_timestamp();
  changed:=found;
  if not changed then return false; end if;
  update private.viewing_appointments set version=version+1,
    status=case when status='proposed' then 'expired' else status end,
    closed_at=case when status='proposed' then clock_timestamp() else closed_at end
    where id=appointment.id returning * into appointment;
  insert into private.audit_events(action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values('expire_viewing',appointment.renter_account_id,appointment.version,gen_random_uuid(),appointment.property_id,'viewing',appointment.id,appointment.room_id);
  perform private.notify_connection(appointment.property_id,appointment.renter_account_id,null,'viewing_changed',appointment.id,appointment.version);
  return true;
end $$;
grant execute on function api.offer_viewing_slot(timestamptz,timestamptz,bigint,uuid,uuid,uuid,boolean),
 api.accept_viewing_slot(uuid,uuid,bigint,uuid,boolean),api.cancel_viewing(uuid,bigint,uuid,text),api.resolve_viewing(uuid,text,bigint,uuid,text),
 api.get_viewing(uuid),api.list_viewings(uuid,uuid,integer),api.get_viewing_directions(uuid) to authenticated;
grant execute on function api.expire_viewing(uuid) to service_role;
reset role;
revoke create on schema private,api from rentora_communication;
revoke rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
