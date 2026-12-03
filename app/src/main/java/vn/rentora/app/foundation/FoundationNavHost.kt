package vn.rentora.app.foundation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.network.BackendSessionState

private const val OverviewRoute = "foundation/overview"
private const val ServicesRoute = "foundation/services"

@Composable
internal fun FoundationNavHost(model: FoundationViewModel = viewModel()) {
    val state by model.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = OverviewRoute) {
        composable(OverviewRoute) {
            FoundationScreen {
                Text(stringResource(R.string.foundation_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.foundation_description))
                Text(stringResource(state.session.label))
                Button(onClick = { navController.navigate(ServicesRoute) { launchSingleTop = true } }) {
                    Text(stringResource(R.string.foundation_open_services))
                }
            }
        }
        composable(ServicesRoute) {
            FoundationScreen {
                Text(stringResource(R.string.foundation_services_title), style = MaterialTheme.typography.headlineMedium)
                ServiceStatus(stringResource(R.string.foundation_supabase_label), stringResource(state.session.label))
                if (state.session != BackendSessionState.Unconfigured) {
                    val checkMessage = when (state.authCheck) {
                        AuthCheck.Idle -> null
                        AuthCheck.Checking -> R.string.foundation_supabase_checking
                        AuthCheck.Reachable -> R.string.foundation_supabase_reachable
                        AuthCheck.Failed -> R.string.foundation_supabase_unreachable
                    }
                    checkMessage?.let { Text(stringResource(it)) }
                    Button(
                        enabled = state.authCheck != AuthCheck.Checking,
                        onClick = model::checkSupabaseAuth,
                    ) {
                        Text(stringResource(R.string.foundation_supabase_check))
                    }
                }
                val firebaseStatus = if (state.firebaseConfigured) {
                    R.string.foundation_firebase_configured
                } else {
                    R.string.foundation_firebase_unconfigured
                }
                ServiceStatus(stringResource(R.string.foundation_firebase_label), stringResource(firebaseStatus))
                TextButton(onClick = { navController.popBackStack() }) {
                    Text(stringResource(R.string.foundation_back))
                }
            }
        }
    }
}

@Composable
private fun FoundationScreen(content: @Composable () -> Unit) {
    Scaffold { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .verticalScroll(rememberScrollState())
                .padding(RentoraSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(RentoraSpacing.content),
        ) {
            content()
        }
    }
}

@Composable
private fun ServiceStatus(name: String, status: String) {
    Column {
        Text(name, style = MaterialTheme.typography.titleMedium)
        Text(status)
    }
}

private val BackendSessionState.label: Int
    get() = when (this) {
        BackendSessionState.Unconfigured -> R.string.foundation_supabase_unconfigured
        BackendSessionState.Initializing -> R.string.foundation_supabase_initializing
        BackendSessionState.SignedOut -> R.string.foundation_supabase_signed_out
        BackendSessionState.SignedIn -> R.string.foundation_supabase_signed_in
        BackendSessionState.Unavailable -> R.string.foundation_supabase_session_unavailable
    }
