-- DB-02. Auth access stays behind private, request-bound adapters owned by
-- the postgres migration creator. Business commands retain their own roles.
begin;
create schema if not exists private;
create schema if not exists api;
create extension if not exists pgcrypto with schema extensions;
revoke create on schema public from public, anon, authenticated;
revoke all on schema private from public, anon, authenticated;
revoke all on schema api from public, anon, authenticated;
grant usage on schema api, private to authenticated;

-- Current migration creator only; existing provider objects/ACLs stay intact.
-- Global EXECUTE must be revoked globally, not merely per schema.
alter default privileges revoke execute on functions from public, anon, authenticated;
alter default privileges in schema public, private, api revoke all on tables from public, anon, authenticated;
alter default privileges in schema public, private, api revoke all on sequences from public, anon, authenticated;
alter default privileges in schema public, private, api revoke execute on functions from public, anon, authenticated;

create role rentora_identity_read nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
create role rentora_identity_command nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
create role rentora_identity_bootstrap nologin noinherit nosuperuser nocreatedb nocreaterole noreplication nobypassrls;
grant rentora_identity_read, rentora_identity_command, rentora_identity_bootstrap to current_user with set true, inherit false;
grant usage, create on schema private, api to rentora_identity_read, rentora_identity_command, rentora_identity_bootstrap;
grant usage on schema extensions to rentora_identity_command;
grant execute on function extensions.digest(text,text) to rentora_identity_command;

create table private.accounts (
    id uuid primary key default gen_random_uuid(),
    auth_user_id uuid unique references auth.users(id) on delete restrict,
    status text not null default 'active' check (status in ('active','restricted','pending_deletion','closed')),
    restricted_at timestamptz, deletion_requested_at timestamptz, closed_at timestamptz,
    deletion_request_id uuid unique,
    created_at timestamptz not null default statement_timestamp(),
    updated_at timestamptz not null default statement_timestamp(),
    version bigint not null default 1 check (version > 0),
    check (auth_user_id is not null or status='closed'),
    check ((status='closed') = (closed_at is not null)),
    check (status <> 'restricted' or restricted_at is not null),
    check ((deletion_requested_at is null) = (deletion_request_id is null)),
    check (status <> 'pending_deletion' or deletion_request_id is not null)
);
create table private.profiles (
    account_id uuid primary key references private.accounts(id) on delete restrict,
    display_name text not null default '' check (length(display_name) <= 100 and display_name=btrim(display_name)),
    phone_e164 text check (phone_e164 ~ '^\+[1-9][0-9]{7,14}$'),
    avatar_asset_id uuid check (avatar_asset_id is null), -- DB-04 adds media FK/validation.
    profile_status text not null default 'incomplete' check (profile_status in ('incomplete','complete')),
    created_at timestamptz not null default statement_timestamp(),
    updated_at timestamptz not null default statement_timestamp(),
    version bigint not null default 1 check (version > 0),
    check ((display_name='') = (profile_status='incomplete'))
);
create table private.system_role_assignments (
    id uuid primary key default gen_random_uuid(),
    account_id uuid not null references private.accounts(id) on delete restrict,
    role text not null check (role in ('moderator','support-admin')),
    granted_at timestamptz not null default statement_timestamp(),
    granted_by uuid references private.accounts(id) on delete restrict,
    revoked_at timestamptz check (revoked_at >= granted_at)
);
create unique index system_role_active_unique on private.system_role_assignments(account_id,role) where revoked_at is null;
create table private.operation_keys (
    actor_account_id uuid not null references private.accounts(id) on delete restrict,
    operation text not null check (operation in ('upsert_profile','request_account_deletion')),
    key uuid not null, payload_hash bytea not null check (octet_length(payload_hash)=32),
    result jsonb not null check (jsonb_typeof(result)='object'),
    created_at timestamptz not null default statement_timestamp(),
    primary key (actor_account_id,operation,key)
);
create table private.audit_events (
    id uuid primary key default gen_random_uuid(),
    actor_account_id uuid not null references private.accounts(id) on delete restrict,
    action text not null check (action in ('account_created','profile_updated','account_deletion_requested')),
    target_account_id uuid not null references private.accounts(id) on delete restrict,
    target_version bigint not null check (target_version > 0),
    correlation_id uuid not null,
    created_at timestamptz not null default statement_timestamp()
);
create index audit_events_account_time on private.audit_events(target_account_id,created_at,id);
-- Durable deletion work item/outbox, no purge/retention policy or worker in DB-02.
create table private.identity_outbox (
    id uuid primary key,
    account_id uuid not null unique references private.accounts(id) on delete restrict,
    kind text not null check (kind='account_deletion_requested'),
    created_at timestamptz not null default statement_timestamp()
);
alter table private.accounts add constraint accounts_deletion_job_fk foreign key (deletion_request_id) references private.identity_outbox(id) deferrable initially deferred;

alter table private.accounts enable row level security;
alter table private.profiles enable row level security;
alter table private.system_role_assignments enable row level security;
alter table private.operation_keys enable row level security;
alter table private.audit_events enable row level security;
alter table private.identity_outbox enable row level security;
revoke all on private.accounts, private.profiles, private.system_role_assignments, private.operation_keys, private.audit_events, private.identity_outbox from public, anon, authenticated;

grant select (id,auth_user_id,status) on private.accounts to rentora_identity_read;
create policy identity_reader on private.accounts for select to rentora_identity_read using (true);

create function private.auth_verified_subject(p_email text) returns uuid
language sql stable security definer set search_path='' as $$
    select u.id from auth.users u
    where u.id=auth.uid() and u.email_confirmed_at is not null
      and not coalesce(u.is_anonymous,false) and u.deleted_at is null
      and (u.banned_until is null or u.banned_until <= statement_timestamp())
      and (p_email is null or lower(btrim(u.email))=p_email)
      and exists (select 1 from auth.sessions s where s.user_id=u.id and s.id::text=auth.jwt()->>'session_id')
$$;
create function private.auth_request_uid() returns uuid
language sql stable security definer set search_path='' as $$ select auth.uid() $$;
create function private.auth_recent_proof() returns boolean
language sql stable security definer set search_path='' as $$
    -- iat can advance on refresh. Use only the signed authentication event.
    select exists (select 1 from jsonb_array_elements(
        case when jsonb_typeof(auth.jwt()->'amr')='array' then auth.jwt()->'amr' else '[]'::jsonb end) m
      where m->>'method' in ('password','oauth','totp','mfa/totp','mfa/phone')
        and (case when m->>'timestamp' ~ '^[0-9]{1,12}$' then (m->>'timestamp')::numeric end)
          between extract(epoch from statement_timestamp())-300 and extract(epoch from statement_timestamp()))
$$;
revoke all on function private.auth_verified_subject(text),private.auth_request_uid(),private.auth_recent_proof()
  from public,anon,authenticated,service_role;
grant execute on function private.auth_verified_subject(text) to rentora_identity_read;
grant execute on function private.auth_request_uid(),private.auth_recent_proof() to rentora_identity_command;

create function private.self_account_id() returns uuid language sql stable security definer set search_path='' as $$
    select a.id from private.accounts a
    where a.auth_user_id=private.auth_verified_subject(null) and a.status <> 'closed'
$$;
create function private.current_account_id() returns uuid language sql stable security definer set search_path='' as $$
    select a.id from private.accounts a where a.id=private.self_account_id() and a.status='active'
$$;
revoke all on function private.self_account_id(), private.current_account_id() from public, anon, authenticated;
grant execute on function private.self_account_id(), private.current_account_id() to authenticated, rentora_identity_command;

grant select (id,status,deletion_request_id,created_at,updated_at,version) on private.accounts to authenticated;
grant select on private.profiles to authenticated;
create policy account_self_read on private.accounts for select to authenticated using (id=private.self_account_id());
create policy profile_self_read on private.profiles for select to authenticated using (account_id=private.self_account_id());
create view api.me with (security_invoker=true) as
    select a.id as account_id,a.status,a.deletion_request_id,a.version as account_version,
           p.display_name,p.phone_e164,p.avatar_asset_id,p.profile_status,p.version as profile_version
    from private.accounts a join private.profiles p on p.account_id=a.id;
revoke all on api.me from public,anon,authenticated;
grant select on api.me to authenticated;

grant select, insert on private.accounts, private.profiles to rentora_identity_bootstrap;
create policy account_bootstrap_read on private.accounts for select to rentora_identity_bootstrap using (true);
create policy account_bootstrap_insert on private.accounts for insert to rentora_identity_bootstrap with check (status='active');
create policy profile_bootstrap_insert on private.profiles for insert to rentora_identity_bootstrap with check (true);
grant insert on private.audit_events to rentora_identity_bootstrap;
create policy audit_bootstrap_insert on private.audit_events for insert to rentora_identity_bootstrap with check (action='account_created' and actor_account_id=target_account_id);
create function private.bootstrap_auth_identity() returns trigger language plpgsql security definer set search_path='' as $$
declare v_id uuid;
begin
    if new.email_confirmed_at is null or coalesce(new.is_anonymous,false) or new.deleted_at is not null then return new; end if;
    insert into private.accounts(auth_user_id) values(new.id) on conflict(auth_user_id) do nothing returning id into v_id;
    if v_id is not null then
        insert into private.profiles(account_id) values(v_id);
        insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
        values(v_id,'account_created',v_id,1,gen_random_uuid());
    end if;
    return new;
end $$;
revoke all on function private.bootstrap_auth_identity() from public,anon,authenticated;
create trigger rentora_db02_auth_identity after insert or update of email_confirmed_at on auth.users
    for each row execute function private.bootstrap_auth_identity();
-- Existing verified identities keep their Auth IDs and metadata unchanged.
insert into private.accounts(auth_user_id)
select id from auth.users where email_confirmed_at is not null and not coalesce(is_anonymous,false) and deleted_at is null
on conflict(auth_user_id) do nothing;
insert into private.profiles(account_id) select id from private.accounts on conflict(account_id) do nothing;
insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
select id,'account_created',id,1,gen_random_uuid() from private.accounts;

create function private.guard_identity_integrity() returns trigger language plpgsql set search_path='' as $$
begin
    if old.auth_user_id is distinct from new.auth_user_id and not (old.auth_user_id is not null and new.auth_user_id is null and new.status='closed') then
        raise exception using errcode='23514',message='IDENTITY_IMMUTABLE';
    end if;
    if old.status='closed' and new.status <> 'closed' then raise exception using errcode='23514',message='IDENTITY_CLOSED'; end if;
    return new;
end $$;
revoke all on function private.guard_identity_integrity() from public,anon,authenticated;
create trigger accounts_identity_guard before update on private.accounts for each row execute function private.guard_identity_integrity();
create function private.deny_audit_mutation() returns trigger language plpgsql set search_path='' as $$
begin raise exception using errcode='23514',message='AUDIT_IMMUTABLE'; end $$;
revoke all on function private.deny_audit_mutation() from public,anon,authenticated;
create trigger audit_append_only before update or delete on private.audit_events for each row execute function private.deny_audit_mutation();

grant select on private.accounts, private.profiles, private.operation_keys to rentora_identity_command;
grant update(status,deletion_requested_at,deletion_request_id,updated_at,version) on private.accounts to rentora_identity_command;
grant update(display_name,phone_e164,profile_status,updated_at,version) on private.profiles to rentora_identity_command;
grant insert on private.operation_keys, private.audit_events, private.identity_outbox to rentora_identity_command;
create policy account_command_read on private.accounts for select to rentora_identity_command using (id=private.self_account_id());
create policy account_command_update on private.accounts for update to rentora_identity_command using (id=private.self_account_id()) with check (id=private.self_account_id() and status in ('active','pending_deletion'));
create policy profile_command_read on private.profiles for select to rentora_identity_command using (account_id=private.self_account_id());
create policy profile_command_update on private.profiles for update to rentora_identity_command using (account_id=private.current_account_id()) with check (account_id=private.current_account_id());
create policy operation_command_read on private.operation_keys for select to rentora_identity_command using (actor_account_id=private.self_account_id());
create policy operation_command_insert on private.operation_keys for insert to rentora_identity_command with check (actor_account_id=private.self_account_id());
create policy audit_command_insert on private.audit_events for insert to rentora_identity_command with check (actor_account_id=private.self_account_id() and target_account_id=actor_account_id and action in ('profile_updated','account_deletion_requested'));
create policy outbox_command_insert on private.identity_outbox for insert to rentora_identity_command with check (account_id=private.self_account_id());

create function api.upsert_profile(p_display_name text,p_phone_e164 text,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare v_account private.accounts; v_profile private.profiles; v_hash bytea; v_prior private.operation_keys; v_result jsonb;
begin
    if private.auth_request_uid() is null then raise exception using errcode='PT401',message='AUTH_REQUIRED'; end if;
    select * into v_account from private.accounts where id=private.current_account_id() for update;
    if not found then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
    if p_idempotency_key is null or p_expected_version is null or p_expected_version<1 or p_display_name is null
       or length(btrim(p_display_name)) not between 1 and 100
       or (p_phone_e164 is not null and p_phone_e164 !~ '^\+[1-9][0-9]{7,14}$') then
        raise exception using errcode='PT422',message='INVALID_INPUT';
    end if;
    v_hash := extensions.digest(jsonb_build_array(btrim(p_display_name),p_phone_e164,p_expected_version)::text,'sha256');
    select * into v_prior from private.operation_keys where actor_account_id=v_account.id and operation='upsert_profile' and key=p_idempotency_key;
    if found then
        if v_prior.payload_hash<>v_hash then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH'; end if;
        return v_prior.result;
    end if;
    select * into strict v_profile from private.profiles where account_id=v_account.id for update;
    if v_profile.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
    update private.profiles set display_name=btrim(p_display_name),phone_e164=p_phone_e164,profile_status='complete',
        version=version+1,updated_at=statement_timestamp() where account_id=v_account.id returning * into v_profile;
    v_result := jsonb_build_object('account_id',v_account.id,'profile_version',v_profile.version);
    insert into private.operation_keys values(v_account.id,'upsert_profile',p_idempotency_key,v_hash,v_result,statement_timestamp());
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
        values(v_account.id,'profile_updated',v_account.id,v_profile.version,p_idempotency_key);
    return v_result;
end $$;
revoke all on function api.upsert_profile(text,text,bigint,uuid) from public,anon,authenticated;
grant execute on function api.upsert_profile(text,text,bigint,uuid) to authenticated;

create function api.request_account_deletion(p_confirm boolean,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare v_account private.accounts; v_hash bytea; v_prior private.operation_keys; v_result jsonb; v_job uuid;
begin
    if private.auth_request_uid() is null then raise exception using errcode='PT401',message='AUTH_REQUIRED'; end if;
    select * into v_account from private.accounts where id=private.self_account_id() for update;
    if not found or v_account.status not in ('active','pending_deletion') then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
    if p_confirm is distinct from true or p_idempotency_key is null or p_expected_version is null or p_expected_version<1 then
        raise exception using errcode='PT422',message='INVALID_INPUT';
    end if;
    v_hash:=extensions.digest(jsonb_build_array(p_confirm,p_expected_version)::text,'sha256');
    select * into v_prior from private.operation_keys where actor_account_id=v_account.id and operation='request_account_deletion' and key=p_idempotency_key;
    if found then
        if v_prior.payload_hash<>v_hash then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH'; end if;
        return v_prior.result;
    end if;
    if v_account.status<>'active' then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    if not private.auth_recent_proof() then
        raise exception using errcode='PT403',message='STEP_UP_REQUIRED';
    end if;
    if v_account.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
    v_job:=gen_random_uuid();
    insert into private.identity_outbox(id,account_id,kind) values(v_job,v_account.id,'account_deletion_requested');
    update private.accounts set status='pending_deletion',deletion_request_id=v_job,deletion_requested_at=statement_timestamp(),
        version=version+1,updated_at=statement_timestamp() where id=v_account.id;
    v_result:=jsonb_build_object('request_id',v_job,'status','pending_deletion');
    insert into private.operation_keys values(v_account.id,'request_account_deletion',p_idempotency_key,v_hash,v_result,statement_timestamp());
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
        values(v_account.id,'account_deletion_requested',v_account.id,v_account.version+1,p_idempotency_key);
    return v_result;
end $$;
revoke all on function api.request_account_deletion(boolean,bigint,uuid) from public,anon,authenticated;
grant execute on function api.request_account_deletion(boolean,bigint,uuid) to authenticated;

alter function private.self_account_id() owner to rentora_identity_read;
alter function private.current_account_id() owner to rentora_identity_read;
alter function private.bootstrap_auth_identity() owner to rentora_identity_bootstrap;
alter function api.upsert_profile(text,text,bigint,uuid) owner to rentora_identity_command;
alter function api.request_account_deletion(boolean,bigint,uuid) owner to rentora_identity_command;
revoke create on schema private,api from rentora_identity_read,rentora_identity_command,rentora_identity_bootstrap;
revoke rentora_identity_read,rentora_identity_command,rentora_identity_bootstrap from current_user;
notify pgrst,'reload schema';
commit;
