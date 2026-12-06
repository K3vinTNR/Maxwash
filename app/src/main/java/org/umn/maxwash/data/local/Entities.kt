package org.umn.maxwash.data.local

import androidx.room.*
import org.umn.maxwash.data.AccountRole

enum class SyncState { SYNCED, PENDING, FAILED }

data class SyncMetadata(
    val userId: String,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0") val isDeleted: Boolean = false,
    @ColumnInfo(defaultValue = "'PENDING'") val syncState: SyncState = SyncState.PENDING
)

@Entity(tableName = "outlets")
data class OutletEntity(
    @PrimaryKey val id: String, val name: String, val address: String,
    val distanceKm: Double, val openingHours: String,
    @ColumnInfo(defaultValue = "1") val isActive: Boolean = true
)

@Entity(tableName = "services")
data class ServiceEntity(
    @PrimaryKey val id: String, val name: String, val pricePerKg: Int, val turnaroundHours: Int,
    @ColumnInfo(defaultValue = "1") val isActive: Boolean = true
)

@Entity(tableName = "fragrances")
data class FragranceEntity(
    @PrimaryKey val name: String, val position: Int,
    @ColumnInfo(defaultValue = "1") val isActive: Boolean = true
)

@Entity(tableName = "promotions")
data class PromotionEntity(
    @PrimaryKey val id: String, val title: String, val message: String,
    @ColumnInfo(defaultValue = "1") val isActive: Boolean = true
)

@Entity(
    tableName = "customers",
    indices = [Index("email"), Index("phone"), Index("outletId")],
    foreignKeys = [ForeignKey(entity = OutletEntity::class, parentColumns = ["id"], childColumns = ["outletId"], onDelete = ForeignKey.SET_NULL)]
)
data class CustomerEntity(
    @PrimaryKey val id: String, val name: String, val phone: String, val email: String,
    val address: String, val fragrance: String, val notes: String,
    val notificationEnabled: Boolean, val outletId: String?, val membership: String, val points: Int,
    val passwordHash: String, val passwordSalt: String,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val isDeleted: Boolean = false,
    @ColumnInfo(defaultValue = "'PENDING'") val syncState: SyncState = SyncState.PENDING,
    @ColumnInfo(defaultValue = "0") val authBacked: Boolean = false,
    @ColumnInfo(defaultValue = "'CUSTOMER'") val role: AccountRole = AccountRole.CUSTOMER
)

@Entity(tableName = "operator_orders", primaryKeys = ["operatorId", "id"],
    foreignKeys = [ForeignKey(entity = CustomerEntity::class, parentColumns = ["id"], childColumns = ["operatorId"], onDelete = ForeignKey.CASCADE)])
data class OperatorOrderEntity(
    val operatorId: String, val id: String, val orderCode: String, val serviceId: String, val outletId: String,
    val status: String, val createdAt: Long, val pickupStartsAt: Long?, val pickupEndsAt: Long?,
    val pickedUpAt: Long?, val isCancelled: Boolean, val syncVersion: Long
)

@Entity(
    tableName = "orders",
    indices = [Index(value = ["orderCode"], unique = true), Index("userId"), Index("outletId"), Index("serviceId")],
    foreignKeys = [
        ForeignKey(entity = CustomerEntity::class, parentColumns = ["id"], childColumns = ["userId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = OutletEntity::class, parentColumns = ["id"], childColumns = ["outletId"]),
        ForeignKey(entity = ServiceEntity::class, parentColumns = ["id"], childColumns = ["serviceId"])
    ]
)
data class OrderEntity(
    @PrimaryKey val id: String, val orderCode: String, val serviceId: String,
    val weightKg: Double, val createdAt: Long, val outletId: String,
    val status: String, val total: Int, val estimatedCollectionAt: Long,
    val pickupAddress: String? = null, val pickupLat: Double? = null, val pickupLng: Double? = null,
    val pickupStartsAt: Long? = null, val pickupEndsAt: Long? = null,
    val pickupNotes: String? = null, val clothingNotes: String? = null,
    val pickedUpAt: Long? = null, val paymentStatus: String,
    @Embedded val sync: SyncMetadata,
    @ColumnInfo(defaultValue = "0") val isLegacy: Boolean = false
)

@Entity(
    tableName = "receipts", indices = [Index(value = ["orderId"], unique = true), Index("userId")],
    foreignKeys = [ForeignKey(entity = OrderEntity::class, parentColumns = ["id"], childColumns = ["orderId"], onDelete = ForeignKey.CASCADE)]
)
data class ReceiptEntity(
    @PrimaryKey val id: String, val orderId: String, val number: String, val orderedAt: Long, val paidAt: Long?,
    val outletName: String, val outletAddress: String,
    val customerName: String, val customerPhone: String, val customerEmail: String, val customerAddress: String,
    val serviceName: String, val weightKg: Double, val pricePerKg: Int,
    val fragrance: String, val clothingNotes: String,
    val subtotal: Int, val detergent: Int, val discount: Int, val promoCode: String,
    val paymentMethod: String, val total: Int,
    @Embedded val sync: SyncMetadata
)

@Entity(
    tableName = "order_status_history", indices = [Index("orderId"), Index("userId")],
    foreignKeys = [ForeignKey(entity = OrderEntity::class, parentColumns = ["id"], childColumns = ["orderId"], onDelete = ForeignKey.CASCADE)]
)
data class StatusEventEntity(
    @PrimaryKey val id: String, val orderId: String, val previousStatus: String?,
    val status: String, val occurredAt: Long,
    @Embedded val sync: SyncMetadata
)

@Entity(
    tableName = "notifications", indices = [Index(value = ["orderId", "statusHistoryId"], unique = true), Index("userId")],
    foreignKeys = [ForeignKey(entity = OrderEntity::class, parentColumns = ["id"], childColumns = ["orderId"], onDelete = ForeignKey.CASCADE)]
)
data class NotificationEntity(
    @PrimaryKey val id: String, val orderId: String, val title: String,
    val message: String, val createdAt: Long, val isRead: Boolean,
    val statusHistoryId: String? = null,
    @Embedded val sync: SyncMetadata,
    val type: String? = null
)

@Entity(
    tableName = "sync_outbox", indices = [Index("userId")],
    foreignKeys = [ForeignKey(entity = CustomerEntity::class, parentColumns = ["id"], childColumns = ["userId"], onDelete = ForeignKey.CASCADE)]
)
data class SyncOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: String, val entityType: String, val entityId: String, val operation: String,
    val payloadJson: String, val createdAt: Long, val retryCount: Int = 0, val lastError: String? = null,
    @ColumnInfo(defaultValue = "0") val terminalFailure: Boolean = false
)

@Entity(
    tableName = "app_session", indices = [Index("customerId"), Index("selectedOutletId")],
    foreignKeys = [
        ForeignKey(entity = CustomerEntity::class, parentColumns = ["id"], childColumns = ["customerId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = OutletEntity::class, parentColumns = ["id"], childColumns = ["selectedOutletId"], onDelete = ForeignKey.SET_NULL)
    ]
)
data class SessionEntity(@PrimaryKey val id: Int = 1, val customerId: String? = null, val selectedOutletId: String? = null)

@Entity(tableName = "metadata")
data class MetadataEntity(@PrimaryKey val key: String, val value: String)

data class OrderWithDetails(
    @Embedded val order: OrderEntity,
    @Relation(parentColumn = "serviceId", entityColumn = "id") val service: ServiceEntity,
    @Relation(parentColumn = "id", entityColumn = "orderId") val history: List<StatusEventEntity>,
    @Relation(parentColumn = "id", entityColumn = "orderId") val notifications: List<NotificationEntity>,
    @Relation(parentColumn = "id", entityColumn = "orderId") val receipts: List<ReceiptEntity>
)

data class CustomerWithOrders(
    @Embedded val customer: CustomerEntity,
    @Relation(parentColumn = "id", entityColumn = "userId", entity = OrderEntity::class)
    val orders: List<OrderWithDetails>
)
