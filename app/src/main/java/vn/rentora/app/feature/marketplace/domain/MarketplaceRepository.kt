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
    val district: District?,
    val type: RoomType,
    val areaSquareMeters: Int,
    val maxOccupants: Int,
    val rent: Long,
    val deposit: Long,
    val fixedServiceFee: Long?,
    val electricityPerKwh: Long?,
    val waterPerPerson: Long?,
    val amenities: Set<Amenity>,
    val availableFrom: LocalDate?,
    val rules: String,
    val contactDisplayName: String,
    val contactDescription: String,
    val photos: List<ListingPhoto>,
    val publication: Publication? = null,
)

data class ListingFilters(
    val district: District? = null,
    val type: RoomType? = null,
    val minRent: Long? = null,
    val maxRent: Long? = null,
    val minArea: Int? = null,
    val amenities: Set<Amenity> = emptySet(),
    val sort: ListingSort = ListingSort.Newest,
    val moveInOn: LocalDate? = null,
    val areaCode: String? = null,
    val amenityCodes: Set<String> = emptySet(),
)

sealed interface ListingFeed {
    data object Loading : ListingFeed
    data object Unavailable : ListingFeed
    data class Available(
        val listings: List<Listing>,
        val savedIds: Set<String>,
        val status: Status = Status.Current,
        val more: Boolean = false,
        val favorites: List<Listing>? = null,
        val catalog: Catalog? = null,
    ) : ListingFeed

    enum class Status { Current, Refreshing, Offline, RefreshFailed }
}

interface MarketplaceRepository {
    val feed: StateFlow<ListingFeed>
    suspend fun refresh()
    suspend fun setSaved(listingId: String, enabled: Boolean)
    fun clearPrivateState()
}

data class Catalog(val areas: Map<String, String>, val amenities: Map<String, String>)
data class PriceLine(
    val kind: String, val label: String, val cadence: String, val mode: String, val amount: Long?, val unit: String?,
)
data class Publication(
    val areaCode: String, val squareMeters: java.math.BigDecimal, val fees: List<PriceLine>,
    val knownMonthly: Long, val unestimated: Boolean, val facilities: Map<String, String>,
    val hostVerified: Boolean, val listingVerified: Boolean, val expires: java.time.Instant?,
)
val Listing.areaLabel: String get() = publication?.squareMeters?.stripTrailingZeros()?.toPlainString() ?: areaSquareMeters.toString()

enum class MarketError { Network, Invalid, Conflict, Unavailable, Permission, Quota }

data class MarketRequests(
    val selected: String? = null,
    val detail: Listing? = null,
    val detailStatus: ListingFeed.Status = ListingFeed.Status.Current,
    val saving: Set<String> = emptySet(),
    val error: MarketError? = null,
    val checkingFavorites: Boolean = false,
    val favoritesFailed: Boolean = false,
)

interface OnlineMarketplace : MarketplaceRepository {
    val requests: StateFlow<MarketRequests>
    suspend fun search(filters: ListingFilters, next: Boolean)
    suspend fun favorites()
    suspend fun detail(id: String)
    suspend fun image(id: String): ByteArray?
    fun dismissError()
}
