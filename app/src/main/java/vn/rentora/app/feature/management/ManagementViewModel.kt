package vn.rentora.app.feature.management

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

interface ManagementRepository {
    val state: Flow<ManagementUiState>

    fun snapshot(): ManagementUiState

    suspend fun refresh()

    suspend fun apply(action: ManagementUiAction): ManagementResult
    suspend fun clearPrivateState()
}

data class ManagementResult(
    val message: ManagementMessage,
    val closeEditor: Boolean = false,
    val destination: ManagementDestination? = null,
)

data class ManagementEvent(
    val source: ManagementDestination,
    val destination: ManagementDestination? = null,
)

class ManagementViewModel(private val repository: ManagementRepository) : ViewModel() {
    private data class Operation(val busy: Boolean = false, val refreshing: Boolean = false, val message: ManagementMessage? = null)

    private val operation = MutableStateFlow(Operation())
    private val mutableEvents = MutableSharedFlow<ManagementEvent>()
    val events = mutableEvents.asSharedFlow()
    val state: StateFlow<ManagementUiState> = combine(repository.state, operation) { data, current ->
        data.copy(
            busy = data.busy || current.busy,
            refreshing = data.refreshing || current.refreshing,
            message = current.message ?: data.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), repository.snapshot())

    fun onAction(source: ManagementDestination, action: ManagementUiAction) {
        when (action) {
            ManagementUiAction.DismissMessage -> operation.value = operation.value.copy(message = null)
            ManagementUiAction.Retry -> refresh()
            else -> mutate(source, action)
        }
    }

    fun reset() {
        viewModelScope.launch {
            repository.clearPrivateState()
            operation.value = Operation()
        }
    }

    internal fun canCreateLeaseFor(propertyId: String, roomId: String, rent: Long, occupants: Int): Boolean =
        repository.snapshot().canCreateLeaseFor(propertyId, roomId, rent, occupants)

    internal fun allowsPropertyOperations(houseId: String, finance: Boolean): Boolean =
        repository.snapshot().allowsPropertyOperations(houseId, finance)

    private fun refresh() {
        if (operation.value.busy || operation.value.refreshing) return
        operation.value = Operation(refreshing = true)
        viewModelScope.launch {
            try {
                repository.refresh()
            } finally {
                operation.value = Operation()
            }
        }
    }

    private fun mutate(source: ManagementDestination, action: ManagementUiAction) {
        if (operation.value.busy || operation.value.refreshing) return
        operation.value = Operation(busy = true)
        viewModelScope.launch {
            try {
                val result = repository.apply(action)
                operation.value = Operation(message = result.message)
                if (result.closeEditor || result.destination != null) mutableEvents.emit(ManagementEvent(source, result.destination))
            } finally {
                operation.value = operation.value.copy(busy = false)
            }
        }
    }
}

internal fun ManagementUiState.canCreateLeaseFor(propertyId: String, roomId: String, rent: Long, occupants: Int): Boolean {
    if (offline || !hostAccess) return false
    if (houses.none { it.id == propertyId && !it.archived && it.canManageRooms }) return false
    return rooms.any { room ->
        room.id == roomId && room.houseId == propertyId && room.status == ManagementRoomStatus.Available &&
            !room.hasLeaseReservation && room.rent == rent && occupants in 1..room.capacity
    }
}

@Composable
fun ManagementRoute(
    destination: ManagementDestination,
    model: ManagementViewModel,
    onNavigate: (ManagementDestination) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onConfirmViewing: ((String) -> Unit)? = null,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val currentNavigate by rememberUpdatedState(onNavigate)
    val currentBack by rememberUpdatedState(onBack)
    LaunchedEffect(model, destination) {
        model.events.collect { event ->
            if (event.source == destination) {
                event.destination?.let(currentNavigate) ?: currentBack()
            }
        }
    }
    ManagementScreen(destination, state, onNavigate, onBack, { action ->
        if (action is ManagementUiAction.ConfirmViewing && onConfirmViewing != null) onConfirmViewing(action.viewingId)
        else model.onAction(destination, action)
    }, modifier)
}
