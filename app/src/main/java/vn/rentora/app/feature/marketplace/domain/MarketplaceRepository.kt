package vn.rentora.app.feature.marketplace.domain

import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow

enum class RoomType { Room, Studio, Apartment }

enum class District { HaiBaTrung, CauGiay, DongDa, ThanhXuan }

enum class Amenity { AirConditioning, Balcony, WashingMachine, Kitchen, Parking }

enum class ListingSort { Newest, LowestRent, Largest }

enum class PhotoCategory { LivingSpace, KitchenAndBalcony }

data class ListingPhoto(val key: String, val category: PhotoCategory)

data class Listing(
    val id: String,
    val title: String,
    val areaName: String,
    val district: District,
    val type: RoomType,
    val areaSquareMeters: Int,
    val maxOccupants: Int,
    val rent: Int,
    val deposit: Int,
    val fixedServiceFee: Int,
    val electricityPerKwh: Int,
    val waterPerPerson: Int,
    val amenities: Set<Amenity>,
    val availableFrom: LocalDate?,
    val rules: String,
    val contactDisplayName: String,
    val contactDescription: String,
    val photos: List<ListingPhoto>,
)

data class ListingFilters(
    val district: District? = null,
    val type: RoomType? = null,
    val minRent: Int? = null,
    val maxRent: Int? = null,
    val minArea: Int? = null,
    val amenities: Set<Amenity> = emptySet(),
    val sort: ListingSort = ListingSort.Newest,
    val moveInOn: LocalDate? = null,
)

sealed interface ListingFeed {
    data object Loading : ListingFeed
    data object Unavailable : ListingFeed
    data class Available(
        val listings: List<Listing>,
        val savedIds: Set<String>,
        val status: Status = Status.Current,
    ) : ListingFeed

    enum class Status { Current, Refreshing, Offline, RefreshFailed }
}

interface MarketplaceRepository {
    val feed: StateFlow<ListingFeed>
    suspend fun refresh()
    fun setSaved(listingId: String, enabled: Boolean)
    fun clearPrivateState()
}
