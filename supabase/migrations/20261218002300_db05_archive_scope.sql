begin;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema private to rentora_communication;
set local role rentora_communication;
create or replace function private.close_touched_conversations() returns trigger
language plpgsql security definer set search_path='' as $$
declare item uuid;
begin
  if tg_table_name='property_memberships' then
    for item in
      select c.id from private.conversations c join private.conversation_members m on c.id=m.conversation_id
      where c.property_id=new.property_id and m.account_id=new.account_id and m.side='host' and c.status='open'
      and not exists(select 1 from private.property_memberships pm where pm.property_id=new.property_id
        and pm.account_id=new.account_id and pm.status='active' and pm.can_manage_listings)
      order by c.id
    loop perform private.close_communication_thread(item); end loop;
  elsif new.status='archived' and old.status<>new.status then
    -- An out-of-service room pauses public intake and new confirmations.
    -- Existing participants retain their thread to coordinate the change.
    if tg_table_name='rooms' then
      for item in select id from private.conversations where room_id=new.id and status='open' order by id
      loop perform private.close_communication_thread(item); end loop;
    else
      for item in select id from private.conversations where property_id=new.id and status='open' order by id
      loop perform private.close_communication_thread(item); end loop;
    end if;
  end if;
  return new;
end $$;
reset role;
revoke create on schema private from rentora_communication;
revoke rentora_communication from current_user;
commit;
