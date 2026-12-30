package vn.rentora.app.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import vn.rentora.app.feature.auth.AccountIdentity
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.auth.AccountSessions
import vn.rentora.app.feature.auth.ProfileSaveResult
import vn.rentora.core.network.AvatarStage
import vn.rentora.core.network.AvatarUpload
import vn.rentora.core.network.SupabaseInteractiveAuth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class AccountNotice { Messages, Appointments, Invoices, Maintenance }

internal data class AccountUiState(
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val avatar: String? = null,
    val identity: AccountIdentity? = null,
    val enabledNotices: Set<AccountNotice> = AccountNotice.entries.toSet(),
)

internal data class AvatarState(val stage: AvatarStage? = null, val error: ProfileSaveResult? = null)

internal class AccountViewModel(
    private val savedState: SavedStateHandle?,
    private val accounts: AccountSessions?,
    private val interactive: SupabaseInteractiveAuth?,
) : ViewModel() {
    constructor(savedState: SavedStateHandle) : this(savedState, null, null)

    private val upload = MutableStateFlow(AvatarState())
    val avatarState = upload.asStateFlow()
    private var photo: AvatarUpload? = null
    private var uploading: Job? = null
    private val deletionKey = UUID.randomUUID().toString()
    val verification get() = checkNotNull(interactive).stepUp.state

    private fun active(identity: AccountIdentity) =
        (accounts?.state?.value?.session as? AccountSession.Active)?.takeIf { it.identity.accountId == identity.accountId }

    fun refreshProfile() = accounts?.retry()
    suspend fun readAvatar(identity: AccountIdentity) = accounts?.readAvatar(identity)

    suspend fun saveVerified(identity: AccountIdentity, name: String, phone: String?, key: String) =
        checkNotNull(accounts).saveProfile(name, phone, identity, key)

    fun uploadPhoto(identity: AccountIdentity, newPhoto: AvatarUpload? = null) {
        if (uploading?.isActive == true || active(identity) == null) return
        val image = newPhoto ?: photo ?: return
        photo = image
        uploading = viewModelScope.launch {
            upload.value = AvatarState(AvatarStage.Preparing)
            val result = checkNotNull(accounts).uploadAvatar(identity, image) { upload.value = AvatarState(it) }
            if (result != ProfileSaveResult.Unavailable) photo = null
            upload.value = AvatarState(error = result.takeUnless { it == ProfileSaveResult.Saved })
        }
    }

    fun cancelUpload() {
        uploading?.cancel()
        photo = null
        upload.value = AvatarState()
        accounts?.retry()
    }

    suspend fun verify(identity: AccountIdentity, password: String) {
        val current = active(identity) ?: return
        checkNotNull(interactive).stepUp.verifyPassword(current.authUserId, password)
    }

    suspend fun verifyGoogle(identity: AccountIdentity) {
        val current = active(identity) ?: return
        checkNotNull(interactive).startGoogleStepUp(current.authUserId)
    }

    fun cancelVerification() = interactive?.stepUp?.clear()

    suspend fun delete(identity: AccountIdentity, confirmed: Boolean) =
        checkNotNull(accounts).requestDeletion(identity, confirmed, deletionKey)

    suspend fun changePassword(identity: AccountIdentity, password: String) =
        checkNotNull(accounts).changePassword(identity, password)

    override fun onCleared() {
        photo = null
        cancelVerification()
    }

    private val initial = if (accounts == null) initialAccountState() else AccountUiState(enabledNotices = emptySet())
    private val state = MutableStateFlow(
        initial.copy(
            name = savedState?.get<String>(ProfileName) ?: initial.name,
            phone = savedState?.get<String>(ProfilePhone) ?: initial.phone,
            enabledNotices = savedState?.get<ArrayList<String>>(EnabledNotices)?.let { names ->
                AccountNotice.entries.filter { it.name in names }.toSet()
            } ?: initial.enabledNotices,
        ),
    )
    val uiState = state.asStateFlow()

    fun saveProfile(name: String, phone: String, avatar: String?) {
        val savedName = name.trim()
        val savedPhone = phone.trim()
        savedState?.set(ProfileName, savedName)
        savedState?.set(ProfilePhone, savedPhone)
        state.update { it.copy(name = savedName, phone = savedPhone, avatar = avatar) }
    }

    fun setNotice(notice: AccountNotice, enabled: Boolean) {
        val current = state.value.enabledNotices
        val notices = if (enabled) current + notice else current - notice
        savedState?.set(EnabledNotices, ArrayList(notices.map(AccountNotice::name)))
        state.update { it.copy(enabledNotices = notices) }
    }

    fun clearMockSession() {
        savedState?.remove<String>(ProfileName)
        savedState?.remove<String>(ProfilePhone)
        savedState?.remove<ArrayList<String>>(EnabledNotices)
        state.value = initial
    }

    private companion object {
        const val ProfileName = "rentora.mock.profile.name"
        const val ProfilePhone = "rentora.mock.profile.phone"
        const val EnabledNotices = "rentora.mock.notice.enabled"
    }
}
