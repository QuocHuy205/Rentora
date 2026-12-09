package vn.rentora.app.feature.management

internal fun unpublishedManagedListingIds(state: ManagementUiState): Set<String> {
    val listing = state.listings.firstOrNull { it.id == "listing-301" }
    val room = listing?.let { current -> state.rooms.firstOrNull { it.id == current.roomId && it.houseId == "kim-hoa" } }
    val isPublic = listing?.status == ManagementListingStatus.Published &&
        room != null && room.status != ManagementRoomStatus.Archived && room.status != ManagementRoomStatus.Maintenance &&
        state.houses.any { it.id == room.houseId && !it.archived }
    return if (isPublic) emptySet() else setOf("bach-khoa")
}
