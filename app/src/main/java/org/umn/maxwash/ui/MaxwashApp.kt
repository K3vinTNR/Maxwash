package org.umn.maxwash.ui

import android.os.Build
import android.view.ViewTreeObserver
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.screens.*
import org.umn.maxwash.ui.theme.*
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.CheckoutDraft
import org.umn.maxwash.nativefeatures.OrderNotificationLink
import org.umn.maxwash.R

@Composable
private fun LaunchLogo() {
    val view = LocalView.current
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Keep Android's launch icon until the first screen is ready. For slow restores,
        // release the system window and let the app draw its own logo.
        DisposableEffect(view) {
            val hold = ViewTreeObserver.OnPreDrawListener { false }
            view.viewTreeObserver.addOnPreDrawListener(hold)
            val release = Runnable {
                view.viewTreeObserver.removeOnPreDrawListener(hold)
                view.invalidate()
            }
            view.postDelayed(release, 1_000L)
            onDispose {
                view.removeCallbacks(release)
                release.run()
            }
        }
    }
    Surface(Modifier.fillMaxSize(), color = WashBackground) {
        Box(contentAlignment = Alignment.Center) {
            AndroidView(factory = { context ->
                ImageView(context).apply {
                    setImageResource(R.mipmap.ic_launcher)
                    contentDescription = context.getString(R.string.app_name)
                }
            }, modifier = Modifier.size(192.dp))
        }
    }
}

@Composable
fun MaxwashApp(vm: MaxwashViewModel = viewModel(),
    orderLink: OrderNotificationLink? = null, onOrderLinkConsumed: (OrderNotificationLink) -> Unit = {}) {
    val nav = rememberNavController()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val entry by nav.currentBackStackEntryAsState()
    val roomLoad by vm.roomLoadState.collectAsStateWithLifecycle()
    val syncStatus by vm.syncStatus.collectAsStateWithLifecycle()
    val editState by vm.orderEditUiState.collectAsStateWithLifecycle()
    val cancelState by vm.orderCancelUiState.collectAsStateWithLifecycle()
    LaunchedEffect(cancelState?.saved) {
        if (cancelState?.saved == true) vm.dismissOrderCancellation()
    }
    if (roomLoad == RoomLoadState.LOADING) {
        LaunchLogo()
        return
    }
    if (roomLoad == RoomLoadState.FAILED) {
        Surface(Modifier.fillMaxSize(), color = WashBackground) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Text("Data belum bisa dibuka.", color = WashError)
                TextButton(vm::retryLoading) { Text("Coba lagi") }
            }
        }
        return
    }
    val operator = vm.customer?.role == AccountRole.OPERATOR
    val onboarding = vm.needsOnboarding
    val landing = when {
        operator -> "operator"
        onboarding -> "onboarding"
        else -> "home"
    }
    // Keep the graph stable across sign-in, sign-out and activity recreation.
    val startDestination = rememberSaveable { if (vm.signedIn) landing else "login" }
    val route = entry?.destination?.route ?: startDestination
    val auth = route == "login" || route == "register"
    val operatorRoute = route == "operator" || route.startsWith("operator/")
    val fullScreen = auth || route == "onboarding"
    val hidesNavigation = route in listOf("rates", "pickup", "choose_service", "confirm_payment", "orders/{orderId}/edit")
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val feedback: (String) -> Unit = { message -> scope.launch(Dispatchers.Main.immediate) { snackbar.showSnackbar(message) } }
    fun topNavigate(destination: String) {
        nav.navigate(destination) {
            popUpTo(landing) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        // A tab tap should show tracking or history even if a nested detail was saved.
        if (destination in listOf("orders", "history") && nav.currentDestination?.route != destination) {
            nav.popBackStack(destination, inclusive = false)
        }
    }
    fun enterHome() { nav.navigate(landing) { popUpTo(nav.graph.id) { inclusive = true }; launchSingleTop = true } }
    fun logout() { scope.launch(Dispatchers.Main.immediate) {
        if (vm.logout()) nav.navigate("login") { popUpTo(nav.graph.id) { inclusive = true }; launchSingleTop = true }
    } }
    fun details(id: String) { nav.navigate("orders/$id") }
    fun receipt(id: String) { nav.navigate("receipts/$id") { launchSingleTop = true } }
    fun orderLocation(orderId: String) {
        val order = vm.order(orderId) ?: return
        vm.selectOutlet(order.outletId)
        nav.navigate("location")
        nav.currentBackStackEntry?.savedStateHandle?.set("sourceOrderId", orderId)
    }
    fun editOrder(id: String) {
        vm.openOrderEditor(id, reset = true)
        nav.navigate("orders/$id/edit")
    }
    LaunchedEffect(entry, vm.signedIn, operator, onboarding) {
        // Wait for Navigation to restore the actual screen before redirecting.
        if (entry == null) return@LaunchedEffect
        if (!auth && !vm.signedIn) nav.navigate("login") { popUpTo(nav.graph.id) { inclusive = true } }
        else if (route in listOf("login", "register") && vm.signedIn) enterHome()
        else if (!auth && vm.signedIn && (operatorRoute != operator || (route == "onboarding") != onboarding)) enterHome()
    }
    LaunchedEffect(route) { if (route != "pickup") vm.clearPickupLocation() }
    LaunchedEffect(orderLink, entry, vm.signedIn, operator) {
        val link = orderLink ?: return@LaunchedEffect
        val source = entry ?: return@LaunchedEffect
        if (auth || !vm.signedIn) return@LaunchedEffect
        if (operator) {
            onOrderLinkConsumed(link)
            return@LaunchedEffect
        }
        lifecycle.withResumed { }
        source.lifecycle.withResumed { }
        val canOpen = vm.openSystemNotification(link.orderId, link.notificationId)
        lifecycle.withResumed {
            if (nav.currentBackStackEntry != source) return@withResumed
            if (!canOpen) {
                feedback("Pesanan tidak tersedia untuk akun ini.")
            } else if (source.destination.route != "orders/{orderId}" || source.arguments?.getString("orderId") != link.orderId) {
                details(link.orderId)
            }
            onOrderLinkConsumed(link)
        }
    }
    val operationError = vm.errorMessage
    LaunchedEffect(operationError, auth) {
        if (operationError != null && !auth) {
            snackbar.showSnackbar(operationError)
            vm.clearError()
        }
    }
    var checkoutDraft by rememberSaveable(vm.customer?.id, stateSaver = CheckoutDraftSaver) {
        mutableStateOf(CheckoutDraft(address = vm.customer?.address.orEmpty(), addressNotes = vm.customer?.notes.orEmpty(),
            outletId = vm.selectedOutletId.ifBlank { vm.outlets.firstOrNull()?.id.orEmpty() },
            serviceId = (vm.services.find { it.id == "SVC-002" } ?: vm.services.firstOrNull())?.id.orEmpty(),
            fragrance = vm.customer?.fragrance.orEmpty().ifBlank { vm.fragrances.firstOrNull().orEmpty() }))
    }
    val profileAddress = vm.customer?.address.orEmpty()
    val profileNotes = vm.customer?.notes.orEmpty()
    var previousProfileAddress by rememberSaveable(vm.customer?.id) { mutableStateOf(profileAddress) }
    var previousProfileNotes by rememberSaveable(vm.customer?.id) { mutableStateOf(profileNotes) }
    LaunchedEffect(vm.customer?.id, profileAddress, profileNotes) {
        checkoutDraft = checkoutDraft.syncProfileLocation(previousProfileAddress, previousProfileNotes,
            profileAddress, profileNotes)
        previousProfileAddress = profileAddress
        previousProfileNotes = profileNotes
    }
    // Follow a newly saved favourite unless this order already uses a different fragrance.
    val profileFragrance = vm.customer?.fragrance.orEmpty().ifBlank { vm.fragrances.firstOrNull().orEmpty() }
    var previousProfileFragrance by rememberSaveable(vm.customer?.id) { mutableStateOf(profileFragrance) }
    LaunchedEffect(vm.customer?.id, profileFragrance) {
        if (checkoutDraft.fragrance.isBlank() || checkoutDraft.fragrance == previousProfileFragrance)
            checkoutDraft = checkoutDraft.copy(fragrance = profileFragrance)
        previousProfileFragrance = profileFragrance
    }
    LaunchedEffect(vm.completedCheckoutOrderId) {
        if (vm.completedCheckoutOrderId != null) {
            nav.navigate("home") {
                popUpTo("home") { inclusive = false }
                launchSingleTop = true
            }
            checkoutDraft = checkoutDraft.copy(weightInput = "", promoCode = "", clothingNotes = "", hypoallergenic = false)
            vm.consumeCompletedCheckout()
            feedback("Pembayaran berhasil. Pesanan Anda sudah dibuat.")
        }
    }
    Surface(Modifier.fillMaxSize(), color = WashBackground) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Scaffold(Modifier.widthIn(max = 600.dp).fillMaxSize(), containerColor = WashBackground,
                topBar = {
                    Column {
                        if (route in listOf("choose_service", "confirm_payment")) CheckoutHeader(
                            if (route == "choose_service") "Pilih Layanan" else "Konfirmasi Pembayaran",
                            { if (!vm.isSubmittingCheckout) nav.popBackStack() },
                            { if (!vm.isSubmittingCheckout) topNavigate("profile") })
                        else if (!fullScreen) WashHeader(when (route) {
                            "home" -> "HOME"; "orders" -> "LACAK PESANAN"; "history" -> "RIWAYAT PESANAN"
                            "operator" -> "OPERATOR"; "operator/profile" -> "PROFIL OPERATOR"
                            "operator/location" -> "LOKASI LAUNDRY"
                            "profile" -> "PROFIL PELANGGAN"; "location" -> "LOKASI LAUNDRY"
                            "rates" -> "CEK TARIF"
                            "pickup" -> "PENJEMPUTAN"
                            "orders/{orderId}/edit" -> "EDIT PESANAN"
                            "receipts", "receipts/{orderId}" -> "NOTA DIGITAL"
                            "notifications" -> "NOTIFIKASI"; else -> "LACAK PESANAN"
                        }, vm.unreadCount,
                            if (operator) null else ({ nav.navigate("notifications") { launchSingleTop = true } }),
                            { topNavigate(if (operator) "operator/profile" else "profile") },
                            if (route in listOf("location", "notifications", "orders/{orderId}", "orders/{orderId}/edit", "rates", "pickup", "receipts", "receipts/{orderId}", "operator/profile", "operator/location")) ({
                                if (route != "orders/{orderId}/edit" || editState?.busy != true) nav.popBackStack()
                            }) else null)
                        if (!fullScreen) syncStatus?.let { SyncIndicator(it, vm.customer?.id) }
                    }
                },
                bottomBar = { if (!fullScreen && !hidesNavigation && !operator && !operatorRoute) WashBottomBar(when (route) {
                    "orders/{orderId}", "receipts/{orderId}" ->
                        if (nav.previousBackStackEntry?.destination?.route == "history") "history" else "orders"
                    "receipts" -> "home"
                    else -> route
                }, ::topNavigate) },
                snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                NavHost(nav, startDestination, modifier = Modifier.padding(padding).imePadding()) {
                    composable("login") { LoginScreen(vm, { vm.clearAuthNotice(); nav.navigate("register") }) }
                    composable("register") { RegisterScreen(vm, { vm.clearAuthNotice(); nav.popBackStack() }) }
                    composable("onboarding") { if (onboarding) OnboardingScreen(vm) }
                    composable("home") { HomeScreen(vm, ::details, ::topNavigate) }
                    composable("operator") {
                        val account = vm.customer?.takeIf { it.role == AccountRole.OPERATOR } ?: return@composable
                        val operatorVm: OperatorViewModel = viewModel()
                        val panel by operatorVm.uiState.collectAsState()
                        LaunchedEffect(account.id) { operatorVm.bind(account.id) }
                        LaunchedEffect(panel.uid, panel.success) {
                            if (panel.uid == account.id) panel.success?.let {
                                feedback(it)
                                operatorVm.clearSuccess()
                            }
                        }
                        OperatorScreen(panel.takeIf { it.uid == account.id } ?: OperatorUiState(), syncStatus,
                            serviceName = { id -> vm.services.find { it.id == id }?.name ?: id },
                            outletName = { id -> vm.outlet(id)?.name ?: id },
                            onSelect = operatorVm::selectOrder,
                            onDismiss = operatorVm::dismissConfirmation, onAdvance = operatorVm::advance,
                            onOpenDetails = operatorVm::openDetails, onDismissDetails = operatorVm::dismissDetails,
                            onRetry = operatorVm::retry)
                    }
                    composable("operator/profile") {
                        if (operator) ProfileScreen(vm, ::logout, { nav.navigate("operator/location") }, feedback)
                    }
                    composable("operator/location") { if (operator) LocationScreen(vm, feedback) }
                    composable("rates") {
                        RatesScreen(checkoutDraft, vm.services) { estimate ->
                            checkoutDraft = estimate
                            nav.navigate("pickup") { launchSingleTop = true }
                        }
                    }
                    composable("pickup") {
                        val locationState by vm.pickupLocationUiState.collectAsState()
                        PickupScreen(checkoutDraft, vm.outlets, { checkoutDraft = it },
                            { nav.navigate("choose_service") { launchSingleTop = true } }, feedback, locationState,
                            vm::capturePickupLocation, vm::cancelPickupLocation, vm::clearPickupLocation)
                    }
                    composable("choose_service") {
                        ChooseServiceScreen(checkoutDraft, vm.services, vm.fragrances, { checkoutDraft = it },
                            { nav.navigate("confirm_payment") { launchSingleTop = true } })
                    }
                    composable("confirm_payment") {
                        ConfirmPaymentScreen(checkoutDraft, vm.services.find { it.id == checkoutDraft.serviceId },
                            vm.outlet(checkoutDraft.outletId), { checkoutDraft = it }, vm.isSubmittingCheckout,
                            { vm.submitCheckout(checkoutDraft) })
                    }
                    composable("orders") {
                        OrderTrackingScreen(vm, null, { nav.navigate("pickup") }, ::orderLocation, ::receipt, ::editOrder)
                    }
                    composable("history") { OrderHistoryScreen(vm, ::details, ::receipt, { nav.navigate("pickup") }) }
                    composable("orders/{orderId}", arguments = listOf(navArgument("orderId") { type = NavType.StringType })) { backStack ->
                        OrderTrackingScreen(vm, backStack.arguments?.getString("orderId").orEmpty(),
                            { nav.navigate("pickup") }, ::orderLocation, ::receipt, ::editOrder)
                    }
                    composable("orders/{orderId}/edit", arguments = listOf(navArgument("orderId") { type = NavType.StringType })) { backStack ->
                        val id = backStack.arguments?.getString("orderId")
                        val state = editState?.takeIf { it.orderId == id }
                        LaunchedEffect(id) { if (id != null) vm.openOrderEditor(id) }
                        LaunchedEffect(state?.saved) {
                            if (state?.saved == true) {
                                vm.clearOrderEditor()
                                if (nav.currentBackStackEntry == backStack) nav.popBackStack()
                            }
                        }
                        EditOrderScreen(vm.order(id), state, vm::updateOrderEdit, vm::saveOrderEdit)
                    }
                    composable("receipts") { DigitalReceiptsScreen(vm, onAllReceipts = { topNavigate("receipts") }, feedback = feedback) }
                    composable("receipts/{orderId}", arguments = listOf(navArgument("orderId") { type = NavType.StringType })) { backStack ->
                        DigitalReceiptsScreen(vm, backStack.arguments?.getString("orderId"), { topNavigate("receipts") }, feedback)
                    }
                    composable("location") { entry ->
                        LocationScreen(vm, feedback, vm.order(entry.savedStateHandle.get<String>("sourceOrderId")))
                    }
                    composable("profile") { ProfileScreen(vm, ::logout, { nav.navigate("location") }, feedback) }
                    composable("notifications") { NotificationsScreen(vm, ::details, { topNavigate("profile") }) }
                }
            }
        }
    }
}
