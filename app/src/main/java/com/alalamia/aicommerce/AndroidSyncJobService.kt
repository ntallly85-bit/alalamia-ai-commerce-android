package com.alalamia.aicommerce

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * Android transport polling only.
 *
 * The central backend owns commands, approvals, tasks and schedules. This
 * service only asks the Android OS to retry transport work and delegates the
 * signed command envelope to CommandRunner.
 */
class AndroidSyncJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            var retry = false
            try {
                val provisioner = ZeroTouchProvisioner(this)
                val connection = provisioner.connect()
                if (connection !is ZeroTouchProvisioner.Result.Connected) {
                    retry = connection is ZeroTouchProvisioner.Result.Offline
                    return@Thread
                }
                val endpoint = connection.endpoint
                var token = connection.token
                val enabled = prefs.getStringSet(KEY_ENABLED, DEFAULT_ENABLED) ?: DEFAULT_ENABLED
                val client = DeviceApiClient(ConnectionManager(endpoint.baseUrl))
                fun reconnect(): String {
                    val again = provisioner.connect()
                    check(again is ZeroTouchProvisioner.Result.Connected) { "تعذر تجديد الاتصال بالخادم" }
                    token = again.token
                    return again.token
                }
                client.heartbeat(endpoint, token!!, appVersion(), android.os.Build.VERSION.RELEASE ?: "unknown", whatsappAccessibilityEnabled())
                CommandRunner(this).runOnce(endpoint, token!!, client)
                val payload = AndroidDataCollector.collect(this, enabled)
                fun uploadWithRetry(batch: org.json.JSONObject): org.json.JSONObject =
                    runCatching { client.uploadData(endpoint, token!!, batch) }.getOrElse {
                        token = reconnect()
                        client.heartbeat(endpoint, token!!, appVersion(), android.os.Build.VERSION.RELEASE ?: "unknown", whatsappAccessibilityEnabled())
                        client.uploadData(endpoint, token!!, batch)
                    }
                // The backend rejects any kind array over 500 items and bodies over 1 MB,
                // so a full phone dump must be split; ingest upserts by source id.
                for (batch in chunkPayload(payload)) {
                    val result = uploadWithRetry(batch)
                    val accepted = result.optJSONObject("data")?.optBoolean("accepted") ?: result.optBoolean("accepted")
                    check(accepted) { "Backend لم يؤكد المزامنة" }
                }
                NotificationStore(this).clear()
                prefs.edit().putInt(KEY_RETRY, 0).apply()
            } catch (_: Throwable) {
                retry = true
            } finally {
                jobFinished(params, retry)
                if (retry) {
                    val attempt = prefs.getInt(KEY_RETRY, 0).coerceAtMost(5)
                    prefs.edit().putInt(KEY_RETRY, attempt + 1).apply()
                    requestSync(this, backoffMs(attempt))
                } else {
                    requestSync(this, COMMAND_POLL_MS)
                }
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    private fun appVersion() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0" }.getOrDefault("0.1.0")

    private fun whatsappAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_accessibility_services") ?: return false
        val component = "$packageName/$packageName.WhatsAppAccessibilityService"
        return enabled.split(':').any {
            it.equals(component, ignoreCase = true) ||
                it.equals("$packageName/.WhatsAppAccessibilityService", ignoreCase = true)
        }
    }

    /** Splits each payload array into batches of at most UPLOAD_CHUNK items, packing equal indexes together. */
    private fun chunkPayload(payload: org.json.JSONObject): List<org.json.JSONObject> {
        val perKind = LinkedHashMap<String, List<org.json.JSONArray>>()
        var maxChunks = 0
        val keys = payload.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val array = payload.optJSONArray(key) ?: continue
            val chunks = mutableListOf<org.json.JSONArray>()
            var index = 0
            while (index < array.length()) {
                val end = minOf(index + UPLOAD_CHUNK, array.length())
                val slice = org.json.JSONArray()
                for (i in index until end) slice.put(array.get(i))
                chunks.add(slice)
                index = end
            }
            perKind[key] = chunks
            maxChunks = maxOf(maxChunks, chunks.size)
        }
        val batches = mutableListOf<org.json.JSONObject>()
        for (i in 0 until maxChunks) {
            val batch = org.json.JSONObject()
            for ((key, chunks) in perKind) {
                if (i < chunks.size && chunks[i].length() > 0) batch.put(key, chunks[i])
            }
            if (batch.length() > 0) batches.add(batch)
        }
        return batches
    }

    companion object {
        const val PREFS = "device_config"
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_ENABLED = "enabled_data"
        const val KEY_RETRY = "sync_retry_attempt"
        val DEFAULT_ENABLED = setOf("contacts", "messages", "calls", "notifications")
        const val UPLOAD_CHUNK = 200
        const val COMMAND_POLL_MS = 30_000L

        fun backoffMs(attempt: Int): Long = (15_000L * (1L shl attempt.coerceIn(0, 5))).coerceAtMost(15 * 60_000L)

        fun requestSync(context: Context, delayMs: Long = 5_000L) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val info = JobInfo.Builder(4711, ComponentName(context, AndroidSyncJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs + 60_000L)
                .build()
            scheduler.schedule(info)
        }
    }
}
