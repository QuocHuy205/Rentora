package vn.rentora.app.feature.marketplace.data

import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import vn.rentora.app.data.*
import vn.rentora.app.feature.marketplace.domain.*
import vn.rentora.core.network.*

internal fun DataIssue.marketError() = when (this) {
    DataIssue.Offline, DataIssue.Unavailable -> MarketError.Network
    DataIssue.Invalid, DataIssue.Cursor -> MarketError.Invalid
    DataIssue.Conflict -> MarketError.Conflict
    DataIssue.Missing -> MarketError.Unavailable
    DataIssue.Denied, DataIssue.StepUp -> MarketError.Permission
    DataIssue.RateLimit -> MarketError.Quota
}

internal class DevMarketplace(
    private val api: DataApi,
    private val scope: RequestScope,
    private val cache: PublicCache,
    private val pageSize: Int = 20,
) : OnlineMarketplace {
    private val data = MutableStateFlow<ListingFeed>(ListingFeed.Loading)
    override val feed = data.asStateFlow()
    private val state = MutableStateFlow(MarketRequests())
    override val requests = state.asStateFlow()
    private val favoriteLock = Mutex()
    private var saved = linkedMapOf<String, Listing?>()
    private val attempts = mutableMapOf<String, Pair<Boolean, WriteAttempt>>()
    private var filters = ListingFilters()
    private var catalog: Catalog? = null
    private var cursor: String? = null
    private var generation = 0
    private var detailGeneration = 0
    private var privateGeneration = 0

    private fun publish(items: List<Listing>, status: ListingFeed.Status = ListingFeed.Status.Current) {
        data.value = ListingFeed.Available(items, saved.keys.toSet(), status, cursor != null, saved.values.filterNotNull(), catalog)
    }

    private fun updateSaved() {
        val available = data.value as? ListingFeed.Available ?: return
        publish(available.listings, available.status)
    }

    override suspend fun refresh() = search(filters, false)

    override suspend fun search(filters: ListingFilters, next: Boolean) {
        if (next && (cursor == null || filters != this.filters)) return
        val ticket = ++generation
        val prior = (data.value as? ListingFeed.Available)?.takeIf { this.filters == filters }
        this.filters = filters
        val start = cursor.takeIf { next }
        if (!next) cursor = null
        data.value = prior?.copy(status = ListingFeed.Status.Refreshing, more = false) ?: ListingFeed.Loading
        try {
            checkedData {
                val lookup = if (next) checkNotNull(catalog) else api.catalog()
                val page = api.rpc("search_listings", filters.parameters(start, pageSize), null)
                val rows = page.getValue("items").jsonArray
                val listings = rows.mapNotNull { ListingDto(it.jsonObject).published(lookup) }
                currentCoroutineContext().ensureActive()
                if (generation != ticket) return@checkedData
                if (!next && filters == ListingFilters()) optionalCache { cache.store(rows, lookup) }
                if (generation != ticket) return@checkedData
                catalog = lookup
                cursor = page.optional("next_cursor")?.takeUnless { it == start }
                val old = if (next) prior?.listings.orEmpty() else emptyList()
                publish((old + listings).distinctBy(Listing::id).filter { it.publication?.expires?.isAfter(Instant.now()) == true })
            }
        } catch (failure: DataFailure) {
            if (generation != ticket) return
            if (next && failure.issue == DataIssue.Cursor) return search(filters, false)
            val offline = failure.issue in setOf(DataIssue.Offline, DataIssue.Unavailable)
            val fallback = if (offline && filters == ListingFilters()) optionalCache {
                cache.recent()?.let { (rows, lookup) -> lookup to rows.mapNotNull { ListingDto(it.jsonObject).published(lookup) } }
            } else null
            if (generation != ticket) return
            cursor = null
            if (fallback != null) {
                catalog = fallback.first
                publish(fallback.second, ListingFeed.Status.Offline)
            } else data.value = ListingFeed.Unavailable
            state.update { it.copy(error = failure.issue.marketError()) }
        }
    }

    private suspend fun <T> optionalCache(block: suspend () -> T): T? = try { block() }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    override suspend fun detail(id: String) {
        val ticket = ++detailGeneration
        state.update { it.copy(selected = id, detail = null, detailStatus = ListingFeed.Status.Refreshing) }
        try {
            val listing = checkedData {
                if (!validId(id)) return@checkedData null
                val lookup = catalog ?: api.catalog()
                val row = api.view("listing_detail", mapOf("id" to "eq.$id", "select" to "listing"), null).singleOrNull()
                row?.jsonObject?.get("listing")?.takeUnless { it is JsonNull }?.let { ListingDto(it.jsonObject).published(lookup) }
            }
            currentCoroutineContext().ensureActive()
            if (ticket != detailGeneration) return
            state.update { it.copy(detail = listing, detailStatus = ListingFeed.Status.Current) }
            if (listing == null) {
                if (saved.containsKey(id)) saved[id] = null
                (data.value as? ListingFeed.Available)?.let { publish(it.listings.filterNot { item -> item.id == id }) }
                if (filters == ListingFilters()) refresh()
            }
        } catch (failure: DataFailure) {
            if (ticket == detailGeneration) state.update {
                it.copy(detailStatus = ListingFeed.Status.RefreshFailed, error = failure.issue.marketError())
            }
        }
    }

    override suspend fun favorites() = favoriteLock.withLock {
        val reference = scope.reference() ?: return@withLock clearPrivateState()
        val ticket = privateGeneration
        state.update { it.copy(checkingFavorites = true) }
        try {
            readSaved(reference)
        } finally {
            if (ticket == privateGeneration) state.update { it.copy(checkingFavorites = false) }
        }
    }

    private suspend fun readSaved(reference: SessionReference) {
        val ticket = privateGeneration
        try {
            checkedData {
                val lookup = catalog ?: api.catalog()
                val items = linkedMapOf<String, Listing?>()
                var after: String? = null
                do {
                    val query = mutableMapOf("select" to "listing_id,available,listing,created_at",
                        "order" to "listing_id.asc", "limit" to "50")
                    after?.let { query["listing_id"] = "gt.$it" }
                    val rows = api.view("my_favorites", query, reference)
                    rows.forEach {
                        val row = it.jsonObject
                        val key = row.uuid("listing_id")
                        val listing = if (row.flag("available")) ListingDto(row.getValue("listing").jsonObject).published(lookup) else null
                        require(listing == null || listing.id == key)
                        items[key] = listing
                    }
                    after = rows.lastOrNull()?.jsonObject?.uuid("listing_id")?.takeIf { rows.size == 50 && after != it }
                } while (after != null)
                currentCoroutineContext().ensureActive()
                scope.validate(reference)
                if (ticket != privateGeneration) return@checkedData
                saved = items
                state.update { it.copy(favoritesFailed = false) }
                updateSaved()
            }
        } catch (failure: DataFailure) {
            if (ticket != privateGeneration) return
            saved.clear()
            updateSaved()
            state.update { it.copy(favoritesFailed = true, error = failure.issue.marketError()) }
        }
    }

    override suspend fun setSaved(listingId: String, enabled: Boolean) {
        val id = listingId
        val saved = enabled
        if (id in state.value.saving) return
        val ticket = privateGeneration
        state.update { it.copy(saving = it.saving + id, error = null) }
        try {
            favoriteLock.withLock {
                if (ticket != privateGeneration) return
                val ref = scope.requireUser()
                val action = attempts[id]?.takeIf { it.first == saved }?.second ?: WriteAttempt()
                attempts[id] = saved to action
                val result = checkedData { ScopedApi(api, scope, ref).write(action, "set_favorite",
                    args("listing_id" to id, "saved" to saved)) }
                attempts.remove(id)
                if (result.id != id || result.status != (if (saved) "saved" else "unsaved")) throw DataFailure(DataIssue.Unavailable)
                readSaved(ref)
            }
        } catch (failure: DataFailure) {
            if (failure.issue !in setOf(DataIssue.Offline, DataIssue.Unavailable)) attempts.remove(id)
            if (failure.issue == DataIssue.Denied) clearPrivateState()
            state.update { it.copy(error = failure.issue.marketError()) }
        } finally {
            if (ticket == privateGeneration) state.update { it.copy(saving = it.saving - id) }
        }
    }


    override fun clearPrivateState() {
        privateGeneration++
        saved.clear()
        attempts.clear()
        state.update { it.copy(saving = emptySet(), checkingFavorites = false, favoritesFailed = false) }
        updateSaved()
    }
    override fun dismissError() { state.update { it.copy(error = null) } }
    override suspend fun image(id: String): ByteArray? = try {
        if (validId(id)) api.image(id, null) else null
    } catch (_: DataFailure) { null }

    private fun validId(value: String) = runCatching { id(value) }.isSuccess
}
