begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private to rentora_tenancy;
set local role rentora_tenancy;
create or replace function private.validate_move_out_readings(t private.tenancies,p_day date,p_values jsonb) returns jsonb
language plpgsql set search_path='' as $$
declare utility text; entry jsonb; meter private.room_meters; reading private.meter_readings; reading_value numeric;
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
    reading_value:=(entry->>'value')::numeric;
    select * into meter from private.room_meters where id=(entry->>'meter_id')::uuid and room_id=t.room_id and utility_kind=utility
      and opened_on<=p_day and (closed_on is null or closed_on>p_day);
    if not found or reading_value not between 0 and 99999999999 or scale(reading_value)>3 or reading_value<meter.opening_value
      or exists(select 1 from private.meter_readings r where r.meter_id=meter.id and r.superseded_at is null
        and (r.read_on>p_day or r.value>reading_value)) then raise exception using errcode='PT422',message='INVALID_READING'; end if;
    select * into reading from private.meter_readings where meter_id=meter.id and read_on=p_day and superseded_at is null;
    if found and reading.value<>reading_value then raise exception using errcode='PT422',message='INVALID_READING'; end if;
    result:=result||jsonb_build_array(jsonb_build_object('kind',utility,'meter_id',meter.id,'value',reading_value,'reading_id',reading.id));
  end loop;
  if (select count(*) from jsonb_object_keys(p_values))<>jsonb_array_length(result) then raise exception using errcode='PT422',message='INVALID_READING'; end if;
  return result;
end $$;
reset role;
revoke create on schema private from rentora_tenancy;
revoke rentora_tenancy from current_user;
commit;
