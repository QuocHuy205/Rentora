begin;
-- FOR UPDATE combines SELECT and UPDATE visibility. Historical versions must
-- remain lockable for typed stale-offer responses. The immutable trigger
-- continues to reject any UPDATE to a non-offered snapshot.
alter policy tenancy_transition on private.agreement_versions using(true) with check(status<>'offered');
commit;
