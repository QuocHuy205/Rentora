begin;
grant rentora_finance to current_user with set true,inherit false;
grant create on schema private to rentora_finance;
set local role rentora_finance;
create or replace function private.post_deposit(p_tenancy uuid,p_original uuid,p_kind text,p_method text,p_amount bigint,p_note text,p_key uuid) returns jsonb
language plpgsql set search_path='' as $$
declare t private.tenancies:=private.lock_billing_tenancy(p_tenancy,'finance'); actor uuid:=private.billing_actor();
  original private.deposit_entries; entry private.deposit_entries; revision private.billing_revisions; direction_value smallint;
  amount bigint:=p_amount; balance numeric; prior jsonb; hash bytea;
  operation text:=case when p_kind='reversal' then 'reverse_deposit_entry' else 'record_deposit_entry' end;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_original,p_kind,p_method,p_amount,p_note)::text,'sha256');
  prior:=private.publication_replay(actor,operation,p_key,hash);
  if prior is not null then return prior; end if;
  if (t.status='canceled' and p_kind='receipt') or not exists(select 1 from private.properties where id=t.property_id and status<>'archived')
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
reset role;
revoke create on schema private from rentora_finance;
revoke rentora_finance from current_user;

-- The room lock serializes archival with reversal. A fully paid archived
-- account must not acquire new outstanding debt through a late correction.
create function private.guard_receipt_reversal_parent() returns trigger language plpgsql set search_path='' as $$
begin
  if exists(select 1 from private.payments p join private.tenancies t on t.id=p.tenancy_id
    join private.rooms r on r.id=t.room_id join private.properties h on h.id=t.property_id
    where p.id=new.payment_id and (r.status='archived' or h.status='archived')) then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  return new;
end $$;
create trigger payment_reversal_parent before insert on private.payment_reversals
  for each row execute function private.guard_receipt_reversal_parent();
revoke all on function private.guard_receipt_reversal_parent() from public,anon,authenticated;
commit;
