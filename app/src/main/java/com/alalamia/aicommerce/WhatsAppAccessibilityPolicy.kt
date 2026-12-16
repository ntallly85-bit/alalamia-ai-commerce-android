package com.alalamia.aicommerce

/**
 * Explicit allow-list for the limited WhatsApp Accessibility integration.
 * This policy deliberately does not expose message text, credentials, QR data, or nodes.
 */
object WhatsAppAccessibilityPolicy {
    const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
    const val WHATSAPP_PACKAGE = "com.whatsapp"
    const val STATUS_PREFS = "whatsapp_accessibility"
    const val KEY_LAST_ALLOWED_PACKAGE = "last_allowed_package"
    const val KEY_LAST_EVENT_AT = "last_event_at"

    fun acceptsPackage(packageName: String?): Boolean = packageName == WHATSAPP_BUSINESS_PACKAGE || packageName == WHATSAPP_PACKAGE

    fun isSensitiveLabel(label: String?): Boolean {
        val value = label?.lowercase() ?: return false
        return listOf("password", "كلمة المرور", "verification code", "رمز التحقق", "otp", "qr").any(value::contains)
    }

    /** No automated click, text extraction, or send action is allowed by this version. */
    fun allowedAction(action: String): Boolean = action == "observe_foreground_app"
}
