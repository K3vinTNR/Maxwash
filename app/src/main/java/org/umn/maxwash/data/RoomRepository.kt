package org.umn.maxwash.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.umn.maxwash.data.local.*
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

class RoomRepository(
    database: MaxwashDatabase,
    private val catalogData: CatalogData,
    private val onQueued: (String) -> Unit = {}
) {
    private val local = MaxwashLocalDataSource(database)
    private val dao = local.dao
    internal val accountCache = RoomAccountCache(local)
    internal val orderAlerts = LocalOrderAlerts(local)
    internal val syncStore = RoomSyncStore(local)
    internal val operatorOrders get() = syncStore.operatorOrders

    suspend fun initialize(): Unit = withContext(Dispatchers.IO) {
        local.transaction {
            if (dao.metadata("initialized") == null) {
                val catalog = catalogData.read()
                dao.saveOutlets(catalog.outlets)
                dao.saveServices(catalog.services)
                dao.saveFragrances(catalog.fragrances)
                dao.savePromotions(catalog.promotions)
                if (dao.session() == null) dao.saveSession(SessionEntity())
                dao.insertMetadata(MetadataEntity("initialized", "1"))
            } else {
                val corrections = dao.allOutlets().mapNotNull { cached ->
                    cached.withCurrentCatalogDetails().takeIf { it != cached }
                }
                if (corrections.isNotEmpty()) dao.saveOutlets(corrections)
            }
            // Older installs identify the bundled account by metadata, even after profile edits.
            dao.metadata("demoCustomerId")?.let { id ->
                if (dao.session()?.customerId == id) dao.saveSession(SessionEntity())
                dao.deleteCustomer(id)
                dao.deleteMetadata("demoCustomerId")
            }
        }
    }

    fun observeData(): Flow<LocalData> = local.observeChanges().map { readData() }

    suspend fun readData(): LocalData = local.transaction {
        val session = dao.session()
        val account = session?.customerId?.let { dao.customer(it) }
        val orders = account?.takeIf { it.role == AccountRole.CUSTOMER }?.let { customer ->
            accountCache.visibleUsers(customer).flatMap { owner -> dao.customerWithOrders(owner)?.orders.orEmpty() }
        }.orEmpty().sortedWith(compareByDescending<OrderWithDetails> { it.order.createdAt }.thenBy { it.order.id })
        val rejectedChanges = account?.let { customer ->
            dao.rejectedOrderChanges(customer.id).associate { it.entityId to it.lastError }
        }.orEmpty()
        LocalData(
            customer = account?.toModel(),
            orders = orders.map { detail ->
                val order = detail.order
                LaundryOrder(order.id, serviceLabel(detail.service.name), order.weightKg, LocalTimeFormat.display(order.createdAt, true),
                    order.outletId, LaundryStatus.valueOf(order.status), order.total,
                    LocalTimeFormat.display(order.estimatedCollectionAt),
                    detail.history.sortedBy { it.occurredAt }.map { StatusEvent(LaundryStatus.valueOf(it.status), LocalTimeFormat.display(it.occurredAt)) },
                    order.createdAt, detail.service.turnaroundHours, order.orderCode,
                    order.pickupAddress, order.pickupLat, order.pickupLng, order.pickupStartsAt, order.pickupEndsAt,
                    order.pickupNotes, order.clothingNotes, order.pickedUpAt, PaymentStatus.valueOf(order.paymentStatus),
                    order.sync.isDeleted, order.isLegacy || (account?.authBacked == true && order.sync.userId != account.id),
                    rejectedChanges[order.id])
            },
            notifications = orders.flatMap { detail ->
                detail.notifications.map {
                    LaundryNotification(it.id, it.orderId, it.title, it.message, LocalTimeFormat.display(it.createdAt),
                        it.isRead, it.createdAt, detail.order.orderCode)
                }
            }.sortedByDescending { it.createdAt },
            outlets = dao.allOutlets().map { Outlet(it.id, it.name, it.address, it.distanceKm, it.openingHours, it.isActive) },
            services = dao.services().map { LaundryService(it.id, serviceLabel(it.name), it.pricePerKg, it.turnaroundHours) },
            fragrances = dao.fragrances().map { it.name },
            promotions = dao.promotions().map { Promotion(it.id, it.title, it.message) },
            selectedOutletId = session?.selectedOutletId.orEmpty(),
            receipts = orders.flatMap { it.receipts }.map { it.toModel() }
                .sortedWith(compareByDescending<DigitalReceipt> { it.paidAt ?: it.orderedAt }.thenBy { it.number }),
            needsOnboarding = account?.role == AccountRole.CUSTOMER && dao.metadata(onboardingKey(account.email)) != null
        )
    }

    suspend fun register(name: String, phone: String, email: String, password: String, confirmation: String) = withContext(Dispatchers.IO) {
        require(FormValidation.registration(name, phone, email, password, confirmation)) { "Periksa kembali data pendaftaran." }
        val credentials = PasswordHasher.hash(password)
        local.transaction {
            val normalizedEmail = email.trim().lowercase(Locale.ROOT)
            require(dao.conflictingAccounts(normalizedEmail, phone) == 0) { "Email atau nomor HP sudah terdaftar." }
            val customer = CustomerEntity(UUID.randomUUID().toString(), name.trim(), phone, normalizedEmail,
                "", dao.fragrances().firstOrNull()?.name.orEmpty(), "", true, dao.outlets().firstOrNull()?.id,
                "Member", 0, credentials.value, credentials.salt, updatedAt = System.currentTimeMillis())
            dao.insertCustomers(listOf(customer))
            local.enqueue(SyncEntity.PROFILE, customer.id)
            dao.saveSession(SessionEntity(customerId = customer.id, selectedOutletId = customer.outletId))
        }
    }

    suspend fun login(identifier: String, password: String): Boolean = withContext(Dispatchers.IO) {
        val account = dao.findAccount(identifier.trim().lowercase(Locale.ROOT)) ?: return@withContext false
        if (!PasswordHasher.verify(password, account.passwordHash, account.passwordSalt)) return@withContext false
        dao.saveSession(SessionEntity(customerId = account.id, selectedOutletId = account.outletId))
        true
    }

    /** Keyed by email because confirmation can separate registration from the first sign-in. */
    suspend fun expectOnboarding(email: String) = dao.saveMetadata(MetadataEntity(onboardingKey(email), "1"))
    suspend fun forgetOnboarding(email: String) = dao.deleteMetadata(onboardingKey(email))
    suspend fun finishOnboarding() = local.transaction { dao.deleteMetadata(onboardingKey(currentAccount().email)) }
    private fun onboardingKey(email: String) = "onboarding:" + email.trim().lowercase(Locale.ROOT)

    suspend fun updateProfile(profile: Customer) = queuedWrite { account ->
        require(profile.id == account.id) { "Profil tidak sesuai dengan akun aktif." }
        require(FormValidation.name(profile.name) == null && FormValidation.phone(profile.phone) == null && FormValidation.email(profile.email) == null) {
            "Periksa kembali nama, nomor HP, dan email."
        }
        val email = profile.email.trim().lowercase(Locale.ROOT)
        if (account.authBacked) {
            require(email == account.email) { "Email login mengikuti akun Supabase." }
        } else {
            require(dao.conflictingAccounts(email, profile.phone, account.id) == 0) { "Email atau nomor HP sudah digunakan akun lain." }
        }
        val outletId = profile.outletId.ifBlank { null }
        require(outletId == null || dao.outlets().any { it.id == outletId }) { "Outlet tidak ditemukan." }
        require(profile.fragrance.isBlank() || dao.fragrances().any { it.name == profile.fragrance }) { "Aroma tidak tersedia." }
        dao.updateCustomer(account.copy(name = profile.name.trim(), phone = profile.phone, email = email,
            address = profile.address.trim(), fragrance = profile.fragrance, notes = profile.notes,
            notificationEnabled = profile.notificationEnabled, outletId = outletId,
            updatedAt = maxOf(System.currentTimeMillis(), account.updatedAt + 1), syncState = SyncState.PENDING))
        local.enqueue(SyncEntity.PROFILE, account.id)
        if (outletId != account.outletId) dao.saveSession(requireNotNull(dao.session()).copy(selectedOutletId = outletId))
    }

    suspend fun selectOutlet(id: String) = local.transaction {
        require(dao.hasOutlet(id)) { "Outlet tidak ditemukan." }
        dao.saveSession(requireNotNull(dao.session()).copy(selectedOutletId = id))
    }

    suspend fun markRead(id: String) = markNotificationsRead(id)
    suspend fun markAllRead() = markNotificationsRead(null)
    suspend fun logout() { accountCache.clearActiveAccount() }

    private suspend fun markNotificationsRead(id: String?) = queuedWrite { account ->
        if (account.role != AccountRole.CUSTOMER) return@queuedWrite
        val unread = dao.unreadNotifications(accountCache.visibleUsers(account), id)
        if (unread.isNotEmpty()) {
            val now = System.currentTimeMillis()
            dao.updateNotifications(unread.map {
                it.copy(isRead = true, sync = it.sync.copy(updatedAt = now, syncState = SyncState.PENDING))
            })
            unread.forEach { local.enqueue(SyncEntity.NOTIFICATION, it.id, "MARK_READ") }
        }
    }

    suspend fun createOrder(serviceId: String, weightKg: Double, outletId: String): String = queuedWrite { account ->
        recordOrder(account, serviceId, weightKg, outletId)
    }

    suspend fun createCheckoutOrder(draft: CheckoutDraft): String = queuedWrite { account ->
        require(draft.locationReady) { "Lengkapi alamat dan outlet terlebih dahulu." }
        val weightKg = requireNotNull(draft.weightKg) { "Berat harus lebih dari 0 dan maksimal 100 kg." }
        require(draft.promoCode.isBlank() || draft.promoCode.trim().equals("NEWCLEAN5K", true)) { "Kode promo tidak tersedia." }
        recordOrder(account, draft.serviceId, weightKg, draft.outletId, draft)
    }

    suspend fun editOrderPickup(id: String, edit: OrderPickupEdit) = queuedWrite { account ->
        val order = editableOrder(account, id)
        val address = edit.address.trim()
        require(address.isNotEmpty()) { "Isi alamat penjemputan terlebih dahulu." }
        val now = System.currentTimeMillis()
        val schedule = edit.newWindow
        require(schedule == null || (schedule.startsAt >= maxOf(now, order.createdAt) && schedule.endsAt > schedule.startsAt)) {
            "Pilih jadwal penjemputan yang masih tersedia."
        }
        val updated = order.copy(
            pickupAddress = address,
            pickupLat = order.pickupLat.takeIf { address == order.pickupAddress },
            pickupLng = order.pickupLng.takeIf { address == order.pickupAddress },
            pickupStartsAt = schedule?.startsAt ?: order.pickupStartsAt,
            pickupEndsAt = schedule?.endsAt ?: order.pickupEndsAt,
            pickupNotes = edit.pickupNotes.trim(),
            clothingNotes = edit.clothingNotes.trim()
        )
        if (updated != order) saveOrderChange(updated, "EDIT_PICKUP", now)
    }

    suspend fun cancelOrder(id: String) = queuedWrite { account ->
        val order = editableOrder(account, id)
        saveOrderChange(order.copy(sync = order.sync.copy(isDeleted = true)), "CANCEL_ORDER", System.currentTimeMillis())
    }

    private suspend fun editableOrder(account: CustomerEntity, id: String): OrderEntity {
        require(account.role == AccountRole.CUSTOMER) { "Perubahan penjemputan tersedia untuk akun pelanggan." }
        val order = requireNotNull(dao.orderRow(id)?.takeIf { it.sync.userId == account.id }) { "Pesanan tidak ditemukan." }
        require(!order.isLegacy && !order.pickupAddress.isNullOrBlank() && order.pickupStartsAt != null &&
            order.pickupEndsAt != null && dao.receiptRow(id) != null) { "Pesanan arsip hanya dapat dilihat." }
        require(!order.sync.isDeleted) { "Pesanan sudah dibatalkan." }
        require(pickupChangeAllowed(order.status, order.pickedUpAt, order.sync.isDeleted, order.isLegacy)) {
            "Pesanan sudah dijemput."
        }
        return order
    }

    private suspend fun saveOrderChange(order: OrderEntity, operation: String, now: Long) {
        val sync = order.sync.copy(updatedAt = maxOf(now, order.sync.updatedAt + 1), syncState = SyncState.PENDING)
        dao.saveOrders(listOf(order.copy(sync = sync)))
        local.enqueue(SyncEntity.ORDER, order.id, operation)
    }

    private suspend fun recordOrder(account: CustomerEntity, serviceId: String, weightKg: Double, outletId: String,
        draft: CheckoutDraft? = null): String {
        require(account.role == AccountRole.CUSTOMER) { "Pemesanan tersedia untuk akun pelanggan." }
        require(weightKg.isFinite() && weightKg > 0 && weightKg <= 100) { "Berat harus lebih dari 0 dan maksimal 100 kg." }
        val service = requireNotNull(dao.services().find { it.id == serviceId }) { "Layanan tidak tersedia." }
        val outlet = requireNotNull(dao.outlets().find { it.id == outletId }) { "Outlet tidak ditemukan." }
        val serviceModel = LaundryService(service.id, service.name, service.pricePerKg, service.turnaroundHours)
        val quote = draft?.quote(serviceModel)
        val total = quote?.total
            ?: (weightKg * service.pricePerKg).roundToInt()
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val orderCode = "MW-${id.replace("-", "").take(12).uppercase(Locale.ROOT)}"
        val sync = SyncMetadata(account.id, now)
        val pickupWindow = draft?.pickupWindow(now)
        require(draft == null || draft.payment in PaymentMethod.available) { "Metode pembayaran tidak tersedia." }
        val paymentStatus = if (draft == null) PaymentStatus.UNKNOWN else PaymentStatus.PAID
        dao.insertOrder(OrderEntity(id, orderCode, service.id, weightKg, now, outletId,
            LaundryStatus.RECEIVED.name, total, now + service.turnaroundHours * 3_600_000L,
            pickupAddress = draft?.address?.trim(), pickupLat = draft?.pickupPoint?.latitude,
            pickupLng = draft?.pickupPoint?.longitude, pickupStartsAt = pickupWindow?.startsAt,
            pickupEndsAt = pickupWindow?.endsAt, pickupNotes = draft?.addressNotes, clothingNotes = draft?.clothingNotes,
            paymentStatus = paymentStatus.name, sync = sync))
        local.enqueue(SyncEntity.ORDER, id)

        val historyId = UUID.randomUUID().toString()
        dao.saveHistory(listOf(StatusEventEntity(historyId, id, null, LaundryStatus.RECEIVED.name, now, sync)))
        local.enqueue(SyncEntity.STATUS_HISTORY, historyId)
        if (draft != null && quote != null) {
            val receiptId = UUID.randomUUID().toString()
            dao.insertReceipt(ReceiptEntity(receiptId, id, "NT-${orderCode.removePrefix("MW-")}", now, now,
                outlet.name, outlet.address, account.name, account.phone, account.email,
                draft.address.trim(),
                serviceModel.checkoutName, weightKg, service.pricePerKg, draft.fragrance, draft.clothingNotes,
                quote.subtotal, quote.detergent, quote.discount, draft.promoCode.trim().uppercase(Locale.ROOT),
                draft.payment.name, total, sync))
            local.enqueue(SyncEntity.RECEIPT, receiptId)
        }
        val notificationId = UUID.randomUUID().toString()
        val notice = NotificationEntity(notificationId, id, "Pesanan Dicatat",
            "Pesanan $orderCode dengan layanan ${serviceModel.checkoutName} tersimpan di perangkat Anda.", now, false,
            statusHistoryId = historyId, sync = sync, type = "ORDER_CREATED")
        dao.saveNotifications(listOf(notice))
        local.enqueue(SyncEntity.NOTIFICATION, notificationId)
        if (draft != null) orderAlerts.enqueue(notice)
        return id
    }

    private suspend fun <T> queuedWrite(action: suspend (CustomerEntity) -> T): T {
        val (account, result) = local.transaction {
            val account = currentAccount()
            account to action(account)
        }
        if (account.authBacked) onQueued(account.id)
        return result
    }

    private suspend fun currentAccount(): CustomerEntity =
        requireNotNull(dao.session()?.customerId?.let { dao.customer(it) }) { "Silakan masuk terlebih dahulu." }
}

private fun CustomerEntity.toModel() = Customer(id, name, phone, email, address, fragrance, notes,
    notificationEnabled, outletId.orEmpty(), membership, points, authBacked, role)

private fun ReceiptEntity.toModel() = DigitalReceipt(orderId, number, orderedAt, paidAt, outletName, outletAddress,
    customerName, customerPhone, customerEmail, customerAddress, serviceName, weightKg, pricePerKg,
    fragrance, clothingNotes, subtotal, detergent, discount, promoCode, paymentMethod, total)
