package com.alalamia.aicommerce

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import java.util.UUID

class MainActivity : Activity() {
    private val localBackendUrl = "http://127.0.0.1:4711"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply {
            text = "Alalamia AI Commerce\n\nجاري الاتصال بـ Termux..."
            textSize = 18f
            setPadding(32, 48, 32, 32)
        }
        setContentView(status)

        Thread {
            val result = runCatching {
                val connectionManager = ConnectionManager(localBackendUrl, null)
                val endpoint = connectionManager.chooseEndpoint()
                    ?: error("تعذر الوصول إلى لوحة التحكم على $localBackendUrl")
                val client = DeviceApiClient(connectionManager)
                val deviceUuid = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?: UUID.randomUUID().toString()
                client.register(
                    endpoint = endpoint,
                    deviceUuid = deviceUuid,
                    deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    appVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0",
                    osVersion = Build.VERSION.RELEASE ?: "unknown"
                )
            }

            runOnUiThread {
                status.text = result.fold(
                    onSuccess = { response ->
                        val data = response.optJSONObject("data")
                        val approval = data?.optJSONObject("device")?.optString("approvalStatus") ?: "pending"
                        "Alalamia AI Commerce\n\nتم الاتصال بلوحة التحكم.\nحالة الجهاز: $approval\n\nافتح لوحة التحكم لاعتماد الجهاز."
                    },
                    onFailure = { error ->
                        "Alalamia AI Commerce\n\nتعذر الاتصال بلوحة التحكم.\n\n${error.message ?: "تحقق من تشغيل Termux على المنفذ 4711."}"
                    }
                )
            }
        }.start()
    }
}
