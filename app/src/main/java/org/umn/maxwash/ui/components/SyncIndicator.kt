package org.umn.maxwash.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.theme.WashError
import org.umn.maxwash.ui.theme.WashMuted
import org.umn.maxwash.ui.theme.WashSoftBlue
import org.umn.maxwash.ui.theme.WashTeal

@Composable
fun SyncIndicator(state: SyncStatus) {
    val label = when (state.stage) {
        SyncStage.OFFLINE -> "Tidak terhubung"
        SyncStage.PENDING, SyncStage.SYNCING, SyncStage.SYNCED -> return
        SyncStage.FAILED -> "Pembaruan gagal"
    }
    val detail = when (state.stage) {
        SyncStage.OFFLINE -> state.detail ?: if (state.pending > 0)
            "${state.pending} perubahan akan dikirim saat tersambung." else "Sambungkan internet untuk memperbarui pesanan."
        SyncStage.FAILED -> state.detail
        else -> null
    }
    val tint = if (state.stage == SyncStage.FAILED) WashError else WashTeal
    Surface(modifier = Modifier.fillMaxWidth().testTag("sync_status"), color = WashSoftBlue) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
            Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
            if (detail != null) Text(detail, color = WashMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
