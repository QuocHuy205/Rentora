package vn.rentora.core.network

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.user.UserSession
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

enum class StepUpState { Idle, Waiting, Verified, Rejected, Unavailable }

internal fun matchesStepUp(originalId: String?, verifiedId: String?, sameSession: Boolean) =
    sameSession && !originalId.isNullOrBlank() && originalId == verifiedId

/** A second grant is short-lived, never imported, and cannot replace the current SDK session. */
@Singleton
class AccountStepUp @Inject constructor(connection: SupabaseConnection, configuration: NetworkConfiguration) {
    private val client = connection.client
    private val sdk = client?.auth
    private val endpoint = (configuration as? NetworkConfiguration.Supabase)?.endpoint?.trimEnd('/')
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(StepUpState.Idle)
    val state = mutableState.asStateFlow()

    internal class Attempt(val original: UserSession) {
        val id = UUID.randomUUID().toString()
    }
    private class Proof(val attempt: Attempt, val bearer: String)
    private var pending: Attempt? = null
    private var proof: Proof? = null
    private var expiry: Job? = null

    @Synchronized
    internal fun begin(original: UserSession): Attempt? {
        if (sdk?.currentSessionOrNull() !== original || original.user == null || pending != null) return null
        clear()
        val attempt = Attempt(original)
        pending = attempt
        mutableState.value = StepUpState.Waiting
        expiry = cleanup.launch {
            delay(PendingRedirect.GoogleWindowMs)
            fail(attempt)
        }
        return attempt
    }

    @Synchronized
    internal fun currentAttempt() = pending?.takeIf { sdk?.currentSessionOrNull() === it.original }

    @Synchronized
    internal fun fail(attempt: Attempt, reason: StepUpState = StepUpState.Rejected) {
        if (pending !== attempt) return
        expiry?.cancel()
        expiry = null
        pending = null
        mutableState.value = reason
    }

    @Synchronized
    fun clear() {
        expiry?.cancel()
        expiry = null
        pending = null
        proof?.let { old -> cleanup.launch { revoke(old.bearer) } }
        proof = null
        mutableState.value = StepUpState.Idle
    }

    suspend fun verifyPassword(userId: String, password: String): Boolean {
        val original = sdk?.currentSessionOrNull() ?: return false
        val email = original.user?.email ?: return false
        if (original.user?.id != userId || password.isBlank()) return false
        val attempt = begin(original) ?: return false
        return try {
            // signInWith would immediately install the candidate, before checking its subject.
            val response = checkNotNull(client).httpClient.post("$endpoint/auth/v1/token?grant_type=password") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("email", email); put("password", password) }.toString())
            }
            if (response.status.value != 200) {
                fail(attempt, if (response.status.value == 400) StepUpState.Rejected else StepUpState.Unavailable)
                false
            } else {
                val body = Json.parseToJsonElement(response.bodyAsText()).jsonObject
                accept(attempt, body.getValue("access_token").jsonPrimitive.content)
            }
        } catch (cancelled: CancellationException) {
            fail(attempt)
            throw cancelled
        } catch (_: Exception) {
            fail(attempt, StepUpState.Unavailable)
            false
        }
    }

    internal suspend fun accept(attempt: Attempt, bearer: String): Boolean {
        var accepted = false
        try {
            val verified = checkNotNull(sdk).retrieveUser(bearer)
            synchronized(this) {
                if (!matchesStepUp(attempt.original.user?.id, verified.id, currentAttempt() === attempt)) return false
                pending = null
                val grant = Proof(attempt, bearer)
                proof = grant
                accepted = true
                mutableState.value = StepUpState.Verified
                expiry?.cancel()
                expiry = cleanup.launch {
                    delay(300_000)
                    synchronized(this@AccountStepUp) { if (proof === grant) clear() }
                }
            }
            return true
        } finally {
            if (!accepted) {
                fail(attempt)
                withContext(NonCancellable) { revoke(bearer) }
            }
        }
    }

    internal suspend fun <T> useOnce(original: UserSession, block: suspend (String?) -> T): T {
        val grant = synchronized(this) {
            proof?.takeIf { it.attempt.original === original && sdk?.currentSessionOrNull() === original }?.also {
                expiry?.cancel()
                expiry = null
                proof = null
                mutableState.value = StepUpState.Idle
            }
        }
        return try {
            block(grant?.bearer)
        } finally {
            if (grant != null) withContext(NonCancellable) { revoke(grant.bearer) }
        }
    }

    private suspend fun revoke(token: String) {
        try {
            client?.httpClient?.post("$endpoint/auth/v1/logout?scope=local") { bearerAuth(token) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // No durable copy or refresh credential is held for this grant.
        }
    }
}
