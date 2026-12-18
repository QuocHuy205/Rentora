begin;
grant rentora_tenancy,rentora_publication to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy,rentora_publication;
alter table private.media_assets drop constraint media_assets_scope;
alter table private.media_assets add constraint media_assets_scope check(
 (purpose='avatar' and bucket_id='profile-media' and property_id is null and listing_id is null and tenancy_id is null and declared_mime<>'application/pdf')
 or (purpose='listing_photo' and bucket_id='listing-media' and property_id is not null and listing_id is not null and tenancy_id is null and declared_mime<>'application/pdf')
 or (purpose='report_evidence' and bucket_id='moderation-media' and property_id is not null and listing_id is not null and tenancy_id is null)
 or (purpose='verification_evidence' and bucket_id='moderation-media' and property_id is not null and tenancy_id is null)
 or (purpose in ('agreement_evidence','handover_evidence','payment_proof','maintenance_evidence','renewal_evidence','checkout_evidence','settlement_evidence')
     and bucket_id='moderation-media' and property_id is not null and listing_id is null and tenancy_id is not null));
grant select(can_manage_finances) on private.property_memberships to rentora_tenancy;
grant select(tenancy_id,evidence_asset_id,status) on private.settlements to rentora_tenancy;
create policy tenancy_evidence_attached on private.settlements for select to rentora_tenancy using(evidence_asset_id is not null);
create policy finance_settlement_asset on private.media_assets for select to rentora_finance using(purpose='settlement_evidence');

set local role rentora_tenancy;
create function private.operations_purpose(p_purpose text) returns boolean language sql immutable set search_path='' as $$
  select coalesce(p_purpose in ('maintenance_evidence','renewal_evidence','checkout_evidence','settlement_evidence'),false)
$$;
create function private.operations_media_write_allowed(p_tenancy uuid,p_property uuid,p_purpose text,p_actor uuid) returns boolean
language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.tenancies t join private.properties p on p.id=t.property_id and p.status<>'archived'
    join private.accounts a on a.id=p_actor and a.status='active'
    left join private.property_memberships m on m.property_id=t.property_id and m.account_id=p_actor and m.status='active'
    where t.id=p_tenancy and t.property_id=p_property and case p_purpose
      when 'maintenance_evidence' then
        (t.status in ('active','ending') and t.tenant_account_id=p_actor) or
        (coalesce(m.can_manage_rooms,false) and t.status in ('active','ending','ended'))
      when 'renewal_evidence' then t.status='active' and t.tenant_account_id is null and coalesce(m.can_manage_rooms,false)
      when 'checkout_evidence' then t.status='ending' and t.tenant_account_id is null and coalesce(m.can_manage_rooms,false)
      when 'settlement_evidence' then t.status='ended' and t.tenant_account_id is null and coalesce(m.can_manage_finances,false)
      else false end)
$$;
create function api.begin_operations_evidence(p_tenancy_id uuid,p_purpose text,p_mime text,p_bytes integer,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies; actor uuid:=private.tenancy_actor(); a private.media_assets; hash bytea; prior jsonb;
begin
  if not private.operations_purpose(p_purpose) or coalesce(p_mime,'') not in ('image/png','image/jpeg','application/pdf')
    or p_bytes is null or p_bytes not between 1 and 5242880 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select * into t from private.tenancies where id=p_tenancy_id;
  if not private.operations_media_write_allowed(t.id,t.property_id,p_purpose,actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  select * into strict t from private.tenancies where id=p_tenancy_id for update;
  actor:=private.tenancy_actor_lock();
  if not private.operations_media_write_allowed(t.id,t.property_id,p_purpose,actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform pg_advisory_xact_lock(hashtextextended('upload-quota:'||actor::text,0));
  hash:=extensions.digest(jsonb_build_array(t.id,p_purpose,p_mime,p_bytes)::text,'sha256');
  prior:=private.publication_replay(actor,'begin_operations_evidence',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if private.tenancy_upload_quota_count(actor)>=20 then raise exception using errcode='PT429',message='UPLOAD_QUOTA'; end if;
  insert into private.media_assets(uploader_account_id,purpose,property_id,tenancy_id,bucket_id,declared_mime,declared_bytes,expires_at)
    values(actor,p_purpose,t.property_id,t.id,'moderation-media',p_mime,p_bytes,clock_timestamp()+interval '24 hours') returning * into a;
  return private.tenancy_receipt(actor,'begin_operations_evidence',p_idempotency_key,hash,a.id,'staged',t.version,t.property_id,t.room_id,'media',
    jsonb_build_object('bucket_id',a.bucket_id,'object_name','staged/'||a.id::text,'expires_at',a.expires_at));
end $$;
create function private.authorize_operations_media_read(p_asset uuid) returns boolean language plpgsql security definer set search_path='' as $$
declare t private.tenancies; a private.media_assets; ok boolean; actor uuid:=private.current_account_id();
begin
  select * into a from private.media_assets where id=p_asset and tenancy_id is not null and state='ready';
  if not found or actor is null then return false; end if;
  select * into t from private.tenancies where id=a.tenancy_id;
  if a.purpose='settlement_evidence' then
    if t.tenant_account_id is distinct from actor and not private.is_property_member(t.property_id,'finance') then return false; end if;
    ok:=exists(select 1 from private.settlements s where s.tenancy_id=t.id and s.evidence_asset_id=a.id and s.status='finalized');
  else
    if private.tenancy_side(t.property_id,t.tenant_account_id) is null then return false; end if;
    ok:=case a.purpose
      when 'maintenance_evidence' then exists(select 1 from private.maintenance_timeline e where e.tenancy_id=t.id and e.evidence_asset_id=a.id)
      when 'renewal_evidence' then exists(select 1 from private.agreement_acceptances v where v.tenancy_id=t.id and v.evidence_asset_id=a.id)
      when 'checkout_evidence' then exists(select 1 from private.move_out_confirmations c where c.tenancy_id=t.id and c.evidence_asset_id=a.id)
      else false end;
  end if;
  if not ok then return false; end if;
  perform private.tenancy_audit(actor,'read_operations_evidence',actor,t.version,gen_random_uuid(),t.property_id,t.room_id,'media',a.id);
  return true;
end $$;
grant execute on function private.operations_purpose(text),private.operations_media_write_allowed(uuid,uuid,text,uuid),
 private.authorize_operations_media_read(uuid) to rentora_publication;
grant execute on function api.begin_operations_evidence(uuid,text,text,integer,uuid) to authenticated;
reset role;

set local role rentora_publication;
alter function private.media_write_allowed(private.media_assets,uuid) rename to prior_operations_media_write;
create function private.media_write_allowed(p_asset private.media_assets,p_actor uuid) returns boolean language sql stable set search_path='' as $$
  select case when private.operations_purpose(p_asset.purpose) then p_actor=p_asset.uploader_account_id
    and private.operations_media_write_allowed(p_asset.tenancy_id,p_asset.property_id,p_asset.purpose,p_actor)
    else private.prior_operations_media_write(p_asset,p_actor) end
$$;
alter function api.authorize_media_read(uuid) set schema private;
alter function private.authorize_media_read(uuid) rename to authorize_prior_operations_media;
revoke all on function private.authorize_prior_operations_media(uuid) from public,anon,authenticated;
create function api.authorize_media_read(p_asset_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
begin
  if exists(select 1 from private.media_assets where id=p_asset_id and private.operations_purpose(purpose)) then
    return private.authorize_operations_media_read(p_asset_id);
  end if;
  return private.authorize_prior_operations_media(p_asset_id);
end $$;
grant execute on function api.authorize_media_read(uuid) to anon,authenticated;
reset role;
revoke create on schema private,api from rentora_tenancy,rentora_publication;
revoke rentora_tenancy,rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
