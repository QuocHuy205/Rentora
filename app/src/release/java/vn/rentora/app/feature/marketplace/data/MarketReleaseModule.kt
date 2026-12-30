package vn.rentora.app.feature.marketplace.data

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.domain.MarketplaceRepository

@Suppress("UNUSED_PARAMETER")
internal fun roomArtwork(key: String): Int? = null

@Module
@InstallIn(SingletonComponent::class)
object MarketReleaseModule {
    @Provides
    @Singleton
    fun marketplaceRepository(): MarketplaceRepository = object : MarketplaceRepository {
        override val feed = MutableStateFlow<ListingFeed>(ListingFeed.Unavailable).asStateFlow()
        override suspend fun refresh() = Unit
        override suspend fun setSaved(listingId: String, enabled: Boolean) = Unit
        override fun clearPrivateState() = Unit
    }
}
