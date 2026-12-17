begin;
create table private.market_cursor_key (
  singleton boolean primary key default true check(singleton),
  signing_key bytea not null
);
insert into private.market_cursor_key(signing_key) values(extensions.gen_random_bytes(32));
alter table private.market_cursor_key enable row level security;
revoke all on private.market_cursor_key from public,anon,authenticated;
grant select on private.market_cursor_key to rentora_publication;
create policy cursor_service on private.market_cursor_key for select to rentora_publication using(true);
grant execute on function extensions.hmac(bytea,bytea,text) to rentora_publication;
grant rentora_publication to current_user with set true,inherit false;
grant create on schema private,api to rentora_publication;
set local role rentora_publication;
alter default privileges revoke execute on functions from public,anon,authenticated;

create function private.publication_actor() returns uuid language plpgsql stable set search_path='' as $$
declare actor uuid:=private.current_account_id();
begin
  if actor is null then raise exception using errcode='PT403',message='FORBIDDEN'; end if;
  return actor;
end $$;

create function private.publication_lock(p_property uuid,p_room uuid) returns void language plpgsql set search_path='' as $$
begin
  perform id from private.properties where id=p_property for update;
  if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform id from private.property_memberships where property_id=p_property and status='active' order by id for update;
  if p_room is not null then
    perform id from private.rooms where property_id=p_property and id=p_room for update;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  end if;
end $$;

create function private.publication_replay(p_actor uuid,p_operation text,p_key uuid,p_hash bytea)
returns jsonb language plpgsql set search_path='' as $$
declare prior private.operation_keys;
begin
  if p_key is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  perform pg_advisory_xact_lock(hashtextextended(p_actor::text||':'||p_operation||':'||p_key::text,0));
  select * into prior from private.operation_keys where actor_account_id=p_actor and operation=p_operation and key=p_key;
  if not found then return null; end if;
  if prior.payload_hash<>p_hash then raise exception using errcode='PT409',message='IDEMPOTENCY_MISMATCH'; end if;
  return prior.result||jsonb_build_object('replayed',true);
end $$;

create function private.publication_record(p_actor uuid,p_operation text,p_key uuid,p_hash bytea,p_resource uuid,p_status text,
  p_version bigint,p_property uuid,p_kind text,p_room uuid,p_audit boolean default true)
returns jsonb language plpgsql set search_path='' as $$
declare result jsonb;
begin
  result:=jsonb_build_object('resource_id',p_resource,'status',p_status,'version',p_version,'committed_at',statement_timestamp(),'replayed',false);
  insert into private.operation_keys(actor_account_id,operation,key,payload_hash,result) values(p_actor,p_operation,p_key,p_hash,result);
  if p_audit then
    insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id)
    values(p_actor,p_operation,p_actor,p_version,p_key,p_property,case when p_property is not null then p_kind end,
      case when p_property is not null then p_resource end,p_room);
  end if;
  return result;
end $$;

create function private.listing_is_public(p_listing uuid) returns boolean language sql stable security definer set search_path='' as $$
  select exists(select 1 from private.listings l join private.properties p on p.id=l.property_id
    join private.rooms r on (r.property_id,r.id)=(l.property_id,l.room_id)
    where l.id=p_listing and l.status='published' and l.expires_at>statement_timestamp()
      and p.status='active' and r.status='active')
$$;

create function private.listing_payload(p_listing uuid) returns jsonb language sql stable set search_path='' as $$
  select jsonb_build_object(
    'id',l.id,'title',l.title,'description',l.description,'area_code',p.area_code,'room_type',r.room_type,
    'area_m2',r.area_m2,'capacity',r.capacity,'rent_vnd',l.rent_vnd,'deposit_vnd',l.deposit_vnd,
    'available_from_on',l.available_from_on,'published_at',l.published_at,'expires_at',l.expires_at,
    'monthly_known_fixed_vnd',l.rent_vnd+coalesce((select sum(f.amount_vnd) from private.listing_fees f
       where f.listing_id=l.id and f.cadence='monthly' and f.pricing_mode='fixed'),0),
    'has_unestimated_monthly_fees',exists(select 1 from private.listing_fees f where f.listing_id=l.id and f.cadence='monthly' and f.pricing_mode<>'fixed'),
    'fees',coalesce((select jsonb_agg(jsonb_build_object('kind',f.kind,'label',f.label,'cadence',f.cadence,
       'pricing_mode',f.pricing_mode,'amount_vnd',f.amount_vnd,'unit_label',f.unit_label) order by f.position)
       from private.listing_fees f where f.listing_id=l.id),'[]'),
    'amenity_codes',coalesce((select jsonb_agg(a.amenity_code order by a.amenity_code) from private.listing_amenities a where a.listing_id=l.id),'[]'),
    'photo_asset_ids',coalesce((select jsonb_agg(ph.asset_id order by ph.position) from private.listing_photos ph
       join private.media_assets m on m.id=ph.asset_id and m.state='ready' where ph.listing_id=l.id),'[]'),
    'host_verified',exists(select 1 from private.verification_cases v where v.property_id=l.property_id and v.scope='host'
       and v.state='verified' and v.expires_at>statement_timestamp() and v.owner_membership_id=p.owner_membership_id),
    'listing_verified',exists(select 1 from private.verification_cases v where v.listing_id=l.id and v.scope='listing'
       and v.state='verified' and v.expires_at>statement_timestamp() and v.owner_membership_id=p.owner_membership_id
       and v.listing_content_revision=l.content_revision)
  ) from private.listings l join private.properties p on p.id=l.property_id
    join private.rooms r on (r.property_id,r.id)=(l.property_id,l.room_id) where l.id=p_listing
$$;

create function private.public_listing_payload(p_listing uuid) returns jsonb language sql stable security definer set search_path='' as $$
  select case when private.listing_is_public(p_listing) then private.listing_payload(p_listing) end
$$;

create function api.search_listings(
  p_area_codes text[] default null,p_rent_min bigint default null,p_rent_max bigint default null,
  p_room_type text default null,p_amenity_codes text[] default null,p_desired_start_on date default null,
  p_sort text default 'newest',p_cursor text default null,p_limit integer default 20,p_min_area_m2 numeric default null
) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare items jsonb; next_cursor text; filter_hash text; secret bytea; marker jsonb; signature text;
        cursor_sort numeric; cursor_id uuid; last_sort numeric; last_id uuid; row_count integer;
begin
  if p_limit is null or p_limit not between 1 and 50 or coalesce(p_sort,'') not in ('newest','lowest_rent','largest')
    or p_rent_min<0 or p_rent_max<0 or p_rent_min>p_rent_max or p_min_area_m2<0
    or p_room_type not in ('room','studio','apartment') or cardinality(p_area_codes)>50 or cardinality(p_amenity_codes)>50 then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  filter_hash:=encode(extensions.digest(jsonb_build_array(p_area_codes,p_rent_min,p_rent_max,p_room_type,p_amenity_codes,p_desired_start_on,p_sort,p_min_area_m2)::text,'sha256'),'hex');
  select signing_key into secret from private.market_cursor_key;
  if p_cursor is not null then
    begin
      if length(p_cursor)>1500 or p_cursor !~ '^[A-Za-z0-9+/=]+\.[0-9a-f]{64}$' then raise invalid_parameter_value; end if;
      marker:=convert_from(decode(split_part(p_cursor,'.',1),'base64'),'UTF8')::jsonb;
      signature:=encode(extensions.hmac(convert_to(marker::text,'UTF8'),secret,'sha256'),'hex');
      if signature<>split_part(p_cursor,'.',2) or marker->>'filter' is distinct from filter_hash
        or coalesce((marker->>'until')::timestamptz,'-infinity')<=statement_timestamp() then raise invalid_parameter_value; end if;
      cursor_sort:=(marker->>'sort')::numeric;
      cursor_id:=(marker->>'id')::uuid;
      if cursor_sort is null or cursor_id is null then raise invalid_parameter_value; end if;
    exception when data_exception then raise exception using errcode='PT422',message='INVALID_CURSOR';
    end;
  end if;
  with candidates as (
    select l.id,case p_sort when 'lowest_rent' then l.rent_vnd::numeric when 'largest' then -r.area_m2
      else -extract(epoch from l.published_at) end as sort_key
    from private.listings l join private.properties p on p.id=l.property_id
      join private.rooms r on (r.property_id,r.id)=(l.property_id,l.room_id)
    where l.status='published' and l.expires_at>statement_timestamp() and p.status='active' and r.status='active'
      and (coalesce(cardinality(p_area_codes),0)=0 or p.area_code=any(p_area_codes))
      and (p_rent_min is null or l.rent_vnd>=p_rent_min) and (p_rent_max is null or l.rent_vnd<=p_rent_max)
      and (p_room_type is null or r.room_type=p_room_type) and (p_min_area_m2 is null or r.area_m2>=p_min_area_m2)
      and (p_desired_start_on is null or l.available_from_on<=p_desired_start_on)
      and not exists(select 1 from unnest(p_amenity_codes) f where not exists(
        select 1 from private.listing_amenities a where a.listing_id=l.id and a.amenity_code=f))
  ), page as (
    select id,sort_key,row_number() over(order by sort_key,id) as number from candidates
    where cursor_id is null or (sort_key,id)>(cursor_sort,cursor_id) order by sort_key,id limit p_limit+1
  )
  select coalesce(jsonb_agg(private.listing_payload(id) order by sort_key,id) filter(where number<=p_limit),'[]'),
    max(sort_key) filter(where number=p_limit),(array_agg(id) filter(where number=p_limit))[1],count(*)
  into items,last_sort,last_id,row_count from page;
  if row_count>p_limit then
    marker:=jsonb_build_object('filter',filter_hash,'sort',last_sort,'id',last_id,'until',statement_timestamp()+interval '15 minutes');
    next_cursor:=replace(encode(convert_to(marker::text,'UTF8'),'base64'),chr(10),'')||'.'||encode(extensions.hmac(convert_to(marker::text,'UTF8'),secret,'sha256'),'hex');
  end if;
  return jsonb_build_object('items',items,'next_cursor',next_cursor,'fetched_at',statement_timestamp());
end $$;

create function api.get_managed_listing(p_listing_id uuid) returns jsonb language plpgsql stable security definer set search_path='' as $$
declare listing private.listings;
begin
  select * into listing from private.listings where id=p_listing_id;
  if not found or not private.is_property_member(listing.property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  return private.listing_payload(p_listing_id)||jsonb_build_object('property_id',listing.property_id,'room_id',listing.room_id,
    'status',case when listing.status='published' and listing.expires_at<=statement_timestamp() then 'expired' else listing.status end,'version',listing.version);
end $$;

create function api.list_managed_listings(p_property_id uuid,p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare items jsonb;
begin
  if not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  select coalesce(jsonb_agg(jsonb_build_object('id',l.id,'title',l.title,'room_id',l.room_id,'version',l.version,
    'status',case when l.status='published' and l.expires_at<=statement_timestamp() then 'expired' else l.status end) order by l.id),'[]') into items
  from (select id,title,room_id,version,status,expires_at from private.listings where property_id=p_property_id
    and (p_after is null or id>p_after) order by id limit p_limit) l;
  return jsonb_build_object('items',items,'next_cursor',case when jsonb_array_length(items)=p_limit then items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;

create function api.save_listing(p_property_id uuid,p_room_id uuid,p_listing_id uuid,p_title text,p_description text,
  p_rent_vnd bigint,p_deposit_vnd bigint,p_available_from_on date,p_fees jsonb,p_amenity_codes text[],p_photo_asset_ids uuid[],
  p_expected_version bigint,p_idempotency_key uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare actor uuid; listing private.listings; listing_id uuid:=p_listing_id; payload_hash bytea; prior jsonb; changed boolean; field jsonb;
begin
  actor:=private.publication_actor();
  if not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(p_property_id,p_room_id);
  if not private.is_property_member(p_property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  if p_room_id is null or p_expected_version is null
    or coalesce(length(btrim(p_title)),0) not between 1 and 150 or p_description is null or length(p_description)>4000
    or p_rent_vnd is null or p_rent_vnd not between 1 and 1000000000000 or p_deposit_vnd is null or p_deposit_vnd not between 0 and 1000000000000
    or jsonb_typeof(p_fees) is distinct from 'array' or p_amenity_codes is null or p_photo_asset_ids is null then
    raise exception using errcode='PT422',message='INVALID_INPUT';
  end if;
  if jsonb_array_length(p_fees)>20 or cardinality(p_amenity_codes)>50 or cardinality(p_photo_asset_ids)>10 then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if listing_id is not null then
    select * into listing from private.listings l where (l.property_id,l.room_id,l.id)=(p_property_id,p_room_id,p_listing_id) for update;
    if not found then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  end if;
  payload_hash:=extensions.digest(jsonb_build_array(btrim(p_title),p_description,p_rent_vnd,p_deposit_vnd,p_available_from_on,p_fees,p_amenity_codes,p_photo_asset_ids)::text,'sha256');
  prior:=private.publication_replay(actor,'save_listing',p_idempotency_key,
    extensions.digest(jsonb_build_array(p_property_id,p_room_id,p_listing_id,p_expected_version,encode(payload_hash,'hex'))::text,'sha256'));
  if prior is not null then return prior; end if;
  if not exists(select 1 from private.properties p join private.rooms r on r.property_id=p.id where p.id=p_property_id and r.id=p_room_id
     and p.status<>'archived' and r.status<>'archived') or listing.status in ('removed','archived') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  if coalesce(listing.version,0)<>p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if (select count(distinct x.code) from unnest(p_amenity_codes) x(code) join private.amenities a on a.code=x.code and a.is_active)<>cardinality(p_amenity_codes)
     or (select count(distinct id) from unnest(p_photo_asset_ids) x(id) join private.media_assets m using(id)
       where m.listing_id=p_listing_id and m.purpose='listing_photo' and m.state='ready')<>cardinality(p_photo_asset_ids) then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  end if;
  for field in select value from jsonb_array_elements(p_fees) loop
    if jsonb_typeof(field)<>'object' then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
    if field-array['kind','label','cadence','pricing_mode','amount_vnd','unit_label']<>'{}'::jsonb
       or coalesce(field->>'kind','') not in ('electricity','water','service','other')
       or coalesce(length(btrim(field->>'label')),0) not between 1 and 100
       or coalesce(field->>'cadence','') not in ('monthly','once')
       or coalesce(field->>'pricing_mode','') not in ('fixed','per_use','per_person','unknown')
       or (field->>'pricing_mode'='unknown')<>(field->>'amount_vnd' is null)
       or (field->>'amount_vnd' is not null and field->>'amount_vnd' !~ '^[0-9]{1,13}$')
       or (field->>'amount_vnd')::numeric>1000000000000
       or (field->>'unit_label' is not null and length(btrim(field->>'unit_label')) not between 1 and 32)
       or (field->>'pricing_mode' in ('per_use','per_person') and field->>'unit_label' is null) then
      raise exception using errcode='PT422',message='INVALID_INPUT';
    end if;
  end loop;
  changed:=listing_id is null or listing.content_hash<>payload_hash;
  if listing_id is null then
    insert into private.listings(property_id,room_id,created_by,title,description,rent_vnd,deposit_vnd,available_from_on,content_hash)
      values(p_property_id,p_room_id,actor,btrim(p_title),p_description,p_rent_vnd,p_deposit_vnd,p_available_from_on,payload_hash) returning * into listing;
  elsif changed then
    update private.listings l set title=btrim(p_title),description=p_description,rent_vnd=p_rent_vnd,deposit_vnd=p_deposit_vnd,
      available_from_on=p_available_from_on,content_hash=payload_hash,version=l.version+1,content_revision=l.content_revision+1,
      status=case when l.status='published' then 'in_review' else l.status end,updated_at=statement_timestamp()
      where l.id=listing_id returning * into listing;
  end if;
  if changed then
    delete from private.listing_fees f where f.listing_id=listing.id;
    delete from private.listing_amenities a where a.listing_id=listing.id;
    delete from private.listing_photos ph where ph.listing_id=listing.id;
    insert into private.listing_fees select listing.id,i,(f->>'kind'),btrim(f->>'label'),f->>'cadence',f->>'pricing_mode',(f->>'amount_vnd')::bigint,f->>'unit_label'
      from jsonb_array_elements(p_fees) with ordinality x(f,i);
    insert into private.listing_amenities select listing.id,a from unnest(p_amenity_codes) a;
    insert into private.listing_photos select listing.id,a,i from unnest(p_photo_asset_ids) with ordinality x(a,i);
  end if;
  return private.publication_record(actor,'save_listing',p_idempotency_key,
    extensions.digest(jsonb_build_array(p_property_id,p_room_id,p_listing_id,p_expected_version,encode(payload_hash,'hex'))::text,'sha256'),
    listing.id,listing.status,listing.version,p_property_id,'listing',p_room_id,changed);
end $$;

create function private.assert_listing_publishable(p_listing private.listings) returns void language plpgsql set search_path='' as $$
begin
  if not exists(select 1 from private.properties p join private.rooms r on r.property_id=p.id
                 where p.id=p_listing.property_id and r.id=p_listing.room_id and p.status='active' and r.status='active') then
    raise exception using errcode='PT409',message='INVALID_TRANSITION';
  end if;
  if not exists(select 1 from private.listing_photos ph join private.media_assets m on m.id=ph.asset_id
      where ph.listing_id=p_listing.id and m.state='ready' and m.purpose='listing_photo') then
    raise exception using errcode='PT422',message='INVALID_ATTACHMENT';
  end if;
end $$;

create function private.change_listing_state(p_listing_id uuid,p_expected_version bigint,p_key uuid,p_operation text)
returns jsonb language plpgsql set search_path='' as $$
declare actor uuid; listing private.listings; hash bytea; prior jsonb; next_status text; changed boolean;
begin
  select * into listing from private.listings where id=p_listing_id;
  if not found or not private.is_property_member(listing.property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  perform private.publication_lock(listing.property_id,listing.room_id);
  actor:=private.publication_actor();
  if not private.is_property_member(listing.property_id,'listings') then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  select * into listing from private.listings where id=p_listing_id for update;
  hash:=extensions.digest(jsonb_build_array(p_listing_id,p_expected_version)::text,'sha256');
  prior:=private.publication_replay(actor,p_operation,p_key,hash);
  if prior is not null then return prior; end if;
  if listing.version is distinct from p_expected_version then raise exception using errcode='PT409',message='VERSION_CONFLICT'; end if;
  if p_operation='submit_listing' and (listing.status in ('draft','paused','rejected','expired','in_review')
      or (listing.status='published' and listing.expires_at<=statement_timestamp())) then
    perform private.assert_listing_publishable(listing);
    next_status:='in_review';
  elsif p_operation='pause_listing' and listing.status='published' then next_status:='paused';
  elsif p_operation='archive_listing' and listing.status not in ('removed','archived') then next_status:='archived';
  else raise exception using errcode='PT409',message='INVALID_TRANSITION'; end if;
  changed:=listing.status<>next_status;
  if changed then
    update private.listings set status=next_status,version=version+1,updated_at=statement_timestamp() where id=p_listing_id returning * into listing;
  end if;
  return private.publication_record(actor,p_operation,p_key,hash,listing.id,listing.status,listing.version,listing.property_id,'listing',listing.room_id,changed);
end $$;
create function api.submit_listing(p_listing_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$select private.change_listing_state(p_listing_id,p_expected_version,p_idempotency_key,'submit_listing')$$;
create function api.pause_listing(p_listing_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$select private.change_listing_state(p_listing_id,p_expected_version,p_idempotency_key,'pause_listing')$$;
create function api.archive_listing(p_listing_id uuid,p_expected_version bigint,p_idempotency_key uuid) returns jsonb
language sql security definer set search_path='' as $$select private.change_listing_state(p_listing_id,p_expected_version,p_idempotency_key,'archive_listing')$$;

create function api.set_favorite(p_listing_id uuid,p_saved boolean,p_idempotency_key uuid) returns jsonb
language plpgsql security definer set search_path='' as $$
declare actor uuid:=private.publication_actor(); hash bytea; prior jsonb; changed boolean;
begin
  if p_listing_id is null or p_saved is null then raise exception using errcode='PT422',message='INVALID_INPUT'; end if;
  if p_saved and not private.listing_is_public(p_listing_id) then raise exception using errcode='PT404',message='NOT_FOUND'; end if;
  hash:=extensions.digest(jsonb_build_array(p_listing_id,p_saved)::text,'sha256');
  prior:=private.publication_replay(actor,'set_favorite',p_idempotency_key,hash);
  if prior is not null then return prior; end if;
  if p_saved then
    insert into private.favorites(account_id,listing_id) values(actor,p_listing_id) on conflict do nothing;
  else
    delete from private.favorites where account_id=actor and listing_id=p_listing_id;
  end if;
  changed:=found;
  return private.publication_record(actor,'set_favorite',p_idempotency_key,hash,p_listing_id,case when p_saved then 'saved' else 'unsaved' end,1,null,null,null,changed);
end $$;

grant execute on function private.listing_is_public(uuid),private.public_listing_payload(uuid) to anon,authenticated;
grant execute on function api.search_listings(text[],bigint,bigint,text,text[],date,text,text,integer,numeric) to anon,authenticated;
grant execute on function api.get_managed_listing(uuid),api.list_managed_listings(uuid,uuid,integer),api.save_listing(uuid,uuid,uuid,text,text,bigint,bigint,date,jsonb,text[],uuid[],bigint,uuid),
  api.submit_listing(uuid,bigint,uuid),api.pause_listing(uuid,bigint,uuid),api.archive_listing(uuid,bigint,uuid),api.set_favorite(uuid,boolean,uuid) to authenticated;
reset role;
grant select(id) on private.listings to anon,authenticated;
create policy listing_public_row on private.listings for select to anon,authenticated using(private.listing_is_public(id));
grant select(account_id,listing_id,created_at) on private.favorites to authenticated;
create policy favorite_self_read on private.favorites for select to authenticated using(account_id=private.current_account_id());
create view api.listing_detail with(security_invoker=true) as select id,private.public_listing_payload(id) as listing from private.listings;
create view api.my_favorites with(security_invoker=true) as select listing_id,created_at,
  private.listing_is_public(listing_id) as available,private.public_listing_payload(listing_id) as listing from private.favorites;
revoke all on api.listing_detail,api.my_favorites from public,anon,authenticated;
grant select on api.listing_detail to anon,authenticated;
grant select on api.my_favorites to authenticated;
revoke create on schema private,api from rentora_publication;
revoke rentora_publication from current_user;
notify pgrst,'reload schema';
commit;
