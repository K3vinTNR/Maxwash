package org.umn.maxwash

import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import java.io.File
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.OperatorOrderDetails
import org.umn.maxwash.data.OperatorSummary
import org.umn.maxwash.data.OutletTransactions
import org.umn.maxwash.data.PaymentStatus
import org.umn.maxwash.data.auth.AccountProfile
import org.umn.maxwash.data.auth.AccountSession
import org.umn.maxwash.data.remote.OperatorOrderDto
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class OperatorFlowTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TestMaxwashApplication
    private val compose = createAndroidComposeRule<MainActivity>()
    private val uid = UUID.randomUUID().toString()
    private val created = System.currentTimeMillis()
    private val row = OperatorOrderDto(UUID.randomUUID().toString(), "MW-OPERATOR-UJI", "SVC-001", "OUT-001",
        "RECEIVED", created, created + 60_000, created + 120_000, null, false, 5)
    private val writes = AtomicInteger()

    @get:Rule val rules = RuleChain.outerRule(object : ExternalResource() {
        override fun before() = runBlocking {
            app.database.clearAllTables()
            app.repository.initialize()
            app.repository.accountCache.activate(AccountSession(uid, "operator@example.com", true, "access", "refresh", Long.MAX_VALUE),
                AccountProfile(uid, "Operator Uji", "081234567888", "", "", "", true, "OUT-001", 0, AccountRole.OPERATOR))
            app.repository.operatorOrders.save(uid, listOf(row))
            app.repository.operatorOrders.markLoaded(uid)
            app.repository.operatorOrders.saveSummary(uid, OperatorSummary(65,
                listOf(OutletTransactions("Cabang A", 50), OutletTransactions("Cabang B", 50))))
            app.syncStatus.value = SyncStatus(SyncStage.OFFLINE)
            app.advanceOperatorForTest = { owner, id, status ->
                assertEquals(uid, owner)
                assertEquals(row.id, id)
                assertEquals(LaundryStatus.RECEIVED, status)
                writes.incrementAndGet()
                row.copy(status = "PROCESSING", pickedUpAt = created, syncVersion = 6)
            }
        }

        override fun after() {
            app.syncStatus.value = null
            app.advanceOperatorForTest = { _, _, _ -> error("Operator test response was not configured.") }
            app.operatorDetailsForTest = { _, _ -> error("Operator details test response was not configured.") }
        }
    }).around(compose)

    @Test fun operatorProfileShowsIdentityWithoutCustomerPreferences() {
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("operator_stage_summary").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("header_profile").performClick()
        compose.onNodeWithText("PROFIL OPERATOR").assertIsDisplayed()
        compose.onNodeWithText("Data Diri").assertIsDisplayed()
        compose.onNodeWithText("Preferensi Layanan").assertDoesNotExist()
        compose.onNodeWithText("Outlet Langganan").assertDoesNotExist()
        compose.onNodeWithTag("save_preferences").assertDoesNotExist()
        compose.onNodeWithTag("logout").assertExists()
        compose.onNodeWithTag("edit_profile").performClick()
        compose.onNodeWithText("Edit data diri").assertIsDisplayed()
    }

    @Test fun operatorOpensStageSummaryAboveMetricsAndConfirmsOneServerTransition() {
        val action = "operator_advance_${row.id}"
        compose.waitUntil(20_000) { compose.onAllNodesWithText("100").fetchSemanticsNodes().isNotEmpty() }
        val stages = compose.onNodeWithTag("operator_stage_summary").fetchSemanticsNode().boundsInRoot
        val transactions = compose.onNodeWithTag("operator_transactions_card").fetchSemanticsNode().boundsInRoot
        val customers = compose.onNodeWithTag("operator_customers_card").fetchSemanticsNode().boundsInRoot
        assertTrue(stages.bottom <= transactions.top && transactions.bottom <= customers.top)
        compose.onNodeWithText("Baru").assertExists()
        compose.onNodeWithText("Diproses").assertExists()
        compose.onNodeWithText("Siap diambil").assertExists()
        compose.onNodeWithText("Riwayat").assertExists()
        compose.onNodeWithTag("operator_transaction_total").assertTextEquals("100")
        compose.onNodeWithText("Transaksi Cabang A").assertExists()
        compose.onNodeWithText("Transaksi Cabang B").assertExists()
        compose.onAllNodesWithText("50").assertCountEquals(2)
        compose.onNodeWithTag("operator_customer_total").assertTextEquals("65")
        compose.onNodeWithTag("operator_search").assertDoesNotExist()
        compose.onNodeWithText("Pesanan aktif", substring = true).assertDoesNotExist()
        compose.onNodeWithText(row.orderCode).assertDoesNotExist()
        compose.onNodeWithTag("operator_filter_NEW").performClick()
        assertMetricsHidden()
        compose.onNodeWithTag("operator_orders").performScrollToNode(hasTestTag(action))
        compose.onNodeWithTag("home_greeting").assertDoesNotExist()
        compose.onNodeWithTag("nav_orders").assertDoesNotExist()
        compose.onNodeWithTag(action).assertIsNotEnabled()
        compose.onNodeWithTag("sync_status").assertExists()
        assertEquals(0, writes.get())
        compose.runOnIdle { app.syncStatus.value = SyncStatus(SyncStage.SYNCED) }
        compose.onNodeWithTag("sync_status").assertDoesNotExist()
        compose.onNodeWithTag(action).performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithTag("sheet_close").performClick()
        assertEquals(0, writes.get())
        compose.onNodeWithTag(action).performScrollTo().performClick()
        if (InstrumentationRegistry.getArguments().getString("captureSheets") == "true") {
            compose.waitForIdle()
            val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(app.getExternalFilesDir("screenshots"), "status-operator.png").outputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            image.recycle()
        }
        compose.onNodeWithTag("operator_confirm").performClick()
        compose.waitUntil(20_000) {
            runBlocking { app.repository.operatorOrders.order(uid, row.id).status == LaundryStatus.PROCESSING }
        }
        val result = runBlocking { app.repository.operatorOrders.order(uid, row.id) }
        assertEquals(LaundryStatus.PROCESSING, result.status)
        compose.onNodeWithTag("operator_orders").performScrollToIndex(0)
        compose.onNodeWithTag("operator_refresh").assertIsEnabled()
        compose.onNodeWithTag("operator_filter_WORK").performClick()
        assertMetricsHidden()
        compose.onNodeWithTag("operator_orders").performScrollToNode(hasText("Tandai selesai diproses"))
        compose.onNodeWithText("Tandai selesai diproses").assertExists()
        assertEquals(1, writes.get())
    }

    @Test fun historyShowsOnlyClosedOrdersAndOpensTheirDetails() {
        val processing = row.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2408",
            status = "PROCESSING", pickedUpAt = created, syncVersion = 7, createdAt = created - 1000)
        val ready = processing.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2407",
            status = "READY", syncVersion = 8, createdAt = created - 2000)
        val done = ready.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2406",
            status = "COLLECTED", syncVersion = 9, createdAt = created - 3000)
        val cancelled = row.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2405",
            isCancelled = true, syncVersion = 10, createdAt = created - 4000)
        val awaitingPacking = processing.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2404",
            status = "FINISHED", syncVersion = 11)
        runBlocking { app.repository.operatorOrders.save(uid, listOf(processing, ready, done, cancelled, awaitingPacking)) }
        app.operatorDetailsForTest = { owner, id ->
            assertEquals(uid, owner)
            when (id) {
                done.id -> OperatorOrderDetails("Pelanggan Selesai", 27000,
                    "Cuci Kering Lipat", 3.5, PaymentStatus.PAID)
                cancelled.id -> OperatorOrderDetails("Pelanggan Batal", 14000,
                    "Cuci Setrika", 2.0, PaymentStatus.UNPAID)
                else -> error("Only history orders have details.")
            }
        }
        app.syncStatus.value = SyncStatus(SyncStage.SYNCED)
        compose.waitUntil(20_000) { compose.onAllNodesWithText("100").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("sync_status").assertDoesNotExist()
        if (InstrumentationRegistry.getArguments().getString("captureOperator") == "true") {
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(app.getExternalFilesDir("screenshots"), "operator.png").outputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        compose.onNodeWithTag("operator_filter_HISTORY").performClick().assertIsSelected()
        assertMetricsHidden()
        compose.onNodeWithText("Riwayat (2)").assertExists()
        compose.onNodeWithTag("operator_search").assertDoesNotExist()
        listOf(row, processing, ready, awaitingPacking).forEach { active ->
            compose.onNodeWithText(active.orderCode).assertDoesNotExist()
        }
        val doneDetails = "operator_details_${done.id}"
        compose.onNodeWithTag("operator_orders").performScrollToNode(hasTestTag(doneDetails))
        compose.onNodeWithText(done.orderCode).assertExists()
        compose.onNodeWithTag("operator_advance_${done.id}").assertDoesNotExist()
        compose.onNodeWithTag(doneDetails).performClick()
        assertDetails("Pelanggan Selesai", "Cuci Kering Lipat", "3,5 kg", LaundryStatus.COLLECTED.label, "Rp 27.000 (Lunas)")
        val cancelledDetails = "operator_details_${cancelled.id}"
        compose.onNodeWithTag("operator_orders").performScrollToNode(hasTestTag(cancelledDetails))
        compose.onNodeWithTag(cancelledDetails).performClick()
        assertDetails("Pelanggan Batal", "Cuci Setrika", "2 kg", "Dibatalkan", "Rp 14.000 (Belum lunas)")
        compose.onNodeWithTag("operator_orders").performScrollToIndex(0)
        compose.onNodeWithTag("operator_filter_READY").performClick()
        assertMetricsHidden()
        compose.onNodeWithText("Siap diambil (1)").assertExists()
        compose.onNodeWithText("Lihat semua").assertDoesNotExist()
        compose.onNodeWithTag("operator_orders").performScrollToNode(hasText(ready.orderCode))
        compose.onNodeWithText(ready.orderCode).assertExists()
        compose.onNodeWithTag("operator_details_${ready.id}").assertDoesNotExist()
        compose.onNodeWithText(row.orderCode).assertDoesNotExist()
        compose.onNodeWithTag("operator_orders").performScrollToNode(hasTestTag("operator_close_orders"))
        compose.onNodeWithTag("operator_close_orders").performClick()
        compose.onNodeWithTag("operator_stage_summary").assertIsDisplayed()
        compose.onNodeWithTag("operator_transaction_total").assertTextEquals("100")
        compose.onNodeWithTag("operator_customer_total").assertTextEquals("65")
        compose.onNodeWithText("Riwayat (2)").assertDoesNotExist()
    }

    private fun assertDetails(customer: String, service: String, weight: String, status: String, price: String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithText(customer).fetchSemanticsNodes().isNotEmpty() }
        val sheet = hasAnyAncestor(hasTestTag("operator_detail_fields"))
        compose.onNode(hasText("Nama pelanggan") and sheet).assertExists()
        compose.onNode(hasText(service) and sheet).assertExists()
        compose.onNode(hasText(weight) and sheet).assertExists()
        compose.onNode(hasText(status) and sheet).assertExists()
        compose.onNode(hasText(price) and sheet).assertExists()
        compose.onNodeWithTag("sheet_close").performClick()
    }

    private fun assertMetricsHidden() {
        compose.onNodeWithTag("operator_transactions_card").assertDoesNotExist()
        compose.onNodeWithTag("operator_customers_card").assertDoesNotExist()
    }
}
