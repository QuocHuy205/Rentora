package vn.rentora.app.feature.connection

import androidx.annotation.DrawableRes
import androidx.annotation.MainThread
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
import vn.rentora.app.BuildConfig

enum class ConnectionMode { Renter, Host }

enum class ConnectionTab { Chats, Viewings, Requests }

sealed interface ConnectionNoticeTarget

sealed interface OperationsNoticeTarget : ConnectionNoticeTarget {
    data class Invoice(val invoiceId: String) : OperationsNoticeTarget
    data class Maintenance(val ticketId: String) : OperationsNoticeTarget
    data class LeaseHandover(val leaseId: String) : OperationsNoticeTarget
}

sealed interface ConnectionRoute : ConnectionNoticeTarget {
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
internal enum class InboxLoadState { Ready, Loading, Failed }
internal enum class ViewingStatus { Pending, Confirmed, Completed, Canceled, NoShow, Expired }
internal enum class RequestStatus { Submitted, Approved, Declined, Withdrawn, Expired, Converted }
internal enum class LeaseTerm { SixMonths, TwelveMonths, Flexible }
internal enum class NoticeType { Viewing, Request, Review, Unavailable, Invoice, Maintenance, LeaseHandover }
internal enum class ViewingAction { Confirm, Cancel, Complete, MarkNoShow }
internal enum class ViewingDecision { Applied, Conflict, Unavailable }

internal const val ViewingMinutes = 30L

data class RentalRequestHandoff(
    val requestId: String,
    val applicantId: String,
    val applicantName: String,
    val propertyId: String,
    val propertyName: String,
    val roomId: String,
    val roomLabel: String,
    val moveIn: LocalDate,
    val occupants: Int,
    val monthlyRent: Long,
)

internal data class ManagedRentalRoom(val propertyId: String, val roomId: String, val monthlyRent: Long)

internal data class ConnectionListing(
    val id: String,
    val title: String,
    val monthlyPrice: String,
    val area: String,
    val room: String,
    val property: String,
    @DrawableRes val image: Int? = null,
    @DrawableRes val detailImage: Int? = image,
    val managedRoom: ManagedRentalRoom? = null,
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
    val unreadByMode: Map<ConnectionMode, Int> = emptyMap(),
    @DrawableRes val avatar: Int? = null,
    val messages: List<ConnectionMessage> = emptyList(),
    val access: ConversationAccess = ConversationAccess.Open,
    val renterAccountId: String? = null,
) {
    fun nameFor(mode: ConnectionMode) = if (mode == ConnectionMode.Host) renterName else hostName

    fun nameOf(mode: ConnectionMode) = if (mode == ConnectionMode.Host) hostName else renterName

    fun unreadFor(mode: ConnectionMode) = unreadByMode[mode] ?: 0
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
    val applicantAccountId: String? = null,
    val managedRoom: ManagedRentalRoom? = null,
    val convertedAt: LocalDateTime? = null,
)

internal data class ConnectionNotice(
    val id: String,
    val type: NoticeType,
    val title: String,
    val description: String,
    val timeLabel: String,
    val target: ConnectionNoticeTarget?,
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
    val inboxLoadState: InboxLoadState = InboxLoadState.Ready,
    val revokedConversationRoles: Map<String, Set<ConnectionMode>> = emptyMap(),
) {
    fun conversation(id: String, mode: ConnectionMode) =
        conversations.find { it.id == id && mode in it.roles && it.access != ConversationAccess.Revoked }

    fun accessRevokedFor(id: String, mode: ConnectionMode) =
        mode in revokedConversationRoles[id].orEmpty() ||
            conversations.any { it.id == id && mode in it.roles && it.access == ConversationAccess.Revoked }

    fun conversationsFor(mode: ConnectionMode) = conversations.filter {
        mode in it.roles && it.access != ConversationAccess.Revoked && (it.preview.isNotBlank() || it.messages.isNotEmpty())
    }

    fun noticesFor(mode: ConnectionMode) = notices.filter { mode in it.roles }

    fun canOpen(route: ConnectionRoute, mode: ConnectionMode): Boolean = when (route) {
        is ConnectionRoute.Viewing -> viewings.any { it.id == route.id && conversation(it.conversationId, mode) != null }
        is ConnectionRoute.RentalRequest -> requests.any { it.id == route.id && conversation(it.conversationId, mode) != null }
        is ConnectionRoute.Chat -> conversation(route.id, mode) != null
        else -> true
    }

    fun rentalHandoff(requestId: String, mode: ConnectionMode): RentalRequestHandoff? {
        if (mode != ConnectionMode.Host) return null
        val request = requests.find { it.id == requestId && it.status == RequestStatus.Approved } ?: return null
        val conversation = conversation(request.conversationId, mode) ?: return null
        val accountId = request.applicantAccountId ?: return null
        val requestedRoom = request.managedRoom ?: return null
        val managedRoom = conversation.listing.managedRoom ?: return null
        if (conversation.renterAccountId != accountId || requestedRoom.propertyId != managedRoom.propertyId ||
            requestedRoom.roomId != managedRoom.roomId || request.moveIn.isBefore(today)
        ) return null
        return RentalRequestHandoff(
            requestId = request.id,
            applicantId = accountId,
            applicantName = request.applicant,
            propertyId = requestedRoom.propertyId,
            propertyName = conversation.listing.property,
            roomId = requestedRoom.roomId,
            roomLabel = conversation.listing.room,
            moveIn = request.moveIn,
            occupants = request.occupancy,
            monthlyRent = requestedRoom.monthlyRent,
        )
    }
}

class ConnectionViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(initialConnectionData())
    internal val state = mutableState.asStateFlow()
    private var generation = 0
    private var debugScenario: String? = null

    internal fun openChat(id: String, mode: ConnectionMode) = changeConversation(id, mode) { conversation ->
        conversation.copy(unreadByMode = conversation.unreadByMode - mode)
    }

    internal fun selectDebugScenario(scenario: String?) {
        if (!BuildConfig.DEBUG || scenario == debugScenario) return
        debugScenario = scenario
        reset()
    }

    internal fun retryInbox() {
        if (BuildConfig.DEBUG && debugScenario == "connection-error" && state.value.inboxLoadState == InboxLoadState.Failed) {
            loadDebugInbox(fail = false)
        }
    }

    internal fun canRevokeDebugConversation(id: String) = BuildConfig.DEBUG && debugScenario == "connection-revoke" && id == "minh"

    internal fun revokeDebugConversation(id: String, mode: ConnectionMode) {
        if (!canRevokeDebugConversation(id)) return
        mutableState.update { data ->
            val conversation = data.conversation(id, mode) ?: return@update data
            data.copy(
                conversations = data.conversations.filterNot { it.id == id },
                viewings = data.viewings.filterNot { it.conversationId == id },
                requests = data.requests.filterNot { it.conversationId == id },
                revokedConversationRoles = data.revokedConversationRoles + (id to conversation.roles),
            )
        }
    }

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
            id, conversationId, conversation.renterName, conversation.listing.room, moveIn, occupancy, term, note.trim(),
            data.referenceTime,
            applicantAccountId = conversation.renterAccountId,
            managedRoom = conversation.listing.managedRoom,
        )
        mutableState.update { it.copy(requests = listOf(request) + it.requests) }
        return id
    }

    @MainThread
    internal fun decideRequest(id: String, mode: ConnectionMode, expected: RequestStatus, target: RequestStatus): Boolean {
        val allowed = when (mode) {
            ConnectionMode.Host -> target in setOf(RequestStatus.Approved, RequestStatus.Declined)
            ConnectionMode.Renter -> target == RequestStatus.Withdrawn
        }
        if (!allowed) return false
        val data = state.value
        val request = data.requests.find { it.id == id } ?: return false
        val canDecide = request.status == RequestStatus.Submitted ||
            (request.status == RequestStatus.Approved && target == RequestStatus.Withdrawn)
        if (!canDecide || request.status != expected || data.conversation(request.conversationId, mode) == null) return false
        val updated = request.copy(status = target, decidedAt = data.referenceTime)
        mutableState.value = data.copy(requests = data.requests.map { if (it.id == id) updated else it })
        return true
    }

    @MainThread
    fun convertRentalRequest(
        requestId: String,
        mode: ConnectionMode,
        createLease: (RentalRequestHandoff) -> Boolean,
    ): Boolean {
        if (!BuildConfig.DEBUG) return false
        val handoff = state.value.rentalHandoff(requestId, mode) ?: return false
        if (!createLease(handoff)) return false
        mutableState.update { data ->
            data.copy(requests = data.requests.map { request ->
                if (request.id == requestId) {
                    request.copy(status = RequestStatus.Converted, convertedAt = data.referenceTime)
                } else request
            })
        }
        return true
    }

    @MainThread
    internal fun readNotice(id: String, mode: ConnectionMode): ConnectionNotice? {
        val data = state.value
        val notice = data.notices.find { it.id == id && mode in it.roles } ?: return null
        readNotices(mode, id)
        val target = notice.target
        return if (target is ConnectionRoute && !data.canOpen(target, mode)) notice.copy(target = null) else notice
    }

    internal fun readNotices(mode: ConnectionMode) = readNotices(mode, id = null)

    private fun readNotices(mode: ConnectionMode, id: String?) {
        mutableState.update { data ->
            data.copy(notices = data.notices.map { notice ->
                if (mode in notice.roles && (id == null || notice.id == id)) notice.copy(unread = false) else notice
            })
        }
    }

    internal fun reset() {
        generation += 1
        val fixture = initialConnectionData()
        mutableState.value = when (debugScenario) {
            "connection-empty", "connection-error" -> ConnectionData(today = fixture.today, referenceTime = fixture.referenceTime)
            else -> fixture
        }
        if (debugScenario == "connection-error") loadDebugInbox(fail = true)
    }

    private fun loadDebugInbox(fail: Boolean) {
        val startedGeneration = generation
        mutableState.update { it.copy(inboxLoadState = InboxLoadState.Loading) }
        viewModelScope.launch {
            delay(4_000)
            if (startedGeneration != generation) return@launch
            if (fail) mutableState.update { it.copy(inboxLoadState = InboxLoadState.Failed) }
            else mutableState.value = initialConnectionData()
        }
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
