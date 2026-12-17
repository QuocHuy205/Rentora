-- DB-02 helpers belong to the identity reader. The migration creator's
-- inherited EXECUTE does not carry GRANT OPTION; delegate as the actual owner.
begin;
grant rentora_identity_read to current_user with set true,inherit false;
set local role rentora_identity_read;
grant execute on function private.current_account_id() to rentora_property_read,rentora_property_command;
reset role;
revoke rentora_identity_read from current_user;
commit;
