package com.alalamia.aicommerce

import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The same ALAMIA-CMD1 contract used by Desktop; no Android or execution dependencies. */
internal object SignedCommandVerifier {
    private val supported = setOf("device.status", "device.open_app", "device.send_sms", "device.send_whatsapp")

    fun verify(item: JSONObject, secret: String, expectedDeviceId: Int, now: Instant = Instant.now()): Pair<String, String>? {
        if (!item.optString("id").matches(Regex("[A-Za-z0-9_-]{1,128}"))) return "INVALID_ID" to "معرّف الأمر غير صالح"
        if (expectedDeviceId <= 0 || item.optInt("deviceId", -1) != expectedDeviceId) return "WRONG_DEVICE" to "الأمر غير موجه لهذا الجهاز"
        val expiresAt = runCatching { Instant.parse(item.optString("expiresAt")) }.getOrNull()
            ?: return "INVALID_EXPIRY" to "وقت انتهاء الأمر غير صالح"
        if (!expiresAt.isAfter(now)) return "EXPIRED" to "انتهت صلاحية الأمر"
        val canonicalParams = item.optString("paramsCanonical")
        val paramsHash = item.optString("paramsHash")
        if (canonicalParams.isBlank() || paramsHash.isBlank() || sha256(canonicalParams) != paramsHash) {
            return "INVALID_PARAMS" to "حمولة الأمر غير مطابقة للتوقيع"
        }
        if (runCatching { JSONObject(canonicalParams) }.isFailure) return "INVALID_PARAMS" to "حمولة الأمر ليست كائن JSON صالحًا"
        val nonce = item.optString("nonce")
        if (nonce.isBlank() || nonce.contains('\n') || nonce.contains('\r')) return "INVALID_NONCE" to "معرّف توقيع الأمر غير صالح"
        val capability = item.optString("capability")
        if (capability !in supported) return "UNSUPPORTED_CAPABILITY" to "القدرة غير مدعومة على هذا الإصدار"
        if (secret.isBlank()) return "INVALID_SIGNATURE" to "مفتاح التحقق غير متاح"
        val canonical = listOf("ALAMIA-CMD1", item.optString("id"), expectedDeviceId.toString(), capability,
            paramsHash, item.optString("expiresAt"), nonce).joinToString("\n")
        val expected = hmac(secret, canonical)
        if (!MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), item.optString("signature").toByteArray(Charsets.UTF_8))) {
            return "INVALID_SIGNATURE" to "توقيع الأمر غير صالح"
        }
        return null
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun hmac(secret: String, value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
