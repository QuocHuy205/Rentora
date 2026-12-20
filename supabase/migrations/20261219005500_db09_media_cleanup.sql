begin;
grant rentora_publication to current_user with set true,inherit false;
grant create on schema api,private to rentora_publication;
alter table private.media_assets
  add column finalize_lease_id uuid,
  add column finalize_until timestamptz,
  add column cleanup_lease_id uuid,
  add column cleanup_until timestamptz,
  add column original_deleted_at timestamptz,
  add constraint media_worker_lease_integrity check(
    (finalize_lease_id is null)=(finalize_until is null) and
    (cleanup_lease_id is null)=(cleanup_until is null) and
    (finalize_lease_id is null or cleanup_lease_id is null));
grant update(finalize_lease_id,finalize_until,cleanup_lease_id,cleanup_until,original_deleted_at)
  on private.media_assets to rentora_publication;
create index media_cleanup_due on private.media_assets(expires_at,id)
  where state='rejected' or state='staged' or (state='ready' and original_deleted_at is null);

set local role rentora_publication;
alter function api.complete_media(uuid,uuid,text,integer,text,boolean) set schema private;
revoke all on function private.complete_media(uuid,uuid,text,integer,text,boolean) from public,anon,authenticated,service_role;

create function api.claim_media_finalize(p_asset_id uuid,p_actor uuid) returns uuid
language plpgsql security definer set search_path='' as $$
declare asset private.media_assets; room uuid;
begin
  select * into asset from private.media_assets where id=p_asset_id;
  if not found or not private.media_write_allowed(asset,p_actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select room_id into room from private.listings where id=asset.listing_id;
  if asset.property_id is not null then perform private.publication_lock(asset.property_id,room); end if;
  select * into asset from private.media_assets where id=p_asset_id for update;
  if not private.media_write_allowed(asset,p_actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if asset.state='ready' then return null; end if;
  if asset.state<>'staged' or asset.expires_at<=clock_timestamp() or asset.cleanup_lease_id is not null
    or asset.finalize_until>clock_timestamp() then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  update private.media_assets set finalize_lease_id=gen_random_uuid(),finalize_until=clock_timestamp()+interval '120 seconds'
    where id=p_asset_id returning finalize_lease_id into asset.finalize_lease_id;
  return asset.finalize_lease_id;
end $$;
create function api.release_media_finalize(p_asset_id uuid,p_lease_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
begin
  update private.media_assets set finalize_lease_id=null,finalize_until=null
    where id=p_asset_id and finalize_lease_id=p_lease_id;
  return found;
end $$;
create function api.complete_media(p_asset_id uuid,p_actor uuid,p_ready_mime text,p_ready_bytes integer,p_sha256 text,p_rejected boolean,p_lease_id uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare asset private.media_assets; room uuid; result jsonb;
begin
  select * into asset from private.media_assets where id=p_asset_id;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select room_id into room from private.listings where id=asset.listing_id;
  if asset.property_id is not null then perform private.publication_lock(asset.property_id,room); end if;
  select * into asset from private.media_assets where id=p_asset_id for update;
  if p_lease_id is null or asset.finalize_lease_id is distinct from p_lease_id or asset.finalize_until<=clock_timestamp()
    or asset.expires_at<=clock_timestamp() then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  result:=private.complete_media(p_asset_id,p_actor,p_ready_mime,p_ready_bytes,p_sha256,p_rejected);
  update private.media_assets set finalize_lease_id=null,finalize_until=null where id=p_asset_id;
  return result;
end $$;

create function api.claim_media_cleanup(p_limit integer) returns setof jsonb
language plpgsql security definer set search_path='' as $$
declare cutoff timestamptz:=clock_timestamp();
begin
  if p_limit is null or p_limit not between 1 and 20 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  return query with candidates as (
    select id from private.media_assets where
      (state='rejected' or (state='staged' and expires_at<=cutoff) or (state='ready' and original_deleted_at is null))
      and (finalize_until is null or finalize_until<=cutoff) and (cleanup_until is null or cleanup_until<=cutoff)
    order by expires_at,id limit p_limit for update skip locked
  )
  update private.media_assets a set cleanup_lease_id=gen_random_uuid(),cleanup_until=cutoff+interval '120 seconds',
    finalize_lease_id=null,finalize_until=null from candidates c where a.id=c.id
  returning jsonb_build_object('id',a.id,'bucket',a.bucket_id,'lease_id',a.cleanup_lease_id,'ready',a.state='ready');
end $$;

create function api.finish_media_cleanup(p_asset_id uuid,p_lease_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
begin
  update private.media_assets set state=case when state='ready' then state else 'deleted' end,
    original_deleted_at=clock_timestamp(),cleanup_lease_id=null,cleanup_until=null
    where id=p_asset_id and cleanup_lease_id=p_lease_id and cleanup_until>clock_timestamp()
      and (state in ('rejected','ready') or (state='staged' and expires_at<=clock_timestamp()));
  return found;
end $$;
revoke all on function api.claim_media_finalize(uuid,uuid),api.release_media_finalize(uuid,uuid),
  api.complete_media(uuid,uuid,text,integer,text,boolean,uuid),api.claim_media_cleanup(integer),api.finish_media_cleanup(uuid,uuid)
  from public,anon,authenticated,service_role;
grant execute on function api.claim_media_finalize(uuid,uuid),api.release_media_finalize(uuid,uuid),
  api.complete_media(uuid,uuid,text,integer,text,boolean,uuid),api.claim_media_cleanup(integer),api.finish_media_cleanup(uuid,uuid) to service_role;
reset role;
revoke create on schema api,private from rentora_publication;
revoke rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
