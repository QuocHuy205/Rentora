begin;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema private,api to rentora_communication;
grant select(id,property_id,room_id,status) on private.listings to rentora_communication;
create policy communication_read on private.listings for select to rentora_communication using(true);
grant select(id,status,owner_membership_id,address_exact) on private.properties to rentora_communication;
grant select(id,property_id,account_id,status,can_manage_listings) on private.property_memberships to rentora_communication;
grant select(id,property_id,status,capacity) on private.rooms to rentora_communication;
do $$
declare t text;
begin
  foreach t in array array['properties','property_memberships','rooms'] loop
    execute format('grant update(id) on private.%I to rentora_communication',t);
    execute format('create policy communication_read on private.%I for select to rentora_communication using(true)',t);
    execute format('create policy communication_lock on private.%I for update to rentora_communication using(true) with check(false)',t);
  end loop;
end $$;

alter table private.listings add constraint listing_room_scope_unique unique(property_id,room_id,id);
create table private.conversations (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  room_id uuid not null,
  source_listing_id uuid,
  opened_by uuid not null references private.accounts(id),
  status text not null default 'open' check(status in ('open','closed')),
  last_message_seq bigint not null default 0 check(last_message_seq>=0),
  last_message_at timestamptz,
  created_at timestamptz not null default statement_timestamp(),
  closed_at timestamptz,
  version bigint not null default 1,
  unique(property_id,id),
  foreign key(property_id,room_id) references private.rooms(property_id,id),
  foreign key(property_id,room_id,source_listing_id) references private.listings(property_id,room_id,id),
  check((status='closed')=(closed_at is not null))
);
create unique index conversation_open_room_applicant on private.conversations(room_id,opened_by) where status='open';
create index conversation_scope on private.conversations(property_id,room_id,id);
create table private.conversation_members (
  conversation_id uuid not null references private.conversations(id),
  account_id uuid not null references private.accounts(id),
  side text not null check(side in ('applicant','host')),
  joined_at timestamptz not null default statement_timestamp(),
  left_at timestamptz,
  last_read_seq bigint not null default 0 check(last_read_seq>=0),
  primary key(conversation_id,account_id),
  unique(conversation_id,side)
);
create index conversation_member_inbox on private.conversation_members(account_id,conversation_id) where left_at is null;
create table private.messages (
  id uuid primary key default gen_random_uuid(),
  property_id uuid not null,
  conversation_id uuid not null,
  sender_account_id uuid not null,
  seq bigint not null check(seq>0),
  client_message_id uuid not null,
  body text not null check(length(btrim(body)) between 1 and 4000),
  sent_at timestamptz not null default clock_timestamp(),
  hidden_at timestamptz,
  unique(property_id,id),
  unique(conversation_id,seq),
  unique(conversation_id,sender_account_id,client_message_id),
  foreign key(property_id,conversation_id) references private.conversations(property_id,id),
  foreign key(conversation_id,sender_account_id) references private.conversation_members(conversation_id,account_id)
);
create index messages_sender_rate on private.messages(conversation_id,sender_account_id,sent_at desc);

do $$
declare t text;
begin
  foreach t in array array['conversations','conversation_members','messages'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select,insert on private.%I to rentora_communication',t);
    execute format('create policy communication_read on private.%I for select to rentora_communication using(true)',t);
    execute format('create policy communication_insert on private.%I for insert to rentora_communication with check(true)',t);
  end loop;
end $$;
grant update(status,last_message_seq,last_message_at,closed_at,version) on private.conversations to rentora_communication;
grant update(last_read_seq,left_at) on private.conversation_members to rentora_communication;
create policy communication_update on private.conversations for update to rentora_communication using(true) with check(true);
create policy communication_update on private.conversation_members for update to rentora_communication using(true) with check(true);

set local role rentora_communication;
create function private.is_conversation_member(p_conversation uuid) returns boolean
language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.conversation_members m join private.conversations c on c.id=m.conversation_id
    where m.conversation_id=p_conversation and m.account_id=private.current_account_id() and m.left_at is null
      and (m.side='applicant' or private.is_property_member(c.property_id,'listings')))
$$;
create function private.communication_host(p_property uuid) returns uuid language sql stable set search_path='' as $$
  select m.account_id from private.properties p join private.property_memberships m on (m.property_id,m.id)=(p.id,p.owner_membership_id)
    join private.accounts a on a.id=m.account_id and a.status='active'
    where p.id=p_property and m.status='active' and m.can_manage_listings
$$;
create function private.lock_public_contact(p_listing uuid) returns private.listings
language plpgsql set search_path='' as $$
declare listing private.listings;
begin
  select id,property_id,room_id,status into listing.id,listing.property_id,listing.room_id,listing.status
  from private.listings where id=p_listing;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(listing.property_id,listing.room_id);
  if not private.listing_is_public(p_listing) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if private.is_property_member(listing.property_id,'summary') then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  return listing;
end $$;
create function private.lock_conversation(p_conversation uuid) returns private.conversations
language plpgsql set search_path='' as $$
declare thread private.conversations;
begin
  if not private.is_conversation_member(p_conversation) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select * into thread from private.conversations where id=p_conversation;
  perform private.publication_lock(thread.property_id,thread.room_id);
  select * into thread from private.conversations where id=p_conversation for update;
  perform id from private.accounts where id=private.current_account_id() for update;
  if not private.is_conversation_member(p_conversation) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return thread;
end $$;
create function private.close_communication_thread(p_id uuid) returns boolean language plpgsql set search_path='' as $$
declare thread private.conversations;
begin
  update private.conversations set status='closed',closed_at=clock_timestamp(),version=version+1 where id=p_id and status='open' returning * into thread;
  if not found then return false; end if;
  insert into private.audit_events(action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values('close_conversation',thread.opened_by,thread.version,gen_random_uuid(),thread.property_id,'conversation',thread.id,thread.room_id);
  return true;
end $$;
create function api.close_conversation(p_conversation_id uuid) returns boolean
language plpgsql security definer set search_path='' as $$
declare thread private.conversations;
begin
  select * into thread from private.conversations where id=p_conversation_id;
  if not found then return false; end if;
  perform private.publication_lock(thread.property_id,thread.room_id);
  return private.close_communication_thread(thread.id);
end $$;

create function api.open_conversation(p_listing_id uuid,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); host uuid; listing private.listings; thread private.conversations; prior jsonb; payload_hash bytea; created boolean;
begin
  listing:=private.lock_public_contact(p_listing_id);
  perform id from private.accounts where id=actor for update;
  actor:=private.communication_actor();
  host:=private.communication_host(listing.property_id);
  if host is null then raise exception using errcode='PT409',message='HOST_UNAVAILABLE'; end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_listing_id)::text,'sha256');
  prior:=private.publication_replay(actor,'open_conversation',p_idempotency_key,payload_hash);
  if prior is not null then
    if not private.is_conversation_member((prior->>'resource_id')::uuid) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    return prior;
  end if;
  select * into thread from private.conversations where room_id=listing.room_id and opened_by=actor and status='open' for update;
  if found and not private.is_conversation_member(thread.id) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if found and not exists(select 1 from private.conversation_members m join private.property_memberships pm
      on pm.account_id=m.account_id and pm.property_id=thread.property_id and pm.status='active' and pm.can_manage_listings
      join private.accounts a on a.id=m.account_id and a.status='active'
      where m.conversation_id=thread.id and m.side='host' and m.left_at is null) then
    perform private.close_communication_thread(thread.id);
    thread:=null;
  end if;
  created:=thread.id is null;
  if created then
    insert into private.conversations(property_id,room_id,source_listing_id,opened_by)
      values(listing.property_id,listing.room_id,p_listing_id,actor) returning * into thread;
    insert into private.conversation_members(conversation_id,account_id,side) values(thread.id,actor,'applicant'),(thread.id,host,'host');
  end if;
  return private.publication_record(actor,'open_conversation',p_idempotency_key,payload_hash,thread.id,thread.status,thread.version,
    thread.property_id,'conversation',thread.room_id,created);
end $$;

create function api.send_message(p_conversation_id uuid,p_client_message_id uuid,p_text text) returns jsonb
language plpgsql security definer set search_path='' as $$
declare thread private.conversations:=private.lock_conversation(p_conversation_id);
  actor uuid:=private.communication_actor(); recipient uuid; entry private.messages; replay boolean;
begin
  if thread.status<>'open' then raise exception using errcode='PT409',message='CONVERSATION_CLOSED'; end if;
  if p_client_message_id is null or p_text is null or length(btrim(p_text)) not between 1 and 4000 then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  select m.account_id into recipient from private.conversation_members m join private.accounts a on a.id=m.account_id and a.status='active'
    where m.conversation_id=thread.id and m.account_id<>actor and m.left_at is null and (m.side='applicant' or exists(
      select 1 from private.property_memberships pm where pm.property_id=thread.property_id and pm.account_id=m.account_id and pm.status='active' and pm.can_manage_listings));
  if not found then raise exception using errcode='PT409',message='CONVERSATION_CLOSED'; end if;
  select * into entry from private.messages where conversation_id=thread.id and sender_account_id=actor and client_message_id=p_client_message_id;
  replay:=found;
  if replay then
    if entry.body<>btrim(p_text) then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH'; end if;
  else
    if (select count(*) from private.messages where conversation_id=thread.id and sender_account_id=actor
      and sent_at>clock_timestamp()-interval '1 minute')>=30 then
      raise exception using errcode='PT429',message='RATE_LIMITED';
    end if;
    insert into private.messages(property_id,conversation_id,sender_account_id,seq,client_message_id,body)
      values(thread.property_id,thread.id,actor,thread.last_message_seq+1,p_client_message_id,btrim(p_text)) returning * into entry;
    update private.conversations set last_message_seq=entry.seq,last_message_at=entry.sent_at,version=version+1 where id=thread.id;
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
      values(actor,'send_message',recipient,entry.seq,p_client_message_id,thread.property_id,'message',entry.id,thread.room_id);
    perform private.enqueue_notification(recipient,entry.id,'message_sent',thread.id,entry.seq);
  end if;
  return jsonb_build_object('id',entry.id,'seq',entry.seq,'sent_at',entry.sent_at,'replayed',replay);
end $$;

create function api.mark_conversation_read(p_conversation_id uuid,p_last_seen_seq bigint) returns bigint
language plpgsql security definer set search_path='' as $$
declare thread private.conversations:=private.lock_conversation(p_conversation_id); seen bigint;
begin
  if p_last_seen_seq is null or p_last_seen_seq<0 or p_last_seen_seq>thread.last_message_seq then
    raise exception using errcode='PT422',message='INVALID_CURSOR';
  end if;
  update private.conversation_members set last_read_seq=greatest(last_read_seq,p_last_seen_seq)
    where conversation_id=thread.id and account_id=private.current_account_id() returning last_read_seq into seen;
  return seen;
end $$;

create function api.get_conversation_messages(p_conversation_id uuid,p_before_seq bigint default null,p_after_seq bigint default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  if not private.is_conversation_member(p_conversation_id) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if num_nonnulls(p_before_seq,p_after_seq)>1 or p_limit is null or p_limit not between 1 and 100 or p_before_seq<1 or p_after_seq<0 then
    raise exception using errcode='PT422',message='INVALID_CURSOR';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.seq),'[]') into items from (
    select id,seq,sent_at,sender_account_id=private.current_account_id() as mine,hidden_at is not null as hidden,
      case when hidden_at is null then body end as body,
      case when sender_account_id=private.current_account_id() then client_message_id end as client_message_id
    from private.messages where conversation_id=p_conversation_id and (p_before_seq is null or seq<p_before_seq)
      and (p_after_seq is null or seq>p_after_seq)
    order by case when p_after_seq is not null then seq end,seq desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_before_seq',items->0->'seq','next_after_seq',items->-1->'seq',
    'fetched_at',statement_timestamp());
end $$;
create function api.list_my_conversations(p_before_at timestamptz default null,p_before_id uuid default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); items jsonb;
begin
  if p_limit is null or p_limit not between 1 and 100 or (p_before_at is null)<>(p_before_id is null) then raise exception using errcode='PT422',message='INVALID_CURSOR'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.activity_at desc,x.id desc),'[]') into items from (
    select c.id,c.room_id,c.source_listing_id,c.status,c.last_message_seq,c.last_message_at,c.version,
      coalesce(c.last_message_at,c.created_at) as activity_at,m.side,m.last_read_seq,c.last_message_seq-m.last_read_seq as unread_count
    from private.conversation_members m join private.conversations c on c.id=m.conversation_id
    where m.account_id=actor and private.is_conversation_member(c.id)
      and (p_before_at is null or (coalesce(c.last_message_at,c.created_at),c.id)<(p_before_at,p_before_id))
    order by coalesce(c.last_message_at,c.created_at) desc,c.id desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit
    then jsonb_build_object('id',items->-1->'id','activity_at',items->-1->'activity_at') end);
end $$;

create function private.close_touched_conversations() returns trigger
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
  elsif tg_table_name='rooms' then
    if new.status<>'active' and new.status is distinct from old.status then
      for item in select id from private.conversations where room_id=new.id and status='open' order by id
      loop perform private.close_communication_thread(item); end loop;
    end if;
  elsif new.status='archived' and old.status<>new.status then
    for item in select id from private.conversations where property_id=new.id and status='open' order by id
    loop perform private.close_communication_thread(item); end loop;
  end if;
  return new;
end $$;
grant execute on function private.close_touched_conversations() to postgres;
grant execute on function api.open_conversation(uuid,uuid),api.send_message(uuid,uuid,text),api.mark_conversation_read(uuid,bigint),
 api.get_conversation_messages(uuid,bigint,bigint,integer),api.list_my_conversations(timestamptz,uuid,integer) to authenticated;
grant execute on function api.close_conversation(uuid) to service_role;
reset role;
create constraint trigger db05_membership_conversation_close after update on private.property_memberships
  deferrable initially deferred for each row when (old.status='active' and new.status<>'active')
  execute function private.close_touched_conversations();
create trigger db05_room_conversation_close after update of status on private.rooms for each row execute function private.close_touched_conversations();
create trigger db05_property_conversation_close after update of status on private.properties for each row execute function private.close_touched_conversations();
set local role rentora_communication;
revoke execute on function private.close_touched_conversations() from postgres;
reset role;
revoke create on schema private,api from rentora_communication;
revoke rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
