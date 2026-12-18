package org.umn.maxwash.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Validated coordinates from a saved address, device, or map provider. */
data class MapPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }

    val coordinates get() = "$latitude,$longitude"

    /** Straight-line distance, available even when no road route exists. */
    fun kilometersTo(other: MapPoint): Double {
        val fromLat = Math.toRadians(latitude)
        val toLat = Math.toRadians(other.latitude)
        val half = sin((toLat - fromLat) / 2).pow(2) +
            cos(fromLat) * cos(toLat) * sin(Math.toRadians(other.longitude - longitude) / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(half.coerceAtMost(1.0)))
    }
}

data class RoadRoute(val meters: Int, val points: List<MapPoint>) {
    val distanceLabel: String get() = if (meters < 1000) "$meters m"
        else String.format(java.util.Locale.forLanguageTag("id-ID"), "%.1f km", meters / 1000.0)
}

// MAXWASH Sukamulya, 6°10′40.7″S 106°37′55.7″E.
// Match the catalog ID so edits to the display address never move the destination.
internal val sukamulyaPoint = MapPoint(-6.1779722, 106.6321389)

val Outlet.fixedMapPoint: MapPoint?
    get() = if (id == "OUT-001") sukamulyaPoint else null

fun interface AddressLocator {
    suspend fun locate(address: String, near: MapPoint?): MapPoint?
}

/** A pickup this far from its outlet is more likely a wrong match than a real order. */
const val FAR_PICKUP_KM = 50.0

const val MAP_DOCUMENT_URL = "https://appassets.androidplatform.net/map/pickup.html"
