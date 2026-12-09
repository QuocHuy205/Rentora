package vn.rentora.app.feature.management

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import vn.rentora.app.feature.operations.OperationsUiState

@Suppress("UNUSED_PARAMETER")
fun managementRepository(
    enableConnections: Boolean = false,
    enableOperations: Boolean = false,
    leaseState: StateFlow<OperationsUiState>? = null,
    scenario: String? = null,
): ManagementRepository = UnavailableManagementRepository()

private class UnavailableManagementRepository : ManagementRepository {
    private val unavailable = ManagementUiState()
    override val state = flowOf(unavailable)

    override fun snapshot() = unavailable

    override suspend fun refresh() = Unit

    override suspend fun clearPrivateState() = Unit

    override suspend fun apply(action: ManagementUiAction) = ManagementResult(ManagementMessage.AccessRevoked)
}
