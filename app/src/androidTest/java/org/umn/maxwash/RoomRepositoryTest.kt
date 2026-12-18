package org.umn.maxwash

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.umn.maxwash.data.*
import org.umn.maxwash.data.auth.AccountProfile
import org.umn.maxwash.data.auth.AccountSession
import org.umn.maxwash.data.remote.OrderDto
import org.umn.maxwash.data.remote.NotificationDto
import org.umn.maxwash.data.remote.OperatorOrderDto
import org.umn.maxwash.data.remote.supabaseJson
import org.umn.maxwash.data.local.*
import org.umn.maxwash.data.sync.remotePayload
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RoomRepositoryTest {
    private lateinit var context: Context
    private lateinit var database: MaxwashDatabase
    private lateinit var repository: RoomRepository
    private val databaseName = "room-persistence-test-${UUID.randomUUID()}.db"

    @Before fun setup() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        openDatabase()
        repository.initialize()
    }

    @After fun cleanup() {
        database.close()
        context.deleteDatabase(databaseName)
    }

    private fun openDatabase() {
        database = Room.databaseBuilder(context, MaxwashDatabase::class.java, databaseName).build()
        repository = RoomRepository(database, CatalogData(context))
    }

    private suspend fun reopen() {
        database.close()
        openDatabase()
        repository.initialize()
    }

    private suspend fun registerBudi() {
        repository.register("Budi Santoso", "081234567891", "budi@example.com", "BudiPass123", "BudiPass123")
    }

    private suspend fun expectInvalid(action: suspend () -> Unit) {
        try { action(); fail("Expected validation failure") } catch (_: IllegalArgumentException) { }
    }

    private fun rowCount(table: String): Int = database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
        it.moveToFirst()
        it.getInt(0)
    }

    @Test fun sukamulyaDetailsSurviveUpgradeAndSyncFromOlderCatalog() = runBlocking {
        val dao = database.dao()
        val outlet = dao.allOutlets().single { it.id == "OUT-001" }
        val current = "Jl. Sukamulya 4, Kota Tangerang"
        val old = "Jl. Kasuari No. 14, Bintaro, Tangerang Selatan"
        val oldName = "MAXWASH Bintaro Sektor 7"
        assertEquals("MAXWASH Sukamulya", outlet.name)
        assertEquals(current, outlet.address)
        dao.saveOutlets(listOf(outlet.copy(name = oldName, address = old)))
        reopen()
        suspend fun address() = database.dao().allOutlets().single { it.id == outlet.id }.address
        assertEquals("MAXWASH Sukamulya", database.dao().allOutlets().single { it.id == outlet.id }.name)
        assertEquals(current, address())
        val remote = org.umn.maxwash.data.remote.OutletDto(outlet.id, oldName, old,
            outlet.distanceKm, outlet.openingHours, true, 1L)
        repository.syncStore.saveOutlets(listOf(remote))
        assertEquals("MAXWASH Sukamulya", database.dao().allOutlets().single { it.id == outlet.id }.name)
        assertEquals(current, address())
        repository.syncStore.saveOutlets(listOf(remote.copy(address = "Alamat baru", syncVersion = 2L)))
        reopen()
        assertEquals("Alamat baru", address())
    }

    @Test fun bootstrapImportsOnlyCatalogAndNeverCreatesAccountsOrOrders() = runBlocking {
        val initial = repository.readData()
        assertNull(initial.customer)
        assertTrue(initial.orders.isEmpty())
        assertTrue(initial.notifications.isEmpty())
        assertEquals(2, initial.outlets.size)
        assertEquals(4, initial.services.size)
        assertEquals(3, initial.fragrances.size)
        listOf("customers", "orders", "order_status_history", "notifications", "sync_outbox").forEach { assertEquals(0, rowCount(it)) }
        assertNull(database.dao().metadata("demoCustomerId"))
        assertFalse(repository.login("andi@example.com", "Maxwash123"))
        database.dao().saveServices(listOf(ServiceEntity("SVC-001", "Updated service", 9000, 48)))
        reopen()
        assertEquals(9000, repository.readData().services.single { it.id == "SVC-001" }.pricePerKg)
        assertEquals(0, rowCount("customers"))
    }

    @Test fun legacyAccountIsRemovedWithItsOrdersAndSessionAfterProfileEdits() = runBlocking {
        registerBudi()
        val legacy = repository.readData().customer!!
        repository.createOrder("SVC-001", 2.0, "OUT-001")
        database.dao().insertMetadata(MetadataEntity("demoCustomerId", legacy.id))
        repository.updateProfile(legacy.copy(name = "Changed Name", email = "changed@example.com"))
        reopen()
        assertNull(repository.readData().customer)
        assertNull(database.dao().customer(legacy.id))
        assertEquals(SessionEntity(), database.dao().session())
        assertNull(database.dao().metadata("demoCustomerId"))
        listOf("customers", "orders", "order_status_history", "notifications", "sync_outbox").forEach { assertEquals(0, rowCount(it)) }
        assertFalse(repository.login("changed@example.com", "BudiPass123"))
        repository.initialize()
        assertEquals(0, rowCount("customers"))
    }

    @Test fun removingLegacyAccountPreservesRegisteredAccountDataAndActiveSession() = runBlocking {
        repository.register("Legacy Customer", "081234567890", "legacy@example.com", "LegacyPass123", "LegacyPass123")
        val legacyId = repository.readData().customer!!.id
        repository.createOrder("SVC-001", 1.0, "OUT-001")
        database.dao().insertMetadata(MetadataEntity("demoCustomerId", legacyId))
        registerBudi()
        repository.createOrder("SVC-002", 3.0, "OUT-002")
        repository.selectOutlet("OUT-002")
        val realData = repository.readData()
        val realSession = database.dao().session()
        reopen()
        assertEquals(realData, repository.readData())
        assertEquals(realSession, database.dao().session())
        assertNull(database.dao().customer(legacyId))
        assertNull(database.dao().metadata("demoCustomerId"))
        listOf("customers", "orders", "order_status_history", "notifications").forEach { assertEquals(1, rowCount(it)) }
        assertEquals(4, rowCount("sync_outbox"))
        repository.logout()
        assertTrue(repository.login("budi@example.com", "BudiPass123"))
        assertEquals(realData.customer, repository.readData().customer)
    }

    @Test fun staleLegacyMetadataIsRemovedWithoutChangingRegisteredSession() = runBlocking {
        registerBudi()
        val initial = repository.readData()
        database.dao().insertMetadata(MetadataEntity("demoCustomerId", "missing-account"))
        reopen()
        assertEquals(initial, repository.readData())
        assertNull(database.dao().metadata("demoCustomerId"))
    }

    @Test fun registrationCredentialsAndSessionSurviveDatabaseReopen() = runBlocking {
        repository.register("Budi Santoso", "081234567891", " BUDI@example.com ", "BudiPass123", "BudiPass123")
        val customer = repository.readData().customer!!
        assertTrue(repository.readData().orders.isEmpty())
        assertTrue(repository.readData().notifications.isEmpty())
        val stored = database.dao().customer(customer.id)!!
        assertNotEquals("BudiPass123", stored.passwordHash)
        assertTrue(PasswordHasher.verify("BudiPass123", stored.passwordHash, stored.passwordSalt))
        reopen()
        assertEquals(customer, repository.readData().customer)
        repository.logout()
        reopen()
        assertNull(repository.readData().customer)
        assertFalse(repository.login("budi@example.com", "WrongPass123"))
        assertTrue(repository.login("081234567891", "BudiPass123"))
        repository.logout()
        assertTrue(repository.login("BUDI@example.com", "BudiPass123"))
    }

    @Test fun profilePreferencesOutletAndReadStateSurviveReopenAndLogin() = runBlocking {
        registerBudi()
        repository.createOrder("SVC-001", 2.0, "OUT-001")
        repository.createOrder("SVC-002", 1.0, "OUT-002")
        val initial = repository.readData()
        val updated = initial.customer!!.copy(name = "Budi Wijaya", email = "wijaya@example.com", fragrance = "Ocean Breeze",
            notes = "Pisahkan pakaian putih", notificationEnabled = false, outletId = "OUT-002")
        repository.updateProfile(updated)
        repository.markRead(initial.notifications.first().id)
        repository.markRead(initial.notifications.first().id)
        repository.selectOutlet("OUT-001")
        reopen()
        assertEquals(updated, repository.readData().customer)
        assertEquals("OUT-001", repository.readData().selectedOutletId)
        assertEquals(1, repository.readData().notifications.count { !it.isRead })
        repository.logout()
        assertFalse(repository.login("budi@example.com", "BudiPass123"))
        assertTrue(repository.login("wijaya@example.com", "BudiPass123"))
        assertEquals(updated, repository.readData().customer)
        assertEquals(2, repository.readData().orders.size)
        assertEquals(1, repository.readData().notifications.count { !it.isRead })
    }

    @Test fun multipleAccountsCannotReadOrMarkEachOthersOrdersAndNotifications() = runBlocking {
        registerBudi()
        val budi = repository.readData().customer!!
        val budiOrderId = repository.createOrder("SVC-001", 2.5, "OUT-002")
        val budiNotificationId = repository.readData().notifications.single().id
        assertEquals(17500, repository.readData().orders.single().total)
        assertEquals(LaundryStatus.RECEIVED, repository.readData().orders.single().status)
        assertEquals(1, repository.readData().orders.single().history.size)
        repository.register("Sari Utami", "081234567892", "sari@example.com", "SariPass123", "SariPass123")
        assertTrue(repository.readData().orders.isEmpty())
        assertTrue(repository.readData().notifications.isEmpty())
        val sariOrderId = repository.createOrder("SVC-002", 1.0, "OUT-001")
        repository.markRead(budiNotificationId)
        expectInvalid { repository.updateProfile(budi) }
        assertEquals(sariOrderId, repository.readData().orders.single().id)
        reopen()
        repository.logout()
        assertTrue(repository.login("budi@example.com", "BudiPass123"))
        assertEquals(budiOrderId, repository.readData().orders.single().id)
        assertFalse(repository.readData().notifications.single().isRead)
        repository.markAllRead()
        reopen()
        assertTrue(repository.readData().notifications.single().isRead)
    }

    @Test fun duplicateIdentifiersAndInvalidOrdersDoNotChangeSavedData() = runBlocking {
        registerBudi()
        val initial = repository.readData()
        expectInvalid { repository.register("Other User", "081234567899", "BUDI@example.com", "OtherPass123", "OtherPass123") }
        expectInvalid { repository.register("Other User", "081234567891", "other@example.com", "OtherPass123", "OtherPass123") }
        listOf(0.0, -1.0, 101.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { kg ->
            expectInvalid { repository.createOrder("SVC-001", kg, "OUT-001") }
        }
        expectInvalid { repository.createOrder("missing", 1.0, "OUT-001") }
        expectInvalid { repository.createOrder("SVC-001", 1.0, "missing") }
        assertEquals(initial, repository.readData())
        repository.register("Sari Utami", "081234567892", "sari@example.com", "SariPass123", "SariPass123")
        val sari = repository.readData().customer!!
        expectInvalid { repository.updateProfile(sari.copy(email = "BUDI@example.com")) }
        assertEquals(sari, repository.readData().customer)
    }

    @Test fun matchingRemoteEmailCannotSeeLegacyOrdersUntilLocalPasswordIsVerified() = runBlocking {
        registerBudi()
        val legacy = repository.readData().customer!!
        val order = repository.createCheckoutOrder(CheckoutDraft(address = "Alamat Lama", outletId = "OUT-001",
            serviceId = "SVC-001", weightInput = "2"))
        val receipt = repository.readData().receipts.single()
        val first = AccountSession(UUID.randomUUID().toString(), legacy.email, true,
            "access-fixture", "refresh-fixture", Long.MAX_VALUE)
        val profile = AccountProfile(first.userId, "Budi Auth", legacy.phone, "", "", "", true, null, 0)
        repository.accountCache.activate(first, profile)
        assertEquals(first.userId, repository.readData().customer?.id)
        assertTrue(repository.readData().orders.isEmpty())
        assertFalse(repository.accountCache.canLinkLegacy(first.copy(verifiedEmail = false)))
        assertTrue(repository.accountCache.canLinkLegacy(first))
        assertFalse(repository.accountCache.linkLegacy(first, "WrongPass123"))
        assertTrue(repository.readData().receipts.isEmpty())
        assertTrue(repository.accountCache.linkLegacy(first, "BudiPass123"))
        assertEquals(order, repository.readData().orders.single().id)
        assertEquals(receipt, repository.readData().receipts.single())
        assertFalse(repository.accountCache.canLinkLegacy(first))

        repository.accountCache.clearActiveAccount()
        val second = first.copy(userId = UUID.randomUUID().toString(), email = "another@example.com")
        repository.accountCache.activate(second, profile.copy(userId = second.userId))
        assertTrue(repository.readData().orders.isEmpty())
        assertTrue(repository.readData().receipts.isEmpty())
        assertFalse(repository.accountCache.canLinkLegacy(second))
        assertNotNull(database.dao().customerWithOrders(legacy.id)?.orders?.single())
    }

    @Test fun checkoutAcknowledgementAndRepeatedPullPreserveOneOrderAndReceipt() = runBlocking {
        val uid = UUID.randomUUID().toString()
        val session = AccountSession(uid, "synced@example.com", true,
            "access-fixture", "refresh-fixture", Long.MAX_VALUE)
        repository.accountCache.activate(session, AccountProfile(uid, "Pelanggan Sync", "081234567899",
            "", "", "", true, "OUT-001", 0))
        val orderId = repository.createCheckoutOrder(CheckoutDraft(
            address = "Jalan Uji", outletId = "OUT-001", serviceId = "SVC-001", weightInput = "2"))
        val receipt = repository.readData().receipts.single()
        val store = repository.syncStore
        val entry = requireNotNull(store.next(uid))
        val upload = store.prepareOrder(uid, entry)
        assertFalse(upload.archive)
        assertEquals(receipt.number, upload.receipt?.number)
        assertEquals(1, upload.history.size)
        assertEquals(upload.history.single().id, upload.notifications.single().statusHistoryId)

        val fields = upload.payload.getValue("order").jsonObject
        val result = supabaseJson.decodeFromJsonElement<OrderDto>(JsonObject(fields + mapOf(
            "is_legacy" to JsonPrimitive(false), "sync_version" to JsonPrimitive(5)
        )))
        store.orderAccepted(uid, entry, result, upload)
        repeat(2) { store.page(uid, "orders", result.syncVersion) { store.saveOrders(uid, listOf(result)) } }
        assertNull(store.next(uid))
        assertTrue(database.dao().pendingChanges(uid).isEmpty())
        assertEquals(orderId, repository.readData().orders.single().id)
        assertEquals(receipt, repository.readData().receipts.single())
        assertEquals(1, repository.readData().notifications.size)
        assertEquals(result.syncVersion, store.cursor(uid, "orders"))
    }

    @Test fun notificationDeliveryOnlyQueuesNewUnreadEventsAndLeavesHistoryInRoom() = runBlocking {
        registerBudi()
        val id = repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Uji", outletId = "OUT-001",
            serviceId = "SVC-001", weightInput = "2"))
        val data = repository.readData()
        val uid = requireNotNull(data.customer).id
        val created = data.notifications.single().id
        val delivered = mutableListOf<String>()
        val alerts = repository.orderAlerts
        alerts.deliver({ account, enabled -> assertEquals(uid, account); assertTrue(enabled) }, { delivered += it.id })
        val now = System.currentTimeMillis()
        val remote = NotificationDto(UUID.randomUUID().toString(), id, uid, null, "Status berubah", "Cucian sedang diproses.",
            now, now, false, "STATUS_CHANGED", 12)
        val replay = remote.copy(id = created, type = "ORDER_CREATED")
        val alreadyRead = remote.copy(id = UUID.randomUUID().toString(), isRead = true)
        val legacy = remote.copy(id = UUID.randomUUID().toString(), type = "LEGACY")
        repeat(2) {
            repository.syncStore.page(uid, "notifications", 12) {
                repository.syncStore.saveNotifications(uid, listOf(remote, replay, alreadyRead, legacy))
            }
            alerts.deliver({ _, _ -> }, { delivered += it.id })
        }
        assertEquals(listOf(created, remote.id), delivered)
        assertEquals(4, repository.readData().notifications.size)
        assertTrue(database.dao().pendingOrderAlerts(uid).isEmpty())
    }

    @Test fun operatorCacheUsesNewerServerRevisionAndClearsWhenLeavingTheRole() = runBlocking {
        val uid = UUID.randomUUID().toString()
        val operator = AccountSession(uid, "operator@example.com", true, "access", "refresh", Long.MAX_VALUE)
        val profile = AccountProfile(uid, "Operator Uji", "081234567888", "", "", "", true, "OUT-001", 0, AccountRole.OPERATOR)
        repository.accountCache.activate(operator, profile)
        val row = OperatorOrderDto(UUID.randomUUID().toString(), "MW-CACHE-OP", "SVC-001", "OUT-001",
            "RECEIVED", 1000, null, null, null, false, 10)
        val store = repository.operatorOrders
        store.save(uid, listOf(row, row.copy(status = "PROCESSING", pickedUpAt = 2000, syncVersion = 11)))
        store.save(uid, listOf(row))
        store.markLoaded(uid)
        assertEquals(LaundryStatus.PROCESSING, store.order(uid, row.id).status)
        assertTrue(store.observe(uid).first().hasSnapshot)
        assertTrue(repository.readData().orders.isEmpty())
        expectInvalid { repository.createCheckoutOrder(CheckoutDraft(address = "Alamat", outletId = "OUT-001",
            serviceId = "SVC-001", weightInput = "2")) }

        val other = operator.copy(userId = UUID.randomUUID().toString(), email = "other@example.com")
        repository.accountCache.activate(other, profile.copy(userId = other.userId, role = AccountRole.CUSTOMER))
        assertTrue(store.observe(uid).first().orders.isEmpty())
        assertTrue(database.dao().operatorOrders(uid).isEmpty())
        repository.accountCache.activate(operator, profile)
        store.save(uid, listOf(row))
        repository.accountCache.activate(operator, profile.copy(role = AccountRole.CUSTOMER))
        assertTrue(database.dao().operatorOrders(uid).isEmpty())
        assertFalse(store.observe(uid).first().hasSnapshot)
        assertEquals(AccountRole.CUSTOMER, repository.readData().customer?.role)
        expectInvalid { store.save(uid, listOf(row.copy(syncVersion = 12))) }
    }

    @Test fun offlinePickupEditAndCancellationKeepOrderedSnapshotsAndOriginalReceiptAcrossReopen() = runBlocking {
        registerBudi()
        val id = repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Lama", outletId = "OUT-001",
            serviceId = "SVC-001", weightInput = "2", clothingNotes = "Catatan asli", pickupPoint = MapPoint(-6.2, 106.8)))
        val before = repository.readData()
        val uid = requireNotNull(before.customer).id
        val original = before.orders.single()
        val newWindow = pickupWindowFor(2, "16:00–18:00", System.currentTimeMillis())
        val change = OrderPickupEdit("  Jalan Baru  ", "  Pagar putih  ", "  Pisahkan pakaian  ", newWindow)
        repository.editOrderPickup(id, change)
        repository.editOrderPickup(id, change)
        val updated = repository.readData().orders.single()
        assertEquals("Jalan Baru", updated.pickupAddress)
        assertEquals("Pagar putih", updated.pickupNotes)
        assertEquals("Pisahkan pakaian", updated.clothingNotes)
        assertEquals(newWindow.startsAt, updated.pickupStartsAt)
        assertEquals(newWindow.endsAt, updated.pickupEndsAt)
        assertNull(updated.pickupLat)
        assertNull(updated.pickupLng)
        repository.cancelOrder(id)
        expectInvalid { repository.cancelOrder(id) }
        expectInvalid { repository.editOrderPickup(id, change) }
        reopen()

        val saved = repository.readData()
        val order = saved.orders.single()
        assertTrue(order.isCancelled)
        assertFalse(order.isActive)
        assertFalse(order.canChangePickup)
        assertEquals(listOf(order), saved.orders.filterOrders(OrderFilter.CANCELLED, ""))
        assertTrue(saved.orders.filterOrders(OrderFilter.ACTIVE, "").isEmpty())
        assertEquals(original.status, order.status)
        assertEquals(original.history, order.history)
        assertEquals(before.receipts, saved.receipts)
        val queued = database.dao().entityQueue(uid, "ORDER", id)
        assertEquals(listOf("UPSERT", "EDIT_PICKUP", "CANCEL_ORDER"), queued.map { it.operation })
        assertTrue(queued.zipWithNext().all { (first, second) -> first.createdAt < second.createdAt })
        assertEquals("Jalan Lama", queued.first().remotePayload(uid)["pickup_address"]?.jsonPrimitive?.content)
        assertEquals("Jalan Baru", queued[1].remotePayload(uid)["pickup_address"]?.jsonPrimitive?.content)
        assertEquals("true", queued.last().remotePayload(uid)["is_deleted"]?.jsonPrimitive?.content)

        repository.register("Sari Uji", "081234567890", "edit-other@example.com", "SariPass123", "SariPass123")
        expectInvalid { repository.editOrderPickup(id, change) }
        expectInvalid { repository.cancelOrder(id) }
        assertTrue(repository.readData().orders.isEmpty())
    }

    @Test fun failedOutboxInsertRollsBackEditAndCancelAndPickedUpOrdersAreReadOnly() = runBlocking {
        registerBudi()
        val id = repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Lama", outletId = "OUT-001",
            serviceId = "SVC-001", weightInput = "2"))
        val dao = database.dao()
        val original = requireNotNull(dao.orderRow(id))
        database.openHelper.writableDatabase.execSQL("""CREATE TRIGGER reject_order_change BEFORE INSERT ON sync_outbox
            WHEN NEW.operation IN ('EDIT_PICKUP', 'CANCEL_ORDER') BEGIN SELECT RAISE(ABORT, 'outbox unavailable'); END""")
        val edit = OrderPickupEdit("Jalan Baru", "", "")
        val editFailure = runCatching { repository.editOrderPickup(id, edit) }.exceptionOrNull()
        val cancelFailure = runCatching { repository.cancelOrder(id) }.exceptionOrNull()
        assertTrue(editFailure is SQLiteConstraintException)
        assertTrue(cancelFailure is SQLiteConstraintException)
        assertEquals(original, dao.orderRow(id))
        assertEquals(listOf("UPSERT"), dao.entityQueue(original.sync.userId, "ORDER", id).map { it.operation })

        dao.saveOrders(listOf(original.copy(pickedUpAt = original.createdAt)))
        assertFalse(repository.readData().orders.single().canChangePickup)
        expectInvalid { repository.editOrderPickup(id, edit) }
        expectInvalid { repository.cancelOrder(id) }
    }

    @Test fun rejectedOfflineChangeRestoresCanonicalOrderAndShowsServerReason() = runBlocking {
        val uid = UUID.randomUUID().toString()
        repository.accountCache.activate(AccountSession(uid, "sync@example.com", true, "access", "refresh", Long.MAX_VALUE),
            AccountProfile(uid, "Pelanggan Sync", "081234567899", "", "", "", true, "OUT-001", 0))
        val id = repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Lama", outletId = "OUT-001",
            serviceId = "SVC-001", weightInput = "2"))
        val originalReceipt = repository.readData().receipts.single()
        val store = repository.syncStore
        val checkout = requireNotNull(store.next(uid))
        val upload = store.prepareOrder(uid, checkout)
        val fields = upload.payload.getValue("order").jsonObject
        val received = supabaseJson.decodeFromJsonElement<OrderDto>(JsonObject(fields + mapOf(
            "is_legacy" to JsonPrimitive(false), "sync_version" to JsonPrimitive(5))))
        store.orderAccepted(uid, checkout, received, upload)
        store.page(uid, "orders", received.syncVersion) { store.saveOrders(uid, listOf(received)) }
        repository.editOrderPickup(id, OrderPickupEdit("Jalan Baru", "", ""))
        repository.cancelOrder(id)
        repeat(2) { store.failed(requireNotNull(store.next(uid)), "Pesanan sudah dijemput.", terminal = true) }
        assertNull(store.next(uid))
        assertEquals(0L, store.cursor(uid, "orders"))
        val canonical = received.copy(status = LaundryStatus.PROCESSING.name, pickedUpAt = received.createdAt, syncVersion = 6)
        store.page(uid, "orders", canonical.syncVersion) { store.saveOrders(uid, listOf(canonical)) }
        val order = repository.readData().orders.single()
        assertFalse(order.isCancelled)
        assertFalse(order.canChangePickup)
        assertEquals("Jalan Lama", order.pickupAddress)
        assertEquals(LaundryStatus.PROCESSING, order.status)
        assertEquals("Pesanan sudah dijemput.", order.syncWarning)
        assertEquals(SyncState.FAILED, database.dao().orderRow(id)?.sync?.syncState)
        assertEquals(originalReceipt, repository.readData().receipts.single())
    }

    @Test fun checkoutOrdersKeepQuotedTotalAndTrackingAfterDatabaseReopen() = runBlocking {
        registerBudi()
        val point = MapPoint(-6.23, 106.81)
        val draft = CheckoutDraft(address = "Jl. Pengujian No. 42", outletId = "OUT-002", serviceId = "SVC-003",
            weightInput = "4.8", fragrance = "Ocean Breeze", hypoallergenic = true, promoCode = "NEWCLEAN5K",
            pickupPoint = point, addressNotes = "Pagar biru")
        val ids = PaymentMethod.available.map { repository.createCheckoutOrder(draft.copy(payment = it)) }
        val saved = repository.readData()
        assertEquals(2, saved.orders.size)
        assertEquals(2, saved.notifications.size)
        saved.orders.forEach { order ->
            assertTrue(order.id in ids)
            assertEquals(73800, order.total)
            assertEquals(4.8, order.weightKg, 0.0)
            assertEquals("OUT-002", order.outletId)
            assertEquals(LaundryStatus.RECEIVED, order.status)
            assertEquals(listOf(LaundryStatus.RECEIVED), order.history.map { it.status })
            assertEquals(draft.address, order.pickupAddress)
            assertEquals(point.latitude, order.pickupLat!!, 0.0)
            assertEquals(point.longitude, order.pickupLng!!, 0.0)
            assertEquals(draft.pickupWindow(order.createdAt).startsAt, order.pickupStartsAt)
            assertEquals(draft.pickupWindow(order.createdAt).endsAt, order.pickupEndsAt)
            assertEquals(draft.addressNotes, order.pickupNotes)
        }
        val dao = database.dao()
        val owner = saved.customer!!.id
        val outbox = dao.pendingChanges(owner).drop(1)
        assertEquals(8, outbox.size)
        assertEquals(List(2) { listOf("ORDER", "STATUS_HISTORY", "RECEIPT", "NOTIFICATION") }.flatten(), outbox.map { it.entityType })
        outbox.forEach { entry ->
            val payload = org.json.JSONObject(entry.payloadJson)
            assertEquals(owner, payload.getString("userId"))
            assertEquals(entry.entityId, payload.getString("id"))
            assertEquals(entry.entityId, UUID.fromString(entry.entityId).toString())
        }
        assertEquals(listOf("PAID", "PAID"), outbox.filter { it.entityType == "ORDER" }
            .map { org.json.JSONObject(it.payloadJson).getString("paymentStatus") })
        reopen()
        assertEquals(saved, repository.readData())
        repository.logout()
        assertTrue(repository.login("budi@example.com", "BudiPass123"))
        assertEquals(saved, repository.readData())
    }

    @Test fun invalidCheckoutDoesNotSaveOrdersHistoryOrNotifications() = runBlocking {
        registerBudi()
        val initial = repository.readData()
        val draft = CheckoutDraft(address = "Jl. Pengujian", outletId = "OUT-001", serviceId = "SVC-001", weightInput = "2")
        listOf(draft.copy(address = ""), draft.copy(outletId = "missing"), draft.copy(serviceId = "missing"),
            draft.copy(weightInput = "invalid"), draft.copy(promoCode = "invalid"), draft.copy(pickupDay = 0)).forEach { invalid ->
            expectInvalid { repository.createCheckoutOrder(invalid) }
        }
        assertEquals(initial, repository.readData())
        listOf("orders", "order_status_history", "notifications").forEach { assertEquals(0, rowCount(it)) }
        repository.logout()
        expectInvalid { repository.createCheckoutOrder(draft) }
        listOf("orders", "order_status_history", "notifications").forEach { assertEquals(0, rowCount(it)) }
        assertEquals(1, rowCount("sync_outbox"))
    }

    @Test fun onboardingFollowsTheNewAccountAcrossSignInAndEndsOnce() = runBlocking {
        registerBudi()
        assertFalse(repository.readData().needsOnboarding)
        repository.logout()
        // Email confirmation: the marker is saved before any account is signed in.
        repository.expectOnboarding(" SARI@example.com ")
        assertFalse(repository.readData().needsOnboarding)
        repository.register("Sari Utami", "081234567892", "sari@example.com", "SariPass123", "SariPass123")
        assertTrue(repository.readData().needsOnboarding)
        repository.logout()
        assertTrue(repository.login("budi@example.com", "BudiPass123"))
        assertFalse(repository.readData().needsOnboarding)
        repository.logout()
        assertTrue(repository.login("sari@example.com", "SariPass123"))
        assertTrue(repository.readData().needsOnboarding)
        repository.finishOnboarding()
        assertFalse(repository.readData().needsOnboarding)
    }

    @Test fun databaseChangesEmitNewCatalogAndOrderDataToObservers() = runBlocking {
        registerBudi()
        val orderId = repository.createOrder("SVC-001", 2.0, "OUT-001")
        val ready = CompletableDeferred<Unit>()
        val observed = async {
            withTimeout(10_000) {
                repository.observeData().onEach { ready.complete(Unit) }.first { state ->
                    state.orders.any { it.service == "Updated service" }
                }
            }
        }
        ready.await()
        database.dao().saveServices(listOf(ServiceEntity("SVC-001", "Updated service", 9000, 48)))
        val changed = observed.await()
        assertEquals(9000, changed.services.single { it.id == "SVC-001" }.pricePerKg)
        assertEquals(48, changed.orders.single { it.id == orderId }.turnaroundHours)
        val id = repository.createOrder("SVC-001", 2.0, "OUT-001")
        assertEquals(18000, repository.readData().orders.single { it.id == id }.total)
    }
}
