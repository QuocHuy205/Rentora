begin;
grant rentora_finance,rentora_tenancy,rentora_property_command to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance,rentora_tenancy;
grant create on schema private to rentora_property_command;
grant select(room_id,state,stay,hold_expires_at) on private.room_allocations to rentora_finance;
create policy finance_stats_allocation on private.room_allocations for select to rentora_finance using(true);
create index payments_tenancy_posted on private.payments(tenancy_id,posted_at,id);
create index payment_reversal_interval on private.payment_reversals(reversed_at,payment_id);
create index stats_property_room on private.rooms(property_id,id) where status<>'archived';
create index maintenance_unresolved on private.maintenance_requests(tenancy_id) where status not in ('closed','canceled');
set local role rentora_tenancy;
create function private.maintenance_archive_clear(p_property uuid,p_room uuid) returns boolean
language sql security definer set search_path='' as $$
  select not exists(select 1 from private.tenancies t join private.maintenance_requests m on m.tenancy_id=t.id
    where t.property_id=p_property and (p_room is null or t.room_id=p_room) and m.status not in ('closed','canceled'))
$$;
grant execute on function private.maintenance_archive_clear(uuid,uuid) to rentora_property_command;
reset role;
set local role rentora_property_command;
create or replace function private.assert_property_archive_ready(p_property_id uuid,p_room_id uuid) returns void
language plpgsql set search_path='' as $$
begin
  if not private.tenancy_archive_clear(p_property_id,p_room_id) then raise exception using errcode='PT409',message='ROOM_ALLOCATION_ACTIVE'; end if;
  if not private.billing_archive_clear(p_property_id,p_room_id) or not private.operations_archive_clear(p_property_id,p_room_id) then
    raise exception using errcode='PT409',message='FINANCIAL_OBLIGATIONS_ACTIVE';
  end if;
  if not private.maintenance_archive_clear(p_property_id,p_room_id) then raise exception using errcode='PT409',message='MAINTENANCE_ACTIVE'; end if;
end $$;
reset role;
set local role rentora_finance;
create function api.property_stats(p_property_id uuid,p_from_on date,p_to_on date) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare can_rooms boolean:=private.is_property_member(p_property_id,'rooms'); can_finance boolean:=private.is_property_member(p_property_id,'finance');
  from_at timestamptz; to_at timestamptz; room_stats jsonb; finance_stats jsonb;
begin
  if not can_rooms and not can_finance then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_from_on is null or p_to_on is null or not isfinite(p_from_on) or not isfinite(p_to_on)
     or p_to_on-p_from_on not between 1 and 366 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  from_at:=p_from_on::timestamp at time zone 'Asia/Ho_Chi_Minh';
  to_at:=p_to_on::timestamp at time zone 'Asia/Ho_Chi_Minh';
  if can_rooms then
    with inventory as (select id from private.rooms where property_id=p_property_id and status<>'archived')
    select jsonb_build_object('rooms',count(*),
      'occupied_now_rooms',count(*) filter(where exists(select 1 from private.tenancies t where t.room_id=inventory.id and t.status in ('active','ending'))),
      'planned_reserved_rooms',count(*) filter(where exists(select 1 from private.room_allocations a where a.room_id=inventory.id
        and (a.state='confirmed' or a.state='held' and a.hold_expires_at>statement_timestamp()) and a.stay&&daterange(p_from_on,p_to_on,'[)'))))
    into room_stats from inventory;
  end if;
  if can_finance then
    with scoped as (select id from private.tenancies where property_id=p_property_id),
    movement as (
      select p.amount_vnd::numeric as signed from scoped s join private.payments p on p.tenancy_id=s.id
        where p.posted_at>=from_at and p.posted_at<to_at
      union all
      select -p.amount_vnd::numeric from scoped s join private.payments p on p.tenancy_id=s.id
        join private.payment_reversals r on r.payment_id=p.id where r.reversed_at>=from_at and r.reversed_at<to_at
    )
    select jsonb_build_object('net_rental_receipts_vnd',coalesce((select sum(signed) from movement),0),
      'outstanding_now_vnd',coalesce((select sum(i.total_vnd-private.invoice_net(i.id)) from scoped s
        join private.invoices i on i.tenancy_id=s.id and i.status='issued'),0),
      'deposit_balance_now_vnd',coalesce((select sum(private.deposit_balance(id)) from scoped),0)) into finance_stats;
  end if;
  return jsonb_build_object('property_id',p_property_id,'from_on',p_from_on,'to_on',p_to_on,
    'timezone','Asia/Ho_Chi_Minh','inventory',room_stats,'finance',finance_stats);
end $$;
grant execute on function api.property_stats(uuid,date,date) to authenticated;
reset role;
revoke create on schema private,api from rentora_finance,rentora_tenancy;
revoke create on schema private from rentora_property_command;
revoke rentora_finance,rentora_tenancy,rentora_property_command from current_user;
notify pgrst,'reload schema';
commit;
