import { assetRequest, call, endpoint, MediaError, rpc, storagePath } from "../_shared/media-http.ts";

endpoint(async (request) => {
  const { id, token } = await assetRequest(request, false);
  const target = await rpc("media_storage_target", { p_asset_id: id }, null, true);
  if (!target || !await rpc("authorize_media_read", { p_asset_id: id }, token)) throw new MediaError(404, "NOT_FOUND");
  if (!await rpc("reserve_media_signature", { p_asset_id: id }, null, true)) throw new MediaError(429, "RATE_LIMITED");
  const object = storagePath(target.bucket, "ready", id);
  const expiresIn = 60;
  const signed = await call(`/storage/v1/object/sign/${object}`, {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ expiresIn }),
  }, null, true);
  if (!signed.ok) throw new MediaError(503, "TEMPORARY_UNAVAILABLE");
  const { signedURL } = await signed.json();
  if (typeof signedURL !== "string" || !signedURL.startsWith(`/object/sign/${object}?token=`)) throw new MediaError(503, "TEMPORARY_UNAVAILABLE");
  // A relative URL avoids exposing the internal gateway address.
  return { path: `/storage/v1${signedURL}${target.mime === "application/pdf" ? "&download=evidence.pdf" : ""}`, expires_in: expiresIn };
});
