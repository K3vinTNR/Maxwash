package org.umn.maxwash.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.ui.MaxwashViewModel
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

private const val STEPS = 3

/** Shown once after an account is created on this device. Finishing or skipping clears the marker in Room. */
@Composable
fun OnboardingScreen(vm: MaxwashViewModel) {
    val customer = vm.customer ?: return
    val pager = rememberPagerState { STEPS }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var address by rememberSaveable(customer.id) { mutableStateOf(customer.address) }
    var fragrance by rememberSaveable(customer.id) { mutableStateOf(customer.fragrance) }
    var saving by remember { mutableStateOf(false) }
    val step = pager.currentPage
    fun goTo(page: Int) {
        focus.clearFocus()
        scope.launch { pager.animateScrollToPage(page) }
    }
    fun finish(save: Boolean) {
        if (saving) return
        saving = true
        focus.clearFocus()
        // On failure the shared snackbar explains the error and the entered details stay here.
        scope.launch(Dispatchers.Main.immediate) {
            if (save) vm.completeOnboarding(address, fragrance) else vm.skipOnboarding()
            saving = false
        }
    }
    BackHandler(enabled = step > 0 || saving) { if (!saving) goTo(step - 1) }

    Column(Modifier.fillMaxSize().testTag("onboarding_screen")) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WashLogo()
            Text("Langkah ${step + 1} dari $STEPS", Modifier.weight(1f).testTag("onboarding_step"),
                style = MaterialTheme.typography.labelMedium, color = WashMuted)
            TextButton({ finish(save = false) }, Modifier.heightIn(min = 48.dp).testTag("onboarding_skip"), enabled = !saving) {
                Text("Lewati")
            }
        }
        LinearProgressIndicator(progress = { (step + 1f) / STEPS },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), trackColor = WashLavender)
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !saving,
            verticalAlignment = Alignment.Top) { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                when (page) {
                    0 -> OrderingStep(customer.name.substringBefore(' '))
                    1 -> TrackingStep()
                    else -> PickupSetupStep(address, { address = it }, vm.fragrances, fragrance, { fragrance = it }, !saving)
                }
            }
        }
        CheckoutFooter {
            // One row keeps the next button at the same height on every step.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (step > 0) OutlinedButton({ goTo(step - 1) }, Modifier.heightIn(min = 48.dp).testTag("onboarding_back"),
                    enabled = !saving, shape = MaterialTheme.shapes.small) { Text("Kembali") }
                PrimaryButton(when {
                    saving -> "Menyimpan…"
                    step < STEPS - 1 -> "Lanjut"
                    else -> "Mulai pakai MAXWASH"
                }, { if (step < STEPS - 1) goTo(step + 1) else finish(save = true) },
                    Modifier.weight(1f).testTag("onboarding_next"), enabled = !saving)
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, message: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
        Text(message, style = MaterialTheme.typography.bodyLarge, color = WashMuted)
    }
}

@Composable
private fun OrderingStep(name: String) {
    StepTitle("Halo, $name. Cucian dijemput dari rumah.", "Pesanan dibuat dalam tiga langkah dari menu Layanan.")
    WashCard {
        OrderingRow(Icons.Outlined.LocationOn, "Atur penjemputan", "Isi alamat, pilih outlet, lalu pilih jadwal besok atau lusa.")
        OrderingRow(Icons.Outlined.LocalLaundryService, "Pilih layanan", "Tentukan perawatan, aroma, dan perkiraan berat cucian.")
        OrderingRow(Icons.Outlined.Payments, "Pilih pembayaran", "QRIS atau virtual account. Pembayaran masih berupa simulasi.")
    }
}

@Composable
private fun OrderingRow(icon: ImageVector, title: String, message: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = WashMuted)
        }
    }
}

@Composable
private fun TrackingStep() {
    StepTitle("Pantau sampai siap diambil.", "Setiap pesanan melewati enam tahap. Lihat posisinya di menu Pesanan.")
    WashCard {
        LaundryStatus.entries.forEachIndexed { index, status ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(32.dp).background(WashSoftBlue, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = WashTeal)
                }
                Text(status.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    Text("Alamat, jadwal, dan pesanan masih bisa diubah atau dibatalkan sebelum cucian dijemput.",
        style = MaterialTheme.typography.bodyMedium, color = WashMuted)
}

@Composable
private fun PickupSetupStep(address: String, onAddress: (String) -> Unit, fragrances: List<String>,
    fragrance: String, onFragrance: (String) -> Unit, enabled: Boolean) {
    StepTitle("Siapkan penjemputan pertama.", "Keduanya opsional dan bisa diubah kapan saja di Profil.")
    SheetField("Alamat penjemputan", "Nama jalan, nomor rumah, kelurahan, dan kota", address, onAddress,
        "onboarding_address", lines = 3, enabled = enabled)
    if (fragrances.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Aroma parfum favorit", style = MaterialTheme.typography.titleSmall)
        fragrances.forEachIndexed { index, value ->
            SheetChoice(value, fragrance == value, Modifier.testTag("onboarding_fragrance_$index")) {
                if (enabled) onFragrance(value)
            }
        }
    }
}
