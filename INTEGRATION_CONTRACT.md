# عقد التكامل المشترك — Alalamia AI Commerce

هذه نسخة مرجعية متزامنة مع `INTEGRATION_CONTRACT.md` في مستودع Windows.

**الإصدار:** 0.4
**الحالة:** الاتصال التلقائي (Zero-Touch) منفذ: اكتشاف UDP للخادم، تسجيل بمفتاح Keystore، اعتماد تلقائي على الشبكة الموثوقة، تجديد جلسة موقّع، وحظر الأجهزة؛ اختبار جهاز Android فعلي ما زال مطلوبًا.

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
- `POST /api/android/devices/{id}/approve` — اعتماد الجهاز وإصدار كود اقتران قصير لمرة واحدة بدل الاعتماد الدائم.
- `POST /api/android/devices/{id}/disable` و`enable` و`revoke` — للإدارة.

مسارات المرحلة الثانية المنفذة: `authenticate`, `renew`, و`logout`. ومسارا المرحلتين الثالثة والسادسة المنفذان: `heartbeat`, `sync`, و`sync/ack`.

مسار الاقتران المنفذ: `POST /api/v1/android/devices/pair` (عام، بلا جلسة موظف) يستبدل كود الاقتران باعتماد دائم. الكود صالح 10 دقائق، ويُستخدم مرة واحدة، ويُقبل بغض النظر عن حالة الأحرف والشرطات. تعرض شاشة Android حقل إدخال الكود بعد اعتماد المدير، ثم تصادق الجهاز وتبدأ المزامنة تلقائيًا.

يرسل Android heartbeat بجلسة الجهاز إلى `POST /api/v1/android/devices/heartbeat`، ويمكنه إرسال `appVersion` و`osVersion`. يحدّث Backend `last_seen_at` ويحد التكرار دون إنشاء جلسات أو سجلات زائدة.

يرفع Android بيانات الهاتف عبر `POST /api/v1/android/data/batch` مقسمة إلى دفعات 200 عنصر لكل نوع، لأن Backend يرفض أي نوع يتجاوز 500 عنصر أو طلبًا يتجاوز 1MB؛ الرفع idempotent حسب معرّف المصدر، واللوحة تعرضها في صفحة «إدارة بيانات الهواتف».

يجرّب التطبيق مرشحات مرتبة: آخر عنوان ناجح، ثم نتيجة اكتشاف UDP على المنفذ 4712، ثم بوابة HTTPS الخارجية، ثم `BuildConfig.BACKEND_BASE_URL`. يفحص كل مرشح عبر `/health`، ويطبق Connection Manager سياسة النقل: HTTP للعناوين الخاصة فقط، وHTTPS للخارجي. الاكتشاف نفسه في `ServerDiscovery.kt` وليس في Connection Manager.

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

- نسخة الهاتف الحالية تكتشف الخادم تلقائيًا على الشبكة المحلية ثم تسجل الجهاز بمفتاح Keystore عند أول فتح، وتعيد الاتصال تلقائيًا عند تغير الشبكة أو إعادة التشغيل. لا تعرض حقول عنوان أو كلمة مرور.
- لا تظهر نافذة صلاحية عند التثبيت لأن `INTERNET` صلاحية عادية؛ طلب التسجيل يحدث عند تشغيل التطبيق، ويظهر الجهاز في Windows بحالة `pending` حتى اعتماده.

## Zero-Touch Connection

- التفاصيل الكاملة في `ZERO_TOUCH.md`.
- مسارات: `POST /api/v1/android/provision`, `POST /api/v1/android/devices/challenge`, `POST /api/v1/android/devices/refresh`.
- مفتاح الجهاز: EC P-256 داخل Android Keystore (`DeviceIdentity.kt`)، والتوقيع `SHA256withECDSA` على `ALALAMIA-REFRESH-V1|<installId>|<nonce>`.
- الجهاز لا يحصل على صلاحيات إدارية؛ الإبطال من اللوحة يمنع التجديد وإعادة التسجيل.
