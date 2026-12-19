package com.alalamia.aicommerce

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Typed backend rejection so callers can react to specific codes (e.g. DEVICE_ID_CONFLICT). */
class BackendHttpException(val status: Int, val code: String, val backendMessage: String) :
    Exception("Backend رفض الطلب ($status): $backendMessage")

class DeviceApiClient(private val connectionManager: ConnectionManager) {
    fun register(endpoint: ConnectionManager.Endpoint, deviceUuid: String, deviceName: String, appVersion: String, osVersion: String): JSONObject {
        return request(endpoint, "/api/v1/android/devices/register", "POST", JSONObject()
            .put("deviceUuid", deviceUuid)
            .put("deviceName", deviceName)
            .put("appVersion", appVersion)
            .put("osVersion", osVersion))
    }

    fun authenticate(endpoint: ConnectionManager.Endpoint, deviceUuid: String, credential: String): JSONObject {
        return request(endpoint, "/api/v1/android/devices/authenticate", "POST", JSONObject()
            .put("deviceUuid", deviceUuid)
            .put("credential", credential))
    }

    /** Zero-touch registration: the device public key replaces any manual credential entry. */
    fun provision(endpoint: ConnectionManager.Endpoint, payload: JSONObject): JSONObject {
        return request(endpoint, "/api/v1/android/provision", "POST", payload)
    }

    /** Server-issued nonce that the device signs with its Keystore key before refreshing tokens. */
    fun challenge(endpoint: ConnectionManager.Endpoint, deviceUuid: String): JSONObject {
        return request(endpoint, "/api/v1/android/devices/challenge", "POST", JSONObject().put("deviceUuid", deviceUuid))
    }

    fun refresh(endpoint: ConnectionManager.Endpoint, payload: JSONObject): JSONObject {
        return request(endpoint, "/api/v1/android/devices/refresh", "POST", payload)
    }

    /** Redeems a one-time pairing code from the dashboard for the long-lived device credential. */
    fun pair(endpoint: ConnectionManager.Endpoint, deviceUuid: String, pairingCode: String): JSONObject {
        require(pairingCode.isNotBlank())
        return request(endpoint, "/api/v1/android/devices/pair", "POST", JSONObject()
            .put("deviceUuid", deviceUuid)
            .put("pairingCode", pairingCode))
    }

    fun heartbeat(
        endpoint: ConnectionManager.Endpoint,
        sessionToken: String,
        appVersion: String,
        osVersion: String,
        whatsappAccessibilityEnabled: Boolean = false,
        whatsappAccessibilityPackage: String = WhatsAppAccessibilityPolicy.WHATSAPP_BUSINESS_PACKAGE
    ): JSONObject {
        return request(endpoint, "/api/v1/android/devices/heartbeat", "POST", JSONObject()
            .put("appVersion", appVersion)
            .put("osVersion", osVersion)
            .put("whatsappAccessibilityEnabled", whatsappAccessibilityEnabled)
            .put("whatsappAccessibilityPackage", whatsappAccessibilityPackage), sessionToken)
    }

    fun uploadData(endpoint: ConnectionManager.Endpoint, sessionToken: String, payload: JSONObject): JSONObject {
        return request(endpoint, "/api/v1/android/data/batch", "POST", payload, sessionToken)
    }

    /** Optional FCM integration: registers a provider token only; it never sends notifications. */
    fun registerFcmToken(endpoint: ConnectionManager.Endpoint, sessionToken: String, fcmToken: String): JSONObject {
        require(fcmToken.isNotBlank())
        return request(endpoint, "/api/v1/android/devices/push-token", "POST", JSONObject().put("token", fcmToken), sessionToken)
    }

    /** Removes the provider token; the backend stores only its hash. */
    fun deleteFcmToken(endpoint: ConnectionManager.Endpoint, sessionToken: String, fcmToken: String): JSONObject {
        require(fcmToken.isNotBlank())
        return request(endpoint, "/api/v1/android/devices/push-token", "DELETE", JSONObject().put("token", fcmToken), sessionToken)
    }

    /** One-time server key used to verify signed command envelopes. */
    fun commandKey(endpoint: ConnectionManager.Endpoint, sessionToken: String): JSONObject {
        return request(endpoint, "/api/v1/android/devices/command-key", "POST", JSONObject(), sessionToken)
    }

    fun pullCommands(endpoint: ConnectionManager.Endpoint, sessionToken: String, after: String? = null): JSONObject {
        val suffix = after?.takeIf { it.isNotBlank() }?.let { "?after=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: ""
        return request(endpoint, "/api/v1/android/commands$suffix", "GET", JSONObject(), sessionToken)
    }

    fun acknowledgeCommand(endpoint: ConnectionManager.Endpoint, sessionToken: String, commandId: String): JSONObject {
        return request(endpoint, "/api/v1/android/commands/$commandId/ack", "POST", JSONObject(), sessionToken)
    }

    fun reportCommandResult(endpoint: ConnectionManager.Endpoint, sessionToken: String, commandId: String, payload: JSONObject): JSONObject {
        return request(endpoint, "/api/v1/android/commands/$commandId/result", "POST", payload, sessionToken)
    }

    private fun request(endpoint: ConnectionManager.Endpoint, path: String, method: String, body: JSONObject, token: String? = null): JSONObject {
        val connection = URL(endpoint.baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.requestMethod = method
        connection.setRequestProperty("Content-Type", "application/json")
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        if (method != "GET") {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val responseCode = connection.responseCode
        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
        if (responseCode !in 200..299) {
            val errorBody = runCatching { JSONObject(response).optJSONObject("error") }.getOrNull()
            val message = errorBody?.optString("message").orEmpty()
            throw BackendHttpException(responseCode, errorBody?.optString("code").orEmpty(), message.ifBlank { "استجابة غير صالحة" })
        }
        return JSONObject(response)
    }
}
