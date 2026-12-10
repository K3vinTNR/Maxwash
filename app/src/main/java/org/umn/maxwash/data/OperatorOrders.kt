package org.umn.maxwash.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal data class OperatorOrder(
    val id: String,
    val code: String,
    val serviceId: String,
    val outletId: String,
    val status: LaundryStatus,
    val createdAt: Long,
    val pickupStartsAt: Long?,
    val pickupEndsAt: Long?,
    val pickedUpAt: Long?,
    val cancelled: Boolean
) {
    val inHistory get() = cancelled || status == LaundryStatus.COLLECTED
    val statusLabel get() = if (cancelled) "Dibatalkan" else status.label
    val nextStatus get() = if (inHistory) null else LaundryStatus.entries.getOrNull(status.ordinal + 1)
}

@Serializable
internal data class OperatorOrderDetails(
    @SerialName("customer_name") val customerName: String?,
    val total: Int,
    @SerialName("service_name") val serviceName: String? = null,
    @SerialName("weight_kg") val weightKg: Double? = null,
    @SerialName("payment_status") val paymentStatus: PaymentStatus = PaymentStatus.UNKNOWN
)

internal data class OperatorQueue(
    val orders: List<OperatorOrder> = emptyList(),
    val hasSnapshot: Boolean = false,
    val summary: OperatorSummary? = null
)

@Serializable
internal data class OperatorSummary(
    @SerialName("total_customers") val totalCustomers: Long,
    val outlets: List<OutletTransactions>
) {
    val totalTransactions get() = outlets.sumOf { it.transactions }
}

@Serializable
internal data class OutletTransactions(val name: String, val transactions: Long)
