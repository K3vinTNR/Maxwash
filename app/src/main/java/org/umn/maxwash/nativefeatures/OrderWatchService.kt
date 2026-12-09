package org.umn.maxwash.nativefeatures

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.umn.maxwash.MainActivity
import org.umn.maxwash.MaxwashApplication
import org.umn.maxwash.R

class OrderWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val owner = intent?.getStringExtra("owner")
        if (owner == null || !orderNotificationsEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (active.value) return START_NOT_STICKY
        val channel = "order_watch"
        getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
            NotificationChannel(channel, "Pemantauan pesanan", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(this, 0, Intent(this, OrderWatchService::class.java), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val notice = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_order_notice)
            .setContentTitle("Memantau pesanan Maxwash")
            .setContentText("Pemantauan berhenti otomatis setelah 30 menit.")
            .setContentIntent(open).setOngoing(true).setSilent(true)
            .addAction(0, "Hentikan", stop).build()
        try {
            startForeground(42, notice)
        } catch (_: IllegalStateException) {
            android.widget.Toast.makeText(this, "Android membatasi pemantauan. Buka Maxwash untuk melihat pembaruan.",
                android.widget.Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        active.value = true
        scope.launch(Dispatchers.IO) {
            try {
                withTimeoutOrNull(30 * 60_000L) {
                    val app = application as MaxwashApplication
                    while (orderNotificationsEnabled(this@OrderWatchService) && app.watchOrders(owner)) {
                        delay(5_000)
                    }
                }
            } finally {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        active.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private val active = MutableStateFlow(false)
        val running = active.asStateFlow()
    }
}
