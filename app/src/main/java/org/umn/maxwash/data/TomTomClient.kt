package org.umn.maxwash.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

data class MapHttpResponse(val status: Int, val contentType: String, val body: ByteArray)

fun interface MapHttpTransport {
    fun get(url: String, headers: Map<String, String>): MapHttpResponse
}

/** Only TomTom Orbis v2 is used. Credentials stay in native HTTPS request headers. */
class TomTomClient(private val apiKey: String, private val transport: MapHttpTransport = TomTomHttpTransport()) {
    val isConfigured: Boolean get() = apiKey.isNotBlank()
    private fun headers(accept: String) = mapOf(
        "TomTom-Api-Key" to apiKey,
        "TomTom-Api-Version" to "2",
        "Accept" to accept,
        "Accept-Language" to "id-ID",
        "User-Agent" to "Maxwash/1.0 (org.umn.maxwash)"
    )

    /** [near] ranks nearby matches first. It must not restrict: a radius relabels distant addresses as local streets. */
    fun geocode(address: String, near: MapPoint? = null): MapPoint? {
        if (!isConfigured || address.isBlank()) return null
        val query = URLEncoder.encode(address.trim(), "UTF-8")
        val bias = near?.let { "&position=${it.longitude},${it.latitude}" }.orEmpty()
        val response = transport.get("https://api.tomtom.com/maps/orbis/places/geocode" +
            "?query=$query&maxResults=1&countryCodesIso2=ID&types=address,street,intersection$bias",
            headers("application/json") + ("Attributes" to "results.position"))
        if (response.status != 200) throw IOException("Address service unavailable (${response.status})")
        try {
            val position = JSONObject(response.body.toString(Charsets.UTF_8))
                .optJSONArray("results")?.optJSONObject(0)?.optJSONObject("position") ?: return null
            if (position.optString("type") != "Point") return null
            val coordinates = position.optJSONArray("coordinates") ?: return null
            if (coordinates.length() < 2) return null
            // GeoJSON is longitude, latitude; MapPoint deliberately uses latitude, longitude.
            return runCatching { MapPoint(coordinates.getDouble(1), coordinates.getDouble(0)) }.getOrNull()
        } catch (_: JSONException) { return null }
    }

    fun route(origin: MapPoint, destination: MapPoint, preferShortRoute: Boolean = false): RoadRoute? {
        if (!isConfigured) return null
        // Keep the distance estimate independent of live congestion for fixed outlets.
        val options = if (preferShortRoute) "&routeType=short&traffic=historical" else ""
        val url = "https://api.tomtom.com/maps/orbis/routing/calculateRoute/" +
            "${origin.coordinates}:${destination.coordinates}/json?travelMode=car&routeRepresentation=polyline$options"
        val response = transport.get(url, headers("application/json"))
        if (response.status != 200) return null
        return try {
            val route = JSONObject(response.body.toString(Charsets.UTF_8)).getJSONArray("routes").getJSONObject(0)
            val meters = route.getJSONObject("summary").getInt("lengthInMeters")
            val leg = route.getJSONArray("legs").getJSONObject(0).getJSONArray("points")
            val points = List(leg.length()) { index ->
                val point = leg.getJSONObject(index)
                MapPoint(point.getDouble("latitude"), point.getDouble("longitude"))
            }
            if (meters >= 0 && points.size >= 2) RoadRoute(meters, points) else null
        } catch (_: JSONException) { null }
        catch (_: IllegalArgumentException) { null }
    }

    fun reverseGeocode(point: MapPoint): String? {
        if (!isConfigured) return null
        val response = transport.get("https://api.tomtom.com/maps/orbis/places/reverseGeocode" +
            "?position=${point.longitude},${point.latitude}&radiusInMeters=150",
            headers("application/json") + ("Attributes" to "results.title"))
        if (response.status != 200) throw IOException("Address service unavailable (${response.status})")
        return try {
            JSONObject(response.body.toString(Charsets.UTF_8)).optJSONArray("results")
                ?.optJSONObject(0)?.optString("title")?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        } catch (_: JSONException) { null }
    }

    /** Deny unrelated paths/hosts so a key can never follow an arbitrary WebView request. */
    fun tile(url: String): MapHttpResponse? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!isConfigured || uri.scheme != "https" || uri.host != "api.tomtom.com" ||
            uri.port != -1 || uri.userInfo != null ||
            !uri.path.matches(Regex("/maps/orbis/display/raster/tile/[0-9]+/[0-9]+/[0-9]+")) ||
            uri.rawQuery !in setOf("style=street-light&tileSize=256", "style=street-light&tileSize=512")) return null
        val imageHeaders = headers("image/png")
        // Retry a transient failure once. A smaller tile covers the same area on slow links.
        val first = try { transport.get(url, imageHeaders) } catch (_: IOException) { null }
        if (first != null && first.status != 408 && first.status !in 500..599) return first
        return transport.get(url.replace("tileSize=512", "tileSize=256"), imageHeaders)
    }
}

class TomTomAddressLocator(private val client: TomTomClient) : AddressLocator {
    override suspend fun locate(address: String, near: MapPoint?): MapPoint? = try {
        runInterruptible(Dispatchers.IO) { client.geocode(address, near) }
    } catch (_: IOException) { null }
}

private class TomTomHttpTransport : MapHttpTransport {
    override fun get(url: String, headers: Map<String, String>): MapHttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 7_000
            // Do not forward credentials to redirects, even if an endpoint changes.
            connection.instanceFollowRedirects = false
            headers.forEach(connection::setRequestProperty)
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readBytes() } ?: byteArrayOf()
            return MapHttpResponse(status, connection.contentType.orEmpty().substringBefore(';'), body)
        } finally { connection.disconnect() }
    }
}
