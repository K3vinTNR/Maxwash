package org.umn.maxwash

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.runner.AndroidJUnitRunner
import kotlinx.coroutines.flow.MutableStateFlow
import org.umn.maxwash.data.LaundryStatus
import org.umn.maxwash.data.OperatorOrderDetails
import org.umn.maxwash.data.OperatorOrderRepository
import org.umn.maxwash.data.RoomRepository
import org.umn.maxwash.data.AddressLocator
import org.umn.maxwash.data.MapPoint
import org.umn.maxwash.data.TomTomClient
import org.umn.maxwash.data.MapHttpTransport
import org.umn.maxwash.data.MapHttpResponse
import org.umn.maxwash.data.auth.AccountAuth
import org.umn.maxwash.data.auth.RegistrationOutcome
import org.umn.maxwash.data.local.MaxwashDatabase
import org.umn.maxwash.data.local.CatalogData
import org.umn.maxwash.data.remote.OperatorOrderDto
import org.umn.maxwash.data.sync.SyncStatus

/** UI tests use their own database and never reset the installed app's customer data. */
class TestMaxwashApplication : MaxwashApplication() {
    override val syncEnabled = false
    override val syncStatus = MutableStateFlow<SyncStatus?>(null)
    var watchForTest: suspend (String) -> Boolean = { false }
    override suspend fun watchOrders(owner: String?): Boolean = owner?.let { watchForTest(it) } ?: false
    internal var advanceOperatorForTest: suspend (String, String, LaundryStatus) -> OperatorOrderDto = { _, _, _ ->
        error("Operator test response was not configured.")
    }
    internal var operatorDetailsForTest: suspend (String, String) -> OperatorOrderDetails = { _, _ ->
        error("Operator details test response was not configured.")
    }
    internal override val operatorRepository by lazy {
        OperatorOrderRepository(repository.operatorOrders,
            advanceRemote = { uid, id, status -> advanceOperatorForTest(uid, id, status) },
            detailsRemote = { uid, id -> operatorDetailsForTest(uid, id) }, scheduleSync = {})
    }
    // UI fixtures never make billable network requests; a separate test uses the live provider.
    var mapClient = offlineMapClient()
    // Live checks must exercise the key packaged in the installed app APK.
    val installedMapClient: TomTomClient get() = super.tomTomClient
    override val tomTomClient: TomTomClient get() = mapClient
    var mapLookup: suspend (String) -> MapPoint? = { MapPoint(-6.23, 106.81) }
    override val addressLocator = AddressLocator { address, _ -> mapLookup(address) }
    val database by lazy { Room.inMemoryDatabaseBuilder(this, MaxwashDatabase::class.java).build() }
    override val repository by lazy { RoomRepository(database, CatalogData(this)) }
    override val accountAuth = object : AccountAuth {
        override suspend fun restore() = Unit
        override suspend fun login(email: String, password: String) {
            require(repository.login(email, password)) { "Email atau kata sandi tidak cocok." }
        }
        override suspend fun register(name: String, phone: String, email: String, password: String): RegistrationOutcome {
            repository.register(name, phone, email, password, password)
            return RegistrationOutcome.SIGNED_IN
        }
        override suspend fun logout() = repository.logout()
        override suspend fun canLinkLegacy() = false
        override suspend fun linkLegacy(password: String) = error("Test account has no legacy records.")
    }

    fun offlineMapClient() = TomTomClient("instrumentation-fixture", MapHttpTransport { _, _ ->
        MapHttpResponse(503, "text/plain", byteArrayOf())
    })
}

class MaxwashTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader, className: String, context: Context): Application =
        super.newApplication(cl, TestMaxwashApplication::class.java.name, context)
}
