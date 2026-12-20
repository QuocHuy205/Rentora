begin;
grant rentora_communication,rentora_tenancy to current_user with set true,inherit false;
grant create on schema api to rentora_communication,rentora_tenancy;

alter table private.device_installations add column push_consent_generation bigint;
grant update(push_consent_generation) on private.device_installations to rentora_communication;
create table private.push_delivery_allowlist (
  app_variant text not null,
  kind text not null,
  primary key(app_variant,kind)
);
alter table private.push_delivery_allowlist enable row level security;
revoke all on private.push_delivery_allowlist from public,anon,authenticated,service_role;
grant select on private.push_delivery_allowlist to rentora_communication;
create policy delivery_allowlist_read on private.push_delivery_allowlist for select to rentora_communication using(true);

set local role rentora_communication;
create function api.set_push_consent(p_id uuid,p_generation bigint,p_allowed boolean) returns boolean
language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.communication_actor();
begin
  if p_allowed is null or p_generation is null or p_generation<1 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  update private.device_installations
    set push_consent_generation=case when p_allowed then p_generation end
    where id=p_id and account_id=actor and revoked_at is null and generation=p_generation;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return true;
end $$;
create function api.get_consented_push_delivery(p_outbox_id uuid,p_lease_id uuid,p_app_variant text,
 p_after_id uuid default null,p_installation_id uuid default null,p_generation bigint default null) returns setof jsonb
language sql stable security definer set search_path='' as $$
  select jsonb_build_object('event_id',n.event_id,'kind',n.kind,'installation_id',i.id,'generation',i.generation,'token',i.fcm_token)
  from private.notification_outbox o join private.notifications n on n.id=o.notification_id
  join private.push_delivery_allowlist w on w.kind=n.kind and w.app_variant=p_app_variant
  join private.accounts a on a.id=n.account_id and a.status='active'
  join private.device_installations i on i.account_id=n.account_id and i.revoked_at is null and i.app_variant=p_app_variant
    and i.push_consent_generation=i.generation
  where o.id=p_outbox_id and o.lease_id=p_lease_id and o.state='leased' and o.claim_until>statement_timestamp()
    and private.delivery_scope(n)
    and (p_after_id is null or i.id>p_after_id)
    and (p_installation_id is null or (i.id=p_installation_id and i.generation=p_generation))
  order by i.id limit 12
$$;
revoke all on function api.set_push_consent(uuid,bigint,boolean),api.get_consented_push_delivery(uuid,uuid,text,uuid,uuid,bigint)
  from public,anon,authenticated,service_role;
grant execute on function api.set_push_consent(uuid,bigint,boolean) to authenticated;
grant execute on function api.get_consented_push_delivery(uuid,uuid,text,uuid,uuid,bigint) to service_role;
reset role;

alter table private.tenancy_invitations
  add column delivery_state text not null default 'pending' check(delivery_state in ('pending','leased','sent','terminal')),
  add column available_at timestamptz not null default clock_timestamp(),
  add column attempts smallint not null default 0 check(attempts between 0 and 8),
  add column lease_id uuid,
  add column claim_until timestamptz,
  add column prepared_lease_id uuid,
  add constraint invitation_lease_integrity check(
    (delivery_state='leased')=(lease_id is not null) and (lease_id is null)=(claim_until is null) and
    (prepared_lease_id is null or (lease_id is not null and prepared_lease_id=lease_id)));
-- Older rows with a provisioned digest may have been delivered. Preserve their existing links.
update private.tenancy_invitations set delivery_state='sent' where token_digest is not null;
create index invitation_pending_delivery on private.tenancy_invitations(available_at,id)
  where delivery_state='pending' and accepted_at is null and revoked_at is null;
create index invitation_leased_delivery on private.tenancy_invitations(claim_until,id)
  where delivery_state='leased' and accepted_at is null and revoked_at is null;
grant update(delivery_state,available_at,attempts,lease_id,claim_until,prepared_lease_id)
  on private.tenancy_invitations to rentora_tenancy;

set local role rentora_tenancy;
create function api.claim_invitation_email(p_limit integer) returns setof jsonb
language plpgsql security definer set search_path='' as $$
declare cutoff timestamptz:=clock_timestamp();
begin
  if p_limit is null or p_limit not between 1 and 20 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  with exhausted as (
    select id from private.tenancy_invitations where delivery_state='leased' and claim_until<=cutoff and attempts=8
      and accepted_at is null and revoked_at is null and expires_at>cutoff
    order by claim_until,id limit p_limit for update skip locked
  )
  update private.tenancy_invitations i set delivery_state='terminal',lease_id=null,claim_until=null,prepared_lease_id=null,token_digest=null
  from exhausted e where i.id=e.id;
  return query with candidates as (
    select id from private.tenancy_invitations where accepted_at is null and revoked_at is null and expires_at>cutoff and attempts<8
      and ((delivery_state='pending' and available_at<=cutoff and token_digest is null)
        or (delivery_state='leased' and claim_until<=cutoff))
    order by case when delivery_state='pending' then available_at else claim_until end,id limit p_limit for update skip locked
  )
  update private.tenancy_invitations i set delivery_state='leased',lease_id=gen_random_uuid(),claim_until=cutoff+interval '60 seconds',
    attempts=i.attempts+1,prepared_lease_id=null,token_digest=null from candidates c where i.id=c.id
  returning jsonb_build_object('id',i.id,'lease_id',i.lease_id,'attempts',i.attempts);
end $$;

create function api.prepare_invitation_email(p_invite_id uuid,p_lease_id uuid,p_digest text) returns jsonb
language plpgsql security definer set search_path='' as $$
declare t private.tenancies; invitation private.tenancy_invitations;
begin
  if coalesce(p_digest,'') !~ '^[0-9a-f]{64}$' then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select x.* into t from private.tenancies x join private.tenancy_invitations i on i.tenancy_id=x.id where i.id=p_invite_id;
  if not found then return null; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  select * into strict t from private.tenancies where id=t.id for update;
  if t.status in ('canceled','ended') or t.tenant_account_id is not null then return null; end if;
  update private.tenancy_invitations i set prepared_lease_id=p_lease_id,token_digest=decode(p_digest,'hex')
    where i.id=p_invite_id and i.delivery_state='leased' and i.lease_id=p_lease_id and i.prepared_lease_id is null
      and i.claim_until>clock_timestamp() and i.expires_at>clock_timestamp() and i.revoked_at is null and i.accepted_at is null
      and exists(select 1 from private.external_contacts c where (c.property_id,c.id)=(t.property_id,t.external_contact_id)
        and c.archived_at is null and c.email_normalized=i.intended_email)
    returning i.* into invitation;
  if not found then return null; end if;
  perform private.tenancy_audit(null,'prepare_tenancy_invitation',invitation.created_by,t.version,p_lease_id,t.property_id,t.room_id,'tenancy',t.id);
  return jsonb_build_object('email',invitation.intended_email,'expires_at',invitation.expires_at);
end $$;

create function api.finish_invitation_email(p_invite_id uuid,p_lease_id uuid,p_outcome text) returns boolean
language plpgsql security definer set search_path='' as $$
begin
  if coalesce(p_outcome,'') not in ('sent','retryable','permanent') then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  update private.tenancy_invitations set
    delivery_state=case when p_outcome='sent' then 'sent' when p_outcome='retryable' and attempts<8 then 'pending' else 'terminal' end,
    available_at=case when p_outcome='retryable' then clock_timestamp()+make_interval(secs=>power(2,attempts)*5+random()*5) else available_at end,
    token_digest=case when p_outcome='sent' then token_digest end,lease_id=null,claim_until=null,prepared_lease_id=null
    where id=p_invite_id and delivery_state='leased' and lease_id=p_lease_id and claim_until>clock_timestamp()
      and accepted_at is null and revoked_at is null and expires_at>clock_timestamp()
      and (p_outcome<>'sent' or prepared_lease_id=p_lease_id);
  return found;
end $$;
revoke all on function api.claim_invitation_email(integer),api.prepare_invitation_email(uuid,uuid,text),api.finish_invitation_email(uuid,uuid,text)
  from public,anon,authenticated,service_role;
grant execute on function api.claim_invitation_email(integer),api.prepare_invitation_email(uuid,uuid,text),api.finish_invitation_email(uuid,uuid,text) to service_role;
reset role;
revoke create on schema api from rentora_communication,rentora_tenancy;
revoke rentora_communication,rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
