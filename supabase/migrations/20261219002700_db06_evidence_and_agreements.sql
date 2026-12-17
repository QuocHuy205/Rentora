begin;
grant rentora_tenancy,rentora_publication to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy,rentora_publication;
alter table private.media_assets add column tenancy_id uuid,
  add constraint media_tenancy_scope foreign key(property_id,tenancy_id) references private.tenancies(property_id,id),
  add constraint media_tenancy_id_unique unique(tenancy_id,id);
alter table private.media_assets drop constraint media_assets_check1,drop constraint media_assets_purpose_check;
alter table private.media_assets add constraint media_assets_scope check(
 (purpose='avatar' and bucket_id='profile-media' and property_id is null and listing_id is null and tenancy_id is null and declared_mime<>'application/pdf')
 or (purpose='listing_photo' and bucket_id='listing-media' and property_id is not null and listing_id is not null and tenancy_id is null and declared_mime<>'application/pdf')
 or (purpose='report_evidence' and bucket_id='moderation-media' and property_id is not null and listing_id is not null and tenancy_id is null)
 or (purpose='verification_evidence' and bucket_id='moderation-media' and property_id is not null and tenancy_id is null)
 or (purpose in ('agreement_evidence','handover_evidence') and bucket_id='moderation-media'
     and property_id is not null and listing_id is null and tenancy_id is not null));
grant select on private.media_assets to rentora_tenancy;
grant insert(uploader_account_id,purpose,property_id,tenancy_id,bucket_id,declared_mime,declared_bytes,expires_at) on private.media_assets to rentora_tenancy;
create policy tenancy_evidence_read on private.media_assets for select to rentora_tenancy using(tenancy_id is not null);
create policy tenancy_evidence_intent on private.media_assets for insert to rentora_tenancy with check(
  tenancy_id is not null and uploader_account_id=private.current_account_id() and state='staged');
grant select(can_manage_rooms) on private.property_memberships to rentora_tenancy;
create table private.agreement_acceptances (
  agreement_version_id uuid not null,
  tenancy_id uuid not null,
  side text not null check(side in ('host','tenant')),
  actor_account_id uuid not null references private.accounts(id),
  method text not null check(method in ('online','recorded_external')),
  evidence_asset_id uuid unique,
  accepted_at timestamptz not null default clock_timestamp(),
  terms_hash bytea not null check(octet_length(terms_hash)=32),
  primary key(agreement_version_id,side),
  foreign key(tenancy_id,agreement_version_id) references private.agreement_versions(tenancy_id,id),
  foreign key(tenancy_id,evidence_asset_id) references private.media_assets(tenancy_id,id),
  check((method='recorded_external')=(evidence_asset_id is not null)),
  check(method<>'recorded_external' or side='tenant')
);
create trigger agreement_acceptance_immutable before update or delete on private.agreement_acceptances
 for each row execute function private.deny_audit_mutation();
alter table private.agreement_acceptances enable row level security;
revoke all on private.agreement_acceptances from public,anon,authenticated,service_role;
grant select,insert on private.agreement_acceptances to rentora_tenancy;
create policy tenancy_read on private.agreement_acceptances for select to rentora_tenancy using(true);
create policy tenancy_insert on private.agreement_acceptances for insert to rentora_tenancy with check(actor_account_id=private.current_account_id());

set local role rentora_tenancy;
create function private.tenancy_media_write_allowed(p_tenancy uuid,p_property uuid,p_actor uuid) returns boolean
language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.tenancies t
    join private.property_memberships m on m.property_id=t.property_id and m.account_id=p_actor and m.status='active' and m.can_manage_rooms
    join private.properties p on p.id=t.property_id and p.status='active'
    where t.id=p_tenancy and t.property_id=p_property and t.status in ('pending_terms','pending_handover'))
$$;
grant execute on function private.tenancy_media_write_allowed(uuid,uuid,uuid) to rentora_publication;
create function api.begin_tenancy_evidence(p_tenancy_id uuid,p_purpose text,p_mime text,p_bytes integer,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  hash bytea; prior jsonb; asset private.media_assets;
begin
  if coalesce(p_purpose,'') not in ('agreement_evidence','handover_evidence') or coalesce(p_mime,'') not in ('image/png','image/jpeg','application/pdf')
    or p_bytes is null or p_bytes not between 1 and 5242880 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if not private.tenancy_media_write_allowed(t.id,t.property_id,actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform pg_advisory_xact_lock(hashtextextended('upload-quota:'||actor::text,0));
  hash:=extensions.digest(jsonb_build_array(t.id,p_purpose,p_mime,p_bytes)::text,'sha256');
  prior:=private.publication_replay(actor,'begin_tenancy_evidence',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if private.tenancy_upload_quota_count(actor)>=20 then raise exception using errcode='PT429',message='UPLOAD_QUOTA'; end if;
  insert into private.media_assets(uploader_account_id,purpose,property_id,tenancy_id,bucket_id,declared_mime,declared_bytes,expires_at)
    values(actor,p_purpose,t.property_id,t.id,'moderation-media',p_mime,p_bytes,clock_timestamp()+interval '24 hours') returning * into asset;
  return private.tenancy_receipt(actor,'begin_tenancy_evidence',p_idempotency_key,hash,asset.id,'staged',1,t.property_id,t.room_id,'media',
    jsonb_build_object('bucket_id',asset.bucket_id,'object_name','staged/'||asset.id::text,'expires_at',asset.expires_at));
end $$;
create function private.ready_tenancy_evidence(p_id uuid,p_tenancy uuid,p_actor uuid,p_purpose text) returns boolean
language sql stable set search_path='' as $$
  select exists(select 1 from private.media_assets where id=p_id and tenancy_id=p_tenancy and uploader_account_id=p_actor
       and purpose=p_purpose and state='ready')
$$;

create function private.valid_initial_fee_terms(p_value jsonb) returns boolean language plpgsql immutable set search_path='' as $$
declare item jsonb;
begin
  if p_value is null or jsonb_typeof(p_value)<>'object' or p_value->'schema_version' is distinct from '1'::jsonb
    or (p_value-array['schema_version','items'])<>'{}'::jsonb or jsonb_typeof(p_value->'items') is distinct from 'array'
    or octet_length(p_value::text)>12000 then return false; end if;
  if jsonb_array_length(p_value->'items')>20 then return false; end if;
  for item in select value from jsonb_array_elements(p_value->'items') loop
    if jsonb_typeof(item)<>'object' or (item-array['kind','label','cadence','pricing_mode','amount_vnd','unit_label'])<>'{}'::jsonb
      or coalesce(item->>'kind','') not in ('electricity','water','service','other')
      or coalesce(item->>'pricing_mode','') not in ('fixed','per_use','per_person')
      or coalesce(item->>'cadence','') not in ('monthly','once')
      or jsonb_typeof(item->'label') is distinct from 'string' or length(btrim(item->>'label')) not between 1 and 100
      or jsonb_typeof(item->'amount_vnd') is distinct from 'number' or coalesce(item->>'amount_vnd','') !~ '^[0-9]{1,13}$'
      or (item ? 'unit_label' and (jsonb_typeof(item->'unit_label') is distinct from 'string' or length(btrim(item->>'unit_label')) not between 1 and 32))
      or (item->>'pricing_mode' in ('per_use','per_person') and not item ? 'unit_label') then return false; end if;
    if (item->>'amount_vnd')::numeric>1000000000000 then return false; end if;
  end loop;
  return true;
end $$;
create function api.offer_agreement(p_tenancy_id uuid,p_rent_vnd bigint,p_deposit_vnd bigint,p_billing_day smallint,
 p_fee_terms jsonb,p_terms_note text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  hash bytea; prior jsonb; hold private.room_allocations; offer private.agreement_versions; next_version int; snapshot bytea;
begin
  if p_rent_vnd is null or p_rent_vnd not between 1 and 1000000000000 or p_deposit_vnd is null or p_deposit_vnd not between 0 and 1000000000000
    or p_billing_day is null or p_billing_day not between 1 and 31 or length(p_terms_note)>2000 or not private.valid_initial_fee_terms(p_fee_terms) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  hash:=extensions.digest(jsonb_build_array(t.id,p_rent_vnd,p_deposit_vnd,p_billing_day,p_fee_terms,p_terms_note,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'offer_agreement',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if t.status<>'pending_terms' or not private.tenancy_parent_active(t.property_id,t.room_id) then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  select * into hold from private.room_allocations where tenancy_id=t.id and state='held' and hold_expires_at>clock_timestamp() for update;
  if not found then raise exception using errcode='PT409',message='HOLD_UNAVAILABLE'; end if;
  update private.agreement_versions set status='superseded' where tenancy_id=t.id and status='offered';
  select coalesce(max(version_no),0)+1 into next_version from private.agreement_versions where tenancy_id=t.id;
  snapshot:=extensions.digest(jsonb_build_array(t.id,hold.id,next_version,hold.start_on,hold.end_on,p_rent_vnd,
    p_deposit_vnd,p_billing_day,p_fee_terms,p_terms_note)::text,'sha256');
  insert into private.agreement_versions(tenancy_id,allocation_id,version_no,term_start_on,term_end_on,rent_vnd,deposit_vnd,billing_day,
     fee_terms,terms_note,terms_hash,expires_at)
    values(t.id,hold.id,next_version,hold.start_on,hold.end_on,p_rent_vnd,p_deposit_vnd,p_billing_day,p_fee_terms,p_terms_note,snapshot,hold.hold_expires_at)
    returning * into offer;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'offer_agreement',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('agreement_id',offer.id,'agreement_version',offer.version_no,'terms_hash',encode(snapshot,'hex')));
end $$;
create function private.agreement_decision(p_operation text,p_agreement_id uuid,p_terms_hash text,p_evidence uuid,p_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare actor uuid:=private.tenancy_actor(); t private.tenancies; offer private.agreement_versions; hold private.room_allocations;
  decision_side text; actor_side text; acceptance_method text:='online'; hash bytea; prior jsonb;
begin
  select * into offer from private.agreement_versions where id=p_agreement_id;
  t:=private.lock_tenancy(offer.tenancy_id);
  actor:=private.tenancy_actor();
  actor_side:=private.tenancy_side(t.property_id,t.tenant_account_id);
  decision_side:=actor_side;
  if p_operation='record_external_acceptance' then
    if actor_side<>'host' or t.tenant_account_id is not null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
    decision_side:='tenant';acceptance_method:='recorded_external';
  elsif p_operation='decline_agreement' and actor_side<>'tenant' then
    raise exception using errcode='PT403',message='FORBIDDEN';
  end if;
  hash:=extensions.digest(jsonb_build_array(p_agreement_id,p_terms_hash,p_evidence,p_version,decision_side)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,hash);
  if prior is not null then return prior; end if;
  select * into strict offer from private.agreement_versions where id=p_agreement_id for update;
  if p_terms_hash is distinct from encode(offer.terms_hash,'hex') then raise exception using errcode='PT409',message='TERMS_MISMATCH'; end if;
  if t.version is distinct from p_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if t.status<>'pending_terms' or offer.status<>'offered' or offer.expires_at<=clock_timestamp()
    or not private.tenancy_parent_active(t.property_id,t.room_id) then
    raise exception using errcode='PT409',message='OFFER_UNAVAILABLE';
  end if;
  select * into hold from private.room_allocations where id=offer.allocation_id and tenancy_id=t.id for update;
  if not found or hold.state<>'held' or hold.hold_expires_at<=clock_timestamp() then raise exception using errcode='PT409',message='HOLD_UNAVAILABLE'; end if;
  if p_operation='decline_agreement' then
    update private.agreement_versions set status='declined' where id=offer.id returning * into offer;
  else
    if acceptance_method='recorded_external' and not private.ready_tenancy_evidence(p_evidence,t.id,actor,'agreement_evidence') then
      raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
    end if;
    perform 1 from private.agreement_acceptances where agreement_version_id=offer.id and side=decision_side;
    if found then raise exception using errcode='PT409',message='SIDE_ALREADY_CONFIRMED'; end if;
    insert into private.agreement_acceptances(agreement_version_id,tenancy_id,side,actor_account_id,method,evidence_asset_id,terms_hash)
      values(offer.id,t.id,decision_side,actor,acceptance_method,p_evidence,offer.terms_hash);
    if (select count(*) from private.agreement_acceptances where agreement_version_id=offer.id)=2 then
      update private.agreement_versions set status='accepted',accepted_at=clock_timestamp() where id=offer.id returning * into offer;
      update private.room_allocations set state='confirmed',confirmed_at=clock_timestamp() where id=hold.id;
      update private.tenancies set status='pending_handover',current_agreement_version_id=offer.id where id=t.id;
    end if;
  end if;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,p_operation,p_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('agreement_id',offer.id,'agreement_status',offer.status));
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;
create function api.accept_agreement(p_agreement_version_id uuid,p_terms_hash text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
 select private.agreement_decision('accept_agreement',p_agreement_version_id,p_terms_hash,null,p_expected_version,p_idempotency_key)
$$;
create function api.decline_agreement(p_agreement_version_id uuid,p_terms_hash text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
 select private.agreement_decision('decline_agreement',p_agreement_version_id,p_terms_hash,null,p_expected_version,p_idempotency_key)
$$;
create function api.record_external_acceptance(p_agreement_version_id uuid,p_terms_hash text,p_evidence_asset_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
 select private.agreement_decision('record_external_acceptance',p_agreement_version_id,p_terms_hash,p_evidence_asset_id,p_expected_version,p_idempotency_key)
$$;
grant execute on function api.begin_tenancy_evidence(uuid,text,text,integer,uuid),api.offer_agreement(uuid,bigint,bigint,smallint,jsonb,text,bigint,uuid),
 api.accept_agreement(uuid,text,bigint,uuid),api.decline_agreement(uuid,text,bigint,uuid),api.record_external_acceptance(uuid,text,uuid,bigint,uuid) to authenticated;
reset role;

set local role rentora_publication;
create function private.tenancy_upload_quota_count(p_actor uuid) returns bigint language sql stable security definer set search_path='' as $$
  select count(*) from private.media_assets where uploader_account_id=p_actor and state<>'deleted'
$$;
grant execute on function private.tenancy_upload_quota_count(uuid) to rentora_tenancy;
create or replace function private.media_write_allowed(p_asset private.media_assets,p_actor uuid) returns boolean language sql stable set search_path='' as $$
  select p_actor is not null and p_asset.uploader_account_id=p_actor
    and exists(select 1 from private.accounts where id=p_actor and status='active')
    and case p_asset.purpose
      when 'avatar' then true
      when 'report_evidence' then private.listing_is_public(p_asset.listing_id)
      when 'agreement_evidence' then private.tenancy_media_write_allowed(p_asset.tenancy_id,p_asset.property_id,p_actor)
      when 'handover_evidence' then private.tenancy_media_write_allowed(p_asset.tenancy_id,p_asset.property_id,p_actor)
      else exists(select 1 from private.property_memberships m join private.properties p on p.id=m.property_id
        where m.property_id=p_asset.property_id and m.account_id=p_actor and m.status='active' and m.can_manage_listings and p.status<>'archived')
        and (p_asset.listing_id is null or exists(select 1 from private.listings l where l.id=p_asset.listing_id and l.status not in ('archived','removed')))
    end
$$;
reset role;
revoke create on schema private,api from rentora_tenancy,rentora_publication;
revoke rentora_tenancy,rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
