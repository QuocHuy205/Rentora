const base = Deno.env.get("SUPABASE_URL");
const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");

export class MediaError extends Error {
  constructor(public status: number, public code: string) { super(code); }
}

export async function boundedBytes(body: ReadableStream<Uint8Array> | null, limit: number): Promise<Uint8Array> {
  if (!body) return new Uint8Array();
  const reader = body.getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  try {
    while (true) {
      const next = await reader.read();
      if (next.done) break;
      size += next.value.length;
      if (size > limit) {
        await reader.cancel();
        throw new MediaError(422, "MEDIA_REJECTED");
      }
      chunks.push(next.value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return bytes;
}

export async function assetRequest(request: Request, authenticated: boolean) {
  if (request.method !== "POST") throw new MediaError(405, "METHOD_NOT_ALLOWED");
  let payload: Record<string, unknown>;
  try { payload = JSON.parse(new TextDecoder().decode(await boundedBytes(request.body, 1024))); }
  catch { throw new MediaError(422, "INVALID_INPUT"); }
  if (!payload || Object.keys(payload).length !== 1 || typeof payload.asset_id !== "string" ||
    !/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(payload.asset_id)) throw new MediaError(422, "INVALID_INPUT");
  const token = request.headers.get("Authorization");
  if (!token && authenticated) throw new MediaError(401, "AUTH_REQUIRED");
  if (token) {
    if (!/^Bearer [^ ]+$/.test(token)) throw new MediaError(401, "AUTH_REQUIRED");
    const user = await call("/auth/v1/user", {}, token);
    if (!user.ok) throw new MediaError(401, "AUTH_REQUIRED");
  }
  return { id: payload.asset_id, token };
}

export function call(path: string, init: RequestInit, token: string | null = null, service = false): Promise<Response> {
  const key = service ? serviceKey : anonKey;
  if (!base || !key) throw new MediaError(503, "TEMPORARY_UNAVAILABLE");
  const headers = new Headers(init.headers);
  headers.set("apikey", key);
  headers.set("Authorization", token ?? `Bearer ${key}`);
  return fetch(`${base}${path}`, { ...init, headers, signal: AbortSignal.timeout(12000), redirect: "error" });
}

export async function rpc(name: string, args: Record<string, unknown>, token: string | null, service = false) {
  const response = await call(`/rest/v1/rpc/${name}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "Content-Profile": "api", "Accept-Profile": "api" },
    body: JSON.stringify(args),
  }, token, service);
  const data = await response.json().catch(() => null);
  if (!response.ok) {
    const message = data?.message;
    const allowed = ["AUTH_REQUIRED", "FORBIDDEN", "NOT_FOUND", "INVALID_INPUT", "INVALID_TRANSITION", "STEP_UP_REQUIRED"];
    throw new MediaError(allowed.includes(message) ? response.status : 503, allowed.includes(message) ? message : "TEMPORARY_UNAVAILABLE");
  }
  return data;
}

export function storagePath(bucket: string, kind: "staged" | "ready", id: string) {
  if (!["listing-media", "profile-media", "moderation-media"].includes(bucket)) throw new MediaError(503, "TEMPORARY_UNAVAILABLE");
  return `${bucket}/${kind}/${id}`;
}

export function endpoint(handler: (request: Request) => Promise<unknown>) {
  Deno.serve(async (request) => {
    try { return Response.json(await handler(request), { headers: { "Cache-Control": "no-store" } }); }
    catch (error) {
      const failure = error instanceof MediaError ? error : new MediaError(503, "TEMPORARY_UNAVAILABLE");
      return Response.json({ code: failure.code }, { status: failure.status, headers: { "Cache-Control": "no-store" } });
    }
  });
}
