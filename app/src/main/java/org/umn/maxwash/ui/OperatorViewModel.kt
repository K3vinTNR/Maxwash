package org.umn.maxwash.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.umn.maxwash.MaxwashApplication
import org.umn.maxwash.data.OperatorOrder
import org.umn.maxwash.data.OperatorOrderDetails
import org.umn.maxwash.data.OperatorQueue

internal data class OperatorUiState(
    val uid: String? = null,
    val queue: OperatorQueue = OperatorQueue(),
    val confirmation: OperatorOrder? = null,
    val details: OperatorOrderDetailsUiState? = null,
    val savingId: String? = null,
    val success: String? = null,
    val error: String? = null
)

internal data class OperatorOrderDetailsUiState(
    val order: OperatorOrder,
    val details: OperatorOrderDetails? = null,
    val error: String? = null
)

internal class OperatorViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as MaxwashApplication).operatorRepository
    private val state = MutableStateFlow(OperatorUiState())
    val uiState = state.asStateFlow()
    private var observer: Job? = null
    private var detailsJob: Job? = null

    fun bind(uid: String) {
        if (state.value.uid == uid) return
        observer?.cancel()
        detailsJob?.cancel()
        state.value = OperatorUiState(uid = uid)
        observer = viewModelScope.launch {
            repository.observe(uid).collect { queue ->
                state.update { current ->
                    if (current.uid != uid) current else current.copy(queue = queue,
                        details = current.details?.takeIf { detail -> queue.orders.any { it.id == detail.order.id && it.inHistory } })
                }
            }
        }
    }

    fun clearSuccess() { state.update { it.copy(success = null) } }

    fun selectOrder(id: String) {
        state.update { previous ->
            if (previous.savingId != null) previous else previous.copy(
                confirmation = previous.queue.orders.find { it.id == id && it.nextStatus != null }, error = null, success = null
            )
        }
    }

    fun dismissConfirmation() { state.update { it.copy(confirmation = null) } }

    fun openDetails(id: String) {
        val current = state.value
        val uid = current.uid ?: return
        val order = current.queue.orders.find { it.id == id && it.inHistory } ?: return
        val displayed = current.details
        if (displayed != null && displayed.order.id == id && displayed.error == null) return
        detailsJob?.cancel()
        val pending = OperatorOrderDetailsUiState(order)
        state.value = current.copy(confirmation = null, details = pending)
        detailsJob = viewModelScope.launch {
            val result = try {
                pending.copy(details = repository.details(uid, id))
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                pending.copy(error = (failure as? IllegalArgumentException)?.message
                    ?: "Rincian pesanan belum bisa dimuat. Silakan coba lagi.")
            }
            state.update { if (it.details === pending) it.copy(details = result) else it }
        }
    }

    fun dismissDetails() {
        detailsJob?.cancel()
        state.update { it.copy(details = null) }
    }

    fun advance() {
        val current = state.value
        val uid = current.uid ?: return
        val order = current.confirmation ?: return
        if (current.savingId != null) return
        state.value = current.copy(confirmation = null, savingId = order.id, error = null)
        viewModelScope.launch {
            val error = try {
                repository.advance(uid, order.id, order.status)
                null
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                (failure as? IllegalArgumentException)?.message ?: "Status belum bisa diperbarui. Silakan coba lagi."
            }
            state.update { if (it.uid == uid) it.copy(savingId = null, error = error,
                success = if (error == null) "${order.code} diperbarui ke ${order.nextStatus?.label}." else null) else it }
        }
    }

    fun retry() {
        state.value.uid?.let(repository::retry)
        state.update { it.copy(error = null) }
    }
}
