package vn.rentora.app.feature.connection

import androidx.annotation.DrawableRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ConnectionMode { Renter, Host }

enum class ConnectionTab { Chats, Viewings, Requests }

sealed interface ConnectionRoute {
    data class Inbox(val tab: ConnectionTab = ConnectionTab.Chats) : ConnectionRoute
    data class Chat(val id: String = "minh") : ConnectionRoute
    data class ProposeViewing(val conversationId: String = "minh", val viewingId: String? = null) : ConnectionRoute
    data class Viewing(val id: String = "LX-2048") : ConnectionRoute
    data class CreateRentalRequest(val conversationId: String = "minh") : ConnectionRoute
    data class RentalRequest(val id: String = "RQ-2048") : ConnectionRoute
    data object Notifications : ConnectionRoute
}

internal enum class Delivery { Sending, Sent, Seen, Failed }
internal enum class ConversationAccess { Open, Closed, Revoked }
internal enum class ViewingStatus { Pending, Confirmed, Completed, Canceled, NoShow, Expired }
internal enum class RequestStatus { Submitted, Approved, Declined, Withdrawn, Expired }
internal enum class LeaseTerm { SixMonths, TwelveMonths, Flexible }
internal enum class NoticeType { Viewing, Request, Review, Unavailable }
internal enum class ViewingAction { Confirm, Cancel, Complete, MarkNoShow }
internal enum class ViewingDecision { Applied, Conflict, Unavailable }

internal const val ViewingMinutes = 30L

internal data class ConnectionListing(
    val id: String,
    val title: String,
    val monthlyPrice: String,
    val area: String,
    val room: String,
    val property: String,
    @DrawableRes val image: Int? = null,
    @DrawableRes val detailImage: Int? = image,
)

internal data class Conversation(
    val id: String,
    val listing: ConnectionListing,
    val hostName: String,
    val renterName: String,
    val preview: String,
    val timeLabel: String,
    val subtitle: String,
    val roles: Set<ConnectionMode>,
    val unread: Int = 0,
    @DrawableRes val avatar: Int? = null,
    val messages: List<ConnectionMessage> = emptyList(),
    val access: ConversationAccess = ConversationAccess.Open,
) {
    fun nameFor(mode: ConnectionMode) = if (mode == ConnectionMode.Host) renterName else hostName

    fun nameOf(mode: ConnectionMode) = if (mode == ConnectionMode.Host) hostName else renterName
}

internal data class ConnectionMessage(
    val id: String,
    val sender: ConnectionMode,
    val text: String,
    val time: LocalTime,
    val delivery: Delivery = Delivery.Sent,
)

internal data class ViewingAppointment(
    val id: String,
    val conversationId: String,
    val proposedBy: ConnectionMode,
    val proposal: LocalDateTime,
    val note: String,
    val createdAt: LocalDateTime,
    val status: ViewingStatus = ViewingStatus.Pending,
    val confirmedAt: LocalDateTime? = null,
    val acceptedAt: LocalDateTime? = null,
    val resolvedAt: LocalDateTime? = null,
)

internal data class RentalRequest(
    val id: String,
    val conversationId: String,
    val applicant: String,
    val room: String?,
    val moveIn: LocalDate,
    val occupancy: Int,
    val term: LeaseTerm,
    val note: String,
    val createdAt: LocalDateTime,
    val status: RequestStatus = RequestStatus.Submitted,
    val decidedAt: LocalDateTime? = null,
)

internal data class ConnectionNotice(
    val id: String,
    val type: NoticeType,
    val title: String,
    val description: String,
    val timeLabel: String,
    val target: ConnectionRoute?,
    val roles: Set<ConnectionMode>,
    val unread: Boolean = true,
    val today: Boolean = true,
)

internal data class ConnectionData(
    val today: LocalDate,
    val conversations: List<Conversation> = emptyList(),
    val viewings: List<ViewingAppointment> = emptyList(),
    val requests: List<RentalRequest> = emptyList(),
    val notices: List<ConnectionNotice> = emptyList(),
    val referenceTime: LocalDateTime = today.atTime(11, 0),
) {
    fun conversation(id: String, mode: ConnectionMode) =
        conversations.find { it.id == id && mode in it.roles && it.access != ConversationAccess.Revoked }

    fun accessRevokedFor(id: String, mode: ConnectionMode) =
        conversations.any { it.id == id && mode in it.roles && it.access == ConversationAccess.Revoked }

    fun canOpen(route: ConnectionRoute, mode: ConnectionMode): Boolean = when (route) {
        is ConnectionRoute.Viewing -> viewings.any { it.id == route.id && conversation(it.conversationId, mode) != null }
        is ConnectionRoute.RentalRequest -> requests.any { it.id == route.id && conversation(it.conversationId, mode) != null }
        is ConnectionRoute.Chat -> conversation(route.id, mode) != null
        else -> true
    }
}

class ConnectionViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(initialConnectionData())
    internal val state = mutableState.asStateFlow()
    private var generation = 0

    internal fun openChat(id: String, mode: ConnectionMode) = changeConversation(id, mode) { it.copy(unread = 0) }

    internal fun send(id: String, mode: ConnectionMode, text: String): Boolean {
        val message = text.trim().take(1_000)
        if (message.isEmpty() || state.value.conversation(id, mode)?.access != ConversationAccess.Open) return false
        val messageId = UUID.randomUUID().toString()
        changeConversation(id, mode) { conversation ->
            val time = LocalTime.now()
            conversation.copy(
                preview = message,
                timeLabel = time.displayTime(),
                messages = conversation.messages + ConnectionMessage(messageId, mode, message, time, Delivery.Sending),
            )
        }
        finishDelivery(id, messageId, mode)
        return true
    }

    internal fun retry(conversationId: String, messageId: String, mode: ConnectionMode) {
        val conversation = state.value.conversation(conversationId, mode) ?: return
        if (conversation.access != ConversationAccess.Open || conversation.messages.none {
                it.id == messageId && it.sender == mode && it.delivery == Delivery.Failed
            }
        ) return
        changeConversation(conversationId, mode) { conversation ->
            conversation.copy(
                messages = conversation.messages.map { message ->
                    if (message.id == messageId && message.sender == mode && message.delivery == Delivery.Failed) {
                        message.copy(delivery = Delivery.Sending)
                    } else {
                        message
                    }
                },
            )
        }
        finishDelivery(conversationId, messageId, mode)
    }

    private fun finishDelivery(conversationId: String, messageId: String, mode: ConnectionMode) {
        val startedGeneration = generation
        viewModelScope.launch {
            delay(450)
            if (startedGeneration != generation) return@launch
            changeConversation(conversationId, mode) { conversation ->
                conversation.copy(messages = conversation.messages.map { message ->
                    if (message.id != messageId || message.sender != mode || message.delivery != Delivery.Sending) message
                    else message.copy(delivery = if (conversation.access == ConversationAccess.Open) Delivery.Sent else Delivery.Failed)
                })
            }
        }
    }

    internal fun propose(
        conversationId: String,
        viewingId: String?,
        mode: ConnectionMode,
        time: LocalDateTime,
        note: String,
    ): String? {
        val data = state.value
        val previous = data.viewings.find { it.id == viewingId && it.conversationId == conversationId }
        val conversation = data.conversation(conversationId, mode) ?: return null
        if ((viewingId == null && conversation.access != ConversationAccess.Open) ||
            (viewingId != null && previous?.canReschedule(data.referenceTime) != true) ||
            time.isBefore(data.referenceTime) || time.toLocalTime() == LocalTime.of(16, 0)
        ) return null
        val id = previous?.id ?: "LX-${UUID.randomUUID().toString().take(6).uppercase()}"
        val appointment = ViewingAppointment(
            id, conversationId, mode, time, note.trim(), data.referenceTime,
            confirmedAt = previous?.confirmedAt,
            acceptedAt = previous?.acceptedAt,
        )
        mutableState.update { it.copy(viewings = listOf(appointment) + it.viewings.filterNot { item -> item.id == id }) }
        return id
    }

    internal fun updateViewing(
        id: String,
        mode: ConnectionMode,
        action: ViewingAction,
        expectedProposal: LocalDateTime? = null,
    ): ViewingDecision {
        val data = state.value
        val appointment = data.viewings.find { it.id == id } ?: return ViewingDecision.Unavailable
        if (data.conversation(appointment.conversationId, mode) == null ||
            (expectedProposal != null && expectedProposal != appointment.proposal)
        ) return ViewingDecision.Unavailable
        val next = when (action) {
            ViewingAction.Confirm -> {
                if (!appointment.canConfirm(mode, data.referenceTime)) return ViewingDecision.Unavailable
                if (data.hasViewingConflict(appointment)) return ViewingDecision.Conflict
                appointment.copy(
                    status = ViewingStatus.Confirmed,
                    confirmedAt = appointment.proposal,
                    acceptedAt = data.referenceTime,
                )
            }
            ViewingAction.Cancel -> {
                if (!appointment.canReschedule(data.referenceTime)) return ViewingDecision.Unavailable
                appointment.copy(status = ViewingStatus.Canceled, resolvedAt = data.referenceTime)
            }
            ViewingAction.Complete, ViewingAction.MarkNoShow -> {
                if (!appointment.canResolve(mode, data.referenceTime)) return ViewingDecision.Unavailable
                val status = if (action == ViewingAction.Complete) ViewingStatus.Completed else ViewingStatus.NoShow
                appointment.copy(status = status, resolvedAt = data.referenceTime)
            }
        }
        mutableState.update { it.copy(viewings = it.viewings.map { viewing -> if (viewing.id == id) next else viewing }) }
        return ViewingDecision.Applied
    }

    internal fun createRequest(
        conversationId: String,
        mode: ConnectionMode,
        moveIn: LocalDate,
        occupancy: Int,
        term: LeaseTerm,
        note: String,
    ): String? {
        val data = state.value
        val conversation = data.conversation(conversationId, mode) ?: return null
        if (mode != ConnectionMode.Renter || conversation.access != ConversationAccess.Open ||
            moveIn.isBefore(data.today) || occupancy !in 1..6 || data.requests.any {
                it.conversationId == conversationId && it.status in setOf(RequestStatus.Submitted, RequestStatus.Approved)
            }
        ) return null
        val id = "RQ-${UUID.randomUUID().toString().take(6).uppercase()}"
        val request = RentalRequest(
            id, conversationId, conversation.renterName, null, moveIn, occupancy, term, note.trim(),
            data.referenceTime,
        )
        mutableState.update { it.copy(requests = listOf(request) + it.requests) }
        return id
    }

    internal fun decideRequest(id: String, mode: ConnectionMode, target: RequestStatus) {
        val allowed = when (mode) {
            ConnectionMode.Host -> target in setOf(RequestStatus.Approved, RequestStatus.Declined)
            ConnectionMode.Renter -> target == RequestStatus.Withdrawn
        }
        if (!allowed) return
        mutableState.update { data ->
            data.copy(requests = data.requests.map { request ->
                if (request.id == id && (request.status == RequestStatus.Submitted ||
                        (request.status == RequestStatus.Approved && target == RequestStatus.Withdrawn)) &&
                    data.conversation(request.conversationId, mode) != null
                ) request.copy(status = target, decidedAt = data.referenceTime) else request
            })
        }
    }

    internal fun readNotices(mode: ConnectionMode, id: String? = null) {
        mutableState.update { data ->
            data.copy(notices = data.notices.map { notice ->
                if (mode in notice.roles && (id == null || notice.id == id)) notice.copy(unread = false) else notice
            })
        }
    }

    internal fun reset() {
        generation += 1
        mutableState.value = initialConnectionData()
    }

    private fun changeConversation(id: String, mode: ConnectionMode, change: (Conversation) -> Conversation) {
        mutableState.update { data ->
            data.copy(conversations = data.conversations.map { conversation ->
                if (conversation.id == id && mode in conversation.roles && conversation.access != ConversationAccess.Revoked) {
                    change(conversation)
                } else conversation
            })
        }
    }
}

internal fun ViewingAppointment.canReschedule(now: LocalDateTime): Boolean =
    status in setOf(ViewingStatus.Pending, ViewingStatus.Confirmed) && !proposal.isBefore(now)

internal fun ViewingAppointment.canConfirm(mode: ConnectionMode, now: LocalDateTime): Boolean =
    proposedBy != mode && status == ViewingStatus.Pending && canReschedule(now)

internal fun ViewingAppointment.canResolve(mode: ConnectionMode, now: LocalDateTime): Boolean =
    mode == ConnectionMode.Host && status == ViewingStatus.Confirmed && !proposal.plusMinutes(ViewingMinutes).isAfter(now)

internal fun ConnectionData.hasViewingConflict(candidate: ViewingAppointment): Boolean {
    val room = conversations.find { it.id == candidate.conversationId }?.listing ?: return false
    return viewings.any { other ->
        if (other.id == candidate.id || other.status !in setOf(ViewingStatus.Confirmed, ViewingStatus.Pending)) return@any false
        val reservedAt = other.confirmedAt ?: return@any false
        val reservedRoom = conversations.find { it.id == other.conversationId }?.listing ?: return@any false
        reservedRoom.property == room.property && reservedRoom.room == room.room &&
            reservedAt < candidate.proposal.plusMinutes(ViewingMinutes) && candidate.proposal < reservedAt.plusMinutes(ViewingMinutes)
    }
}
