package vn.rentora.app.feature.management.data

import java.security.MessageDigest
import kotlinx.serialization.json.*
import vn.rentora.app.data.*
import vn.rentora.app.feature.management.*
import vn.rentora.app.feature.marketplace.domain.PriceLine
import vn.rentora.core.network.*

internal data class MediaFile(val bytes: ByteArray, val mime: String)
internal fun interface MediaFiles { suspend fun read(uri: String, evidence: Boolean): MediaFile }

internal class Operation {
    val commands = WriteAttempt()
    var draft: CommandResult? = null
    val uploads = mutableMapOf<String, WriteAttempt>()
    val finished = mutableMapOf<String, String>()
}

internal fun ManagementListingInput.lines(existing: List<PriceLine>): List<PriceLine> {
    val result = existing.toMutableList()
    fun change(kind: String, label: String, mode: String, amount: Long?, unit: String?) {
        val matches = result.filter { it.kind == kind && it.cadence == "monthly" && it.mode == mode }
        if (matches.size > 1) {
            if (amount != null) throw DataFailure(DataIssue.Invalid)
            return
        }
        val previous = matches.singleOrNull()
        when {
            previous == null && amount != null -> result += PriceLine(kind, label, "monthly", mode, amount, unit)
            previous != null && amount == null -> result.remove(previous)
            previous != null -> result[result.indexOf(previous)] = previous.copy(amount = amount)
        }
    }
    change("electricity", "Điện", "per_use", electricity, "kWh")
    change("water", "Nước", "per_person", water, "người")
    change("service", "Dịch vụ", "fixed", serviceFee, null)
    return result
}

internal fun PriceLine.payload() = buildJsonObject {
    put("kind", kind); put("label", label); put("cadence", cadence)
    put("pricing_mode", mode); put("amount_vnd", amount); put("unit_label", unit)
}

internal class ManagementWrites(
    private val server: ScopedApi, private val files: MediaFiles,
    private val state: ManagementUiState, private val operation: Operation,
) {
    private suspend fun write(name: String, vararg fields: Pair<String, Any?>) =
        server.write(operation.commands, name, args(*fields))

    private fun room(id: String) = state.rooms.singleOrNull { it.id == id } ?: throw DataFailure(DataIssue.Missing)

    suspend fun execute(action: ManagementUiAction): CommandResult = when (action) {
        is ManagementUiAction.SaveHouse -> with(action.input) {
            if (action.house == null) write("create_property", "name" to name, "area_code" to district,
                "address_exact" to address, "status" to if (draft) "draft" else "active")
            else write("update_property", "property_id" to action.house.id, "name" to name, "area_code" to district,
                "address_exact" to address, "status" to if (draft) "draft" else "active", "expected_version" to action.house.version)
        }
        is ManagementUiAction.SaveRoom -> with(action.input) {
            val target = when (status) {
                ManagementRoomStatus.Available -> if (draft) "draft" else "active"
                ManagementRoomStatus.Maintenance -> "out_of_service"
                else -> throw DataFailure(DataIssue.Invalid)
            }
            write("save_room", "property_id" to houseId, "room_id" to action.room?.id, "name" to name, "code" to code,
                "floor" to floor, "capacity" to capacity, "area_m2" to exactArea,
                "room_type" to if (type == ManagementRoomType.MiniApartment) "apartment" else type.name.lowercase(),
                "reason" to reason?.takeIf { target == "out_of_service" }, "status" to target,
                "expected_version" to (action.room?.version ?: 0))
        }
        is ManagementUiAction.ArchiveRoom -> write("archive_asset", "property_id" to room(action.roomId).houseId,
            "kind" to "room", "asset_id" to action.roomId, "expected_version" to action.version)
        is ManagementUiAction.ArchiveHouse -> write("archive_asset", "property_id" to action.houseId,
            "kind" to "property", "asset_id" to action.houseId, "expected_version" to action.version)
        is ManagementUiAction.UpdateMember -> with(action.member) {
            if (owner || action.version == null) throw DataFailure(DataIssue.Denied)
            write("change_property_membership", "property_id" to action.houseId, "account_id" to id,
                "active" to active, "can_manage_rooms" to (active && canManageRooms),
                "can_manage_listings" to (active && canManageListings), "can_manage_finances" to (active && canViewFinance),
                "expected_version" to action.version)
        }
        is ManagementUiAction.SaveListing -> save(action)
        is ManagementUiAction.PauseListing -> write("pause_listing", "listing_id" to action.listingId, "expected_version" to action.version)
        is ManagementUiAction.ArchiveListing -> write("archive_listing", "listing_id" to action.listingId, "expected_version" to action.version)
        is ManagementUiAction.SubmitReport -> write("submit_report", "listing_id" to action.listingId,
            "reason_code" to action.reason.name.lowercase(), "note" to action.description.ifBlank { null }, "evidence_asset_id" to null)
        is ManagementUiAction.SubmitVerification -> {
            val asset = upload(action.attachmentUri, action.houseId, action.listingId, true)
            write("submit_verification", "property_id" to action.houseId, "listing_id" to action.listingId,
                "evidence_asset_id" to asset, "note" to action.note.ifBlank { null })
        }
        else -> throw DataFailure(DataIssue.Invalid)
    }

    private suspend fun upload(uri: String, property: String, listing: String?, evidence: Boolean): String {
        val file = files.read(uri, evidence)
        val digest = MessageDigest.getInstance("SHA-256").digest(file.bytes).joinToString("") { "%02x".format(it) }
        val slot = "$property/$listing/$evidence/$uri/$digest"
        operation.finished[slot]?.let { return it }
        val attempt = operation.uploads.getOrPut(slot) { WriteAttempt() }
        val intent = server.call("begin_upload", attempt.arguments("begin_upload", args(
            "purpose" to if (evidence) "verification_evidence" else "listing_photo", "property_id" to property,
            "listing_id" to listing, "mime" to file.mime, "bytes" to file.bytes.size)))
        val asset = try {
            server.api.upload(intent, file.bytes, file.mime, evidence, server.ref)
        } catch (failure: DataFailure) {
            // A rejected or expired intent cannot be reused. Ambiguous transport failures keep the same key.
            if (failure.issue == DataIssue.Invalid) operation.uploads.remove(slot)
            throw failure
        }
        server.scope.validate(server.ref)
        operation.finished[slot] = asset
        return asset
    }

    private suspend fun save(action: ManagementUiAction.SaveListing): CommandResult = with(action.input) {
        val previous = action.listing
        val property = room(roomId).houseId
        val lines = JsonArray(lines(previous?.feeLines.orEmpty()).map(PriceLine::payload))
        suspend fun saveContent(target: String?, version: Long, photos: List<String>) =
            write("save_listing", "property_id" to property, "room_id" to roomId, "listing_id" to target,
                "title" to title, "rent_vnd" to rent, "deposit_vnd" to deposit, "description" to description,
                "available_from_on" to availableFrom?.toString(), "fees" to lines, "amenity_codes" to strings(facilityCodes.sorted()),
                "photo_asset_ids" to strings(photos), "expected_version" to version)

        val resumed = operation.draft
        val draft = if (previous == null) resumed ?: saveContent(null, 0, emptyList()).also {
            operation.draft = it
        } else null
        val listingId = previous?.id ?: checkNotNull(draft).id
        val assets = photoUris.map {
            if (it in previous?.photoUris.orEmpty()) id(it) else upload(it, property, listingId, false)
        }
        val saved = if (draft != null && resumed == null && assets.isEmpty()) draft
            else saveContent(listingId, previous?.version ?: checkNotNull(draft).version, assets)
        if (action.submit && saved.status !in setOf("in_review", "published"))
            write("submit_listing", "listing_id" to listingId, "expected_version" to saved.version)
        else saved
    }
}
