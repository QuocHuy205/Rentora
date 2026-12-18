begin;
grant rentora_finance to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance;
alter table private.room_meters add column version bigint not null default 1 check(version>0);
grant update(version) on private.room_meters to rentora_finance;
create table private.meter_replacements (
  old_meter_id uuid primary key,
  new_meter_id uuid not null unique,
  room_id uuid not null,
  utility_kind text not null,
  closing_reading_id uuid not null,
  opening_reading_id uuid not null,
  replaced_on date not null,
  recorded_by uuid not null references private.accounts(id),
  foreign key(room_id,utility_kind,old_meter_id) references private.room_meters(room_id,utility_kind,id),
  foreign key(room_id,utility_kind,new_meter_id) references private.room_meters(room_id,utility_kind,id),
  foreign key(old_meter_id,closing_reading_id) references private.meter_readings(meter_id,id),
  foreign key(new_meter_id,opening_reading_id) references private.meter_readings(meter_id,id),
  check(old_meter_id<>new_meter_id)
);
alter table private.meter_replacements enable row level security;
revoke all on private.meter_replacements from public,anon,authenticated,service_role;
grant select,insert on private.meter_replacements to rentora_finance;
create policy finance_read on private.meter_replacements for select to rentora_finance using(true);
create policy finance_insert on private.meter_replacements for insert to rentora_finance with check(true);
create trigger replacements_immutable before update or delete on private.meter_replacements
  for each row execute function private.deny_audit_mutation();
create function private.guard_meter_reading_history() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.superseded_at is not null or new.superseded_at is null
    or (to_jsonb(old)-'superseded_at') is distinct from (to_jsonb(new)-'superseded_at') then
    raise exception using errcode='23514',message='READING_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger meter_reading_history_immutable before update or delete on private.meter_readings
  for each row execute function private.guard_meter_reading_history();
revoke all on function private.guard_meter_reading_history() from public,anon,authenticated;

set local role rentora_finance;
create function private.require_billing_meter(t private.tenancies,p_meter uuid,p_day date,p_value numeric) returns private.room_meters
language plpgsql set search_path='' as $$
declare meter private.room_meters;
begin
  if t.status not in ('active','ending') or not exists(select 1 from private.rooms where id=t.room_id and status<>'archived') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  if p_day is null or not isfinite(p_day) or p_day<(t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date
    or p_day>private.billing_today() or p_value is null or p_value not between 0 and 99999999999 or scale(p_value)>3 then
    raise exception using errcode='PT422',message='INVALID_READING';
  end if;
  select * into meter from private.room_meters where id=p_meter and room_id=t.room_id for update;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_day<meter.opened_on or p_day>meter.closed_on or p_value<meter.opening_value then
    raise exception using errcode='PT422',message='INVALID_READING';
  end if;
  return meter;
end $$;
create function api.record_meter_reading(p_tenancy_id uuid,p_meter_id uuid,p_read_on date,p_value numeric,p_supersedes_id uuid,
 p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_billing_tenancy(p_tenancy_id,'finance'); actor uuid:=private.billing_actor();
  meter private.room_meters; source private.meter_readings; reading private.meter_readings; prior jsonb; hash bytea;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_meter_id,p_read_on,p_value,p_supersedes_id,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'record_meter_reading',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  meter:=private.require_billing_meter(t,p_meter_id,p_read_on,p_value);
  if meter.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if p_supersedes_id is null then
    if meter.closed_on is not null or exists(select 1 from private.meter_readings where meter_id=meter.id and superseded_at is null
       and (read_on>=p_read_on or value>p_value)) then raise exception using errcode='PT409',message='READING_OUT_OF_ORDER'; end if;
  else
    select * into source from private.meter_readings where id=p_supersedes_id and meter_id=meter.id and read_on=p_read_on and superseded_at is null;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    if p_read_on=meter.opened_on or exists(select 1 from private.tenancy_initial_readings where reading_id=source.id)
       or exists(select 1 from private.meter_replacements where source.id in (closing_reading_id,opening_reading_id))
       or exists(select 1 from private.invoice_reading_sources s join private.invoices i on i.id=s.invoice_id
          where s.reading_id=source.id and i.status='issued') then raise exception using errcode='PT409',message='READING_IN_USE'; end if;
    if exists(select 1 from private.meter_readings where meter_id=meter.id and superseded_at is null
       and ((read_on<p_read_on and value>p_value) or (read_on>p_read_on and value<p_value))) then
      raise exception using errcode='PT409',message='READING_OUT_OF_ORDER';
    end if;
    update private.meter_readings set superseded_at=clock_timestamp() where id=source.id;
  end if;
  insert into private.meter_readings(meter_id,recorded_by,read_on,value,supersedes_id)
    values(meter.id,actor,p_read_on,p_value,p_supersedes_id) returning * into reading;
  update private.room_meters set version=version+1 where id=meter.id returning * into meter;
  perform private.bump_billing(t,actor,'meter',false);
  return private.billing_receipt(actor,'record_meter_reading',p_idempotency_key,hash,'recorded',meter.version,t,reading.id,'meter',
    jsonb_build_object('meter_id',meter.id,'read_on',reading.read_on));
end $$;
create function api.replace_room_meter(p_tenancy_id uuid,p_meter_id uuid,p_read_on date,p_closing_value numeric,p_opening_value numeric,
 p_serial text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_billing_tenancy(p_tenancy_id,'finance'); actor uuid:=private.billing_actor();
  meter private.room_meters; successor private.room_meters; reading private.meter_readings; opening private.meter_readings;
  prior jsonb; hash bytea;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_meter_id,p_read_on,p_closing_value,p_opening_value,p_serial,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'replace_room_meter',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  meter:=private.require_billing_meter(t,p_meter_id,p_read_on,p_closing_value);
  if meter.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if p_opening_value is null or p_opening_value not between 0 and 99999999999 or scale(p_opening_value)>3 or length(p_serial)>100
    or p_read_on<=meter.opened_on then raise exception using errcode='PT422',message='INVALID_READING'; end if;
  if meter.closed_on is not null or exists(select 1 from private.meter_readings where meter_id=meter.id and superseded_at is null
      and (read_on>p_read_on or value>p_closing_value)) then raise exception using errcode='PT409',message='READING_OUT_OF_ORDER'; end if;
  select * into reading from private.meter_readings where meter_id=meter.id and read_on=p_read_on and superseded_at is null;
  if not found then
    insert into private.meter_readings(meter_id,recorded_by,read_on,value)
      values(meter.id,actor,p_read_on,p_closing_value) returning * into reading;
  elsif reading.value<>p_closing_value then raise exception using errcode='PT409',message='READING_OUT_OF_ORDER';
  end if;
  update private.room_meters set closed_on=p_read_on,version=version+1 where id=meter.id;
  insert into private.room_meters(room_id,utility_kind,unit_label,serial,opened_on,opening_value,previous_meter_id)
    values(meter.room_id,meter.utility_kind,meter.unit_label,nullif(btrim(p_serial),''),p_read_on,p_opening_value,meter.id)
    returning * into successor;
  insert into private.meter_readings(meter_id,recorded_by,read_on,value)
    values(successor.id,actor,p_read_on,p_opening_value) returning * into opening;
  insert into private.meter_replacements(old_meter_id,new_meter_id,room_id,utility_kind,closing_reading_id,opening_reading_id,replaced_on,recorded_by)
    values(meter.id,successor.id,meter.room_id,meter.utility_kind,reading.id,opening.id,p_read_on,actor);
  perform private.bump_billing(t,actor,'meter',false);
  return private.billing_receipt(actor,'replace_room_meter',p_idempotency_key,hash,'active',successor.version,t,successor.id,'meter',
    jsonb_build_object('old_meter_id',meter.id,'closing_reading_id',reading.id,'opening_reading_id',opening.id));
end $$;

create function api.list_billing_meters(p_tenancy_id uuid,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; items jsonb; term_end date;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  if private.billing_side(t) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select term_end_on into term_end from private.agreement_versions where id=t.current_agreement_version_id;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select id,utility_kind,unit_label,opened_on,closed_on,version,
      case when private.billing_side(t)='finance' then serial end as serial
    from private.room_meters where room_id=t.room_id and t.activated_at is not null
      and opened_on<=term_end and (closed_on is null or closed_on>=(t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date)
      and (p_after is null or id>p_after) order by id limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
create function api.list_meter_readings(p_tenancy_id uuid,p_meter_id uuid,p_before_on date default null,p_before_id uuid default null,
 p_limit integer default 30) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; items jsonb; term_end date;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  if private.billing_side(t) is null or not exists(select 1 from private.room_meters where id=p_meter_id and room_id=t.room_id) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  if p_limit is null or p_limit not between 1 and 100 or (p_before_on is null)<>(p_before_id is null) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  select term_end_on into term_end from private.agreement_versions where id=t.current_agreement_version_id;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.read_on desc,x.id desc),'[]') into items from (
    select id,read_on,value,supersedes_id,superseded_at from private.meter_readings where meter_id=p_meter_id
      and read_on between (t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date and term_end
      and (p_before_on is null or (read_on,id)<(p_before_on,p_before_id))
      order by read_on desc,id desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then
    jsonb_build_object('read_on',items->-1->'read_on','id',items->-1->'id') end);
end $$;
grant execute on function api.record_meter_reading(uuid,uuid,date,numeric,uuid,bigint,uuid),
 api.replace_room_meter(uuid,uuid,date,numeric,numeric,text,bigint,uuid),api.list_billing_meters(uuid,uuid,integer),
 api.list_meter_readings(uuid,uuid,date,uuid,integer) to authenticated;
reset role;
revoke create on schema private,api from rentora_finance;
revoke rentora_finance from current_user;
notify pgrst,'reload schema';
commit;
