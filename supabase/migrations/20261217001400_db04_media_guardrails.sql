begin;
revoke update on private.listings,private.media_assets,private.reports,private.verification_cases from rentora_publication;
grant update(title,description,rent_vnd,deposit_vnd,available_from_on,status,published_at,expires_at,version,content_revision,content_hash,updated_at)
  on private.listings to rentora_publication;
grant update(state,ready_mime,ready_bytes,sha256) on private.media_assets to rentora_publication;
grant update(status,assigned_to,closed_at,version) on private.reports to rentora_publication;
grant update(state,expires_at,decided_by,decided_at,version) on private.verification_cases to rentora_publication;

-- One bounded row per asset. Only the Edge service can spend a signing slot.
-- Upload quotas and signed URL TTLs are separate from this issuance limit.
create table private.media_sign_windows (
  asset_id uuid primary key references private.media_assets(id) on delete restrict,
  window_at timestamptz not null,
  attempts integer not null check(attempts between 1 and 60)
);
alter table private.media_sign_windows enable row level security;
revoke all on private.media_sign_windows from public,anon,authenticated;
grant select,insert on private.media_sign_windows to rentora_publication;
grant update(window_at,attempts) on private.media_sign_windows to rentora_publication;
create policy media_window_read on private.media_sign_windows for select to rentora_publication using(true);
create policy media_window_insert on private.media_sign_windows for insert to rentora_publication with check(true);
create policy media_window_update on private.media_sign_windows for update to rentora_publication using(true) with check(true);
grant rentora_publication to current_user with set true,inherit false;
grant create on schema api to rentora_publication;
set local role rentora_publication;
create function api.reserve_media_signature(p_asset_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
declare current_window timestamptz:=date_trunc('minute',clock_timestamp());
begin
  if not exists(select 1 from private.media_assets where id=p_asset_id and state='ready') then return false; end if;
  insert into private.media_sign_windows as current_limits(asset_id,window_at,attempts) values(p_asset_id,current_window,1)
  on conflict(asset_id) do update set window_at=excluded.window_at,
    attempts=case when current_limits.window_at<excluded.window_at then 1 else current_limits.attempts+1 end
    where current_limits.window_at<excluded.window_at or (current_limits.window_at=excluded.window_at and current_limits.attempts<60);
  return found;
end $$;
grant execute on function api.reserve_media_signature(uuid) to service_role;
reset role;
revoke create on schema api from rentora_publication;
revoke rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
