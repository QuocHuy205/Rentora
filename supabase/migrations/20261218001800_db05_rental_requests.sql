begin;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema private,api to rentora_communication;
create table private.rental_requests (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  room_id uuid not null,
  renter_account_id uuid not null references private.accounts(id),
  source_listing_id uuid,
  desired_start_on date not null,
  desired_end_on date,
  occupants smallint not null check(occupants>0),
  note text check(length(note)<=1000),
  status text not null default 'submitted' check(status in ('submitted','approved','declined','withdrawn','expired','converted')),
  decision_by uuid references private.accounts(id),
  decision_at timestamptz,
  reason_public text check(length(reason_public)<=500),
  expires_at timestamptz not null,
  created_at timestamptz not null default statement_timestamp(),
  version bigint not null default 1,
  foreign key(property_id,room_id) references private.rooms(property_id,id),
  foreign key(property_id,room_id,source_listing_id) references private.listings(property_id,room_id,id),
  check(isfinite(desired_start_on) and (desired_end_on is null or (isfinite(desired_end_on) and desired_end_on>desired_start_on))),
  check((decision_by is null)=(decision_at is null))
);
create unique index rental_request_open on private.rental_requests(room_id,renter_account_id) where status in ('submitted','approved');
create index rental_request_renter on private.rental_requests(renter_account_id,id);
create index rental_request_host on private.rental_requests(property_id,id);
create index rental_request_expiry on private.rental_requests(expires_at,id) where status in ('submitted','approved');
alter table private.rental_requests enable row level security;
revoke all on private.rental_requests from public,anon,authenticated,service_role;
grant select,insert on private.rental_requests to rentora_communication;
grant update(status,decision_by,decision_at,reason_public,version) on private.rental_requests to rentora_communication;
create policy communication_read on private.rental_requests for select to rentora_communication using(true);
create policy communication_insert on private.rental_requests for insert to rentora_communication with check(true);
create policy communication_update on private.rental_requests for update to rentora_communication using(true) with check(true);

set local role rentora_communication;
create function private.expire_locked_rental_request(p_id uuid) returns boolean language plpgsql set search_path='' as $$
declare rental private.rental_requests;
begin
  update private.rental_requests set status='expired',version=version+1
    where id=p_id and status in ('submitted','approved') and expires_at<=clock_timestamp()
    returning * into rental;
  if not found then return false; end if;
  insert into private.audit_events(action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values('expire_rental_request',rental.renter_account_id,rental.version,gen_random_uuid(),rental.property_id,'rental_request',rental.id,rental.room_id);
  perform private.notify_connection(rental.property_id,rental.renter_account_id,null,'rental_request_changed',rental.id,rental.version);
  return true;
end $$;
create function api.expire_rental_request(p_request_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
declare rental private.rental_requests;
begin
  select * into rental from private.rental_requests where id=p_request_id;
  if not found then return false; end if;
  perform private.publication_lock(rental.property_id,rental.room_id);
  return private.expire_locked_rental_request(rental.id);
end $$;

create function api.submit_rental_request(p_listing_id uuid,p_desired_start_on date,p_occupants smallint,p_idempotency_key uuid,
 p_desired_end_on date default null,p_note text default null) returns jsonb
language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); listing private.listings; rental private.rental_requests;
  payload_hash bytea; prior jsonb; ttl interval; result jsonb;
begin
  listing:=private.lock_public_contact(p_listing_id);
  perform id from private.accounts where id=actor for update;
  actor:=private.communication_actor();
  if p_desired_start_on is null or not isfinite(p_desired_start_on) or p_occupants is null or p_occupants<1 or length(p_note)>1000
    or (p_desired_end_on is not null and (not isfinite(p_desired_end_on) or p_desired_end_on<=p_desired_start_on)) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_listing_id,p_desired_start_on,p_desired_end_on,p_occupants,p_note)::text,'sha256');
  prior:=private.publication_replay(actor,'submit_rental_request',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  if p_desired_start_on<(clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select * into rental from private.rental_requests where room_id=listing.room_id and renter_account_id=actor and status in ('submitted','approved') for update;
  if found and not private.expire_locked_rental_request(rental.id) then raise exception using errcode='PT409',message='OPEN_REQUEST_EXISTS'; end if;
  select rental_request_ttl into strict ttl from private.communication_settings;
  insert into private.rental_requests(property_id,room_id,renter_account_id,source_listing_id,desired_start_on,desired_end_on,occupants,note,expires_at)
    values(listing.property_id,listing.room_id,actor,p_listing_id,p_desired_start_on,p_desired_end_on,p_occupants,p_note,clock_timestamp()+ttl)
    returning * into rental;
  perform private.notify_connection(rental.property_id,actor,'applicant','rental_request_changed',rental.id,rental.version);
  result:=jsonb_build_object('resource_id',rental.id,'status',rental.status,'version',rental.version,'committed_at',statement_timestamp(),
    'replayed',false,'expires_at',rental.expires_at);
  insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result)
    values(actor,'submit_rental_request',p_idempotency_key,payload_hash,result);
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values(actor,'submit_rental_request',actor,rental.version,p_idempotency_key,rental.property_id,'rental_request',rental.id,rental.room_id);
  return result;
end $$;

create function private.rental_request_transition(p_id uuid,p_action text,p_reason text,p_expected_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare actor uuid:=private.communication_actor(); rental private.rental_requests; actor_side text;
  operation text; payload_hash bytea; prior jsonb; next_status text;
begin
  if coalesce(p_action,'') not in ('approve','decline','withdraw') or length(p_reason)>500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  operation:=case when p_action='withdraw' then 'withdraw_rental_request' else 'decide_rental_request' end;
  select * into rental from private.rental_requests where id=p_id;
  if not found or private.connection_side(rental.property_id,rental.renter_account_id) is distinct from
      (case when p_action='withdraw' then 'applicant' else 'host' end) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  perform private.publication_lock(rental.property_id,rental.room_id);
  select * into rental from private.rental_requests where id=p_id for update;
  perform id from private.accounts where id=actor for update;
  actor:=private.communication_actor();
  actor_side:=private.connection_side(rental.property_id,rental.renter_account_id);
  if actor_side is distinct from (case when p_action='withdraw' then 'applicant' else 'host' end) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_id,p_action,p_reason,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,operation,p_key,payload_hash);
  if prior is not null then return prior; end if;
  if rental.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if rental.expires_at<=clock_timestamp() and rental.status in ('submitted','approved') then
    raise exception using errcode='PT409',message='REQUEST_EXPIRED';
  end if;
  if p_action='withdraw' and rental.status in ('submitted','approved') then next_status:='withdrawn';
  elsif p_action='decline' and rental.status='submitted' then next_status:='declined';
  elsif p_action='approve' and rental.status='submitted' and private.connection_parent_active(rental.property_id,rental.room_id)
     and exists(select 1 from private.accounts where id=rental.renter_account_id and status='active') then next_status:='approved';
  else raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  update private.rental_requests set status=next_status,version=version+1,
    decision_by=case when p_action<>'withdraw' then actor else decision_by end,
    decision_at=case when p_action<>'withdraw' then clock_timestamp() else decision_at end,
    reason_public=case when p_action<>'withdraw' then p_reason else reason_public end
  where id=rental.id returning * into rental;
  perform private.notify_connection(rental.property_id,rental.renter_account_id,actor_side,'rental_request_changed',rental.id,rental.version);
  return private.publication_record(actor,operation,p_key,payload_hash,rental.id,rental.status,rental.version,
    rental.property_id,'rental_request',rental.room_id);
end $$;
create function api.decide_rental_request(p_request_id uuid,p_action text,p_expected_version bigint,p_idempotency_key uuid,p_reason text default null)
returns jsonb language plpgsql security definer set search_path='' as $$
begin
  if coalesce(p_action,'') not in ('approve','decline') then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  return private.rental_request_transition(p_request_id,p_action,p_reason,p_expected_version,p_idempotency_key);
end $$;
create function api.withdraw_rental_request(p_request_id uuid,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language sql security definer set search_path='' as $$
  select private.rental_request_transition(p_request_id,'withdraw',null,p_expected_version,p_idempotency_key)
$$;

create function private.rental_request_projection(r private.rental_requests) returns jsonb language sql stable set search_path='' as $$
  select jsonb_build_object('id',r.id,'room_id',r.room_id,'source_listing_id',r.source_listing_id,'desired_start_on',r.desired_start_on,
    'desired_end_on',r.desired_end_on,'occupants',r.occupants,'note',r.note,'status',
    case when r.status in ('submitted','approved') and r.expires_at<=statement_timestamp() then 'expired' else r.status end,
    'reason_public',r.reason_public,'decision_at',r.decision_at,'created_at',r.created_at,'expires_at',r.expires_at,'version',r.version)
$$;
create function api.get_rental_request(p_request_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare rental private.rental_requests;
begin
  select * into rental from private.rental_requests where id=p_request_id;
  if not found or private.connection_side(rental.property_id,rental.renter_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return private.rental_request_projection(rental);
end $$;
create function api.list_rental_requests(p_property_id uuid default null,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); items jsonb;
begin
  if p_property_id is not null and not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_CURSOR'; end if;
  select coalesce(jsonb_agg(p.payload order by p.id),'[]') into items from (
    select r.id,private.rental_request_projection(r) payload from private.rental_requests r
    where ((p_property_id is null and r.renter_account_id=actor) or r.property_id=p_property_id)
      and (p_after is null or r.id>p_after) order by r.id limit p_limit
  ) p;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;

-- The dispatcher checks current recipient scope each time it resolves a lease.
create function private.delivery_scope(n private.notifications) returns boolean language sql stable set search_path='' as $$
  select case n.kind
    when 'message_sent' then exists(select 1 from private.conversations c join private.conversation_members m
      on m.conversation_id=c.id and m.account_id=n.account_id and m.left_at is null
      where c.id=n.resource_id and (m.side='applicant' or exists(select 1 from private.property_memberships pm
        where pm.property_id=c.property_id and pm.account_id=n.account_id and pm.status='active' and pm.can_manage_listings)))
    when 'viewing_changed' then exists(select 1 from private.viewing_appointments v where v.id=n.resource_id
      and (v.renter_account_id=n.account_id or exists(select 1 from private.property_memberships pm where pm.property_id=v.property_id
        and pm.account_id=n.account_id and pm.status='active' and pm.can_manage_listings)))
    when 'rental_request_changed' then exists(select 1 from private.rental_requests r where r.id=n.resource_id
      and (r.renter_account_id=n.account_id or exists(select 1 from private.property_memberships pm where pm.property_id=r.property_id
        and pm.account_id=n.account_id and pm.status='active' and pm.can_manage_listings)))
    else false end
$$;
create or replace function api.get_notification_delivery(p_outbox_id uuid,p_lease_id uuid,p_app_variant text) returns setof jsonb
language sql stable security definer set search_path='' as $$
  select jsonb_build_object('notification_id',n.id,'event_id',n.event_id,'kind',n.kind,
    'installation_id',i.id,'generation',i.generation,'token',i.fcm_token)
  from private.notification_outbox o join private.notifications n on n.id=o.notification_id
  join private.accounts a on a.id=n.account_id and a.status='active'
  join private.device_installations i on i.account_id=n.account_id and i.revoked_at is null and i.app_variant=p_app_variant
  where o.id=p_outbox_id and o.lease_id=p_lease_id and o.state='leased' and o.claim_until>statement_timestamp()
    and private.delivery_scope(n)
$$;
grant execute on function api.submit_rental_request(uuid,date,smallint,uuid,date,text),api.decide_rental_request(uuid,text,bigint,uuid,text),
 api.withdraw_rental_request(uuid,bigint,uuid),api.get_rental_request(uuid),api.list_rental_requests(uuid,uuid,integer) to authenticated;
grant execute on function api.expire_rental_request(uuid) to service_role;
reset role;
revoke create on schema private,api from rentora_communication;
revoke rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
