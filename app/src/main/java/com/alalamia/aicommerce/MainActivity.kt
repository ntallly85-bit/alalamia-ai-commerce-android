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
    private val prefs by lazy { getSharedPreferences(AndroidSyncJobService.PREFS, MODE_PRIVATE) }
    private var endpoint: ConnectionManager.Endpoint? = null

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
        connection = text("الاتصال: جاري الاتصال…")
        permissions = text("")
        sync = text("المزامنة: لم تبدأ بعد")
        root.addView(connection)
        root.addView(permissions)
        root.addView(sync)
        root.addView(Button(this).apply { text = "منح الأذونات المطلوبة"; setOnClickListener { requestDataPermissions() } }, match())
        notificationButton = Button(this).apply { text = "فتح إعداد إشعارات التطبيقات"; setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        root.addView(notificationButton, match())
        root.addView(Button(this).apply { text = "إعادة الاتصال"; setOnClickListener { bootstrap() } }, match())
        root.addView(Button(this).apply { text = "مزامنة الآن"; setOnClickListener { AndroidSyncJobService.schedule(this@MainActivity, 0L); sync.text = "المزامنة: تمت الجدولة عند توفر الشبكة" } }, match())
        status = text("الحالة: يكتشف خدمة Windows تلقائيًا…", 14f)
        root.addView(status)
        refreshPermissions()
        return ScrollView(this).apply { addView(root) }
    }

    private fun match() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }

    private fun bootstrap() {
        status.text = "الحالة: جارٍ اكتشاف خدمة العالمية…"
        connection.text = "الاتصال: جاري الاتصال…"
        Thread {
            runCatching {
                val manager = ConnectionManager(null, null)
                val found = manager.discover() ?: error("لم يتم العثور على لوحة Windows داخل الشبكة")
                endpoint = found
                prefs.edit().putString(AndroidSyncJobService.KEY_ENDPOINT, found.baseUrl).apply()
                val client = DeviceApiClient(manager)
                val registration = client.register(found, deviceUuid(), "${Build.MANUFACTURER} ${Build.MODEL}".trim(), versionName(), Build.VERSION.RELEASE ?: "unknown")
                val data = registration.optJSONObject("data") ?: registration
                val device = data.optJSONObject("device")
                val credential = data.optString("credential")
                if (credential.isNotBlank()) CredentialStore(this).saveSlot("device_credential", credential)
                val savedCredential = CredentialStore(this).readSlot("device_credential")
                if (!savedCredential.isNullOrBlank() && device?.optString("approvalStatus") == "approved") {
                    val auth = client.authenticate(found, deviceUuid(), savedCredential)
                    val token = (auth.optJSONObject("data") ?: auth).optString("sessionToken")
                    if (token.isNotBlank()) CredentialStore(this).saveSlot("session_token", token)
                    AndroidSyncJobService.schedule(this, 0L)
                }
                runOnUiThread {
                    connection.text = "الاتصال: متصل\nآخر اتصال ناجح: الآن"
                    status.text = if (device?.optString("approvalStatus") == "approved") "الحالة: الجهاز مسجل ومصرح تلقائيًا" else "الحالة: الجهاز مسجل وينتظر سياسة اعتماد المدير"
                    sync.text = "المزامنة: ستبدأ تلقائيًا بعد توفر الأذونات والاعتماد"
                }
            }.onFailure { error ->
                runOnUiThread {
                    connection.text = "الاتصال: غير متصل"
                    status.text = "الحالة: ${error.message ?: "تعذر اكتشاف الخدمة"}"
                }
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
