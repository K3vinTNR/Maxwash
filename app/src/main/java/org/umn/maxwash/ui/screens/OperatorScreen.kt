package org.umn.maxwash.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.LocalTimeFormat
import org.umn.maxwash.data.OperatorOrder
import org.umn.maxwash.data.PaymentStatus
import org.umn.maxwash.data.receiptWeight
import org.umn.maxwash.data.serviceLabel
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.OperatorOrderDetailsUiState
import org.umn.maxwash.ui.OperatorUiState
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

private enum class StageGroup(val label: String, val icon: ImageVector, val accent: Color) {
    NEW("Baru", Icons.Outlined.Inbox, Color(0xFFFFD58A)),
    WORK("Diproses", Icons.Outlined.LocalLaundryService, Color(0xFFB7E6FF)),
    READY("Siap diambil", Icons.Outlined.ShoppingBag, WashMint),
    HISTORY("Riwayat", Icons.Outlined.History, Color(0xFFE0CCFF))
}

private val OperatorOrder.group: StageGroup
    get() = when {
        inHistory -> StageGroup.HISTORY
        status == LaundryStatus.RECEIVED -> StageGroup.NEW
        status == LaundryStatus.READY -> StageGroup.READY
        else -> StageGroup.WORK
    }

@Composable
internal fun OperatorScreen(state: OperatorUiState, sync: SyncStatus?, serviceName: (String) -> String,
    outletName: (String) -> String, onSelect: (String) -> Unit,
    onDismiss: () -> Unit, onAdvance: () -> Unit, onOpenDetails: (String) -> Unit,
    onDismissDetails: () -> Unit, onRetry: () -> Unit) {
    val online = sync != null && sync.stage != SyncStage.OFFLINE
    val failed = sync?.stage == SyncStage.FAILED
    var selected by rememberSaveable(state.uid) { mutableStateOf<StageGroup?>(null) }
    val section = selected
    val orders = state.queue.orders
    val counts = remember(orders) { orders.groupingBy { it.group }.eachCount() }
    val visible = if (section == null) emptyList() else orders.filter { it.group == section }
    val loading = !state.queue.hasSnapshot && orders.isEmpty() && online && !failed
    val listState = rememberLazyListState()
    fun closeOrders() {
        selected = null
        listState.requestScrollToItem(0)
    }
    BackHandler(enabled = section != null && state.confirmation == null && state.details == null, onBack = ::closeOrders)
    LazyColumn(Modifier.fillMaxSize().testTag("operator_orders"),
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Antrean pesanan", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                    IconButton(onRetry, Modifier.testTag("operator_refresh"), enabled = online && sync?.stage != SyncStage.SYNCING) {
                        if (sync?.stage == SyncStage.SYNCING) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.Refresh, "Segarkan antrean")
                    }
                }
                if (state.error != null || failed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        state.error?.let { Text(it, Modifier.weight(1f).testTag("operator_action_error"), color = WashError) }
                        TextButton(onRetry, Modifier.testTag("operator_retry"), enabled = online) { Text("Coba lagi") }
                    }
                }
            }
        }
        item {
            QueueSummary(counts.takeIf { state.queue.hasSnapshot || orders.isNotEmpty() }, section) { group ->
                if (section == group) closeOrders() else selected = group
            }
        }
        if (section != null) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${section.label} (${visible.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(::closeOrders, Modifier.testTag("operator_close_orders")) {
                        Icon(Icons.Outlined.Close, "Tutup daftar pesanan")
                    }
                }
            }
            if (loading) item {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.testTag("operator_loading"))
                }
            }
            if (!loading && visible.isEmpty()) item {
                val (title, hint) = when {
                    !state.queue.hasSnapshot -> "Antrean belum tersedia" to "Periksa koneksi lalu segarkan antrean."
                    section == StageGroup.HISTORY -> "Belum ada riwayat pesanan" to "Pesanan yang sudah diambil atau dibatalkan akan muncul di sini."
                    else -> "Tidak ada pesanan di tahap ini" to "Ketuk tahap lain untuk melihat pesanannya."
                }
                Column(Modifier.fillMaxWidth().testTag("operator_empty").padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(84.dp).background(WashSoftBlue, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.LocalLaundryService, null, Modifier.size(46.dp), tint = WashTeal)
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(hint, color = WashMuted, style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center)
                }
            }
            items(visible, key = { it.id }) { order ->
                OperatorOrderCard(order, serviceName(order.serviceId), outletName(order.outletId),
                    online && state.savingId == null, state.savingId == order.id,
                    onAdvance = { onSelect(order.id) }, onDetails = { onOpenDetails(order.id) })
            }
        } else {
            item { OperatorMetrics(state.queue.summary, sync) }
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
    state.details?.let { detail ->
        OperatorDetailsSheet(detail, serviceName(detail.order.serviceId), onDismissDetails) { onOpenDetails(detail.order.id) }
    }
}

@Composable
private fun QueueSummary(counts: Map<StageGroup, Int>?, selected: StageGroup?, onSelect: (StageGroup) -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("operator_stage_summary").background(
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
                Text(counts?.let { (it[group] ?: 0).toString() } ?: "—", color = Color.White,
                    style = MaterialTheme.typography.headlineMedium)
                Text(group.label, color = Color.White, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun OperatorOrderCard(order: OperatorOrder, service: String, outlet: String, enabled: Boolean,
    saving: Boolean, onAdvance: () -> Unit, onDetails: () -> Unit) {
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
                Text(order.statusLabel,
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
            } else {
                OutlinedButton(onDetails, Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("operator_details_${order.id}"), shape = MaterialTheme.shapes.small) {
                    Text("Lihat rincian")
                }
            }
        }
    }
}

@Composable
private fun OperatorDetailsSheet(state: OperatorOrderDetailsUiState, serviceName: String, onDismiss: () -> Unit,
    onRetry: () -> Unit) {
    WashSheet("Rincian pesanan", Icons.Outlined.Receipt, onDismiss) {
        Text(state.order.code, style = MaterialTheme.typography.titleMedium)
        val details = state.details
        when {
            details != null -> CheckoutCard(Modifier.testTag("operator_detail_fields"), color = WashSoftBlue) {
                val paymentLabel = when (details.paymentStatus) {
                    PaymentStatus.PAID -> " (Lunas)"
                    PaymentStatus.UNPAID -> " (Belum lunas)"
                    PaymentStatus.UNKNOWN -> ""
                }
                val fields = listOf(
                    "Nama pelanggan" to (details.customerName ?: "Nama tidak tersedia"),
                    "Layanan" to (details.serviceName?.let(::serviceLabel) ?: serviceName),
                    "Berat cucian" to (details.weightKg?.let(::receiptWeight) ?: "Belum tersedia"),
                    "Status" to state.order.statusLabel,
                    "Harga" to (rupiah(details.total) + paymentLabel)
                )
                fields.forEach { (label, value) ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = WashMuted)
                        Text(value, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            state.error != null -> {
                Text(state.error, color = WashError)
                TextButton(onRetry) { Text("Coba lagi") }
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Memuat rincian…", color = WashMuted)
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
