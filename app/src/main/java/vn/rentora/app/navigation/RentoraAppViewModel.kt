package vn.rentora.app.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import vn.rentora.app.feature.management.data.DevManagement
import vn.rentora.app.feature.management.data.SelectedMedia
import vn.rentora.app.data.AccountScope
import vn.rentora.core.network.SupabaseDataApi
import vn.rentora.app.feature.marketplace.data.DevMarketplace
import vn.rentora.app.feature.marketplace.data.RoomPublicCache
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.rentora.app.BuildConfig
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.account.AccountViewModel
import vn.rentora.app.feature.auth.MockEmailVerification
import vn.rentora.app.feature.auth.SessionRepository
import vn.rentora.app.feature.marketplace.presentation.MarketplaceViewModel
import vn.rentora.core.network.SupabaseInteractiveAuth

internal enum class ThemePreference { System, Light, Dark }

internal data class AppUiState(
    val signedIn: Boolean = false,
    val hostMode: Boolean = false,
    val theme: ThemePreference = ThemePreference.System,
    val session: AccountSession = AccountSession.Guest,
    val sessionBoundary: Int = 0,
)

@HiltViewModel
internal class RentoraAppViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val sessions: SessionRepository,
    private val backend: SupabaseDataApi,
    private val cache: RoomPublicCache,
    private val mediaFiles: SelectedMedia,
    val interactiveAuth: SupabaseInteractiveAuth,
) : ViewModel() {
    val mockEmailVerification = MockEmailVerification(savedState)
    private val signedIn = savedState.getStateFlow("rentora.mock.signedIn", false)
    private val hostMode = savedState.getStateFlow("rentora.mock.hostMode", false)
    private val theme = savedState.getStateFlow("rentora.theme", ThemePreference.System.name)

    val mockUiState: StateFlow<AppUiState> = combine(signedIn, hostMode, theme) { signIn, host, theme ->
        AppUiState(BuildConfig.DEBUG && signIn, BuildConfig.DEBUG && signIn && host, themePreference(theme))
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppUiState(BuildConfig.DEBUG && signedIn.value, BuildConfig.DEBUG && signedIn.value && hostMode.value, themePreference(theme.value)),
    )

    private val hostModeForBoundary = MutableStateFlow<Int?>(null)
    val uiState: StateFlow<AppUiState> = combine(sessions.accounts.state, hostModeForBoundary, theme) { snapshot, host, preference ->
        AppUiState(
            signedIn = snapshot.session is AccountSession.Active,
            hostMode = snapshot.session is AccountSession.Active && host == snapshot.boundary,
            theme = themePreference(preference),
            session = snapshot.session,
            sessionBoundary = snapshot.boundary,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppUiState(session = AccountSession.Initializing))

    fun createMarketplaceViewModel() = MarketplaceViewModel(
        DevMarketplace(backend, AccountScope(sessions.accounts), cache), SavedStateHandle(),
    )

    fun managementData() = DevManagement(backend, AccountScope(sessions.accounts), mediaFiles)

    fun retrySession() = sessions.accounts.retry()

    fun restoreEmailRecovery() {
        viewModelScope.launch { interactiveAuth.restoreRecovery() }
    }

    fun cancelEmailRecovery() {
        viewModelScope.launch { interactiveAuth.cancelRecovery() }
    }

    fun createAccountModel() = AccountViewModel(null, sessions.accounts, interactiveAuth)

    fun completeMockSignIn() {
        if (BuildConfig.DEBUG) savedState["rentora.mock.signedIn"] = true
    }

    fun signOut(mock: Boolean) {
        if (!mock) {
            interactiveAuth.googleReturn.value?.let(interactiveAuth::consumeReturn)
            sessions.accounts.signOut()
            return
        }
        savedState["rentora.mock.signedIn"] = false
        savedState["rentora.mock.hostMode"] = false
    }

    fun switchMode(mock: Boolean) {
        if (mock) {
            if (BuildConfig.DEBUG && signedIn.value) savedState["rentora.mock.hostMode"] = !hostMode.value
        } else {
            val snapshot = sessions.accounts.state.value
            if (snapshot.session is AccountSession.Active) {
                hostModeForBoundary.value = snapshot.boundary.takeUnless { it == hostModeForBoundary.value }
            }
        }
    }

    fun setTheme(theme: ThemePreference) {
        savedState["rentora.theme"] = theme.name
    }
}

private fun themePreference(value: String): ThemePreference =
    ThemePreference.entries.firstOrNull { it.name == value } ?: ThemePreference.System
