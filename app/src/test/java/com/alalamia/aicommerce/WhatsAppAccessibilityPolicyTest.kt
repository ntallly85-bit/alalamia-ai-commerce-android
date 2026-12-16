package com.alalamia.aicommerce

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppAccessibilityPolicyTest {
    @Test
    fun acceptsOnlyWhatsAppBusinessPackage() {
        assertTrue(WhatsAppAccessibilityPolicy.acceptsPackage("com.whatsapp.w4b"))
        assertFalse(WhatsAppAccessibilityPolicy.acceptsPackage("com.whatsapp"))
        assertFalse(WhatsAppAccessibilityPolicy.acceptsPackage("com.example.other"))
        assertFalse(WhatsAppAccessibilityPolicy.acceptsPackage(null))
    }

    @Test
    fun rejectsSensitiveLabels() {
        assertTrue(WhatsAppAccessibilityPolicy.isSensitiveLabel("Verification code"))
        assertTrue(WhatsAppAccessibilityPolicy.isSensitiveLabel("كلمة المرور"))
        assertTrue(WhatsAppAccessibilityPolicy.isSensitiveLabel("QR code"))
        assertFalse(WhatsAppAccessibilityPolicy.isSensitiveLabel("محادثة العميل"))
    }

    @Test
    fun allowsObservationOnly() {
        assertTrue(WhatsAppAccessibilityPolicy.allowedAction("observe_foreground_app"))
        assertFalse(WhatsAppAccessibilityPolicy.allowedAction("click_send"))
        assertFalse(WhatsAppAccessibilityPolicy.allowedAction("read_message_text"))
        assertFalse(WhatsAppAccessibilityPolicy.allowedAction("send_message"))
    }
}
