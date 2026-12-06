package org.umn.maxwash.nativefeatures

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.umn.maxwash.data.MapPoint
import org.umn.maxwash.data.PickupLocationResult
import org.umn.maxwash.data.PickupLocationSource
import kotlin.coroutines.resume

internal class AndroidPickupLocation(private val context: Context) : PickupLocationSource {
    @SuppressLint("MissingPermission")
    override suspend fun locate(): PickupLocationResult {
        val precise = has(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!precise && !has(Manifest.permission.ACCESS_COARSE_LOCATION)) return PickupLocationResult.PermissionMissing
        val manager = context.getSystemService(LocationManager::class.java) ?: return PickupLocationResult.Unavailable
        if (!LocationManagerCompat.isLocationEnabled(manager)) return PickupLocationResult.ServicesDisabled

        val location = try {
            withTimeoutOrNull(12_000L) {
                if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS) {
                    fused(precise)
                } else {
                    platform(manager, precise)
                }
            }
        } catch (_: SecurityException) {
            return PickupLocationResult.PermissionMissing
        } catch (_: IllegalArgumentException) {
            return PickupLocationResult.Unavailable
        }
        return if (location == null) PickupLocationResult.Unavailable else PickupLocationResult.Found(
            MapPoint(location.latitude, location.longitude), approximate = !precise || !location.hasAccuracy() || location.accuracy > 100f
        )
    }

    private fun has(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private suspend fun fused(precise: Boolean): Location? = suspendCancellableCoroutine { continuation ->
        val cancel = CancellationTokenSource()
        continuation.invokeOnCancellation { cancel.cancel() }
        val request = CurrentLocationRequest.Builder()
            .setPriority(if (precise) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY)
            .setDurationMillis(10_000L)
            .setMaxUpdateAgeMillis(30_000L)
            .build()
        LocationServices.getFusedLocationProviderClient(context).getCurrentLocation(request, cancel.token)
            .addOnCompleteListener { task ->
                continuation.resume(if (task.isSuccessful) task.result else null)
            }
    }

    @SuppressLint("MissingPermission")
    private suspend fun platform(manager: LocationManager, precise: Boolean): Location? {
        val providers = if (precise) listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            else listOf(LocationManager.NETWORK_PROVIDER)
        val provider = providers.firstOrNull { manager.isProviderEnabled(it) } ?: return null
        return suspendCancellableCoroutine { continuation ->
            val cancel = CancellationSignal()
            continuation.invokeOnCancellation { cancel.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, cancel, ContextCompat.getMainExecutor(context)) {
                continuation.resume(it)
            }
        }
    }
}
