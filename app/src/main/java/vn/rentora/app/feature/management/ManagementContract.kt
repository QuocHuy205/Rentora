package vn.rentora.app.feature.management

sealed interface ManagementDestination {
    data object Dashboard : ManagementDestination
    data object Houses : ManagementDestination
    data class HouseDetail(val houseId: String) : ManagementDestination
    data class HouseEditor(val houseId: String? = null) : ManagementDestination
    data class RoomDetail(val roomId: String) : ManagementDestination
    data class RoomEditor(val houseId: String, val roomId: String? = null) : ManagementDestination
    data object Listings : ManagementDestination
    data class ListingEditor(val listingId: String? = null, val roomId: String? = null) : ManagementDestination
    data class ListingPreview(val listingId: String) : ManagementDestination
    data object Reports : ManagementDestination
    data class ReportEditor(
        val listingId: String,
        val listingTitle: String = "",
        val priceAndArea: String = "",
    ) : ManagementDestination
    data class ReportDetail(val reportId: String) : ManagementDestination
    data object Verification : ManagementDestination
    data object Notifications : ManagementDestination
    data class Viewing(val viewingId: String, val reschedule: Boolean = false) : ManagementDestination
    data class RentalRequest(val requestId: String) : ManagementDestination
    data object Leases : ManagementDestination
    data object Billing : ManagementDestination
    data object Maintenance : ManagementDestination
}

data class ManagementUiState(
    val hostAccess: Boolean = false,
    val accountAccess: Boolean = false,
    val canCreateHouse: Boolean = false,
    val marketplaceConnections: Boolean = false,
    val propertyOperations: Boolean = false,
    val busy: Boolean = false,
    val refreshing: Boolean = false,
    val offline: Boolean = false,
    val message: ManagementMessage? = null,
    val houses: List<ManagementHouse> = emptyList(),
    val rooms: List<ManagementRoom> = emptyList(),
    val listings: List<ManagementListing> = emptyList(),
    val tasks: List<ManagementTask> = emptyList(),
    val reports: List<ManagementReport> = emptyList(),
    val verificationByHouse: Map<String, ManagementVerification> = emptyMap(),
)

internal fun ManagementUiState.verificationHouses(): List<ManagementHouse> =
    if (hostAccess) houses.filter { !it.archived && it.canManageListings } else emptyList()

internal fun ManagementUiState.allowsPropertyOperations(houseId: String? = null, finance: Boolean = false): Boolean =
    hostAccess && propertyOperations && houses.any { house ->
        !house.archived && (houseId == null || house.id == houseId) &&
            (if (finance) house.canViewFinance else house.canManageRooms || (houseId == null && house.canViewFinance))
    }

enum class ManagementMessage {
    LoadFailed, AccessRevoked, Conflict, Duplicate, Invalid, Occupied, VerificationSubmitFailed, Saved, Submitted,
}

data class ManagementHouse(
    val id: String,
    val name: String,
    val district: String,
    val address: String,
    val version: Long = 1,
    val canManageRooms: Boolean = false,
    val canManageListings: Boolean = false,
    val canManageMembers: Boolean = false,
    val canEdit: Boolean = false,
    val canViewFinance: Boolean = false,
    val members: List<ManagementMember> = emptyList(),
    val archived: Boolean = false,
)

data class ManagementMember(
    val id: String,
    val name: String,
    val owner: Boolean,
    val canManageRooms: Boolean = false,
    val canManageListings: Boolean = false,
    val canViewFinance: Boolean = false,
)

enum class ManagementRoomType { Room, Studio, MiniApartment }

enum class ManagementRoomStatus { Available, Occupied, Maintenance, Archived }

data class ManagementRoom(
    val id: String,
    val houseId: String,
    val code: String,
    val floor: Int,
    val type: ManagementRoomType,
    val area: Int,
    val capacity: Int,
    val rent: Long,
    val deposit: Long,
    val status: ManagementRoomStatus,
    val version: Long = 1,
    val maintenanceNote: String? = null,
    val hasLeaseReservation: Boolean = false,
)

internal fun ManagementRoom.preventsArchive(): Boolean = status == ManagementRoomStatus.Occupied || hasLeaseReservation

enum class ManagementListingStatus { Draft, Pending, Published, Rejected, Paused, Expired }

data class ManagementListing(
    val id: String,
    val roomId: String,
    val title: String,
    val rent: Long,
    val deposit: Long,
    val status: ManagementListingStatus,
    val version: Long = 1,
    val electricity: Long? = null,
    val water: Long? = null,
    val serviceFee: Long? = null,
    val amenities: String = "",
    val rules: String = "",
    val description: String = "",
    val photoUris: List<String> = emptyList(),
    val submittedLabel: String? = null,
    val rejectionReason: String? = null,
    val views: Int = 0,
    val requests: Int = 0,
)

data class ManagementTask(
    val id: String,
    val houseId: String,
    val kind: ManagementTaskKind,
    val roomCode: String,
    val summary: String,
)

enum class ManagementTaskKind { Viewing, RentalRequest }

enum class ManagementReportReason { Price, Content, Availability, Fraud, Other }

enum class ManagementReportStatus { Received, InReview, Resolved }

data class ManagementReport(
    val id: String,
    val listingId: String,
    val listingTitle: String,
    val createdOnLabel: String,
    val reason: ManagementReportReason,
    val description: String,
    val status: ManagementReportStatus,
    val resolution: String? = null,
)

enum class ManagementVerificationStatus { New, Pending, Verified, Rejected, Expired, Revoked }

data class ManagementVerification(
    val status: ManagementVerificationStatus = ManagementVerificationStatus.New,
    val submittedNote: String? = null,
    val decisionReason: String? = null,
)

internal fun ManagementVerificationStatus.acceptsSubmission(): Boolean =
    this != ManagementVerificationStatus.Pending && this != ManagementVerificationStatus.Verified

data class ManagementHouseInput(val name: String, val district: String, val address: String)

data class ManagementRoomInput(
    val houseId: String,
    val code: String,
    val floor: Int,
    val type: ManagementRoomType,
    val area: Int,
    val capacity: Int,
    val rent: Long,
    val deposit: Long,
    val status: ManagementRoomStatus,
)

data class ManagementListingInput(
    val roomId: String,
    val title: String,
    val rent: Long,
    val deposit: Long,
    val electricity: Long?,
    val water: Long?,
    val serviceFee: Long?,
    val amenities: String,
    val rules: String,
    val description: String,
    val photoUris: List<String>,
)

sealed interface ManagementUiAction {
    data object Retry : ManagementUiAction
    data object DismissMessage : ManagementUiAction
    data class SaveHouse(val house: ManagementHouse?, val input: ManagementHouseInput) : ManagementUiAction
    data class SaveRoom(val room: ManagementRoom?, val input: ManagementRoomInput) : ManagementUiAction
    data class ArchiveHouse(val houseId: String, val version: Long) : ManagementUiAction
    data class ArchiveRoom(val roomId: String, val version: Long) : ManagementUiAction
    data class UpdateMember(val houseId: String, val member: ManagementMember) : ManagementUiAction
    data class SaveListing(
        val listing: ManagementListing?,
        val input: ManagementListingInput,
        val submit: Boolean,
    ) : ManagementUiAction
    data class PauseListing(val listingId: String, val version: Long) : ManagementUiAction
    data class ConfirmViewing(val viewingId: String) : ManagementUiAction
    data class SubmitReport(
        val listingId: String,
        val listingTitle: String,
        val reason: ManagementReportReason,
        val description: String,
    ) : ManagementUiAction
    data class SubmitVerification(val houseId: String, val note: String, val attachmentUri: String) : ManagementUiAction
}
