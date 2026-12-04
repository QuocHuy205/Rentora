import { randomUUID } from "node:crypto";
import { readFileSync } from "node:fs";

const config = JSON.parse(readFileSync(0, "utf8").replace(/^\uFEFF/, ""));
const local = config.url === "http://127.0.0.1:54321";
const hosted = /^https:\/\/[a-z0-9]{20}\.supabase\.co$/.test(config.url);
if ((!local && !hosted) || (hosted && config.url !== `https://${config.projectRef}.supabase.co`) ||
    !/^sb_publishable_[\w-]+$/.test(config.publishableKey) ||
    !/^sb_secret_[\w-]+$/.test(config.serverKey)) {
  throw new Error("Unexpected test project or key class");
}

const bucket = "rentora-hosted-smoke";
const wallet = randomUUID();
const actors = [];
let uploaded;
let failures = 0;
class CheckFailure extends Error {}
function check(condition, message) {
  if (!condition) throw new CheckFailure(message);
}
async function test(name, run) {
  try {
    const value = await run();
    console.log("PASS " + name);
    return value;
  } catch (error) {
    failures++;
    console.log("FAIL " + name + " (" + (error instanceof CheckFailure ? error.message : error.name) + ")");
    return undefined;
  }
}
async function request(path, { session, admin = false, method = "GET", body, raw = false } = {}) {
  const headers = { apikey: admin ? config.serverKey : config.publishableKey };
  if (session) headers.Authorization = "Bearer " + session;
  if (body !== undefined) headers["Content-Type"] = raw ? "text/plain" : "application/json";
  const response = await fetch(config.url + path, {
    headers, method, body: body === undefined ? undefined : raw ? body : JSON.stringify(body),
    redirect: "error", signal: AbortSignal.timeout(10_000),
  });
  const result = await response.text();
  const data = result && response.headers.get("content-type")?.includes("application/json")
    ? JSON.parse(result) : result;
  return { data, status: response.status };
}
function status(result, ...expected) {
  check(expected.includes(result.status), "HTTP " + result.status + "; expected " + expected.join("/"));
}
async function createActor() {
  const email = `rentora-cloud-${randomUUID()}@example.test`;
  const password = randomUUID() + "Z9!";
  const made = await request("/auth/v1/admin/users", {
    admin: true, method: "POST", body: { email, password, email_confirm: true },
  });
  status(made, 200, 201);
  check(/^[a-f0-9-]{36}$/.test(made.data?.id), "Synthetic user ID missing");
  const actor = { id: made.data.id };
  actors.push(actor);
  const login = await request("/auth/v1/token?grant_type=password", {
    method: "POST", body: { email, password },
  });
  status(login, 200);
  check(login.data?.user?.id === actor.id && login.data.access_token, "Synthetic Auth identity mismatch");
  actor.session = login.data.access_token;
  return actor;
}
function rpc(name, actor, body) {
  return request("/rest/v1/rpc/rentora_dev_smoke_" + name, {
    method: "POST", session: actor?.session, body,
  });
}
function balance(actor) {
  return request("/rest/v1/rentora_dev_smoke_balance?id=eq." + wallet, { session: actor?.session });
}
function realtime() {
  const url = new URL(config.url.replace(/^http/, "ws") + "/realtime/v1/websocket");
  url.search = new URLSearchParams({ vsn: "1.0.0", apikey: config.publishableKey });
  const socket = new WebSocket(url);
  const buffered = [];
  socket.addEventListener("message", ({ data }) => buffered.push(JSON.parse(data)));
  const ready = new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(new CheckFailure("Realtime WSS timed out")), 8_000);
    socket.addEventListener("open", () => { clearTimeout(timeout); resolve(); }, { once: true });
    socket.addEventListener("error", () => {
      clearTimeout(timeout);
      reject(new CheckFailure("Realtime WSS closed before opening"));
    }, { once: true });
  });
  return {
    ready,
    send: (message) => socket.send(JSON.stringify(message)),
    async take(predicate) {
      for (let attempt = 0; attempt < 80; attempt++) {
        const found = buffered.findIndex(predicate);
        if (found >= 0) return buffered.splice(found, 1)[0];
        await new Promise((resolve) => setTimeout(resolve, 100));
      }
      throw new CheckFailure("Realtime response timed out");
    },
    close: () => socket.close(),
  };
}

try {
  const a = await test("synthetic test account A and hosted password sign-in", createActor);
  const b = await test("synthetic test account B and hosted password sign-in", createActor);
  if (!a || !b) throw new CheckFailure("Both synthetic accounts are required");
  await test("Data API explicit grants and cross-account RLS", async () => {
    status(await rpc("open", a, { p_id: wallet }), 200, 204);
    status(await balance(undefined), 401, 403);
    const owner = await balance(a);
    status(owner, 200);
    check(owner.data.length === 1 && owner.data[0].balance === 0, "Owner balance not visible");
    const outsider = await balance(b);
    status(outsider, 200);
    check(outsider.data.length === 0, "Another account can read the row");
  });
  await test("RPC permissions, idempotency and transaction rollback", async () => {
    const body = { p_id: wallet, p_operation: randomUUID(), p_amount: 50 };
    status(await rpc("credit", undefined, body), 401, 403);
    status(await rpc("credit", b, body), 403);
    const first = await rpc("credit", a, body);
    status(first, 200);
    check(first.data === 50, "Unexpected credit result");
    const replay = await rpc("credit", a, body);
    status(replay, 200);
    check(replay.data === first.data, "Idempotency replay did not return original result");
    status(await rpc("credit", a, { ...body, p_amount: 51 }), 409);
    const aborted = { ...body, p_operation: randomUUID(), p_amount: 7 };
    status(await rpc("credit", a, { ...aborted, p_abort: true }), 409);
    const after = await balance(a);
    check(after.data[0]?.balance === 50, "Aborted transaction changed the balance");
    const retry = await rpc("credit", a, aborted);
    check(retry.status === 200 && retry.data === 57, "Rolled-back operation key did not remain reusable");
  });
  await test("private Storage upload, download and cross-account denial", async () => {
    const object = a.id + "/" + randomUUID() + ".txt";
    const path = `/storage/v1/object/${bucket}/${object}`;
    status(await request(path, { session: b.session, method: "POST", body: "denied", raw: true }), 400, 403);
    const expected = "Disposable Rentora cloud validation fixture";
    status(await request(path, { session: a.session, method: "POST", body: expected, raw: true }), 200, 201);
    uploaded = object;
    status(await request(path, { session: b.session }), 400, 401, 403, 404);
    status(await request(path), 400, 401, 403, 404);
    const downloaded = await request(path, { session: a.session });
    status(downloaded, 200);
    check(downloaded.data === expected, "Downloaded object differs");
  });
  await test("Realtime Private Channel owner broadcast and cross-account denial", async () => {
    const first = realtime();
    const second = realtime();
    const topic = "realtime:rentora-hosted-smoke:" + a.id;
    try {
      await Promise.all([first.ready, second.ready]);
      const join = (client, actor, ref) => client.send({
        topic, ref, event: "phx_join", payload: {
          config: { private: true, broadcast: { self: true, ack: true }, presence: {}, postgres_changes: [] },
          access_token: actor.session,
        },
      });
      join(first, a, "1");
      join(second, b, "2");
      check((await first.take((frame) => frame.ref === "1")).payload.status === "ok", "Owner denied");
      check((await second.take((frame) => frame.ref === "2")).payload.status === "error", "Other user entered the channel");
      const nonce = randomUUID();
      first.send({ topic, event: "broadcast", ref: "3", payload: { type: "broadcast", event: "smoke", payload: { nonce } } });
      check((await first.take((frame) => frame.event === "broadcast")).payload.payload.nonce === nonce,
        "Private broadcast did not arrive");
      first.send({ topic, event: "phx_leave", ref: "4", payload: {} });
      check((await first.take((frame) => frame.ref === "4")).payload.status === "ok", "Owner could not leave");
    } finally {
      first.close();
      second.close();
    }
  });
  if (config.healthFunction) {
    await test("Edge Function validates a real signed-in user", async () => {
      check(["foundation-health", "rentora-hosted-health"].includes(config.healthFunction), "Unexpected Edge fixture name");
      const path = "/functions/v1/" + config.healthFunction;
      status(await request(path), 401, 403);
      const response = await request(path, { session: a.session });
      status(response, 200);
      check(response.data?.data === "synthetic", "Unexpected Edge fixture response");
    });
  } else {
    console.log("BLOCKED Edge Function has not been deployed for this fixture");
  }
} catch (error) {
  failures++;
  console.log("FAIL fixture setup (" + (error instanceof CheckFailure ? error.message : error.name) + ")");
} finally {
  if (uploaded) {
    await test("cleanup of the exact synthetic Storage object", async () => {
      const deleted = await request("/storage/v1/object/" + bucket, {
        admin: true, method: "DELETE", body: { prefixes: [uploaded] },
      });
      status(deleted, 200);
    });
  }
  await test("cleanup of the temporary private bucket", async () => {
    status(await request("/storage/v1/bucket/" + bucket, { admin: true, method: "DELETE" }), 200, 204);
  });
  for (const actor of actors) {
    await test("cleanup of a generated test account", async () => {
      status(await request("/auth/v1/admin/users/" + actor.id, { admin: true, method: "DELETE" }), 200, 204);
    });
  }
}
process.exitCode = failures ? 1 : 0;
