package org.umn.maxwash.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.theme.WashError
import org.umn.maxwash.ui.theme.WashGreen
import org.umn.maxwash.ui.theme.WashMuted
import org.umn.maxwash.ui.theme.WashSoftBlue
import org.umn.maxwash.ui.theme.WashTeal

@Composable
fun SyncIndicator(state: SyncStatus) {
    val label = when (state.stage) {
        SyncStage.OFFLINE -> if (state.pending > 0) "Offline · Pending ${state.pending}" else "Offline"
        SyncStage.PENDING -> if (state.pending > 0) "Pending ${state.pending}" else "Menunggu sinkronisasi"
        SyncStage.SYNCING -> "Syncing"
        SyncStage.SYNCED -> "Synced"
        SyncStage.FAILED -> "Failed"
    }
    val detail = when (state.stage) {
        SyncStage.OFFLINE -> state.detail ?: "Perubahan tersimpan di perangkat dan dikirim saat online."
        SyncStage.FAILED -> state.detail
        else -> null
    }
    val tint = when (state.stage) {
        SyncStage.SYNCED -> WashGreen
        SyncStage.FAILED -> WashError
        else -> WashTeal
    }
    Surface(modifier = Modifier.fillMaxWidth().testTag("sync_status"), color = WashSoftBlue) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.stage == SyncStage.SYNCING) {
                CircularProgressIndicator(Modifier.size(12.dp), color = tint, strokeWidth = 2.dp)
            }
            Column {
                Text(label, color = tint, style = MaterialTheme.typography.labelMedium)
                if (detail != null) Text(detail, color = WashMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
