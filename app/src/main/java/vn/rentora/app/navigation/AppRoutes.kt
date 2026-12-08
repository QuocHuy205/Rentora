package vn.rentora.app.navigation

import android.net.Uri
import androidx.navigation.NavBackStackEntry
import vn.rentora.app.feature.connection.ConnectionRoute
import vn.rentora.app.feature.connection.ConnectionTab
import vn.rentora.app.feature.management.ManagementDestination

internal const val TabsGraph = "tabs"
internal const val ExploreRoute = "explore"
internal const val AccountRoute = "account"
internal const val MessagesRoute = "messages"
internal const val RentingRoute = "renting"
internal const val DashboardRoute = "dashboard"
internal const val PropertiesRoute = "properties"
internal const val FiltersRoute = "filters"
internal const val FavoritesRoute = "favorites"
internal const val ListingPattern = "listing/{id}"
internal const val GalleryPattern = "gallery/{id}"
internal const val AuthPattern = "auth/{page}"
internal const val AccountPattern = "account/{page}"
internal const val ManagementPattern = "management/{page}?id={id}&detail={detail}"
internal const val ConnectionsPattern = "connections/{page}?id={id}&detail={detail}"
internal const val OperationsPattern = "operations/{page}"
internal const val DiagnosticsRoute = "dev/diagnostics"

internal fun listingRoute(id: String) = "listing/${Uri.encode(id)}"
internal fun galleryRoute(id: String) = "gallery/${Uri.encode(id)}"
internal fun authRoute(page: String) = "auth/${Uri.encode(page)}"
internal fun accountRoute(page: String) = "account/${Uri.encode(page)}"
internal fun operationsRoute(page: String) = "operations/${Uri.encode(page)}"

internal fun managementRoute(destination: ManagementDestination): String = when (destination) {
    ManagementDestination.Dashboard -> DashboardRoute
    ManagementDestination.Houses -> PropertiesRoute
    is ManagementDestination.HouseDetail -> segment("management", "house", destination.houseId)
    is ManagementDestination.HouseEditor -> segment("management", "house-edit", destination.houseId)
    is ManagementDestination.RoomDetail -> segment("management", "room", destination.roomId)
    is ManagementDestination.RoomEditor -> segment("management", "room-edit", destination.houseId, destination.roomId)
    ManagementDestination.Listings -> segment("management", "listings")
    is ManagementDestination.ListingEditor -> segment("management", "listing-edit", destination.listingId, destination.roomId)
    is ManagementDestination.ListingPreview -> segment("management", "listing-preview", destination.listingId)
    ManagementDestination.Reports -> segment("management", "reports")
    is ManagementDestination.ReportEditor -> segment("management", "report-new", destination.listingId)
    is ManagementDestination.ReportDetail -> segment("management", "report", destination.reportId)
    ManagementDestination.Verification -> segment("management", "verification")
    ManagementDestination.Notifications -> connectionRoute(ConnectionRoute.Notifications)
    is ManagementDestination.Viewing -> if (destination.reschedule) {
        connectionRoute(ConnectionRoute.ProposeViewing(viewingId = destination.viewingId))
    } else connectionRoute(ConnectionRoute.Viewing(destination.viewingId))
    is ManagementDestination.RentalRequest -> connectionRoute(ConnectionRoute.RentalRequest(destination.requestId))
    ManagementDestination.Leases -> operationsRoute("Leases")
    ManagementDestination.Billing -> operationsRoute("Utilities")
    ManagementDestination.Maintenance -> operationsRoute("Maintenance")
}

internal fun NavBackStackEntry.managementDestination(listingTitle: (String) -> String?): ManagementDestination? {
    val id = argument("id").takeUnless(String::isBlank)
    val detail = argument("detail").takeUnless(String::isBlank)
    return when (argument("page")) {
        "house" -> id?.let { ManagementDestination.HouseDetail(it) }
        "house-edit" -> ManagementDestination.HouseEditor(id)
        "room" -> id?.let { ManagementDestination.RoomDetail(it) }
        "room-edit" -> id?.let { ManagementDestination.RoomEditor(it, detail) }
        "listings" -> ManagementDestination.Listings
        "listing-edit" -> ManagementDestination.ListingEditor(id, detail)
        "listing-preview" -> id?.let { ManagementDestination.ListingPreview(it) }
        "reports" -> ManagementDestination.Reports
        "report-new" -> id?.let { listingId ->
            listingTitle(listingId)?.let { title -> ManagementDestination.ReportEditor(listingId, title) }
        }
        "report" -> id?.let { ManagementDestination.ReportDetail(it) }
        "verification" -> ManagementDestination.Verification
        else -> null
    }
}

internal fun connectionRoute(route: ConnectionRoute): String = when (route) {
    is ConnectionRoute.Inbox -> if (route.tab == ConnectionTab.Chats) MessagesRoute
    else segment("connections", "inbox", route.tab.name)
    is ConnectionRoute.Chat -> segment("connections", "chat", route.id)
    is ConnectionRoute.ProposeViewing -> segment("connections", "propose", route.conversationId, route.viewingId)
    is ConnectionRoute.Viewing -> segment("connections", "viewing", route.id)
    is ConnectionRoute.CreateRentalRequest -> segment("connections", "request-new", route.conversationId)
    is ConnectionRoute.RentalRequest -> segment("connections", "request", route.id)
    ConnectionRoute.Notifications -> segment("connections", "notifications")
}

internal fun NavBackStackEntry.connectionDestination(): ConnectionRoute? {
    val id = argument("id").takeUnless(String::isBlank)
    val detail = argument("detail").takeUnless(String::isBlank)
    return when (argument("page")) {
        "inbox" -> ConnectionTab.entries.firstOrNull { it.name == id }?.let { ConnectionRoute.Inbox(it) }
        "chat" -> id?.let { ConnectionRoute.Chat(it) }
        "propose" -> id?.let { ConnectionRoute.ProposeViewing(it, detail) }
        "viewing" -> id?.let { ConnectionRoute.Viewing(it) }
        "request-new" -> id?.let { ConnectionRoute.CreateRentalRequest(it) }
        "request" -> id?.let { ConnectionRoute.RentalRequest(it) }
        "notifications" -> ConnectionRoute.Notifications
        else -> null
    }
}

internal fun NavBackStackEntry.argument(name: String): String = arguments?.getString(name).orEmpty()

private fun segment(graph: String, page: String, id: String? = null, detail: String? = null): String =
    "$graph/$page?id=${Uri.encode(id.orEmpty())}&detail=${Uri.encode(detail.orEmpty())}"
