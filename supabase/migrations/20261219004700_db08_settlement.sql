begin;
grant rentora_finance,rentora_tenancy,rentora_property_command to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance;
grant create on schema private to rentora_property_command;
create table private.settlements (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null references private.tenancies(id),
  revision_no integer not null check(revision_no>0),
  version bigint not null default 1 check(version>0),
  status text not null check(status in ('open','offered','finalized','superseded')),
  proposed_by uuid not null references private.accounts(id),
  accepted_by uuid references private.accounts(id),
  method text check(method in ('online','recorded_external')),
  evidence_asset_id uuid unique,
  invoice_due_vnd bigint not null check(invoice_due_vnd>=0),
  deposit_balance_vnd bigint not null check(deposit_balance_vnd>=0),
  net_due_vnd bigint generated always as (invoice_due_vnd-deposit_balance_vnd) stored,
  ledger_snapshot jsonb not null,
  snapshot_hash bytea not null check(octet_length(snapshot_hash)=32),
  created_at timestamptz not null default clock_timestamp(),
  offered_at timestamptz,
  finalized_at timestamptz,
  unique(tenancy_id,revision_no),
  foreign key(tenancy_id,evidence_asset_id) references private.media_assets(tenancy_id,id),
  check((status='finalized')=(finalized_at is not null and accepted_by is not null and method is not null)),
  check(status not in ('offered','finalized') or offered_at is not null),
  check(coalesce(method='recorded_external',false)=(evidence_asset_id is not null))
);
create unique index one_pending_settlement on private.settlements(tenancy_id) where status in ('open','offered');
alter table private.settlements enable row level security;
revoke all on private.settlements from public,anon,authenticated,service_role;
grant select,insert on private.settlements to rentora_finance;
grant update(status,version,accepted_by,method,evidence_asset_id,offered_at,finalized_at) on private.settlements to rentora_finance;
create policy finance_read on private.settlements for select to rentora_finance using(true);
create policy finance_insert on private.settlements for insert to rentora_finance with check(true);
create policy finance_update on private.settlements for update to rentora_finance using(status in ('open','offered')) with check(true);
create function private.guard_settlement_snapshot() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.status not in ('open','offered') or
    (old.status='open' and new.status not in ('offered','superseded')) or
    (old.status='offered' and new.status not in ('finalized','superseded')) or new.version<>old.version+1
    or (old.offered_at is not null and new.offered_at is distinct from old.offered_at)
    or (to_jsonb(old)-array['status','version','accepted_by','method','evidence_asset_id','offered_at','finalized_at','net_due_vnd'])
       is distinct from (to_jsonb(new)-array['status','version','accepted_by','method','evidence_asset_id','offered_at','finalized_at','net_due_vnd']) then
    raise exception using errcode='23514',message='SETTLEMENT_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger settlements_immutable before update or delete on private.settlements
  for each row execute function private.guard_settlement_snapshot();
revoke all on function private.guard_settlement_snapshot() from public,anon,authenticated;

set local role rentora_finance;
create function private.final_billing_dependencies(t private.tenancies) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare p private.move_out_proposals; first_day date; final_day date; full_start date; full_end date;
  count_due integer; count_issued integer; issues text[]:='{}'; readings jsonb;
begin
  select * into p from private.move_out_proposals where tenancy_id=t.id and status='completed';
  if not found then return jsonb_build_object('state','checkout_required','issues',jsonb_build_array('checkout_required')); end if;
  first_day:=(t.activated_at at time zone 'Asia/Ho_Chi_Minh')::date;
  final_day:=(p.effective_at at time zone 'Asia/Ho_Chi_Minh')::date;
  full_start:=date_trunc('month',first_day)::date;
  if first_day<>full_start then full_start:=(full_start+interval '1 month')::date; end if;
  full_end:=date_trunc('month',final_day)::date;
  if extract(day from first_day)<>1 or extract(day from final_day)<>1 or first_day=final_day
    or exists(select 1 from private.agreement_versions a where a.tenancy_id=t.id and a.status='accepted'
      and a.term_start_on>first_day and a.term_start_on<final_day and extract(day from a.term_start_on)<>1) then
    issues:=array_append(issues,'partial_period');
  end if;
  if final_day>(select max(term_end_on) from private.agreement_versions a where a.tenancy_id=t.id and a.status='accepted') then
    issues:=array_append(issues,'terms_gap');
  end if;
  if exists(select 1 from private.invoices i where i.tenancy_id=t.id and i.status='issued' and
      (i.period_end_on>final_day or i.period_start_on<first_day)) then issues:=array_append(issues,'billing_review'); end if;
  count_due:=greatest(0,((extract(year from full_end)-extract(year from full_start))*12
    +extract(month from full_end)-extract(month from full_start))::int);
  select count(*) into count_issued from private.invoices where tenancy_id=t.id and status='issued'
    and period_start_on>=full_start and period_end_on<=full_end;
  if count_issued<count_due then issues:=array_append(issues,'billing_pending'); end if;
  select coalesce(jsonb_agg(jsonb_build_object('utility',f.utility_kind,'meter_id',f.meter_id,'reading_id',r.id,'read_on',r.read_on,'value',r.value)
    order by f.utility_kind),'[]') into readings from private.tenancy_final_readings f join private.meter_readings r on r.id=f.reading_id
    where f.tenancy_id=t.id and f.proposal_id=p.id;
  return jsonb_build_object('state',coalesce(issues[1],'complete'),'issues',to_jsonb(issues),'checkout_id',p.id,'effective_at',p.effective_at,
    'final_readings',readings,'full_periods_required',count_due,'full_periods_issued',count_issued);
end $$;
grant execute on function private.final_billing_dependencies(private.tenancies) to rentora_tenancy;
create function private.settlement_snapshot(t private.tenancies) returns jsonb
language plpgsql stable set search_path='' as $$
declare bills jsonb; receipts jsonb; deposit_rows jsonb; revisions private.billing_revisions; debt numeric; balance numeric;
begin
  select * into revisions from private.billing_revisions where tenancy_id=t.id;
  select coalesce(sum(i.total_vnd-private.invoice_net(i.id)),0),coalesce(jsonb_agg(jsonb_build_object(
     'id',i.id,'version',i.version,'source_hash',encode(i.source_hash,'hex'),'total_vnd',i.total_vnd,'net_posted_vnd',private.invoice_net(i.id))
     order by i.id),'[]') into debt,bills from private.invoices i where i.tenancy_id=t.id and i.status='issued';
  select coalesce(jsonb_agg(jsonb_build_object('id',p.id,'invoice_id',p.invoice_id,'amount_vnd',p.amount_vnd,
      'posted_at',p.posted_at,'reversed_at',r.reversed_at,'reversal_actor',r.reversed_by) order by p.id),'[]') into receipts
    from private.payments p left join private.payment_reversals r on r.payment_id=p.id where p.tenancy_id=t.id;
  select coalesce(jsonb_agg(jsonb_build_object('id',d.id,'kind',d.kind,'direction',d.direction,'amount_vnd',d.amount_vnd,
    'reverses_entry_id',d.reverses_entry_id) order by d.id),'[]') into deposit_rows from private.deposit_entries d where d.tenancy_id=t.id;
  balance:=private.deposit_balance(t.id);
  return jsonb_build_object('money_revision',coalesce(revisions.money_revision,0),'deposit_revision',coalesce(revisions.deposit_revision,0),
    'invoice_due_vnd',private.billing_money(debt),'deposit_balance_vnd',private.billing_money(balance),
    'invoices',bills,'receipts',receipts,'deposits',deposit_rows,'final_billing',private.final_billing_dependencies(t));
end $$;
create function api.propose_settlement(p_tenancy_id uuid,p_publish boolean,p_expected_version integer,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_billing_tenancy(p_tenancy_id,'finance'); actor uuid:=private.billing_actor();
  row_state private.settlements; payload_hash bytea; prior jsonb; snapshot jsonb; fingerprint bytea; next_revision integer;
begin
  payload_hash:=extensions.digest(jsonb_build_array(t.id,p_publish,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'propose_settlement',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  if p_publish is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if t.status<>'ended' or not exists(select 1 from private.move_out_proposals where tenancy_id=t.id and status='completed') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  select * into row_state from private.settlements where tenancy_id=t.id order by revision_no desc limit 1;
  if coalesce(row_state.revision_no,0) is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  snapshot:=private.settlement_snapshot(t);
  fingerprint:=extensions.digest(snapshot::text,'sha256');
  if row_state.snapshot_hash=fingerprint and row_state.status='open' and p_publish then
    update private.settlements set status='offered',offered_at=clock_timestamp(),version=version+1 where id=row_state.id returning * into row_state;
  else
    if row_state.snapshot_hash=fingerprint then raise exception using errcode='PT409',message='SETTLEMENT_UNCHANGED'; end if;
    next_revision:=coalesce(row_state.revision_no,0)+1;
    update private.settlements set status='superseded',version=version+1 where tenancy_id=t.id and status in ('open','offered');
    insert into private.settlements(tenancy_id,revision_no,status,proposed_by,invoice_due_vnd,deposit_balance_vnd,ledger_snapshot,snapshot_hash,offered_at)
      values(t.id,next_revision,case when p_publish then 'offered' else 'open' end,actor,(snapshot->>'invoice_due_vnd')::bigint,
        (snapshot->>'deposit_balance_vnd')::bigint,snapshot,fingerprint,case when p_publish then clock_timestamp() end) returning * into row_state;
  end if;
  perform private.bump_billing(t,actor,'settlement',p_publish);
  return private.billing_receipt(actor,'propose_settlement',p_idempotency_key,payload_hash,row_state.status,row_state.version,t,row_state.id,'settlement',
    jsonb_build_object('revision',row_state.revision_no,'snapshot_hash',encode(fingerprint,'hex')));
end $$;
create function api.finalize_settlement(p_settlement_id uuid,p_snapshot_hash text,p_expected_version bigint,p_evidence_asset_id uuid,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare row_state private.settlements; t private.tenancies; actor uuid:=private.billing_actor(); side text; payload_hash bytea; prior jsonb;
begin
  select * into row_state from private.settlements where id=p_settlement_id;
  select * into t from private.tenancies where id=row_state.tenancy_id;
  side:=case when t.tenant_account_id is null then 'finance' else 'tenant' end;
  t:=private.lock_billing_tenancy(row_state.tenancy_id,side);
  if t.tenant_account_id is not null and side<>'tenant' then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select * into strict row_state from private.settlements where id=p_settlement_id;
  payload_hash:=extensions.digest(jsonb_build_array(row_state.id,p_snapshot_hash,p_expected_version,p_evidence_asset_id)::text,'sha256');
  prior:=private.publication_replay(actor,'finalize_settlement',p_idempotency_key,payload_hash);
  if prior is not null then return prior; end if;
  if t.status<>'ended' or row_state.status<>'offered' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if row_state.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if p_snapshot_hash is distinct from encode(row_state.snapshot_hash,'hex')
     or row_state.ledger_snapshot is distinct from private.settlement_snapshot(t) then raise exception using errcode='PT409',message='LEDGER_CHANGED'; end if;
  if side='finance' and not exists(select 1 from private.media_assets where id=p_evidence_asset_id and tenancy_id=t.id
     and uploader_account_id=actor and purpose='settlement_evidence' and state='ready') then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  elsif side='tenant' and p_evidence_asset_id is not null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  update private.settlements set status='finalized',version=version+1,method=case when side='tenant' then 'online' else 'recorded_external' end,
    accepted_by=actor,evidence_asset_id=p_evidence_asset_id,finalized_at=clock_timestamp() where id=row_state.id returning * into row_state;
  perform private.bump_billing(t,actor,'settlement');
  return private.billing_receipt(actor,'finalize_settlement',p_idempotency_key,payload_hash,row_state.status,row_state.version,t,row_state.id,'settlement',
    jsonb_build_object('revision',row_state.revision_no,'net_due_vnd',row_state.net_due_vnd,
      'final_billing',row_state.ledger_snapshot->'final_billing'));
exception when unique_violation then raise exception using errcode='PT409',message='EVIDENCE_ALREADY_USED';
end $$;
create function api.get_settlement(p_settlement_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare row_state private.settlements; t private.tenancies; side text;
begin
  select * into row_state from private.settlements where id=p_settlement_id;
  select * into t from private.tenancies where id=row_state.tenancy_id;
  side:=private.billing_side(t);
  if side is null or side='tenant' and row_state.offered_at is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return (to_jsonb(row_state)-array['snapshot_hash','proposed_by','accepted_by'])||jsonb_build_object('snapshot_hash',encode(row_state.snapshot_hash,'hex'));
end $$;
create function api.list_settlements(p_tenancy_id uuid,p_before_revision integer default null,p_limit integer default 30)
returns jsonb language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; side text; items jsonb;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  side:=private.billing_side(t);
  if side is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.revision_no desc),'[]') into items from (
    select id,revision_no,version,status,invoice_due_vnd,deposit_balance_vnd,net_due_vnd,
      ledger_snapshot->'final_billing' as final_billing,created_at,finalized_at from private.settlements
      where tenancy_id=t.id and (side='finance' or offered_at is not null) and (p_before_revision is null or revision_no<p_before_revision)
      order by revision_no desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'revision_no' end,
    'final_billing',private.final_billing_dependencies(t));
end $$;
create function private.operations_archive_clear(p_property uuid,p_room uuid) returns boolean
language sql security definer set search_path='' as $$
  select not exists(select 1 from private.tenancies t where t.property_id=p_property and (p_room is null or t.room_id=p_room)
    and (exists(select 1 from private.settlements s where s.tenancy_id=t.id and s.status in ('open','offered'))
      or (t.status='ended' and exists(select 1 from private.move_out_proposals where tenancy_id=t.id and status='completed')
        and private.final_billing_dependencies(t)->>'state'<>'complete')))
$$;
grant execute on function private.operations_archive_clear(uuid,uuid) to rentora_property_command;
grant execute on function api.propose_settlement(uuid,boolean,integer,uuid),api.finalize_settlement(uuid,text,bigint,uuid,uuid),
 api.get_settlement(uuid),api.list_settlements(uuid,integer,integer) to authenticated;
reset role;
set local role rentora_property_command;
create or replace function private.assert_property_archive_ready(p_property_id uuid,p_room_id uuid) returns void
language plpgsql set search_path='' as $$
begin
  if not private.tenancy_archive_clear(p_property_id,p_room_id) then raise exception using errcode='PT409',message='ROOM_ALLOCATION_ACTIVE'; end if;
  if not private.billing_archive_clear(p_property_id,p_room_id) or not private.operations_archive_clear(p_property_id,p_room_id) then
    raise exception using errcode='PT409',message='FINANCIAL_OBLIGATIONS_ACTIVE';
  end if;
end $$;
reset role;
revoke create on schema private,api from rentora_finance;
revoke create on schema private from rentora_property_command;
revoke rentora_finance,rentora_tenancy,rentora_property_command from current_user;
notify pgrst,'reload schema';
commit;
