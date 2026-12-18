begin;
grant rentora_finance to current_user with set true,inherit false;
grant create on schema private to rentora_finance;
set local role rentora_finance;
create or replace function private.build_monthly_invoice(t private.tenancies,p_start date,p_due date) returns jsonb
language plpgsql set search_path='' as $$
declare agreement private.agreement_versions; period_end date; move_out_day date; fee jsonb; segments jsonb; all_segments jsonb:='[]';
  item jsonb; items jsonb; pos integer:=1; quantity numeric; rate bigint; amount bigint; total numeric; metered_kinds text[]:='{}';
begin
  if p_start is null or not isfinite(p_start) or extract(day from p_start)<>1 or p_due is null or not isfinite(p_due) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  if t.status not in ('active','ending','ended') or not exists(select 1 from private.rooms r join private.properties p on p.id=r.property_id
    where r.id=t.room_id and r.status<>'archived' and p.status<>'archived') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if t.activated_at is null or p_start<(t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date or t.current_agreement_version_id is null then
    raise exception using errcode='PT422',message='UNSUPPORTED_PARTIAL_PERIOD';
  end if;
  begin
    period_end:=(p_start+interval '1 month')::date;
  exception when datetime_field_overflow then raise exception using errcode='PT422',message='INVALID_INPUT';
  end;
  if t.status='ended' then
    select (effective_at at time zone 'Asia/Ho_Chi_Minh')::date into move_out_day
      from private.move_out_proposals where tenancy_id=t.id and status='completed';
    if not found or period_end>move_out_day then raise exception using errcode='PT422',message='UNSUPPORTED_PARTIAL_PERIOD'; end if;
  end if;
  select * into agreement from private.agreement_versions where tenancy_id=t.id and status='accepted'
    and term_start_on<=p_start and term_end_on>=period_end;
  if not found then raise exception using errcode='PT422',message='UNSUPPORTED_PARTIAL_PERIOD'; end if;
  total:=agreement.rent_vnd;
  items:=jsonb_build_array(jsonb_build_object('position',pos,'kind','rent','label','Tiền thuê','pricing_mode','fixed',
    'quantity',1,'unit_price_vnd',agreement.rent_vnd,'amount_vnd',agreement.rent_vnd));
  for fee in select value from jsonb_array_elements(agreement.fee_terms->'items') loop
    pos:=pos+1;
    if fee->>'cadence'<>'monthly' or fee->>'pricing_mode' not in ('fixed','per_use') then
      raise exception using errcode='PT422',message='UNSUPPORTED_FEE_BASIS';
    end if;
    rate:=(fee->>'amount_vnd')::bigint;
    segments:='[]';
    quantity:=1;
    if fee->>'pricing_mode'='per_use' then
      if fee->>'kind' not in ('electricity','water') or fee->>'kind'=any(metered_kinds) then
        raise exception using errcode='PT422',message='UNSUPPORTED_FEE_BASIS';
      end if;
      metered_kinds:=array_append(metered_kinds,fee->>'kind');
      segments:=private.meter_period_segments(t,fee->>'kind',fee->>'unit_label',p_start,period_end);
      select sum((value->>'quantity')::numeric) into quantity from jsonb_array_elements(segments);
      all_segments:=all_segments||jsonb_build_array(jsonb_build_object('position',pos,'segments',segments));
    end if;
    amount:=private.billing_money(round(quantity*rate,0));
    total:=total+amount;
    item:=jsonb_build_object('position',pos,'kind',fee->>'kind','label',fee->>'label','pricing_mode',fee->>'pricing_mode',
      'quantity',quantity,'unit_price_vnd',rate,'amount_vnd',amount,'unit_label',fee->>'unit_label');
    items:=items||jsonb_build_array(item);
  end loop;
  return jsonb_build_object('policy_version',1,'timezone','Asia/Ho_Chi_Minh','rounding','HALF_UP_PER_LINE_VND',
    'agreement_id',agreement.id,'agreement_version',agreement.version_no,'terms_hash',encode(agreement.terms_hash,'hex'),
    'fee_terms',agreement.fee_terms,'start_on',p_start,'end_on',period_end,'due_on',p_due,
    'items',items,'meter_sources',all_segments,'total_vnd',private.billing_money(total));
end $$;
reset role;
revoke create on schema private from rentora_finance;
revoke rentora_finance from current_user;
create function private.guard_final_meter_boundary() returns trigger language plpgsql set search_path='' as $$
begin
  if exists(select 1 from private.tenancy_final_readings where reading_id=old.id) then
    raise exception using errcode='PT409',message='READING_IN_USE';
  end if;
  return new;
end $$;
create trigger final_meter_boundary_immutable before update on private.meter_readings
  for each row execute function private.guard_final_meter_boundary();
revoke all on function private.guard_final_meter_boundary() from public,anon,authenticated;
commit;
