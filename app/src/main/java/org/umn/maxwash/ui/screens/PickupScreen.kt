package org.umn.maxwash.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.umn.maxwash.data.*
import org.umn.maxwash.ui.PickupLocationUiState
import org.umn.maxwash.ui.components.*
import org.umn.maxwash.ui.theme.*

@Composable
fun PickupScreen(draft: CheckoutDraft, outlets: List<Outlet>, onChange: (CheckoutDraft) -> Unit,
    onContinue: () -> Unit, feedback: (String) -> Unit, locationState: PickupLocationUiState,
    onLocate: () -> Unit, onCancelLocation: () -> Unit, onClearLocation: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val permission = rememberFeaturePermission(PermissionFeature.LOCATION, onGranted = onLocate)
    var explainLocation by rememberSaveable { mutableStateOf(false) }
    var editingAddress by rememberSaveable { mutableStateOf(false) }
    var editingSchedule by rememberSaveable { mutableStateOf(false) }
    var outletMenu by remember { mutableStateOf(false) }
    val outlet = outlets.find { it.id == draft.outletId }
    val deviceLocation = locationState.result as? PickupLocationResult.Found
    DisposableEffect(lifecycle, onCancelLocation) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) onCancelLocation() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(draft.collection) {
        if (draft.collection != CollectionMethod.PICKUP) {
            onChange(draft.copy(collection = CollectionMethod.PICKUP))
        }
    }
    fun openMap(address: String) {
        if (address.isBlank()) { feedback("Tambahkan alamat terlebih dahulu."); return }
        try { context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.google.com/maps/search/?api=1&query=${Uri.encode(address)}".toUri())) }
        catch (_: ActivityNotFoundException) { feedback("Aplikasi peta atau browser belum tersedia.") }
    }
    Column(Modifier.fillMaxSize().testTag("pickup_screen")) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(12.dp))
            PickupMap(draft.address, outlet?.address.orEmpty(), outlet?.name ?: "Pilih Outlet", true, ::openMap, feedback,
                devicePoint = draft.pickupPoint.takeIf { draft.pickupFromDevice }) { address, point ->
                if (!draft.pickupFromDevice && address == draft.address.trim()) onChange(draft.copy(pickupPoint = point))
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(WashSoftBlue).padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("collection_PICKUP"), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.DeliveryDining, null, Modifier.size(20.dp), tint = WashTeal)
                Spacer(Modifier.width(8.dp))
                Text(CollectionMethod.PICKUP.label, style = MaterialTheme.typography.labelLarge, color = WashTeal)
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFFB8F8E0), RoundedCornerShape(22.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Verified, null, Modifier.size(20.dp), tint = WashGreen)
                Text("Pilih alamat dan jadwal penjemputan Anda",
                    style = MaterialTheme.typography.labelMedium, color = WashGreen)
            }
            CheckoutCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Pill("⌂ Rumah (Alamat Penjemputan)")
                    Spacer(Modifier.weight(1f))
                    TextButton({ onCancelLocation(); editingAddress = true }, Modifier.testTag("pickup_edit_address")) { Text("Ubah ›") }
                }
                Text(draft.address.ifBlank { "Tambahkan alamat penjemputan" }, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.testTag("pickup_address"))
                OutlinedButton(onClick = {
                    when (permission.access) {
                        PermissionAccess.GRANTED -> permission.request()
                        PermissionAccess.SETTINGS -> permission.openSettings()
                        else -> explainLocation = true
                    }
                }, modifier = Modifier.fillMaxWidth().testTag("pickup_use_location"), enabled = !locationState.loading) {
                    if (locationState.loading) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(when {
                        locationState.loading -> "Mengambil lokasi…"
                        permission.access == PermissionAccess.SETTINGS -> "Buka pengaturan izin lokasi"
                        else -> "Gunakan lokasi saya"
                    })
                }
                val locationMessage = when {
                    permission.access in listOf(PermissionAccess.DENIED, PermissionAccess.SETTINGS) ||
                        locationState.result == PickupLocationResult.PermissionMissing -> "Izin lokasi tidak tersedia. Alamat tetap bisa diisi manual."
                    locationState.result == PickupLocationResult.ServicesDisabled -> "Lokasi perangkat nonaktif. Nyalakan lokasi atau isi alamat manual."
                    locationState.result == PickupLocationResult.Unavailable -> "Titik belum ditemukan. Coba lagi atau isi alamat manual."
                    draft.pickupFromDevice -> "Titik perangkat dipakai untuk penjemputan."
                    else -> null
                }
                locationMessage?.let { Text(it, Modifier.testTag("pickup_location_feedback"), style = MaterialTheme.typography.bodySmall, color = WashMuted) }
                if (locationState.result == PickupLocationResult.ServicesDisabled) {
                    TextButton({ context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("Pengaturan lokasi perangkat") }
                }
                Row(Modifier.fillMaxWidth().background(WashSoftBlue, RoundedCornerShape(10.dp)).padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.EditNote, null, Modifier.size(20.dp), tint = WashMuted)
                    Column {
                        Text("Catatan Patokan Driver:", style = MaterialTheme.typography.labelMedium)
                        Text(draft.addressNotes.ifBlank { "Tambahkan patokan agar alamat mudah ditemukan." }, style = MaterialTheme.typography.bodySmall, color = WashMuted)
                    }
                }
            }
            CheckoutCard(Modifier.clickable { editingSchedule = true }.testTag("pickup_schedule")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CheckoutIcon(Icons.Outlined.Schedule, background = Color(0xFFD0E9FF))
                    Column(Modifier.weight(1f)) {
                        Text("Jadwal Penjemputan", style = MaterialTheme.typography.labelMedium, color = WashMuted)
                        Text("${if (draft.pickupDay == 1) "Besok" else "Lusa"}, ${draft.pickupSlot} WIB", style = MaterialTheme.typography.titleSmall)
                    }
                    Icon(Icons.Outlined.EditCalendar, "Ubah jadwal", tint = WashMuted)
                }
            }
            Box {
                CheckoutCard(Modifier.clickable { outletMenu = true }.testTag("pickup_outlet")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(8.dp).background(WashGreen, CircleShape))
                        Column(Modifier.weight(1f)) {
                            Text(outlet?.name ?: "Pilih Outlet", style = MaterialTheme.typography.titleSmall)
                            Text(outlet?.address ?: "Belum ada outlet yang dipilih", style = MaterialTheme.typography.bodySmall, color = WashMuted)
                        }
                        Icon(Icons.Outlined.ExpandMore, "Pilih outlet", tint = WashTeal)
                    }
                    outlet?.let { Pill("Jam operasional · ${it.openingHours}", WashGreen, Color(0xFFB8F8E0)) }
                }
                if (outletMenu) OutletSheet(outlets, outlet?.id, "pickup_outlet_", { outletMenu = false }) { item ->
                    onChange(draft.copy(outletId = item.id))
                    outletMenu = false
                }
            }
        }
        CheckoutFooter {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Alamat & jadwal pilihan", style = MaterialTheme.typography.labelSmall, color = WashMuted)
                Text("Jemput ke Lokasi", style = MaterialTheme.typography.labelSmall, color = WashGreen)
            }
            CheckoutAction("Konfirmasi Lokasi Penjemputan  →",
                onContinue, "pickup_continue", Modifier.fillMaxWidth(), draft.address.isNotBlank() && outlet != null)
        }
    }
    if (explainLocation) WashSheet("Gunakan lokasi saat ini", Icons.Outlined.MyLocation, { explainLocation = false }) {
        Text("MAXWASH mengambil lokasi sekali untuk menentukan titik jemput. Saat terhubung ke internet, TomTom bisa menyarankan alamat. Kamu bisa memeriksanya sebelum menyimpan.")
        CheckoutAction("Lanjutkan", { explainLocation = false; permission.request() }, "pickup_request_location",
            Modifier.fillMaxWidth(), icon = Icons.Outlined.MyLocation)
        SheetBack({ explainLocation = false; editingAddress = true }, label = "Isi manual")
    }
    if (editingAddress || deviceLocation != null) key(deviceLocation) {
        fun closeAddress() { editingAddress = false; onClearLocation() }
        PickupAddressSheet(draft, deviceLocation, ::closeAddress) {
            onChange(it)
            closeAddress()
        }
    }
    if (editingSchedule) WashSheet("Jadwal penjemputan", Icons.Outlined.Event, { editingSchedule = false }) {
        listOf(1 to "Besok", 2 to "Lusa").forEach { (day, label) ->
            Text(label, style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PICKUP_SLOTS.forEachIndexed { index, slot ->
                    SheetChoice("$slot WIB", draft.pickupDay == day && draft.pickupSlot == slot,
                        Modifier.testTag("pickup_slot_${day}_$index").semantics { contentDescription = "$label, $slot WIB" }) {
                        onChange(draft.copy(pickupDay = day, pickupSlot = slot))
                        editingSchedule = false
                    }
                }
            }
        }
    }
}

@Composable
private fun PickupAddressSheet(draft: CheckoutDraft, device: PickupLocationResult.Found?, onDismiss: () -> Unit, onSave: (CheckoutDraft) -> Unit) {
    var address by rememberSaveable { mutableStateOf(if (device == null) draft.address else device.address.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(if (device == null) draft.addressNotes else "") }
    WashSheet("Alamat penjemputan", Icons.Outlined.LocationOn, onDismiss, closeLabel = "Tutup tanpa menyimpan") {
        if (device != null) {
            Text(if (device.approximate) "Titik lokasi masih perkiraan. Periksa alamat sebelum menyimpan."
                else "Lokasi ditemukan. Periksa kembali nomor rumah dan alamatnya.",
                Modifier.fillMaxWidth().testTag("pickup_device_point")
                    .background(WashSoftBlue, RoundedCornerShape(12.dp)).padding(12.dp),
                style = MaterialTheme.typography.bodyMedium, color = WashTeal)
        }
        SheetField("Alamat lengkap", "Nama jalan, nomor rumah, kelurahan, dan kota",
            address, { address = it }, "pickup_address_input", 3)
        SheetField("Catatan untuk kurir (opsional)", "Misalnya, pagar biru di sebelah minimarket",
            notes, { notes = it }, "pickup_notes_input", 2)
        CheckoutAction("Simpan alamat", {
            val nextAddress = address.trim()
            onSave(draft.copy(address = nextAddress, addressNotes = notes.trim(),
                pickupPoint = device?.point ?: draft.pickupPoint.takeIf { nextAddress == draft.address },
                pickupFromDevice = device != null || (draft.pickupFromDevice && nextAddress == draft.address)))
        }, "pickup_address_save", Modifier.fillMaxWidth(), enabled = address.isNotBlank(), icon = Icons.Outlined.Check)
    }
}

