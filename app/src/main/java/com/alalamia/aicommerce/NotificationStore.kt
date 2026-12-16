package com.alalamia.aicommerce

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class NotificationStore(private val context: Context) {
    fun append(notification: WhatsAppNotification) {
        val current = read()
        for (index in 0 until current.length()) {
            if (current.optJSONObject(index)?.optString("fingerprint") == notification.fingerprint) return
        }
        current.put(JSONObject()
            .put("notificationId", notification.notificationId)
            .put("fingerprint", notification.fingerprint)
            .put("source", notification.source)
            .put("packageName", notification.packageName)
            .put("sender", notification.sender)
            .put("title", notification.title)
            .put("text", notification.text)
            .put("arrivalTime", notification.arrivalTime)
            .put("groupKey", notification.groupKey)
            .put("isMessage", notification.isMessage)
            .put("previewAvailable", notification.previewAvailable))
        while (current.length() > 200) current.remove(0)
        write(current)
    }

    fun read(): JSONArray {
        val raw = CredentialStore(context).readSlot("notifications") ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }

    fun clear() = CredentialStore(context).clearSlot("notifications")

    private fun write(value: JSONArray) = CredentialStore(context).saveSlot("notifications", value.toString())
}
