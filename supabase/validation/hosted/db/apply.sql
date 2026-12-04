-- Temporary Dev fixture. Use only after checking the project and that these names are unused.
begin;

create schema rentora_dev_smoke;
revoke all on schema rentora_dev_smoke from public, anon, authenticated;
grant usage on schema rentora_dev_smoke to authenticated;

create table rentora_dev_smoke.wallets (
    id uuid primary key,
    owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    balance bigint not null default 0 check (balance >= 0)
);

create table rentora_dev_smoke.operations (
    wallet_id uuid not null references rentora_dev_smoke.wallets(id) on delete cascade,
    operation_key uuid not null,
    owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    amount bigint not null check (amount > 0),
    result bigint not null,
    primary key (wallet_id, operation_key)
);

alter table rentora_dev_smoke.wallets enable row level security;
alter table rentora_dev_smoke.operations enable row level security;
revoke all on all tables in schema rentora_dev_smoke from public, anon, authenticated;
grant select, insert (id), update (balance) on rentora_dev_smoke.wallets to authenticated;
grant select, insert (wallet_id, operation_key, amount, result) on rentora_dev_smoke.operations to authenticated;

create policy rentora_smoke_wallet_owner on rentora_dev_smoke.wallets to authenticated
    using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));

create policy rentora_smoke_operation_owner on rentora_dev_smoke.operations to authenticated
    using (owner_id = (select auth.uid()))
    with check (owner_id = (select auth.uid()) and exists (
        select 1 from rentora_dev_smoke.wallets w where w.id = wallet_id
    ));

create view public.rentora_dev_smoke_balance with (security_invoker = true) as
    select id, balance from rentora_dev_smoke.wallets;
revoke all on public.rentora_dev_smoke_balance from public, anon, authenticated;
grant select on public.rentora_dev_smoke_balance to authenticated;

create function public.rentora_dev_smoke_open(p_id uuid)
returns void language sql security invoker set search_path = '' as $$
    insert into rentora_dev_smoke.wallets (id) values (p_id);
$$;
revoke all on function public.rentora_dev_smoke_open(uuid) from public, anon, authenticated;
grant execute on function public.rentora_dev_smoke_open(uuid) to authenticated;

create function public.rentora_dev_smoke_credit(
    p_id uuid, p_operation uuid, p_amount bigint, p_abort boolean default false
) returns bigint language plpgsql security invoker set search_path = '' as $$
declare
    current_balance bigint;
    previous rentora_dev_smoke.operations%rowtype;
begin
    select balance into current_balance from rentora_dev_smoke.wallets
    where id = p_id for update;
    if not found then
        raise insufficient_privilege using message = 'FORBIDDEN';
    end if;

    select * into previous from rentora_dev_smoke.operations
    where wallet_id = p_id and operation_key = p_operation;
    if found then
        if previous.amount <> p_amount then
            raise sqlstate 'PT409' using message = 'IDEMPOTENCY_MISMATCH';
        end if;
        return previous.result;
    end if;

    current_balance := current_balance + p_amount;
    insert into rentora_dev_smoke.operations (wallet_id, operation_key, amount, result)
        values (p_id, p_operation, p_amount, current_balance);
    update rentora_dev_smoke.wallets set balance = current_balance where id = p_id;
    if p_abort then
        raise sqlstate 'PT409' using message = 'SYNTHETIC_ABORT';
    end if;
    return current_balance;
end;
$$;
revoke all on function public.rentora_dev_smoke_credit(uuid, uuid, bigint, boolean) from public, anon, authenticated;
grant execute on function public.rentora_dev_smoke_credit(uuid, uuid, bigint, boolean) to authenticated;

insert into storage.buckets (id, name, public) values ('rentora-hosted-smoke', 'rentora-hosted-smoke', false);
create policy rentora_hosted_smoke_storage_write on storage.objects for insert to authenticated
    with check (bucket_id = 'rentora-hosted-smoke' and (storage.foldername(name))[1] = (select auth.uid())::text);
create policy rentora_hosted_smoke_storage_read on storage.objects for select to authenticated
    using (bucket_id = 'rentora-hosted-smoke' and (storage.foldername(name))[1] = (select auth.uid())::text);

create policy rentora_hosted_smoke_realtime_read on realtime.messages for select to authenticated
    using (extension = 'broadcast' and realtime.topic() = ('rentora-hosted-smoke:' || (select auth.uid())::text));
create policy rentora_hosted_smoke_realtime_send on realtime.messages for insert to authenticated
    with check (extension = 'broadcast' and realtime.topic() = ('rentora-hosted-smoke:' || (select auth.uid())::text));

notify pgrst, 'reload schema';
commit;
