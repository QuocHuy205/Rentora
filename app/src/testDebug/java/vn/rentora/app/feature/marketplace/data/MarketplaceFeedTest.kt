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
        var connected: Boolean? = false
        val repository = MarketDemoModule.marketplaceRepository { connected }
        val initial = repository.feed.value as ListingFeed.Available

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
        val repository = MarketDemoModule.marketplaceRepository { false }
        repository.refresh()

        val retry = launch(start = CoroutineStart.UNDISPATCHED) { repository.refresh() }
        repository.clearPrivateState()
        retry.cancelAndJoin()

        val feed = repository.feed.value as ListingFeed.Available
        assertEquals(ListingFeed.Status.Offline, feed.status)
        assertTrue(feed.listings.isNotEmpty())
        assertTrue(feed.savedIds.isEmpty())
    }
}
