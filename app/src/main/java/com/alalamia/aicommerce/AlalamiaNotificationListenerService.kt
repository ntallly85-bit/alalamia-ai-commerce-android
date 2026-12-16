package com.alalamia.aicommerce

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class AlalamiaNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = WhatsAppNotificationPolicy.sourceFor(sbn.packageName) ?: return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val text = extras.getCharSequence("android.text")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val subText = extras.getCharSequence("android.subText")?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val arrival = sbn.postTime
        NotificationStore(this).append(WhatsAppNotification(
            notificationId = "${sbn.packageName}:${sbn.id}:${sbn.tag.orEmpty()}:$arrival",
            fingerprint = WhatsAppNotificationPolicy.fingerprint(sbn.packageName, title, text, arrival, sbn.notification.group),
            source = source,
            packageName = sbn.packageName,
            sender = title,
            title = title,
            text = text,
            arrivalTime = arrival,
            groupKey = sbn.notification.group,
            isMessage = WhatsAppNotificationPolicy.isLikelyMessage(title, text, subText),
            previewAvailable = !text.isNullOrBlank()
        ))
    }
}
