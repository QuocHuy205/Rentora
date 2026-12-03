package vn.rentora.app.foundation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseApp
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.rentora.core.network.BackendSessionState
import vn.rentora.core.network.SupabaseConnection

internal data class FoundationUiState(
    val session: BackendSessionState,
    val firebaseConfigured: Boolean,
    val authCheck: AuthCheck = AuthCheck.Idle,
)

internal enum class AuthCheck { Idle, Checking, Reachable, Failed }

@HiltViewModel
internal class FoundationViewModel @Inject constructor(
    private val supabase: SupabaseConnection,
    @ApplicationContext context: Context,
) : ViewModel() {
    private val firebaseConfigured = FirebaseApp.getApps(context).isNotEmpty()
    private val authCheck = MutableStateFlow(AuthCheck.Idle)

    val uiState: StateFlow<FoundationUiState> =
        combine(supabase.sessionState, authCheck) { session, check ->
            FoundationUiState(session = session, firebaseConfigured = firebaseConfigured, authCheck = check)
        }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = FoundationUiState(
                    session = supabase.initialState,
                    firebaseConfigured = firebaseConfigured,
                ),
            )

    fun checkSupabaseAuth() {
        if (authCheck.value == AuthCheck.Checking || supabase.initialState == BackendSessionState.Unconfigured) return
        authCheck.value = AuthCheck.Checking
        viewModelScope.launch {
            authCheck.value = if (supabase.checkAuthHealth()) AuthCheck.Reachable else AuthCheck.Failed
        }
    }
}
