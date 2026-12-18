begin;
grant rentora_finance,rentora_property_command to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance;
grant create on schema private to rentora_property_command;
set local role rentora_finance;
create function private.deposit_balance(p_tenancy uuid) returns numeric language sql stable set search_path='' as $$
  select coalesce(sum(direction*amount_vnd::numeric),0) from private.deposit_entries where tenancy_id=p_tenancy
$$;
create function private.post_deposit(p_tenancy uuid,p_original uuid,p_kind text,p_method text,p_amount bigint,p_note text,p_key uuid) returns jsonb
language plpgsql set search_path='' as $$
declare t private.tenancies:=private.lock_billing_tenancy(p_tenancy,'finance'); actor uuid:=private.billing_actor();
  original private.deposit_entries; entry private.deposit_entries; revision private.billing_revisions; direction_value smallint;
  amount bigint:=p_amount; balance numeric; prior jsonb; hash bytea;
  operation text:=case when p_kind='reversal' then 'reverse_deposit_entry' else 'record_deposit_entry' end;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_original,p_kind,p_method,p_amount,p_note)::text,'sha256');
  prior:=private.publication_replay(actor,operation,p_key,hash);
  if prior is not null then return prior; end if;
  if t.status='canceled' or not exists(select 1 from private.properties where id=t.property_id and status<>'archived')
     or not exists(select 1 from private.rooms where id=t.room_id and status<>'archived') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  if p_kind='reversal' then
    if p_note is null or length(btrim(p_note)) not between 1 and 500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
    select * into original from private.deposit_entries where id=p_original and tenancy_id=t.id;
    if not found or original.kind='reversal' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    if exists(select 1 from private.deposit_entries where reverses_entry_id=original.id) then
      raise exception using errcode='PT409',message='ALREADY_REVERSED';
    end if;
    direction_value:=-original.direction;
    amount:=original.amount_vnd;
  else
    if coalesce(p_kind,'') not in ('receipt','refund') or coalesce(p_method,'') not in ('cash','bank_transfer')
      or p_amount is null or p_amount<=0 or length(p_note)>500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
    direction_value:=case when p_kind='receipt' then 1 else -1 end;
  end if;
  balance:=private.deposit_balance(t.id)+direction_value*amount::numeric;
  if balance<0 then raise exception using errcode='PT409',message='NEGATIVE_DEPOSIT'; end if;
  perform private.billing_money(balance);
  insert into private.deposit_entries(tenancy_id,actor_account_id,kind,direction,amount_vnd,method,reference,reverses_entry_id,reversal_reason)
    values(t.id,actor,p_kind,direction_value,amount,p_method,case when p_kind<>'reversal' then p_note end,p_original,
      case when p_kind='reversal' then btrim(p_note) end) returning * into entry;
  revision:=private.bump_billing(t,actor,'deposit');
  return private.billing_receipt(actor,operation,p_key,hash,'posted',revision.deposit_revision,t,entry.id,'deposit',
    jsonb_build_object('balance_vnd',balance,'tenancy_id',t.id));
end $$;
create function api.record_deposit_entry(p_tenancy_id uuid,p_kind text,p_method text,p_amount_vnd bigint,p_reference text,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
begin
  if coalesce(p_kind,'') not in ('receipt','refund') then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  return private.post_deposit(p_tenancy_id,null,p_kind,p_method,p_amount_vnd,p_reference,p_idempotency_key);
end $$;
create function api.reverse_deposit_entry(p_entry_id uuid,p_reason text,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare tenancy uuid;
begin
  select tenancy_id into tenancy from private.deposit_entries where id=p_entry_id;
  return private.post_deposit(tenancy,p_entry_id,'reversal',null,null,p_reason,p_idempotency_key);
end $$;
create function api.list_deposit_entries(p_tenancy_id uuid,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; side text; items jsonb; revision bigint;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  side:=private.billing_side(t);
  if side is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select id,kind,direction,amount_vnd,method,reference,reverses_entry_id,reversal_reason,posted_at
      from private.deposit_entries where tenancy_id=t.id and (p_after is null or id>p_after) order by id limit p_limit
  ) x;
  select deposit_revision into revision from private.billing_revisions where tenancy_id=t.id;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end,
    'balance_vnd',private.deposit_balance(t.id),'revision',coalesce(revision,0));
end $$;
create function private.billing_archive_clear(p_property uuid,p_room uuid) returns boolean language sql security definer set search_path='' as $$
  select not exists(select 1 from private.tenancies t where t.property_id=p_property and (p_room is null or t.room_id=p_room)
    and (private.deposit_balance(t.id)<>0 or exists(select 1 from private.invoices i where i.tenancy_id=t.id and i.status='issued'
      and (private.invoice_net(i.id)<>i.total_vnd
        or exists(select 1 from private.payment_claims c where c.invoice_id=i.id and c.status='pending_review')))))
$$;
grant execute on function private.billing_archive_clear(uuid,uuid) to rentora_property_command;
grant execute on function api.record_deposit_entry(uuid,text,text,bigint,text,uuid),api.reverse_deposit_entry(uuid,text,uuid),
 api.list_deposit_entries(uuid,uuid,integer) to authenticated;
reset role;
set local role rentora_property_command;
create or replace function private.assert_property_archive_ready(p_property_id uuid,p_room_id uuid) returns void
language plpgsql set search_path='' as $$
begin
  if to_regclass('private.settlements') is not null then raise exception using errcode='PT409',message='ARCHIVE_GUARD_UPGRADE_REQUIRED'; end if;
  if not private.tenancy_archive_clear(p_property_id,p_room_id) then raise exception using errcode='PT409',message='ROOM_ALLOCATION_ACTIVE'; end if;
  if not private.billing_archive_clear(p_property_id,p_room_id) then raise exception using errcode='PT409',message='FINANCIAL_OBLIGATIONS_ACTIVE'; end if;
end $$;
reset role;
revoke create on schema private,api from rentora_finance;
revoke create on schema private from rentora_property_command;
revoke rentora_finance,rentora_property_command from current_user;
notify pgrst,'reload schema';
commit;
