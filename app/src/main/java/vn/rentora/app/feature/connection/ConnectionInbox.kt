package vn.rentora.app.feature.connection

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraFeedback
import vn.rentora.core.designsystem.RentoraIcon
import vn.rentora.core.designsystem.RentoraLoading
import vn.rentora.core.designsystem.RentoraShapes
import vn.rentora.core.designsystem.RentoraSymbol
import vn.rentora.core.designsystem.RentoraTone

@Composable
internal fun ConnectionInboxPage(
    tab: ConnectionTab,
    mode: ConnectionMode,
    data: ConnectionData,
    onNavigate: (ConnectionRoute) -> Unit,
    onRetry: () -> Unit,
) {
    val conversations = data.conversationsFor(mode)
    val unread = conversations.sumOf { it.unreadFor(mode) }
    val hasUnreadNotices = data.noticesFor(mode).any { it.unread }
    val schemes = MaterialTheme.colorScheme
    ConnectionTopBar(stringResource(R.string.connection_inbox)) {
        IconButton(onClick = { onNavigate(ConnectionRoute.Notifications) }) {
            Box(Modifier.size(24.dp)) {
                val label = if (hasUnreadNotices) R.string.connection_notifications_with_unread else R.string.connection_notifications
                ConnectionIcon(R.drawable.connection_bell, stringResource(label), tintInDark = true)
                if (hasUnreadNotices) {
                    Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(schemes.primary, CircleShape))
                }
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RentoraShapes.control,
        color = schemes.background,
        border = BorderStroke(1.dp, schemes.outline),
    ) {
        Row(Modifier.padding(4.dp).selectableGroup()) {
            ConnectionTab.entries.forEach { item ->
                val selected = item == tab
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .selectable(selected, role = Role.Tab, onClick = { onNavigate(ConnectionRoute.Inbox(item)) }),
                    shape = RentoraShapes.control,
                    color = if (selected) schemes.surface else schemes.background,
                    contentColor = if (selected) schemes.primary else schemes.onSurfaceVariant,
                ) {
                    Box(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(item.title), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
    HorizontalDivider(color = schemes.outline)
    when (data.inboxLoadState) {
        InboxLoadState.Loading -> {
            RentoraLoading(Modifier.fillMaxSize(), stringResource(R.string.connection_inbox_loading))
            return
        }
        InboxLoadState.Failed -> {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                RentoraFeedback(
                    title = stringResource(R.string.connection_inbox_failed),
                    message = stringResource(R.string.connection_inbox_failed_hint),
                    tone = RentoraTone.Error,
                    actionLabel = stringResource(R.string.connection_retry),
                    onAction = onRetry,
                )
            }
            return
        }
        InboxLoadState.Ready -> Unit
    }
    when (tab) {
        ConnectionTab.Chats -> {
            var unreadOnly by rememberSaveable { mutableStateOf(false) }
            ConnectionUnreadFilter(unreadOnly, unread) { unreadOnly = it }
            val visible = if (unreadOnly) conversations.filter { it.unreadFor(mode) > 0 } else conversations
            if (visible.isEmpty()) {
                ConnectionEmpty(if (unreadOnly) R.string.connection_empty_unread_chats else R.string.connection_empty_chats)
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(visible, key = { it.id }) { conversation ->
                        ConversationRow(conversation, mode) { onNavigate(ConnectionRoute.Chat(conversation.id)) }
                    }
                }
            }
        }
        ConnectionTab.Viewings -> {
            val viewings = data.viewings.filter { data.conversation(it.conversationId, mode) != null }
            if (viewings.isEmpty()) {
                ConnectionEmpty(R.string.connection_empty_viewings)
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(viewings, key = { it.id }) { viewing ->
                        val listing = data.conversation(viewing.conversationId, mode)?.listing
                        if (listing != null) {
                            ConnectionActivityRow(listing.title, viewing.proposal.displayWhen(), viewing.status.label) {
                                onNavigate(ConnectionRoute.Viewing(viewing.id))
                            }
                        }
                    }
                }
            }
        }
        ConnectionTab.Requests -> {
            val requests = data.requests.filter { data.conversation(it.conversationId, mode) != null }
            if (requests.isEmpty()) {
                ConnectionEmpty(R.string.connection_empty_requests)
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(requests, key = { it.id }) { request ->
                        val listing = data.conversation(request.conversationId, mode)?.listing
                        if (listing != null) {
                            val title = if (mode == ConnectionMode.Host) request.applicant else listing.title
                            ConnectionActivityRow(title, request.moveIn.displayDate(), request.status.label) {
                                onNavigate(ConnectionRoute.RentalRequest(request.id))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ConnectionUnreadFilter(unreadOnly: Boolean, count: Int, onSelect: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterPill(stringResource(R.string.connection_all), !unreadOnly, onClick = { onSelect(false) })
        FilterPill(stringResource(R.string.connection_unread, count), unreadOnly, onClick = { onSelect(true) })
    }
    HorizontalDivider(color = scheme.outline)
}

@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RentoraShapes.control,
            color = if (selected) scheme.primary else scheme.surface,
            contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
            border = if (selected) null else BorderStroke(1.dp, scheme.outline),
        ) {
            Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ConversationRow(conversation: Conversation, mode: ConnectionMode, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val unread = conversation.unreadFor(mode)
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), color = colors.surface) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(52.dp)) {
                if (mode == ConnectionMode.Renter) {
                    ConnectionImage(conversation.avatar, Modifier.fillMaxSize(), circle = true)
                    if (conversation.avatar != null) {
                        Surface(
                            modifier = Modifier.align(Alignment.BottomEnd).size(11.dp),
                            shape = CircleShape,
                            color = colors.tertiary,
                            border = BorderStroke(1.dp, colors.surface),
                        ) {}
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.connection_chat_title, conversation.nameFor(mode), conversation.listing.property),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        conversation.timeLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (unread > 0) colors.primary else colors.onSurfaceVariant,
                    )
                }
                Text(conversation.subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        conversation.preview,
                        modifier = Modifier.weight(1f),
                        color = if (unread > 0) colors.onSurface else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        maxLines = if (unread > 0) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (unread > 0) {
                        Surface(shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary) {
                            Text(unread.toString(), Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider(color = colors.outline)
}

@Composable
private fun ConnectionActivityRow(title: String, secondary: String, @StringRes status: Int, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(secondary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ConnectionBadge(status)
            ConnectionIcon(R.drawable.connection_chevron, size = 20.dp, tintInDark = true)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}

@Composable
internal fun ConnectionNotificationsPage(
    data: ConnectionData,
    mode: ConnectionMode,
    model: ConnectionViewModel,
    onNavigate: (ConnectionRoute) -> Unit,
    onBack: () -> Unit,
    onOpenOperationsNotice: ((OperationsNoticeTarget) -> Boolean)?,
) {
    val all = data.noticesFor(mode)
    val unread = all.count { it.unread }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var selectedNoticeId by rememberSaveable { mutableStateOf<String?>(null) }
    val detail = all.find { it.id == selectedNoticeId }
    val visible = if (unreadOnly) all.filter { it.unread } else all
    ConnectionTopBar(stringResource(R.string.connection_notifications), onBack) {
        if (unread > 0) ConnectionTextButton(R.string.connection_read_all, onClick = { model.readNotices(mode) })
    }
    ConnectionUnreadFilter(unreadOnly, unread) { unreadOnly = it }
    if (visible.isEmpty()) {
        ConnectionEmpty(if (unreadOnly) R.string.connection_empty_unread_notices else R.string.connection_empty_notices)
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            listOf(true, false).forEach { today ->
                val section = visible.filter { it.today == today }
                if (section.isNotEmpty()) {
                    item(key = "section-$today") {
                        NoticeSection(if (today) R.string.connection_today else R.string.connection_earlier)
                    }
                    items(section, key = { it.id }) { notice ->
                        NoticeRow(notice) onClick@{
                            val current = model.readNotice(notice.id, mode) ?: return@onClick
                            when (val target = current.target) {
                                is ConnectionRoute -> onNavigate(target)
                                is OperationsNoticeTarget -> {
                                    if (onOpenOperationsNotice?.invoke(target) != true) selectedNoticeId = current.id
                                }
                                null -> selectedNoticeId = current.id
                            }
                        }
                    }
                }
            }
        }
    }
    if (detail != null) {
        val cannotOpenOperation = detail.target is OperationsNoticeTarget
        val title = if (cannotOpenOperation) stringResource(R.string.connection_unavailable) else detail.title
        val description = if (cannotOpenOperation) {
            stringResource(R.string.connection_unavailable_description)
        } else detail.description
        AlertDialog(
            onDismissRequest = { selectedNoticeId = null },
            title = { Text(title) },
            text = { Text(description) },
            confirmButton = { ConnectionTextButton(R.string.connection_close, { selectedNoticeId = null }) },
        )
    }
}

@Composable
private fun NoticeSection(@StringRes title: Int) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = stringResource(title),
        modifier = Modifier.fillMaxWidth().background(colors.background).padding(horizontal = 16.dp, vertical = 11.dp),
        color = colors.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
    )
    HorizontalDivider(color = colors.outline)
}

@Composable
private fun NoticeRow(notice: ConnectionNotice, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container = when (notice.type) {
        NoticeType.Viewing, NoticeType.Request, NoticeType.Invoice -> colors.primaryContainer
        NoticeType.Review, NoticeType.Unavailable -> colors.surfaceVariant
        NoticeType.Maintenance -> colors.secondaryContainer
        NoticeType.LeaseHandover -> colors.tertiaryContainer
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = if (notice.unread) colors.primaryContainer.copy(alpha = 0.45f) else colors.surface,
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(container, RentoraShapes.control), contentAlignment = Alignment.Center) {
                NoticeIcon(notice.type)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(notice.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, lineHeight = 20.sp))
                Text(notice.description, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp), color = colors.onSurfaceVariant)
                Text(notice.timeLabel, style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp), color = colors.onSurfaceVariant)
            }
            if (notice.unread) {
                Box(Modifier.padding(top = 4.dp).size(8.dp).background(colors.primary, CircleShape))
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }
    }
    HorizontalDivider(color = colors.outline)
}

@Composable
private fun NoticeIcon(type: NoticeType) {
    val colors = MaterialTheme.colorScheme
    val size = Modifier.size(20.dp)
    when (type) {
        NoticeType.Viewing -> ConnectionIcon(R.drawable.connection_notice_viewing, size = 20.dp)
        NoticeType.Request -> ConnectionIcon(R.drawable.connection_notice_request, size = 20.dp)
        NoticeType.Review -> ConnectionIcon(R.drawable.connection_notice_review, size = 20.dp)
        NoticeType.Unavailable -> ConnectionIcon(R.drawable.connection_notice_hidden, size = 20.dp)
        NoticeType.Invoice -> RentoraIcon(RentoraSymbol.Document, null, size, colors.onPrimaryContainer)
        NoticeType.Maintenance -> RentoraIcon(RentoraSymbol.Tool, null, size, colors.onSecondaryContainer)
        NoticeType.LeaseHandover -> RentoraIcon(RentoraSymbol.Key, null, size, colors.onTertiaryContainer)
    }
}

private val ConnectionTab.title: Int get() = when (this) {
    ConnectionTab.Chats -> R.string.connection_tab_chats
    ConnectionTab.Viewings -> R.string.connection_tab_viewings
    ConnectionTab.Requests -> R.string.connection_tab_requests
}
