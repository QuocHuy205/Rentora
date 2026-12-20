begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema api to rentora_tenancy;
set local role rentora_tenancy;
create or replace function api.claim_tenancy_invite(p_token text,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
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
  if found and invitation.accepted_at is null and invitation.revoked_at is null then
    -- Open invitations share their row lock with delivery recovery. Consumed
    -- rows only use the read policy because the original recipient may replay.
    select * into invitation from private.tenancy_invitations where token_digest=hash for update;
  end if;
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

reset role;
revoke create on schema api from rentora_tenancy;
revoke rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
