package org.umn.maxwash.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.umn.maxwash.data.AccountRole

@Serializable
internal data class ProfileDto(
    val id: String,
    val role: AccountRole,
    @SerialName("full_name") val fullName: String,
    val phone: String,
    val email: String,
    val address: String,
    val fragrance: String,
    val notes: String,
    @SerialName("notification_enabled") val notificationEnabled: Boolean,
    @SerialName("outlet_id") val outletId: String?,
    @SerialName("updated_at") val updatedAt: Long,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class OrderDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("order_code") val orderCode: String,
    @SerialName("service_id") val serviceId: String,
    @SerialName("outlet_id") val outletId: String,
    @SerialName("weight_kg") val weightKg: Double,
    val total: Int,
    @SerialName("payment_status") val paymentStatus: String,
    val status: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    @SerialName("estimated_collection_at") val estimatedCollectionAt: Long,
    @SerialName("pickup_address") val pickupAddress: String?,
    @SerialName("pickup_lat") val pickupLat: Double?,
    @SerialName("pickup_lng") val pickupLng: Double?,
    @SerialName("pickup_starts_at") val pickupStartsAt: Long?,
    @SerialName("pickup_ends_at") val pickupEndsAt: Long?,
    @SerialName("pickup_notes") val pickupNotes: String?,
    @SerialName("clothing_notes") val clothingNotes: String?,
    @SerialName("picked_up_at") val pickedUpAt: Long?,
    @SerialName("is_deleted") val isDeleted: Boolean,
    @SerialName("is_legacy") val isLegacy: Boolean,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class StatusHistoryDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("order_id") val orderId: String,
    @SerialName("previous_status") val previousStatus: String?,
    val status: String,
    @SerialName("occurred_at") val occurredAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class ReceiptDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("order_id") val orderId: String,
    val number: String,
    @SerialName("ordered_at") val orderedAt: Long,
    @SerialName("paid_at") val paidAt: Long?,
    @SerialName("outlet_name") val outletName: String,
    @SerialName("outlet_address") val outletAddress: String,
    @SerialName("customer_name") val customerName: String,
    @SerialName("customer_phone") val customerPhone: String,
    @SerialName("customer_email") val customerEmail: String,
    @SerialName("customer_address") val customerAddress: String,
    @SerialName("service_name") val serviceName: String,
    @SerialName("weight_kg") val weightKg: Double,
    @SerialName("price_per_kg") val pricePerKg: Int,
    val fragrance: String,
    @SerialName("clothing_notes") val clothingNotes: String,
    val subtotal: Int,
    val detergent: Int,
    val discount: Int,
    @SerialName("promo_code") val promoCode: String,
    @SerialName("payment_method") val paymentMethod: String,
    val total: Int,
    @SerialName("updated_at") val updatedAt: Long,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class NotificationDto(
    val id: String,
    @SerialName("order_id") val orderId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("status_history_id") val statusHistoryId: String?,
    val title: String,
    val message: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    @SerialName("is_read") val isRead: Boolean,
    val type: String? = null,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class OperatorOrderDto(
    val id: String,
    @SerialName("order_code") val orderCode: String,
    @SerialName("service_id") val serviceId: String,
    @SerialName("outlet_id") val outletId: String,
    val status: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("pickup_starts_at") val pickupStartsAt: Long?,
    @SerialName("pickup_ends_at") val pickupEndsAt: Long?,
    @SerialName("picked_up_at") val pickedUpAt: Long?,
    @SerialName("is_deleted") val isCancelled: Boolean,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class OutletDto(
    val id: String, val name: String, val address: String,
    @SerialName("distance_km") val distanceKm: Double,
    @SerialName("opening_hours") val openingHours: String,
    @SerialName("is_active") val isActive: Boolean,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class ServiceDto(
    val id: String, val name: String,
    @SerialName("price_per_kg") val pricePerKg: Int,
    @SerialName("turnaround_hours") val turnaroundHours: Int,
    @SerialName("is_active") val isActive: Boolean,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class FragranceDto(
    val name: String, val position: Int,
    @SerialName("is_active") val isActive: Boolean,
    @SerialName("sync_version") val syncVersion: Long
)

@Serializable
internal data class PromotionDto(
    val id: String, val title: String, val message: String,
    @SerialName("is_active") val isActive: Boolean,
    @SerialName("sync_version") val syncVersion: Long
)
