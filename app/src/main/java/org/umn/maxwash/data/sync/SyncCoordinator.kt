package org.umn.maxwash.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.umn.maxwash.MaxwashApplication
import org.umn.maxwash.data.auth.SupabaseAuthRepository
import org.umn.maxwash.data.local.QueueProgress
import org.umn.maxwash.data.local.RoomSyncStore
import java.util.concurrent.TimeUnit

enum class SyncStage { OFFLINE, PENDING, SYNCING, SYNCED, FAILED }

data class SyncStatus(val stage: SyncStage, val pending: Int = 0, val detail: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
internal class SyncCoordinator(
    context: Context,
    private val auth: SupabaseAuthRepository,
    local: RoomSyncStore,
    private val engine: SyncEngine,
    scope: CoroutineScope
) {
    private val connection = DefaultConnection(context)
    private val scheduler = SyncWorkScheduler(context)
    private val serial = Mutex()
    private val running = MutableStateFlow<String?>(null)
    private val progress = auth.activeUserId.flatMapLatest { uid ->
        if (uid == null) flowOf(null to QueueProgress()) else local.observe(uid).map { uid to it }
    }
    val status = combine(auth.activeUserId, connection.online, running, progress) { uid, online, worker, snapshot ->
        val queue = snapshot.second.takeIf { snapshot.first == uid } ?: QueueProgress()
        if (uid == null) null else when {
            !online -> SyncStatus(SyncStage.OFFLINE, queue.pending, queue.failure)
            worker == uid -> SyncStatus(SyncStage.SYNCING, queue.pending)
            queue.failure != null -> SyncStatus(SyncStage.FAILED, queue.pending, queue.failure)
            queue.pending > 0 || queue.lastSyncAt == null -> SyncStatus(SyncStage.PENDING, queue.pending)
            else -> SyncStatus(SyncStage.SYNCED)
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            var previous: String? = null
            auth.activeUserId.collect { uid ->
                if (uid != previous) {
                    previous?.let { runCatching { scheduler.cancel(it) } }
                    uid?.let {
                        runCatching { scheduler.periodic(it) }
                        schedule(it)
                    }
                    previous = uid
                }
            }
        }
        scope.launch {
            connection.online.drop(1).filter { it }.collect { foreground() }
        }
    }

    fun foreground() {
        auth.activeUserId.value?.let(::schedule)
    }

    fun queued(uid: String) {
        if (auth.activeUserId.value == uid) schedule(uid)
    }

    private fun schedule(uid: String) {
        // A scheduling fault cannot roll back a committed Room write. Startup and periodic work can recover it.
        runCatching { scheduler.request(uid) }
    }

    suspend fun run(uid: String): PassResult = serial.withLock {
        if (!connection.online.value) return@withLock PassResult.RETRY
        running.value = uid
        try {
            engine.sync(uid)
        } finally {
            running.value = null
        }
    }
}

private class DefaultConnection(context: Context) {
    private val manager = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
    private var current = manager.activeNetwork
    val online = MutableStateFlow(current?.let(manager::getNetworkCapabilities)?.validated == true)

    init {
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { current = network }
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (network == current) online.value = networkCapabilities.validated
            }
            override fun onLost(network: Network) {
                if (network == current) {
                    current = null
                    online.value = false
                }
            }
        })
    }

    private val NetworkCapabilities.validated: Boolean
        get() = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

private class SyncWorkScheduler(context: Context) {
    private val manager = WorkManager.getInstance(context)
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun request(uid: String) {
        val work = OneTimeWorkRequestBuilder<MaxwashSyncWorker>()
            .setConstraints(connected)
            .setInputData(workDataOf(MaxwashSyncWorker.UID to uid))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // Append while a pass is finishing so a write committed during that pass is not missed.
        manager.enqueueUniqueWork(immediateName(uid), ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    fun periodic(uid: String) {
        val work = PeriodicWorkRequestBuilder<MaxwashSyncWorker>(15, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setConstraints(connected)
            .setInputData(workDataOf(MaxwashSyncWorker.UID to uid))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        manager.enqueueUniquePeriodicWork(periodicName(uid), ExistingPeriodicWorkPolicy.KEEP, work)
    }

    fun cancel(uid: String) {
        manager.cancelUniqueWork(immediateName(uid))
        manager.cancelUniqueWork(periodicName(uid))
    }

    private fun immediateName(uid: String) = "maxwash-sync:$uid"
    private fun periodicName(uid: String) = "maxwash-periodic:$uid"
}

class MaxwashSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString(UID) ?: return Result.failure()
        val app = applicationContext as MaxwashApplication
        return when (app.runSync(uid)) {
            PassResult.COMPLETE -> Result.success()
            PassResult.RETRY -> Result.retry()
        }
    }

    companion object {
        const val UID = "maxwash_user_id"
    }
}
