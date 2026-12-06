package org.umn.maxwash.data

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
    val nextStatus get() = if (cancelled) null else LaundryStatus.entries.getOrNull(status.ordinal + 1)
}

internal data class OperatorQueue(val orders: List<OperatorOrder> = emptyList(), val hasSnapshot: Boolean = false)
