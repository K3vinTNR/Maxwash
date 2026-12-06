package org.umn.maxwash.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException

sealed interface PickupLocationResult {
    data class Found(val point: MapPoint, val approximate: Boolean, val address: String? = null) : PickupLocationResult
    data object PermissionMissing : PickupLocationResult
    data object ServicesDisabled : PickupLocationResult
    data object Unavailable : PickupLocationResult
}

fun interface PickupLocationSource {
    suspend fun locate(): PickupLocationResult
}

class PickupLocationRepository(
    private val source: PickupLocationSource,
    private val maps: TomTomClient,
    private val online: () -> Boolean
) {
    suspend fun locate(): PickupLocationResult {
        val result = source.locate()
        if (result !is PickupLocationResult.Found || !online()) return result
        val address = try {
            runInterruptible(Dispatchers.IO) { maps.reverseGeocode(result.point) }
        } catch (_: IOException) { null }
        return result.copy(address = address)
    }
}
