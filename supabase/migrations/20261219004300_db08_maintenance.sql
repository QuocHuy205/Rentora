begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy;
set local role rentora_tenancy;
create function api.open_maintenance(p_tenancy_id uuid,p_title text,p_description text,p_evidence_asset_id uuid,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,null); actor uuid:=private.tenancy_actor();
  side text:=private.tenancy_side(t.property_id,t.tenant_account_id); ticket private.maintenance_requests; hash bytea; prior jsonb;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,btrim(p_title),btrim(p_description),p_evidence_asset_id)::text,'sha256');
  prior:=private.publication_replay(actor,'open_maintenance',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.status not in ('active','ending') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if p_title is null or length(btrim(p_title)) not between 1 and 120 or p_description is null
    or length(btrim(p_description)) not between 1 and 1000 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if p_evidence_asset_id is not null and not private.ready_tenancy_evidence(p_evidence_asset_id,t.id,actor,'maintenance_evidence') then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  end if;
  insert into private.maintenance_requests(tenancy_id,opened_by,title,description)
    values(t.id,actor,btrim(p_title),btrim(p_description)) returning * into ticket;
  insert into private.maintenance_timeline(ticket_id,tenancy_id,version,actor_account_id,side,kind,to_status,evidence_asset_id)
    values(ticket.id,t.id,1,actor,side,'transition','open',p_evidence_asset_id);
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'open_maintenance',p_idempotency_key,hash,ticket.id,ticket.status,ticket.version,
    t.property_id,t.room_id,'maintenance');
exception when unique_violation then raise exception using errcode='PT409',message='EVIDENCE_ALREADY_USED';
end $$;
create function api.transition_maintenance(p_ticket_id uuid,p_action text,p_text text,p_evidence_asset_id uuid,
 p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare ticket private.maintenance_requests; t private.tenancies; actor uuid:=private.tenancy_actor(); side text; old_status text; next_status text;
  body text:=nullif(btrim(p_text),''); reply boolean:=p_action='reply'; allowed boolean; hash bytea; prior jsonb;
begin
  select * into ticket from private.maintenance_requests where id=p_ticket_id;
  t:=private.lock_tenancy(ticket.tenancy_id,null);
  select * into strict ticket from private.maintenance_requests where id=p_ticket_id for update;
  actor:=private.tenancy_actor();
  side:=private.tenancy_side(t.property_id,t.tenant_account_id);
  if side='tenant' and t.status not in ('active','ending') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  hash:=extensions.digest(jsonb_build_array(ticket.id,p_action,body,p_evidence_asset_id,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'transition_maintenance',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if ticket.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  old_status:=ticket.status;
  allowed:=case old_status when 'open' then p_action in ('acknowledged','canceled','reply')
    when 'acknowledged' then p_action in ('in_progress','canceled','reply')
    when 'in_progress' then p_action in ('resolved','reply') when 'resolved' then p_action in ('closed','in_progress') else false end;
  if allowed is distinct from true then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if side='tenant' and not (reply or old_status='resolved' or (p_action='canceled' and ticket.opened_by=actor)) then
    raise exception using errcode='PT403',message='FORBIDDEN';
  end if;
  if (reply or p_action='canceled' or old_status='resolved' and p_action='in_progress') and body is null
    or length(body)>(case when reply then 500 else 160 end) then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if p_evidence_asset_id is not null and not private.ready_tenancy_evidence(p_evidence_asset_id,t.id,actor,'maintenance_evidence') then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  end if;
  next_status:=case when reply then old_status else p_action end;
  update private.maintenance_requests set status=next_status,version=version+1,
    closed_at=case when next_status in ('closed','canceled') then clock_timestamp() end where id=ticket.id returning * into ticket;
  insert into private.maintenance_timeline(ticket_id,tenancy_id,version,actor_account_id,side,kind,from_status,to_status,text,evidence_asset_id)
    values(ticket.id,t.id,ticket.version,actor,side,case when reply then 'reply' else 'transition' end,
      case when not reply then old_status end,case when not reply then next_status end,body,p_evidence_asset_id);
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'transition_maintenance',p_idempotency_key,hash,ticket.id,ticket.status,ticket.version,
    t.property_id,t.room_id,'maintenance');
exception when unique_violation then raise exception using errcode='PT409',message='EVIDENCE_ALREADY_USED';
end $$;
create function api.get_maintenance(p_ticket_id uuid,p_after_version bigint default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare ticket private.maintenance_requests; t private.tenancies; items jsonb;
begin
  select * into ticket from private.maintenance_requests where id=p_ticket_id;
  select * into t from private.tenancies where id=ticket.tenancy_id;
  if private.tenancy_side(t.property_id,t.tenant_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.version),'[]') into items from (
    select version,side,kind,from_status,to_status,text,evidence_asset_id,occurred_at from private.maintenance_timeline
      where ticket_id=ticket.id and (p_after_version is null or version>p_after_version) order by version limit p_limit
  ) x;
  return jsonb_build_object('id',ticket.id,'tenancy_id',t.id,'title',ticket.title,'description',ticket.description,'status',ticket.status,
    'version',ticket.version,'created_at',ticket.created_at,'closed_at',ticket.closed_at,'items',items,
    'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'version' end);
end $$;
create function api.list_maintenance(p_tenancy_id uuid,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; items jsonb;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  if private.tenancy_side(t.property_id,t.tenant_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select id,title,status,version,created_at,closed_at from private.maintenance_requests
      where tenancy_id=t.id and (p_after is null or id>p_after) order by id limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
grant execute on function api.open_maintenance(uuid,text,text,uuid,uuid),api.transition_maintenance(uuid,text,text,uuid,bigint,uuid),
 api.get_maintenance(uuid,bigint,integer),api.list_maintenance(uuid,uuid,integer) to authenticated;
reset role;
revoke create on schema private,api from rentora_tenancy;
revoke rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
