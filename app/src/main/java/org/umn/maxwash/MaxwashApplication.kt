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
    private val config by lazy { SupabaseConfig(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY) }
    private val http by lazy { SupabaseHttp(config, createSupabaseClient()) }
    internal val remoteDataSource by lazy { SupabaseRemoteDataSource(http) }
    internal val authRepository by lazy {
        SupabaseAuthRepository(SupabaseAuthDataSource(http, remoteDataSource),
            DataStoreSession(this, config.origin), repository.accountCache, appScope, ::queuedForSync)
    }
    open val accountAuth: AccountAuth get() = authRepository
    internal open val operatorRepository by lazy {
        OperatorOrderRepository(repository.operatorOrders, { uid, id, expected ->
            authRepository.withAuthorizedSession(uid) { session -> remoteDataSource.advanceOrder(session, id, expected) }
        }, ::queuedForSync)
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
        if (syncEnabled) synchronization
        appScope.launch {
            val notifier = SystemOrderNotifier(this@MaxwashApplication)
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

    internal suspend fun runSync(uid: String): PassResult =
        if (syncEnabled) synchronization.run(uid) else PassResult.COMPLETE
}
