package vn.rentora.app.feature.marketplace.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.domain.Amenity
import vn.rentora.app.feature.marketplace.domain.District
import vn.rentora.app.feature.marketplace.domain.Listing
import vn.rentora.app.feature.marketplace.domain.ListingFilters
import vn.rentora.app.feature.marketplace.domain.ListingSort
import vn.rentora.app.feature.marketplace.domain.RoomType
import vn.rentora.core.designsystem.RentoraDateDialog
import vn.rentora.core.designsystem.RentoraTopAppBar

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListingFiltersScreen(
    initial: ListingFilters,
    query: String,
    listings: List<Listing>,
    onApply: (ListingFilters) -> Unit,
    onClose: () -> Unit,
    catalog: vn.rentora.app.feature.marketplace.domain.Catalog? = null,
) {
    var code by rememberSaveable { mutableStateOf(initial.areaCode) }
    var district by rememberSaveable { mutableStateOf(initial.district) }
    var districtQuery by rememberSaveable { mutableStateOf("") }
    var roomType by rememberSaveable { mutableStateOf(initial.type) }
    var minimum by rememberSaveable { mutableStateOf(initial.minRent?.toString().orEmpty()) }
    var maximum by rememberSaveable { mutableStateOf(initial.maxRent?.toString().orEmpty()) }
    var minimumArea by rememberSaveable { mutableStateOf(initial.minArea?.toString().orEmpty()) }
    var sort by rememberSaveable { mutableStateOf(initial.sort) }
    var moveInDay by rememberSaveable { mutableStateOf(initial.moveInOn?.toEpochDay()) }
    var choosingDate by rememberSaveable { mutableStateOf(false) }
    val moveInDate = moveInDay?.let { LocalDate.ofEpochDay(it) }
    var amenities by rememberSaveable { mutableStateOf<List<String>>(ArrayList(if (catalog != null) initial.amenityCodes else initial.amenities.map(Amenity::name))) }
    val filters = ListingFilters(
        areaCode = code,
        amenityCodes = if (catalog != null) amenities.toSet() else emptySet(),
        district = district,
        type = roomType,
        minRent = minimum.toLongOrNull(),
        maxRent = maximum.toLongOrNull(),
        minArea = minimumArea.toIntOrNull(),
        amenities = if (catalog != null) emptySet() else Amenity.entries.filter { it.name in amenities }.toSet(),
        sort = sort,
        moveInOn = moveInDate,
    )
    val minRent = filters.minRent
    val maxRent = filters.maxRent
    val validPrice = minRent == null || maxRent == null || minRent <= maxRent
    val count = if (validPrice) filterListings(listings, query, filters).size else 0
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            RentoraTopAppBar(title = stringResource(R.string.market_filter), onBack = onClose) {
                TextButton(onClick = {
                    code = null
                    district = null
                    districtQuery = ""
                    roomType = null
                    minimum = ""
                    maximum = ""
                    minimumArea = ""
                    amenities = arrayListOf()
                    sort = ListingSort.Newest
                    moveInDay = null
                }) { Text(stringResource(R.string.market_reset)) }
            }
        },
        bottomBar = {
            Surface {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Button(
                        onClick = { onApply(filters) },
                        enabled = validPrice,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 52.dp),
                    ) { Text(if (catalog != null) stringResource(R.string.market_apply_remote) else stringResource(R.string.market_apply, count)) }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            FilterSection(stringResource(R.string.market_district)) {
                OutlinedTextField(
                    districtQuery,
                    { districtQuery = it.take(40) },
                    label = { Text(stringResource(R.string.market_search_district)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FilterChips {
                    MarketChip(stringResource(R.string.market_all_districts), district == null && code == null) { district = null; code = null }
                    if (catalog != null) catalog.areas.forEach { (key, label) ->
                        if (districtMatches(label, districtQuery)) MarketChip(label, key == code) { code = key }
                    } else District.entries.forEach { item ->
                        val label = districtLabel(item)
                        if (districtMatches(label, districtQuery)) {
                            MarketChip(label, item == district) { district = item }
                        }
                    }
                }
            }
            FilterSection(
                stringResource(R.string.market_rent),
                priceFilterLabel(minRent, maxRent) ?: stringResource(R.string.market_range_any),
            ) {
                RentRangeSlider(filters, enabled = validPrice) { updated ->
                    if (updated.minRent != minRent) minimum = updated.minRent?.toString().orEmpty()
                    if (updated.maxRent != maxRent) maximum = updated.maxRent?.toString().orEmpty()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NumberInput(minimum, { minimum = it }, R.string.market_minimum, Modifier.weight(1f))
                    NumberInput(maximum, { maximum = it }, R.string.market_maximum, Modifier.weight(1f), error = !validPrice)
                }
                if (!validPrice) Text(stringResource(R.string.market_range_error), color = MaterialTheme.colorScheme.error)
                FilterChips {
                    MarketChip(stringResource(R.string.market_preset_low), minimum.isEmpty() && maximum == "3000000") {
                        minimum = ""; maximum = "3000000"
                    }
                    MarketChip(stringResource(R.string.market_preset_mid), minimum == "2500000" && maximum == "5500000") {
                        minimum = "2500000"; maximum = "5500000"
                    }
                    MarketChip(stringResource(R.string.market_preset_high), minimum == "5000000" && maximum == "8000000") {
                        minimum = "5000000"; maximum = "8000000"
                    }
                }
            }
            FilterSection(stringResource(R.string.market_room_type)) {
                FilterChips {
                    MarketChip(stringResource(R.string.market_all), roomType == null) { roomType = null }
                    RoomType.entries.forEach { type -> MarketChip(typeLabel(type), roomType == type) { roomType = type } }
                }
            }
            FilterSection(stringResource(R.string.market_area)) {
                NumberInput(minimumArea, { minimumArea = it }, R.string.market_min_area, Modifier.fillMaxWidth(), maxLength = 3)
            }
            FilterSection(stringResource(R.string.market_amenities)) {
                FilterChips {
                    if (catalog != null) catalog.amenities.forEach { (key, label) ->
                        val selected = key in amenities
                        MarketChip(label, selected) { amenities = ArrayList(if (selected) amenities - key else amenities + key) }
                    } else Amenity.entries.forEach { amenity ->
                        val selected = amenity.name in amenities
                        MarketChip(amenityLabel(amenity), selected) {
                            amenities = ArrayList(if (selected) amenities - amenity.name else amenities + amenity.name)
                        }
                    }
                }
            }
            FilterSection(stringResource(R.string.market_move_in_date)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { choosingDate = true },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    ) {
                        Text(moveInDate?.marketDate() ?: stringResource(R.string.market_choose_move_in_date))
                    }
                    if (moveInDate != null) {
                        TextButton(onClick = { moveInDay = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.market_clear_move_in_date))
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.market_sort), style = MaterialTheme.typography.titleLarge)
                ListingSort.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = option == sort, role = Role.RadioButton, onClick = { sort = option }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(sortLabel(option))
                        RadioButton(selected = option == sort, onClick = null)
                    }
                }
            }
        }
    }
    if (choosingDate) {
        val today = LocalDate.now()
        RentoraDateDialog(
            initial = moveInDate ?: today,
            minimum = today,
            confirmLabel = stringResource(R.string.market_confirm_move_in_date),
            cancelLabel = stringResource(R.string.market_close),
            onSelect = { moveInDay = it.toEpochDay(); choosingDate = false },
            onDismiss = { choosingDate = false },
        )
    }
}

@Composable
private fun FilterSection(title: String, summary: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (summary == null) {
            Text(title, style = MaterialTheme.typography.titleLarge)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Text(
                    summary,
                    Modifier.widthIn(max = 132.dp),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outline)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RentRangeSlider(filters: ListingFilters, enabled: Boolean, onChange: (ListingFilters) -> Unit) {
    val label = stringResource(R.string.market_rent_slider)
    // Keep pointer movement continuous while the linked text fields round to whole steps.
    var draggingRange by remember { mutableStateOf<ClosedFloatingPointRange<Float>?>(null) }
    Column {
        RangeSlider(
            value = draggingRange ?: filters.sliderPriceRange(),
            onValueChange = {
                draggingRange = it
                onChange(filters.applySliderPriceRange(it))
            },
            onValueChangeFinished = { draggingRange = null },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = enabled,
            valueRange = SliderMinRent.toFloat()..SliderOpenMaxRent.toFloat(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(R.string.market_slider_min, R.string.market_slider_middle, R.string.market_slider_open_max).forEach { marker ->
                Text(stringResource(marker), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private const val SliderMinRent = 1_500_000L
private const val SliderOpenMaxRent = 12_000_000L
private const val SliderRentIncrement = 100_000L

internal fun ListingFilters.sliderPriceRange(): ClosedFloatingPointRange<Float> {
    val upper = (maxRent ?: SliderOpenMaxRent).coerceIn(SliderMinRent, SliderOpenMaxRent)
    val lower = (minRent ?: SliderMinRent).coerceIn(SliderMinRent, upper)
    return lower.toFloat()..upper.toFloat()
}

internal fun ListingFilters.applySliderPriceRange(value: ClosedFloatingPointRange<Float>): ListingFilters {
    val displayed = sliderPriceRange()
    val startDelta = abs(value.start - displayed.start)
    val endDelta = abs(value.endInclusive - displayed.endInclusive)
    // Only the moved thumb replaces its field. Typed prices may be more precise or outside the slider scale.
    return when {
        startDelta > endDelta -> copy(minRent = sliderRent(value.start).coerceAtMost(maxRent ?: Long.MAX_VALUE))
        endDelta > 0 -> {
            val upper = sliderRent(value.endInclusive).takeIf { it < SliderOpenMaxRent }
            copy(maxRent = upper?.coerceAtLeast(minRent ?: 0))
        }
        else -> this
    }
}

private fun sliderRent(value: Float): Long =
    ((value.roundToLong() + SliderRentIncrement / 2) / SliderRentIncrement * SliderRentIncrement)
    .coerceIn(SliderMinRent, SliderOpenMaxRent)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

@Composable
internal fun NumberInput(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    maxLength: Int = 13,
) {
    OutlinedTextField(
        value,
        { input -> onChange(input.filter { it in '0'..'9' }.take(maxLength)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
        isError = error,
    )
}
