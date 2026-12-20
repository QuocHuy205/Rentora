import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createHash, generateKeyPairSync, randomUUID as id } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { performance } from 'node:perf_hooks';
import { serviceClient } from '../../workers/supabase.mjs';
import { fcmTransport, invitationTransport } from '../../workers/providers.mjs';
import { cleanMedia, dispatchInvitationEmail, dispatchPush, expireOperations } from '../../workers/operations.mjs';

const config = JSON.parse(readFileSync(0, 'utf8').replace(/^\uFEFF/, ''));
assert.match(config.url, /^http:\/\/127\.0\.0\.1:(56831|56931)$/);
assert.match(config.container, config.url.endsWith('56831') ? /^supabase_db_rentora-db09-[ae]$/ : /^supabase_db_rentora-db09-[bd]$/);
const service = serviceClient(config.url, config.serverKey);
const worker = service.rpc;
const cleanup = new Map();
const users = [];
let groups = 0;

function sql(command) {
  const result = spawnSync('docker', ['exec','-i',config.container,'psql','-XAtq','-v','ON_ERROR_STOP=1','-U','postgres','-d','postgres'],
    { input: command, encoding: 'utf8', timeout: 20000 });
  assert.equal(result.status, 0, result.stderr.split('\n')[0].replace(/'.*'/g, '[redacted]'));
  return result.stdout.trim();
}
async function request(path, { user, data, body, type = 'application/json', api = false, admin = false,
  method = data || body ? 'POST' : 'GET' } = {}) {
  const response = await fetch(config.url + path, {
    method, redirect: 'error', signal: AbortSignal.timeout(20000),
    headers: {
      apikey: admin ? config.serverKey : config.publishableKey,
      ...(user ? { Authorization: 'Bearer ' + user.token } : {}),
      ...(api ? { 'Content-Profile': 'api', 'Accept-Profile': 'api' } : {}),
      'Content-Type': type,
    },
    body: body ?? (data ? JSON.stringify(data) : undefined),
  });
  return { status: response.status, json: await response.json().catch(() => null) };
}
function expected(response, status = 200) {
  assert.equal(response.status, status, 'HTTP ' + response.status + ' (' + (response.json?.code ?? response.json?.error_code ?? '') + ')');
  return response.json;
}
const rpc = (user, name, data) => request('/rest/v1/rpc/' + name,{user,data,api:true});
const call = async (user, name, data) => expected(await rpc(user,name,data));
const edge = (user, name, asset) => request('/functions/v1/' + name,{user,data:{asset_id:asset}});
const key = () => ({ p_idempotency_key: id() });
const version = p_expected_version => ({...key(),p_expected_version});
async function group(name, run) {
  await run();
  groups++;
  console.log('PASS ' + name);
}
async function actor() {
  const email = 'db09-' + id() + '@example.test', password = id() + '!8Q';
  const account = expected(await request('/auth/v1/admin/users',{admin:true,data:{email,password,email_confirm:true}}));
  const token = expected(await request('/auth/v1/token?grant_type=password',{data:{email,password}})).access_token;
  const user = { email, token, auth: account.id };
  user.id = expected(await request('/rest/v1/me',{user,api:true}))[0].account_id;
  users.push(user);
  return user;
}

const today = sql("select (clock_timestamp() at time zone 'Asia/Ho_Chi_Minh')::date;");
const day = offset => new Date(Date.parse(today) + offset * 86400000).toISOString().slice(0,10);
const time = offset => new Date(Date.now()+offset).toISOString();
const tenancy = p_tenancy_id => ({p_tenancy_id});
const pdf = () => {
  let contents = '%PDF-1.4\n';
  const offsets = ['0000000000 65535 f '];
  for (const object of ['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Kids [3 0 R] /Count 1 >>','<< /Type /Page /Parent 2 0 R /MediaBox [0 0 72 72] >>']) {
    offsets.push(String(contents.length).padStart(10,'0')+' 00000 n ');
    contents += (offsets.length-1)+' 0 obj\n'+object+'\nendobj\n';
  }
  return Buffer.from(contents+'xref\n0 4\n'+offsets.join('\n')+'\ntrailer\n<< /Root 1 0 R /Size 4 >>\nstartxref\n'+contents.length+'\n%%EOF\n');
};
const bucketPath = (asset, name = asset.object_name) => '/storage/v1/object/' + asset.bucket_id + '/' + name;
const upload = (user, asset, body, type = 'application/pdf') => request(bucketPath(asset),{user,body,type});
const mediaState = asset => sql("select state from private.media_assets where id='"+asset.resource_id+"';");
const inviteState = invite => sql("select delivery_state from private.tenancy_invitations where id='"+invite.invite_id+"';");
const outboxState = job => sql("select state from private.notification_outbox where id='"+job.id+"';");
function track(asset) {
  cleanup.set(asset.resource_id,asset);
  return asset;
}
let owner, renter, recipient, manager, property, firstRoom, listing, thread, active, confirmedViewing;
const room = () => call(owner,'save_room',{p_property_id:property,p_room_id:null,p_code:id().slice(0,8),p_name:'Synthetic room',
  p_floor:1,p_room_type:'studio',p_capacity:2,p_area_m2:20,p_status:'active',p_reason:null,...version(0)}).then(r=>r.resource_id);
const grant = async (enabled, rooms = false) => call(owner,'change_property_membership',{p_property_id:property,p_account_id:manager.id,
  p_active:enabled,p_can_manage_rooms:enabled && rooms,p_can_manage_listings:enabled && !rooms,p_can_manage_finances:false,
  ...version((await call(owner,'get_property',{p_property_id:property})).version)});
const start = (p_room_id,p_request_id,p_contact_id) => call(owner,'start_tenancy',{p_property_id:property,p_room_id,
  p_request_id,p_contact_id,p_start_on:day(0),p_end_on:day(60),...key()});
const agreement = item => call(owner,'offer_agreement',{...tenancy(item.resource_id),...version(item.version),p_rent_vnd:3000000,
  p_deposit_vnd:1500000,p_billing_day:5,p_fee_terms:{schema_version:1,items:[]},p_terms_note:'Synthetic terms'});
const accept = (user,offer,rev) => call(user,'accept_agreement',{p_agreement_version_id:offer.agreement_id,p_terms_hash:offer.terms_hash,...version(rev)});
const emailIssue = async () => {
  const contact = await call(owner,'save_external_contact',{p_property_id:property,p_contact_id:null,p_name:'Synthetic invite',
    p_phone:null,p_email:recipient.email,...version(0)});
  const held = await start(await room(),null,contact.resource_id);
  return call(owner,'invite_tenancy_link',{...tenancy(held.resource_id),p_action:'issue',...version(held.version)});
};
async function sendMessage() {
  const sent = await call(renter,'send_message',{p_conversation_id:thread,p_text:'Synthetic private message',
    p_client_message_id:id()});
  return sql("update private.notification_outbox o set available_at='1900-01-01' from private.notifications n where n.id=o.notification_id "+
    "and n.kind='message_sent' and n.resource_id='"+thread+"' and n.account_id='"+owner.id+"' and n.version="+sent.seq+" returning o.id;");
}
const eventJob = function (jobId) {
  return async (name,args) => {
    if (name !== 'claim_notification_outbox') return worker(name,args);
    const rows = await worker(name,{p_limit:4});
    return rows.filter(x=>x.id===jobId);
  };
};
const install = (p_installation_id, p_fcm_token) => call(owner,'register_installation',{p_installation_id,p_fcm_token,p_app_variant:'debug',...key()});
const consent = (user,binding,p_allowed) => rpc(user,'set_push_consent',{p_id:binding.resource_id,p_generation:binding.version,p_allowed});

async function subscribe(user, topic) {
  const url = new URL(config.url.replace('http:','ws:')+'/realtime/v1/websocket');
  url.searchParams.set('apikey',config.publishableKey);
  url.searchParams.set('vsn','1.0.0');
  const socket = new WebSocket(url);
  const messages = [];
  socket.addEventListener('message',message=>messages.push(JSON.parse(message.data)));
  async function waitFor(predicate) {
    const cutoff = Date.now()+8000;
    while (Date.now()<cutoff) {
      const index = messages.findIndex(predicate);
      if (index>=0) return messages.splice(index,1)[0];
      await new Promise(resolve=>setTimeout(resolve,20));
    }
    throw new Error('Realtime did not respond');
  }
  try {
    await new Promise((resolve,reject)=>{
      const timer = setTimeout(()=>reject(new Error('Realtime connection timeout')),8000);
      socket.addEventListener('open',()=>{clearTimeout(timer);resolve();},{once:true});
      socket.addEventListener('error',()=>{clearTimeout(timer);reject(new Error('Realtime connection error'));},{once:true});
    });
    const ref = id();
    socket.send(JSON.stringify({topic:'realtime:'+topic,event:'phx_join',ref,payload:{
      config:{private:true,broadcast:{ack:true,self:false},presence:{enabled:false},postgres_changes:[]},access_token:user.token,
    }}));
    const joined = await waitFor(frame=>frame.ref===ref && frame.event==='phx_reply');
    return { socket, waitFor, status:joined.payload.status };
  } catch (error) {
    socket.close();
    throw error;
  }
}

try {
  sql("insert into private.areas(code,name) values('db09_area','Synthetic DB09 area') on conflict do nothing;");
  [owner,renter,recipient,manager] = await Promise.all(Array.from({length:4},actor));
  property = (await call(owner,'create_property',{p_name:'Synthetic property',p_area_code:'db09_area',p_address_exact:'Synthetic private address',...key()})).resource_id;
  firstRoom = await room();
  listing = id();
  sql("insert into private.listings(id,property_id,room_id,created_by,title,description,rent_vnd,deposit_vnd,status,published_at,expires_at,content_hash) "+
    "values('"+listing+"','"+property+"','"+firstRoom+"','"+owner.id+"','Synthetic listing','Synthetic text',3000000,0,'published',"+
    "now(),now()+interval '1 day',extensions.digest('synthetic','sha256'));");

  await group('DB-09 guest discovery to request, hold, immutable terms and linked handover',async()=>{
    const detail = expected(await request('/rest/v1/listing_detail?id=eq.'+listing,{api:true}))[0];
    assert.ok(detail);
    assert.ok(!Object.hasOwn(detail.listing,'address_exact'));
    await call(renter,'set_favorite',{p_listing_id:listing,p_saved:true,...key()});
    thread = (await call(renter,'open_conversation',{p_listing_id:listing,...key()})).resource_id;
    const viewing = await call(renter,'offer_viewing_slot',{p_listing_id:listing,p_starts_at:time(3600000),p_ends_at:time(5400000),
      p_share_exact_address:false,...version(0)});
    confirmedViewing = await call(owner,'accept_viewing_slot',{p_appointment_id:viewing.resource_id,p_proposed_slot_id:viewing.slot_id,
      p_share_exact_address:false,...version(viewing.version)});
    assert.equal(confirmedViewing.status,'confirmed');
    const rental = await call(renter,'submit_rental_request',{p_listing_id:listing,p_desired_start_on:today,p_occupants:1,...key()});
    const approved = await call(owner,'decide_rental_request',{p_request_id:rental.resource_id,p_action:'approve',...version(rental.version)});
    assert.equal(approved.status,'approved');
    assert.equal(sql("select count(*) from private.tenancies where source_request_id='"+rental.resource_id+"';"),'0');
    const held = await start(firstRoom,rental.resource_id,null);
    const offered = await agreement(held);
    const host = await accept(owner,offered,offered.version);
    const both = await accept(renter,offered,host.version);
    assert.equal(both.status,'pending_handover');
    const proposal = await call(owner,'prepare_move_in',{...tenancy(held.resource_id),...version(both.version),p_effective_at:time(-5000),
      p_checklist_complete:true,p_electricity:12,p_water:3});
    const done = (user,rev) => call(user,'confirm_handover',{...tenancy(held.resource_id),p_handover_id:proposal.handover_id,
      p_evidence_asset_id:null,...version(rev)});
    const first = await done(renter,proposal.version);
    active = await done(owner,first.version);
    assert.equal(active.status,'active');
  });

  await group('DB-09 deposit and maintenance from newly activated tenancy; current authorization before replay',async()=>{
    const entry = await call(owner,'record_deposit_entry',{...tenancy(active.resource_id),p_kind:'receipt',p_amount_vnd:1200,p_method:'cash',p_reference:null,...key()});
    assert.ok(entry.resource_id);
    await call(renter,'open_maintenance',{...tenancy(active.resource_id),p_title:'Synthetic repair',p_description:'Synthetic fault',
      p_evidence_asset_id:null,...key()});
    await grant(true);
    const input = {p_property_id:property,p_room_id:await room(),p_listing_id:null,p_title:'Synthetic draft',
      p_description:'Synthetic draft body',p_rent_vnd:3000000,p_deposit_vnd:0,p_available_from_on:today,
      p_fees:[],p_amenity_codes:[],p_photo_asset_ids:[],...version(0)};
    const draft = await call(manager,'save_listing',input);
    await grant(false);
    expected(await rpc(manager,'save_listing',input),404);
    expected(await rpc(manager,'get_managed_listing',{p_listing_id:draft.resource_id}),404);
    assert.equal((await call(renter,'list_deposit_entries',tenancy(active.resource_id))).balance_vnd,1200);
  });

  await group('DB-09 private Realtime reconnect, duplicate and out-of-order invalidations with old JWT denial',async()=>{
    const topic = 'conversation:'+thread;
    const first = await subscribe(owner,topic);
    let linked;
    const message = () => call(renter,'send_message',{p_conversation_id:thread,p_text:'Synthetic realtime resync',p_client_message_id:id()});
    const latest = (p_after_seq) => call(owner,'get_conversation_messages',{p_conversation_id:thread,p_after_seq});
    const frameFor = sent => frame => frame.event==='broadcast' && frame.payload?.payload?.id===sent.id;
    try {
      assert.equal(first.status,'ok');
      // A fresh local Realtime tenant starts its WAL reader on the first join.
      // Wait for that reader before asserting delivery of the first test event.
      const deadline = Date.now()+10000;
      const replicationReady = () => sql("select exists(select 1 from pg_replication_slots where slot_type='logical' "+
        "and active and slot_name like 'supabase_realtime_messages_replication_slot%' and confirmed_flush_lsn is not null)::int;")==='1';
      let ready = replicationReady();
      while (!ready && Date.now()<deadline) {
        await new Promise(resolve=>setTimeout(resolve,150));
        ready = replicationReady();
      }
      assert.ok(ready,'Realtime Broadcast replication became ready');
      const initial = await message();
      const frame = await first.waitFor(frameFor(initial));
      assert.deepEqual(Object.keys(frame.payload.payload).sort(),['id','kind','seq']);
      first.socket.close();
      const missed = await message();
      linked = await subscribe(owner,topic);
      assert.equal(linked.status,'ok');
      const newest = await message();
      const live = await linked.waitFor(frameFor(newest));
      const cursor = live.payload.payload.seq;
      assert.deepEqual((await latest(initial.seq)).items.map(item=>item.id),[missed.id,newest.id]);
      for (const invalidation of [live,frame,live]) {
        assert.ok(invalidation.payload.payload.seq<=cursor);
        assert.deepEqual((await latest(cursor)).items,[]);
      }
      sql("update private.accounts set status='restricted',restricted_at=clock_timestamp() where id='"+owner.id+"';");
      try {
        expected(await rpc(owner,'get_conversation_messages',{p_conversation_id:thread,p_after_seq:cursor}),404);
        const stale = await subscribe(owner,topic);
        assert.equal(stale.status,'error');
        stale.socket.close();
      } finally {
        sql("update private.accounts set status='active',restricted_at=null where id='"+owner.id+"';");
      }
    } finally {
      first.socket.close();
      linked?.socket.close();
    }
  });

  await group('DB-09 invitation timeout, token rotation, verified recipient, and one-time acceptance',async()=>{
    const invite = await emailIssue();
    const [left,right] = await Promise.all([worker('claim_invitation_email',{p_limit:20}),worker('claim_invitation_email',{p_limit:20})]);
    const claimed = [...left,...right].filter(job=>job.id===invite.invite_id);
    assert.equal(claimed.length,1);
    sql("update private.tenancy_invitations set claim_until=clock_timestamp()-interval '1 second' where id='"+invite.invite_id+"';");
    let oldToken;
    const restricted = async (name,args) => name==='claim_invitation_email'
      ? (await worker(name,args)).filter(job=>job.id===invite.invite_id) : worker(name,args);
    await dispatchInvitationEmail(restricted,20,async message=>{
      oldToken=message.token;
      assert.ok(message.email===recipient.email);
      throw new DOMException('Synthetic timeout','TimeoutError');
    });
    assert.ok(oldToken);
    assert.equal(inviteState(invite),'pending');
    assert.equal(sql("select (token_digest is null)::int from private.tenancy_invitations where id='"+invite.invite_id+"';"),'1');
    sql("update private.tenancy_invitations set available_at=clock_timestamp()-interval '1 second' where id='"+invite.invite_id+"';");
    let finalToken;
    await dispatchInvitationEmail(restricted,20,async message=>{finalToken=message.token;return 'sent';});
    assert.ok(finalToken && oldToken!==finalToken);
    assert.equal(inviteState(invite),'sent');
    const digest = createHash('sha256').update(finalToken).digest('hex');
    assert.equal(sql("select (token_digest=decode('"+digest+"','hex'))::int from private.tenancy_invitations where id='"+invite.invite_id+"';"),'1');
    expected(await rpc(recipient,'claim_tenancy_invite',{p_token:oldToken,...key()}),404);
    expected(await rpc(renter,'claim_tenancy_invite',{p_token:finalToken,...key()}),404);
    const claim = {p_token:finalToken,...key()};
    const answers = await Promise.all([call(recipient,'claim_tenancy_invite',claim),call(recipient,'claim_tenancy_invite',claim)]);
    assert.deepEqual(answers.map(result=>result.replayed).sort(),[false,true]);
    expected(await rpc(recipient,'claim_tenancy_invite',{p_token:finalToken,...key()}),404);
  });

  await group('DB-09 historical metered invoice, verified cash ledger, renewal, checkout and later handover',async()=>{
    const roomId = await room();
    const tenancyId = id();
    const fixture = readFileSync(new URL('../db07/fixtures.sql',import.meta.url),'utf8');
    const fees = JSON.stringify({schema_version:1,items:[{kind:'electricity',label:'Synthetic electricity',cadence:'monthly',
      pricing_mode:'per_use',amount_vnd:3500,unit_label:'kWh'}]});
    sql(fixture+"\nselect pg_temp.db07_seed_active('"+tenancyId+"','"+property+"','"+roomId+"','"+owner.id+"','"+renter.id+
      "','2024-02-01','"+day(45)+"','"+fees+"');");
    const scope = tenancy(tenancyId);
    const meter = (await call(owner,'list_billing_meters',scope)).items.find(record=>record.utility_kind==='electricity');
    await call(owner,'record_meter_reading',{...scope,p_meter_id:meter.id,p_read_on:'2024-03-01',p_value:110,
      p_supersedes_id:null,...version(meter.version)});
    const draftInvoice = date => call(owner,'draft_invoice',{...scope,p_period_start_on:date,p_due_on:day(3),p_supersedes_id:null,...key()});
    const issue = draft => call(owner,'issue_invoice',{p_invoice_id:draft.resource_id,...version(draft.version)});
    const bill = await issue(await draftInvoice('2024-02-01'));
    const proof = pdf();
    const asset = track(await call(renter,'begin_payment_proof',{p_invoice_id:bill.resource_id,p_mime:'application/pdf',p_bytes:proof.length,...key()}));
    expected(await upload(renter,asset,proof));
    assert.equal(expected(await edge(renter,'finalize-media',asset.resource_id)).status,'ready');
    const claim = await call(renter,'submit_payment_claim',{p_invoice_id:bill.resource_id,p_amount_vnd:500,p_proof_asset_id:asset.resource_id,
      ...version(bill.version)});
    const invoice = () => call(renter,'get_invoice',{p_invoice_id:bill.resource_id});
    const reported = await invoice();
    const receipt = await call(owner,'post_payment',{p_invoice_id:bill.resource_id,p_client_receipt_id:id(),p_amount_vnd:500,
      p_method:'bank_transfer',p_claim_id:claim.resource_id,p_paid_at:null,...version(reported.version)});
    assert.equal(receipt.outstanding_vnd,reported.outstanding_vnd-500);
    const reverse = await call(owner,'reverse_payment',{p_payment_id:receipt.resource_id,p_reason:'Synthetic correction',...version(receipt.version)});
    assert.equal(reverse.outstanding_vnd,reported.outstanding_vnd);
    await call(owner,'record_deposit_entry',{...scope,p_kind:'receipt',p_amount_vnd:1750,p_method:'cash',p_reference:null,...key()});
    const offer = await call(owner,'offer_renewal',{...scope,p_end_on:day(90),p_rent_vnd:4000000,...version(1)});
    const host = await accept(owner,offer,offer.version);
    const renewal = await accept(renter,offer,host.version);
    const schedule = await call(owner,'schedule_checkout',{...scope,p_scheduled_on:today,p_note:'Synthetic checkout',...version(renewal.version)});
    const move = await call(owner,'prepare_move_out',{...scope,p_schedule_id:schedule.schedule_id,p_effective_at:'2024-04-01T00:00:00+07:00',
      p_checklist_complete:true,p_readings:{electricity:{meter_id:meter.id,value:120}},...version(schedule.version)});
    const confirm = (user,rev) => call(user,'confirm_move_out',{...scope,p_proposal_id:move.proposal_id,p_evidence_asset_id:null,...version(rev)});
    const first = await confirm(renter,move.version);
    assert.equal((await confirm(owner,first.version)).status,'ended');
    assert.equal((await invoice()).outstanding_vnd,reported.outstanding_vnd);
    assert.equal((await call(renter,'list_deposit_entries',scope)).balance_vnd,1750);
    await issue(await draftInvoice('2024-03-01'));
    const settlement = await call(owner,'propose_settlement',{...scope,p_publish:true,...version(0)});
    const finalized = await call(renter,'finalize_settlement',{p_settlement_id:settlement.resource_id,p_snapshot_hash:settlement.snapshot_hash,
      p_evidence_asset_id:null,...version(settlement.version)});
    assert.equal(finalized.status,'finalized');
    const contact = await call(owner,'save_external_contact',{p_property_id:property,p_contact_id:null,p_name:'Synthetic next resident',
      p_phone:null,p_email:null,...version(0)});
    const next = await start(roomId,null,contact.resource_id);
    const terms = await agreement(next);
    const acceptedTerms = await accept(owner,terms,terms.version);
    const evidence = async purpose => {
      const doc = track(await call(owner,'begin_tenancy_evidence',{...tenancy(next.resource_id),p_purpose:purpose,p_mime:'application/pdf',
        p_bytes:proof.length,...key()}));
      expected(await upload(owner,doc,proof));
      assert.equal(expected(await edge(owner,'finalize-media',doc.resource_id)).status,'ready');
      return doc.resource_id;
    };
    const external = await call(owner,'record_external_acceptance',{p_agreement_version_id:terms.agreement_id,p_terms_hash:terms.terms_hash,
      p_evidence_asset_id:await evidence('agreement_evidence'),...version(acceptedTerms.version)});
    const handover = await call(owner,'prepare_move_in',{...tenancy(next.resource_id),p_effective_at:time(-5000),p_checklist_complete:true,
      p_electricity:130,p_water:5,...version(external.version)});
    assert.equal((await call(owner,'confirm_handover',{...tenancy(next.resource_id),p_handover_id:handover.handover_id,
      p_evidence_asset_id:await evidence('handover_evidence'),...version(handover.version)})).status,'active');
  });

  await group('DB-09 push opt-in, revoked JWT binding, retry, generation CAS and stable event',async()=>{
    const installation = id();
    const fakeToken = 'synthetic:' + id();
    const binding = await install(installation,fakeToken);
    expected(await consent(renter,binding,true),404);
    expected(await consent(owner,binding,true));
    const hidden = await sendMessage();
    assert.ok(hidden);
    let disabledCalls = 0;
    await dispatchPush(eventJob(hidden),4,'debug',async()=>{disabledCalls++;return 'sent';});
    assert.equal(disabledCalls,0);
    assert.equal(outboxState({id:hidden}),'terminal');
    sql("insert into private.push_delivery_allowlist values('debug','message_sent') on conflict do nothing;");
    try {
      const event = await sendMessage();
      assert.ok(event);
      let seen;
      await dispatchPush(eventJob(event),4,'debug',async payload=>{seen=payload;return 'retryable';});
      assert.ok(seen && Object.keys(seen).sort().join(',')==='eventId,kind,token');
      assert.equal(outboxState({id:event}),'pending');
      sql("update private.notification_outbox set available_at='1900-01-01' where id='"+event+"';");
      let rotated;
      let retriedEventId;
      await dispatchPush(eventJob(event),4,'debug',async payload=>{
        retriedEventId=payload.eventId;
        rotated=await install(installation,'synthetic:'+id());
        return 'invalid_token';
      });
      assert.ok(retriedEventId===seen.eventId);
      assert.ok(rotated?.version>binding.version);
      const paused = await sendMessage();
      let called = false;
      await dispatchPush(eventJob(paused),4,'debug',async()=>{called=true;return 'sent';});
      assert.equal(called,false,'Consent belongs to the exact binding generation');
      expected(await consent(owner,rotated,true));
      const delivered = await sendMessage();
      await dispatchPush(eventJob(delivered),4,'debug',async()=> 'sent');
      assert.equal(outboxState({id:delivered}),'sent');
      const exhausted = await sendMessage();
      const [lease] = (await worker('claim_notification_outbox',{p_limit:100})).filter(job=>job.id===exhausted);
      assert.ok(lease);
      sql("update private.notification_outbox set attempts=8,claim_until=clock_timestamp()-interval '1 second' where id='"+exhausted+"';");
      await worker('claim_notification_outbox',{p_limit:100});
      assert.equal(outboxState({id:exhausted}),'terminal');
      assert.equal(await worker('finish_notification_outbox',{p_outbox_id:exhausted,p_lease_id:lease.lease_id,p_outcome:'sent'}),false);
    } finally {
      sql("delete from private.push_delivery_allowlist where app_variant='debug' and kind='message_sent';");
    }
  });

  await group('DB-09 real Edge and Storage cleanup recovery; preserve ready and restrict signing for old JWT',async()=>{
    const data = pdf();
    const prepared = await call(renter,'begin_operations_evidence',{...tenancy(active.resource_id),p_purpose:'maintenance_evidence',
      p_mime:'application/pdf',p_bytes:data.length,...key()});
    const asset = track(prepared);
    expected(await upload(renter,asset,data));
    assert.equal(expected(await edge(renter,'finalize-media',asset.resource_id)).status,'ready');
    const ticket = await call(renter,'open_maintenance',{...tenancy(active.resource_id),p_title:'Synthetic attachment',
      p_description:'Synthetic evidence',p_evidence_asset_id:asset.resource_id,...key()});
    assert.ok(ticket.resource_id);
    expected(await edge(renter,'get-media-url',asset.resource_id));
    await grant(true,true);
    expected(await edge(manager,'get-media-url',asset.resource_id));
    await grant(false);
    expected(await edge(manager,'get-media-url',asset.resource_id),404);
    const invalid = Buffer.from('Invalid PNG');
    const staged = track(await call(owner,'begin_upload',{p_purpose:'avatar',p_property_id:null,p_listing_id:null,
      p_mime:'image/png',p_bytes:invalid.length,...key()}));
    expected(await upload(owner,staged,invalid,'image/png'));
    const unconfirmed = serviceClient(config.url,config.serverKey,(url,options)=>
      options.method==='DELETE' ? Promise.resolve(Response.json([])) : fetch(url,options));
    await assert.rejects(unconfirmed.removeMedia({id:staged.resource_id,bucket:staged.bucket_id,ready:false}),/MEDIA_DELETE_UNCONFIRMED/);
    assert.equal(mediaState(staged),'staged');
    const rejected = track(await call(owner,'begin_upload',{p_purpose:'avatar',p_property_id:null,p_listing_id:null,
      p_mime:'image/png',p_bytes:invalid.length,...key()}));
    expected(await upload(owner,rejected,invalid,'image/png'));
    expected(await edge(owner,'finalize-media',rejected.resource_id),422);
    assert.equal(mediaState(rejected),'rejected');
    expected(await request(bucketPath(staged,'ready/'+staged.resource_id),{admin:true,body:invalid,type:'image/png'}));
    const lease = await worker('claim_media_finalize',{p_asset_id:staged.resource_id,p_actor:owner.id});
    sql("update private.media_assets set expires_at='1900-01-01' where id in ('"+staged.resource_id+"','"+rejected.resource_id+"','"+asset.resource_id+"');");
    const reserved = await worker('claim_media_cleanup',{p_limit:20});
    assert.ok(!reserved.some(job=>job.id===staged.resource_id));
    assert.equal(await worker('release_media_finalize',{p_asset_id:staged.resource_id,p_lease_id:lease}),true);
    for (const row of reserved.filter(job=>[asset.resource_id,rejected.resource_id].includes(job.id))) {
      await service.removeMedia(row);
      assert.equal(await worker('finish_media_cleanup',{p_asset_id:row.id,p_lease_id:row.lease_id}),true);
    }
    const interrupted = (await worker('claim_media_cleanup',{p_limit:20})).find(job=>job.id===staged.resource_id);
    assert.ok(interrupted);
    await service.removeMedia(interrupted);
    assert.equal(mediaState(staged),'staged');
    sql("update private.media_assets set cleanup_until=clock_timestamp()-interval '1 second' where id='"+staged.resource_id+"';");
    await cleanMedia(service,20);
    assert.equal(mediaState(staged),'deleted');
    assert.equal(mediaState(rejected),'deleted');
    assert.equal(mediaState(asset),'ready');
    expected(await edge(renter,'get-media-url',asset.resource_id));
    assert.equal(await worker('finish_media_cleanup',{p_asset_id:staged.resource_id,p_lease_id:interrupted.lease_id}),false);
    assert.equal((await call(manager,'request_account_deletion',{p_confirm:true,...version(1)})).status,'pending_deletion');
    assert.equal(await worker('has_deletion_requests_on_hold',{}),true);
    assert.ok([401,403,404].includes((await edge(manager,'get-media-url',asset.resource_id)).status));
  });

  await group('DB-09 scheduled deadlines are bounded, replay-safe and preserve confirmed allocation',async()=>{
    const renewalId = id(), initialId = id();
    const rescheduled = await call(renter,'offer_viewing_slot',{p_appointment_id:confirmedViewing.resource_id,p_starts_at:time(7200000),
      p_ends_at:time(9000000),p_share_exact_address:false,...version(confirmedViewing.version)});
    const rental = await call(recipient,'submit_rental_request',{p_listing_id:listing,p_desired_start_on:today,p_occupants:1,...key()});
    const invite = await emailIssue();
    const contact = await call(owner,'save_external_contact',{p_property_id:property,p_contact_id:null,p_name:'Synthetic offer expiry',
      p_phone:null,p_email:null,...version(0)});
    const held = await start(await room(),null,contact.resource_id);
    const bytes = pdf();
    const proof = track(await call(owner,'begin_upload',{p_purpose:'verification_evidence',p_property_id:property,p_listing_id:listing,
      p_mime:'application/pdf',p_bytes:bytes.length,...key()}));
    expected(await upload(owner,proof,bytes));
    assert.equal(expected(await edge(owner,'finalize-media',proof.resource_id)).status,'ready');
    const verification = await call(owner,'submit_verification',{p_property_id:property,p_listing_id:listing,p_evidence_asset_id:proof.resource_id,
      p_note:'Synthetic expiry fixture',...key()});
    const early = "now()-interval '2 days'", dueAt = "now()-interval '1 day'";
    sql("begin; update private.listings set published_at="+early+",expires_at="+dueAt+" where id='"+listing+"';"+
      "update private.viewing_slots set expires_at="+dueAt+" where id='"+rescheduled.slot_id+"';"+
      "update private.rental_requests set expires_at="+dueAt+" where id='"+rental.resource_id+"';"+
      "update private.verification_cases set state='verified',decided_by='"+manager.id+"',decided_at="+early+",expires_at="+dueAt+
      " where id='"+verification.resource_id+"';"+
      "update private.tenancy_invitations set created_at="+early+",expires_at="+dueAt+" where id='"+invite.invite_id+"';"+
      "update private.room_allocations set hold_expires_at="+dueAt+" where tenancy_id='"+invite.resource_id+"';"+
      "insert into private.agreement_versions(id,tenancy_id,allocation_id,version_no,term_start_on,term_end_on,rent_vnd,deposit_vnd,"+
      "billing_day,fee_terms,terms_hash,offered_at,expires_at) "+
      "select '"+initialId+"',tenancy_id,id,1,start_on,end_on,3000000,0,5,'{\"schema_version\":1,\"items\":[]}',"+
      "extensions.digest('initial deadline','sha256'),"+early+","+dueAt+" from private.room_allocations where id='"+held.hold_id+"';"+
      "insert into private.agreement_versions(id,tenancy_id,allocation_id,renews_agreement_id,version_no,kind,term_start_on,term_end_on,"+
      "rent_vnd,deposit_vnd,billing_day,fee_terms,terms_hash,offered_at,expires_at) "+
      "select '"+renewalId+"',t.id,a.allocation_id,a.id,2,'renewal',a.term_end_on,'"+day(120)+"',4000000,a.deposit_vnd,a.billing_day,a.fee_terms,"+
      "extensions.digest('renewal deadline','sha256'),"+early+","+dueAt+" from private.tenancies t join private.agreement_versions a "+
      "on a.id=t.current_agreement_version_id where t.id='"+active.resource_id+"'; commit;");
    assert.deepEqual(expected(await request('/rest/v1/listing_detail?id=eq.'+listing,{api:true})),[]);
    const due = await worker('list_due_operations',{p_kind:'listing',p_limit:1});
    assert.deepEqual(due.map(row=>row.id),[listing]);
    const results = await Promise.all([expireOperations(worker,20),expireOperations(worker,20)]);
    assert.ok(results.every(result=>Object.values(result).every(group=>group.interrupted===0)));
    assert.equal(sql("select status from private.listings where id='"+listing+"';"),'expired');
    assert.equal(sql("select count(*) from private.audit_events where action='expire_listing' and resource_id='"+listing+"';"),'1');
    assert.equal(sql("select state from private.verification_cases where id='"+verification.resource_id+"';"),'expired');
    assert.equal(sql("select state from private.viewing_slots where id='"+rescheduled.slot_id+"';"),'expired');
    assert.equal((await call(owner,'get_viewing',{p_appointment_id:confirmedViewing.resource_id})).status,'confirmed');
    assert.equal(sql("select status from private.rental_requests where id='"+rental.resource_id+"';"),'expired');
    assert.equal(sql("select (revoked_at is not null)::int from private.tenancy_invitations where id='"+invite.invite_id+"';"),'1');
    assert.equal(sql("select state from private.room_allocations where tenancy_id='"+invite.resource_id+"';"),'expired');
    assert.equal(sql("select count(*) from private.agreement_versions where status='expired' and id in ('"+initialId+"','"+renewalId+"');"),'2');
    assert.equal(sql("select state from private.room_allocations where id='"+held.hold_id+"';"),'held');
    assert.equal((await call(owner,'get_tenancy',tenancy(active.resource_id))).hold.state,'confirmed');
    const result = await rpc(renter,'list_due_operations',{p_kind:'listing',p_limit:1});
    assert.ok([401,403,404].includes(result.status));
  });

  await group('DB-09 provider wire contracts use synthetic HTTP, minimal payload and bounded failure classification',async()=>{
    const { privateKey } = generateKeyPairSync('rsa',{modulusLength:2048});
    let code = 200;
    const hits = [];
    const fcm = fcmTransport({projectId:'rentora-synthetic',clientEmail:'sender@example.test',privateKey},async(url,init)=>{
      hits.push(new URL(url).hostname);
      assert.ok(init.signal instanceof AbortSignal && init.redirect==='error');
      if (url.includes('oauth2')) {
        const jwt = init.body.get('assertion');
        const { scope } = JSON.parse(Buffer.from(jwt.split('.')[1],'base64url').toString());
        assert.equal(scope,'https://www.googleapis.com/auth/firebase.messaging');
        return Response.json({access_token:'synthetic-oauth',expires_in:3600});
      }
      const { message } = JSON.parse(init.body);
      assert.deepEqual(Object.keys(message.data).sort(),['event_id','kind']);
      return Response.json({error:{details:[{'@type':'type.googleapis.com/google.firebase.fcm.v1.FcmError',errorCode:'UNREGISTERED'}]}},{status:code});
    });
    const push = () => fcm({token:'synthetic-registration',eventId:id(),kind:'message_sent'});
    assert.equal(await push(),'sent');
    code=429; assert.equal(await push(),'retryable');
    code=403; assert.equal(await push(),'permanent');
    code=404; assert.equal(await push(),'invalid_token');
    assert.equal(hits.filter(host=>host==='oauth2.googleapis.com').length,1);
    const email = invitationTransport({apiKey:'synthetic-key',sender:'sender@example.test',claimUrl:'https://rentora.example.test/invite'},
      async(url,init)=>{
        assert.equal(url,'https://api.resend.com/emails');
        assert.ok(init.headers['Idempotency-Key'].includes('/'));
        const data=JSON.parse(init.body);
        assert.ok(data.text.endsWith('#token=synthetic'));
        return new Response(null,{status:400});
      });
    assert.equal(await email({email:'recipient@example.test',token:'synthetic',inviteId:id(),leaseId:id()}),'permanent');
  });

  await group('DB-09 indexed due scan and representative local Data API latency',async()=>{
    const plan = JSON.parse(sql("begin; with rooms as (insert into private.rooms(property_id,code,name,floor,room_type,capacity,area_m2,status,created_by) "+
      "select '"+property+"','DB09P'||lpad(n::text,3,'0'),'Synthetic indexed room',1,'studio',2,20,'active','"+owner.id+"' from generate_series(1,800) n returning id,code) "+
      "insert into private.listings(property_id,room_id,created_by,title,description,rent_vnd,deposit_vnd,status,published_at,expires_at,content_hash) "+
      "select '"+property+"',id,'"+owner.id+"','Synthetic indexed listing','Synthetic text',3000000,0,'published',"+
      "now()-interval '2 days',case when right(code,3)::integer between 100 and 120 then now()-interval '1 day' else now()+interval '1 day' end,"+
      "extensions.digest(code,'sha256') from rooms; analyze private.listings; "+
      "explain (analyze,format json) select id from private.listings where status='published' and expires_at<=statement_timestamp() "+
      "order by expires_at,id limit 20; rollback;"))[0];
    assert.match(JSON.stringify(plan.Plan),/listing_due/);
    assert.equal(plan.Plan['Actual Rows'],20);
    const samples = [];
    for (let i=0;i<9;i++){
      const start = performance.now();
      await worker('list_due_operations',{p_kind:'listing',p_limit:20});
      samples.push(performance.now()-start);
    }
    samples.sort((a,b)=>a-b);
    console.log('PLAN DB-09 listing_due rows=20 execution_ms='+plan['Execution Time']+' rpc_n=9 median_ms='+samples[4].toFixed(1)+' max_ms='+samples[8].toFixed(1));
  });
  console.log('PASS DB-09 '+groups+' grouped worker/API/Edge/Storage assertions');
} finally {
  for (const asset of cleanup.values()) {
    await service.removeMedia({id:asset.resource_id,bucket:asset.bucket_id,ready:mediaState(asset)==='ready'});
  }
  for (const user of users) {
    sql("update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where id='"+user.id+"';");
    expected(await request('/auth/v1/admin/users/'+user.auth,{admin:true,method:'DELETE'}));
  }
}
