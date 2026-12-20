begin;
create role rentora_publication nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant rentora_publication,rentora_identity_read,rentora_property_read to current_user with set true,inherit false;
grant usage on schema api,private,extensions to rentora_publication;
grant execute on function extensions.digest(text,text) to rentora_publication;
grant execute on function private.property_aal2() to rentora_publication;
set local role rentora_identity_read;
grant execute on function private.current_account_id() to rentora_publication;
reset role;
set local role rentora_property_read;
grant execute on function private.is_property_member(uuid,text) to rentora_publication;
reset role;
revoke rentora_identity_read,rentora_property_read from current_user;

create table private.listings (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  room_id uuid not null,
  created_by uuid not null references private.accounts(id) on delete restrict,
  title text not null check(length(btrim(title)) between 1 and 150),
  description text not null check(length(description)<=4000),
  rent_vnd bigint not null check(rent_vnd between 1 and 1000000000000),
  deposit_vnd bigint not null check(deposit_vnd between 0 and 1000000000000),
  available_from_on date,
  status text not null default 'draft' check(status in ('draft','in_review','published','paused','expired','rejected','removed','archived')),
  published_at timestamptz,
  expires_at timestamptz,
  version bigint not null default 1 check(version>0),
  content_revision bigint not null default 1 check(content_revision>0),
  content_hash bytea not null check(octet_length(content_hash)=32),
  created_at timestamptz not null default statement_timestamp(),
  updated_at timestamptz not null default statement_timestamp(),
  foreign key(property_id,room_id) references private.rooms(property_id,id) on delete restrict,
  unique(property_id,id),
  check(status<>'published' or (published_at is not null and expires_at is not null and expires_at>published_at))
);
create unique index listing_one_published on private.listings(room_id) where status='published';
create index listing_scope on private.listings(property_id,room_id,id);
create index listing_public_newest on private.listings(published_at desc,id desc) where status='published';
create index listing_public_rent on private.listings(rent_vnd,id) where status='published';

create table private.listing_fees (
  listing_id uuid not null references private.listings(id) on delete restrict,
  position smallint not null check(position between 1 and 20),
  kind text not null check(kind in ('electricity','water','service','other')),
  label text not null check(length(btrim(label)) between 1 and 100),
  cadence text not null check(cadence in ('monthly','once')),
  pricing_mode text not null check(pricing_mode in ('fixed','per_use','per_person','unknown')),
  amount_vnd bigint check(amount_vnd between 0 and 1000000000000),
  unit_label text check(length(btrim(unit_label)) between 1 and 32),
  primary key(listing_id,position),
  check((pricing_mode='unknown')=(amount_vnd is null)),
  check(pricing_mode not in ('per_use','per_person') or unit_label is not null)
);
create table private.listing_amenities (
  listing_id uuid not null references private.listings(id) on delete restrict,
  amenity_code text not null references private.amenities(code) on delete restrict,
  primary key(listing_id,amenity_code)
);
create table private.media_assets (
  id uuid primary key default gen_random_uuid(),
  uploader_account_id uuid not null references private.accounts(id) on delete restrict,
  purpose text not null check(purpose in ('listing_photo','avatar','report_evidence','verification_evidence')),
  property_id uuid references private.properties(id) on delete restrict,
  listing_id uuid,
  bucket_id text not null check(bucket_id in ('listing-media','moderation-media','profile-media')),
  declared_mime text not null check(declared_mime in ('image/png','image/jpeg','application/pdf')),
  declared_bytes integer not null check(declared_bytes between 1 and 5242880),
  state text not null default 'staged' check(state in ('staged','ready','rejected','deleted')),
  expires_at timestamptz not null,
  ready_mime text check(ready_mime in ('image/png','image/jpeg','application/pdf')),
  ready_bytes integer check(ready_bytes between 1 and 5242880),
  sha256 bytea check(octet_length(sha256)=32),
  created_at timestamptz not null default statement_timestamp(),
  foreign key(property_id,listing_id) references private.listings(property_id,id) on delete restrict,
  unique(listing_id,id),
  check(state<>'ready' or (ready_mime is not null and ready_bytes is not null and sha256 is not null)),
  check((purpose='avatar' and bucket_id='profile-media' and property_id is null and listing_id is null and declared_mime<>'application/pdf')
     or (purpose='listing_photo' and bucket_id='listing-media' and property_id is not null and listing_id is not null and declared_mime<>'application/pdf')
     or (purpose='report_evidence' and bucket_id='moderation-media' and property_id is not null and listing_id is not null)
     or (purpose='verification_evidence' and bucket_id='moderation-media' and property_id is not null))
);
create index media_actor_quota on private.media_assets(uploader_account_id) where state<>'deleted';
create table private.listing_photos (
  listing_id uuid not null references private.listings(id) on delete restrict,
  asset_id uuid not null,
  position smallint not null check(position between 1 and 10),
  primary key(listing_id,position),
  unique(listing_id,asset_id),
  foreign key(listing_id,asset_id) references private.media_assets(listing_id,id) on delete restrict
);
create index listing_photo_asset on private.listing_photos(asset_id);
create table private.favorites (
  account_id uuid not null references private.accounts(id) on delete restrict,
  listing_id uuid not null references private.listings(id) on delete restrict,
  created_at timestamptz not null default statement_timestamp(),
  primary key(account_id,listing_id)
);

-- Provisioned by the service/admin. A system role alone provides no property scope.
create table private.moderation_scopes (
  account_id uuid not null references private.accounts(id) on delete restrict,
  property_id uuid not null references private.properties(id) on delete restrict,
  revoked_at timestamptz,
  primary key(account_id,property_id)
);
create table private.reports (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  listing_id uuid not null,
  reporter_id uuid not null references private.accounts(id) on delete restrict,
  reason_code text not null check(reason_code in ('price','content','availability','fraud','other')),
  note text check(length(note)<=1000),
  evidence_asset_id uuid unique references private.media_assets(id) on delete restrict,
  status text not null default 'submitted' check(status in ('submitted','in_review','resolved','dismissed')),
  assigned_to uuid references private.accounts(id) on delete restrict,
  closed_at timestamptz,
  version bigint not null default 1,
  created_at timestamptz not null default statement_timestamp(),
  foreign key(property_id,listing_id) references private.listings(property_id,id) on delete restrict
);
create unique index report_open_unique on private.reports(reporter_id,listing_id,reason_code) where status in ('submitted','in_review');
create table private.verification_cases (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null references private.properties(id) on delete restrict,
  listing_id uuid,
  listing_content_revision bigint,
  subject_account_id uuid not null references private.accounts(id) on delete restrict,
  owner_membership_id uuid not null,
  submitted_by uuid not null references private.accounts(id) on delete restrict,
  evidence_asset_id uuid not null unique references private.media_assets(id) on delete restrict,
  note text check(length(note)<=1000),
  scope text not null check(scope in ('host','listing')),
  state text not null default 'pending' check(state in ('pending','verified','rejected','expired','revoked')),
  expires_at timestamptz,
  decided_by uuid references private.accounts(id) on delete restrict,
  decided_at timestamptz,
  version bigint not null default 1,
  created_at timestamptz not null default statement_timestamp(),
  foreign key(property_id,listing_id) references private.listings(property_id,id) on delete restrict,
  foreign key(property_id,owner_membership_id) references private.property_memberships(property_id,id) on delete restrict,
  check((scope='listing')=(listing_id is not null) and (listing_id is null)=(listing_content_revision is null)),
  check(state<>'verified' or (expires_at is not null and decided_at is not null and expires_at>decided_at))
);
create unique index verification_host_pending on private.verification_cases(property_id) where scope='host' and state='pending';
create unique index verification_listing_pending on private.verification_cases(listing_id) where scope='listing' and state='pending';
create index verification_badge on private.verification_cases(property_id,scope,expires_at) where state='verified';
create table private.moderation_decisions (
  id uuid primary key default gen_random_uuid(),
  actor_account_id uuid not null references private.accounts(id) on delete restrict,
  listing_id uuid references private.listings(id) on delete restrict,
  report_id uuid references private.reports(id) on delete restrict,
  verification_case_id uuid references private.verification_cases(id) on delete restrict,
  action text not null,
  reason_code text not null,
  internal_note text check(length(internal_note)<=1000),
  resolved_at timestamptz not null default statement_timestamp(),
  check(num_nonnulls(listing_id,report_id,verification_case_id)=1)
);
create trigger moderation_decisions_immutable before update or delete on private.moderation_decisions
  for each row execute function private.deny_audit_mutation();

alter table private.operation_keys drop constraint operation_keys_operation_check;
alter table private.operation_keys add constraint operation_keys_operation_check check(operation in
 ('upsert_profile','request_account_deletion','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar'));
alter table private.audit_events drop constraint audit_events_action_check;
alter table private.audit_events add constraint audit_events_action_check check(action in
 ('account_created','profile_updated','account_deletion_requested','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar','expire_listing','finalize_media','read_moderation_evidence'));
alter table private.audit_events drop constraint audit_events_resource_kind_check;
alter table private.audit_events add constraint audit_events_resource_kind_check check(resource_kind in
 ('property','room','membership','transfer','listing','report','verification','media'));

-- Runtime access is through fixed, qualified policy functions owned by the
-- NOLOGIN role. Client roles get neither table ACLs nor this role's membership.
do $$
declare t text;
begin
  foreach t in array array['listings','listing_fees','listing_amenities','media_assets','listing_photos','favorites','moderation_scopes','reports','verification_cases','moderation_decisions'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated',t);
    execute format('grant select on private.%I to rentora_publication',t);
    execute format('create policy publication_read on private.%I for select to rentora_publication using(true)',t);
  end loop;
  foreach t in array array['listings','listing_fees','listing_amenities','media_assets','listing_photos','favorites','reports','verification_cases','moderation_decisions'] loop
    execute format('grant insert on private.%I to rentora_publication',t);
    execute format('create policy publication_insert on private.%I for insert to rentora_publication with check(true)',t);
  end loop;
  foreach t in array array['listings','media_assets','reports','verification_cases'] loop
    execute format('grant update on private.%I to rentora_publication',t);
    execute format('create policy publication_update on private.%I for update to rentora_publication using(true) with check(true)',t);
  end loop;
  foreach t in array array['listing_fees','listing_amenities','listing_photos','favorites'] loop
    execute format('grant delete on private.%I to rentora_publication',t);
    execute format('create policy publication_delete on private.%I for delete to rentora_publication using(true)',t);
  end loop;
end $$;
grant select on private.properties,private.property_memberships,private.rooms,private.areas,private.amenities,private.system_role_assignments to rentora_publication;
grant select(id,status) on private.accounts to rentora_publication;
grant select(account_id,avatar_asset_id) on private.profiles to rentora_publication;
create policy publication_read on private.accounts for select to rentora_publication using(true);
create policy publication_read on private.profiles for select to rentora_publication using(true);
create policy publication_read on private.system_role_assignments for select to rentora_publication using(true);
create policy publication_read on private.areas for select to rentora_publication using(true);
create policy publication_read on private.amenities for select to rentora_publication using(true);
do $$
declare t text;
begin
  foreach t in array array['properties','property_memberships','rooms'] loop
    execute format('grant update(id) on private.%I to rentora_publication',t);
    execute format('create policy publication_read on private.%I for select to rentora_publication using(true)',t);
    -- Row-lock rights only. UPDATE is denied by WITH CHECK and no other columns are granted.
    execute format('create policy publication_lock on private.%I for update to rentora_publication using(true) with check(false)',t);
  end loop;
end $$;
grant select,insert on private.operation_keys to rentora_publication;
grant insert on private.audit_events to rentora_publication;
create policy publication_key_read on private.operation_keys for select to rentora_publication using(actor_account_id=private.current_account_id());
create policy publication_key_insert on private.operation_keys for insert to rentora_publication with check(actor_account_id=private.current_account_id());
create policy publication_audit on private.audit_events for insert to rentora_publication with check(action in
 ('save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','expire_listing','finalize_media','read_moderation_evidence'));
revoke rentora_publication from current_user;
commit;
