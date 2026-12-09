package org.umn.maxwash.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.LaundryOrder
import org.umn.maxwash.data.LocalTimeFormat
import org.umn.maxwash.data.OrderPickupEdit
import org.umn.maxwash.ui.OrderEditUiState
import org.umn.maxwash.ui.components.EmptyState
import org.umn.maxwash.ui.components.WashField
import org.umn.maxwash.ui.theme.WashError
import org.umn.maxwash.ui.theme.WashMuted

@Composable
fun EditOrderScreen(order: LaundryOrder?, state: OrderEditUiState?, onChange: (OrderPickupEdit) -> Unit, onSave: () -> Unit) {
    if (order == null || !order.canChangePickup) {
        if (order == null) {
            EmptyState("Pesanan tidak ditemukan", "Kembali ke daftar pesanan untuk memilih pesanan lain.")
        } else {
            val reason = when {
                order.isCancelled -> "Pesanan sudah dibatalkan."
                order.isLegacy -> "Pesanan arsip hanya dapat dilihat."
                else -> "Pesanan tidak lagi tersedia untuk diedit."
            }
            EmptyState("Pesanan tidak bisa diedit", reason)
        }
        return
    }
    if (state == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    BackHandler(enabled = state.busy) {}
    val draft = state.draft
    val enabled = !state.busy && !state.saved
    Column(Modifier.fillMaxSize().testTag("edit_order_screen")) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("#${order.orderCode}", style = MaterialTheme.typography.titleMedium)
            WashField(draft.address, { onChange(draft.copy(address = it)) }, "Alamat Penjemputan", "edit_order_address",
                multiline = true, enabled = enabled)
            ScheduleField(order, state, enabled, onChange)
            WashField(draft.pickupNotes, { onChange(draft.copy(pickupNotes = it)) }, "Catatan Driver", "edit_order_pickup_notes",
                multiline = true, enabled = enabled)
            WashField(draft.clothingNotes, { onChange(draft.copy(clothingNotes = it)) }, "Catatan Pakaian", "edit_order_clothing_notes",
                multiline = true, enabled = enabled)
        }
        CheckoutFooter {
            state.error?.let { Text(it, color = WashError, style = MaterialTheme.typography.bodySmall) }
            CheckoutAction(when {
                state.busy -> "Menyimpan…"
                state.error != null -> "Coba lagi"
                else -> "Simpan Perubahan"
            }, onSave, "save_order_edit", Modifier.fillMaxWidth(), enabled && draft.address.isNotBlank())
        }
    }
}

@Composable
private fun ScheduleField(order: LaundryOrder, state: OrderEditUiState, enabled: Boolean, onChange: (OrderPickupEdit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val draft = state.draft
    val startsAt = draft.newWindow?.startsAt ?: order.pickupStartsAt
    val endsAt = draft.newWindow?.endsAt ?: order.pickupEndsAt
    Column {
        Text("Jadwal Penjemputan", style = MaterialTheme.typography.labelMedium)
        if (startsAt != null && endsAt != null) {
            Text(LocalTimeFormat.pickupWindow(startsAt, endsAt), Modifier.padding(top = 4.dp), color = WashMuted)
        }
        Box {
            OutlinedButton({ expanded = true }, Modifier.testTag("edit_order_schedule"), enabled = enabled) { Text("Ubah Jadwal") }
            if (expanded && enabled) WashSheet("Ubah jadwal penjemputan", Icons.Outlined.Event, { expanded = false }) {
                SheetChoice("Pertahankan jadwal", draft.newWindow == null) {
                    onChange(draft.copy(newWindow = null))
                    expanded = false
                }
                state.schedules.forEachIndexed { index, option ->
                    SheetChoice(option.label, draft.newWindow == option.window, Modifier.testTag("edit_order_schedule_$index")) {
                        onChange(draft.copy(newWindow = option.window))
                        expanded = false
                    }
                }
            }
        }
    }
}
