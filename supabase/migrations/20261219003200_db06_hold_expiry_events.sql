begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private to rentora_tenancy;
set local role rentora_tenancy;
create or replace function private.expire_locked_tenancy_holds(p_room uuid) returns integer language plpgsql set search_path='' as $$
declare expired private.room_allocations; t private.tenancies; recipient uuid;
        cutoff timestamptz:=clock_timestamp(); affected integer:=0;
begin
  for expired in
    update private.room_allocations set state='expired',released_at=cutoff
      where room_id=p_room and state='held' and hold_expires_at<=cutoff returning *
  loop
    update private.agreement_versions set status='expired' where allocation_id=expired.id and status='offered';
    select * into strict t from private.tenancies where id=expired.tenancy_id;
    select m.account_id into strict recipient from private.properties p join private.property_memberships m
      on (m.property_id,m.id)=(p.id,p.owner_membership_id) where p.id=t.property_id;
    perform private.tenancy_audit(null,'expire_tenancy_holds',coalesce(t.tenant_account_id,recipient),t.version,expired.id,
      t.property_id,t.room_id,'tenancy',t.id);
    perform private.notify_tenancy(t,null);
    affected:=affected+1;
  end loop;
  return affected;
end $$;
reset role;
revoke create on schema private from rentora_tenancy;
revoke rentora_tenancy from current_user;
commit;
