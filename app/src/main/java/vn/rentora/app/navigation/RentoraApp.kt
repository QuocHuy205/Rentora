package vn.rentora.app.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import vn.rentora.app.feature.marketplace.presentation.LocalCatalog
import vn.rentora.app.feature.marketplace.presentation.LocalPhotoReader
import vn.rentora.app.feature.marketplace.domain.Catalog
import vn.rentora.app.feature.marketplace.domain.MarketError
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import vn.rentora.app.BuildConfig
import vn.rentora.app.R
import vn.rentora.app.feature.account.AccountScreen
import vn.rentora.app.feature.account.AccountThemePreference
import vn.rentora.app.feature.account.AccountUiState
import vn.rentora.app.feature.account.AccountViewModel
import vn.rentora.app.feature.account.RentoraAccountScreen
import vn.rentora.app.feature.auth.AuthPage
import vn.rentora.app.feature.auth.AuthScreen
import vn.rentora.app.feature.auth.AccountSession
import vn.rentora.app.feature.connection.ConnectionMode
import vn.rentora.app.feature.connection.ConnectionRoute
import vn.rentora.app.feature.connection.ConnectionScreen
import vn.rentora.app.feature.connection.ConnectionTab
import vn.rentora.app.feature.connection.ConnectionViewModel
import vn.rentora.app.feature.connection.OperationsNoticeTarget
import vn.rentora.app.feature.connection.RentalRequestHandoff
import vn.rentora.app.feature.management.ManagementDestination
import vn.rentora.app.feature.management.ManagementRoute
import vn.rentora.app.feature.management.ManagementViewModel
import vn.rentora.app.feature.management.operationsHostScope
import vn.rentora.app.feature.management.managementRepository
import vn.rentora.app.feature.management.unpublishedManagedListingIds
import vn.rentora.app.feature.marketplace.domain.ListingFeed
import vn.rentora.app.feature.marketplace.presentation.DiscoverScreen
import vn.rentora.app.feature.marketplace.presentation.FavoritesScreen
import vn.rentora.app.feature.marketplace.presentation.ListingDetailsScreen
import vn.rentora.app.feature.marketplace.presentation.districtLabel
import vn.rentora.app.feature.marketplace.presentation.formatNumber
import vn.rentora.app.feature.marketplace.presentation.ListingFiltersScreen
import vn.rentora.app.feature.marketplace.presentation.ListingGalleryScreen
import vn.rentora.app.feature.marketplace.presentation.MarketMessage
import vn.rentora.app.feature.marketplace.presentation.MarketplaceViewModel
import vn.rentora.app.feature.marketplace.presentation.withoutPublicListings
import vn.rentora.app.feature.operations.ApprovedLeaseRequest
import vn.rentora.app.feature.operations.LeaseStatus
import vn.rentora.app.feature.operations.OperationsAction
import vn.rentora.app.feature.operations.OperationsPage
import vn.rentora.app.feature.operations.OperationsScreen
import vn.rentora.app.feature.operations.OperationsViewModel
import vn.rentora.app.feature.operations.visibleTo
import vn.rentora.app.feature.operations.managedRoomRef
import vn.rentora.app.foundation.FoundationNavHost
import vn.rentora.core.designsystem.RentoraBottomNavigation
import vn.rentora.core.designsystem.RentoraMotion
import vn.rentora.core.designsystem.RentoraNavigationItem
import vn.rentora.core.designsystem.RentoraNavigationRail
import vn.rentora.core.designsystem.RentoraSymbol
import vn.rentora.core.designsystem.RentoraTheme
import vn.rentora.core.network.EmailLanding
import vn.rentora.core.network.GoogleStatus

@Composable
internal fun RentoraApp(uiScenario: String? = null, onDarkTheme: (Boolean) -> Unit) {
    val appModel: RentoraAppViewModel = viewModel()
    val mock = BuildConfig.DEBUG && (uiScenario != null || BuildConfig.RENTORA_ENVIRONMENT == "disabled")
    val app by (if (mock) appModel.mockUiState else appModel.uiState).collectAsStateWithLifecycle()
    if (!mock) LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appModel.retrySession() }
    LaunchedEffect(mock) { if (!mock) appModel.restoreEmailRecovery() }
    val dark = when (app.theme) {
        ThemePreference.System -> isSystemInDarkTheme()
        ThemePreference.Light -> false
        ThemePreference.Dark -> true
    }
    SideEffect { onDarkTheme(dark) }
    RentoraTheme(darkTheme = dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            if (mock) {
                RentoraNavHost(app, appModel, uiScenario, mock = true)
            } else {
                // Start real navigation from a public destination after process recreation.
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    key(app.sessionBoundary) { RentoraNavHost(app, appModel, uiScenario, mock = false) }
                }
            }
        }
    }
}

internal enum class ProtectedAction { Favorites, Favorite, Notifications, Report, Reports, Chat, Viewing, Request }

internal fun ProtectedAction.canResumeAfterSignIn(mock: Boolean) = mock || this != ProtectedAction.Favorite

// A return value comes only from the encrypted transaction, never from a callback parameter.
internal fun safeGoogleDestination(action: ProtectedAction?, listingId: String?): String? = when (action) {
    ProtectedAction.Favorites, ProtectedAction.Notifications, ProtectedAction.Reports -> action.name
    ProtectedAction.Chat, ProtectedAction.Viewing, ProtectedAction.Request, ProtectedAction.Report ->
        listingId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,96}")) }?.let { "${action.name}/$it" }
    ProtectedAction.Favorite, null -> null
}

internal fun googleDestination(value: String?): Pair<ProtectedAction, String?>? {
    if (value == null) return null
    val action = ProtectedAction.entries.firstOrNull { it.name == value.substringBefore('/') } ?: return null
    val id = value.substringAfter('/', "").ifBlank { null }
    return if (safeGoogleDestination(action, id) == value) action to id else null
}

@Composable
private fun RentoraNavHost(app: AppUiState, appModel: RentoraAppViewModel, uiScenario: String?, mock: Boolean) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val ownedModels = remember {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }
    DisposableEffect(ownedModels) { onDispose { ownedModels.viewModelStore.clear() } }
    val market: MarketplaceViewModel = if (mock) viewModel() else viewModel(ownedModels) {
        appModel.createMarketplaceViewModel()
    }
    val marketFeed by market.uiState.collectAsStateWithLifecycle()
    val businessOwner = if (mock) checkNotNull(LocalViewModelStoreOwner.current) else ownedModels
    val operations: OperationsViewModel = viewModel(businessOwner) { OperationsViewModel(uiScenario) }
    val management: ManagementViewModel = viewModel(businessOwner) {
        ManagementViewModel(
            if (!mock) appModel.managementData() else managementRepository(enableConnections = true, enableOperations = true, leaseState = operations.uiState, scenario = uiScenario),
            onPublicChange = { if (!mock) market.refresh() },
        )
    }
    val currentUnpublishedListingIds = if (mock) {
        val currentManagement by management.state.collectAsStateWithLifecycle()
        unpublishedManagedListingIds(currentManagement)
    } else emptySet()
    val unpublishedListingIds by rememberUpdatedState(currentUnpublishedListingIds)
    val marketState by rememberUpdatedState(marketFeed.withoutPublicListings(currentUnpublishedListingIds))
    val account: AccountViewModel = if (mock) viewModel() else viewModel(ownedModels) { appModel.createAccountModel() }
    LaunchedEffect(app.session, mock) {
        if (!mock && app.session == AccountSession.Restricted(true)) nav.switchTab(AccountRoute)
    }
    val connections: ConnectionViewModel = viewModel(businessOwner) { ConnectionViewModel() }
    LaunchedEffect(uiScenario) { connections.selectDebugScenario(uiScenario) }
    val mode = if (app.hostMode) ConnectionMode.Host else ConnectionMode.Renter
    var pendingAction by rememberSaveable { mutableStateOf<ProtectedAction?>(null) }
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    var authCompleted by rememberSaveable { mutableStateOf(false) }
    var connectionTab by rememberSaveable { mutableStateOf(ConnectionTab.Chats) }

    fun openListing(id: String) {
        if (marketState.listing(id) != null) nav.open(listingRoute(id))
    }

    fun connect(route: ConnectionRoute) {
        if (route is ConnectionRoute.Inbox) {
            connectionTab = route.tab
            if (nav.currentDestination?.route != MessagesRoute) nav.switchTab(MessagesRoute)
        } else nav.open(connectionRoute(route))
    }

    fun createRentalDraft(snapshot: RentalRequestHandoff): Boolean {
        if (!BuildConfig.DEBUG || !app.signedIn || !app.hostMode) return false
        val created = connections.convertRentalRequest(snapshot.requestId, mode) { current ->
            current == snapshot && management.canCreateLeaseFor(current.propertyId, current.roomId, current.monthlyRent, current.occupants) &&
                operations.openDraftFromRequest(
                    ApprovedLeaseRequest(
                        requestId = current.requestId,
                        applicantId = current.applicantId,
                        applicantName = current.applicantName,
                        propertyId = current.propertyId,
                        propertyName = current.propertyName,
                        roomId = current.roomId,
                        roomLabel = current.roomLabel,
                        moveIn = current.moveIn,
                        monthlyRent = current.monthlyRent,
                        occupants = current.occupants,
                    ),
                    hostMode = app.hostMode,
                )
        }
        if (created) nav.open(operationsRoute(OperationsPage.LeaseDetail.name))
        return created
    }

    fun openOperationsNotice(target: OperationsNoticeTarget): Boolean {
        if (!BuildConfig.DEBUG || !app.signedIn) return false
        val scope = operations.uiState.value.visibleTo(app.hostMode)
        val (page, action, leaseId) = when (target) {
            is OperationsNoticeTarget.Invoice -> {
                val invoice = scope.invoices.firstOrNull { it.id == target.invoiceId } ?: return false
                Triple(OperationsPage.InvoiceDetail, OperationsAction.SelectInvoice(invoice.id), invoice.leaseId)
            }
            is OperationsNoticeTarget.Maintenance -> {
                val ticket = scope.tickets.firstOrNull { it.id == target.ticketId } ?: return false
                Triple(OperationsPage.MaintenanceDetail, OperationsAction.SelectTicket(ticket.id), ticket.leaseId)
            }
            is OperationsNoticeTarget.LeaseHandover -> {
                if (scope.leases.none { it.id == target.leaseId && it.status == LeaseStatus.AwaitingHandover }) return false
                Triple(OperationsPage.Handover, OperationsAction.SelectLease(target.leaseId), target.leaseId)
            }
        }
        if (app.hostMode) {
            val lease = scope.leases.firstOrNull { it.id == leaseId } ?: return false
            val houseId = lease.managedRoomRef?.propertyId ?: return false
            if (!management.allowsPropertyOperations(houseId, finance = target is OperationsNoticeTarget.Invoice)) return false
        }
        operations.submit(action, app.hostMode, hostScope = if (app.hostMode) management.operationsHostScope() else null)
        nav.open(operationsRoute(page.name))
        return true
    }

    fun perform(action: ProtectedAction, id: String?, resumeAfterSignIn: Boolean = false) {
        val listing = id?.let { key -> marketState.listing(key) }
        when (action) {
            ProtectedAction.Favorites -> nav.open(FavoritesRoute)
            ProtectedAction.Favorite -> listing?.let { market.setSaved(it.id, resumeAfterSignIn || it.id !in marketState.savedIds) }
            ProtectedAction.Notifications -> connect(ConnectionRoute.Notifications)
            ProtectedAction.Report -> listing?.let { nav.open(managementRoute(ManagementDestination.ReportEditor(it.id))) }
            ProtectedAction.Reports -> nav.open(managementRoute(ManagementDestination.Reports))
            ProtectedAction.Chat -> listing?.let { connect(ConnectionRoute.Chat(demoConversation(it.id))) }
            ProtectedAction.Viewing -> listing?.let { connect(ConnectionRoute.ProposeViewing(demoConversation(it.id))) }
            ProtectedAction.Request -> listing?.let { connect(ConnectionRoute.CreateRentalRequest(demoConversation(it.id))) }
        }
    }

    fun requireAccount(action: ProtectedAction, id: String? = null) {
        if (app.signedIn) perform(action, id) else {
            pendingAction = action
            pendingId = id
            nav.open(authRoute(AuthPage.SignIn.name))
        }
    }

    fun cancelAuth() {
        if (!mock && entry?.arguments?.getString("page") == AuthPage.NewPassword.name) appModel.cancelEmailRecovery()
        pendingAction = null
        pendingId = null
        authCompleted = false
        nav.popBackStack()
    }

    fun endSession(expired: Boolean = false) {
        pendingAction = null
        pendingId = null
        authCompleted = false
        if (!mock) {
            appModel.signOut(mock = false)
            return
        }
        connectionTab = ConnectionTab.Chats
        account.clearMockSession()
        connections.reset()
        management.reset()
        market.clearPrivateState()
        operations.resetMockState()
        appModel.signOut(mock = true)
        rootTabRoutes.filter { it != ExploreRoute }.forEach { nav.clearBackStack(it) }
        nav.navigate(AccountRoute) { popUpTo(ExploreRoute); launchSingleTop = true }
        if (expired) nav.open(authRoute(AuthPage.SessionExpired.name))
    }

    val googleStatus by appModel.interactiveAuth.google.collectAsStateWithLifecycle()
    val googleReturn by appModel.interactiveAuth.googleReturn.collectAsStateWithLifecycle()
    LaunchedEffect(app.session, app.signedIn, authCompleted, entry?.destination?.route, googleStatus, googleReturn) {
        val route = entry?.destination?.route ?: return@LaunchedEffect
        if (!mock && googleStatus != GoogleStatus.Idle && app.session == AccountSession.Guest && route != AuthPattern) {
            nav.open(authRoute(AuthPage.SignIn.name))
            return@LaunchedEffect
        }
        val result = googleReturn
        if (!mock && result != null) {
            val active = app.session as? AccountSession.Active
            if (active == null) {
                if (app.session == AccountSession.Ended || app.session == AccountSession.SigningOut) {
                    appModel.interactiveAuth.consumeReturn(result)
                    return@LaunchedEffect
                }
                if (app.session != AccountSession.Guest && route != AuthPattern) nav.open(authRoute(AuthPage.SignIn.name))
                return@LaunchedEffect
            }
            if (appModel.interactiveAuth.consumeReturn(result)) {
                pendingAction = null
                pendingId = null
                if (route == AuthPattern) nav.popBackStack()
                if (result.userId == active.authUserId) googleDestination(result.destination)?.let { (action, id) ->
                    perform(action, id, resumeAfterSignIn = true)
                }
            }
            return@LaunchedEffect
        }
        if (app.signedIn && (authCompleted || !mock) && entry?.destination?.route == AuthPattern) {
            val action = pendingAction
            val id = pendingId
            pendingAction = null
            pendingId = null
            authCompleted = false
            nav.popBackStack()
            if (action?.canResumeAfterSignIn(mock) == true) perform(action, id, resumeAfterSignIn = true)
        }
    }

    val emailLanding by appModel.interactiveAuth.landing.collectAsStateWithLifecycle()
    LaunchedEffect(mock, emailLanding, entry?.destination?.route, app.session) {
        val landing = emailLanding ?: return@LaunchedEffect
        if (mock || entry == null || app.session == AccountSession.Initializing) return@LaunchedEffect
        if (!app.signedIn) {
            val page = when (landing) {
                EmailLanding.NewPassword -> AuthPage.NewPassword
                EmailLanding.Verified -> AuthPage.EmailVerified
                EmailLanding.LinkExpired -> AuthPage.LinkExpired
            }
            if (page == AuthPage.NewPassword) {
                pendingAction = null
                pendingId = null
            }
            val alreadyShowing = entry?.destination?.route == AuthPattern && entry?.arguments?.getString("page") == page.name
            if (!alreadyShowing) {
                if (entry?.destination?.route == AuthPattern) nav.popBackStack()
                nav.navigate(authRoute(page.name)) { launchSingleTop = true }
            }
        }
        appModel.interactiveAuth.acknowledgeLanding(landing)
    }

    val currentRoute = entry?.destination?.route
    val savedFeed = marketState.feed as? ListingFeed.Available
    val emptyRenterFavorites = currentRoute == FavoritesRoute && app.signedIn && !app.hostMode &&
        savedFeed != null && savedFeed.status == ListingFeed.Status.Current && savedFeed.savedIds.isEmpty()
    val tabRoute = if (emptyRenterFavorites) AccountRoute else currentRoute
    val tabs = if (tabRoute in rootTabRoutes) tabsFor(app).map { tab ->
        RentoraNavigationItem(stringResource(tab.label), tab.icon, tabRoute == tab.route) {
            if (emptyRenterFavorites) nav.popBackStack()
            nav.switchTab(tab.route)
        }
    } else emptyList()

    val snackbar = remember { SnackbarHostState() }
    val failure = marketState.requests.error
    if (failure != null) {
        val message = stringResource(when (failure) {
            MarketError.Network -> R.string.market_load_error_help
            MarketError.Conflict -> R.string.management_error_conflict
            MarketError.Invalid -> R.string.management_error_invalid
            MarketError.Quota -> R.string.market_quota
            MarketError.Permission -> R.string.management_access_denied
            MarketError.Unavailable -> R.string.market_load_error
        })
        LaunchedEffect(failure) {
            snackbar.showSnackbar(message)
            market.dismissError()
        }
    }
    val catalog = if (mock) null else marketState.catalog ?: Catalog(emptyMap(), emptyMap())
    val reader: (suspend (String) -> ByteArray?)? = remember(market) { if (mock) null else market::image }
    if (!mock) {
        LaunchedEffect(app.signedIn) { if (app.signedIn) market.favorites() else market.clearPrivateState() }
        LaunchedEffect(app.signedIn) { if (!app.signedIn) management.reset() }
    }
    CompositionLocalProvider(LocalCatalog provides catalog, LocalPhotoReader provides reader) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail = maxWidth >= 600.dp
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.surface,
            bottomBar = { if (tabs.isNotEmpty() && !rail) RentoraBottomNavigation(tabs) },
            modifier = Modifier.imePadding(),
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (rail && tabs.isNotEmpty()) RentoraNavigationRail(tabs)
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    NavHost(
                        navController = nav,
                        startDestination = TabsGraph,
                        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight(),
                        enterTransition = { fadeIn(tween(RentoraMotion.mediumMillis, easing = RentoraMotion.easing)) },
                        exitTransition = { fadeOut(tween(RentoraMotion.mediumMillis, easing = RentoraMotion.easing)) },
                    ) {
                        navigation(startDestination = ExploreRoute, route = TabsGraph) {
                            composable(ExploreRoute) {
                                if (!mock) LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { market.onExplore() }
                                DiscoverScreen(
                                    marketState, app.signedIn, market::search, market::applyFilters, market::refresh,
                                    onFilters = { nav.open(FiltersRoute) },
                                    onFavorites = { requireAccount(ProtectedAction.Favorites) },
                                    onNotifications = { requireAccount(ProtectedAction.Notifications) },
                                    onMore = market::more,
                                    onListing = ::openListing,
                                    onFavorite = { requireAccount(ProtectedAction.Favorite, it) },
                                )
                            }
                            composable(AccountRoute) {
                                AccountDestination(
                                    AccountScreen.Account, app, appModel, account, nav, marketState.savedIds.size,
                                    onNotifications = { requireAccount(ProtectedAction.Notifications) },
                                    onFavorites = { requireAccount(ProtectedAction.Favorites) },
                                    onReports = { requireAccount(ProtectedAction.Reports) },
                                    onSignOut = { endSession() },
                                    mock = mock,
                                    onSimulateSessionExpiry = if (mock) ({ endSession(expired = true) }) else null,
                                )
                            }
                            composable(MessagesRoute) {
                                if (app.signedIn) ConnectionScreen(ConnectionRoute.Inbox(connectionTab), mode, BuildConfig.DEBUG, ::connect, { nav.popBackStack() }, onOpenListing = ::openListing, model = connections)
                                else AccessDenied { nav.switchTab(ExploreRoute) }
                            }
                            composable(RentingRoute) {
                                OperationsDestinationScreen(OperationsPage.Leases, app, operations, management, nav)
                            }
                            composable(DashboardRoute) {
                                if (app.hostMode) ManagementRoute(ManagementDestination.Dashboard, management, { nav.open(managementRoute(it)) }, { nav.popBackStack() }, onConfirmViewing = { connect(ConnectionRoute.Viewing(it)) })
                                else AccessDenied { nav.switchTab(ExploreRoute) }
                            }
                            composable(PropertiesRoute) {
                                if (app.hostMode) ManagementRoute(ManagementDestination.Houses, management, { nav.open(managementRoute(it)) }, { nav.popBackStack() })
                                else AccessDenied { nav.switchTab(ExploreRoute) }
                            }
                        }
                        composable(FiltersRoute) {
                            ListingFiltersScreen(marketState.filters, marketState.query, marketState.allListings, { market.applyFilters(it); nav.popBackStack() }, { nav.popBackStack() }, catalog)
                        }
                        composable(
                            ListingPattern,
                            arguments = listOf(navArgument("id") { type = NavType.StringType }),
                            deepLinks = if (BuildConfig.DEBUG) listOf(navDeepLink { uriPattern = "rentora-ui://market/listing/{id}" }) else emptyList(),
                        ) { backStack ->
                            val id = backStack.argument("id")
                            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { market.detail(id) }
                            ListingDetailsScreen(
                                marketState.listing(id),
                                app.signedIn && id in marketState.savedIds,
                                onBack = { if (!nav.popBackStack()) nav.open(ExploreRoute) },
                                onFavorite = { requireAccount(ProtectedAction.Favorite, id) },
                                onGallery = { nav.open(galleryRoute(id)) },
                                onReport = { requireAccount(ProtectedAction.Report, id) },
                                onChat = { requireAccount(ProtectedAction.Chat, id) },
                                onViewing = { requireAccount(ProtectedAction.Viewing, id) },
                                onRentalRequest = { requireAccount(ProtectedAction.Request, id) },
                                feed = marketState.detailFeed(id),
                                onRetry = { if (mock) market.refresh() else market.detail(id) },
                            )
                        }
                        composable(GalleryPattern, arguments = listOf(navArgument("id") { type = NavType.StringType })) { backStack ->
                            val id = backStack.argument("id")
                            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { market.detail(id) }
                            ListingGalleryScreen(
                                marketState.listing(id),
                                app.signedIn && id in marketState.savedIds,
                                onBack = { nav.popBackStack() },
                                onFavorite = { requireAccount(ProtectedAction.Favorite, id) },
                                feed = marketState.detailFeed(id),
                                onRetry = { if (mock) market.refresh() else market.detail(id) },
                            )
                        }
                        composable(FavoritesRoute) {
                            if (app.signedIn) {
                                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { market.favorites() }
                                FavoritesScreen(
                                    feed = marketState,
                                    onBack = { nav.popBackStack() },
                                    onExplore = {
                                        nav.popBackStack()
                                        if (app.hostMode) appModel.switchMode(mock)
                                        nav.switchTab(ExploreRoute)
                                    },
                                    onListing = ::openListing,
                                    onRemove = { market.setSaved(it, false) },
                                    onRetry = market::refresh,
                                )
                            } else AccessDenied { nav.popBackStack() }
                        }
                        composable(AuthPattern, arguments = listOf(navArgument("page") { type = NavType.StringType })) { backStack ->
                            val page = AuthPage.entries.firstOrNull { it.name == backStack.argument("page") } ?: AuthPage.SignIn
                            BackHandler(onBack = ::cancelAuth)
                            if (!mock && app.session !in setOf(AccountSession.Guest, AccountSession.Ended) && !app.signedIn) {
                                SessionAccessPanel(app.session, appModel::retrySession, { endSession() }, ::cancelAuth)
                            } else AuthScreen(
                                if (!mock && app.session == AccountSession.Ended && page == AuthPage.SignIn)
                                    AuthPage.SessionExpired else page,
                                mock,
                                appModel.mockEmailVerification,
                                onClose = ::cancelAuth,
                                onExplore = {
                                    cancelAuth()
                                    nav.switchTab(ExploreRoute)
                                },
                                onSignedIn = {
                                    appModel.completeMockSignIn()
                                    authCompleted = true
                                },
                                interactiveAuth = appModel.interactiveAuth.takeUnless { mock },
                                returnDestination = safeGoogleDestination(pendingAction, pendingId),
                            )
                        }
                        composable(AccountPattern, arguments = listOf(navArgument("page") { type = NavType.StringType })) { backStack ->
                            val page = AccountScreen.entries.firstOrNull { it.name == backStack.argument("page") }
                            val guestPage = page == AccountScreen.Appearance || page == AccountScreen.Legal
                            if (page != null && (app.signedIn || guestPage)) {
                                AccountDestination(page, app, appModel, account, nav, marketState.savedIds.size,
                                    onNotifications = { requireAccount(ProtectedAction.Notifications) },
                                    onFavorites = { requireAccount(ProtectedAction.Favorites) },
                                    onReports = { requireAccount(ProtectedAction.Reports) },
                                    onSignOut = { endSession() },
                                    mock = mock,
                                )
                            } else AccessDenied { nav.popBackStack() }
                        }
                        val pageArguments = listOf(
                            navArgument("page") { type = NavType.StringType },
                            navArgument("id") { type = NavType.StringType; defaultValue = "" },
                            navArgument("detail") { type = NavType.StringType; defaultValue = "" },
                        )
                        composable(ManagementPattern, arguments = pageArguments) { backStack ->
                            val destination = backStack.managementDestination { id ->
                                marketState.listing(id)?.let { listing ->
                                    val rent = stringResource(R.string.market_price_month, formatNumber(listing.rent.toLong()))
                                    val summary = stringResource(R.string.management_two_labels, rent, listing.district?.let { districtLabel(it) } ?: listing.areaName)
                                    ManagementDestination.ReportEditor(listing.id, listing.title, summary)
                                }
                            }
                            val accountDestination = destination == ManagementDestination.Reports || destination is ManagementDestination.ReportDetail || destination is ManagementDestination.ReportEditor
                            if (destination != null && app.signedIn && (app.hostMode || accountDestination)) {
                                ManagementRoute(destination, management, { nav.open(managementRoute(it)) }, { nav.popBackStack() })
                            } else AccessDenied { nav.popBackStack() }
                        }
                        composable(ConnectionsPattern, arguments = pageArguments) { backStack ->
                            val route = backStack.connectionDestination()
                            if (route != null && app.signedIn) {
                                ConnectionScreen(
                                    route, mode, BuildConfig.DEBUG, ::connect, { nav.popBackStack() },
                                    onOpenListing = ::openListing, model = connections,
                                    onOpenRentalHandoff = ::createRentalDraft,
                                    onOpenOperationsNotice = ::openOperationsNotice,
                                    unpublishedListingIds = unpublishedListingIds,
                                )
                            } else AccessDenied { nav.popBackStack() }
                        }
                        composable(OperationsPattern, arguments = listOf(navArgument("page") { type = NavType.StringType })) { backStack ->
                            val page = OperationsPage.entries.firstOrNull { it.name == backStack.argument("page") }
                            if (page != null) OperationsDestinationScreen(page, app, operations, management, nav)
                            else AccessDenied { nav.popBackStack() }
                        }
                        if (BuildConfig.DEBUG) composable(DiagnosticsRoute) { FoundationNavHost() }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun AccountDestination(
    page: AccountScreen,
    app: AppUiState,
    model: RentoraAppViewModel,
    account: AccountViewModel,
    nav: NavHostController,
    savedCount: Int,
    onNotifications: () -> Unit,
    onFavorites: () -> Unit,
    onReports: () -> Unit,
    onSignOut: () -> Unit,
    mock: Boolean,
    onSimulateSessionExpiry: (() -> Unit)? = null,
) {
    if (!mock && page == AccountScreen.Account && !app.signedIn &&
        app.session != AccountSession.Guest && app.session != AccountSession.Ended
    ) {
        SessionAccessPanel(app.session, model::retrySession, onSignOut) { nav.switchTab(ExploreRoute) }
        return
    }
    val identity = (app.session as? AccountSession.Active)?.identity
    RentoraAccountScreen(
        screen = page,
        signedIn = app.signedIn,
        hostMode = app.hostMode,
        themePreference = AccountThemePreference.valueOf(app.theme.name),
        onThemePreferenceChange = { model.setTheme(ThemePreference.valueOf(it.name)) },
        onScreenChange = { nav.open(accountRoute(it.name)) },
        onBack = { nav.popBackStack() },
        onSignIn = { nav.open(authRoute(AuthPage.SignIn.name)) },
        onSignUp = { nav.open(authRoute(AuthPage.SignUp.name)) },
        onSwitchMode = {
            model.switchMode(mock)
            nav.switchTab(if (app.hostMode) ExploreRoute else DashboardRoute)
        },
        onOpenNotifications = onNotifications,
        onFavorites = onFavorites,
        onReports = onReports,
        onSignOut = onSignOut,
        onChangePassword = if (mock) ({ nav.open(authRoute(AuthPage.ForgotPassword.name)) })
            else ({ nav.open(accountRoute(AccountScreen.ChangePassword.name)) }),
        onMockDelete = onSignOut.takeIf { mock },
        savedCount = if (app.signedIn) savedCount else 0,
        onDiagnostics = if (BuildConfig.DEBUG) ({ nav.open(DiagnosticsRoute) }) else null,
        accountModel = account,
        verifiedProfile = identity?.let {
            AccountUiState(name = it.name, phone = it.phone.orEmpty(), email = it.email.orEmpty(), identity = it)
        },
        onVerification = if (app.hostMode) ({ nav.open(managementRoute(ManagementDestination.Verification)) }) else null,
        onSimulateSessionExpiry = onSimulateSessionExpiry,
    )
}

@Composable
private fun SessionAccessPanel(session: AccountSession, retry: () -> Unit, signOut: () -> Unit, back: () -> Unit) {
    val (title, message, action) = when (session) {
        AccountSession.Initializing, AccountSession.SigningOut ->
            Triple(R.string.auth_authenticating, R.string.auth_authenticating_description, R.string.nav_return)
        AccountSession.Unavailable ->
            Triple(R.string.auth_identity_unavailable, R.string.foundation_supabase_session_unavailable, R.string.market_retry)
        AccountSession.SignOutFailed ->
            Triple(R.string.auth_identity_unavailable, R.string.auth_logout_retry, R.string.account_sign_out)
        AccountSession.MissingProfile ->
            Triple(R.string.auth_profile_missing, R.string.auth_profile_missing_description, R.string.market_retry)
        is AccountSession.Restricted ->
            Triple(R.string.auth_account_restricted, if (session.pendingDeletion) R.string.auth_pending_deletion
                else R.string.nav_access_denied_message, R.string.account_sign_out)
        else -> Triple(R.string.nav_access_denied_title, R.string.nav_access_denied_message, R.string.account_sign_out)
    }
    val onAction = when (action) {
        R.string.market_retry -> retry
        R.string.account_sign_out -> signOut
        else -> back
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        MarketMessage(
            RentoraSymbol.Lock, stringResource(title), stringResource(message), stringResource(action), onAction,
            secondary = if (action == R.string.market_retry) stringResource(R.string.account_sign_out) else null,
            onSecondary = signOut,
        )
    }
}

@Composable
private fun OperationsDestinationScreen(
    page: OperationsPage,
    app: AppUiState,
    model: OperationsViewModel,
    management: ManagementViewModel,
    nav: NavHostController,
) {
    val managementState by management.state.collectAsStateWithLifecycle()
    val hostScope = if (app.hostMode) managementState.operationsHostScope() else null
    when {
        !app.signedIn -> AccessDenied { nav.switchTab(ExploreRoute) }
        hostScope?.canOpen(page) == false -> AccessDenied {
            if (!nav.popBackStack()) nav.switchTab(DashboardRoute)
        }
        else -> OperationsScreen(
            page, app.hostMode, BuildConfig.DEBUG, model, { nav.open(operationsRoute(it.name)) }, { nav.popBackStack() },
            hostScope = hostScope,
            onAction = { action ->
                val scopedAction = if (action is OperationsAction.AddLease && app.hostMode) management.bindManualLeaseRoom(action) else action
                model.submit(
                    scopedAction,
                    app.hostMode,
                    canReserveRoom = { request ->
                        management.canCreateLeaseFor(request.propertyId, request.roomId, request.monthlyRent, request.occupants)
                    },
                    hostScope = if (app.hostMode) management.operationsHostScope() else null,
                )
            },
        )
    }
}

@Composable
private fun AccessDenied(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        MarketMessage(RentoraSymbol.Lock, stringResource(R.string.nav_access_denied_title), stringResource(R.string.nav_access_denied_message), stringResource(R.string.nav_return), onBack)
    }
}

private data class Tab(val route: String, val label: Int, val icon: RentoraSymbol)

private val exploreTab = Tab(ExploreRoute, R.string.nav_explore, RentoraSymbol.Compass)
private val messagesTab = Tab(MessagesRoute, R.string.nav_messages, RentoraSymbol.Chat)
private val accountTab = Tab(AccountRoute, R.string.nav_account, RentoraSymbol.Profile)
private val rentingTab = Tab(RentingRoute, R.string.nav_renting, RentoraSymbol.Home)
private val dashboardTab = Tab(DashboardRoute, R.string.nav_dashboard, RentoraSymbol.Grid)
private val propertiesTab = Tab(PropertiesRoute, R.string.nav_properties, RentoraSymbol.Building)
private val rootTabRoutes = setOf(ExploreRoute, AccountRoute, MessagesRoute, RentingRoute, DashboardRoute, PropertiesRoute)

private fun tabsFor(app: AppUiState) = when {
    app.hostMode -> listOf(dashboardTab, propertiesTab, messagesTab, accountTab)
    app.signedIn -> listOf(exploreTab, messagesTab, rentingTab, accountTab)
    else -> listOf(exploreTab, accountTab)
}

private fun NavHostController.switchTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

private fun NavHostController.open(route: String) = navigate(route)

private fun demoConversation(listingId: String) = when (listingId) {
    "cau-giay" -> "hoa"
    "hoang-cau" -> "tuan"
    "minh-khai" -> "minh-khai"
    else -> "minh"
}
