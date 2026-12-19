package com.alalamia.aicommerce

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIdentityConflictTest {
    @Test fun backendRejectionKeepsItsStatusCodeAndErrorCode() {
        val error = BackendHttpException(409, ZeroTouchProvisioner.CONFLICT_CODE, "معرّف الجهاز مستخدم")
        assertEquals(409, error.status)
        assertEquals("DEVICE_ID_CONFLICT", error.code)
        assertTrue(error.message!!.contains("409"))
    }

    @Test fun conflictCodeMatchesTheDesktopBackendContract() {
        // src/backend/services/device-provisioning.js DEVICE_ID_CONFLICT
        assertEquals("DEVICE_ID_CONFLICT", ZeroTouchProvisioner.CONFLICT_CODE)
    }
}
