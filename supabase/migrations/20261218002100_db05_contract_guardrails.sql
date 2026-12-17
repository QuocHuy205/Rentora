begin;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema private,api to rentora_communication;
grant select(expires_at) on private.listings to rentora_communication;
set local role rentora_communication;
-- Scoped message reporting delegates locks to the role with conversation ACLs.
alter function private.lock_conversation(uuid) security definer;

create or replace function private.lock_public_contact(p_listing uuid) returns private.listings
language plpgsql set search_path='' as $$
declare listing private.listings;
begin
  select id,property_id,room_id,status into listing.id,listing.property_id,listing.room_id,listing.status
  from private.listings where id=p_listing;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(listing.property_id,listing.room_id);
  if not private.listing_is_public(p_listing) or not exists(select 1 from private.listings where id=p_listing and expires_at>clock_timestamp()) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  if private.is_property_member(listing.property_id,'summary') then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  return listing;
end $$;

create function private.authorize_viewing_address_share() returns trigger
language plpgsql set search_path='' as $$
begin
  if new.share_exact_address and (tg_op='INSERT' or not old.share_exact_address) and not exists(
    select 1 from private.viewing_appointments a where a.id=new.appointment_id and private.is_property_member(a.property_id,'rooms')) then
    raise exception using errcode='PT403',message='FORBIDDEN';
  end if;
  return new;
end $$;
create or replace function api.get_viewing_directions(p_appointment_id uuid) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare appointment private.viewing_appointments; actor_side text; address text;
begin
  select * into appointment from private.viewing_appointments where id=p_appointment_id;
  actor_side:=private.connection_side(appointment.property_id,appointment.renter_account_id);
  if actor_side is null or appointment.status<>'confirmed'
     or not private.connection_parent_active(appointment.property_id,appointment.room_id)
     or not exists(select 1 from private.viewing_slots where appointment_id=appointment.id and state='confirmed'
          and ends_at>statement_timestamp() and
           ((actor_side='host' and private.is_property_member(appointment.property_id,'rooms'))
             or (actor_side='applicant' and share_exact_address))) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  select address_exact into address from private.properties where id=appointment.property_id;
  return jsonb_build_object('appointment_id',appointment.id,'address_exact',address);
end $$;

-- Closed history and inbox entries remain readable only within their scope.
create view api.my_notifications with(security_barrier=true) as
  select id,event_id,kind,case kind when 'message_sent' then 'conversation'
    when 'viewing_changed' then 'viewing' when 'rental_request_changed' then 'rental_request' end as resource_kind,
    resource_id,version,created_at,read_at
  from private.notifications where account_id=private.current_account_id();
create view api.my_conversations with(security_barrier=true) as
  select c.id,c.room_id,c.source_listing_id,c.status,c.last_message_seq,c.last_message_at,c.version,
    coalesce(c.last_message_at,c.created_at) as activity_at,m.side,m.last_read_seq,
    (select count(*) from private.messages t where t.conversation_id=c.id and t.seq>m.last_read_seq
      and t.sender_account_id<>m.account_id and t.hidden_at is null) as unread_count
  from private.conversations c join private.conversation_members m on m.conversation_id=c.id
  where m.account_id=private.current_account_id() and private.is_conversation_member(c.id);

create or replace function api.list_my_conversations(p_before_at timestamptz default null,p_before_id uuid default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  perform private.communication_actor();
  if p_limit is null or p_limit not between 1 and 100 or (p_before_at is null)<>(p_before_id is null) then raise exception using errcode='PT422',message='INVALID_CURSOR'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.activity_at desc,x.id desc),'[]') into items from (
    select * from api.my_conversations where p_before_at is null or (activity_at,id)<(p_before_at,p_before_id)
    order by activity_at desc,id desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit
    then jsonb_build_object('id',items->-1->'id','activity_at',items->-1->'activity_at') end);
end $$;
create or replace function api.list_my_notifications(p_before_at timestamptz default null,p_before_id uuid default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  perform private.communication_actor();
  if p_limit is null or p_limit not between 1 and 100 or (p_before_at is null)<>(p_before_id is null) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.created_at desc,x.id desc),'[]') into items from (
    select * from api.my_notifications where p_before_at is null or (created_at,id)<(p_before_at,p_before_id)
    order by created_at desc,id desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit
    then jsonb_build_object('id',items->-1->'id','created_at',items->-1->'created_at') end);
end $$;
revoke all on api.my_notifications,api.my_conversations from public,anon,authenticated,service_role;
grant select on api.my_notifications,api.my_conversations to authenticated;
grant execute on function private.is_conversation_member(uuid) to authenticated;
grant execute on function private.authorize_viewing_address_share() to postgres;
reset role;
create trigger db05_viewing_address_share before insert or update of share_exact_address on private.viewing_slots
 for each row execute function private.authorize_viewing_address_share();
set local role rentora_communication;
revoke execute on function private.authorize_viewing_address_share() from postgres;
reset role;
revoke create on schema private,api from rentora_communication;
revoke rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
