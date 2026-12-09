package vn.rentora.app.feature.marketplace.data

import android.content.Context
import android.net.ConnectivityManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.domain.Amenity
import vn.rentora.app.feature.marketplace.domain.District
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.domain.ListingPhoto
import vn.rentora.app.feature.marketplace.domain.MarketplaceRepository
import vn.rentora.app.feature.marketplace.domain.PhotoCategory
import vn.rentora.app.feature.marketplace.domain.RoomType

internal fun roomArtwork(key: String): Int? = when (key) {
    "rentora_room_bach_khoa" -> R.drawable.rentora_room_bach_khoa
    "rentora_room_cau_giay" -> R.drawable.rentora_room_cau_giay
    "rentora_room_minh_khai" -> R.drawable.rentora_room_minh_khai
    else -> null
}

@Module
@InstallIn(SingletonComponent::class)
object MarketDemoModule {
    @Provides
    @Singleton
    fun provideMarketplaceRepository(@ApplicationContext context: Context): MarketplaceRepository =
        marketplaceRepository { context.hasActiveNetwork() }

    internal fun marketplaceRepository(networkAvailable: () -> Boolean? = { true }): MarketplaceRepository =
        DemoMarketplaceRepository(networkAvailable)
}

private val initialSavedIds = setOf("bach-khoa", "cau-giay", "withdrawn-studio")

internal fun marketplacePreviewFeed() = ListingFeed.Available(listings, initialSavedIds)

private class DemoMarketplaceRepository(private val networkAvailable: () -> Boolean?) : MarketplaceRepository {
    private val state = MutableStateFlow<ListingFeed>(ListingFeed.Loading)
    private val refreshLock = Mutex()
    private val feedLock = Any()
    private var savedIds = initialSavedIds
    override val feed = state.asStateFlow()

    override suspend fun refresh() {
        if (!refreshLock.tryLock()) return
        val previous = synchronized(feedLock) {
            (state.value as? ListingFeed.Available).also { cached ->
                state.value = cached?.copy(status = ListingFeed.Status.Refreshing) ?: ListingFeed.Loading
            }
        }
        try {
            delay(240)
            val connected = networkAvailable()
            synchronized(feedLock) {
                state.value = when (connected) {
                    true -> ListingFeed.Available(listings, savedIds)
                    false -> previous?.copy(savedIds = savedIds, status = ListingFeed.Status.Offline) ?: ListingFeed.Unavailable
                    null -> previous?.copy(savedIds = savedIds, status = ListingFeed.Status.RefreshFailed) ?: ListingFeed.Unavailable
                }
            }
        } finally {
            synchronized(feedLock) {
                state.value = when (val current = state.value) {
                    ListingFeed.Loading -> ListingFeed.Unavailable
                    is ListingFeed.Available -> if (current.status == ListingFeed.Status.Refreshing && previous != null) {
                        current.copy(status = previous.status)
                    } else current
                    ListingFeed.Unavailable -> current
                }
            }
            refreshLock.unlock()
        }
    }

    override fun setSaved(listingId: String, enabled: Boolean) {
        if (enabled && listings.none { it.id == listingId }) return
        synchronized(feedLock) {
            updateSavedIds(if (enabled) savedIds + listingId else savedIds - listingId)
        }
    }

    override fun clearPrivateState() {
        synchronized(feedLock) { updateSavedIds(emptySet()) }
    }

    private fun updateSavedIds(ids: Set<String>) {
        savedIds = ids
        val current = state.value as? ListingFeed.Available ?: return
        state.value = current.copy(savedIds = savedIds)
    }
}

private fun Context.hasActiveNetwork(): Boolean? {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return null
    return try {
        manager.activeNetwork != null
    } catch (_: SecurityException) {
        null
    }
}

private val listings = listOf(
    Listing(
        id = "bach-khoa",
        title = "Studio ban công thoáng, gần ĐH Bách Khoa",
        areaName = "Phường Bách Khoa, Hai Bà Trưng",
        district = District.HaiBaTrung,
        type = RoomType.Studio,
        areaSquareMeters = 28,
        maxOccupants = 2,
        rent = 4_200_000,
        deposit = 4_200_000,
        fixedServiceFee = 150_000,
        electricityPerKwh = 3_800,
        waterPerPerson = 100_000,
        amenities = setOf(Amenity.AirConditioning, Amenity.Balcony, Amenity.WashingMachine, Amenity.Parking),
        availableFrom = LocalDate.of(2026, 12, 15),
        rules = "Giờ giấc tự do bằng khóa vân tay. Không nuôi thú cưng. Hợp đồng tối thiểu 6 tháng.",
        contactDisplayName = "Chú Minh",
        contactDescription = "Quản lý Nhà trọ Kim Hoa",
        photos = listOf(ListingPhoto("rentora_room_bach_khoa", PhotoCategory.LivingSpace)),
    ),
    Listing(
        id = "cau-giay",
        title = "Phòng trọ khép kín yên tĩnh, ngõ 68 Cầu Giấy",
        areaName = "Phường Quan Hoa, Cầu Giấy",
        district = District.CauGiay,
        type = RoomType.Room,
        areaSquareMeters = 22,
        maxOccupants = 2,
        rent = 3_500_000,
        deposit = 3_500_000,
        fixedServiceFee = 100_000,
        electricityPerKwh = 3_700,
        waterPerPerson = 90_000,
        amenities = setOf(Amenity.AirConditioning, Amenity.Parking),
        availableFrom = null,
        rules = "Giữ yên tĩnh sau 22 giờ. Chỗ để xe ở tầng 1.",
        contactDisplayName = "Cô Hoa",
        contactDescription = "Quản lý Nhà trọ Cầu Giấy",
        photos = listOf(ListingPhoto("rentora_room_cau_giay", PhotoCategory.LivingSpace)),
    ),
    Listing(
        id = "minh-khai",
        title = "Căn hộ mini bếp riêng, thang máy Minh Khai",
        areaName = "Khu vực Minh Khai, Hai Bà Trưng",
        district = District.HaiBaTrung,
        type = RoomType.Apartment,
        areaSquareMeters = 32,
        maxOccupants = 2,
        rent = 4_600_000,
        deposit = 4_600_000,
        fixedServiceFee = 200_000,
        electricityPerKwh = 3_800,
        waterPerPerson = 100_000,
        amenities = setOf(Amenity.AirConditioning, Amenity.Kitchen, Amenity.WashingMachine),
        availableFrom = null,
        rules = "Hợp đồng tối thiểu 6 tháng. Có khu vực để xe riêng.",
        contactDisplayName = "Anh Tuấn",
        contactDescription = "Chủ tin đăng",
        photos = listOf(ListingPhoto("rentora_room_minh_khai", PhotoCategory.KitchenAndBalcony)),
    ),
    Listing(
        id = "hoang-cau",
        title = "Căn hộ mini có bếp riêng, gần hồ Hoàng Cầu",
        areaName = "Phường Ô Chợ Dừa, Đống Đa",
        district = District.DongDa,
        type = RoomType.Apartment,
        areaSquareMeters = 32,
        maxOccupants = 3,
        rent = 5_400_000,
        deposit = 5_400_000,
        fixedServiceFee = 200_000,
        electricityPerKwh = 3_800,
        waterPerPerson = 100_000,
        amenities = setOf(Amenity.AirConditioning, Amenity.Kitchen, Amenity.Parking),
        availableFrom = LocalDate.of(2027, 1, 1),
        rules = "Bếp riêng. Giữ yên tĩnh từ 22 giờ.",
        contactDisplayName = "Anh Tuấn",
        contactDescription = "Chủ tin đăng",
        photos = emptyList(),
    ),
)
