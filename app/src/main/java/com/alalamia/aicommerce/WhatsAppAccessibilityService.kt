package com.alalamia.aicommerce

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent

/**
 * User-enabled, observe-only integration for WhatsApp and WhatsApp Business.
 *
 * Safety boundaries:
 * - Android enables this service only after explicit user action in Settings.
 * - The manifest configuration allow-lists WhatsApp and WhatsApp Business only.
 * - Window content retrieval is disabled, so this service cannot read message text,
 *   passwords, QR codes, verification codes, or clipboard-like content.
 * - No node traversal, click, text injection, message send, or AI command execution.
 */
class WhatsAppAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 250
            packageNames = arrayOf(WhatsAppAccessibilityPolicy.WHATSAPP_PACKAGE, WhatsAppAccessibilityPolicy.WHATSAPP_BUSINESS_PACKAGE)
            flags = 0
        }
        serviceInfo = info
        recordStatus("connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString()
        if (!WhatsAppAccessibilityPolicy.acceptsPackage(packageName)) return
        // Deliberately record only package/timestamp. Never inspect event.text or source nodes.
        getSharedPreferences(WhatsAppAccessibilityPolicy.STATUS_PREFS, MODE_PRIVATE).edit()
            .putString(WhatsAppAccessibilityPolicy.KEY_LAST_ALLOWED_PACKAGE, packageName)
            .putLong(WhatsAppAccessibilityPolicy.KEY_LAST_EVENT_AT, System.currentTimeMillis())
            .apply()
    }

    override fun onInterrupt() {
        recordStatus("interrupted")
    }

    private fun recordStatus(value: String) {
        getSharedPreferences(WhatsAppAccessibilityPolicy.STATUS_PREFS, MODE_PRIVATE).edit()
            .putString("service_status", value)
            .apply()
    }
}
