package org.umn.maxwash.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import org.umn.maxwash.nativefeatures.OrderWatchService
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.ui.MaxwashViewModel
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

@Composable
fun NotificationsScreen(vm: MaxwashViewModel, onOrder: (String) -> Unit, onProfile: () -> Unit) {
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val notifications = vm.notifications.filter { !unreadOnly || !it.isRead }
    LazyColumn(Modifier.fillMaxSize().testTag("notifications_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { OrderNotificationPermission(vm.customer?.notificationEnabled == true, onProfile, vm.customer?.id) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Pemberitahuan", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Pill("${vm.unreadCount} Baru")
            }
            TextButton(vm::markAllRead, Modifier.testTag("mark_all_read")) { Text("✓ Tandai semua dibaca") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!unreadOnly, { unreadOnly = false }, label = { Text("Semua (${vm.notifications.size})") }, shape = CircleShape)
                FilterChip(unreadOnly, { unreadOnly = true }, label = { Text("Belum Dibaca") }, shape = CircleShape, modifier = Modifier.testTag("unread_filter"))
            }
        }
        if (notifications.isEmpty()) item { EmptyState(if (unreadOnly) "Semua sudah dibaca" else "Belum ada notifikasi", "Update pesanan Anda akan tampil di sini.", Modifier.testTag("notifications_empty")) }
        items(notifications, key = { it.id }) { notification ->
            val unread = !notification.isRead
            val ready = vm.order(notification.orderId)?.status in listOf(LaundryStatus.READY, LaundryStatus.COLLECTED)
            WashCard(Modifier.testTag("notification_${notification.id}").clickable { vm.markRead(notification.id); onOrder(notification.orderId) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(if (ready) Icons.Outlined.CheckCircle else Icons.Outlined.LocalLaundryService,
                        background = if (ready) WashMint else WashLavender)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(notification.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            if (unread) Box(Modifier.size(7.dp).background(WashTeal, CircleShape))
                        }
                        Text(notification.message, style = MaterialTheme.typography.bodyMedium, color = WashMuted)
                        Text("#${notification.orderCode} · ${notification.time}", style = MaterialTheme.typography.labelSmall, color = WashTeal)
                        Text(if (unread) "Belum dibaca" else "Sudah dibaca", style = MaterialTheme.typography.labelSmall, color = if (unread) WashTeal else WashMuted)
                    }
                }
            }
        }
        item { Text("Semua notifikasi status telah ditampilkan", Modifier.padding(vertical = 18.dp), style = MaterialTheme.typography.bodySmall, color = WashMuted) }
    }
}

@Composable
private fun OrderNotificationPermission(profileEnabled: Boolean, onProfile: () -> Unit, uid: String?) {
    val permission = rememberFeaturePermission(PermissionFeature.NOTIFICATIONS)
    if (permission.access == PermissionAccess.GRANTED && profileEnabled && uid != null) {
        val context = LocalContext.current
        val running by OrderWatchService.running.collectAsState()
        WashCard {
            Text(if (running) "Pemantauan aktif" else "Pantau di latar belakang", style = MaterialTheme.typography.titleSmall)
            Text("Selama 30 menit, Maxwash memeriksa perubahan status tiap 5 detik meski Anda membuka aplikasi lain. Perlu internet.",
                color = WashMuted, style = MaterialTheme.typography.bodySmall)
            FilledTonalButton({
                val intent = Intent(context, OrderWatchService::class.java).putExtra("owner", uid)
                if (running) context.stopService(intent) else context.startForegroundService(intent)
            }, Modifier.testTag("watch_orders")) {
                Text(if (running) "Hentikan pemantauan" else "Pantau selama 30 menit")
            }
        }
        return
    }

    WashCard(Modifier.testTag("system_notification_options")) {
        Text("Notifikasi Android", style = MaterialTheme.typography.titleSmall)
        val message = when {
            !profileEnabled -> "Preferensi di Profil sedang nonaktif. Pembaruan tetap tersedia di riwayat ini."
            permission.access == PermissionAccess.DENIED -> "Izin ditolak. Pembaruan tetap tersedia di riwayat ini."
            permission.access == PermissionAccess.SETTINGS -> "Notifikasi Android dinonaktifkan. Pembaruan tetap tersedia di riwayat ini."
            else -> "Aktifkan pemberitahuan untuk pesanan baru dan perubahan status."
        }
        Text(message, color = WashMuted, style = MaterialTheme.typography.bodySmall)
        when {
            !profileEnabled -> TextButton(onProfile) { Text("Buka Profil") }
            permission.access == PermissionAccess.SETTINGS -> TextButton(permission.openSettings, Modifier.testTag("system_notifications_settings")) {
                Text("Buka Pengaturan")
            }
            else -> TextButton(permission.request, Modifier.testTag("system_notifications_request")) { Text("Aktifkan notifikasi") }
        }
    }
}
