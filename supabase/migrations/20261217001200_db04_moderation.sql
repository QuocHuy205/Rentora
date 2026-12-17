begin;
grant rentora_publication to current_user with set true,inherit false;
grant create on schema private,api to rentora_publication;
grant usage on schema api to service_role;
set local role rentora_publication;

create function private.can_moderate(p_property uuid,p_conflict_actor uuid) returns boolean language sql stable set search_path='' as $$
  select private.current_account_id() is not null
    and private.current_account_id() is distinct from p_conflict_actor
    and not private.is_property_member(p_property,'summary')
    and exists(select 1 from private.system_role_assignments s where s.account_id=private.current_account_id() and s.role='moderator' and s.revoked_at is null)
    and exists(select 1 from private.moderation_scopes s where s.account_id=private.current_account_id() and s.property_id=p_property and s.revoked_at is null)
$$;

create function private.require_moderator(p_property uuid,p_conflict_actor uuid) returns uuid language plpgsql stable set search_path='' as $$
begin
  if not private.can_moderate(p_property,p_conflict_actor) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if not private.property_aal2() then raise exception using errcode='PT403',message='STEP_UP_REQUIRED'; end if;
  return private.current_account_id();
end $$;

create function api.submit_report(p_listing_id uuid,p_reason_code text,p_note text,p_evidence_asset_id uuid,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.publication_actor(); listing private.listings; report private.reports; prior jsonb; hash bytea; already_open boolean;
begin
  select * into listing from private.listings where id=p_listing_id;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(listing.property_id,listing.room_id);
  actor:=private.publication_actor();
  if not private.listing_is_public(p_listing_id) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if coalesce(p_reason_code,'') not in ('price','content','availability','fraud','other') or length(p_note)>1000 then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  hash:=extensions.digest(jsonb_build_array(p_listing_id,p_reason_code,p_note,p_evidence_asset_id)::text,'sha256');
  prior:=private.publication_replay(actor,'submit_report',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  select * into report from private.reports where reporter_id=actor and listing_id=p_listing_id and reason_code=p_reason_code and status in ('submitted','in_review');
  already_open:=found;
  if not already_open then
    if p_evidence_asset_id is not null and not exists(select 1 from private.media_assets m where m.id=p_evidence_asset_id
        and m.uploader_account_id=actor and m.listing_id=p_listing_id and m.purpose='report_evidence' and m.state='ready') then
      raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
    end if;
    insert into private.reports(property_id,listing_id,reporter_id,reason_code,note,evidence_asset_id)
      values(listing.property_id,p_listing_id,actor,p_reason_code,p_note,p_evidence_asset_id) returning * into report;
  end if;
  return private.publication_record(actor,'submit_report',p_idempotency_key,hash,report.id,report.status,report.version,listing.property_id,'report',listing.room_id,not already_open);
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;

create function api.submit_verification(p_property_id uuid,p_listing_id uuid,p_evidence_asset_id uuid,p_note text,p_idempotency_key uuid)
returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid; listing private.listings; property private.properties; verification private.verification_cases;
        scope_name text:=case when p_listing_id is null then 'host' else 'listing' end; owner_account uuid;
        prior jsonb; hash bytea; already_open boolean;
begin
  if not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_listing_id is not null then
    select * into listing from private.listings where id=p_listing_id and property_id=p_property_id;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  end if;
  perform private.publication_lock(p_property_id,listing.room_id);
  actor:=private.publication_actor();
  if not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if length(p_note)>1000 or p_evidence_asset_id is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  hash:=extensions.digest(jsonb_build_array(p_property_id,p_listing_id,p_evidence_asset_id,p_note)::text,'sha256');
  prior:=private.publication_replay(actor,'submit_verification',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  select * into property from private.properties where id=p_property_id;
  select * into listing from private.listings where id=p_listing_id;
  select account_id into owner_account from private.property_memberships where id=property.owner_membership_id;
  if property.status='archived' or listing.status in ('archived','removed') then raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  if not exists(select 1 from private.media_assets m where m.id=p_evidence_asset_id and m.uploader_account_id=actor
      and m.property_id=p_property_id and m.listing_id is not distinct from p_listing_id and m.purpose='verification_evidence' and m.state='ready') then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  end if;
  -- Freeze the owner and listing content revision with the evidence. An obsolete
  -- pending submission cannot block the current owner or a new content revision.
  update private.verification_cases set state='expired',version=version+1 where property_id=p_property_id and scope=scope_name
    and listing_id is not distinct from p_listing_id and state='pending'
    and (owner_membership_id<>property.owner_membership_id or listing_content_revision is distinct from listing.content_revision);
  select * into verification from private.verification_cases where property_id=p_property_id and scope=scope_name
    and listing_id is not distinct from p_listing_id and (state='pending' or (state='verified' and expires_at>statement_timestamp()
      and owner_membership_id=property.owner_membership_id and listing_content_revision is not distinct from listing.content_revision));
  already_open:=found;
  if not already_open then
    insert into private.verification_cases(property_id,listing_id,listing_content_revision,subject_account_id,owner_membership_id,
      submitted_by,evidence_asset_id,note,scope) values(p_property_id,p_listing_id,listing.content_revision,owner_account,
      property.owner_membership_id,actor,p_evidence_asset_id,p_note,scope_name) returning * into verification;
  end if;
  return private.publication_record(actor,'submit_verification',p_idempotency_key,hash,verification.id,verification.state,verification.version,p_property_id,'verification',listing.room_id,not already_open);
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;

create function api.moderation_queue(p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  if not exists(select 1 from private.system_role_assignments where account_id=private.current_account_id() and role='moderator' and revoked_at is null) then
    raise exception using errcode='PT403',message='FORBIDDEN';
  end if;
  if not private.property_aal2() then raise exception using errcode='PT403',message='STEP_UP_REQUIRED'; end if;
  if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select id,kind,property_id,status,version from (
      select l.id,'listing'::text as kind,l.property_id,l.status,l.version from private.listings l
        where l.status='in_review' and private.can_moderate(l.property_id,l.created_by)
      union all select r.id,'report',r.property_id,r.status,r.version from private.reports r
        where r.status in ('submitted','in_review') and private.can_moderate(r.property_id,r.reporter_id)
          and (r.assigned_to is null or r.assigned_to=private.current_account_id())
      union all select v.id,'verification',v.property_id,v.state,v.version from private.verification_cases v
        where v.state='pending' and private.can_moderate(v.property_id,v.submitted_by) and v.subject_account_id<>private.current_account_id()
    ) q where p_after is null or id>p_after order by id limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;

create function api.get_moderation_case(p_kind text,p_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare listing private.listings; report private.reports; verification private.verification_cases;
begin
  if p_kind='listing' then
    select * into listing from private.listings where id=p_id;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    perform private.require_moderator(listing.property_id,listing.created_by);
    return private.listing_payload(p_id)||jsonb_build_object('status',listing.status,'version',listing.version);
  elsif p_kind='report' then
    select * into report from private.reports where id=p_id;
    if not found or (report.assigned_to is not null and report.assigned_to<>private.current_account_id()) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    perform private.require_moderator(report.property_id,report.reporter_id);
    return jsonb_build_object('id',p_id,'listing_id',report.listing_id,'status',report.status,'version',report.version,
      'reason_code',report.reason_code,'note',report.note,'evidence_asset_id',report.evidence_asset_id);
  elsif p_kind='verification' then
    select * into verification from private.verification_cases where id=p_id;
    if not found or verification.subject_account_id=private.current_account_id() then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
    perform private.require_moderator(verification.property_id,verification.submitted_by);
    return jsonb_build_object('id',p_id,'listing_id',verification.listing_id,'scope',verification.scope,'status',verification.state,'version',verification.version,
      'note',verification.note,'evidence_asset_id',verification.evidence_asset_id);
  end if;
  raise exception using errcode='PT422',message='INVALID_INPUT';
end $$;

create function api.list_my_reports(p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.publication_actor(); items jsonb;
begin
  if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from
    (select id,listing_id,status,reason_code,created_at from private.reports where reporter_id=actor and (p_after is null or id>p_after) order by id limit p_limit) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;

create function api.list_property_verifications(p_property_id uuid,p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  if not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.id),'[]') into items from (
    select v.id,v.listing_id,v.scope,v.version,v.expires_at,
      case when v.state in ('pending','verified') and (v.owner_membership_id<>p.owner_membership_id
        or v.listing_content_revision is distinct from l.content_revision or (v.state='verified' and v.expires_at<=statement_timestamp()))
      then 'expired' else v.state end as status
    from private.verification_cases v join private.properties p on p.id=v.property_id left join private.listings l on l.id=v.listing_id
    where v.property_id=p_property_id and (p_after is null or v.id>p_after) order by v.id limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;

create function api.moderate_resource(p_kind text,p_id uuid,p_action text,p_reason_code text,p_internal_note text,p_expires_at timestamptz,
  p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare listing private.listings; report private.reports; verification private.verification_cases; property private.properties;
        property_id uuid; room_id uuid; actor uuid; prior jsonb; hash bytea; result_status text; result_version bigint;
begin
  if p_kind='listing' then
    select * into listing from private.listings where id=p_id;
    property_id:=listing.property_id;room_id:=listing.room_id;
  elsif p_kind='report' then
    select * into report from private.reports where id=p_id;
    select * into listing from private.listings where id=report.listing_id;
    property_id:=report.property_id;room_id:=listing.room_id;
  elsif p_kind='verification' then
    select * into verification from private.verification_cases where id=p_id;
    select * into listing from private.listings where id=verification.listing_id;
    property_id:=verification.property_id;room_id:=listing.room_id;
  else raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  actor:=private.require_moderator(property_id,case p_kind when 'listing' then listing.created_by when 'report' then report.reporter_id else verification.submitted_by end);
  perform private.publication_lock(property_id,room_id);
  actor:=private.require_moderator(property_id,case p_kind when 'listing' then listing.created_by when 'report' then report.reporter_id else verification.submitted_by end);
  if p_kind='listing' then select * into listing from private.listings where id=p_id for update;
  elsif p_kind='report' then
    select * into report from private.reports where id=p_id for update;
    if report.assigned_to is not null and report.assigned_to<>actor then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  else
    select * into verification from private.verification_cases where id=p_id for update;
    if verification.subject_account_id=actor then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  end if;
  if p_reason_code is null or p_reason_code !~ '^[a-z][a-z0-9_]{0,39}$' or length(p_internal_note)>1000 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  hash:=extensions.digest(jsonb_build_array(p_kind,p_id,p_action,p_reason_code,p_internal_note,p_expires_at,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,'moderate_resource',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if (case p_kind when 'listing' then listing.version when 'report' then report.version else verification.version end) is distinct from p_expected_version then
    raise exception using errcode='PT409',message='VERSION_CONFLICT';
  end if;
  if p_kind='listing' then
    if p_action='publish' and listing.status='in_review' then
      perform private.assert_listing_publishable(listing);
      if p_expires_at is null or not isfinite(p_expires_at) or p_expires_at<=statement_timestamp() then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
      result_status:='published';
    elsif p_action='reject' and listing.status='in_review' then result_status:='rejected';
    elsif p_action='remove' and listing.status not in ('removed','archived') then result_status:='removed';
    elsif p_action='reopen_review' and listing.status='removed' then
      perform private.assert_listing_publishable(listing);result_status:='in_review';
    else raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    update private.listings l set status=result_status,version=l.version+1,updated_at=statement_timestamp(),
      published_at=case when result_status='published' then statement_timestamp() else l.published_at end,
      expires_at=case when result_status='published' then p_expires_at else l.expires_at end where id=p_id returning version into result_version;
    insert into private.moderation_decisions(actor_account_id,listing_id,action,reason_code,internal_note) values(actor,p_id,p_action,p_reason_code,p_internal_note);
  elsif p_kind='report' then
    if p_action='claim' and report.status='submitted' then result_status:='in_review';
    elsif p_action in ('resolve','dismiss','resolve_remove') and report.status in ('submitted','in_review') then
      result_status:=case when p_action='dismiss' then 'dismissed' else 'resolved' end;
      if p_action='resolve_remove' then
        if not private.can_moderate(report.property_id,listing.created_by) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
        update private.listings set status='removed',version=version+1,updated_at=statement_timestamp()
          where id=report.listing_id and status not in ('removed','archived');
      end if;
    else raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    update private.reports set status=result_status,assigned_to=actor,closed_at=case when result_status in ('resolved','dismissed') then statement_timestamp() end,
      version=version+1 where id=p_id returning version into result_version;
    insert into private.moderation_decisions(actor_account_id,report_id,action,reason_code,internal_note) values(actor,p_id,p_action,p_reason_code,p_internal_note);
  else
    if p_action='verify' and verification.state='pending' then
      select * into property from private.properties where id=verification.property_id;
      select * into listing from private.listings where id=verification.listing_id;
      if p_expires_at is null or not isfinite(p_expires_at) or p_expires_at<=statement_timestamp() then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
      if property.status<>'active' or property.owner_membership_id<>verification.owner_membership_id
        or verification.listing_content_revision is distinct from listing.content_revision
        or not exists(select 1 from private.media_assets where id=verification.evidence_asset_id and state='ready') then
        raise exception using errcode='PT409',message='INVALID_TRANSITION';
      end if;
      result_status:='verified';
    elsif p_action='reject' and verification.state='pending' then result_status:='rejected';
    elsif p_action='revoke' and verification.state='verified' then result_status:='revoked';
    else raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
    update private.verification_cases set state=result_status,decided_by=actor,decided_at=statement_timestamp(),
      expires_at=case when result_status='verified' then p_expires_at else expires_at end,version=version+1 where id=p_id returning version into result_version;
    insert into private.moderation_decisions(actor_account_id,verification_case_id,action,reason_code,internal_note) values(actor,p_id,p_action,p_reason_code,p_internal_note);
  end if;
  return private.publication_record(actor,'moderate_resource',p_idempotency_key,hash,p_id,result_status,result_version,property_id,p_kind,room_id);
exception when unique_violation then raise exception using errcode='PT409',message='DUPLICATE_RESOURCE';
end $$;

create function api.expire_listing(p_listing_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare listing private.listings;
begin
  select * into listing from private.listings where id=p_listing_id;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(listing.property_id,listing.room_id);
  update private.listings set status='expired',version=version+1,updated_at=statement_timestamp()
    where id=p_listing_id and status='published' and expires_at<=statement_timestamp() returning * into listing;
  if found then
    -- Existing audit model distinguishes user and service events via actor NULL.
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values(null,'expire_listing',listing.created_by,listing.version,gen_random_uuid(),listing.property_id,'listing',listing.id,listing.room_id);
  else select * into listing from private.listings where id=p_listing_id; end if;
  return jsonb_build_object('resource_id',listing.id,'status',listing.status,'version',listing.version);
end $$;

grant execute on function api.submit_report(uuid,text,text,uuid,uuid),api.submit_verification(uuid,uuid,uuid,text,uuid),
  api.moderation_queue(uuid,integer),api.get_moderation_case(text,uuid),api.list_my_reports(uuid,integer),
  api.list_property_verifications(uuid,uuid,integer),api.moderate_resource(text,uuid,text,text,text,timestamptz,bigint,uuid) to authenticated;
grant execute on function api.expire_listing(uuid) to service_role;
reset role;
alter table private.audit_events alter column actor_account_id drop not null;
revoke create on schema private,api from rentora_publication;
revoke rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
