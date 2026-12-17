begin;
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values ('listing-media','listing-media',false,5242880,array['image/png','image/jpeg']),
       ('profile-media','profile-media',false,5242880,array['image/png','image/jpeg']),
       ('moderation-media','moderation-media',false,5242880,array['image/png','image/jpeg','application/pdf']);

grant rentora_publication,rentora_identity_command,rentora_property_command to current_user with set true,inherit false;
grant create on schema private,api to rentora_publication;
grant create on schema private to rentora_property_command;
set local role rentora_publication;

create function private.media_write_allowed(p_asset private.media_assets,p_actor uuid) returns boolean language sql stable set search_path='' as $$
  select p_actor is not null and p_asset.uploader_account_id=p_actor
    and exists(select 1 from private.accounts where id=p_actor and status='active')
    and case p_asset.purpose
      when 'avatar' then true
      when 'report_evidence' then private.listing_is_public(p_asset.listing_id)
      else exists(select 1 from private.property_memberships m join private.properties p on p.id=m.property_id
        where m.property_id=p_asset.property_id and m.account_id=p_actor and m.status='active' and m.can_manage_listings and p.status<>'archived')
        and (p_asset.listing_id is null or exists(select 1 from private.listings l where l.id=p_asset.listing_id and l.status not in ('archived','removed')))
    end
$$;

create function api.begin_upload(p_purpose text,p_property_id uuid,p_listing_id uuid,p_mime text,p_bytes integer,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.publication_actor(); asset private.media_assets; listing private.listings; hash bytea; result jsonb;
begin
  if p_bytes is null or p_bytes not between 1 and 5242880 or coalesce(p_mime,'') not in ('image/png','image/jpeg','application/pdf') then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  if p_listing_id is not null then
    select * into listing from private.listings where id=p_listing_id and property_id=p_property_id;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  end if;
  if (p_purpose='avatar' and (p_property_id is not null or p_listing_id is not null))
    or (p_purpose in ('listing_photo','report_evidence') and (p_property_id is null or p_listing_id is null))
    or (p_purpose='verification_evidence' and p_property_id is null)
    or coalesce(p_purpose,'') not in ('avatar','listing_photo','report_evidence','verification_evidence')
    or (p_mime='application/pdf' and p_purpose in ('avatar','listing_photo')) then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if p_property_id is not null then
    if (p_purpose='report_evidence' and not private.listing_is_public(p_listing_id))
       or (p_purpose<>'report_evidence' and not private.is_property_member(p_property_id,'listings')) then
      raise exception using errcode='PT404',message='NOT_FOUND';
    end if;
    perform private.publication_lock(p_property_id,listing.room_id);
  end if;
  actor:=private.publication_actor();
  asset.uploader_account_id:=actor;asset.property_id:=p_property_id;asset.listing_id:=p_listing_id;asset.purpose:=p_purpose;
  if not private.media_write_allowed(asset,actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  -- Reserve a bounded number of bucket-sized slots, including rejected/stale
  -- originals until the cleanup worker confirms deletion.
  perform pg_advisory_xact_lock(hashtextextended('upload-quota:'||actor::text,0));
  hash:=extensions.digest(jsonb_build_array(p_purpose,p_property_id,p_listing_id,p_mime,p_bytes)::text,'sha256');
  result:=private.publication_replay(actor,'begin_upload',p_idempotency_key,hash);
  if result is not null then
    select * into asset from private.media_assets where id=(result->>'resource_id')::uuid;
  else
    if (select count(*) from private.media_assets where uploader_account_id=actor and state<>'deleted')>=20 then
      raise exception using errcode='PT429',message='UPLOAD_QUOTA';
    end if;
    insert into private.media_assets(uploader_account_id,purpose,property_id,listing_id,bucket_id,declared_mime,declared_bytes,expires_at)
      values(actor,p_purpose,p_property_id,p_listing_id,case p_purpose when 'avatar' then 'profile-media'
        when 'listing_photo' then 'listing-media' else 'moderation-media' end,p_mime,p_bytes,statement_timestamp()+interval '24 hours') returning * into asset;
    result:=private.publication_record(actor,'begin_upload',p_idempotency_key,hash,asset.id,'staged',1,asset.property_id,'media',listing.room_id);
  end if;
  return result||jsonb_build_object('bucket_id',asset.bucket_id,'object_name','staged/'||asset.id::text,'expires_at',asset.expires_at);
end $$;

create function private.allow_media_upload(p_bucket text,p_name text) returns boolean language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.media_assets m where m.id=case when p_name ~ '^staged/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$'
    then substring(p_name from 8)::uuid end and m.bucket_id=p_bucket and m.state='staged' and m.expires_at>statement_timestamp()
    and private.media_write_allowed(m,private.current_account_id()))
$$;

create function api.media_upload_source(p_asset_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare asset private.media_assets; actor uuid:=private.publication_actor();
begin
  select * into asset from private.media_assets where id=p_asset_id;
  if not found or not private.media_write_allowed(asset,actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if asset.state not in ('staged','ready') or (asset.state='staged' and asset.expires_at<=statement_timestamp()) then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  return jsonb_build_object('id',asset.id,'actor',actor,'bucket',asset.bucket_id,'state',asset.state,
    'mime',asset.declared_mime,'bytes',asset.declared_bytes,'purpose',asset.purpose);
end $$;

create function api.complete_media(p_asset_id uuid,p_actor uuid,p_ready_mime text,p_ready_bytes integer,p_sha256 text,p_rejected boolean)
returns jsonb language plpgsql security definer set search_path='' as $$
declare asset private.media_assets; room uuid;
begin
  select * into asset from private.media_assets where id=p_asset_id;
  if not found or not private.media_write_allowed(asset,p_actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select room_id into room from private.listings where id=asset.listing_id;
  if asset.property_id is not null then perform private.publication_lock(asset.property_id,room); end if;
  select * into asset from private.media_assets where id=p_asset_id for update;
  if not private.media_write_allowed(asset,p_actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if asset.state='ready' and not p_rejected and encode(asset.sha256,'hex')=p_sha256 then
    return jsonb_build_object('resource_id',p_asset_id,'status','ready','replayed',true);
  end if;
  if asset.state<>'staged' or asset.expires_at<=statement_timestamp() then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if p_rejected is null or (not p_rejected and (p_ready_mime is distinct from asset.declared_mime or p_ready_bytes is null
    or p_ready_bytes not between 1 and 5242880 or coalesce(p_sha256,'') !~ '^[0-9a-f]{64}$')) then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  update private.media_assets set state=case when p_rejected then 'rejected' else 'ready' end,
    ready_mime=case when not p_rejected then p_ready_mime end,ready_bytes=case when not p_rejected then p_ready_bytes end,
    sha256=case when not p_rejected then decode(p_sha256,'hex') end where id=p_asset_id returning * into asset;
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values(p_actor,'finalize_media',p_actor,1,gen_random_uuid(),asset.property_id,case when asset.property_id is not null then 'media' end,
      case when asset.property_id is not null then asset.id end,room);
  return jsonb_build_object('resource_id',p_asset_id,'status',asset.state,'replayed',false);
end $$;

create function api.media_storage_target(p_asset_id uuid) returns jsonb language sql stable security definer set search_path='' as $$
  select jsonb_build_object('bucket',bucket_id,'mime',ready_mime,'purpose',purpose) from private.media_assets where id=p_asset_id and state='ready'
$$;

create function api.authorize_media_read(p_asset_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
declare asset private.media_assets; actor uuid:=private.current_account_id(); report private.reports; verification private.verification_cases;
begin
  select * into asset from private.media_assets where id=p_asset_id and state='ready';
  if not found then return false; end if;
  if asset.purpose='listing_photo' then
    return (private.listing_is_public(asset.listing_id) and exists(select 1 from private.listing_photos where asset_id=p_asset_id))
        or private.is_property_member(asset.property_id,'listings');
  elsif asset.purpose='avatar' then
    return coalesce(actor=asset.uploader_account_id,false) and exists(select 1 from private.profiles where account_id=actor and avatar_asset_id=p_asset_id);
  elsif asset.purpose='report_evidence' then
    select * into report from private.reports where evidence_asset_id=p_asset_id;
    if not found or not private.can_moderate(report.property_id,report.reporter_id)
        or (report.assigned_to is not null and report.assigned_to<>actor) or not private.property_aal2() then return false; end if;
  elsif asset.purpose='verification_evidence' then
    select * into verification from private.verification_cases where evidence_asset_id=p_asset_id;
    if not found or not private.can_moderate(verification.property_id,verification.submitted_by)
        or verification.subject_account_id=actor or not private.property_aal2() then return false; end if;
  else return false; end if;
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id)
    values(actor,'read_moderation_evidence',actor,1,gen_random_uuid(),asset.property_id,'media',asset.id);
  return true;
end $$;

create function private.owns_ready_avatar(p_asset uuid,p_account uuid) returns boolean language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.media_assets where id=p_asset and uploader_account_id=p_account and purpose='avatar' and state='ready')
$$;

create function private.close_publication_on_parent_change() returns trigger language plpgsql security definer set search_path='' as $$
declare affected_property uuid; affected_room uuid; material_changed boolean;
begin
  -- DB-03 already holds parent/membership/room locks at this point. Listing
  -- state changes share its transaction and the parent command audit.
  if tg_table_name='rooms' then
    affected_property:=new.property_id;
    affected_room:=new.id;
    material_changed:=(old.room_type,old.area_m2,old.capacity) is distinct from (new.room_type,new.area_m2,new.capacity);
  else
    affected_property:=new.id;
    material_changed:=old.area_code is distinct from new.area_code;
    if material_changed then perform id from private.rooms where property_id=affected_property order by id for update; end if;
  end if;
  if old.status is distinct from new.status and new.status<>'active' then
    update private.listings set status=case when new.status='archived' then 'archived' else 'paused' end,
      version=version+1,updated_at=statement_timestamp()
      where property_id=affected_property and (affected_room is null or room_id=affected_room)
        and (status='published' or (new.status='archived' and status<>'archived'));
  end if;
  -- Public room/area fields are live projections. They cannot bypass review
  -- when a rooms-only manager changes them through the DB-03 command.
  if material_changed then
    update private.listings set status=case when status='published' then 'in_review' else status end,
      version=version+1,content_revision=content_revision+1,updated_at=statement_timestamp()
      where property_id=affected_property and (affected_room is null or room_id=affected_room) and status not in ('archived','removed');
  end if;
  return new;
end $$;

grant execute on function api.begin_upload(text,uuid,uuid,text,integer,uuid),api.media_upload_source(uuid),private.allow_media_upload(text,text) to authenticated;
grant execute on function api.authorize_media_read(uuid) to anon,authenticated;
grant execute on function api.complete_media(uuid,uuid,text,integer,text,boolean),api.media_storage_target(uuid) to service_role;
grant execute on function private.owns_ready_avatar(uuid,uuid) to rentora_identity_command;
grant execute on function private.close_publication_on_parent_change() to postgres;
reset role;

create policy rentora_db04_staged_insert on storage.objects for insert to authenticated
  with check(storage.allow_only_operation('object.upload') and private.allow_media_upload(bucket_id,name));
-- No client SELECT/UPDATE/DELETE policy for these buckets. The restrictive
-- policies also protect them if another permissive storage policy is added.
create policy rentora_db04_no_read on storage.objects as restrictive for select to anon,authenticated
  using(bucket_id not in ('listing-media','profile-media','moderation-media'));
create policy rentora_db04_no_update on storage.objects as restrictive for update to anon,authenticated
  using(bucket_id not in ('listing-media','profile-media','moderation-media'))
  with check(bucket_id not in ('listing-media','profile-media','moderation-media'));
create policy rentora_db04_no_delete on storage.objects as restrictive for delete to anon,authenticated
  using(bucket_id not in ('listing-media','profile-media','moderation-media'));
create policy rentora_db04_bound_insert on storage.objects as restrictive for insert to anon,authenticated
  with check(bucket_id not in ('listing-media','profile-media','moderation-media')
    or (storage.allow_only_operation('object.upload') and private.allow_media_upload(bucket_id,name)));
-- The allow helper returns false without an eligible signed-in actor.
set local role rentora_publication;
grant execute on function private.allow_media_upload(text,text) to anon;
reset role;

alter table private.media_assets add constraint media_uploader_id_unique unique(uploader_account_id,id);
alter table private.profiles drop constraint profiles_avatar_asset_id_check;
alter table private.profiles add constraint profiles_avatar_scope_fk foreign key(account_id,avatar_asset_id)
  references private.media_assets(uploader_account_id,id) on delete restrict;
grant update(avatar_asset_id) on private.profiles to rentora_identity_command;
alter policy audit_command_insert on private.audit_events with check(actor_account_id=private.self_account_id()
  and target_account_id=actor_account_id and action in ('profile_updated','account_deletion_requested','set_profile_avatar'));
grant create on schema api to rentora_identity_command;
set local role rentora_identity_command;
create function api.set_profile_avatar(p_asset_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare account private.accounts; profile private.profiles; prior private.operation_keys; hash bytea; result jsonb;
begin
  select * into account from private.accounts where id=private.current_account_id() for update;
  if not found or account.status<>'active' then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  if p_expected_version is null or p_expected_version<1 or p_idempotency_key is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if p_asset_id is not null and not private.owns_ready_avatar(p_asset_id,account.id) then raise exception using errcode='PT422',message='INVALID_ATTACHMENT'; end if;
  hash:=extensions.digest(jsonb_build_array(p_asset_id,p_expected_version)::text,'sha256');
  select * into prior from private.operation_keys where actor_account_id=account.id and operation='set_profile_avatar' and key=p_idempotency_key;
  if found then
    if prior.payload_hash<>hash then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH'; end if;
    return prior.result||jsonb_build_object('replayed',true);
  end if;
  select * into strict profile from private.profiles where account_id=account.id for update;
  if profile.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  update private.profiles set avatar_asset_id=p_asset_id,version=version+1,updated_at=statement_timestamp() where account_id=account.id returning * into profile;
  result:=jsonb_build_object('resource_id',account.id,'status',profile.profile_status,'version',profile.version,'committed_at',statement_timestamp(),'replayed',false);
  insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result) values(account.id,'set_profile_avatar',p_idempotency_key,hash,result);
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
    values(account.id,'set_profile_avatar',account.id,profile.version,p_idempotency_key);
  return result;
end $$;
revoke all on function api.set_profile_avatar(uuid,bigint,uuid) from public,anon,authenticated;
grant execute on function api.set_profile_avatar(uuid,bigint,uuid) to authenticated;
reset role;
revoke create on schema api from rentora_identity_command;

-- The exact existing owner performs the forward replacement. The published
-- dependency is handled by the two triggers. Future guards stay fail closed.
set local role rentora_property_command;
create or replace function private.assert_property_archive_ready(p_property_id uuid,p_room_id uuid) returns void
language plpgsql set search_path='' as $$
begin
  if to_regclass('private.room_allocations') is not null or to_regclass('private.tenancies') is not null
     or to_regclass('private.invoices') is not null then
    raise exception using errcode='PT409',message='ARCHIVE_GUARD_UPGRADE_REQUIRED';
  end if;
end $$;
reset role;
create trigger db04_room_publication after update of status,room_type,area_m2,capacity on private.rooms for each row execute function private.close_publication_on_parent_change();
create trigger db04_property_publication after update of status,area_code on private.properties for each row execute function private.close_publication_on_parent_change();
set local role rentora_publication;
revoke execute on function private.close_publication_on_parent_change() from postgres;
reset role;
revoke create on schema private,api from rentora_publication;
revoke create on schema private from rentora_property_command;
revoke rentora_publication,rentora_identity_command,rentora_property_command from current_user;
notify pgrst,'reload schema';
commit;
