package org.umn.maxwash.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.Outlet
import org.umn.maxwash.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WashSheet(
    title: String, icon: ImageVector, onDismiss: () -> Unit,
    busy: Boolean = false, destructive: Boolean = false, closeLabel: String = "Tutup",
    content: @Composable ColumnScope.() -> Unit
) {
    val locked by rememberUpdatedState(busy)
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || !locked })
    ModalBottomSheet(
        onDismissRequest = { if (!locked) onDismiss() }, sheetState = state,
        containerColor = Color.White, contentColor = WashNavy,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CheckoutIcon(icon, color = if (destructive) WashError else WashTeal,
                    background = if (destructive) WashError.copy(alpha = .09f) else WashSoftBlue)
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                IconButton(onDismiss, enabled = !busy, modifier = Modifier.testTag("sheet_close")) {
                    Icon(Icons.Outlined.Close, closeLabel, tint = WashMuted)
                }
            }
            content()
        }
    }
}

@Composable
internal fun OutletSheet(outlets: List<Outlet>, selectedId: String?, tagPrefix: String,
    onDismiss: () -> Unit, onSelect: (Outlet) -> Unit) {
    WashSheet("Pilih outlet", Icons.Outlined.Storefront, onDismiss) {
        if (outlets.isEmpty()) Text("Belum ada outlet tersedia.", color = WashMuted)
        outlets.forEach { item ->
            SheetChoice(item.name, item.id == selectedId, Modifier.testTag("$tagPrefix${item.id}"),
                detail = "${item.address}\n${item.openingHours}") { onSelect(item) }
        }
    }
}

@Composable
internal fun SheetChoice(label: String, selected: Boolean, modifier: Modifier = Modifier,
    detail: String? = null, onClick: () -> Unit) {
    Surface(modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(14.dp), color = if (selected) WashSoftBlue else Color.White,
        border = BorderStroke(1.dp, if (selected) WashTeal else WashBorder)) {
        Row(Modifier.heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = if (selected) WashTeal else WashNavy)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = WashMuted)
            }
            RadioButton(selected, onClick = null)
        }
    }
}

@Composable
internal fun SheetField(label: String, hint: String, value: String, onChange: (String) -> Unit, tag: String,
    lines: Int = 1, keyboard: KeyboardType = KeyboardType.Text, error: String? = null, enabled: Boolean = true) {
    val password = keyboard == KeyboardType.Password
    var visible by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(value, onChange, Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = label },
            enabled = enabled, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else lines + 2,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
            trailingIcon = if (password) ({
                IconButton({ visible = !visible }, enabled = enabled) {
                    Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        if (visible) "Sembunyikan kata sandi" else "Tampilkan kata sandi")
                }
            }) else null,
            placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium, color = WashMuted) },
            isError = error != null, supportingText = if (error != null) ({ Text(error) }) else null,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Color(0xFFBACAD5),
                unfocusedContainerColor = WashBackground))
    }
}

@Composable
internal fun SheetBack(onClick: () -> Unit, enabled: Boolean = true, label: String = "Kembali") {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled,
        shape = RoundedCornerShape(14.dp)) { Text(label) }
}
