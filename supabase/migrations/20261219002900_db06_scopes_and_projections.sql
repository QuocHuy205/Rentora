begin;
grant rentora_tenancy,rentora_publication,rentora_property_command,rentora_communication to current_user with set true,inherit false;
grant create on schema private,api to rentora_tenancy,rentora_publication,rentora_communication;
grant create on schema private to rentora_property_command;
set local role rentora_tenancy;
create function private.tenancy_projection(t private.tenancies) returns jsonb language sql stable set search_path='' as $$
  select jsonb_build_object('id',t.id,'property_id',t.property_id,'room_id',t.room_id,'status',t.status,'version',t.version,
    'source_request_id',t.source_request_id,'linked',t.tenant_account_id is not null,'current_agreement_version_id',t.current_agreement_version_id,
    'created_at',t.created_at,'activated_at',t.activated_at,'cancel_reason',t.cancel_reason,
    'hold',(select jsonb_build_object('id',a.id,'start_on',a.start_on,'end_on',a.end_on,
      'state',case when a.state='held' and a.hold_expires_at<=statement_timestamp() then 'expired' else a.state end,
      'hold_expires_at',a.hold_expires_at,'confirmed_at',a.confirmed_at) from private.room_allocations a
      where a.tenancy_id=t.id order by a.created_at desc,a.id desc limit 1),
    'move_in',(select jsonb_build_object('id',h.id,'version',h.version_no,'state',h.state,'effective_at',h.effective_at,
      'checklist_complete',h.checklist_complete,'electricity',h.electricity,'water',h.water,
      'confirmations',coalesce((select jsonb_agg(jsonb_build_object('side',c.side,'method',c.method,'confirmed_at',c.confirmed_at,
        'evidence_asset_id',c.evidence_asset_id) order by c.side) from private.handover_confirmations c where c.handover_id=h.id),'[]'))
      from private.handover_events h where h.tenancy_id=t.id order by h.version_no desc limit 1))
$$;
create function api.get_tenancy(p_tenancy_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  if not found or private.tenancy_side(t.property_id,t.tenant_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return private.tenancy_projection(t)||jsonb_build_object('external_contact_id',
    case when private.tenancy_side(t.property_id,t.tenant_account_id)='host' then t.external_contact_id end);
end $$;
create function api.list_tenancies(p_property_id uuid default null,p_after uuid default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare actor uuid:=private.tenancy_actor(); items jsonb;
begin
  if p_property_id is not null and not private.is_property_member(p_property_id,'rooms') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(projection order by id),'[]') into items from (
    select t.id,private.tenancy_projection(t) projection from private.tenancies t
    where ((p_property_id is null and t.tenant_account_id=actor) or t.property_id=p_property_id)
      and (p_after is null or t.id>p_after) order by t.id limit p_limit
  ) scoped;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'id' end);
end $$;
create function api.list_tenancy_agreements(p_tenancy_id uuid,p_before_version integer default null,p_limit integer default 30) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare t private.tenancies; items jsonb;
begin
  select * into t from private.tenancies where id=p_tenancy_id;
  if not found or private.tenancy_side(t.property_id,t.tenant_account_id) is null then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 100 or p_before_version<1 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(to_jsonb(x) order by x.version_no desc),'[]') into items from (
    select a.id,a.version_no,a.kind,case when a.status='offered' and a.expires_at<=statement_timestamp() then 'expired' else a.status end as status,
      a.term_start_on,a.term_end_on,a.rent_vnd,a.deposit_vnd,a.billing_day,a.fee_terms,a.terms_note,encode(a.terms_hash,'hex') as terms_hash,
      a.offered_at,a.expires_at,a.accepted_at,
      coalesce((select jsonb_agg(jsonb_build_object('side',c.side,'method',c.method,'accepted_at',c.accepted_at,
         'evidence_asset_id',c.evidence_asset_id) order by c.side) from private.agreement_acceptances c where c.agreement_version_id=a.id),'[]') as acceptances
    from private.agreement_versions a where a.tenancy_id=t.id and (p_before_version is null or a.version_no<p_before_version)
    order by a.version_no desc limit p_limit
  ) x;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->'version_no' end);
end $$;

create function private.authorize_tenancy_evidence_read(p_asset uuid) returns boolean
language plpgsql security definer set search_path='' as $$
declare asset private.media_assets; t private.tenancies; actor uuid:=private.current_account_id();
begin
  select * into asset from private.media_assets where id=p_asset and state='ready' and tenancy_id is not null;
  if not found or actor is null then return false; end if;
  select * into t from private.tenancies where id=asset.tenancy_id;
  if private.tenancy_side(t.property_id,t.tenant_account_id) is null then return false; end if;
  if not (exists(select 1 from private.agreement_acceptances where tenancy_id=t.id and evidence_asset_id=p_asset)
    or exists(select 1 from private.handover_confirmations where tenancy_id=t.id and evidence_asset_id=p_asset)) then return false; end if;
  perform private.tenancy_audit(actor,'read_tenancy_evidence',actor,t.version,gen_random_uuid(),t.property_id,t.room_id,'media',asset.id);
  return true;
end $$;
grant execute on function private.authorize_tenancy_evidence_read(uuid) to rentora_publication;
create function private.tenancy_delivery_scope(p_id uuid,p_recipient uuid) returns boolean language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.tenancies t where t.id=p_id and (t.tenant_account_id=p_recipient
    or exists(select 1 from private.property_memberships m where m.property_id=t.property_id
      and m.account_id=p_recipient and m.status='active' and m.can_manage_rooms)))
$$;
grant execute on function private.tenancy_delivery_scope(uuid,uuid) to rentora_communication;
create function private.tenancy_archive_clear(p_property uuid,p_room uuid) returns boolean language sql security definer set search_path='' as $$
  select not exists(select 1 from private.tenancies t where t.property_id=p_property and (p_room is null or t.room_id=p_room)
    and (t.status in ('active','ending','pending_handover')
      or exists(select 1 from private.room_allocations a where a.tenancy_id=t.id
        and (a.state='confirmed' or (a.state='held' and a.hold_expires_at>clock_timestamp())))))
$$;
grant execute on function private.tenancy_archive_clear(uuid,uuid) to rentora_property_command;
grant execute on function api.get_tenancy(uuid),api.list_tenancies(uuid,uuid,integer),api.list_tenancy_agreements(uuid,integer,integer) to authenticated;
reset role;

set local role rentora_publication;
alter function api.authorize_media_read(uuid) set schema private;
alter function private.authorize_media_read(uuid) rename to authorize_publication_media_read;
revoke all on function private.authorize_publication_media_read(uuid) from public,anon,authenticated;
create function api.authorize_media_read(p_asset_id uuid) returns boolean language plpgsql security definer set search_path='' as $$
begin
  if exists(select 1 from private.media_assets where id=p_asset_id and tenancy_id is not null) then
    return private.authorize_tenancy_evidence_read(p_asset_id);
  end if;
  return private.authorize_publication_media_read(p_asset_id);
end $$;
grant execute on function api.authorize_media_read(uuid) to anon,authenticated;
reset role;

set local role rentora_communication;
alter function private.delivery_scope(private.notifications) rename to communication_delivery_scope;
create function private.delivery_scope(n private.notifications) returns boolean language sql stable set search_path='' as $$
  select case when n.kind='tenancy_changed' then private.tenancy_delivery_scope(n.resource_id,n.account_id)
    else private.communication_delivery_scope(n) end
$$;
create or replace view api.my_notifications with(security_barrier=true) as
  select id,event_id,kind,case kind when 'message_sent' then 'conversation'
    when 'viewing_changed' then 'viewing' when 'rental_request_changed' then 'rental_request' when 'tenancy_changed' then 'tenancy' end as resource_kind,
    resource_id,version,created_at,read_at
  from private.notifications where account_id=private.current_account_id();
reset role;

set local role rentora_property_command;
create or replace function private.assert_property_archive_ready(p_property_id uuid,p_room_id uuid) returns void
language plpgsql set search_path='' as $$
begin
  if to_regclass('private.invoices') is not null or to_regclass('private.deposit_entries') is not null
     or to_regclass('private.settlements') is not null then
    raise exception using errcode='PT409',message='ARCHIVE_GUARD_UPGRADE_REQUIRED';
  end if;
  if not private.tenancy_archive_clear(p_property_id,p_room_id) then
    raise exception using errcode='PT409',message='ROOM_ALLOCATION_ACTIVE';
  end if;
end $$;
reset role;
revoke create on schema private,api from rentora_tenancy,rentora_publication,rentora_communication;
revoke create on schema private from rentora_property_command;
revoke rentora_tenancy,rentora_publication,rentora_property_command,rentora_communication from current_user;
notify pgrst,'reload schema';
commit;
