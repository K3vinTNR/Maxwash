package org.umn.maxwash.data.remote

import org.umn.maxwash.data.auth.AccountProfile
import org.umn.maxwash.data.local.FragranceEntity
import org.umn.maxwash.data.local.NotificationEntity
import org.umn.maxwash.data.local.OrderEntity
import org.umn.maxwash.data.local.OutletEntity
import org.umn.maxwash.data.local.PromotionEntity
import org.umn.maxwash.data.local.ReceiptEntity
import org.umn.maxwash.data.local.ServiceEntity
import org.umn.maxwash.data.local.StatusEventEntity
import org.umn.maxwash.data.local.SyncMetadata
import org.umn.maxwash.data.local.SyncState

internal fun ProfileDto.toAccountProfile() = AccountProfile(
    id, fullName, phone, address, fragrance, notes, notificationEnabled, outletId, updatedAt, role
)

internal fun OrderDto.toEntity() = OrderEntity(
    id, orderCode, serviceId, weightKg, createdAt, outletId, status, total, estimatedCollectionAt,
    pickupAddress, pickupLat, pickupLng, pickupStartsAt, pickupEndsAt, pickupNotes, clothingNotes, pickedUpAt,
    paymentStatus, SyncMetadata(userId, updatedAt, isDeleted, SyncState.SYNCED), isLegacy
)

internal fun StatusHistoryDto.toEntity() = StatusEventEntity(
    id, orderId, previousStatus, status, occurredAt, SyncMetadata(userId, updatedAt, syncState = SyncState.SYNCED)
)

internal fun ReceiptDto.toEntity() = ReceiptEntity(
    id, orderId, number, orderedAt, paidAt, outletName, outletAddress, customerName, customerPhone,
    customerEmail, customerAddress, serviceName, weightKg, pricePerKg, fragrance, clothingNotes, subtotal,
    detergent, discount, promoCode, paymentMethod, total, SyncMetadata(userId, updatedAt, syncState = SyncState.SYNCED)
)

internal fun NotificationDto.toEntity() = NotificationEntity(
    id, orderId, title, message, createdAt, isRead, statusHistoryId,
    SyncMetadata(userId, updatedAt, syncState = SyncState.SYNCED), type
)

internal fun OutletDto.toEntity() = OutletEntity(id, name, address, distanceKm, openingHours, isActive)
internal fun ServiceDto.toEntity() = ServiceEntity(id, name, pricePerKg, turnaroundHours, isActive)
internal fun FragranceDto.toEntity() = FragranceEntity(name, position, isActive)
internal fun PromotionDto.toEntity() = PromotionEntity(id, title, message, isActive)
