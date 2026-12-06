package org.umn.maxwash.nativefeatures

import android.net.Uri
import java.util.UUID

data class OrderNotificationLink(val orderId: String, val notificationId: String) {
    fun uri(): Uri = Uri.Builder().scheme("maxwash").authority("orders").appendPath(orderId)
        .appendQueryParameter("notice", notificationId).build()

    companion object {
        fun parse(uri: Uri?): OrderNotificationLink? {
            if (uri == null || uri.scheme != "maxwash" || uri.encodedAuthority != "orders" || uri.fragment != null) return null
            val orderId = uri.pathSegments.singleOrNull()?.takeIf(::isUuid) ?: return null
            val notificationId = uri.getQueryParameters("notice").singleOrNull()?.takeIf(::isUuid) ?: return null
            return OrderNotificationLink(orderId, notificationId)
        }

        private fun isUuid(value: String): Boolean = runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
    }
}
