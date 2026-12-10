package org.umn.maxwash.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.Locale
import org.umn.maxwash.ui.MaxwashViewModel
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

@Composable
fun HomeScreen(vm: MaxwashViewModel, onOrder: (String) -> Unit, navigate: (String) -> Unit) {
    val customer = vm.customer ?: return
    var promoId by rememberSaveable { mutableStateOf<String?>(null) }
    vm.promotions.find { it.id == promoId }?.let { promotion ->
        WashSheet(promotion.title, Icons.Outlined.LocalOffer, { promoId = null }) {
            Text(promotion.message)
            CheckoutAction("Mengerti", { promoId = null }, "promo_info_close", Modifier.fillMaxWidth())
        }
    }
    val active = vm.orders.firstOrNull { it.isActive }
    val latest = vm.notifications.firstOrNull()
    val monthOrders = vm.monthOrders
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(
            "Halo, ${customer.name.substringBefore(" ")} 👋",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.testTag("home_greeting")
        )
        if (customer.notificationEnabled) NotificationReminder(customer.id)
        if (active != null) WashCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("ORDER #${active.orderCode}", Modifier.weight(1f).testTag("home_order_id"), style = MaterialTheme.typography.titleMedium)
                StatusPill(active.status)
            }
            Row(Modifier.fillMaxWidth().background(WashSoftBlue, MaterialTheme.shapes.medium).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconTile(Icons.Outlined.Update, background = Color.White)
                Column(Modifier.weight(1f)) {
                    Text("Perkiraan Siap", style = MaterialTheme.typography.bodySmall, color = WashMuted)
                    Text(active.estimatedCollection, style = MaterialTheme.typography.labelMedium)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Layanan", style = MaterialTheme.typography.bodySmall, color = WashMuted)
                    Text(active.service, style = MaterialTheme.typography.labelMedium, color = WashTeal, modifier = Modifier.testTag("home_order_service"))
                    Text(weight(active.weightKg), style = MaterialTheme.typography.labelSmall, color = WashTeal, modifier = Modifier.testTag("home_order_weight"))
                }
            }
            PrimaryButton("Lacak Pesanan →", { onOrder(active.id) }, Modifier.testTag("home_track"))
        } else WashCard {
            EmptyState("Belum ada pesanan aktif", "Pilih layanan cucian melalui menu Layanan.", Modifier.testTag("home_orders_empty"))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Menu Utama", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton({ navigate("history") }) { Text("Semua Pesanan") }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    Triple("Layanan", Icons.Outlined.LocalLaundryService, "pickup"),
                    Triple("Cek Tarif", Icons.Outlined.Calculate, "rates"),
                    Triple("Nota Digital", Icons.AutoMirrored.Outlined.ReceiptLong, "receipts")
                ).forEach { (label, icon, route) ->
                    Surface(onClick = { navigate(route) }, shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp,
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag("home_menu_${label.replace(' ', '_')}")) {
                        Column(Modifier.padding(horizontal = 4.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(icon, null, Modifier.size(26.dp), tint = WashTeal)
                            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        WashCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Triple("Bulan Ini", monthOrders.size.toString(), "Pesanan"),
                    Triple("Total Cucian", String.format(Locale.US, "%.1f", vm.orders.sumOf { it.weightKg }), "Kilogram"),
                    Triple("Pesanan Aktif", vm.orders.count { it.isActive }.toString(), "Berjalan")).forEach { (label, value, suffix) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = WashMuted)
                        Text(value, style = MaterialTheme.typography.headlineSmall, color = WashTeal)
                        Text(suffix, style = MaterialTheme.typography.bodySmall, color = WashMuted)
                    }
                }
            }
        }
        vm.promotions.forEach { promotion -> Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(WashBlue, WashTeal)), MaterialTheme.shapes.large).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.LocalOffer, null, tint = Color.White)
            Column(Modifier.weight(1f)) {
                Text("PROMO SPESIAL", style = MaterialTheme.typography.labelSmall, color = Color.White)
                Text(promotion.title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            FilledTonalButton({ promoId = promotion.id }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.White, contentColor = WashTeal)) { Text("Info") }
        } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Aktivitas Terakhir", style = MaterialTheme.typography.titleSmall)
            TextButton({ navigate("notifications") }) { Text("Lihat Semua") }
        }
        if (latest != null) WashCard(Modifier.clickable { vm.markRead(latest.id); onOrder(latest.orderId) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconTile(Icons.Outlined.CheckCircle, tint = WashGreen)
                Column { Text(latest.title, style = MaterialTheme.typography.titleSmall); Text("#${latest.orderCode} · ${latest.time}", style = MaterialTheme.typography.bodySmall, color = WashMuted) }
            }
        } else Text("Belum ada aktivitas laundry.", color = WashMuted)
    }
}

@Composable
private fun NotificationReminder(customerId: String) {
    var dismissed by rememberSaveable(customerId) { mutableStateOf(false) }
    if (dismissed) return
    val prompt = rememberNotificationPrompt() ?: return
    Surface(Modifier.fillMaxWidth().testTag("home_notification_reminder"),
        shape = MaterialTheme.shapes.large, color = WashSoftBlue) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Outlined.NotificationsActive, background = Color.White)
            Column(Modifier.weight(1f)) {
                Text(prompt.title, style = MaterialTheme.typography.titleSmall, color = WashNavy)
                Spacer(Modifier.height(4.dp))
                Text(prompt.message,
                    style = MaterialTheme.typography.bodyMedium, color = WashNavy)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(prompt.action, Modifier.testTag("home_enable_notifications")) {
                        Text(prompt.button)
                    }
                    TextButton({ dismissed = true }, Modifier.testTag("home_defer_notifications")) {
                        Text("Nanti saja")
                    }
                }
            }
        }
    }
}
