begin;
grant rentora_tenancy,rentora_finance to current_user with set true,inherit false;
grant create on schema private to rentora_tenancy,rentora_finance;
set local role rentora_tenancy;
create function private.guard_renewal_parties() returns trigger language plpgsql security definer set search_path='' as $$
begin
  if not exists(select 1 from private.agreement_acceptances c join private.accounts a on a.id=c.actor_account_id and a.status='active'
    join private.property_memberships m on m.account_id=a.id and m.property_id=new.property_id and m.status='active' and m.can_manage_rooms
    where c.agreement_version_id=new.current_agreement_version_id and c.side='host' and c.method='online')
    or not exists(select 1 from private.agreement_acceptances c join private.accounts a on a.id=c.actor_account_id and a.status='active'
      where c.agreement_version_id=new.current_agreement_version_id and c.side='tenant' and (
        c.method='online' and a.id=new.tenant_account_id or new.tenant_account_id is null and c.method='recorded_external'
          and exists(select 1 from private.property_memberships m where m.property_id=new.property_id and m.account_id=a.id
            and m.status='active' and m.can_manage_rooms))) then
    raise exception using errcode='PT409',message='AGREEMENT_PARTY_CHANGED';
  end if;
  return new;
end $$;
grant execute on function private.guard_renewal_parties() to postgres;
reset role;
create trigger renewal_current_parties before update of current_agreement_version_id on private.tenancies
  for each row when (old.current_agreement_version_id is not null and new.current_agreement_version_id is distinct from old.current_agreement_version_id)
  execute function private.guard_renewal_parties();
set local role rentora_tenancy;
revoke execute on function private.guard_renewal_parties() from postgres;
reset role;
set local role rentora_finance;
create function private.guard_settlement_parent() returns trigger language plpgsql security definer set search_path='' as $$
begin
  if not exists(select 1 from private.tenancies t join private.rooms r on r.id=t.room_id
    join private.properties h on h.id=t.property_id where t.id=new.tenancy_id and r.status<>'archived' and h.status<>'archived') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  return new;
end $$;
grant execute on function private.guard_settlement_parent() to postgres;
reset role;
create trigger settlement_live_parent before insert or update of status on private.settlements
  for each row execute function private.guard_settlement_parent();
set local role rentora_finance;
revoke execute on function private.guard_settlement_parent() from postgres;
reset role;
revoke create on schema private from rentora_tenancy,rentora_finance;
revoke rentora_tenancy,rentora_finance from current_user;
commit;
