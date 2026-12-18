package org.umn.maxwash.ui.screens

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.http.SslError
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.umn.maxwash.MaxwashApplication
import org.umn.maxwash.data.FAR_PICKUP_KM
import org.umn.maxwash.data.MAP_DOCUMENT_URL
import org.umn.maxwash.data.RoadRoute
import org.umn.maxwash.data.Outlet
import org.umn.maxwash.data.fixedMapPoint
import org.umn.maxwash.data.sukamulyaPoint
import org.umn.maxwash.data.MapPoint
import org.umn.maxwash.data.TomTomClient
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import org.umn.maxwash.ui.theme.*

private enum class MapLoad { LOADING, READY, PARTIAL, FAILED, UNAUTHORIZED, LIMITED }

private data class Lookup(val point: MapPoint? = null, val loading: Boolean = false)

@Composable
private fun resolvePoint(address: String, saved: MapPoint?, enabled: Boolean, retry: Int,
    near: MapPoint? = null, waiting: Boolean = false): Lookup {
    val locator = (LocalContext.current.applicationContext as MaxwashApplication).addressLocator
    if (saved != null || !enabled || address.isBlank()) return Lookup(saved)
    if (waiting) return Lookup(loading = true)
    var result by remember(address, retry) { mutableStateOf(Lookup(loading = true)) }
    LaunchedEffect(address, retry) { result = Lookup(locator.locate(address.trim(), near)) }
    return result
}

@Composable
fun PickupMap(address: String, outlet: Outlet?, feedback: (String) -> Unit,
    savedPoint: MapPoint? = null, directionTag: String = "pickup_open_map",
    onPickupLocation: ((String, MapPoint) -> Unit)? = null) {
    val context = LocalContext.current
    val tomTom = (context.applicationContext as MaxwashApplication).tomTomClient
    val configured = tomTom.isConfigured
    var retry by remember { mutableIntStateOf(0) }
    val outletAddress = outlet?.address.orEmpty()
    val fixedPoint = outlet?.fixedMapPoint
    val outletLookup = resolvePoint(outletAddress, fixedPoint, configured, retry)
    // Street names repeat across Indonesia, so look near the outlet first.
    val pickup = resolvePoint(address, savedPoint, configured, retry,
        near = outletLookup.point ?: sukamulyaPoint, waiting = outletLookup.loading)
    val start = pickup.point
    val end = outletLookup.point
    val hasDestination = end != null || outletAddress.isNotBlank()
    val savePoint by rememberUpdatedState(onPickupLocation)
    LaunchedEffect(address, start) {
        if (savedPoint == null && start != null) savePoint?.invoke(address.trim(), start)
    }
    val preferShortRoute = fixedPoint != null
    var route by remember(start, end, preferShortRoute, retry) { mutableStateOf<RoadRoute?>(null) }
    var routing by remember(start, end, preferShortRoute, retry) { mutableStateOf(configured && start != null && end != null) }
    LaunchedEffect(start, end, preferShortRoute, retry) {
        if (configured && start != null && end != null) {
            route = if (start == end) RoadRoute(0, emptyList()) else try {
                runInterruptible(Dispatchers.IO) { tomTom.route(start, end, preferShortRoute) }
            } catch (_: IOException) { null }
            routing = false
        }
    }
    val road = route
    val loading = pickup.loading || outletLookup.loading || routing
    var pageLoad by remember(retry) { mutableStateOf(MapLoad.LOADING) }
    val farPickup = start != null && end != null && start.kilometersTo(end) > FAR_PICKUP_KM
    val status = when {
        !configured -> "Petunjuk arah tetap bisa dibuka di Google Maps."
        address.isBlank() && start == null -> "Isi alamat atau gunakan lokasi Anda untuk melihat rute."
        !hasDestination -> "Pilih outlet untuk melihat rute."
        loading -> "Mencari rute ke outlet…"
        start == null -> "Titik jemput belum ditemukan. Periksa alamat atau gunakan lokasi Anda."
        end == null -> "Lokasi outlet belum ditemukan."
        farPickup -> "Titik jemput sangat jauh dari outlet. Periksa kembali alamat, tambahkan kelurahan dan kota, atau gunakan lokasi Anda."
        start == end -> "Titik jemput dan outlet berada di titik peta yang sama."
        road == null -> "Rute jalan belum tersedia. Coba lagi atau buka Google Maps."
        else -> "Perkiraan jarak berkendara. Periksa kedua titik di peta."
    }

    Column(Modifier.fillMaxWidth().testTag("pickup_map_card"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Rute ke outlet", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (road != null) Text(road.distanceLabel, Modifier.testTag("route_distance"),
                style = MaterialTheme.typography.titleLarge, color = WashTeal)
        }
        Box(Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(20.dp)).background(WashSoftBlue)) {
            if (configured && (start != null || end != null || !loading)) key(retry) {
                val script = remember(start, end, road) {
                    // Only validated numbers enter JavaScript. Keep geometry out of URLs.
                    val points = road?.points.orEmpty().joinToString(",") { "[${it.coordinates}]" }
                    val from = start?.let { "[${it.coordinates}]" }
                    val to = end?.let { "[${it.coordinates}]" }
                    "window.showRoute($from,$to,[$points])"
                }
                EmbeddedMap(script, tomTom, Modifier.fillMaxSize().testTag("pickup_map"),
                    onLoad = { pageLoad = it }, feedback = feedback)
            }
            if (!configured || (pageLoad != MapLoad.READY && pageLoad != MapLoad.PARTIAL)) Column(
                Modifier.fillMaxSize().background(WashSoftBlue).testTag("pickup_map_placeholder"),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (configured && pageLoad == MapLoad.LOADING) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = WashTeal, strokeWidth = 3.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("Memuat peta…", color = WashMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    Icon(Icons.Outlined.Map, null, Modifier.size(32.dp), tint = WashTeal)
                    Text(when {
                        !configured -> "Peta belum tersedia"
                        pageLoad == MapLoad.UNAUTHORIZED -> "Akses peta ditolak oleh TomTom"
                        pageLoad == MapLoad.LIMITED -> "Batas permintaan peta tercapai"
                        else -> "Peta belum dapat dimuat"
                    }, style = MaterialTheme.typography.titleSmall)
                    if (configured) Text(when (pageLoad) {
                        MapLoad.UNAUTHORIZED -> "Hubungi pengelola aplikasi untuk memeriksa akses peta."
                        MapLoad.LIMITED -> "Tunggu sebentar, lalu coba lagi."
                        else -> "Periksa koneksi internet, lalu coba lagi."
                    }, style = MaterialTheme.typography.bodySmall, color = WashMuted, modifier = Modifier.padding(12.dp))
                }
            }
        }
        if (pageLoad == MapLoad.PARTIAL) Text("Sebagian peta belum termuat. Ketuk Coba Lagi untuk memuat ulang.",
            style = MaterialTheme.typography.bodySmall, color = WashMuted)
        Text(status, Modifier.testTag("pickup_map_status"), style = MaterialTheme.typography.bodySmall,
            color = if (farPickup && !loading) WashError else WashMuted)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (configured && ((pageLoad != MapLoad.LOADING && pageLoad != MapLoad.READY) ||
                    (!loading && road == null && address.isNotBlank() && hasDestination))) {
                TextButton({ retry++ }, Modifier.testTag("pickup_map_retry")) { Text("Coba Lagi") }
            }
            Spacer(Modifier.weight(1f))
            TextButton({
                val origin = start?.coordinates ?: address.trim()
                val destination = end?.coordinates ?: outletAddress.trim()
                val uri = "https://www.google.com/maps/dir/".toUri().buildUpon()
                    .appendQueryParameter("api", "1")
                    .apply { if (origin.isNotBlank()) appendQueryParameter("origin", origin) }
                    .appendQueryParameter("destination", destination)
                    .appendQueryParameter("travelmode", "driving").build()
                try { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                catch (_: ActivityNotFoundException) { feedback("Aplikasi peta atau browser belum tersedia.") }
            }, Modifier.testTag(directionTag), enabled = hasDestination) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Buka Google Maps")
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled") // Bundled renderer + native TomTom tile requests; no JS bridge.
@Composable
private fun EmbeddedMap(script: String, tomTom: TomTomClient, modifier: Modifier = Modifier,
    onLoad: (MapLoad) -> Unit, feedback: (String) -> Unit) {
    var receivedTiles by remember { mutableStateOf(false) }
    val lastError = remember { AtomicInteger() }
    var documentReady by remember { mutableStateOf(false) }
    val viewReference = remember { arrayOfNulls<WebView>(1) }
    val currentOnLoad by rememberUpdatedState(onLoad)
    val currentFeedback by rememberUpdatedState(feedback)
    LaunchedEffect(Unit) {
        currentOnLoad(MapLoad.LOADING)
        delay(20_000)
        // A slow response can still replace the timeout message when tiles arrive.
        if (!receivedTiles) currentOnLoad(MapLoad.FAILED)
    }
    LaunchedEffect(documentReady, script) {
        if (documentReady) viewReference[0]?.evaluateJavascript(script, null)
    }
    AndroidView(modifier = modifier, factory = { context ->
        EmbeddedMapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            viewReference[0] = this
            settings.apply {
                javaScriptEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                setGeolocationEnabled(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_DEFAULT
                userAgentString = "$userAgentString Maxwash/1.0 (org.umn.maxwash)"
            }
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView, title: String?) {
                    if (viewReference[0] !== view) return
                    val state = when (title) {
                        "MAXWASH_MAP_ready" -> MapLoad.READY
                        "MAXWASH_MAP_partial" -> MapLoad.PARTIAL
                        "MAXWASH_MAP_failed" -> when (lastError.get()) {
                            401, 403 -> MapLoad.UNAUTHORIZED
                            429 -> MapLoad.LIMITED
                            else -> MapLoad.FAILED
                        }
                        else -> return
                    }
                    receivedTiles = true
                    currentOnLoad(state)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (request.url.host != "api.tomtom.com") return null
                    return try {
                        val response = tomTom.tile(request.url.toString()) ?: return unavailableTile(403)
                        if (response.status == 200 && response.contentType == "image/png")
                            WebResourceResponse("image/png", null, ByteArrayInputStream(response.body))
                        else {
                            lastError.set(response.status)
                            unavailableTile(response.status)
                        }
                    } catch (_: IOException) { unavailableTile(503) }
                }
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    currentOnLoad(MapLoad.LOADING)
                }
                override fun onPageFinished(view: WebView, url: String?) { documentReady = true }
                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    if (error.url == MAP_DOCUMENT_URL) fail()
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) fail()
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                    if (request.isForMainFrame) fail()
                }
                private fun fail() {
                    currentOnLoad(MapLoad.FAILED)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "https") try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (_: ActivityNotFoundException) {
                        currentFeedback("Browser belum tersedia.")
                    }
                    return true
                }
            }
            val html = context.assets.open("map/pickup-map.html").bufferedReader().use { it.readText() }
                .replace("/*LEAFLET_CSS*/", context.assets.open("map/leaflet.css").bufferedReader().use { it.readText() })
                .replace("/*LEAFLET_JS*/", context.assets.open("map/leaflet.js").bufferedReader().use { it.readText() })
            loadDataWithBaseURL(MAP_DOCUMENT_URL, html, "text/html", "UTF-8", null)
        }
    }, onRelease = { view ->
        viewReference[0] = null
        view.stopLoading()
        view.webChromeClient = null
        view.webViewClient = WebViewClient()
        view.destroy()
    })
}

private fun unavailableTile(status: Int) = WebResourceResponse("text/plain", "UTF-8",
    if (status in 400..599) status else 502, "Map unavailable", emptyMap(), ByteArrayInputStream(byteArrayOf()))

/** Let map drags/pinch gestures complete without the enclosing page consuming them. */
private class EmbeddedMapView(context: Context) : WebView(context) {
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) post { evaluateJavascript("window.maxwashResizeMap && window.maxwashResizeMap()", null) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP &&
            event.actionMasked != MotionEvent.ACTION_CANCEL)
        if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()
}
