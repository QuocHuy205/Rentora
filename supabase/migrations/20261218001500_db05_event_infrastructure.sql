begin;
create role rentora_communication nologin noinherit nobypassrls;
grant rentora_communication,rentora_publication,rentora_identity_read,rentora_property_read to current_user with set true,inherit false;
grant usage,create on schema private,api to rentora_communication;
grant usage on schema extensions to rentora_communication;
grant execute on function extensions.digest(text,text) to rentora_communication;
set local role rentora_identity_read;
grant execute on function private.current_account_id() to rentora_communication;
reset role;
set local role rentora_property_read;
grant execute on function private.is_property_member(uuid,text) to rentora_communication;
reset role;
set local role rentora_publication;
grant execute on function private.listing_is_public(uuid),private.publication_lock(uuid,uuid),
 private.publication_replay(uuid,text,uuid,bytea),private.publication_record(uuid,text,uuid,bytea,uuid,text,bigint,uuid,text,uuid,boolean)
 to rentora_communication;
reset role;

create table private.notifications (
  id uuid primary key default gen_random_uuid(),
  account_id uuid not null references private.accounts(id),
  event_id uuid not null,
  kind text not null check(kind in ('message_sent','viewing_changed','rental_request_changed')),
  resource_id uuid not null,
  version bigint not null check(version>0),
  created_at timestamptz not null default statement_timestamp(),
  read_at timestamptz,
  unique(account_id,event_id,kind)
);
create index notification_page on private.notifications(account_id,created_at desc,id desc);
create table private.device_installations (
  id uuid primary key default gen_random_uuid(),
  account_id uuid not null references private.accounts(id),
  installation_id uuid not null,
  app_variant text not null check(app_variant in ('debug','release')),
  fcm_token text,
  token_fingerprint bytea,
  last_seen_at timestamptz not null default statement_timestamp(),
  revoked_at timestamptz,
  generation bigint not null default 1 check(generation>0),
  unique(app_variant,installation_id),
  check((revoked_at is null and fcm_token is not null and token_fingerprint is not null)
     or (revoked_at is not null and fcm_token is null and token_fingerprint is null))
);
create unique index installation_active_token on private.device_installations(app_variant,token_fingerprint) where revoked_at is null;
create index installation_recipient on private.device_installations(account_id,app_variant,id) where revoked_at is null;
create table private.notification_outbox (
  id uuid primary key default gen_random_uuid(),
  notification_id uuid not null unique references private.notifications(id) on delete restrict,
  state text not null default 'pending' check(state in ('pending','leased','sent','terminal')),
  attempts integer not null default 0 check(attempts between 0 and 8),
  available_at timestamptz not null default statement_timestamp(),
  claim_until timestamptz,
  lease_id uuid,
  last_error_code text check(last_error_code in ('retryable','permanent','no_installations','lease_exhausted')),
  sent_at timestamptz,
  check((state='leased' and lease_id is not null and claim_until is not null)
     or (state<>'leased' and lease_id is null and claim_until is null)),
  check((state='sent')=(sent_at is not null))
);
create index outbox_ready on private.notification_outbox(available_at,id) where state='pending';
create index outbox_lease on private.notification_outbox(claim_until,id) where state='leased';

do $$
declare t text;
begin
  foreach t in array array['notifications','device_installations','notification_outbox'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select,insert on private.%I to rentora_communication',t);
    execute format('create policy communication_read on private.%I for select to rentora_communication using(true)',t);
    execute format('create policy communication_insert on private.%I for insert to rentora_communication with check(true)',t);
    execute format('create policy communication_update on private.%I for update to rentora_communication using(true) with check(true)',t);
  end loop;
end $$;
grant update(read_at) on private.notifications to rentora_communication;
grant update(account_id,fcm_token,token_fingerprint,last_seen_at,revoked_at,generation) on private.device_installations to rentora_communication;
grant update(state,attempts,available_at,claim_until,lease_id,last_error_code,sent_at) on private.notification_outbox to rentora_communication;
grant select(id,status) on private.accounts to rentora_communication;
grant update(id) on private.accounts to rentora_communication;
create policy communication_read on private.accounts for select to rentora_communication using(true);
create policy communication_lock on private.accounts for update to rentora_communication using(true) with check(false);
grant select,insert on private.operation_keys to rentora_communication;
create policy communication_key_read on private.operation_keys for select to rentora_communication using(actor_account_id=private.current_account_id());
create policy communication_key_insert on private.operation_keys for insert to rentora_communication with check(actor_account_id=private.current_account_id());
grant insert on private.audit_events to rentora_communication;

alter table private.operation_keys drop constraint operation_keys_operation_check;
alter table private.operation_keys add constraint operation_keys_operation_check check(operation in
 ('upsert_profile','request_account_deletion','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar',
  'register_installation','revoke_installation','open_conversation','offer_viewing_slot','accept_viewing_slot','cancel_viewing','resolve_viewing',
  'submit_rental_request','decide_rental_request','withdraw_rental_request','submit_message_report'));
alter table private.audit_events drop constraint audit_events_action_check;
alter table private.audit_events add constraint audit_events_action_check check(action in
 ('account_created','profile_updated','account_deletion_requested','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar','expire_listing','finalize_media','read_moderation_evidence',
  'mark_notification_read','register_installation','revoke_installation','open_conversation','send_message','close_conversation','offer_viewing_slot',
  'accept_viewing_slot','cancel_viewing','resolve_viewing','expire_viewing','submit_rental_request','decide_rental_request','withdraw_rental_request','expire_rental_request','submit_message_report'));
alter table private.audit_events drop constraint audit_events_resource_kind_check;
alter table private.audit_events add constraint audit_events_resource_kind_check check(resource_kind in
 ('property','room','membership','transfer','listing','report','verification','media','conversation','message','viewing','rental_request'));
create policy communication_audit on private.audit_events for insert to rentora_communication with check(
  action in ('mark_notification_read','register_installation','revoke_installation','open_conversation','send_message','close_conversation','offer_viewing_slot',
  'accept_viewing_slot','cancel_viewing','resolve_viewing','expire_viewing','submit_rental_request','decide_rental_request','withdraw_rental_request','expire_rental_request')
  and (actor_account_id=private.current_account_id() or (actor_account_id is null and action in ('close_conversation','expire_viewing','expire_rental_request'))));

set local role rentora_communication;
alter default privileges revoke execute on functions from public,anon,authenticated,service_role;
create function private.communication_actor() returns uuid language plpgsql stable set search_path='' as $$
declare actor uuid:=private.current_account_id();
begin
  if actor is null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  return actor;
end $$;

create function private.enqueue_notification(p_account uuid,p_event uuid,p_kind text,p_resource uuid,p_version bigint)
returns void language sql set search_path='' as $$
  with inbox as (
    insert into private.notifications(account_id,event_id,kind,resource_id,version)
    select p_account,p_event,p_kind,p_resource,p_version from private.accounts where id=p_account and status='active'
    on conflict(account_id,event_id,kind) do nothing returning id
  )
  insert into private.notification_outbox(notification_id) select id from inbox
$$;

create function api.list_my_notifications(p_before_at timestamptz default null,p_before_id uuid default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); items jsonb;
begin
  if p_limit is null or p_limit not between 1 and 100 or (p_before_at is null)<>(p_before_id is null) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.created_at desc,x.id desc),'[]') into items
  from (select id,event_id,kind,resource_id,version,created_at,read_at from private.notifications
        where account_id=actor and (p_before_at is null or (created_at,id)<(p_before_at,p_before_id))
        order by created_at desc,id desc limit p_limit) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit
    then jsonb_build_object('id',items->-1->'id','created_at',items->-1->'created_at') end);
end $$;
create function api.mark_notification_read(p_notification_id uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare item private.notifications; actor uuid:=private.communication_actor();
begin
  select * into item from private.notifications where id=p_notification_id and account_id=actor for update;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if private.communication_actor()<>actor then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  if item.read_at is null then
    update private.notifications set read_at=clock_timestamp() where id=item.id returning * into item;
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
      values(actor,'mark_notification_read',actor,item.version,item.id);
  end if;
  return jsonb_build_object('id',item.id,'read_at',item.read_at);
end $$;

create function api.register_installation(p_installation_id uuid,p_app_variant text,p_fcm_token text,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); binding private.device_installations;
        fingerprint bytea; payload_hash bytea; prior jsonb;
begin
  if p_installation_id is null or coalesce(p_app_variant,'') not in ('debug','release')
    or p_fcm_token is null or p_fcm_token !~ '^[A-Za-z0-9:_-]{16,4096}$' then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  perform id from private.accounts where id=actor for update;
  actor:=private.communication_actor();
  fingerprint:=extensions.digest(p_fcm_token,'sha256');
  perform pg_advisory_xact_lock(hashtextextended('installation:'||p_installation_id::text,0));
  if exists(select 1 from private.device_installations where installation_id=p_installation_id and app_variant<>p_app_variant) then
    raise exception using errcode='PT409',message='INSTALLATION_VARIANT_CONFLICT';
  end if;
  select * into binding from private.device_installations where app_variant=p_app_variant and installation_id=p_installation_id for update;
  if binding.account_id<>actor and (binding.revoked_at is not null or binding.token_fingerprint<>fingerprint) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_installation_id,p_app_variant,encode(fingerprint,'hex'))::text,'sha256');
  prior:=private.publication_replay(actor,'register_installation',p_idempotency_key,payload_hash);
  if prior is not null then
    if binding.account_id is distinct from actor or binding.revoked_at is not null or binding.generation<>(prior->>'version')::bigint then
      raise exception using errcode='PT409',message='INSTALLATION_GENERATION_CONFLICT';
    end if;
    return prior;
  end if;
  if binding.id is null then
    insert into private.device_installations(account_id,installation_id,app_variant,fcm_token,token_fingerprint)
    values(actor,p_installation_id,p_app_variant,p_fcm_token,fingerprint) returning * into binding;
  else
    update private.device_installations set account_id=actor,fcm_token=p_fcm_token,token_fingerprint=fingerprint,
      last_seen_at=clock_timestamp(),revoked_at=null,generation=generation+
         case when account_id<>actor or token_fingerprint is distinct from fingerprint or revoked_at is not null then 1 else 0 end
      where id=binding.id returning * into binding;
  end if;
  return private.publication_record(actor,'register_installation',p_idempotency_key,payload_hash,binding.id,'active',binding.generation,null,null,null);
exception when unique_violation then raise exception using errcode='PT409',message='INSTALLATION_CONFLICT';
end $$;

create function api.revoke_installation(p_installation_id uuid,p_app_variant text,p_expected_generation bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); binding private.device_installations; prior jsonb; payload_hash bytea;
begin
  perform id from private.accounts where id=actor for update;
  actor:=private.communication_actor();
  select * into binding from private.device_installations where app_variant=p_app_variant and installation_id=p_installation_id and account_id=actor for update;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_installation_id,p_app_variant,p_expected_generation)::text,'sha256');
  prior:=private.publication_replay(actor,'revoke_installation',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  if binding.generation is distinct from p_expected_generation then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if binding.revoked_at is null then
    update private.device_installations set revoked_at=clock_timestamp(),fcm_token=null,token_fingerprint=null,generation=generation+1
      where id=binding.id returning * into binding;
  end if;
  return private.publication_record(actor,'revoke_installation',p_idempotency_key,payload_hash,binding.id,'revoked',binding.generation,null,null,null);
end $$;

create function api.claim_notification_outbox(p_limit integer default 20) returns setof jsonb
language plpgsql security definer set search_path='' as $$
declare now_at timestamptz:=clock_timestamp();
begin
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  with exhausted as (
    select id from private.notification_outbox where state='leased' and claim_until<=now_at and attempts=8
    order by claim_until,id limit p_limit for update skip locked
  )
  update private.notification_outbox o set state='terminal',claim_until=null,lease_id=null,last_error_code='lease_exhausted'
  from exhausted e where o.id=e.id;
  return query
    with claimable as (
      select id from private.notification_outbox where attempts<8
        and ((state='pending' and available_at<=now_at) or (state='leased' and claim_until<=now_at))
      order by available_at,id limit p_limit for update skip locked
    )
    update private.notification_outbox o set state='leased',attempts=attempts+1,
      claim_until=now_at+interval '60 seconds',lease_id=gen_random_uuid()
    from claimable c where o.id=c.id
    returning jsonb_build_object('id',o.id,'lease_id',o.lease_id,'claim_until',o.claim_until,
      'notification_id',o.notification_id,'attempts',o.attempts);
end $$;

create function api.get_notification_delivery(p_outbox_id uuid,p_lease_id uuid,p_app_variant text) returns setof jsonb
language sql stable security definer set search_path='' as $$
  select jsonb_build_object('notification_id',n.id,'event_id',n.event_id,'kind',n.kind,
    'installation_id',i.id,'generation',i.generation,'token',i.fcm_token)
  from private.notification_outbox o join private.notifications n on n.id=o.notification_id
  join private.accounts a on a.id=n.account_id and a.status='active'
  join private.device_installations i on i.account_id=n.account_id and i.revoked_at is null and i.app_variant=p_app_variant
  where o.id=p_outbox_id and o.lease_id=p_lease_id and o.state='leased' and o.claim_until>statement_timestamp()
$$;
create function api.finish_notification_outbox(p_outbox_id uuid,p_lease_id uuid,p_outcome text) returns boolean
language plpgsql security definer set search_path='' as $$
begin
  if coalesce(p_outcome,'') not in ('sent','retryable','permanent','no_installations') then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  update private.notification_outbox set
    state=case when p_outcome='sent' then 'sent' when p_outcome='retryable' and attempts<8 then 'pending' else 'terminal' end,
    available_at=case when p_outcome='retryable' then clock_timestamp()+make_interval(secs=>power(2,attempts)*5+random()*5) else available_at end,
    claim_until=null,lease_id=null,last_error_code=nullif(p_outcome,'sent'),
    sent_at=case when p_outcome='sent' then clock_timestamp() end
  where id=p_outbox_id and lease_id=p_lease_id and state='leased' and claim_until>clock_timestamp();
  return found;
end $$;
create function api.invalidate_installation(p_id uuid,p_generation bigint,p_token text) returns boolean
language plpgsql security definer set search_path='' as $$
begin
  update private.device_installations set revoked_at=clock_timestamp(),generation=generation+1,fcm_token=null,token_fingerprint=null
    where id=p_id and generation=p_generation and revoked_at is null and token_fingerprint=extensions.digest(p_token,'sha256');
  return found;
end $$;

grant execute on function api.list_my_notifications(timestamptz,uuid,integer),api.mark_notification_read(uuid),
 api.register_installation(uuid,text,text,uuid),api.revoke_installation(uuid,text,bigint,uuid) to authenticated;
grant execute on function api.claim_notification_outbox(integer),api.get_notification_delivery(uuid,uuid,text),
 api.finish_notification_outbox(uuid,uuid,text),api.invalidate_installation(uuid,bigint,text) to service_role;
reset role;
revoke create on schema private,api from rentora_communication;
revoke rentora_communication,rentora_publication,rentora_identity_read,rentora_property_read from current_user;
notify pgrst,'reload schema';
commit;
