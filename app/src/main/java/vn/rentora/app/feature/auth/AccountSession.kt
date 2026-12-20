package vn.rentora.app.feature.auth

import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.rentora.core.network.AuthObservation
import vn.rentora.core.network.IdentityFailure
import vn.rentora.core.network.IdentityGateway
import vn.rentora.core.network.IdentityResult
import vn.rentora.core.network.SessionReference
import vn.rentora.core.network.VerifiedIdentity

internal sealed interface AccountSession {
    data object Initializing : AccountSession
    data object Guest : AccountSession
    data object Ended : AccountSession
    data object Unavailable : AccountSession
    data object AccessDenied : AccountSession
    data object MissingProfile : AccountSession
    data object SigningOut : AccountSession
    data object SignOutFailed : AccountSession
    data class Restricted(val pendingDeletion: Boolean) : AccountSession
    data class Active(val authUserId: String, val identity: AccountIdentity) : AccountSession
}

internal class AccountIdentity(
    val accountId: String,
    val name: String,
    val phone: String?,
    val email: String?,
    val profileComplete: Boolean,
    val profileVersion: Long,
)

internal enum class ProfileSaveResult { Saved, InvalidInput, Conflict, Denied, Unavailable }

internal data class SessionSnapshot(
    val session: AccountSession = AccountSession.Initializing,
    val boundary: Int = 0,
)

/** Runs on a single dispatcher. Only an identity read bound to the current SDK session can open access. */
internal class AccountSessions(private val gateway: IdentityGateway, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(SessionSnapshot())
    val state = mutableState.asStateFlow()
    private val checks = MutableStateFlow(0)
    private var previousObservation: AuthObservation? = null
    private var reference: SessionReference? = null
    private var lastAccount: String? = null
    private var signingOut = false
    private var explicitlySignedOut = false

    init {
        scope.launch {
            combine(gateway.observations, checks) { auth, check -> auth to check }.collectLatest { (auth, check) ->
                if (signingOut) return@collectLatest
                val changed = previousObservation !== auth
                previousObservation = auth
                when (auth) {
                    AuthObservation.Starting -> dropAccess(AccountSession.Initializing)
                    AuthObservation.Guest -> dropAccess(AccountSession.Guest)
                    AuthObservation.Cleared -> dropAccess(
                        if (explicitlySignedOut) AccountSession.Guest else AccountSession.Ended,
                    )
                    AuthObservation.Unavailable -> dropAccess(AccountSession.Unavailable)
                    is AuthObservation.Present -> {
                        if (changed) {
                            if (reference != null &&
                                (!auth.continuation || reference?.authUserId != auth.reference.authUserId)
                            ) dropAccess(AccountSession.Initializing)
                            else setSession(AccountSession.Initializing)
                            explicitlySignedOut = false
                            reference = auth.reference
                        }
                        val result = gateway.readIdentity(auth.reference)
                        if (!signingOut && gateway.isCurrent(auth.reference) && checks.value == check) {
                            acceptIdentity(auth.reference, result)
                        }
                    }
                }
            }
        }
    }

    fun retry() {
        checks.update { it + 1 }
    }

    fun signOut() {
        if (signingOut && state.value.session != AccountSession.SignOutFailed) return
        signingOut = true
        explicitlySignedOut = true
        dropAccess(AccountSession.SigningOut, clearBoundary = true)
        scope.launch {
            when (gateway.signOut()) {
                is IdentityResult.Success -> {
                    signingOut = false
                    setSession(AccountSession.Guest)
                    retry()
                }
                is IdentityResult.Failure -> setSession(AccountSession.SignOutFailed)
            }
        }
    }

    suspend fun saveProfile(name: String, phone: String?): ProfileSaveResult {
        val active = state.value.session as? AccountSession.Active
            ?: return ProfileSaveResult.Denied
        val captured = reference ?: return ProfileSaveResult.Denied
        val boundary = state.value.boundary
        if (!gateway.isCurrent(captured)) return ProfileSaveResult.Denied
        val result = gateway.saveProfile(captured, name, phone, active.identity.profileVersion, UUID.randomUUID().toString())
        if (state.value.boundary != boundary || signingOut) {
            return ProfileSaveResult.Denied
        }
        return when (result) {
            is IdentityResult.Success -> ProfileSaveResult.Saved.also { retry() }
            is IdentityResult.Failure -> when (result.kind) {
                IdentityFailure.SessionRejected, IdentityFailure.Forbidden -> ProfileSaveResult.Denied.also { retry() }
                IdentityFailure.Conflict -> ProfileSaveResult.Conflict.also { retry() }
                IdentityFailure.InvalidInput -> ProfileSaveResult.InvalidInput
                IdentityFailure.Unavailable -> ProfileSaveResult.Unavailable
            }
        }
    }

    private fun acceptIdentity(ref: SessionReference, result: IdentityResult<VerifiedIdentity?>) {
        when (result) {
            is IdentityResult.Failure -> dropAccess(
                when (result.kind) {
                    IdentityFailure.SessionRejected -> AccountSession.Ended
                    IdentityFailure.Forbidden -> AccountSession.AccessDenied
                    else -> AccountSession.Unavailable
                },
                keepReference = true,
            )
            is IdentityResult.Success -> {
                val identity = result.value
                when (identity?.accountStatus) {
                    "active" -> {
                        if (lastAccount != null && lastAccount != identity.accountId) {
                            dropAccess(AccountSession.Initializing, keepReference = true)
                        }
                        lastAccount = identity.accountId
                        setSession(AccountSession.Active(ref.authUserId, AccountIdentity(
                            identity.accountId, identity.name, identity.phone, identity.email,
                            identity.profileComplete, identity.profileVersion,
                        )))
                    }
                    "restricted", "pending_deletion" -> dropAccess(
                        AccountSession.Restricted(identity.accountStatus == "pending_deletion"), keepReference = true,
                    )
                    null -> dropAccess(AccountSession.MissingProfile, keepReference = true)
                    else -> dropAccess(AccountSession.AccessDenied, keepReference = true)
                }
            }
        }
    }

    private fun dropAccess(next: AccountSession, keepReference: Boolean = false, clearBoundary: Boolean = false) {
        if (!keepReference) reference = null
        val boundary = state.value.boundary + if (lastAccount != null || clearBoundary) 1 else 0
        lastAccount = null
        mutableState.value = SessionSnapshot(next, boundary)
    }

    private fun setSession(next: AccountSession) {
        mutableState.update { it.copy(session = next) }
    }
}
