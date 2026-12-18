package org.umn.maxwash

import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.umn.maxwash.data.TomTomAddressLocator
import org.umn.maxwash.data.TomTomClient
import org.umn.maxwash.data.CheckoutDraft
import org.umn.maxwash.data.Outlet
import org.umn.maxwash.data.MapHttpResponse
import org.umn.maxwash.data.MapPoint
import org.umn.maxwash.ui.screens.PickupMap
import org.umn.maxwash.ui.PickupLocationUiState
import org.umn.maxwash.ui.screens.PickupScreen
import org.umn.maxwash.ui.theme.WashBackground
import org.umn.maxwash.ui.theme.MaxwashTheme
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Optional live integration check: requires internet and an enabled TomTom API key. */
@RunWith(AndroidJUnit4::class)
class PickupMapNetworkTest {
    // MainActivity is present in both debug and release APKs.
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread { compose.activity.setContent(content = content) }
    }

    @Test fun failedTileDoesNotCoverWorkingMapAndRetryRecovers() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TestMaxwashApplication
        val png = java.io.ByteArrayOutputStream().use { bytes ->
            android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bytes)
            bytes.toByteArray()
        }
        val recovered = AtomicBoolean(false)
        val previous = app.mapClient
        try {
            app.mapClient = TomTomClient("fixture") { url, _ ->
                val column = url.substringBefore('?').substringBeforeLast('/').substringAfterLast('/').toInt()
                if (!recovered.get() && column % 2 == 0) MapHttpResponse(503, "text/plain", byteArrayOf())
                else MapHttpResponse(200, "image/png", png)
            }
            show {
                MaxwashTheme {
                    PickupMap("", null, {}, savedPoint = MapPoint(-6.1779722, 106.6321389))
                }
            }
            compose.waitUntil(30_000) {
                compose.onAllNodesWithTag("pickup_map_retry").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("pickup_map_placeholder").assertDoesNotExist()
            recovered.set(true)
            compose.onNodeWithTag("pickup_map_retry").performClick()
            compose.waitUntil(30_000) {
                compose.onAllNodesWithTag("pickup_map_placeholder").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("pickup_map_retry").assertDoesNotExist()
        } finally {
            app.mapClient = previous
        }
    }

    @Test fun addressResolvesAndRealMapTilesRender() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as TestMaxwashApplication
        app.mapClient = app.installedMapClient
        org.junit.Assert.assertTrue("Installed APK has no TomTom key", app.mapClient.isConfigured)
        val realLocator = TomTomAddressLocator(app.mapClient)
        app.mapLookup = { realLocator.locate(it, MapPoint(-6.1779722, 106.6321389)) }
        show {
            MaxwashTheme {
                Surface(Modifier.safeDrawingPadding(), color = WashBackground) {
                    val outlet = Outlet("OUT-001", "MAXWASH Sukamulya",
                        "Jl. Sukamulya 4, Kota Tangerang", 1.2, "08:00–21:00")
                    PickupScreen(
                        CheckoutDraft(address = "Jl. Senopati No. 42, Kebayoran Baru, Jakarta Selatan", outletId = outlet.id),
                        listOf(outlet), onChange = {}, onContinue = {}, feedback = {},
                        locationState = PickupLocationUiState(), onLocate = {}, onCancelLocation = {}, onClearLocation = {}
                    )
                }
            }
        }
        compose.waitUntil(25_000) {
            compose.onAllNodesWithTag("route_distance").fetchSemanticsNodes().isNotEmpty()
        }
        val tilesLoaded = AtomicBoolean(false)
        var webView: WebView? = null
        onView(isAssignableFrom(WebView::class.java)).check { view, error ->
            if (error != null) throw error
            webView = view as WebView
            org.junit.Assert.assertTrue(view.width > 0 && view.height > 0)
        }
        try { compose.waitUntil(40_000) {
            instrumentation.runOnMainSync {
                webView!!.evaluateJavascript(
                    "window.maxwashMapState === 'ready' && document.getElementById('map').clientWidth > 0 && document.getElementById('map').clientHeight > 0 && Array.from(document.images).some(i => i.src.includes('api.tomtom.com/maps/orbis/display/raster/tile/') && !i.src.includes('/tile/0/0/0?') && i.complete && i.naturalWidth > 0) && document.querySelectorAll('.pickup-pin').length === 2 && document.querySelector('.outlet-pin').textContent === 'B' && overlays.getLayers().some(l => l instanceof L.Marker && l.getLatLng().equals([-6.1779722,106.6321389])) && document.querySelector('.road-route') !== null && document.getElementById('credits') !== null") {
                    if (it == "true") tilesLoaded.set(true)
                }
            }
            tilesLoaded.get()
        } } finally {
            if (tilesLoaded.get()) compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Memuat peta…").fetchSemanticsNodes().isEmpty()
            }
            val snapshot = File(app.getExternalFilesDir("screenshots"), "pickup-tomtom-page.txt")
            snapshot.parentFile!!.mkdirs()
            val done = CountDownLatch(1)
            instrumentation.runOnMainSync {
                webView!!.evaluateJavascript("JSON.stringify({url:location.href,title:document.title,body:document.body.innerText,width:innerWidth,height:innerHeight,mapWidth:document.getElementById('map').clientWidth,mapHeight:document.getElementById('map').clientHeight,images:Array.from(document.images).map(i=>({src:i.src,loaded:i.complete,width:i.naturalWidth}))})") {
                    snapshot.writeText(it)
                    done.countDown()
                }
            }
            done.await(3, TimeUnit.SECONDS)
            val file = File(app.getExternalFilesDir("screenshots"), "pickup-tomtom-map.png")
            file.parentFile!!.mkdirs()
            instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
                file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        compose.onNodeWithText("Peta belum dapat dimuat").assertDoesNotExist()
    }
}
