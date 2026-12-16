package com.alalamia.aicommerce

import java.security.MessageDigest

/** Pure WhatsApp notification contract. It never reads window content or sends messages. */
data class WhatsAppNotification(
    val notificationId: String,
    val fingerprint: String,
    val source: String,
    val packageName: String,
    val sender: String?,
    val title: String?,
    val text: String?,
    val arrivalTime: Long,
    val groupKey: String?,
    val isMessage: Boolean,
    val previewAvailable: Boolean
)

object WhatsAppNotificationPolicy {
    const val WHATSAPP_PACKAGE = "com.whatsapp"
    const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
    const val SOURCE_WHATSAPP = "whatsapp"
    const val SOURCE_WHATSAPP_BUSINESS = "whatsapp_business"

    fun sourceFor(packageName: String?): String? = when (packageName) {
        WHATSAPP_PACKAGE -> SOURCE_WHATSAPP
        WHATSAPP_BUSINESS_PACKAGE -> SOURCE_WHATSAPP_BUSINESS
        else -> null
    }

    fun accepts(packageName: String?): Boolean = sourceFor(packageName) != null

    fun isLikelyMessage(title: String?, text: String?, subText: String?): Boolean {
        val value = listOf(title, text, subText).filterNotNull().joinToString(" ").trim()
        if (value.isBlank()) return false
        val lower = value.lowercase()
        return !listOf("call", "مكالمة", "status", "حالة", "تم تحديث", "updated").any(lower::contains)
    }

    fun fingerprint(packageName: String, title: String?, text: String?, arrivalTime: Long, groupKey: String?): String {
        val canonical = listOf(packageName, title.orEmpty(), text.orEmpty(), arrivalTime.toString(), groupKey.orEmpty()).joinToString("\u0001")
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
