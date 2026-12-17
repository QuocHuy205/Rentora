begin;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema private to rentora_communication;
grant usage on schema realtime to rentora_communication;
grant insert on realtime.messages to rentora_communication;
create policy rentora_db05_emit on realtime.messages for insert to rentora_communication with check(
  private and extension='broadcast' and event='invalidate' and (
    topic ~ '^(conversation|user):[0-9a-f-]{36}$'));
create policy rentora_db05_client_no_publish on realtime.messages as restrictive for insert to anon,authenticated with check(false);
set local role rentora_communication;
create function private.authorize_communication_topic(p_topic text) returns boolean
language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.current_account_id(); target uuid;
begin
  if actor is null or p_topic is null or p_topic !~ '^(conversation|user):[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
    return false;
  end if;
  target:=split_part(p_topic,':',2)::uuid;
  if left(p_topic,5)='user:' then return actor=target; end if;
  return private.is_conversation_member(target);
end $$;
grant execute on function private.authorize_communication_topic(text) to authenticated,postgres;

create function private.emit_notification_invalidation() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  perform realtime.send(jsonb_build_object('id',new.event_id,'kind',new.kind,'version',new.version),
    'invalidate','user:'||new.account_id::text,true);
  return new;
end $$;
create function private.emit_message_invalidation() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  perform realtime.send(jsonb_build_object('id',case when tg_op='INSERT' then new.id else gen_random_uuid() end,
    'kind',case when tg_op='INSERT' then 'message_sent' else 'message_changed' end,'seq',new.seq),
    'invalidate','conversation:'||new.conversation_id::text,true);
  return new;
end $$;
create function private.emit_closed_conversation() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  perform realtime.send(jsonb_build_object('id',gen_random_uuid(),'kind','conversation_closed','version',new.version),
    'invalidate','conversation:'||new.id::text,true);
  return new;
end $$;
grant execute on function private.emit_notification_invalidation(),private.emit_message_invalidation(),private.emit_closed_conversation() to postgres;
reset role;
create policy rentora_db05_read on realtime.messages for select to authenticated using(
  extension='broadcast' and topic=realtime.topic() and private.authorize_communication_topic(realtime.topic()));
create trigger db05_notification_invalidation after insert on private.notifications for each row execute function private.emit_notification_invalidation();
create trigger db05_message_invalidation after insert or update of hidden_at on private.messages for each row execute function private.emit_message_invalidation();
create trigger db05_conversation_close_invalidation after update of status on private.conversations
 for each row when (old.status='open' and new.status='closed') execute function private.emit_closed_conversation();
set local role rentora_communication;
revoke execute on function private.authorize_communication_topic(text),private.emit_notification_invalidation(),
 private.emit_message_invalidation(),private.emit_closed_conversation() from postgres;
reset role;
revoke create on schema private from rentora_communication;
revoke rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
