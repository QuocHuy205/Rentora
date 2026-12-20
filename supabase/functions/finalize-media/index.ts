import { Buffer } from "node:buffer";
import jpeg from "npm:jpeg-js@0.4.4";
import png from "npm:pngjs@7.0.0";
import { PDFDocument } from "npm:pdf-lib@1.17.1";
import { assetRequest, boundedBytes, call, endpoint, MediaError, rpc, storagePath } from "../_shared/media-http.ts";

const byteLimit = 5 * 1024 * 1024;
const pixelLimit = 12_000_000;
const pdfEvidencePurposes = new Set([
  "report_evidence", "verification_evidence", "agreement_evidence", "handover_evidence", "payment_proof",
  "maintenance_evidence", "renewal_evidence", "checkout_evidence", "settlement_evidence",
]);

async function sanitize(bytes: Uint8Array, mime: string, purpose: string): Promise<Uint8Array> {
  if (mime === "image/png") {
    const source = Buffer.from(bytes);
    if (source.length < 33 || source.subarray(0, 8).toString("hex") !== "89504e470d0a1a0a" ||
        source.toString("ascii", 12, 16) !== "IHDR") throw new Error("Invalid PNG");
    const width = source.readUInt32BE(16), height = source.readUInt32BE(20);
    if (!width || !height || width * height > pixelLimit) throw new Error("Image dimensions");
    const image = png.PNG.sync.read(source, { checkCRC: true });
    return new Uint8Array(png.PNG.sync.write({ width: image.width, height: image.height, data: image.data }));
  }
  if (mime === "image/jpeg") {
    if (bytes[0] !== 0xff || bytes[1] !== 0xd8 || bytes[bytes.length - 2] !== 0xff || bytes[bytes.length - 1] !== 0xd9) throw new Error("Invalid JPEG");
    const image = jpeg.decode(bytes, { useTArray: true, tolerantDecoding: false, maxResolutionInMP: 12, maxMemoryUsageInMB: 80 });
    if (!image.width || !image.height || image.width * image.height > pixelLimit) throw new Error("Image dimensions");
    // jpeg-js can copy EXIF and comments from the decoder result into the output.
    return new Uint8Array(jpeg.encode({ width: image.width, height: image.height, data: image.data }, 85).data);
  }
  if (mime === "application/pdf" && pdfEvidencePurposes.has(purpose)) {
    // Keep exact evidence bytes in the private bucket. The signed route forces download.
    const source = Buffer.from(bytes);
    if (!/^%PDF-[12]\.[0-9]/.test(source.toString("ascii", 0, 8)) || !/%%EOF\s*$/.test(source.subarray(-128).toString("ascii"))) throw new Error("Invalid PDF");
    const document = await PDFDocument.load(bytes, { throwOnInvalidObject: true, updateMetadata: false });
    if (document.isEncrypted || document.getPageCount() < 1) throw new Error("Invalid PDF");
    return bytes;
  }
  throw new Error("Unsupported media");
}

async function sha256(bytes: Uint8Array) {
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-256", new Uint8Array(bytes)));
  return Array.from(hash, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

endpoint(async (request) => {
  const { id, token } = await assetRequest(request, true);
  const source = await rpc("media_upload_source", { p_asset_id: id }, token);
  if (source.state === "ready") return { resource_id: id, status: "ready", replayed: true };
  const lease = await rpc("claim_media_finalize", { p_asset_id: id, p_actor: source.actor }, null, true);
  if (!lease) return { resource_id: id, status: "ready", replayed: true };
  try {
    return await finalize(id, source, lease);
  } finally {
    // A lost completion response is safe. Only the matching lease can be released.
    await rpc("release_media_finalize", { p_asset_id: id, p_lease_id: lease }, null, true).catch(() => {});
  }
});

async function finalize(id: string, source: { bucket: string; actor: string; bytes: number; mime: string; purpose: string }, lease: string) {
  const original = await call(`/storage/v1/object/${storagePath(source.bucket, "staged", id)}`, {}, null, true);
  if (original.status === 404 || original.status === 400) throw new MediaError(404, "NOT_FOUND");
  if (!original.ok) throw new MediaError(503, "TEMPORARY_UNAVAILABLE");
  const complete = { p_asset_id: id, p_actor: source.actor, p_lease_id: lease };
  let sanitized: Uint8Array;
  try {
    const bytes = await boundedBytes(original.body, byteLimit);
    if (bytes.length !== source.bytes || original.headers.get("Content-Type")?.split(";")[0] !== source.mime) throw new Error("Intent mismatch");
    sanitized = await sanitize(bytes, source.mime, source.purpose);
    if (!sanitized.length || sanitized.length > byteLimit) throw new Error("Output size");
  } catch {
    await rpc("complete_media", { ...complete, p_ready_mime: null, p_ready_bytes: null, p_sha256: null, p_rejected: true }, null, true);
    throw new MediaError(422, "MEDIA_REJECTED");
  }
  const destination = `/storage/v1/object/${storagePath(source.bucket, "ready", id)}`;
  const digest = await sha256(sanitized);
  const stored = await call(destination, {
    method: "POST", headers: { "Content-Type": source.mime, "x-upsert": "false" }, body: new Uint8Array(sanitized),
  }, null, true);
  if (!stored.ok) {
    // A retry can find bytes written by the previous attempt. Match the digest
    // before accepting that immutable path, including concurrent finalizers.
    const existing = await call(destination, {}, null, true);
    if (!existing.ok || await sha256(await boundedBytes(existing.body, byteLimit)) !== digest) throw new MediaError(503, "TEMPORARY_UNAVAILABLE");
  }
  return rpc("complete_media", { ...complete, p_ready_mime: source.mime, p_ready_bytes: sanitized.length, p_sha256: digest, p_rejected: false }, null, true);
}
