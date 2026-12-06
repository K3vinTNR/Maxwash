package org.umn.maxwash


import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.MutableStateFlow
import org.umn.maxwash.nativefeatures.OrderNotificationLink
import org.umn.maxwash.ui.MaxwashApp
import org.umn.maxwash.ui.theme.MaxwashTheme

class MainActivity : ComponentActivity() {
    private val orderLink = MutableStateFlow<OrderNotificationLink?>(null)

    override fun onStart() {
        super.onStart()
        (application as MaxwashApplication).onAppForeground()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        orderLink.value = if (savedInstanceState != null) {
            OrderNotificationLink.parse(savedInstanceState.getString("order_link")?.let(Uri::parse))
        } else {
            parseOrderLink(intent)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        setContent {
            MaxwashTheme {
                val pending by orderLink.collectAsState()
                MaxwashApp(orderLink = pending, onOrderLinkConsumed = { link -> orderLink.compareAndSet(link, null) })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        parseOrderLink(intent)?.let { orderLink.value = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("order_link", orderLink.value?.uri()?.toString())
        super.onSaveInstanceState(outState)
    }

    private fun parseOrderLink(intent: Intent): OrderNotificationLink? =
        if (intent.action == Intent.ACTION_VIEW) OrderNotificationLink.parse(intent.data) else null
}
