import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { spawnSync } from 'node:child_process';

const settings=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,''));
assert.match(settings.url,/^http:\/\/127\.0\.0\.1:(56231|56331|56431|56531|56631|56731|56831|56931)$/);
assert.match(settings.container,/^supabase_db_rentora-db0[6789]-[abde]$/);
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
const rpc=(actor,name,data={},admin=false)=>request('/rest/v1/rpc/'+name,{actor,data,api:true,admin});
const view=(actor,path)=>request('/rest/v1/'+path,{actor,api:true});
async function test(name,run){await run();passed++;console.log('PASS '+name);}
async function makeActor() {
  const email=`db06-${key()}@example.test`,password=`${key()}!8Q`;
  const user=expect(await request('/auth/v1/admin/users',{admin:true,data:{email,password,email_confirm:true}}));
  const actor={auth:user.id,email};actors.push(actor);
  actor.token=expect(await request('/auth/v1/token?grant_type=password',{data:{email,password}})).access_token;
  actor.id=expect(await view(actor,'me'))[0].account_id;
  return actor;
}
async function house(actor){
  const id=expect(await rpc(actor,'create_property',{p_name:'Synthetic DB06 property',p_area_code:'db06_area',p_address_exact:'Synthetic exact address',p_idempotency_key:key()})).resource_id;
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
const worker=async(name,data)=>expect(await rpc(null,name,data,true));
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

async function listingFixture(owner,property,roomId){
  const id=key();
  sql(`insert into private.listings(id,property_id,room_id,created_by,title,description,rent_vnd,deposit_vnd,status,published_at,expires_at,content_hash)
       values('${id}','${property}','${roomId}','${owner.id}','Synthetic contact listing','Synthetic',1000000,0,
        'published',statement_timestamp(),statement_timestamp()+interval '1 day',extensions.digest('synthetic','sha256'));`);
  return id;
}

const tenancyId=id=>({p_tenancy_id:id});
const versioned=(id,version,k=key())=>({...tenancyId(id),p_expected_version:version,p_idempotency_key:k});
const read=(actor,id)=>answer(actor,'get_tenancy',tenancyId(id));
const propertyToday=sql("select (clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date;");
const day=days=>new Date(Date.parse(propertyToday)+days*86400000).toISOString().slice(0,10);
const contactBody=(houseId,email=null)=>({p_property_id:houseId,p_contact_id:null,p_name:'Synthetic external',p_phone:null,
  p_email:email,p_expected_version:0,p_idempotency_key:key()});
const startBody=(property,roomId,requestId,contactId,from=0,to=5)=>({p_property_id:property,p_room_id:roomId,p_request_id:requestId,
  p_contact_id:contactId,p_start_on:day(from),p_end_on:day(to),p_idempotency_key:key()});
const offer=(actor,id,version,extra={})=>answer(actor,'offer_agreement',{...versioned(id,version),p_rent_vnd:3000000,p_deposit_vnd:1500000,
  p_billing_day:5,p_fee_terms:{schema_version:1,items:[]},p_terms_note:'Synthetic terms',...extra});
const agreementBody=(agreement,ver,k=key())=>({p_agreement_version_id:agreement.agreement_id,p_terms_hash:agreement.terms_hash,
  p_expected_version:ver,p_idempotency_key:k});
const draftMove=(id,version,when=new Date(Date.now()-5000).toISOString())=>({...versioned(id,version),p_effective_at:when,
  p_checklist_complete:true,p_electricity:12.125,p_water:7});
const confirmBody=(i,proposal,version,asset=null,k=key())=>({...versioned(i,version,k),p_handover_id:proposal.handover_id,p_evidence_asset_id:asset});
const archiveBody=(p,r,version)=>({p_property_id:p,p_kind:'room',p_asset_id:r,p_expected_version:version,p_idempotency_key:key()});
const bodyOfInvite=(item,action,version=item.version)=>({...versioned(item.resource_id,version),p_action:action});
const token=()=>randomBytes(32).toString('hex');
const hashToken=value=>createHash('sha256').update(value).digest('hex');
const shellId=id=>{assert.match(id,/^[a-f0-9-]{36}$/);return id;};
const totals=()=>sql(`select row((select count(*) from private.tenancies),(select count(*) from private.room_allocations),
  (select count(*) from private.audit_events),(select count(*) from private.operation_keys),(select count(*) from private.notifications),
  (select count(*) from private.notification_outbox),(select count(*) from private.meter_readings),
  (select count(*) from private.handover_confirmations))::text;`);
async function simulateCommitFailure(run){
  sql(`create function private.db06_test_abort() returns trigger language plpgsql set search_path='' as
    $$ begin raise exception using errcode='PT409',message='SYNTHETIC_ROLLBACK'; end $$;
    create constraint trigger db06_test_abort after insert on private.notification_outbox deferrable initially deferred
    for each row execute function private.db06_test_abort();`);
  try { await run(); }
  finally { sql('drop trigger db06_test_abort on private.notification_outbox;drop function private.db06_test_abort();'); }
}
async function approved(actor,host,listing){
  const r=await answer(actor,'submit_rental_request',{p_listing_id:listing,p_desired_start_on:day(0),p_occupants:1,p_idempotency_key:key()});
  return answer(host,'decide_rental_request',{p_request_id:r.resource_id,p_action:'approve',p_expected_version:r.version,p_idempotency_key:key()});
}
const rpcEvidence=(actor,name,id)=>request('/functions/v1/'+name,{actor,data:{asset_id:id}});
function evidencePdf(){
  let result='%PDF-1.4\n';const offsets=[];
  const objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] >>'];
  for(const [i,obj] of objects.entries()){offsets.push(result.length);result+=`${i+1} 0 obj\n${obj}\nendobj\n`;}
  const xref=result.length;
  return Buffer.from(result+`xref\n0 4\n0000000000 65535 f \n${offsets.map(n=>`${String(n).padStart(10,'0')} 00000 n \n`).join('')}trailer\n<< /Root 1 0 R /Size 4 >>\nstartxref\n${xref}\n%%EOF\n`);
}
async function evidence(actor,id,purpose){
  const bytes=evidencePdf();
  const asset=await answer(actor,'begin_tenancy_evidence',{...tenancyId(id),p_purpose:purpose,p_mime:'application/pdf',p_bytes:bytes.length,p_idempotency_key:key()});
  assets.push(asset);
  expect(await request(`/storage/v1/object/${asset.bucket_id}/${asset.object_name}`,{actor,body:bytes,headers:{'Content-Type':'application/pdf'}}));
  assert.equal(expect(await rpcEvidence(actor,'finalize-media',asset.resource_id)).status,'ready');
  return asset.resource_id;
}
function auditCount(k){
  return sql(`select count(*) from private.audit_events where correlation_id='${shellId(k)}';`);
}
let owner,renter,other,manager,outsider,property,foreignProperty,roomId,listing,first,adjacent,tenant,tenantNext;
let firstApproved,foreignContact,contact,heldExternal,inviteTenant,evidenceExternal,agreement;

try{
  sql("insert into private.areas(code,name) values('db06_area','Synthetic tenancy area') on conflict do nothing;");
  [owner,renter,other,manager,outsider]=await Promise.all(Array.from({length:5},()=>makeActor()));
  property=await house(owner); foreignProperty=await house(outsider);
  roomId=await room(owner,property,'LEASE');
  listing=await listingFixture(owner,property,roomId);
  contact=await answer(owner,'save_external_contact',contactBody(property));
  foreignContact=await answer(outsider,'save_external_contact',contactBody(foreignProperty));

  await test('G02 eight capability combinations, anonymous and property/contact boundaries',async()=>{
    for(let mask=0;mask<8;mask++){
      await grant(owner,property,manager,mask);
      expect(await rpc(manager,'list_external_contacts',{p_property_id:property}),mask&1?200:404);
      expect(await rpc(manager,'list_tenancies',{p_property_id:property}),mask&1?200:404);
      expect(await rpc(manager,'list_external_contacts',{p_property_id:foreignProperty}),404);
    }
    expect(await rpc(null,'list_tenancies',{}),401);
    expect(await rpc(owner,'start_tenancy',startBody(property,roomId,null,foreignContact.resource_id)),404);
    sql(`insert into private.tenancies(property_id,room_id,external_contact_id)
      values('${property}','${roomId}','${foreignContact.resource_id}');`,'23503');
    sql(`insert into private.tenancies(property_id,room_id,external_contact_id)
      values('${foreignProperty}','${roomId}','${foreignContact.resource_id}');`,'23503');
    expect(await rpc(manager,'set_tenancy_invite_digest',{p_invite_id:key(),p_digest:'0'.repeat(64)}),403);
  });
  await test('same-room concurrent start and failed hold leaves request approved',async()=>{
    const [a,b]=await Promise.all([approved(renter,owner,listing),approved(other,owner,listing)]);
    const starts=[startBody(property,roomId,a.resource_id,null),startBody(property,roomId,b.resource_id,null)];
    const race=await Promise.all(starts.map(body=>rpc(owner,'start_tenancy',body)));
    assert.deepEqual(race.map(response=>response.status).sort(),[200,409]);
    const winner=race.findIndex(response=>response.status===200),loser=1-winner;
    expect(race[loser],409,'ALLOCATION_OVERLAP');
    first=race[winner].data; tenant=[renter,other][winner]; tenantNext=[renter,other][loser];
    firstApproved=[a,b][winner].resource_id;
    const failed=[a,b][loser];
    assert.equal((await answer(tenantNext,'get_rental_request',{p_request_id:failed.resource_id})).status,'approved');
    assert.equal((await answer(tenant,'get_rental_request',{p_request_id:firstApproved})).status,'converted');
    assert.equal((await answer(owner,'start_tenancy',starts[winner])).replayed,true);
    expect(await rpc(owner,'start_tenancy',{...starts[winner],p_idempotency_key:key()}),409,'REQUEST_UNAVAILABLE');
    assert.equal(auditCount(starts[winner].p_idempotency_key),'1');
    assert.equal(auditCount(starts[loser].p_idempotency_key),'0');
    expect(await rpc(outsider,'get_tenancy',tenancyId(first.resource_id)),404);
    assert.equal((await read(tenant,first.resource_id)).source_request_id,firstApproved);
    adjacent=await answer(owner,'start_tenancy',startBody(property,roomId,failed.resource_id,null,5,12));
    assert.equal((await read(tenantNext,adjacent.resource_id)).hold.start_on,day(5));
    sql(`begin;with fixture as (
      insert into private.tenancies(property_id,room_id,external_contact_id) values('${property}','${roomId}','${contact.resource_id}') returning id
    ) insert into private.room_allocations(tenancy_id,room_id,start_on,end_on,hold_expires_at)
      select id,'${roomId}','${day(1)}','${day(2)}',clock_timestamp()+interval '1 hour' from fixture;rollback;`,'23P01');
  });
  await test('deferred exception rolls back conversion, hold, audit and event before safe retry',async()=>{
    const r=await room(owner,property,'ROLLBACK');const l=await listingFixture(owner,property,r);
    const request=await approved(renter,owner,l);const input=startBody(property,r,request.resource_id,null);
    const before=totals();
    await simulateCommitFailure(async()=>{
      expect(await rpc(owner,'start_tenancy',input),409,'SYNTHETIC_ROLLBACK');
      assert.equal(totals(),before);
      assert.equal((await answer(renter,'get_rental_request',{p_request_id:request.resource_id})).status,'approved');
    });
    const retried=await answer(owner,'start_tenancy',input);
    assert.equal((await answer(owner,'start_tenancy',input)).resource_id,retried.resource_id);
    assert.equal(auditCount(input.p_idempotency_key),'1');
    assert.equal(sql(`select count(*) from private.notifications where resource_id='${retried.resource_id}';`),'1');
    await answer(owner,'cancel_pre_handover',{...versioned(retried.resource_id,retried.version),p_reason:'Synthetic cancel'});
    assert.equal((await read(renter,retried.resource_id)).hold.state,'released');
  });
  await test('server hold deadline, release, same-tenancy rehold and stale offer history',async()=>{
    const old=await offer(owner,first.resource_id,first.version);
    sql(`update private.room_allocations set hold_expires_at=clock_timestamp() where id='${first.hold_id}';`);
    expect(await rpc(tenant,'accept_agreement',agreementBody(old,old.version)),409,'HOLD_UNAVAILABLE');
    assert.equal((await read(tenant,first.resource_id)).hold.state,'expired');
    assert.equal(await worker('expire_tenancy_holds',{p_property_id:property,p_room_id:roomId}),1);
    assert.equal(await worker('expire_tenancy_holds',{p_property_id:property,p_room_id:roomId}),0);
    assert.equal(sql(`select count(*) from private.audit_events where correlation_id='${first.hold_id}' and action='expire_tenancy_holds';`),'1');
    const fresh=await answer(owner,'rehold_tenancy',{...versioned(first.resource_id,old.version),p_start_on:day(0),p_end_on:day(5)});
    assert.equal(fresh.resource_id,first.resource_id);assert.notEqual(fresh.hold_id,first.hold_id);
    expect(await rpc(tenant,'accept_agreement',agreementBody(old,fresh.version)),409,'OFFER_UNAVAILABLE');
    const released=await answer(owner,'release_tenancy_hold',versioned(first.resource_id,fresh.version));
    assert.equal((await read(tenant,first.resource_id)).hold.state,'released');
    first=await answer(owner,'rehold_tenancy',{...versioned(first.resource_id,released.version),p_start_on:day(0),p_end_on:day(5)});
    const seconds=Number(sql(`select trunc(extract(epoch from hold_expires_at-created_at)) from private.room_allocations where id='${first.hold_id}';`));
    assert.ok(seconds>=86399&&seconds<=86400,'Configured 24-hour hold');
  });
  await test('immutable terms, actor/hash binding, concurrent acceptance and confirmed expiry immunity',async()=>{
    agreement=await offer(owner,first.resource_id,first.version);
    const input=agreementBody(agreement,agreement.version);
    expect(await rpc(outsider,'accept_agreement',input),404);
    expect(await rpc(owner,'decline_agreement',input),403);
    expect(await rpc(tenant,'accept_agreement',{...input,p_terms_hash:'0'.repeat(64)}),409,'TERMS_MISMATCH');
    expect(await rpc(tenant,'accept_agreement',{...input,p_side:'host'}),404);
    sql(`update private.agreement_versions set rent_vnd=1 where id='${agreement.agreement_id}';`,'23514');
    const race=await Promise.all([rpc(owner,'accept_agreement',input),rpc(tenant,'accept_agreement',input)]);
    assert.deepEqual(race.map(x=>x.status).sort(),[200,409]);
    const loser=race[0].status===200?tenant:owner;
    const winner=race.find(x=>x.status===200).data;
    const final=await answer(loser,'accept_agreement',agreementBody(agreement,winner.version));
    assert.equal(final.status,'pending_handover');
    const page=await answer(tenant,'list_tenancy_agreements',tenancyId(first.resource_id));
    assert.equal(page.items[0].status,'accepted');assert.equal(page.items[0].acceptances.length,2);
    sql(`delete from private.agreement_acceptances where agreement_version_id='${agreement.agreement_id}';`,'23514');
    sql(`update private.room_allocations set hold_expires_at=clock_timestamp()-interval '1 hour' where id='${first.hold_id}';`);
    assert.equal(await worker('expire_tenancy_holds',{p_property_id:property,p_room_id:roomId}),0);
    assert.equal((await read(tenant,first.resource_id)).hold.state,'confirmed');
    first={...first,version:final.version};
  });
  await test('linked two-party handover rejects incomplete, superseded and wrong-version data',async()=>{
    const invalid=draftMove(first.resource_id,first.version);
    expect(await rpc(owner,'prepare_move_in',{...invalid,p_checklist_complete:false}),422);
    expect(await rpc(owner,'prepare_move_in',{...invalid,p_water:null}),422);
    const initial=await answer(owner,'prepare_move_in',invalid);
    const accepted=await answer(tenant,'confirm_handover',confirmBody(first.resource_id,initial,initial.version));
    assert.equal(accepted.status,'pending_handover');
    const updated=await answer(owner,'prepare_move_in',draftMove(first.resource_id,accepted.version));
    expect(await rpc(owner,'confirm_handover',confirmBody(first.resource_id,initial,updated.version)),409,'HANDOVER_UNAVAILABLE');
    expect(await rpc(owner,'confirm_handover',confirmBody(first.resource_id,updated,initial.version)),409,'VERSION_CONFLICT');
    expect(await rpc(outsider,'confirm_handover',confirmBody(first.resource_id,updated,updated.version)),404);
    const hostAck=await answer(manager,'confirm_handover',confirmBody(first.resource_id,updated,updated.version));
    await grant(owner,property,manager,0,false);
    expect(await rpc(tenant,'confirm_handover',confirmBody(first.resource_id,updated,hostAck.version)),409,'HANDOVER_PARTY_CHANGED');
    await grant(owner,property,manager,7);
    const replacement=await answer(owner,'prepare_move_in',draftMove(first.resource_id,hostAck.version));
    const firstParty=await answer(tenant,'confirm_handover',confirmBody(first.resource_id,replacement,replacement.version));
    assert.equal(firstParty.activated,false);
    first={...first,version:firstParty.version,proposal:replacement};
  });
  await test('activation rollback and concurrent archive preserve occupancy and both readings',async()=>{
    const input=confirmBody(first.resource_id,first.proposal,first.version);
    const before=totals();
    await simulateCommitFailure(async()=>{
      expect(await rpc(owner,'confirm_handover',input),409,'SYNTHETIC_ROLLBACK');
      assert.equal(totals(),before);
      assert.equal((await read(tenant,first.resource_id)).status,'pending_handover');
    });
    const roomRow=(await answer(owner,'list_rooms',{p_property_id:property})).items.find(item=>item.id===roomId);
    const [activation,archive]=await Promise.all([rpc(owner,'confirm_handover',input),rpc(owner,'archive_asset',archiveBody(property,roomId,roomRow.version))]);
    first={...first,...expect(activation)};
    expect(archive,409,'ROOM_ALLOCATION_ACTIVE');
    assert.equal(first.status,'active');
    assert.equal((await answer(owner,'confirm_handover',input)).replayed,true);
    assert.equal(sql(`select count(*) from private.tenancy_initial_readings where tenancy_id='${first.resource_id}';`),'2');
    assert.equal(auditCount(input.p_idempotency_key),'1');
  });
  await test('overstay denies next handover despite adjacent confirmed ranges',async()=>{
    // Move the synthetic calendar boundary to today while leaving the first
    // tenancy active. The new confirmed stay then starts on a valid date.
    sql(`begin;
      update private.room_allocations set start_on='${day(-5)}',end_on='${day(0)}' where id='${first.hold_id}';
      update private.room_allocations set start_on='${day(0)}',end_on='${day(7)}' where id='${adjacent.hold_id}';
      commit;`);
    assert.equal((await read(tenant,first.resource_id)).hold.end_on,day(0));
    const next=await offer(owner,adjacent.resource_id,adjacent.version);
    const host=await answer(owner,'accept_agreement',agreementBody(next,next.version));
    const renterAcceptance=await answer(tenantNext,'accept_agreement',agreementBody(next,host.version));
    const proposal=await answer(owner,'prepare_move_in',draftMove(adjacent.resource_id,renterAcceptance.version));
    const accepted=await answer(tenantNext,'confirm_handover',confirmBody(adjacent.resource_id,proposal,proposal.version));
    expect(await rpc(owner,'confirm_handover',confirmBody(adjacent.resource_id,proposal,accepted.version)),409,'ROOM_STILL_OCCUPIED');
    assert.equal(sql(`select count(*) from private.tenancy_initial_readings where tenancy_id='${adjacent.resource_id}';`),'0');
    assert.equal((await read(tenantNext,adjacent.resource_id)).status,'pending_handover');
  });
  await test('invite recipient current Auth email, revocation, expiry and one-time concurrent claim',async()=>{
    const r=await room(owner,property,'INVITE');
    const c=await answer(owner,'save_external_contact',contactBody(property,outsider.email));
    inviteTenant=await answer(owner,'start_tenancy',startBody(property,r,null,c.resource_id));
    expect(await rpc(outsider,'get_tenancy',tenancyId(inviteTenant.resource_id)),404);
    const issue=await answer(owner,'invite_tenancy_link',bodyOfInvite(inviteTenant,'issue'));
    const a=token(),b=token(),fresh=token();
    const bind=async(issued,value)=>worker('set_tenancy_invite_digest',{p_invite_id:issued.invite_id,p_digest:hashToken(value)});
    const claim=(recipient,value,k=key())=>rpc(recipient,'claim_tenancy_invite',{p_token:value,p_idempotency_key:k});
    assert.equal(await bind(issue,a),true);assert.equal(await bind(issue,a),false);
    expect(await claim(other,a),404);
    const revoked=await answer(owner,'invite_tenancy_link',bodyOfInvite(issue,'revoke'));
    expect(await claim(outsider,a),404);
    const reissued=await answer(owner,'invite_tenancy_link',bodyOfInvite(revoked,'reissue'));
    assert.equal(await bind(reissued,b),true);
    sql(`update private.tenancy_invitations set created_at=clock_timestamp()-interval '1 hour',expires_at=clock_timestamp() where id='${reissued.invite_id}';`);
    expect(await claim(outsider,b),404);
    const live=await answer(owner,'invite_tenancy_link',bodyOfInvite(reissued,'reissue'));
    assert.equal(await bind(live,fresh),true);
    sql(`update auth.users set email='db06-changed-${outsider.auth}@example.test' where id='${outsider.auth}';`);
    expect(await claim(outsider,fresh),404);
    assert.match(outsider.email,/^db06-[a-f0-9-]+@example\.test$/);
    sql(`update auth.users set email='${outsider.email}' where id='${outsider.auth}';`);
    const keys=[key(),key()];
    const results=await Promise.all(keys.map(k=>claim(outsider,fresh,k)));
    assert.deepEqual(results.map(x=>x.status).sort(),[200,404]);
    const winner=results.findIndex(item=>item.status===200);
    assert.equal(expect(await claim(outsider,fresh,keys[winner])).replayed,true);
    const linked=await read(outsider,inviteTenant.resource_id);
    assert.equal(linked.linked,true);assert.equal(linked.external_contact_id,null);
    assert.equal(sql(`select count(*) from private.tenancy_invitations where tenancy_id='${inviteTenant.resource_id}' and accepted_at is not null;`),'1');
  });
  await test('external agreement and handover require distinct ready evidence for the exact tenancy',async()=>{
    const r=await room(owner,property,'EXTERNAL');
    heldExternal=await answer(owner,'start_tenancy',startBody(property,r,null,contact.resource_id));
    const foreign=await evidence(owner,inviteTenant.resource_id,'agreement_evidence');
    evidenceExternal=await evidence(owner,heldExternal.resource_id,'agreement_evidence');
    expect(await rpcEvidence(owner,'get-media-url',evidenceExternal),404);
    const externalTerms=await offer(owner,heldExternal.resource_id,heldExternal.version);
    const confirmedHost=await answer(owner,'accept_agreement',agreementBody(externalTerms,externalTerms.version));
    const e={...agreementBody(externalTerms,confirmedHost.version),p_evidence_asset_id:foreign};
    expect(await rpc(owner,'record_external_acceptance',e),422,'INVALID_ATTACHMENT');
    const accepted=await answer(owner,'record_external_acceptance',{...e,p_evidence_asset_id:evidenceExternal});
    assert.equal(accepted.status,'pending_handover');
    const scoped=expect(await rpcEvidence(owner,'get-media-url',evidenceExternal));
    assert.equal((await request(scoped.path)).status,200);
    expect(await rpcEvidence(renter,'get-media-url',evidenceExternal),404);
    assert.equal((await answer(owner,'list_tenancy_agreements',tenancyId(heldExternal.resource_id))).items[0].acceptances[1].method,'recorded_external');
    const proposal=await answer(owner,'prepare_move_in',draftMove(heldExternal.resource_id,accepted.version));
    expect(await rpc(owner,'confirm_handover',confirmBody(heldExternal.resource_id,proposal,proposal.version,evidenceExternal)),422,'INVALID_ATTACHMENT');
    const handoverEvidence=await evidence(owner,heldExternal.resource_id,'handover_evidence');
    const finished=await answer(owner,'confirm_handover',confirmBody(heldExternal.resource_id,proposal,proposal.version,handoverEvidence));
    assert.equal(finished.status,'active');
    const observed=await read(owner,heldExternal.resource_id);
    assert.equal(observed.move_in.confirmations[0].method,'recorded_external');
    assert.equal(observed.move_in.confirmations[0].evidence_asset_id,handoverEvidence);
  });
  await test('old JWT revocation blocks read, command replay and mint',async()=>{
    const r=await room(owner,property,'REVOKE');
    const input=startBody(property,r,null,contact.resource_id);
    const item=await answer(manager,'start_tenancy',input);
    assert.equal(expect(await rpcEvidence(manager,'get-media-url',evidenceExternal)).expires_in,60);
    await grant(owner,property,manager,0,false);
    expect(await rpc(manager,'get_tenancy',tenancyId(item.resource_id)),404);
    expect(await rpc(manager,'start_tenancy',input),404);
    expect(await rpcEvidence(manager,'get-media-url',evidenceExternal),404);
    const body={...versioned(item.resource_id,item.version),p_reason:'Synthetic test'};
    assert.equal((await answer(owner,'cancel_pre_handover',body)).status,'canceled');
  });
  await test('tenancy inbox, worker delivery and private minimal Realtime invalidation',async()=>{
    const r=await room(owner,property,'SIGNAL');const l=await listingFixture(owner,property,r);
    const request=await approved(renter,owner,l);
    const socket=await connect();const topic='user:'+renter.id;
    assert.equal(await join(socket,topic,renter),'ok');
    assert.equal(await join(await connect(),topic,outsider),'error');
    const installation={p_installation_id:key(),p_app_variant:'debug',p_fcm_token:'synthetic:'+key(),p_idempotency_key:key()};
    const binding=await answer(renter,'register_installation',installation);
    const t=await answer(owner,'start_tenancy',startBody(property,r,request.resource_id,null));
    const n=expect(await view(renter,`my_notifications?resource_id=eq.${t.resource_id}`))[0];
    assert.equal(n.kind,'tenancy_changed');assert.equal(n.resource_kind,'tenancy');
    assert.deepEqual(expect(await view(outsider,`my_notifications?resource_id=eq.${t.resource_id}`)),[]);
    const frame=await socket.wait(broadcast(topic,n.event_id));
    assert.ok(frame,'Tenancy invalidation received');
    assert.deepEqual(Object.keys(frame.payload.payload).sort(),['id','kind','version']);
    sql(`update private.notification_outbox set available_at='1900-01-01' where notification_id='${n.id}';`);
    const batches=await worker('claim_notification_outbox',{p_limit:100});
    const job=batches.find(candidate=>candidate.notification_id===n.id);assert.ok(job);
    const delivery=await worker('get_notification_delivery',{p_outbox_id:job.id,p_lease_id:job.lease_id,p_app_variant:'debug'});
    assert.equal(delivery[0]?.event_id,n.event_id);
    await answer(renter,'revoke_installation',{p_installation_id:installation.p_installation_id,p_app_variant:'debug',
      p_expected_generation:binding.version,p_idempotency_key:key()});
  });
  console.log(`PASS DB-06 ${passed} grouped API/Storage/Realtime assertions`);
}finally{
  for(const socket of sockets)socket.close();
  for(const id of houses){
    sql(`begin;
      update private.tenancies set status='ended' where property_id='${id}' and status in ('active','ending');
      update private.tenancies set status='canceled',cancel_reason='Synthetic fixture cleanup' where property_id='${id}' and status in ('pending_terms','pending_handover');
      update private.room_allocations set state='released',released_at=clock_timestamp()
        where tenancy_id in (select id from private.tenancies where property_id='${id}') and state in ('held','confirmed');
      update private.tenancy_invitations set revoked_at=clock_timestamp()
        where tenancy_id in (select id from private.tenancies where property_id='${id}') and revoked_at is null and accepted_at is null;
      update private.properties set status='archived' where id='${id}' and status<>'archived';
      commit;`);
  }
  if(assets.length){
    expect(await request('/storage/v1/object/moderation-media',{admin:true,method:'DELETE',
      data:{prefixes:assets.flatMap(asset=>[asset.object_name,'ready/'+asset.resource_id])}}));
    sql(`update private.media_assets set state='deleted' where id in(${assets.map(asset=>`'${asset.resource_id}'`).join(',')});`);
  }
  for(const actor of actors){
    if(actor.id)sql(`update private.notification_outbox o set state='terminal',claim_until=null,lease_id=null,last_error_code='no_installations'
      from private.notifications n where n.id=o.notification_id and n.account_id='${actor.id}' and o.state in ('pending','leased');
      update private.device_installations set revoked_at=clock_timestamp(),generation=generation+1,fcm_token=null,token_fingerprint=null
      where account_id='${actor.id}' and revoked_at is null;`);
    sql(`update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id='${actor.auth}';`);
    const response=await request('/auth/v1/admin/users/'+actor.auth,{admin:true,method:'DELETE'});
    assert.ok([200,204,404].includes(response.status),'Synthetic Auth cleanup');
  }
}
