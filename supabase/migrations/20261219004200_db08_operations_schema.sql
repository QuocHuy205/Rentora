begin;
set local search_path=pg_catalog,extensions;
grant rentora_tenancy,rentora_finance to current_user with set true,inherit false;
alter table private.agreement_versions add constraint agreement_accepted_terms_exclude
  exclude using gist(tenancy_id with =,daterange(term_start_on,term_end_on,'[)') with &&) where(status='accepted');
create table private.allocation_adjustments (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null,
  allocation_id uuid not null,
  kind text not null check(kind in ('renewal','move_out')),
  previous_end_on date not null,
  new_end_on date not null,
  actor_account_id uuid not null references private.accounts(id),
  created_at timestamptz not null default clock_timestamp(),
  foreign key(tenancy_id,allocation_id) references private.room_allocations(tenancy_id,id)
);
create table private.maintenance_requests (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null references private.tenancies(id),
  opened_by uuid not null references private.accounts(id),
  title text not null check(length(btrim(title)) between 1 and 120),
  description text not null check(length(btrim(description)) between 1 and 1000),
  status text not null default 'open' check(status in ('open','acknowledged','in_progress','resolved','closed','canceled')),
  version bigint not null default 1 check(version>0),
  created_at timestamptz not null default clock_timestamp(),
  closed_at timestamptz,
  unique(tenancy_id,id),
  check((status in ('closed','canceled'))=(closed_at is not null))
);
create index maintenance_tenancy_page on private.maintenance_requests(tenancy_id,id);
create table private.maintenance_timeline (
  ticket_id uuid not null,
  tenancy_id uuid not null,
  version bigint not null check(version>0),
  actor_account_id uuid not null references private.accounts(id),
  side text not null check(side in ('host','tenant')),
  kind text not null check(kind in ('transition','reply')),
  from_status text,
  to_status text,
  text text check(length(text)<=500),
  evidence_asset_id uuid unique,
  occurred_at timestamptz not null default clock_timestamp(),
  primary key(ticket_id,version),
  foreign key(tenancy_id,ticket_id) references private.maintenance_requests(tenancy_id,id),
  foreign key(tenancy_id,evidence_asset_id) references private.media_assets(tenancy_id,id),
  check((kind='transition' and to_status is not null) or (kind='reply' and from_status is null and to_status is null and text is not null))
);
create table private.checkout_schedules (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null references private.tenancies(id),
  version_no integer not null check(version_no>0),
  scheduled_on date not null check(isfinite(scheduled_on)),
  note text check(length(note)<=500),
  scheduled_by uuid not null references private.accounts(id),
  status text not null default 'scheduled' check(status in ('scheduled','withdrawn','superseded','completed')),
  withdrawal_by uuid references private.accounts(id),
  withdrawal_side text check(withdrawal_side in ('host','tenant')),
  withdrawal_at timestamptz,
  resolved_by uuid references private.accounts(id),
  created_at timestamptz not null default clock_timestamp(),
  unique(tenancy_id,id),
  unique(tenancy_id,version_no),
  check(num_nonnulls(withdrawal_by,withdrawal_side,withdrawal_at) in (0,3))
);
create unique index checkout_scheduled on private.checkout_schedules(tenancy_id) where status='scheduled';
create table private.move_out_proposals (
  id uuid primary key default gen_random_uuid(),
  tenancy_id uuid not null,
  schedule_id uuid not null,
  version_no integer not null check(version_no>0),
  prepared_by uuid not null references private.accounts(id),
  effective_at timestamptz not null check(isfinite(effective_at)),
  checklist_complete boolean not null check(checklist_complete),
  readings jsonb not null check(jsonb_typeof(readings)='object'),
  status text not null default 'prepared' check(status in ('prepared','superseded','completed')),
  created_at timestamptz not null default clock_timestamp(),
  unique(tenancy_id,id),
  unique(tenancy_id,version_no),
  foreign key(tenancy_id,schedule_id) references private.checkout_schedules(tenancy_id,id)
);
create unique index move_out_current on private.move_out_proposals(tenancy_id) where status='prepared';
create unique index move_out_completed on private.move_out_proposals(tenancy_id) where status='completed';
create table private.move_out_confirmations (
  proposal_id uuid not null,
  tenancy_id uuid not null,
  side text not null check(side in ('host','tenant')),
  actor_account_id uuid not null references private.accounts(id),
  method text not null check(method in ('online','recorded_external')),
  evidence_asset_id uuid unique,
  confirmed_at timestamptz not null default clock_timestamp(),
  primary key(proposal_id,side),
  foreign key(tenancy_id,proposal_id) references private.move_out_proposals(tenancy_id,id),
  foreign key(tenancy_id,evidence_asset_id) references private.media_assets(tenancy_id,id),
  check((method='recorded_external')=(evidence_asset_id is not null)),
  check(method<>'recorded_external' or side='host')
);
create table private.tenancy_final_readings (
  tenancy_id uuid not null,
  proposal_id uuid not null,
  room_id uuid not null,
  utility_kind text not null,
  meter_id uuid not null,
  reading_id uuid not null,
  primary key(tenancy_id,utility_kind),
  foreign key(room_id,tenancy_id) references private.tenancies(room_id,id),
  foreign key(tenancy_id,proposal_id) references private.move_out_proposals(tenancy_id,id),
  foreign key(room_id,utility_kind,meter_id) references private.room_meters(room_id,utility_kind,id),
  foreign key(meter_id,reading_id) references private.meter_readings(meter_id,id)
);
create index final_reading_source on private.tenancy_final_readings(reading_id);

do $$
declare t text;
begin
  foreach t in array array['allocation_adjustments','maintenance_requests','maintenance_timeline','checkout_schedules',
    'move_out_proposals','move_out_confirmations','tenancy_final_readings'] loop
    execute format('alter table private.%I enable row level security',t);
    execute format('revoke all on private.%I from public,anon,authenticated,service_role',t);
    execute format('grant select,insert on private.%I to rentora_tenancy',t);
    execute format('create policy operations_read on private.%I for select to rentora_tenancy using(true)',t);
    execute format('create policy operations_insert on private.%I for insert to rentora_tenancy with check(true)',t);
  end loop;
  foreach t in array array['allocation_adjustments','maintenance_timeline','move_out_confirmations','tenancy_final_readings'] loop
    execute format('create trigger operations_append_only before update or delete on private.%I for each row execute function private.deny_audit_mutation()',t);
  end loop;
  foreach t in array array['maintenance_requests','checkout_schedules','move_out_proposals'] loop
    execute format('create policy operations_update on private.%I for update to rentora_tenancy using(true) with check(true)',t);
  end loop;
end $$;
grant update(status,version,closed_at) on private.maintenance_requests to rentora_tenancy;
grant update(status,withdrawal_by,withdrawal_side,withdrawal_at,resolved_by) on private.checkout_schedules to rentora_tenancy;
grant update(status) on private.move_out_proposals to rentora_tenancy;
grant update(end_on) on private.room_allocations to rentora_tenancy;
grant update(version) on private.room_meters to rentora_tenancy;
create policy operations_meter_revision on private.room_meters for update to rentora_tenancy using(true) with check(true);
grant select on private.move_out_proposals,private.tenancy_final_readings to rentora_finance;
create policy finance_final_read on private.move_out_proposals for select to rentora_finance using(true);
create policy finance_final_read on private.tenancy_final_readings for select to rentora_finance using(true);

create function private.guard_out_proposal() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.status<>'prepared' or new.status not in ('superseded','completed')
    or (to_jsonb(old)-'status') is distinct from (to_jsonb(new)-'status') then
    raise exception using errcode='23514',message='CHECKOUT_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger move_out_snapshot_immutable before update or delete on private.move_out_proposals
  for each row execute function private.guard_out_proposal();
revoke all on function private.guard_out_proposal() from public,anon,authenticated;
revoke rentora_tenancy,rentora_finance from current_user;
commit;
