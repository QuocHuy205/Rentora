-- Disposable PostgreSQL smoke fixtures. Apply only from the isolated validation workdir.
create extension if not exists btree_gist with schema extensions;
set search_path = pg_catalog, extensions;

create schema if not exists private;
create schema if not exists api;
revoke all on schema private, api from public, anon, authenticated;
grant usage on schema api to anon, authenticated;
create role rentora_validation_command nologin nobypassrls;
grant rentora_validation_command to current_user with set true, inherit false;
grant usage on schema private, api to rentora_validation_command;
grant create on schema private, api to rentora_validation_command;

create table private.validation_members (
    house_id uuid not null,
    account_id uuid not null references auth.users(id) on delete cascade,
    can_manage_finances boolean not null,
    primary key (house_id, account_id)
);

create table private.validation_listings (
    id uuid primary key,
    house_id uuid not null,
    title text not null,
    exact_address text not null,
    published boolean not null default false
);

create table private.validation_invoices (
    id uuid primary key,
    house_id uuid not null,
    tenant_id uuid not null references auth.users(id) on delete cascade,
    balance_vnd bigint not null check (balance_vnd >= 0)
);

create table private.validation_payments (
    id uuid primary key default gen_random_uuid(),
    invoice_id uuid not null references private.validation_invoices(id) on delete cascade,
    actor_id uuid not null references auth.users(id) on delete cascade,
    operation_key uuid not null,
    amount_vnd bigint not null check (amount_vnd > 0),
    unique (actor_id, operation_key)
);

create table private.validation_room_allocations (
    id uuid primary key default gen_random_uuid(),
    room_id uuid not null,
    starts_on date not null,
    ends_on date not null,
    state text not null check (state in ('held', 'confirmed', 'released', 'expired')),
    stay daterange generated always as (daterange(starts_on, ends_on, '[)')) stored,
    check (starts_on < ends_on),
    exclude using gist (room_id with =, stay with &&)
        where (state in ('held', 'confirmed'))
);

create table private.validation_viewing_slots (
    id uuid primary key default gen_random_uuid(),
    room_id uuid not null,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    confirmed boolean not null,
    slot tstzrange generated always as (tstzrange(starts_at, ends_at, '[)')) stored,
    check (starts_at < ends_at),
    exclude using gist (room_id with =, slot with &&) where (confirmed)
);

alter table private.validation_members enable row level security;
alter table private.validation_listings enable row level security;
alter table private.validation_invoices enable row level security;
alter table private.validation_payments enable row level security;
alter table private.validation_room_allocations enable row level security;
alter table private.validation_viewing_slots enable row level security;

grant select on private.validation_members to rentora_validation_command;
grant select, update (balance_vnd) on private.validation_invoices to rentora_validation_command;
grant select, insert on private.validation_payments to rentora_validation_command;

create policy validation_read_members on private.validation_members for select
    to rentora_validation_command using (true);
create policy validation_invoice_command_select on private.validation_invoices for select
    to rentora_validation_command using (true);
create policy validation_invoice_command_update on private.validation_invoices for update
    to rentora_validation_command using (true) with check (true);
create policy validation_payment_command_select on private.validation_payments for select
    to rentora_validation_command using (true);
create policy validation_payment_command_insert on private.validation_payments for insert
    to rentora_validation_command with check (actor_id = (select auth.uid()));

create function private.validation_member_of(p_house_id uuid)
returns boolean
language sql stable security definer
set search_path = ''
as $$
    select exists(
        select 1 from private.validation_members
        where house_id = p_house_id and account_id = (select auth.uid())
    );
$$;
revoke all on function private.validation_member_of(uuid) from public;
grant execute on function private.validation_member_of(uuid) to authenticated;
alter function private.validation_member_of(uuid) owner to rentora_validation_command;

grant select (id, title) on private.validation_listings to anon, authenticated;
create policy validation_listings_guest on private.validation_listings for select
    to anon, authenticated using (published);
create policy validation_listings_host on private.validation_listings for select
    to authenticated using (private.validation_member_of(house_id));

create view api.validation_listings with (security_invoker = true) as
select id, title from private.validation_listings;
revoke all on api.validation_listings from public, anon, authenticated;
grant select on api.validation_listings to anon, authenticated;

create function api.validation_record_payment(
    p_invoice_id uuid,
    p_operation_key uuid,
    p_amount_vnd bigint,
    p_abort boolean default false
)
returns uuid
language plpgsql security definer
set search_path = ''
as $$
declare
    v_actor uuid := auth.uid();
    v_invoice private.validation_invoices%rowtype;
    v_previous private.validation_payments%rowtype;
    v_id uuid;
begin
    select i.* into v_invoice
    from private.validation_invoices i
    join private.validation_members m on m.house_id = i.house_id
        and m.account_id = v_actor and m.can_manage_finances
    where i.id = p_invoice_id
    for update of i;
    if not found then
        raise insufficient_privilege using message = 'FORBIDDEN';
    end if;
    select * into v_previous from private.validation_payments
    where actor_id = v_actor and operation_key = p_operation_key;
    if found then
        if v_previous.invoice_id <> p_invoice_id or v_previous.amount_vnd <> p_amount_vnd then
            raise sqlstate 'PT409' using message = 'IDEMPOTENCY_MISMATCH';
        end if;
        return v_previous.id;
    end if;
    if p_amount_vnd <= 0 or p_amount_vnd > v_invoice.balance_vnd then
        raise sqlstate 'PT409' using message = 'AMOUNT_EXCEEDS_BALANCE';
    end if;
    insert into private.validation_payments (invoice_id, actor_id, operation_key, amount_vnd)
        values (p_invoice_id, v_actor, p_operation_key, p_amount_vnd)
        returning id into v_id;
    update private.validation_invoices set balance_vnd = balance_vnd - p_amount_vnd
        where id = p_invoice_id;
    if p_abort then
        raise sqlstate 'PT409' using message = 'SYNTHETIC_ABORT';
    end if;
    return v_id;
end;
$$;
revoke all on function api.validation_record_payment(uuid, uuid, bigint, boolean) from public;
grant execute on function api.validation_record_payment(uuid, uuid, bigint, boolean) to authenticated;
alter function api.validation_record_payment(uuid, uuid, bigint, boolean)
    owner to rentora_validation_command;
revoke create on schema private, api from rentora_validation_command;
revoke rentora_validation_command from current_user;

create function private.validation_immutable_payment()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
    raise check_violation using message = 'IMMUTABLE_PAYMENT';
end;
$$;
revoke all on function private.validation_immutable_payment() from public;
create trigger validation_payment_immutable
    before update or delete on private.validation_payments
    for each row execute function private.validation_immutable_payment();

insert into storage.buckets (id, name, public)
values ('foundation-validation', 'foundation-validation', false);
create policy validation_storage_insert on storage.objects for insert to authenticated
    with check (
        bucket_id = 'foundation-validation'
        and (storage.foldername(name))[1] = (select auth.uid())::text
    );
create policy validation_storage_read on storage.objects for select to authenticated
    using (
        bucket_id = 'foundation-validation'
        and (storage.foldername(name))[1] = (select auth.uid())::text
    );

create policy validation_private_broadcast on realtime.messages for select to authenticated
    using (
        extension = 'broadcast'
        and realtime.topic() = ('foundation:' || (select auth.uid())::text)
    );
