begin;
set local search_path=pg_catalog,extensions;
create role rentora_tenancy nologin noinherit nobypassrls;
grant rentora_tenancy,rentora_identity_read,rentora_property_read,rentora_publication,rentora_communication
  to current_user with set true,inherit false;
grant usage on schema private,api,extensions to rentora_tenancy;
grant execute on function extensions.digest(text,text) to rentora_tenancy;
set local role rentora_identity_read;
grant execute on function private.current_account_id() to rentora_tenancy;
reset role;
set local role rentora_property_read;
grant execute on function private.is_property_member(uuid,text) to rentora_tenancy;
reset role;
set local role rentora_publication;
grant execute on function private.publication_lock(uuid,uuid),private.publication_replay(uuid,text,uuid,bytea) to rentora_tenancy;
reset role;
set local role rentora_communication;
alter function private.enqueue_notification(uuid,uuid,text,uuid,bigint) security definer;
grant execute on function private.enqueue_notification(uuid,uuid,text,uuid,bigint) to rentora_tenancy;
reset role;

create table private.tenancy_settings (
  singleton boolean primary key default true check(singleton),
  hold_ttl interval not null check(hold_ttl>interval '0'),
  invite_ttl interval not null check(invite_ttl>interval '0')
);
insert into private.tenancy_settings values(true,interval '24 hours',interval '48 hours');
create table private.external_contacts (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null references private.properties(id),
  name text not null check(length(btrim(name)) between 1 and 100),
  phone_e164 text check(phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
  email_normalized text check(length(email_normalized)<=254 and email_normalized=lower(btrim(email_normalized))
    and email_normalized ~ '^[^@[:space:]]+@[^@[:space:]]+$'),
  archived_at timestamptz,
  version bigint not null default 1 check(version>0),
  unique(property_id,id)
);
alter table private.rental_requests add constraint rental_request_room_scope_unique unique(property_id,room_id,id);
create table private.tenancies (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  room_id uuid not null,
  source_request_id uuid unique,
  external_contact_id uuid,
  tenant_account_id uuid references private.accounts(id),
  linked_at timestamptz,
  current_agreement_version_id uuid,
  status text not null default 'pending_terms' check(status in ('pending_terms','pending_handover','active','ending','ended','canceled')),
  version bigint not null default 1 check(version>0),
  created_at timestamptz not null default clock_timestamp(),
  activated_at timestamptz,
  cancel_reason text check(length(btrim(cancel_reason)) between 1 and 500),
  unique(property_id,id),
  unique(room_id,id),
  foreign key(property_id,room_id) references private.rooms(property_id,id),
  foreign key(property_id,room_id,source_request_id) references private.rental_requests(property_id,room_id,id),
  foreign key(property_id,external_contact_id) references private.external_contacts(property_id,id),
  check(num_nonnulls(source_request_id,external_contact_id)=1),
  check(source_request_id is null or tenant_account_id is not null),
  check((tenant_account_id is null)=(linked_at is null)),
  check((status='canceled')=(cancel_reason is not null)),
  check((status in ('active','ending','ended'))=(activated_at is not null)),
  check(status not in ('pending_handover','active','ending','ended') or current_agreement_version_id is not null)
);
create index tenancy_property_page on private.tenancies(property_id,id);
create index tenancy_renter_page on private.tenancies(tenant_account_id,id);
create unique index tenancy_actual_occupancy on private.tenancies(room_id) where status in ('active','ending');
create table private.room_allocations (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null,
  room_id uuid not null,
  start_on date not null,
  end_on date not null,
  stay daterange generated always as (daterange(start_on,end_on,'[)')) stored,
  state text not null default 'held' check(state in ('held','confirmed','released','expired')),
  hold_expires_at timestamptz not null,
  confirmed_at timestamptz,
  released_at timestamptz,
  created_at timestamptz not null default clock_timestamp(),
  unique(tenancy_id,id),
  foreign key(room_id,tenancy_id) references private.tenancies(room_id,id),
  check(isfinite(start_on) and isfinite(end_on) and start_on<end_on),
  check(state<>'confirmed' or confirmed_at is not null),
  check((state in ('released','expired'))=(released_at is not null)),
  exclude using gist(room_id with =,stay with &&) where (state in ('held','confirmed'))
);
create unique index allocation_current_tenancy on private.room_allocations(tenancy_id) where state in ('held','confirmed');
create index allocation_expiry on private.room_allocations(room_id,hold_expires_at) where state='held';
create index allocation_history on private.room_allocations(tenancy_id,created_at desc,id);

do $$
declare t text;
begin
  foreach t in array array['tenancy_settings','external_contacts','tenancies','room_allocations'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select on private.%I to rentora_tenancy',t);
    execute format('create policy tenancy_read on private.%I for select to rentora_tenancy using(true)',t);
  end loop;
  foreach t in array array['external_contacts','tenancies','room_allocations'] loop
    execute format('grant insert on private.%I to rentora_tenancy',t);
    execute format('create policy tenancy_insert on private.%I for insert to rentora_tenancy with check(true)',t);
    execute format('create policy tenancy_update on private.%I for update to rentora_tenancy using(true) with check(true)',t);
  end loop;
end $$;
grant update(name,phone_e164,email_normalized,version) on private.external_contacts to rentora_tenancy;
grant update(tenant_account_id,linked_at,current_agreement_version_id,status,version,activated_at,cancel_reason) on private.tenancies to rentora_tenancy;
grant update(state,confirmed_at,released_at) on private.room_allocations to rentora_tenancy;
grant select(id,status,owner_membership_id) on private.properties to rentora_tenancy;
grant select(id,property_id,status) on private.rooms to rentora_tenancy;
grant select(id,account_id,status,property_id) on private.property_memberships to rentora_tenancy;
grant select(id,status) on private.accounts to rentora_tenancy;
grant update(id) on private.accounts to rentora_tenancy;
create policy tenancy_read on private.properties for select to rentora_tenancy using(true);
create policy tenancy_read on private.rooms for select to rentora_tenancy using(true);
create policy tenancy_read on private.property_memberships for select to rentora_tenancy using(true);
create policy tenancy_read on private.accounts for select to rentora_tenancy using(true);
create policy tenancy_lock on private.accounts for update to rentora_tenancy using(true) with check(false);
grant select(id,property_id,room_id,renter_account_id,status,expires_at,version) on private.rental_requests to rentora_tenancy;
grant update(status,version) on private.rental_requests to rentora_tenancy;
create policy tenancy_request_read on private.rental_requests for select to rentora_tenancy using(true);
create policy tenancy_request_convert on private.rental_requests for update to rentora_tenancy
  using(status='approved') with check(status='converted');
grant select,insert on private.operation_keys to rentora_tenancy;
create policy tenancy_key_read on private.operation_keys for select to rentora_tenancy using(actor_account_id=private.current_account_id());
create policy tenancy_key_insert on private.operation_keys for insert to rentora_tenancy with check(actor_account_id=private.current_account_id());
grant insert on private.audit_events to rentora_tenancy;
create policy tenancy_audit on private.audit_events for insert to rentora_tenancy with check(
  (actor_account_id=private.current_account_id() and action in ('save_external_contact','invite_tenancy_link','claim_tenancy_invite',
    'start_tenancy','rehold_tenancy','release_tenancy_hold','cancel_pre_handover','offer_agreement','accept_agreement','decline_agreement',
    'record_external_acceptance','prepare_move_in','confirm_handover','begin_tenancy_evidence','read_tenancy_evidence'))
  or (actor_account_id is null and action in ('expire_tenancy_holds','set_tenancy_invite_digest')));

alter table private.operation_keys drop constraint operation_keys_operation_check;
alter table private.operation_keys add constraint operation_keys_operation_check check(operation in
 ('upsert_profile','request_account_deletion','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar',
  'register_installation','revoke_installation','open_conversation','offer_viewing_slot','accept_viewing_slot','cancel_viewing','resolve_viewing',
  'submit_rental_request','decide_rental_request','withdraw_rental_request','submit_message_report',
  'save_external_contact','invite_tenancy_link','claim_tenancy_invite','start_tenancy','rehold_tenancy','release_tenancy_hold','cancel_pre_handover',
  'offer_agreement','accept_agreement','decline_agreement','record_external_acceptance','prepare_move_in','confirm_handover','begin_tenancy_evidence'));
alter table private.audit_events drop constraint audit_events_action_check;
alter table private.audit_events add constraint audit_events_action_check check(action in
 ('account_created','profile_updated','account_deletion_requested','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar','expire_listing','finalize_media','read_moderation_evidence',
  'mark_notification_read','register_installation','revoke_installation','open_conversation','send_message','close_conversation','offer_viewing_slot',
  'accept_viewing_slot','cancel_viewing','resolve_viewing','expire_viewing','submit_rental_request','decide_rental_request','withdraw_rental_request','expire_rental_request','submit_message_report',
  'save_external_contact','invite_tenancy_link','set_tenancy_invite_digest','claim_tenancy_invite','start_tenancy','rehold_tenancy','release_tenancy_hold','cancel_pre_handover',
  'expire_tenancy_holds','offer_agreement','accept_agreement','decline_agreement','record_external_acceptance','prepare_move_in','confirm_handover','begin_tenancy_evidence','read_tenancy_evidence'));
alter table private.audit_events drop constraint audit_events_resource_kind_check;
alter table private.audit_events add constraint audit_events_resource_kind_check check(resource_kind in
 ('property','room','membership','transfer','listing','report','verification','media','conversation','message','viewing','rental_request','contact','tenancy'));
alter table private.notifications drop constraint notifications_kind_check;
alter table private.notifications add constraint notifications_kind_check check(kind in ('message_sent','viewing_changed','rental_request_changed','tenancy_changed'));
revoke rentora_tenancy,rentora_identity_read,rentora_property_read,rentora_publication,rentora_communication from current_user;
commit;
