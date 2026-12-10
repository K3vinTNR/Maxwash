package org.umn.maxwash

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import org.umn.maxwash.data.remote.NotificationDto
import org.umn.maxwash.nativefeatures.OrderWatchService
import java.util.UUID
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.umn.maxwash.data.CheckoutDraft
import org.umn.maxwash.ui.components.rupiah
import org.umn.maxwash.nativefeatures.OrderChannelId
import org.umn.maxwash.nativefeatures.orderNotificationsEnabled

@RunWith(AndroidJUnit4::class)
class NativeOrderFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as TestMaxwashApplication
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule val setup = RuleChain.outerRule(object : ExternalResource() {
        override fun before() = runBlocking {
            app.database.clearAllTables()
            app.repository.initialize()
            app.repository.register("Pelanggan Uji", "081234567888", "native@example.com", "NativePass123", "NativePass123")
        }
    }).around(compose)

    @Test fun notificationReminderRespectsDevicePermissionAndCanBeDeferred() {
        await("home_greeting")
        val enabled = orderNotificationsEnabled(app) && requireNotNull(app.getSystemService(NotificationManager::class.java))
            .getNotificationChannel(OrderChannelId).importance >= NotificationManager.IMPORTANCE_HIGH
        val reminder = compose.onNodeWithTag("home_notification_reminder")
        if (enabled) {
            reminder.assertDoesNotExist()
        } else {
            reminder.assertIsDisplayed()
            compose.onNodeWithTag("home_enable_notifications").assertHasClickAction()
            captureScreen("izin-notifikasi")
            compose.onNodeWithTag("home_defer_notifications").performClick()
            reminder.assertDoesNotExist()
            compose.activityRule.scenario.recreate()
            await("home_greeting")
            reminder.assertDoesNotExist()
        }
        compose.onNodeWithTag("nav_profile").performClick()
        await("profile_notifications")
        val action = compose.onNodeWithTag("profile_enable_notifications")
        if (enabled) action.assertDoesNotExist() else action.performScrollTo().assertHasClickAction()
        compose.onNodeWithTag("profile_notifications").performScrollTo().assertIsOn().performClick()
        action.assertDoesNotExist()
    }

    @Test fun estimateCarriesIntoCheckoutWithManualAddress() {
        await("home_greeting")
        compose.onNodeWithTag("home_menu_Cek_Tarif").performScrollTo().performClick()
        await("rates_weight")
        captureScreen("cek-tarif")
        val service = runBlocking { app.repository.readData().services.first { it.id == "SVC-003" } }
        compose.onNodeWithTag("rate_${service.id}").performScrollTo().performClick()
        compose.onNodeWithTag("rates_weight").performScrollTo().performTextReplacement("101")
        compose.onNodeWithTag("rates_continue").assertIsNotEnabled()
        compose.onNodeWithTag("rates_weight").performTextReplacement("2,5")
        compose.onNodeWithContentDescription("Tambah satu kilogram").performClick()
        compose.onNodeWithTag("rates_weight").assertTextContains("3,5")
        compose.onNodeWithContentDescription("Kurangi satu kilogram").performClick()
        val total = CheckoutDraft(weightInput = "2,5").quote(service).total
        compose.onNodeWithTag("rates_total").assertTextEquals(rupiah(total))
        compose.onNodeWithTag("rates_continue").performClick()
        await("pickup_screen")
        compose.onNodeWithTag("pickup_edit_address").performScrollTo().performClick()
        await("pickup_address_input")
        compose.onNodeWithTag("pickup_address_save").assertIsNotEnabled()
        captureScreen("alamat-penjemputan")
        compose.onNodeWithTag("pickup_address_input").performTextReplacement("  Jalan Melati No. 5  ")
        compose.onNodeWithTag("pickup_notes_input").performTextReplacement("Pagar biru")
        compose.onNodeWithTag("pickup_address_save").performScrollTo().performClick()
        compose.onNodeWithTag("pickup_address").assertTextEquals("Jalan Melati No. 5")
        compose.onNodeWithTag("pickup_edit_address").performScrollTo().performClick()
        compose.onNodeWithTag("pickup_notes_input").assertTextContains("Pagar biru")
        compose.onNodeWithTag("pickup_address_input").performTextReplacement("Jangan disimpan")
        compose.onNodeWithContentDescription("Tutup tanpa menyimpan").performScrollTo().performClick()
        compose.onNodeWithTag("pickup_address").assertTextEquals("Jalan Melati No. 5")
        compose.onNodeWithTag("pickup_continue").performClick()
        await("choose_service_screen")
        compose.onNodeWithTag("checkout_service_${service.id}").assertIsSelected()
        compose.onNodeWithTag("checkout_weight").assertTextContains("2,5")
    }

    @Test fun profileAndCheckoutSheetsSaveAndDismiss() {
        await("home_greeting")
        fun node(tag: String) = compose.onNodeWithTag(tag)
        fun tap(tag: String) = node(tag).performScrollTo().performClick()
        node("header_profile").performClick()
        await("edit_profile")
        tap("edit_profile")
        captureScreen("edit-profil")
        node("edit_address").performTextReplacement("Jalan Melati 12")
        tap("edit_save")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("edit_save").fetchSemanticsNodes().isEmpty() }
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Data diri diperbarui").fetchSemanticsNodes().isEmpty() }
        tap("profile_fragrance")
        compose.onNodeWithText("Ocean Breeze").performScrollTo().performClick()
        node("profile_fragrance").assertTextContains("Ocean Breeze")
        tap("change_profile_outlet")
        await("profile_outlet_OUT-002")
        tap("sheet_close")
        compose.onNodeWithTag("nav_home").performClick()
        await("home_greeting")
        compose.onNodeWithText("Info").performScrollTo().performClick()
        tap("promo_info_close")
        tap("home_menu_Layanan")
        await("pickup_screen")
        tap("pickup_schedule")
        captureScreen("jadwal-penjemputan")
        tap("pickup_slot_2_1")
        tap("pickup_schedule")
        node("pickup_slot_2_1").assertIsSelected()
        tap("sheet_close")
        tap("pickup_outlet")
        captureScreen("pilih-outlet")
        tap("pickup_outlet_OUT-002")
        node("pickup_continue").assertIsEnabled().performClick()
        await("choose_service_screen")
        node("checkout_weight").performScrollTo().performTextReplacement("3")
        node("service_continue").performClick()
        await("confirm_payment_screen")
        tap("payment_edit_promo")
        node("payment_promo_input").performTextReplacement("SALAH")
        node("payment_promo_save").assertIsNotEnabled()
        node("payment_promo_input").performTextReplacement("NEWCLEAN5K")
        tap("payment_promo_save")
        tap("payment_edit_promo")
        node("payment_promo_input").assertTextContains("NEWCLEAN5K")
        captureScreen("kode-promo")
        tap("sheet_close")
    }

    @Test fun editScheduleAndCancelSheetsRequireExplicitConfirmation() {
        await("home_greeting")
        runBlocking {
            app.repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Melati 12", outletId = "OUT-001",
                serviceId = "SVC-001", weightInput = "2"))
        }
        await("home_track")
        fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
        tap("home_track")
        await("detail_edit_order")
        tap("detail_edit_order")
        await("edit_order_schedule")
        tap("edit_order_schedule")
        tap("edit_order_schedule_0")
        compose.onNodeWithTag("save_order_edit").performClick()
        await("detail_cancel_order")
        tap("detail_cancel_order")
        captureScreen("batalkan-pesanan")
        tap("sheet_close")
        assertFalse(runBlocking { app.repository.readData().orders.single().isCancelled })
        tap("detail_cancel_order")
        tap("confirm_cancel_order")
        compose.waitUntil(10_000) { runBlocking { app.repository.readData().orders.single().isCancelled } }
    }

    @Test fun ordersTracksActiveOnlyAndHistoryKeepsCancelledOrders() {
        await("home_greeting")
        fun node(tag: String) = compose.onNodeWithTag(tag)
        fun tap(tag: String) = node(tag).performClick()
        tap("nav_orders")
        await("active_orders_empty")
        compose.onNodeWithText("Belum ada pesanan").assertIsDisplayed()
        node("orders_list").assertDoesNotExist()
        captureScreen("pesanan-kosong")
        val (latest, older) = runBlocking {
            val draft = CheckoutDraft(address = "Jalan Melati 12", outletId = "OUT-001", serviceId = "SVC-001", weightInput = "2")
            app.repository.createCheckoutOrder(draft)
            app.repository.createCheckoutOrder(draft.copy(serviceId = "SVC-002", weightInput = "3"))
            app.repository.readData().orders
        }
        await("switch_order")
        node("detail_id").assertTextEquals("#${latest.orderCode}")
        captureScreen("pesanan-aktif")
        tap("switch_order")
        node("track_${latest.id}").assertIsSelected()
        captureScreen("pilih-pesanan")
        tap("track_${older.id}")
        node("detail_id").assertTextEquals("#${older.orderCode}")
        compose.activityRule.scenario.recreate()
        await("detail_id")
        node("detail_id").assertTextEquals("#${older.orderCode}")
        node("detail_cancel_order").performScrollTo().performClick()
        tap("confirm_cancel_order")
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("detail_id") and hasText("#${latest.orderCode}")).fetchSemanticsNodes().isNotEmpty()
        }
        node("switch_order").assertDoesNotExist()
        runBlocking { app.repository.cancelOrder(latest.id) }
        await("active_orders_empty")
        tap("nav_history")
        await("orders_list")
        node("order_search").assertExists()
        captureScreen("riwayat-pesanan")
        node("orders_list").performScrollToNode(hasTestTag("order_${older.id}"))
        tap("order_${older.id}")
        node("detail_status").assertTextEquals("Pesanan Dibatalkan")
        tap("nav_orders")
        await("active_orders_empty")
        tap("nav_history")
        await("orders_list")
        tap("nav_home")
        compose.onNodeWithText("Semua Pesanan").performScrollTo().performClick()
        await("orders_list")
    }

    private fun captureScreen(name: String) {
        val args = InstrumentationRegistry.getArguments()
        if (args.getString("captureRates") != "true" && args.getString("captureSheets") != "true" &&
            args.getString("captureOrders") != "true") return
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        val image = if (args.getString("captureOrders") == "true" && name != "pilih-pesanan") {
            compose.onRoot().captureToImage().asAndroidBitmap()
        } else {
            instrumentation.uiAutomation.takeScreenshot()
        }
        java.io.File(app.getExternalFilesDir("screenshots"), "$name.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        image.recycle()
    }

    @Test fun deniedAndBlockedLocationOffersSettingsAndManualCheckout() {
        await("home_greeting")
        compose.onNodeWithTag("home_menu_Layanan").performScrollTo().performClick()
        await("pickup_screen")

        // Exercise Android's denial states independently of the vendor permission dialog layout.
        setLocationPermissionFlags("user-set")
        compose.activityRule.scenario.recreate()
        await("pickup_location_feedback")
        compose.onNodeWithTag("pickup_use_location").assertTextEquals("Gunakan lokasi saya")

        setLocationPermissionFlags("user-set user-fixed")
        compose.onNodeWithTag("pickup_use_location").performScrollTo().performClick()
        compose.onNodeWithTag("pickup_request_location").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("pickup_use_location") and hasText("Buka pengaturan izin lokasi"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("pickup_edit_address").performScrollTo().performClick()
        compose.onNodeWithTag("pickup_address_input").performTextInput("Jalan Manual Nomor 10")
        closeSoftKeyboard()
        compose.onNodeWithTag("pickup_address_save").performClick()
        compose.onNodeWithTag("pickup_continue").assertIsEnabled()
    }

    private fun setLocationPermissionFlags(flags: String) {
        for (permission in listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) {
            val result = instrumentation.uiAutomation.executeShellCommand(
                "pm set-permission-flags ${app.packageName} $permission $flags")
            ParcelFileDescriptor.AutoCloseInputStream(result).use { it.readBytes() }
        }
    }

    @Test fun deviceFixKeepsARealAddressRequiredAndContinuesOffline() {
        // The emulator's location is supplied by its geo fix command before this test.
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        await("home_greeting")
        compose.onNodeWithTag("home_menu_Layanan").performScrollTo().performClick()
        await("pickup_screen")
        compose.onNodeWithTag("pickup_continue").assertIsNotEnabled()
        compose.onNodeWithTag("pickup_use_location").performScrollTo().performClick()
        await("pickup_device_point", 35_000)
        compose.onNodeWithTag("pickup_address_save").assertIsNotEnabled()
        compose.onNodeWithTag("pickup_address_input").performTextInput("Jalan Penjemputan Nomor 12")
        closeSoftKeyboard()
        compose.onNodeWithTag("pickup_address_save").performClick()
        compose.onNodeWithTag("pickup_location_feedback").assertTextEquals("Titik perangkat dipakai untuk penjemputan.")
        compose.onNodeWithTag("pickup_continue").assertIsEnabled().performClick()
        await("choose_service_screen")
    }

    @SdkSuppress(minSdkVersion = 33)
    @Test fun checkoutPostsOneSystemAlertAndItsPendingIntentOpensTheOrder() {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        await("home_greeting")
        val (order, notice) = runBlocking {
            app.repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Notifikasi", outletId = "OUT-001",
                serviceId = "SVC-001", weightInput = "2"))
            val data = app.repository.readData()
            data.orders.single() to data.notifications.single()
        }
        val manager = app.getSystemService(NotificationManager::class.java)!!
        compose.waitUntil(20_000) { manager.activeNotifications.count { it.tag?.endsWith(":${notice.id}") == true } == 1 }
        val alert = manager.activeNotifications.single { it.tag?.endsWith(":${notice.id}") == true }
        assertEquals(OrderChannelId, alert.notification.channelId)
        requireNotNull(alert.notification.contentIntent).send()
        await("detail_id")
        compose.onNodeWithTag("detail_id").assertTextEquals("#${order.orderCode}")
        compose.waitUntil(20_000) { runBlocking { app.repository.readData().notifications.single().isRead } }
        compose.activityRule.scenario.recreate()
        await("detail_id")
        compose.onNodeWithTag("detail_id").assertTextEquals("#${order.orderCode}")
    }

    @SdkSuppress(minSdkVersion = 33)
    @Test fun backgroundWatchPostsSyncedStatusAndOpensItsOrder() {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        await("home_greeting")
        val data = runBlocking {
            app.repository.createCheckoutOrder(CheckoutDraft(address = "Jalan Uji", outletId = "OUT-001",
                serviceId = "SVC-001", weightInput = "2"))
            app.repository.readData()
        }
        val uid = requireNotNull(data.customer).id
        val order = data.orders.single()
        val now = System.currentTimeMillis()
        val notice = NotificationDto(UUID.randomUUID().toString(), order.id, uid, UUID.randomUUID().toString(),
            "Sedang Diproses", "Cucian sedang diproses.", now, now, false, "STATUS_CHANGED", 2)
        val manager = app.getSystemService(NotificationManager::class.java)!!
        val service = Intent(app, OrderWatchService::class.java).putExtra("owner", uid)
        val allowUpdate = kotlinx.coroutines.CompletableDeferred<Unit>()
        app.watchForTest = { owner ->
            check(owner == uid)
            allowUpdate.await()
            val store = app.repository.syncStore
            store.page(uid, "notifications", 2) { store.saveNotifications(uid, listOf(notice, notice)) }
            true
        }
        try {
            app.startForegroundService(service)
            compose.waitUntil(10_000) { OrderWatchService.running.value }
            compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            allowUpdate.complete(Unit)
            compose.waitUntil(20_000) { manager.activeNotifications.any { it.tag?.endsWith(notice.id) == true } }
            val alert = manager.activeNotifications.single { it.tag?.endsWith(notice.id) == true }
            assertEquals(OrderChannelId, alert.notification.channelId)
            compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            requireNotNull(alert.notification.contentIntent).send()
            await("detail_id")
            compose.onNodeWithTag("detail_id").assertTextEquals("#${order.orderCode}")
        } finally {
            app.stopService(service)
            app.watchForTest = { false }
        }
    }

    private fun await(tag: String, timeout: Long = 20_000L) = compose.waitUntil(timeout) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}
