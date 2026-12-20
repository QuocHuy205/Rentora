begin;
create role rentora_operations nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant rentora_operations,rentora_publication,rentora_tenancy to current_user with set true,inherit false;
grant usage on schema api,private to rentora_operations;
grant create on schema api to rentora_operations,rentora_publication,rentora_tenancy;

create index listing_due on private.listings(expires_at,id) where status='published';
create index verification_due on private.verification_cases(expires_at,id) where state='verified';
create index viewing_slot_due on private.viewing_slots(expires_at,appointment_id) where state='proposed';
create index hold_due on private.room_allocations(hold_expires_at,id) where state='held';
create index agreement_due on private.agreement_versions(expires_at,id) where status='offered';
create index invitation_due on private.tenancy_invitations(expires_at,id) where accepted_at is null and revoked_at is null;

grant select(id,expires_at,status) on private.listings,private.rental_requests to rentora_operations;
grant select(id,expires_at,state) on private.verification_cases to rentora_operations;
grant select(appointment_id,expires_at,state) on private.viewing_slots to rentora_operations;
grant select(id,tenancy_id,room_id,hold_expires_at,state) on private.room_allocations to rentora_operations;
grant select(id,property_id) on private.tenancies to rentora_operations;
grant select(id,expires_at,kind,status) on private.agreement_versions to rentora_operations;
grant select(id,expires_at,accepted_at,revoked_at) on private.tenancy_invitations to rentora_operations;
grant select(kind) on private.identity_outbox to rentora_operations;
create policy operations_due on private.listings for select to rentora_operations using(status='published');
create policy operations_due on private.verification_cases for select to rentora_operations using(state='verified');
create policy operations_due on private.viewing_slots for select to rentora_operations using(state='proposed');
create policy operations_due on private.rental_requests for select to rentora_operations using(status in ('submitted','approved'));
create policy operations_due on private.room_allocations for select to rentora_operations using(state='held');
create policy operations_scope on private.tenancies for select to rentora_operations using(true);
create policy operations_due on private.agreement_versions for select to rentora_operations using(status='offered');
create policy operations_due on private.tenancy_invitations for select to rentora_operations using(accepted_at is null and revoked_at is null);
create policy operations_hold on private.identity_outbox for select to rentora_operations using(kind='account_deletion_requested');

-- Extend the existing action allowlist without dropping historical values.
do $$
declare previous text;
begin
  select pg_get_expr(conbin,conrelid) into strict previous from pg_constraint
    where conrelid='private.audit_events'::regclass and conname='audit_events_action_check';
  execute 'alter table private.audit_events drop constraint audit_events_action_check';
  execute format('alter table private.audit_events add constraint audit_events_action_check check ((%s) or action in (%L,%L,%L,%L))',
    previous,'expire_verification','expire_initial_agreement','expire_tenancy_invitation','prepare_tenancy_invitation');
end $$;
create policy operations_publication_audit on private.audit_events for insert to rentora_publication
  with check(actor_account_id is null and action='expire_verification');
create policy operations_tenancy_audit on private.audit_events for insert to rentora_tenancy
  with check(actor_account_id is null and action in ('expire_initial_agreement','expire_tenancy_invitation','prepare_tenancy_invitation'));

set local role rentora_publication;
create function api.expire_verification(p_case_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
declare verification private.verification_cases; room uuid;
begin
  select * into verification from private.verification_cases where id=p_case_id;
  if not found then return false; end if;
  select room_id into room from private.listings where id=verification.listing_id;
  perform private.publication_lock(verification.property_id,room);
  update private.verification_cases set state='expired',version=version+1
    where id=p_case_id and state='verified' and expires_at<=clock_timestamp() returning * into verification;
  if not found then return false; end if;
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,room_id,resource_kind,resource_id)
    values(null,'expire_verification',verification.subject_account_id,verification.version,verification.id,verification.property_id,room,'verification',verification.id);
  return true;
end $$;
revoke all on function api.expire_verification(uuid) from public,anon,authenticated,service_role;
grant execute on function api.expire_verification(uuid) to service_role;
reset role;

set local role rentora_tenancy;
create function api.expire_initial_agreement(p_agreement_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
declare t private.tenancies; target uuid;
begin
  select x.* into t from private.tenancies x join private.agreement_versions a on a.tenancy_id=x.id
    where a.id=p_agreement_id and a.kind='initial';
  if not found then return false; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  perform id from private.tenancies where id=t.id for update;
  update private.agreement_versions set status='expired'
    where id=p_agreement_id and status='offered' and expires_at<=clock_timestamp();
  if not found then return false; end if;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  select coalesce(t.tenant_account_id,m.account_id) into target from private.properties p
    join private.property_memberships m on (m.property_id,m.id)=(p.id,p.owner_membership_id) where p.id=t.property_id;
  perform private.tenancy_audit(null,'expire_initial_agreement',target,t.version,p_agreement_id,t.property_id,t.room_id,'tenancy',t.id);
  perform private.notify_tenancy(t,null);
  return true;
end $$;
create function api.expire_tenancy_invitation(p_invite_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
declare t private.tenancies; invitation private.tenancy_invitations;
begin
  select x.* into t from private.tenancies x join private.tenancy_invitations i on i.tenancy_id=x.id where i.id=p_invite_id;
  if not found then return false; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  select * into strict t from private.tenancies where id=t.id for update;
  update private.tenancy_invitations set revoked_at=clock_timestamp(),token_digest=null
    where id=p_invite_id and revoked_at is null and accepted_at is null and expires_at<=clock_timestamp()
    returning id,created_by into invitation.id,invitation.created_by;
  if not found then return false; end if;
  perform private.tenancy_audit(null,'expire_tenancy_invitation',invitation.created_by,t.version,invitation.id,t.property_id,t.room_id,'tenancy',t.id);
  return true;
end $$;
revoke all on function api.expire_initial_agreement(uuid),api.expire_tenancy_invitation(uuid) from public,anon,authenticated,service_role;
grant execute on function api.expire_initial_agreement(uuid),api.expire_tenancy_invitation(uuid) to service_role;
reset role;

set local role rentora_operations;
create function api.list_due_operations(p_kind text,p_limit integer) returns table(id uuid,property_id uuid)
language plpgsql stable security definer set search_path='' as $$
declare cutoff timestamptz:=statement_timestamp();
begin
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  case p_kind
    when 'listing' then return query select l.id,null::uuid from private.listings l where l.status='published' and l.expires_at<=cutoff order by l.expires_at,l.id limit p_limit;
    when 'verification' then return query select v.id,null::uuid from private.verification_cases v where v.state='verified' and v.expires_at<=cutoff order by v.expires_at,v.id limit p_limit;
    when 'viewing' then return query select distinct q.appointment_id,null::uuid from (
      select s.appointment_id from private.viewing_slots s where s.state='proposed' and s.expires_at<=cutoff order by s.expires_at,s.appointment_id limit p_limit) q;
    when 'request' then return query select r.id,null::uuid from private.rental_requests r where r.status in ('submitted','approved') and r.expires_at<=cutoff order by r.expires_at,r.id limit p_limit;
    when 'hold' then return query select distinct q.room_id,q.property_id from (
      select a.room_id,t.property_id from private.room_allocations a join private.tenancies t on t.id=a.tenancy_id
      where a.state='held' and a.hold_expires_at<=cutoff order by a.hold_expires_at,a.id limit p_limit) q;
    when 'initial_agreement','renewal' then return query select a.id,null::uuid from private.agreement_versions a
      where a.status='offered' and a.kind=case when p_kind='renewal' then 'renewal' else 'initial' end and a.expires_at<=cutoff order by a.expires_at,a.id limit p_limit;
    when 'invitation' then return query select i.id,null::uuid from private.tenancy_invitations i
      where i.accepted_at is null and i.revoked_at is null and i.expires_at<=cutoff order by i.expires_at,i.id limit p_limit;
    else raise exception using errcode='PT422',message='INVALID_INPUT';
  end case;
end $$;
create function api.has_deletion_requests_on_hold() returns boolean
language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.identity_outbox where kind='account_deletion_requested')
$$;
revoke all on function api.list_due_operations(text,integer),api.has_deletion_requests_on_hold() from public,anon,authenticated,service_role;
grant execute on function api.list_due_operations(text,integer),api.has_deletion_requests_on_hold() to service_role;
reset role;
revoke create on schema api from rentora_operations,rentora_publication,rentora_tenancy;
revoke rentora_operations,rentora_publication,rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
