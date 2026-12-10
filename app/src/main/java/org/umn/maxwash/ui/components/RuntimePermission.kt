package org.umn.maxwash.ui.components

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.umn.maxwash.nativefeatures.orderNotificationsEnabled
import org.umn.maxwash.nativefeatures.OrderChannelId

internal enum class PermissionFeature { LOCATION, NOTIFICATIONS }
internal enum class PermissionAccess { GRANTED, REQUEST, DENIED, SETTINGS }

internal data class PermissionControls(val access: PermissionAccess, val request: () -> Unit, val openSettings: () -> Unit)

@Composable
internal fun rememberFeaturePermission(feature: PermissionFeature, onGranted: () -> Unit = {}): PermissionControls {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val grantedCallback by rememberUpdatedState(onGranted)
    val permissions = remember(feature) {
        when (feature) {
            PermissionFeature.LOCATION -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            PermissionFeature.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        }
    }
    val preferences = remember(context) { context.getSharedPreferences("runtime_permissions", Context.MODE_PRIVATE) }
    fun readAccess(): PermissionAccess {
        val granted = permissions.isEmpty() || permissions.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (granted) return if (feature == PermissionFeature.NOTIFICATIONS && !orderNotificationsEnabled(context)) {
            PermissionAccess.SETTINGS
        } else PermissionAccess.GRANTED
        if (permissions.any { permission -> context.activity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, permission) } == true }) {
            return PermissionAccess.DENIED
        }
        return if (preferences.getBoolean(feature.name, false)) PermissionAccess.SETTINGS else PermissionAccess.REQUEST
    }
    var access by remember(context, feature) { mutableStateOf(readAccess()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.isNotEmpty()) preferences.edit().putBoolean(feature.name, true).apply()
        access = readAccess()
        if (access == PermissionAccess.GRANTED) grantedCallback()
    }
    DisposableEffect(lifecycle, context, feature) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) access = readAccess() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val openSettings: () -> Unit = {
        val intent = when (feature) {
            PermissionFeature.LOCATION -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            PermissionFeature.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        context.startActivity(intent)
    }
    return PermissionControls(access, request = {
        access = readAccess()
        when (access) {
            PermissionAccess.GRANTED -> grantedCallback()
            PermissionAccess.SETTINGS -> openSettings()
            else -> launcher.launch(permissions)
        }
    }, openSettings = openSettings)
}

internal data class NotificationPrompt(
    val title: String,
    val message: String,
    val button: String,
    val action: () -> Unit,
    val opensSettings: Boolean = true,
    val canReceive: Boolean = false
)

/** A granted app permission can still leave the order channel silent on older installs. */
@Composable
internal fun rememberNotificationPrompt(): NotificationPrompt? {
    val permission = rememberFeaturePermission(PermissionFeature.NOTIFICATIONS)
    val context = LocalContext.current
    val manager = remember(context) { requireNotNull(context.getSystemService(NotificationManager::class.java)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun importance() = manager.getNotificationChannel(OrderChannelId)?.importance
    var level by remember(context) { mutableStateOf(importance()) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) level = importance()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (permission.access == PermissionAccess.REQUEST || permission.access == PermissionAccess.DENIED) {
        return NotificationPrompt("Aktifkan notifikasi pesanan",
            "Izinkan MAXWASH memberi tahu saat pesanan dijemput atau cucian siap diambil.",
            "Izinkan notifikasi", permission.request, opensSettings = false)
    }
    if (permission.access == PermissionAccess.SETTINGS && !manager.areNotificationsEnabled()) {
        return NotificationPrompt("Notifikasi MAXWASH belum aktif",
            "Aktifkan izin notifikasi di pengaturan Android agar pembaruan pesanan muncul di perangkat ini.",
            "Buka Pengaturan", permission.openSettings)
    }
    val current = level ?: return null
    if (current >= NotificationManager.IMPORTANCE_HIGH) return null
    val blocked = current == NotificationManager.IMPORTANCE_NONE
    return NotificationPrompt(
        if (blocked) "Notifikasi pesanan dinonaktifkan" else "Tampilkan notifikasi pop-up",
        "Aktifkan Pembaruan Pesanan, pilih mode berbunyi, lalu nyalakan opsi pop-up atau Tampil di layar.",
        "Buka Pengaturan", {
            context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, OrderChannelId))
        }, canReceive = !blocked
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
