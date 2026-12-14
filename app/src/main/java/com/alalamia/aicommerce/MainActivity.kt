package com.alalamia.aicommerce

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var connection: TextView
    private lateinit var permissions: TextView
    private lateinit var notificationButton: Button
    private lateinit var sync: TextView
    private lateinit var pairingPanel: LinearLayout
    private lateinit var pairingCode: android.widget.EditText
    private val prefs by lazy { getSharedPreferences(AndroidSyncJobService.PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildView())
        bootstrap()
    }

    override fun onResume() { super.onResume(); if (::permissions.isInitialized) refreshPermissions() }

    private fun buildView(): ScrollView {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 40, 32, 32) }
        fun text(value: String, size: Float = 16f) = TextView(this).apply { text = value; textSize = size; setPadding(0, 12, 0, 12) }
        root.addView(text("العالمية AI Commerce", 24f))
        root.addView(text("مزامنة الهاتف الآمنة", 16f))
        connection = text("الاتصال: جاري فحص Backend…")
        permissions = text("")
        sync = text("المزامنة: لم تبدأ بعد")
        root.addView(connection)
        root.addView(permissions)
        root.addView(sync)
        pairingPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pairingPanel.addView(text("بعد اعتماد المدير من لوحة التحكم، أدخل كود الاقتران هنا لإتمام الربط:", 14f))
        pairingCode = android.widget.EditText(this).apply {
            hint = "كود الاقتران (مثال: ABCD-2345)"
            setSingleLine()
        }
        pairingPanel.addView(pairingCode, match())
        pairingPanel.addView(Button(this).apply { text = "ربط الجهاز بالكود"; setOnClickListener { submitPairing() } }, match())
        pairingPanel.visibility = android.view.View.GONE
        root.addView(pairingPanel)
        root.addView(Button(this).apply { text = "منح الأذونات المطلوبة"; setOnClickListener { requestDataPermissions() } }, match())
        notificationButton = Button(this).apply { text = "فتح إعداد إشعارات التطبيقات"; setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        root.addView(notificationButton, match())
        root.addView(Button(this).apply { text = "إعادة الاتصال"; setOnClickListener { bootstrap() } }, match())
        root.addView(Button(this).apply { text = "مزامنة الآن"; setOnClickListener { AndroidSyncJobService.schedule(this@MainActivity, 0L); sync.text = "المزامنة: تمت الجدولة بعد الاتصال" } }, match())
        status = text("الحالة: جاري الاتصال بعنوان Backend الثابت…", 14f)
        root.addView(status)
        refreshPermissions()
        return ScrollView(this).apply { addView(root) }
    }

    private fun match() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }

    private fun bootstrap() {
        status.text = "الحالة: فحص Backend وتسجيل الجهاز…"
        connection.text = "الاتصال: جاري فحص ${BackendConfig.baseUrl}"
        Thread {
            runCatching {
                val manager = ConnectionManager()
                val endpoint = manager.endpoint()
                check(manager.checkHealth(endpoint)) { "فشل فحص Health على ${BackendConfig.baseUrl}${BackendConfig.healthPath}" }
                runOnUiThread { connection.text = "الاتصال: Backend متصل\nالعنوان: ${endpoint.baseUrl}" }

                val client = DeviceApiClient(manager)
                val registration = client.register(endpoint, deviceUuid(), "${Build.MANUFACTURER} ${Build.MODEL}".trim(), versionName(), Build.VERSION.RELEASE ?: "unknown")
                val data = registration.optJSONObject("data") ?: registration
                val device = data.optJSONObject("device")
                val credential = data.optString("credential")
                if (credential.isNotBlank()) CredentialStore(this).saveSlot("device_credential", credential)
                val savedCredential = CredentialStore(this).readSlot("device_credential")
                val approval = device?.optString("approvalStatus").orEmpty()
                if (!savedCredential.isNullOrBlank() && approval == "approved") {
                    val auth = client.authenticate(endpoint, deviceUuid(), savedCredential)
                    val authData = auth.optJSONObject("data") ?: auth
                    val token = authData.optString("token").ifBlank { authData.optString("sessionToken") }
                    check(token.isNotBlank()) { "Backend لم يُصدر جلسة جهاز" }
                    CredentialStore(this).saveSlot("session_token", token)
                    prefs.edit().putString(AndroidSyncJobService.KEY_ENDPOINT, endpoint.baseUrl).apply()
                    AndroidSyncJobService.schedule(this, 0L)
                    runOnUiThread {
                        status.text = "الحالة: الجهاز مصادق ومتصل فعليًا"
                        sync.text = "المزامنة: بدأت بعد نجاح المصادقة"
                        pairingPanel.visibility = android.view.View.GONE
                    }
                } else {
                    runOnUiThread {
                        status.text = when (approval) {
                            "approved" -> "الحالة: الجهاز معتمد — أدخل كود الاقتران لإتمام الربط"
                            "pending" -> "الحالة: الجهاز مسجل وينتظر اعتماد المدير"
                            else -> "الحالة: الجهاز غير معتمد"
                        }
                        sync.text = "المزامنة: متوقفة حتى نجاح الربط"
                        pairingPanel.visibility = android.view.View.VISIBLE
                    }
                }
            }.onFailure { error ->
                runOnUiThread {
                    connection.text = "الاتصال: غير متصل"
                    status.text = "الحالة: ${error.message ?: "فشل الاتصال الحقيقي"}"
                    sync.text = "المزامنة: مؤجلة حتى عودة الاتصال"
                }
            }
        }.start()
    }

    private fun submitPairing() {
        val code = pairingCode.text.toString().trim()
        if (code.isBlank()) {
            status.text = "الحالة: أدخل كود الاقتران أولًا"
            return
        }
        status.text = "الحالة: جاري ربط الجهاز بالكود…"
        Thread {
            runCatching {
                val manager = ConnectionManager()
                val endpoint = manager.endpoint()
                check(manager.checkHealth(endpoint)) { "فشل فحص Health على ${BackendConfig.baseUrl}${BackendConfig.healthPath}" }
                val client = DeviceApiClient(manager)
                val response = client.pair(endpoint, deviceUuid(), code)
                val data = response.optJSONObject("data") ?: response
                val credential = data.optString("credential")
                check(credential.isNotBlank()) { "لم يُصدر Backend اعتمادًا" }
                CredentialStore(this).saveSlot("device_credential", credential)
                val auth = client.authenticate(endpoint, deviceUuid(), credential)
                val authData = auth.optJSONObject("data") ?: auth
                val token = authData.optString("token").ifBlank { authData.optString("sessionToken") }
                check(token.isNotBlank()) { "Backend لم يُصدر جلسة جهاز" }
                CredentialStore(this).saveSlot("session_token", token)
                prefs.edit().putString(AndroidSyncJobService.KEY_ENDPOINT, endpoint.baseUrl).apply()
                AndroidSyncJobService.schedule(this, 0L)
                runOnUiThread {
                    pairingPanel.visibility = android.view.View.GONE
                    pairingCode.setText("")
                    status.text = "الحالة: تم ربط الجهاز ومصادقته بنجاح"
                    sync.text = "المزامنة: بدأت بعد نجاح الربط"
                }
            }.onFailure { error ->
                runOnUiThread { status.text = "الحالة: ${error.message ?: "فشل الربط بالكود"}" }
            }
        }.start()
    }

    private fun requestDataPermissions() {
        val permissions = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_SMS, Manifest.permission.READ_CALL_LOG) +
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        requestPermissions(permissions.toTypedArray(), 100)
        refreshPermissions()
    }

    private fun refreshPermissions() {
        if (!::permissions.isInitialized) return
        fun allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        val notificationAllowed = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        permissions.text = "الأذونات:\nجهات الاتصال: ${if (allowed(Manifest.permission.READ_CONTACTS)) "مسموح" else "غير مسموح"}\nSMS: ${if (allowed(Manifest.permission.READ_SMS)) "مسموح" else "غير مسموح"}\nسجل المكالمات: ${if (allowed(Manifest.permission.READ_CALL_LOG)) "مسموح" else "غير مسموح"}\nإشعارات التطبيقات: ${if (notificationAllowed) "مفعلة" else "غير مفعلة"}"
        notificationButton.visibility = if (notificationAllowed) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun deviceUuid(): String {
        prefs.getString("device_uuid", null)?.takeIf { it.isNotBlank() }?.let { return it }
        return UUID.randomUUID().toString().also { prefs.edit().putString("device_uuid", it).apply() }
    }

    private fun versionName() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0" }.getOrDefault("0.1.0")
}
