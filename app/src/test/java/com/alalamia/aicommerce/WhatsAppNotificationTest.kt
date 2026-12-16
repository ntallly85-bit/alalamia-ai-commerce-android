package com.alalamia.aicommerce

import org.junit.Assert.*
import org.junit.Test

class WhatsAppNotificationTest {
    @Test fun supportsNormalAndBusinessIndependently() {
        assertEquals("whatsapp", WhatsAppNotificationPolicy.sourceFor("com.whatsapp"))
        assertEquals("whatsapp_business", WhatsAppNotificationPolicy.sourceFor("com.whatsapp.w4b"))
        assertNull(WhatsAppNotificationPolicy.sourceFor("com.android.mms"))
        assertNull(WhatsAppNotificationPolicy.sourceFor("com.example.other"))
    }

    @Test fun fingerprintIsStableAndChangesForDistinctNotifications() {
        val first = WhatsAppNotificationPolicy.fingerprint("com.whatsapp", "أحمد", "مرحبا", 100L, "g")
        assertEquals(first, WhatsAppNotificationPolicy.fingerprint("com.whatsapp", "أحمد", "مرحبا", 100L, "g"))
        assertNotEquals(first, WhatsAppNotificationPolicy.fingerprint("com.whatsapp", "أحمد", "رسالة ثانية", 101L, "g"))
    }

    @Test fun missingPreviewIsStillAValidMessageCandidateButEmptyUpdateIsNot() {
        assertTrue(WhatsAppNotificationPolicy.isLikelyMessage("أحمد", null, null))
        assertFalse(WhatsAppNotificationPolicy.isLikelyMessage(null, null, null))
        assertFalse(WhatsAppNotificationPolicy.isLikelyMessage("مكالمة فائتة", null, null))
    }
}
