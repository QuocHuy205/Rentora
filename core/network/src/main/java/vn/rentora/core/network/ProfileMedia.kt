package vn.rentora.core.network

import io.github.jan.supabase.SupabaseClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

const val MaxAvatarBytes = 5 * 1024 * 1024
enum class AvatarStage { Preparing, Uploading, Finalizing, Attaching }

class AvatarUpload(val bytes: ByteArray, val mime: String) {
    internal val intentKey = UUID.randomUUID().toString()
    internal val attachKey = UUID.randomUUID().toString()
    fun valid() = bytes.size in 1..MaxAvatarBytes && mime in setOf("image/jpeg", "image/png")
}

internal fun avatarPath(asset: String, path: String) = readyImagePath("profile-media", asset, path)

internal fun readyImagePath(bucket: String, asset: String, path: String): Boolean {
    val prefix = "/storage/v1/object/sign/$bucket/ready/$asset?token="
    return asset.matches(Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) &&
        path.startsWith(prefix) && path.removePrefix(prefix).matches(Regex("[A-Za-z0-9._-]{1,4096}"))
}

internal fun identityFailure(status: Int, code: String? = null) = IdentityResult.Failure(
    when (status) {
        401 -> IdentityFailure.SessionRejected
        403 -> if (code == "STEP_UP_REQUIRED") IdentityFailure.StepUp else IdentityFailure.Forbidden
        404 -> IdentityFailure.Forbidden
        409 -> IdentityFailure.Conflict
        400, 422 -> IdentityFailure.InvalidInput
        else -> IdentityFailure.Unavailable
    },
)

internal suspend fun HttpResponse.json() = Json.parseToJsonElement(bodyAsText()).jsonObject
internal fun JsonObject.field(key: String) = getValue(key).jsonPrimitive.content

internal suspend fun SupabaseClient.accountRpc(endpoint: String, token: String, rpc: String, data: JsonObject) =
    httpClient.post("$endpoint/rest/v1/rpc/$rpc") {
        bearerAuth(token)
        header("Content-Profile", "api")
        header("Accept-Profile", "api")
        contentType(ContentType.Application.Json)
        setBody(data.toString())
    }

/** Only server-issued staging destinations and the exact signed avatar route are accepted. */
internal class ProfileMedia(
    private val client: SupabaseClient,
    private val endpoint: String,
    private val token: String,
    private val current: () -> Boolean,
) {
    private suspend fun edge(name: String, asset: String) = client.httpClient.post("$endpoint/functions/v1/$name") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(buildJsonObject { put("asset_id", asset) }.toString())
    }

    suspend fun read(asset: String): IdentityResult<ByteArray> {
        val signed = edge("get-media-url", asset)
        if (signed.status.value != 200) return identityFailure(signed.status.value)
        val path = signed.json().field("path")
        if (!current() || !avatarPath(asset, path)) return IdentityResult.Failure(IdentityFailure.Forbidden)
        val content = client.httpClient.get("$endpoint$path") { header("Cache-Control", "no-store") }
        if (content.status.value != 200) return identityFailure(content.status.value)
        val bytes = content.body<ByteArray>()
        return if (current() && bytes.size in 1..MaxAvatarBytes) IdentityResult.Success(bytes)
        else IdentityResult.Failure(IdentityFailure.Unavailable)
    }

    suspend fun upload(photo: AvatarUpload, version: Long, progress: (AvatarStage) -> Unit): IdentityResult<Unit> {
        if (!photo.valid()) return identityFailure(422)
        progress(AvatarStage.Preparing)
        val intent = client.accountRpc(endpoint, token, "begin_upload", buildJsonObject {
            put("p_purpose", "avatar")
            put("p_listing_id", JsonNull)
            put("p_property_id", JsonNull)
            put("p_mime", photo.mime)
            put("p_bytes", photo.bytes.size)
            put("p_idempotency_key", photo.intentKey)
        })
        if (intent.status.value != 200) return identityFailure(intent.status.value)
        val target = intent.json()
        val asset = UUID.fromString(target.field("resource_id")).toString()
        if (!current() || target.field("bucket_id") != "profile-media" || target.field("object_name") != "staged/$asset") {
            return identityFailure(403)
        }
        progress(AvatarStage.Uploading)
        val stored = client.httpClient.post("$endpoint/storage/v1/object/profile-media/staged/$asset") {
            bearerAuth(token)
            header("x-upsert", "false")
            contentType(ContentType.parse(photo.mime))
            setBody(photo.bytes)
        }
        // A lost response may leave the immutable original on the server. Only the same intent can resume.
        if (stored.status.value !in 200..299 && target["replayed"]?.jsonPrimitive?.content != "true") {
            return identityFailure(stored.status.value)
        }
        currentCoroutineContext().ensureActive()
        if (!current()) return identityFailure(403)
        progress(AvatarStage.Finalizing)
        val result = edge("finalize-media", asset)
        if (result.status.value != 200) return identityFailure(result.status.value)
        val ready = result.json()
        if (ready.field("resource_id") != asset || ready.field("status") != "ready") return identityFailure(422)
        currentCoroutineContext().ensureActive()
        if (!current()) return identityFailure(403)
        progress(AvatarStage.Attaching)
        val attached = client.accountRpc(endpoint, token, "set_profile_avatar", buildJsonObject {
            put("p_asset_id", asset)
            put("p_expected_version", version)
            put("p_idempotency_key", photo.attachKey)
        })
        return if (attached.status.value == 200) IdentityResult.Success(Unit) else identityFailure(attached.status.value)
    }
}
