begin;
grant rentora_finance to current_user with set true,inherit false;
grant create on schema private,api to rentora_finance;
create function private.guard_claim_history() returns trigger language plpgsql set search_path='' as $$
begin
  if tg_op='DELETE' or old.status<>'pending_review' or new.status='pending_review'
    or (to_jsonb(old)-array['status','resolved_at','resolved_by','reason']) is distinct from
       (to_jsonb(new)-array['status','resolved_at','resolved_by','reason']) then
    raise exception using errcode='23514',message='CLAIM_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger payment_claim_immutable before update or delete on private.payment_claims
  for each row execute function private.guard_claim_history();
revoke all on function private.guard_claim_history() from public,anon,authenticated;
set local role rentora_finance;
create function api.submit_payment_claim(p_invoice_id uuid,p_amount_vnd bigint,p_proof_asset_id uuid,p_expected_version bigint,
 p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare i private.invoices:=private.lock_billing_invoice(p_invoice_id,'tenant'); actor uuid:=private.billing_actor();
  t private.tenancies; claim private.payment_claims; hash bytea; prior jsonb;
begin
  select * into strict t from private.tenancies where id=i.tenancy_id;
  hash:=extensions.digest(jsonb_build_array(i.id,p_amount_vnd,p_proof_asset_id,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'submit_payment_claim',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if p_amount_vnd is null or p_amount_vnd<=0 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if i.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if i.status<>'issued' or private.invoice_net(i.id)>=i.total_vnd then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if not private.payment_proof_ready(i.id,actor,p_proof_asset_id) then raise exception using errcode='PT422',message='INVALID_ATTACHMENT'; end if;
  insert into private.payment_claims(invoice_id,tenancy_id,submitted_by,proof_asset_id,amount_vnd)
    values(i.id,t.id,actor,p_proof_asset_id,p_amount_vnd) returning * into claim;
  update private.invoices set version=version+1 where id=i.id returning * into i;
  perform private.bump_billing(t,actor,'claim');
  return private.billing_receipt(actor,'submit_payment_claim',p_idempotency_key,hash,claim.status,i.version,t,claim.id,'payment_claim',
    jsonb_build_object('invoice_id',i.id));
exception when unique_violation then raise exception using errcode='PT409',message='PROOF_ALREADY_USED';
end $$;
create function private.close_payment_claim(p_claim_id uuid,p_operation text,p_reason text,p_version bigint,p_key uuid) returns jsonb
language plpgsql set search_path='' as $$
declare i private.invoices; claim private.payment_claims; t private.tenancies; actor uuid:=private.billing_actor();
  prior jsonb; hash bytea; action_side text:=case when p_operation='withdraw_payment_claim' then 'tenant' else 'finance' end;
begin
  select * into claim from private.payment_claims where id=p_claim_id;
  i:=private.lock_billing_invoice(claim.invoice_id,action_side);
  select * into strict t from private.tenancies where id=i.tenancy_id;
  select * into strict claim from private.payment_claims where id=p_claim_id;
  if action_side='tenant' and claim.submitted_by<>actor then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  hash:=extensions.digest(jsonb_build_array(claim.id,p_reason,p_version)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,hash);
  if prior is not null then return prior; end if;
  if p_operation='reject_payment' and (p_reason is null or length(btrim(p_reason)) not between 1 and 500) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  if i.version is distinct from p_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if i.status<>'issued' or claim.status<>'pending_review' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  update private.payment_claims set status=case when action_side='tenant' then 'canceled' else 'rejected' end,
    reason=btrim(p_reason),resolved_by=actor,resolved_at=clock_timestamp() where id=claim.id returning * into claim;
  update private.invoices set version=version+1 where id=i.id returning * into i;
  perform private.bump_billing(t,actor,'claim');
  return private.billing_receipt(actor,p_operation,p_key,hash,claim.status,i.version,t,claim.id,'payment_claim',
    jsonb_build_object('invoice_id',i.id));
end $$;
create function api.withdraw_payment_claim(p_claim_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
  select private.close_payment_claim(p_claim_id,'withdraw_payment_claim',null,p_expected_version,p_idempotency_key)
$$;
create function api.reject_payment(p_claim_id uuid,p_reason text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$
  select private.close_payment_claim(p_claim_id,'reject_payment',p_reason,p_expected_version,p_idempotency_key)
$$;
create function api.post_payment(p_invoice_id uuid,p_client_receipt_id uuid,p_amount_vnd bigint,p_method text,p_claim_id uuid,
 p_paid_at timestamptz,p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare i private.invoices:=private.lock_billing_invoice(p_invoice_id,'finance'); actor uuid:=private.billing_actor();
  t private.tenancies; payment private.payments; claim private.payment_claims; prior jsonb; hash bytea; net numeric;
begin
  select * into strict t from private.tenancies where id=i.tenancy_id;
  hash:=extensions.digest(jsonb_build_array(i.id,p_client_receipt_id,p_amount_vnd,p_method,p_claim_id,extract(epoch from p_paid_at),p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'post_payment',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if p_client_receipt_id is null or p_amount_vnd is null or p_amount_vnd<=0 or coalesce(p_method,'') not in ('cash','bank_transfer')
    or (p_claim_id is not null and p_method<>'bank_transfer') or (p_paid_at is not null and (not isfinite(p_paid_at) or p_paid_at>clock_timestamp())) then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  if i.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if i.status<>'issued' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if exists(select 1 from private.payments where tenancy_id=t.id and client_receipt_id=p_client_receipt_id) then
    raise exception using errcode='PT409',message='DUPLICATE_RECEIPT';
  end if;
  if p_claim_id is not null then
    select * into claim from private.payment_claims where id=p_claim_id and invoice_id=i.id and status='pending_review' for update;
    if not found then raise exception using errcode='PT409',message='CLAIM_UNAVAILABLE'; end if;
  end if;
  net:=private.invoice_net(i.id);
  if p_amount_vnd>i.total_vnd-net then raise exception using errcode='PT409',message='OVERPAYMENT'; end if;
  insert into private.payments(invoice_id,tenancy_id,claim_id,client_receipt_id,recorded_by,amount_vnd,method,paid_at)
    values(i.id,t.id,p_claim_id,p_client_receipt_id,actor,p_amount_vnd,p_method,coalesce(p_paid_at,clock_timestamp())) returning * into payment;
  if p_claim_id is not null then
    update private.payment_claims set status='approved',resolved_at=clock_timestamp(),resolved_by=actor where id=claim.id;
  end if;
  update private.invoices set version=version+1 where id=i.id returning * into i;
  perform private.bump_billing(t,actor,'money');
  return private.billing_receipt(actor,'post_payment',p_idempotency_key,hash,'posted',i.version,t,payment.id,'payment',
    jsonb_build_object('invoice_id',i.id,'outstanding_vnd',i.total_vnd-net-p_amount_vnd));
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RECEIPT';
end $$;
create function api.reverse_payment(p_payment_id uuid,p_reason text,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare payment private.payments; i private.invoices; t private.tenancies; actor uuid:=private.billing_actor(); hash bytea; prior jsonb;
begin
  select * into payment from private.payments where id=p_payment_id;
  i:=private.lock_billing_invoice(payment.invoice_id,'finance');
  select * into strict t from private.tenancies where id=i.tenancy_id;
  hash:=extensions.digest(jsonb_build_array(payment.id,p_reason,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'reverse_payment',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if p_reason is null or length(btrim(p_reason)) not between 1 and 500 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if i.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if i.status<>'issued' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if exists(select 1 from private.payment_reversals where payment_id=payment.id) then raise exception using errcode='PT409',message='ALREADY_REVERSED'; end if;
  insert into private.payment_reversals(payment_id,reversed_by,reason) values(payment.id,actor,btrim(p_reason));
  update private.invoices set version=version+1 where id=i.id returning * into i;
  perform private.bump_billing(t,actor,'money');
  return private.billing_receipt(actor,'reverse_payment',p_idempotency_key,hash,'reversed',i.version,t,payment.id,'payment',
    jsonb_build_object('invoice_id',i.id,'outstanding_vnd',i.total_vnd-private.invoice_net(i.id)));
end $$;
create function api.list_invoice_payments(p_invoice_id uuid,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare i private.invoices; t private.tenancies; side text; items jsonb;
begin
  select * into i from private.invoices where id=p_invoice_id;
  select * into t from private.tenancies where id=i.tenancy_id;
  side:=private.billing_side(t);
  if side is null or (side='tenant' and i.issued_at is null) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(data order by id),'[]') into items from (
    select id,data from (
      select p.id,jsonb_build_object('id',p.id,'kind','receipt','amount_vnd',p.amount_vnd,'method',p.method,'paid_at',p.paid_at,
        'posted_at',p.posted_at,'claim_id',p.claim_id,'status',case when v.payment_id is null then 'posted' else 'reversed' end,
        'reversed_at',v.reversed_at,'reason',v.reason) data
      from private.payments p left join private.payment_reversals v on v.payment_id=p.id where p.invoice_id=i.id
      union all
      select c.id,jsonb_build_object('id',c.id,'kind','claim','amount_vnd',c.amount_vnd,'method','bank_transfer','proof_asset_id',c.proof_asset_id,
        'status',c.status,'created_at',c.created_at,'resolved_at',c.resolved_at,'reason',c.reason)
      from private.payment_claims c where c.invoice_id=i.id and (side='finance' or c.submitted_by=private.current_account_id())
    ) history where p_after is null or id>p_after order by id limit p_limit
  ) page;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
grant execute on function api.submit_payment_claim(uuid,bigint,uuid,bigint,uuid),api.withdraw_payment_claim(uuid,bigint,uuid),
 api.reject_payment(uuid,text,bigint,uuid),api.post_payment(uuid,uuid,bigint,text,uuid,timestamptz,bigint,uuid),
 api.reverse_payment(uuid,text,bigint,uuid),api.list_invoice_payments(uuid,uuid,integer) to authenticated;
reset role;
revoke create on schema private,api from rentora_finance;
revoke rentora_finance from current_user;
notify pgrst,'reload schema';
commit;
