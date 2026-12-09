package vn.rentora.app.feature.operations

import java.time.Instant

@Suppress("UNUSED_PARAMETER")
internal fun createOperationsState(now: Instant, scenario: String? = null) = OperationsUiState()

internal fun mockInviteRecipient(): MockInviteRecipient? = null
