package org.umn.maxwash

import android.Manifest
import android.app.NotificationManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.*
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
import org.umn.maxwash.nativefeatures.OrderChannelId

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

    private fun await(tag: String, timeout: Long = 20_000L) = compose.waitUntil(timeout) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }
}
