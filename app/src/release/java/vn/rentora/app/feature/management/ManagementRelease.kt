package vn.rentora.app.feature.management

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@Suppress("UNUSED_PARAMETER")
fun managementRepository(
    enableConnections: Boolean = false,
    enableOperations: Boolean = false,
): ManagementRepository = UnavailableManagementRepository()

private class UnavailableManagementRepository : ManagementRepository {
    override val state = MutableStateFlow(ManagementUiState()).asStateFlow()

    override suspend fun refresh() = Unit

    override suspend fun clearPrivateState() = Unit

    override suspend fun apply(action: ManagementUiAction) = ManagementResult(ManagementMessage.AccessRevoked)
}
