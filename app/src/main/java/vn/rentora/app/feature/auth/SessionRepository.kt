package vn.rentora.app.feature.auth

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import vn.rentora.core.network.SupabaseIdentity

@Singleton
internal class SessionRepository @Inject constructor(gateway: SupabaseIdentity) {
    val accounts = AccountSessions(gateway, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
}
