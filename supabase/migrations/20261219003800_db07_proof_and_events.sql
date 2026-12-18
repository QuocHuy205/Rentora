begin;
grant rentora_finance,rentora_publication,rentora_communication to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance,rentora_publication,rentora_communication;
alter table private.media_assets add column invoice_id uuid,
  add constraint proof_invoice_fk foreign key(tenancy_id,invoice_id) references private.invoices(tenancy_id,id),
  add constraint proof_invoice_unique unique(invoice_id,id),
  add constraint proof_only_invoice check((purpose='payment_proof')=(invoice_id is not null));
alter table private.media_assets drop constraint media_assets_scope;
alter table private.media_assets add constraint media_assets_scope check(
 (purpose='avatar' and bucket_id='profile-media' and property_id is null and listing_id is null and tenancy_id is null and declared_mime<>'application/pdf')
 or (purpose='listing_photo' and bucket_id='listing-media' and property_id is not null and listing_id is not null and tenancy_id is null and declared_mime<>'application/pdf')
 or (purpose='report_evidence' and bucket_id='moderation-media' and property_id is not null and listing_id is not null and tenancy_id is null)
 or (purpose='verification_evidence' and bucket_id='moderation-media' and property_id is not null and tenancy_id is null)
 or (purpose in ('agreement_evidence','handover_evidence','payment_proof') and bucket_id='moderation-media'
     and property_id is not null and listing_id is null and tenancy_id is not null));
alter table private.payment_claims add constraint payment_claim_proof_scope foreign key(invoice_id,proof_asset_id)
  references private.media_assets(invoice_id,id);
grant select on private.media_assets to rentora_finance;
grant insert(uploader_account_id,purpose,property_id,tenancy_id,invoice_id,bucket_id,declared_mime,declared_bytes,expires_at)
  on private.media_assets to rentora_finance;
create policy finance_proof_read on private.media_assets for select to rentora_finance using(invoice_id is not null);
create policy finance_proof_intent on private.media_assets for insert to rentora_finance
  with check(purpose='payment_proof' and state='staged' and uploader_account_id=private.current_account_id());
alter table private.notifications drop constraint notifications_kind_check;
alter table private.notifications add constraint notifications_kind_check check(kind in
  ('message_sent','viewing_changed','rental_request_changed','tenancy_changed','billing_changed'));

set local role rentora_publication;
grant execute on function private.tenancy_upload_quota_count(uuid) to rentora_finance;
reset role;
set local role rentora_finance;
create function private.payment_proof_write_allowed(p_invoice uuid,p_tenancy uuid,p_actor uuid) returns boolean
language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.invoices i join private.tenancies t on t.id=i.tenancy_id
    join private.accounts a on a.id=t.tenant_account_id and a.status='active'
    where i.id=p_invoice and t.id=p_tenancy and t.tenant_account_id=p_actor and i.status='issued')
$$;
create function private.payment_proof_ready(p_invoice uuid,p_actor uuid,p_id uuid) returns boolean language sql stable set search_path='' as $$
  select exists(select 1 from private.media_assets where id=p_id and invoice_id=p_invoice and purpose='payment_proof'
    and uploader_account_id=p_actor and state='ready')
$$;
create function api.begin_payment_proof(p_invoice_id uuid,p_mime text,p_bytes integer,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare i private.invoices:=private.lock_billing_invoice(p_invoice_id,'tenant'); actor uuid:=private.billing_actor();
  t private.tenancies; a private.media_assets; hash bytea; prior jsonb;
begin
  select * into strict t from private.tenancies where id=i.tenancy_id;
  if not private.payment_proof_write_allowed(i.id,t.id,actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if coalesce(p_mime,'') not in ('image/png','image/jpeg','application/pdf') or p_bytes is null or p_bytes not between 1 and 5242880
    then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  perform pg_advisory_xact_lock(hashtextextended('upload-quota:'||actor::text,0));
  hash:=extensions.digest(jsonb_build_array(i.id,p_mime,p_bytes)::text,'sha256');
  prior:=private.publication_replay(actor,'begin_payment_proof',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if private.tenancy_upload_quota_count(actor)>=20 then raise exception using errcode='PT429',message='UPLOAD_QUOTA'; end if;
  insert into private.media_assets(uploader_account_id,purpose,property_id,tenancy_id,invoice_id,bucket_id,declared_mime,declared_bytes,expires_at)
    values(actor,'payment_proof',t.property_id,t.id,i.id,'moderation-media',p_mime,p_bytes,clock_timestamp()+interval '24 hours')
    returning * into a;
  return private.billing_receipt(actor,'begin_payment_proof',p_idempotency_key,hash,'staged',i.version,t,a.id,'media',
    jsonb_build_object('bucket_id',a.bucket_id,'object_name','staged/'||a.id::text,'expires_at',a.expires_at));
end $$;
create function private.authorize_payment_proof_read(p_asset uuid) returns boolean language plpgsql security definer set search_path='' as $$
declare t private.tenancies; i private.invoices; side text; actor uuid:=private.current_account_id(); uploader uuid;
begin
  select invoice_id,uploader_account_id into i.id,uploader from private.media_assets where id=p_asset and purpose='payment_proof' and state='ready';
  select * into i from private.invoices where id=i.id;
  select * into t from private.tenancies where id=i.tenancy_id;
  side:=private.billing_side(t);
  if side is null or (side='tenant' and actor is distinct from uploader) or not exists(
    select 1 from private.payment_claims where invoice_id=i.id and proof_asset_id=p_asset) then return false; end if;
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,room_id,resource_kind,resource_id)
    values(actor,'read_payment_proof',actor,i.version,gen_random_uuid(),t.property_id,t.room_id,'media',p_asset);
  return true;
end $$;
create function private.billing_delivery_scope(p_id uuid,p_recipient uuid) returns boolean language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.tenancies t where t.id=p_id and (t.tenant_account_id=p_recipient
    or exists(select 1 from private.property_memberships m where m.property_id=t.property_id and m.account_id=p_recipient
      and m.can_manage_finances and m.status='active')))
$$;
grant execute on function api.begin_payment_proof(uuid,text,integer,uuid) to authenticated;
grant execute on function private.payment_proof_write_allowed(uuid,uuid,uuid),private.authorize_payment_proof_read(uuid) to rentora_publication;
grant execute on function private.billing_delivery_scope(uuid,uuid) to rentora_communication;
reset role;

set local role rentora_publication;
alter function private.media_write_allowed(private.media_assets,uuid) rename to tenancy_and_publication_media_write_allowed;
create function private.media_write_allowed(p_asset private.media_assets,p_actor uuid) returns boolean language sql stable set search_path='' as $$
  select case when p_asset.purpose='payment_proof' then p_actor=p_asset.uploader_account_id
    and private.payment_proof_write_allowed(p_asset.invoice_id,p_asset.tenancy_id,p_actor)
    else private.tenancy_and_publication_media_write_allowed(p_asset,p_actor) end
$$;
alter function api.authorize_media_read(uuid) set schema private;
alter function private.authorize_media_read(uuid) rename to authorize_tenancy_and_publication_media;
revoke all on function private.authorize_tenancy_and_publication_media(uuid) from public,anon,authenticated;
create function api.authorize_media_read(p_asset_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
begin
  if exists(select 1 from private.media_assets where id=p_asset_id and purpose='payment_proof') then
    return private.authorize_payment_proof_read(p_asset_id);
  end if;
  return private.authorize_tenancy_and_publication_media(p_asset_id);
end $$;
grant execute on function api.authorize_media_read(uuid) to anon,authenticated;
reset role;

set local role rentora_communication;
create or replace function private.delivery_scope(n private.notifications) returns boolean language sql stable set search_path='' as $$
  select case n.kind when 'tenancy_changed' then private.tenancy_delivery_scope(n.resource_id,n.account_id)
    when 'billing_changed' then private.billing_delivery_scope(n.resource_id,n.account_id)
    else private.communication_delivery_scope(n) end
$$;
create or replace view api.my_notifications with(security_barrier=true) as
  select id,event_id,kind,case kind when 'message_sent' then 'conversation' when 'viewing_changed' then 'viewing'
    when 'rental_request_changed' then 'rental_request' when 'tenancy_changed' then 'tenancy' when 'billing_changed' then 'billing' end as resource_kind,
    resource_id,version,created_at,read_at from private.notifications where account_id=private.current_account_id();
reset role;
revoke create on schema private,api from rentora_finance,rentora_publication,rentora_communication;
revoke rentora_finance,rentora_publication,rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
