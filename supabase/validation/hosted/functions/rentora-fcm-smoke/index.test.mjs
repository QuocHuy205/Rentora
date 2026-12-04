import { generateKeyPairSync } from "node:crypto";
import assert from "node:assert/strict";
import test from "node:test";
import { createHandler } from "./index.ts";

const { privateKey } = generateKeyPairSync("rsa", {
  modulusLength: 2048,
  privateKeyEncoding: { type: "pkcs8", format: "pem" },
  publicKeyEncoding: { type: "spki", format: "pem" },
});
const settings = {
  invokerSecret: "a".repeat(64),
  project: "rentora-fixture",
  deviceToken: "synthetic-avd-token",
  serviceAccount: {
    client_email: "sample@rentora-fixture.iam.gserviceaccount.com",
    private_key: privateKey,
    private_key_id: "synthetic-key",
  },
};

function invoke(mode, authorization, method = "POST") {
  const headers = authorization ? { authorization: "Bearer " + authorization } : {};
  return new Request("https://fixture.example/?mode=" + mode, { method, headers });
}

test("allow only POST from the fixture invoker", async () => {
  const handle = createHandler(settings, () => assert.fail("Unexpected outbound request"));
  assert.equal((await handle(invoke("deliver", settings.invokerSecret, "GET"))).status, 405);
  assert.equal((await handle(invoke("deliver"))).status, 401);
  assert.equal((await handle(invoke("deliver", "b".repeat(64)))).status, 401);
  assert.equal((await handle(invoke("other", settings.invokerSecret))).status, 400);
});

test("send to the fixed AVD token and sanitize provider rejection", async () => {
  const handle = createHandler(settings, async (url, request) => {
    if (url === "https://oauth2.googleapis.com/token") {
      const jwt = request.body.get("assertion").split(".");
      const claims = JSON.parse(Buffer.from(jwt[1], "base64url"));
      assert.equal(claims.scope, "https://www.googleapis.com/auth/firebase.messaging");
      assert.equal(claims.exp - claims.iat, 300);
      return Response.json({ access_token: "test-response-value" });
    }
    assert.equal(url, "https://fcm.googleapis.com/v1/projects/rentora-fixture/messages:send");
    const payload = JSON.parse(request.body);
    if (payload.validate_only) {
      assert.equal(payload.message.token, "invalid-rentora-fixture");
      return Response.json({ error: { status: "INVALID_ARGUMENT", message: "private upstream response" } }, { status: 400 });
    }
    assert.equal(payload.message.token, settings.deviceToken);
    return Response.json({ name: "synthetic-message" });
  });
  const delivery = await handle(invoke("deliver", settings.invokerSecret));
  assert.equal(delivery.status, 200);
  assert.deepEqual(await delivery.json(), { result: "FCM_ACCEPTED" });
  const denied = await handle(invoke("provider-denial", settings.invokerSecret));
  assert.equal(denied.status, 502);
  assert.deepEqual(await denied.json(), { result: "FCM_REJECTED", status: 400, reason: "INVALID_ARGUMENT" });
});
