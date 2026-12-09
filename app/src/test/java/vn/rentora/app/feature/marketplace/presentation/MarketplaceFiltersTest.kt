package vn.rentora.app.feature.marketplace.presentation

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.rentora.app.feature.marketplace.domain.Amenity
import vn.rentora.app.feature.marketplace.domain.District
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingFilters
import vn.rentora.app.feature.marketplace.domain.ListingSort
import vn.rentora.app.feature.marketplace.domain.RoomType

class MarketplaceFiltersTest {
    private val studio = listing("studio", "Studio gần ĐH Bách Khoa", District.HaiBaTrung, 4_200_000, 28, setOf(Amenity.Balcony))
    private val room = listing("room", "Phòng trọ Cầu Giấy", District.CauGiay, 3_500_000, 22, setOf(Amenity.Parking))

    @Test
    fun queryAcceptsVietnameseWithoutAccentsAndMatchesEveryWord() {
        assertEquals(listOf(studio), filterListings(listOf(studio, room), "dh bach khoa", ListingFilters()))
        assertTrue(filterListings(listOf(studio, room), "studio cau giay", ListingFilters()).isEmpty())
    }

    @Test
    fun filtersIntersectAndSortWithoutMutatingTheFeed() {
        val feed = listOf(studio, room)
        val sorted = filterListings(feed, "", ListingFilters(sort = ListingSort.LowestRent))
        assertEquals(listOf(room, studio), sorted)
        assertEquals(listOf(studio, room), feed)
        val filtered = filterListings(feed, "", ListingFilters(
            district = District.HaiBaTrung,
            maxRent = 4_200_000,
            minArea = 28,
            amenities = setOf(Amenity.Balcony),
        ))
        assertEquals(listOf(studio), filtered)
    }

    @Test
    fun moveInDateIncludesImmediateRoomsAndTheAvailabilityDateItself() {
        val availability = LocalDate.of(2026, 12, 15)
        val futureStudio = studio.copy(availableFrom = availability)
        val feed = listOf(futureStudio, room)

        assertEquals(listOf(room), filterListings(feed, "", ListingFilters(moveInOn = availability.minusDays(1))))
        assertEquals(feed, filterListings(feed, "", ListingFilters(moveInOn = availability)))
        assertEquals(feed, filterListings(feed, "", ListingFilters()))
    }

    private fun listing(id: String, name: String, district: District, rent: Int, area: Int, amenities: Set<Amenity>) = Listing(
        id = id,
        title = name,
        areaName = "Hà Nội",
        district = district,
        type = RoomType.Room,
        areaSquareMeters = area,
        maxOccupants = 2,
        rent = rent,
        deposit = rent,
        fixedServiceFee = 0,
        electricityPerKwh = 0,
        waterPerPerson = 0,
        amenities = amenities,
        availableFrom = null,
        rules = "",
        contactDisplayName = "",
        contactDescription = "",
        photos = emptyList(),
    )
}
