package vn.rentora.app.feature.marketplace.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import vn.rentora.app.feature.marketplace.domain.Amenity
import vn.rentora.app.feature.marketplace.domain.District
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.domain.ListingFilters
import vn.rentora.app.feature.marketplace.domain.ListingSort
import vn.rentora.app.feature.marketplace.domain.MarketplaceRepository
import vn.rentora.app.feature.marketplace.domain.RoomType

private const val MoveInDatePrefix = "move-in:"

data class MarketplaceUiState(
    val feed: ListingFeed = ListingFeed.Loading,
    val query: String = "",
    val filters: ListingFilters = ListingFilters(),
) {
    val allListings: List<Listing> get() = (feed as? ListingFeed.Available)?.listings.orEmpty()
    val savedIds: Set<String> get() = (feed as? ListingFeed.Available)?.savedIds.orEmpty()
    val matches: List<Listing> get() = filterListings(allListings, query, filters)
}

internal fun MarketplaceUiState.withoutPublicListings(unpublishedIds: Set<String>): MarketplaceUiState {
    val available = feed as? ListingFeed.Available ?: return this
    if (unpublishedIds.isEmpty()) return this
    return copy(feed = available.copy(listings = available.listings.filterNot { it.id in unpublishedIds }))
}

@HiltViewModel
class MarketplaceViewModel @Inject constructor(
    private val repository: MarketplaceRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val query = savedState.getStateFlow("query", "")
    private val filterValues = savedState.getStateFlow("filters", arrayListOf<String>())

    val uiState: StateFlow<MarketplaceUiState> = combine(repository.feed, query, filterValues) { feed, query, values ->
        MarketplaceUiState(feed, query, restoreFilters(values))
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        MarketplaceUiState(repository.feed.value, query.value, restoreFilters(filterValues.value)),
    )

    init {
        if (repository.feed.value == ListingFeed.Loading) refresh()
    }

    fun search(query: String) {
        savedState["query"] = query.trim()
    }

    fun applyFilters(filters: ListingFilters) {
        savedState["filters"] = arrayListOf(
            filters.district?.name.orEmpty(),
            filters.type?.name.orEmpty(),
            filters.minRent?.toString().orEmpty(),
            filters.maxRent?.toString().orEmpty(),
            filters.minArea?.toString().orEmpty(),
            filters.sort.name,
        ).apply {
            addAll(filters.amenities.map(Amenity::name))
            filters.moveInOn?.let { add(MoveInDatePrefix + it) }
        }
    }

    fun refresh() {
        viewModelScope.launch { repository.refresh() }
    }

    fun setSaved(listingId: String, saved: Boolean) = repository.setSaved(listingId, saved)

    fun clearPrivateState() = repository.clearPrivateState()
}

internal fun filterListings(listings: List<Listing>, query: String, filters: ListingFilters): List<Listing> {
    val words = normalized(query).split(Regex("\\s+")).filter(String::isNotBlank)
    val matching = listings.filter { listing ->
        val searchable = normalized(listing.title + " " + listing.areaName)
        words.all(searchable::contains) &&
            (filters.district == null || listing.district == filters.district) &&
            (filters.type == null || listing.type == filters.type) &&
            (filters.minRent == null || listing.rent >= filters.minRent) &&
            (filters.maxRent == null || listing.rent <= filters.maxRent) &&
            (filters.minArea == null || listing.areaSquareMeters >= filters.minArea) &&
            (filters.moveInOn == null || listing.availableFrom == null || listing.availableFrom <= filters.moveInOn) &&
            listing.amenities.containsAll(filters.amenities)
    }
    return when (filters.sort) {
        ListingSort.Newest -> matching
        ListingSort.LowestRent -> matching.sortedBy(Listing::rent)
        ListingSort.Largest -> matching.sortedByDescending(Listing::areaSquareMeters)
    }
}

private fun normalized(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
    .replace(Regex("\\p{M}"), "").lowercase(Locale.ROOT).replace('đ', 'd')

internal fun districtMatches(label: String, query: String): Boolean = normalized(query) in normalized(label)

private inline fun <reified T : Enum<T>> List<String>.enumAt(index: Int): T? =
    enumValues<T>().firstOrNull { it.name == getOrNull(index) }

private fun restoreFilters(values: List<String>) = ListingFilters(
    district = values.enumAt<District>(0),
    type = values.enumAt<RoomType>(1),
    minRent = values.getOrNull(2)?.toIntOrNull(),
    maxRent = values.getOrNull(3)?.toIntOrNull(),
    minArea = values.getOrNull(4)?.toIntOrNull(),
    sort = values.enumAt<ListingSort>(5) ?: ListingSort.Newest,
    amenities = Amenity.entries.filter { it.name in values.drop(6) }.toSet(),
    moveInOn = values.firstOrNull { it.startsWith(MoveInDatePrefix) }?.removePrefix(MoveInDatePrefix)?.let { date ->
        runCatching { LocalDate.parse(date) }.getOrNull()
    },
)
