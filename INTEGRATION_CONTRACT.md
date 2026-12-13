# عقد التكامل المشترك — Alalamia AI Commerce

هذه نسخة مرجعية متزامنة مع `INTEGRATION_CONTRACT.md` في مستودع Windows.

**الإصدار:** 0.2  
**الحالة:** الاتصال الثابت عبر BuildConfig، والتسجيل ومصادقة الجهاز ورفع دفعات بيانات الهاتف والمزامنة المجدولة منفذة؛ اختبار جهاز Android فعلي ما زال مطلوبًا.

## القواعد الأساسية

- Windows هو مركز النظام ومصدر البيانات الحالي.
- Android يتصل بـ Backend Windows فقط، ولا يتصل بقاعدة البيانات أو بجسر Laravel مباشرة.
- جسر المتجر `https://alalamia.shop/ai-agent-bridge.php` خاص بـ Windows، ولا يستخدمه Android مباشرة.
- لا يوضع أي Secret أو مفتاح إدارة داخل APK.
- `http://127.0.0.1:4711` هو عنوان بيئة Termux الحالية ويُحقن مركزيًا في APK عبر `backendBaseUrl`.
- بيئة Windows أو HTTPS تغيّر العنوان مركزيًا عبر إعداد Gradle، دون حقل عنوان في واجهة التطبيق.

## الحالة الحالية

واجهات Windows الحالية تستخدم `Authorization: Bearer <session-token>` المرتبط بموظفي Windows. نُفذت المرحلة الأولى من Device Manager، كما نُفذت مصادقة جهاز مستقلة بجلسات قصيرة العمر؛ لا توجد بعد مزامنة Android.

المسارات المنفذة في المرحلة الأولى:

- `POST /api/v1/android/devices/register` — تسجيل عام بحالة `pending` دون اعتماد.
- `GET /api/android/devices` و`GET /api/android/devices/{id}` — للإدارة.
- `POST /api/android/devices/{id}/approve` — إصدار اعتماد مستقل مرة واحدة.
- `POST /api/android/devices/{id}/disable` و`enable` و`revoke` — للإدارة.

مسارات المرحلة الثانية المنفذة: `authenticate`, `renew`, و`logout`. ومسارا المرحلتين الثالثة والسادسة المنفذان: `heartbeat`, `sync`, و`sync/ack`.

يرسل Android heartbeat بجلسة الجهاز إلى `POST /api/v1/android/devices/heartbeat`، ويمكنه إرسال `appVersion` و`osVersion`. يحدّث Backend `last_seen_at` ويحد التكرار دون إنشاء جلسات أو سجلات زائدة.

يقرأ Connection Manager عنوانًا واحدًا من BuildConfig، يفحص `/health`، يسمح بـ HTTP المحلي فقط، ويرفض HTTP الخارجي، ولا يستخدم UDP أو البحث عن الأجهزة.

المزامنة تبدأ بـ snapshot مقسم باستخدام cursor، ثم تعيد سجل تغييرات تدريجيًا. يجب على تطبيق Android حفظ cursor محليًا وعدم اعتباره مستلمًا نهائيًا قبل نجاح `sync/ack`.

الكتابة المسموحة حاليًا هي الرسائل فقط عبر `POST /api/v1/android/conversations/{id}/messages`. يجب إرسال `clientMessageId`، ويعيد Backend النتيجة السابقة عند التكرار. لا تستخدم Android مسارات الموظفين القديمة للكتابة.

قناة WebSocket المحلية المتاحة هي `/ws/android?token=<device-session-token>`. يجب على العميل استخدام جلسة الجهاز فقط، وعدم اعتبار القناة الخارجية جاهزة قبل اعتماد WSS واختبار شهادة TLS. يغلق Backend القناة عند تعطيل الجهاز أو إبطاله.

أُنشئ هيكل Android Studio أولي داخل `app/`، ويستخدم `CredentialStore` Android Keystore. لا يُعد APK قابلًا للتوزيع قبل توفر Android SDK/Gradle، اعتماد العناوين، توقيع الإصدار، واختبار جهاز فعلي.

## بوابات التكامل

يجب اختبار التسجيل الأول، الاعتماد والتجديد والإبطال، المحادثات والرسائل، المزامنة، إعادة الاتصال، WebSocket/WSS، التحويل المحلي/الخارجي، وتعطيل الجهاز. لا يُعتبر التكامل مكتملًا عند نجاح Android منفردًا.

## المرحلتان 10 و11

- FCM اختياري: `DeviceApiClient` يوفر تسجيل وحذف Token فقط عبر جلسة الجهاز.
- لا يجلب العميل Token بنفسه، ولا يحتوي Firebase SDK أو مفاتيح Firebase، ولا ينفذ إرسال إشعارات.
- Windows يخزن hash فقط ويحذف Token عند إبطال الجهاز.
- الاختبارات الأمنية المركزة موجودة في مستودع Windows في `tests/stage-11-acceptance.test.js`.

- نسخة الهاتف الحالية تتصل مباشرة بعنوان BuildConfig، تفحص `/health` ثم تسجل الجهاز عند أول فتح. لا تستخدم UDP أو البحث عن IP ولا تعرض حقول عنوان أو اعتماد.
- لا تظهر نافذة صلاحية عند التثبيت لأن `INTERNET` صلاحية عادية؛ طلب التسجيل يحدث عند تشغيل التطبيق، ويظهر الجهاز في Windows بحالة `pending` حتى اعتماده.
