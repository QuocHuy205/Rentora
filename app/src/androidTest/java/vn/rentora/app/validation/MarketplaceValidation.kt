package vn.rentora.app.validation

import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.Bundle
import dagger.hilt.android.EntryPointAccessors
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import vn.rentora.app.BuildConfig
import vn.rentora.app.data.*
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.management.*
import vn.rentora.app.feature.management.data.*
import vn.rentora.app.feature.marketplace.data.*
import vn.rentora.app.feature.marketplace.domain.*
import vn.rentora.core.network.*

internal suspend fun Instrumentation.runMarketplace(mode: String, socket: String?) {
    check(BuildConfig.RENTORA_ENVIRONMENT == "dev")
    check(BuildConfig.SUPABASE_URL.trimEnd('/') == "https://mzrzxqsmdwnvkjgwejve.supabase.co")
    val context = targetContext.applicationContext
    val graph = EntryPointAccessors.fromApplication(context, ValidationEntryPoint::class.java)
    val sessions = graph.sessions().accounts
    val client = SupabaseDataApi(graph.connection(), graph.configuration())
    fun mark(value: String) = sendStatus(2, Bundle().apply { putString("mvp_check", value) })
    val api = object : DataApi by client {
        override suspend fun upload(intent: kotlinx.serialization.json.JsonObject, bytes: ByteArray, mime: String,
            evidence: Boolean, session: SessionReference): String {
            mark("upload")
            return client.upload(intent, bytes, mime, evidence, session).also { mark("ready") }
        }
    }
    val cache = RoomPublicCache(context)
    val files = MediaFiles { _, _ ->
        val png = ByteArrayOutputStream().use {
            val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff3578ba.toInt())
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            it.toByteArray()
        }
        MediaFile(png, "image/png")
    }

    val fixture = readAuthFixture(socket, "mvp")
    val email = fixture.getString("email")
    check(email.matches(Regex("mvp-[0-9a-f-]{36}-[ab]@example[.]test")))
    val extra = fixture.getJSONObject("mvp")
    val code = extra.getString("code")
    check(code.matches(Regex("mvp_[0-9a-f]{12}")))
    val owner = email.endsWith("-a@example.test")
    if (mode in setOf("mvp_owner","mvp_archive")) check(owner)
    if (mode in setOf("mvp_owner", "mvp_archive", "mvp_favorites")) {
        sessions.state.first { it.session == AccountSession.Guest }
        check(graph.interactiveAuth().signIn(email, fixture.getString("password")) == EmailAuthResult.Accepted)
    }
    if (mode in setOf("mvp_public","mvp_offline")) {
        sessions.state.first { it.session == AccountSession.Guest }
    } else {
        val active = sessions.state.first { it.session is AccountSession.Active }.session as AccountSession.Active
        check(active.authUserId == fixture.getString("authId") && active.identity.accountId == fixture.getString("accountId"))
        check(active.identity.email == email && active.authUserId != active.identity.accountId)
    }
    val access = AccountScope(sessions)
    val host = DevManagement(api, access, files)
    val market = DevMarketplace(api, access, cache, pageSize = 1)
    suspend fun write(action: ManagementUiAction, expected: ManagementMessage = ManagementMessage.Saved) {
        val result = host.apply(action)
        if (result.message != expected) mark("write_" + result.message)
        check(result.message == expected)
    }
    suspend fun logout() {
        sessions.signOut()
        sessions.state.first { it.session == AccountSession.Guest }
        check(access.reference() == null)
    }
    when (mode) {
        "mvp_owner" -> {
            host.refresh()
            check(host.snapshot().accountAccess && host.snapshot().houses.isEmpty())
            mark("create_property")
            write(ManagementUiAction.SaveHouse(null, ManagementHouseInput("Synthetic $code", code, "Private $code")))
            val house = host.snapshot().houses.single()
            check(house.canManageMembers && house.canManageRooms && house.canManageListings)
            write(ManagementUiAction.SaveHouse(house, ManagementHouseInput("Dev $code", code, "Private $code")))
            write(ManagementUiAction.SaveHouse(house, ManagementHouseInput("Stale", code, "Private $code")), ManagementMessage.Conflict)
            write(ManagementUiAction.SaveHouse(null, ManagementHouseInput("Control $code", code, "Control $code")))
            mark("membership")
            val current = host.snapshot().houses.single { it.id == house.id }
            write(ManagementUiAction.UpdateMember(house.id, ManagementMember(extra.getString("manager"), "Synthetic",
                owner = false, canManageListings = true), current.version))
            repeat(2) { index ->
                mark("room_$index")
                val input = ManagementRoomInput(house.id, "R$index", 1, ManagementRoomType.Studio, 20, 2,
                    0, 0, ManagementRoomStatus.Available, exactArea = "20.75".toBigDecimal())
                write(ManagementUiAction.SaveRoom(null, input))
                val room = host.snapshot().rooms.single { it.code == input.code }
                check(room.exactArea?.toPlainString() == "20.75")
                write(ManagementUiAction.SaveRoom(room, input.copy(name = "Edited")))
                write(ManagementUiAction.ArchiveRoom(room.id, room.version), ManagementMessage.Conflict)
                mark("listing_$index")
                val draft = ManagementListingInput(room.id, "Synthetic $code $index", 4_500_000_000L + index,
                    5_000_000_000L, 4000, null, 100000, "", "", "Test only", listOf("synthetic"),
                    LocalDate.of(2030, 1, 1), setOf(code))
                write(ManagementUiAction.SaveListing(null, draft, false))
                val listing = host.snapshot().listings.single { it.roomId == room.id }
                check(listing.photoUris.size == 1 && listing.status == ManagementListingStatus.Draft)
                check(host.photo(listing.photoUris.single()) != null)
                write(ManagementUiAction.SaveListing(listing, draft.copy(photoUris = listing.photoUris,
                    description = "Synthetic acceptance"), true), ManagementMessage.Submitted)
            }
            mark("verification")
            write(ManagementUiAction.SubmitVerification(house.id, "Synthetic", "evidence"), ManagementMessage.Submitted)
            val state = host.snapshot()
            check(state.verificationByHouse[house.id]?.status == ManagementVerificationStatus.Pending)
            check(state.listings.all { it.status == ManagementListingStatus.Pending })
            check(state.stats[house.id]?.rooms == 2L && state.stats[house.id]?.receipts?.signum() == 0)
            logout()
        }
        "mvp_public" -> {
            val filter = ListingFilters(areaCode = code, amenityCodes = setOf(code), type = RoomType.Studio,
                minArea = 20, minRent = 1, sort = ListingSort.LowestRent, moveInOn = LocalDate.of(2030, 1, 1))
            market.search(filter, false)
            val first = market.feed.value as ListingFeed.Available
            check(first.more && first.listings.size == 1 && first.listings.first().rent == 4_500_000_000L)
            market.search(filter, true)
            val rows = (market.feed.value as ListingFeed.Available).listings
            check(rows.size == 2 && rows.first().id == first.listings.first().id)
            val listing = rows.first()
            mark("public_detail")
            market.detail(listing.id)
            check(market.requests.value.detail?.publication?.knownMonthly == 4_500_100_000L)
            check(market.requests.value.detail?.contactDisplayName == "")
            check(market.image(listing.photos.single().key) != null)
            market.detail("invalid")
            check(market.requests.value.detail == null)
            market.search(filter.copy(maxRent = 2), false)
            check((market.feed.value as ListingFeed.Available).listings.isEmpty())
            market.search(ListingFilters(), false)
            check(cache.recent() != null)
        }
        "mvp_offline" -> {
            market.refresh()
            check((market.feed.value as ListingFeed.Available).status == ListingFeed.Status.Offline)
            check(access.reference() == null)
        }
        "mvp_favorites" -> {
            host.refresh()
            val state = host.snapshot()
            val house = state.houses.single()
            check(house.id == extra.getString("house") && house.canManageListings && !house.canManageRooms)
            check(house.address.isBlank() && house.members.isEmpty() && state.rooms.all { it.referenceOnly })
            check(state.stats.isEmpty())
            val listing = extra.getString("listing")
            mark("favorites")
            market.refresh()
            market.setSaved(listing, true)
            market.setSaved(listing, true)
            check((market.feed.value as ListingFeed.Available).savedIds == setOf(listing))
            mark("report")
            val report = ManagementUiAction.SubmitReport(listing, "Synthetic", ManagementReportReason.Price, "Synthetic")
            write(report, ManagementMessage.Submitted)
            write(report, ManagementMessage.Submitted)
            check(host.snapshot().reports.single().listingId == listing)
            val scoped = ScopedApi(api, access)
            for (target in listOf(house.id, extra.getString("other"))) {
                val issue = try { scoped.pages("list_rooms", target); null } catch (failure: DataFailure) { failure.issue }
                check(issue == DataIssue.Missing)
            }
        }
        "mvp_rooms", "mvp_finance" -> {
            host.refresh()
            val state = host.snapshot()
            val house = state.houses.single()
            check(house.id == extra.getString("house") && !house.canManageListings && !house.canManageMembers)
            check(state.listings.isEmpty() && state.verificationHistory.isEmpty())
            val stats = state.stats.getValue(house.id)
            if (mode == "mvp_finance") {
                check(house.canViewFinance && !house.canManageRooms && state.rooms.isEmpty())
                check(house.address.isBlank() && stats.rooms == null && stats.receipts?.signum() == 0)
            } else {
                check(house.canManageRooms && !house.canViewFinance && state.rooms.size == 2)
                check(state.rooms.none { it.referenceOnly } && stats.rooms == 2L && stats.receipts == null)
            }
            val refused = try { ScopedApi(api, access).pages("list_managed_listings", house.id); false }
                catch (failure: DataFailure) { failure.issue == DataIssue.Missing }
            check(refused)
        }
        "mvp_revoked" -> {
            val listing = extra.getString("listing")
            val house = extra.getString("house")
            host.refresh()
            check(host.snapshot().houses.isEmpty() && host.snapshot().listings.isEmpty())
            check(host.photo(extra.getString("asset")) == null)
            val refused = try { ScopedApi(api, access).pages("list_managed_listings", house); false }
                catch (failure: DataFailure) { failure.issue == DataIssue.Missing }
            check(refused)
            market.refresh()
            market.detail(listing)
            market.favorites()
            val page = market.feed.value as ListingFeed.Available
            check(market.requests.value.detail == null && page.savedIds == setOf(listing) && page.favorites?.isEmpty() == true)
            market.setSaved(listing, false)
            check((market.feed.value as ListingFeed.Available).savedIds.isEmpty())
            logout()
        }
        "mvp_archive" -> {
            host.refresh()
            market.refresh()
            market.favorites()
            check((market.feed.value as ListingFeed.Available).savedIds.isEmpty())
            val listing = host.snapshot().listings.single { it.id == extra.getString("listing") }
            check(listing.status == ManagementListingStatus.Paused)
            write(ManagementUiAction.ArchiveListing(listing.id, listing.version))
            val room = host.snapshot().rooms.single { it.id == listing.roomId }
            write(ManagementUiAction.ArchiveRoom(room.id, room.version))
            val houses = host.snapshot().houses
            check(houses.size == 2 && houses.all { it.areaCode == code })
            for (house in houses) write(ManagementUiAction.ArchiveHouse(house.id, house.version))
            check(host.snapshot().houses.all { it.archived })
            logout()
        }
    }
}
