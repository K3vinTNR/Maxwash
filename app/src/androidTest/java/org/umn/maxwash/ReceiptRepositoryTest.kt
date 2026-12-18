package org.umn.maxwash

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.umn.maxwash.data.*
import org.umn.maxwash.data.local.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReceiptRepositoryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "receipt-test-${UUID.randomUUID()}.db"
    private lateinit var database: MaxwashDatabase
    private lateinit var repository: RoomRepository

    private fun open() {
        database = Room.databaseBuilder(context, MaxwashDatabase::class.java, name)
            .addMigrations(MaxwashDatabase.MIGRATION_1_2, MaxwashDatabase.MIGRATION_2_3,
                MaxwashDatabase.MIGRATION_3_4, MaxwashDatabase.MIGRATION_4_5, MaxwashDatabase.MIGRATION_5_6).build()
        repository = RoomRepository(database, CatalogData(context))
    }

    @Before fun setup() = runBlocking {
        open()
        repository.initialize()
        repository.register("Sari Putri", "081234567890", "sari@example.com", "ReceiptPass123", "ReceiptPass123")
    }

    @After fun cleanup() { database.close(); context.deleteDatabase(name) }

    private fun draft() = CheckoutDraft(address = "Jl. Senopati No. 42, Jakarta Selatan", outletId = "OUT-002",
        serviceId = "SVC-003", weightInput = "4.8", fragrance = "Ocean Breeze", hypoallergenic = true,
        clothingNotes = "Pisahkan pakaian putih", promoCode = "NEWCLEAN5K")

    @Test fun receiptKeepsOriginalIdentityPricesAndPaymentAfterEditsReopenAndAccountSwitch() = runBlocking {
        val id = repository.createCheckoutOrder(draft())
        val original = repository.readData().receipts.single()
        assertEquals(id, original.orderId)
        assertTrue(original.isPaid && original.hasValidTotal)
        assertEquals(76800, original.subtotal)
        assertEquals(2000, original.detergent)
        assertEquals(5000, original.discount)
        assertEquals(73800, original.total)
        assertEquals(PaymentMethod.QRIS.name, original.paymentMethod)
        val customer = repository.readData().customer!!
        repository.updateProfile(customer.copy(name = "Nama Baru", address = "Alamat Baru"))
        val dao = database.dao()
        dao.saveServices(dao.services().map { it.copy(name = "Layanan Baru", pricePerKg = 99000) })
        dao.saveOutlets(dao.outlets().map { it.copy(name = "Outlet Baru", address = "Alamat Outlet Baru") })
        database.close(); open(); repository.initialize()
        assertEquals(original, repository.readData().receipts.single())
        repository.register("Budi", "081234567891", "budi@example.com", "BudiPass123", "BudiPass123")
        assertTrue(repository.readData().receipts.isEmpty())
        assertTrue(repository.login("sari@example.com", "ReceiptPass123"))
        assertEquals(original, repository.readData().receipts.single())
    }

    @Test fun onlyPaidCheckoutsHavePaidReceiptsAndManualRecordsDoNotInventPayment() = runBlocking {
        val qris = repository.createCheckoutOrder(draft())
        val bank = repository.createCheckoutOrder(draft().copy(payment = PaymentMethod.VIRTUAL_ACCOUNT))
        try { repository.createCheckoutOrder(draft().copy(payment = PaymentMethod.AT_OUTLET)); fail("Expected unavailable payment") }
        catch (_: IllegalArgumentException) { }
        // Orders saved before pay-at-outlet was removed must stay readable and unpaid.
        val cash = repository.createCheckoutOrder(draft())
        database.openHelper.writableDatabase.execSQL(
            "UPDATE receipts SET paidAt = NULL, paymentMethod = 'AT_OUTLET' WHERE orderId = ?", arrayOf(cash))
        val manual = repository.createOrder("SVC-001", 2.0, "OUT-001")
        val receipts = repository.readData().receipts
        assertEquals(setOf(qris, bank), receipts.filter { it.isPaid }.map { it.orderId }.toSet())
        assertNull(receipts.single { it.orderId == cash }.paidAt)
        assertEquals("Bayar di Outlet", receipts.single { it.orderId == cash }.paymentLabel)
        assertFalse(receipts.any { it.orderId == manual })
        assertEquals(3, receipts.map { it.number }.distinct().size)
    }

    @Test fun failingReceiptInsertRollsBackOrderHistoryAndNotification() = runBlocking {
        val before = repository.readData()
        database.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_receipt BEFORE INSERT ON receipts BEGIN SELECT RAISE(ABORT, 'receipt unavailable'); END")
        try {
            try { repository.createCheckoutOrder(draft()); fail("Expected receipt failure") }
            catch (_: android.database.sqlite.SQLiteException) { }
            assertEquals(before, repository.readData())
        } finally { database.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_receipt") }
    }

    @Test fun failingOutboxInsertRollsBackCompleteCheckout() = runBlocking {
        val before = repository.readData()
        val owner = before.customer!!.id
        val outbox = database.dao().pendingChanges(owner)
        val raw = database.openHelper.writableDatabase
        raw.execSQL("""CREATE TRIGGER reject_sync_entry BEFORE INSERT ON sync_outbox WHEN NEW.entityType = 'NOTIFICATION'
            BEGIN SELECT RAISE(ABORT, 'outbox unavailable'); END""")
        try {
            try {
                repository.createCheckoutOrder(draft())
                fail("Expected outbox failure")
            } catch (_: android.database.sqlite.SQLiteException) {
                assertEquals(before, repository.readData())
                assertEquals(outbox, database.dao().pendingChanges(owner))
            }
        } finally {
            raw.execSQL("DROP TRIGGER reject_sync_entry")
        }
    }

    private fun seedLegacyDatabase(version: Int, seed: (SQLiteDatabase) -> Unit) {
        database.close()
        context.deleteDatabase(name)
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val schema = JSONObject(testContext.assets.open("org.umn.maxwash.data.local.MaxwashDatabase/$version.json")
            .bufferedReader().use { it.readText() }).getJSONObject("database")
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices")
                if (indices != null) for (j in 0 until indices.length()) {
                    old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO outlets VALUES ('OUT-001','MAXWASH Lama','Alamat Lama',1.2,'08:00-21:00')")
            old.execSQL("INSERT INTO services VALUES ('SVC-001','Wash & Fold',7000,24)")
            val password = PasswordHasher.hash("OldPass123")
            old.execSQL("INSERT INTO customers VALUES ('OLD','Data Lama','081234567899','old@example.com','Alamat','','',1,'OUT-001','Member',0,?,?)",
                arrayOf(password.value, password.salt))
            old.execSQL("INSERT INTO orders VALUES ('OLD-ORDER','OLD','SVC-001',2.0,1000,'OUT-001','RECEIVED',14000,86401000)")
            old.execSQL("INSERT INTO status_events VALUES ('OLD-ORDER','RECEIVED',1000)")
            old.execSQL("INSERT INTO notifications VALUES ('OLD-N','OLD-ORDER','Pesanan Dicatat','Data lama',1000,0)")
            old.execSQL("INSERT INTO app_session VALUES (1,'OLD','OUT-001')")
            old.execSQL("INSERT INTO metadata VALUES ('initialized','1')")
            seed(old)
            old.version = version
        }
    }

    @Test fun versionOneMigrationPreservesAccountsOrdersHistoryAndNotificationsWithoutInventingPaidReceipts() = runBlocking {
        seedLegacyDatabase(1) {}
        open(); repository.initialize()
        val migrated = repository.readData()
        assertEquals("Data Lama", migrated.customer!!.name)
        assertEquals("OLD-ORDER", migrated.orders.single().orderCode)
        assertEquals(14000, migrated.orders.single().total)
        assertEquals(1, migrated.orders.single().history.size)
        assertEquals(1, migrated.notifications.size)
        assertTrue(migrated.receipts.isEmpty())
        repository.logout()
        assertTrue(repository.login("old@example.com", "OldPass123"))
        repository.createCheckoutOrder(CheckoutDraft(address = "Alamat", outletId = "OUT-001", serviceId = "SVC-001", weightInput = "2"))
        assertTrue(repository.readData().receipts.single().isPaid)
        assertEquals(2, repository.readData().orders.size)
    }

    @Test fun versionTwoMigrationRetainsBothOwnersReceiptSnapshotAndOutboxAcrossReopen() = runBlocking {
        seedLegacyDatabase(2) { old ->
            old.execSQL("UPDATE orders SET status = 'PROCESSING' WHERE id = 'OLD-ORDER'")
            old.execSQL("INSERT INTO status_events VALUES ('OLD-ORDER','PROCESSING',1200)")
            old.execSQL("UPDATE notifications SET isRead = 1 WHERE id = 'OLD-N'")
            old.execSQL("""INSERT INTO receipts VALUES ('OLD-ORDER','NT-EXISTING',1000,1100,
                'Nama Outlet Asli','Alamat Outlet Asli','Nama Pada Nota','081111111111','nota@example.com','Alamat Nota',
                'Layanan Asli',2.0,7000,'Lavender','Pisahkan pakaian',14000,0,0,'','QRIS',14000)""")
            val password = PasswordHasher.hash("OtherPass123")
            old.execSQL("""INSERT INTO customers VALUES ('OTHER','Pelanggan Kedua','081234567898','other@example.com',
                'Alamat Kedua','','',1,'OUT-001','Member',0,?,?)""", arrayOf(password.value, password.salt))
            old.execSQL("INSERT INTO orders VALUES ('OTHER-ORDER','OTHER','SVC-001',1.0,1500,'OUT-001','RECEIVED',7000,86401500)")
            old.execSQL("INSERT INTO status_events VALUES ('OTHER-ORDER','RECEIVED',1500)")
            old.execSQL("INSERT INTO notifications VALUES ('OTHER-N','OTHER-ORDER','Pesanan Dicatat','Data lain',1500,0)")
        }
        open()
        repository.initialize()
        val data = repository.readData()
        assertEquals(AccountRole.CUSTOMER, data.customer?.role)
        assertTrue(database.dao().operatorOrders("OLD").isEmpty())
        val order = data.orders.single()
        val receipt = data.receipts.single()
        assertEquals("OLD-ORDER", order.orderCode)
        assertEquals(order.id, UUID.fromString(order.id).toString())
        assertEquals(listOf(LaundryStatus.RECEIVED, LaundryStatus.PROCESSING), order.history.map { it.status })
        assertEquals("Alamat Nota", order.pickupAddress)
        assertNull(order.pickupStartsAt)
        assertNull(order.pickupLat)
        assertEquals(PaymentStatus.PAID, order.paymentStatus)
        assertEquals(order.id, receipt.orderId)
        assertEquals("NT-EXISTING", receipt.number)
        assertEquals("Nama Pada Nota", receipt.customerName)
        assertEquals("Layanan Asli", receipt.serviceName)
        assertEquals(1100L, receipt.paidAt)
        assertEquals(14000, receipt.total)
        assertEquals(order.id, data.notifications.single().orderId)
        assertTrue(data.notifications.single().isRead)

        val dao = database.dao()
        val migrated = dao.customerWithOrders("OLD")!!.orders.single()
        assertEquals(SyncState.PENDING, migrated.order.sync.syncState)
        assertEquals(1200L, migrated.order.sync.updatedAt)
        val children = migrated.history.map { it.id to it.sync } +
            migrated.receipts.map { it.id to it.sync } + migrated.notifications.map { it.id to it.sync }
        for ((id, sync) in children) {
            assertEquals(id, UUID.fromString(id).toString())
            assertEquals("OLD", sync.userId)
            assertEquals(SyncState.PENDING, sync.syncState)
            assertFalse(sync.isDeleted)
        }
        val outbox = dao.pendingChanges("OLD")
        assertEquals(listOf("PROFILE", "ORDER", "STATUS_HISTORY", "STATUS_HISTORY", "RECEIPT", "NOTIFICATION"),
            outbox.map { it.entityType })
        val profile = JSONObject(outbox.first().payloadJson)
        assertFalse(profile.has("passwordHash"))
        assertFalse(profile.has("passwordSalt"))
        assertEquals("OLD", profile.getString("userId"))
        assertEquals(4, dao.pendingChanges("OTHER").size)
        database.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }

        database.close()
        open()
        assertEquals(data, repository.readData())
        assertEquals(outbox, database.dao().pendingChanges("OLD"))
        repository.logout()
        assertTrue(repository.login("other@example.com", "OtherPass123"))
        val other = repository.readData()
        assertEquals("OTHER-ORDER", other.orders.single().orderCode)
        assertEquals(PaymentStatus.UNKNOWN, other.orders.single().paymentStatus)
        assertTrue(other.receipts.isEmpty())
    }
}
