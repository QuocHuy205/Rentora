package vn.rentora.app.feature.marketplace.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingCosts
import vn.rentora.app.feature.marketplace.domain.areaLabel
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.domain.PhotoCategory
import vn.rentora.core.designsystem.RentoraIcon
import vn.rentora.core.designsystem.RentoraLoading
import vn.rentora.core.designsystem.RentoraSymbol
import vn.rentora.core.designsystem.RentoraTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListingDetailsScreen(
    listing: Listing?,
    saved: Boolean,
    onBack: () -> Unit,
    onFavorite: () -> Unit,
    onGallery: () -> Unit,
    onReport: () -> Unit,
    onChat: (() -> Unit)?,
    onViewing: (() -> Unit)?,
    onRentalRequest: (() -> Unit)?,
    feed: ListingFeed,
    onRetry: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            RentoraTopAppBar(title = stringResource(R.string.market_details), onBack = onBack) {
                if (listing != null) {
                    FavoriteButton(saved, onFavorite)
                    IconButton(onClick = onReport) {
                        RentoraIcon(RentoraSymbol.Flag, stringResource(R.string.market_report))
                    }
                }
            }
        },
        bottomBar = {
            if (listing != null && (onChat != null || onViewing != null || onRentalRequest != null)) {
                Surface {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            onChat?.let {
                                IconButton(onClick = it) {
                                    RentoraIcon(RentoraSymbol.Chat, stringResource(R.string.market_chat))
                                }
                            }
                            onViewing?.let {
                                OutlinedButton(onClick = it, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                                    Text(stringResource(R.string.market_viewing))
                                }
                            }
                            onRentalRequest?.let {
                                Button(onClick = it, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                                    Text(stringResource(R.string.market_rental_request))
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (listing == null) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                ListingLoadState(feed, onRetry, onBack)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
                Box {
                    MarketPhoto(
                        listing.photos.firstOrNull()?.key,
                        listing.title,
                        Modifier.fillMaxWidth().aspectRatio(1.58f)
                            .clickable(enabled = listing.photos.isNotEmpty(), role = Role.Button, onClick = onGallery),
                    )
                    if (listing.photos.isNotEmpty()) {
                        Surface(
                            Modifier.align(Alignment.BottomEnd).padding(12.dp),
                            color = MaterialTheme.colorScheme.inverseSurface,
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(stringResource(R.string.market_photo_count, 1, listing.photos.size), Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                DetailSection {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(8.dp)) {
                            Text(typeLabel(listing.type), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(availability(listing), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(listing.title, style = MaterialTheme.typography.headlineSmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.market_price_month, formatNumber(listing.rent)), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.market_deposit_short, formatNumber(listing.deposit)), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.market_size_and_occupants, listing.areaLabel, listing.maxOccupants), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        RentoraIcon(RentoraSymbol.Location, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.market_approx_address, listing.areaName), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (listing.publication != null) PublishedCosts(listing.publication.fees, listing.rent, listing.deposit, listing.publication) else ListingCostSection(
                    listing.id,
                    ListingCosts(
                        listing.rent.toLong(),
                        listing.deposit.toLong(),
                        listing.fixedServiceFee,
                        listing.electricityPerKwh,
                        listing.waterPerPerson,
                    ),
                    listing.maxOccupants,
                    Modifier.padding(16.dp),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                DetailSection {
                    Text(stringResource(if (listing.publication == null) R.string.market_rules else R.string.market_listing_description), style = MaterialTheme.typography.titleLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listing.publication?.facilities?.values?.forEach { Text(it) }
                        listing.amenities.forEach { amenity -> Text(amenityLabel(amenity)) }
                    }
                    Text(listing.rules, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (listing.publication == null) DetailSection {
                    Text(listing.contactDisplayName, style = MaterialTheme.typography.titleMedium)
                    Text(listing.contactDescription, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun ListingCostSection(
    listingId: String,
    costs: ListingCosts,
    maxOccupants: Int,
    modifier: Modifier,
) {
    var electricity by rememberSaveable(listingId) { mutableIntStateOf(100) }
    var occupants by rememberSaveable(listingId) { mutableIntStateOf(1) }
    var editing by rememberSaveable(listingId) { mutableStateOf(false) }
    val estimate = costs.estimate(electricity, occupants)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.market_monthly_cost_heading), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.market_fixed_cost_heading), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CostLine(stringResource(R.string.market_rent_cost), costs.rent)
        CostLine(stringResource(R.string.market_service_fee), costs.fixedServiceFee)
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.market_variable_cost_heading), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { editing = true }) { Text(stringResource(R.string.market_modify_cost)) }
        }
        CostLine(stringResource(R.string.market_electricity_cost), estimate.electricity, estimated = true)
        costs.electricityPerKwh?.let {
            Text(stringResource(R.string.market_electricity_calculation, formatNumber(it), electricity), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        CostLine(stringResource(R.string.market_water_cost), estimate.water, estimated = true)
        costs.waterPerPerson?.let {
            Text(stringResource(R.string.market_water_calculation, formatNumber(it), occupants), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CostLine(stringResource(R.string.market_total_cost), estimate.monthly, estimated = true)
                val caption = if (estimate.monthly == null) R.string.market_total_cost_missing else R.string.market_total_cost_caption
                Text(stringResource(caption), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        CostLine(stringResource(R.string.market_deposit_once), costs.deposit)
        Text(stringResource(R.string.market_deposit_help), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    if (editing) {
        var units by rememberSaveable { mutableStateOf(electricity.toString()) }
        var residents by rememberSaveable { mutableStateOf(occupants.toString()) }
        val valid = units.toIntOrNull() != null && residents.toIntOrNull() in 1..maxOccupants
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.market_modify_cost)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberInput(units, { units = it }, R.string.market_electricity_units, Modifier.fillMaxWidth(), maxLength = 4)
                    NumberInput(residents, { residents = it }, R.string.market_occupant_count, Modifier.fillMaxWidth(), maxLength = 2)
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    electricity = units.toInt()
                    occupants = residents.toInt()
                    editing = false
                }) { Text(stringResource(R.string.market_calculate)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.market_close)) } },
        )
    }
}

@Composable
private fun DetailSection(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}

@Composable
private fun CostLine(label: String, amount: Number?, estimated: Boolean = false) {
    val value = if (amount == null) {
        stringResource(R.string.market_cost_unknown)
    } else {
        val money = stringResource(R.string.market_money, formatNumber(amount))
        if (estimated) stringResource(R.string.market_cost_estimate, money) else money
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun ListingGalleryScreen(
    listing: Listing?,
    saved: Boolean,
    onBack: () -> Unit,
    onFavorite: () -> Unit,
    feed: ListingFeed,
    onRetry: () -> Unit,
) {
    var category by rememberSaveable(listing?.id) { mutableStateOf<PhotoCategory?>(null) }
    var viewingPhoto by rememberSaveable(listing?.id) { mutableIntStateOf(-1) }
    val photos = listing?.photos.orEmpty()
    val selectedPhoto = photos.getOrNull(viewingPhoto)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            val title = if (listing == null) stringResource(R.string.market_gallery_title)
            else stringResource(R.string.market_gallery, photos.size)
            RentoraTopAppBar(title = title, onBack = onBack) {
                if (listing != null) FavoriteButton(saved, onFavorite)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (listing == null) {
                ListingLoadState(feed, onRetry, onBack)
            } else {
                GalleryPhotos(listing, category, { category = it }, { viewingPhoto = it })
            }
        }
    }
    if (selectedPhoto != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { viewingPhoto = -1 },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.inverseSurface),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                    IconButton(onClick = { viewingPhoto = -1 }) {
                        RentoraIcon(RentoraSymbol.Close, stringResource(R.string.market_close), tint = MaterialTheme.colorScheme.inverseOnSurface)
                    }
                }
                MarketPhoto(selectedPhoto.key, listing?.title.orEmpty(), Modifier.fillMaxWidth().aspectRatio(1.79f))
                Text(stringResource(R.string.market_photo_count, viewingPhoto + 1, photos.size), Modifier.align(Alignment.CenterHorizontally).padding(24.dp), color = MaterialTheme.colorScheme.inverseOnSurface)
            }
        }
    }
}

@Composable
private fun GalleryPhotos(
    listing: Listing,
    category: PhotoCategory?,
    onCategory: (PhotoCategory?) -> Unit,
    onOpen: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MarketChip(stringResource(R.string.market_all_photos, listing.photos.size), category == null) { onCategory(null) }
        if (listing.publication == null) PhotoCategory.entries.forEach { choice -> MarketChip(photoCategory(choice), choice == category) { onCategory(choice) } }
    }
    val displayed = listing.photos.withIndex().filter { category == null || it.value.category == category }
    if (displayed.isEmpty()) {
        Text(stringResource(R.string.market_photo_category_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(displayed, key = { it.index }) { (index, photo) ->
                val label = if (listing.publication != null) listing.title else photoCategory(photo.category)
                val description = stringResource(R.string.market_gallery_photo_description, index + 1, listing.photos.size, label)
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1.36f).clip(RoundedCornerShape(16.dp))
                        .semantics { contentDescription = description }
                        .clickable(role = Role.Button) { onOpen(index) }) {
                        MarketPhoto(photo.key, null, Modifier.matchParentSize())
                        Surface(
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clearAndSetSemantics {},
                            color = MaterialTheme.colorScheme.inverseSurface,
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(stringResource(R.string.market_photo_index, index + 1, listing.photos.size),
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ListingLoadState(feed: ListingFeed, onRetry: () -> Unit, onBack: () -> Unit) {
    val status = (feed as? ListingFeed.Available)?.status
    when {
        feed == ListingFeed.Loading || status == ListingFeed.Status.Refreshing ->
            RentoraLoading(Modifier.fillMaxSize(), stringResource(R.string.market_listing_loading))
        feed == ListingFeed.Unavailable || status == ListingFeed.Status.Offline || status == ListingFeed.Status.RefreshFailed -> MarketMessage(
            icon = RentoraSymbol.Search,
            title = stringResource(R.string.market_listing_load_error),
            message = stringResource(R.string.market_load_error_help),
            action = stringResource(R.string.market_retry),
            onAction = onRetry,
        )
        else -> MarketMessage(
            icon = RentoraSymbol.Search,
            title = stringResource(R.string.market_listing_unavailable),
            message = stringResource(R.string.market_listing_unavailable_help),
            action = stringResource(R.string.market_back),
            onAction = onBack,
        )
    }
}

@Composable
private fun photoCategory(category: PhotoCategory): String = stringResource(when (category) {
    PhotoCategory.LivingSpace -> R.string.market_photo_living_space
    PhotoCategory.KitchenAndBalcony -> R.string.market_photo_kitchen_balcony
})

@Composable
internal fun FavoritesScreen(
    feed: MarketplaceUiState,
    onBack: () -> Unit,
    onExplore: () -> Unit,
    onListing: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRetry: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            val title = if (feed.savedIds.isEmpty()) stringResource(R.string.market_favorites)
            else stringResource(R.string.market_favorites_count, feed.savedIds.size)
            RentoraTopAppBar(title, onBack = onBack)
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val listingFeed = feed.feed) {
                ListingFeed.Loading -> RentoraLoading(Modifier.fillMaxSize(), stringResource(R.string.market_favorites_loading))
                ListingFeed.Unavailable -> MarketMessage(
                    icon = RentoraSymbol.Heart,
                    title = stringResource(R.string.market_favorites_load_error),
                    message = stringResource(R.string.market_load_error_help),
                    action = stringResource(R.string.market_retry),
                    onAction = onRetry,
                )
                is ListingFeed.Available -> Column(Modifier.fillMaxSize()) {
                    if (listingFeed.status == ListingFeed.Status.Refreshing) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    MarketFeedStatus(listingFeed.status, onRetry)
                    if (feed.requests.checkingFavorites) RentoraLoading(Modifier.fillMaxSize(), stringResource(R.string.market_favorites_loading))
                    else if (feed.requests.favoritesFailed) MarketMessage(RentoraSymbol.Lock, stringResource(R.string.market_load_error),
                        stringResource(R.string.market_load_error_help), stringResource(R.string.market_retry), onRetry)
                    else if (listingFeed.savedIds.isEmpty()) {
                        MarketMessage(
                            icon = RentoraSymbol.Heart,
                            title = stringResource(R.string.market_empty_favorites),
                            message = stringResource(R.string.market_empty_favorites_help),
                            action = stringResource(R.string.market_explore),
                            onAction = onExplore,
                        )
                    } else {
                        FavoritesList(listingFeed, onListing, onRemove)
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritesList(feed: ListingFeed.Available, onListing: (String) -> Unit, onRemove: (String) -> Unit) {
    val listingsById = (feed.favorites ?: feed.listings).associateBy(Listing::id)
    LazyColumn(Modifier.fillMaxSize()) {
        items(feed.savedIds.toList(), key = { it }) { id ->
            val item = listingsById[id]
            if (item == null) {
                Surface(
                    Modifier.fillMaxWidth().padding(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            RentoraIcon(
                                RentoraSymbol.VisibilityOff,
                                null,
                                Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.market_listing_unavailable), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.market_listing_unavailable_help), style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(onClick = { onRemove(id) }) { Text(stringResource(R.string.market_unsave)) }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onListing(id) }.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MarketPhoto(item.photos.firstOrNull()?.key, item.title, Modifier.size(100.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.market_saved_listing_meta, item.district?.let { districtLabel(it) } ?: item.areaName, item.areaLabel, availability(item)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(stringResource(R.string.market_price_month, formatNumber(item.rent)), style = MaterialTheme.typography.titleMedium)
                    }
                    FavoriteButton(true, { onRemove(id) })
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
internal fun PublishedCosts(
    fees: List<vn.rentora.app.feature.marketplace.domain.PriceLine>,
    rent: Long?,
    deposit: Long?,
    publication: vn.rentora.app.feature.marketplace.domain.Publication? = null,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (publication?.hostVerified == true) Text(stringResource(R.string.market_verified_host), color = MaterialTheme.colorScheme.primary)
        if (publication?.listingVerified == true) Text(stringResource(R.string.market_verified_listing), color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.market_monthly_cost_heading), style = MaterialTheme.typography.titleLarge)
        CostLine(stringResource(R.string.market_rent_cost), rent)
        fees.forEach { fee ->
            val cadence = stringResource(if (fee.cadence == "once") R.string.market_once else R.string.market_monthly)
            val unit = when (fee.mode) {
                "per_person" -> fee.unit ?: stringResource(R.string.market_person)
                "per_use" -> fee.unit ?: stringResource(R.string.market_use)
                else -> null
            }
            CostLine(listOfNotNull(fee.label, unit, cadence).joinToString(" · "), fee.amount)
        }
        val monthly = fees.filter { it.cadence == "monthly" }
        val total = publication?.knownMonthly ?: rent?.let { base ->
            base + monthly.filter { it.mode == "fixed" }.sumOf { it.amount ?: 0L }
        }
        CostLine(stringResource(R.string.market_known_total), total)
        if (publication?.unestimated ?: monthly.any { it.mode != "fixed" }) Text(stringResource(R.string.market_extra))
        CostLine(stringResource(R.string.market_deposit_once), deposit)
    }
}
