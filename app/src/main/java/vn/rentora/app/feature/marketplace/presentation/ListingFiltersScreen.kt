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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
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
) {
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
    var amenities by rememberSaveable { mutableStateOf<List<String>>(ArrayList(initial.amenities.map(Amenity::name))) }
    val filters = ListingFilters(
        district = district,
        type = roomType,
        minRent = minimum.toIntOrNull(),
        maxRent = maximum.toIntOrNull(),
        minArea = minimumArea.toIntOrNull(),
        amenities = Amenity.entries.filter { it.name in amenities }.toSet(),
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
                    ) { Text(stringResource(R.string.market_apply, count)) }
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
                    MarketChip(stringResource(R.string.market_all_districts), district == null) { district = null }
                    District.entries.forEach { item ->
                        val label = districtLabel(item)
                        if (districtMatches(label, districtQuery)) {
                            MarketChip(label, item == district) { district = item }
                        }
                    }
                }
            }
            FilterSection(stringResource(R.string.market_rent)) {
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
                    Amenity.entries.forEach { amenity ->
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
private fun FilterSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
        HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outline)
    }
}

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
    maxLength: Int = 9,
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
