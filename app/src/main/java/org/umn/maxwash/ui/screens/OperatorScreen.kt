package org.umn.maxwash.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.LocalTimeFormat
import org.umn.maxwash.data.OperatorOrder
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.OperatorUiState
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

private enum class StageGroup(val label: String, val icon: ImageVector, val accent: Color) {
    NEW("Baru", Icons.Outlined.Inbox, Color(0xFFFFD58A)),
    WORK("Dikerjakan", Icons.Outlined.LocalLaundryService, Color(0xFFB7E6FF)),
    READY("Siap diambil", Icons.Outlined.ShoppingBag, WashMint)
}

private val OperatorOrder.group: StageGroup?
    get() = when {
        nextStatus == null -> null
        status == LaundryStatus.RECEIVED -> StageGroup.NEW
        status == LaundryStatus.READY -> StageGroup.READY
        else -> StageGroup.WORK
    }

@Composable
internal fun OperatorScreen(state: OperatorUiState, sync: SyncStatus?, serviceName: (String) -> String,
    outletName: (String) -> String, onSearch: (String) -> Unit, onSelect: (String) -> Unit,
    onDismiss: () -> Unit, onAdvance: () -> Unit, onRetry: () -> Unit) {
    val online = sync != null && sync.stage != SyncStage.OFFLINE
    val failed = sync?.stage == SyncStage.FAILED
    var selected by rememberSaveable(state.uid) { mutableStateOf<StageGroup?>(null) }
    var showAll by rememberSaveable(state.uid) { mutableStateOf(false) }
    val orders = state.queue.orders
    val counts = remember(orders) { orders.groupingBy { it.group }.eachCount() }
    val visible = state.visibleOrders.filter {
        when {
            selected != null -> it.group == selected
            showAll -> true
            else -> it.group != null
        }
    }
    val loading = !state.queue.hasSnapshot && orders.isEmpty() && online && !failed
    LazyColumn(Modifier.fillMaxSize().testTag("operator_orders"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Antrean pesanan", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                IconButton(onRetry, Modifier.testTag("operator_refresh"), enabled = online && sync?.stage != SyncStage.SYNCING) {
                    if (sync?.stage == SyncStage.SYNCING) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.Refresh, "Segarkan antrean")
                }
            }
        }
        if (state.error != null || failed) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                state.error?.let { Text(it, Modifier.weight(1f).testTag("operator_action_error"), color = WashError) }
                TextButton(onRetry, Modifier.testTag("operator_retry"), enabled = online) { Text("Coba lagi") }
            }
        }
        if (loading) {
            item {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.testTag("operator_loading"))
                }
            }
        } else {
            item {
                QueueSummary(counts, selected) {
                    selected = if (selected == it) null else it
                    showAll = false
                }
            }
            if (orders.isNotEmpty()) {
                item {
                    OutlinedTextField(state.query, onSearch, Modifier.fillMaxWidth().testTag("operator_search"),
                        singleLine = true, shape = MaterialTheme.shapes.medium,
                        placeholder = { Text("Cari nomor pesanan") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        trailingIcon = {
                            if (state.query.isNotEmpty()) IconButton({ onSearch("") }) {
                                Icon(Icons.Outlined.Close, "Hapus pencarian")
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White,
                            focusedContainerColor = Color.White, unfocusedBorderColor = WashBorder))
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val title = selected?.label ?: if (showAll) "Semua pesanan" else "Pesanan aktif"
                        Text("$title (${visible.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton({
                            showAll = !showAll && selected == null
                            selected = null
                        }, Modifier.testTag("operator_scope")) {
                            Text(if (selected != null) "Hapus filter" else if (showAll) "Hanya aktif" else "Lihat semua")
                        }
                    }
                }
            }
            if (visible.isEmpty()) item {
                val (title, hint) = when {
                    orders.isEmpty() && !state.queue.hasSnapshot -> "Antrean belum tersedia" to "Periksa koneksi lalu segarkan antrean."
                    state.query.isNotBlank() -> "Pesanan tidak ditemukan" to "Periksa nomor pesanan atau ubah filter."
                    selected != null -> "Tidak ada pesanan di tahap ini" to "Ketuk tahap lain untuk melihat pesanannya."
                    else -> "Belum ada pesanan aktif" to "Pesanan baru akan muncul di sini secara otomatis."
                }
                Column(Modifier.fillMaxWidth().testTag("operator_empty").padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(84.dp).background(WashSoftBlue, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(46.dp), tint = WashTeal)
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(hint, color = WashMuted, style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            items(visible, key = { it.id }) { order ->
                OperatorOrderCard(order, serviceName(order.serviceId), outletName(order.outletId),
                    online && state.savingId == null, state.savingId == order.id) { onSelect(order.id) }
            }
        }
    }
    state.confirmation?.let { order ->
        val next = order.nextStatus ?: return@let
        WashSheet("Ubah status pesanan?", Icons.Outlined.AssignmentTurnedIn, onDismiss) {
            Text(order.code, style = MaterialTheme.typography.titleMedium)
            CheckoutCard(color = WashSoftBlue) {
                Text("Status saat ini", style = MaterialTheme.typography.bodySmall, color = WashMuted)
                Text(order.status.label, style = MaterialTheme.typography.titleMedium)
                HorizontalDivider(color = WashBorder)
                Text("Status baru", style = MaterialTheme.typography.bodySmall, color = WashMuted)
                Text(next.label, style = MaterialTheme.typography.titleLarge, color = WashTeal)
            }
            if (order.status == LaundryStatus.RECEIVED && order.pickedUpAt == null) {
                Text("Pastikan cucian sudah dijemput. Waktu jemput akan dicatat sekarang.")
            }
            Text("Pembaruan ini akan muncul di notifikasi pelanggan.", color = WashMuted)
            CheckoutAction("Konfirmasi", onAdvance, "operator_confirm", Modifier.fillMaxWidth(),
                enabled = online, icon = Icons.Outlined.Check)
            SheetBack(onDismiss)
        }
    }
}

@Composable
private fun QueueSummary(counts: Map<StageGroup?, Int>, selected: StageGroup?, onSelect: (StageGroup) -> Unit) {
    Row(Modifier.fillMaxWidth().background(
        Brush.linearGradient(listOf(Color(0xFF103D5C), WashTeal)), MaterialTheme.shapes.large
    ).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StageGroup.entries.forEachIndexed { index, group ->
            if (index > 0) VerticalDivider(Modifier.height(48.dp), color = Color.White.copy(alpha = .22f))
            val chosen = selected == group
            Column(Modifier.weight(1f).background(if (chosen) Color.White.copy(alpha = .18f) else Color.Transparent,
                MaterialTheme.shapes.small).testTag("operator_filter_${group.name}")
                .selectable(chosen, role = Role.Button) { onSelect(group) }.padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(if (chosen) Icons.Outlined.CheckCircle else group.icon, null, tint = group.accent)
                Text((counts[group] ?: 0).toString(), color = Color.White, style = MaterialTheme.typography.headlineMedium)
                Text(group.label, color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun OperatorOrderCard(order: OperatorOrder, service: String, outlet: String, enabled: Boolean,
    saving: Boolean, onAdvance: () -> Unit) {
    val next = order.nextStatus
    val tint = when {
        order.cancelled -> WashError
        order.group == StageGroup.NEW -> Color(0xFF8A5000)
        order.group == StageGroup.WORK -> WashTeal
        else -> WashGreen
    }
    Surface(Modifier.fillMaxWidth().testTag("operator_order_${order.id}"), shape = MaterialTheme.shapes.large,
        color = Color.White, border = BorderStroke(1.dp, WashBorder)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(order.code, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = WashMuted)
                Text(if (order.cancelled) "Dibatalkan" else order.status.label,
                    Modifier.background(tint.copy(alpha = .10f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                    color = tint, style = MaterialTheme.typography.labelMedium)
            }
            Text(service, style = MaterialTheme.typography.titleLarge)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OrderInfo(Icons.Outlined.Storefront, outlet)
                val start = order.pickupStartsAt
                val end = order.pickupEndsAt
                val time = when {
                    order.pickedUpAt != null -> "Dijemput ${LocalTimeFormat.display(order.pickedUpAt)}"
                    start != null && end != null -> "Jemput ${LocalTimeFormat.pickupWindow(start, end)}"
                    else -> "Dibuat ${LocalTimeFormat.display(order.createdAt)}"
                }
                OrderInfo(Icons.Outlined.Schedule, time)
            }
            if (next != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    LaundryStatus.entries.forEach { stage ->
                        Spacer(Modifier.weight(1f).height(4.dp).background(
                            if (stage <= order.status) WashTeal else WashBorder, CircleShape))
                    }
                }
                Button(onAdvance, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("operator_advance_${order.id}"),
                    enabled = enabled, shape = MaterialTheme.shapes.small) {
                    Text(if (saving) "Menyimpan…" else when (next) {
                        LaundryStatus.PROCESSING -> "Mulai proses"
                        LaundryStatus.FINISHED -> "Tandai selesai diproses"
                        LaundryStatus.PACKED -> "Tandai sudah dikemas"
                        LaundryStatus.READY -> "Tandai siap diambil"
                        LaundryStatus.COLLECTED -> "Konfirmasi pengambilan"
                        LaundryStatus.RECEIVED -> next.label
                    })
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(19.dp))
                }
            }
        }
    }
}

@Composable
private fun OrderInfo(icon: ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = WashMuted)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = WashMuted)
    }
}
