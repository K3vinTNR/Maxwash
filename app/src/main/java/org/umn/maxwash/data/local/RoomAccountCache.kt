package org.umn.maxwash.data.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.PasswordHasher
import org.umn.maxwash.data.auth.AccountCache
import org.umn.maxwash.data.auth.AccountProfile
import org.umn.maxwash.data.auth.AccountSession
import java.util.Locale

internal class RoomAccountCache(private val local: MaxwashLocalDataSource) : AccountCache {
    private val dao get() = local.dao
    private val operatorOrders = OperatorOrderStore(local)

    override suspend fun hasProfile(userId: String) = dao.customer(userId)?.authBacked == true

    override suspend fun activate(session: AccountSession, profile: AccountProfile?) = local.transaction {
        require(profile == null || profile.userId == session.userId) { "Profil Supabase tidak sesuai dengan akun aktif." }
        val cached = dao.customer(session.userId)
        require(cached == null || cached.authBacked) { "Identitas akun lokal dan Supabase bertabrakan." }
        val newEmail = session.email.trim().lowercase(Locale.ROOT)
        val outletId = if (profile == null) cached?.outletId else profile.outletId
        val validOutlet = outletId?.takeIf { id -> dao.outlets().any { it.id == id } }
        val customer = when {
            cached != null && (profile == null || cached.syncState == SyncState.PENDING) ->
                cached.copy(email = newEmail, role = profile?.role ?: cached.role)
            profile != null -> CustomerEntity(
                id = session.userId, name = profile.name.ifBlank { newEmail.substringBefore('@') },
                phone = profile.phone, email = newEmail, address = profile.address, fragrance = profile.fragrance,
                notes = profile.notes, notificationEnabled = profile.notificationEnabled, outletId = validOutlet,
                membership = "Member", points = 0, passwordHash = "", passwordSalt = "",
                updatedAt = profile.updatedAt, syncState = SyncState.SYNCED, authBacked = true, role = profile.role
            )
            else -> error("Profil Supabase harus tersedia sebelum menyimpan sesi baru.")
        }
        if (cached == null) dao.insertCustomers(listOf(customer))
        else if (cached != customer) dao.updateCustomer(customer)
        if (cached?.role == AccountRole.OPERATOR && customer.role != AccountRole.OPERATOR) operatorOrders.clear(customer.id)
        val previous = dao.session()
        previous?.customerId?.takeIf { it != session.userId }?.let { operatorOrders.clear(it) }
        val selected = previous?.takeIf { it.customerId == session.userId }?.selectedOutletId ?: customer.outletId
        dao.saveSession(SessionEntity(customerId = session.userId, selectedOutletId = selected))
    }

    override suspend fun clearActiveAccount() = local.transaction {
        val uid = dao.session()?.customerId
        dao.saveSession(SessionEntity())
        if (uid != null) operatorOrders.clear(uid)
    }

    private fun keyForLegacyOwner(localId: String) = "legacy-owner:$localId"

    suspend fun visibleUsers(account: CustomerEntity): List<String> =
        listOf(account.id) + if (account.authBacked) dao.linkedLegacyAccounts(account.id) else emptyList()

    override suspend fun canLinkLegacy(session: AccountSession): Boolean {
        if (!session.verifiedEmail || dao.session()?.customerId != session.userId ||
            dao.customer(session.userId)?.role != AccountRole.CUSTOMER) return false
        val legacy = dao.legacyAccount(session.email.trim().lowercase(Locale.ROOT)) ?: return false
        return dao.metadata(keyForLegacyOwner(legacy.id)) == null
    }

    override suspend fun linkLegacy(session: AccountSession, password: String): Boolean = withContext(Dispatchers.IO) {
        local.transaction {
            if (!canLinkLegacy(session)) return@transaction false
            val legacy = dao.legacyAccount(session.email.trim().lowercase(Locale.ROOT)) ?: return@transaction false
            if (!PasswordHasher.verify(password, legacy.passwordHash, legacy.passwordSalt)) return@transaction false
            dao.insertMetadata(MetadataEntity(keyForLegacyOwner(legacy.id), session.userId))
            true
        }
    }
}
