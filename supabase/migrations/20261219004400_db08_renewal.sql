begin;
grant rentora_tenancy to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy;
alter table private.agreement_versions add column renews_agreement_id uuid,
  add constraint renews_agreement_scope foreign key(tenancy_id,renews_agreement_id) references private.agreement_versions(tenancy_id,id),
  add constraint renewal_predecessor check((kind='renewal')=(renews_agreement_id is not null));
set local role rentora_tenancy;
create function private.renewal_allocation(t private.tenancies,p_terms private.agreement_versions) returns private.room_allocations
language plpgsql set search_path='' as $$
declare a private.room_allocations;
begin
  if t.status<>'active' or not private.tenancy_parent_active(t.property_id,t.room_id)
    or exists(select 1 from private.checkout_schedules where tenancy_id=t.id and status='scheduled') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  select * into a from private.room_allocations where id=p_terms.allocation_id and tenancy_id=t.id and state='confirmed' for update;
  if not found or p_terms.status<>'accepted' or a.end_on<>p_terms.term_end_on then
    raise exception using errcode='PT409',message='AGREEMENT_REQUIRED';
  end if;
  return a;
end $$;
create function api.offer_renewal(p_tenancy_id uuid,p_end_on date,p_rent_vnd bigint,p_expected_version bigint,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare t private.tenancies:=private.lock_tenancy(p_tenancy_id,'host'); actor uuid:=private.tenancy_actor(); current_terms private.agreement_versions;
  offer private.agreement_versions; a private.room_allocations; next_version integer; cutoff timestamptz; now_at timestamptz;
  hash bytea; prior jsonb; snapshot bytea;
begin
  hash:=extensions.digest(jsonb_build_array(t.id,p_end_on,p_rent_vnd,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'offer_renewal',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if t.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  select * into current_terms from private.agreement_versions where id=t.current_agreement_version_id;
  a:=private.renewal_allocation(t,current_terms);
  now_at:=clock_timestamp(); cutoff:=current_terms.term_end_on::timestamp at time zone 'Asia/Ho_Chi_Minh';
  if p_end_on is null or not isfinite(p_end_on) or p_end_on<=current_terms.term_end_on
    or p_rent_vnd is null or p_rent_vnd not between 1 and 1000000000000 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if cutoff<=now_at then raise exception using errcode='PT409',message='OFFER_UNAVAILABLE'; end if;
  perform private.expire_locked_tenancy_holds(t.room_id);
  if exists(select 1 from private.room_allocations where room_id=t.room_id and id<>a.id and state in ('held','confirmed')
    and stay && daterange(current_terms.term_end_on,p_end_on,'[)')) then
    raise exception using errcode='PT409',message='ALLOCATION_OVERLAP';
  end if;
  update private.agreement_versions set status='superseded' where tenancy_id=t.id and status='offered';
  select coalesce(max(version_no),0)+1 into next_version from private.agreement_versions where tenancy_id=t.id;
  snapshot:=extensions.digest(jsonb_build_array(t.id,a.id,current_terms.id,next_version,current_terms.term_end_on,p_end_on,
    p_rent_vnd,current_terms.deposit_vnd,current_terms.billing_day,current_terms.fee_terms,current_terms.terms_note)::text,'sha256');
  insert into private.agreement_versions(tenancy_id,allocation_id,renews_agreement_id,version_no,kind,term_start_on,term_end_on,
    rent_vnd,deposit_vnd,billing_day,fee_terms,terms_note,terms_hash,offered_at,expires_at)
    values(t.id,a.id,current_terms.id,next_version,'renewal',current_terms.term_end_on,p_end_on,p_rent_vnd,current_terms.deposit_vnd,
      current_terms.billing_day,current_terms.fee_terms,current_terms.terms_note,snapshot,now_at,cutoff) returning * into offer;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,'offer_renewal',p_idempotency_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('agreement_id',offer.id,'agreement_version',offer.version_no,'terms_hash',encode(snapshot,'hex'),'expires_at',cutoff));
end $$;
create function private.decide_renewal(p_operation text,p_id uuid,p_terms_hash text,p_evidence uuid,p_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
declare offer private.agreement_versions; current_terms private.agreement_versions; a private.room_allocations; t private.tenancies;
  actor uuid; side text; method text:='online'; hash bytea; prior jsonb;
begin
  select * into offer from private.agreement_versions where id=p_id;
  t:=private.lock_tenancy(offer.tenancy_id,null);
  actor:=private.tenancy_actor(); side:=private.tenancy_side(t.property_id,t.tenant_account_id);
  if p_operation='record_external_acceptance' then
    if side<>'host' or t.tenant_account_id is not null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
    side:='tenant'; method:='recorded_external';
  elsif p_operation='decline_agreement' and side<>'tenant' then raise exception using errcode='PT403',message='FORBIDDEN';
  end if;
  hash:=extensions.digest(jsonb_build_array(p_id,p_terms_hash,p_evidence,p_version,side)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,hash);
  if prior is not null then return prior; end if;
  select * into strict offer from private.agreement_versions where id=p_id for update;
  if p_terms_hash is distinct from encode(offer.terms_hash,'hex') then raise exception using errcode='PT409',message='TERMS_MISMATCH'; end if;
  if t.version is distinct from p_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if offer.status<>'offered' or offer.expires_at<=clock_timestamp() or offer.renews_agreement_id is distinct from t.current_agreement_version_id then
    raise exception using errcode='PT409',message='OFFER_UNAVAILABLE';
  end if;
  select * into current_terms from private.agreement_versions where id=t.current_agreement_version_id;
  a:=private.renewal_allocation(t,current_terms);
  if p_operation='decline_agreement' then
    update private.agreement_versions set status='declined' where id=offer.id returning * into offer;
  else
    if method='recorded_external' and not private.ready_tenancy_evidence(p_evidence,t.id,actor,'renewal_evidence') then
      raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
    end if;
    insert into private.agreement_acceptances(agreement_version_id,tenancy_id,side,actor_account_id,method,evidence_asset_id,terms_hash)
      values(offer.id,t.id,side,actor,method,p_evidence,offer.terms_hash);
    if (select count(*) from private.agreement_acceptances where agreement_version_id=offer.id)=2 then
      perform private.expire_locked_tenancy_holds(t.room_id);
      insert into private.allocation_adjustments(tenancy_id,allocation_id,kind,previous_end_on,new_end_on,actor_account_id)
        values(t.id,a.id,'renewal',a.end_on,offer.term_end_on,actor);
      update private.room_allocations set end_on=offer.term_end_on where id=a.id;
      update private.agreement_versions set status='accepted',accepted_at=clock_timestamp() where id=offer.id returning * into offer;
      update private.tenancies set current_agreement_version_id=offer.id where id=t.id;
    end if;
  end if;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  perform private.notify_tenancy(t,actor);
  return private.tenancy_receipt(actor,p_operation,p_key,hash,t.id,t.status,t.version,t.property_id,t.room_id,'tenancy',
    jsonb_build_object('agreement_id',offer.id,'agreement_status',offer.status));
exception when exclusion_violation then raise exception using errcode='PT409',message='ALLOCATION_OVERLAP';
          when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;
alter function private.agreement_decision(text,uuid,text,uuid,bigint,uuid) rename to initial_agreement_decision;
create function private.agreement_decision(p_operation text,p_agreement_id uuid,p_terms_hash text,p_evidence uuid,p_version bigint,p_key uuid)
returns jsonb language plpgsql set search_path='' as $$
begin
  if exists(select 1 from private.agreement_versions where id=p_agreement_id and kind='renewal') then
    return private.decide_renewal(p_operation,p_agreement_id,p_terms_hash,p_evidence,p_version,p_key);
  end if;
  return private.initial_agreement_decision(p_operation,p_agreement_id,p_terms_hash,p_evidence,p_version,p_key);
end $$;
create function api.expire_renewal(p_agreement_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
declare t private.tenancies; target uuid;
begin
  select l.* into t from private.tenancies l join private.agreement_versions a on a.tenancy_id=l.id where a.id=p_agreement_id and a.kind='renewal';
  if not found then return false; end if;
  perform private.publication_lock(t.property_id,t.room_id);
  update private.agreement_versions set status='expired' where id=p_agreement_id and status='offered' and expires_at<=clock_timestamp();
  if not found then return false; end if;
  update private.tenancies set version=version+1 where id=t.id returning * into t;
  select coalesce(t.tenant_account_id,m.account_id) into target from private.properties p join private.property_memberships m
    on m.id=p.owner_membership_id where p.id=t.property_id;
  perform private.tenancy_audit(null,'expire_renewal',target,t.version,p_agreement_id,t.property_id,t.room_id,'tenancy',t.id);
  perform private.notify_tenancy(t,null);
  return true;
end $$;
create or replace function private.guard_tenancy_transition() returns trigger
language plpgsql security definer set search_path='' as $$
declare handover uuid;
begin
  if new.tenant_account_id is distinct from old.tenant_account_id and (
    old.tenant_account_id is not null or new.tenant_account_id is null
    or not exists(select 1 from private.tenancy_invitations where tenancy_id=new.id and accepted_by=new.tenant_account_id and accepted_at is not null)
  ) then raise exception using errcode='23514',message='TENANT_LINK_IMMUTABLE'; end if;

  if new.current_agreement_version_id is distinct from old.current_agreement_version_id and (
    not (
      (old.current_agreement_version_id is null and old.status='pending_terms' and new.status='pending_handover')
      or (old.status='active' and new.status='active' and exists(
        select 1 from private.agreement_versions a where a.tenancy_id=new.id and a.id=new.current_agreement_version_id
          and a.kind='renewal' and a.renews_agreement_id=old.current_agreement_version_id
      ))
    )
    or not exists(select 1 from private.agreement_versions a join private.room_allocations r on (r.tenancy_id,r.id)=(a.tenancy_id,a.allocation_id)
      where a.tenancy_id=new.id and a.id=new.current_agreement_version_id and a.status='accepted' and r.state='confirmed')
  ) then raise exception using errcode='23514',message='AGREEMENT_POINTER_INVALID'; end if;

  if new.status='active' and old.status='ending' and not exists(select 1 from private.checkout_schedules where tenancy_id=new.id and status='withdrawn') then
    raise exception using errcode='23514',message='CHECKOUT_WITHDRAWAL_REQUIRED';
  end if;
  if new.status='active' and old.status not in ('active','ending') then
    select id into handover from private.handover_events where tenancy_id=new.id and state='confirmed'
      and agreement_version_id=new.current_agreement_version_id;
    if old.status<>'pending_handover' or handover is null or not exists(
      select 1 from private.handover_confirmations c
      join private.accounts a on a.id=c.actor_account_id and a.status='active'
      join private.property_memberships m on m.account_id=a.id and m.property_id=new.property_id and m.status='active' and m.can_manage_rooms
      where c.handover_id=handover and c.side='host' and c.method=case when new.tenant_account_id is null then 'recorded_external' else 'online' end
    ) or (new.tenant_account_id is not null and not exists(
      select 1 from private.handover_confirmations c join private.accounts a on a.id=c.actor_account_id and a.status='active'
      where c.handover_id=handover and c.side='tenant' and c.method='online' and a.id=new.tenant_account_id
    )) then raise exception using errcode='PT409',message='HANDOVER_PARTY_CHANGED'; end if;
    if (select count(*) from private.tenancy_initial_readings where tenancy_id=new.id and handover_id=handover)<>2 then
      raise exception using errcode='PT409',message='INITIAL_READINGS_REQUIRED';
    end if;
  end if;
  return new;
end $$;
grant execute on function api.offer_renewal(uuid,date,bigint,bigint,uuid) to authenticated;
grant execute on function api.expire_renewal(uuid) to service_role;
reset role;
revoke create on schema private,api from rentora_tenancy;
revoke rentora_tenancy from current_user;
notify pgrst,'reload schema';
commit;
