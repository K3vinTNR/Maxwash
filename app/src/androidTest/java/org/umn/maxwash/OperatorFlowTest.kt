package org.umn.maxwash

import androidx.compose.ui.test.*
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
        assertEquals(0, writes.get())
        compose.runOnIdle { app.syncStatus.value = SyncStatus(SyncStage.SYNCED) }
        compose.onNodeWithTag(action).assertIsEnabled().performClick()
        compose.onNodeWithTag("operator_confirm").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Sedang Diproses").fetchSemanticsNodes().isNotEmpty() }
        val result = runBlocking { app.repository.operatorOrders.order(uid, row.id) }
        assertEquals(LaundryStatus.PROCESSING, result.status)
        assertEquals(1, writes.get())
    }
}
