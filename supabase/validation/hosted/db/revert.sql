-- Empty and delete only the smoke bucket through the Storage API before running this file.
begin;

drop policy if exists rentora_hosted_smoke_realtime_read on realtime.messages;
drop policy if exists rentora_hosted_smoke_realtime_send on realtime.messages;
drop policy if exists rentora_hosted_smoke_storage_write on storage.objects;
drop policy if exists rentora_hosted_smoke_storage_read on storage.objects;
drop function if exists public.rentora_dev_smoke_credit(uuid, uuid, bigint, boolean);
drop function if exists public.rentora_dev_smoke_open(uuid);
drop view if exists public.rentora_dev_smoke_balance;
drop table if exists rentora_dev_smoke.operations;
drop table if exists rentora_dev_smoke.wallets;
drop schema if exists rentora_dev_smoke;

notify pgrst, 'reload schema';
commit;
