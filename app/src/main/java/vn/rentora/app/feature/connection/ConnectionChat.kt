package vn.rentora.app.feature.connection

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraShapes

@Composable
internal fun ConnectionChatPage(
    conversation: Conversation,
    mode: ConnectionMode,
    data: ConnectionData,
    model: ConnectionViewModel,
    onNavigate: (ConnectionRoute) -> Unit,
    onBack: () -> Unit,
    onOpenListing: (String) -> Unit,
    listingIsPublic: Boolean,
    onDebugRevoke: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var draft by rememberSaveable(conversation.id, mode) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val appointments = data.viewings.filter { it.conversationId == conversation.id }
    val featured = appointments.firstOrNull { it.status == ViewingStatus.Confirmed }
        ?: appointments.firstOrNull { it.status == ViewingStatus.Pending }
    val timeline = featured?.createdAt?.toLocalTime()
    val messages = conversation.messages.filter { it.sender == mode || it.delivery in setOf(Delivery.Sent, Delivery.Seen) }
    val beforeViewing = if (timeline != null) messages.filter { it.time <= timeline } else messages
    val afterViewing = if (timeline != null) messages.filter { it.time > timeline } else emptyList()
    LaunchedEffect(conversation.id, mode) { model.openChat(conversation.id, mode) }
    LaunchedEffect(messages.size) {
        if (messages.size > 3) listState.animateScrollToItem(messages.size + if (featured == null) 0 else 1)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        ChatHeader(conversation, mode, onBack, onNavigate, listingIsPublic, onDebugRevoke)
        Surface(color = colors.background) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConnectionImage(conversation.listing.image, Modifier.size(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        conversation.listing.title,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, lineHeight = 20.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.connection_price_context, conversation.listing.monthlyPrice, conversation.listing.room),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                        color = colors.onSurfaceVariant,
                    )
                    if (!listingIsPublic) {
                        Text(stringResource(R.string.market_listing_unavailable), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                if (listingIsPublic) {
                    ConnectionTextButton(R.string.connection_view_listing, onClick = { onOpenListing(conversation.listing.id) })
                }
            }
        }
        HorizontalDivider(color = colors.outline)
        LazyColumn(
            modifier = Modifier.weight(1f),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (messages.isEmpty() && featured == null) item(key = "empty-chat") {
                Text(
                    stringResource(R.string.connection_chat_empty),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else item(key = "chat-date") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(shape = RentoraShapes.control, color = colors.background) {
                        Text(
                            stringResource(R.string.connection_today),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            items(beforeViewing, key = { it.id }) { message ->
                ChatMessage(message, mode, canRetry = conversation.access == ConversationAccess.Open) {
                    model.retry(conversation.id, message.id, mode)
                }
            }
            if (featured != null) {
                item(key = "viewing-${featured.id}") {
                    ViewingChatCard(featured, conversation.listing, data) { onNavigate(ConnectionRoute.Viewing(featured.id)) }
                }
            }
            items(afterViewing, key = { it.id }) { message ->
                ChatMessage(message, mode, canRetry = conversation.access == ConversationAccess.Open) {
                    model.retry(conversation.id, message.id, mode)
                }
            }
        }
        HorizontalDivider(color = colors.outline)
        if (conversation.access == ConversationAccess.Open) {
            ChatComposer(
                value = draft,
                onEdit = { draft = it.take(1_000) },
                conversation = conversation,
                mode = mode,
                onCalendar = if (listingIsPublic) ({ onNavigate(ConnectionRoute.ProposeViewing(conversation.id)) }) else null,
                onSend = { if (model.send(conversation.id, mode, draft)) draft = "" },
            )
        } else {
            Surface(color = colors.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.connection_chat_closed), Modifier.padding(16.dp), color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ChatHeader(
    conversation: Conversation,
    mode: ConnectionMode,
    onBack: () -> Unit,
    onNavigate: (ConnectionRoute) -> Unit,
    listingIsPublic: Boolean,
    onDebugRevoke: (() -> Unit)?,
) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            ConnectionIcon(R.drawable.auth_back, stringResource(R.string.connection_back), tintInDark = true)
        }
        if (mode == ConnectionMode.Renter) ConnectionImage(conversation.avatar, Modifier.size(36.dp), circle = true)
        Column(Modifier.weight(1f)) {
            Text(conversation.nameFor(mode), style = MaterialTheme.typography.titleMedium.copy(lineHeight = 22.sp))
            val subtitle = if (mode == ConnectionMode.Renter) R.string.connection_host_of else R.string.connection_renter_for
            Text(
                stringResource(subtitle, conversation.listing.property),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                color = colors.onSurfaceVariant,
            )
        }
        if (listingIsPublic) {
            Box {
                IconButton(onClick = { showMore = true }, enabled = conversation.access == ConversationAccess.Open) {
                    ConnectionIcon(R.drawable.connection_more, stringResource(R.string.connection_more), 22.dp, tintInDark = true)
                }
                DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.connection_propose)) },
                        onClick = {
                            showMore = false
                            onNavigate(ConnectionRoute.ProposeViewing(conversation.id))
                        },
                    )
                    if (mode == ConnectionMode.Renter) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.connection_request)) },
                            onClick = {
                                showMore = false
                                onNavigate(ConnectionRoute.CreateRentalRequest(conversation.id))
                            },
                        )
                    }
                    if (onDebugRevoke != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.connection_debug_revoke)) },
                            onClick = {
                                showMore = false
                                onDebugRevoke()
                            },
                        )
                    }
                }
            }
        }
    }
    HorizontalDivider(color = colors.outline)
}

@Composable
private fun ChatMessage(message: ConnectionMessage, mode: ConnectionMode, canRetry: Boolean, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val outgoing = message.sender == mode
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxBubble = maxWidth * 0.82f
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                modifier = Modifier.widthIn(max = maxBubble),
                shape = RentoraShapes.control,
                color = if (outgoing) colors.primary else colors.surfaceVariant,
                contentColor = if (outgoing) colors.onPrimary else colors.onSurface,
            ) {
                Text(
                    text = message.text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (outgoing && message.delivery == Delivery.Failed) {
                    Text(stringResource(R.string.connection_send_failed), color = colors.error, style = MaterialTheme.typography.bodySmall)
                    if (canRetry) {
                        ConnectionTextButton(R.string.connection_retry, onRetry) {
                            ConnectionIcon(R.drawable.connection_retry, size = 14.dp, tintInDark = true)
                        }
                    }
                } else {
                    val label = if (outgoing && message.delivery == Delivery.Sending) {
                        stringResource(R.string.connection_sending)
                    } else message.time.displayTime()
                    Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp))
                    if (outgoing && message.delivery == Delivery.Seen) {
                        ConnectionIcon(R.drawable.connection_seen, stringResource(R.string.connection_seen), 14.dp, tintInDark = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewingChatCard(appointment: ViewingAppointment, listing: ConnectionListing, data: ConnectionData, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val confirmed = appointment.status == ViewingStatus.Confirmed
    val date = appointment.proposal.toLocalDate()
    val dayLabel = if (date == data.today) stringResource(R.string.connection_today) + ", " + date.displayDate() else date.displayDate()
    Surface(shape = RentoraShapes.control, border = BorderStroke(1.dp, colors.outline), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ConnectionIcon(R.drawable.connection_viewing_confirmed, size = 18.dp)
                Text(
                    stringResource(if (confirmed) R.string.connection_viewing_confirmed else R.string.connection_viewing_proposed),
                    modifier = Modifier.weight(1f),
                    color = if (confirmed) colors.tertiary else colors.primary,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                )
                Text(appointment.proposal.toLocalTime().displayTime(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            val room = stringResource(R.string.connection_room_context, listing.room, listing.property)
            Text(
                stringResource(R.string.connection_time_context, dayLabel, room),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
            )
            HorizontalDivider(color = colors.outline)
            ConnectionTextButton(R.string.connection_view_details, onOpen, Modifier.align(Alignment.End))
        }
    }
}

@Composable
private fun ChatComposer(value: String, onEdit: (String) -> Unit, conversation: Conversation, mode: ConnectionMode, onCalendar: (() -> Unit)?, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val placeholder = stringResource(R.string.connection_message_hint, conversation.nameFor(mode))
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onCalendar != null) {
            ChatIconButton(R.drawable.connection_calendar, stringResource(R.string.connection_propose), onCalendar)
        }
        Surface(
            modifier = Modifier.weight(1f),
            color = colors.background,
            shape = RentoraShapes.control,
            border = BorderStroke(1.dp, colors.outline),
        ) {
            BasicTextField(
                value = value,
                onValueChange = onEdit,
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = placeholder },
                decorationBox = { input ->
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        input()
                    }
                },
            )
        }
        ChatIconButton(R.drawable.connection_send, stringResource(R.string.connection_send), onSend, primary = true, enabled = value.isNotBlank())
    }
}

@Composable
private fun ChatIconButton(@DrawableRes asset: Int, description: String, onClick: () -> Unit, primary: Boolean = false, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RentoraShapes.control, color = if (primary) colors.primary else colors.surfaceVariant) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
            ConnectionIcon(asset, description, size = 22.dp, tintInDark = !primary)
        }
    }
}
