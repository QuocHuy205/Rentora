import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createHmac, randomUUID } from 'node:crypto';
import { spawnSync } from 'node:child_process';

const settings=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,''));
assert.match(settings.url,/^http:\/\/127\.0\.0\.1:(56031|56131|56231|56331|56431|56531|56631|56731|56831|56931)$/);
assert.match(settings.container,/^supabase_db_rentora-db0[56789]-[abde]$/);
const actors=[], houses=[];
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
  const email=`db05-${key()}@example.test`,password=`${key()}!8Q`;
  const user=expect(await request('/auth/v1/admin/users',{admin:true,data:{email,password,email_confirm:true}}));
  const actor={auth:user.id};actors.push(actor);
  actor.token=expect(await request('/auth/v1/token?grant_type=password',{data:{email,password}})).access_token;
  actor.id=expect(await view(actor,'me'))[0].account_id;
  return actor;
}
const claims=actor=>JSON.parse(Buffer.from(actor.token.split('.')[1],'base64url'));
async function stepUp(actor){
  const factor=expect(await request('/auth/v1/factors',{actor,data:{factor_type:'totp',friendly_name:'DB05 synthetic'}}));
  let bits='';for(const char of factor.totp.secret.replace(/=/g,''))bits+='ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(char).toString(2).padStart(5,'0');
  const factorKey=Buffer.from(bits.match(/.{8}/g).map(group=>parseInt(group,2)));
  const challenge=expect(await request(`/auth/v1/factors/${factor.id}/challenge`,{actor,data:{}}));
  const counter=Buffer.alloc(8);counter.writeBigUInt64BE(BigInt(Math.floor(Date.now()/30000)));
  const hash=createHmac('sha1',factorKey).update(counter).digest();
  const code=String((hash.readUInt32BE(hash[19]&15)&0x7fffffff)%1000000).padStart(6,'0');
  actor.token=expect(await request(`/auth/v1/factors/${factor.id}/verify`,{actor,data:{challenge_id:challenge.id,code}})).access_token;
  assert.equal(claims(actor).aal,'aal2');
}
function propertyScope(actor,house) {
  sql(`insert into private.system_role_assignments(account_id,role) values('${actor.id}','moderator') on conflict do nothing;
    insert into private.moderation_scopes(account_id,property_id) values('${actor.id}','${house}') on conflict do nothing;`);
}
async function house(actor){
  const id=expect(await rpc(actor,'create_property',{p_name:'Synthetic DB05 property',p_area_code:'db05_area',p_address_exact:'Synthetic exact address',p_idempotency_key:key()})).resource_id;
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
const threadKey=id=>({p_conversation_id:id});
const send=(id,text='Synthetic message',client=key())=>({...threadKey(id),p_text:text,p_client_message_id:client});
const at=minutes=>new Date(Date.now()+minutes*60000).toISOString();
const iso=ms=>new Date(ms).toISOString();
const rentalInput=(listing,k=key())=>({p_listing_id:listing,p_desired_start_on:at(14400).slice(0,10),p_occupants:1,p_idempotency_key:k});
const decide=(id,action='approve',version=1)=>({p_request_id:id,p_expected_version:version,p_idempotency_key:key(),...(action?{p_action:action}:{})});
const leaseArgs=job=>({p_outbox_id:job.id,p_lease_id:job.lease_id});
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
let owner,renter,other,manager,finance,moderator,property,roomId,listing,thread,firstMessage,secondMessage,report;
const futureStart=Date.now()+3600000;
const offer=async(actor,start,end,appointment,version=0,share=false,k=key())=>answer(actor,'offer_viewing_slot',{
  p_starts_at:iso(start),p_ends_at:iso(end),p_expected_version:version,p_idempotency_key:k,p_share_exact_address:share,
  ...(appointment?{p_appointment_id:appointment}:{p_listing_id:listing}),
});
const acceptArgs=(a,share)=>({p_appointment_id:a.resource_id,p_proposed_slot_id:a.slot_id,
  p_expected_version:a.version,p_idempotency_key:key(),...(share==null?{}:{p_share_exact_address:share})});
const viewing=id=>({p_appointment_id:id});
const openBody=(id=listing)=>({p_listing_id:id,p_idempotency_key:key()});
const arrivals=[];

try {
  sql("insert into private.areas(code,name) values('db05_area','Synthetic DB05 area') on conflict do nothing;");
  [owner,renter,other,manager,finance,moderator]=await Promise.all(Array.from({length:6},()=>makeActor()));
  property=await house(owner); roomId=await room(owner,property,'R01'); listing=await listingFixture(owner,property,roomId);
  const foreignProperty=await house(other);
  await grant(owner,property,manager,2);
  await grant(owner,property,finance,4);
  propertyScope(moderator,property);

  await test('conversation origin, scope, capability and replay',async()=>{
    const body=openBody();
    const open=await answer(renter,'open_conversation',body);thread=open.resource_id;
    assert.equal((await answer(renter,'open_conversation',body)).replayed,true);
    assert.equal((await answer(renter,'open_conversation',openBody())).resource_id,thread);
    expect(await rpc(owner,'open_conversation',openBody()),403);
    expect(await rpc(manager,'open_conversation',openBody()),403);
    expect(await rpc(null,'open_conversation',openBody()),401,'42501');
    expect(await rpc(other,'get_conversation_messages',threadKey(thread)),404);
    expect(await rpc(manager,'get_conversation_messages',threadKey(thread)),404);
    expect(await rpc(finance,'list_viewings',{p_property_id:property}),404);
    expect(await rpc(manager,'list_viewings',{p_property_id:foreignProperty}),404);
    assert.equal((await answer(owner,'list_my_conversations',{})).items[0].id,thread);
    assert.equal(expect(await view(owner,'my_conversations'))[0].id,thread);
    assert.deepEqual(expect(await view(other,'my_conversations')),[]);
    assert.equal((await answer(other,'list_my_conversations',{})).items.length,0);
  });
  await test('concurrent sequence allocation and duplicate message IDs',async()=>{
    const a=send(thread,'Synthetic first'),b=send(thread,'Synthetic second');
    const results=await Promise.all([answer(renter,'send_message',a),answer(renter,'send_message',a),answer(owner,'send_message',b)]);
    assert.equal(results[0].id,results[1].id);
    assert.equal(results.filter(item=>item.replayed).length,1);
    assert.deepEqual([...new Set(results.map(item=>item.seq))].sort(),[1,2]);
    firstMessage=results[0];secondMessage=results[2];
    expect(await rpc(renter,'send_message',{...a,p_text:'Different synthetic body'}),409,'IDEMPOTENCY_MISMATCH');
    assert.equal(sql(`select count(*) from private.notifications where event_id in ('${firstMessage.id}','${secondMessage.id}');`),'2');
  });
  await test('before/after catch-up and monotone committed read cursor',async()=>{
    const after=await answer(renter,'get_conversation_messages',{...threadKey(thread),p_after_seq:0,p_limit:1});
    const before=await answer(owner,'get_conversation_messages',{...threadKey(thread),p_before_seq:2});
    assert.equal(after.items[0].seq,1);assert.equal(before.items[0].seq,1);
    assert.equal((await answer(renter,'get_conversation_messages',{...threadKey(thread),p_after_seq:after.next_after_seq})).items[0].seq,2);
    const cursors=await Promise.all([answer(owner,'mark_conversation_read',{...threadKey(thread),p_last_seen_seq:2}),
      answer(owner,'mark_conversation_read',{...threadKey(thread),p_last_seen_seq:1})]);
    assert.equal(cursors[0],2);
    assert.equal(await answer(owner,'mark_conversation_read',{...threadKey(thread),p_last_seen_seq:0}),2);
    expect(await rpc(owner,'mark_conversation_read',{...threadKey(thread),p_last_seen_seq:3}),422,'INVALID_CURSOR');
  });
  await test('recipient inbox and idempotent read state',async()=>{
    const box=(await answer(owner,'list_my_notifications',{p_limit:1})).items[0];
    assert.equal(box.event_id,firstMessage.id);
    assert.equal(expect(await view(owner,`my_notifications?id=eq.${box.id}`))[0].resource_kind,'conversation');
    assert.deepEqual(expect(await view(other,`my_notifications?id=eq.${box.id}`)),[]);
    assert.equal(box.read_at,null);
    expect(await rpc(other,'mark_notification_read',{p_notification_id:box.id}),404);
    const marked=await answer(owner,'mark_notification_read',{p_notification_id:box.id});
    assert.ok(marked.read_at);
    assert.deepEqual(await answer(owner,'mark_notification_read',{p_notification_id:box.id}),marked);
    assert.match(JSON.stringify(box),/"kind":"message_sent"/);
    assert.ok(!JSON.stringify(box).includes('Synthetic'));
  });
  await test('message report scope, true FK, AAL2 evidence and immutable decision',async()=>{
    const body={p_message_id:secondMessage.id,p_reason_code:'content',p_idempotency_key:key(),p_note:'Synthetic observation'};
    expect(await rpc(other,'submit_message_report',body),404);
    expect(await rpc(owner,'submit_message_report',body),403);
    report=await answer(renter,'submit_message_report',body);
    assert.equal((await answer(renter,'submit_message_report',body)).replayed,true);
    assert.equal((await answer(renter,'submit_message_report',{...body,p_idempotency_key:key()})).resource_id,report.resource_id);
    sql(`insert into private.reports(property_id,target_kind,message_id,reporter_id,reason_code) values('${foreignProperty}','message','${secondMessage.id}','${other.id}','other');`,'23503');
    expect(await rpc(moderator,'get_message_report_evidence',{p_report_id:report.resource_id}),403,'STEP_UP_REQUIRED');
    await stepUp(moderator);
    const item=(await answer(moderator,'moderation_queue',{})).items.find(entry=>entry.id===report.resource_id);
    assert.equal(item.kind,'report');
    const evidence=await answer(moderator,'get_message_report_evidence',{p_report_id:report.resource_id});
    assert.equal(evidence.body,'Synthetic second');assert.equal('reporter_id'in evidence,false);
    expect(await rpc(owner,'get_message_report_evidence',{p_report_id:report.resource_id}),404);
    const decision={p_kind:'report',p_id:report.resource_id,p_action:'resolve_remove',p_reason_code:'reviewed',
      p_internal_note:null,p_expires_at:null,p_expected_version:1,p_idempotency_key:key()};
    assert.equal((await answer(moderator,'moderate_resource',decision)).status,'resolved');
    const captured=(await answer(renter,'get_conversation_messages',threadKey(thread))).items.find(entry=>entry.id===secondMessage.id);
    assert.equal(captured.body,null);assert.equal(captured.hidden,true);
    assert.equal((await answer(moderator,'get_message_report_evidence',{p_report_id:report.resource_id})).body,'Synthetic second');
    sql(`update private.moderation_decisions set reason_code='changed' where report_id='${report.resource_id}';`,'23514');
  });
  await test('concurrent viewing exclusion with adjacent slot acceptance',async()=>{
    const first=await offer(renter,futureStart,futureStart+1800000);
    const second=await offer(other,futureStart+900000,futureStart+2700000);
    const adjacent=await offer(other,futureStart+2700000,futureStart+3600000);
    expect(await rpc(renter,'accept_viewing_slot',acceptArgs(first)),403);
    expect(await rpc(manager,'accept_viewing_slot',acceptArgs(second,true)),403);
    const competing=await Promise.all([rpc(owner,'accept_viewing_slot',acceptArgs(first,true)),rpc(owner,'accept_viewing_slot',acceptArgs(second,true))]);
    assert.deepEqual(competing.map(x=>x.status).sort(),[200,409]);
    expect(competing.find(x=>x.status===409),409,'SLOT_OVERLAP');
    const winner=competing[0].status===200?{...first,actor:renter,result:competing[0].data}:{...second,actor:other,result:competing[1].data};
    arrivals.push(winner,adjacent);
    assert.equal((await answer(owner,'accept_viewing_slot',acceptArgs(adjacent))).status,'confirmed');
    assert.equal((await answer(winner.actor,'get_viewing_directions',viewing(winner.resource_id))).address_exact,'Synthetic exact address');
    expect(await rpc(manager,'get_viewing_directions',viewing(winner.resource_id)),404);
    expect(await rpc(other===winner.actor?renter:other,'get_viewing_directions',viewing(winner.resource_id)),404);
    expect(await rpc(other,'get_viewing_directions',viewing(adjacent.resource_id)),404);
  });
  await test('stale reschedule and overlap rollback preserve old confirmed slot',async()=>{
    const [old,adjacent]=arrivals;
    const change=await offer(owner,futureStart+2800000,futureStart+3300000,old.resource_id,old.result.version,true);
    expect(await rpc(old.actor,'accept_viewing_slot',{...acceptArgs(change),p_expected_version:old.result.version}),409,'VERSION_CONFLICT');
    expect(await rpc(old.actor,'accept_viewing_slot',acceptArgs(change)),409,'SLOT_OVERLAP');
    const preserved=await answer(old.actor,'get_viewing',viewing(old.resource_id));
    assert.equal(preserved.slots.find(slot=>slot.state==='confirmed').id,old.slot_id);
    assert.equal(preserved.slots.find(slot=>slot.state==='proposed').id,change.slot_id);
    await answer(other,'cancel_viewing',{...viewing(adjacent.resource_id),p_expected_version:2,p_idempotency_key:key()});
    assert.equal((await answer(old.actor,'accept_viewing_slot',acceptArgs(change))).status,'confirmed');
    const swapped=await answer(old.actor,'get_viewing',viewing(old.resource_id));
    assert.equal(swapped.slots.find(slot=>slot.state==='confirmed').id,change.slot_id);
    assert.equal(swapped.slots.find(slot=>slot.id===old.slot_id).state,'superseded');
  });
  await test('expiry, host resolution and applicant response',async()=>{
    const expired=await offer(renter,futureStart+7200000,futureStart+7800000);
    sql(`update private.viewing_slots set expires_at=statement_timestamp()-interval '1 minute' where id='${expired.slot_id}';`);
    expect(await rpc(owner,'accept_viewing_slot',acceptArgs(expired)),409,'SLOT_UNAVAILABLE');
    assert.equal((await answer(renter,'get_viewing',viewing(expired.resource_id))).status,'expired');
    assert.equal(await worker('expire_viewing',viewing(expired.resource_id)),true);
    assert.equal(await worker('expire_viewing',viewing(expired.resource_id)),false);
    const completed=await offer(renter,futureStart+8100000,futureStart+8700000);
    await answer(owner,'accept_viewing_slot',acceptArgs(completed));
    const resolve={...viewing(completed.resource_id),p_action:'no_show',p_expected_version:2,p_idempotency_key:key()};
    expect(await rpc(owner,'resolve_viewing',resolve),409);
    sql(`update private.viewing_slots set starts_at=statement_timestamp()-interval '2 hours',ends_at=statement_timestamp()-interval '1 hour',
           expires_at=statement_timestamp()-interval '3 hours' where id='${completed.slot_id}';`);
    assert.equal((await answer(owner,'resolve_viewing',resolve)).status,'no_show');
    const response=await answer(renter,'resolve_viewing',{...resolve,p_action:'respond',p_reason:'Synthetic response',p_expected_version:3,p_idempotency_key:key()});
    assert.equal(response.version,4);
    const attended=await offer(renter,futureStart+9000000,futureStart+9600000);
    await answer(owner,'accept_viewing_slot',acceptArgs(attended));
    sql(`update private.viewing_slots set starts_at=statement_timestamp()-interval '4 hours',ends_at=statement_timestamp()-interval '3 hours',
           expires_at=statement_timestamp()-interval '5 hours' where id='${attended.slot_id}';`);
    assert.equal((await answer(owner,'resolve_viewing',{...viewing(attended.resource_id),p_action:'completed',
      p_expected_version:2,p_idempotency_key:key()})).status,'completed');
  });
  await test('rental request deduplication, approval/withdraw race and absence of allocations',async()=>{
    const submit=rentalInput(listing);
    const rental=await answer(renter,'submit_rental_request',submit);
    const replay=await answer(renter,'submit_rental_request',submit);
    assert.deepEqual({...replay,replayed:false},rental);
    expect(await rpc(renter,'submit_rental_request',rentalInput(listing)),409,'OPEN_REQUEST_EXISTS');
    expect(await rpc(finance,'decide_rental_request',decide(rental.resource_id)),404);
    const race=await Promise.all([rpc(manager,'decide_rental_request',decide(rental.resource_id)),
      rpc(renter,'withdraw_rental_request',decide(rental.resource_id,null))]);
    assert.deepEqual(race.map(x=>x.status).sort(),[200,409]);
    const approved=await answer(other,'submit_rental_request',rentalInput(listing));
    assert.equal((await answer(manager,'decide_rental_request',decide(approved.resource_id))).status,'approved');
    if(sql("select to_regclass('private.tenancies') is not null;")==='t'){
      assert.equal(sql(`select count(*) from private.tenancies where source_request_id='${approved.resource_id}';`),'0');
    }else{
      assert.equal(sql("select num_nonnulls(to_regclass('private.room_allocations'),to_regclass('private.tenancies'));"),'0');
    }
    expect(await rpc(owner,'decide_rental_request',decide(approved.resource_id,'decline',2)),409,'INVALID_TRANSITION');
    const declinedCandidate=race[0].status===200?await answer(renter,'withdraw_rental_request',decide(rental.resource_id,null,2)):race[1].data;
    assert.equal(declinedCandidate.status,'withdrawn');
    const terminal=await answer(renter,'submit_rental_request',rentalInput(listing));
    assert.equal((await answer(manager,'decide_rental_request',decide(terminal.resource_id,'decline'))).status,'declined');
    sql(`update private.rental_requests set expires_at=statement_timestamp()-interval '1 second' where id='${approved.resource_id}';`);
    assert.equal((await answer(other,'get_rental_request',{p_request_id:approved.resource_id})).status,'expired');
    expect(await rpc(other,'withdraw_rental_request',decide(approved.resource_id,null,2)),409,'REQUEST_EXPIRED');
    assert.equal(await worker('expire_rental_request',{p_request_id:approved.resource_id}),true);
    assert.equal(await worker('expire_rental_request',{p_request_id:approved.resource_id}),false);
  });
  await test('post-inbox failure rolls back business audit key and event',async()=>{
    const input=rentalInput(listing);
    const relationCount=()=>sql(`select row((select count(*) from private.rental_requests),
      (select count(*) from private.audit_events),(select count(*) from private.operation_keys),
      (select count(*) from private.notifications),(select count(*) from private.notification_outbox))::text;`);
    const before=relationCount();
    sql(`create function private.db05_test_fail_outbox() returns trigger language plpgsql set search_path='' as
      $$ begin raise exception using errcode='PT409',message='SYNTHETIC_ROLLBACK'; end $$;
      create constraint trigger db05_test_fail_outbox after insert on private.notification_outbox
      deferrable initially deferred for each row execute function private.db05_test_fail_outbox();`);
    try{
      expect(await rpc(renter,'submit_rental_request',input),409,'SYNTHETIC_ROLLBACK');
      assert.equal(relationCount(),before);
    }finally{
      sql('drop trigger db05_test_fail_outbox on private.notification_outbox; drop function private.db05_test_fail_outbox();');
    }
    const retry=await answer(renter,'submit_rental_request',input);
    assert.equal((await answer(renter,'submit_rental_request',input)).resource_id,retry.resource_id);
    assert.equal(sql(`select count(*) from private.notifications n join private.notification_outbox o on o.notification_id=n.id where n.resource_id='${retry.resource_id}';`),'1');
  });
  await test('installation privacy, parallel claims, revoke and expired lease recovery',async()=>{
    const input={p_installation_id:key(),p_app_variant:'debug',p_fcm_token:`synthetic:${key()}`,p_idempotency_key:key()};
    const token=await answer(owner,'register_installation',input);
    assert.equal('token'in token,false);
    expect(await rpc(other,'revoke_installation',{p_installation_id:input.p_installation_id,p_app_variant:'debug',p_expected_generation:1,p_idempotency_key:key()}),404);
    expect(await rpc(other,'register_installation',{...input,p_fcm_token:`synthetic:${key()}`,p_idempotency_key:key()}),404);
    expect(await rpc(owner,'register_installation',{...input,p_app_variant:'release',p_idempotency_key:key()}),409);
    expect(await rpc(owner,'claim_notification_outbox',{p_limit:1}),403,'42501');
    // Keep this run's synthetic notifications ahead of retained suite history.
    sql(`update private.notification_outbox o set available_at='1901-01-01' from private.notifications n
      where n.id=o.notification_id and n.account_id='${owner.id}' and o.state='pending';`);
    const batches=(await Promise.all([worker('claim_notification_outbox',{p_limit:15}),worker('claim_notification_outbox',{p_limit:15})])).flat();
    assert.ok(batches.length>2);assert.equal(new Set(batches.map(job=>job.id)).size,batches.length);
    const inbox=(await answer(owner,'list_my_notifications',{})).items;
    const job=batches.find(candidate=>inbox.some(n=>n.id===candidate.notification_id));assert.ok(job);
    const delivery={...leaseArgs(job),p_app_variant:'debug'};
    assert.equal((await worker('get_notification_delivery',delivery))[0].token===input.p_fcm_token,true);
    const revoked=await answer(owner,'revoke_installation',{p_installation_id:input.p_installation_id,p_app_variant:'debug',p_expected_generation:token.version,p_idempotency_key:key()});
    assert.equal(revoked.version,2);
    assert.deepEqual(await worker('get_notification_delivery',delivery),[]);
    assert.equal(await worker('invalidate_installation',{p_id:token.resource_id,p_generation:1,p_token:input.p_fcm_token}),false);
    sql(`update private.notification_outbox set claim_until=statement_timestamp()-interval '1 second',available_at='1900-01-01' where id='${job.id}';`);
    const recovered=(await worker('claim_notification_outbox',{p_limit:1}))[0];
    assert.equal(recovered.id,job.id);assert.notEqual(recovered.lease_id,job.lease_id);assert.equal(recovered.attempts,job.attempts+1);
    assert.equal(await worker('finish_notification_outbox',{...leaseArgs(job),p_outcome:'sent'}),false);
    assert.equal(await worker('finish_notification_outbox',{...leaseArgs(recovered),p_outcome:'retryable'}),true);
    assert.equal(sql(`select state||':'||(available_at>statement_timestamp()) from private.notification_outbox where id='${job.id}';`),'pending:true');
  });
  await test('private Broadcast authorization, no client publish, and minimal server events',async()=>{
    const hostSocket=await connect(), renterSocket=await connect(), outsider=await connect(), anonymous=await connect();
    const topic='conversation:'+thread, userTopic='user:'+owner.id;
    assert.equal(await join(hostSocket,topic,owner),'ok');
    assert.equal(await join(renterSocket,topic,renter),'ok');
    assert.equal(await join(hostSocket,userTopic,owner),'ok');
    assert.equal(await join(outsider,topic,other),'error');
    assert.equal(await join(outsider,userTopic,other),'error');
    assert.equal(await join(anonymous,topic,null),'error');
    assert.equal(await join(outsider,'db05-public-'+key(),other,false),'error');
    const fake=key();
    renterSocket.send('realtime:'+topic,'broadcast',{type:'broadcast',event:'invalidate',payload:{id:fake,kind:'forged'}});
    assert.equal(await hostSocket.wait(broadcast(topic,fake),600),null);
    const delivered=await answer(renter,'send_message',send(thread,'Synthetic socket content'));
    for(const name of [topic,userTopic]){
      const frame=await hostSocket.wait(broadcast(name,delivered.id));
      assert.ok(frame,`Server broadcast delivered to ${name.split(':')[0]}`);
      assert.deepEqual(Object.keys(frame.payload.payload).sort(),name===topic?['id','kind','seq']:['id','kind','version']);
      assert.equal(frame.payload.payload.kind,'message_sent');
    }
    hostSocket.close();
    const missed=await answer(renter,'send_message',send(thread,'Synthetic missed event'));
    const reconnected=await connect();assert.equal(await join(reconnected,topic,owner),'ok');
    const catchup=await answer(owner,'get_conversation_messages',{...threadKey(thread),p_after_seq:delivered.seq});
    assert.deepEqual(catchup.items.map(item=>item.id),[missed.id]);
  });
  await test('restricted identity, old JWT revocation and read-only closure',async()=>{
    sql(`update private.accounts set status='restricted',restricted_at=clock_timestamp() where id='${other.id}';`);
    expect(await rpc(other,'list_my_notifications',{}),403);
    sql(`update private.accounts set status='active',restricted_at=null where id='${other.id}';`);
    const old=manager.token;
    await grant(owner,property,manager,0,false);
    assert.equal(manager.token,old);
    expect(await rpc(manager,'list_rental_requests',{p_property_id:property}),404);
    expect(await rpc(manager,'get_viewing',viewing(arrivals[0].resource_id)),404);
    assert.equal(await worker('close_conversation',threadKey(thread)),true);
    expect(await rpc(renter,'send_message',send(thread)),409,'CONVERSATION_CLOSED');
    assert.ok((await answer(renter,'get_conversation_messages',threadKey(thread))).items.length>=2);
    assert.equal((await answer(renter,'list_my_conversations',{})).items[0].status,'closed');
  });
  await test('room archive closes conversations and preserves private history',async()=>{
    const current=await answer(renter,'open_conversation',openBody());
    const roomRow=(await answer(owner,'list_rooms',{p_property_id:property})).items.find(x=>x.id===roomId);
    const outOfService=await answer(owner,'save_room',{...roomBody(property,'R01',roomId,roomRow.version),
      p_status:'out_of_service',p_reason:'Synthetic maintenance'});
    expect(await rpc(renter,'open_conversation',openBody()),404);
    assert.equal((await answer(renter,'send_message',send(current.resource_id))).seq,1);
    await answer(owner,'archive_asset',{p_property_id:property,p_kind:'room',p_asset_id:roomId,
      p_expected_version:outOfService.version,p_idempotency_key:key()});
    assert.equal((await answer(renter,'list_my_conversations',{})).items.find(x=>x.id===current.resource_id).status,'closed');
    expect(await rpc(renter,'open_conversation',openBody()),404);
    expect(await rpc(renter,'get_viewing_directions',viewing(arrivals[0].resource_id)),404);
  });
  await test('ownership revocation closes thread and denies old JWT replay and private rejoin',async()=>{
    const transferProperty=await house(owner);
    const transferRoom=await room(owner,transferProperty,'HANDOFF');
    const transferListing=await listingFixture(owner,transferProperty,transferRoom);
    const conversation=(await answer(renter,'open_conversation',openBody(transferListing))).resource_id;
    await stepUp(owner);
    await stepUp(manager);
    const sent=send(conversation);
    await answer(owner,'send_message',sent);
    const topic='conversation:'+conversation;
    const connected=await connect();
    assert.equal(await join(connected,topic,owner),'ok');
    const transfer={p_property_id:transferProperty,p_previous_owner_mode:'revoke',p_previous_rooms:false,
      p_previous_listings:false,p_previous_finances:false};
    const intent=await answer(owner,'transfer_property',{...transfer,p_phase:'propose',p_transfer_id:null,
      p_recipient_id:manager.id,p_expected_version:await propertyVersion(owner,transferProperty),p_idempotency_key:key()});
    await answer(manager,'transfer_property',{...transfer,p_phase:'accept',p_transfer_id:intent.resource_id,
      p_recipient_id:null,p_expected_version:intent.version,p_idempotency_key:key()});
    expect(await rpc(owner,'send_message',sent),404);
    expect(await rpc(owner,'get_conversation_messages',threadKey(conversation)),404);
    expect(await rpc(manager,'get_conversation_messages',threadKey(conversation)),404);
    assert.equal(await join(await connect(),topic,owner),'error');
    assert.equal((await answer(renter,'list_my_conversations',{})).items.find(item=>item.id===conversation).status,'closed');
  });
  console.log(`PASS DB-05 ${passed} grouped client/runtime assertions`);
}finally{
  for(const socket of sockets)socket.close();
  for(const id of houses){
    sql(`update private.properties set status='archived' where id='${id}' and status<>'archived';`);
  }
  for(const actor of actors){
    if(actor.id)sql(`update private.notification_outbox o set state='terminal',claim_until=null,lease_id=null,last_error_code='no_installations'
      from private.notifications n where n.id=o.notification_id and n.account_id='${actor.id}' and o.state in ('pending','leased');`);
    sql(`update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id='${actor.auth}';`);
    const response=await request('/auth/v1/admin/users/'+actor.auth,{admin:true,method:'DELETE'});
    assert.ok([200,204,404].includes(response.status),'Synthetic Auth cleanup');
  }
}
