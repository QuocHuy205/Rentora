-- Provider tables retain their existing policies and ownership. Only the
-- NOLOGIN identity reader may read the current verified JWT subject/session.
-- Column grants are restricted in 001; no client or write grants are added.
begin;
create policy rentora_db02_identity_user on auth.users for select to rentora_identity_read
    using (id=(select auth.uid()));
create policy rentora_db02_identity_session on auth.sessions for select to rentora_identity_read
    using (user_id=(select auth.uid()) and id::text=(select auth.jwt()->>'session_id'));
notify pgrst,'reload schema';
commit;
