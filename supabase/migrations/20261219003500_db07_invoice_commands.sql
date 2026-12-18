begin;
grant rentora_finance to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance;
set local role rentora_finance;
create function private.invoice_net(p_invoice uuid) returns numeric language sql stable set search_path='' as $$
  select coalesce(sum(p.amount_vnd) filter(where v.payment_id is null),0)
    from private.payments p left join private.payment_reversals v on v.payment_id=p.id where p.invoice_id=p_invoice
$$;
create function private.meter_period_segments(t private.tenancies,p_kind text,p_unit text,p_start date,p_end date) returns jsonb
language plpgsql set search_path='' as $$
declare meter private.room_meters; lower_on date; upper_on date; cursor_on date:=p_start;
  first_read private.meter_readings; last_read private.meter_readings; readings jsonb; segments jsonb:='[]';
begin
  for meter in select * from private.room_meters where room_id=t.room_id and utility_kind=p_kind
      and opened_on<p_end and (closed_on is null or closed_on>p_start) order by opened_on,id loop
    lower_on:=greatest(p_start,meter.opened_on);
    upper_on:=least(p_end,coalesce(meter.closed_on,p_end));
    if lower_on<>cursor_on or upper_on<=lower_on or p_unit is distinct from meter.unit_label then
      raise exception using errcode='PT409',message='METER_BOUNDARY_REQUIRED';
    end if;
    select * into first_read from private.meter_readings where meter_id=meter.id and read_on=lower_on and superseded_at is null;
    select * into last_read from private.meter_readings where meter_id=meter.id and read_on=upper_on and superseded_at is null;
    if first_read.id is null or last_read.id is null or last_read.value<first_read.value then
      raise exception using errcode='PT409',message='METER_BOUNDARY_REQUIRED';
    end if;
    select jsonb_agg(jsonb_build_object('id',r.id,'read_on',r.read_on,'value',r.value) order by r.read_on,r.id)
      into readings from private.meter_readings r where r.meter_id=meter.id and r.read_on between lower_on and upper_on and r.superseded_at is null;
    segments:=segments||jsonb_build_array(jsonb_build_object('meter_id',meter.id,'unit_label',meter.unit_label,'start_on',lower_on,
      'end_on',upper_on,'from_reading_id',first_read.id,'to_reading_id',last_read.id,'quantity',last_read.value-first_read.value,'readings',readings));
    cursor_on:=upper_on;
  end loop;
  if cursor_on<>p_end then raise exception using errcode='PT409',message='METER_BOUNDARY_REQUIRED'; end if;
  return segments;
end $$;
create function private.build_monthly_invoice(t private.tenancies,p_start date,p_due date) returns jsonb
language plpgsql set search_path='' as $$
declare agreement private.agreement_versions; period_end date; fee jsonb; segments jsonb; all_segments jsonb:='[]';
  item jsonb; items jsonb; pos integer:=1; quantity numeric; rate bigint; amount bigint; total numeric; metered_kinds text[]:='{}';
begin
  if p_start is null or not isfinite(p_start) or extract(day from p_start)<>1 or p_due is null or not isfinite(p_due) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  if t.status not in ('active','ending') or not exists(select 1 from private.rooms r join private.properties p on p.id=r.property_id
    where r.id=t.room_id and r.status<>'archived' and p.status<>'archived') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  select * into agreement from private.agreement_versions where id=t.current_agreement_version_id and tenancy_id=t.id and status='accepted';
  if not found then raise exception using errcode='PT409',message='AGREEMENT_REQUIRED'; end if;
  if p_start<agreement.term_start_on or p_start>=agreement.term_end_on
    or p_start<(t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date or agreement.term_end_on-p_start<28 then
    raise exception using errcode='PT422',message='UNSUPPORTED_PARTIAL_PERIOD';
  end if;
  period_end:=(p_start+interval '1 month')::date;
  if period_end>agreement.term_end_on then raise exception using errcode='PT422',message='UNSUPPORTED_PARTIAL_PERIOD'; end if;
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
create function api.draft_invoice(p_tenancy_id uuid,p_period_start_on date,p_due_on date,p_supersedes_id uuid,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_billing_tenancy(p_tenancy_id,'finance'); actor uuid:=private.billing_actor();
  i private.invoices; predecessor uuid; payload_hash bytea; prior jsonb; snapshot jsonb;
begin
  payload_hash:=extensions.digest(jsonb_build_array(t.id,p_period_start_on,p_due_on,p_supersedes_id)::text,'sha256');
  prior:=private.publication_replay(actor,'draft_invoice',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  select id into predecessor from private.invoices where tenancy_id=t.id and period_start_on=p_period_start_on and status='void'
    order by created_at desc,id desc limit 1;
  if p_supersedes_id is distinct from predecessor then raise exception using errcode='PT409',message='INVALID_INVOICE_LINEAGE'; end if;
  snapshot:=private.build_monthly_invoice(t,p_period_start_on,p_due_on);
  insert into private.invoices(tenancy_id,room_id,agreement_version_id,supersedes_id,period_start_on,period_end_on,
    due_on,total_vnd,source_snapshot,source_hash)
    values(t.id,t.room_id,(snapshot->>'agreement_id')::uuid,p_supersedes_id,p_period_start_on,(snapshot->>'end_on')::date,
      p_due_on,(snapshot->>'total_vnd')::bigint,snapshot,extensions.digest(snapshot::text,'sha256')) returning * into i;
  insert into private.invoice_items(invoice_id,position,kind,label,pricing_mode,quantity,unit_price_vnd,amount_vnd,unit_label)
    select i.id,x.position,x.kind,x.label,x.pricing_mode,x.quantity,x.unit_price_vnd,x.amount_vnd,x.unit_label
    from jsonb_to_recordset(snapshot->'items') as x(position int,kind text,label text,pricing_mode text,quantity numeric,unit_price_vnd bigint,amount_vnd bigint,unit_label text);
  insert into private.invoice_reading_sources(invoice_id,reading_id)
    select distinct i.id,(r.value->>'id')::uuid from jsonb_array_elements(snapshot->'meter_sources') f
      cross join lateral jsonb_array_elements(f.value->'segments') s cross join lateral jsonb_array_elements(s.value->'readings') r;
  perform private.bump_billing(t,actor,'invoice',false);
  return private.billing_receipt(actor,'draft_invoice',p_idempotency_key,payload_hash,i.status,i.version,t,i.id,'invoice',
    jsonb_build_object('total_vnd',i.total_vnd));
exception when exclusion_violation or unique_violation then raise exception using errcode='PT409',message='BILLING_PERIOD_CONFLICT';
end $$;
create function private.change_invoice(p_id uuid,p_operation text,p_reason text,p_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare i private.invoices:=private.lock_billing_invoice(p_id,'finance'); actor uuid:=private.billing_actor();
  t private.tenancies; payload_hash bytea; prior jsonb; recomputed jsonb; snapshot_changed boolean:=false;
begin
  select * into strict t from private.tenancies where id=i.tenancy_id;
  payload_hash:=extensions.digest(jsonb_build_array(i.id,p_reason,p_version)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,payload_hash);
  if prior is not null then return prior; end if;
  if i.version is distinct from p_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if p_operation='issue_invoice' then
    if i.status<>'draft' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    begin
      recomputed:=private.build_monthly_invoice(t,i.period_start_on,i.due_on);
    exception when sqlstate 'PT409' or sqlstate 'PT422' then snapshot_changed:=true;
    end;
    if snapshot_changed or i.source_hash is distinct from extensions.digest(recomputed::text,'sha256') then
      raise exception using errcode='PT409',message='STALE_DRAFT';
    end if;
    if (select sum(amount_vnd) from private.invoice_items where invoice_id=i.id) is distinct from i.total_vnd::numeric then
      raise exception using errcode='PT409',message='INVOICE_TOTAL_MISMATCH';
    end if;
    update private.invoices set status='issued',issued_at=clock_timestamp(),version=version+1 where id=i.id returning * into i;
  else
    if p_reason is null or length(btrim(p_reason)) not between 1 and 500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
    if i.status='void' or private.invoice_net(i.id)<>0 then raise exception using errcode='PT409',message='INVOICE_VOID_BLOCKED'; end if;
    update private.payment_claims set status='canceled',reason='invoice_void',resolved_at=clock_timestamp(),resolved_by=actor
      where invoice_id=i.id and status='pending_review';
    update private.invoices set status='void',voided_at=clock_timestamp(),void_reason=btrim(p_reason),version=version+1 where id=i.id returning * into i;
  end if;
  perform private.bump_billing(t,actor,'money',i.issued_at is not null);
  return private.billing_receipt(actor,p_operation,p_key,payload_hash,i.status,i.version,t,i.id,'invoice',
    jsonb_build_object('total_vnd',i.total_vnd,'issued_at',i.issued_at));
end $$;
create function api.issue_invoice(p_invoice_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
  select private.change_invoice(p_invoice_id,'issue_invoice',null,p_expected_version,p_idempotency_key)
$$;
create function api.void_invoice(p_invoice_id uuid,p_reason text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
  select private.change_invoice(p_invoice_id,'void_invoice',p_reason,p_expected_version,p_idempotency_key)
$$;
create function private.invoice_card(i private.invoices) returns jsonb language sql stable set search_path='' as $$
  select jsonb_build_object('id',i.id,'tenancy_id',i.tenancy_id,'agreement_id',i.agreement_version_id,'supersedes_id',i.supersedes_id,
    'period_start_on',i.period_start_on,'period_end_on',i.period_end_on,'due_on',i.due_on,'total_vnd',i.total_vnd,
    'net_posted_vnd',net,'outstanding_vnd',case when i.status='issued' then i.total_vnd-net end,'status',i.status,
    'payment_status',case when i.status='issued' then case when net=i.total_vnd then 'paid' when net>0 then 'partial' else 'unpaid' end end,
    'overdue',i.status='issued' and i.total_vnd>net and i.due_on<(statement_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date,
    'transfer_reported',i.status='issued' and exists(select 1 from private.payment_claims where invoice_id=i.id and status='pending_review'),
    'issued_at',i.issued_at,'voided_at',i.voided_at,'void_reason',i.void_reason,'version',i.version)
  from (select private.invoice_net(i.id) as net) x
$$;
create function api.get_invoice(p_invoice_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare i private.invoices; t private.tenancies; side text;
begin
  select * into i from private.invoices where id=p_invoice_id;
  select * into t from private.tenancies where id=i.tenancy_id;
  side:=private.billing_side(t);
  if side is null or (side='tenant' and i.issued_at is null) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return private.invoice_card(i)||jsonb_build_object('snapshot',i.source_snapshot,'source_hash',encode(i.source_hash,'hex'));
end $$;
create function api.list_invoices(p_tenancy_id uuid,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; side text; items jsonb;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  side:=private.billing_side(t);
  if side is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(card order by id),'[]') into items from (
    select i.id,private.invoice_card(i) card from private.invoices i where i.tenancy_id=t.id
     and (side='finance' or i.issued_at is not null) and (p_after is null or i.id>p_after) order by i.id limit p_limit) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
grant execute on function api.draft_invoice(uuid,date,date,uuid,uuid),api.issue_invoice(uuid,bigint,uuid),
 api.void_invoice(uuid,text,bigint,uuid),api.get_invoice(uuid),api.list_invoices(uuid,uuid,integer) to authenticated;
reset role;
revoke create on schema private,api from rentora_finance;
revoke rentora_finance from current_user;
notify pgrst,'reload schema';
commit;
