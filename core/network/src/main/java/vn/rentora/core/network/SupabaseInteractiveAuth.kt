package vn.rentora.core.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.Google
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
enum class AuthRedirectResult { Application, Ignored, ValidationSuccess, ValidationFailed }
enum class GoogleStatus { Idle, Waiting, Cancelled, Failed, Unavailable }
class GoogleReturn(val userId: String, val destination: String?)
enum class EmailLanding { NewPassword, Verified, LinkExpired }

/** All interactive changes to the SDK's one PKCE verifier are serialized here. */
@Singleton
class SupabaseInteractiveAuth @Inject constructor(
    @ApplicationContext private val context: Context,
    connection: SupabaseConnection,
    configuration: NetworkConfiguration,
    val stepUp: AccountStepUp,
) {
    private val client = connection.client
    private val sdk = client?.auth
    private val endpoint = (configuration as? NetworkConfiguration.Supabase)?.endpoint?.trimEnd('/')
    private val pending = endpoint?.let { KeystoreAuthFile(context, it, "email-flow") }
    private val recovery = endpoint?.let { KeystoreAuthFile(context, it, "email-recovery") }
    private val lock = Mutex()
    private val mutableGoogle = MutableStateFlow(GoogleStatus.Idle)
    val google = mutableGoogle.asStateFlow()
    private val mutableReturn = MutableStateFlow<GoogleReturn?>(null)
    val googleReturn = mutableReturn.asStateFlow()
    fun consumeReturn(value: GoogleReturn) = mutableReturn.compareAndSet(value, null)
    fun dismissGoogleNotice() {
        val status = google.value
        if (status != GoogleStatus.Waiting) mutableGoogle.compareAndSet(status, GoogleStatus.Idle)
    }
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
            val transaction = restoreCooldown()
            if (sdk?.guest() == true && transaction?.purpose == RedirectPurpose.Google) {
                mutableGoogle.compareAndSet(GoogleStatus.Idle, GoogleStatus.Waiting)
            }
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
        if (!auth.guest() || recoveryRecord() != null || loadPending()?.google == true) return@userAction EmailAuthResult.Busy
        auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
        withContext(NonCancellable) { clearPending(auth) }
        EmailAuthResult.Accepted
    }

    suspend fun register(email: String, password: String) =
        sendEmail(email, EmailFlow.Verification) { auth ->
            auth.signUpWith(Email, redirectUrl = authRedirect) {
                this.email = email
                this.password = password
            }
        }

    suspend fun sendRecovery(email: String) = sendEmail(email, EmailFlow.Recovery) { auth ->
        auth.resetPasswordForEmail(email, redirectUrl = authRedirect)
    }

    suspend fun resend(email: String, flow: EmailFlow) = when (flow) {
        EmailFlow.Verification -> sendEmail(email, flow) { auth ->
            auth.resendEmail(OtpType.Email.SIGNUP, email, redirectUrl = authRedirect)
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

    suspend fun startGoogle(returnTo: String? = null, validation: Boolean = false): EmailAuthResult = userAction { auth ->
        if (!auth.guest() || recoveryRecord() != null || loadPending()?.google == true) {
            return@userAction EmailAuthResult.Busy
        }
        val purpose = if (validation) RedirectPurpose.DebugGoogle else RedirectPurpose.Google
        var url: String? = null
        // getOAuthUrl generates the SDK verifier. Commit the matching transaction before leaving the app.
        val result = requestWithVerifier(auth, null, purpose, returnTo) {
            url = auth.getOAuthUrl(Google, redirectUrl = authRedirect)
        }
        if (result != EmailAuthResult.Accepted) return@userAction result
        try {
            check(auth.guest())
            openBrowser(checkNotNull(url))
            if (!validation) mutableGoogle.value = GoogleStatus.Waiting
            EmailAuthResult.Accepted
        } catch (failure: Exception) {
            withContext(NonCancellable) { clearPending(auth) }
            throw failure
        }
    }

    suspend fun startGoogleStepUp(userId: String): EmailAuthResult = userAction { auth ->
        val original = auth.currentSessionOrNull() ?: return@userAction EmailAuthResult.Busy
        if (original.user?.id != userId || original.user?.identities.orEmpty().none { it.provider == "google" } ||
            recoveryRecord() != null
        ) return@userAction EmailAuthResult.Busy
        val attempt = stepUp.begin(original) ?: return@userAction EmailAuthResult.Busy
        var opened = false
        try {
            var url: String? = null
            val result = requestWithVerifier(auth, null, RedirectPurpose.GoogleStepUp, attemptId = attempt.id) {
                url = auth.getOAuthUrl(Google, redirectUrl = authRedirect) {
                    queryParams["prompt"] = "select_account"
                }
            }
            if (result != EmailAuthResult.Accepted || stepUp.currentAttempt() !== attempt) {
                return@userAction EmailAuthResult.Unavailable
            }
            openBrowser(checkNotNull(url))
            opened = true
            EmailAuthResult.Accepted
        } finally {
            if (!opened) stepUp.fail(attempt, StepUpState.Unavailable)
        }
    }

    private fun openBrowser(url: String) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun cancelGoogle() = lock.withLock {
        runSafely {
            val auth = checkNotNull(sdk)
            if (loadPending()?.google == true) clearPending(auth)
            mutableGoogle.value = GoogleStatus.Idle
            EmailAuthResult.Accepted
        }
    }

    suspend fun handleRedirect(url: String): AuthRedirectResult = lock.withLock {
        val callback = parseAuthCallback(url)
        if (callback == AuthCallback.Invalid) return@withLock AuthRedirectResult.Ignored
        val auth = sdk ?: return@withLock AuthRedirectResult.Ignored
        auth.awaitInitialization()
        val expected = try {
            loadPending(fromCallback = true)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return@withLock AuthRedirectResult.Ignored
        }
        if (expected == null) return@withLock AuthRedirectResult.Ignored
        if (expected.purpose == RedirectPurpose.GoogleStepUp) {
            val attempt = stepUp.currentAttempt()
            if (attempt == null || !expected.matchesAttempt(attempt.id)) {
                clearPending(auth)
                return@withLock AuthRedirectResult.Ignored
            }
            try {
                val result = runSafely {
                    if (callback !is AuthCallback.Code || !expected.validAt(System.currentTimeMillis()) ||
                        auth.codeVerifierCache.loadCodeVerifier()?.let(::digestVerifier) != expected.verifierDigest
                    ) return@runSafely EmailAuthResult.LinkRejected
                    val candidate = auth.exchangeCodeForSession(callback.value, saveSession = false)
                    val user = candidate.user
                    if (user == null || !expected.validAt(System.currentTimeMillis()) ||
                        !expected.acceptsIdentity(user.email, user.identities.orEmpty().map { it.provider }, user.emailConfirmedAt != null)
                    ) {
                        revoke(candidate.accessToken)
                        return@runSafely EmailAuthResult.LinkRejected
                    }
                    if (stepUp.accept(attempt, candidate.accessToken)) EmailAuthResult.Accepted else EmailAuthResult.LinkRejected
                }
                if (result == EmailAuthResult.Unavailable) stepUp.fail(attempt, StepUpState.Unavailable)
            } finally {
                stepUp.fail(attempt)
                withContext(NonCancellable) { clearPending(auth) }
            }
            return@withLock AuthRedirectResult.Application
        }
        if (!auth.guest()) return@withLock AuthRedirectResult.Ignored
        if (!expected.validAt(System.currentTimeMillis())) {
            clearPending(auth)
            if (expected.google) mutableGoogle.value = GoogleStatus.Failed
            else {
                mutableCallbackFlow.value = EmailFlow.valueOf(expected.purpose.name)
                mutableLanding.value = EmailLanding.LinkExpired
            }
            return@withLock AuthRedirectResult.Application
        }
        val isEmail = !expected.google
        if (isEmail) mutableCallbackFlow.value = EmailFlow.valueOf(expected.purpose.name)
        val outcome = runSafely {
            if (!auth.guest() || recoveryRecord() != null) return@runSafely EmailAuthResult.Busy
            if (callback !is AuthCallback.Code) return@runSafely EmailAuthResult.LinkRejected
            if (auth.codeVerifierCache.loadCodeVerifier()?.let(::digestVerifier) != expected.verifierDigest) {
                return@runSafely EmailAuthResult.LinkRejected
            }
            val session = auth.exchangeCodeForSession(callback.value, saveSession = false)
            withContext(NonCancellable) {
                clearPending(auth)
                // The provider accepted the verifier from the matching signup/recovery request.
                // The callback itself supplies neither a flow type nor the recipient.
                val user = session.user
                if (!auth.guest() || !expected.validAt(System.currentTimeMillis()) || user == null ||
                    !expected.acceptsIdentity(user.email, user.identities.orEmpty().map { it.provider }, user.emailConfirmedAt != null)
                ) {
                    revoke(session.accessToken)
                    return@withContext EmailAuthResult.LinkRejected
                }
                if (expected.purpose == RedirectPurpose.Recovery) {
                    recovery?.write(buildJsonObject {
                        put("bearer", session.accessToken)
                        put("expires", session.expiresAt.toEpochMilliseconds())
                    }.toString())
                    mutableLanding.value = EmailLanding.NewPassword
                } else {
                    auth.importSession(session, source = SessionSource.External)
                    if (isEmail) mutableLanding.value = EmailLanding.Verified
                    if (expected.purpose == RedirectPurpose.Google) {
                        mutableReturn.value = GoogleReturn(user.id, expected.returnTo)
                    }
                }
                EmailAuthResult.Accepted
            }
        }
        if (isEmail) {
            if (outcome != EmailAuthResult.Accepted && outcome != EmailAuthResult.Busy) mutableLanding.value = EmailLanding.LinkExpired
            return@withLock AuthRedirectResult.Application
        }
        if (outcome != EmailAuthResult.Accepted) clearPending(auth)
        if (expected.purpose == RedirectPurpose.DebugGoogle) {
            return@withLock if (outcome == EmailAuthResult.Accepted) AuthRedirectResult.ValidationSuccess
            else AuthRedirectResult.ValidationFailed
        }
        mutableGoogle.value = when {
            outcome == EmailAuthResult.Accepted -> GoogleStatus.Idle
            callback == AuthCallback.Cancelled -> GoogleStatus.Cancelled
            outcome == EmailAuthResult.Unavailable -> GoogleStatus.Unavailable
            else -> GoogleStatus.Failed
        }
        AuthRedirectResult.Application
    }

    private suspend fun sendEmail(email: String, flow: EmailFlow, send: suspend (Auth) -> Unit): EmailAuthResult =
        userAction { auth ->
            if (!auth.guest() || recoveryRecord() != null) return@userAction EmailAuthResult.Busy
            if (restoreCooldown()?.google == true) return@userAction EmailAuthResult.Busy
            if (System.currentTimeMillis() < mutableNextEmail.value) return@userAction EmailAuthResult.RateLimited
            val result = requestWithVerifier(auth, email, RedirectPurpose.valueOf(flow.name)) { send(auth) }
            if (result != EmailAuthResult.Unavailable) mutableNextEmail.value = System.currentTimeMillis() + EmailCooldownMs
            result
        }

    private suspend fun requestWithVerifier(
        auth: Auth,
        email: String?,
        purpose: RedirectPurpose,
        returnTo: String? = null,
        attemptId: String? = null,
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
                put("flow", purpose.name)
                returnTo?.let { put("return_to", it) }
                attemptId?.let { put("attempt_id", it) }
                val sent = System.currentTimeMillis()
                put("sent", sent)
                put("expires", sent + if (email == null) PendingRedirect.GoogleWindowMs else PendingRedirect.EmailWindowMs)
            }.toString())
        } else if (prior != null) {
            auth.codeVerifierCache.saveCodeVerifier(prior)
        } else {
            auth.codeVerifierCache.deleteCodeVerifier()
        }
        return result
    }

    private suspend fun loadPending(fromCallback: Boolean = false): PendingRedirect? {
        val store = pending ?: return null
        val data = store.read()?.let { Json.parseToJsonElement(it).jsonObject } ?: return null
        val purpose = data["flow"]?.jsonPrimitive?.content
        val record = PendingRedirect(
            RedirectPurpose.entries.firstOrNull { it.name == purpose } ?: return null,
            data["email"]?.jsonPrimitive?.content,
            data.getValue("verifier_digest").jsonPrimitive.content,
            data.getValue("sent").jsonPrimitive.long,
            data.getValue("expires").jsonPrimitive.long,
            data["return_to"]?.jsonPrimitive?.content,
            data["attempt_id"]?.jsonPrimitive?.content,
        )
        if (!fromCallback && (record.purpose == RedirectPurpose.GoogleStepUp && !record.matchesAttempt(stepUp.currentAttempt()?.id) ||
                !record.validAt(System.currentTimeMillis()))) {
            store.delete()
            sdk?.codeVerifierCache?.deleteCodeVerifier()
            if (record.google) mutableGoogle.compareAndSet(GoogleStatus.Waiting, GoogleStatus.Failed)
            return null
        }
        return record
    }

    private suspend fun restoreCooldown(): PendingRedirect? {
        val record = loadPending()
        if (record != null && !record.google) mutableNextEmail.value = maxOf(mutableNextEmail.value, record.sent + EmailCooldownMs)
        return record
    }

    private suspend fun clearPending(auth: Auth) {
        pending?.delete()
        auth.codeVerifierCache.deleteCodeVerifier()
        mutableGoogle.value = GoogleStatus.Idle
        mutableReturn.value = null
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

    private class Recovery(val bearer: String)

    private companion object {
        const val EmailCooldownMs = 60_000L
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
