package vn.rentora.core.network

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.annotations.SupabaseInternal
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.CodeVerifierCache
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.NoSessionFoundException
import io.github.jan.supabase.auth.status.RefreshFailureCause
import io.github.jan.supabase.auth.status.SessionSource
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.logging.LogLevel
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.http.HttpStatusCode
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

enum class BackendSessionState {
    Unconfigured,
    Initializing,
    SignedOut,
    SignedIn,
    Unavailable,
}

@Singleton
class SupabaseConnection @Inject internal constructor(
    @ApplicationContext context: Context,
    configuration: NetworkConfiguration,
) {
    private val authHealthUrl = (configuration as? NetworkConfiguration.Supabase)
        ?.let { "${it.endpoint.trimEnd('/')}/auth/v1/health" }

    internal val client = when (configuration) {
        NetworkConfiguration.Disabled -> null
        is NetworkConfiguration.Supabase -> createSupabaseClient(
            supabaseUrl = configuration.endpoint,
            supabaseKey = configuration.publishableKey,
        ) {
            defaultLogLevel = LogLevel.NONE
            requestTimeout = 20.seconds
            httpEngine = OkHttp.create {
                config {
                    connectTimeout(10, TimeUnit.SECONDS)
                }
            }
            install(Auth) {
                flowType = FlowType.PKCE
                autoLoadFromStorage = false
                sessionManager = KeystoreSessionManager(context, configuration.endpoint)
                val verifier = KeystoreAuthFile(context, configuration.endpoint, "pkce")
                codeVerifierCache = object : CodeVerifierCache {
                    override suspend fun saveCodeVerifier(codeVerifier: String) = verifier.write(codeVerifier)
                    override suspend fun loadCodeVerifier() = verifier.read()
                    override suspend fun deleteCodeVerifier() = verifier.delete()
                }
            }
        }.also { restoreSession(it.auth) }
    }

    val initialState = if (client == null) BackendSessionState.Unconfigured else BackendSessionState.Initializing

    val sessionState: Flow<BackendSessionState> =
        client?.auth?.sessionStatus?.map(SessionStatus::toBackendState) ?: flowOf(initialState)

    @OptIn(SupabaseInternal::class)
    private fun restoreSession(auth: Auth) {
        auth.authScope.launch {
            try {
                auth.importSession(auth.sessionManager.loadSession(), source = SessionSource.Storage)
            } catch (_: NoSessionFoundException) {
                // Auth 3.9.0 leaves an empty store in Initializing. Preserve the PKCE verifier.
                auth.setSessionStatus(SessionStatus.NotAuthenticated())
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                // The SDK's unavailable state also covers a local failure before refresh starts.
                auth.setSessionStatus(SessionStatus.RefreshFailure(RefreshFailureCause.NetworkError(failure)))
            }
        }
    }

    suspend fun checkAuthHealth(): Boolean {
        val configuredClient = client ?: return false
        val url = checkNotNull(authHealthUrl)
        return try {
            configuredClient.httpClient.request(url) {}.status == HttpStatusCode.OK
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Only the outcome crosses the transport boundary.
            false
        }
    }
}

internal fun SessionStatus.toBackendState(): BackendSessionState = when (this) {
    SessionStatus.Initializing -> BackendSessionState.Initializing
    is SessionStatus.Authenticated -> BackendSessionState.SignedIn
    is SessionStatus.NotAuthenticated -> BackendSessionState.SignedOut
    is SessionStatus.RefreshFailure -> BackendSessionState.Unavailable
}
