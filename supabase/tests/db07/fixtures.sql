create or replace function pg_temp.db07_seed_active(p_id uuid,p_property uuid,p_room uuid,p_owner uuid,p_tenant uuid,
 p_start date,p_end date,p_fees jsonb) returns uuid language plpgsql as $$
declare contact uuid; allocation uuid; agreement uuid; handover uuid; meter uuid; reading uuid; utility text;
  opening numeric; at_start timestamptz:=p_start::timestamp at time zone 'Asia/Ho_Chi_Minh';
begin
  insert into private.external_contacts(property_id,name) values(p_property,'Synthetic fixture') returning id into contact;
  insert into private.tenancies(id,property_id,room_id,external_contact_id,tenant_account_id,linked_at)
    values(p_id,p_property,p_room,contact,p_tenant,at_start) returning id into p_id;
  insert into private.room_allocations(tenancy_id,room_id,start_on,end_on,state,hold_expires_at,confirmed_at)
    values(p_id,p_room,p_start,p_end,'confirmed',at_start+interval '1 hour',at_start) returning id into allocation;
  insert into private.agreement_versions(tenancy_id,allocation_id,version_no,status,term_start_on,term_end_on,rent_vnd,deposit_vnd,
    billing_day,fee_terms,terms_hash,offered_at,expires_at,accepted_at)
    values(p_id,allocation,1,'accepted',p_start,p_end,3000000,1500000,5,p_fees,
      extensions.digest(jsonb_build_array(p_id,allocation,1,p_start,p_end,3000000,1500000,5,p_fees,null)::text,'sha256'),
      at_start-interval '1 hour',at_start+interval '1 hour',at_start) returning id into agreement;
  insert into private.agreement_acceptances(agreement_version_id,tenancy_id,side,actor_account_id,method,terms_hash,accepted_at)
    select agreement,p_id,x.side,x.actor,'online',a.terms_hash,at_start from private.agreement_versions a
      cross join (values('host',p_owner),('tenant',p_tenant)) x(side,actor) where a.id=agreement;
  update private.tenancies set status='pending_handover',current_agreement_version_id=agreement where id=p_id;
  insert into private.handover_events(tenancy_id,room_id,agreement_version_id,allocation_id,version_no,prepared_by,effective_at,
     checklist_complete,electricity,water,state)
    values(p_id,p_room,agreement,allocation,1,p_owner,at_start,true,100,5,'confirmed') returning id into handover;
  insert into private.handover_confirmations(handover_id,tenancy_id,side,actor_account_id,method)
    values(handover,p_id,'host',p_owner,'online'),(handover,p_id,'tenant',p_tenant,'online');
  foreach utility in array array['electricity','water'] loop
    opening:=case when utility='electricity' then 100 else 5 end;
    insert into private.room_meters(room_id,utility_kind,unit_label,opened_on,opening_value)
      values(p_room,utility,case when utility='electricity' then 'kWh' else 'm³' end,p_start,opening) returning id into meter;
    insert into private.meter_readings(meter_id,recorded_by,read_on,value) values(meter,p_owner,p_start,opening) returning id into reading;
    insert into private.tenancy_initial_readings(tenancy_id,handover_id,room_id,utility_kind,meter_id,reading_id)
      values(p_id,handover,p_room,utility,meter,reading);
  end loop;
  update private.tenancies set status='active',activated_at=at_start where id=p_id;
  return p_id;
end $$;
