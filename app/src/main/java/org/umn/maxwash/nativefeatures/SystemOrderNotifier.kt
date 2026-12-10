package org.umn.maxwash.nativefeatures

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.umn.maxwash.MainActivity
import org.umn.maxwash.R
import org.umn.maxwash.data.local.NotificationEntity

internal const val OrderChannelId = "maxwash_orders"
private const val TagPrefix = "maxwash-order:"

internal fun orderNotificationsEnabled(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED) return false
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        manager.getNotificationChannel(OrderChannelId)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal class SystemOrderNotifier(private val context: Context) {
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private var account: Pair<String?, Boolean>? = null

    init {
        // Android keeps the user's existing channel settings on upgrades.
        manager.createNotificationChannel(NotificationChannel(OrderChannelId, "Pembaruan Pesanan", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Pesanan baru dan perubahan status laundry."
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        })
    }

    fun updateAccount(uid: String?, enabled: Boolean) {
        val next = uid to enabled
        if (account == next) return
        account = next
        for (alert in manager.activeNotifications) {
            val tag = alert.tag ?: continue
            if (tag.startsWith(TagPrefix) && (!enabled || !tag.startsWith("$TagPrefix$uid:"))) {
                manager.cancel(tag, alert.id)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun post(notice: NotificationEntity) {
        if (!orderNotificationsEnabled(context)) return
        val intent = Intent(Intent.ACTION_VIEW, OrderNotificationLink(notice.orderId, notice.id).uri(), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openOrder = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val alert = NotificationCompat.Builder(context, OrderChannelId)
            .setSmallIcon(R.drawable.ic_order_notice)
            .setContentTitle(notice.title)
            .setContentText(notice.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.message))
            .setContentIntent(openOrder)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setWhen(notice.createdAt)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify("$TagPrefix${notice.sync.userId}:${notice.id}", 1, alert)
        } catch (_: SecurityException) {
            // Android can revoke notifications between the permission check and notify().
        }
    }
}
