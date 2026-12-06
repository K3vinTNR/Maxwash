package org.umn.maxwash.data.local

import androidx.room.*

@Dao
interface MaxwashDao {
    @Query("SELECT * FROM app_session WHERE id = 1")
    suspend fun session(): SessionEntity?

    @Query("SELECT value FROM metadata WHERE `key` = :key")
    suspend fun metadata(key: String): String?

    @Query("DELETE FROM metadata WHERE `key` = :key")
    suspend fun deleteMetadata(key: String)

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteCustomer(id: String)

    @Transaction
    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun customerWithOrders(id: String): CustomerWithOrders?

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun customer(id: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE authBacked = 0 AND (email = :identifier OR phone = :identifier) LIMIT 1")
    suspend fun findAccount(identifier: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE authBacked = 0 AND email = :email LIMIT 1")
    suspend fun legacyAccount(email: String): CustomerEntity?

    @Query("""SELECT customers.id FROM customers
        JOIN metadata ON metadata.key = 'legacy-owner:' || customers.id
        WHERE customers.authBacked = 0 AND metadata.value = :authUserId""")
    suspend fun linkedLegacyAccounts(authUserId: String): List<String>

    @Query("SELECT COUNT(*) FROM customers WHERE authBacked = 0 AND id != :excludeId AND (email = :email OR phone = :phone)")
    suspend fun conflictingAccounts(email: String, phone: String, excludeId: String = ""): Int

    @Query("SELECT * FROM outlets WHERE isActive = 1 ORDER BY id")
    suspend fun outlets(): List<OutletEntity>

    @Query("SELECT * FROM outlets ORDER BY id")
    suspend fun allOutlets(): List<OutletEntity>

    @Query("SELECT * FROM services WHERE isActive = 1 ORDER BY id")
    suspend fun services(): List<ServiceEntity>

    @Query("SELECT * FROM fragrances WHERE isActive = 1 ORDER BY position")
    suspend fun fragrances(): List<FragranceEntity>

    @Query("SELECT * FROM promotions WHERE isActive = 1 ORDER BY id")
    suspend fun promotions(): List<PromotionEntity>

    @Insert suspend fun insertCustomers(customers: List<CustomerEntity>)
    @Update suspend fun updateCustomer(customer: CustomerEntity)
    @Upsert suspend fun saveSession(session: SessionEntity)
    @Insert suspend fun insertMetadata(metadata: MetadataEntity)
    @Upsert suspend fun saveMetadata(metadata: MetadataEntity)
    @Upsert suspend fun saveOutlets(outlets: List<OutletEntity>)
    @Upsert suspend fun saveServices(services: List<ServiceEntity>)
    @Upsert suspend fun saveFragrances(fragrances: List<FragranceEntity>)
    @Upsert suspend fun savePromotions(promotions: List<PromotionEntity>)
    @Upsert suspend fun saveOrders(orders: List<OrderEntity>)
    @Insert suspend fun insertOrder(order: OrderEntity)
    @Insert suspend fun insertReceipt(receipt: ReceiptEntity)
    @Upsert suspend fun saveReceipts(receipts: List<ReceiptEntity>)
    @Upsert suspend fun saveHistory(history: List<StatusEventEntity>)
    @Upsert suspend fun saveNotifications(notifications: List<NotificationEntity>)

    @Query("SELECT * FROM operator_orders WHERE operatorId = :uid ORDER BY createdAt DESC, id")
    suspend fun operatorOrders(uid: String): List<OperatorOrderEntity>

    @Query("SELECT * FROM operator_orders WHERE operatorId = :uid AND id = :id")
    suspend fun operatorOrder(uid: String, id: String): OperatorOrderEntity?

    @Upsert suspend fun saveOperatorOrders(items: List<OperatorOrderEntity>)

    @Query("DELETE FROM operator_orders WHERE operatorId = :uid")
    suspend fun deleteOperatorOrders(uid: String)

    @Query("""SELECT * FROM notifications WHERE userId IN (:userIds) AND isRead = 0 AND isDeleted = 0
        AND (:id IS NULL OR id = :id)""")
    suspend fun unreadNotifications(userIds: List<String>, id: String?): List<NotificationEntity>

    @Query("""SELECT n.* FROM notifications n JOIN metadata m ON m.`key` = 'system-order-alert:' || n.id
        WHERE n.userId = :userId ORDER BY n.createdAt, n.id""")
    suspend fun pendingOrderAlerts(userId: String): List<NotificationEntity>

    @Update suspend fun updateNotifications(notifications: List<NotificationEntity>)

    @Query("SELECT * FROM sync_outbox WHERE userId = :userId ORDER BY id")
    suspend fun pendingChanges(userId: String): List<SyncOutboxEntity>

    @Query("""SELECT * FROM sync_outbox WHERE userId = :userId AND entityType = 'ORDER'
        AND operation IN ('EDIT_PICKUP', 'CANCEL_ORDER') AND terminalFailure = 1 ORDER BY id""")
    suspend fun rejectedOrderChanges(userId: String): List<SyncOutboxEntity>

    @Query("""SELECT * FROM sync_outbox
        WHERE ((userId = :uid AND operation != 'INSERT') OR (userId IN (:legacyIds) AND entityType = 'ORDER'))
        ORDER BY id""")
    suspend fun activeQueue(uid: String, legacyIds: List<String>): List<SyncOutboxEntity>

    @Query("""SELECT * FROM sync_outbox WHERE terminalFailure = 0
        AND ((userId = :uid AND operation != 'INSERT') OR (userId IN (:legacyIds) AND entityType = 'ORDER'))
        ORDER BY id LIMIT 1""")
    suspend fun nextAction(uid: String, legacyIds: List<String>): SyncOutboxEntity?

    @Query("""SELECT * FROM sync_outbox WHERE userId = :userId AND entityType = :kind AND entityId = :entityId
        ORDER BY id""")
    suspend fun entityQueue(userId: String, kind: String, entityId: String): List<SyncOutboxEntity>

    @Query("DELETE FROM sync_outbox WHERE id IN (:ids)")
    suspend fun deleteOutbox(ids: List<Long>)

    @Update suspend fun updateOutbox(entry: SyncOutboxEntity)

    @Transaction
    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun orderWithDetails(id: String): OrderWithDetails?

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun orderRow(id: String): OrderEntity?

    @Query("SELECT * FROM receipts WHERE orderId = :orderId")
    suspend fun receiptRow(orderId: String): ReceiptEntity?

    @Query("SELECT * FROM notifications WHERE id = :id")
    suspend fun notificationRow(id: String): NotificationEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM services WHERE id = :id)")
    suspend fun hasService(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM outlets WHERE id = :id)")
    suspend fun hasOutlet(id: String): Boolean
}
