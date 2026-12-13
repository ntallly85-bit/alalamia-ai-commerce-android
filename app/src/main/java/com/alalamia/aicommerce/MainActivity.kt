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
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var endpointInput: EditText
    private lateinit var credentialInput: EditText
    private val prefs by lazy { getSharedPreferences(AndroidSyncJobService.PREFS, MODE_PRIVATE) }
    private val selected = linkedMapOf<String, CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildView())
    }

    private fun buildView(): ScrollView {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 40, 32, 32) }
        fun text(value: String, size: Float = 16f) = TextView(this).apply { this.text = value; textSize = size; setPadding(0, 12, 0, 12) }
        root.addView(text("Alalamia AI Commerce", 22f))
        root.addView(text("إدارة بيانات الهاتف بموافقة مالكه فقط", 15f))
        endpointInput = EditText(this).apply {
            hint = "عنوان Backend القابل للوصول من الهاتف (https://... أو http://IP:4711)"
            setSingleLine(true)
            setText(prefs.getString(AndroidSyncJobService.KEY_ENDPOINT, ""))
        }
        root.addView(endpointInput, match())
        credentialInput = EditText(this).apply { hint = "اعتماد الجهاز من لوحة Windows"; setSingleLine(true) }
        root.addView(credentialInput, match())

        root.addView(text("أنواع البيانات المسموح بمزامنتها", 17f))
        mapOf("contacts" to "جهات الاتصال", "messages" to "الرسائل SMS", "calls" to "سجل المكالمات", "notifications" to "إشعارات التطبيقات المصرح بها").forEach { (key, label) ->
            val check = CheckBox(this).apply { text = label; isChecked = prefs.getStringSet(AndroidSyncJobService.KEY_ENABLED, AndroidSyncJobService.DEFAULT_ENABLED)?.contains(key) == true }
            selected[key] = check
            root.addView(check)
        }

        root.addView(Button(this).apply { text = "طلب أذونات Android الرسمية"; setOnClickListener { requestDataPermissions() } }, match())
        root.addView(Button(this).apply { text = "فتح إعداد Notification Access"; setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }, match())
        root.addView(Button(this).apply { text = "تسجيل الهاتف في لوحة التحكم"; setOnClickListener { registerDevice() } }, match())
        root.addView(Button(this).apply { text = "إدخال اعتماد الاقتران"; setOnClickListener { authenticateDevice() } }, match())
        root.addView(Button(this).apply { text = "مزامنة الآن"; setOnClickListener { saveSettings(); AndroidSyncJobService.schedule(this@MainActivity, 0L); status.text = "تم جدولة المزامنة عند توفر الشبكة." } }, match())
        status = text("الحالة: جاهز. أدخل عنوان Backend ثم اطلب الأذونات.", 14f)
        root.addView(status)
        return ScrollView(this).apply { addView(root) }
    }

    private fun match() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }

    private fun requestDataPermissions() {
        val permissions = mutableListOf<String>()
        if (selected["contacts"]?.isChecked == true) permissions += Manifest.permission.READ_CONTACTS
        if (selected["messages"]?.isChecked == true) permissions += Manifest.permission.READ_SMS
        if (selected["calls"]?.isChecked == true) permissions += Manifest.permission.READ_CALL_LOG
        if (Build.VERSION.SDK_INT >= 33) permissions += Manifest.permission.POST_NOTIFICATIONS
        if (permissions.isEmpty()) { status.text = "اختر نوع بيانات واحدًا على الأقل."; return }
        requestPermissions(permissions.distinct().toTypedArray(), 100)
        status.text = "اختر السماح من نافذة Android لكل نوع بيانات."
    }

    private fun saveSettings() {
        prefs.edit()
            .putString(AndroidSyncJobService.KEY_ENDPOINT, endpointInput.text.toString().trim())
            .putStringSet(AndroidSyncJobService.KEY_ENABLED, selected.filterValues { it.isChecked }.keys)
            .apply()
    }

    private fun deviceUuid(): String {
        val existing = prefs.getString("device_uuid", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("device_uuid", created).apply()
        return created
    }

    private fun endpoint(): ConnectionManager.Endpoint? {
        saveSettings()
        val base = endpointInput.text.toString().trim()
        if (base.isBlank()) { status.text = "أدخل عنوان Backend الصحيح؛ لا يستخدم التطبيق localhost تلقائيًا."; return null }
        return ConnectionManager(base, null).chooseEndpoint()
    }

    private fun registerDevice() {
        val chosen = endpoint() ?: return
        status.text = "جارٍ تسجيل الهاتف…"
        Thread {
            val result = runCatching { DeviceApiClient(ConnectionManager(chosen.baseUrl, null)).register(chosen, deviceUuid(), "${Build.MANUFACTURER} ${Build.MODEL}".trim(), versionName(), Build.VERSION.RELEASE ?: "unknown") }
            runOnUiThread { status.text = result.fold({ response -> "تم التسجيل. حالة الجهاز: ${response.optJSONObject("data")?.optJSONObject("device")?.optString("approvalStatus") ?: "pending"}. اعتمده من لوحة Windows ثم أدخل الاعتماد هنا." }, { "تعذر التسجيل: ${it.message}" }) }
        }.start()
    }

    private fun authenticateDevice() {
        val chosen = endpoint() ?: return
        val credential = credentialInput.text.toString().trim()
        if (credential.isBlank()) { status.text = "أدخل اعتماد الجهاز الذي ظهر مرة واحدة في لوحة Windows."; return }
        status.text = "جارٍ إتمام الاقتران…"
        Thread {
            val result = runCatching { DeviceApiClient(ConnectionManager(chosen.baseUrl, null)).authenticate(chosen, deviceUuid(), credential) }
            runOnUiThread {
                result.onSuccess { response ->
                    val token = response.optJSONObject("data")?.optString("sessionToken") ?: response.optString("sessionToken")
                    if (token.isBlank()) { status.text = "لم يُرجع Backend جلسة صالحة."; return@onSuccess }
                    CredentialStore(this).saveSlot("session_token", token)
                    CredentialStore(this).saveSlot("device_credential", credential)
                    saveSettings()
                    AndroidSyncJobService.schedule(this, 0L)
                    status.text = "تم الاقتران بأمان. ستتم المزامنة عند توفر الشبكة وبحسب الأذونات."
                }.onFailure { status.text = "تعذر الاقتران: ${it.message}" }
            }
        }.start()
    }

    private fun versionName() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0" }.getOrDefault("0.1.0")
}
