package vn.rentora.app.feature.management.data

import java.time.OffsetDateTime
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.*
import vn.rentora.app.data.*
import vn.rentora.app.feature.management.*
import vn.rentora.app.feature.marketplace.data.priceLines
import vn.rentora.app.feature.marketplace.domain.Catalog

private val vietnam = ZoneId.of("Asia/Ho_Chi_Minh")

internal fun JsonObject.house(catalog: Catalog, detail: JsonObject, members: List<JsonObject>): ManagementHouse {
    val code = text("area_code")
    val owner = text("role") == "owner"
    return ManagementHouse(uuid(), text("name"), catalog.areas[code] ?: code, detail.optional("address_exact").orEmpty(),
        number("version"), flag("can_manage_rooms"), flag("can_manage_listings"), owner, owner, flag("can_manage_finances"),
        members.filter { it.text("status") == "active" }.map {
            ManagementMember(it.uuid("account_id"), it.optional("display_name")?.ifBlank { null } ?: it.uuid("account_id"),
                it.text("role") == "owner", canManageRooms = it.flag("can_manage_rooms"),
                canManageListings = it.flag("can_manage_listings"), canViewFinance = it.flag("can_manage_finances"))
        }, text("status") == "archived", code, text("status") == "draft")
}

internal fun JsonObject.room(property: String, reference: Boolean): ManagementRoom {
    if (!reference) require(uuid("property_id") == property)
    val status = when (text("status")) {
        "archived" -> ManagementRoomStatus.Archived
        "out_of_service" -> ManagementRoomStatus.Maintenance
        "draft", "active" -> ManagementRoomStatus.Available
        else -> error("Unknown room status")
    }
    val area = optional("area_m2")?.toBigDecimal()
    val type = when (optional("room_type")) {
        "room" -> ManagementRoomType.Room
        "apartment" -> ManagementRoomType.MiniApartment
        "studio" -> ManagementRoomType.Studio
        null -> { require(reference); ManagementRoomType.Room }
        else -> error("Unknown room type")
    }
    // Legacy editor defaults are never displayed for references or submitted as financial values.
    return ManagementRoom(uuid(), property, text("code"), optional("floor")?.toInt() ?: 0, type,
        area?.toInt() ?: 0, optional("capacity")?.toInt() ?: 0, 0, 0, status, optional("version")?.toLong() ?: 0,
        optional("out_of_service_reason"), name = text("name"), exactArea = area,
        referenceOnly = reference, draft = text("status") == "draft")
}

internal fun JsonObject.managedListing(catalog: Catalog): ManagementListing {
    val lines = priceLines()
    val codes = strings("amenity_codes").toSet()
    val status = when (text("status")) {
        "draft" -> ManagementListingStatus.Draft
        "in_review" -> ManagementListingStatus.Pending
        "published" -> ManagementListingStatus.Published
        "paused" -> ManagementListingStatus.Paused
        "rejected" -> ManagementListingStatus.Rejected
        "expired" -> ManagementListingStatus.Expired
        else -> error("Inactive listing")
    }
    fun rate(kind: String, mode: String) = lines.singleOrNull {
        it.kind == kind && it.cadence == "monthly" && it.mode == mode
    }?.amount
    return ManagementListing(uuid(), uuid("room_id"), text("title"), number("rent_vnd"), number("deposit_vnd"),
        status, number("version"), rate("electricity", "per_use"), rate("water", "per_person"), rate("service", "fixed"),
        codes.joinToString(", ") { catalog.amenities[it] ?: it }, description = text("description"),
        photoUris = strings("photo_asset_ids").map(::id), availableFrom = optional("available_from_on")?.let(LocalDate::parse),
        feeLines = lines, facilityCodes = codes)
}

internal fun JsonObject.report(): ManagementReport {
    val status = when (text("status")) {
        "submitted" -> ManagementReportStatus.Received
        "in_review" -> ManagementReportStatus.InReview
        "resolved" -> ManagementReportStatus.Resolved
        "dismissed" -> ManagementReportStatus.Dismissed
        else -> error("Unknown report status")
    }
    val reason = ManagementReportReason.entries.single { it.name.lowercase() == text("reason_code") }
    val at = OffsetDateTime.parse(text("created_at")).atZoneSameInstant(vietnam).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
    return ManagementReport(uuid(), uuid("listing_id"), uuid("listing_id").take(8), at, reason, "", status)
}

internal fun JsonObject.statistics(): PropertyStats {
    val inventory = this["inventory"] as? JsonObject
    val finance = this["finance"] as? JsonObject
    return PropertyStats(inventory?.number("rooms"), inventory?.number("occupied_now_rooms"), inventory?.number("planned_reserved_rooms"),
        finance?.text("net_rental_receipts_vnd")?.toBigInteger(), finance?.text("outstanding_now_vnd")?.toBigInteger(),
        finance?.text("deposit_balance_now_vnd")?.toBigInteger())
}

internal suspend fun ScopedApi.loadManagement(): ManagementUiState {
    val catalog = api.catalog()
    val rows = pages("list_properties")
    val rooms = mutableListOf<ManagementRoom>()
    val listings = mutableListOf<ManagementListing>()
    val stats = mutableMapOf<String, PropertyStats>()
    val verification = mutableMapOf<String, List<ManagementVerification>>()
    val start = LocalDate.now(vietnam).withDayOfMonth(1)
    val houses = rows.map { row ->
        val key = row.uuid()
        val detail = if (row.flag("can_manage_rooms")) call("get_property", args("property_id" to key)) else row
        val members = if (row.text("role") == "owner") pages("get_property_members", key) else emptyList()
        val house = row.house(catalog, detail, members)
        if (house.archived) return@map house
        if (house.canManageRooms || house.canManageListings) {
            rooms += pages(if (house.canManageRooms) "list_rooms" else "room_references", key)
                .map { it.room(key, !house.canManageRooms) }
        }
        if (house.canViewFinance || house.canManageRooms) {
            stats[key] = call("property_stats", args("property_id" to key, "from_on" to start.toString(),
                "to_on" to start.plusMonths(1).toString())).statistics()
        }
        if (house.canManageListings) {
            pages("list_managed_listings", key).filterNot { it.text("status") in setOf("removed","archived") }.forEach {
                val listing = call("get_managed_listing", args("listing_id" to it.uuid()))
                require(listing.uuid("property_id") == key && listing.uuid() == it.uuid())
                listings += listing.managedListing(catalog)
            }
            verification[key] = pages("list_property_verifications", key).map { item ->
                val status = ManagementVerificationStatus.entries.single { it.name.lowercase() == item.text("status") }
                ManagementVerification(status, caseId = item.uuid(), listingId = item.optional("listing_id"))
            }
        }
        house
    }
    val reports = pages("list_my_reports").filter { it.optional("listing_id") != null }
        .sortedByDescending { OffsetDateTime.parse(it.text("created_at")) }.map { it.report() }
    scope.validate(ref)
    return ManagementUiState(hostAccess = true, accountAccess = true, canCreateHouse = true,
        houses = houses, rooms = rooms, listings = listings, reports = reports, stats = stats,
        catalog = catalog, verificationHistory = verification,
        verificationByHouse = verification.mapValues { (_, history) ->
            history.filter { it.listingId == null }.currentVerification()
        })
}
