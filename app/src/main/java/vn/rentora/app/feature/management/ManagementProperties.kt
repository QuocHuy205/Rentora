package vn.rentora.app.feature.management

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSizes

@Composable
internal fun ManagementHouses(state: ManagementUiState, onNavigate: (ManagementDestination) -> Unit) {
    val houses = state.houses.filterNot(ManagementHouse::archived)
    var houseId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFilter by rememberSaveable { mutableStateOf<ManagementRoomStatus?>(null) }
    var grid by rememberSaveable { mutableStateOf(false) }
    val house = houses.find { it.id == houseId } ?: houses.firstOrNull()
    val scheme = MaterialTheme.colorScheme

    ManagementHeader(stringResource(R.string.management_houses_rooms)) {
        if (state.canCreateHouse && !state.offline) ManagementAddButton(R.string.management_add_house, {
            onNavigate(ManagementDestination.HouseEditor())
        })
    }
    if (house == null) {
        ManagementEmpty(
            R.string.management_host_no_houses,
            R.string.management_host_no_houses_description,
            R.string.management_add_house.takeIf { state.canCreateHouse && !state.offline },
        ) { onNavigate(ManagementDestination.HouseEditor()) }
        return
    }
    val rooms = state.rooms.filter { it.houseId == house.id }
    val active = rooms.filter { it.status != ManagementRoomStatus.Archived }
    val visible = if (selectedFilter == null) active else rooms.filter { it.status == selectedFilter }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Box(Modifier.padding(vertical = 12.dp)) {
            ManagementChoices {
                houses.forEach { candidate ->
                    val selected = candidate.id == house.id
                    ManagementCard(
                        modifier = Modifier.widthIn(min = 215.dp).heightIn(min = 76.dp),
                        color = if (selected) scheme.primaryContainer else scheme.surface,
                        border = if (selected) scheme.primary else scheme.outline,
                        onClick = {
                            if (selected) onNavigate(ManagementDestination.HouseDetail(candidate.id)) else {
                                houseId = candidate.id
                                selectedFilter = null
                            }
                        },
                    ) {
                        Column(
                            Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(candidate.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (state.catalog != null) candidate.district else houseSummary(state.rooms.filter { it.houseId == candidate.id }),
                                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) {
                    onNavigate(ManagementDestination.HouseDetail(house.id))
                },
                verticalArrangement = Arrangement.Center,
            ) {
                Text(if (house.canManageRooms || house.canManageListings) stringResource(R.string.management_room_list, active.size) else house.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                ManagementMuted(house.district)
            }
            Row(
                Modifier.clip(RentoraShapes.control).border(1.dp, scheme.outline, RentoraShapes.control),
            ) {
                ManagementIconButton(R.drawable.management_list, R.string.management_view_list, { grid = false }, Modifier.background(if (!grid) scheme.primaryContainer else scheme.surface), tint = if (!grid) scheme.primary else scheme.onSurfaceVariant)
                ManagementIconButton(R.drawable.management_grid, R.string.management_view_grid, { grid = true }, Modifier.background(if (grid) scheme.primaryContainer else scheme.surface), tint = if (grid) scheme.primary else scheme.onSurfaceVariant)
            }
            if (house.canManageRooms && !state.offline) ManagementAddButton(R.string.management_room, { onNavigate(ManagementDestination.RoomEditor(house.id)) }, compact = true)
        }
        if (!house.canManageRooms && !house.canManageListings) {
            ManagementMuted(stringResource(R.string.management_rooms_unavailable))
            return@Column
        }
        ManagementChoices {
            ManagementChoice(stringResource(R.string.management_all_count, active.size), selectedFilter == null, { selectedFilter = null })
            ManagementRoomStatus.entries.forEach { status ->
                if (state.catalog != null && status == ManagementRoomStatus.Occupied) return@forEach
                val label = if (state.catalog != null && status == ManagementRoomStatus.Available)
                    R.string.management_active_or_draft else status.label
                val count = rooms.count { it.status == status }
                if (status != ManagementRoomStatus.Archived || count != 0) {
                    ManagementChoice(stringResource(R.string.management_filter_count, stringResource(label), count), selectedFilter == status, { selectedFilter = status })
                }
            }
        }
        if (visible.isEmpty()) {
            ManagementEmpty(R.string.management_room_empty, R.string.management_room_empty_description)
        } else if (grid) {
            LazyVerticalGrid(
                GridCells.Adaptive(150.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 20.dp),
            ) {
                items(visible, key = ManagementRoom::id) { room ->
                    ManagementRoomCard(room, state.listings.find { it.roomId == room.id }, house.canManageListings, onNavigate, true)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 20.dp)) {
                items(visible, key = ManagementRoom::id) { room ->
                    ManagementRoomCard(room, state.listings.find { it.roomId == room.id }, house.canManageListings, onNavigate)
                }
            }
        }
    }
}

@Composable
private fun ManagementRoomCard(
    room: ManagementRoom,
    listing: ManagementListing?,
    canManageListings: Boolean,
    onNavigate: (ManagementDestination) -> Unit,
    compact: Boolean = false,
) {
    ManagementCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = { onNavigate(ManagementDestination.RoomDetail(room.id)) },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val title = if (room.referenceOnly) room.code else stringResource(R.string.management_room_title, room.code, stringResource(room.type.label))
            val summary = if (room.name == null) stringResource(R.string.management_room_summary, room.area, room.rent.vnd())
                else room.summary()
            if (compact) {
                ManagementBadge(room.statusLabel, room.status.tone)
                Text(title, style = MaterialTheme.typography.titleMedium)
                ManagementMuted(summary)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        ManagementMuted(summary)
                    }
                    ManagementBadge(room.statusLabel, room.status.tone)
                }
            }
            ManagementDivider()
            if (compact) {
                RoomOperationalNote(room, listing)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { RoomOperationalNote(room, listing) }
                    if (listing != null && canManageListings) {
                        ManagementLink(R.string.management_view_listing) { onNavigate(ManagementDestination.ListingPreview(listing.id)) }
                    } else if (canManageListings && room.status != ManagementRoomStatus.Maintenance) {
                        ManagementMuted(stringResource(R.string.management_room_not_listed))
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomOperationalNote(room: ManagementRoom, listing: ManagementListing?) {
    ManagementMuted(
        room.maintenanceNote?.takeIf { room.status == ManagementRoomStatus.Maintenance }
            ?: listing?.let { stringResource(R.string.management_room_listing, stringResource(it.status.label)) }
            ?: room.name ?: stringResource(R.string.management_room_regular_operation),
    )
}

@Composable
internal fun HouseDetail(
    houseId: String,
    state: ManagementUiState,
    onNavigate: (ManagementDestination) -> Unit,
    onBack: () -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    val house = state.houses.find { it.id == houseId } ?: return ManagementUnavailable(onBack)
    val rooms = state.rooms.filter { it.houseId == house.id }
    var archive by rememberSaveable { mutableStateOf(false) }
    var editingMember by rememberSaveable { mutableStateOf<String?>(null) }
    val canMutate = !state.offline && !state.busy && !house.archived
    ManagementHeader(stringResource(R.string.management_house_detail), onBack) {
        if (house.canEdit && canMutate) ManagementLink(R.string.management_edit) { onNavigate(ManagementDestination.HouseEditor(house.id)) }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
    ) {
        item {
            Text(house.name, style = MaterialTheme.typography.headlineMedium)
            ManagementMuted(house.district)
        }
        if (house.address.isNotBlank()) item {
            ManagementCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManagementMuted(stringResource(R.string.management_exact_address))
                    Text(house.address, style = MaterialTheme.typography.bodyLarge)
                    ManagementMuted(stringResource(R.string.management_exact_address_note))
                }
            }
        }
        if (house.canManageRooms || house.canManageListings) item {
            ManagementSection(stringResource(R.string.management_room_list, rooms.size)) {
                if (house.canManageRooms && canMutate) ManagementAddButton(R.string.management_room, { onNavigate(ManagementDestination.RoomEditor(house.id)) }, compact = true)
            }
        }
        items(rooms, key = ManagementRoom::id) { room ->
            ManagementRoomCard(room, state.listings.find { it.roomId == room.id }, house.canManageListings, onNavigate)
        }
        if (house.areaCode != null && house.canManageMembers && canMutate) item {
            ManagementLink(R.string.management_add_member) { editingMember = "" }
        }
        if (house.members.isNotEmpty()) {
            item { ManagementSection(stringResource(R.string.management_members)) }
            items(house.members, key = ManagementMember::id) { member ->
                ManagementCard(
                    Modifier.fillMaxWidth(),
                    onClick = if (house.canManageMembers && !member.owner && canMutate) ({ editingMember = member.id }) else null,
                ) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(member.name, style = MaterialTheme.typography.titleMedium)
                            ManagementMuted(stringResource(if (member.owner) R.string.management_member_owner else R.string.management_member_manager))
                        }
                        if (house.canManageMembers && !member.owner && canMutate) ManagementIcon(R.drawable.management_next)
                    }
                }
            }
        }
        if (house.canEdit && canMutate) {
            item { ManagementAction(R.string.management_archive_house, { archive = true }, Modifier.fillMaxWidth(), RentoraButtonKind.Outlined) }
        }
    }
    if (archive) ArchiveDialog(R.string.management_archive_house, { archive = false }) {
        onAction(ManagementUiAction.ArchiveHouse(house.id, house.version))
    }
    val target = if (editingMember == "") ManagementMember("", "", false) else house.members.find { it.id == editingMember }
    target?.let { member ->
        val version = rememberSaveable(member.id) { house.version }
        ManagementMemberEditor(member, house.areaCode != null, { editingMember = null }) {
            onAction(ManagementUiAction.UpdateMember(house.id, it, version))
        }
    }
}

@Composable
private fun ManagementMemberEditor(member: ManagementMember, online: Boolean, onDismiss: () -> Unit, onSave: (ManagementMember) -> Unit) {
    var accountId by rememberSaveable(member.id) { mutableStateOf(member.id) }
    val valid = !online || accountId.matches(Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
    var revoke by rememberSaveable(member.id) { mutableStateOf(false) }
    var rooms by rememberSaveable(member.id) { mutableStateOf(member.canManageRooms) }
    var listings by rememberSaveable(member.id) { mutableStateOf(member.canManageListings) }
    var finance by rememberSaveable(member.id) { mutableStateOf(member.canViewFinance) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(member.name.ifBlank { stringResource(R.string.management_add_member) }) },
        text = {
            Column {
                if (member.id.isBlank()) ManagementField(accountId, { accountId = it.trim().lowercase() }, R.string.management_member_id)
                if (online && member.id.isNotBlank()) MemberPermission(R.string.management_revoke, revoke) { revoke = it }
                MemberPermission(R.string.management_role_room, rooms, { rooms = it })
                MemberPermission(R.string.management_role_listing, listings, { listings = it })
                MemberPermission(R.string.management_role_finance, finance, { finance = it })
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(member.copy(id = accountId, active = !revoke, canManageRooms = rooms, canManageListings = listings, canViewFinance = finance)); onDismiss() }) { Text(stringResource(R.string.management_permission_save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.management_cancel)) } },
    )
}

@Composable
private fun MemberPermission(label: Int, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val title = stringResource(label)
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChecked)
            .semantics { contentDescription = title },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(RentoraSizes.touchTarget), contentAlignment = Alignment.Center) {
            Checkbox(checked = checked, onCheckedChange = null)
        }
        Text(title, Modifier.clearAndSetSemantics {})
    }
}

@Composable
internal fun HouseEditor(houseId: String?, state: ManagementUiState, onBack: () -> Unit, onAction: (ManagementUiAction) -> Unit) {
    val house = state.houses.find { it.id == houseId && it.canEdit && !it.archived }
    if (houseId != null && house == null || houseId == null && !state.canCreateHouse) return ManagementUnavailable(onBack)
    var name by rememberSaveable(houseId, house?.version) { mutableStateOf(house?.name.orEmpty()) }
    var area by rememberSaveable(houseId, house?.version) { mutableStateOf(house?.areaCode ?: house?.district.orEmpty()) }
    var draft by rememberSaveable(houseId, house?.version) { mutableStateOf(house?.draft == true) }
    var address by rememberSaveable(houseId, house?.version) { mutableStateOf(house?.address.orEmpty()) }
    var validation by rememberSaveable(houseId, house?.version) { mutableStateOf(false) }
    val version = rememberSaveable(houseId, house?.version) { house?.version ?: 0L }
    ManagementForm(
        stringResource(if (houseId == null) R.string.management_add_house else R.string.management_house_edit),
        onBack,
        footer = {
            ManagementAction(
                R.string.management_save_house,
                {
                    validation = true
                    if (name.isNotBlank() && area.isNotBlank() && address.isNotBlank()) {
                        onAction(ManagementUiAction.SaveHouse(house?.copy(version = version), ManagementHouseInput(name.trim(), area.trim(), address.trim(), draft)))
                    }
                },
                Modifier.fillMaxWidth(),
                enabled = !state.offline,
                loading = state.busy,
            )
        },
    ) {
        ManagementField(name, { name = it.take(120) }, R.string.management_house_name, error = validation && name.isBlank())
        if (state.catalog != null) {
            val choices = state.catalog.areas
            ManagementPicker(choices[area] ?: stringResource(if (choices.isEmpty()) R.string.management_no_area else R.string.management_area),
                choices.map { it.key to it.value }) { area = it }
            MemberPermission(R.string.management_draft_asset, draft) { draft = it }
        } else ManagementField(area, { area = it.take(120) }, R.string.management_area, error = validation && area.isBlank())
        ManagementField(address, { address = it.take(240) }, R.string.management_exact_address, error = validation && address.isBlank())
        ManagementMuted(stringResource(R.string.management_exact_address_note))
    }
}

@Composable
internal fun RoomDetail(
    roomId: String,
    state: ManagementUiState,
    onNavigate: (ManagementDestination) -> Unit,
    onBack: () -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    val room = state.rooms.find { it.id == roomId } ?: return ManagementUnavailable(onBack)
    val house = state.houses.find { it.id == room.houseId } ?: return ManagementUnavailable(onBack)
    val listing = state.listings.find { it.roomId == room.id }
    var archive by rememberSaveable { mutableStateOf(false) }
    val canManage = house.canManageRooms && !house.archived && room.status != ManagementRoomStatus.Archived && !state.offline && !state.busy
    ManagementHeader(stringResource(R.string.management_room_detail), onBack) {
        if (canManage) ManagementLink(R.string.management_edit) { onNavigate(ManagementDestination.RoomEditor(house.id, room.id)) }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(room.code, style = MaterialTheme.typography.headlineMedium)
        ManagementMuted(house.name)
        ManagementBadge(room.statusLabel, room.status.tone)
        ManagementCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(room.summary(), style = MaterialTheme.typography.titleMedium)
                if (!room.referenceOnly) ManagementMuted(stringResource(R.string.management_two_labels, stringResource(R.string.management_floor), room.floor.toString()))
                if (state.catalog == null) {
                    ManagementDivider()
                    ManagementMuted(stringResource(R.string.management_base_rent))
                    Text(stringResource(R.string.management_monthly_rent, room.rent.vnd()), style = MaterialTheme.typography.titleMedium)
                    ManagementMuted(stringResource(R.string.management_deposit))
                    Text(stringResource(R.string.management_amount, room.deposit.vnd()), style = MaterialTheme.typography.titleMedium)
                }
                room.maintenanceNote?.let { ManagementMuted(it) }
            }
        }
        if (house.canManageListings && !house.archived) {
            val destination = if (listing == null) ManagementDestination.ListingEditor(roomId = room.id) else ManagementDestination.ListingPreview(listing.id)
            if (listing != null || !state.offline && room.status != ManagementRoomStatus.Archived) {
                ManagementAction(if (listing == null) R.string.management_add_listing else R.string.management_view_listing, { onNavigate(destination) }, Modifier.fillMaxWidth(), RentoraButtonKind.Outlined)
            }
        }
        if (canManage && !room.preventsArchive()) {
            ManagementAction(R.string.management_archive_room, { archive = true }, Modifier.fillMaxWidth(), RentoraButtonKind.Outlined)
        }
    }
    if (archive) ArchiveDialog(R.string.management_archive_room, { archive = false }) {
        onAction(ManagementUiAction.ArchiveRoom(room.id, room.version))
    }
}

@Composable
internal fun ArchiveDialog(label: Int, onDismiss: () -> Unit, onArchive: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(label)) },
        text = { Text(stringResource(R.string.management_archive_confirm)) },
        confirmButton = { TextButton({ onArchive(); onDismiss() }) { Text(stringResource(label)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.management_cancel)) } },
    )
}

@Composable
internal fun RoomEditor(destination: ManagementDestination.RoomEditor, state: ManagementUiState, onBack: () -> Unit, onAction: (ManagementUiAction) -> Unit) {
    val room = state.rooms.find { it.id == destination.roomId && it.houseId == destination.houseId }
    val houses = state.houses.filter { it.canManageRooms && !it.archived }
    var houseId by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(destination.houseId) }
    val house = houses.find { it.id == houseId }
    if (house == null || destination.roomId != null && (room == null || room.status == ManagementRoomStatus.Archived)) return ManagementUnavailable(onBack)
    var code by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.code.orEmpty()) }
    val online = state.catalog != null
    var name by rememberSaveable(destination.roomId, room?.version) { mutableStateOf(room?.name.orEmpty()) }
    var draft by rememberSaveable(destination.roomId, room?.version) { mutableStateOf(room?.draft == true) }
    var reason by rememberSaveable(destination.roomId, room?.version) { mutableStateOf(room?.maintenanceNote.orEmpty()) }
    var floor by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.floor?.toString().orEmpty()) }
    var type by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.type ?: ManagementRoomType.Room) }
    var area by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.exactArea?.toPlainString() ?: room?.area?.toString().orEmpty()) }
    var capacity by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.capacity?.toString().orEmpty()) }
    var rent by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.rent?.vnd().orEmpty()) }
    var deposit by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.deposit?.vnd().orEmpty()) }
    var status by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(room?.status ?: ManagementRoomStatus.Available) }
    var validate by rememberSaveable(destination.roomId, destination.houseId, room?.version) { mutableStateOf(false) }
    val version = rememberSaveable(destination.roomId, room?.version) { room?.version ?: 0L }
    val floorValue = floor.toIntOrNull()?.takeIf { it in 0..Short.MAX_VALUE.toInt() }
    val areaValue = area.replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it.scale() in 0..2 && it <= "99999.99".toBigDecimal() }
    val capacityValue = capacity.toIntOrNull()?.takeIf { it in 1..100 }
    val rentValue = rent.amountOrNull()?.takeIf { it > 0 }
    val depositValue = deposit.amountOrNull()

    ManagementForm(
        stringResource(if (room == null) R.string.management_new_room else R.string.management_room_edit),
        onBack,
        footer = {
            ManagementAction(
                R.string.management_save_room,
                {
                    validate = true
                    if (code.isNotBlank() && floorValue != null && areaValue != null && capacityValue != null && (if (online) status != ManagementRoomStatus.Maintenance || reason.isNotBlank() else rentValue != null && depositValue != null)) {
                        onAction(ManagementUiAction.SaveRoom(room?.copy(version = version), ManagementRoomInput(house.id, code.trim(), floorValue, type, areaValue.toInt(), capacityValue, rentValue ?: 0, depositValue ?: 0, status,
                            name.trim().ifBlank { code.trim() }, areaValue, reason.trim(), draft)))
                    }
                },
                Modifier.fillMaxWidth(),
                enabled = !state.offline,
                loading = state.busy,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.management_house_label), style = MaterialTheme.typography.bodyMedium)
            ManagementPicker(
                stringResource(R.string.management_two_labels, house.name, house.district),
                houses.map { it.id to it.name }.takeIf { room == null }.orEmpty(),
                { houseId = it },
            )
        }
        if (online) {
            ManagementField(name, { name = it.take(150) }, R.string.management_room_name)
            MemberPermission(R.string.management_draft_asset, draft) { draft = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementField(code, { code = it.take(40) }, R.string.management_room_code, Modifier.weight(1f), error = validate && code.isBlank())
            ManagementField(floor, { floor = it.take(4) }, R.string.management_floor, Modifier.weight(1f), number = true, error = validate && floorValue == null)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.management_room_type), style = MaterialTheme.typography.bodyMedium)
            ManagementChoices {
                ManagementRoomType.entries.forEach { candidate ->
                    ManagementChoice(stringResource(candidate.label), type == candidate, { type = candidate })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementField(area, { area = it.take(8) }, R.string.management_room_size, Modifier.weight(1f), number = true, error = validate && areaValue == null)
            ManagementField(capacity, { capacity = it.take(3) }, R.string.management_capacity, Modifier.weight(1f), number = true, error = validate && capacityValue == null)
        }
        if (!online) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementField(rent, { rent = it.take(19) }, R.string.management_base_rent, Modifier.weight(1f), number = true, error = validate && rentValue == null)
            ManagementField(deposit, { deposit = it.take(19) }, R.string.management_deposit, Modifier.weight(1f), number = true, error = validate && depositValue == null)
        }
        if (online && status == ManagementRoomStatus.Maintenance)
            ManagementField(reason, { reason = it.take(500) }, R.string.management_reason_service, error = validate && reason.isBlank())
        ManagementDivider()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.management_operation_status), style = MaterialTheme.typography.bodyMedium)
            if (room?.status == ManagementRoomStatus.Occupied) {
                ManagementBadge(room.statusLabel, room.status.tone)
                ManagementMuted(stringResource(R.string.management_hold_occupancy_note))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManagementChoice(stringResource(if (online) R.string.management_room_active else R.string.management_room_ready), status == ManagementRoomStatus.Available, { status = ManagementRoomStatus.Available }, Modifier.weight(1f), filledSelection = false)
                    ManagementChoice(stringResource(R.string.management_room_maintenance_action), status == ManagementRoomStatus.Maintenance, { status = ManagementRoomStatus.Maintenance }, Modifier.weight(1f), filledSelection = false)
                }
            }
        }
    }
}

@Composable
internal fun ManagementPicker(text: String, choices: List<Pair<String, String>>, onChoice: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        ManagementCard(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            onClick = if (choices.isNotEmpty()) ({ open = true }) else null,
        ) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (choices.isNotEmpty()) ManagementIcon(R.drawable.management_chevron)
            }
        }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { onChoice(id); open = false })
            }
        }
    }
}

@Composable
internal fun ManagementRoom.summary(): String = when {
    referenceOnly -> name.orEmpty()
    exactArea != null -> stringResource(R.string.management_room_dimensions, stringResource(type.label),
        exactArea.stripTrailingZeros().toPlainString(), capacity)
    else -> stringResource(R.string.management_room_type_summary, stringResource(type.label), area, capacity)
}

internal val ManagementRoom.statusLabel: Int
    get() = when {
        draft -> R.string.management_listing_draft
        name != null && status == ManagementRoomStatus.Available -> R.string.management_room_active
        else -> status.label
    }
