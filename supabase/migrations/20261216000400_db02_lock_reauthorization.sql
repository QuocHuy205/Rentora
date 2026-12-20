-- Recheck the row returned after FOR UPDATE waits for a concurrent restriction.
-- Keep the installed function owner and ACL; temporary migration delegation only.
begin;
grant rentora_identity_command to current_user with set true, inherit false;
grant create on schema api to rentora_identity_command;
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

reset role;
revoke create on schema api from rentora_identity_command;
revoke rentora_identity_command from current_user;
notify pgrst,'reload schema';
commit;
