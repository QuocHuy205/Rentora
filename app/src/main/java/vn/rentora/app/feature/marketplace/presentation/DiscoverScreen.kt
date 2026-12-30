package vn.rentora.app.feature.marketplace.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.data.roomArtwork
import vn.rentora.app.feature.marketplace.domain.Amenity
import vn.rentora.app.feature.marketplace.domain.District
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.domain.ListingFilters
import vn.rentora.app.feature.marketplace.domain.ListingSort
import vn.rentora.app.feature.marketplace.domain.RoomType
import vn.rentora.app.feature.marketplace.domain.areaLabel
import vn.rentora.core.designsystem.RentoraFeedback
import vn.rentora.core.designsystem.RentoraIcon
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSpacing
import vn.rentora.core.designsystem.RentoraSymbol
import vn.rentora.core.designsystem.RentoraTone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverScreen(
    state: MarketplaceUiState,
    signedIn: Boolean,
    onSearch: (String) -> Unit,
    onApply: (ListingFilters) -> Unit,
    onRefresh: () -> Unit,
    onFilters: () -> Unit,
    onFavorites: () -> Unit,
    onNotifications: () -> Unit,
    onListing: (String) -> Unit,
    onFavorite: (String) -> Unit,
    onMore: () -> Unit = {},
) {
    val feed = state.feed
    val matches = state.matches
    LaunchedEffect(state.query, state.allListings.size, (feed as? ListingFeed.Available)?.more) {
        if (state.query.isNotBlank() && (feed as? ListingFeed.Available)?.more == true) onMore()
    }
    val listState = rememberSaveable(state.query, state.filters, saver = LazyListState.Saver) { LazyListState() }
    // Hiding the tab bar can resize the outgoing list before navigation saves its state.
    var returnPosition by rememberSaveable(state.query, state.filters) { mutableStateOf<IntArray?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, listState) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            returnPosition?.let { position ->
                listState.scrollToItem(position[0], position[1])
                returnPosition = null
            }
        }
    }
    val saveReturnPosition = {
        returnPosition = intArrayOf(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }
    val hasQuery = state.query.isNotBlank()
    val hasFilters = state.filters.copy(sort = ListingSort.Newest) != ListingFilters()
    val isResults = hasQuery || hasFilters
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        SearchHeader(
            query = state.query,
            isResults = isResults,
            filters = state.filters,
            onSearch = onSearch,
            onClear = { onSearch(""); onApply(ListingFilters()) },
            onQuickFilter = onApply,
            onFilters = { saveReturnPosition(); onFilters() },
            onFavorites = { saveReturnPosition(); onFavorites() },
            onNotifications = { saveReturnPosition(); onNotifications() },
        )
        PullToRefreshBox(
            isRefreshing = (feed as? ListingFeed.Available)?.status == ListingFeed.Status.Refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            when (feed) {
                ListingFeed.Loading -> DiscoverLoading()
                ListingFeed.Unavailable -> MarketMessage(
                    icon = RentoraSymbol.Search,
                    title = stringResource(R.string.market_load_error),
                    message = stringResource(R.string.market_load_error_help),
                    action = stringResource(R.string.market_retry),
                    onAction = onRefresh,
                )
                is ListingFeed.Available -> Column(Modifier.fillMaxSize()) {
                    MarketFeedStatus(feed.status, onRefresh)
                    if (matches.isEmpty() && feed.more) {
                        DiscoverLoading()
                    } else if (matches.isEmpty()) {
                        MarketMessage(
                            icon = RentoraSymbol.Search,
                            title = stringResource(R.string.market_empty_title),
                            message = stringResource(R.string.market_empty_body),
                            action = stringResource(R.string.market_adjust_filters),
                            onAction = onFilters,
                            secondary = stringResource(R.string.market_clear_filters),
                            onSecondary = { onSearch(""); onApply(ListingFilters()) },
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(if (isResults) 16.dp else 28.dp),
                            modifier = Modifier.fillMaxSize().then(
                                if (isResults) Modifier.background(MaterialTheme.colorScheme.surface) else Modifier,
                            ),
                        ) {
                            item {
                                ListingSectionHeader(
                                    count = matches.size,
                                    filters = state.filters,
                                    compact = isResults,
                                    onApply = onApply,
                                )
                            }
                            items(matches, key = Listing::id) { listing ->
                                MarketListingCard(
                                    listing = listing,
                                    saved = signedIn && listing.id in state.savedIds,
                                    showPhoto = state.online || isResults,
                                    compact = isResults,
                                    onOpen = { saveReturnPosition(); onListing(listing.id) },
                                    onFavorite = {
                                        if (!signedIn) saveReturnPosition()
                                        onFavorite(listing.id)
                                    },
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                            if (feed.more) item {
                                Button(onClick = onMore, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text(stringResource(R.string.market_next))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverLoading() {
    val placeholder = MaterialTheme.colorScheme.surfaceVariant
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = RentoraSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RentoraSpacing.content),
    ) {
        item {
            Text(
                stringResource(R.string.market_loading),
                modifier = Modifier.padding(top = RentoraSpacing.content).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(2) {
            Column(verticalArrangement = Arrangement.spacedBy(RentoraSpacing.small)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.64f).background(placeholder, RentoraShapes.image))
                Box(Modifier.fillMaxWidth(0.7f).height(16.dp).background(placeholder, RentoraShapes.control))
                Box(Modifier.fillMaxWidth(0.45f).height(12.dp).background(placeholder, RentoraShapes.control))
            }
        }
    }
}

@Composable
internal fun MarketFeedStatus(status: ListingFeed.Status, onRetry: () -> Unit) {
    val title = when (status) {
        ListingFeed.Status.Offline -> R.string.market_offline
        ListingFeed.Status.RefreshFailed -> R.string.market_refresh_error
        ListingFeed.Status.Current, ListingFeed.Status.Refreshing -> return
    }
    RentoraFeedback(
        title = stringResource(title),
        message = stringResource(R.string.market_snapshot_help),
        modifier = Modifier.fillMaxWidth().padding(horizontal = RentoraSpacing.page, vertical = RentoraSpacing.small),
        tone = RentoraTone.Warning,
        actionLabel = stringResource(R.string.market_retry),
        onAction = onRetry,
    )
}

@Composable
private fun SearchHeader(
    query: String,
    isResults: Boolean,
    filters: ListingFilters,
    onSearch: (String) -> Unit,
    onClear: () -> Unit,
    onQuickFilter: (ListingFilters) -> Unit,
    onFilters: () -> Unit,
    onFavorites: () -> Unit,
    onNotifications: () -> Unit,
) {
    var editing by rememberSaveable(query) { mutableStateOf(query) }
    val focusManager = LocalFocusManager.current
    val searchLabel = stringResource(R.string.market_search_hint)
    val scope = listOfNotNull(filters.district?.let { districtLabel(it) }, filters.type?.let { typeLabel(it) })
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            if (!isResults) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onFilters) {
                        RentoraIcon(RentoraSymbol.Location, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            marketLocation(filters), Modifier.padding(horizontal = 5.dp),
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                        )
                        RentoraIcon(RentoraSymbol.ChevronDown, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(Modifier.weight(1f))
                    IconButton(onClick = onFavorites) {
                        RentoraIcon(RentoraSymbol.Heart, stringResource(R.string.market_favorites))
                    }
                    IconButton(onClick = onNotifications) {
                        RentoraIcon(RentoraSymbol.Notification, stringResource(R.string.market_alerts))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = if (isResults) 8.dp else 16.dp, end = 16.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isResults) {
                    IconButton(onClick = { editing = ""; onClear() }) {
                        RentoraIcon(RentoraSymbol.Back, stringResource(R.string.market_back))
                    }
                }
                BasicTextField(
                    value = editing,
                    onValueChange = { editing = it.take(100) },
                    modifier = Modifier.weight(1f).semantics { contentDescription = searchLabel },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    singleLine = true,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        onSearch(editing)
                        focusManager.clearFocus()
                    }),
                    decorationBox = { input ->
                        Row(
                            modifier = Modifier.heightIn(min = 52.dp).fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RentoraIcon(RentoraSymbol.Search, null, Modifier.size(21.dp))
                            Box {
                                if (editing.isEmpty()) {
                                    Column(Modifier.clearAndSetSemantics {}) {
                                        Text(
                                            if (scope.isNotEmpty()) scope.joinToString(" · ") else searchLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!isResults) Text(
                                            marketLocation(filters),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                input()
                            }
                        }
                    },
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                ) {
                    IconButton(onClick = { focusManager.clearFocus(); onFilters() }, modifier = Modifier.size(52.dp)) {
                        RentoraIcon(RentoraSymbol.Filter, stringResource(R.string.market_filter), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isResults) {
                    filters.areaCode?.let { AppliedFilterChip(marketLocation(filters), onFilters) }
                    val lookup = LocalCatalog.current
                    filters.amenityCodes.forEach { AppliedFilterChip(lookup?.amenities?.get(it) ?: it, onFilters) }
                    filters.district?.let { AppliedFilterChip(districtLabel(it), onFilters) }
                    filters.type?.let { AppliedFilterChip(typeLabel(it), onFilters) }
                    priceFilterLabel(filters.minRent, filters.maxRent)?.let { AppliedFilterChip(it, onFilters) }
                    filters.minArea?.let { AppliedFilterChip(stringResource(R.string.market_applied_min_area, it), onFilters) }
                    filters.moveInOn?.let { AppliedFilterChip(stringResource(R.string.market_applied_move_in_date, it.marketDate()), onFilters) }
                    filters.amenities.forEach { AppliedFilterChip(amenityLabel(it), onFilters) }
                } else {
                    MarketChip(stringResource(R.string.market_all), true, onClear)
                    MarketChip(stringResource(R.string.market_under_budget), false) {
                        onQuickFilter(filters.copy(maxRent = 5_500_000))
                    }
                    MarketChip(typeLabel(RoomType.Studio), false) { onQuickFilter(filters.copy(type = RoomType.Studio)) }
                    val entries = LocalCatalog.current?.amenities
                    if (entries != null) entries.entries.firstOrNull()?.let { (key, title) ->
                        MarketChip(title, false) { onQuickFilter(filters.copy(amenityCodes = setOf(key))) }
                    } else MarketChip(amenityLabel(Amenity.Balcony), false) {
                        onQuickFilter(filters.copy(amenities = setOf(Amenity.Balcony)))
                    }
                }
            }
        }
    }
}

@Composable
private fun AppliedFilterChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(8.dp)) {
            Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ListingSectionHeader(
    count: Int,
    filters: ListingFilters,
    compact: Boolean,
    onApply: (ListingFilters) -> Unit,
) {
    var sortOpen by rememberSaveable { mutableStateOf(false) }
    val countLabel = pluralStringResource(R.plurals.market_match_count, count, count)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = if (compact) 0.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (!compact) {
                Text(stringResource(R.string.market_new_listings), style = MaterialTheme.typography.titleLarge)
            }
            val location = filters.district?.let { districtLabel(it) } ?: marketLocation(filters)
            Text(
                if (compact) countLabel else stringResource(R.string.market_match_scope, countLabel, location),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            TextButton(onClick = { sortOpen = true }) { Text(sortLabel(filters.sort)) }
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                ListingSort.entries.forEach { sort ->
                    DropdownMenuItem(text = { Text(sortLabel(sort)) }, onClick = {
                        sortOpen = false
                        onApply(filters.copy(sort = sort))
                    })
                }
            }
        }
    }
    if (compact) HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}

@Composable
private fun MarketListingCard(
    listing: Listing,
    saved: Boolean,
    showPhoto: Boolean,
    compact: Boolean,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.clickable(role = Role.Button, onClick = onOpen), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            MarketPhoto(
                if (showPhoto) listing.photos.firstOrNull()?.key else null,
                null,
                Modifier.fillMaxWidth().aspectRatio(1.64f).clip(RoundedCornerShape(16.dp)),
            )
            if (!compact) {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    shape = RoundedCornerShape(7.dp),
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Text(availability(listing), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { FavoriteButton(saved, onFavorite, boxed = true) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (compact) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.market_price_month, formatNumber(listing.rent)),
                        Modifier.weight(1.2f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        stringResource(R.string.market_size_and_occupants, listing.areaLabel, listing.maxOccupants),
                        Modifier.weight(1f),
                        textAlign = TextAlign.End,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(listing.title, style = MaterialTheme.typography.titleMedium)
            val meta = if (compact) {
                stringResource(R.string.market_result_meta, listing.areaName, availability(listing))
            } else {
                stringResource(R.string.market_listing_meta, listing.areaName, listing.areaLabel, listing.maxOccupants)
            }
            Text(
                meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!compact) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.market_price_month, formatNumber(listing.rent)), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.market_deposit_short, formatNumber(listing.deposit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (compact) HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
internal fun MarketChip(label: String, active: Boolean, onClick: () -> Unit) {
    val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val textColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).semantics { selected = active },
        color = color,
        contentColor = textColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (active) color else MaterialTheme.colorScheme.outline),
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun FavoriteButton(saved: Boolean, onClick: () -> Unit, boxed: Boolean = false) {
    val tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(12.dp)
    val style = if (boxed) Modifier.background(MaterialTheme.colorScheme.surface, shape)
        .border(1.dp, MaterialTheme.colorScheme.outline, shape) else Modifier
    IconButton(onClick = onClick, modifier = style.size(48.dp).semantics { selected = saved }) {
        RentoraIcon(
            if (saved) RentoraSymbol.HeartFilled else RentoraSymbol.Heart,
            stringResource(if (saved) R.string.market_unsave else R.string.market_save),
            tint = tint,
        )
    }
}

@Composable
internal fun MarketPhoto(photoKey: String?, title: String?, modifier: Modifier) {
    if (photoKey != null && LocalPhotoReader.current != null) {
        RemotePhoto(photoKey, title, modifier)
        return
    }
    val artwork = photoKey?.let(::roomArtwork)
    if (artwork == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        Image(
            painterResource(artwork),
            title?.let { stringResource(R.string.market_photo_description, it) },
            modifier,
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
internal fun MarketMessage(
    icon: RentoraSymbol,
    title: String,
    message: String,
    action: String,
    onAction: () -> Unit,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        val center = TextAlign.Center
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(50)) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                RentoraIcon(icon, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            title,
            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            textAlign = center,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(message, Modifier.padding(horizontal = 18.dp), textAlign = center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onAction, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(action) }
        if (secondary != null && onSecondary != null) {
            OutlinedButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(secondary) }
        }
    }
}

internal fun formatNumber(amount: Number): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount)

@Composable
internal fun priceFilterLabel(minRent: Long?, maxRent: Long?): String? = when {
    minRent != null && maxRent != null -> stringResource(R.string.market_applied_price_range, formatNumber(minRent), formatNumber(maxRent))
    minRent != null -> stringResource(R.string.market_applied_min_price, formatNumber(minRent))
    maxRent != null -> stringResource(R.string.market_applied_max_price, formatNumber(maxRent))
    else -> null
}

private val MarketDateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
private val MarketShortDateFormatter = DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT)

internal fun LocalDate.marketDate(): String = format(MarketDateFormatter)

@Composable
internal fun availability(listing: Listing): String = listing.availableFrom?.let {
    stringResource(R.string.market_appearance_date, it.format(MarketShortDateFormatter))
} ?: stringResource(if (listing.publication == null) R.string.market_available_now else R.string.market_cost_unknown)

@Composable
internal fun districtLabel(district: District): String = stringResource(when (district) {
    District.HaiBaTrung -> R.string.market_district_hai_ba_trung
    District.CauGiay -> R.string.market_district_cau_giay
    District.DongDa -> R.string.market_district_dong_da
    District.ThanhXuan -> R.string.market_district_thanh_xuan
})

@Composable
internal fun typeLabel(type: RoomType): String = stringResource(when (type) {
    RoomType.Room -> R.string.market_room_type_room
    RoomType.Studio -> R.string.market_room_type_studio
    RoomType.Apartment -> R.string.market_room_type_apartment
})

@Composable
internal fun amenityLabel(amenity: Amenity): String = stringResource(when (amenity) {
    Amenity.AirConditioning -> R.string.market_amenity_ac
    Amenity.Balcony -> R.string.market_amenity_balcony
    Amenity.WashingMachine -> R.string.market_amenity_washer
    Amenity.Kitchen -> R.string.market_amenity_kitchen
    Amenity.Parking -> R.string.market_amenity_parking
})

@Composable
internal fun sortLabel(sort: ListingSort): String = stringResource(when (sort) {
    ListingSort.Newest -> R.string.market_newest
    ListingSort.LowestRent -> R.string.market_lowest_rent
    ListingSort.Largest -> R.string.market_largest
})
