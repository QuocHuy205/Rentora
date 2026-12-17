begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private to rentora_tenancy;
do $$
declare relation text;
begin
  foreach relation in array array['properties','property_memberships','rooms'] loop
    execute format('grant update(id) on private.%I to rentora_tenancy',relation);
    execute format('create policy tenancy_lock on private.%I for update to rentora_tenancy using(true) with check(false)',relation);
  end loop;
end $$;

set local role rentora_tenancy;
create function private.guard_tenancy_transition() returns trigger
language plpgsql security definer set search_path='' as $$
declare handover uuid;
begin
  if new.tenant_account_id is distinct from old.tenant_account_id and (
    old.tenant_account_id is not null or new.tenant_account_id is null
    or not exists(select 1 from private.tenancy_invitations where tenancy_id=new.id and accepted_by=new.tenant_account_id and accepted_at is not null)
  ) then raise exception using errcode='23514',message='TENANT_LINK_IMMUTABLE'; end if;

  if new.current_agreement_version_id is distinct from old.current_agreement_version_id and (
    old.current_agreement_version_id is not null or old.status<>'pending_terms' or new.status<>'pending_handover'
    or not exists(select 1 from private.agreement_versions a join private.room_allocations r on (r.tenancy_id,r.id)=(a.tenancy_id,a.allocation_id)
      where a.tenancy_id=new.id and a.id=new.current_agreement_version_id and a.status='accepted' and r.state='confirmed')
  ) then raise exception using errcode='23514',message='AGREEMENT_POINTER_INVALID'; end if;

  if new.status='active' and old.status<>'active' then
    select id into handover from private.handover_events where tenancy_id=new.id and state='confirmed'
      and agreement_version_id=new.current_agreement_version_id;
    if old.status<>'pending_handover' or handover is null or not exists(
      select 1 from private.handover_confirmations c
      join private.accounts a on a.id=c.actor_account_id and a.status='active'
      join private.property_memberships m on m.account_id=a.id and m.property_id=new.property_id and m.status='active' and m.can_manage_rooms
      where c.handover_id=handover and c.side='host' and c.method=case when new.tenant_account_id is null then 'recorded_external' else 'online' end
    ) or (new.tenant_account_id is not null and not exists(
      select 1 from private.handover_confirmations c join private.accounts a on a.id=c.actor_account_id and a.status='active'
      where c.handover_id=handover and c.side='tenant' and c.method='online' and a.id=new.tenant_account_id
    )) then raise exception using errcode='PT409',message='HANDOVER_PARTY_CHANGED'; end if;
    if (select count(*) from private.tenancy_initial_readings where tenancy_id=new.id and handover_id=handover)<>2 then
      raise exception using errcode='PT409',message='INITIAL_READINGS_REQUIRED';
    end if;
  end if;
  return new;
end $$;
grant execute on function private.guard_tenancy_transition() to postgres;
reset role;
create trigger tenancy_transition_guard before update of tenant_account_id,current_agreement_version_id,status on private.tenancies
 for each row execute function private.guard_tenancy_transition();
set local role rentora_tenancy;
revoke execute on function private.guard_tenancy_transition() from postgres;
reset role;
revoke create on schema private from rentora_tenancy;
revoke rentora_tenancy from current_user;
commit;
