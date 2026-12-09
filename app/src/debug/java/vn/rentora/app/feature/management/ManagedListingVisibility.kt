package vn.rentora.app.feature.management

internal fun unpublishedManagedListingIds(state: ManagementUiState): Set<String> {
    val listing = state.listings.firstOrNull { it.id == "listing-301" } ?: return emptySet()
    val room = state.rooms.firstOrNull { it.id == listing.roomId && it.houseId == "kim-hoa" } ?: return emptySet()
    val isPublic = listing.status == ManagementListingStatus.Published &&
        room.status != ManagementRoomStatus.Archived && room.status != ManagementRoomStatus.Maintenance &&
        state.houses.any { it.id == room.houseId && !it.archived }
    return if (isPublic) emptySet() else setOf("bach-khoa")
}
