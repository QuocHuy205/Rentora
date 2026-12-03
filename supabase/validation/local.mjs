import { spawn, spawnSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { setTimeout as delay } from "node:timers/promises";

const input = [];
for await (const chunk of process.stdin) input.push(chunk);
const config = JSON.parse(Buffer.concat(input).toString("utf8"));
if (config.url !== "http://127.0.0.1:54321" ||
    config.dbContainer !== "supabase_db_rentora-foundation-validation" ||
    !/^sb_publishable_[A-Za-z0-9_-]+$/.test(config.publishableKey)) {
  console.error("FAIL: unexpected destination or local key type.");
  process.exit(1);
}

let failures = 0;
const id = (value) => {
  if (!/^[0-9a-f-]{36}$/i.test(value)) throw new Error("Expected a synthetic UUID.");
  return value;
};
function check(condition, explanation) {
  if (!condition) throw new SafeFailure(explanation);
}
class SafeFailure extends Error {}

async function test(label, run) {
  try {
    const result = await run();
    console.log(`PASS: ${label}`);
    return result;
  } catch (error) {
    failures++;
    const kind = error instanceof SafeFailure ? error.message : error.name;
    console.log(`FAIL: ${label} (${kind})`);
    return undefined;
  }
}

async function api(path, { jwt, method = "GET", body, profile, raw, redirect = "manual" } = {}) {
  const headers = { apikey: config.publishableKey };
  if (jwt) headers.Authorization = `Bearer ${jwt}`;
  if (profile) headers[method === "GET" ? "Accept-Profile" : "Content-Profile"] = profile;
  if (body !== undefined) headers["Content-Type"] = raw ? "text/plain" : "application/json";
  const response = await fetch(config.url + path, {
    method,
    body: body === undefined ? undefined : raw ? body : JSON.stringify(body),
    headers,
    redirect,
    signal: AbortSignal.timeout(8_000),
  });
  const text = await response.text();
  const data = response.headers.get("content-type")?.includes("application/json") && text
    ? JSON.parse(text)
    : text;
  return { status: response.status, data, location: response.headers.get("location") };
}

function isStatus(result, ...allowed) {
  check(allowed.includes(result.status), `Expected HTTP ${allowed.join("/")} and got ${result.status}.`);
}

async function mailbox(email, subject) {
  const base = "http://127.0.0.1:54324/api/v1";
  for (let attempt = 0; attempt < 15; attempt++) {
    const response = await fetch(`${base}/search?query=${encodeURIComponent(`to:${email}`)}`, {
      signal: AbortSignal.timeout(5_000),
    });
    const search = await response.json();
    const entry = search.messages?.find((message) => subject.test(message.Subject));
    if (entry) {
      const result = await fetch(`${base}/message/${encodeURIComponent(entry.ID)}`, {
        signal: AbortSignal.timeout(5_000),
      });
      const message = await result.json();
      const link = message.HTML?.match(/href="(http:\/\/(?:localhost|127\.0\.0\.1):54321\/auth\/v1\/verify\?[^"]+)"/)?.[1];
      check(link, "Mailpit did not contain a local verification link.");
      return new URL(link.replaceAll("&amp;", "&")).pathname + new URL(link.replaceAll("&amp;", "&")).search;
    }
    await delay(350);
  }
  throw new SafeFailure("Mailpit did not receive the expected message.");
}

async function verification(path) {
  const result = await api(path);
  isStatus(result, 302, 303);
  check(result.location && !/error[_=]/.test(result.location), "Auth did not accept the synthetic link.");
  return result.location;
}

async function login(email, password) {
  const result = await api("/auth/v1/token?grant_type=password", { method: "POST", body: { email, password } });
  isStatus(result, 200);
  check(result.data.access_token && result.data.refresh_token, "Auth did not issue a session.");
  return result.data;
}

async function account(kind, verifyGate = false) {
  const email = `foundation-${kind}-${randomUUID().slice(0, 8)}@example.test`;
  const password = `${randomUUID()}Aa!9`;
  const signup = await api("/auth/v1/signup", { method: "POST", body: { email, password } });
  isStatus(signup, 200);
  check(!signup.data.access_token, "Email gate did not require verification.");
  if (verifyGate) {
    const blocked = await api("/auth/v1/token?grant_type=password", { method: "POST", body: { email, password } });
    isStatus(blocked, 400);
    check(blocked.data.error_code === "email_not_confirmed", "Unverified login returned an unexpected code.");
  }
  await verification(await mailbox(email, /confirm|signup/i));
  const session = await login(email, password);
  return { email, password, id: id(session.user.id), session, jwt: session.access_token };
}

const psqlArgs = ["exec", "-i", config.dbContainer, "psql", "-X", "-q", "-v", "ON_ERROR_STOP=1",
  "-U", "postgres", "-d", "postgres", "-At"];
function sql(code) {
  const result = spawnSync("docker", psqlArgs, {
    input: "\\set VERBOSITY verbose\n" + code,
    encoding: "utf8",
    timeout: 12_000,
    windowsHide: true,
  });
  return { code: result.status, out: result.stdout?.trim() ?? "", err: result.stderr ?? "" };
}
function rows(code) {
  const result = sql(code);
  const pgCode = result.err.match(/ERROR:\s+([A-Z0-9]{5}):/)?.[1];
  check(result.code === 0, pgCode ? `psql failed with SQLSTATE ${pgCode}.` : "psql command failed.");
  return result.out;
}
function rejectSql(code, expected) {
  const result = sql(code);
  check(result.code !== 0 && result.err.includes(`ERROR:  ${expected}:`), `Expected SQLSTATE ${expected}.`);
}

function launchSql(code) {
  const child = spawn("docker", psqlArgs, { windowsHide: true });
  let text = "";
  let err = "";
  let readyResolve;
  let settled = false;
  const timer = setTimeout(() => child.kill(), 12_000);
  const ready = new Promise((resolve) => { readyResolve = resolve; });
  const finishReady = (value) => {
    if (!settled) {
      settled = true;
      readyResolve(value);
    }
  };
  child.stdout.on("data", (buffer) => {
    text += buffer.toString();
    if (text.includes("FOUNDATION_LOCK_HELD")) finishReady(true);
  });
  child.stderr.on("data", (buffer) => { err += buffer.toString(); });
  child.stdin.on("error", () => {});
  const result = new Promise((resolve) => {
    child.on("error", () => {
      clearTimeout(timer);
      finishReady(false);
      resolve({ code: -1, err });
    });
    child.on("close", (exitCode) => {
      clearTimeout(timer);
      finishReady(false);
      resolve({ code: exitCode, err });
    });
  });
  child.stdin.end("\\set VERBOSITY verbose\n" + code);
  return { ready, result };
}

async function race(table, columns, firstValues, secondValues, adjacentValues) {
  const before = launchSql(`begin;
    insert into private.${table} (${columns}) values (${firstValues});
    select 'FOUNDATION_LOCK_HELD';
    select pg_sleep(2.5);
    commit;`);
  check(await before.ready, "First transaction did not signal its uncommitted insertion.");
  const after = launchSql(`begin;
    insert into private.${table} (${columns}) values (${secondValues});
    commit;`);
  const [first, second] = await Promise.all([before.result, after.result]);
  check(first.code === 0, "First transaction failed.");
  check(second.code !== 0 && second.err.includes("ERROR:  23P01:"), "Concurrent overlap was not rejected with 23P01.");
  rows(`insert into private.${table} (${columns}) values (${adjacentValues});`);
}

function inbox(socket) {
  const messages = [];
  const callbacks = new Set();
  socket.addEventListener("message", (event) => {
    const frame = JSON.parse(event.data);
    messages.push(frame);
    for (const callback of callbacks) callback();
  });
  return (match, timeout = 7_000) => new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      callbacks.delete(receive);
      reject(new SafeFailure("Realtime did not send the expected protocol frame."));
    }, timeout);
    function receive() {
      const frame = messages.find(match);
      if (!frame) return;
      clearTimeout(timer);
      callbacks.delete(receive);
      resolve(frame);
    }
    callbacks.add(receive);
    receive();
  });
}

async function channel() {
  const url = new URL(config.url.replace(/^http:/, "ws:") + "/realtime/v1/websocket");
  url.searchParams.set("apikey", config.publishableKey);
  url.searchParams.set("vsn", "1.0.0");
  const socket = new WebSocket(url);
  const wait = inbox(socket);
  try {
    await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new SafeFailure("Realtime socket did not open.")), 6_000);
      socket.addEventListener("open", () => { clearTimeout(timer); resolve(); }, { once: true });
      socket.addEventListener("error", () => {
        clearTimeout(timer);
        reject(new SafeFailure("Realtime websocket transport failed."));
      }, { once: true });
    });
    return { socket, wait };
  } catch (error) {
    socket.close();
    throw error;
  }
}

function join({ socket, wait }, topic, jwt) {
  socket.send(JSON.stringify({
    topic, event: "phx_join", payload: {
      config: { broadcast: { ack: false, self: false }, presence: { enabled: false },
        postgres_changes: [], private: true },
      access_token: jwt,
    }, ref: "join",
  }));
  return wait((frame) => frame.event === "phx_reply" && frame.ref === "join");
}

await test("PostgreSQL and isolated migration history", async () => {
  check(/^17\./.test(rows("show server_version;")), "Expected PostgreSQL major 17.");
  check(rows("select count(*) from supabase_migrations.schema_migrations where version='20261203000100';") === "1",
    "Expected one recorded fixture migration.");
  const grant = rows(`select has_function_privilege(
    'anon', 'api.validation_record_payment(uuid,uuid,bigint,boolean)', 'EXECUTE')
    || ':' || (select rolbypassrls from pg_roles where rolname='rentora_validation_command')
    || ':' || pg_has_role('authenticated','rentora_validation_command','MEMBER');`);
  check(grant === "false:false:false", "Unexpected anonymous EXECUTE or command role exemption.");
});

await test("Concurrent room allocations reject overlap and accept a neighboring date", async () => {
  const room = randomUUID();
  await race("validation_room_allocations", "room_id, starts_on, ends_on, state",
    `'${room}', '2030-01-01', '2030-01-03', 'held'`,
    `'${room}', '2030-01-02', '2030-01-04', 'confirmed'`,
    `'${room}', '2030-01-03', '2030-01-05', 'confirmed'`);
});

await test("Concurrent confirmed viewing slots reject overlap and accept neighboring time", async () => {
  const room = randomUUID();
  await race("validation_viewing_slots", "room_id, starts_at, ends_at, confirmed",
    `'${room}', '2030-01-01 01:00Z', '2030-01-01 02:00Z', true`,
    `'${room}', '2030-01-01 01:30Z', '2030-01-01 02:30Z', true`,
    `'${room}', '2030-01-01 02:00Z', '2030-01-01 03:00Z', true`);
});

const a = await test("Email confirmation blocks unverified login, then permits verified login", () => account("a", true));
const b = await test("Synthetic second owner signs in with an independent verified account", () => account("b"));
const tenant = await test("Synthetic tenant signs in with an independent verified account", () => account("tenant"));

if (a && b && tenant) {
  const houseA = randomUUID(), houseB = randomUUID(), invoiceA = randomUUID();
  const listed = randomUUID(), aDraft = randomUUID(), bDraft = randomUUID();
  const seeded = await test("Synthetic business inputs seeded in the disposable project", async () => {
    rows(`begin;
      insert into private.validation_members values ('${houseA}','${a.id}',true),('${houseB}','${b.id}',true);
      insert into private.validation_listings values
        ('${listed}', '${houseA}', 'Published synthetic', 'Private A', true),
        ('${aDraft}', '${houseA}', 'Draft synthetic A', 'Private A', false),
        ('${bDraft}', '${houseB}', 'Draft synthetic B', 'Private B', false);
      insert into private.validation_invoices values ('${invoiceA}','${houseA}','${tenant.id}',1000);
      commit;`);
    return true;
  });

  if (seeded) {
    await test("Data API projection enforces explicit grants and published-only guest access", async () => {
      const base = "/rest/v1/validation_listings?select=id,title";
      const guest = await api(base, { profile: "api" });
      isStatus(guest, 200);
      check(guest.data.length === 1 && guest.data[0].id === listed, "Guest did not see only published rows.");
      const address = await api("/rest/v1/validation_listings?select=exact_address", { profile: "api" });
      isStatus(address, 400);
      const baseTable = await api("/rest/v1/validation_listings?select=*", { profile: "private", jwt: a.jwt });
      isStatus(baseTable, 406);
      const write = await api("/rest/v1/validation_listings", {
        profile: "api", jwt: a.jwt, method: "POST", body: { id: randomUUID(), title: "blocked" },
      });
      isStatus(write, 403);
    });

    await test("RLS separates two owners and checks current membership on same JWT", async () => {
      const path = "/rest/v1/validation_listings?select=id";
      const ownA = await api(path, { profile: "api", jwt: a.jwt });
      const ownB = await api(path, { profile: "api", jwt: b.jwt });
      isStatus(ownA, 200);
      isStatus(ownB, 200);
      check(ownA.data.length === 2 && ownA.data.some((entry) => entry.id === aDraft), "Owner A scope did not match.");
      check(ownB.data.length === 2 && ownB.data.some((entry) => entry.id === bDraft), "Owner B scope did not match.");
      rows(`delete from private.validation_members where house_id='${houseB}' and account_id='${b.id}';`);
      const revoked = await api(path, { profile: "api", jwt: b.jwt });
      isStatus(revoked, 200);
      check(revoked.data.length === 1 && revoked.data[0].id === listed, "Revoked membership still exposed a draft.");
    });

    await test("Payment RPC rejects tenant and guest, rolls back abort, deduplicates replay and locks immutable entries", async () => {
      const path = "/rest/v1/rpc/validation_record_payment";
      const execute = (jwt, body) => api(path, { jwt, profile: "api", method: "POST", body });
      const command = { p_invoice_id: invoiceA, p_operation_key: randomUUID(), p_amount_vnd: 300 };
      isStatus(await execute(undefined, command), 401, 403);
      isStatus(await execute(tenant.jwt, command), 403);
      isStatus(await execute(b.jwt, command), 403);

      const aborted = await execute(a.jwt, { ...command, p_abort: true });
      isStatus(aborted, 409);
      check(aborted.data.message === "SYNTHETIC_ABORT", "Unexpected abort code.");
      check(rows(`select (select balance_vnd from private.validation_invoices where id='${invoiceA}') || ':'
          || (select count(*) from private.validation_payments where invoice_id='${invoiceA}');`) === "1000:0",
      "Abort changed the invoice or persisted a payment.");

      const posted = await execute(a.jwt, command);
      const repeat = await execute(a.jwt, command);
      isStatus(posted, 200);
      isStatus(repeat, 200);
      check(id(posted.data) === repeat.data, "An idempotent replay returned a different row.");
      const mismatched = await execute(a.jwt, { ...command, p_amount_vnd: 301 });
      isStatus(mismatched, 409);
      check(mismatched.data.message === "IDEMPOTENCY_MISMATCH", "Idempotency mismatch lost its domain code.");
      check(rows(`select (select balance_vnd from private.validation_invoices where id='${invoiceA}') || ':'
          || (select count(*) from private.validation_payments where invoice_id='${invoiceA}');`) === "700:1",
      "Idempotent replay posted more than once.");
      rejectSql(`update private.validation_payments set amount_vnd=100 where id='${posted.data}';`, "23514");
      rejectSql(`delete from private.validation_payments where id='${posted.data}';`, "23514");
    });
  }

  await test("Storage private upload/download succeeds only on owner path", async () => {
    const path = `/storage/v1/object/foundation-validation/${a.id}/${randomUUID()}.txt`;
    const sample = "Rentora disposable synthetic storage fixture.";
    const blockedWrite = await api(path, { method: "POST", jwt: b.jwt, body: sample, raw: true });
    isStatus(blockedWrite, 400, 403, 404);
    const upload = await api(path, { method: "POST", jwt: a.jwt, body: sample, raw: true });
    isStatus(upload, 200, 201);
    const read = await api(path, { jwt: a.jwt });
    isStatus(read, 200);
    check(read.data === sample, "Downloaded test object did not match upload.");
    isStatus(await api(path, { jwt: b.jwt }), 400, 403, 404);
    isStatus(await api(path), 400, 401, 403, 404);
  });

  await test("Realtime private subscribe, receive, cross-account deny and unsubscribe", async () => {
    const topic = `foundation:${a.id}`;
    const wireTopic = `realtime:${topic}`;
    const first = await channel();
    let second;
    try {
      const joined = await join(first, wireTopic, a.jwt);
      check(joined.payload.status === "ok", "Owner could not join its channel.");
      second = await channel();
      const denied = await join(second, wireTopic, b.jwt);
      check(denied.payload.status === "error", "Cross-account private join was not denied.");
      const eventId = randomUUID();
      rows(`select realtime.send('{"eventId":"${eventId}"}'::jsonb,'foundation-event','${topic}',true);`);
      await first.wait((frame) => frame.event === "broadcast" && frame.payload?.payload?.eventId === eventId);
      first.socket.send(JSON.stringify({ topic: wireTopic, event: "phx_leave", payload: {}, ref: "leave" }));
      const reply = await first.wait((frame) => frame.event === "phx_reply" && frame.ref === "leave");
      check(reply.payload.status === "ok", "Private channel leave was not acknowledged.");
    } finally {
      first.socket.close();
      second?.socket.close();
    }
  });

  await test("Local Edge Function rejects unauthenticated invocation and verifies an actual user JWT", async () => {
    isStatus(await api("/functions/v1/foundation-health"), 401, 403);
    const result = await api("/functions/v1/foundation-health", { jwt: a.jwt });
    isStatus(result, 200);
    check(result.data?.service === "foundation-health" && result.data?.data === "synthetic",
      "Edge Function returned the wrong diagnostic payload.");
  });

  await test("Email recovery, password change, access refresh, rotation and logout revocation", async () => {
    const failed = await api("/auth/v1/token?grant_type=password", {
      method: "POST", body: { email: tenant.email, password: "IntentionallyWrong!7" },
    });
    isStatus(failed, 400);
    isStatus(await api("/auth/v1/recover", { method: "POST", body: { email: tenant.email } }), 200);
    const link = await mailbox(tenant.email, /reset|recover/i);
    const redirect = await verification(link);
    const params = new URLSearchParams(new URL(redirect).hash.slice(1));
    const recoveryToken = params.get("access_token");
    check(recoveryToken && params.get("type") === "recovery", "Auth did not issue a recovery session.");
    const password = `${randomUUID()}Ab!0`;
    isStatus(await api("/auth/v1/user", { method: "PUT", jwt: recoveryToken, body: { password } }), 200);
    const session = await login(tenant.email, password);
    const refreshed = await api("/auth/v1/token?grant_type=refresh_token", {
      method: "POST", body: { refresh_token: session.refresh_token },
    });
    isStatus(refreshed, 200);
    check(refreshed.data.access_token && refreshed.data.refresh_token !== session.refresh_token,
      "Refresh token did not rotate.");
    isStatus(await api("/auth/v1/user", { jwt: refreshed.data.access_token }), 200);
    isStatus(await api("/auth/v1/logout?scope=global", { method: "POST", jwt: refreshed.data.access_token }), 204);
    isStatus(await api("/auth/v1/token?grant_type=refresh_token", {
      method: "POST", body: { refresh_token: refreshed.data.refresh_token },
    }), 400, 401);
  });
} else {
  console.log("BLOCKED: authenticated Data API, RLS, payment, Storage, Realtime, Edge and recovery tests lacked verified local identities.");
}

process.exitCode = failures ? 1 : 0;
