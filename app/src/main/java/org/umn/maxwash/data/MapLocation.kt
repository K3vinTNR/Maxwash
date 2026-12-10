package org.umn.maxwash.data

/** Validated coordinates from a saved address, device, or map provider. */
data class MapPoint(val latitude: Double, val longitude: Double) {
    init {
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
    }

    val coordinates get() = "$latitude,$longitude"
}

data class RoadRoute(val meters: Int, val points: List<MapPoint>) {
    val distanceLabel: String get() = if (meters < 1000) "$meters m"
        else String.format(java.util.Locale.forLanguageTag("id-ID"), "%.1f km", meters / 1000.0)
}

// MAXWASH Bintaro Sektor 7, 6°10′40.7″S 106°37′55.7″E.
// Match the catalog ID so edits to the display address never move the destination.
private val bintaroPoint = MapPoint(-6.1779722, 106.6321389)

val Outlet.fixedMapPoint: MapPoint?
    get() = if (id == "OUT-001") bintaroPoint else null

fun interface AddressLocator {
    suspend fun locate(address: String): MapPoint?
}

const val MAP_DOCUMENT_URL = "https://appassets.androidplatform.net/map/pickup.html"
