package com.alalamia.aicommerce

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject

object AndroidDataCollector {
    fun collect(context: Context, enabled: Set<String>): JSONObject {
        val payload = JSONObject()
        if ("contacts" in enabled && granted(context, Manifest.permission.READ_CONTACTS)) payload.put("contacts", contacts(context))
        if ("messages" in enabled && granted(context, Manifest.permission.READ_SMS)) payload.put("messages", messages(context))
        if ("calls" in enabled && granted(context, Manifest.permission.READ_CALL_LOG)) payload.put("calls", calls(context))
        if ("notifications" in enabled) payload.put("whatsappNotifications", NotificationStore(context).read())
        return payload
    }

    private fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun contacts(context: Context): JSONArray {
        val out = JSONArray()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone._ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        runCatching {
            context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null, "display_name ASC")?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone._ID)
                val name = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val number = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) out.put(JSONObject()
                    .put("contactId", cursor.getString(id))
                    .put("displayName", cursor.getString(name))
                    .put("phoneNumber", cursor.getString(number))
                    .put("normalizedPhone", normalize(cursor.getString(number))))
            }
        }
        return out
    }

    private fun messages(context: Context): JSONArray {
        val out = JSONArray()
        val projection = arrayOf("_id", "thread_id", "address", "person", "body", "type", "date", "read")
        runCatching {
            context.contentResolver.query(Telephony.Sms.CONTENT_URI, projection, null, null, "date DESC")?.use { cursor ->
                val indexes = projection.associateWith { cursor.getColumnIndex(it) }
                while (cursor.moveToNext()) out.put(JSONObject()
                    .put("messageId", cursor.getString(indexes.getValue("_id")))
                    .put("threadId", value(cursor, indexes.getValue("thread_id")))
                    .put("address", value(cursor, indexes.getValue("address")))
                    .put("personName", value(cursor, indexes.getValue("person")))
                    .put("body", value(cursor, indexes.getValue("body")))
                    .put("messageType", value(cursor, indexes.getValue("type")))
                    .put("messageTimestamp", value(cursor, indexes.getValue("date")))
                    .put("readState", value(cursor, indexes.getValue("read"))))
            }
        }
        return out
    }

    private fun calls(context: Context): JSONArray {
        val out = JSONArray()
        val projection = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DURATION, CallLog.Calls.DATE)
        runCatching {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, projection, null, null, "date DESC")?.use { cursor ->
                val indexes = projection.associateWith { cursor.getColumnIndex(it) }
                while (cursor.moveToNext()) out.put(JSONObject()
                    .put("callId", cursor.getString(indexes.getValue(CallLog.Calls._ID)))
                    .put("phoneNumber", value(cursor, indexes.getValue(CallLog.Calls.NUMBER)))
                    .put("personName", value(cursor, indexes.getValue(CallLog.Calls.CACHED_NAME)))
                    .put("callType", value(cursor, indexes.getValue(CallLog.Calls.TYPE)))
                    .put("durationSeconds", value(cursor, indexes.getValue(CallLog.Calls.DURATION)))
                    .put("callTimestamp", value(cursor, indexes.getValue(CallLog.Calls.DATE))))
            }
        }
        return out
    }

    private fun value(cursor: android.database.Cursor, index: Int): String? = if (index >= 0 && !cursor.isNull(index)) cursor.getString(index) else null
    private fun normalize(number: String?): String? = number?.filter { it.isDigit() || it == '+' }
}
