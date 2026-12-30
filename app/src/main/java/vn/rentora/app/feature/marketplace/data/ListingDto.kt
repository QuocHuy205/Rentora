package vn.rentora.app.feature.marketplace.data

import java.time.Instant
import java.time.OffsetDateTime
import java.time.LocalDate
import kotlinx.serialization.json.*
import vn.rentora.app.data.*
import vn.rentora.app.feature.marketplace.domain.*

internal fun JsonObject.priceLines() = this["fees"]?.jsonArray.orEmpty().map {
    val line = it.jsonObject
    PriceLine(line.text("kind"), line.text("label"), line.text("cadence"), line.text("pricing_mode"),
        line.optional("amount_vnd")?.toLong(), line.optional("unit_label"))
}

internal class ListingDto(private val row: JsonObject) {
    fun published(catalog: Catalog, now: Instant = Instant.now()): Listing? = with(row) {
        val expiry = optional("expires_at")?.let { OffsetDateTime.parse(it).toInstant() } ?: return null
        if (!expiry.isAfter(now)) return null
        val area = text("area_m2").toBigDecimal()
        val code = text("area_code")
        val amenities = strings("amenity_codes").associateWith { catalog.amenities[it] ?: it }
        val lines = priceLines()
        fun rate(kind: String, mode: String) = lines.singleOrNull {
            it.kind == kind && it.cadence == "monthly" && it.mode == mode
        }?.amount
        Listing(uuid(), text("title"), catalog.areas[code] ?: code, null,
            RoomType.entries.single { it.name.lowercase() == text("room_type") }, area.toInt(), number("capacity").toInt(),
            number("rent_vnd"), number("deposit_vnd"), rate("service","fixed"), rate("electricity","per_use"),
            rate("water","per_person"), emptySet(), optional("available_from_on")?.let(LocalDate::parse),
            optional("description").orEmpty(), "", "",
            strings("photo_asset_ids").map { ListingPhoto(id(it), PhotoCategory.LivingSpace) },
            Publication(code, area, lines, number("monthly_known_fixed_vnd"), flag("has_unestimated_monthly_fees"),
                amenities, flag("host_verified"), flag("listing_verified"), expiry))
    }
}

internal fun ListingFilters.parameters(cursor: String?, pageSize: Int) = args(
    "area_codes" to strings(listOfNotNull(areaCode)), "rent_min" to minRent, "rent_max" to maxRent,
    "room_type" to type?.name?.lowercase(), "amenity_codes" to strings(amenityCodes.sorted()),
    "desired_start_on" to moveInOn?.toString(), "min_area_m2" to minArea,
    "sort" to when (sort) {
        ListingSort.Newest -> "newest"
        ListingSort.LowestRent -> "lowest_rent"
        ListingSort.Largest -> "largest"
    }, "cursor" to cursor, "limit" to pageSize,
)
