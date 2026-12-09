package vn.rentora.app.feature.management

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import vn.rentora.app.feature.marketplace.data.MarketDemoModule
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.presentation.MarketplaceUiState
import vn.rentora.app.feature.marketplace.presentation.withoutPublicListings

class ManagedListingVisibilityTest {
    @Test
    fun aPausedOrPendingListingIsUnavailableWithoutRemovingItsBookmark() = runBlocking {
        val management = managementRepository()
        val repository = MarketDemoModule.marketplaceRepository()
        repository.refresh()
        val catalog = repository.feed.value as ListingFeed.Available
        val marketState = MarketplaceUiState(feed = catalog.copy(status = ListingFeed.Status.Offline))
        val original = management.snapshot().listings.single { it.id == "listing-301" }
        assertEquals(emptySet<String>(), unpublishedManagedListingIds(management.snapshot()))

        val pause = management.apply(ManagementUiAction.PauseListing(original.id, original.version))
        assertEquals(ManagementMessage.Saved, pause.message)
        val paused = management.snapshot().listings.single { it.id == original.id }
        assertEquals(ManagementListingStatus.Paused, paused.status)
        val filtered = marketState.withoutPublicListings(unpublishedManagedListingIds(management.snapshot()))
        assertEquals(listOf("cau-giay", "minh-khai", "hoang-cau"), filtered.allListings.map(Listing::id))
        assertEquals(catalog.savedIds, filtered.savedIds)
        assertEquals(ListingFeed.Status.Offline, (filtered.feed as ListingFeed.Available).status)

        val submit = management.apply(ManagementUiAction.SaveListing(paused, paused.withRules("Giữ yên tĩnh từ 22 giờ."), submit = true))
        assertEquals(ManagementMessage.Submitted, submit.message)
        assertEquals(ManagementListingStatus.Pending, management.snapshot().listings.single { it.id == original.id }.status)
        assertEquals(setOf("bach-khoa"), unpublishedManagedListingIds(management.snapshot()))

        management.clearPrivateState()
        assertEquals(marketState, marketState.withoutPublicListings(unpublishedManagedListingIds(management.snapshot())))
    }

    @Test
    fun rejectedFixtureCanBeCorrectedAndResubmittedWithoutPublishingIt() = runBlocking {
        val management = managementRepository()
        val rejected = management.snapshot().listings.single { it.status == ManagementListingStatus.Rejected }
        assertNotNull(rejected.rejectionReason)
        val correctedRules = "Giữ yên tĩnh từ 22 giờ và sử dụng khóa riêng."
        val submit = management.apply(ManagementUiAction.SaveListing(rejected, rejected.withRules(correctedRules), submit = true))
        assertEquals(ManagementMessage.Submitted, submit.message)
        val updated = management.snapshot().listings.single { it.id == rejected.id }
        assertEquals(ManagementListingStatus.Pending, updated.status)
        assertEquals(correctedRules, updated.rules)
        assertEquals(rejected.photoUris, updated.photoUris)
        assertFalse(management.snapshot().listings.any { it.status == ManagementListingStatus.Rejected })
        assertEquals(emptySet<String>(), unpublishedManagedListingIds(management.snapshot()))
    }

    private fun ManagementListing.withRules(value: String) = ManagementListingInput(
        roomId = roomId,
        title = title,
        rent = rent,
        deposit = deposit,
        electricity = electricity,
        water = water,
        serviceFee = serviceFee,
        amenities = amenities,
        rules = value,
        description = description,
        photoUris = photoUris,
    )
}
