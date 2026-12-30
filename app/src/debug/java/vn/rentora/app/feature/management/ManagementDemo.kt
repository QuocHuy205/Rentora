package vn.rentora.app.feature.management

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.rentora.app.BuildConfig
import vn.rentora.app.R
import vn.rentora.app.feature.operations.LeaseStatus
import vn.rentora.app.feature.operations.ManagedRoomRef
import vn.rentora.app.feature.operations.OperationsUiState
import vn.rentora.app.feature.operations.managedRoomRef
import vn.rentora.app.feature.operations.reservesRoom

fun managementRepository(
    enableConnections: Boolean = false,
    enableOperations: Boolean = false,
    leaseState: StateFlow<OperationsUiState>? = null,
    scenario: String? = null,
): ManagementRepository = DebugManagementRepository(
    enableConnections,
    enableOperations,
    leaseState ?: MutableStateFlow(OperationsUiState()),
    scenario,
)

private class DebugManagementRepository(
    enableConnections: Boolean,
    enableOperations: Boolean,
    private val leaseState: StateFlow<OperationsUiState>,
    scenario: String?,
) : ManagementRepository {
    private val initial = demoState(enableConnections, enableOperations).forScenario(scenario)
    private val shouldFailFirstVerification = scenario == "management-verification-submit-error"
    private val data = MutableStateFlow(initial)
    override val state = combine(data, leaseState) { current, operations -> current.withLeaseOccupancy(operations) }
    private val lock = Mutex()
    private var failNextVerification = shouldFailFirstVerification

    override fun snapshot() = data.value.withLeaseOccupancy(leaseState.value)

    override suspend fun refresh() = Unit

    override suspend fun clearPrivateState() {
        lock.withLock {
            data.value = initial
            failNextVerification = shouldFailFirstVerification
        }
    }

    override suspend fun apply(action: ManagementUiAction): ManagementResult = lock.withLock {
        val current = data.value
        if (current.offline) return@withLock ManagementResult(ManagementMessage.LoadFailed)
        when (action) {
            is ManagementUiAction.SaveHouse -> saveHouse(current, action)
            is ManagementUiAction.SaveRoom -> saveRoom(current, action, current.withLeaseOccupancy(leaseState.value).rooms)
            is ManagementUiAction.ArchiveHouse -> archiveHouse(current, action, current.withLeaseOccupancy(leaseState.value).rooms)
            is ManagementUiAction.ArchiveRoom -> archiveRoom(current, action, current.withLeaseOccupancy(leaseState.value).rooms)
            is ManagementUiAction.UpdateMember -> updateMember(current, action)
            is ManagementUiAction.SaveListing -> saveListing(current, action)
            is ManagementUiAction.PauseListing -> pauseListing(current, action)
            is ManagementUiAction.ConfirmViewing -> confirmViewing(current, action)
            is ManagementUiAction.SubmitReport -> submitReport(current, action)
            is ManagementUiAction.SubmitVerification -> submitVerification(current, action)
            is ManagementUiAction.ArchiveListing, ManagementUiAction.DismissMessage, ManagementUiAction.Retry -> ManagementResult(ManagementMessage.Invalid)
        }
    }

    private fun saveHouse(current: ManagementUiState, action: ManagementUiAction.SaveHouse): ManagementResult {
        val input = action.input
        val old = current.houses.find { it.id == action.house?.id && it.canEdit && !it.archived }
        if (!current.hostAccess || action.house == null && !current.canCreateHouse || action.house != null && old == null) return denied()
        if (old != null && old.version != action.house?.version) return conflict()
        if (input.name.isBlank() || input.district.isBlank() || input.address.isBlank()) return invalid()
        val edited = old?.copy(name = input.name, district = input.district, address = input.address, version = old.version + 1)
            ?: ManagementHouse(
                id = newId(), name = input.name, district = input.district, address = input.address,
                canManageRooms = true, canManageListings = true, canManageMembers = true, canEdit = true,
                canViewFinance = true, members = listOf(demoOwner),
            )
        data.value = current.copy(houses = if (old == null) current.houses + edited else current.houses.map { if (it.id == old.id) edited else it })
        return ManagementResult(ManagementMessage.Saved, closeEditor = true)
    }

    private fun saveRoom(current: ManagementUiState, action: ManagementUiAction.SaveRoom, shownRooms: List<ManagementRoom>): ManagementResult {
        val input = action.input
        if (current.managedHouse(input.houseId, ManagementHouse::canManageRooms) == null) return denied()
        val old = current.rooms.find { it.id == action.room?.id && it.houseId == input.houseId && it.status != ManagementRoomStatus.Archived }
        if (action.room != null && old == null) return denied()
        if (old != null && old.version != action.room?.version) return conflict()
        if (current.rooms.any { it.houseId == input.houseId && it.code.equals(input.code, ignoreCase = true) && it.id != old?.id }) return duplicate()
        if (input.code.isBlank() || input.floor < 0 || input.area <= 0 || input.capacity <= 0 || input.rent <= 0 || input.deposit < 0) return invalid()
        val shownStatus = old?.let { room -> shownRooms.firstOrNull { it.id == room.id && it.houseId == room.houseId }?.status }
        if (input.status == ManagementRoomStatus.Archived || input.status == ManagementRoomStatus.Occupied && shownStatus != ManagementRoomStatus.Occupied) return invalid()
        if (shownStatus == ManagementRoomStatus.Occupied && input.status != shownStatus) return ManagementResult(ManagementMessage.Occupied)
        val savedStatus = if (old != null && input.status == shownStatus) old.status else input.status
        val edited = ManagementRoom(
            id = old?.id ?: newId(), houseId = input.houseId, code = input.code, floor = input.floor,
            type = input.type, area = input.area, capacity = input.capacity, rent = input.rent,
            deposit = input.deposit, status = savedStatus, version = (old?.version ?: 0L) + 1,
            maintenanceNote = old?.maintenanceNote?.takeIf { savedStatus == ManagementRoomStatus.Maintenance },
        )
        data.value = current.copy(rooms = if (old == null) current.rooms + edited else current.rooms.map { if (it.id == old.id) edited else it })
        return ManagementResult(ManagementMessage.Saved, closeEditor = true)
    }

    private fun archiveHouse(current: ManagementUiState, action: ManagementUiAction.ArchiveHouse, shownRooms: List<ManagementRoom>): ManagementResult {
        val house = current.managedHouse(action.houseId, ManagementHouse::canEdit) ?: return denied()
        if (house.version != action.version) return conflict()
        val roomIds = current.rooms.filter { it.houseId == house.id }
        if (shownRooms.any { it.houseId == house.id && it.preventsArchive() }) return ManagementResult(ManagementMessage.Occupied)
        val removedRooms = roomIds.map(ManagementRoom::id).toSet()
        data.value = current.copy(
            houses = current.houses.map { if (it.id == house.id) it.copy(archived = true, version = it.version + 1) else it },
            rooms = current.rooms.map { if (it.id in removedRooms) it.archived() else it },
            listings = current.listings.map { if (it.roomId in removedRooms) it.closePublication() else it },
        )
        return ManagementResult(ManagementMessage.Saved, closeEditor = true)
    }

    private fun archiveRoom(current: ManagementUiState, action: ManagementUiAction.ArchiveRoom, shownRooms: List<ManagementRoom>): ManagementResult {
        val room = shownRooms.find { it.id == action.roomId } ?: return denied()
        if (current.managedHouse(room.houseId, ManagementHouse::canManageRooms) == null) return denied()
        if (room.version != action.version) return conflict()
        if (room.preventsArchive()) return ManagementResult(ManagementMessage.Occupied)
        data.value = current.copy(
            rooms = current.rooms.map { if (it.id == room.id) it.archived() else it },
            listings = current.listings.map { if (it.roomId == room.id) it.closePublication() else it },
        )
        return ManagementResult(ManagementMessage.Saved, closeEditor = true)
    }

    private fun updateMember(current: ManagementUiState, action: ManagementUiAction.UpdateMember): ManagementResult {
        val house = current.managedHouse(action.houseId, ManagementHouse::canManageMembers) ?: return denied()
        val member = house.members.find { it.id == action.member.id && !it.owner } ?: return denied()
        val updated = member.copy(
            canManageRooms = action.member.canManageRooms,
            canManageListings = action.member.canManageListings,
            canViewFinance = action.member.canViewFinance,
        )
        data.value = current.copy(houses = current.houses.map {
            if (it.id == house.id) it.copy(members = it.members.map { entry -> if (entry.id == member.id) updated else entry }) else it
        })
        return ManagementResult(ManagementMessage.Saved)
    }

    private fun saveListing(current: ManagementUiState, action: ManagementUiAction.SaveListing): ManagementResult {
        val input = action.input
        val room = current.rooms.find { it.id == input.roomId && it.status != ManagementRoomStatus.Archived } ?: return denied()
        if (current.managedHouse(room.houseId, ManagementHouse::canManageListings) == null) return denied()
        val old = current.listings.find { it.id == action.listing?.id && it.roomId == room.id }
        if (action.listing != null && old == null) return denied()
        if (old != null && old.version != action.listing?.version || old?.status == ManagementListingStatus.Pending) return conflict()
        if (current.listings.any { it.roomId == room.id && it.id != old?.id }) return duplicate()
        if (input.title.isBlank() || input.rent <= 0 || input.deposit < 0 || input.photoUris.size > 10) return invalid()
        if (action.submit && (input.photoUris.isEmpty() || input.electricity == null || input.water == null || room.status == ManagementRoomStatus.Maintenance)) return invalid()
        if (!action.submit && old?.status == ManagementListingStatus.Published) return invalid()
        val edited = ManagementListing(
            id = old?.id ?: newId(), roomId = room.id, title = input.title, rent = input.rent, deposit = input.deposit,
            status = if (action.submit) ManagementListingStatus.Pending else ManagementListingStatus.Draft,
            version = (old?.version ?: 0L) + 1,
            electricity = input.electricity, water = input.water, serviceFee = input.serviceFee,
            amenities = input.amenities, rules = input.rules, description = input.description, photoUris = input.photoUris,
            submittedLabel = if (action.submit) dateLabel() else null,
            views = old?.views ?: 0, requests = old?.requests ?: 0,
        )
        data.value = current.copy(listings = if (old == null) current.listings + edited else current.listings.map { if (it.id == old.id) edited else it })
        return ManagementResult(if (action.submit) ManagementMessage.Submitted else ManagementMessage.Saved, closeEditor = true)
    }

    private fun pauseListing(current: ManagementUiState, action: ManagementUiAction.PauseListing): ManagementResult {
        val listing = current.listings.find { it.id == action.listingId } ?: return denied()
        val room = current.rooms.find { it.id == listing.roomId } ?: return denied()
        if (current.managedHouse(room.houseId, ManagementHouse::canManageListings) == null) return denied()
        if (listing.version != action.version || listing.status != ManagementListingStatus.Published) return conflict()
        data.value = current.copy(listings = current.listings.map { if (it.id == listing.id) it.closePublication() else it })
        return ManagementResult(ManagementMessage.Saved)
    }

    private fun confirmViewing(current: ManagementUiState, action: ManagementUiAction.ConfirmViewing): ManagementResult {
        val task = current.tasks.find { it.id == action.viewingId && it.kind == ManagementTaskKind.Viewing } ?: return conflict()
        if (!current.marketplaceConnections || current.managedHouse(task.houseId, ManagementHouse::canManageRooms) == null) return denied()
        data.value = current.copy(tasks = current.tasks.filterNot { it.id == task.id })
        return ManagementResult(ManagementMessage.Saved)
    }

    private fun submitReport(current: ManagementUiState, action: ManagementUiAction.SubmitReport): ManagementResult {
        if (!current.accountAccess) return denied()
        if (action.listingId.isBlank() || action.description.length > 1_000) return invalid()
        if (current.reports.any { it.listingId == action.listingId && it.reason == action.reason && it.status != ManagementReportStatus.Resolved }) return duplicate()
        val report = ManagementReport(
            id = "BC-${newId().take(8).uppercase()}", listingId = action.listingId, listingTitle = action.listingTitle,
            createdOnLabel = dateLabel(), reason = action.reason, description = action.description,
            status = ManagementReportStatus.Received,
        )
        data.value = current.copy(reports = listOf(report) + current.reports)
        return ManagementResult(ManagementMessage.Submitted, destination = ManagementDestination.ReportDetail(report.id))
    }

    private fun submitVerification(current: ManagementUiState, action: ManagementUiAction.SubmitVerification): ManagementResult {
        if (current.verificationHouses().none { it.id == action.houseId }) return denied()
        val status = current.verificationByHouse[action.houseId]?.status ?: ManagementVerificationStatus.New
        if (!status.acceptsSubmission()) return conflict()
        if (!action.attachmentUri.startsWith("content://") || action.note.length > 1_000) return invalid()
        if (failNextVerification) {
            failNextVerification = false
            return ManagementResult(ManagementMessage.VerificationSubmitFailed)
        }
        val pending = ManagementVerification(ManagementVerificationStatus.Pending, action.note.takeIf(String::isNotBlank))
        data.value = current.copy(verificationByHouse = current.verificationByHouse + (action.houseId to pending))
        return ManagementResult(ManagementMessage.Submitted)
    }
}

private fun ManagementUiState.withLeaseOccupancy(operations: OperationsUiState): ManagementUiState {
    val byRoom = operations.leases.groupBy { it.managedRoomRef }
    return copy(rooms = rooms.map { room ->
        val leases = byRoom[ManagedRoomRef(room.houseId, room.id)] ?: return@map room
        val status = when {
            room.status == ManagementRoomStatus.Maintenance || room.status == ManagementRoomStatus.Archived -> room.status
            leases.any { it.status == LeaseStatus.Active } -> ManagementRoomStatus.Occupied
            leases.any { it.status == LeaseStatus.Ended } -> ManagementRoomStatus.Available
            else -> room.status
        }
        room.copy(status = status, hasLeaseReservation = leases.any(operations::reservesRoom))
    })
}

private fun ManagementUiState.managedHouse(id: String, allowed: (ManagementHouse) -> Boolean): ManagementHouse? =
    houses.find { hostAccess && it.id == id && !it.archived && allowed(it) }

private fun ManagementRoom.archived() = if (status == ManagementRoomStatus.Archived) this else copy(status = ManagementRoomStatus.Archived, version = version + 1)

private fun ManagementListing.closePublication() = if (status == ManagementListingStatus.Published || status == ManagementListingStatus.Pending) {
    copy(status = ManagementListingStatus.Paused, version = version + 1)
} else this

private fun denied() = ManagementResult(ManagementMessage.AccessRevoked)
private fun invalid() = ManagementResult(ManagementMessage.Invalid)
private fun duplicate() = ManagementResult(ManagementMessage.Duplicate)
private fun conflict() = ManagementResult(ManagementMessage.Conflict)
private fun newId() = UUID.randomUUID().toString()
private fun dateLabel() = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).format(DateTimeFormatter.ofPattern("dd/MM/uuuu"))

private val demoOwner = ManagementMember("host-demo", "Chủ nhà Rentora", owner = true, canManageRooms = true, canManageListings = true, canViewFinance = true)

private fun demoState(enableConnections: Boolean, enableOperations: Boolean): ManagementUiState = ManagementUiState(
    hostAccess = true, accountAccess = true, canCreateHouse = true,
    marketplaceConnections = enableConnections, propertyOperations = enableOperations,
    houses = listOf(
        ManagementHouse(
            id = "kim-hoa", name = "Nhà trọ Kim Hoa", district = "Phường Bách Khoa, Hai Bà Trưng", address = "Số 8, ngõ Kim Hoa, Hà Nội",
            canManageRooms = true, canManageListings = true, canManageMembers = true, canEdit = true, canViewFinance = true,
            members = listOf(demoOwner, ManagementMember("manager-demo", "Mai Thu Hà", owner = false, canManageRooms = true)),
        ),
        ManagementHouse(
            id = "cau-giay", name = "Nhà trọ Cầu Giấy", district = "Phường Cầu Giấy, Hà Nội", address = "Số 12, ngõ 68 Cầu Giấy, Hà Nội",
            canManageRooms = true, canManageListings = true, canManageMembers = true, canEdit = true, canViewFinance = true, members = listOf(demoOwner),
        ),
    ),
    rooms = listOf(
        ManagementRoom("P.204", "kim-hoa", "P.204", 2, ManagementRoomType.Studio, 28, 2, 4_200_000, 4_200_000, ManagementRoomStatus.Available),
        ManagementRoom("P.302", "kim-hoa", "P.302", 3, ManagementRoomType.Room, 24, 2, 3_800_000, 3_800_000, ManagementRoomStatus.Occupied),
        ManagementRoom("P.101", "kim-hoa", "P.101", 1, ManagementRoomType.Room, 20, 2, 3_200_000, 3_200_000, ManagementRoomStatus.Maintenance, maintenanceNote = "Sửa đường nước · Dự kiến xong 12/12"),
        ManagementRoom("P.301", "kim-hoa", "P.301", 3, ManagementRoomType.Studio, 28, 2, 4_200_000, 4_200_000, ManagementRoomStatus.Occupied),
        ManagementRoom("P.102", "cau-giay", "P.102", 1, ManagementRoomType.Room, 22, 2, 3_200_000, 3_200_000, ManagementRoomStatus.Available),
        ManagementRoom("P.202", "cau-giay", "P.202", 2, ManagementRoomType.MiniApartment, 28, 3, 4_800_000, 4_800_000, ManagementRoomStatus.Occupied),
    ) + (5..10).map { demoOccupiedRoom("kim-hoa", "P.20${it}") } + (3..6).map { demoOccupiedRoom("cau-giay", "P.10${it}") },
    listings = listOf(
        ManagementListing(
            "listing-301", "P.301", "Studio ban công, ĐH Bách Khoa", 4_200_000, 4_200_000,
            ManagementListingStatus.Published, electricity = 3_800, water = 100_000, serviceFee = 150_000,
            photoUris = listOf("android.resource://${BuildConfig.APPLICATION_ID}/${R.drawable.rentora_room_bach_khoa}"),
            views = 148, requests = 4,
        ),
        ManagementListing("listing-204", "P.204", "Studio cửa sổ lớn tầng 2", 4_200_000, 4_200_000, ManagementListingStatus.Pending, electricity = 3_800, water = 100_000, serviceFee = 150_000, submittedLabel = "08:15 hôm nay"),
        ManagementListing("listing-102", "P.102", "Phòng khép kín ngõ 68 Cầu Giấy", 3_200_000, 3_200_000, ManagementListingStatus.Draft),
        ManagementListing("listing-202", "P.202", "Căn hộ mini gần Công viên Cầu Giấy", 4_800_000, 4_800_000, ManagementListingStatus.Published, electricity = 3_800, water = 100_000),
        ManagementListing(
            "listing-208", "kim-hoa-P.208", "Phòng tầng 2 gần ĐH Bách Khoa", 3_800_000, 3_800_000,
            ManagementListingStatus.Rejected, electricity = 3_800, water = 100_000, serviceFee = 120_000,
            photoUris = listOf("android.resource://${BuildConfig.APPLICATION_ID}/${R.drawable.rentora_room_bach_khoa}"),
            rejectionReason = "Bổ sung quy định sinh hoạt trước khi gửi duyệt lại.",
        ),
    ),
    tasks = if (enableConnections) listOf(
        ManagementTask("LX-2048", "kim-hoa", ManagementTaskKind.Viewing, "P.301", "Nguyễn Minh Anh · 14:30 hôm nay"),
        ManagementTask("RQ-2048", "kim-hoa", ManagementTaskKind.RentalRequest, "P.302", "Trần Quốc Bảo · Dự kiến ở 15/12 · 1 người"),
    ) else emptyList(),
    reports = listOf(
        ManagementReport("BC-204", "report-listing-204", "Phòng trọ ngõ 68 Cầu Giấy", "07/12/2026", ManagementReportReason.Price, "Giá thuê thực tế cao hơn thông tin công bố trên tin đăng.", ManagementReportStatus.Received),
        ManagementReport("BC-196", "report-listing-196", "Studio gần ĐH Thủy Lợi", "04/12/2026", ManagementReportReason.Content, "Ảnh phòng không khớp với địa bàn hiển thị trên tin đăng.", ManagementReportStatus.InReview),
        ManagementReport("BC-189", "report-listing-189", "Căn hộ mini phố Láng Hạ", "28/11/2026", ManagementReportReason.Content, "", ManagementReportStatus.Resolved, "Tin đăng đã được tạm ẩn để yêu cầu chủ tin cập nhật ảnh thực tế."),
    ),
)

private fun demoOccupiedRoom(house: String, code: String) = ManagementRoom(
    id = "$house-$code", houseId = house, code = code, floor = 2, type = ManagementRoomType.Room,
    area = 24, capacity = 2, rent = 3_800_000, deposit = 3_800_000, status = ManagementRoomStatus.Occupied,
)

private fun ManagementUiState.forScenario(scenario: String?): ManagementUiState = when (scenario) {
    "management-empty" -> copy(houses = emptyList(), rooms = emptyList(), listings = emptyList(), tasks = emptyList())
    "management-revoked" -> copy(
        hostAccess = false, canCreateHouse = false, marketplaceConnections = false, propertyOperations = false,
        houses = emptyList(), rooms = emptyList(), listings = emptyList(), tasks = emptyList(),
    )
    "management-partial-operations" -> copy(houses = houses.map { house ->
        if (house.id == "kim-hoa") house.copy(canManageRooms = false, canManageListings = false, canManageMembers = false, canEdit = false)
        else house.copy(canViewFinance = false)
    })
    "management-listing-expired" -> copy(listings = listings + ManagementListing(
        id = "listing-207-expired",
        roomId = "kim-hoa-P.207",
        title = "Phòng thoáng cửa sổ gần ĐH Bách Khoa",
        rent = 3_800_000,
        deposit = 3_800_000,
        status = ManagementListingStatus.Expired,
        electricity = 3_800,
        water = 100_000,
        serviceFee = 120_000,
        photoUris = listOf("android.resource://${BuildConfig.APPLICATION_ID}/${R.drawable.rentora_room_bach_khoa}"),
    ))
    "management-verification" -> copy(verificationByHouse = mapOf(
        "kim-hoa" to ManagementVerification(
            ManagementVerificationStatus.Rejected,
            decisionReason = "Chứng từ chưa thể hiện rõ nhà được gửi xác minh.",
        ),
        "cau-giay" to ManagementVerification(ManagementVerificationStatus.Expired),
    ))
    "management-verification-history" -> copy(verificationByHouse = mapOf(
        "kim-hoa" to ManagementVerification(ManagementVerificationStatus.Verified),
        "cau-giay" to ManagementVerification(
            ManagementVerificationStatus.Revoked,
            decisionReason = "Chứng từ của hồ sơ cần được đối chiếu lại.",
        ),
    ))
    else -> this
}
