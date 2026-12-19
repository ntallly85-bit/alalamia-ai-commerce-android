package com.alalamia.aicommerce

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var connection: TextView
    private lateinit var permissions: TextView
    private lateinit var notificationButton: Button
    private lateinit var smsButton: Button
    private lateinit var commandsStatus: TextView
    private lateinit var whatsappAccessibilityStatus: TextView
    private lateinit var sync: TextView
    private lateinit var pairingPanel: LinearLayout
    private lateinit var adminPanel: LinearLayout
    private lateinit var settingsButton: Button
    private lateinit var pairingCode: android.widget.EditText
    private lateinit var endpointInput: android.widget.EditText
    private val prefs by lazy { getSharedPreferences(AndroidSyncJobService.PREFS, MODE_PRIVATE) }
    private val retryHandler = Handler(Looper.getMainLooper())
    private val retryTask = Runnable { bootstrap() }
    private var connecting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildView())
        bootstrap()
    }

    override fun onResume() {
        super.onResume()
        if (::permissions.isInitialized) refreshPermissions()
        if (::status.isInitialized) bootstrap()
    }

    override fun onPause() {
        super.onPause()
        retryHandler.removeCallbacks(retryTask)
    }

    override fun onDestroy() {
        super.onDestroy()
        retryHandler.removeCallbacks(retryTask)
    }

    private fun buildView(): ScrollView {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 28) }
        fun text(value: String, size: Float = 16f) = TextView(this).apply { text = value; textSize = size; setPadding(0, 10, 0, 10) }
        val heading = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        heading.addView(text("العالمية AI Commerce", 22f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        settingsButton = Button(this).apply {
            text = "⚙"
            contentDescription = "إعدادات الإدارة"
            minWidth = 48
            setOnClickListener { openAdminSettings() }
        }
        heading.addView(settingsButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(heading)
        connection = text("الحالة: جاري الاتصال بلوحة المنصة…", 20f).apply { gravity = android.view.Gravity.CENTER }
        sync = text("المزامنة: لم تبدأ بعد")
        status = text("الحالة: جاري البحث عن الخادم والاتصال التلقائي…", 14f)
        root.addView(connection)

        adminPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        adminPanel.addView(text("إعدادات وإدارة تطبيق العمليات", 19f))
        adminPanel.addView(status)
        adminPanel.addView(sync)
        adminPanel.addView(Button(this).apply { text = "تغيير كلمة مرور الإعدادات"; setOnClickListener { showChangePasswordDialog() } }, match())
        pairingPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pairingPanel.addView(text("بعد اعتماد المدير من لوحة التحكم، أدخل كود الاقتران هنا لإتمام الربط:", 14f))
        pairingCode = android.widget.EditText(this).apply { hint = "كود الاقتران (مثال: ABCD-2345)"; setSingleLine() }
        pairingPanel.addView(pairingCode, match())
        pairingPanel.addView(Button(this).apply { text = "ربط الجهاز بالكود"; setOnClickListener { submitPairing() } }, match())
        pairingPanel.visibility = android.view.View.GONE
        adminPanel.addView(pairingPanel)
        endpointInput = android.widget.EditText(this).apply {
            hint = "عنوان الخادم يدويًا (مثال: http://192.168.1.50:4711)"
            setSingleLine()
            setText(prefs.getString(ZeroTouchProvisioner.KEY_MANUAL_ENDPOINT, "") ?: "")
        }
        adminPanel.addView(endpointInput, match())
        adminPanel.addView(Button(this).apply {
            text = "حفظ عنوان الخادم وإعادة الاتصال"
            setOnClickListener {
                val value = endpointInput.text.toString().trim().trimEnd('/')
                if (value.isBlank()) prefs.edit().remove(ZeroTouchProvisioner.KEY_MANUAL_ENDPOINT).apply()
                else prefs.edit().putString(ZeroTouchProvisioner.KEY_MANUAL_ENDPOINT, value).apply()
                bootstrap()
            }
        }, match())
        permissions = text("")
        adminPanel.addView(permissions)
        adminPanel.addView(Button(this).apply { text = "منح أذونات قراءة البيانات"; setOnClickListener { requestDataPermissions() } }, match())
        smsButton = Button(this).apply { text = "منح صلاحية إرسال SMS"; setOnClickListener { requestPermissions(arrayOf(Manifest.permission.SEND_SMS), 101) } }
        adminPanel.addView(smsButton, match())
        notificationButton = Button(this).apply { text = "فتح إعداد إشعارات التطبيقات"; setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        adminPanel.addView(notificationButton, match())
        whatsappAccessibilityStatus = text("WhatsApp Business: الخدمة غير مفعلة", 14f)
        adminPanel.addView(whatsappAccessibilityStatus)
        adminPanel.addView(Button(this).apply {
            text = "فتح إعداد Accessibility لـ WhatsApp Business"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, match())
        adminPanel.addView(Button(this).apply { text = "إعادة الاتصال"; setOnClickListener { bootstrap() } }, match())
        adminPanel.addView(Button(this).apply { text = "مزامنة الآن"; setOnClickListener { AndroidSyncJobService.requestSync(this@MainActivity, 0L); sync.text = "المزامنة: طُلب تشغيلها عبر النظام المركزي" } }, match())
        commandsStatus = text("الأوامر: بانتظار الربط")
        adminPanel.addView(commandsStatus)
        adminPanel.addView(Button(this).apply { text = "فحص أوامر الهاتف الآن"; setOnClickListener { AndroidSyncJobService.requestSync(this@MainActivity, 0L); commandsStatus.text = "الأوامر: طُلب فحصها عبر بروتوكول الخادم" } }, match())
        adminPanel.addView(Button(this).apply { text = "إغلاق الإعدادات"; setOnClickListener { closeAdminSettings() } }, match())
        root.addView(adminPanel)
        refreshPermissions()
        return ScrollView(this).apply { addView(root) }
    }

    private fun openAdminSettings() {
        if (adminPanel.visibility == android.view.View.VISIBLE) {
            closeAdminSettings()
            return
        }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val username = android.widget.EditText(this).apply { hint = "اسم المستخدم"; setSingleLine(); setText(LocalSettingsPassword.USERNAME) }
        val password = android.widget.EditText(this).apply {
            hint = "كلمة المرور"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        form.addView(username, match())
        form.addView(password, match())
        AlertDialog.Builder(this)
            .setTitle("دخول إعدادات الإدارة")
            .setMessage("بيانات التهيئة الافتراضية: admin / admin. سيُطلب منك تغيير كلمة المرور فورًا في أول دخول.")
            .setView(form)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("دخول", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val localPassword = LocalSettingsPassword(prefs)
                        val accepted = localPassword.verify(username.text.toString(), password.text.toString().toCharArray())
                        password.text.clear()
                        if (accepted) {
                            dialog.dismiss()
                            if (localPassword.needsPasswordChange()) showChangePasswordDialog(force = true)
                            else {
                                adminPanel.visibility = android.view.View.VISIBLE
                                settingsButton.text = "×"
                            }
                        } else password.error = "اسم المستخدم أو كلمة المرور غير صحيحة"
                    }
                }
                dialog.show()
            }
    }

    private fun closeAdminSettings() {
        adminPanel.visibility = android.view.View.GONE
        settingsButton.text = "⚙"
    }

    private fun showChangePasswordDialog(force: Boolean = false) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        fun passwordField(hintText: String) = android.widget.EditText(this).apply {
            hint = hintText
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val current = passwordField("كلمة المرور الحالية")
        val next = passwordField("كلمة المرور الجديدة (8 أحرف على الأقل)")
        val confirm = passwordField("تأكيد كلمة المرور الجديدة")
        form.addView(current, match())
        form.addView(next, match())
        form.addView(confirm, match())
        val builder = AlertDialog.Builder(this)
            .setTitle(if (force) "تغيير كلمة المرور الأولية" else "تغيير كلمة المرور")
            .setMessage(if (force) "لأمان التطبيق، غيّر كلمة المرور الافتراضية قبل استخدام أدوات الإدارة." else null)
            .setView(form)
            .setPositiveButton("حفظ", null)
        if (!force) builder.setNegativeButton("إلغاء", null)
        val dialog = builder.create().apply { setCancelable(!force); setCanceledOnTouchOutside(!force) }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val oldPassword = current.text.toString().toCharArray()
                val newPassword = next.text.toString().toCharArray()
                val confirmation = confirm.text.toString()
                val result = when {
                    newPassword.concatToString() != confirmation -> "كلمتا المرور الجديدتان غير متطابقتين"
                    newPassword.size < LocalSettingsPassword.MIN_PASSWORD_LENGTH -> "استخدم 8 أحرف على الأقل"
                    !LocalSettingsPassword(prefs).change(oldPassword, newPassword) -> "كلمة المرور الحالية غير صحيحة"
                    else -> null
                }
                oldPassword.fill('\u0000')
                newPassword.fill('\u0000')
                current.text.clear(); next.text.clear(); confirm.text.clear()
                if (result == null) {
                    dialog.dismiss()
                    android.widget.Toast.makeText(this, "تم تغيير كلمة المرور وحفظها محليًا", android.widget.Toast.LENGTH_LONG).show()
                    if (force) {
                        adminPanel.visibility = android.view.View.VISIBLE
                        settingsButton.text = "×"
                    }
                }
                else confirm.error = result
            }
        }
        dialog.show()
    }

    private fun match() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }

    private fun bootstrap() {
        if (connecting) return
        connecting = true
        status.text = "الحالة: البحث عن خادم Alalamia والاتصال تلقائيًا…"
        connection.text = "الاتصال: جاري الاكتشاف على الشبكة المحلية…"
        Thread {
            val result = runCatching { ZeroTouchProvisioner(this).connect() }
                .getOrElse { ZeroTouchProvisioner.Result.Offline(it.message ?: "فشل الاتصال") }
            runOnUiThread {
                connecting = false
                if (!isFinishing) render(result)
            }
        }.start()
    }

    private fun render(result: ZeroTouchProvisioner.Result) {
        when (result) {
            is ZeroTouchProvisioner.Result.Connected -> {
                retryHandler.removeCallbacks(retryTask)
                connection.text = "الحالة: متصل بلوحة المنصة"
                status.text = "الجهاز متصل ومصادق تلقائيًا عبر ${result.endpoint.baseUrl}"
                sync.text = "المزامنة: بدأت تلقائيًا"
                pairingPanel.visibility = android.view.View.GONE
                AndroidSyncJobService.requestSync(this, 0L)
            }
            is ZeroTouchProvisioner.Result.PendingApproval -> {
                connection.text = "الحالة: متصل؛ بانتظار اعتماد الجهاز"
                status.text = "العنوان: ${result.endpoint.baseUrl}\nسبب الانتظار: ${result.reason}"
                sync.text = "المزامنة: متوقفة حتى اعتماد المدير"
                pairingPanel.visibility = android.view.View.VISIBLE
                retryHandler.postDelayed(retryTask, PENDING_RETRY_MS)
            }
            is ZeroTouchProvisioner.Result.Offline -> {
                connection.text = "الحالة: غير متصل بلوحة المنصة"
                status.text = "الحالة: ${result.message}"
                sync.text = "المزامنة: ستُعاد المحاولة تلقائيًا"
                retryHandler.postDelayed(retryTask, OFFLINE_RETRY_MS)
            }
        }
    }

    private fun submitPairing() {
        val code = pairingCode.text.toString().trim()
        if (code.isBlank()) {
            status.text = "الحالة: أدخل كود الاقتران أولًا"
            return
        }
        status.text = "الحالة: جاري ربط الجهاز بالكود…"
        Thread {
            runCatching { pairOnAvailableBackend(code) }.onFailure { error ->
                runOnUiThread { status.text = "الحالة: ${error.message ?: "فشل الربط بالكود"}" }
            }
        }.start()
    }

    private fun pairOnAvailableBackend(code: String) {
        var lastHealthError: Throwable? = null
        for (baseUrl in ZeroTouchProvisioner(this).endpointCandidates()) {
            val manager = runCatching { ConnectionManager(baseUrl) }.getOrNull() ?: continue
            val endpoint = runCatching { manager.endpoint() }.getOrNull() ?: continue
            if (!manager.checkHealth(endpoint)) {
                lastHealthError = IllegalStateException("لا يستجيب الخادم على ${endpoint.baseUrl}")
                continue
            }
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
            AndroidSyncJobService.requestSync(this, 0L)
            runOnUiThread {
                pairingPanel.visibility = android.view.View.GONE
                pairingCode.setText("")
                status.text = "الحالة: تم ربط الجهاز ومصادقته بنجاح"
                sync.text = "المزامنة: بدأت بعد نجاح الربط"
            }
            return
        }
        throw lastHealthError ?: IllegalStateException("لم يُحدد عنوان Backend. اربط الهاتف بالشبكة المحلية أو وفّر عنوان HTTPS آمنًا.")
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
        val accessibilityComponent = "$packageName/$packageName.WhatsAppAccessibilityService"
        val accessibilityEnabled = Settings.Secure.getString(contentResolver, "enabled_accessibility_services")
            ?.split(':')
            ?.any {
                it.equals(accessibilityComponent, ignoreCase = true) ||
                    it.equals("$packageName/.WhatsAppAccessibilityService", ignoreCase = true)
            } == true
        val canSendSms = allowed(Manifest.permission.SEND_SMS)
        permissions.text = "الأذونات:\nجهات الاتصال: ${if (allowed(Manifest.permission.READ_CONTACTS)) "مسموح" else "غير مسموح"}\nقراءة SMS: ${if (allowed(Manifest.permission.READ_SMS)) "مسموح" else "غير مسموح"}\nإرسال SMS: ${if (canSendSms) "مسموح" else "غير مسموح"}\nسجل المكالمات: ${if (allowed(Manifest.permission.READ_CALL_LOG)) "مسموح" else "غير مسموح"}\nإشعارات التطبيقات: ${if (notificationAllowed) "مفعلة" else "غير مفعلة"}"
        whatsappAccessibilityStatus.text = if (accessibilityEnabled) {
            "WhatsApp Business: Accessibility مفعلة للمراقبة المحدودة فقط؛ لا قراءة للرسائل ولا إرسال"
        } else {
            "WhatsApp Business: Accessibility غير مفعلة؛ لا يتم تفعيلها تلقائيًا"
        }
        notificationButton.visibility = if (notificationAllowed) android.view.View.GONE else android.view.View.VISIBLE
        smsButton.visibility = if (canSendSms) android.view.View.GONE else android.view.View.VISIBLE
        val deviceId = getSharedPreferences(AndroidSyncJobService.PREFS, MODE_PRIVATE).getInt(CommandRunner.KEY_DEVICE_ID, 0)
        val keyReady = CredentialStore(this).readSlot("command_secret") != null
        commandsStatus.text = if (deviceId > 0 && keyReady) "الأوامر: جاهزة للجهاز #$deviceId" else "الأوامر: بانتظار اعتماد الجهاز وإصدار المفتاح"

    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissions()
    }

    private fun deviceUuid(): String {
        return DeviceIdentity(this).installId()
    }

    private fun versionName() = runCatching { packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0" }.getOrDefault("0.1.0")

    private companion object {
        const val OFFLINE_RETRY_MS = 20_000L
        const val PENDING_RETRY_MS = 15_000L
    }
}
