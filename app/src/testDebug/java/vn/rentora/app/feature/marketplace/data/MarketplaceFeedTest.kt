package vn.rentora.app.feature.marketplace.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.rentora.app.feature.marketplace.domain.ListingFeed

class MarketplaceFeedTest {
    @Test
    fun refreshKeepsContentAndFavoriteChangesAndIgnoresConcurrentRequests() = runBlocking {
        var checks = 0
        val repository = MarketDemoModule.marketplaceRepository {
            checks++
            true
        }
        repository.refresh()
        checks = 0
        val initial = repository.feed.value as ListingFeed.Available

        val refresh = launch(start = CoroutineStart.UNDISPATCHED) { repository.refresh() }
        assertEquals(initial.copy(status = ListingFeed.Status.Refreshing), repository.feed.value)
        repository.setSaved("withdrawn-studio", false)
        repository.refresh()
        refresh.join()

        assertEquals(initial.copy(savedIds = initial.savedIds - "withdrawn-studio"), repository.feed.value)
        assertEquals(1, checks)
    }

    @Test
    fun offlineAndFailedRefreshKeepTheLastSnapshotUntilRetrySucceeds() = runBlocking {
        var connected: Boolean? = true
        val repository = MarketDemoModule.marketplaceRepository { connected }
        repository.refresh()
        val initial = repository.feed.value as ListingFeed.Available

        connected = false
        repository.refresh()
        assertEquals(initial.copy(status = ListingFeed.Status.Offline), repository.feed.value)

        connected = null
        repository.refresh()
        assertEquals(initial.copy(status = ListingFeed.Status.RefreshFailed), repository.feed.value)

        connected = true
        repository.refresh()
        assertEquals(initial, repository.feed.value)
    }

    @Test
    fun cancellationRestoresOfflineStatusWithoutRestoringPrivateFavorites() = runBlocking {
        var connected = true
        val repository = MarketDemoModule.marketplaceRepository { connected }
        repository.refresh()
        connected = false
        repository.refresh()

        val retry = launch(start = CoroutineStart.UNDISPATCHED) { repository.refresh() }
        repository.clearPrivateState()
        retry.cancelAndJoin()

        val feed = repository.feed.value as ListingFeed.Available
        assertEquals(ListingFeed.Status.Offline, feed.status)
        assertTrue(feed.listings.isNotEmpty())
        assertTrue(feed.savedIds.isEmpty())
    }

    @Test
    fun firstLoadShowsNoCachedListingAndRetryPublishesTheFixture() = runBlocking {
        var connected = false
        val repository = MarketDemoModule.marketplaceRepository { connected }
        assertEquals(ListingFeed.Loading, repository.feed.value)

        repository.refresh()
        assertEquals(ListingFeed.Unavailable, repository.feed.value)

        connected = true
        val retry = launch(start = CoroutineStart.UNDISPATCHED) { repository.refresh() }
        assertEquals(ListingFeed.Loading, repository.feed.value)
        retry.join()

        val feed = repository.feed.value as ListingFeed.Available
        assertEquals(ListingFeed.Status.Current, feed.status)
        assertTrue(feed.listings.isNotEmpty())
        assertTrue("bach-khoa" in feed.savedIds)
    }

    @Test
    fun cancellingColdRetryCanBeRetriedWithoutRestoringClearedFavorites() = runBlocking {
        val repository = MarketDemoModule.marketplaceRepository { true }
        val refresh = launch(start = CoroutineStart.UNDISPATCHED) { repository.refresh() }
        repository.clearPrivateState()
        refresh.cancelAndJoin()
        assertEquals(ListingFeed.Unavailable, repository.feed.value)

        repository.refresh()
        val feed = repository.feed.value as ListingFeed.Available
        assertTrue(feed.listings.isNotEmpty())
        assertTrue(feed.savedIds.isEmpty())
    }
}
