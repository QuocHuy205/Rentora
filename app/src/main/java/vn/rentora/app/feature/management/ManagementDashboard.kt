package vn.rentora.app.feature.management

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraTheme

@Composable
internal fun ManagementDashboard(
    state: ManagementUiState,
    onNavigate: (ManagementDestination) -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    val houses = state.houses.filterNot(ManagementHouse::archived)
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = houses.find { it.id == selection }
    val visibleHouses = if (selected == null) houses else listOf(selected)
    val rooms = state.rooms.filter { room ->
        room.status != ManagementRoomStatus.Archived && visibleHouses.any { it.id == room.houseId }
    }
    val listings = state.listings.filter { listing -> rooms.any { it.id == listing.roomId } }
    val followups = listings.filter {
        it.status == ManagementListingStatus.Pending || it.status == ManagementListingStatus.Rejected
    }
    val tasks = state.tasks.filter { task -> visibleHouses.any { it.id == task.houseId && it.canManageRooms } }

    DashboardScope(houses, selected, { selection = it }, state.marketplaceConnections, onNavigate)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.management_dashboard),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
                ManagementMuted(stringResource(R.string.management_landlord_mode))
            }
        }
        if (houses.isEmpty()) {
            item {
                ManagementEmpty(
                    R.string.management_host_no_houses,
                    R.string.management_host_no_houses_description,
                    R.string.management_add_house.takeIf { state.canCreateHouse && !state.offline },
                ) { onNavigate(ManagementDestination.HouseEditor()) }
            }
            return@LazyColumn
        }
        if (state.catalog == null) item { DashboardMetrics(rooms, listings) }
        else {
            items(visibleHouses, key = { "metrics-" + it.id }) { house ->
                val metrics = state.stats[house.id]
                if (metrics != null) ManagementCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(house.name, style = MaterialTheme.typography.titleMedium)
                        if (metrics.rooms != null && metrics.occupied != null && metrics.reserved != null) ManagementMuted(stringResource(R.string.management_inventory_real,
                            metrics.rooms, metrics.occupied, metrics.reserved))
                        listOf(R.string.management_real_receipts to metrics.receipts,
                            R.string.management_real_outstanding to metrics.outstanding,
                            R.string.management_real_deposit to metrics.deposit).forEach { (label, total) ->
                            if (total != null) Text(stringResource(R.string.management_two_labels, stringResource(label),
                                stringResource(R.string.management_amount, vn.rentora.app.feature.marketplace.presentation.formatNumber(total))))
                        }
                    }
                }
            }
            item { ManagementMuted(stringResource(R.string.management_phase_four)) }
        }
        val listingAccess = state.catalog == null || visibleHouses.any(ManagementHouse::canManageListings)
        if (listingAccess) item {
            ManagementSection(stringResource(R.string.management_listing_followups)) {
                if (visibleHouses.any(ManagementHouse::canManageListings)) {
                    ManagementLink(R.string.management_manage_listings) { onNavigate(ManagementDestination.Listings) }
                }
            }
        }
        if (listingAccess && followups.isEmpty()) {
            item { ManagementMuted(stringResource(R.string.management_no_followups)) }
        }
        items(followups, key = { "listing-${it.id}" }) { listing ->
            val room = rooms.first { it.id == listing.roomId }
            val house = visibleHouses.first { it.id == room.houseId }
            ManagementCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onNavigate(ManagementDestination.ListingPreview(listing.id)) },
            ) {
                Row(
                    Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.management_listing_followup_title, room.code), style = MaterialTheme.typography.titleMedium)
                        ManagementMuted(
                            listing.submittedLabel?.let {
                                stringResource(R.string.management_two_labels, house.name, stringResource(R.string.management_submission_label, it))
                            } ?: house.name,
                        )
                    }
                    ManagementBadge(listing.status.label, listing.status.tone)
                }
            }
        }
        if (state.marketplaceConnections) {
            item {
                ManagementSection(stringResource(R.string.management_viewings_requests)) {
                    ManagementMuted(stringResource(R.string.management_new_tasks, tasks.size))
                }
            }
            if (tasks.isEmpty()) item { ManagementMuted(stringResource(R.string.management_no_tasks)) }
            items(tasks, key = { "task-${it.id}" }) { task ->
                DashboardTask(task, !state.offline && !state.busy, onNavigate, onAction)
            }
        }
        item {
            ManagementSection(stringResource(R.string.management_managed_houses)) {
                ManagementLink(R.string.management_see_all) { onNavigate(ManagementDestination.Houses) }
            }
        }
        item {
            ManagementCard(Modifier.fillMaxWidth()) {
                Column {
                    visibleHouses.forEachIndexed { index, house ->
                        if (index > 0) ManagementDivider()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable {
                                onNavigate(ManagementDestination.HouseDetail(house.id))
                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(house.name, style = MaterialTheme.typography.titleMedium)
                                ManagementMuted(if (state.catalog != null) house.district else houseSummary(rooms.filter { it.houseId == house.id }))
                            }
                            ManagementIcon(R.drawable.management_next, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        val canOperate = visibleHouses.any(ManagementHouse::canManageRooms)
        val canViewFinance = visibleHouses.any(ManagementHouse::canViewFinance)
        if (state.propertyOperations && (canOperate || canViewFinance)) {
            item { ManagementSection(stringResource(R.string.management_operations)) }
            item {
                ManagementCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        if (canOperate) ManagementLink(R.string.management_lease_hub) { onNavigate(ManagementDestination.Leases) }
                        if (canViewFinance) {
                            ManagementLink(R.string.management_billing) { onNavigate(ManagementDestination.Billing) }
                        }
                        if (canOperate) ManagementLink(R.string.management_maintenance) { onNavigate(ManagementDestination.Maintenance) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardScope(
    houses: List<ManagementHouse>,
    selected: ManagementHouse?,
    onScopeChange: (String?) -> Unit,
    notificationsEnabled: Boolean,
    onNavigate: (ManagementDestination) -> Unit,
) {
    var scopeOpen by rememberSaveable { mutableStateOf(false) }
    val all = stringResource(R.string.management_all_houses, houses.size)
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(scheme.surface).heightIn(min = 66.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            Column(
                Modifier.heightIn(min = 48.dp).clickable(enabled = houses.isNotEmpty(), role = Role.Button) { scopeOpen = true },
                verticalArrangement = Arrangement.Center,
            ) {
                ManagementMuted(stringResource(R.string.management_scope))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(selected?.name ?: all, style = MaterialTheme.typography.titleMedium)
                    if (houses.isNotEmpty()) ManagementIcon(R.drawable.management_chevron, tint = scheme.onSurfaceVariant)
                }
            }
            DropdownMenu(scopeOpen, { scopeOpen = false }) {
                DropdownMenuItem(text = { Text(all) }, onClick = { onScopeChange(null); scopeOpen = false })
                houses.forEach { house ->
                    DropdownMenuItem(text = { Text(house.name) }, onClick = { onScopeChange(house.id); scopeOpen = false })
                }
            }
        }
        if (notificationsEnabled) {
            ManagementIconButton(R.drawable.management_bell, R.string.management_notifications, { onNavigate(ManagementDestination.Notifications) })
        }
    }
    ManagementDivider()
}

@Composable
private fun DashboardMetrics(rooms: List<ManagementRoom>, listings: List<ManagementListing>) {
    val occupied = rooms.count { it.status == ManagementRoomStatus.Occupied }
    val available = rooms.count { it.status == ManagementRoomStatus.Available }
    val inReview = listings.count { it.status == ManagementListingStatus.Pending }
    val rejected = listings.count { it.status == ManagementListingStatus.Rejected }
    val published = listings.count { it.status == ManagementListingStatus.Published }
    val filled = if (rooms.isEmpty()) 0f else occupied / rooms.size.toFloat()
    val percent = NumberFormat.getPercentInstance(Locale.forLanguageTag("vi-VN")).apply { maximumFractionDigits = 1 }.format(filled)
    val scheme = MaterialTheme.colorScheme
    val accents = RentoraTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementCard(Modifier.weight(1f)) {
            Column(Modifier.heightIn(min = 144.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetricHeader(R.string.management_occupancy, R.drawable.management_occupancy)
                Text(stringResource(R.string.management_occupied_ratio, occupied, rooms.size), style = MaterialTheme.typography.headlineLarge)
                LinearProgressIndicator(
                    progress = { filled }, modifier = Modifier.fillMaxWidth(), color = accents.success,
                    trackColor = scheme.surfaceVariant, gapSize = 0.dp, drawStopIndicator = {},
                )
                Text(stringResource(R.string.management_occupied_summary, percent, available), color = accents.success, style = MaterialTheme.typography.bodySmall)
            }
        }
        ManagementCard(Modifier.weight(1f)) {
            Column(Modifier.heightIn(min = 144.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetricHeader(R.string.management_listings, R.drawable.management_listing)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(published.toString(), style = MaterialTheme.typography.headlineLarge)
                    ManagementMuted(stringResource(R.string.management_published_count))
                }
                Text(stringResource(R.string.management_review_summary, inReview, rejected), style = MaterialTheme.typography.bodySmall, color = accents.warning)
            }
        }
    }
}

@Composable
private fun MetricHeader(label: Int, drawable: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ManagementIcon(drawable, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun DashboardTask(
    task: ManagementTask,
    canMutate: Boolean,
    onNavigate: (ManagementDestination) -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    val viewing = task.kind == ManagementTaskKind.Viewing
    ManagementCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (viewing) R.string.management_viewing_room else R.string.management_request_room, task.roomCode),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    ManagementMuted(task.summary)
                }
                ManagementBadge(if (viewing) R.string.management_awaiting_confirmation else R.string.management_new_request, ManagementTone.Blue)
            }
            ManagementDivider()
            if (viewing) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManagementAction(R.string.management_confirm, { onAction(ManagementUiAction.ConfirmViewing(task.id)) }, Modifier.weight(1f), enabled = canMutate)
                    ManagementAction(R.string.management_reschedule, { onNavigate(ManagementDestination.Viewing(task.id, reschedule = true)) }, Modifier.weight(1f), RentoraButtonKind.Outlined)
                }
            } else {
                ManagementAction(R.string.management_view_request, { onNavigate(ManagementDestination.RentalRequest(task.id)) }, Modifier.fillMaxWidth(), RentoraButtonKind.Secondary)
            }
        }
    }
}

@Composable
internal fun houseSummary(rooms: List<ManagementRoom>): String {
    val active = rooms.filter { it.status != ManagementRoomStatus.Archived }
    return stringResource(
        R.string.management_house_summary,
        active.count { it.status == ManagementRoomStatus.Occupied },
        active.size,
        active.count { it.status == ManagementRoomStatus.Available },
    )
}
