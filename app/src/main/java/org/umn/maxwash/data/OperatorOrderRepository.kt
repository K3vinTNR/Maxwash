package org.umn.maxwash.data

import org.umn.maxwash.data.local.OperatorOrderStore
import org.umn.maxwash.data.remote.OperatorOrderDto
import org.umn.maxwash.data.remote.SupabaseFailure

internal class OperatorOrderRepository(
    private val local: OperatorOrderStore,
    private val advanceRemote: suspend (String, String, LaundryStatus) -> OperatorOrderDto,
    private val detailsRemote: suspend (String, String) -> OperatorOrderDetails,
    private val scheduleSync: (String) -> Unit
) {
    fun observe(uid: String) = local.observe(uid)

    fun retry(uid: String) = scheduleSync(uid)

    suspend fun details(uid: String, id: String): OperatorOrderDetails {
        require(local.order(uid, id).inHistory) { "Rincian tersedia untuk pesanan di Riwayat." }
        return try {
            detailsRemote(uid, id)
        } catch (failure: SupabaseFailure) {
            if (failure.reason == "OPERATOR_REQUIRED") local.revokeAccess(uid)
            throw failure
        }
    }

    suspend fun advance(uid: String, id: String, expected: LaundryStatus) {
        val localOrder = local.order(uid, id)
        require(localOrder.status == expected && localOrder.nextStatus != null) {
            "Status pesanan sudah berubah. Pilih kembali pesanan dari daftar."
        }
        try {
            val confirmed = advanceRemote(uid, id, expected)
            check(confirmed.id == id && confirmed.status == localOrder.nextStatus?.name)
            local.save(uid, listOf(confirmed))
        } catch (failure: SupabaseFailure) {
            if (failure.reason == "OPERATOR_REQUIRED") local.revokeAccess(uid)
            throw failure
        } finally {
            // A timeout can happen after a server commit. Pull before another advancement.
            scheduleSync(uid)
        }
    }
}
