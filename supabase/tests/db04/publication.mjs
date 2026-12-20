import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createHmac, randomUUID } from 'node:crypto';
import { deflateSync } from 'node:zlib';
import { spawnSync } from 'node:child_process';

const settings=JSON.parse(readFileSync(0,'utf8').replace(/^\uFEFF/,''));
assert.match(settings.url,/^http:\/\/127\.0\.0\.1:(55831|55931|56031|56131|56231|56331|56431|56531|56631|56731|56831|56931)$/);
assert.match(settings.container,/^supabase_db_rentora-db0[456789]-[abde]$/);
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
function blocked(response) {assert.ok([400,401,403,404,409,422].includes(response.status),`Storage denial HTTP ${response.status}`);}
const rpc=(actor,name,data={},admin=false)=>request('/rest/v1/rpc/'+name,{actor,data,api:true,admin});
const edge=(actor,name,data)=>request('/functions/v1/'+name,{actor,data});
const view=(actor,path)=>request('/rest/v1/'+path,{actor,api:true});
async function test(name,run){await run();passed++;console.log('PASS '+name);}
async function makeActor() {
  const email=`db04-${key()}@example.test`,password=`${key()}!8Q`;
  const user=expect(await request('/auth/v1/admin/users',{admin:true,data:{email,password,email_confirm:true}}));
  const actor={auth:user.id};actors.push(actor);
  actor.token=expect(await request('/auth/v1/token?grant_type=password',{data:{email,password}})).access_token;
  actor.id=expect(await view(actor,'me'))[0].account_id;
  return actor;
}
const claims=actor=>JSON.parse(Buffer.from(actor.token.split('.')[1],'base64url'));
async function stepUp(actor){
  const factor=expect(await request('/auth/v1/factors',{actor,data:{factor_type:'totp',friendly_name:'DB04 synthetic'}}));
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
  const id=expect(await rpc(actor,'create_property',{p_name:'Synthetic DB04 property',p_area_code:'db04_area',p_address_exact:'Synthetic exact address',p_idempotency_key:key()})).resource_id;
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
const fees=[{kind:'service',label:'Fixed',cadence:'monthly',pricing_mode:'fixed',amount_vnd:100000},
  {kind:'electricity',label:'Electricity',cadence:'monthly',pricing_mode:'per_use',amount_vnd:3500,unit_label:'kWh'},
  {kind:'water',label:'Water',cadence:'monthly',pricing_mode:'unknown',amount_vnd:null},
  {kind:'other',label:'One-time',cadence:'once',pricing_mode:'fixed',amount_vnd:150000}];
const draft=(property,roomId)=>({p_property_id:property,p_room_id:roomId,p_listing_id:null,p_title:'Synthetic public title',p_description:'Synthetic public description',
  p_rent_vnd:3000000,p_deposit_vnd:5000000,p_available_from_on:'2027-01-01',p_fees:fees,p_amenity_codes:['db04_wifi'],p_photo_asset_ids:[],p_expected_version:0,p_idempotency_key:key()});
const listingChange=(id,version)=>({p_listing_id:id,p_expected_version:version,p_idempotency_key:key()});
const managed=async(actor,id)=>expect(await rpc(actor,'get_managed_listing',{p_listing_id:id}));
const listingDetail=async(id)=>expect(await view(null,`listing_detail?id=eq.${id}`));
const decision=(kind,id,action,version,until=null)=>({p_kind:kind,p_id:id,p_action:action,p_reason_code:'reviewed',p_internal_note:'Synthetic internal note',p_expires_at:until,p_expected_version:version,p_idempotency_key:key()});
const future=()=>new Date(Date.now()+3600000).toISOString();
const sameCommit=(one,two)=>{const{replayed:a,...left}=one,{replayed:b,...right}=two;assert.equal(a,false);assert.equal(b,true);assert.deepEqual(left,right,'Same committed result');};

function png(){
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
function pdf(){
  let result='%PDF-1.4\n';const offsets=[];
  const objects=['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] >>'];
  for(const [i,obj] of objects.entries()){offsets.push(result.length);result+=`${i+1} 0 obj\n${obj}\nendobj\n`;}
  const xref=result.length;
  return Buffer.from(result+`xref\n0 4\n0000000000 65535 f \n${offsets.map(n=>`${String(n).padStart(10,'0')} 00000 n \n`).join('')}trailer\n<< /Root 1 0 R /Size 4 >>\nstartxref\n${xref}\n%%EOF\n`);
}
const image=png();
function jpegWithMetadata(){
  // Generated 2x2 synthetic JPEG. Inject APP1 and COM markers for the decoder path.
  const image=Buffer.from('/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAAMCAgMCAgMDAwMEAwMEBQgFBQQEBQoHBwYIDAoMDAsKCwsNDhIQDQ4RDgsLEBYQERMUFRUVDA8XGBYUGBIUFRT/2wBDAQMEBAUEBQkFBQkUDQsNFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBT/wAARCAACAAIDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD8rrm5mvbmW4uJXnuJXMkksrFndicliTySTzk0UUVtW/iS9WRD4Uf/2Q==','base64');
  function segment(marker, text){
    const payload=Buffer.from(text),header=Buffer.alloc(4);
    header.writeUInt16BE(marker);header.writeUInt16BE(payload.length+2,2);
    return Buffer.concat([header,payload]);
  }
  return Buffer.concat([image.subarray(0,2),segment(0xffe1,'Exif\0\0synthetic-exif-marker'),segment(0xfffe,'synthetic-jpeg-comment'),image.subarray(2)]);
}
async function intent(actor,purpose,houseId,listingId,bytes=image,mime='image/png'){
  const args={p_purpose:purpose,p_property_id:houseId,p_listing_id:listingId,p_mime:mime,p_bytes:bytes.length,p_idempotency_key:key()};
  const asset=expect(await rpc(actor,'begin_upload',args));assets.push(asset);return {asset,args};
}
const objectPath=asset=>`/storage/v1/object/${asset.bucket_id}/${asset.object_name}`;
const upload=(actor,asset,bytes=image,mime='image/png',extra={})=>request(objectPath(asset),{actor,body:bytes,headers:{'Content-Type':mime,...extra}});
async function ready(actor,purpose,houseId,listingId,bytes=image,mime='image/png'){
  const {asset}=await intent(actor,purpose,houseId,listingId,bytes,mime);
  expect(await upload(actor,asset,bytes,mime));
  assert.equal(expect(await edge(actor,'finalize-media',{asset_id:asset.resource_id})).status,'ready');
  return asset;
}
const sign=(actor,asset)=>edge(actor,'get-media-url',{asset_id:asset.resource_id});
async function prepare(actor,property,roomId){
  const body=draft(property,roomId),listing=expect(await rpc(actor,'save_listing',body));
  const photo=await ready(actor,'listing_photo',property,listing.resource_id);
  const edit={...body,p_listing_id:listing.resource_id,p_photo_asset_ids:[photo.resource_id],p_expected_version:listing.version,p_idempotency_key:key()};
  const saved=expect(await rpc(actor,'save_listing',edit));
  const submitted=expect(await rpc(actor,'submit_listing',listingChange(listing.resource_id,saved.version)));
  return {id:listing.resource_id,photo,edit,submitted};
}
function asClient(actor,statement,expected){
  const jwt=JSON.stringify(claims(actor)).replaceAll("'","''");
  sql(`begin;set session authorization authenticator;set local role authenticated;select set_config('request.jwt.claims','${jwt}',true) is not null;${statement};rollback;`,expected,'supabase_admin');
}

try {
  sql("insert into private.areas(code,name) values('db04_area','Synthetic area') on conflict do nothing;insert into private.amenities(code,label) values('db04_wifi','Synthetic Wi-Fi') on conflict do nothing;");
  const owner=await makeActor(),otherOwner=await makeActor(),editor=await makeActor(),roomManager=await makeActor(),
    finance=await makeActor(),reporter=await makeActor(),mod=await makeActor(),otherMod=await makeActor();
  const a=await house(owner),b=await house(otherOwner),r1=await room(owner,a,'DB04.1'),r2=await room(owner,a,'DB04.2'),rb=await room(otherOwner,b,'DB04.B');
  await grant(owner,a,editor,2);await grant(owner,a,roomManager,1);await grant(owner,a,finance,4);
  propertyScope(mod,a);propertyScope(otherMod,b);propertyScope(owner,a);
  const draftBody=draft(a,r1),listing=expect(await rpc(editor,'save_listing',draftBody)),id=listing.resource_id;

  await test('draft and exact-address isolation with independent G02 capabilities',async()=>{
    assert.equal((await listingDetail(id)).length,0);
    expect(await rpc(editor,'list_managed_listings',{p_property_id:a}));
    expect(await rpc(editor,'list_rooms',{p_property_id:a}),404);
    expect(await rpc(roomManager,'save_listing',draftBody),404);
    expect(await rpc(finance,'save_listing',draftBody),404);
    expect(await rpc(otherOwner,'get_managed_listing',{p_listing_id:id}),404);
    expect(await rpc(editor,'save_listing',draft(a,rb)),404);
    expect(await rpc(editor,'submit_listing',listingChange(id,1)),422,'INVALID_ATTACHMENT');
  });
  const {asset:photo,args:photoArgs}=await intent(editor,'listing_photo',a,id);
  await test('upload intent bound to actor and exact path, with no client overwrite, copy, list or deletion',async()=>{
    sameCommit(photo,expect(await rpc(editor,'begin_upload',photoArgs)));
    blocked(await upload(otherOwner,photo));
    blocked(await request(objectPath(photo)+'-wrong',{actor:editor,body:image,headers:{'Content-Type':'image/png'}}));
    expect(await upload(editor,photo));blocked(await upload(editor,photo,image,'image/png',{'x-upsert':'true'}));
    blocked(await request(objectPath(photo),{actor:editor}));
    const list=await request(`/storage/v1/object/list/${photo.bucket_id}`,{actor:editor,data:{prefix:'staged/',limit:100}});
    if(list.status===200)assert.equal(list.data.length,0);else blocked(list);
    blocked(await request('/storage/v1/object/copy',{actor:editor,data:{bucketId:photo.bucket_id,sourceKey:photo.object_name,destinationKey:'ready/'+photo.resource_id}}));
    const removed=await request(`/storage/v1/object/${photo.bucket_id}`,{actor:editor,method:'DELETE',data:{prefixes:[photo.object_name]}});
    if(removed.status===200)assert.equal(removed.data.length,0);else blocked(removed);
    expect(await edge(editor,'finalize-media',{asset_id:photo.resource_id}));
    expect(await edge(editor,'finalize-media',{asset_id:photo.resource_id,p_path:photo.object_name}),422);
    blocked(await rpc(editor,'media_storage_target',{p_asset_id:photo.resource_id}));
  });
  await test('Edge validates actual bytes, expiry and quota before accepting a ready attachment',async()=>{
    const invalid=Buffer.from('synthetic invalid image');
    const {asset:bad}=await intent(editor,'listing_photo',a,id,invalid);
    expect(await upload(editor,bad,invalid));expect(await edge(editor,'finalize-media',{asset_id:bad.resource_id}),422,'MEDIA_REJECTED');
    assert.equal(sql(`select state from private.media_assets where id='${bad.resource_id}'`),'rejected');
    const {asset:expired}=await intent(editor,'listing_photo',a,id);
    sql(`update private.media_assets set expires_at=statement_timestamp()-interval '1 second' where id='${expired.resource_id}';`);
    blocked(await upload(editor,expired));expect(await edge(editor,'finalize-media',{asset_id:expired.resource_id}),409,'INVALID_TRANSITION');
    const {asset:staged}=await intent(editor,'listing_photo',a,id);
    expect(await rpc(editor,'save_listing',{...draftBody,p_listing_id:id,p_photo_asset_ids:[staged.resource_id],p_expected_version:1,p_idempotency_key:key()}),422,'INVALID_ATTACHMENT');
    sql(`insert into private.media_assets(uploader_account_id,purpose,bucket_id,declared_mime,declared_bytes,expires_at)
      select '${finance.id}','avatar','profile-media','image/png',1,statement_timestamp()-interval '1 second' from generate_series(1,20);`);
    expect(await rpc(finance,'begin_upload',{p_purpose:'avatar',p_property_id:null,p_listing_id:null,p_mime:'image/png',p_bytes:1,p_idempotency_key:key()}),429,'UPLOAD_QUOTA');
  });
  await test('sanitized photo is readable through authorized Edge URL, with cross-listing attachment denied',async()=>{
    const photoUrl=expect(await sign(editor,photo));
    const served=await request(photoUrl.path);expect(served);
    assert.equal(served.bytes.includes(Buffer.from('synthetic-metadata-marker')),false,'PNG metadata was removed');
    expect(await sign(null,photo),404);
    const another=expect(await rpc(editor,'save_listing',draft(a,r2)));
    expect(await rpc(editor,'save_listing',{...draft(a,r2),p_listing_id:another.resource_id,p_photo_asset_ids:[photo.resource_id],p_expected_version:1}),422,'INVALID_ATTACHMENT');
    sql(`insert into private.listing_photos(listing_id,asset_id,position) values('${another.resource_id}','${photo.resource_id}',1);`,'23503');
  });
  const edit={...draftBody,p_listing_id:id,p_photo_asset_ids:[photo.resource_id],p_expected_version:1,p_idempotency_key:key()};
  const saved=expect(await rpc(editor,'save_listing',edit));
  const submitBody=listingChange(id,saved.version),submitted=expect(await rpc(editor,'submit_listing',submitBody));
  await test('submission deduplication and AAL2 scoped moderation with self-conflict denial',async()=>{
    sameCommit(submitted,expect(await rpc(editor,'submit_listing',submitBody)));
    assert.equal(expect(await rpc(editor,'submit_listing',listingChange(id,submitted.version))).version,submitted.version);
    expect(await rpc(mod,'moderation_queue'),403,'STEP_UP_REQUIRED');
    expect(await rpc(mod,'moderate_resource',decision('listing',id,'publish',submitted.version,future())),403,'STEP_UP_REQUIRED');
    await stepUp(mod);await stepUp(otherMod);await stepUp(owner);
    expect(await rpc(otherMod,'get_moderation_case',{p_kind:'listing',p_id:id}),404);
    expect(await rpc(owner,'moderate_resource',decision('listing',id,'publish',submitted.version,future())),404);
    assert.ok(expect(await rpc(mod,'moderation_queue')).items.some(x=>x.id===id));
    const approval=decision('listing',id,'publish',submitted.version,future());const result=expect(await rpc(mod,'moderate_resource',approval));
    sameCommit(result,expect(await rpc(mod,'moderate_resource',approval)));
    sql(`update private.moderation_decisions set reason_code='changed' where listing_id='${id}';`,'23514');
  });
  const second=await prepare(editor,a,r2);
  expect(await rpc(mod,'moderate_resource',decision('listing',second.id,'publish',second.submitted.version,future())));
  await test('anonymous allowlist, separate cost semantics, filters and signed stable cursor',async()=>{
    const first=expect(await rpc(null,'search_listings',{p_area_codes:['db04_area'],p_rent_max:3000000,p_amenity_codes:['db04_wifi'],p_sort:'lowest_rent',p_limit:1}));
    assert.equal(first.items.length,1);assert.ok(first.next_cursor);
    const following=expect(await rpc(null,'search_listings',{p_area_codes:['db04_area'],p_rent_max:3000000,p_amenity_codes:['db04_wifi'],p_sort:'lowest_rent',p_limit:1,p_cursor:first.next_cursor}));
    assert.equal(following.items.length,1);assert.notEqual(first.items[0].id,following.items[0].id);assert.equal(following.next_cursor,null);
    expect(await rpc(null,'search_listings',{p_sort:'largest',p_cursor:first.next_cursor}),422,'INVALID_CURSOR');
    expect(await rpc(null,'search_listings',{p_cursor:'AAAA.'+'0'.repeat(64)}),422,'INVALID_CURSOR');
    assert.equal(expect(await rpc(null,'search_listings',{p_desired_start_on:'2026-12-31'})).items.length,0);
    const payload=(await listingDetail(id))[0].listing;
    for(const field of ['address_exact','owner_membership_id','created_by','property_id','room_id','bucket_id','object_name'])assert.equal(field in payload,false,field);
    assert.equal(payload.monthly_known_fixed_vnd,3100000);assert.equal(payload.deposit_vnd,5000000);assert.equal(payload.has_unestimated_monthly_fees,true);
    assert.equal(payload.fees.find(f=>f.pricing_mode==='unknown').amount_vnd,null);
    expect(await request(expect(await sign(null,photo)).path));
  });
  await test('report dedup and private scoped PDF evidence, with immutable decisions',async()=>{
    const evidence=await ready(reporter,'report_evidence',a,id,pdf(),'application/pdf');
    const args={p_listing_id:id,p_reason_code:'price',p_note:'Synthetic report note',p_evidence_asset_id:evidence.resource_id,p_idempotency_key:key()};
    const submittedReport=expect(await rpc(reporter,'submit_report',args));
    assert.equal(expect(await rpc(reporter,'submit_report',{...args,p_idempotency_key:key()})).resource_id,submittedReport.resource_id);
    assert.equal(expect(await rpc(owner,'list_my_reports')).items.length,0);
    expect(await rpc(owner,'get_moderation_case',{p_kind:'report',p_id:submittedReport.resource_id}),404);
    expect(await sign(reporter,evidence),404);expect(await sign(owner,evidence),404);expect(await sign(otherMod,evidence),404);
    const download=expect(await sign(mod,evidence));assert.ok(download.path.endsWith('&download=evidence.pdf'),'Private attachment download');
    assert.ok((await request(download.path)).bytes.equals(pdf()),'Preserved PDF evidence bytes');
    const claim=expect(await rpc(mod,'moderate_resource',decision('report',submittedReport.resource_id,'claim',1)));
    expect(await rpc(mod,'moderate_resource',decision('report',submittedReport.resource_id,'resolve',claim.version)));
  });
  const ownerProof=await ready(editor,'verification_evidence',a,null),listingProof=await ready(editor,'verification_evidence',a,id);
  await test('verification scope and badge expiry, upstream room material edit and review version',async()=>{
    const args={p_property_id:a,p_listing_id:null,p_evidence_asset_id:ownerProof.resource_id,p_note:'Synthetic proof',p_idempotency_key:key()};
    const host=expect(await rpc(editor,'submit_verification',args));
    assert.equal(expect(await rpc(editor,'submit_verification',{...args,p_idempotency_key:key()})).resource_id,host.resource_id);
    expect(await rpc(mod,'moderate_resource',decision('verification',host.resource_id,'verify',1,future())));
    const caseResult=expect(await rpc(editor,'submit_verification',{...args,p_listing_id:id,p_evidence_asset_id:listingProof.resource_id,p_idempotency_key:key()}));
    expect(await rpc(mod,'moderate_resource',decision('verification',caseResult.resource_id,'verify',1,future())));
    const before=(await listingDetail(id))[0].listing;assert.equal(before.host_verified,true);assert.equal(before.listing_verified,true);
    sql(`update private.verification_cases set decided_at=statement_timestamp()-interval '2 hours',expires_at=statement_timestamp()-interval '1 hour' where id='${caseResult.resource_id}';`);
    assert.equal((await listingDetail(id))[0].listing.listing_verified,false);
    const old=await managed(editor,id);
    expect(await rpc(roomManager,'save_room',roomBody(a,'DB04.1',r1,1,25)));
    assert.equal((await listingDetail(id)).length,0);
    expect(await rpc(mod,'moderate_resource',decision('listing',id,'publish',old.version,future())),409,'VERSION_CONFLICT');
    expect(await rpc(mod,'moderate_resource',decision('listing',id,'publish',(await managed(editor,id)).version,future())));
    assert.equal((await listingDetail(id))[0].listing.area_m2,25);
  });
  await test('avatar ownership/ready validation, legacy profile version and private URL',async()=>{
    const avatar=await ready(reporter,'avatar',null,null,jpegWithMetadata(),'image/jpeg');
    expect(await rpc(otherOwner,'set_profile_avatar',{p_asset_id:avatar.resource_id,p_expected_version:1,p_idempotency_key:key()}),422,'INVALID_ATTACHMENT');
    expect(await rpc(reporter,'set_profile_avatar',{p_asset_id:avatar.resource_id,p_expected_version:1,p_idempotency_key:key()}));
    const profile=expect(await view(reporter,'me'))[0];assert.equal(profile.avatar_asset_id,avatar.resource_id);assert.equal(profile.profile_version,2);
    const signed=expect(await sign(reporter,avatar));const served=await request(signed.path);expect(served);
    assert.equal(served.bytes.includes(Buffer.from('synthetic-exif-marker')),false,'JPEG EXIF was removed');
    assert.equal(served.bytes.includes(Buffer.from('synthetic-jpeg-comment')),false,'JPEG comment was removed');
    expect(await sign(otherOwner,avatar),404);
    expect(await rpc(reporter,'upsert_profile',{p_display_name:'Synthetic',p_phone_e164:null,p_expected_version:2,p_idempotency_key:key()}));
    assert.equal(expect(await view(reporter,'me'))[0].avatar_asset_id,avatar.resource_id);
    sql(`update private.media_sign_windows set attempts=60,window_at=date_trunc('minute',clock_timestamp())+interval '1 minute' where asset_id='${avatar.resource_id}';`);
    expect(await sign(reporter,avatar),429,'RATE_LIMITED');
    blocked(await rpc(reporter,'reserve_media_signature',{p_asset_id:avatar.resource_id}));
  });
  await test('favorite retains marker only after hide, rollback and replay respect publication',async()=>{
    const favorite={p_listing_id:id,p_saved:true,p_idempotency_key:key()};expect(await rpc(reporter,'set_favorite',favorite));
    const v=(await managed(editor,id)).version,k=key();
    asClient(editor,`select api.pause_listing('${id}',${v},'${k}');select 1/0`,'22012');
    assert.equal(sql(`select count(*) from private.operation_keys where key='${k}'`),'0');
    assert.equal(sql(`select count(*) from private.audit_events where correlation_id='${k}'`),'0');
    assert.equal((await listingDetail(id)).length,1);
    expect(await rpc(editor,'pause_listing',{p_listing_id:id,p_expected_version:v,p_idempotency_key:k}));
    assert.equal((await listingDetail(id)).length,0);expect(await sign(null,photo),404);
    expect(await rpc(reporter,'set_favorite',favorite),404);
    const savedRow=expect(await view(reporter,'my_favorites'))[0];assert.equal(savedRow.available,false);assert.equal(savedRow.listing,null);
    expect(await rpc(reporter,'set_favorite',{p_listing_id:id,p_saved:false,p_idempotency_key:key()}));
    assert.equal(expect(await view(reporter,'my_favorites')).length,0);
    const resubmitted=expect(await rpc(editor,'submit_listing',listingChange(id,v+1)));
    expect(await rpc(mod,'moderate_resource',decision('listing',id,'publish',resubmitted.version,future())));
  });
  await test('material listing edit reopens review, expiration hides immediately, service closes state idempotently',async()=>{
    const edited=expect(await rpc(editor,'save_listing',{...edit,p_title:'Changed public title',p_expected_version:(await managed(editor,id)).version,p_idempotency_key:key()}));
    assert.equal(edited.status,'in_review');assert.equal((await listingDetail(id)).length,0);
    expect(await rpc(mod,'moderate_resource',decision('listing',id,'publish',edited.version,future())));
    sql(`update private.listings set published_at=statement_timestamp()-interval '2 hours',expires_at=statement_timestamp()-interval '1 hour' where id='${id}';`);
    assert.equal((await listingDetail(id)).length,0);expect(await sign(null,photo),404);blocked(await rpc(editor,'expire_listing',{p_listing_id:id}));
    const expired=expect(await rpc(null,'expire_listing',{p_listing_id:id},true));assert.equal(expired.status,'expired');
    assert.equal(expect(await rpc(null,'expire_listing',{p_listing_id:id},true)).version,expired.version);
  });
  await test('old JWT loses private signing, upload and replay after listing capability revocation',async()=>{
    const pending=await intent(editor,'listing_photo',a,id);
    expect(await sign(editor,photo));
    await grant(owner,a,editor,0,false);
    expect(await sign(editor,photo),404);blocked(await upload(editor,pending.asset));
    expect(await rpc(editor,'begin_upload',pending.args),404);
    expect(await rpc(editor,'save_listing',edit),404);
  });
  await test('owner transfer invalidates host badge even on another eligible published listing',async()=>{
    assert.equal((await listingDetail(second.id))[0].listing.host_verified,true);
    await stepUp(roomManager);
    const payload={p_property_id:a,p_phase:'propose',p_transfer_id:null,p_recipient_id:roomManager.id,p_previous_owner_mode:'revoke',
      p_previous_rooms:false,p_previous_listings:false,p_previous_finances:false,p_expected_version:await propertyVersion(owner,a),p_idempotency_key:key()};
    const transfer=expect(await rpc(owner,'transfer_property',payload));
    expect(await rpc(roomManager,'transfer_property',{...payload,p_phase:'accept',p_transfer_id:transfer.resource_id,p_recipient_id:null,p_expected_version:transfer.version,p_idempotency_key:key()}));
    assert.equal((await listingDetail(second.id))[0].listing.host_verified,false);
  });
  await test('archive versus publication serializes, with listing-aware archive hiding everything at commit',async()=>{
    const candidate=await prepare(otherOwner,b,rb);
    const responses=await Promise.all([
      rpc(otherOwner,'archive_asset',{p_property_id:b,p_kind:'room',p_asset_id:rb,p_expected_version:1,p_idempotency_key:key()}),
      rpc(otherMod,'moderate_resource',decision('listing',candidate.id,'publish',candidate.submitted.version,future())),
    ]);
    expect(responses[0]);assert.ok([200,409].includes(responses[1].status));
    assert.equal((await managed(otherOwner,candidate.id)).status,'archived');assert.equal((await listingDetail(candidate.id)).length,0);expect(await sign(null,candidate.photo),404);
    const rPublished=await room(otherOwner,b,'DB04.B2');
    const published=await prepare(otherOwner,b,rPublished);
    expect(await rpc(otherMod,'moderate_resource',decision('listing',published.id,'publish',published.submitted.version,future())));
    assert.equal((await listingDetail(published.id)).length,1);
    const expected=await propertyVersion(otherOwner,b),approvalKey=key();
    asClient(otherOwner,`select api.archive_asset('${b}','property','${b}',${expected},'${approvalKey}');select 1/0`,'22012');
    assert.equal((await listingDetail(published.id)).length,1);
    expect(await rpc(otherOwner,'archive_asset',{p_property_id:b,p_kind:'property',p_asset_id:b,p_expected_version:expected,p_idempotency_key:approvalKey}));
    assert.equal((await listingDetail(published.id)).length,0);
    assert.equal((await managed(otherOwner,published.id)).status,'archived');
  });
  console.log(`PASS ${passed} DB-04 publication/Storage/Edge/moderation groups`);
} catch(error) {
  console.error('FAIL DB-04: '+(error instanceof assert.AssertionError?error.message.split('\n')[0]:error.name));
  console.error(error.stack?.split('\n').filter(line=>line.includes('publication.mjs')).slice(0,3).join('\n'));
  process.exitCode=1;
} finally {
  try {
    for(const id of houses) {
      const owner=sql(`select m.account_id from private.properties p join private.property_memberships m on m.id=p.owner_membership_id where p.id='${id}' and p.status<>'archived';`);
      if(owner) {
        const actor=actors.find(candidate=>candidate.id===owner);assert.ok(actor,'Synthetic owner');
        expect(await rpc(actor,'archive_asset',{p_property_id:id,p_kind:'property',p_asset_id:id,p_expected_version:await propertyVersion(actor,id),p_idempotency_key:key()}));
      }
    }
    for(const bucket of ['listing-media','profile-media','moderation-media']) {
      const owned=assets.filter(asset=>asset.bucket_id===bucket);
      if(owned.length) {
        expect(await request('/storage/v1/object/'+bucket,{admin:true,method:'DELETE',data:{prefixes:owned.flatMap(asset=>[asset.object_name,'ready/'+asset.resource_id])}}));
        sql(`update private.media_assets set state='deleted' where id in(${owned.map(asset=>`'${asset.resource_id}'`).join(',')});`);
      }
    }
    for(const actor of actors) {
      sql(`update private.accounts set status='closed',closed_at=statement_timestamp() where auth_user_id='${actor.auth}';update private.accounts set auth_user_id=null where auth_user_id='${actor.auth}';`);
      expect(await request('/auth/v1/admin/users/'+actor.auth,{admin:true,method:'DELETE'}));
    }
    console.log('PASS synthetic Auth and Storage cleanup; audit history retained');
  } catch(error) {
    console.error('FAIL synthetic cleanup: '+(error instanceof assert.AssertionError?error.message.split('\n')[0]:error.name));
    process.exitCode=1;
  }
}
