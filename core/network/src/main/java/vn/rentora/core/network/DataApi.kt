package vn.rentora.core.network

import io.github.jan.supabase.auth.auth
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

enum class DataIssue { Offline, Denied, Missing, Conflict, Invalid, Cursor, RateLimit, StepUp, Unavailable }
class DataFailure(val issue: DataIssue) : Exception()

internal fun dataIssue(status: Int, message: String?) = when (status) {
    401, 403 -> if (message == "STEP_UP_REQUIRED") DataIssue.StepUp else DataIssue.Denied
    404 -> DataIssue.Missing
    409 -> DataIssue.Conflict
    400, 422, 413, 415 -> if (message == "INVALID_CURSOR") DataIssue.Cursor else DataIssue.Invalid
    429 -> DataIssue.RateLimit
    else -> DataIssue.Unavailable
}

interface DataApi {
    suspend fun view(name: String, query: Map<String, String>, session: SessionReference?): JsonArray
    suspend fun rpc(name: String, arguments: JsonObject, session: SessionReference?): JsonObject
    suspend fun image(asset: String, session: SessionReference?): ByteArray
    suspend fun upload(intent: JsonObject, bytes: ByteArray, mime: String, evidence: Boolean, session: SessionReference): String
}

/** The nullable reference is only for public projections. Never substitute a newer SDK token. */
@Singleton
class SupabaseDataApi @Inject constructor(connection: SupabaseConnection, configuration: NetworkConfiguration) : DataApi {
    private val backend = connection.client
    private val client get() = backend ?: throw DataFailure(DataIssue.Unavailable)
    private val endpoint = (configuration as? NetworkConfiguration.Supabase)?.endpoint?.trimEnd('/')

    private fun token(ref: SessionReference?): String? {
        if (ref == null) return null
        if (ref !is SupabaseIdentity.SupabaseSession || client.auth.currentSessionOrNull() !== ref.session)
            throw DataFailure(DataIssue.Denied)
        return ref.session.accessToken
    }

    private suspend fun HttpResponse.checked(): HttpResponse {
        if (status.value in 200..299) return this
        val text = bodyAsText()
        val code = runCatching { Json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.content }.getOrNull()
        throw DataFailure(dataIssue(status.value, code))
    }

    private suspend fun <T> request(ref: SessionReference?, action: suspend (String?) -> T): T = try {
        currentCoroutineContext().ensureActive()
        val result = action(token(ref))
        currentCoroutineContext().ensureActive()
        token(ref)
        result
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: DataFailure) {
        throw failure
    } catch (_: IOException) {
        throw DataFailure(DataIssue.Offline)
    } catch (_: Exception) {
        throw DataFailure(DataIssue.Unavailable)
    }

    override suspend fun view(name: String, query: Map<String, String>, session: SessionReference?) = request(session) { bearer ->
        require(name in setOf("areas", "amenities", "listing_detail", "my_favorites"))
        require(session != null || name != "my_favorites")
        val response = client.httpClient.get("$endpoint/rest/v1/$name") {
            bearer?.let { bearerAuth(it) }
            header("Accept-Profile", "api")
            query.forEach { (key, value) -> parameter(key, value) }
        }
        Json.parseToJsonElement(response.checked().bodyAsText()).jsonArray
    }

    override suspend fun rpc(name: String, arguments: JsonObject, session: SessionReference?) = request(session) { bearer ->
        require(name.matches(Regex("[a-z_]+")) && (session != null || name == "search_listings"))
        val response = if (bearer != null) client.accountRpc(checkNotNull(endpoint), bearer, name, arguments)
        else client.httpClient.post("$endpoint/rest/v1/rpc/$name") {
            header("Content-Profile", "api")
            header("Accept-Profile", "api")
            contentType(ContentType.Application.Json)
            setBody(arguments.toString())
        }
        response.checked().json()
    }

    private suspend fun edge(name: String, asset: String, bearer: String?) =
        client.httpClient.post("$endpoint/functions/v1/$name") {
            bearer?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("asset_id", asset) }.toString())
        }.checked().json()

    override suspend fun image(asset: String, session: SessionReference?) = request(session) { bearer ->
        val path = edge("get-media-url", asset, bearer).field("path")
        if (!readyImagePath("listing-media", asset, path)) throw DataFailure(DataIssue.Denied)
        token(session)
        val bytes = client.httpClient.get("$endpoint$path") { header("Cache-Control", "no-store") }.checked().body<ByteArray>()
        require(bytes.size in 1..MaxAvatarBytes)
        bytes
    }

    override suspend fun upload(intent: JsonObject, bytes: ByteArray, mime: String, evidence: Boolean, session: SessionReference) =
        request(session) { bearer ->
            val id = java.util.UUID.fromString(intent.field("resource_id")).toString()
            val bucket = if (evidence) "moderation-media" else "listing-media"
            require(bytes.size in 1..MaxAvatarBytes && (mime in setOf("image/png", "image/jpeg") || evidence && mime == "application/pdf"))
            require(intent.field("bucket_id") == bucket && intent.field("object_name") == "staged/$id")
            if (!OffsetDateTime.parse(intent.field("expires_at")).toInstant().isAfter(Instant.now())) throw DataFailure(DataIssue.Invalid)
            val result = client.httpClient.post("$endpoint/storage/v1/object/$bucket/staged/$id") {
                bearerAuth(checkNotNull(bearer))
                header("x-upsert", "false")
                contentType(ContentType.parse(mime))
                setBody(bytes)
            }
            // Only an immutable staging object from this same intent may be resumed.
            if (!(intent["replayed"]?.jsonPrimitive?.booleanOrNull == true && result.status.value in setOf(400, 409))) result.checked()
            currentCoroutineContext().ensureActive()
            val ready = edge("finalize-media", id, token(session))
            if (ready.field("resource_id") != id || ready.field("status") != "ready") throw DataFailure(DataIssue.Invalid)
            id
        }
}
