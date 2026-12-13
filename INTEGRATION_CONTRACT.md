# عقد التكامل المشترك — Alalamia AI Commerce

هذه نسخة مرجعية متزامنة مع `INTEGRATION_CONTRACT.md` في مستودع Windows.

**الإصدار:** 0.1-draft  
**الحالة:** مرجع متزامن مع Windows؛ التسجيل الأولي وإدارة الأجهزة ومصادقة الجهاز وHeartbeat ومزامنة القراءة فقط وكتابة الرسائل idempotent منفذة في Backend، بينما تطبيق Android الفعلي والعناوين المعتمدة لم تُنفذ بعد.

## القواعد الأساسية

- Windows هو مركز النظام ومصدر البيانات الحالي.
- Android يتصل بـ Backend Windows فقط، ولا يتصل بقاعدة البيانات أو بجسر Laravel مباشرة.
- جسر المتجر `https://alalamia.shop/ai-agent-bridge.php` خاص بـ Windows، ولا يستخدمه Android مباشرة.
- لا يوضع أي Secret أو مفتاح إدارة داخل APK.
- `http://127.0.0.1:4711` عنوان محلي داخل Windows فقط، وليس عنوان Android.
- عنوان Windows المحلي القابل للاكتشاف وعنوان Backend الخارجي HTTPS ما زالا **TBD** ولم يتم اعتماد قيم لهما.

## الحالة الحالية

واجهات Windows الحالية تستخدم `Authorization: Bearer <session-token>` المرتبط بموظفي Windows. نُفذت المرحلة الأولى من Device Manager، كما نُفذت مصادقة جهاز مستقلة بجلسات قصيرة العمر؛ لا توجد بعد مزامنة Android.

المسارات المنفذة في المرحلة الأولى:

- `POST /api/v1/android/devices/register` — تسجيل عام بحالة `pending` دون اعتماد.
- `GET /api/android/devices` و`GET /api/android/devices/{id}` — للإدارة.
- `POST /api/android/devices/{id}/approve` — إصدار اعتماد مستقل مرة واحدة.
- `POST /api/android/devices/{id}/disable` و`enable` و`revoke` — للإدارة.

مسارات المرحلة الثانية المنفذة: `authenticate`, `renew`, و`logout`. ومسارا المرحلتين الثالثة والسادسة المنفذان: `heartbeat`, `sync`, و`sync/ack`.

يرسل Android heartbeat بجلسة الجهاز إلى `POST /api/v1/android/devices/heartbeat`، ويمكنه إرسال `appVersion` و`osVersion`. يحدّث Backend `last_seen_at` ويحد التكرار دون إنشاء جلسات أو سجلات زائدة.

إعدادات الاتصال المحلية والخارجية ما زالت `null` عمدًا. يجب اعتماد عنوان Windows القابل للوصول من الهاتف، ثم فحص `/health`، واستخدام HTTPS خارجي فقط قبل تنفيذ Connection Manager أو بناء APK.

المزامنة تبدأ بـ snapshot مقسم باستخدام cursor، ثم تعيد سجل تغييرات تدريجيًا. يجب على تطبيق Android حفظ cursor محليًا وعدم اعتباره مستلمًا نهائيًا قبل نجاح `sync/ack`.

الكتابة المسموحة حاليًا هي الرسائل فقط عبر `POST /api/v1/android/conversations/{id}/messages`. يجب إرسال `clientMessageId`، ويعيد Backend النتيجة السابقة عند التكرار. لا تستخدم Android مسارات الموظفين القديمة للكتابة.

قناة WebSocket المحلية المتاحة هي `/ws/android?token=<device-session-token>`. يجب على العميل استخدام جلسة الجهاز فقط، وعدم اعتبار القناة الخارجية جاهزة قبل اعتماد WSS واختبار شهادة TLS. يغلق Backend القناة عند تعطيل الجهاز أو إبطاله.

لن يبدأ تنفيذ Connection Manager أو بناء APK قابل للاستخدام قبل اعتماد العناوين وسياسة تسجيل الجهاز وتنفيذ مصادقة الجهاز في Windows.

## بوابات التكامل

يجب اختبار التسجيل الأول، الاعتماد والتجديد والإبطال، المحادثات والرسائل، المزامنة، إعادة الاتصال، WebSocket/WSS، التحويل المحلي/الخارجي، وتعطيل الجهاز. لا يُعتبر التكامل مكتملًا عند نجاح Android منفردًا.
