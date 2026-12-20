-- Reconcile the original DB-09 history without reapplying versions 001–058.
begin;
grant rentora_identity_read,rentora_identity_command,rentora_communication
  to current_user with set true,inherit false;
grant create on schema private to rentora_identity_read;
grant create on schema api to rentora_identity_command;

create or replace function private.auth_verified_subject(p_email text) returns uuid
language sql stable security definer set search_path='' as $$
    select u.id from auth.users u
    where u.id=auth.uid() and u.email_confirmed_at is not null
      and not coalesce(u.is_anonymous,false) and u.deleted_at is null
      and (u.banned_until is null or u.banned_until <= statement_timestamp())
      and (p_email is null or lower(btrim(u.email))=p_email)
      and exists (select 1 from auth.sessions s where s.user_id=u.id and s.id::text=auth.jwt()->>'session_id')
$$;
create or replace function private.auth_request_uid() returns uuid
language sql stable security definer set search_path='' as $$ select auth.uid() $$;
create or replace function private.auth_recent_proof() returns boolean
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

set local role rentora_identity_read;
create or replace function private.self_account_id() returns uuid language sql stable security definer set search_path='' as $$
    select a.id from private.accounts a
    where a.auth_user_id=private.auth_verified_subject(null) and a.status <> 'closed'
$$;

create or replace function private.current_verified_email_matches(p_email text) returns boolean
language plpgsql stable security definer set search_path='' as $$
begin
  return p_email is not null and private.current_account_id() is not null
    and private.auth_verified_subject(p_email) is not null;
end
$$;
revoke all on function private.current_verified_email_matches(text) from public,anon,authenticated,service_role;
grant execute on function private.current_verified_email_matches(text) to rentora_tenancy;
reset role;
set local role rentora_identity_command;
create or replace function api.upsert_profile(p_display_name text,p_phone_e164 text,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare v_account private.accounts; v_profile private.profiles; v_hash bytea; v_prior private.operation_keys; v_result jsonb;
begin
    if private.auth_request_uid() is null then raise exception using errcode='PT401',message='AUTH_REQUIRED'; end if;
    select * into v_account from private.accounts where id=private.current_account_id() for update;
    if not found or v_account.status<>'active' then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
    if p_idempotency_key is null or p_expected_version is null or p_expected_version<1 or p_display_name is null
       or length(btrim(p_display_name)) not between 1 and 100
       or (p_phone_e164 is not null and p_phone_e164 !~ '^\+[1-9][0-9]{7,14}$') then
        raise exception using errcode='PT422',message='INVALID_INPUT';
    end if;
    v_hash := extensions.digest(jsonb_build_array(btrim(p_display_name),p_phone_e164,p_expected_version)::text,'sha256');
    select * into v_prior from private.operation_keys where actor_account_id=v_account.id and operation='upsert_profile' and key=p_idempotency_key;
    if found then
        if v_prior.payload_hash<>v_hash then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH'; end if;
        return v_prior.result || jsonb_build_object('replayed',true);
    end if;
    select * into strict v_profile from private.profiles where account_id=v_account.id for update;
    if v_profile.version<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
    update private.profiles set display_name=btrim(p_display_name),phone_e164=p_phone_e164,profile_status='complete',
        version=version+1,updated_at=statement_timestamp() where account_id=v_account.id returning * into v_profile;
    v_result := jsonb_build_object('resource_id',v_account.id,'status',v_profile.profile_status,'version',v_profile.version,'committed_at',statement_timestamp(),'replayed',false);
    insert into private.operation_keys values(v_account.id,'upsert_profile',p_idempotency_key,v_hash,v_result,statement_timestamp());
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
        values(v_account.id,'profile_updated',v_account.id,v_profile.version,p_idempotency_key);
    return v_result;
end $$;
revoke all on function api.upsert_profile(text,text,bigint,uuid) from public,anon,authenticated;
grant execute on function api.upsert_profile(text,text,bigint,uuid) to authenticated;

create or replace function api.request_account_deletion(p_confirm boolean,p_expected_version bigint,p_idempotency_key uuid)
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
        return v_prior.result || jsonb_build_object('replayed',true);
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
    v_result:=jsonb_build_object('resource_id',v_job,'status','pending_deletion','version',v_account.version+1,'committed_at',statement_timestamp(),'replayed',false);
    insert into private.operation_keys values(v_account.id,'request_account_deletion',p_idempotency_key,v_hash,v_result,statement_timestamp());
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id)
        values(v_account.id,'account_deletion_requested',v_account.id,v_account.version+1,p_idempotency_key);
    return v_result;
end $$;
revoke all on function api.request_account_deletion(boolean,bigint,uuid) from public,anon,authenticated;
grant execute on function api.request_account_deletion(boolean,bigint,uuid) to authenticated;
reset role;

-- ALTER OWNER checks privileges of the prior Rentora owner. Inheritance is
-- granted only to the migration creator and revoked before commit.
grant rentora_identity_read,rentora_communication to current_user with inherit true;
alter function private.property_aal2() owner to postgres;
alter function private.emit_notification_invalidation() owner to postgres;
alter function private.emit_message_invalidation() owner to postgres;
alter function private.emit_closed_conversation() owner to postgres;
revoke all on function private.emit_notification_invalidation(),private.emit_message_invalidation(),private.emit_closed_conversation()
  from public,anon,authenticated,service_role,rentora_communication;

-- Only existing DB-09 databases have the old Rentora policies and ACLs.
do $$
begin
  if exists(select 1 from pg_policy where polrelid='auth.users'::regclass and polname='rentora_db02_identity_user') then
    drop policy rentora_db02_identity_user on auth.users;
    drop policy if exists rentora_db02_identity_session on auth.sessions;
    revoke select (id,email,email_confirmed_at,is_anonymous,banned_until,deleted_at) on auth.users from rentora_identity_read;
    revoke select (id,user_id) on auth.sessions from rentora_identity_read;
  end if;
  if exists(select 1 from pg_policy where polrelid='realtime.messages'::regclass and polname='rentora_db05_emit') then
    drop policy rentora_db05_emit on realtime.messages;
    revoke insert on realtime.messages from rentora_communication;
    revoke usage on schema realtime from rentora_communication;
  end if;
end $$;

revoke create on schema private from rentora_identity_read;
revoke create on schema api from rentora_identity_command;
revoke rentora_identity_read,rentora_identity_command,rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
