package com.alalamia.aicommerce

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.telephony.SmsManager
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pulls signed command envelopes, verifies them, executes only registered capabilities,
 * and reports the real result. It never decides approvals: the dashboard does.
 */
class CommandRunner(private val context: Context) {
    private val prefs = context.getSharedPreferences(AndroidSyncJobService.PREFS, Context.MODE_PRIVATE)
    private val store = CredentialStore(context)

    fun runOnce(endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient): Int {
        val secret = ensureKey(endpoint, token, client)
        retryPendingReports(endpoint, token, client)
        val response = client.pullCommands(endpoint, token, prefs.getString(KEY_LAST_PULL, null))
        val data = response.optJSONObject("data") ?: response
        val deviceId = data.optInt("deviceId", 0)
        if (deviceId > 0) prefs.edit().putInt(KEY_DEVICE_ID, deviceId).apply()
        val items = data.optJSONArray("items") ?: return 0
        var executed = 0
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (handle(item, secret, endpoint, token, client)) executed += 1
        }
        val cursor = data.optString("serverTime").takeIf { it.isNotBlank() } ?: Instant.now().toString()
        prefs.edit().putString(KEY_LAST_PULL, cursor).apply()
        return executed
    }

    private fun ensureKey(endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient): String {
        store.readSlot("command_secret")?.takeIf { it.isNotBlank() }?.let { return it }
        val response = client.commandKey(endpoint, token)
        val data = response.optJSONObject("data") ?: response
        val secret = data.optString("commandSecret")
        check(secret.isNotBlank()) { "لم يصدر الخادم مفتاح أوامر" }
        store.saveSlot("command_secret", secret)
        return secret
    }

    private fun handle(item: JSONObject, secret: String, endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient): Boolean {
        val id = item.optString("id")
        if (id.isBlank()) return false
        val known = executed().optString(id).takeIf { it.isNotBlank() }
        if (known != null) {
            if (known.contains("\"executing\"")) {
                reportPayload(endpoint, token, client, id, resultPayload("failed", Instant.now().toString(), null, "UNCERTAIN_EXECUTION", "انقطع التنفيذ قبل تأكيد النتيجة؛ لم تُعد المحاولة لمنع التكرار."))
            } else {
                reportPayload(endpoint, token, client, id, JSONObject(known))
            }
            return false
        }

        val startedAt = Instant.now().toString()
        val failure = verify(item, secret)
        if (failure != null) {
            val payload = resultPayload("failed", startedAt, null, failure.first, failure.second)
            markExecuted(id, payload)
            reportPayload(endpoint, token, client, id, payload)
            return false
        }

        runCatching { client.acknowledgeCommand(endpoint, token, id) }
        markExecuted(id, JSONObject().put("status", "executing").put("startedAt", startedAt))
        val capability = item.optString("capability")
        // Execute exactly the signed canonical payload, not a separately supplied copy.
        val params = runCatching { JSONObject(item.optString("paramsCanonical")) }.getOrDefault(JSONObject())
        val result = runCatching { execute(capability, params) }
            .getOrElse { errorResult("EXECUTION_ERROR", it.message ?: "فشل غير معروف") }
        val ok = result.optBoolean("ok")
        val payload = resultPayload(if (ok) "succeeded" else "failed", startedAt, result, if (ok) null else result.optJSONObject("error")?.optString("code") ?: "EXECUTION_FAILED", if (ok) null else result.optJSONObject("error")?.optString("message") ?: "فشل التنفيذ")
        markExecuted(id, payload)
        reportPayload(endpoint, token, client, id, payload)
        return true
    }

    private fun verify(item: JSONObject, secret: String): Pair<String, String>? {
        val expectedDevice = prefs.getInt(KEY_DEVICE_ID, -1)
        if (expectedDevice > 0 && item.optInt("deviceId", -1) != expectedDevice) return "WRONG_DEVICE" to "الأمر غير موجه لهذا الجهاز"
        val expiresAt = runCatching { Instant.parse(item.optString("expiresAt")) }.getOrNull()
            ?: return "INVALID_EXPIRY" to "وقت انتهاء الأمر غير صالح"
        if (expiresAt.isBefore(Instant.now())) return "EXPIRED" to "انتهت صلاحية الأمر"
        val canonicalParams = item.optString("paramsCanonical")
        val paramsHash = item.optString("paramsHash")
        if (canonicalParams.isBlank() || paramsHash.isBlank() || sha256(canonicalParams) != paramsHash) {
            return "INVALID_PARAMS" to "حمولة الأمر غير مطابقة للتوقيع"
        }
        val canonical = listOf(
            "ALAMIA-CMD1",
            item.optString("id"),
            item.optInt("deviceId", -1).toString(),
            item.optString("capability"),
            paramsHash,
            item.optString("expiresAt"),
            item.optString("nonce")
        ).joinToString("\n")
        val expected = hmac(secret, canonical)
        if (!MessageDigest.isEqual(expected.toByteArray(), item.optString("signature").toByteArray())) {
            return "INVALID_SIGNATURE" to "توقيع الأمر غير صالح"
        }
        return null
    }

    private fun execute(capability: String, params: JSONObject): JSONObject = when (capability) {
        "device.status" -> deviceStatus()
        "device.open_app" -> openApp(params)
        "device.send_sms" -> sendSms(params)
        else -> errorResult("UNSUPPORTED_CAPABILITY", "القدرة غير مدعومة على هذا الإصدار: $capability")
    }

    private fun deviceStatus(): JSONObject {
        val battery = context.getSystemService(BatteryManager::class.java)
        val level = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val active = connectivity?.activeNetwork
        val network = active?.let { connectivity.getNetworkCapabilities(it) }
        val type = when {
            network?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "wifi"
            network?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "cellular"
            network?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "ethernet"
            else -> "none"
        }
        val stat = StatFs(context.filesDir.absolutePath)
        val power = context.getSystemService(PowerManager::class.java)
        return ok(JSONObject()
            .put("model", Build.MODEL)
            .put("manufacturer", Build.MANUFACTURER)
            .put("androidVersion", Build.VERSION.RELEASE ?: "unknown")
            .put("sdk", Build.VERSION.SDK_INT)
            .put("appVersion", appVersion())
            .put("battery", JSONObject().put("level", if (level < 0) JSONObject.NULL else level).put("charging", charging))
            .put("network", JSONObject().put("type", type).put("connected", network != null))
            .put("storage", JSONObject().put("freeMb", stat.availableBytes / (1024 * 1024)))
            .put("screenOn", power?.isInteractive ?: false)
            .put("uptimeSeconds", SystemClock.elapsedRealtime() / 1000))
    }

    private fun openApp(params: JSONObject): JSONObject {
        val packageName = params.optString("package").takeIf { it.isNotBlank() }
            ?: when (params.optString("app")) {
                "whatsapp" -> "com.whatsapp"
                "whatsapp_business" -> "com.whatsapp.w4b"
                "settings" -> "com.android.settings"
                "camera" -> "com.android.camera"
                "chrome", "browser" -> "com.android.chrome"
                else -> ""
            }
        if (packageName.isBlank()) return errorResult("INVALID_APP", "اسم التطبيق غير معروف")
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return errorResult("APP_NOT_FOUND", "التطبيق غير مثبت: $packageName")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ok(JSONObject().put("launched", true).put("package", packageName).put("app", params.optString("app")))
        }.getOrElse {
            errorResult("BACKGROUND_START_BLOCKED", "نظام Android منع فتح التطبيق من الخلفية. افتح التطبيق مرة واحدة ثم أعد المحاولة. (${it.message})")
        }
    }

    private fun sendSms(params: JSONObject): JSONObject {
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return errorResult("PERMISSION_DENIED", "صلاحية إرسال SMS غير ممنوحة على الهاتف")
        }
        val to = params.optString("to")
        val text = params.optString("text")
        if (to.isBlank() || text.isBlank()) return errorResult("INVALID_INPUT", "الرقم والنص مطلوبان")
        val action = "com.alalamia.aicommerce.SMS_SENT.${System.currentTimeMillis()}"
        val latch = CountDownLatch(1)
        var resultCode = Activity.RESULT_CANCELED
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
                latch.countDown()
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, IntentFilter(action))
        }
        return try {
            val sent = PendingIntent.getBroadcast(
                context,
                action.hashCode(),
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            sms.sendTextMessage(to, null, text, sent, null)
            if (!latch.await(20, TimeUnit.SECONDS)) {
                errorResult("SMS_CONFIRMATION_TIMEOUT", "لم يصل تأكيد من نظام الهاتف خلال 20 ثانية؛ قد تكون الرسالة أُرسلت.").also {
                    it.optJSONObject("error")?.put("mayHaveSent", true)
                }
            } else if (resultCode == Activity.RESULT_OK) {
                ok(JSONObject().put("dispatched", true).put("sent", true).put("delivery", "dispatched").put("messageId", "sms-${System.currentTimeMillis()}"))
            } else {
                errorResult("SMS_SEND_FAILED", "رفض نظام الهاتف الإرسال (رمز $resultCode)")
            }
        } catch (error: Throwable) {
            errorResult("SMS_SEND_FAILED", error.message ?: "فشل إرسال SMS")
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun retryPendingReports(endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient) {
        val pending = pendingReports()
        val ids = pending.keys().asSequence().toList()
        for (id in ids) {
            val payload = runCatching { JSONObject(pending.optString(id)) }.getOrNull()
            if (payload == null) {
                clearPendingReport(id)
            } else {
                reportPayload(endpoint, token, client, id, payload)
            }
        }
    }

    private fun reportPayload(endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient, id: String, payload: JSONObject): Boolean {
        val sent = runCatching {
            client.reportCommandResult(endpoint, token, id, payload)
            true
        }.getOrDefault(false)
        if (sent) clearPendingReport(id) else queuePendingReport(id, payload)
        return sent
    }

    private fun pendingReports(): JSONObject = runCatching {
        JSONObject(store.readSlot(KEY_PENDING_REPORTS) ?: "{}")
    }.getOrDefault(JSONObject())

    private fun queuePendingReport(id: String, payload: JSONObject) {
        val pending = pendingReports()
        pending.put(id, payload.toString())
        while (pending.length() > 50) pending.remove(pending.keys().next())
        store.saveSlot(KEY_PENDING_REPORTS, pending.toString())
    }

    private fun clearPendingReport(id: String) {
        val pending = pendingReports()
        if (!pending.has(id)) return
        pending.remove(id)
        store.saveSlot(KEY_PENDING_REPORTS, pending.toString())
    }

    private fun resultPayload(status: String, startedAt: String, result: JSONObject?, code: String?, message: String?): JSONObject {
        val payload = JSONObject().put("status", status).put("startedAt", startedAt).put("finishedAt", Instant.now().toString())
        if (result != null) payload.put("result", result)
        if (code != null) payload.put("error", "$code: ${message ?: ""}".trim())
        return payload
    }

    private fun ok(data: JSONObject) = JSONObject().put("ok", true).put("data", data)

    private fun errorResult(code: String, message: String) =
        JSONObject().put("ok", false).put("error", JSONObject().put("code", code).put("message", message))

    private fun executed(): JSONObject = runCatching { JSONObject(prefs.getString(KEY_EXECUTED, "{}") ?: "{}") }.getOrDefault(JSONObject())

    private fun markExecuted(id: String, payload: JSONObject) {
        val current = executed()
        current.put(id, payload.toString())
        while (current.length() > 50) {
            val first = current.keys().next()
            current.remove(first)
        }
        prefs.edit().putString(KEY_EXECUTED, current.toString()).apply()
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun hmac(secret: String, value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun appVersion(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0" }.getOrDefault("0.1.0")

    companion object {
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_LAST_PULL = "commands_last_pull"
        const val KEY_EXECUTED = "commands_executed"
        const val KEY_PENDING_REPORTS = "commands_pending_reports"
    }
}
