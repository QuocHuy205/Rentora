import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';
import { spawnSync } from 'node:child_process';

const settings=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,''));
assert.match(settings.url,/^http:\/\/127\.0\.0\.1:(56631|56731|56831|56931)$/);
assert.match(settings.container,/^supabase_db_rentora-db0[89]-[abde]$/);
const actors=[], houses=[], assets=[];
let passed=0;
const key=()=>randomUUID();

function sql(text,expected,role='postgres') {
  const result=spawnSync('docker',['exec','-i',settings.container,'psql','-XAtq','-v','ON_ERROR_STOP=1','-v','VERBOSITY=sqlstate','-U',role,'-d','postgres'],{input:text,encoding:'utf8',timeout:15000});
  assert.equal(result.status===0,!expected,'SQL outcome');
  if(expected) assert.equal(result.stderr.match(/(?:ERROR|FATAL):\s+([A-Z0-9]{5})/)?.[1],expected,'SQLSTATE');
  return result.stdout.trim();
}
async function request(path,{actor,admin=false,data,body,method=data||body?'POST':'GET',headers={},api=false}={}) {
  assert.ok(path.startsWith('/')&&!path.startsWith('//'));
  const response=await fetch(settings.url+path,{
    method,redirect:'error',signal:AbortSignal.timeout(25000),headers:{
      apikey:admin?settings.serverKey:settings.publishableKey,
      ...(actor?{Authorization:`Bearer ${actor.token}`} : {}),
      ...(data?{'Content-Type':'application/json'}:{}),...(api?{'Accept-Profile':'api','Content-Profile':'api'}:{}),...headers,
    },body:data?JSON.stringify(data):body,
  });
  const bytes=Buffer.from(await response.arrayBuffer());
  let parsed;
  if (response.headers.get('Content-Type')?.includes('json')) try {parsed=JSON.parse(bytes.toString());} catch { /* generic error */ }
  return {status:response.status,data:parsed,bytes};
}
function expect(response,status=200,code) {
  const raw=response.data?.error_code??response.data?.code??'';
  const safeCode=/^[A-Za-z0-9_]+$/.test(raw)?raw:'';
  const detail=(response.data?.message??'').match(/^(?:[A-Z_]+|permission denied for (?:table|schema|function) [A-Za-z0-9_.()]+|new row violates row-level security policy for table "[a-z0-9_]+")$/)?.[0]??'';
  assert.equal(response.status,status,`HTTP ${response.status}, expected ${status}, ${safeCode} ${detail}`);
  if(code) assert.ok(response.data?.message===code||response.data?.code===code,'Expected safe error code');
  return response.data;
}
const rpc=(actor,name,data={})=>request('/rest/v1/rpc/'+name,{actor,data,api:true});
const view=(actor,path)=>request('/rest/v1/'+path,{actor,api:true});
async function test(name,run){await run();passed++;console.log('PASS '+name);}
async function makeActor() {
  const email=`db08-${key()}@example.test`,password=`${key()}!8Q`;
  const user=expect(await request('/auth/v1/admin/users',{admin:true,data:{email,password,email_confirm:true}}));
  const actor={auth:user.id};actors.push(actor);
  actor.token=expect(await request('/auth/v1/token?grant_type=password',{data:{email,password}})).access_token;
  actor.id=expect(await view(actor,'me'))[0].account_id;
  return actor;
}
async function house(actor){
  const id=expect(await rpc(actor,'create_property',{p_name:'Synthetic DB08 property',p_area_code:'db08_area',p_address_exact:'Synthetic exact address',p_idempotency_key:key()})).resource_id;
  houses.push(id);return id;
}
const roomBody=(property,code,room=null,version=0,area=20)=>({p_property_id:property,p_room_id:room,p_code:code,p_name:'Synthetic physical room',p_floor:1,p_room_type:'studio',p_capacity:2,p_area_m2:area,p_status:'active',p_reason:null,p_expected_version:version,p_idempotency_key:key()});
async function room(actor,property,code){return expect(await rpc(actor,'save_room',roomBody(property,code))).resource_id;}
const propertyVersion=async(actor,property)=>expect(await rpc(actor,'get_property',{p_property_id:property})).version;
async function grant(owner,property,recipient,mask,active=true){
  return expect(await rpc(owner,'change_property_membership',{p_property_id:property,p_account_id:recipient.id,p_active:active,
    p_can_manage_rooms:!!(mask&1),p_can_manage_listings:!!(mask&2),p_can_manage_finances:!!(mask&4),
    p_expected_version:await propertyVersion(owner,property),p_idempotency_key:key()}));
}
const answer=async(actor,name,data)=>expect(await rpc(actor,name,data));
const sockets=new Set();

async function connect(){
  const url=new URL(settings.url.replace(/^http:/,'ws:')+'/realtime/v1/websocket');
  url.searchParams.set('apikey',settings.publishableKey);
  url.searchParams.set('vsn','1.0.0');
  const socket=new WebSocket(url);
  sockets.add(socket);
  const frames=[], waiters=new Set();
  socket.addEventListener('message',message=>{
    const frame=JSON.parse(message.data);
    if(frame.event==='phx_reply'||frame.event==='broadcast'){
      frames.push(frame);
      for(const waiter of waiters) waiter();
    }
  });
  await new Promise((resolve,reject)=>{
    const timeout=setTimeout(()=>reject(new Error('Realtime open timeout')),8000);
    socket.addEventListener('open',()=>{clearTimeout(timeout);resolve();},{once:true});
    socket.addEventListener('error',()=>{clearTimeout(timeout);reject(new Error('Realtime transport failed'));},{once:true});
  });
  return {
    close(){socket.close();sockets.delete(socket);},
    send(topic,event,payload,ref=key()){
      socket.send(JSON.stringify({topic,event,payload,ref}));
      return ref;
    },
    wait(predicate,ms=8000){
      return new Promise(resolve=>{
        const check=()=>{
          const index=frames.findIndex(predicate);
          if(index<0)return;
          clearTimeout(timer);
          waiters.delete(check);
          resolve(frames.splice(index,1)[0]);
        };
        const timer=setTimeout(()=>{waiters.delete(check);resolve(null);},ms);
        waiters.add(check);
        check();
      });
    },
  };
}
async function join(connection,name,actor,privateOnly=true){
  const topic='realtime:'+name;
  const ref=connection.send(topic,'phx_join',{config:{
    private:privateOnly,broadcast:{ack:true,self:false},presence:{enabled:false},postgres_changes:[],
  },...(actor?{access_token:actor.token}:{})});
  const reply=await connection.wait(frame=>frame.event==='phx_reply'&&frame.ref===ref);
  assert.ok(reply,'Realtime join reply');
  return reply.payload.status;
}
const broadcast=(topic,eventId)=>frame=>frame.event==='broadcast'&&frame.topic==='realtime:'+topic&&frame.payload?.payload?.id===eventId;

function evidencePdf(){
  let result='%PDF-1.4\n';const offsets=[];
  const objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] >>'];
  for(const [i,obj] of objects.entries()){offsets.push(result.length);result+=`${i+1} 0 obj\n${obj}\nendobj\n`;}
  const xref=result.length;
  return Buffer.from(result+`xref\n0 4\n0000000000 65535 f \n${offsets.map(n=>`${String(n).padStart(10,'0')} 00000 n \n`).join('')}trailer\n<< /Root 1 0 R /Size 4 >>\nstartxref\n${xref}\n%%EOF\n`);
}
const seed=readFileSync(new URL('../db07/fixtures.sql',import.meta.url),'utf8');
const tenancyId=id=>({p_tenancy_id:id});
const versioned=(id,version,k=key())=>({...tenancyId(id),p_expected_version:version,p_idempotency_key:k});
const invoiceId=id=>({p_invoice_id:id});
const invoiceInput=(id,version,k=key())=>({...invoiceId(id),p_expected_version:version,p_idempotency_key:k});
const today=sql("select (clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date;");
const localIso=(day,time='11:00:00')=>new Date(day+'T'+time+'+07:00').toISOString();
const atDay=offset=>new Date(Date.parse(today)+offset*86400000).toISOString().slice(0,10);
const termEnd=sql("select (date_trunc('month',clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')+interval '1 month 14 days')::date;");
const nextFull=sql(`select (date_trunc('month','${termEnd}'::date)+interval '1 month')::date;`);
const splitMonth=termEnd.slice(0,7)+'-01';
const due='2026-12-01';
const draftBody=(id,start,previous=null)=>({...tenancyId(id),p_period_start_on:start,p_due_on:due,p_supersedes_id:previous,p_idempotency_key:key()});
const draft=(actor,id,start)=>answer(actor,'draft_invoice',draftBody(id,start));
const invoice=(actor,id)=>answer(actor,'get_invoice',invoiceId(id));
const issue=(actor,d)=>answer(actor,'issue_invoice',invoiceInput(d.resource_id,d.version));
const receipt=(id,version,amount)=>({...invoiceInput(id,version),p_client_receipt_id:key(),p_amount_vnd:amount,
  p_method:'cash',p_claim_id:null,p_paid_at:null});
const reverse=(id,version)=>({p_payment_id:id,p_reason:'Synthetic reverse',p_expected_version:version,p_idempotency_key:key()});
const deposit=(id,kind,amount)=>({...tenancyId(id),p_kind:kind,p_amount_vnd:amount,p_method:'cash',p_reference:null,p_idempotency_key:key()});
const reverseDeposit=id=>({p_entry_id:id,p_reason:'Synthetic offset-free reversal',p_idempotency_key:key()});
const read=(actor,id)=>answer(actor,'get_tenancy',tenancyId(id));
const checkout=(actor,id)=>answer(actor,'get_checkout',tenancyId(id));
const scheduleBody=(id,version)=>({...versioned(id,version),p_scheduled_on:today,p_note:'Synthetic checkout'});
const moveBody=(id,schedule,version,at,readings={})=>({...versioned(id,version),p_schedule_id:schedule,
  p_effective_at:at,p_checklist_complete:true,p_readings:readings});
const confirmMove=(id,proposal,version,evidence=null)=>({...versioned(id,version),p_proposal_id:proposal,p_evidence_asset_id:evidence});
const renewal=(id,version,end=atDay(120),rent=4000000)=>({...versioned(id,version),p_end_on:end,p_rent_vnd:rent});
const agreement=(offer,version)=>({p_agreement_version_id:offer.agreement_id,p_terms_hash:offer.terms_hash,p_expected_version:version,p_idempotency_key:key()});
const openTicket=(id,evidence=null)=>({...tenancyId(id),p_title:'Synthetic issue',p_description:'Synthetic maintenance',
  p_evidence_asset_id:evidence,p_idempotency_key:key()});
const ticketStep=(ticket,action,text=null,evidence=null)=>({p_ticket_id:ticket.resource_id,p_action:action,p_text:text,
  p_evidence_asset_id:evidence,p_expected_version:ticket.version,p_idempotency_key:key()});
const propose=(actor,id,rev,publish=true)=>answer(actor,'propose_settlement',{...versioned(id,rev),p_publish:publish});
const finalize=(item,evidence=null)=>({p_settlement_id:item.resource_id,p_snapshot_hash:item.snapshot_hash,
  p_expected_version:item.version,p_evidence_asset_id:evidence,p_idempotency_key:key()});
const settlement=(actor,id)=>answer(actor,'get_settlement',{p_settlement_id:id});
const stats=(actor,id,from=today,to=atDay(1))=>answer(actor,'property_stats',{p_property_id:id,p_from_on:from,p_to_on:to});
const edge=(actor,name,asset)=>request('/functions/v1/'+name,{actor,data:{asset_id:asset}});
async function evidence(actor,id,purpose,route='begin_operations_evidence'){
  const bytes=evidencePdf();
  const scope=route==='begin_payment_proof'?invoiceId(id):{...tenancyId(id),p_purpose:purpose};
  const a=await answer(actor,route,{...scope,p_mime:'application/pdf',p_bytes:bytes.length,p_idempotency_key:key()});
  assets.push(a);
  expect(await request(`/storage/v1/object/${a.bucket_id}/${a.object_name}`,{actor,body:bytes,headers:{'Content-Type':'application/pdf'}}));
  assert.equal(expect(await edge(actor,'finalize-media',a.resource_id)).status,'ready');
  return a.resource_id;
}
const meters=async(actor,id)=>Object.fromEntries((await answer(actor,'list_billing_meters',tenancyId(id))).items
  .filter(x=>x.closed_on===null).map(x=>[x.utility_kind,x]));
const meterInput=(id,m,day,value,source=null)=>({...tenancyId(id),p_meter_id:m.id,p_read_on:day,p_value:value,p_supersedes_id:source,
  p_expected_version:m.version,p_idempotency_key:key()});
async function record(actor,id,m,day,value){
  const result=await answer(actor,'record_meter_reading',meterInput(id,m,day,value));
  m.version=result.version;return result.resource_id;
}
const safe=v=>String(v).replaceAll("'","''");
const metered=[{kind:'electricity',label:'Synthetic electricity',cadence:'monthly',pricing_mode:'per_use',amount_vnd:3500,unit_label:'kWh'},
  {kind:'water',label:'Synthetic flat water',cadence:'monthly',pricing_mode:'fixed',amount_vnd:5000}];
let owner,tenant,manager,outsider,property,otherProperty,primary,financeRoom,usage,adjacent,external;
async function makeTenancy(code,fee=[],start='2023-01-01',end=termEnd,p=property,host=owner,linkedUser=tenant){
  const id=key(),r=await room(host,p,code);
  sql(`${seed}\nselect pg_temp.db07_seed_active('${id}','${p}','${r}','${host.id}','${linkedUser.id}','${start}','${end}',
    '${safe(JSON.stringify({schema_version:1,items:fee}))}'::jsonb);`);
  return {id,room:r,property:p};
}
async function externalContact(){
  return (await answer(owner,'save_external_contact',{p_property_id:property,p_contact_id:null,p_name:'Synthetic external',
    p_phone:null,p_email:null,p_expected_version:0,p_idempotency_key:key()})).resource_id;
}
const startExternal=(roomId,contact,from,to)=>({p_property_id:property,p_room_id:roomId,p_request_id:null,p_contact_id:contact,
  p_start_on:from,p_end_on:to,p_idempotency_key:key()});
async function externalAgreement(item,fee=[],rent=3000000){
  const o=await answer(owner,'offer_agreement',{...versioned(item.resource_id,item.version),p_rent_vnd:rent,p_deposit_vnd:1500000,p_billing_day:5,
    p_fee_terms:{schema_version:1,items:fee},p_terms_note:'Synthetic terms'});
  const host=await answer(owner,'accept_agreement',agreement(o,o.version));
  const asset=await evidence(owner,item.resource_id,'agreement_evidence','begin_tenancy_evidence');
  return answer(owner,'record_external_acceptance',{...agreement(o,host.version),p_evidence_asset_id:asset});
}
async function moveInExternal(item,readingElectric=100,readingWater=5){
  const proposal=await answer(owner,'prepare_move_in',{...versioned(item.resource_id,item.version),p_effective_at:new Date(Date.now()-5000).toISOString(),
    p_checklist_complete:true,p_electricity:readingElectric,p_water:readingWater});
  const asset=await evidence(owner,item.resource_id,'handover_evidence','begin_tenancy_evidence');
  return answer(owner,'confirm_handover',{...versioned(item.resource_id,proposal.version),p_handover_id:proposal.handover_id,p_evidence_asset_id:asset});
}
const totals=()=>sql(`select row((select count(*) from private.meter_readings),(select count(*) from private.tenancy_final_readings),
 (select count(*) from private.move_out_confirmations),(select count(*) from private.allocation_adjustments),
 (select count(*) from private.tenancies where status in ('active','ending')),(select count(*) from private.audit_events),
 (select count(*) from private.operation_keys),(select count(*) from private.notifications),(select count(*) from private.notification_outbox))::text;`);
async function failCommit(run){
  sql(`create function private.db08_test_abort() returns trigger language plpgsql set search_path='' as
    $$ begin raise exception using errcode='PT409',message='SYNTHETIC_ROLLBACK'; end $$;
    create constraint trigger db08_test_abort after insert on private.notification_outbox deferrable initially deferred
    for each row execute function private.db08_test_abort();`);
  try{await run();}finally{sql('drop trigger db08_test_abort on private.notification_outbox;drop function private.db08_test_abort();');}
}

try{
  sql("insert into private.areas(code,name) values('db08_area','Synthetic operations area') on conflict do nothing;");
  [owner,tenant,manager,outsider]=await Promise.all(Array.from({length:4},()=>makeActor()));
  property=await house(owner);otherProperty=await house(outsider);
  await grant(owner,property,manager,1);
  primary=await makeTenancy('PRIMARY');
  financeRoom=await makeTenancy('FOREIGN',[],'2023-01-01',termEnd,otherProperty,outsider,manager);

  await test('maintenance roles, allowed lifecycle, reply and immutable timeline',async()=>{
    const original=(await read(tenant,primary.id)).status;
    const before=(await stats(owner,property)).finance;
    const a=await evidence(tenant,primary.id,'maintenance_evidence');
    expect(await edge(manager,'get-media-url',a),404);
    const opened=await answer(tenant,'open_maintenance',openTicket(primary.id,a));
    assert.equal(opened.status,'open');
    assert.equal(expect(await edge(manager,'get-media-url',a)).expires_in,60);
    expect(await rpc(outsider,'get_maintenance',{p_ticket_id:opened.resource_id}),404);
    expect(await rpc(tenant,'transition_maintenance',ticketStep(opened,'acknowledged')),403);
    expect(await rpc(manager,'transition_maintenance',ticketStep(opened,'resolved')),409);
    const steps=[['acknowledged',manager,null],['reply',tenant,'Synthetic reply'],['in_progress',manager,null],
      ['resolved',manager,null],['in_progress',tenant,'Synthetic recurring issue'],['resolved',manager,null],['closed',tenant,null]];
    let current=opened;
    for(const [state,actor,body] of steps)current=await answer(actor,'transition_maintenance',ticketStep(current,state,body));
    expect(await rpc(manager,'transition_maintenance',ticketStep(current,'in_progress','Synthetic reopen')),409);
    assert.equal((await answer(tenant,'get_maintenance',{p_ticket_id:opened.resource_id})).items.length,8);
    sql(`delete from private.maintenance_timeline where ticket_id='${opened.resource_id}';`,'23514');
    assert.equal((await read(tenant,primary.id)).status,original);
    assert.deepEqual((await stats(owner,property)).finance,before);
    await grant(owner,property,manager,4);
    expect(await edge(manager,'get-media-url',a),404);
    expect(await rpc(manager,'get_maintenance',{p_ticket_id:opened.resource_id}),404);
    await grant(owner,property,manager,1);
  });
  await test('maintenance cancel rights, RLS evidence scope, competing writes and stale versions',async()=>{
    const foreignAsset=await evidence(manager,financeRoom.id,'maintenance_evidence');
    expect(await rpc(manager,'open_maintenance',openTicket(primary.id,foreignAsset)),422,'INVALID_ATTACHMENT');
    const ticket=await answer(tenant,'open_maintenance',openTicket(primary.id));
    const race=await Promise.all([rpc(manager,'transition_maintenance',ticketStep(ticket,'acknowledged')),
      rpc(tenant,'transition_maintenance',ticketStep(ticket,'canceled','Synthetic cancel'))]);
    assert.deepEqual(race.map(x=>x.status).sort(),[200,409]);
    const winner=race.find(x=>x.status===200).data;
    if(winner.status==='acknowledged')await answer(tenant,'transition_maintenance',ticketStep(winner,'canceled','Synthetic cancel'));
    const host=await answer(manager,'open_maintenance',openTicket(primary.id));
    expect(await rpc(tenant,'transition_maintenance',ticketStep(host,'canceled','Synthetic cancel')),403);
    expect(await rpc(manager,'transition_maintenance',ticketStep(host,'canceled','')),422);
    await answer(manager,'transition_maintenance',ticketStep(host,'canceled','Synthetic cancel'));
  });
  await test('renewal binds hash and participants, retains history and selects period-effective terms',async()=>{
    const first=await issue(owner,await draft(owner,primary.id,'2024-02-01'));
    const before=await invoice(tenant,first.resource_id);
    const offer=await answer(owner,'offer_renewal',renewal(primary.id,1));
    expect(await rpc(tenant,'accept_agreement',{...agreement(offer,offer.version),p_terms_hash:'0'.repeat(64)}),409,'TERMS_MISMATCH');
    expect(await rpc(outsider,'accept_agreement',agreement(offer,offer.version)),404);
    const host=await answer(owner,'accept_agreement',agreement(offer,offer.version));
    const requestBody=agreement(offer,host.version);
    const accepted=await answer(tenant,'accept_agreement',requestBody);
    assert.equal(accepted.resource_id,primary.id);
    assert.equal((await answer(tenant,'accept_agreement',requestBody)).replayed,true);
    const terms=await answer(tenant,'list_tenancy_agreements',tenancyId(primary.id));
    assert.equal(terms.items[0].status,'accepted');assert.equal(terms.items[1].status,'accepted');
    assert.equal((await read(tenant,primary.id)).current_agreement_version_id,offer.agreement_id);
    assert.equal(sql(`select count(*) from private.deposit_entries where tenancy_id='${primary.id}';`),'0');
    assert.equal((await invoice(tenant,first.resource_id)).source_hash,before.source_hash);
    assert.equal((await draft(owner,primary.id,'2024-03-01')).total_vnd,3000000);
    assert.equal((await draft(owner,primary.id,nextFull)).total_vnd,4000000);
    expect(await rpc(owner,'draft_invoice',draftBody(primary.id,splitMonth)),422,'UNSUPPORTED_PARTIAL_PERIOD');
    sql(`update private.agreement_versions set rent_vnd=2 where id='${offer.agreement_id}';`,'23514');
    const offerAfter=await answer(owner,'offer_renewal',renewal(primary.id,accepted.version,atDay(160),5000000));
    const declined=await answer(tenant,'decline_agreement',agreement(offerAfter,offerAfter.version));
    assert.equal(declined.agreement_status,'declined');
  });
  await test('renewal versus reservation and checkout preserves pointer and allocation on conflict',async()=>{
    const object=await makeTenancy('RENEW-RACE');
    const current=await read(tenant,object.id);
    const offer=await answer(owner,'offer_renewal',renewal(object.id,current.version));
    const host=await answer(owner,'accept_agreement',agreement(offer,offer.version));
    const contact=await externalContact();
    const hold=await answer(owner,'start_tenancy',startExternal(object.room,contact,termEnd,atDay(100)));
    expect(await rpc(tenant,'accept_agreement',agreement(offer,host.version)),409,'ALLOCATION_OVERLAP');
    const unchanged=await read(tenant,object.id);
    assert.equal(unchanged.current_agreement_version_id,current.current_agreement_version_id);
    assert.equal(unchanged.hold.end_on,termEnd);
    await answer(owner,'cancel_pre_handover',{...versioned(hold.resource_id,hold.version),p_reason:'Synthetic release'});
    const race=await Promise.all([rpc(tenant,'accept_agreement',agreement(offer,host.version)),rpc(owner,'schedule_checkout',scheduleBody(object.id,host.version))]);
    assert.deepEqual(race.map(x=>x.status).sort(),[200,409]);
    if(race[1].status===200){
      const scheduled=race[1].data;
      expect(await rpc(tenant,'accept_agreement',agreement(offer,scheduled.version)),409,'OFFER_UNAVAILABLE');
    }else{
      assert.equal((await read(tenant,object.id)).current_agreement_version_id,offer.agreement_id);
    }
    const separate=await makeTenancy('HOLD-RACE');
    const r=await answer(owner,'offer_renewal',renewal(separate.id,1));
    const h=await answer(owner,'accept_agreement',agreement(r,r.version));
    const overlap=await Promise.all([rpc(tenant,'accept_agreement',agreement(r,h.version)),rpc(owner,'start_tenancy',startExternal(separate.room,contact,termEnd,atDay(100)))]);
    assert.deepEqual(overlap.map(x=>x.status).sort(),[200,409]);
    expect(overlap.find(x=>x.status===409),409,'ALLOCATION_OVERLAP');
  });
  await test('checkout withdrawal requires both linked parties and never revives renewal',async()=>{
    const f=await makeTenancy('WITHDRAW');
    const offered=await answer(owner,'offer_renewal',renewal(f.id,1));
    const s=await answer(owner,'schedule_checkout',scheduleBody(f.id,offered.version));
    expect(await rpc(tenant,'accept_agreement',agreement(offered,s.version)),409,'OFFER_UNAVAILABLE');
    const input={...versioned(f.id,s.version),p_schedule_id:s.schedule_id};
    const intent=await answer(tenant,'withdraw_checkout',input);assert.equal(intent.withdrawn,false);
    expect(await rpc(tenant,'withdraw_checkout',{...versioned(f.id,intent.version),p_schedule_id:s.schedule_id}),409);
    const canceled=await answer(owner,'withdraw_checkout',{...versioned(f.id,intent.version),p_schedule_id:s.schedule_id});
    assert.equal(canceled.status,'active');
    assert.equal((await answer(tenant,'list_tenancy_agreements',tenancyId(f.id))).items[0].status,'superseded');
  });
  await test('server-time renewal expiry remains service-only and idempotent',async()=>{
    const f=await makeTenancy('EXPIRE-RENEW');
    const id=key();
    sql(`insert into private.agreement_versions(id,tenancy_id,allocation_id,renews_agreement_id,version_no,kind,term_start_on,term_end_on,
      rent_vnd,deposit_vnd,billing_day,fee_terms,terms_hash,offered_at,expires_at)
      select '${id}',t.id,a.allocation_id,a.id,2,'renewal',a.term_end_on,'${atDay(120)}',4000000,a.deposit_vnd,a.billing_day,a.fee_terms,
       extensions.digest('synthetic already expired','sha256'),clock_timestamp()-interval '1 hour',clock_timestamp()-interval '1 second'
      from private.tenancies t join private.agreement_versions a on a.id=t.current_agreement_version_id where t.id='${f.id}';`);
    expect(await rpc(owner,'expire_renewal',{p_agreement_id:id}),403);
    const expire=()=>request('/rest/v1/rpc/expire_renewal',{admin:true,api:true,data:{p_agreement_id:id}});
    assert.equal(expect(await expire()),true);
    assert.equal(expect(await expire()),false);
    assert.equal((await answer(tenant,'list_tenancy_agreements',tenancyId(f.id))).items[0].status,'expired');
  });
  await test('revoked first renewal signer cannot extend allocation through the other party',async()=>{
    const f=await makeTenancy('RENEW-REVOKE');
    const original=await read(tenant,f.id);
    const offered=await answer(owner,'offer_renewal',renewal(f.id,original.version));
    const host=await answer(manager,'accept_agreement',agreement(offered,offered.version));
    await grant(owner,property,manager,4);
    expect(await rpc(manager,'accept_agreement',agreement(offered,offered.version)),404);
    expect(await rpc(tenant,'accept_agreement',agreement(offered,host.version)),409,'AGREEMENT_PARTY_CHANGED');
    assert.equal((await read(tenant,f.id)).hold.end_on,original.hold.end_on);
    assert.equal((await read(tenant,f.id)).current_agreement_version_id,original.current_agreement_version_id);
    await grant(owner,property,manager,1);
  });
  let february, marchDraft, move, oldMeter, newMeter, baselineUsage;
  await test('move-out validates replaced meters, required readings and exact proposal versions',async()=>{
    usage=await makeTenancy('METERED',metered,'2024-02-01','2024-07-01');
    oldMeter=(await meters(owner,usage.id)).electricity;
    await record(owner,usage.id,oldMeter,'2024-03-01',110);
    february=await issue(owner,await draft(owner,usage.id,'2024-02-01'));
    await answer(owner,'record_deposit_entry',deposit(usage.id,'receipt',1000));
    const replaced=await answer(owner,'replace_room_meter',{...tenancyId(usage.id),p_meter_id:oldMeter.id,p_read_on:'2024-03-15',
      p_closing_value:130,p_opening_value:10,p_serial:null,p_expected_version:oldMeter.version,p_idempotency_key:key()});
    newMeter={id:replaced.resource_id,version:replaced.version};await record(owner,usage.id,newMeter,'2024-03-25',16);
    const schedule=await answer(owner,'schedule_checkout',scheduleBody(usage.id,1));
    const at=localIso('2024-04-01');
    const good={electricity:{meter_id:newMeter.id,value:20}};
    expect(await rpc(owner,'prepare_move_out',moveBody(usage.id,schedule.schedule_id,schedule.version,at)),422,'FINAL_READING_REQUIRED');
    expect(await rpc(owner,'prepare_move_out',moveBody(usage.id,schedule.schedule_id,schedule.version,at,{electricity:{meter_id:oldMeter.id,value:130}})),422,'INVALID_READING');
    expect(await rpc(owner,'prepare_move_out',moveBody(usage.id,schedule.schedule_id,schedule.version,at,{electricity:{meter_id:newMeter.id,value:15}})),422,'INVALID_READING');
    expect(await rpc(owner,'prepare_move_out',moveBody(usage.id,schedule.schedule_id,schedule.version,localIso(atDay(2)),good)),422,'INVALID_HANDOVER_DATE');
    const original=await answer(owner,'prepare_move_out',moveBody(usage.id,schedule.schedule_id,schedule.version,at,good));
    const old=await answer(tenant,'confirm_move_out',confirmMove(usage.id,original.proposal_id,original.version));
    const changed=await answer(owner,'prepare_move_out',moveBody(usage.id,schedule.schedule_id,old.version,at,{electricity:{meter_id:newMeter.id,value:20.25}}));
    expect(await rpc(owner,'confirm_move_out',confirmMove(usage.id,original.proposal_id,changed.version)),409,'HANDOVER_UNAVAILABLE');
    expect(await rpc(outsider,'confirm_move_out',confirmMove(usage.id,changed.proposal_id,changed.version)),404);
    const acknowledged=await answer(tenant,'confirm_move_out',confirmMove(usage.id,changed.proposal_id,changed.version));
    assert.equal(acknowledged.occupancy_ended,false);
    move={id:changed.proposal_id,version:acknowledged.version};
    const list=await checkout(tenant,usage.id);
    assert.equal(list.items[1].status,'superseded');assert.equal(list.items[1].confirmations.length,1);
    const contact=await externalContact();
    adjacent=await answer(owner,'start_tenancy',startExternal(usage.room,contact,atDay(6),atDay(9)));
  });
  await test('fault rollback, occupancy release with debt and held deposit, then later handover',async()=>{
    const body=confirmMove(usage.id,move.id,move.version);
    const before=totals();
    const beforeStats=await stats(owner,property);
    await failCommit(async()=>{
      expect(await rpc(owner,'confirm_move_out',body),409,'SYNTHETIC_ROLLBACK');
      assert.equal(totals(),before);assert.equal((await read(tenant,usage.id)).status,'ending');
    });
    const completed=await answer(owner,'confirm_move_out',body);
    assert.equal(completed.status,'ended');
    assert.equal((await answer(owner,'confirm_move_out',body)).replayed,true);
    assert.equal((await read(owner,adjacent.resource_id)).hold.state,'held');
    assert.equal((await stats(owner,property)).inventory.occupied_now_rooms,beforeStats.inventory.occupied_now_rooms-1);
    assert.equal((await invoice(tenant,february.resource_id)).outstanding_vnd,3040000);
    assert.equal((await answer(tenant,'list_deposit_entries',tenancyId(usage.id))).balance_vnd,1000);
    const closed=await checkout(tenant,usage.id);
    assert.equal(closed.final_billing.state,'billing_pending');assert.equal(closed.final_billing.final_readings[0].value,20.25);
    assert.equal((await read(tenant,usage.id)).hold.end_on,'2024-04-01');
    // Capture the final bill before a new resident records their opening reading.
    marchDraft=await draft(owner,usage.id,'2024-03-01');
    baselineUsage=(await invoice(owner,marchDraft.resource_id)).snapshot.meter_sources[0].segments.map(x=>x.quantity);
    assert.deepEqual(baselineUsage,[20,10.25]);
    const later=await answer(owner,'start_tenancy',startExternal(usage.room,await externalContact(),today,atDay(4)));
    assert.equal((await moveInExternal(await externalAgreement(later),35,7)).status,'active');
    assert.deepEqual((await invoice(owner,marchDraft.resource_id)).snapshot.meter_sources[0].segments.map(x=>x.quantity),baselineUsage);
    expect(await rpc(tenant,'open_maintenance',openTicket(usage.id)),409);
  });
  await test('external renewal and same-day checkout with separate private evidence and unchanged nonempty range',async()=>{
    const r=await room(owner,property,'EXTERNAL');
    const started=await answer(owner,'start_tenancy',startExternal(r,await externalContact(),today,atDay(30)));
    const active=await moveInExternal(await externalAgreement(started));
    const offer=await answer(owner,'offer_renewal',renewal(active.resource_id,active.version,atDay(60)));
    const host=await answer(owner,'accept_agreement',agreement(offer,offer.version));
    const proof=await evidence(owner,active.resource_id,'renewal_evidence');
    const accepted=await answer(owner,'record_external_acceptance',{...agreement(offer,host.version),p_evidence_asset_id:proof});
    const schedule=await answer(owner,'schedule_checkout',scheduleBody(active.resource_id,accepted.version));
    const prepared=await answer(owner,'prepare_move_out',moveBody(active.resource_id,schedule.schedule_id,schedule.version,new Date().toISOString()));
    expect(await rpc(owner,'confirm_move_out',confirmMove(active.resource_id,prepared.proposal_id,prepared.version,proof)),422,'INVALID_ATTACHMENT');
    const asset=await evidence(owner,active.resource_id,'checkout_evidence');
    external=await answer(owner,'confirm_move_out',confirmMove(active.resource_id,prepared.proposal_id,prepared.version,asset));
    const result=await checkout(owner,active.resource_id);
    assert.equal(result.final_billing.state,'partial_period');
    assert.equal(result.items[0].confirmations[0].method,'recorded_external');
    assert.equal((await read(owner,active.resource_id)).hold.end_on,atDay(60));
    expect(await rpc(owner,'draft_invoice',draftBody(active.resource_id,today.slice(0,7)+'-01')),422,'UNSUPPORTED_PARTIAL_PERIOD');
    expect(await edge(outsider,'get-media-url',asset),404);
    assert.equal(expect(await edge(owner,'get-media-url',asset)).expires_in,60);
  });
  await test('settlement snapshot approval racing final billing issue, linked and external',async()=>{
    const open=await propose(owner,usage.id,0,false);
    expect(await rpc(tenant,'get_settlement',{p_settlement_id:open.resource_id}),404);
    const offered=await propose(owner,usage.id,open.revision);
    assert.equal(offered.resource_id,open.resource_id);
    const race=await Promise.all([rpc(tenant,'finalize_settlement',finalize(offered)),rpc(owner,'issue_invoice',invoiceInput(marchDraft.resource_id,marchDraft.version))]);
    assert.equal(race[1].status,200);
    if(race[0].status===409)expect(race[0],409,'LEDGER_CHANGED');
    else assert.equal(expect(race[0]).final_billing.state,'billing_pending');
    const finalBill=await invoice(tenant,marchDraft.resource_id);
    assert.deepEqual(finalBill.snapshot.meter_sources[0].segments.map(x=>x.quantity),baselineUsage);
    const next=await propose(owner,usage.id,offered.revision);
    const ready=await settlement(tenant,next.resource_id);
    assert.equal(ready.ledger_snapshot.final_billing.state,'complete');
    const externalOffer=await propose(owner,external.resource_id,0);
    expect(await rpc(owner,'finalize_settlement',finalize(externalOffer)),422,'INVALID_ATTACHMENT');
    const externalProof=await evidence(owner,external.resource_id,'settlement_evidence');
    const ext=await answer(owner,'finalize_settlement',finalize(externalOffer,externalProof));
    assert.equal(ext.net_due_vnd,0);assert.equal(ext.final_billing.state,'partial_period');
    assert.equal((await settlement(owner,externalOffer.resource_id)).method,'recorded_external');
  });
  await test('equal-total ledger revisions, immutable finalization and positive/zero/negative net without netting',async()=>{
    const items=(await answer(owner,'list_settlements',tenancyId(usage.id))).items;
    const old=await settlement(owner,items[0].id);
    const bill=await invoice(owner,february.resource_id);
    const pay=await answer(owner,'post_payment',receipt(bill.id,bill.version,100));
    await answer(owner,'reverse_payment',reverse(pay.resource_id,pay.version));
    const retry={resource_id:old.id,snapshot_hash:old.snapshot_hash,version:old.version};
    expect(await rpc(tenant,'finalize_settlement',finalize(retry)),409,'LEDGER_CHANGED');
    const next=await propose(owner,usage.id,old.revision_no);
    const snapshot=await settlement(tenant,next.resource_id);assert.equal(snapshot.invoice_due_vnd,old.invoice_due_vnd);
    assert.equal(snapshot.deposit_balance_vnd,1000);assert.equal(snapshot.net_due_vnd,snapshot.invoice_due_vnd-1000);
    const final=finalize(next);
    assert.equal((await answer(tenant,'finalize_settlement',final)).status,'finalized');
    assert.equal((await answer(tenant,'finalize_settlement',final)).replayed,true);
    sql(`update private.settlements set invoice_due_vnd=0 where id='${next.resource_id}';`,'23514');
    sql(`delete from private.settlements where id='${next.resource_id}';`,'23514');
    await answer(owner,'record_deposit_entry',deposit(usage.id,'receipt',snapshot.invoice_due_vnd-1000));
    const zero=await propose(owner,usage.id,next.revision);const z=await answer(tenant,'finalize_settlement',finalize(zero));assert.equal(z.net_due_vnd,0);
    await answer(owner,'record_deposit_entry',deposit(usage.id,'receipt',100));
    const negative=await propose(owner,usage.id,zero.revision);const n=await answer(tenant,'finalize_settlement',finalize(negative));assert.equal(n.net_due_vnd,-100);
    assert.equal((await settlement(tenant,next.resource_id)).net_due_vnd,snapshot.net_due_vnd);
    assert.equal((await invoice(tenant,bill.id)).outstanding_vnd,bill.outstanding_vnd);
  });
  await test('settlement finalization serializes with refunds, reversals, cash posting and invoice void',async()=>{
    const races=[
      async()=>rpc(owner,'record_deposit_entry',deposit(usage.id,'refund',100)),
      async(last)=>rpc(owner,'reverse_deposit_entry',reverseDeposit(last.resource_id)),
      async()=>{const bill=await invoice(owner,february.resource_id);return rpc(owner,'post_payment',receipt(bill.id,bill.version,1000));},
      async(last)=>rpc(owner,'reverse_payment',reverse(last.resource_id,last.version)),
      async()=>{const bill=await invoice(owner,marchDraft.resource_id);return rpc(owner,'void_invoice',{...invoiceInput(bill.id,bill.version),p_reason:'Synthetic review'});}
    ];
    let actionResult;
    for(const change of races){
      // Change a revision before proposing, including on the first iteration.
      await answer(owner,'record_deposit_entry',deposit(usage.id,'receipt',1));
      const prior=(await answer(owner,'list_settlements',tenancyId(usage.id))).items[0];
      const frozen=await propose(owner,usage.id,prior.revision_no);
      const [confirmation, mutation]=await Promise.all([rpc(tenant,'finalize_settlement',finalize(frozen)),change(actionResult)]);
      actionResult=expect(mutation);
      if(confirmation.status===409)expect(confirmation,409,'LEDGER_CHANGED');
      else expect(confirmation);
    }
    assert.equal((await checkout(tenant,usage.id)).final_billing.state,'billing_pending');
  });
  await test('scoped statistics distinguish live occupancy, plans, receipts, reversals and deposits',async()=>{
    await grant(owner,property,manager,1);
    const inventory=await stats(manager,property);
    assert.equal(inventory.finance,null);assert.ok(inventory.inventory.occupied_now_rooms>=1);
    expect(await rpc(manager,'property_stats',{p_property_id:otherProperty,p_from_on:today,p_to_on:atDay(1)}),404);
    await grant(owner,property,manager,4);
    const financeOnly=await stats(manager,property);assert.equal(financeOnly.inventory,null);
    const snapshot=await stats(owner,property);
    const input=await issue(owner,await draft(owner,primary.id,'2024-04-01'));
    const a=await evidence(tenant,input.resource_id,null,'begin_payment_proof');
    const claim=await answer(tenant,'submit_payment_claim',{...invoiceInput(input.resource_id,input.version),p_amount_vnd:900,p_proof_asset_id:a});
    assert.equal((await stats(owner,property)).finance.net_rental_receipts_vnd,snapshot.finance.net_rental_receipts_vnd);
    const p=await answer(owner,'post_payment',receipt(input.resource_id,claim.version,200));
    const deposited=await answer(owner,'record_deposit_entry',deposit(primary.id,'receipt',999));
    const counted=await stats(owner,property);
    assert.equal(counted.finance.net_rental_receipts_vnd,snapshot.finance.net_rental_receipts_vnd+200);
    assert.equal(counted.finance.deposit_balance_now_vnd,snapshot.finance.deposit_balance_now_vnd+999);
    // Seed a second synthetic receipt at yesterday's exact lower boundary.
    sql(`insert into private.payments(invoice_id,tenancy_id,client_receipt_id,recorded_by,amount_vnd,method,paid_at,posted_at)
      values('${input.resource_id}','${primary.id}',gen_random_uuid(),'${owner.id}',200,'cash',
        '${localIso(atDay(-1),'00:00:00')}','${localIso(atDay(-1),'00:00:00')}');`);
    assert.equal((await stats(owner,property,atDay(-1),today)).finance.net_rental_receipts_vnd,200);
    await answer(owner,'reverse_payment',reverse(p.resource_id,p.version));
    assert.equal((await stats(owner,property,today,atDay(1))).finance.net_rental_receipts_vnd,snapshot.finance.net_rental_receipts_vnd);
    await answer(owner,'reverse_deposit_entry',reverseDeposit(deposited.resource_id));
    await grant(owner,property,manager,1);
    expect(await rpc(manager,'get_settlement',{p_settlement_id:(await answer(owner,'list_settlements',tenancyId(usage.id))).items[0].id}),404);
  });
  await test('private invalidation, historical access and unresolved final billing archive guard',async()=>{
    const f=await makeTenancy('SIGNAL');
    const topic='user:'+tenant.id;const socket=await connect();
    assert.equal(await join(socket,topic,tenant),'ok');
    assert.equal(await join(await connect(),topic,outsider),'error');
    await answer(owner,'schedule_checkout',scheduleBody(f.id,1));
    const n=expect(await view(tenant,`my_notifications?resource_id=eq.${f.id}&kind=eq.tenancy_changed&limit=1`))[0];
    const event=await socket.wait(broadcast(topic,n.event_id));assert.ok(event);
    assert.deepEqual(Object.keys(event.payload.payload).sort(),['id','kind','version']);
    const scope=await read(owner,external.resource_id);
    const row=(await answer(owner,'list_rooms',{p_property_id:property})).items.find(item=>item.id===scope.room_id);
    expect(await rpc(owner,'archive_asset',{p_property_id:property,p_kind:'room',p_asset_id:row.id,p_expected_version:row.version,
      p_idempotency_key:key()}),409,'FINANCIAL_OBLIGATIONS_ACTIVE');
    expect(await rpc(outsider,'get_checkout',tenancyId(usage.id)),404);
    assert.equal((await checkout(tenant,usage.id)).status,'ended');
  });
  await test('settlement preparation cannot reopen obligations on an archived room',async()=>{
    const f=await makeTenancy('ARCHIVED-SETTLE',[],'2024-02-01','2024-03-01');
    const schedule=await answer(owner,'schedule_checkout',scheduleBody(f.id,1));
    const prepared=await answer(owner,'prepare_move_out',moveBody(f.id,schedule.schedule_id,schedule.version,localIso('2024-03-01')));
    const acknowledged=await answer(tenant,'confirm_move_out',confirmMove(f.id,prepared.proposal_id,prepared.version));
    await answer(owner,'confirm_move_out',confirmMove(f.id,prepared.proposal_id,acknowledged.version));
    const finalBill=await issue(owner,await draft(owner,f.id,'2024-02-01'));
    await answer(owner,'post_payment',receipt(finalBill.resource_id,finalBill.version,3000000));
    const row=(await answer(owner,'list_rooms',{p_property_id:property,p_limit:50})).items.find(item=>item.id===f.room);
    await answer(owner,'archive_asset',{p_property_id:property,p_kind:'room',p_asset_id:row.id,p_expected_version:row.version,
      p_idempotency_key:key()});
    expect(await rpc(owner,'propose_settlement',{...versioned(f.id,0),p_publish:true}),409,'INVALID_TRANSITION');
    assert.equal((await invoice(tenant,finalBill.resource_id)).payment_status,'paid');
  });
  await test('representative property inventory plan stays indexed across a larger unrelated property',async()=>{
    const otherInvoice=await issue(outsider,await draft(outsider,financeRoom.id,'2024-02-01'));
    const plan=JSON.parse(sql(`begin;
      insert into private.rooms(property_id,code,name,floor,room_type,capacity,area_m2,status,created_by)
      select '${otherProperty}','DB08P'||x,'Synthetic plan row',1,'studio',2,20,'active','${outsider.id}'
      from generate_series(1,800) x;
      insert into private.payments(invoice_id,tenancy_id,client_receipt_id,recorded_by,amount_vnd,method,paid_at)
      select '${otherInvoice.resource_id}','${financeRoom.id}',gen_random_uuid(),'${outsider.id}',1,'cash',clock_timestamp()
      from generate_series(1,800);
      analyze private.rooms;
      analyze private.payments;
      explain (analyze, format json, costs off, timing off, summary off)
      select count(*) filter(where exists(select 1 from private.tenancies t
        where t.room_id=r.id and t.status in ('active','ending'))),
        (select sum(p.amount_vnd) from private.tenancies t join private.payments p on p.tenancy_id=t.id
         where t.property_id='${property}' and p.posted_at>='${localIso(today,'00:00:00')}' and p.posted_at<'${localIso(atDay(1),'00:00:00')}')
      from private.rooms r where r.property_id='${property}' and r.status<>'archived';
      rollback;`))[0].Plan;
    const flatten=node=>[node,...(node.Plans??[]).flatMap(flatten)];
    const indexes=flatten(plan).map(node=>node['Index Name']).filter(Boolean);
    assert.ok(indexes.some(name=>name==='stats_property_room'||/^rooms?_/.test(name)));
    console.log('PLAN inventory indexes '+indexes.join(', '));
  });
  console.log(`PASS DB-08 ${passed} grouped API/Storage/Realtime assertions`);
}finally{
  for(const socket of sockets)socket.close();
  for(const id of houses){
    sql(`begin;
      update private.tenancies set status='ended' where property_id='${id}' and status in ('active','ending');
      update private.tenancies set status='canceled',cancel_reason='Synthetic cleanup' where property_id='${id}' and status in ('pending_terms','pending_handover');
      update private.room_allocations set state='released',released_at=clock_timestamp() where tenancy_id in
        (select id from private.tenancies where property_id='${id}') and state in ('held','confirmed');
      update private.properties set status='archived' where id='${id}' and status<>'archived';
      commit;`);
  }
  if(assets.length){
    expect(await request('/storage/v1/object/moderation-media',{admin:true,method:'DELETE',
      data:{prefixes:assets.flatMap(a=>[a.object_name,'ready/'+a.resource_id])}}));
    sql(`update private.media_assets set state='deleted' where id in(${assets.map(a=>`'${a.resource_id}'`).join(',')});`);
  }
  for(const actor of actors){
    if(actor.id)sql(`update private.notification_outbox o set state='terminal',claim_until=null,lease_id=null,last_error_code='no_installations'
      from private.notifications n where n.id=o.notification_id and n.account_id='${actor.id}' and o.state in ('pending','leased');`);
    sql(`update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id='${actor.auth}';`);
    const response=await request('/auth/v1/admin/users/'+actor.auth,{admin:true,method:'DELETE'});
    assert.ok([200,204,404].includes(response.status),'Synthetic Auth cleanup');
  }
}
