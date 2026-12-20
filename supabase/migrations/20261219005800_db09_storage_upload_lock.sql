begin;
grant rentora_publication to current_user with set true,inherit false;
grant create on schema private to rentora_publication;
set local role rentora_publication;
create or replace function private.allow_media_upload(p_bucket text,p_name text) returns boolean
language plpgsql volatile security definer set search_path='' as $$
declare actor uuid:=private.current_account_id(); asset private.media_assets;
begin
  if actor is null or coalesce(p_name,'') !~ '^staged/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' then return false; end if;
  -- Keep the asset stable until Storage commits its metadata insert. Cleanup
  -- claims skip locked rows and a transaction arriving later sees its lease.
  select * into asset from private.media_assets where id=substring(p_name from 8)::uuid and bucket_id=p_bucket for share;
  if not found or asset.state<>'staged' or asset.cleanup_lease_id is not null or asset.expires_at<=clock_timestamp() then
    return false;
  end if;
  return private.media_write_allowed(asset,actor);
end $$;
reset role;
revoke create on schema private from rentora_publication;
revoke rentora_publication from current_user;
commit;
