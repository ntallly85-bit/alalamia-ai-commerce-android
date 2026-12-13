package com.alalamia.aicommerce

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

class AndroidSyncJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            var retry = false
            try {
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                val baseUrl = prefs.getString(KEY_ENDPOINT, null)?.trim().orEmpty()
                val store = CredentialStore(this)
                var token = store.readSlot("session_token")
                val credential = store.readSlot("device_credential")
                if (baseUrl.isBlank() || (token.isNullOrBlank() && credential.isNullOrBlank())) return@Thread
                val enabled = prefs.getStringSet(KEY_ENABLED, DEFAULT_ENABLED) ?: DEFAULT_ENABLED
                val endpoint = ConnectionManager(baseUrl, null).chooseEndpoint() ?: error("Backend غير متاح")
                val payload = AndroidDataCollector.collect(this, enabled)
                val client = DeviceApiClient(ConnectionManager(baseUrl, null))
                fun authenticate(): String {
                    val issued = client.authenticate(endpoint, prefs.getString("device_uuid", "") ?: "", credential ?: error("اعتماد الجهاز مفقود"))
                    val fresh = issued.optJSONObject("data")?.optString("sessionToken") ?: issued.optString("sessionToken")
                    if (fresh.isBlank()) error("لم تُصدر جلسة جهاز")
                    store.saveSlot("session_token", fresh)
                    return fresh
                }
                if (token.isNullOrBlank()) token = authenticate()
                val result = runCatching { client.uploadData(endpoint, token!!, payload) }.getOrElse {
                    token = authenticate()
                    client.uploadData(endpoint, token!!, payload)
                }
                val accepted = result.optJSONObject("data")?.optBoolean("accepted") ?: result.optBoolean("accepted")
                if (accepted) NotificationStore(this).clear()
            } catch (_: Throwable) {
                retry = true
            } finally {
                jobFinished(params, retry)
                if (retry) schedule(this, 15_000L)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        const val PREFS = "device_config"
        const val KEY_ENDPOINT = "endpoint"
        const val KEY_ENABLED = "enabled_data"
        val DEFAULT_ENABLED = setOf("contacts", "messages", "calls", "notifications")

        fun schedule(context: Context, delayMs: Long = 5_000L) {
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
