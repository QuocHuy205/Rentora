import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';

const settings = JSON.parse(readFileSync(0, 'utf8').replace(/^\uFEFF/, ''));
assert.match(settings.url, /^http:\/\/127\.0\.0\.1:(55431|55531|55631|55731|55831|55931|56031|56131|56231|56331|56431|56531|56631|56731|56831|56931)$/);
assert.match(settings.container, /^supabase_db_rentora-db0[23456789]-[abde]$/);
assert.ok(settings.publishableKey && settings.serverKey, 'Local keys missing');
let checks = 0;
const actors = [];
function sql(command, { fails = false, user = 'postgres', expectedCode } = {}) {
  const r = spawnSync('docker', ['exec', '-i', settings.container, 'psql', '-XAtq', '-v', 'ON_ERROR_STOP=1', '-v', 'VERBOSITY=sqlstate', '-U', user, '-d', 'postgres'],
    { input: command, encoding: 'utf8', timeout: 15000 });
  // Never reflect SQL, claims, tokens, or provider error detail into logs.
  assert.equal(r.status === 0, !fails, 'SQL assertion failed');
  if (expectedCode) assert.equal(r.stderr.match(/(?:ERROR|FATAL):\s+([A-Z0-9]{5})/)?.[1],expectedCode,'Unexpected SQLSTATE');
  return r.stdout.trim();
}
async function request(path, { token, admin = false, body, method = body ? 'POST' : 'GET', api = false } = {}) {
  const r = await fetch(settings.url + path, { method, signal: AbortSignal.timeout(15000),
    headers: { apikey: admin ? settings.serverKey : settings.publishableKey,
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(api ? { 'Accept-Profile': 'api', 'Content-Profile': 'api' } : {}) },
    body: body ? JSON.stringify(body) : undefined });
  const data = await r.json().catch(() => null);
  return { status: r.status, data };
}
async function test(name, run) { await run(); checks++; console.log('PASS ' + name); }
const rpc = (actor, name, body) => request('/rest/v1/rpc/' + name, { token: actor?.token, api: true, body });
const me = actor => request('/rest/v1/me', { token: actor?.token, api: true });
function expect(r, status, code) {
  assert.equal(r.status, status, 'Unexpected HTTP status');
  if (code) assert.equal(r.data?.message, code, 'Unexpected safe error code');
  return r.data;
}
function sameCommit(first,second) {
  const {replayed:one,...committed}=first;
  const {replayed:two,...retry}=second;
  assert.equal(typeof one,'boolean'); assert.equal(typeof two,'boolean');
  assert.ok(committed.resource_id && committed.status && committed.version && committed.committed_at);
  assert.deepEqual(committed,retry);
}
async function makeActor(verified = true) {
  const email = `db02-${randomUUID()}@example.test`;
  const password = randomUUID() + '!8Y';
  const created = await request('/auth/v1/admin/users', { admin: true, body: { email, password, email_confirm: verified,
    user_metadata: { role: 'moderator', mode: 'host', can_manage_finances: true } } });
  expect(created, 200);
  const a = { id: created.data.id, email, password };
  actors.push(a);
  if (verified) {
    const login = await request('/auth/v1/token?grant_type=password', { body: { email, password } });
    expect(login, 200);
    a.token = login.data.access_token;
    a.claims = JSON.parse(Buffer.from(a.token.split('.')[1], 'base64url'));
    a.account = expect(await me(a), 200)[0]?.account_id;
    assert.ok(a.account, 'Bootstrap/profile missing');
  }
  return a;
}
function asActor(a, query, fails = false, claims = a.claims) {
  // Claims come from actual GoTrue tokens; controlled stale/forged tests only
  // exercise SQL guards, never purport to be a gateway-verified forged JWT.
  const literal = JSON.stringify(claims).replaceAll("'", "''");
  return sql(`begin; set session authorization authenticator; set local role authenticated;
    select set_config('request.jwt.claims','${literal}',true) is not null; ${query}; rollback;`,
    { fails: !!fails, expectedCode: typeof fails==='string'?fails:undefined, user: 'supabase_admin' });
}
async function whileRestricting(a, run) {
  const child=spawn('docker',['exec','-i',settings.container,'psql','-XAtq','-v','ON_ERROR_STOP=1','-U','postgres','-d','postgres']);
  child.stderr.resume();
  const done=new Promise((resolve,reject)=>{child.on('error',reject);child.on('close',code=>code===0?resolve():reject(new Error('Lock fixture failed')));});
  const ready=new Promise((resolve,reject)=>{
    child.stdout.on('data',data=>{if(data.toString().includes('DB02_LOCKED'))resolve();});
    child.on('close',()=>reject(new Error('Lock fixture ended')));
    child.on('error',reject);
  });
  child.stdin.end(`begin; update private.accounts set status='restricted',restricted_at=statement_timestamp() where id='${a.account}';
    select 'DB02_LOCKED';select pg_sleep(1);commit;`);
  await ready;
  try { await run(); } finally { await done; }
}
try {
  const a = await makeActor(), b = await makeActor(), unverified = await makeActor(false);
  await test('verified bootstrap is unique; user metadata grants no role; unverified has no account', async () => {
    assert.notEqual(a.account, a.id); assert.notEqual(a.account, b.account);
    assert.equal(sql(`select count(*) from private.system_role_assignments where account_id in ('${a.account}','${b.account}')`), '0');
    assert.equal(sql(`select count(*) from private.accounts where auth_user_id='${unverified.id}'`), '0');
    expect(await request('/auth/v1/token?grant_type=password', { body: { email: unverified.email, password: unverified.password } }), 400);
    sql(`update auth.users set email_confirmed_at=email_confirmed_at where id='${a.id}'`);
    assert.equal(sql(`select count(*) from private.accounts where auth_user_id='${a.id}'`), '1');
    assert.equal(sql(`select count(*) from private.audit_events where target_account_id='${a.account}' and action='account_created'`), '1');
  });
  await test('anonymous denied; A and B each see only own allowlist, not Auth ID or system role', async () => {
    assert.ok([401,403].includes((await me(null)).status));
    const own = expect(await me(a), 200);
    assert.equal(own.length, 1); assert.equal(own[0].account_id, a.account);
    assert.equal('auth_user_id' in own[0], false);
    assert.equal(expect(await request(`/rest/v1/me?account_id=eq.${b.account}`, { token: a.token, api: true }), 200).length, 0);
    assert.equal(expect(await me(b), 200)[0].account_id, b.account);
    assert.match(asActor(a, `select count(*) from private.profiles where account_id='${b.account}'`), /\n0$/);
    asActor(a, `update private.accounts set auth_user_id='${b.id}' where id='${a.account}'`, '42501');
    asActor(a, `update private.accounts set status='active' where id='${b.account}'`, '42501');
    asActor(a, `insert into private.system_role_assignments(account_id,role) values('${a.account}','moderator')`, '42501');
    expect(await request('/auth/v1/user',{token:a.token,method:'PUT',body:{data:{mode:'host',role:'moderator',can_manage_finances:true}}}),200);
    assert.equal(expect(await me(a),200)[0].account_id,a.account);
    assert.equal(sql(`select count(*) from private.system_role_assignments where account_id='${a.account}'`),'0');
    const pieces=a.token.split('.');
    pieces[1]=Buffer.from(JSON.stringify({...a.claims,role:'service_role',sub:b.id})).toString('base64url');
    expect(await me({...a,token:pieces.join('.')}),401);
  });
  const key = randomUUID();
  const profile = { p_display_name: 'Người thử A', p_phone_e164: '+84912345678', p_expected_version: 1, p_idempotency_key: key };
  await test('profile RPC allowlist, expected version, idempotency and mismatch', async () => {
    expect(await rpc(a,'upsert_profile',{ ...profile, p_role: 'moderator' }), 404);
    const first = expect(await rpc(a,'upsert_profile',profile), 200);
    assert.equal(first.version, 2);
    assert.equal(first.replayed,false);
    const replay=expect(await rpc(a,'upsert_profile',profile),200);
    assert.equal(replay.replayed,true); sameCommit(first,replay);
    expect(await rpc(a,'upsert_profile',{ ...profile, p_display_name: 'Changed' }),409,'IDEMPOTENCY_MISMATCH');
    expect(await rpc(a,'upsert_profile',{ ...profile,p_idempotency_key:randomUUID() }),409,'VERSION_CONFLICT');
    expect(await rpc(a,'upsert_profile',{ ...profile,p_expected_version:2,p_phone_e164:'invalid',p_idempotency_key:randomUUID() }),422,'INVALID_INPUT');
    assert.equal(expect(await me(b),200)[0].profile_version,1);
  });
  await test('concurrent same-key replay commits one version and one audit', async () => {
    const p = { ...profile,p_expected_version:2,p_idempotency_key:randomUUID() };
    const results = await Promise.all([rpc(a,'upsert_profile',p),rpc(a,'upsert_profile',p)]);
    sameCommit(expect(results[0],200),expect(results[1],200));
    assert.equal(sql(`select count(*) from private.audit_events where correlation_id='${p.p_idempotency_key}'`),'1');
    const x = { ...profile,p_expected_version:3,p_idempotency_key:randomUUID() };
    const y = { ...x,p_idempotency_key:randomUUID() };
    const race = await Promise.all([rpc(a,'upsert_profile',x),rpc(a,'upsert_profile',y)]);
    assert.deepEqual(race.map(r=>r.status).sort(),[200,409]);
  });
  await test('transaction abort rolls back profile, operation key and audit; same key reusable', async () => {
    const k = randomUUID();
    asActor(a,`select api.upsert_profile('Rollback',null,4,'${k}'); select 1/0`,'22012');
    assert.equal(sql(`select count(*) from private.operation_keys where key='${k}'`),'0');
    assert.equal(sql(`select count(*) from private.audit_events where correlation_id='${k}'`),'0');
    assert.equal(expect(await me(a),200)[0].profile_version,4);
    expect(await rpc(a,'upsert_profile',{ ...profile,p_expected_version:4,p_idempotency_key:k }),200);
  });
  await test('authorization rechecked after account lock waits for concurrent restriction', async () => {
    const k=randomUUID();
    await whileRestricting(a,async()=>{
      expect(await rpc(a,'upsert_profile',{...profile,p_expected_version:5,p_idempotency_key:k}),403,'FORBIDDEN');
    });
    assert.equal(sql(`select count(*) from private.operation_keys where key='${k}'`),'0');
    assert.equal(sql(`select version from private.profiles where account_id='${a.account}'`),'5');
    sql(`update private.accounts set status='active' where id='${a.account}'`);
  });
  await test('same JWT loses write on restriction and verification removal; no replay bypass', async () => {
    sql(`update private.accounts set status='restricted',restricted_at=statement_timestamp() where id='${a.account}'`);
    expect(await rpc(a,'upsert_profile',profile),403,'FORBIDDEN');
    sql(`update private.accounts set status='active' where id='${a.account}'; update auth.users set email_confirmed_at=null where id='${a.id}'`);
    assert.equal(expect(await me(a),200).length,0);
    expect(await rpc(a,'upsert_profile',profile),403,'FORBIDDEN');
    sql(`update auth.users set email_confirmed_at=statement_timestamp() where id='${a.id}'`);
    assert.equal(expect(await me(a),200)[0].account_id,a.account);
    sql(`update auth.users set banned_until=statement_timestamp()+interval '1 day' where id='${a.id}'`);
    assert.equal(expect(await me(a),200).length,0);
    sql(`update auth.users set banned_until=null where id='${a.id}'`);
    const claims = {...a.claims, sub: unverified.id};
    assert.match(asActor(a,'select private.current_account_id() is null',false,claims),/\nt$/);
    const mismatchedSession = {...a.claims, session_id: b.claims.session_id};
    assert.match(asActor(a,'select private.current_account_id() is null',false,mismatchedSession),/\nt$/);
  });
  await test('identity cannot be reassigned or unlinked active; Auth deletion is restricted; audit immutable', async () => {
    sql(`update private.accounts set auth_user_id='${unverified.id}' where id='${a.account}'`,{fails:true,expectedCode:'23514'});
    sql(`update private.accounts set auth_user_id=null where id='${a.account}'`,{fails:true,expectedCode:'23514'});
    sql(`delete from auth.users where id='${a.id}'`,{fails:true,expectedCode:'23503'});
    sql(`update private.audit_events set action='profile_updated' where target_account_id='${a.account}'`,{fails:true,expectedCode:'23514'});
    sql(`delete from private.audit_events where target_account_id='${a.account}'`,{fails:true,expectedCode:'23514'});
    const mediaPresent = /^supabase_db_rentora-db0[456789]-/.test(settings.container);
    sql(`update private.profiles set avatar_asset_id=gen_random_uuid() where account_id='${a.account}'`,{fails:true,expectedCode:mediaPresent?'23503':'23514'});
  });
  await test('admin-fixture email confirmation bootstraps existing unverified identity once (not Email E2E)', async () => {
    expect(await request('/auth/v1/admin/users/'+unverified.id,{admin:true,method:'PUT',body:{email_confirm:true}}),200);
    const login=expect(await request('/auth/v1/token?grant_type=password',{body:{email:unverified.email,password:unverified.password}}),200);
    unverified.token=login.access_token;
    assert.ok(expect(await me(unverified),200)[0].account_id);
    assert.equal(sql(`select count(*) from private.accounts where auth_user_id='${unverified.id}'`),'1');
  });
  await test('deletion requires confirmation and genuine recent authentication, not refreshed iat', async () => {
    const k=randomUUID();
    expect(await rpc(b,'request_account_deletion',{p_confirm:false,p_expected_version:1,p_idempotency_key:k}),422,'INVALID_INPUT');
    const stale={...b.claims,iat:Math.floor(Date.now()/1000),amr:[{method:'password',timestamp:Math.floor(Date.now()/1000)-3600}]};
    asActor(b,`select api.request_account_deletion(true,1,'${k}')`,'PT403',stale);
    asActor(b,`select api.request_account_deletion(true,1,'${k}')`,'PT403',{...b.claims,amr:[{method:'recovery',timestamp:Math.floor(Date.now()/1000)}]});
    assert.equal(sql(`select count(*) from private.identity_outbox where account_id='${b.account}'`),'0');
    asActor(b,`select api.request_account_deletion(true,1,'${k}');select 1/0`,'22012');
    assert.equal(sql(`select count(*) from private.identity_outbox where account_id='${b.account}'`),'0');
    const p={p_confirm:true,p_expected_version:1,p_idempotency_key:k};
    const results=await Promise.all([rpc(b,'request_account_deletion',p),rpc(b,'request_account_deletion',p)]);
    sameCommit(expect(results[0],200),expect(results[1],200));
    assert.equal(expect(await me(b),200)[0].status,'pending_deletion');
    expect(await rpc(b,'upsert_profile',{...profile,p_idempotency_key:randomUUID()}),403,'FORBIDDEN');
    assert.equal(sql(`select count(*) from private.identity_outbox where account_id='${b.account}'`),'1');
    assert.equal(sql(`select count(*) from auth.users where id='${b.id}'`),'1');
  });
  await test('closed identity can unlink but never reopen/rebind; revoked session cannot read', async () => {
    sql(`update private.accounts set status='closed',closed_at=statement_timestamp() where id='${b.account}';
      update private.accounts set auth_user_id=null where id='${b.account}'`);
    assert.equal(expect(await me(b),200).length,0);
    sql(`update private.accounts set status='active',closed_at=null,auth_user_id='${b.id}' where id='${b.account}'`,{fails:true});
    sql(`delete from auth.sessions where user_id='${a.id}'`);
    assert.equal(expect(await me(a),200).length,0);
  });
  console.log(`PASS ${checks} DB-02 API/identity regression groups`);
} catch (error) {
  console.error('FAIL DB-02: '+(error instanceof assert.AssertionError ? error.message.split('\n')[0] : error.name));
  process.exitCode=1;
} finally {
  // Only synthetic users from this invocation; no delete of append-only business history.
  // Local test volumes are retained, accounts are closed/unlinked, tests leave no active credentials.
  for(const a of actors) {
    sql(`update private.accounts set status='closed',closed_at=statement_timestamp() where auth_user_id='${a.id}';
      update private.accounts set auth_user_id=null where auth_user_id='${a.id}'`);
    const removed=await request('/auth/v1/admin/users/'+a.id,{admin:true,method:'DELETE'});
    assert.equal(removed.status,200,'Synthetic Auth cleanup failed');
  }
  console.log('PASS synthetic Auth users removed; immutable local history retained');
}
