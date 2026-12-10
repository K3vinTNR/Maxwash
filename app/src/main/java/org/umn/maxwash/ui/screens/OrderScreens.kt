package org.umn.maxwash.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.*
import org.umn.maxwash.ui.MaxwashViewModel
import org.umn.maxwash.ui.OrderCancelUiState
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

@Composable
fun OrderHistoryScreen(vm: MaxwashViewModel, onOrder: (String) -> Unit, onReceipt: (String) -> Unit, onNewOrder: () -> Unit) {
    val orders = vm.visibleOrders
    LazyColumn(Modifier.fillMaxSize().testTag("orders_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PrimaryButton("Catat Pesanan", onNewOrder, Modifier.testTag("add_order"), enabled = vm.services.isNotEmpty() && vm.outlets.isNotEmpty())
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(vm.search, { vm.search = it }, Modifier.fillMaxWidth().testTag("order_search"),
                placeholder = { Text("Cari no. pesanan / layanan…", style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (vm.search.isNotEmpty()) ({ IconButton({ vm.search = "" }) { Icon(Icons.Outlined.Close, "Hapus pencarian") } }) else null,
                singleLine = true, shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Color.Transparent,
                    unfocusedContainerColor = WashSoftBlue, focusedContainerColor = WashSoftBlue))
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OrderFilter.entries.forEach { filter ->
                    val count = vm.orders.filterOrders(filter, "").size
                    FilterChip(vm.filter == filter, { vm.filter = filter }, label = { Text("${filter.label} ($count)", style = MaterialTheme.typography.labelSmall) },
                        shape = CircleShape, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = WashTeal, selectedLabelColor = Color.White,
                            containerColor = WashSoftBlue), border = null, modifier = Modifier.testTag("filter_${filter.name}"))
                }
            }
        }
        item {
            WashCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(Icons.Outlined.DryCleaning, background = Color(0xFFCCE9FF))
                    Column(Modifier.weight(1f)) {
                        SectionLabel("AKTIVITAS BULAN INI")
                        Text("${weight(vm.monthOrders.sumOf { it.weightKg })} · ${vm.monthOrders.size} pesanan", style = MaterialTheme.typography.titleMedium)
                    }
                    Icon(Icons.Outlined.AutoAwesome, null, tint = WashTeal)
                }
            }
        }
        if (orders.isEmpty()) item {
            val hasOrders = vm.orders.isNotEmpty()
            EmptyState(
                if (hasOrders) "Pesanan tidak ditemukan" else "Belum ada pesanan",
                if (hasOrders) "Coba kata kunci lain atau ubah filter." else "Pesanan pertama akan tampil di sini.",
                Modifier.testTag("orders_empty")
            )
        }
        items(orders, key = { it.id }) { order -> OrderCard(order, vm.outlet(order.outletId)?.name.orEmpty(), onOrder, onReceipt) }
        item { Text("Menampilkan ${orders.size} pesanan tersimpan", Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.bodySmall, color = WashMuted) }
    }
}

@Composable
private fun OrderCard(order: LaundryOrder, outletName: String, onOrder: (String) -> Unit, onReceipt: (String) -> Unit) {
    WashCard(Modifier.testTag("order_${order.id}").clickable { onOrder(order.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconTile(Icons.Outlined.LocalLaundryService, Modifier.size(30.dp))
            Column(Modifier.weight(1f)) {
                Text("#${order.orderCode}", style = MaterialTheme.typography.titleSmall)
                Text(order.date, style = MaterialTheme.typography.labelSmall, color = WashMuted)
            }
            when {
                order.isCancelled -> Pill("Dibatalkan", WashError)
                order.isLegacy -> Pill("Arsip")
                else -> StatusPill(order.status)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(order.service, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(rupiah(order.total), color = WashTeal, style = MaterialTheme.typography.titleMedium)
        }
        Text("Berat: ${weight(order.weightKg)} · Estimasi ${order.turnaroundHours} jam", style = MaterialTheme.typography.bodySmall, color = WashMuted)
        Text(outletName, style = MaterialTheme.typography.bodySmall, color = WashMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ onOrder(order.id) }, Modifier.weight(1f), shape = MaterialTheme.shapes.small) { Text(if (order.isActive) "Lacak Pesanan" else "Lihat Rincian", style = MaterialTheme.typography.labelMedium) }
            FilledTonalButton({ onReceipt(order.id) }, Modifier.weight(1f).testTag("order_receipt_${order.id}"), shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = WashSoftBlue, contentColor = WashNavy)) { Text("Nota Digital", style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
fun OrderTrackingScreen(vm: MaxwashViewModel, orderId: String?, onNewOrder: () -> Unit,
    onLocation: (String) -> Unit, onReceipt: (String) -> Unit, onEdit: (String) -> Unit) {
    // A detail link stays on its exact order, even after completion or cancellation.
    val active = if (orderId == null) vm.orders.filter { it.isActive } else emptyList()
    var selectedId by rememberSaveable(vm.customer?.id, active.firstOrNull()?.id) { mutableStateOf<String?>(null) }
    val order = if (orderId != null) vm.order(orderId)
        else active.find { it.id == selectedId } ?: active.firstOrNull()
    if (orderId == null && order == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp)
            .testTag("active_orders_empty"), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            IconTile(Icons.Outlined.LocalLaundryService, Modifier.size(72.dp))
            Text("Belum ada pesanan", style = MaterialTheme.typography.headlineSmall)
            Text("Pesanan aktif akan muncul di sini.", color = WashMuted)
            CheckoutAction("Buat pesanan", onNewOrder, "add_order", Modifier.widthIn(min = 200.dp),
                enabled = vm.services.isNotEmpty() && vm.outlets.isNotEmpty(), icon = Icons.Outlined.Add)
        }
        return
    }
    if (order == null) {
        EmptyState("Pesanan tidak ditemukan", "Kembali ke daftar pesanan untuk memilih pesanan lain.", Modifier.testTag("order_missing"))
        return
    }
    val cancelState by vm.orderCancelUiState.collectAsState()
    key(order.id) {
        OrderDetailsScreen(order, vm.outlet(order.outletId), cancelState?.takeIf { it.orderId == order.id },
            onLocation = { onLocation(order.id) }, onReceipt = onReceipt, onEdit = { onEdit(order.id) },
            onCancel = { vm.requestOrderCancellation(order.id) }, onConfirmCancel = vm::confirmOrderCancellation,
            onDismissCancel = vm::dismissOrderCancellation, active = active, onSelect = { selectedId = it })
    }
}

@Composable
private fun OrderDetailsScreen(order: LaundryOrder, outlet: Outlet?, cancellation: OrderCancelUiState?,
    onLocation: () -> Unit, onReceipt: (String) -> Unit, onEdit: () -> Unit,
    onCancel: () -> Unit, onConfirmCancel: () -> Unit, onDismissCancel: () -> Unit,
    active: List<LaundryOrder>, onSelect: (String) -> Unit) {
    if (cancellation != null && !cancellation.saved) {
        CancelOrderSheet(order, cancellation, onConfirmCancel, onDismissCancel)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("order_details"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (active.size > 1) {
            var choosing by rememberSaveable { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${active.size} pesanan aktif", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ choosing = true }, Modifier.testTag("switch_order")) {
                    Text("Pilih pesanan")
                    Icon(Icons.Outlined.ExpandMore, null)
                }
            }
            if (choosing) WashSheet("Pilih pesanan aktif", Icons.Outlined.LocalLaundryService, { choosing = false }) {
                active.forEach { item ->
                    SheetChoice("#${item.orderCode}", item.id == order.id, Modifier.testTag("track_${item.id}"),
                        detail = "${item.service} · ${weight(item.weightKg)}\n${item.status.label} · ${item.date}") {
                        choosing = false
                        onSelect(item.id)
                    }
                }
            }
        }
        WashCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { SectionLabel("NOMOR PESANAN"); Pill("ESTIMASI ${order.turnaroundHours} JAM") }
            Text("#${order.orderCode}", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("detail_id"))
            Row(Modifier.fillMaxWidth().background(WashSoftBlue, MaterialTheme.shapes.small).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconTile(Icons.Outlined.DryCleaning, background = WashTeal, tint = Color.White)
                Column(Modifier.weight(1f)) {
                    Text(order.service, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("detail_service"))
                    Text(weight(order.weightKg), style = MaterialTheme.typography.bodySmall, color = WashMuted, modifier = Modifier.testTag("detail_weight"))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Total Biaya", style = MaterialTheme.typography.labelSmall, color = WashMuted)
                    Text(rupiah(order.total), style = MaterialTheme.typography.titleMedium, color = WashTeal, modifier = Modifier.testTag("detail_total"))
                }
            }
            Text("Diterima: ${order.date}", style = MaterialTheme.typography.bodySmall, color = WashMuted)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onLocation).testTag("detail_outlet_map")) {
                Icon(Icons.Outlined.Storefront, null, Modifier.size(18.dp), tint = WashTeal)
                Text("  ${outlet?.name.orEmpty()}", style = MaterialTheme.typography.bodySmall)
            }
            Text(outlet?.address.orEmpty(), style = MaterialTheme.typography.bodySmall, color = WashMuted)
            FilledTonalButton({ onReceipt(order.id) }, Modifier.fillMaxWidth().testTag("detail_receipt")) {
                Icon(Icons.Outlined.Receipt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Nota Digital (E-Receipt)")
            }
        }
        order.syncWarning?.let { warning ->
            Text("Perubahan ditolak. $warning", Modifier.testTag("order_sync_warning"),
                color = WashError, style = MaterialTheme.typography.bodyMedium)
        }
        if (order.isCancelled) {
            WashCard {
                Text("Pesanan Dibatalkan", Modifier.testTag("detail_status"), color = WashError,
                    style = MaterialTheme.typography.titleLarge)
            }
            OrderPickupDetails(order, onEdit, onCancel)
            return@Column
        }
        Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(WashBlue, WashTeal)), MaterialTheme.shapes.small).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Pill("TAHAP ${order.status.ordinal + 1} DARI ${LaundryStatus.entries.size}", Color.White, Color(0x33002346))
                Text("• ${if (order.isCompleted) "Selesai" else "Berjalan"}", color = WashMint, style = MaterialTheme.typography.labelSmall)
            }
            Text(order.status.label, color = Color.White, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("detail_status"))
            Text(order.status.description, color = Color(0xFFD3EBF5), style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Progres Pengerjaan", color = Color.White, style = MaterialTheme.typography.labelMedium)
                Text("${(order.progress * 100).toInt()}%", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
            LinearProgressIndicator(progress = { order.progress }, modifier = Modifier.fillMaxWidth().height(7.dp), color = WashMint, trackColor = Color(0x66002949))
            HorizontalDivider(color = Color(0x3377CFFF))
            Text("Estimasi Pengambilan · ${order.estimatedCollection}", color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        OrderPickupDetails(order, onEdit, onCancel)
        WashCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Rincian Pelacakan", style = MaterialTheme.typography.titleMedium)
                Text("${LaundryStatus.entries.size} Tahapan", style = MaterialTheme.typography.labelSmall, color = WashTeal)
            }
            LaundryStatus.entries.forEach { stage ->
                val current = stage == order.status
                val done = stage.ordinal < order.status.ordinal
                val event = order.history.find { it.status == stage }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(26.dp).background(if (done || current) WashTeal else WashLavender, CircleShape), contentAlignment = Alignment.Center) {
                            if (done) Icon(Icons.Outlined.Check, null, Modifier.size(17.dp), tint = Color.White)
                            else Box(Modifier.size(if (current) 12.dp else 6.dp).background(if (current) WashMint else Color(0xFFBDC6D6), CircleShape))
                        }
                        if (stage != LaundryStatus.COLLECTED) Box(Modifier.width(2.dp).height(42.dp).background(if (done) WashTeal else WashBorder))
                    }
                    Column(Modifier.weight(1f).background(if (current) WashSoftBlue else Color.Transparent, MaterialTheme.shapes.small).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stage.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = if (current) WashTeal else if (done) WashNavy else WashMuted)
                            if (current) Pill(if (order.isCompleted) "SELESAI" else "AKTIF") else if (done) Text("Selesai", style = MaterialTheme.typography.labelSmall, color = WashGreen)
                        }
                        Text(event?.time ?: "Menunggu tahapan sebelumnya", style = MaterialTheme.typography.bodySmall, color = WashMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderPickupDetails(order: LaundryOrder, onEdit: () -> Unit, onCancel: () -> Unit) {
    val address = order.pickupAddress?.takeIf { it.isNotBlank() } ?: return
    WashCard {
        Text("Penjemputan", style = MaterialTheme.typography.titleMedium)
        Text(address, Modifier.testTag("detail_pickup_address"))
        val startsAt = order.pickupStartsAt
        val endsAt = order.pickupEndsAt
        if (startsAt != null && endsAt != null) {
            Text(LocalTimeFormat.pickupWindow(startsAt, endsAt), Modifier.testTag("detail_pickup_schedule"),
                style = MaterialTheme.typography.bodySmall, color = WashMuted)
        }
        order.pickupNotes?.takeIf { it.isNotBlank() }?.let { Text("Catatan driver · $it", style = MaterialTheme.typography.bodySmall) }
        order.clothingNotes?.takeIf { it.isNotBlank() }?.let { Text("Catatan pakaian · $it", style = MaterialTheme.typography.bodySmall) }
        order.pickedUpAt?.let { Text("Dijemput · ${LocalTimeFormat.display(it)}", style = MaterialTheme.typography.bodySmall) }
        if (order.canChangePickup) {
            FilledTonalButton(onEdit, Modifier.fillMaxWidth().testTag("detail_edit_order")) { Text("Edit Pesanan") }
            OutlinedButton(onCancel, Modifier.fillMaxWidth().testTag("detail_cancel_order"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = WashError)) { Text("Batalkan Pesanan") }
        }
    }
}

@Composable
private fun CancelOrderSheet(order: LaundryOrder, state: OrderCancelUiState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    WashSheet("Batalkan pesanan?", Icons.Outlined.Cancel, onDismiss, busy = state.busy, destructive = true) {
        Text(if (order.canChangePickup) "Pesanan #${order.orderCode} akan dibatalkan. Rincian dan nota tetap tersedia di riwayat."
            else "Pembatalan sudah tidak tersedia untuk pesanan ini.")
        state.error?.let { Text(it, color = WashError) }
        Button(onConfirm, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("confirm_cancel_order"),
            shape = RoundedCornerShape(14.dp),
            enabled = !state.busy && order.canChangePickup,
            colors = ButtonDefaults.buttonColors(containerColor = WashError)) {
            Text(when {
                state.busy -> "Menyimpan…"
                state.error != null -> "Coba lagi"
                else -> "Ya, batalkan"
            })
        }
        SheetBack(onDismiss, enabled = !state.busy)
    }
}
