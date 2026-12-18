package org.umn.maxwash.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.umn.maxwash.data.*
import org.umn.maxwash.MaxwashApplication
import org.umn.maxwash.data.auth.RegistrationOutcome

data class AuthUiState(val busy: Boolean = false, val error: String? = null, val confirmationEmail: String? = null)

data class PickupScheduleOption(val label: String, val window: PickupWindow)

data class OrderEditUiState(
    val orderId: String,
    val draft: OrderPickupEdit,
    val schedules: List<PickupScheduleOption>,
    val busy: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false
)

data class OrderCancelUiState(val orderId: String, val busy: Boolean = false, val error: String? = null, val saved: Boolean = false)

data class PickupLocationUiState(val loading: Boolean = false, val result: PickupLocationResult? = null)

enum class RoomLoadState { LOADING, READY, FAILED }

class MaxwashViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as MaxwashApplication).repository
    private val accountAuth = (application as MaxwashApplication).accountAuth
    private val pickupLocation = (application as MaxwashApplication).pickupLocation
    private val pickupLocationState = MutableStateFlow(PickupLocationUiState())
    val pickupLocationUiState = pickupLocationState.asStateFlow()
    private var locationJob: Job? = null
    val syncStatus = (application as MaxwashApplication).syncStatus
    private val authState = MutableStateFlow(AuthUiState())
    val authUiState = authState.asStateFlow()
    private val editState = MutableStateFlow<OrderEditUiState?>(null)
    val orderEditUiState = editState.asStateFlow()
    private val cancelState = MutableStateFlow<OrderCancelUiState?>(null)
    val orderCancelUiState = cancelState.asStateFlow()
    var canLinkLegacy by mutableStateOf(false)
        private set
    private var data by mutableStateOf(LocalData())
    private val roomLoad = MutableStateFlow(RoomLoadState.LOADING)
    val roomLoadState = roomLoad.asStateFlow()
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var filter by mutableStateOf(OrderFilter.ALL)
    var search by mutableStateOf("")
    var isSubmittingCheckout by mutableStateOf(false)
        private set
    var completedCheckoutOrderId by mutableStateOf<String?>(null)
        private set
    val customer get() = data.customer
    val signedIn get() = customer != null
    val needsOnboarding get() = data.needsOnboarding
    val orders get() = data.orders
    val outlets get() = data.outlets.filter { it.isActive }
    val services get() = data.services
    val fragrances get() = data.fragrances
    val promotions get() = data.promotions
    val notifications get() = data.notifications
    val paidReceipts get() = data.receipts.filter { it.isPaid }
    val selectedOutletId get() = data.selectedOutletId
    val visibleOrders get() = orders.filterOrders(filter, search)
    val monthOrders get() = orders.filter { LocalTimeFormat.isThisMonth(it.createdAt) }
    val readNotificationIds get() = notifications.filter { it.isRead }.map { it.id }.toSet()
    val unreadCount get() = notifications.count { !it.isRead }

    init { load() }

    fun retryLoading() { if (roomLoad.value == RoomLoadState.FAILED) load() }

    private fun load() {
        roomLoad.value = RoomLoadState.LOADING
        viewModelScope.launch {
            try {
                repository.initialize()
                accountAuth.restore()
                repository.observeData().collect {
                    showData(it)
                    roomLoad.value = RoomLoadState.READY
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                roomLoad.value = RoomLoadState.FAILED
            }
        }
    }

    fun order(id: String?) = orders.find { it.id == id }
    fun receipt(orderId: String?) = data.receipts.find { it.orderId == orderId }
    fun outlet(id: String) = data.outlets.find { it.id == id }
    fun distanceKm() = outlet(selectedOutletId)?.distanceKm
    fun clearError() { errorMessage = null }

    fun clearAuthNotice() {
        if (!authState.value.busy) authState.value = AuthUiState()
    }

    fun register(name: String, phone: String, email: String, password: String, confirmation: String) = authenticate {
        require(FormValidation.registration(name, phone, email, password, confirmation)) { "Periksa kembali data pendaftaran." }
        // Mark first so the first signed-in screen is already onboarding, without a flash of Home.
        repository.expectOnboarding(email)
        val result = try {
            accountAuth.register(name, phone, email, password)
        } catch (error: Exception) {
            withContext(NonCancellable) { repository.forgetOnboarding(email) }
            throw error
        }
        if (result == RegistrationOutcome.CHECK_EMAIL) AuthUiState(confirmationEmail = email.trim()) else AuthUiState()
    }

    fun login(email: String, password: String) = authenticate {
        require(FormValidation.email(email) == null && FormValidation.password(password) == null) { "Periksa email dan kata sandi." }
        accountAuth.login(email, password)
        AuthUiState()
    }

    private fun authenticate(action: suspend () -> AuthUiState) {
        if (authState.value.busy) return
        authState.value = AuthUiState(busy = true)
        viewModelScope.launch {
            try {
                val result = action()
                showData(repository.readData())
                authState.value = result
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                authState.value = AuthUiState(error = (error as? IllegalArgumentException)?.message
                    ?: "Sesi akun gagal disimpan. Silakan coba lagi.")
            }
        }
    }

    suspend fun linkLegacy(password: String): Boolean = write {
        accountAuth.linkLegacy(password)
        canLinkLegacy = false
    }

    suspend fun updateProfile(profile: Customer) = write { repository.updateProfile(profile) }
    suspend fun completeOnboarding(address: String, fragrance: String) = write {
        val current = requireNotNull(customer) { "Silakan masuk terlebih dahulu." }
        val updated = current.copy(address = address.trim(), fragrance = fragrance)
        if (updated != current) repository.updateProfile(updated)
        repository.finishOnboarding()
    }
    suspend fun skipOnboarding() = write { repository.finishOnboarding() }
    suspend fun logout(): Boolean = write { accountAuth.logout() }.also {
        if (it) {
            filter = OrderFilter.ALL
            search = ""
            completedCheckoutOrderId = null
            clearAuthNotice()
        }
    }

    fun selectOutlet(id: String) { viewModelScope.launch { write { repository.selectOutlet(id) } } }
    fun markRead(id: String) { viewModelScope.launch { write { repository.markRead(id) } } }
    fun markAllRead() { viewModelScope.launch { write { repository.markAllRead() } } }

    suspend fun openSystemNotification(orderId: String, notificationId: String): Boolean {
        val activeUser = customer?.id ?: return false
        // The system alert can be tapped before Room's invalidation reaches this ViewModel.
        val latest = try {
            repository.readData()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            return false
        }
        if (customer?.id != activeUser || latest.customer?.id != activeUser ||
            latest.orders.none { it.id == orderId } ||
            latest.notifications.none { it.id == notificationId && it.orderId == orderId }) return false
        showData(latest)
        markRead(notificationId)
        return true
    }

    fun submitCheckout(draft: CheckoutDraft) {
        if (isSubmittingCheckout || completedCheckoutOrderId != null) return
        isSubmittingCheckout = true
        viewModelScope.launch {
            try {
                var id: String? = null
                // Payment is bypassed for the prototype; the local order still needs to be saved.
                if (write { id = repository.createCheckoutOrder(draft) }) completedCheckoutOrderId = id
            } finally {
                isSubmittingCheckout = false
            }
        }
    }

    fun consumeCompletedCheckout() { completedCheckoutOrderId = null }

    fun capturePickupLocation() {
        if (pickupLocationState.value.loading) return
        pickupLocationState.value = PickupLocationUiState(loading = true)
        locationJob = viewModelScope.launch {
            val result = try {
                pickupLocation.locate()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                PickupLocationResult.Unavailable
            }
            pickupLocationState.value = PickupLocationUiState(result = result)
        }
    }

    fun cancelPickupLocation() {
        if (pickupLocationState.value.loading) clearPickupLocation()
    }

    fun clearPickupLocation() {
        locationJob?.cancel()
        locationJob = null
        pickupLocationState.value = PickupLocationUiState()
    }

    fun openOrderEditor(id: String, reset: Boolean = false) {
        val current = editState.value
        if (current?.busy == true || (!reset && current?.orderId == id)) return
        val order = order(id)?.takeIf { it.canChangePickup } ?: return
        editState.value = OrderEditUiState(id,
            OrderPickupEdit(order.pickupAddress.orEmpty(), order.pickupNotes.orEmpty(), order.clothingNotes.orEmpty()),
            pickupScheduleOptions())
    }

    fun updateOrderEdit(draft: OrderPickupEdit) {
        val state = editState.value?.takeUnless { it.busy || it.saved } ?: return
        editState.value = state.copy(draft = draft, error = null)
    }

    fun saveOrderEdit() {
        val state = editState.value?.takeUnless { it.busy || it.saved } ?: return
        editState.value = state.copy(busy = true, error = null)
        viewModelScope.launch {
            val failure = orderWriteError("Perubahan pesanan gagal disimpan. Silakan coba lagi.") {
                repository.editOrderPickup(state.orderId, state.draft)
            }
            if (editState.value?.orderId == state.orderId) {
                editState.value = state.copy(saved = failure == null, error = failure,
                    schedules = if (failure == null) state.schedules else pickupScheduleOptions())
            }
        }
    }

    fun clearOrderEditor() { if (editState.value?.busy != true) editState.value = null }

    fun requestOrderCancellation(id: String) {
        if (cancelState.value?.busy != true && order(id)?.canChangePickup == true) cancelState.value = OrderCancelUiState(id)
    }

    fun dismissOrderCancellation() { if (cancelState.value?.busy != true) cancelState.value = null }

    fun confirmOrderCancellation() {
        val state = cancelState.value?.takeUnless { it.busy || it.saved } ?: return
        cancelState.value = state.copy(busy = true, error = null)
        viewModelScope.launch {
            val failure = orderWriteError("Pembatalan gagal disimpan. Silakan coba lagi.") { repository.cancelOrder(state.orderId) }
            if (cancelState.value?.orderId == state.orderId) cancelState.value = state.copy(saved = failure == null, error = failure)
        }
    }

    private fun pickupScheduleOptions(now: Long = System.currentTimeMillis()) = listOf(1 to "Besok", 2 to "Lusa").flatMap { (day, label) ->
        PICKUP_SLOTS.map { slot -> PickupScheduleOption("$label, $slot WIB", pickupWindowFor(day, slot, now)) }
    }

    private suspend fun orderWriteError(fallback: String, action: suspend () -> Unit): String? = try {
        action()
        null
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        (error as? IllegalArgumentException)?.message ?: fallback
    }

    private suspend fun write(action: suspend () -> Unit): Boolean {
        errorMessage = null
        return try {
            action()
            showData(repository.readData())
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            errorMessage = if (error is IllegalArgumentException) error.message else "Perubahan gagal disimpan. Silakan coba lagi."
            false
        }
    }

    private fun showData(next: LocalData) {
        val accountChanged = data.customer?.id != next.customer?.id
        data = next
        if (!accountChanged) return
        clearPickupLocation()
        editState.value = null
        cancelState.value = null
        canLinkLegacy = false
        val userId = next.customer?.id ?: return
        viewModelScope.launch {
            val eligible = try {
                accountAuth.canLinkLegacy()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            }
            if (data.customer?.id == userId) canLinkLegacy = eligible
        }
    }
}
