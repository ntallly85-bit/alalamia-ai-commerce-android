package com.alalamia.aicommerce

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class NotificationStore(private val context: Context) {
    fun append(packageName: String, appName: String?, title: String?, text: String?, timestamp: Long) {
        val current = read()
        current.put(JSONObject()
            .put("notificationId", "$packageName:$timestamp:${current.length()}")
            .put("packageName", packageName)
            .put("appName", appName)
            .put("title", title)
            .put("text", text)
            .put("notificationTimestamp", timestamp.toString()))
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
