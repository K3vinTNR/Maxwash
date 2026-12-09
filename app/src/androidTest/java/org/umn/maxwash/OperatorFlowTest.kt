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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.LaundryStatus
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
        }
    }).around(compose)

    @Test fun operatorOpensItsOwnQueueKeepsOfflineReadAndConfirmsOneServerTransition() {
        val action = "operator_advance_${row.id}"
        compose.waitUntil(20_000) { compose.onAllNodesWithTag(action).fetchSemanticsNodes().isNotEmpty() }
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
            compose.onAllNodesWithText("Sedang Diproses", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val result = runBlocking { app.repository.operatorOrders.order(uid, row.id) }
        assertEquals(LaundryStatus.PROCESSING, result.status)
        compose.onNodeWithTag("operator_orders").performScrollToIndex(0)
        compose.onNodeWithTag("operator_refresh").assertIsEnabled()
        compose.onNodeWithText("Tandai selesai diproses").assertExists()
        assertEquals(1, writes.get())
    }

    @Test fun stageFiltersSearchAndCompletedOrders() {
        val processing = row.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2408",
            status = "PROCESSING", pickedUpAt = created, syncVersion = 7, createdAt = created - 1000)
        val ready = processing.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2407",
            status = "READY", syncVersion = 8, createdAt = created - 2000)
        val done = ready.copy(id = UUID.randomUUID().toString(), orderCode = "MW-2406",
            status = "COLLECTED", syncVersion = 9, createdAt = created - 3000)
        runBlocking { app.repository.operatorOrders.save(uid, listOf(processing, ready, done)) }
        app.syncStatus.value = SyncStatus(SyncStage.SYNCED)
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Pesanan aktif (3)").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("sync_status").assertDoesNotExist()
        if (InstrumentationRegistry.getArguments().getString("captureOperator") == "true") {
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(app.getExternalFilesDir("screenshots"), "operator.png").outputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        compose.onNodeWithTag("operator_filter_READY").performClick()
        compose.onNodeWithText(ready.orderCode).assertExists()
        compose.onNodeWithText(row.orderCode).assertDoesNotExist()
        compose.onNodeWithTag("operator_scope").performClick()
        compose.onNodeWithTag("operator_scope").performClick()
        compose.onNodeWithTag("operator_search").performTextInput("2406")
        compose.onNodeWithText(done.orderCode).assertExists()
        compose.onNodeWithTag("operator_advance_${done.id}").assertDoesNotExist()
    }
}
