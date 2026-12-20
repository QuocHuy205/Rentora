-- Preserve the version for fresh and existing migration histories. The
-- private request adapter introduced in 001 needs no Auth table policy.
begin;
commit;
