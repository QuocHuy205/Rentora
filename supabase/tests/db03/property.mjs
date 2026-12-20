import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {randomUUID,createHmac} from 'node:crypto';
import {spawnSync,spawn} from 'node:child_process';
const s=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,''));
assert.match(s.url,/^http:\/\/127\.0\.0\.1:(55631|55731|55831|55931|56031|56131|56231|56331|56431|56531|56631|56731|56831|56931)$/);
assert.match(s.container,/^supabase_db_rentora-db0[3456789]-[abde]$/);
const actors=[],properties=[];let checks=0;
function sql(text,code,user='postgres'){
 const r=spawnSync('docker',['exec','-i',s.container,'psql','-XAtq','-v','ON_ERROR_STOP=1','-v','VERBOSITY=sqlstate','-U',user,'-d','postgres'],{input:text,encoding:'utf8',timeout:15000});
 assert.equal(r.status===0,!code,'SQL outcome');
 if(code)assert.equal(r.stderr.match(/(?:ERROR|FATAL):\s+([A-Z0-9]{5})/)?.[1],code,'SQLSTATE');
 return r.stdout.trim();
}
async function request(path,{a,admin=false,body,method=body?'POST':'GET',api=true}={}){
 const r=await fetch(s.url+path,{method,signal:AbortSignal.timeout(15000),headers:{apikey:admin?s.serverKey:s.publishableKey,
 ...(a?{Authorization:'Bearer '+a.token}:{}),...(body?{'Content-Type':'application/json'}:{}),...(api?{'Accept-Profile':'api','Content-Profile':'api'}:{})},body:body?JSON.stringify(body):undefined});
 return {status:r.status,data:await r.json().catch(()=>null)};
}
function expect(r,status=200,message){
 const rawCode=r.data?.error_code??r.data?.code??'';
 const code=/^[A-Za-z0-9_]+$/.test(rawCode)?rawCode:'';
 const detail=(r.data?.message??'').match(/^(permission denied for (?:table|schema|function) [a-zA-Z0-9_.()]+|new row violates row-level security policy for table "[a-zA-Z0-9_]+"|[A-Z_]+)$/)?.[0]??'';
 assert.equal(r.status,status,`HTTP ${r.status}, expected ${status}, code ${code} ${detail}`);if(message)assert.equal(r.data?.message,message,'Safe error');return r.data;
}
const rpc=(a,name,body={})=>request('/rest/v1/rpc/'+name,{a,body});
async function test(name,run){await run();checks++;console.log('PASS '+name);}
async function actor(){
 const email='db03-'+randomUUID()+'@example.test',password=randomUUID()+'!7Q';
 const c=expect(await request('/auth/v1/admin/users',{admin:true,api:false,body:{email,password,email_confirm:true,user_metadata:{mode:'host',role:'owner',can_manage_finances:true}}}));
 const a={id:c.id};actors.push(a);
 const l=expect(await request('/auth/v1/token?grant_type=password',{api:false,body:{email,password}}));a.token=l.access_token;
 a.claims=JSON.parse(Buffer.from(a.token.split('.')[1],'base64url'));a.account=expect(await request('/rest/v1/me',{a}))[0].account_id;return a;
}
async function mfa(a){
 const f=expect(await request('/auth/v1/factors',{a,api:false,body:{factor_type:'totp',friendly_name:'DB03 synthetic'}}));
 const secret=f.totp.secret;let bits='';for(const c of secret.replace(/=/g,''))bits+='ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(c).toString(2).padStart(5,'0');
 const key=Buffer.from(bits.match(/.{8}/g).map(x=>parseInt(x,2)));
 const counter=Buffer.alloc(8);counter.writeBigUInt64BE(BigInt(Math.floor(Date.now()/30000)));
 const hash=createHmac('sha1',key).update(counter).digest(),offset=hash[19]&15;
 const code=String((hash.readUInt32BE(offset)&0x7fffffff)%1000000).padStart(6,'0');
 const challenge=expect(await request('/auth/v1/factors/'+f.id+'/challenge',{a,api:false,body:{}}));
 const verified=expect(await request('/auth/v1/factors/'+f.id+'/verify',{a,api:false,body:{challenge_id:challenge.id,code}}));
 a.token=verified.access_token;a.claims=JSON.parse(Buffer.from(a.token.split('.')[1],'base64url'));assert.equal(a.claims.aal,'aal2');
}
const key=()=>randomUUID();
const version=async(a,p)=>expect(await rpc(a,'get_property',{p_property_id:p})).version;
async function create(a,name='Synthetic house'){
 const body={p_name:name,p_area_code:'db03_test_area',p_address_exact:'Synthetic private address',p_idempotency_key:key()};
 const result=expect(await rpc(a,'create_property',body));properties.push(result.resource_id);return {id:result.resource_id,result,body};
}
const roomBody=(p,id=null,v=0,code='P.01')=>({p_property_id:p,p_room_id:id,p_code:code,p_name:'Synthetic room',p_floor:1,p_room_type:'room',p_capacity:2,p_area_m2:20.25,p_status:'active',p_reason:null,p_expected_version:v,p_idempotency_key:key()});
async function grant(a,p,target,mask,active=true){return expect(await rpc(a,'change_property_membership',{
 p_property_id:p,p_account_id:target.account,p_active:active,p_can_manage_rooms:!!(mask&1),p_can_manage_listings:!!(mask&2),p_can_manage_finances:!!(mask&4),p_expected_version:await version(a,p),p_idempotency_key:key()}));}
const transferBody=(p,phase,id,recipient,v,mode='revoke',mask=0)=>({p_property_id:p,p_phase:phase,p_transfer_id:id,p_recipient_id:recipient?.account??null,
 p_previous_owner_mode:mode,p_previous_rooms:!!(mask&1),p_previous_listings:!!(mask&2),p_previous_finances:!!(mask&4),p_expected_version:v,p_idempotency_key:key()});
function sameCommit(a,b){const{replayed:x,...c}=a,{replayed:y,...d}=b;assert.equal(typeof x,'boolean');assert.equal(typeof y,'boolean');assert.deepEqual(c,d);}
function asClient(a,text,code,before=''){
 const claims=JSON.stringify(a.claims).replaceAll("'","''");
 return sql(`begin;${before} set session authorization authenticator;set local role authenticated;select set_config('request.jwt.claims','${claims}',true) is not null;${text};rollback;`,code,'supabase_admin');
}
async function duringLockedRevocation(p,account,run){
 const child=spawn('docker',['exec','-i',s.container,'psql','-XAtq','-v','ON_ERROR_STOP=1','-U','postgres','-d','postgres']);child.stderr.resume();
 const done=new Promise((resolve,reject)=>{child.on('error',reject);child.on('close',c=>c===0?resolve():reject(new Error('Lock fixture')));});
 const ready=new Promise((resolve,reject)=>{child.stdout.on('data',d=>{if(d.toString().includes('DB03_LOCKED'))resolve();});child.on('error',reject);child.on('close',()=>reject(new Error('Lock fixture ended')));});
 child.stdin.end(`begin;select id from private.properties where id='${p}' for update;update private.property_memberships set status='revoked',revoked_at=statement_timestamp() where property_id='${p}' and account_id='${account}' and status='active';select 'DB03_LOCKED';select pg_sleep(1);commit;`);
 await ready;try{await run();}finally{await done;}
}
try{
 sql("insert into private.areas(code,name) values('db03_test_area','Synthetic area') on conflict(code) do nothing;insert into private.amenities(code,label) values('db03_test_amenity','Synthetic amenity') on conflict(code) do nothing;");
 const a=await actor(),b=await actor(),m=await actor(),r=await actor();
 const pa=await create(a),pb=await create(b),room=expect(await rpc(a,'save_room',roomBody(pa.id))),otherRoom=expect(await rpc(b,'save_room',roomBody(pb.id)));
 await test('property create atomically grants one owner with three explicit capabilities; create replay',async()=>{
  const own=expect(await rpc(a,'list_properties',{})).items.find(x=>x.id===pa.id);assert.equal(own.role,'owner');assert.equal(own.can_manage_finances,true);
  sameCommit(pa.result,expect(await rpc(a,'create_property',pa.body)));
  expect(await rpc(a,'create_property',{...pa.body,p_name:'Changed'}),409,'IDEMPOTENCY_MISMATCH');
  assert.equal(sql(`select count(*) from private.property_memberships where property_id='${pa.id}' and is_active_owner`),'1');
 });
 await test('anonymous catalogs only; two owners and rooms cannot cross accounts/properties',async()=>{
  expect(await request('/rest/v1/areas'));assert.ok([401,403].includes((await rpc(null,'get_property',{p_property_id:pa.id})).status));
  expect(await rpc(a,'get_property',{p_property_id:pb.id}),404,'NOT_FOUND');
  expect(await rpc(a,'save_room',roomBody(pa.id,otherRoom.resource_id,1)),404,'NOT_FOUND');
  expect(await rpc(a,'list_properties',{p_limit:51}),422,'INVALID_INPUT');
  expect(await rpc(a,'create_property',{...pa.body,p_role:'owner'}),404);
  asClient(a,'select * from private.properties','42501');asClient(a,`update private.property_memberships set can_manage_finances=true where account_id='${a.account}'`,'42501');
 });
 await test('all eight independent capability combinations and same JWT property scopes',async()=>{
  await grant(b,pb.id,m,4);
  for(let mask=0;mask<8;mask++){
   await grant(a,pa.id,m,mask);
   const items=expect(await rpc(m,'list_properties',{})).items,scope=items.find(x=>x.id===pa.id),finance=items.find(x=>x.id===pb.id);
   assert.equal(scope.can_manage_rooms,!!(mask&1));assert.equal(scope.can_manage_listings,!!(mask&2));assert.equal(scope.can_manage_finances,!!(mask&4));
   assert.equal(finance.can_manage_rooms,false);assert.equal(finance.can_manage_finances,true);
   expect(await rpc(m,'list_rooms',{p_property_id:pa.id}),mask&1?200:404);
   expect(await rpc(m,'room_references',{p_property_id:pa.id}),(mask&3)?200:404);
   const detail=expect(await rpc(m,'get_property',{p_property_id:pa.id}));assert.equal('address_exact' in detail,!!(mask&1));
   expect(await rpc(m,'get_property_members',{p_property_id:pa.id}),404);
   expect(await rpc(m,'save_room',roomBody(pb.id)),404);
  }
 });
 await test('manager cannot grant permissions, edit property or transfer ownership; roster contains no phone/Auth ID',async()=>{
  expect(await rpc(m,'change_property_membership',{p_property_id:pa.id,p_account_id:r.account,p_active:true,p_can_manage_rooms:true,p_can_manage_listings:true,p_can_manage_finances:true,p_expected_version:await version(a,pa.id),p_idempotency_key:key()}),404);
  expect(await rpc(m,'update_property',{p_property_id:pa.id,p_name:'Bad',p_area_code:'db03_test_area',p_address_exact:'Bad',p_status:'active',p_expected_version:await version(a,pa.id),p_idempotency_key:key()}),404);
  const roster=expect(await rpc(a,'get_property_members',{p_property_id:pa.id})).items;assert.ok(roster.length>1);assert.equal(roster.some(x=>'phone_e164' in x||'auth_user_id' in x),false);
  expect(await rpc(a,'change_property_membership',{p_property_id:pa.id,p_account_id:a.account,p_active:false,p_can_manage_rooms:false,p_can_manage_listings:false,p_can_manage_finances:false,p_expected_version:await version(a,pa.id),p_idempotency_key:key()}),422);
 });
 await test('room version/idempotency, normalized code uniqueness and state validation',async()=>{
  const body=roomBody(pa.id,room.resource_id,1),first=expect(await rpc(m,'save_room',body));sameCommit(first,expect(await rpc(m,'save_room',body)));
  expect(await rpc(m,'save_room',{...body,p_idempotency_key:key()}),409,'VERSION_CONFLICT');
  expect(await rpc(m,'save_room',roomBody(pa.id,null,0,' p.01 ')),409,'DUPLICATE_RESOURCE');
  expect(await rpc(m,'save_room',{...roomBody(pa.id),p_status:'occupied'}),422);
  expect(await rpc(m,'save_room',{...roomBody(pa.id),p_status:'out_of_service'}),422);
 });
 await test('revocation is immediate on existing JWT, including replay and lock wait reauthorization',async()=>{
  const body=roomBody(pa.id,null,0,'P.revoke'),first=expect(await rpc(m,'save_room',body));
  await duringLockedRevocation(pa.id,m.account,async()=>expect(await rpc(m,'save_room',roomBody(pa.id,null,0,'P.denied')),404,'NOT_FOUND'));
  expect(await rpc(m,'save_room',body),404);assert.equal(expect(await rpc(m,'list_properties',{})).items.some(x=>x.id===pa.id),false);
  assert.equal(sql(`select count(*) from private.rooms where property_id='${pa.id}' and code='P.denied'`),'0');assert.ok(first.resource_id);
 });
 await test('composite scope FKs, exactly one owner and no orphan owner pointer even for privileged SQL',async()=>{
  sql(`begin;update private.properties set owner_membership_id=(select owner_membership_id from private.properties where id='${pb.id}') where id='${pa.id}';set constraints all immediate;commit;`,'23503');
  sql(`begin;update private.property_memberships set status='revoked',revoked_at=statement_timestamp() where property_id='${pa.id}' and is_active_owner;set constraints all immediate;commit;`,'23503');
  sql(`insert into private.property_memberships(property_id,account_id,role,status,can_manage_rooms,can_manage_listings,can_manage_finances,granted_by) values('${pa.id}','${r.account}','owner','active',true,true,true,'${a.account}')`,'23505');
  sql(`insert into private.audit_events(actor_account_id,action,target_account_id,target_version,correlation_id,property_id,resource_kind,resource_id,room_id) values('${a.account}','save_room','${a.account}',1,'${key()}','${pa.id}','room','${otherRoom.resource_id}','${otherRoom.resource_id}')`,'23503');
  sql(`insert into private.property_transfers(property_id,from_membership_id,from_account_id,to_account_id,previous_owner_mode,previous_rooms,previous_listings,previous_finances,status,property_version) values('${pa.id}',(select owner_membership_id from private.properties where id='${pb.id}'),'${a.account}','${r.account}','revoke',false,false,false,'pending',1)`,'23503');
 });
 await test('RPC transaction abort rolls back rooms/audit/key and permits retry',async()=>{
  const k=key();asClient(a,`select api.save_room('${pa.id}',null,'P.rollback','Rollback',1::smallint,'room',2::smallint,20,'active',null,0,'${k}');select 1/0`,'22012');
  assert.equal(sql(`select count(*) from private.operation_keys where key='${k}'`),'0');assert.equal(sql(`select count(*) from private.audit_events where correlation_id='${k}'`),'0');
  expect(await rpc(a,'save_room',{...roomBody(pa.id,null,0,'P.rollback'),p_idempotency_key:k}));
  const createKey=key();asClient(a,`select api.create_property('Atomic rollback','db03_test_area','Synthetic address','${createKey}');select 1/0`,'22012');
  assert.equal(sql(`select count(*) from private.operation_keys where key='${createKey}'`),'0');
  assert.equal(sql("select count(*) from private.properties where name='Atomic rollback'"),'0');
 });
 await test('ownership transfer requires actual AAL2 on both parties, scoped recipient acceptance and immutable proposal version',async()=>{
  expect(await rpc(a,'transfer_property',transferBody(pa.id,'propose',null,r,await version(a,pa.id))),403,'STEP_UP_REQUIRED');
  const recipientAal1={...r};await mfa(a);await mfa(r);
  const proposed=expect(await rpc(a,'transfer_property',transferBody(pa.id,'propose',null,r,await version(a,pa.id),'manager',4)));
  expect(await rpc(recipientAal1,'transfer_property',transferBody(pa.id,'accept',proposed.resource_id,null,proposed.version)),403,'STEP_UP_REQUIRED');
  expect(await rpc(a,'transfer_property',transferBody(pa.id,'accept',proposed.resource_id,null,proposed.version)),404);
  expect(await rpc(r,'get_property',{p_property_id:pa.id}),404);
  const notices=expect(await rpc(r,'list_property_transfers')).items;assert.ok(notices.some(x=>x.id===proposed.resource_id));assert.equal(notices.some(x=>'address_exact' in x),false);
  await grant(a,pa.id,m,1);
  expect(await rpc(r,'transfer_property',transferBody(pa.id,'accept',proposed.resource_id,null,await version(a,pa.id))),409,'VERSION_CONFLICT');
 });
 await test('concurrent recipient acceptance posts one transfer/audit; previous owner gets only explicit manager capabilities',async()=>{
  const proposed=expect(await rpc(a,'transfer_property',transferBody(pa.id,'propose',null,r,await version(a,pa.id),'manager',4)));
  const accept=transferBody(pa.id,'accept',proposed.resource_id,null,proposed.version);
  const responses=await Promise.all([rpc(r,'transfer_property',accept),rpc(r,'transfer_property',accept)]);sameCommit(expect(responses[0]),expect(responses[1]));
  assert.equal(sql(`select count(*) from private.audit_events where correlation_id='${accept.p_idempotency_key}'`),'1');
  const old=expect(await rpc(a,'list_properties',{})).items.find(x=>x.id===pa.id);assert.equal(old.role,'manager');assert.equal(old.can_manage_rooms,false);assert.equal(old.can_manage_finances,true);
  expect(await rpc(a,'get_property_members',{p_property_id:pa.id}),404);expect(await rpc(a,'list_rooms',{p_property_id:pa.id}),404);
  expect(await rpc(a,'create_property',pa.body),404);
  await grant(b,pb.id,r,7);
  expect(await rpc(r,'transfer_property',transferBody(pb.id,'propose',null,a,await version(b,pb.id))),404,'NOT_FOUND');
  assert.equal(sql(`select count(*) from private.property_memberships where property_id='${pa.id}' and is_active_owner`),'1');
 });
 await test('recipient decline and explicit previous-owner revocation; only parties see transfer history',async()=>{
  const p=await create(a),proposal=expect(await rpc(a,'transfer_property',transferBody(p.id,'propose',null,r,1)));
  const decline=transferBody(p.id,'decline',proposal.resource_id,null,proposal.version),first=expect(await rpc(r,'transfer_property',decline));sameCommit(first,expect(await rpc(r,'transfer_property',decline)));
  const again=expect(await rpc(a,'transfer_property',transferBody(p.id,'propose',null,r,await version(a,p.id))));
  expect(await rpc(r,'transfer_property',transferBody(p.id,'accept',again.resource_id,null,again.version)));
  expect(await rpc(a,'get_property',{p_property_id:p.id}),404);
  assert.equal(expect(await rpc(b,'list_property_transfers')).items.some(x=>x.property_id===p.id),false);
 });
 await test('cancel versus accept concurrency leaves exactly one owner and one terminal proposal',async()=>{
  const p=await create(a),proposal=expect(await rpc(a,'transfer_property',transferBody(p.id,'propose',null,r,1)));
  const race=await Promise.all([rpc(a,'transfer_property',transferBody(p.id,'cancel',proposal.resource_id,null,proposal.version)),rpc(r,'transfer_property',transferBody(p.id,'accept',proposal.resource_id,null,proposal.version))]);
  assert.equal(race.filter(x=>x.status===200).length,1);assert.ok(race.every(x=>[200,404,409].includes(x.status)));
  assert.equal(sql(`select count(*) from private.property_memberships where property_id='${p.id}' and is_active_owner`),'1');
  assert.ok(['accepted','canceled'].includes(sql(`select status from private.property_transfers where id='${proposal.resource_id}'`)));
 });
 await test('archive honors implemented dependencies, stays atomic/versioned and retains history',async()=>{
  const dependency=sql("select case when to_regclass('private.settlements') is not null then '' when to_regclass('private.deposit_entries') is not null then 'settlements' when to_regclass('private.tenancies') is not null then 'invoices' when to_regclass('private.listings') is not null then 'room_allocations' else 'listings' end;");
  const currentVersion=await version(b,pb.id);
  if(dependency){
    asClient(b,`do $$ begin
      perform api.archive_asset('${pb.id}','property','${pb.id}',${currentVersion},'${key()}');
      raise exception 'archive guard did not reject';
      exception when sqlstate 'PT409' then
        if sqlerrm<>'ARCHIVE_GUARD_UPGRADE_REQUIRED' then raise;end if;
      end $$`,undefined,`create table private.${dependency}(db03_guard_probe boolean);`);
    assert.equal(sql(`select to_regclass('private.${dependency}') is null`),'t');
  }
  const body={p_property_id:pb.id,p_kind:'property',p_asset_id:pb.id,p_expected_version:await version(b,pb.id),p_idempotency_key:key()};
  asClient(b,`select api.archive_asset('${pb.id}','property','${pb.id}',${body.p_expected_version},'${body.p_idempotency_key}');select 1/0`,'22012');
  assert.equal(expect(await rpc(b,'get_property',{p_property_id:pb.id})).status,'active');
  const archived=expect(await rpc(b,'archive_asset',body));sameCommit(archived,expect(await rpc(b,'archive_asset',body)));
  assert.ok(expect(await rpc(b,'list_rooms',{p_property_id:pb.id})).items.every(x=>x.status==='archived'));
  expect(await rpc(b,'save_room',roomBody(pb.id)),409,'INVALID_TRANSITION');
  assert.equal(sql(`select count(*) from private.property_memberships where property_id='${pb.id}' and is_active_owner`),'1');
 });
 await test('property edits, room archive and collection cursors retain scope/version contracts',async()=>{
  const p=await create(b),body={p_property_id:p.id,p_name:'Updated synthetic',p_area_code:'db03_test_area',p_address_exact:'Synthetic edited address',p_status:'active',p_expected_version:1,p_idempotency_key:key()};
  const first=expect(await rpc(b,'update_property',body));sameCommit(first,expect(await rpc(b,'update_property',body)));
  expect(await rpc(b,'update_property',{...body,p_idempotency_key:key()}),409,'VERSION_CONFLICT');
  const race=await Promise.all([rpc(b,'update_property',{...body,p_expected_version:2,p_idempotency_key:key()}),rpc(b,'update_property',{...body,p_expected_version:2,p_idempotency_key:key()})]);
  assert.deepEqual(race.map(x=>x.status).sort(),[200,409]);
  await grant(r,pa.id,m,1);
  expect(await rpc(m,'archive_asset',{p_property_id:pa.id,p_kind:'property',p_asset_id:pa.id,p_expected_version:await version(r,pa.id),p_idempotency_key:key()}),404);
  const archive={p_property_id:pa.id,p_kind:'room',p_asset_id:room.resource_id,p_expected_version:1,p_idempotency_key:key()};
  expect(await rpc(m,'archive_asset',archive),409,'VERSION_CONFLICT');
  const done=expect(await rpc(m,'archive_asset',{...archive,p_expected_version:2,p_idempotency_key:key()}));assert.equal(done.status,'archived');
  const page=expect(await rpc(r,'room_references',{p_property_id:pa.id,p_limit:1}));assert.equal(page.items.length,1);assert.ok(page.next_cursor);
  const next=expect(await rpc(r,'room_references',{p_property_id:pa.id,p_limit:1,p_after:page.next_cursor}));assert.ok(next.items.every(x=>x.id!==page.items[0].id));
  expect(await rpc(r,'get_property_members',{p_property_id:pa.id,p_limit:51}),422);expect(await rpc(r,'list_property_transfers',{p_limit:51}),422);
 });
 await test('concurrent room create and property archive cannot leave an active child',async()=>{
  const p=await create(b),race=await Promise.all([rpc(b,'save_room',roomBody(p.id)),rpc(b,'archive_asset',{p_property_id:p.id,p_kind:'property',p_asset_id:p.id,p_expected_version:1,p_idempotency_key:key()})]);
  assert.equal(race[1].status,200);assert.ok([200,409].includes(race[0].status));
  assert.equal(sql(`select count(*) from private.rooms where property_id='${p.id}' and status<>'archived'`),'0');
 });
 console.log(`PASS ${checks} DB-03 API/security groups`);
}catch(e){console.error('FAIL DB-03: '+(e instanceof assert.AssertionError?e.message.split('\n')[0]:e.name));console.error(e.stack?.split('\n').filter(x=>x.includes('property.mjs')).slice(0,3).join('\n'));process.exitCode=1;}
finally{
 for(const p of properties){
  const owner=sql(`select m.account_id from private.properties p join private.property_memberships m on m.id=p.owner_membership_id where p.id='${p}' and p.status<>'archived'`);
  if(owner){const a=actors.find(x=>x.account===owner);assert.ok(a,'Synthetic owner missing');expect(await rpc(a,'archive_asset',{p_property_id:p,p_kind:'property',p_asset_id:p,p_expected_version:await version(a,p),p_idempotency_key:key()}));}
 }
 // Only close this run's synthetic identities; keep immutable business history.
 for(const a of actors){sql(`update private.accounts set status='closed',closed_at=statement_timestamp() where auth_user_id='${a.id}';update private.accounts set auth_user_id=null where auth_user_id='${a.id}'`);expect(await request('/auth/v1/admin/users/'+a.id,{admin:true,api:false,method:'DELETE'}));}
 console.log('PASS synthetic Auth cleanup; local property/audit history retained');
}
