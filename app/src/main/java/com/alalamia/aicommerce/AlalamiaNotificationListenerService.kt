package com.alalamia.aicommerce

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class AlalamiaNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence("android.title")?.toString()
        val text = extras.getCharSequence("android.text")?.toString()
        val appName = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrNull()
        NotificationStore(this).append(sbn.packageName, appName, title, text, sbn.postTime)
    }
}
