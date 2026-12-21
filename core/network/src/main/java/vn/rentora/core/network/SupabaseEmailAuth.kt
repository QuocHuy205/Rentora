package vn.rentora.core.network

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionSource
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.exceptions.RestException
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

enum class EmailFlow { Verification, Recovery }
enum class EmailAuthResult { Accepted, InvalidCredentials, VerificationRequired, InvalidPassword, RateLimited, Unavailable, LinkRejected, Busy }
enum class AuthRedirectResult { Email, ValidationSuccess, ValidationFailed }
enum class EmailLanding { NewPassword, Verified, LinkExpired }

/** All interactive changes to the SDK's one PKCE verifier are serialized here. */
@Singleton
class SupabaseEmailAuth @Inject constructor(
    @ApplicationContext context: Context,
    connection: SupabaseConnection,
    configuration: NetworkConfiguration,
) {
    private val client = connection.client
    private val sdk = client?.auth
    private val endpoint = (configuration as? NetworkConfiguration.Supabase)?.endpoint?.trimEnd('/')
    private val pending = endpoint?.let { KeystoreAuthFile(context, it, "email-flow") }
    private val recovery = endpoint?.let { KeystoreAuthFile(context, it, "email-recovery") }
    private val lock = Mutex()
    private val mutableLanding = MutableStateFlow<EmailLanding?>(null)
    val landing = mutableLanding.asStateFlow()
    private val mutableCallbackFlow = MutableStateFlow<EmailFlow?>(null)
    val callbackFlow = mutableCallbackFlow.asStateFlow()
    private val mutableNextEmail = MutableStateFlow(0L)
    val nextEmail = mutableNextEmail.asStateFlow()
    val available get() = sdk != null

    suspend fun restoreRecovery(): Boolean = lock.withLock {
        runSafely {
            sdk?.awaitInitialization()
            restoreCooldown()
            val active = recoveryRecord()
            if (active == null) return@runSafely EmailAuthResult.LinkRejected
            if (sdk?.guest() == true) {
                mutableCallbackFlow.value = EmailFlow.Recovery
                mutableLanding.value = EmailLanding.NewPassword
                EmailAuthResult.Accepted
            } else {
                if (sdk?.sessionStatus?.value is SessionStatus.Authenticated) recovery?.delete()
                EmailAuthResult.Busy
            }
        } == EmailAuthResult.Accepted
    }

    fun acknowledgeLanding(value: EmailLanding) {
        mutableLanding.compareAndSet(value, null)
    }

    suspend fun signIn(email: String, password: String): EmailAuthResult = userAction { auth ->
        if (!auth.guest() || recoveryRecord() != null) return@userAction EmailAuthResult.Busy
        auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
        withContext(NonCancellable) { clearPending(auth) }
        EmailAuthResult.Accepted
    }

    suspend fun register(email: String, password: String) =
        sendEmail(email, EmailFlow.Verification) { auth ->
            auth.signUpWith(Email, redirectUrl = emailAuthRedirect) {
                this.email = email
                this.password = password
            }
        }

    suspend fun sendRecovery(email: String) = sendEmail(email, EmailFlow.Recovery) { auth ->
        auth.resetPasswordForEmail(email, redirectUrl = emailAuthRedirect)
    }

    suspend fun resend(email: String, flow: EmailFlow) = when (flow) {
        EmailFlow.Verification -> sendEmail(email, flow) { auth ->
            auth.resendEmail(OtpType.Email.SIGNUP, email, redirectUrl = emailAuthRedirect)
        }
        EmailFlow.Recovery -> sendRecovery(email)
    }

    suspend fun updatePassword(password: String): EmailAuthResult = userAction { auth ->
        if (!auth.guest()) return@userAction EmailAuthResult.Busy
        val credential = recoveryRecord() ?: return@userAction EmailAuthResult.LinkRejected
        // The SDK updateUser targets the shared current session. This request targets only the
        // session obtained from the recovery callback, which is never imported into that SDK.
        val response = checkNotNull(client).httpClient.request("$endpoint/auth/v1/user") {
            method = io.ktor.http.HttpMethod.Put
            bearerAuth(credential.bearer)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("password", password) }.toString())
        }
        if (response.status.value != 200) {
            val code = runCatching {
                Json.parseToJsonElement(response.bodyAsText()).jsonObject["error_code"]?.jsonPrimitive?.content
            }.getOrNull()
            val result = emailAuthFailure(response.status.value, code, recovery = true)
            if (result == EmailAuthResult.LinkRejected) recovery?.delete()
            return@userAction result
        }
        withContext(NonCancellable) {
            recovery?.delete()
            // GoTrue can already have revoked this session during the update.
            revoke(credential.bearer)
        }
        EmailAuthResult.Accepted
    }

    suspend fun cancelRecovery(): EmailAuthResult = userAction {
        recoveryRecord()?.let {
            recovery?.delete()
            revoke(it.bearer)
        }
        mutableLanding.compareAndSet(EmailLanding.NewPassword, null)
        EmailAuthResult.Accepted
    }

    // Used by the existing Debug validation launcher only.
    suspend fun startValidationRedirect(launch: suspend () -> Unit): EmailAuthResult = userAction { auth ->
        if (!auth.guest() || recoveryRecord() != null || loadPending()?.email != null) {
            return@userAction EmailAuthResult.Busy
        }
        requestWithVerifier(auth, null, null) { launch() }
    }

    suspend fun handleRedirect(url: String): AuthRedirectResult = lock.withLock {
        val auth = sdk ?: return@withLock AuthRedirectResult.ValidationFailed
        auth.awaitInitialization()
        val expected = try {
            loadPending()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return@withLock AuthRedirectResult.ValidationFailed
        }
        if (expected == null) {
            if (auth.guest()) {
                runSafely {
                    val activeRecovery = recoveryRecord() != null
                    mutableCallbackFlow.value = if (activeRecovery) EmailFlow.Recovery else null
                    mutableLanding.value = if (activeRecovery) EmailLanding.NewPassword else EmailLanding.LinkExpired
                    EmailAuthResult.Accepted
                }
            }
            return@withLock AuthRedirectResult.Email
        }
        val isEmail = expected.email != null
        if (isEmail) mutableCallbackFlow.value = expected.flow
        val outcome = runSafely {
            val callback = parseEmailAuthCallback(url) as? EmailAuthCallback.Code
                ?: return@runSafely EmailAuthResult.LinkRejected
            if (!auth.guest() || recoveryRecord() != null) return@runSafely EmailAuthResult.Busy
            if (auth.codeVerifierCache.loadCodeVerifier()?.let(::digestVerifier) != expected.verifierDigest) {
                return@runSafely EmailAuthResult.LinkRejected
            }
            val session = auth.exchangeCodeForSession(callback.value, saveSession = false)
            withContext(NonCancellable) {
                clearPending(auth)
                // The provider accepted the verifier from the matching signup/recovery request.
                // The callback itself supplies neither a flow type nor the recipient.
                if (!auth.guest() || (isEmail && !session.user?.email.equals(expected.email, ignoreCase = true))) {
                    revoke(session.accessToken)
                    return@withContext EmailAuthResult.LinkRejected
                }
                if (expected.flow == EmailFlow.Recovery) {
                    recovery?.write(buildJsonObject {
                        put("bearer", session.accessToken)
                        put("expires", session.expiresAt.toEpochMilliseconds())
                    }.toString())
                    mutableLanding.value = EmailLanding.NewPassword
                } else {
                    auth.importSession(session, source = SessionSource.External)
                    if (isEmail) mutableLanding.value = EmailLanding.Verified
                }
                EmailAuthResult.Accepted
            }
        }
        if (isEmail) {
            if (outcome != EmailAuthResult.Accepted && outcome != EmailAuthResult.Busy) mutableLanding.value = EmailLanding.LinkExpired
            AuthRedirectResult.Email
        } else if (outcome == EmailAuthResult.Accepted) AuthRedirectResult.ValidationSuccess
        else AuthRedirectResult.ValidationFailed
    }

    private suspend fun sendEmail(email: String, flow: EmailFlow, send: suspend (Auth) -> Unit): EmailAuthResult =
        userAction { auth ->
            if (!auth.guest() || recoveryRecord() != null) return@userAction EmailAuthResult.Busy
            restoreCooldown()
            if (System.currentTimeMillis() < mutableNextEmail.value) return@userAction EmailAuthResult.RateLimited
            val result = requestWithVerifier(auth, email, flow) { send(auth) }
            if (result != EmailAuthResult.Unavailable) mutableNextEmail.value = System.currentTimeMillis() + EmailCooldownMs
            result
        }

    private suspend fun requestWithVerifier(
        auth: Auth,
        email: String?,
        flow: EmailFlow?,
        send: suspend () -> Unit,
    ): EmailAuthResult {
        val prior = auth.codeVerifierCache.loadCodeVerifier()
        val result = runSafely {
            send()
            EmailAuthResult.Accepted
        }
        // This SDK queues verifier persistence in its Auth scope before sending the request.
        val verifier = withTimeoutOrNull(2_000) {
            var current: String?
            do {
                current = auth.codeVerifierCache.loadCodeVerifier()
                if (current == null || current == prior) delay(20)
            } while (current == null || current == prior)
            current
        }
        if (result == EmailAuthResult.Accepted && verifier == null) return EmailAuthResult.Unavailable
        if (verifier != null && (result == EmailAuthResult.Accepted || result == EmailAuthResult.Unavailable)) {
            checkNotNull(pending).write(buildJsonObject {
                put("verifier_digest", digestVerifier(verifier))
                email?.let { put("email", it) }
                flow?.let { put("flow", it.name) }
                put("sent", System.currentTimeMillis())
                put("expires", System.currentTimeMillis() + PendingLifetimeMs)
            }.toString())
        } else if (prior != null) {
            auth.codeVerifierCache.saveCodeVerifier(prior)
        } else {
            auth.codeVerifierCache.deleteCodeVerifier()
        }
        return result
    }

    private suspend fun loadPending(): Pending? {
        val store = pending ?: return null
        val data = store.read()?.let { Json.parseToJsonElement(it).jsonObject } ?: return null
        if (System.currentTimeMillis() >= data.getValue("expires").jsonPrimitive.long) {
            store.delete()
            return null
        }
        return Pending(
            data["email"]?.jsonPrimitive?.content,
            data["flow"]?.jsonPrimitive?.content?.let(EmailFlow::valueOf),
            data.getValue("verifier_digest").jsonPrimitive.content,
            data.getValue("sent").jsonPrimitive.long,
        )
    }

    private suspend fun restoreCooldown() {
        val record = loadPending()
        if (record?.flow != null) mutableNextEmail.value = maxOf(mutableNextEmail.value, record.sent + EmailCooldownMs)
    }

    private suspend fun clearPending(auth: Auth) {
        pending?.delete()
        auth.codeVerifierCache.deleteCodeVerifier()
    }

    private suspend fun recoveryRecord(): Recovery? {
        val store = recovery ?: return null
        val data = store.read()?.let { Json.parseToJsonElement(it).jsonObject } ?: return null
        if (System.currentTimeMillis() >= data.getValue("expires").jsonPrimitive.long) {
            store.delete()
            return null
        }
        return Recovery(data.getValue("bearer").jsonPrimitive.content)
    }

    private suspend fun revoke(bearer: String) {
        runSafely {
            checkNotNull(client).httpClient.post("$endpoint/auth/v1/logout?scope=local") { bearerAuth(bearer) }
            EmailAuthResult.Accepted
        }
    }

    private suspend fun userAction(block: suspend (Auth) -> EmailAuthResult): EmailAuthResult {
        val auth = sdk ?: return EmailAuthResult.Unavailable
        if (!lock.tryLock()) return EmailAuthResult.Busy
        return try {
            runSafely {
                auth.awaitInitialization()
                block(auth)
            }
        } finally {
            lock.unlock()
        }
    }

    private suspend fun runSafely(block: suspend () -> EmailAuthResult): EmailAuthResult = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: AuthRestException) {
        emailAuthFailure(error.statusCode, error.errorCode?.value)
    } catch (error: RestException) {
        emailAuthFailure(error.statusCode, null)
    } catch (_: Exception) {
        EmailAuthResult.Unavailable
    }

    private fun Auth.guest() = sessionStatus.value is SessionStatus.NotAuthenticated
    private fun digestVerifier(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).joinToString("") { "%02x".format(it) }

    private class Pending(val email: String?, val flow: EmailFlow?, val verifierDigest: String, val sent: Long)
    private class Recovery(val bearer: String)

    private companion object {
        const val EmailCooldownMs = 60_000L
        const val PendingLifetimeMs = 60 * 60_000L
    }
}

internal fun emailAuthFailure(status: Int, code: String?, recovery: Boolean = false): EmailAuthResult = when {
    status == 429 -> EmailAuthResult.RateLimited
    status >= 500 -> EmailAuthResult.Unavailable
    code in setOf("weak_password", "same_password") -> EmailAuthResult.InvalidPassword
    code == "email_not_confirmed" -> EmailAuthResult.VerificationRequired
    recovery && status in setOf(401, 403, 404) -> EmailAuthResult.LinkRejected
    status in 400..499 -> EmailAuthResult.InvalidCredentials
    else -> EmailAuthResult.Unavailable
}
