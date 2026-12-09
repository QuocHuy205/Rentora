package vn.rentora.app.feature.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class AccountNotice { Messages, Appointments, Invoices, Maintenance }

internal data class AccountUiState(
    val name: String = "",
    val phone: String = "",
    val email: String = "",
    val avatar: String? = null,
    val enabledNotices: Set<AccountNotice> = AccountNotice.entries.toSet(),
)

internal class AccountViewModel(private val savedState: SavedStateHandle) : ViewModel() {
    private val initial = initialAccountState()
    private val state = MutableStateFlow(
        initial.copy(
            name = savedState.get<String>(ProfileName) ?: initial.name,
            phone = savedState.get<String>(ProfilePhone) ?: initial.phone,
            enabledNotices = savedState.get<ArrayList<String>>(EnabledNotices)?.let { names ->
                AccountNotice.entries.filter { it.name in names }.toSet()
            } ?: initial.enabledNotices,
        ),
    )
    val uiState = state.asStateFlow()

    fun saveProfile(name: String, phone: String, avatar: String?) {
        val savedName = name.trim()
        val savedPhone = phone.trim()
        savedState[ProfileName] = savedName
        savedState[ProfilePhone] = savedPhone
        state.update { it.copy(name = savedName, phone = savedPhone, avatar = avatar) }
    }

    fun setNotice(notice: AccountNotice, enabled: Boolean) {
        val current = state.value.enabledNotices
        val notices = if (enabled) current + notice else current - notice
        savedState[EnabledNotices] = ArrayList(notices.map(AccountNotice::name))
        state.update { it.copy(enabledNotices = notices) }
    }

    fun clearMockSession() {
        savedState.remove<String>(ProfileName)
        savedState.remove<String>(ProfilePhone)
        savedState.remove<ArrayList<String>>(EnabledNotices)
        state.value = initial
    }

    private companion object {
        const val ProfileName = "rentora.mock.profile.name"
        const val ProfilePhone = "rentora.mock.profile.phone"
        const val EnabledNotices = "rentora.mock.notice.enabled"
    }
}
