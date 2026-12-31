package com.alalamia.aicommerce

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class SignedCommandVerifierTest {
    private val now = Instant.parse("2030-01-01T00:00:00Z")
    private val secret = "test-only-command-secret"

    private fun envelope(capability: String = "device.status", params: String = "{}", expires: String = "2030-01-01T00:05:00Z"): JSONObject {
        val hash = MessageDigest.getInstance("SHA-256").digest(params.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        val item = JSONObject().put("id", "test-command-1").put("deviceId", 7).put("capability", capability)
            .put("paramsCanonical", params).put("paramsHash", hash).put("expiresAt", expires).put("nonce", "test-nonce")
        val canonical = listOf("ALAMIA-CMD1", "test-command-1", "7", capability, hash, expires, "test-nonce").joinToString("\n")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return item.put("signature", mac.doFinal(canonical.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) })
    }

    private fun code(item: JSONObject, deviceId: Int = 7, key: String = secret) = SignedCommandVerifier.verify(item, key, deviceId, now)?.first

    @Test fun acceptsFixturesProducedByDesktopCapabilitiesDispatchAndPull() {
        val fixture = JSONObject(javaClass.getResourceAsStream("/desktop-signed-commands.json")!!.bufferedReader().use { it.readText() })
        val items = fixture.getJSONArray("items")
        assertEquals(3, items.length())
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            assertNull(SignedCommandVerifier.verify(item, secret, fixture.getInt("deviceId"), Instant.parse(item.getString("createdAt"))))
        }
    }
    @Test fun acceptsAllRegisteredCapabilitiesWithoutExecutingThem() {
        for (capability in listOf("device.status", "device.open_app", "device.send_sms", "device.send_whatsapp")) assertNull(code(envelope(capability)))
    }
    @Test fun acceptsSignedWhatsAppCommand() {
        val item = envelope("device.send_whatsapp", "{\"to\":\"+967777255617\",\"text\":\"مرحبًا\",\"mode\":\"intent\"}")
        assertNull(code(item))
    }
    @Test fun rejectsUnknownCapability() { assertEquals("UNSUPPORTED_CAPABILITY", code(envelope("device.send_telegram"))) }
    @Test fun acceptsSignedUnicodeAndUsesCanonicalPayloadNotUnsignedCopy() {
        val item = envelope("device.send_sms", "{\"text\":\"مرحبًا ١٢٣\",\"to\":\"0501234567\"}")
        item.put("params", JSONObject().put("text", "different unsigned copy"))
        assertNull(code(item))
    }
    @Test fun rejectsAlteredParams() { assertEquals("INVALID_PARAMS", code(envelope().put("paramsCanonical", "{\"changed\":true}"))) }
    @Test fun rejectsSignedMalformedJsonAndArrays() {
        for (params in listOf("not-json", "[]", "null")) assertEquals("INVALID_PARAMS", code(envelope(params = params)))
    }
    @Test fun rejectsWrongOrUnknownDevice() {
        assertEquals("WRONG_DEVICE", code(envelope(), 8))
        assertEquals("WRONG_DEVICE", code(envelope(), -1))
        assertEquals("WRONG_DEVICE", code(envelope().put("deviceId", 0)))
    }
    @Test fun rejectsExpiredAndInvalidExpiry() {
        assertEquals("EXPIRED", code(envelope(expires = now.toString())))
        assertEquals("EXPIRED", code(envelope(expires = "2029-12-31T23:59:59Z")))
        assertEquals("INVALID_EXPIRY", code(envelope(expires = "tomorrow")))
    }
    @Test fun rejectsAlteredSignatureAndMissingKey() {
        assertEquals("INVALID_SIGNATURE", code(envelope().put("signature", "00")))
        assertEquals("INVALID_SIGNATURE", code(envelope(), key = ""))
    }
    @Test fun rejectsUnregisteredCapabilityAndUnsafeIdentifier() {
        assertEquals("UNSUPPORTED_CAPABILITY", code(envelope("device.run_shell")))
        assertEquals("INVALID_ID", code(envelope().put("id", "../other-command")))
    }
    @Test fun rejectsBlankOrMultilineNonce() {
        assertEquals("INVALID_NONCE", code(envelope().put("nonce", "")))
        assertEquals("INVALID_NONCE", code(envelope().put("nonce", "first\nsecond")))
    }
    @Test fun rejectsTamperingWithCapabilityExpiryAndNonce() {
        for ((field, value) in listOf("capability" to "device.open_app", "expiresAt" to "2030-01-01T00:06:00Z", "nonce" to "other-nonce")) {
            assertEquals("INVALID_SIGNATURE", code(envelope().put(field, value)))
        }
    }
}
