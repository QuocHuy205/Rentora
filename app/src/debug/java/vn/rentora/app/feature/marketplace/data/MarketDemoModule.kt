package vn.rentora.app.feature.marketplace.data

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    fun marketplaceRepository(): MarketplaceRepository = DemoMarketplaceRepository()
}

private class DemoMarketplaceRepository : MarketplaceRepository {
    private val saved = MutableStateFlow(setOf("bach-khoa", "cau-giay", "withdrawn-studio"))
    private val state = MutableStateFlow<ListingFeed>(ListingFeed.Available(listings, saved.value))
    override val feed = state.asStateFlow()

    override suspend fun refresh() {
        state.value = ListingFeed.Loading
        try {
            delay(240)
        } finally {
            state.value = ListingFeed.Available(listings, saved.value)
        }
    }

    override fun setSaved(listingId: String, enabled: Boolean) {
        if (listings.none { it.id == listingId } && listingId !in saved.value) return
        saved.update { if (enabled) it + listingId else it - listingId }
        publishSaved()
    }

    override fun clearPrivateState() {
        saved.value = emptySet()
        publishSaved()
    }

    private fun publishSaved() {
        state.update { current ->
            if (current is ListingFeed.Available) current.copy(savedIds = saved.value) else current
        }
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
        availableFrom = "15/12",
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
        availableFrom = "01/01",
        rules = "Bếp riêng. Giữ yên tĩnh từ 22 giờ.",
        contactDisplayName = "Anh Tuấn",
        contactDescription = "Chủ tin đăng",
        photos = emptyList(),
    ),
)
