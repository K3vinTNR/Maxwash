package org.umn.maxwash.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.OperatorSummary
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.theme.WashBorder
import org.umn.maxwash.ui.theme.WashMuted
import org.umn.maxwash.ui.theme.WashTeal
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun OperatorMetrics(summary: OperatorSummary?, sync: SyncStatus?) {
    val format = remember { NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CheckoutCard(Modifier.testTag("operator_transactions_card")) {
            MetricHeader("Total Transaksi", summary?.let { format.format(it.totalTransactions) },
                Icons.AutoMirrored.Outlined.ReceiptLong, "operator_transaction_total")
            summary?.outlets?.forEach { outlet ->
                HorizontalDivider(color = WashBorder)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Transaksi ${outlet.name}", Modifier.weight(1f), color = WashMuted,
                        style = MaterialTheme.typography.bodyMedium)
                    Text(format.format(outlet.transactions), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        CheckoutCard(Modifier.testTag("operator_customers_card")) {
            MetricHeader("Total Pelanggan", summary?.let { format.format(it.totalCustomers) },
                Icons.Outlined.People, "operator_customer_total")
        }
        if (summary == null) {
            Text(if (sync?.stage == SyncStage.OFFLINE) "Sambungkan internet untuk memuat ringkasan."
                else if (sync?.stage == SyncStage.FAILED) "Ringkasan belum bisa dimuat. Coba segarkan kembali."
                else "Memuat ringkasan…", color = WashMuted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun MetricHeader(title: String, value: String?, icon: ImageVector, valueTag: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CheckoutIcon(icon)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(value ?: "—", Modifier.testTag(valueTag), color = WashTeal,
            style = MaterialTheme.typography.headlineMedium)
    }
}
