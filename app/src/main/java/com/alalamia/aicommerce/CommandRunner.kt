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
import android.net.Uri
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.telephony.SmsManager
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pulls signed command envelopes, verifies them, executes only registered capabilities,
 * and reports the real result. It never decides approvals: the dashboard does.
 */
class CommandRunner(private val context: Context) {
    private val prefs = context.getSharedPreferences(AndroidSyncJobService.PREFS, Context.MODE_PRIVATE)
    private val store = CredentialStore(context)
    private val journal = CommandExecutionJournal(
        { prefs.getString(KEY_EXECUTED, "{}") },
        { prefs.edit().putString(KEY_EXECUTED, it).commit() }
    )
    // Results live in their own durable queue (CredentialStore slot KEY_PENDING_REPORTS),
    // separate from the execution journal in SharedPreferences slot KEY_EXECUTED.
    private val outbox = CommandResultOutbox(
        { store.readSlot(KEY_PENDING_REPORTS) },
        { store.saveSlot(KEY_PENDING_REPORTS, it) }
    )

    private fun newReporter(endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient) =
        CommandResultReporter(outbox) { id, payload -> client.reportCommandResult(endpoint, token, id, payload) }

    fun runOnce(endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient): Int {
        val secret = ensureKey(endpoint, token, client)
        // One reporter per cycle: every queued report is attempted at most once.
        val reporter = newReporter(endpoint, token, client)
        reporter.retry()
        val response = client.pullCommands(endpoint, token, prefs.getString(KEY_LAST_PULL, null))
        val data = response.optJSONObject("data") ?: response
        val deviceId = data.optInt("deviceId", 0)
        if (deviceId > 0) prefs.edit().putInt(KEY_DEVICE_ID, deviceId).apply()
        val items = data.optJSONArray("items") ?: return 0
        var executed = 0
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (handle(item, secret, endpoint, token, client, reporter)) executed += 1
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

    private fun handle(item: JSONObject, secret: String, endpoint: ConnectionManager.Endpoint, token: String, client: DeviceApiClient, reporter: CommandResultReporter): Boolean {
        val id = item.optString("id")
        if (id.isBlank()) return false
        val known = journal.get(id)
        if (known != null) {
            if (known.optString("status") == "executing") {
                // Never re-execute an interrupted command; record the terminal outcome first.
                val payload = resultPayload("failed", known.optString("startedAt").ifBlank { Instant.now().toString() }, null, "UNCERTAIN_EXECUTION", "انقطع التنفيذ قبل تأكيد النتيجة؛ لم تُعد المحاولة لمنع التكرار.")
                markExecuted(id, payload)
                reporter.report(id, payload)
            } else {
                reporter.report(id, known)
            }
            return false
        }

        val startedAt = Instant.now().toString()
        val failure = SignedCommandVerifier.verify(item, secret, prefs.getInt(KEY_DEVICE_ID, -1))
        if (failure != null) {
            val payload = resultPayload("failed", startedAt, null, failure.first, failure.second)
            markExecuted(id, payload)
            reporter.report(id, payload)
            return false
        }

        // A successful synchronous disk write is required before any external effect.
        if (!journal.begin(id, startedAt)) return false
        runCatching { client.acknowledgeCommand(endpoint, token, id) }
        val capability = item.optString("capability")
        // Execute exactly the signed canonical payload, not a separately supplied copy.
        val params = JSONObject(item.optString("paramsCanonical"))
        val result = runCatching { execute(capability, params) }
            .getOrElse { errorResult("EXECUTION_ERROR", it.message ?: "فشل غير معروف") }
        val ok = result.optBoolean("ok")
        val payload = resultPayload(if (ok) "succeeded" else "failed", startedAt, result, if (ok) null else result.optJSONObject("error")?.optString("code") ?: "EXECUTION_FAILED", if (ok) null else result.optJSONObject("error")?.optString("message") ?: "فشل التنفيذ")
        markExecuted(id, payload)
        // The result is durably queued before this first network attempt.
        reporter.report(id, payload)
        return true
    }

    private fun execute(capability: String, params: JSONObject): JSONObject = when (capability) {
        "device.status" -> deviceStatus()
        "device.open_app" -> openApp(params)
        "device.send_sms" -> sendSms(params)
        "device.send_whatsapp" -> sendWhatsApp(params)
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
        val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        val parts = sms.divideMessage(text)
        val action = "com.alalamia.aicommerce.SMS_SENT.${System.currentTimeMillis()}"
        val latch = CountDownLatch(parts.size)
        val failed = AtomicBoolean(false)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
                if (resultCode != Activity.RESULT_OK) failed.set(true)
                latch.countDown()
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, IntentFilter(action))
        }
        return try {
            val sentIntents = ArrayList<PendingIntent>()
            for (index in parts.indices) {
                sentIntents.add(PendingIntent.getBroadcast(
                    context,
                    action.hashCode() + index,
                    Intent(action).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ))
            }
            if (parts.size == 1) sms.sendTextMessage(to, null, parts[0], sentIntents[0], null)
            else sms.sendMultipartTextMessage(to, null, parts, sentIntents, null)
            if (!latch.await(30, TimeUnit.SECONDS)) {
                errorResult("SMS_CONFIRMATION_TIMEOUT", "لم يصل تأكيد من نظام الهاتف خلال 30 ثانية؛ قد تكون الرسالة أُرسلت.").also {
                    it.optJSONObject("error")?.put("mayHaveSent", true)
                }
            } else if (!failed.get()) {
                ok(JSONObject().put("dispatched", true).put("sent", true).put("delivery", "dispatched").put("parts", parts.size).put("messageId", "sms-${System.currentTimeMillis()}"))
            } else {
                errorResult("SMS_SEND_FAILED", "رفض نظام الهاتف إرسال جزء من الرسالة")
            }
        } catch (error: Throwable) {
            errorResult("SMS_SEND_FAILED", error.message ?: "فشل إرسال SMS")
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // واتساب التطبيق (من الهاتف) — يفتح المحادثة بالنص جاهزًا؛ ليس WhatsApp Business API.
    private fun sendWhatsApp(params: JSONObject): JSONObject {
        val to = params.optString("to").trim()
        val text = params.optString("text").trim()
        if (to.isBlank() || text.isBlank()) return errorResult("INVALID_INPUT", "الرقم والنص مطلوبان")
        val digits = to.replace(Regex("[^0-9]"), "")
        if (digits.length < 6) return errorResult("INVALID_INPUT", "رقم الهاتف غير صالح لإرسال واتساب")
        val requested = params.optString("package").trim()
        val target = listOf(requested, "com.whatsapp.w4b", "com.whatsapp")
            .filter { it.isNotBlank() }
            .firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
            ?: return errorResult("APP_NOT_FOUND", "واتساب غير مثبت على الهاتف")
        val uri = Uri.parse("https://wa.me/$digits?text=" + Uri.encode(text))
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ok(JSONObject()
                .put("dispatched", true)
                .put("opened", true)
                .put("package", target)
                .put("mode", "intent")
                .put("requiresManualSend", true))
        }.getOrElse {
            errorResult("BACKGROUND_START_BLOCKED", "نظام Android منع فتح واتساب من الخلفية. افتح التطبيق مرة واحدة ثم أعد المحاولة. (${it.message})")
        }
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

    private fun markExecuted(id: String, payload: JSONObject) {
        journal.record(id, payload)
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
