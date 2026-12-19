package com.alalamia.aicommerce

import android.content.Context
import android.os.Build
import org.json.JSONObject

/**
 * Zero-touch connector: resolves the Windows hub, provisions the device key exactly once, and keeps
 * the access token fresh through a signed challenge. No address, password or pairing code is needed.
 */
class ZeroTouchProvisioner(private val context: Context) {
    sealed class Result {
        data class Connected(val endpoint: ConnectionManager.Endpoint, val device: JSONObject, val token: String) : Result()
        data class PendingApproval(val endpoint: ConnectionManager.Endpoint, val device: JSONObject, val reason: String) : Result()
        data class Offline(val message: String) : Result()
    }

    private val preferences = context.getSharedPreferences(AndroidSyncJobService.PREFS, Context.MODE_PRIVATE)
    private val store = CredentialStore(context)
    private val identity = DeviceIdentity(context)

    fun connect(): Result {
        val errors = mutableListOf<String>()
        for (candidate in endpointCandidates()) {
            val manager = runCatching { ConnectionManager(candidate) }.getOrNull() ?: continue
            val endpoint = runCatching { manager.endpoint() }.getOrNull() ?: continue
            if (!manager.checkHealth(endpoint)) {
                errors.add("${endpoint.baseUrl}: لا استجابة")
                continue
            }
            val result = runCatching { establish(manager, endpoint) }.getOrElse { error ->
                errors.add("${endpoint.baseUrl}: ${error.message ?: "فشل الاتصال"}")
                Result.Offline(error.message ?: "فشل الاتصال بالخادم")
            }
            if (result is Result.Connected || result is Result.PendingApproval) {
                preferences.edit().putString(AndroidSyncJobService.KEY_ENDPOINT, endpoint.baseUrl).apply()
            }
            return result
        }
        return Result.Offline(errors.firstOrNull() ?: "لم يُعثر على خادم Alalamia على الشبكة")
    }

    private fun establish(manager: ConnectionManager, endpoint: ConnectionManager.Endpoint): Result {
        val client = DeviceApiClient(manager)
        val installId = identity.installId()
        val accessToken = store.readSlot("session_token")
        val refreshToken = store.readSlot("refresh_token")

        if (!accessToken.isNullOrBlank() && !refreshToken.isNullOrBlank()) {
            val heartbeat = runCatching { client.heartbeat(endpoint, accessToken, appVersion(), osVersion()) }.getOrNull()
            if (heartbeat != null) {
                val device = heartbeat.optJSONObject("data")?.optJSONObject("device") ?: JSONObject()
                rememberDevice(device)
                return Result.Connected(endpoint, device, accessToken)
            }
            runCatching { renew(client, endpoint, installId, refreshToken) }.getOrNull()?.let { return it }
        }

        val data = provisionWithConflictRecovery(client, endpoint, installId)
        val device = data.optJSONObject("device") ?: JSONObject()
        if (data.optBoolean("requiresApproval")) {
            return Result.PendingApproval(endpoint, device, data.optString("reason"))
        }
        val issued = data.optString("accessToken")
        check(issued.isNotBlank()) { "لم يصدر الخادم توكن وصول" }
        persist(data, issued)
        return Result.Connected(endpoint, device, issued)
    }

    private fun provisionBody(installId: String) = JSONObject()
        .put("installId", installId)
        .put("deviceName", deviceName())
        .put("platform", "android")
        .put("appVersion", appVersion())
        .put("osVersion", osVersion())
        .put("publicKey", identity.publicKeyBase64())
        .put("keyAlgorithm", "ES256")

    /**
     * Another phone (cloned ROM image, copied backup or app cloner) can present the same hardware
     * id. The backend rejects that with DEVICE_ID_CONFLICT; this phone then switches to its own
     * private id so both phones stay connected instead of disconnecting each other.
     */
    private fun provisionWithConflictRecovery(client: DeviceApiClient, endpoint: ConnectionManager.Endpoint, installId: String): JSONObject {
        val response = try {
            client.provision(endpoint, provisionBody(installId))
        } catch (error: BackendHttpException) {
            if (error.code != CONFLICT_CODE || error.status != 409) throw error
            val rotated = identity.rotateAfterConflict()
            store.clearSlot("session_token")
            store.clearSlot("refresh_token")
            client.provision(endpoint, provisionBody(rotated))
        }
        return response.optJSONObject("data") ?: response
    }

    private fun renew(client: DeviceApiClient, endpoint: ConnectionManager.Endpoint, installId: String, refreshToken: String): Result {
        val challengeResponse = client.challenge(endpoint, installId)
        val challenge = challengeResponse.optJSONObject("data") ?: challengeResponse
        val nonce = challenge.optString("nonce")
        check(nonce.isNotBlank()) { "لم يصدر الخادم تحديًا" }
        val signature = identity.sign("$REFRESH_PREFIX|$installId|$nonce")
        val response = client.refresh(
            endpoint,
            JSONObject()
                .put("deviceUuid", installId)
                .put("refreshToken", refreshToken)
                .put("nonce", nonce)
                .put("signature", signature)
        )
        val data = response.optJSONObject("data") ?: response
        val issued = data.optString("accessToken")
        check(issued.isNotBlank()) { "لم يصدر الخادم توكن وصول" }
        persist(data, issued)
        return Result.Connected(endpoint, data.optJSONObject("device") ?: JSONObject(), issued)
    }

    private fun persist(data: JSONObject, accessToken: String) {
        store.saveSlot("session_token", accessToken)
        data.optString("refreshToken").takeIf { it.isNotBlank() }?.let { store.saveSlot("refresh_token", it) }
        data.optJSONObject("device")?.let { rememberDevice(it) }
    }

    private fun rememberDevice(device: JSONObject) {
        val id = device.optInt("id", 0)
        if (id <= 0) return
        val previous = preferences.getInt(CommandRunner.KEY_DEVICE_ID, 0)
        if (previous > 0 && previous != id) {
            // A new device identity must never reuse the old command signing key or cursor.
            store.clearSlot("command_secret")
            store.clearSlot(CommandRunner.KEY_PENDING_REPORTS)
            preferences.edit().remove(CommandRunner.KEY_LAST_PULL).remove(CommandRunner.KEY_EXECUTED).apply()
        }
        preferences.edit().putInt(CommandRunner.KEY_DEVICE_ID, id).apply()
    }

    fun currentToken(): String? = store.readSlot("session_token")

    /** Ordered candidates: manual address, last working address, LAN discovery, gateway, build default. */
    fun endpointCandidates(): List<String> {
        val discovered = runCatching { ServerDiscovery(context).discover() }.getOrNull()
        val external = listOfNotNull(
            discovered?.externalBaseUrl,
            BuildConfig.BACKEND_EXTERNAL_URL.takeIf { it.isNotBlank() }
        )
        return BackendEndpointSelection.candidates(
            manual = preferences.getString(KEY_MANUAL_ENDPOINT, null),
            lastSuccessful = preferences.getString(AndroidSyncJobService.KEY_ENDPOINT, null),
            discovered = discovered?.baseUrls.orEmpty(),
            external = external,
            fallback = BackendConfig.baseUrl
        )
    }

    private fun deviceName(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" }

    private fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
    }.getOrDefault("0.1.0")

    private fun osVersion(): String = Build.VERSION.RELEASE ?: "unknown"

    companion object {
        const val KEY_MANUAL_ENDPOINT = "manual_backend_endpoint"
        const val CONFLICT_CODE = "DEVICE_ID_CONFLICT"
        const val REFRESH_PREFIX = "ALALAMIA-REFRESH-V1"
    }
}
