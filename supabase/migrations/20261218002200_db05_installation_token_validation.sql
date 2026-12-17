begin;
grant rentora_communication to current_user with set true,inherit false;
grant create on schema api to rentora_communication;
set local role rentora_communication;
-- Bound bytes separately from the character check. PostgreSQL ARE bounds stop at 255.
create or replace function api.register_installation(p_installation_id uuid,p_app_variant text,p_fcm_token text,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.communication_actor(); binding private.device_installations;
        fingerprint bytea; payload_hash bytea; prior jsonb;
begin
  if p_installation_id is null or coalesce(p_app_variant,'') not in ('debug','release')
    or p_fcm_token is null or octet_length(p_fcm_token) not between 16 and 4096 or p_fcm_token !~ '^[A-Za-z0-9:_-]+$' then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  perform id from private.accounts where id=actor for update;
  actor:=private.communication_actor();
  fingerprint:=extensions.digest(p_fcm_token,'sha256');
  perform pg_advisory_xact_lock(hashtextextended('installation:'||p_installation_id::text,0));
  if exists(select 1 from private.device_installations where installation_id=p_installation_id and app_variant<>p_app_variant) then
    raise exception using errcode='PT409',message='INSTALLATION_VARIANT_CONFLICT';
  end if;
  select * into binding from private.device_installations where app_variant=p_app_variant and installation_id=p_installation_id for update;
  if binding.account_id<>actor and (binding.revoked_at is not null or binding.token_fingerprint<>fingerprint) then
    raise exception using errcode='PT404',message='NOT_FOUND';
  end if;
  payload_hash:=extensions.digest(jsonb_build_array(p_installation_id,p_app_variant,encode(fingerprint,'hex'))::text,'sha256');
  prior:=private.publication_replay(actor,'register_installation',p_idempotency_key,payload_hash);
  if prior is not null then
    if binding.account_id is distinct from actor or binding.revoked_at is not null or binding.generation<>(prior->>'version')::bigint then
      raise exception using errcode='PT409',message='INSTALLATION_GENERATION_CONFLICT';
    end if;
    return prior;
  end if;
  if binding.id is null then
    insert into private.device_installations(account_id,installation_id,app_variant,fcm_token,token_fingerprint)
    values(actor,p_installation_id,p_app_variant,p_fcm_token,fingerprint) returning * into binding;
  else
    update private.device_installations set account_id=actor,fcm_token=p_fcm_token,token_fingerprint=fingerprint,
      last_seen_at=clock_timestamp(),revoked_at=null,generation=generation+
         case when account_id<>actor or token_fingerprint is distinct from fingerprint or revoked_at is not null then 1 else 0 end
      where id=binding.id returning * into binding;
  end if;
  return private.publication_record(actor,'register_installation',p_idempotency_key,payload_hash,binding.id,'active',binding.generation,null,null,null);
exception when unique_violation then raise exception using errcode='PT409',message='INSTALLATION_CONFLICT';
end $$;
reset role;
revoke create on schema api from rentora_communication;
revoke rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
