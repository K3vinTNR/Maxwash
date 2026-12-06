package org.umn.maxwash.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.LocalTimeFormat
import org.umn.maxwash.data.OperatorOrder
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.OperatorUiState
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.WashError
import org.umn.maxwash.ui.theme.WashMuted

@Composable
internal fun OperatorScreen(state: OperatorUiState, sync: SyncStatus?, serviceName: (String) -> String,
    outletName: (String) -> String, onSearch: (String) -> Unit, onSelect: (String) -> Unit,
    onDismiss: () -> Unit, onAdvance: () -> Unit, onRetry: () -> Unit) {
    val offline = sync?.stage == SyncStage.OFFLINE
    val online = sync != null && !offline
    val syncError = sync?.takeIf { it.stage == SyncStage.FAILED }?.detail
    LazyColumn(Modifier.fillMaxSize().testTag("operator_orders"), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Antrean Pesanan", style = MaterialTheme.typography.headlineSmall)
            if (offline) Text("Sambungkan internet untuk mengubah status.", style = MaterialTheme.typography.bodySmall, color = WashMuted)
        }
        if (state.error != null || syncError != null) item {
            WashCard {
                state.error?.let { Text(it, color = WashError, modifier = Modifier.testTag("operator_action_error")) }
                syncError?.let { Text(it, color = WashError) }
                TextButton(onRetry, Modifier.testTag("operator_retry"), enabled = online) { Text("Muat status terbaru") }
            }
        }
        if (!state.queue.hasSnapshot && state.queue.orders.isEmpty()) {
            item {
                when {
                    offline -> EmptyState("Antrean belum tersedia", "Antrean akan dimuat saat internet tersedia.")
                    syncError != null -> EmptyState("Antrean gagal dimuat", "Coba muat status terbaru.")
                    else -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.testTag("operator_loading"))
                    }
                }
            }
        } else if (state.queue.orders.isEmpty()) {
            item { EmptyState("Belum ada pesanan", "Pesanan pelanggan akan tampil setelah disinkronkan.", Modifier.testTag("operator_empty")) }
        } else {
            item { WashField(state.query, onSearch, "Cari nomor pesanan", "operator_search") }
            if (state.visibleOrders.isEmpty()) item { EmptyState("Pesanan tidak ditemukan", "Periksa nomor pesanan yang dicari.") }
            items(state.visibleOrders, key = { it.id }) { order ->
                OperatorOrderCard(order, serviceName(order.serviceId), outletName(order.outletId),
                    online && state.savingId == null, state.savingId == order.id) { onSelect(order.id) }
            }
        }
    }
    state.confirmation?.let { order ->
        val next = order.nextStatus ?: return@let
        AlertDialog(onDismissRequest = onDismiss, title = { Text("Ubah status #${order.code}?") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${order.status.label} → ${next.label}")
                if (order.status == LaundryStatus.RECEIVED && order.pickedUpAt == null) {
                    Text("Lanjutkan setelah cucian benar-benar dijemput. Waktu jemput akan dicatat di server.")
                }
            }
        }, confirmButton = {
            TextButton(onAdvance, Modifier.testTag("operator_confirm"), enabled = online) { Text("Konfirmasi") }
        }, dismissButton = { TextButton(onDismiss) { Text("Kembali") } })
    }
}

@Composable
private fun OperatorOrderCard(order: OperatorOrder, service: String, outlet: String, enabled: Boolean,
    saving: Boolean, onAdvance: () -> Unit) {
    WashCard(Modifier.testTag("operator_order_${order.id}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#${order.code}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (order.cancelled) Pill("Dibatalkan", WashError) else StatusPill(order.status)
        }
        Text("$service · $outlet", style = MaterialTheme.typography.bodyMedium)
        Text("Dibuat · ${LocalTimeFormat.display(order.createdAt)}", color = WashMuted, style = MaterialTheme.typography.bodySmall)
        val start = order.pickupStartsAt
        val end = order.pickupEndsAt
        if (start != null && end != null) {
            Text("Jadwal jemput · ${LocalTimeFormat.pickupWindow(start, end)}", color = WashMuted, style = MaterialTheme.typography.bodySmall)
        }
        order.pickedUpAt?.let { Text("Dijemput · ${LocalTimeFormat.display(it)}", color = WashMuted, style = MaterialTheme.typography.bodySmall) }
        if (order.nextStatus != null) {
            FilledTonalButton(onAdvance, Modifier.fillMaxWidth().testTag("operator_advance_${order.id}"), enabled = enabled) {
                Text(when {
                    saving -> "Memperbarui…"
                    order.status == LaundryStatus.RECEIVED && order.pickedUpAt == null -> "Catat jemput dan mulai proses"
                    else -> "Majukan status"
                })
            }
        }
    }
}
