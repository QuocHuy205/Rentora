begin;
set local search_path=pg_catalog,extensions;
create role rentora_finance nologin noinherit nobypassrls;
grant rentora_finance,rentora_identity_read,rentora_property_read,rentora_publication,rentora_communication to current_user with set true,inherit false;
grant usage on schema private,api,extensions to rentora_finance;
grant create on schema private,api to rentora_finance;
grant execute on function extensions.digest(text,text) to rentora_finance;
set local role rentora_identity_read;
grant execute on function private.current_account_id() to rentora_finance;
reset role;
set local role rentora_property_read;
grant execute on function private.is_property_member(uuid,text) to rentora_finance;
reset role;
set local role rentora_publication;
grant execute on function private.publication_lock(uuid,uuid),private.publication_replay(uuid,text,uuid,bytea) to rentora_finance;
reset role;
set local role rentora_communication;
grant execute on function private.enqueue_notification(uuid,uuid,text,uuid,bigint) to rentora_finance;
reset role;

create table private.billing_revisions (
  tenancy_id uuid primary key references private.tenancies(id),
  revision bigint not null default 0 check(revision>=0),
  money_revision bigint not null default 0 check(money_revision>=0),
  deposit_revision bigint not null default 0 check(deposit_revision>=0)
);
create table private.invoices (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null,
  room_id uuid not null,
  agreement_version_id uuid not null,
  supersedes_id uuid unique,
  kind text not null default 'monthly' check(kind='monthly'),
  period_start_on date not null,
  period_end_on date not null,
  period daterange generated always as (daterange(period_start_on,period_end_on,'[)')) stored,
  due_on date not null check(isfinite(due_on)),
  total_vnd bigint not null check(total_vnd>0),
  source_snapshot jsonb not null,
  source_hash bytea not null check(octet_length(source_hash)=32),
  status text not null default 'draft' check(status in ('draft','issued','void')),
  version bigint not null default 1 check(version>0),
  created_at timestamptz not null default clock_timestamp(),
  issued_at timestamptz,
  voided_at timestamptz,
  void_reason text check(length(btrim(void_reason)) between 1 and 500),
  unique(tenancy_id,id),
  foreign key(room_id,tenancy_id) references private.tenancies(room_id,id),
  foreign key(tenancy_id,agreement_version_id) references private.agreement_versions(tenancy_id,id),
  foreign key(tenancy_id,supersedes_id) references private.invoices(tenancy_id,id),
  check(isfinite(period_start_on) and isfinite(period_end_on) and extract(day from period_start_on)=1
        and period_end_on=(period_start_on+interval '1 month')::date),
  check((status='void')=(voided_at is not null and void_reason is not null)),
  check(status<>'issued' or issued_at is not null),
  exclude using gist(room_id with =,kind with =,period with &&) where(status in ('draft','issued'))
);
create index invoice_tenancy_page on private.invoices(tenancy_id,id);
create table private.invoice_items (
  invoice_id uuid not null references private.invoices(id),
  position integer not null check(position>0),
  kind text not null check(kind in ('rent','electricity','water','service','other')),
  label text not null,
  pricing_mode text not null check(pricing_mode in ('fixed','per_use')),
  quantity numeric not null check(quantity>=0),
  unit_price_vnd bigint not null check(unit_price_vnd>=0),
  amount_vnd bigint not null check(amount_vnd>=0 and amount_vnd=round(quantity*unit_price_vnd,0)),
  unit_label text,
  primary key(invoice_id,position)
);
create table private.invoice_reading_sources (
  invoice_id uuid not null references private.invoices(id),
  reading_id uuid not null references private.meter_readings(id),
  primary key(invoice_id,reading_id)
);
create index invoice_source_reading on private.invoice_reading_sources(reading_id,invoice_id);
create table private.payment_claims (
  id uuid primary key default gen_random_uuid(),
  invoice_id uuid not null,
  tenancy_id uuid not null,
  submitted_by uuid not null references private.accounts(id),
  proof_asset_id uuid not null unique references private.media_assets(id),
  amount_vnd bigint not null check(amount_vnd>0),
  status text not null default 'pending_review' check(status in ('pending_review','approved','rejected','canceled')),
  created_at timestamptz not null default clock_timestamp(),
  resolved_at timestamptz,
  resolved_by uuid references private.accounts(id),
  reason text check(length(reason)<=500),
  unique(invoice_id,id),
  foreign key(tenancy_id,invoice_id) references private.invoices(tenancy_id,id),
  check((status='pending_review')=(resolved_at is null)),
  check((resolved_at is null)=(resolved_by is null))
);
create index payment_claim_invoice_status on private.payment_claims(invoice_id,status,id);
create table private.payments (
  id uuid primary key default gen_random_uuid(),
  invoice_id uuid not null,
  tenancy_id uuid not null,
  claim_id uuid unique,
  client_receipt_id uuid not null,
  recorded_by uuid not null references private.accounts(id),
  amount_vnd bigint not null check(amount_vnd>0),
  method text not null check(method in ('cash','bank_transfer')),
  paid_at timestamptz not null check(isfinite(paid_at)),
  posted_at timestamptz not null default clock_timestamp(),
  foreign key(tenancy_id,invoice_id) references private.invoices(tenancy_id,id),
  foreign key(invoice_id,claim_id) references private.payment_claims(invoice_id,id),
  unique(tenancy_id,client_receipt_id),
  check(claim_id is null or method='bank_transfer')
);
create index payment_invoice_page on private.payments(invoice_id,id);
create table private.payment_reversals (
  payment_id uuid primary key references private.payments(id),
  reversed_by uuid not null references private.accounts(id),
  reversed_at timestamptz not null default clock_timestamp(),
  reason text not null check(length(btrim(reason)) between 1 and 500)
);
create table private.deposit_entries (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null references private.tenancies(id),
  actor_account_id uuid not null references private.accounts(id),
  kind text not null check(kind in ('receipt','refund','reversal')),
  direction smallint not null check(direction in (-1,1)),
  amount_vnd bigint not null check(amount_vnd>0),
  method text check(method in ('cash','bank_transfer')),
  reference text check(length(reference)<=500),
  reversal_reason text check(length(btrim(reversal_reason)) between 1 and 500),
  reverses_entry_id uuid unique,
  posted_at timestamptz not null default clock_timestamp(),
  unique(tenancy_id,id),
  foreign key(tenancy_id,reverses_entry_id) references private.deposit_entries(tenancy_id,id),
  check((kind='receipt' and direction=1) or (kind='refund' and direction=-1) or kind='reversal'),
  check((kind='reversal' and method is null and reverses_entry_id is not null and reversal_reason is not null)
    or (kind<>'reversal' and method is not null and reverses_entry_id is null and reversal_reason is null))
);
create index deposit_tenancy_page on private.deposit_entries(tenancy_id,id);

do $$
declare t text;
begin
  foreach t in array array['billing_revisions','invoices','invoice_items','invoice_reading_sources','payment_claims','payments','payment_reversals','deposit_entries'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select,insert on private.%I to rentora_finance',t);
    execute format('create policy finance_read on private.%I for select to rentora_finance using(true)',t);
    execute format('create policy finance_insert on private.%I for insert to rentora_finance with check(true)',t);
  end loop;
  foreach t in array array['invoice_items','invoice_reading_sources','payments','payment_reversals','deposit_entries'] loop
    execute format('create trigger finance_append_only before update or delete on private.%I for each row execute function private.deny_audit_mutation()',t);
  end loop;
  foreach t in array array['billing_revisions','invoices','payment_claims'] loop
    execute format('create policy finance_update on private.%I for update to rentora_finance using(true) with check(true)',t);
  end loop;
  foreach t in array array['properties','property_memberships','rooms','tenancies','accounts'] loop
    execute format('grant update(id) on private.%I to rentora_finance',t);
    execute format('create policy finance_read on private.%I for select to rentora_finance using(true)',t);
    execute format('create policy finance_lock on private.%I for update to rentora_finance using(true) with check(false)',t);
  end loop;
  foreach t in array array['agreement_versions','room_meters','meter_readings','tenancy_initial_readings'] loop
    execute format('grant select on private.%I to rentora_finance',t);
    execute format('create policy finance_read on private.%I for select to rentora_finance using(true)',t);
  end loop;
  foreach t in array array['room_meters','meter_readings'] loop
    execute format('grant insert on private.%I to rentora_finance',t);
    execute format('create policy finance_insert on private.%I for insert to rentora_finance with check(true)',t);
    execute format('create policy finance_update on private.%I for update to rentora_finance using(true) with check(true)',t);
  end loop;
end $$;
grant update(revision,money_revision,deposit_revision) on private.billing_revisions to rentora_finance;
grant update(status,version,issued_at,voided_at,void_reason) on private.invoices to rentora_finance;
grant update(status,resolved_by,resolved_at,reason) on private.payment_claims to rentora_finance;
grant update(closed_on) on private.room_meters to rentora_finance;
grant update(superseded_at) on private.meter_readings to rentora_finance;
grant select on private.tenancies to rentora_finance;
grant select(id,status) on private.accounts,private.rooms to rentora_finance;
grant select(property_id) on private.rooms to rentora_finance;
grant select(id,status,owner_membership_id) on private.properties to rentora_finance;
grant select(id,property_id,account_id,status,can_manage_finances) on private.property_memberships to rentora_finance;
grant select,insert on private.operation_keys to rentora_finance;
grant insert on private.audit_events to rentora_finance;
create policy finance_key_read on private.operation_keys for select to rentora_finance using(actor_account_id=private.current_account_id());
create policy finance_key_insert on private.operation_keys for insert to rentora_finance with check(actor_account_id=private.current_account_id());
create policy finance_audit on private.audit_events for insert to rentora_finance with check(actor_account_id=private.current_account_id()
  and action in ('record_meter_reading','replace_room_meter','draft_invoice','issue_invoice','void_invoice','begin_payment_proof','submit_payment_claim',
    'withdraw_payment_claim','reject_payment','post_payment','reverse_payment','record_deposit_entry','reverse_deposit_entry','read_payment_proof'));

create function private.guard_invoice_snapshot() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.status='void'
    or (to_jsonb(old)-array['status','version','issued_at','voided_at','void_reason']) is distinct from
       (to_jsonb(new)-array['status','version','issued_at','voided_at','void_reason'])
    or (old.status='issued' and (new.issued_at is distinct from old.issued_at or new.status not in ('issued','void')))
    or (new.status='draft' and new.issued_at is not null)
    or (old.status='draft' and new.status='void' and new.issued_at is not null)
    or new.version<>old.version+1 then raise exception using errcode='23514',message='INVOICE_IMMUTABLE'; end if;
  return new;
end $$;
create trigger invoice_snapshot_immutable before update or delete on private.invoices
  for each row execute function private.guard_invoice_snapshot();
revoke all on function private.guard_invoice_snapshot() from public,anon,authenticated;

set local role rentora_finance;
alter default privileges revoke execute on functions from public,anon,authenticated,service_role;
create function private.billing_actor() returns uuid language plpgsql stable set search_path='' as $$
declare actor uuid:=private.current_account_id();
begin
  if actor is null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  return actor;
end $$;
create function private.billing_side(t private.tenancies) returns text language sql stable set search_path='' as $$
  select case when t.tenant_account_id=private.current_account_id() then 'tenant'
    when private.is_property_member(t.property_id,'finance') then 'finance' end
$$;
create function private.lock_billing_tenancy(p_id uuid,p_side text) returns private.tenancies language plpgsql set search_path='' as $$
declare t private.tenancies; actor uuid:=private.billing_actor();
begin
  select * into t from private.tenancies where id=p_id;
  if private.billing_side(t) is distinct from p_side then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  select * into t from private.tenancies where id=p_id for update;
  perform id from private.accounts where id=actor for update;
  if private.billing_side(t) is distinct from p_side then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return t;
end $$;
create function private.lock_billing_invoice(p_id uuid,p_side text) returns private.invoices language plpgsql set search_path='' as $$
declare i private.invoices;
begin
  select * into i from private.invoices where id=p_id;
  perform private.lock_billing_tenancy(i.tenancy_id,p_side);
  select * into i from private.invoices where id=p_id for update;
  if p_side='tenant' and i.issued_at is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return i;
end $$;
create function private.billing_today() returns date language sql volatile set search_path='' as $$
  select (clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date
$$;
create function private.billing_money(p_value numeric) returns bigint language plpgsql immutable set search_path='' as $$
begin
  if p_value is null or p_value<0 or p_value>9223372036854775807 then
    raise exception using errcode='PT422',message='MONEY_OVERFLOW';
  end if;
  return p_value::bigint;
end $$;
create function private.billing_receipt(p_actor uuid,p_operation text,p_key uuid,p_hash bytea,p_status text,p_version bigint,
  t private.tenancies,p_id uuid,p_kind text,p_extra jsonb default '{}') returns jsonb language plpgsql set search_path='' as $$
declare result jsonb;
begin
  result:=jsonb_build_object('resource_id',p_id,'status',p_status,'version',p_version,'committed_at',clock_timestamp(),'replayed',false)||p_extra;
  insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result) values(p_actor,p_operation,p_key,p_hash,result);
  insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,room_id,resource_kind,resource_id)
    values(p_actor,p_operation,p_actor,p_version,p_key,t.property_id,t.room_id,p_kind,p_id);
  return result;
end $$;
create function private.bump_billing(t private.tenancies,p_actor uuid,p_kind text,p_signal boolean default true)
returns private.billing_revisions language plpgsql set search_path='' as $$
declare revision private.billing_revisions; recipient uuid; event uuid:=gen_random_uuid();
begin
  insert into private.billing_revisions(tenancy_id,revision,money_revision,deposit_revision)
    values(t.id,1,case when p_kind='money' then 1 else 0 end,case when p_kind='deposit' then 1 else 0 end)
    on conflict(tenancy_id) do update set revision=billing_revisions.revision+1,
      money_revision=billing_revisions.money_revision+excluded.money_revision,
      deposit_revision=billing_revisions.deposit_revision+excluded.deposit_revision returning * into revision;
  if p_signal then
    select m.account_id into recipient from private.properties p join private.property_memberships m
      on (m.property_id,m.id)=(p.id,p.owner_membership_id) where p.id=t.property_id and m.status='active' and m.can_manage_finances;
    if t.tenant_account_id is distinct from p_actor then
      perform private.enqueue_notification(t.tenant_account_id,event,'billing_changed',t.id,revision.revision);
    end if;
    if recipient is distinct from p_actor then
      perform private.enqueue_notification(recipient,event,'billing_changed',t.id,revision.revision);
    end if;
  end if;
  return revision;
end $$;
reset role;
revoke create on schema private,api from rentora_finance;
revoke rentora_finance,rentora_identity_read,rentora_property_read,rentora_publication,rentora_communication from current_user;
commit;
