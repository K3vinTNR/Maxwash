package org.umn.maxwash.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.*
import org.umn.maxwash.ui.components.EmptyState
import org.umn.maxwash.ui.components.rupiah
import org.umn.maxwash.ui.theme.*

@Composable
fun RatesScreen(draft: CheckoutDraft, services: List<LaundryService>, onBook: (CheckoutDraft) -> Unit) {
    var serviceId by rememberSaveable { mutableStateOf(draft.serviceId) }
    var weight by rememberSaveable { mutableStateOf(draft.weightInput.ifBlank { "1" }) }
    val catalog = services.inCheckoutOrder()
    if (catalog.isEmpty()) {
        EmptyState("Tarif belum tersedia", "Daftar harga akan muncul setelah katalog layanan dimuat.", Modifier.padding(20.dp))
        return
    }
    val service = catalog.firstOrNull { it.id == serviceId } ?: catalog.first()
    val estimate = draft.copy(serviceId = service.id, weightInput = weight)
    val kg = estimate.weightKg
    val quote = estimate.quote(service)
    val valid = kg != null && quote.subtotal > 0

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Hitung biaya laundry", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            CheckoutCard {
                Text("Berat cucian", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalIconButton({ weight = adjustWeight(kg, -1) }, enabled = kg != null && kg > 1) {
                        Icon(Icons.Outlined.Remove, "Kurangi satu kilogram")
                    }
                    OutlinedTextField(weight, { weight = it }, Modifier.weight(1f).testTag("rates_weight")
                        .semantics { contentDescription = "Berat cucian dalam kilogram" },
                        singleLine = true, suffix = { Text("kg") }, shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = weight.isNotBlank() && !valid)
                    FilledTonalIconButton({ weight = adjustWeight(kg, 1) }, enabled = kg == null || kg <= 99) {
                        Icon(Icons.Outlined.Add, "Tambah satu kilogram")
                    }
                }
                Text(if (valid) "Bisa pakai desimal, misalnya 2,5 kg." else "Masukkan berat lebih dari 0 hingga 100 kg.",
                    style = MaterialTheme.typography.bodySmall, color = if (valid) WashMuted else WashError)
            }
            Text("Pilih layanan", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                catalog.forEach { item ->
                    RateOption(item, item.id == service.id) { serviceId = item.id }
                }
            }
            Text("Harga akhir mengikuti berat hasil timbangan dan pilihan saat checkout.",
                style = MaterialTheme.typography.bodySmall, color = WashMuted)
        }
        CheckoutFooter {
            if (valid) {
                Text("${service.checkoutName} · $weight kg × ${rupiah(service.pricePerKg)}",
                    style = MaterialTheme.typography.bodySmall, color = WashMuted)
                if (quote.detergent > 0) Text("Detergen hipoalergenik +${rupiah(quote.detergent)}")
                if (quote.discount > 0) Text("Promo ${draft.promoCode} −${rupiah(quote.discount)}", color = WashGreen)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Estimasi total", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(if (valid) rupiah(quote.total) else "—", Modifier.testTag("rates_total"),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = WashTeal)
            }
            CheckoutAction("Lanjut ke penjemputan", { onBook(estimate) }, "rates_continue",
                Modifier.fillMaxWidth(), enabled = valid, icon = Icons.Outlined.LocalShipping)
        }
    }
}

private fun adjustWeight(kg: Double?, delta: Int) =
    ((kg ?: 0.0).toBigDecimal() + delta.toBigDecimal()).stripTrailingZeros().toPlainString().replace('.', ',')

@Composable
private fun RateOption(service: LaundryService, selected: Boolean, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().testTag("rate_${service.id}")
        .selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(18.dp), color = if (selected) WashSoftBlue else Color.White,
        border = if (selected) BorderStroke(1.5.dp, WashTeal) else BorderStroke(1.dp, WashBorder)) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CheckoutIcon(service.serviceIcon, color = if (selected) Color.White else WashTeal,
                background = if (selected) WashTeal else WashSoftBlue)
            Column(Modifier.weight(1f)) {
                Text(service.checkoutName, style = MaterialTheme.typography.titleSmall, color = WashNavy)
                Text("Estimasi ${service.turnaroundHours} jam", style = MaterialTheme.typography.bodySmall, color = WashMuted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(rupiah(service.pricePerKg), fontWeight = FontWeight.Bold, color = WashTeal)
                Text("per kg", style = MaterialTheme.typography.bodySmall, color = WashMuted)
            }
        }
    }
}
