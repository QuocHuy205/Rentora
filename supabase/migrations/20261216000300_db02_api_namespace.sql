-- Namespace visibility does not grant table SELECT or function EXECUTE.
-- Retain anon access to explicitly granted public contracts (including the
-- separate Foundation compatibility fixture); DB-02 identity stays denied.
begin;
grant usage on schema api to anon;
commit;
