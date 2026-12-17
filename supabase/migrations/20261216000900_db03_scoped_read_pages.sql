-- All scoped collection RPCs follow the shared bounded keyset contract.
begin;
grant rentora_property_read to current_user with set true,inherit false;
grant create on schema api to rentora_property_read;
set local role rentora_property_read;
alter default privileges revoke execute on functions from public,anon,authenticated;
drop function api.room_references(uuid);
drop function api.get_property_members(uuid);
drop function api.list_property_transfers();
create function api.room_references(p_property_id uuid,p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_items jsonb;
begin
 if not(private.is_property_member(p_property_id,'rooms') or private.is_property_member(p_property_id,'listings')) then raise exception using errcode='PT404',message='NOT_FOUND';end if;
 if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT';end if;
 select coalesce(jsonb_agg(to_jsonb(x) order by id),'[]') into v_items from
 (select id,code,name,status from private.rooms where property_id=p_property_id and (p_after is null or id>p_after) order by id limit p_limit)x;
 return jsonb_build_object('items',v_items,'next_cursor',case when jsonb_array_length(v_items)=p_limit then v_items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
create function api.get_property_members(p_property_id uuid,p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_items jsonb;
begin
 if not private.is_property_member(p_property_id,'members') then raise exception using errcode='PT404',message='NOT_FOUND';end if;
 if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT';end if;
 select coalesce(jsonb_agg(to_jsonb(x) order by id),'[]') into v_items from(
 select m.id,m.account_id,p.display_name,m.role,m.status,m.can_manage_rooms,m.can_manage_listings,m.can_manage_finances
 from private.property_memberships m left join private.profiles p on p.account_id=m.account_id
 where m.property_id=p_property_id and (p_after is null or m.id>p_after) order by m.id limit p_limit)x;
 return jsonb_build_object('items',v_items,'next_cursor',case when jsonb_array_length(v_items)=p_limit then v_items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
create function api.list_property_transfers(p_after uuid default null,p_limit integer default 20) returns jsonb
language plpgsql stable security definer set search_path='' as $$
declare v_items jsonb;
begin
 if private.current_account_id() is null then raise exception using errcode='PT403',message='FORBIDDEN';end if;
 if p_limit is null or p_limit not between 1 and 50 then raise exception using errcode='PT422',message='INVALID_INPUT';end if;
 select coalesce(jsonb_agg(to_jsonb(x) order by id),'[]') into v_items from(
 select t.id,t.property_id,p.name as property_name,t.from_account_id,t.to_account_id,t.status,t.property_version,
 t.previous_owner_mode,t.previous_rooms,t.previous_listings,t.previous_finances
 from private.property_transfers t join private.properties p on p.id=t.property_id
 where private.current_account_id() in(t.from_account_id,t.to_account_id) and (p_after is null or t.id>p_after) order by t.id limit p_limit)x;
 return jsonb_build_object('items',v_items,'next_cursor',case when jsonb_array_length(v_items)=p_limit then v_items->-1->>'id' end,'fetched_at',statement_timestamp());
end $$;
revoke all on function api.room_references(uuid,uuid,integer),api.get_property_members(uuid,uuid,integer),api.list_property_transfers(uuid,integer) from public,anon,authenticated;
grant execute on function api.room_references(uuid,uuid,integer),api.get_property_members(uuid,uuid,integer),api.list_property_transfers(uuid,integer) to authenticated;
reset role;
revoke create on schema api from rentora_property_read;
revoke rentora_property_read from current_user;
notify pgrst,'reload schema';
commit;
