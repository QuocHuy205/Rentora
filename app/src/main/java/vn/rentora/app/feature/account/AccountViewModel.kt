package vn.rentora.app.feature.account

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

internal class AccountViewModel : ViewModel() {
    private val state = MutableStateFlow(initialAccountState())
    val uiState = state.asStateFlow()

    fun saveProfile(name: String, phone: String, avatar: String?) {
        state.update { it.copy(name = name.trim(), phone = phone.trim(), avatar = avatar) }
    }

    fun setNotice(notice: AccountNotice, enabled: Boolean) {
        state.update {
            it.copy(
                enabledNotices = if (enabled) it.enabledNotices + notice else it.enabledNotices - notice,
            )
        }
    }

    fun clearMockSession() {
        state.value = initialAccountState()
    }
}
