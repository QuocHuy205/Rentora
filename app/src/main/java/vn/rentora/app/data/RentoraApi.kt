package vn.rentora.app.data

import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.auth.AccountSessions
import vn.rentora.app.feature.marketplace.domain.Catalog
import vn.rentora.core.network.*

internal fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
internal fun JsonObject.optional(name: String) = get(name)?.jsonPrimitive?.contentOrNull
internal fun JsonObject.flag(name: String) = getValue(name).jsonPrimitive.boolean
internal fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.long
internal fun JsonObject.strings(name: String) = getValue(name).jsonArray.map { it.jsonPrimitive.content }
internal fun id(value: String) = UUID.fromString(value).toString().also { require(it == value) }
internal fun JsonObject.uuid(name: String = "id") = id(text(name))
internal fun strings(values: Collection<String>) = JsonArray(values.map(::JsonPrimitive))
internal fun args(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
    for ((name, value) in pairs) put("p_$name", when (value) {
        null -> JsonNull
        is JsonElement -> value
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        else -> error("Unsupported RPC parameter")
    })
}

internal data class CommandResult(val id: String, val version: Long, val status: String, val replayed: Boolean) {
    companion object {
        fun from(row: JsonObject) = CommandResult(row.uuid("resource_id"), row.number("version"), row.text("status"), row.flag("replayed"))
    }
}

internal interface RequestScope {
    fun reference(): SessionReference?
    fun validate(reference: SessionReference) {
        if (reference !== reference()) throw DataFailure(DataIssue.Denied)
    }
    fun requireUser() = reference() ?: throw DataFailure(DataIssue.Denied)
}

internal class AccountScope(private val accounts: AccountSessions) : RequestScope {
    private val boundary = accounts.state.value.boundary
    override fun reference(): SessionReference? {
        val current = accounts.state.value
        if (current.boundary != boundary) return null
        val active = current.session as? AccountSession.Active ?: return null
        return accounts.currentReference(active.identity.accountId)
    }
}

/** One logical write may span draft creation, multiple uploads and submission. */
internal class WriteAttempt {
    private val keys = mutableMapOf<Pair<String, JsonObject>, String>()
    fun arguments(operation: String, input: JsonObject): JsonObject {
        val key = keys.getOrPut(operation to input) { UUID.randomUUID().toString() }
        return JsonObject(input + args("idempotency_key" to key))
    }
}

internal class ScopedApi(val api: DataApi, val scope: RequestScope, val ref: SessionReference = scope.requireUser()) {
    suspend fun call(name: String, input: JsonObject): JsonObject {
        currentCoroutineContext().ensureActive()
        scope.validate(ref)
        val result = api.rpc(name, input, ref)
        currentCoroutineContext().ensureActive()
        scope.validate(ref)
        return result
    }

    suspend fun write(attempt: WriteAttempt, name: String, input: JsonObject) =
        CommandResult.from(call(name, attempt.arguments(name, input)))

    suspend fun pages(name: String, property: String? = null): List<JsonObject> {
        val base = if (property == null) args() else args("property_id" to id(property))
        return collectPages { cursor ->
            call(name, JsonObject(base + args("after" to cursor, "limit" to 50)))
        }
    }
}

internal suspend fun collectPages(load: suspend (String?) -> JsonObject): List<JsonObject> {
    val rows = linkedMapOf<String, JsonObject>()
    val seen = mutableSetOf<String>()
    var cursor: String? = null
    do {
        val page = load(cursor)
        page.getValue("items").jsonArray.forEach { rows[it.jsonObject.uuid()] = it.jsonObject }
        cursor = page.optional("next_cursor")
        if (cursor != null && !seen.add(cursor)) throw DataFailure(DataIssue.Cursor)
    } while (cursor != null)
    return rows.values.toList()
}

internal suspend fun DataApi.catalog(): Catalog {
    suspend fun lookup(name: String, field: String) = buildMap {
        var after: String? = null
        do {
            val query = mutableMapOf("select" to "code,$field", "order" to "code.asc", "limit" to "100")
            after?.let { query["code"] = "gt.$it" }
            val page = view(name, query, null)
            page.forEach { put(it.jsonObject.text("code"), it.jsonObject.text(field)) }
            after = page.lastOrNull()?.jsonObject?.text("code")?.takeIf { page.size == 100 && it != after }
        } while (after != null)
    }
    return Catalog(lookup("areas", "name"), lookup("amenities", "label"))
}

internal suspend fun <T> checkedData(block: suspend () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: DataFailure) {
    throw e
} catch (_: Exception) {
    throw DataFailure(DataIssue.Unavailable)
}
