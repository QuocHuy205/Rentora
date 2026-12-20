import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { deflateSync } from 'node:zlib';

const settings=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,''));
assert.match(settings.url,/^http:\/\/127\.0\.0\.1:(56431|56531|56631|56731|56831|56931)$/);
assert.match(settings.container,/^supabase_db_rentora-db0[789]-[abde]$/);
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
  const email=`db07-${key()}@example.test`,password=`${key()}!8Q`;
  const user=expect(await request('/auth/v1/admin/users',{admin:true,data:{email,password,email_confirm:true}}));
  const actor={auth:user.id};actors.push(actor);
  actor.token=expect(await request('/auth/v1/token?grant_type=password',{data:{email,password}})).access_token;
  actor.id=expect(await view(actor,'me'))[0].account_id;
  return actor;
}
async function house(actor){
  const id=expect(await rpc(actor,'create_property',{p_name:'Synthetic DB07 property',p_area_code:'db07_area',p_address_exact:'Synthetic exact address',p_idempotency_key:key()})).resource_id;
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
const seed=readFileSync(new URL('fixtures.sql',import.meta.url),'utf8');
const tenancyId=id=>({p_tenancy_id:id});
const invoiceId=id=>({p_invoice_id:id});
const versioned=(invoice,version=invoice.version,k=key())=>({...invoiceId(invoice.resource_id),p_expected_version:version,p_idempotency_key:k});
const draftBody=(id,start,previous=null,k=key())=>({...tenancyId(id),p_period_start_on:start,p_due_on:'2025-01-15',
  p_supersedes_id:previous,p_idempotency_key:k});
const draft=(actor,t,start,previous)=>answer(actor,'draft_invoice',draftBody(t.id,start,previous));
const get=(actor,id)=>answer(actor,'get_invoice',invoiceId(id));
const issue=(actor,invoice)=>answer(actor,'issue_invoice',versioned(invoice));
const voidBill=(actor,i,version=i.version)=>answer(actor,'void_invoice',{...versioned(i,version),p_reason:'Synthetic void'});
const dep=(f,kind,amount,k=key())=>({...tenancyId(f.id),p_kind:kind,p_method:'cash',p_amount_vnd:amount,p_reference:null,p_idempotency_key:k});
const reverseDeposit=(id,k=key())=>({p_entry_id:id,p_reason:'Synthetic correction',p_idempotency_key:k});
const depositList=(actor,t)=>answer(actor,'list_deposit_entries',tenancyId(t.id));
const paymentBody=(id,version,amount,claim=null,receipt=key(),k=key())=>({...invoiceId(id),p_client_receipt_id:receipt,p_amount_vnd:amount,
  p_method:claim?'bank_transfer':'cash',p_claim_id:claim,p_paid_at:null,p_expected_version:version,p_idempotency_key:k});
const revBody=(id,version,k=key())=>({p_payment_id:id,p_expected_version:version,p_idempotency_key:k,p_reason:'Synthetic returned amount'});
const fee=(kind,pricing,amount,unit,cadence='monthly')=>({kind,label:'Synthetic '+kind,cadence,pricing_mode:pricing,amount_vnd:amount,...(unit?{unit_label:unit}:{})});
const meterFee=(kind,amount)=>fee(kind,'per_use',amount,kind==='electricity'?'kWh':'m³');
const lookupMeters=async(actor,t)=>Object.fromEntries((await answer(actor,'list_billing_meters',tenancyId(t.id))).items
  .filter(row=>row.closed_on===null).map(row=>[row.utility_kind,row]));
const meterBody=(t,m,day,value,supersedes=null,k=key())=>({...tenancyId(t.id),p_meter_id:m.id,p_read_on:day,p_value:value,
  p_supersedes_id:supersedes,p_expected_version:m.version,p_idempotency_key:k});
async function record(actor,t,m,day,value,supersedes=null){
  const row=await answer(actor,'record_meter_reading',meterBody(t,m,day,value,supersedes));
  m.version=row.version;return row.resource_id;
}
const replaceBody=(t,m,day,close,open)=>({...tenancyId(t.id),p_meter_id:m.id,p_read_on:day,p_closing_value:close,
  p_opening_value:open,p_serial:null,p_expected_version:m.version,p_idempotency_key:key()});
const claimBody=(invoice,amount,asset,k=key())=>({...versioned(invoice,invoice.version,k),p_amount_vnd:amount,p_proof_asset_id:asset});
const edge=(actor,name,asset)=>request('/functions/v1/'+name,{actor,data:{asset_id:asset}});
function tinyPng(){
  const chunk=(name,bytes)=>{
    const body=Buffer.concat([Buffer.from(name),bytes]);let crc=0xffffffff;
    for(const byte of body){crc^=byte;for(let i=0;i<8;i++)crc=(crc>>>1)^((crc&1)?0xedb88320:0);}
    const length=Buffer.alloc(4),checksum=Buffer.alloc(4);length.writeUInt32BE(bytes.length);checksum.writeUInt32BE((crc^0xffffffff)>>>0);
    return Buffer.concat([length,body,checksum]);
  };
  const header=Buffer.alloc(13);header.writeUInt32BE(1,0);header.writeUInt32BE(1,4);header[8]=8;header[9]=6;
  return Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',header),chunk('tEXt',Buffer.from('Comment\0synthetic-metadata-marker')),
    chunk('IDAT',deflateSync(Buffer.from([0,70,110,170,255]))),chunk('IEND',Buffer.alloc(0))]);
}
async function proof(actor,invoice,bytes=evidencePdf(),mime='application/pdf'){
  const a=await answer(actor,'begin_payment_proof',{...invoiceId(invoice.resource_id),p_mime:mime,p_bytes:bytes.length,p_idempotency_key:key()});
  assets.push(a);
  expect(await request(`/storage/v1/object/${a.bucket_id}/${a.object_name}`,{actor,body:bytes,headers:{'Content-Type':mime}}));
  assert.equal(expect(await edge(actor,'finalize-media',a.resource_id)).status,'ready');
  return a.resource_id;
}
const safeString=value=>String(value).replaceAll("'","''");
let owner,tenant,manager,outsider,property,foreignProperty,base,usage,first,billB,billC,proofId,reported,posted;
const makeTenancy=async(code,fees=[],start='2023-01-01',end='2025-02-01',houseId=property,host=owner,linked=tenant)=>{
  const id=key(),roomId=await room(host,houseId,code);
  sql(`${seed}\nselect pg_temp.db07_seed_active('${id}','${houseId}','${roomId}','${host.id}','${linked.id}','${start}','${end}',
    '${safeString(JSON.stringify({schema_version:1,items:fees}))}'::jsonb);`);
  return {id,room:roomId,property:houseId};
};
const moneyTotals=()=>sql(`select row((select count(*) from private.invoices),(select count(*) from private.invoice_items),
  (select count(*) from private.invoice_reading_sources),(select count(*) from private.meter_readings),(select count(*) from private.room_meters),
  (select count(*) from private.meter_replacements),(select count(*) from private.payments),(select count(*) from private.deposit_entries),
  (select count(*) from private.audit_events),(select count(*) from private.operation_keys),(select count(*) from private.notifications),
  (select count(*) from private.notification_outbox))::text;`);
async function failCommit(table,when,run){
  sql(`create function private.db07_test_abort() returns trigger language plpgsql set search_path='' as
    $$ begin raise exception using errcode='PT409',message='SYNTHETIC_ROLLBACK'; end $$;
    create constraint trigger db07_test_abort after insert on private.${table} deferrable initially deferred for each row
    ${when} execute function private.db07_test_abort();`);
  try {await run();}
  finally {sql(`drop trigger db07_test_abort on private.${table};drop function private.db07_test_abort();`);}
}

try{
  sql("insert into private.areas(code,name) values('db07_area','Synthetic finance area') on conflict do nothing;");
  [owner,tenant,manager,outsider]=await Promise.all(Array.from({length:4},()=>makeActor()));
  property=await house(owner);foreignProperty=await house(outsider);
  base=await makeTenancy('BASE',[fee('service','fixed',100000),fee('electricity','fixed',50000)]);
  const foreign=await makeTenancy('FOREIGN',[],'2023-01-01','2025-02-01',foreignProperty,outsider,owner);
  await test('finance independent from room/listing flags and cross-property/tenant scope',async()=>{
    for(let mask=0;mask<8;mask++){
      await grant(owner,property,manager,mask);
      expect(await rpc(manager,'list_invoices',tenancyId(base.id)),mask&4?200:404);
      expect(await rpc(manager,'list_deposit_entries',tenancyId(foreign.id)),404);
    }
    expect(await rpc(outsider,'list_invoices',tenancyId(base.id)),404);
    expect(await rpc(null,'list_invoices',tenancyId(base.id)),401);
    expect(await rpc(tenant,'draft_invoice',draftBody(base.id,'2023-02-01')),404);
    const otherMeter=(await lookupMeters(outsider,foreign)).electricity;
    expect(await rpc(manager,'record_meter_reading',meterBody(base,otherMeter,'2023-02-01',150)),404);
    assert.equal((await answer(tenant,'list_billing_meters',tenancyId(base.id))).items.length,2);
  });
  await test('Vietnam 28/29/30/31-day calendar months, fixed and flat fees, explicit issuance',async()=>{
    const dates=[['2023-02-01','2023-03-01',28],['2024-02-01','2024-03-01',29],['2024-04-01','2024-05-01',30],['2024-12-01','2025-01-01',31]];
    const issued=[];
    for(const [start,end,days] of dates){
      const i=await draft(manager,base,start);
      expect(await rpc(tenant,'get_invoice',invoiceId(i.resource_id)),404);
      const posted=await issue(manager,i);assert.ok(posted.issued_at);
      const bill=await get(tenant,i.resource_id);
      assert.equal(bill.period_end_on,end);
      assert.equal((Date.parse(end)-Date.parse(start))/86400000,days);
      assert.equal(bill.due_on,'2025-01-15');
      assert.equal(bill.total_vnd,3150000);
      assert.deepEqual(bill.snapshot.items.map(x=>x.amount_vnd),[3000000,100000,50000]);
      issued.push(posted);
    }
    [first,billB,billC]=issued;
    expect(await rpc(manager,'draft_invoice',draftBody(base.id,'2024-02-01')),409,'BILLING_PERIOD_CONFLICT');
    assert.equal((await answer(tenant,'list_invoices',{...tenancyId(base.id),p_limit:1})).items.length,1);
  });
  await test('unsupported partial periods, requested headcount without accepted basis, and one-time fee ambiguity',async()=>{
    const partial=await makeTenancy('PARTIAL',[],'2023-01-15');
    const people=await makeTenancy('PEOPLE',[fee('service','per_person',50000,'người')]);
    const oneTime=await makeTenancy('ONCE',[fee('other','fixed',25000,undefined,'once')]);
    expect(await rpc(owner,'draft_invoice',draftBody(partial.id,'2023-01-01')),422,'UNSUPPORTED_PARTIAL_PERIOD');
    expect(await rpc(owner,'draft_invoice',draftBody(base.id,'2024-02-14')),422,'INVALID_INPUT');
    expect(await rpc(owner,'draft_invoice',draftBody(people.id,'2023-02-01')),422,'UNSUPPORTED_FEE_BASIS');
    expect(await rpc(owner,'draft_invoice',draftBody(oneTime.id,'2023-02-01')),422,'UNSUPPORTED_FEE_BASIS');
  });
  let oldElectric,newElectric,water,middle,meterInvoice;
  await test('ordered readings, replacement rollback and retained opening baseline',async()=>{
    usage=await makeTenancy('USAGE',[meterFee('electricity',3500),meterFee('water',1)],'2024-03-01');
    const meters=await lookupMeters(manager,usage);oldElectric=meters.electricity;water=meters.water;
    expect(await rpc(manager,'draft_invoice',draftBody(usage.id,'2024-03-01')),409,'METER_BOUNDARY_REQUIRED');
    expect(await rpc(manager,'record_meter_reading',meterBody(usage,oldElectric,'2024-03-02',-1)),422,'INVALID_READING');
    middle=await record(manager,usage,oldElectric,'2024-03-10',107.5);
    expect(await rpc(manager,'record_meter_reading',meterBody(usage,oldElectric,'2024-03-09',106)),409,'READING_OUT_OF_ORDER');
    await record(manager,usage,oldElectric,'2024-03-12',111);
    const swap=replaceBody(usage,oldElectric,'2024-03-15',120,10);
    const before=moneyTotals();
    await failCommit('audit_events',"when (new.action='replace_room_meter')",async()=>{
      expect(await rpc(manager,'replace_room_meter',swap),409,'SYNTHETIC_ROLLBACK');
      assert.equal(moneyTotals(),before);
    });
    const replacement=await answer(manager,'replace_room_meter',swap);
    newElectric={id:replacement.resource_id,version:replacement.version};
    await record(manager,usage,newElectric,'2024-03-25',16);
    await record(manager,usage,newElectric,'2024-04-01',20);
    await record(manager,usage,water,'2024-04-01',5.5);
    const history=(await answer(tenant,'list_meter_readings',{...tenancyId(usage.id),p_meter_id:oldElectric.id})).items;
    assert.equal(history.find(row=>row.read_on==='2024-03-01').value,100);
    assert.equal(history.find(row=>row.read_on==='2024-03-15').value,120);
  });
  await test('segment quantities 20 + 10, equal-total stale draft, void lineage and adjacent consumption',async()=>{
    const obsolete=await draft(manager,usage,'2024-03-01');
    const original=await get(manager,obsolete.resource_id);
    assert.deepEqual(original.snapshot.meter_sources[0].segments.map(s=>s.quantity),[20,10]);
    assert.deepEqual(original.snapshot.items.map(row=>row.amount_vnd),[3000000,105000,1]);
    const old=(await answer(manager,'list_billing_meters',tenancyId(usage.id))).items.find(row=>row.id===oldElectric.id);
    const corrected=await record(manager,usage,old,'2024-03-10',107.75,middle);
    expect(await rpc(manager,'issue_invoice',versioned(obsolete)),409,'STALE_DRAFT');
    await voidBill(manager,obsolete);
    expect(await rpc(manager,'draft_invoice',draftBody(usage.id,'2024-03-01')),409,'INVALID_INVOICE_LINEAGE');
    const i=await draft(manager,usage,'2024-03-01',obsolete.resource_id);
    assert.equal(i.total_vnd,obsolete.total_vnd);
    const race=await Promise.all([rpc(manager,'issue_invoice',versioned(i)),rpc(owner,'issue_invoice',versioned(i))]);
    assert.deepEqual(race.map(r=>r.status).sort(),[200,409]);
    meterInvoice=race.find(r=>r.status===200).data;
    const issued=await get(tenant,meterInvoice.resource_id);
    assert.notEqual(issued.source_hash,original.source_hash);
    assert.equal(issued.supersedes_id,obsolete.resource_id);
    expect(await rpc(manager,'record_meter_reading',meterBody(usage,old,'2024-03-10',108,corrected)),409,'READING_IN_USE');
    await record(manager,usage,newElectric,'2024-05-01',20.75);
    await record(manager,usage,water,'2024-05-01',6);
    const adjacent=await issue(manager,await draft(manager,usage,'2024-04-01'));
    const page=await get(tenant,adjacent.resource_id);
    assert.equal(page.snapshot.meter_sources[0].segments[0].from_reading_id,issued.snapshot.meter_sources[0].segments[1].to_reading_id);
    assert.equal(page.snapshot.items[1].amount_vnd,2625);
    sql(`update private.invoice_items set amount_vnd=0 where invoice_id='${meterInvoice.resource_id}';`,'23514');
    sql(`delete from private.invoice_items where invoice_id='${meterInvoice.resource_id}';`,'23514');
    sql(`insert into private.invoice_items(invoice_id,position,kind,label,pricing_mode,quantity,unit_price_vnd,amount_vnd)
      values('${meterInvoice.resource_id}',99,'other','Synthetic late line','fixed',1,1,1);`,'23514');
    await voidBill(manager,meterInvoice);
    const reissued=await issue(manager,await draft(manager,usage,'2024-03-01',meterInvoice.resource_id));
    assert.equal((await get(tenant,meterInvoice.resource_id)).status,'void');
    assert.equal((await get(tenant,reissued.resource_id)).source_hash,issued.source_hash);
    assert.equal(sql(`select count(*) from private.invoices where room_id='${usage.room}'
      and period_start_on='2024-03-01' and status='issued';`),'1');
  });
  await test('exact HALF_UP per line and line/total overflow boundaries',async()=>{
    const rounded=await makeTenancy('ROUND',[meterFee('electricity',1),meterFee('water',1)],'2024-03-01');
    const meters=await lookupMeters(owner,rounded);
    await record(owner,rounded,meters.electricity,'2024-04-01',100.5);
    await record(owner,rounded,meters.water,'2024-04-01',5.5);
    const d=await draft(owner,rounded,'2024-03-01');assert.equal(d.total_vnd,3000002);
    assert.deepEqual((await get(owner,d.resource_id)).snapshot.items.map(row=>row.amount_vnd),[3000000,1,1]);
    for(const [code,n] of [['LINE-OVERFLOW',10000100],['SUM-OVERFLOW',5000100]]){
      const f=await makeTenancy(code,[meterFee('electricity',1000000000000),meterFee('water',1000000000000)],'2024-03-01');
      const m=await lookupMeters(owner,f);
      await record(owner,f,m.electricity,'2024-04-01',n);
      await record(owner,f,m.water,'2024-04-01',n-95);
      expect(await rpc(owner,'draft_invoice',draftBody(f.id,'2024-03-01')),422,'MONEY_OVERFLOW');
    }
  });
  await test('payment proof PDF and image, tenant claim alone leaves debt intact',async()=>{
    proofId=await proof(tenant,first);
    expect(await edge(manager,'get-media-url',proofId),404);
    expect(await rpc(outsider,'begin_payment_proof',{...invoiceId(first.resource_id),p_mime:'application/pdf',p_bytes:100,p_idempotency_key:key()}),404);
    expect(await rpc(tenant,'submit_payment_claim',claimBody(billB,500000,proofId)),422,'INVALID_ATTACHMENT');
    reported=await answer(tenant,'submit_payment_claim',claimBody(first,1200000,proofId));
    const after=await get(tenant,first.resource_id);
    assert.equal(after.transfer_reported,true);assert.equal(after.outstanding_vnd,3150000);
    expect(await rpc(tenant,'post_payment',paymentBody(first.resource_id,after.version,1200000,reported.resource_id)),404);
    const signed=expect(await edge(manager,'get-media-url',proofId));
    assert.equal((await request(signed.path)).status,200);
    expect(await edge(outsider,'get-media-url',proofId),404);
    const pending=await proof(tenant,billB,tinyPng(),'image/png');
    const claim=await answer(tenant,'submit_payment_claim',claimBody(billB,100000,pending));
    const withdrew=await answer(tenant,'withdraw_payment_claim',{p_claim_id:claim.resource_id,p_expected_version:claim.version,p_idempotency_key:key()});
    assert.equal(withdrew.status,'canceled');
    assert.equal((await get(tenant,billB.resource_id)).net_posted_vnd,0);
  });
  await test('claim approval race, partial receipts, overpayment and receipt idempotency',async()=>{
    const input=paymentBody(first.resource_id,reported.version,1000000,reported.resource_id);
    const race=await Promise.all([rpc(manager,'post_payment',input),rpc(manager,'post_payment',{...input,p_client_receipt_id:key(),p_idempotency_key:key()})]);
    assert.deepEqual(race.map(r=>r.status).sort(),[200,409]);
    const winningInput=race[0].status===200?input:null;
    posted=race.find(r=>r.status===200).data;
    if(winningInput)assert.equal((await answer(manager,'post_payment',winningInput)).replayed,true);
    assert.equal(sql(`select count(*) from private.payments where claim_id='${reported.resource_id}';`),'1');
    const bill=await get(tenant,first.resource_id);
    assert.equal(bill.payment_status,'partial');assert.equal(bill.net_posted_vnd,1000000);
    expect(await rpc(manager,'post_payment',paymentBody(first.resource_id,bill.version,2150001)),409,'OVERPAYMENT');
    expect(await rpc(manager,'post_payment',paymentBody(first.resource_id,bill.version,0)),422,'INVALID_INPUT');
    const cash=paymentBody(first.resource_id,bill.version,1500000);
    const cashRace=await Promise.all([rpc(manager,'post_payment',cash),rpc(manager,'post_payment',paymentBody(first.resource_id,bill.version,1500000))]);
    assert.deepEqual(cashRace.map(r=>r.status).sort(),[200,409]);
    const cashReceipt=cashRace.find(r=>r.status===200).data;
    const stamp=sql(`select client_receipt_id from private.payments where id='${cashReceipt.resource_id}';`);
    expect(await rpc(manager,'post_payment',paymentBody(first.resource_id,cashReceipt.version,1,null,stamp)),409,'DUPLICATE_RECEIPT');
    expect(await rpc(manager,'post_payment',paymentBody(first.resource_id,cashReceipt.version,650001)),409,'OVERPAYMENT');
    const next=paymentBody(first.resource_id,cashReceipt.version,650000);
    const final=await answer(manager,'post_payment',next);
    assert.equal((await answer(manager,'post_payment',next)).replayed,true);
    assert.equal((await get(tenant,first.resource_id)).payment_status,'paid');
    assert.equal(final.outstanding_vnd,0);
    sql(`update private.payments set amount_vnd=1 where id='${posted.resource_id}';`,'23514');
    sql(`delete from private.payments where id='${posted.resource_id}';`,'23514');
  });
  await test('full append-only receipt reversal, void debt block and pending-claim handling',async()=>{
    const current=await get(manager,first.resource_id);
    expect(await rpc(manager,'void_invoice',{...versioned(first,current.version),p_reason:'Synthetic void'}),409,'INVOICE_VOID_BLOCKED');
    expect(await rpc(manager,'reverse_payment',{...revBody(posted.resource_id,current.version),p_reason:''}),422,'INVALID_INPUT');
    const input=revBody(posted.resource_id,current.version);
    const reversed=await answer(manager,'reverse_payment',input);
    assert.equal(reversed.outstanding_vnd,1000000);
    assert.equal((await answer(manager,'reverse_payment',input)).replayed,true);
    expect(await rpc(manager,'reverse_payment',revBody(posted.resource_id,reversed.version)),409,'ALREADY_REVERSED');
    assert.equal(sql(`select count(*) from private.payments where id='${posted.resource_id}' and amount_vnd=1000000;`),'1');
    const claimAsset=await proof(tenant,billC);
    const claim=await answer(tenant,'submit_payment_claim',claimBody(billC,200000,claimAsset));
    const result=await voidBill(manager,billC,claim.version);
    const history=(await answer(tenant,'list_invoice_payments',invoiceId(billC.resource_id))).items;
    assert.equal(history.find(x=>x.id===claim.resource_id).status,'canceled');
    assert.equal((await get(tenant,billC.resource_id)).void_reason,'Synthetic void');
    expect(await rpc(manager,'post_payment',paymentBody(billC.resource_id,result.version,1,claim.resource_id)),409,'INVALID_TRANSITION');
    const thirdBill=await issue(manager,await draft(manager,base,'2024-04-01',billC.resource_id));
    assert.equal((await get(tenant,thirdBill.resource_id)).supersedes_id,billC.resource_id);
    const declineAsset=await proof(tenant,thirdBill);
    const declined=await answer(tenant,'submit_payment_claim',claimBody(thirdBill,200000,declineAsset));
    assert.equal((await answer(manager,'reject_payment',{p_claim_id:declined.resource_id,p_expected_version:declined.version,
      p_idempotency_key:key(),p_reason:'Synthetic reconciliation'})).status,'rejected');
  });
  await test('independent deposits, concurrent refunds and safe reversals',async()=>{
    const invoice=await get(tenant,first.resource_id);
    const input=dep(base,'receipt',100000);
    const receipt=await answer(manager,'record_deposit_entry',input);
    assert.equal((await answer(manager,'record_deposit_entry',input)).replayed,true);
    const race=await Promise.all([rpc(manager,'record_deposit_entry',dep(base,'refund',70000)),rpc(owner,'record_deposit_entry',dep(base,'refund',70000))]);
    assert.deepEqual(race.map(r=>r.status).sort(),[200,409]);
    expect(race.find(r=>r.status===409),409,'NEGATIVE_DEPOSIT');
    const refund=race.find(r=>r.status===200).data;
    expect(await rpc(manager,'reverse_deposit_entry',reverseDeposit(receipt.resource_id)),409,'NEGATIVE_DEPOSIT');
    const restored=await answer(manager,'reverse_deposit_entry',reverseDeposit(refund.resource_id));assert.equal(restored.balance_vnd,100000);
    const zero=await answer(owner,'reverse_deposit_entry',reverseDeposit(receipt.resource_id));assert.equal(zero.balance_vnd,0);
    expect(await rpc(owner,'reverse_deposit_entry',reverseDeposit(receipt.resource_id)),409,'ALREADY_REVERSED');
    const ledger=await depositList(tenant,base);assert.equal(ledger.balance_vnd,0);assert.equal(ledger.revision,4);
    assert.equal(ledger.items.length,4);
    const unchanged=await get(tenant,first.resource_id);
    assert.equal(unchanged.net_posted_vnd,invoice.net_posted_vnd);assert.equal(unchanged.outstanding_vnd,invoice.outstanding_vnd);
    sql(`update private.deposit_entries set amount_vnd=1 where id='${receipt.resource_id}';`,'23514');
    sql(`delete from private.deposit_entries where id='${receipt.resource_id}';`,'23514');
  });
  await test('fault injection rolls back invoice, posted receipt, deposit and journal side effects',async()=>{
    const body=draftBody(base.id,'2023-03-01');
    const before=moneyTotals();
    await failCommit('audit_events',"when (new.action='draft_invoice')",async()=>{
      expect(await rpc(manager,'draft_invoice',body),409,'SYNTHETIC_ROLLBACK');assert.equal(moneyTotals(),before);
    });
    const drafted=await answer(manager,'draft_invoice',body);
    const i=await issue(manager,drafted);
    const pay=paymentBody(i.resource_id,i.version,100);
    const deposit=dep(base,'receipt',100);
    const expected=moneyTotals();
    await failCommit('notification_outbox','',async()=>{
      expect(await rpc(manager,'post_payment',pay),409,'SYNTHETIC_ROLLBACK');
      expect(await rpc(manager,'record_deposit_entry',deposit),409,'SYNTHETIC_ROLLBACK');
      assert.equal(moneyTotals(),expected);
    });
    assert.equal((await answer(manager,'post_payment',pay)).outstanding_vnd,3149900);
    assert.equal((await answer(manager,'record_deposit_entry',deposit)).balance_vnd,100);
  });
  await test('private minimal Realtime and post-revocation proof signing and replay denial',async()=>{
    const topic='user:'+tenant.id;const socket=await connect();
    assert.equal(await join(socket,topic,tenant),'ok');
    assert.equal(await join(await connect(),topic,outsider),'error');
    const input=dep(base,'receipt',200);
    await answer(manager,'record_deposit_entry',input);
    const notifications=expect(await view(tenant,`my_notifications?resource_id=eq.${base.id}&kind=eq.billing_changed&order=version.desc&limit=1`));
    assert.equal(notifications[0].resource_kind,'billing');
    const matched=await socket.wait(broadcast(topic,notifications[0].event_id));
    assert.ok(matched,'Committed billing invalidation received');
    assert.deepEqual(Object.keys(matched.payload.payload).sort(),['id','kind','version']);
    await grant(owner,property,manager,3);
    expect(await rpc(manager,'record_deposit_entry',input),404);
    expect(await rpc(manager,'get_invoice',invoiceId(first.resource_id)),404);
    expect(await edge(manager,'get-media-url',proofId),404);
    assert.ok((await get(tenant,first.resource_id)).net_posted_vnd>0);
  });
  await test('archive blocks unresolved finance after occupancy releases and permits clear deposits',async()=>{
    const f=await makeTenancy('ARCHIVE');
    const held=await answer(owner,'record_deposit_entry',dep(f,'receipt',10000));
    const paidInvoice=await issue(owner,await draft(owner,f,'2023-02-01'));
    const paidReceipt=await answer(owner,'post_payment',paymentBody(paidInvoice.resource_id,paidInvoice.version,3000000));
    const roomRow=(await answer(owner,'list_rooms',{p_property_id:property})).items.find(x=>x.id===f.room);
    const archive={p_property_id:property,p_kind:'room',p_asset_id:f.room,p_expected_version:roomRow.version,p_idempotency_key:key()};
    expect(await rpc(owner,'archive_asset',archive),409,'ROOM_ALLOCATION_ACTIVE');
    sql(`update private.tenancies set status='ended' where id='${f.id}';update private.room_allocations
      set state='released',released_at=clock_timestamp() where tenancy_id='${f.id}';`);
    expect(await rpc(owner,'archive_asset',archive),409,'FINANCIAL_OBLIGATIONS_ACTIVE');
    await answer(owner,'reverse_deposit_entry',reverseDeposit(held.resource_id));
    assert.equal((await answer(owner,'archive_asset',archive)).status,'archived');
    expect(await rpc(owner,'reverse_payment',revBody(paidReceipt.resource_id,paidReceipt.version)),409,'INVALID_TRANSITION');
    assert.equal((await get(tenant,paidInvoice.resource_id)).payment_status,'paid');
    sql(`update private.tenancies set status='ended' where id='${base.id}';update private.room_allocations
      set state='released',released_at=clock_timestamp() where tenancy_id='${base.id}';`);
    const heldRoom=(await answer(owner,'list_rooms',{p_property_id:property})).items.find(x=>x.id===base.room);
    expect(await rpc(owner,'archive_asset',{...archive,p_asset_id:base.room,p_expected_version:heldRoom.version,p_idempotency_key:key()}),409,'FINANCIAL_OBLIGATIONS_ACTIVE');
  });
  await test('canceled pre-handover tenancy permits refund of its recorded deposit',async()=>{
    const roomId=await room(owner,property,'CANCEL-DEPOSIT');
    const c=await answer(owner,'save_external_contact',{p_property_id:property,p_contact_id:null,p_name:'Synthetic canceled fixture',
      p_phone:null,p_email:null,p_expected_version:0,p_idempotency_key:key()});
    const day=sql("select (clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date;");
    const end=new Date(Date.parse(day)+5*86400000).toISOString().slice(0,10);
    const started=await answer(owner,'start_tenancy',{p_property_id:property,p_room_id:roomId,p_request_id:null,p_contact_id:c.resource_id,
      p_start_on:day,p_end_on:end,p_idempotency_key:key()});
    const f={id:started.resource_id};
    await answer(owner,'record_deposit_entry',dep(f,'receipt',10000));
    await answer(owner,'cancel_pre_handover',{...tenancyId(f.id),p_reason:'Synthetic cancel',p_expected_version:started.version,p_idempotency_key:key()});
    expect(await rpc(owner,'record_deposit_entry',dep(f,'receipt',100)),409,'INVALID_TRANSITION');
    assert.equal((await answer(owner,'record_deposit_entry',dep(f,'refund',10000))).balance_vnd,0);
  });
  console.log(`PASS DB-07 ${passed} grouped API/Storage/Realtime assertions`);
}finally{
  for(const socket of sockets)socket.close();
  for(const id of houses){
    sql(`begin;
      update private.tenancies set status='ended' where property_id='${id}' and status in ('active','ending');
      update private.tenancies set status='canceled',cancel_reason='Synthetic fixture cleanup'
        where property_id='${id}' and status in ('pending_terms','pending_handover');
      update private.room_allocations set state='released',released_at=clock_timestamp()
        where tenancy_id in (select id from private.tenancies where property_id='${id}') and state in ('held','confirmed');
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
      from private.notifications n where n.id=o.notification_id and n.account_id='${actor.id}' and o.state in ('pending','leased');`);
    sql(`update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id='${actor.auth}';`);
    const result=await request('/auth/v1/admin/users/'+actor.auth,{admin:true,method:'DELETE'});
    assert.ok([200,204,404].includes(result.status),'Synthetic Auth cleanup');
  }
}
