begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy;
set local role rentora_tenancy;
create function api.schedule_checkout(p_tenancy_id uuid,p_scheduled_on date,p_note text,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor();
  next_version integer; scheduled private.checkout_schedules; hash bytea; prior jsonb;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_scheduled_on,p_note,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'schedule_checkout',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if t.status not in ('active','ending') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if p_scheduled_on is null or not isfinite(p_scheduled_on) or p_scheduled_on<(clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date
    or length(p_note)>500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  update private.checkout_schedules set status='superseded',resolved_by=actor where tenancy_id=t.id and status='scheduled';
  update private.move_out_proposals set status='superseded' where tenancy_id=t.id and status='prepared';
  update private.agreement_versions set status='superseded' where tenancy_id=t.id and kind='renewal' and status='offered';
  select coalesce(max(version_no),0)+1 into next_version from private.checkout_schedules where tenancy_id=t.id;
  insert into private.checkout_schedules(tenancy_id,version_no,scheduled_on,note,scheduled_by)
    values(t.id,next_version,p_scheduled_on,p_note,actor) returning * into scheduled;
  update private.tenancies set status='ending',version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'schedule_checkout',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('schedule_id',scheduled.id,'schedule_version',scheduled.version_no));
end $$;
create function api.withdraw_checkout(p_tenancy_id uuid,p_schedule_id uuid,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,null); actor uuid:=private.tenancy_actor();
  side text:=private.tenancy_side(t.property_id,t.tenant_account_id); scheduled private.checkout_schedules; done boolean; hash bytea; prior jsonb;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_schedule_id,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'withdraw_checkout',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  select * into scheduled from private.checkout_schedules where id=p_schedule_id and tenancy_id=t.id and status='scheduled' for update;
  if not found or t.status<>'ending' or scheduled.withdrawal_side=side then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  done:=t.tenant_account_id is null or scheduled.withdrawal_side is not null;
  if done and scheduled.withdrawal_by is not null and not exists(select 1 from private.accounts a where a.id=scheduled.withdrawal_by
      and a.status='active' and (scheduled.withdrawal_side='tenant' and a.id=t.tenant_account_id
        or scheduled.withdrawal_side='host' and exists(select 1 from private.property_memberships m
          where m.property_id=t.property_id and m.account_id=a.id and m.status='active' and m.can_manage_rooms))) then
    raise exception using errcode='PT409',message='HANDOVER_PARTY_CHANGED';
  end if;
  if done then
    update private.checkout_schedules set status='withdrawn',resolved_by=actor where id=scheduled.id;
    update private.move_out_proposals set status='superseded' where schedule_id=scheduled.id and status='prepared';
    update private.tenancies set status='active',version=version+1 where id=t.id returning * into t;
  else
    update private.checkout_schedules set withdrawal_by=actor,withdrawal_side=side,withdrawal_at=clock_timestamp() where id=scheduled.id;
    update private.tenancies set version=version+1 where id=t.id returning * into t;
  end if;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'withdraw_checkout',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('schedule_id',scheduled.id,'withdrawn',done));
end $$;
create function private.validate_move_out_readings(t private.tenancies,p_day date,p_values jsonb) returns jsonb
language plpgsql set search_path='' as $$
declare utility text; entry jsonb; meter private.room_meters; reading private.meter_readings; value numeric;
  result jsonb:='[]'; activated_day date:=(t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date;
begin
  if jsonb_typeof(p_values) is distinct from 'object' or (p_values-array['electricity','water'])<>'{}'::jsonb then
    raise exception using errcode='PT422',message='INVALID_READING';
  end if;
  for utility in select distinct f.value->>'kind' from private.agreement_versions a
      cross join lateral jsonb_array_elements(a.fee_terms->'items') f
      where a.tenancy_id=t.id and a.status='accepted' and a.term_start_on<greatest(p_day,activated_day+1) and a.term_end_on>activated_day
        and f.value->>'pricing_mode'='per_use' and f.value->>'kind' in ('electricity','water') order by 1 loop
    entry:=p_values->utility;
    if jsonb_typeof(entry) is distinct from 'object' or (entry-array['meter_id','value'])<>'{}'::jsonb
      or coalesce(entry->>'meter_id','') !~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$'
      or jsonb_typeof(entry->'value') is distinct from 'number' then
      raise exception using errcode='PT422',message='FINAL_READING_REQUIRED';
    end if;
    value:=(entry->>'value')::numeric;
    select * into meter from private.room_meters where id=(entry->>'meter_id')::uuid and room_id=t.room_id and utility_kind=utility
      and opened_on<=p_day and (closed_on is null or closed_on>p_day);
    if not found or value not between 0 and 99999999999 or scale(value)>3 or value<meter.opening_value
      or exists(select 1 from private.meter_readings r where r.meter_id=meter.id and r.superseded_at is null
        and (r.read_on>p_day or r.value>value)) then raise exception using errcode='PT422',message='INVALID_READING'; end if;
    select * into reading from private.meter_readings where meter_id=meter.id and read_on=p_day and superseded_at is null;
    if found and reading.value<>value then raise exception using errcode='PT422',message='INVALID_READING'; end if;
    result:=result||jsonb_build_array(jsonb_build_object('kind',utility,'meter_id',meter.id,'value',value,'reading_id',reading.id));
  end loop;
  if (select count(*) from jsonb_object_keys(p_values))<>jsonb_array_length(result) then raise exception using errcode='PT422',message='INVALID_READING'; end if;
  return result;
end $$;
create function api.prepare_move_out(p_tenancy_id uuid,p_schedule_id uuid,p_effective_at timestamptz,p_checklist_complete boolean,
 p_readings jsonb,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor(); next_version integer;
  proposal private.move_out_proposals; hash bytea; prior jsonb;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_schedule_id,extract(epoch from p_effective_at),p_checklist_complete,p_readings,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'prepare_move_out',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if t.status<>'ending' or not exists(select 1 from private.checkout_schedules where id=p_schedule_id and tenancy_id=t.id and status='scheduled') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  if p_checklist_complete is distinct from true or p_effective_at is null or not isfinite(p_effective_at)
    or p_effective_at<t.activated_at or p_effective_at>clock_timestamp() then raise exception using errcode='PT422',message='INVALID_HANDOVER_DATE'; end if;
  perform private.validate_move_out_readings(t,(p_effective_at at time zone 'Asia/Ho_Chi_Minh')::date,p_readings);
  update private.move_out_proposals set status='superseded' where tenancy_id=t.id and status='prepared';
  select coalesce(max(version_no),0)+1 into next_version from private.move_out_proposals where tenancy_id=t.id;
  insert into private.move_out_proposals(tenancy_id,schedule_id,version_no,prepared_by,effective_at,checklist_complete,readings)
    values(t.id,p_schedule_id,next_version,actor,p_effective_at,true,p_readings) returning * into proposal;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'prepare_move_out',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('proposal_id',proposal.id,'proposal_version',proposal.version_no));
end $$;
create function api.confirm_move_out(p_tenancy_id uuid,p_proposal_id uuid,p_evidence_asset_id uuid,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,null); actor uuid:=private.tenancy_actor();
  side text:=private.tenancy_side(t.property_id,t.tenant_account_id); external boolean:=t.tenant_account_id is null;
  proposal private.move_out_proposals; allocation private.room_allocations; day date; cutoff date;
  hash bytea; prior jsonb; done boolean; entry jsonb; reading uuid; meter uuid;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_proposal_id,p_evidence_asset_id,p_expected_version,side)::text,'sha256');
  prior:=private.publication_replay(actor,'confirm_move_out',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  select p.* into proposal from private.move_out_proposals p join private.checkout_schedules s on s.id=p.schedule_id
    where p.id=p_proposal_id and p.tenancy_id=t.id and p.status='prepared' and s.status='scheduled';
  if not found or t.status<>'ending' then raise exception using errcode='PT409',message='HANDOVER_UNAVAILABLE'; end if;
  if external and (side<>'host' or not private.ready_tenancy_evidence(p_evidence_asset_id,t.id,actor,'checkout_evidence')) then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  elsif not external and p_evidence_asset_id is not null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  insert into private.move_out_confirmations(proposal_id,tenancy_id,side,actor_account_id,method,evidence_asset_id)
    values(proposal.id,t.id,side,actor,case when external then 'recorded_external' else 'online' end,p_evidence_asset_id);
  done:=external or (select count(*) from private.move_out_confirmations where proposal_id=proposal.id)=2;
  if done then
    if exists(select 1 from private.move_out_confirmations c join private.accounts a on a.id=c.actor_account_id
       where c.proposal_id=proposal.id and (a.status<>'active' or (c.side='tenant' and a.id is distinct from t.tenant_account_id)
         or (c.side='host' and not exists(select 1 from private.property_memberships m where m.property_id=t.property_id
           and m.account_id=a.id and m.status='active' and m.can_manage_rooms)))) then
      raise exception using errcode='PT409',message='HANDOVER_PARTY_CHANGED';
    end if;
    day:=(proposal.effective_at at time zone 'Asia/Ho_Chi_Minh')::date;
    if proposal.effective_at>clock_timestamp() or proposal.effective_at<t.activated_at then
      raise exception using errcode='PT409',message='INVALID_HANDOVER_DATE';
    end if;
    select * into allocation from private.room_allocations where tenancy_id=t.id and state='confirmed' for update;
    if not found then raise exception using errcode='PT409',message='ALLOCATION_REQUIRED'; end if;
    for entry in select value from jsonb_array_elements(private.validate_move_out_readings(t,day,proposal.readings)) loop
      reading:=(entry->>'reading_id')::uuid; meter:=(entry->>'meter_id')::uuid;
      if reading is null then
        insert into private.meter_readings(meter_id,recorded_by,read_on,value)
          values(meter,proposal.prepared_by,day,(entry->>'value')::numeric) returning id into reading;
        update private.room_meters set version=version+1 where id=meter;
      end if;
      insert into private.tenancy_final_readings(tenancy_id,proposal_id,room_id,utility_kind,meter_id,reading_id)
        values(t.id,proposal.id,t.room_id,entry->>'kind',meter,reading);
    end loop;
    cutoff:=case when day>allocation.start_on then least(allocation.end_on,day) else allocation.end_on end;
    insert into private.allocation_adjustments(tenancy_id,allocation_id,kind,previous_end_on,new_end_on,actor_account_id)
      values(t.id,allocation.id,'move_out',allocation.end_on,cutoff,actor);
    update private.room_allocations set state='released',released_at=clock_timestamp(),end_on=cutoff where id=allocation.id;
    update private.move_out_proposals set status='completed' where id=proposal.id;
    update private.checkout_schedules set status='completed',resolved_by=actor where id=proposal.schedule_id;
    update private.agreement_versions set status='superseded' where tenancy_id=t.id and kind='renewal' and status='offered';
  end if;
  update private.tenancies set status=case when done then 'ended' else status end,version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'confirm_move_out',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('proposal_id',proposal.id,'occupancy_ended',done));
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_CONFIRMATION';
end $$;
create function api.get_checkout(p_tenancy_id uuid,p_before_version integer default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; items jsonb;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  if private.tenancy_side(t.property_id,t.tenant_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.version_no desc),'[]') into items from (
    select p.id,p.schedule_id,p.version_no,p.effective_at,p.status,p.readings,p.checklist_complete,
      coalesce((select jsonb_agg(jsonb_build_object('side',c.side,'method',c.method,'evidence_asset_id',c.evidence_asset_id,'confirmed_at',c.confirmed_at) order by c.side)
        from private.move_out_confirmations c where c.proposal_id=p.id),'[]') as confirmations
    from private.move_out_proposals p where p.tenancy_id=t.id and (p_before_version is null or p.version_no<p_before_version)
    order by p.version_no desc limit p_limit
  ) x;
  return jsonb_build_object('tenancy_id',t.id,'status',t.status,'version',t.version,'items',items,
    'final_billing',case when t.status='ended' then private.final_billing_dependencies(t) end,
    'schedule',(select jsonb_build_object('id',s.id,'scheduled_on',s.scheduled_on,'note',s.note,'status',s.status,
      'version_no',s.version_no,'withdrawal_side',s.withdrawal_side) from private.checkout_schedules s where s.tenancy_id=t.id
      order by s.version_no desc limit 1),
    'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'version_no' end);
end $$;
grant execute on function api.schedule_checkout(uuid,date,text,bigint,uuid),api.withdraw_checkout(uuid,uuid,bigint,uuid),
 api.prepare_move_out(uuid,uuid,timestamptz,boolean,jsonb,bigint,uuid),api.confirm_move_out(uuid,uuid,uuid,bigint,uuid),
 api.get_checkout(uuid,integer,integer) to authenticated;
reset role;
revoke create on schema private,api from rentora_tenancy;
revoke rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
