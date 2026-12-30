package vn.rentora.app.feature.auth

import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import vn.rentora.core.network.AvatarStage
import vn.rentora.core.network.AvatarUpload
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
    val accountVersion: Long = 1,
    val avatarId: String? = null,
    val googleLinked: Boolean = false,
)

internal enum class ProfileSaveResult { Saved, InvalidInput, Conflict, Denied, StepUp, Busy, Unavailable }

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
    private var writes = Mutex()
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
                            if (reference != null) gateway.discardStepUp()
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
                            if (result is IdentityResult.Failure && result.kind == IdentityFailure.SessionRejected &&
                                gateway.signOut(auth.reference) is IdentityResult.Failure && gateway.isCurrent(auth.reference)
                            ) setSession(AccountSession.SignOutFailed)
                        }
                    }
                }
            }
        }
    }

    fun retry() {
        if (state.value.session == AccountSession.Unavailable) scope.launch { gateway.recoverRefresh() }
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

    suspend fun saveProfile(
        name: String, phone: String?, expected: AccountIdentity? = null, key: String = UUID.randomUUID().toString(),
    ): ProfileSaveResult {
        val trimmed = name.trim()
        if (trimmed.codePointCount(0, trimmed.length) !in 1..100 ||
            (phone != null && !Regex("^\\+[1-9][0-9]{7,14}$").matches(phone))
        ) return ProfileSaveResult.InvalidInput
        return write(expected) { captured, profile ->
            gateway.saveProfile(captured, trimmed, phone, profile.profileVersion, key)
        }
    }

    suspend fun readAvatar(profile: AccountIdentity): ByteArray? {
        val captured = reference ?: return null
        val asset = profile.avatarId ?: return null
        if (!owns(captured, profile)) return null
        val result = gateway.readAvatar(captured, asset)
        if (!owns(captured, profile) || currentIdentity()?.avatarId != asset) return null
        if (result is IdentityResult.Failure && result.kind == IdentityFailure.SessionRejected) retry()
        return (result as? IdentityResult.Success)?.value
    }

    suspend fun uploadAvatar(profile: AccountIdentity, photo: AvatarUpload, progress: (AvatarStage) -> Unit) =
        write(profile) { captured, _ ->
            gateway.uploadAvatar(captured, photo, profile.profileVersion) { stage ->
                if (owns(captured, profile)) progress(stage)
            }
        }

    suspend fun requestDeletion(profile: AccountIdentity, confirmed: Boolean, key: String): ProfileSaveResult {
        if (!confirmed) return ProfileSaveResult.InvalidInput
        return confirmedCommand(profile) { captured, _ ->
            gateway.requestDeletion(captured, profile.accountVersion, key)
        }
    }

    suspend fun changePassword(profile: AccountIdentity, password: String): ProfileSaveResult {
        if (authPasswordError(AuthPage.NewPassword, password) != null) return ProfileSaveResult.InvalidInput
        return confirmedCommand(profile, passwordChange = true) { captured, _ ->
            gateway.changePassword(captured, password)
        }
    }

    private fun currentIdentity() = (state.value.session as? AccountSession.Active)?.identity

    fun currentReference(accountId: String): SessionReference? =
        reference?.takeIf { !signingOut && currentIdentity()?.accountId == accountId && gateway.isCurrent(it) }

    // Once confirmed, a server-side change may commit even if the screen disappears.
    // Apply its result in the session scope, bound to the exact session that submitted it.
    private suspend fun confirmedCommand(
        profile: AccountIdentity,
        passwordChange: Boolean = false,
        action: suspend (SessionReference, AccountIdentity) -> IdentityResult<Unit>,
    ): ProfileSaveResult {
        currentCoroutineContext().ensureActive()
        val captured = reference ?: return ProfileSaveResult.Denied
        return scope.async {
            if (!owns(captured, profile)) return@async ProfileSaveResult.Denied
            write(profile, accountCommand = true, passwordChange = passwordChange, action = action)
        }.await()
    }

    private fun owns(captured: SessionReference, profile: AccountIdentity) =
        !signingOut && reference === captured && gateway.isCurrent(captured) &&
            currentIdentity()?.accountId == profile.accountId

    private suspend fun write(
        expected: AccountIdentity?,
        accountCommand: Boolean = false,
        passwordChange: Boolean = false,
        action: suspend (SessionReference, AccountIdentity) -> IdentityResult<Unit>,
    ): ProfileSaveResult {
        val identity = currentIdentity() ?: return ProfileSaveResult.Denied
        val captured = reference ?: return ProfileSaveResult.Denied
        val profile = expected ?: identity
        if (!owns(captured, profile)) return ProfileSaveResult.Denied
        if (if (accountCommand) identity.accountVersion != profile.accountVersion
            else identity.profileVersion != profile.profileVersion
        ) return ProfileSaveResult.Conflict
        val guard = writes
        if (!guard.tryLock()) return ProfileSaveResult.Busy
        try {
            val result = action(captured, profile)
            if (guard !== writes || !owns(captured, profile)) return ProfileSaveResult.Denied
            return when (result) {
                is IdentityResult.Success -> {
                    when {
                        passwordChange -> signOut()
                        accountCommand -> {
                            // Close private UI immediately, even if the following identity read fails.
                            dropAccess(AccountSession.Restricted(true), keepReference = true)
                            retry()
                        }
                        else -> retry()
                    }
                    ProfileSaveResult.Saved
                }
                is IdentityResult.Failure -> when (result.kind) {
                    IdentityFailure.SessionRejected, IdentityFailure.Forbidden -> ProfileSaveResult.Denied.also { retry() }
                    IdentityFailure.Conflict -> ProfileSaveResult.Conflict.also { retry() }
                    IdentityFailure.InvalidInput -> ProfileSaveResult.InvalidInput
                    IdentityFailure.StepUp -> ProfileSaveResult.StepUp
                    IdentityFailure.Unavailable -> ProfileSaveResult.Unavailable
                }
            }
        } finally {
            guard.unlock()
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
                            identity.accountVersion, identity.avatarId, identity.googleLinked,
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
        gateway.discardStepUp()
        writes = Mutex()
        if (!keepReference) reference = null
        val boundary = state.value.boundary + if (lastAccount != null || clearBoundary) 1 else 0
        lastAccount = null
        mutableState.value = SessionSnapshot(next, boundary)
    }

    private fun setSession(next: AccountSession) {
        mutableState.update { it.copy(session = next) }
    }
}
