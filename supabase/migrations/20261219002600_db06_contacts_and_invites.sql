begin;
grant rentora_tenancy,rentora_identity_read to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy;
grant create on schema private to rentora_identity_read;
grant select(email) on auth.users to rentora_identity_read;
set local role rentora_identity_read;
create function private.current_verified_email_matches(p_email text) returns boolean
language plpgsql stable security definer set search_path='' as $$
begin
  return private.current_account_id() is not null and exists(
    select 1 from auth.users u where u.id=auth.uid() and lower(btrim(u.email))=p_email
      and u.email_confirmed_at is not null);
end
$$;
revoke all on function private.current_verified_email_matches(text) from public,anon,authenticated,service_role;
grant execute on function private.current_verified_email_matches(text) to rentora_tenancy;
reset role;

create table private.tenancy_invitations (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null references private.tenancies(id),
  created_by uuid not null references private.accounts(id),
  intended_email text not null,
  token_digest bytea unique check(octet_length(token_digest)=32),
  expires_at timestamptz not null,
  revoked_at timestamptz,
  accepted_at timestamptz,
  accepted_by uuid references private.accounts(id),
  created_at timestamptz not null default clock_timestamp(),
  check(expires_at>created_at and num_nonnulls(revoked_at,accepted_at)<=1),
  check((accepted_at is null)=(accepted_by is null))
);
create unique index tenancy_invitation_open on private.tenancy_invitations(tenancy_id) where accepted_at is null and revoked_at is null;
alter table private.tenancy_invitations enable row level security;
revoke all on private.tenancy_invitations from public,anon,authenticated,service_role;
grant select,insert on private.tenancy_invitations to rentora_tenancy;
grant update(token_digest,revoked_at,accepted_at,accepted_by) on private.tenancy_invitations to rentora_tenancy;
create policy tenancy_read on private.tenancy_invitations for select to rentora_tenancy using(true);
create policy tenancy_insert on private.tenancy_invitations for insert to rentora_tenancy with check(true);
create policy tenancy_update on private.tenancy_invitations for update to rentora_tenancy using(accepted_at is null and revoked_at is null) with check(true);

set local role rentora_tenancy;
create function api.save_external_contact(p_property_id uuid,p_contact_id uuid,p_name text,p_phone text,p_email text,
 p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare contact private.external_contacts; actor uuid; hash bytea; prior jsonb;
  email text:=nullif(lower(btrim(p_email)),''); phone text:=nullif(btrim(p_phone),'');
begin
  if not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(p_property_id,null);
  actor:=private.tenancy_actor_lock();
  if not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if not exists(select 1 from private.properties where id=p_property_id and status<>'archived') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if p_name is null or length(btrim(p_name)) not between 1 and 100 or (phone is not null and phone !~ '^\+[1-9][0-9]{7,14}$')
    or (email is not null and (length(email)>254 or email !~ '^[^@[:space:]]+@[^@[:space:]]+$')) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  hash:=extensions.digest(jsonb_build_array(p_property_id,p_contact_id,btrim(p_name),phone,email,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'save_external_contact',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if p_contact_id is null then
    if p_expected_version is distinct from 0::bigint then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
    insert into private.external_contacts(property_id,name,phone_e164,email_normalized)
      values(p_property_id,btrim(p_name),phone,email) returning * into contact;
  else
    select * into contact from private.external_contacts where id=p_contact_id and property_id=p_property_id and archived_at is null for update;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    if contact.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
    update private.external_contacts set name=btrim(p_name),phone_e164=phone,email_normalized=email,version=version+1
      where id=p_contact_id returning * into contact;
  end if;
  return private.tenancy_receipt(actor,'save_external_contact',p_idempotency_key,hash,contact.id,'active',contact.version,p_property_id,null,'contact');
end $$;
create function api.list_external_contacts(p_property_id uuid,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  if not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select id,name,phone_e164,email_normalized,version from private.external_contacts where property_id=p_property_id and archived_at is null
      and (p_after is null or id>p_after) order by id limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
create function api.invite_tenancy_link(p_tenancy_id uuid,p_action text,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  invitation private.tenancy_invitations; email text; ttl interval; hash bytea; prior jsonb;
begin
  if coalesce(p_action,'') not in ('issue','reissue','revoke') then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  hash:=extensions.digest(jsonb_build_array(t.id,p_action,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'invite_tenancy_link',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if t.status in ('canceled','ended') or t.external_contact_id is null or t.tenant_account_id is not null then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  select * into invitation from private.tenancy_invitations where tenancy_id=t.id and revoked_at is null and accepted_at is null for update;
  if p_action='issue' and found and invitation.expires_at>clock_timestamp() then
    raise exception using errcode='PT409',message='INVITE_EXISTS';
  end if;
  if p_action='revoke' and invitation.id is null then raise exception using errcode='PT409',message='INVITE_UNAVAILABLE'; end if;
  if invitation.id is not null then update private.tenancy_invitations set revoked_at=clock_timestamp() where id=invitation.id; end if;
  if p_action<>'revoke' then
    select email_normalized into email from private.external_contacts
      where property_id=t.property_id and id=t.external_contact_id and archived_at is null;
    if email is null then raise exception using errcode='PT422',message='INVITE_EMAIL_REQUIRED'; end if;
    select invite_ttl into strict ttl from private.tenancy_settings;
    insert into private.tenancy_invitations(tenancy_id,created_by,intended_email,expires_at)
      values(t.id,actor,email,clock_timestamp()+ttl) returning * into invitation;
  end if;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  return private.tenancy_receipt(actor,'invite_tenancy_link',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('invite_id',invitation.id,'expires_at',invitation.expires_at,'invite_status',case when p_action='revoke' then 'revoked' else 'pending' end));
end $$;
create function api.set_tenancy_invite_digest(p_invite_id uuid,p_digest text) returns boolean language plpgsql security definer set search_path='' as $$
declare t private.tenancies; invitation private.tenancy_invitations;
begin
  if coalesce(p_digest,'') !~ '^[0-9a-f]{64}$' then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select x.* into t from private.tenancies x join private.tenancy_invitations i on i.tenancy_id=x.id where i.id=p_invite_id;
  if not found then return false; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  select * into t from private.tenancies where id=t.id for update;
  if t.status in ('canceled','ended') or t.tenant_account_id is not null then return false; end if;
  update private.tenancy_invitations set token_digest=decode(p_digest,'hex')
    where id=p_invite_id and revoked_at is null and accepted_at is null and expires_at>clock_timestamp()
       and token_digest is null returning * into invitation;
  if not found then return false; end if;
  perform private.tenancy_audit(null,'set_tenancy_invite_digest',invitation.created_by,t.version,gen_random_uuid(),t.property_id,t.room_id,'tenancy',t.id);
  return true;
end $$;
create function api.claim_tenancy_invite(p_token text,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies; invitation private.tenancy_invitations; actor uuid:=private.tenancy_actor(); hash bytea; prior jsonb;
begin
  if coalesce(p_token,'') !~ '^[0-9a-f]{64}$' then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  hash:=extensions.digest(p_token,'sha256');
  select * into invitation from private.tenancy_invitations where token_digest=hash;
  if not found or not private.current_verified_email_matches(invitation.intended_email) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  select * into strict t from private.tenancies where id=invitation.tenancy_id;
  perform private.publication_lock(t.property_id,t.room_id);
  select * into strict t from private.tenancies where id=t.id for update;
  actor:=private.tenancy_actor_lock();
  -- The room lock serializes issue, revocation, binding and claim. A consumed
  -- row is intentionally readable for a replay by the exact linked recipient.
  select * into invitation from private.tenancy_invitations where token_digest=hash;
  if not found or invitation.revoked_at is not null or t.status in ('canceled','ended')
    or private.is_property_member(t.property_id,'summary')
    or not private.current_verified_email_matches(invitation.intended_email)
    or not exists(select 1 from private.external_contacts where property_id=t.property_id and id=t.external_contact_id
      and archived_at is null and email_normalized=invitation.intended_email) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  prior:=private.publication_replay(actor,'claim_tenancy_invite',p_idempotency_key,hash);
  if prior is not null and t.tenant_account_id=actor and invitation.accepted_by=actor then return prior; end if;
  if t.tenant_account_id is not null or invitation.accepted_at is not null or invitation.expires_at<=clock_timestamp() then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  update private.tenancy_invitations set accepted_by=actor,accepted_at=clock_timestamp() where id=invitation.id;
  update private.agreement_versions set status='superseded' where tenancy_id=t.id and status='offered';
  update private.tenancies set tenant_account_id=actor,linked_at=clock_timestamp(),version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'claim_tenancy_invite',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy');
end $$;
grant execute on function api.save_external_contact(uuid,uuid,text,text,text,bigint,uuid),api.list_external_contacts(uuid,uuid,integer),
 api.invite_tenancy_link(uuid,text,bigint,uuid),api.claim_tenancy_invite(text,uuid) to authenticated;
grant execute on function api.set_tenancy_invite_digest(uuid,text) to service_role;
reset role;
revoke create on schema private,api from rentora_tenancy;
revoke create on schema private from rentora_identity_read;
revoke rentora_tenancy,rentora_identity_read from current_user;
notify pgrst,'reload schema';
commit;
