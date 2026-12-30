package vn.rentora.core.network

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.status.SessionSource
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.exceptions.RestException
import io.ktor.client.request.bearerAuth
import io.ktor.http.HttpMethod
import kotlin.time.Clock
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/** A request handle. Callers cannot read or supply a bearer token. */
interface SessionReference {
    val authUserId: String
}

sealed interface AuthObservation {
    data object Starting : AuthObservation
    data object Guest : AuthObservation
    data object Cleared : AuthObservation
    data object Unavailable : AuthObservation
    data class Present(val reference: SessionReference, val continuation: Boolean) : AuthObservation
}

class VerifiedIdentity(
    val accountId: String,
    val accountStatus: String,
    val name: String,
    val phone: String?,
    val email: String?,
    val profileComplete: Boolean,
    val profileVersion: Long,
    val accountVersion: Long = 1,
    val avatarId: String? = null,
    val googleLinked: Boolean = false,
)

enum class IdentityFailure { SessionRejected, Forbidden, Conflict, InvalidInput, StepUp, Unavailable }

sealed interface IdentityResult<out T> {
    data class Success<T>(val value: T) : IdentityResult<T>
    data class Failure(val kind: IdentityFailure) : IdentityResult<Nothing>
}

interface IdentityGateway {
    val observations: Flow<AuthObservation>
    fun isCurrent(reference: SessionReference): Boolean
    suspend fun readIdentity(reference: SessionReference): IdentityResult<VerifiedIdentity?>
    suspend fun saveProfile(
        reference: SessionReference,
        name: String,
        phone: String?,
        version: Long,
        requestId: String,
    ): IdentityResult<Unit>
    suspend fun readAvatar(reference: SessionReference, asset: String): IdentityResult<ByteArray>
    suspend fun uploadAvatar(reference: SessionReference, photo: AvatarUpload, version: Long, progress: (AvatarStage) -> Unit): IdentityResult<Unit>
    suspend fun requestDeletion(reference: SessionReference, version: Long, requestId: String): IdentityResult<Unit>
    suspend fun changePassword(reference: SessionReference, password: String): IdentityResult<Unit>
    fun discardStepUp()
    suspend fun recoverRefresh()
    suspend fun signOut(rejectedSession: SessionReference? = null): IdentityResult<Unit>
}

class SupabaseIdentity @Inject constructor(
    connection: SupabaseConnection,
    configuration: NetworkConfiguration,
    private val stepUp: AccountStepUp,
) : IdentityGateway {
    private val client = connection.client
    private val config = configuration as? NetworkConfiguration.Supabase
    private val auth = client?.auth
    private val logout = Mutex()
    private val endpoint get() = checkNotNull(config).endpoint.trimEnd('/')

    override val observations = auth?.sessionStatus?.map { status ->
        when (status) {
            SessionStatus.Initializing -> AuthObservation.Starting
            is SessionStatus.NotAuthenticated -> if (status.isSignOut) AuthObservation.Cleared else AuthObservation.Guest
            is SessionStatus.RefreshFailure -> AuthObservation.Unavailable
            is SessionStatus.Authenticated -> status.session.user?.id?.let { id ->
                val continuation = status.source is SessionSource.Refresh ||
                    status.source is SessionSource.UserChanged || status.source is SessionSource.UserIdentitiesChanged
                AuthObservation.Present(SupabaseSession(id, status.session), continuation)
            } ?: AuthObservation.Cleared
        }
    } ?: flowOf(AuthObservation.Guest)

    override fun isCurrent(reference: SessionReference): Boolean =
        reference is SupabaseSession && (auth?.sessionStatus?.value as? SessionStatus.Authenticated)
            ?.session === reference.session

    override suspend fun readIdentity(reference: SessionReference): IdentityResult<VerifiedIdentity?> =
        withSession(reference) { session ->
            if (session.expiresAt <= Clock.System.now()) {
                logout.withLock {
                    if (isCurrent(reference)) checkNotNull(auth).refreshCurrentSession()
                }
                return@withSession rejected
            }
            val user = checkNotNull(auth).retrieveUser(session.accessToken)
            if (user.id != reference.authUserId) return@withSession rejected
            val response = checkNotNull(client).httpClient.get(checkNotNull(config).restUrl("me")) {
                bearerAuth(session.accessToken)
                header("Accept-Profile", "api")
            }
            if (response.status.value != 200) return@withSession identityFailure(response.status.value)
            val rows = Json.parseToJsonElement(response.bodyAsText()).jsonArray
            if (rows.isEmpty()) return@withSession IdentityResult.Success(null)
            val row = rows.single().jsonObject
            IdentityResult.Success(
                VerifiedIdentity(
                    accountId = row.getValue("account_id").jsonPrimitive.content,
                    accountStatus = row.getValue("status").jsonPrimitive.content,
                    name = row.getValue("display_name").jsonPrimitive.content,
                    phone = row.getValue("phone_e164").jsonPrimitive.contentOrNull,
                    email = user.email,
                    profileComplete = row.getValue("profile_status").jsonPrimitive.content == "complete",
                    profileVersion = row.getValue("profile_version").jsonPrimitive.long,
                    accountVersion = row.getValue("account_version").jsonPrimitive.long,
                    avatarId = row["avatar_asset_id"]?.jsonPrimitive?.contentOrNull,
                    googleLinked = user.identities.orEmpty().any { it.provider == "google" },
                ),
            )
        }

    override suspend fun saveProfile(
        reference: SessionReference,
        name: String,
        phone: String?,
        version: Long,
        requestId: String,
    ): IdentityResult<Unit> = withSession(reference) { session ->
        val response = checkNotNull(client).httpClient.post(checkNotNull(config).restUrl("rpc/upsert_profile")) {
            bearerAuth(session.accessToken)
            header("Content-Profile", "api")
            header("Accept-Profile", "api")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_display_name", name)
                put("p_phone_e164", phone?.let(::JsonPrimitive) ?: JsonNull)
                put("p_expected_version", version)
                put("p_idempotency_key", requestId)
            }.toString())
        }
        if (response.status.value == 200) IdentityResult.Success(Unit) else identityFailure(response.status.value)
    }

    override suspend fun recoverRefresh() {
        val sdk = auth ?: return
        if (sdk.sessionStatus.value !is SessionStatus.RefreshFailure || !logout.tryLock()) return
        try {
            val persisted = sdk.sessionManager.loadSession()
            if (sdk.sessionStatus.value is SessionStatus.RefreshFailure) {
                sdk.importSession(persisted, source = SessionSource.Storage)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Continue to deny private access. Explicit local logout remains available.
        } finally {
            logout.unlock()
        }
    }

    override fun discardStepUp() = stepUp.clear()

    override suspend fun readAvatar(reference: SessionReference, asset: String) =
        withSession(reference) { session ->
            ProfileMedia(checkNotNull(client), endpoint, session.accessToken) { isCurrent(reference) }.read(asset)
        }

    override suspend fun uploadAvatar(
        reference: SessionReference, photo: AvatarUpload, version: Long, progress: (AvatarStage) -> Unit,
    ) = withSession(reference) { session ->
        ProfileMedia(checkNotNull(client), endpoint, session.accessToken) { isCurrent(reference) }
            .upload(photo, version, progress)
    }

    override suspend fun requestDeletion(
        reference: SessionReference, version: Long, requestId: String,
    ): IdentityResult<Unit> = withSession(reference) { session ->
        stepUp.useOnce(session) { proof ->
            if (proof != null) {
                val live = readIdentity(reference)
                if (live is IdentityResult.Failure) return@useOnce live
                if ((live as IdentityResult.Success).value?.accountStatus != "active" || !isCurrent(reference)) {
                    return@useOnce rejected
                }
            }
            val result = checkNotNull(client).accountRpc(endpoint, proof ?: session.accessToken,
                "request_account_deletion", buildJsonObject {
                    put("p_confirm", true)
                    put("p_expected_version", version)
                    put("p_idempotency_key", requestId)
                })
            val body = result.json()
            if (result.status.value != 200) identityFailure(result.status.value, body["message"]?.jsonPrimitive?.content)
            else if (body.field("status") == "pending_deletion") IdentityResult.Success(Unit)
            else identityFailure(503)
        }
    }

    override suspend fun changePassword(
        reference: SessionReference, password: String,
    ): IdentityResult<Unit> = withSession(reference) { session ->
        stepUp.useOnce(session) { proof ->
            if (proof == null) return@useOnce IdentityResult.Failure(IdentityFailure.StepUp)
            val live = readIdentity(reference)
            if (live is IdentityResult.Failure) return@useOnce live
            if ((live as IdentityResult.Success).value?.accountStatus != "active" || !isCurrent(reference)) {
                return@useOnce rejected
            }
            val response = checkNotNull(client).httpClient.request("$endpoint/auth/v1/user") {
                method = HttpMethod.Put
                bearerAuth(proof)
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("password", password) }.toString())
            }
            if (response.status.value == 200) IdentityResult.Success(Unit)
            else identityFailure(response.status.value)
        }
    }

    override suspend fun signOut(rejectedSession: SessionReference?): IdentityResult<Unit> = logout.withLock {
        // A rejection from a previous request must never sign out a newer session.
        if (rejectedSession != null && !isCurrent(rejectedSession)) return@withLock IdentityResult.Success(Unit)
        discardStepUp()
        val sdk = auth ?: return@withLock IdentityResult.Success(Unit)
        val token = (sdk.sessionStatus.value as? SessionStatus.Authenticated)?.session?.accessToken
        sdk.stopAutoRefreshForCurrentSession()
        try {
            sdk.clearSession()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock IdentityResult.Failure(IdentityFailure.Unavailable)
        }
        if (token != null && rejectedSession == null) {
            try {
                val endpoint = checkNotNull(config).endpoint.trimEnd('/')
                checkNotNull(client).httpClient.post("$endpoint/auth/v1/logout?scope=local") {
                    bearerAuth(token)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The encrypted local session was already removed.
            }
        }
        IdentityResult.Success(Unit)
    }

    private suspend fun <T> withSession(
        reference: SessionReference,
        command: suspend (UserSession) -> IdentityResult<T>,
    ): IdentityResult<T> {
        if (reference !is SupabaseSession || !isCurrent(reference)) return rejected
        return try {
            command(reference.session)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AuthRestException) {
            when (error.errorCode) {
                AuthErrorCode.SessionNotFound, AuthErrorCode.SessionExpired -> rejected
                else -> identityFailure(error.statusCode)
            }
        } catch (error: RestException) {
            identityFailure(error.statusCode)
        } catch (_: Exception) {
            IdentityResult.Failure(IdentityFailure.Unavailable)
        }
    }

    internal class SupabaseSession(override val authUserId: String, val session: UserSession) : SessionReference

    private companion object {
        val rejected = IdentityResult.Failure(IdentityFailure.SessionRejected)

        fun NetworkConfiguration.Supabase.restUrl(path: String) = "${endpoint.trimEnd('/')}/rest/v1/$path"

    }
}
