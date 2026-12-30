package vn.rentora.app.feature.management

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import vn.rentora.app.feature.marketplace.presentation.RemotePhoto
import vn.rentora.app.feature.marketplace.presentation.LocalPhotoReader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.rentora.app.R
import vn.rentora.app.feature.marketplace.domain.ListingCosts
import vn.rentora.app.feature.marketplace.presentation.ListingCostSection
import vn.rentora.app.feature.marketplace.presentation.PublishedCosts
import vn.rentora.app.feature.marketplace.domain.PriceLine
import vn.rentora.app.feature.management.data.lines
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.designsystem.RentoraIcon
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSymbol

@Composable
internal fun ManagementListings(
    state: ManagementUiState,
    onNavigate: (ManagementDestination) -> Unit,
    onBack: () -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<ManagementListingStatus?>(null) }
    val allowedHouses = state.houses.filter { !it.archived && it.canManageListings }
    val rooms = state.rooms.filter { room -> allowedHouses.any { it.id == room.houseId } }
    val listings = state.listings.filter { listing -> rooms.any { it.id == listing.roomId } }
    val canCreate = !state.offline && rooms.any { it.status != ManagementRoomStatus.Archived }
    val visible = listings.filter { selected == null || it.status == selected }
    ManagementHeader(stringResource(R.string.management_manage_listing_title), onBack) {
        if (canCreate) ManagementAddButton(R.string.management_add_listing, { onNavigate(ManagementDestination.ListingEditor()) })
    }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        ManagementChoices {
            ManagementChoice(stringResource(R.string.management_all_count, listings.size), selected == null, { selected = null })
            ManagementListingStatus.entries.sortedBy { listingFilterOrder(it) }.forEach { status ->
                ManagementChoice(stringResource(R.string.management_filter_count, stringResource(status.label), listings.count { it.status == status }), selected == status, { selected = status })
            }
        }
    }
    ManagementDivider()
    if (visible.isEmpty()) {
        ManagementEmpty(
            if (listings.isEmpty()) R.string.management_listing_empty else R.string.management_listing_filter_empty,
            if (listings.isEmpty()) R.string.management_listing_empty_description else null,
            R.string.management_add_listing.takeIf { listings.isEmpty() && canCreate },
        ) { onNavigate(ManagementDestination.ListingEditor()) }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(visible, key = ManagementListing::id) { listing ->
            val room = rooms.first { it.id == listing.roomId }
            val house = allowedHouses.first { it.id == room.houseId }
            ListingCard(listing, room, house, !state.offline && !state.busy, onNavigate, onAction)
        }
    }
}

private fun listingFilterOrder(status: ManagementListingStatus) = when (status) {
    ManagementListingStatus.Published -> 0
    ManagementListingStatus.Pending -> 1
    ManagementListingStatus.Draft -> 2
    ManagementListingStatus.Rejected -> 3
    ManagementListingStatus.Paused -> 4
    ManagementListingStatus.Expired -> 5
}

@Composable
private fun ListingCard(
    listing: ManagementListing,
    room: ManagementRoom,
    house: ManagementHouse,
    canEdit: Boolean,
    onNavigate: (ManagementDestination) -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    var menu by rememberSaveable(listing.id) { mutableStateOf(false) }
    var archive by rememberSaveable(listing.id) { mutableStateOf(false) }
    if (archive && canEdit) ArchiveDialog(R.string.management_archive_listing, { archive = false }) {
        onAction(ManagementUiAction.ArchiveListing(listing.id, listing.version))
    }
    val draft = listing.status == ManagementListingStatus.Draft && house.areaCode == null
    val pending = listing.status == ManagementListingStatus.Pending
    val preview = { onNavigate(ManagementDestination.ListingPreview(listing.id)) }
    val edit = { onNavigate(ManagementDestination.ListingEditor(listing.id)) }
    ManagementCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                LocalManagementPhoto(listing.photoUris.firstOrNull(), Modifier.size(76.dp).clip(RentoraShapes.control))
                Column(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                        ManagementBadge(listing.status.label, listing.status.tone)
                        Box {
                            ManagementIconButton(R.drawable.management_more, R.string.management_listing_more, { menu = true }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.management_preview)) }, { menu = false; preview() })
                                if (!pending && canEdit) DropdownMenuItem({ Text(stringResource(R.string.management_edit)) }, { menu = false; edit() })
                                if (house.areaCode != null && canEdit) {
                                    DropdownMenuItem({ Text(stringResource(R.string.management_archive_listing)) }, {
                                        menu = false
                                        archive = true
                                    })
                                }
                                if (listing.status == ManagementListingStatus.Published && canEdit) {
                                    DropdownMenuItem({ Text(stringResource(R.string.management_listing_paused)) }, {
                                        menu = false
                                        onAction(ManagementUiAction.PauseListing(listing.id, listing.version))
                                    })
                                }
                            }
                        }
                    }
                    Text(listing.title, style = MaterialTheme.typography.titleMedium)
                    ManagementMuted(stringResource(R.string.management_two_labels, room.code, house.name))
                }
            }
            if (draft) {
                Row(
                    Modifier.fillMaxWidth().clip(RentoraShapes.control).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ManagementMuted(stringResource(R.string.management_listing_missing), Modifier.weight(1f))
                    if (canEdit) ManagementAction(R.string.management_listing_complete, edit)
                }
            } else {
                ManagementDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.management_monthly_rent, listing.rent.vnd()), style = MaterialTheme.typography.titleMedium)
                        if (house.areaCode == null) ManagementMuted(
                            listing.rejectionReason ?: listing.submittedLabel?.takeIf { pending }
                                ?.let { stringResource(R.string.management_submission_label, it) }
                                ?: stringResource(R.string.management_listing_activity, listing.views, listing.requests),
                        )
                    }
                    if (pending || !canEdit) ManagementAction(R.string.management_preview, preview, kind = RentoraButtonKind.Outlined)
                    else ManagementAction(R.string.management_edit, edit, kind = RentoraButtonKind.Outlined)
                }
            }
        }
    }
}

@Composable
internal fun ListingEditor(
    destination: ManagementDestination.ListingEditor,
    state: ManagementUiState,
    onBack: () -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    val listing = state.listings.find { it.id == destination.listingId }
    val housesById = state.houses.filter { it.canManageListings && !it.archived }.associateBy(ManagementHouse::id)
    val rooms = state.rooms.filter { room ->
        room.status != ManagementRoomStatus.Archived && room.houseId in housesById &&
            (state.catalog != null || room.id == listing?.roomId || state.listings.none { it.roomId == room.id })
    }
    val initialRoomId = listing?.roomId ?: destination.roomId
    val initialRoom = if (initialRoomId == null) rooms.firstOrNull() else rooms.find { it.id == initialRoomId }
    if (destination.listingId != null && (listing == null || initialRoom?.id != listing.roomId)) return ManagementUnavailable(onBack)
    if (initialRoom == null) {
        ManagementHeader(stringResource(R.string.management_write_listing), onBack)
        return ManagementEmpty(R.string.management_no_rooms_to_list)
    }
    if (listing?.status == ManagementListingStatus.Pending) {
        ManagementHeader(stringResource(R.string.management_write_listing), onBack)
        return ManagementEmpty(R.string.management_copied_listing)
    }

    val online = state.catalog != null
    val identity = destination.listingId ?: destination.roomId
    val editorId = rememberSaveable(identity) { java.util.UUID.randomUUID().toString() }
    var roomId by rememberSaveable(identity, listing?.version) { mutableStateOf(initialRoom.id) }
    val room = rooms.find { it.id == roomId } ?: return ManagementUnavailable(onBack)
    val house = housesById.getValue(room.houseId)
    var title by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.title.orEmpty()) }
    var rent by rememberSaveable(identity, listing?.version) { mutableStateOf(if (online && listing == null) "" else (listing?.rent ?: initialRoom.rent).vnd()) }
    var deposit by rememberSaveable(identity, listing?.version) { mutableStateOf(if (online && listing == null) "" else (listing?.deposit ?: initialRoom.deposit).vnd()) }
    var electricity by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.electricity?.vnd().orEmpty()) }
    var water by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.water?.vnd().orEmpty()) }
    var service by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.serviceFee?.vnd().orEmpty()) }
    var available by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.availableFrom?.toString().orEmpty()) }
    val date = runCatching { java.time.LocalDate.parse(available) }.getOrNull()
    var codes by rememberSaveable(identity, listing?.version) { mutableStateOf<List<String>>(listing?.facilityCodes.orEmpty().toList()) }
    var amenities by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.amenities.orEmpty()) }
    var rules by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.rules.orEmpty()) }
    var description by rememberSaveable(identity, listing?.version) { mutableStateOf(listing?.description.orEmpty()) }
    var photos by rememberSaveable(identity, listing?.version) { mutableStateOf<List<String>>(ArrayList(listing?.photoUris.orEmpty())) }
    var preview by rememberSaveable(identity, listing?.version) { mutableStateOf(false) }
    var validate by rememberSaveable(identity, listing?.version) { mutableStateOf(false) }
    var requireMedia by rememberSaveable(identity, listing?.version) { mutableStateOf(false) }
    val version = rememberSaveable(identity, listing?.version) { listing?.version ?: 0L }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { selected ->
        photos = ArrayList((photos + selected.map(Uri::toString)).distinct().take(10))
    }
    val rentValue = rent.amountOrNull()?.takeIf { it > 0 }
    val depositValue = deposit.amountOrNull()
    val electricityValue = electricity.amountOrNull()
    val waterValue = water.amountOrNull()
    val serviceValue = service.amountOrNull()
    val hasBadFee = electricity.isNotBlank() && electricityValue == null ||
        water.isNotBlank() && waterValue == null || service.isNotBlank() && serviceValue == null

    fun currentInput() = ManagementListingInput(
        room.id,
        title.trim(),
        rentValue ?: 0L,
        depositValue ?: 0L,
        electricityValue,
        waterValue,
        serviceValue,
        if (online) codes.joinToString(", ") { state.catalog?.amenities?.get(it) ?: it } else amenities.trim(),
        rules.trim(),
        description.trim(),
        photos.toList(), date, codes.toSet(),
    )

    fun save(submit: Boolean) {
        validate = true
        requireMedia = submit
        val complete = photos.isNotEmpty() && (online || electricityValue != null && waterValue != null)
        if ((available.isBlank() || date != null) && title.isNotBlank() && rentValue != null && depositValue != null && !hasBadFee && (!submit || complete)) {
            onAction(ManagementUiAction.SaveListing(listing?.copy(version = version), currentInput(), submit, editorId))
        }
    }

    if (preview) {
        BackHandler { preview = false }
        ManagementHeader(stringResource(R.string.management_preview), { preview = false })
        ListingPreviewContent(currentInput(), room, house.district, rentValue, depositValue, listing?.feeLines.orEmpty())
        return
    }
    ManagementForm(
        title = stringResource(R.string.management_write_listing),
        onBack = onBack,
        action = { ManagementLink(R.string.management_preview) { preview = true } },
        footer = {
            if (listing?.status != ManagementListingStatus.Published) {
                ManagementAction(R.string.management_save_draft, { save(false) }, kind = RentoraButtonKind.Outlined, enabled = !state.offline && !state.busy)
            }
            ManagementAction(R.string.management_submit_listing, { save(true) }, Modifier.weight(1f), enabled = !state.offline, loading = state.busy)
        },
    ) {
        LinkedRoomSummary(room, house)
        if (listing == null && destination.roomId == null && rooms.size > 1) {
            val choices = rooms.map { candidate ->
                val label = stringResource(R.string.management_two_labels, candidate.code, housesById.getValue(candidate.houseId).name)
                candidate.id to label
            }
            ManagementPicker(stringResource(R.string.management_two_labels, room.code, house.name), choices) { selected ->
                roomId = selected
                rooms.find { it.id == selected }?.let { replacement ->
                    if (!online) {
                        rent = replacement.rent.vnd()
                        deposit = replacement.deposit.vnd()
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ManagementSection(stringResource(R.string.management_photos)) {
                ManagementMuted(stringResource(R.string.management_photo_count, photos.size))
            }
            PhotoPickerRow(photos, if (!online) null else { key -> photos = ArrayList(listOf(key) + (photos - key)) }, { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { uri ->
                photos = ArrayList(photos.filterNot { it == uri })
            }
            if (requireMedia && photos.isEmpty()) ManagementMuted(stringResource(R.string.management_listing_missing))
        }
        ManagementField(title, { title = it.take(150) }, R.string.management_listing_title, error = validate && title.isBlank())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementField(rent, { rent = it.take(19) }, R.string.management_listing_rent, Modifier.weight(1f), number = true, error = validate && rentValue == null)
            ManagementField(deposit, { deposit = it.take(19) }, R.string.management_deposit, Modifier.weight(1f), number = true, error = validate && depositValue == null)
        }
        ManagementDivider()
        ManagementSection(stringResource(R.string.management_fee_title))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ManagementField(electricity, { electricity = it.take(19) }, R.string.management_electricity, Modifier.weight(1f), number = true, error = electricityValue == null && (!online && requireMedia || validate && electricity.isNotBlank()))
            ManagementField(water, { water = it.take(19) }, R.string.management_water, Modifier.weight(1f), number = true, error = waterValue == null && (!online && requireMedia || validate && water.isNotBlank()))
        }
        ManagementField(service, { service = it.take(19) }, R.string.management_service_fee, number = true, error = validate && service.isNotBlank() && serviceValue == null)
        ManagementDivider()
        if (state.catalog != null) {
            ManagementField(available, { available = it.take(10) }, R.string.management_available_date, error = validate && available.isNotBlank() && date == null)
            ManagementChoices {
                state.catalog.amenities.forEach { (key, label) ->
                    ManagementChoice(label, key in codes, { codes = ArrayList(if (key in codes) codes - key else codes + key) })
                }
            }
        } else ManagementField(amenities, { amenities = it.take(600) }, R.string.management_listing_amenities, multiline = true)
        if (!online) ManagementField(rules, { rules = it.take(600) }, R.string.management_listing_rules, multiline = true)
        ManagementField(description, { description = it.take(if (online) 4000 else 1600) }, R.string.management_listing_description, multiline = true)
    }
}

@Composable
private fun LinkedRoomSummary(room: ManagementRoom, house: ManagementHouse) {
    ManagementCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ManagementMuted(stringResource(R.string.management_listing_linked_room))
                Text(stringResource(R.string.management_two_labels, room.code, house.name), style = MaterialTheme.typography.titleMedium)
                ManagementMuted(room.summary())
            }
            ManagementBadge(room.statusLabel, room.status.tone)
        }
    }
}

@Composable
private fun PhotoPickerRow(photos: List<String>, onCover: ((String) -> Unit)?, onAdd: () -> Unit, onRemove: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (photos.isEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) { Box(Modifier.weight(1f).aspectRatio(1f).clip(RentoraShapes.control).background(scheme.surfaceVariant)) }
            AddPhotoCard(onAdd, Modifier.weight(1f).aspectRatio(1f))
        }
    } else {
        ManagementChoices {
            photos.forEachIndexed { index, uri ->
                Box(Modifier.size(112.dp).clip(RentoraShapes.control).background(scheme.surfaceVariant)) {
                    LocalManagementPhoto(uri, Modifier.fillMaxSize())
                    if (index != 0 && onCover != null) androidx.compose.material3.TextButton({ onCover(uri) }, Modifier.align(Alignment.BottomCenter)) {
                        Text(stringResource(R.string.management_make_cover))
                    }
                    if (index == 0) {
                        Text(stringResource(R.string.management_cover_photo), Modifier.align(Alignment.BottomStart).padding(6.dp).background(scheme.inverseSurface, RentoraShapes.control).padding(5.dp), color = scheme.inverseOnSurface, style = MaterialTheme.typography.labelSmall)
                    }
                    androidx.compose.material3.IconButton({ onRemove(uri) }, Modifier.align(Alignment.TopEnd)) {
                        vn.rentora.core.designsystem.RentoraIcon(vn.rentora.core.designsystem.RentoraSymbol.Close, stringResource(R.string.management_remove_photo, index + 1))
                    }
                }
            }
            if (photos.size < 10) AddPhotoCard(onAdd, Modifier.size(112.dp))
        }
    }
}

@Composable
private fun AddPhotoCard(onAdd: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    ManagementCard(modifier, color = scheme.surfaceContainerLow, onClick = onAdd) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ManagementIcon(R.drawable.management_add_photo, tint = scheme.primary)
            Text(stringResource(R.string.management_add_photo), style = MaterialTheme.typography.bodySmall, color = scheme.primary)
        }
    }
}

@Composable
internal fun ListingPreview(destination: ManagementDestination.ListingPreview, state: ManagementUiState, onBack: () -> Unit) {
    val listing = state.listings.find { it.id == destination.listingId } ?: return ManagementUnavailable(onBack)
    val room = state.rooms.find { it.id == listing.roomId } ?: return ManagementUnavailable(onBack)
    val house = state.houses.find { it.id == room.houseId && it.canManageListings && !it.archived } ?: return ManagementUnavailable(onBack)
    ManagementHeader(stringResource(R.string.management_preview), onBack)
    ListingPreviewContent(
        ManagementListingInput(room.id, listing.title, listing.rent, listing.deposit, listing.electricity, listing.water, listing.serviceFee, listing.amenities, listing.rules, listing.description, listing.photoUris, listing.availableFrom),
        room,
        house.district,
        fees = listing.feeLines,
    )
}

@Composable
private fun ListingPreviewContent(
    input: ManagementListingInput,
    room: ManagementRoom,
    approximateArea: String,
    rent: Long? = input.rent,
    deposit: Long? = input.deposit,
    fees: List<PriceLine> = emptyList(),
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.management_preview_private), color = scheme.primary, style = MaterialTheme.typography.labelMedium)
        input.photoUris.firstOrNull()?.let { LocalManagementPhoto(it, Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RentoraShapes.card)) }
        Text(input.title.ifBlank { stringResource(R.string.management_listing_title) }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        ManagementMuted(stringResource(R.string.market_approx_address, approximateArea))
        ManagementMuted(room.summary())
        ManagementCard(Modifier.fillMaxWidth()) {
            if (room.name != null) {
                PublishedCosts(input.lines(fees), rent, deposit)
            } else ListingCostSection(
                input.roomId,
                ListingCosts(rent, deposit, input.serviceFee, input.electricity, input.water),
                room.capacity.coerceAtLeast(1),
                Modifier.padding(16.dp),
            )
        }
        val sections = listOf(R.string.management_listing_description to input.description, R.string.management_listing_amenities to input.amenities, R.string.management_listing_rules to input.rules)
        sections.filter { it.second.isNotBlank() }.forEach { (label, value) ->
            ManagementSection(stringResource(label))
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun LocalManagementPhoto(uri: String?, modifier: Modifier) {
    if (uri != null && LocalPhotoReader.current != null && !uri.startsWith("content:")) {
        RemotePhoto(uri, null, modifier)
        return
    }
    val context = LocalContext.current
    val resolver = context.contentResolver
    val bitmap by key(uri) {
        produceState<ImageBitmap?>(null, context) {
            value = withContext(Dispatchers.IO) {
                val source = uri?.let(Uri::parse) ?: return@withContext null
                val localResource = source.scheme == ContentResolver.SCHEME_ANDROID_RESOURCE && source.authority == context.packageName
                if (source.scheme != ContentResolver.SCHEME_CONTENT && !localResource) return@withContext null
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    val longest = maxOf(bounds.outWidth, bounds.outHeight)
                    if (longest <= 0) return@withContext null
                    val options = BitmapFactory.Options().apply {
                        while (longest / inSampleSize.coerceAtLeast(1) > 1024) inSampleSize = inSampleSize.coerceAtLeast(1) * 2
                    }
                    resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
                } catch (_: SecurityException) {
                    null
                } catch (_: java.io.IOException) {
                    null
                }
            }
        }
    }
    val photo = bitmap
    if (photo != null) {
        Image(photo, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            RentoraIcon(RentoraSymbol.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
