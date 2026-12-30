package vn.rentora.app.data

import java.time.Instant
import java.time.LocalDate
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.*
import vn.rentora.app.feature.marketplace.presentation.MarketplaceViewModel
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import vn.rentora.app.feature.management.*
import vn.rentora.app.feature.management.data.*
import vn.rentora.app.feature.marketplace.data.*
import vn.rentora.app.feature.marketplace.domain.*
import vn.rentora.app.feature.marketplace.presentation.MarketplaceUiState
import vn.rentora.core.network.*

@OptIn(ExperimentalCoroutinesApi::class)
class RealMarketTest {
    private val first = "00000000-0000-0000-0000-000000000001"
    private val second = "00000000-0000-0000-0000-000000000002"
    private val areas = Catalog(mapOf("zone" to "Đà Nẵng"), mapOf("wifi" to "Wi-Fi"))
    private fun row(key: String = first) = Json.parseToJsonElement("""
        {"id":"$key","title":"Căn hộ","area_m2":30.75,"capacity":2,"room_type":"apartment",
        "area_code":"zone","rent_vnd":9000000000,"deposit_vnd":5000000000,
        "monthly_known_fixed_vnd":9000000000,"has_unestimated_monthly_fees":true,
        "amenity_codes":["wifi"],"photo_asset_ids":[],"available_from_on":null,
        "expires_at":"2099-01-01T00:00:00Z","host_verified":true,"listing_verified":false,
        "address_exact":"never show","fees":[{"kind":"other","mode":null,"label":"Khác",
        "cadence":"monthly","pricing_mode":"unknown","amount_vnd":null,"unit_label":null}]}
    """).jsonObject
    private fun page(vararg items: JsonObject, cursor: String? = null) = buildJsonObject {
        put("items", JsonArray(items.toList()))
        put("next_cursor", cursor)
    }

    @Test fun publicDtoKeepsLargeVndDecimalsAndUnknowns() {
        val listing = checkNotNull(ListingDto(row()).published(areas))
        assertEquals(9_000_000_000L, listing.rent)
        assertEquals(5_000_000_000L, listing.deposit)
        assertEquals("30.75", listing.areaLabel)
        assertNull(listing.availableFrom)
        assertNull(listing.publication!!.fees.single().amount)
        assertTrue(listing.publication.hostVerified)
        assertFalse(listing.toString().contains("never show"))
        assertEquals("Wi-Fi", listing.publication.facilities["wifi"])
    }

    @Test fun publicExpiryIsExclusive() {
        assertNull(ListingDto(row()).published(areas, Instant.parse("2099-01-01T00:00:00Z")))
        assertNotNull(ListingDto(row()).published(areas, Instant.parse("2098-12-31T23:59:59Z")))
    }

    @Test fun searchKeepsOpenRangeDateAndOpaqueCursor() {
        val query = ListingFilters(minRent = 5_000_000_000, moveInOn = LocalDate.of(2027,1,1),
            sort = ListingSort.Largest, amenityCodes = setOf("b","a")).parameters("a+/=", 20)
        assertEquals(5_000_000_000L, query.number("p_rent_min"))
        assertEquals(JsonNull, query["p_rent_max"])
        assertEquals("a+/=", query.text("p_cursor"))
        assertEquals("largest", query.text("p_sort"))
        assertEquals(listOf("a","b"), query.strings("p_amenity_codes"))
        assertEquals("2027-01-01", query.text("p_desired_start_on"))
    }

    @Test fun pagingMaintainsServerOrderAndDeduplicatesIds() = runBlocking {
        val result = collectPages { if (it == null) page(row(second), cursor = second) else page(row(second), row()) }
        assertEquals(listOf(second, first), result.map { it.uuid() })
    }

    @Test fun repeatedCursorCannotLoopForever() = runBlocking {
        assertEquals(DataIssue.Cursor, (runCatching { collectPages { page(row(),cursor = first) } }
            .exceptionOrNull() as DataFailure).issue)
    }

    @Test fun mutationsKeepKeysAcrossLostResponseOnly() {
        val attempt = WriteAttempt()
        val input = args("expected_version" to 1, "active" to true)
        val key = attempt.arguments("save_room",input)
        assertEquals(key, attempt.arguments("save_room",input))
        assertNotEquals(key, WriteAttempt().arguments("save_room",input))
        assertNotEquals(key, attempt.arguments("archive_asset",input))
        assertNotEquals(key, attempt.arguments("save_room",args("expected_version" to 2)))
    }

    @Test fun independentFinanceStatsAreNotOccupancyEstimates() {
        val stats = Json.parseToJsonElement("""{"inventory":null,"finance":{"net_rental_receipts_vnd":-20000000000,
            "outstanding_now_vnd":5000,"deposit_balance_now_vnd":300}}""").jsonObject.statistics()
        assertNull(stats.rooms)
        assertEquals("-20000000000", stats.receipts.toString())
        assertEquals("300", stats.deposit.toString())
    }

    @Test fun nonEditorFeesSurviveDraftEdit() {
        val extra = PriceLine("other","Phí một lần","once","fixed",5000,null)
        val unknown = PriceLine("water","Nước","monthly","unknown",null,null)
        val edit = ManagementListingInput(first,"T",100,50,3000,null,null,"","","",emptyList())
        val changed = edit.lines(listOf(extra,unknown))
        assertTrue(changed.containsAll(listOf(extra,unknown)))
        assertEquals(3000L,changed.last().amount)
        assertEquals(JsonNull,unknown.payload()["amount_vnd"])
    }

    @Test fun errorMappingDistinguishesConflictRateLimitAndRevocation() {
        assertEquals(ManagementMessage.Conflict, DataIssue.Conflict.managementMessage())
        assertEquals(ManagementMessage.Quota, DataIssue.RateLimit.managementMessage())
        assertEquals(ManagementMessage.AccessRevoked, DataIssue.Denied.managementMessage())
        assertEquals(MarketError.Unavailable, DataIssue.Missing.marketError())
    }

    private class Scope : RequestScope {
        var active: SessionReference? = object : SessionReference { override val authUserId = "user" }
        override fun reference() = active
    }
    private val scope = Scope()
    private val api = object : DataApi {
        var handler: suspend (String, JsonObject) -> JsonObject = { _, _ -> page(row()) }
        override suspend fun view(name: String, query: Map<String,String>,session: SessionReference?) = JsonArray(emptyList())
        override suspend fun rpc(name: String, arguments: JsonObject, session: SessionReference?) = handler(name,arguments)
        override suspend fun image(asset: String, session: SessionReference?) = error("Unexpected image")
        override suspend fun upload(intent: JsonObject, bytes: ByteArray, mime: String, evidence: Boolean, session: SessionReference) =
            error("Unexpected upload")
    }
    private val cache = object : PublicCache {
        var stored: Pair<JsonArray,Catalog>? = null
        override suspend fun store(page: JsonArray, catalog: Catalog) { stored = page to catalog }
        override suspend fun recent() = stored
    }
    private val market = DevMarketplace(api,scope,cache)

    @Test fun lateSearchCannotReplaceNewerFilters() = runBlocking {
        val held = CompletableDeferred<Unit>()
        api.handler = { _, parameters ->
            if (parameters.strings("p_area_codes").isEmpty()) {
                held.await()
                page(row())
            } else page(row(second))
        }
        val old = launch(start = CoroutineStart.UNDISPATCHED) { market.refresh() }
        market.search(ListingFilters(areaCode = "zone"), false)
        held.complete(Unit)
        old.join()
        assertEquals(second, (market.feed.value as ListingFeed.Available).listings.single().id)
    }

    @Test fun networkFailureCanOnlyRestoreDefaultPublicFeed() = runBlocking {
        market.refresh()
        api.handler = { _, _ -> throw DataFailure(DataIssue.Offline) }
        market.refresh()
        val offline = market.feed.value as ListingFeed.Available
        assertEquals(ListingFeed.Status.Offline, offline.status)
        assertTrue(offline.savedIds.isEmpty())
        market.search(ListingFilters(maxRent = 10), false)
        assertEquals(ListingFeed.Unavailable, market.feed.value)
    }

    @Test fun sameAccountDifferentSessionRejectsInFlightResult() = runBlocking {
        val client = ScopedApi(api, scope)
        api.handler = { _, _ ->
            scope.active = object : SessionReference { override val authUserId = "user" }
            page(row())
        }
        assertEquals(DataIssue.Denied, (runCatching { client.call("list_properties", args()) }
            .exceptionOrNull() as DataFailure).issue)
    }

    @Test fun ambiguousFavoriteRetryUsesTheSameKey() = runBlocking {
        val keys = mutableListOf<String>()
        api.handler = { _, arguments ->
            keys += arguments.text("p_idempotency_key")
            throw DataFailure(DataIssue.Offline)
        }
        repeat(2) { market.setSaved(first, true) }
        market.setSaved(first, false)
        assertEquals(keys[0], keys[1])
        assertNotEquals(keys[1], keys[2])
    }

    @Test fun remoteResultsAreNotLocallyResortedOrMaskedByMockDistricts() {
        val listing = checkNotNull(ListingDto(row()).published(areas))
        val ui = MarketplaceUiState(ListingFeed.Available(listOf(listing),emptySet()),"can ho",
            ListingFilters(areaCode = "zone"),online = true)
        assertEquals(listOf(first),ui.matches.map { it.id })
    }

    @Test fun replacementAfterFailedAttachmentReusesDraftAndVersion() = runBlocking {
        val room = ManagementRoom(first, second, "R", 1, ManagementRoomType.Room, 20, 2, 0, 0,
            ManagementRoomStatus.Available)
        val input = ManagementListingInput(first, "A", 100, 50, null, null, null, "", "", "", listOf("photo"))
        val operation = Operation()
        val writes = ManagementWrites(ScopedApi(api, scope), MediaFiles { _, _ -> throw DataFailure(DataIssue.Invalid) },
            ManagementUiState(rooms = listOf(room)), operation)
        val bodies = mutableListOf<JsonObject>()
        api.handler = { name, params ->
            assertEquals("save_listing", name)
            bodies += params
            buildJsonObject {
                put("resource_id", second); put("status", "draft"); put("version", bodies.size); put("replayed", false)
            }
        }
        val action = ManagementUiAction.SaveListing(null, input, false, "editor")
        assertEquals(DataIssue.Invalid, (runCatching { writes.execute(action) }.exceptionOrNull() as DataFailure).issue)
        writes.execute(action.copy(input = input.copy(title = "B", photoUris = emptyList())))
        assertEquals(2, bodies.size)
        assertNull(bodies.first().optional("p_listing_id"))
        assertEquals(second, bodies.last().text("p_listing_id"))
        assertEquals(1L, bodies.last().number("p_expected_version"))
    }

    @Test fun ambiguousDraftCreationReplaysIdenticalCommand() = runBlocking {
        val operation = Operation()
        val room = ManagementRoom(first, second, "R", 1, ManagementRoomType.Room, 20, 2, 0, 0,
            ManagementRoomStatus.Available)
        val writes = ManagementWrites(ScopedApi(api, scope), MediaFiles { _, _ -> error("Unexpected file") },
            ManagementUiState(rooms = listOf(room)), operation)
        val action = ManagementUiAction.SaveListing(null, ManagementListingInput(
            first, "A", 100, 50, null, null, null, "", "", "", emptyList()), false)
        val bodies = mutableListOf<JsonObject>()
        api.handler = { _, params ->
            bodies += params
            if (bodies.size == 1) throw DataFailure(DataIssue.Offline)
            buildJsonObject {
                put("resource_id", second); put("status", "draft"); put("version", 1); put("replayed", true)
            }
        }
        assertTrue(runCatching { writes.execute(action) }.isFailure)
        assertTrue(writes.execute(action).replayed)
        assertEquals(bodies.first(), bodies.last())
    }

    @Test fun concurrentFavoriteAndCancellationDoNotSignalSuccess() = runBlocking {
        val keys = mutableListOf<String>()
        val blocked = CompletableDeferred<Unit>()
        api.handler = { _, arguments ->
            keys += arguments.text("p_idempotency_key")
            blocked.await()
            throw DataFailure(DataIssue.Offline)
        }
        val inFlight = launch(start = CoroutineStart.UNDISPATCHED) { market.setSaved(first, true) }
        market.setSaved(first, true)
        assertEquals(1, keys.size)
        inFlight.cancelAndJoin()
        assertTrue(market.requests.value.saving.isEmpty())
        assertNull(market.requests.value.error)
        blocked.complete(Unit)
        market.setSaved(first, true)
        assertEquals(keys.first(), keys.last())
    }

    @Test fun timestampsUseInstantAndVietnamCalendar() {
        val offset = JsonObject(row() + ("expires_at" to JsonPrimitive("2099-01-01T07:00:00+07:00")))
        assertNull(ListingDto(offset).published(areas, Instant.parse("2099-01-01T00:00:00Z")))
        val report = buildJsonObject {
            put("id", first); put("listing_id", second); put("reason_code", "price"); put("status", "resolved")
            put("created_at", "2026-12-31T17:00:00.012345+00:00")
        }.report()
        assertEquals("01/01/2027 00:00", report.createdOnLabel)
    }

    @Test fun moneyEditorPreservesLargeWholeVndWithoutAcceptingFractionalInput() {
        assertEquals(4_500_000_000L, "4.500.000.000".amountOrNull())
        assertEquals(1_000_000_000_000L, "1000000000000".amountOrNull())
        assertNull("1.50".amountOrNull())
        assertNull("1000000000001".amountOrNull())
    }

    @Test fun marketplaceViewModelCancelsSupersededSearchAndKeepsFilterOnDetail() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val firstCancelled = CompletableDeferred<Unit>()
            api.handler = { _, args ->
                if (args.strings("p_area_codes").isEmpty()) {
                    try { awaitCancellation() } finally { firstCancelled.complete(Unit) }
                }
                page(row(second))
            }
            val model = MarketplaceViewModel(market, SavedStateHandle())
            try {
                runCurrent()
                val filters = ListingFilters(areaCode = "zone")
                model.applyFilters(filters)
                runCurrent()
                assertTrue(firstCancelled.isCompleted)
                assertEquals(second, model.uiState.value.matches.single().id)
                model.detail(second)
                runCurrent()
                assertEquals(filters, model.uiState.value.filters)
                assertNull(model.uiState.value.listing(second))
            } finally {
                model.viewModelScope.coroutineContext.job.cancelAndJoin()
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun managementViewModelBlocksDoubleSubmitAndClearsPrivateData() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val pending = CompletableDeferred<Unit>()
            val repo = object : ManagementRepository {
                override val state = MutableStateFlow(ManagementUiState(hostAccess = true, accountAccess = true))
                var calls = 0
                override fun snapshot() = state.value
                override suspend fun refresh() {}
                override suspend fun apply(action: ManagementUiAction): ManagementResult {
                    calls++
                    pending.await()
                    return ManagementResult(ManagementMessage.Saved)
                }
                override suspend fun clearPrivateState() { state.value = ManagementUiState() }
            }
            var invalidations = 0
            val model = ManagementViewModel(repo) { invalidations++ }
            val observer = backgroundScope.launch { model.state.collect() }
            try {
                repeat(2) { model.onAction(ManagementDestination.Listings, ManagementUiAction.PauseListing(first, 1)) }
                runCurrent()
                assertEquals(1, repo.calls)
                assertTrue(model.state.value.busy)
                assertEquals(0, invalidations)
                pending.complete(Unit)
                runCurrent()
                assertEquals(1, invalidations)
                model.reset()
                runCurrent()
                assertFalse(model.state.value.hostAccess)
                assertNull(model.state.value.message)
            } finally {
                observer.cancelAndJoin()
                model.viewModelScope.coroutineContext.job.cancelAndJoin()
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun resubmissionPreservesCoverOrderAndUsesServerVersion() = runBlocking {
        val room = ManagementRoom(first, second, "R", 1, ManagementRoomType.Room, 20, 2, 0, 0,
            ManagementRoomStatus.Available)
        for (status in listOf(ManagementListingStatus.Rejected, ManagementListingStatus.Expired, ManagementListingStatus.Paused)) {
            val existing = ManagementListing(second, first, "Test", 5000, 0, status, 5, photoUris = listOf(first, second))
            val draft = ManagementListingInput(first, "Test", 5000, 0, null, null, null, "", "", "", listOf(second, first))
            val writes = ManagementWrites(ScopedApi(api,scope), MediaFiles { _, _ -> error("Unexpected upload") },
                ManagementUiState(rooms = listOf(room)), Operation())
            val calls = mutableListOf<String>()
            api.handler = { name, body ->
                calls += name
                if (name == "save_listing") {
                    assertEquals(listOf(second, first), body.strings("p_photo_asset_ids"))
                    assertEquals(5L, body.number("p_expected_version"))
                } else assertEquals(6L, body.number("p_expected_version"))
                buildJsonObject {
                    put("resource_id", second); put("replayed", false); put("version", 5 + calls.size)
                    put("status", if (name == "save_listing") status.name.lowercase() else "in_review")
                }
            }
            assertEquals("in_review", writes.execute(ManagementUiAction.SaveListing(existing, draft, true)).status)
            assertEquals(listOf("save_listing", "submit_listing"), calls)
        }
    }
}
