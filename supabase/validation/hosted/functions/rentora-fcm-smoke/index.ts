const scope = "https://www.googleapis.com/auth/firebase.messaging";
const tokenEndpoint = "https://oauth2.googleapis.com/token";
const encoder = new TextEncoder();

type FcmSettings = {
  invokerSecret: string;
  project: string;
  deviceToken: string;
  serviceAccount: { client_email: string; private_key: string; private_key_id: string };
};

function base64Url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

async function matchesSecret(provided: string, expected: string): Promise<boolean> {
  const key = await crypto.subtle.importKey(
    "raw", encoder.encode(expected), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"],
  );
  const message = encoder.encode("rentora-hosted-fcm-smoke");
  const expectedSignature = await crypto.subtle.sign("HMAC", key, message);
  const suppliedKey = await crypto.subtle.importKey(
    "raw", encoder.encode(provided), { name: "HMAC", hash: "SHA-256" }, false, ["verify"],
  );
  return crypto.subtle.verify("HMAC", suppliedKey, expectedSignature, message);
}

async function accessToken(settings: FcmSettings, send: typeof fetch): Promise<string> {
  const account = settings.serviceAccount;
  const keyBase64 = account.private_key.replace(/-----[^-]+-----|\s+/g, "");
  const bytes = Uint8Array.from(atob(keyBase64), (value) => value.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8", bytes, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"],
  );
  const issued = Math.floor(Date.now() / 1000);
  const header = { alg: "RS256", typ: "JWT", kid: account.private_key_id };
  const claims = { iss: account.client_email, scope, aud: tokenEndpoint, iat: issued, exp: issued + 300 };
  const encoded = [header, claims].map((part) => base64Url(encoder.encode(JSON.stringify(part)))).join(".");
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, encoder.encode(encoded));
  const body = new URLSearchParams({
    grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
    assertion: encoded + "." + base64Url(new Uint8Array(signature)),
  });
  const response = await send(tokenEndpoint, { method: "POST", body, signal: AbortSignal.timeout(8_000) });
  if (!response.ok) throw new Error("OAuth token exchange did not succeed");
  const token = (await response.json()).access_token;
  if (typeof token !== "string" || !token) throw new Error("OAuth token was missing");
  return token;
}

export function createHandler(settings: FcmSettings, send = fetch) {
  return async (request: Request): Promise<Response> => {
    if (request.method !== "POST") return new Response(null, { status: 405 });
    const authorization = request.headers.get("authorization")?.match(/^Bearer ([a-f0-9]{64})$/)?.[1];
    if (!authorization || !await matchesSecret(authorization, settings.invokerSecret)) {
      return new Response(null, { status: 401 });
    }

    // Two authorized actions use fixed values. Callers cannot supply a device token or payload.
    const mode = new URL(request.url).searchParams.get("mode");
    if (mode !== "deliver" && mode !== "provider-denial") return new Response(null, { status: 400 });
    try {
      const token = await accessToken(settings, send);
      const response = await send(`https://fcm.googleapis.com/v1/projects/${settings.project}/messages:send`, {
        method: "POST",
        headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
        body: JSON.stringify({
          validate_only: mode === "provider-denial",
          message: {
            token: mode === "deliver" ? settings.deviceToken : "invalid-rentora-fixture",
            notification: { title: "Rentora Edge FCM smoke", body: "Synthetic validation message" },
            data: { rentora_validation: "foreground" },
            android: { priority: "high", ttl: "30s", notification: { channel_id: "rentora_cloud_smoke" } },
          },
        }),
        signal: AbortSignal.timeout(8_000),
      });
      if (!response.ok) {
        const upstream = await response.json().catch(() => null);
        const details = Array.isArray(upstream?.error?.details) ? upstream.error.details : [];
        const reason = [
          ...details.map((detail: { reason?: string; errorCode?: string }) => detail.reason ?? detail.errorCode),
          upstream?.error?.status,
        ].find((value) => typeof value === "string" && /^[A-Z0-9_]{2,70}$/.test(value));
        return Response.json({ result: "FCM_REJECTED", status: response.status, reason }, { status: 502 });
      }
      return Response.json({ result: "FCM_ACCEPTED" });
    } catch {
      return Response.json({ result: "UPSTREAM_UNAVAILABLE" }, { status: 502 });
    }
  };
}

if (import.meta.main) {
  const invokerSecret = Deno.env.get("RENTORA_SMOKE_INVOKER") ?? "";
  const deviceToken = Deno.env.get("RENTORA_SMOKE_AVD_TOKEN") ?? "";
  const credentials = Deno.env.get("RENTORA_SMOKE_FCM_ACCOUNT") ?? "";
  const serviceAccount = credentials ? JSON.parse(atob(credentials)) : null;
  const project = serviceAccount?.project_id;
  if (!/^[a-f0-9]{64}$/.test(invokerSecret) || !deviceToken || !serviceAccount ||
      !/^[a-z0-9-]+$/.test(project ?? "") ||
      typeof serviceAccount.client_email !== "string" || !serviceAccount.client_email.endsWith(".iam.gserviceaccount.com") ||
      typeof serviceAccount.private_key !== "string" || typeof serviceAccount.private_key_id !== "string") {
    Deno.serve(() => new Response(null, { status: 503 }));
  } else {
    Deno.serve(createHandler({ invokerSecret, project, deviceToken, serviceAccount }));
  }
}
