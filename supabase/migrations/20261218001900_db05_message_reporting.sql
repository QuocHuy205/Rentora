begin;
grant rentora_communication,rentora_publication to current_user with set true,inherit false;
grant create on schema private,api to rentora_publication;
alter table private.reports alter column listing_id drop not null;
alter table private.reports add column message_id uuid,
  add column target_kind text not null default 'listing',
  add constraint report_target check((target_kind='listing' and listing_id is not null and message_id is null)
    or (target_kind='message' and message_id is not null and listing_id is null)),
  add constraint report_message_scope foreign key(property_id,message_id) references private.messages(property_id,id)
  on delete restrict;
create unique index report_open_message_unique on private.reports(reporter_id,message_id,reason_code)
 where message_id is not null and status in ('submitted','in_review');
grant select(id,property_id,conversation_id,sender_account_id,body,sent_at,hidden_at) on private.messages to rentora_publication;
grant update(hidden_at) on private.messages to rentora_publication;
grant select(id,property_id,room_id) on private.conversations to rentora_publication;
create policy publication_message_read on private.messages for select to rentora_publication using(true);
create policy publication_message_hide on private.messages for update to rentora_publication using(true) with check(true);
create policy publication_conversation_read on private.conversations for select to rentora_publication using(true);
alter policy publication_audit on private.audit_events with check(action in
 ('save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','expire_listing','finalize_media','read_moderation_evidence','submit_message_report'));
set local role rentora_communication;
grant execute on function private.lock_conversation(uuid) to rentora_publication;
reset role;
set local role rentora_publication;

create function private.can_moderate_report(r private.reports) returns boolean language sql stable set search_path='' as $$
  select private.can_moderate(r.property_id,r.reporter_id) and
    (r.message_id is null or exists(select 1 from private.messages m where m.id=r.message_id
      and m.sender_account_id<>private.current_account_id()))
$$;
create function private.require_report_case(p_id uuid) returns private.reports
language plpgsql stable set search_path='' as $$
declare report private.reports; actor uuid:=private.current_account_id();
begin
  select * into report from private.reports where id=p_id;
  if not found or not private.can_moderate_report(report) or (report.assigned_to is not null and report.assigned_to<>actor) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  if not private.property_aal2() then raise exception using errcode='PT403',message='STEP_UP_REQUIRED'; end if;
  return report;
end $$;
create function api.submit_message_report(p_message_id uuid,p_reason_code text,p_idempotency_key uuid,p_note text default null)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.publication_actor(); thread private.conversations;
  message_row record; report private.reports; prior jsonb; payload_hash bytea; already_open boolean;
begin
  select id,conversation_id,sender_account_id,hidden_at into message_row from private.messages where id=p_message_id;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  thread:=private.lock_conversation(message_row.conversation_id);
  actor:=private.publication_actor();
  if message_row.sender_account_id=actor then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  if coalesce(p_reason_code,'') not in ('content','fraud','other') or length(p_note)>1000 then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_message_id,p_reason_code,p_note)::text,'sha256');
  prior:=private.publication_replay(actor,'submit_message_report',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  select * into report from private.reports where reporter_id=actor and message_id=p_message_id and reason_code=p_reason_code
    and status in ('submitted','in_review');
  already_open:=found;
  if not already_open then
    if exists(select 1 from private.messages where id=p_message_id and hidden_at is not null) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    insert into private.reports(property_id,target_kind,message_id,reporter_id,reason_code,note)
      values(thread.property_id,'message',p_message_id,actor,p_reason_code,p_note) returning * into report;
  end if;
  return private.publication_record(actor,'submit_message_report',p_idempotency_key,payload_hash,report.id,report.status,report.version,
    report.property_id,'report',thread.room_id,not already_open);
end $$;
create function api.get_message_report_evidence(p_report_id uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare report private.reports:=private.require_report_case(p_report_id); actor uuid:=private.current_account_id(); evidence jsonb; room_id uuid;
begin
  if report.target_kind<>'message' then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select c.room_id into room_id from private.messages m join private.conversations c on c.id=m.conversation_id where m.id=report.message_id;
  perform private.publication_lock(report.property_id,room_id);
  report:=private.require_report_case(p_report_id);
  select jsonb_build_object('message_id',m.id,'body',m.body,'sent_at',m.sent_at,'hidden',m.hidden_at is not null)
    into strict evidence from private.messages m where m.id=report.message_id;
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values(actor,'read_moderation_evidence',actor,report.version,gen_random_uuid(),report.property_id,'report',report.id,room_id);
  return evidence;
end $$;

-- Keep the listing/verification implementation and its existing idempotency keys.
alter function api.moderate_resource(text,uuid,text,text,text,timestamptz,bigint,uuid) set schema private;
alter function private.moderate_resource(text,uuid,text,text,text,timestamptz,bigint,uuid) rename to moderate_publication_resource;
revoke all on function private.moderate_publication_resource(text,uuid,text,text,text,timestamptz,bigint,uuid) from public,anon,authenticated;
create function api.moderate_resource(p_kind text,p_id uuid,p_action text,p_reason_code text,p_internal_note text,p_expires_at timestamptz,
 p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare report private.reports; message_room uuid; actor uuid; prior jsonb; payload_hash bytea; next_status text;
begin
  if p_kind='report' then select * into report from private.reports where id=p_id; end if;
  if report.message_id is null then
    return private.moderate_publication_resource(p_kind,p_id,p_action,p_reason_code,p_internal_note,p_expires_at,p_expected_version,p_idempotency_key);
  end if;
  report:=private.require_report_case(p_id);
  select c.room_id into message_room from private.messages m join private.conversations c on c.id=m.conversation_id where m.id=report.message_id;
  perform private.publication_lock(report.property_id,message_room);
  report:=private.require_report_case(p_id);
  actor:=private.current_account_id();
  if p_reason_code is null or p_reason_code !~ '^[a-z][a-z0-9_]{0,39}$' or length(p_internal_note)>1000 or p_expires_at is not null then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_kind,p_id,p_action,p_reason_code,p_internal_note,p_expires_at,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'moderate_resource',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  if report.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if p_action='claim' and report.status='submitted' then next_status:='in_review';
  elsif p_action in ('resolve','dismiss','resolve_remove') and report.status in ('submitted','in_review') then
    next_status:=case when p_action='dismiss' then 'dismissed' else 'resolved' end;
    if p_action='resolve_remove' then update private.messages set hidden_at=clock_timestamp() where id=report.message_id and hidden_at is null; end if;
  else raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  update private.reports set status=next_status,assigned_to=actor,version=version+1,
    closed_at=case when next_status in ('dismissed','resolved') then clock_timestamp() end
    where id=p_id returning * into report;
  insert into private.moderation_decisions(actor_account_id,report_id,action,reason_code,internal_note)
    values(actor,p_id,p_action,p_reason_code,p_internal_note);
  return private.publication_record(actor,'moderate_resource',p_idempotency_key,payload_hash,p_id,report.status,report.version,
    report.property_id,'report',message_room);
end $$;

alter function api.get_moderation_case(text,uuid) set schema private;
alter function private.get_moderation_case(text,uuid) rename to get_publication_case;
revoke all on function private.get_publication_case(text,uuid) from public,anon,authenticated;
create function api.get_moderation_case(p_kind text,p_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare report private.reports;
begin
  if p_kind='report' then report:=private.require_report_case(p_id);
    return jsonb_build_object('id',p_id,'listing_id',report.listing_id,'message_id',report.message_id,'target_kind',report.target_kind,
      'status',report.status,'version',report.version,'reason_code',report.reason_code,'note',report.note,'evidence_asset_id',report.evidence_asset_id);
  end if;
  return private.get_publication_case(p_kind,p_id);
end $$;
create or replace function api.moderation_queue(p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  if not exists(select 1 from private.system_role_assignments where account_id=private.current_account_id() and role='moderator' and revoked_at is null) then
    raise exception using errcode='PT403',message='FORBIDDEN';
  end if;
  if not private.property_aal2() then raise exception using errcode='PT403',message='STEP_UP_REQUIRED'; end if;
  if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select id,kind,property_id,status,version from (
      select l.id,'listing'::text as kind,l.property_id,l.status,l.version from private.listings l
        where l.status='in_review' and private.can_moderate(l.property_id,l.created_by)
      union all select r.id,'report',r.property_id,r.status,r.version from private.reports r
        where r.status in ('submitted','in_review') and private.can_moderate_report(r)
          and (r.assigned_to is null or r.assigned_to=private.current_account_id())
      union all select v.id,'verification',v.property_id,v.state,v.version from private.verification_cases v
        where v.state='pending' and private.can_moderate(v.property_id,v.submitted_by) and v.subject_account_id<>private.current_account_id()
    ) q where p_after is null or id>p_after order by id limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
create or replace function api.list_my_reports(p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.publication_actor(); items jsonb;
begin
  if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from
    (select id,listing_id,message_id,target_kind,status,reason_code,created_at from private.reports
      where reporter_id=actor and (p_after is null or id>p_after) order by id limit p_limit) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
grant execute on function api.submit_message_report(uuid,text,uuid,text),api.get_message_report_evidence(uuid),
 api.get_moderation_case(text,uuid),api.moderate_resource(text,uuid,text,text,text,timestamptz,bigint,uuid) to authenticated;
reset role;
revoke create on schema private,api from rentora_publication;
revoke rentora_communication,rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
