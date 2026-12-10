package org.umn.maxwash

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import org.umn.maxwash.data.AddressLocator
import org.umn.maxwash.data.AccountRole
import org.umn.maxwash.data.local.OperatorOrdersTable
import org.umn.maxwash.data.remote.SupabaseFailure
import org.umn.maxwash.data.sync.SyncStage
import org.umn.maxwash.data.PickupLocationRepository
import org.umn.maxwash.data.OperatorOrderRepository
import org.umn.maxwash.data.TomTomAddressLocator
import org.umn.maxwash.data.TomTomClient
import org.umn.maxwash.data.RoomRepository
import org.umn.maxwash.data.local.MaxwashDatabase
import org.umn.maxwash.data.local.CatalogData
import org.umn.maxwash.data.auth.AccountAuth
import org.umn.maxwash.data.auth.DataStoreSession
import org.umn.maxwash.data.auth.SupabaseAuthRepository
import org.umn.maxwash.data.remote.SupabaseAuthDataSource
import org.umn.maxwash.data.remote.SupabaseConfig
import org.umn.maxwash.data.remote.SupabaseHttp
import org.umn.maxwash.data.remote.SupabaseRemoteDataSource
import org.umn.maxwash.data.remote.createSupabaseClient
import org.umn.maxwash.data.sync.PassResult
import org.umn.maxwash.data.sync.SyncCoordinator
import org.umn.maxwash.data.sync.SyncEngine
import org.umn.maxwash.data.sync.SyncStatus
import org.umn.maxwash.nativefeatures.AndroidPickupLocation
import org.umn.maxwash.nativefeatures.SystemOrderNotifier

open class MaxwashApplication : Application() {
    open val tomTomClient: TomTomClient by lazy { TomTomClient(BuildConfig.TOMTOM_API_KEY) }
    open val addressLocator: AddressLocator by lazy { TomTomAddressLocator(tomTomClient) }
    open val pickupLocation by lazy {
        val connectivity = getSystemService(ConnectivityManager::class.java)
        PickupLocationRepository(AndroidPickupLocation(this), tomTomClient) {
            connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }
    }
    open val repository: RoomRepository by lazy {
        RoomRepository(MaxwashDatabase.getInstance(this), CatalogData(this), ::queuedForSync)
    }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val config by lazy {
        SupabaseConfig(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, BuildConfig.SUPABASE_TABLE_PREFIX)
    }
    private val http by lazy { SupabaseHttp(config, createSupabaseClient()) }
    internal val remoteDataSource by lazy { SupabaseRemoteDataSource(http) }
    private lateinit var notifier: SystemOrderNotifier
    internal val authRepository by lazy {
        SupabaseAuthRepository(SupabaseAuthDataSource(http, remoteDataSource),
            DataStoreSession(this, config.origin), repository.accountCache, appScope, ::queuedForSync)
    }
    open val accountAuth: AccountAuth get() = authRepository
    internal open val operatorRepository by lazy {
        OperatorOrderRepository(repository.operatorOrders,
            advanceRemote = { uid, id, expected ->
                authRepository.withAuthorizedSession(uid) { session -> remoteDataSource.advanceOrder(session, id, expected) }
            },
            detailsRemote = { uid, id ->
                authRepository.withAuthorizedSession(uid) { session -> remoteDataSource.operatorOrderDetails(session, id) }
            },
            scheduleSync = ::queuedForSync)
    }
    protected open val syncEnabled: Boolean get() = true
    private val disabledSyncStatus = MutableStateFlow<SyncStatus?>(null)
    private val synchronization by lazy {
        val store = repository.syncStore
        SyncCoordinator(this, authRepository, store, SyncEngine(store, remoteDataSource, authRepository), appScope)
    }
    open val syncStatus: StateFlow<SyncStatus?> get() = if (syncEnabled) synchronization.status else disabledSyncStatus

    override fun onCreate() {
        super.onCreate()
        // Make the order channel available in Settings before the first order arrives.
        notifier = SystemOrderNotifier(this)
        if (syncEnabled) synchronization
        appScope.launch {
            val alerts = repository.orderAlerts
            alerts.observeChanges().conflate().collect {
                try {
                    alerts.deliver(notifier::updateAccount, notifier::post)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    Log.w("Maxwash", "Order notification delivery deferred.", error)
                }
            }
        }
    }

    fun onAppForeground() {
        if (syncEnabled) synchronization.foreground()
    }

    private fun queuedForSync(uid: String) {
        if (syncEnabled) synchronization.queued(uid)
    }

    // Probe just one incremental feed. Only a change needs the full ordered Room sync.
    internal open suspend fun watchOrders(owner: String? = null): Boolean {
        if (!syncEnabled) return false
        val uid = authRepository.activeUserId.value ?: return false
        val store = repository.syncStore
        val account = store.account(uid) ?: return false
        val operator = account.role == AccountRole.OPERATOR
        if (owner != null && (owner != uid || operator || !account.notificationEnabled)) return false
        if (syncStatus.value?.stage in setOf(SyncStage.OFFLINE, SyncStage.SYNCING)) return true
        try {
            val changed = authRepository.withAuthorizedSession(uid) { session ->
                if (operator) remoteDataSource.operatorOrders(session, store.cursor(uid, OperatorOrdersTable)).isNotEmpty()
                else remoteDataSource.notifications(session, store.cursor(uid, "notifications")).isNotEmpty()
            }
            if (changed && authRepository.activeUserId.value == uid) runSync(uid)
        } catch (failure: SupabaseFailure) {
            if (failure.reason == "OPERATOR_REQUIRED") synchronization.foreground()
        }
        return true
    }

    internal suspend fun runSync(uid: String): PassResult {
        if (!syncEnabled) return PassResult.COMPLETE
        val result = synchronization.run(uid)
        // Finish posting before WorkManager releases the background execution window.
        repository.orderAlerts.deliver(notifier::updateAccount, notifier::post)
        return result
    }
}
