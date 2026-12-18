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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.ui.theme.WashError
import org.umn.maxwash.ui.theme.WashGreen
import org.umn.maxwash.ui.theme.WashMuted
import org.umn.maxwash.ui.theme.WashSoftBlue
import org.umn.maxwash.ui.theme.WashTeal

private const val SYNCED_NOTICE_MS = 5_000L

internal data class SyncNotice(val label: String, val detail: String?)

/** Online use stays quiet. [offlineChanges] counts edits made offline whose delivery still has to be shown. */
internal fun syncNotice(state: SyncStatus, offlineChanges: Int): SyncNotice? = when (state.stage) {
    SyncStage.OFFLINE -> SyncNotice("Offline", state.detail ?: if (state.pending > 0)
        "${state.pending} perubahan tersimpan di perangkat dan dikirim saat tersambung."
        else "Sambungkan internet untuk memperbarui pesanan.")
    SyncStage.FAILED -> SyncNotice("Pembaruan gagal", state.detail)
    SyncStage.PENDING, SyncStage.SYNCING -> if (offlineChanges > 0)
        SyncNotice("Online kembali", "Mengirim $offlineChanges perubahan…") else null
    SyncStage.SYNCED -> if (offlineChanges > 0)
        SyncNotice("Online · Tersinkron", "Perubahan saat offline sudah tersimpan di server.") else null
}

@Composable
fun SyncIndicator(state: SyncStatus, accountId: String?) {
    // Saved so a rotation between reconnecting and finishing does not lose the confirmation.
    var offlineChanges by rememberSaveable(accountId) { mutableIntStateOf(0) }
    LaunchedEffect(accountId, state) {
        when (state.stage) {
            SyncStage.OFFLINE -> offlineChanges = state.pending
            SyncStage.SYNCED -> if (offlineChanges > 0) {
                delay(SYNCED_NOTICE_MS)
                offlineChanges = 0
            }
            else -> Unit
        }
    }
    val notice = syncNotice(state, offlineChanges) ?: return
    val tint = when (state.stage) {
        SyncStage.FAILED -> WashError
        SyncStage.SYNCED -> WashGreen
        else -> WashTeal
    }
    Surface(modifier = Modifier.fillMaxWidth().testTag("sync_status").semantics { liveRegion = LiveRegionMode.Polite },
        color = WashSoftBlue) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.stage == SyncStage.PENDING || state.stage == SyncStage.SYNCING)
                CircularProgressIndicator(Modifier.size(14.dp), color = tint, strokeWidth = 2.dp)
            Column {
                Text(notice.label, color = tint, style = MaterialTheme.typography.labelMedium)
                notice.detail?.let { Text(it, color = WashMuted, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
