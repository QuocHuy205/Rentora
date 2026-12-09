package vn.rentora.app.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import vn.rentora.app.BuildConfig
import vn.rentora.app.feature.auth.MockEmailVerification

internal enum class ThemePreference { System, Light, Dark }

internal data class AppUiState(
    val signedIn: Boolean = false,
    val hostMode: Boolean = false,
    val theme: ThemePreference = ThemePreference.System,
)

@HiltViewModel
internal class RentoraAppViewModel @Inject constructor(private val savedState: SavedStateHandle) : ViewModel() {
    val mockEmailVerification = MockEmailVerification(savedState)
    private val signedIn = savedState.getStateFlow("rentora.mock.signedIn", false)
    private val hostMode = savedState.getStateFlow("rentora.mock.hostMode", false)
    private val theme = savedState.getStateFlow("rentora.theme", ThemePreference.System.name)

    val uiState: StateFlow<AppUiState> = combine(signedIn, hostMode, theme) { signIn, host, theme ->
        AppUiState(BuildConfig.DEBUG && signIn, BuildConfig.DEBUG && signIn && host, themePreference(theme))
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppUiState(BuildConfig.DEBUG && signedIn.value, BuildConfig.DEBUG && signedIn.value && hostMode.value, themePreference(theme.value)),
    )

    fun completeMockSignIn() {
        if (BuildConfig.DEBUG) savedState["rentora.mock.signedIn"] = true
    }

    fun signOut() {
        savedState["rentora.mock.signedIn"] = false
        savedState["rentora.mock.hostMode"] = false
    }

    fun switchMode() {
        if (BuildConfig.DEBUG && signedIn.value) savedState["rentora.mock.hostMode"] = !hostMode.value
    }

    fun setTheme(theme: ThemePreference) {
        savedState["rentora.theme"] = theme.name
    }
}

private fun themePreference(value: String): ThemePreference =
    ThemePreference.entries.firstOrNull { it.name == value } ?: ThemePreference.System
