# عقد التكامل المشترك — Alalamia AI Commerce

هذه نسخة مرجعية متزامنة مع `INTEGRATION_CONTRACT.md` في مستودع Windows.

**الإصدار:** 0.1-draft  
**الحالة:** مرجع أولي للتنفيذ — لا يُعد تسجيل أجهزة Android أو Backend خارجي متاحًا بعد.

## القواعد الأساسية

- Windows هو مركز النظام ومصدر البيانات الحالي.
- Android يتصل بـ Backend Windows فقط، ولا يتصل بقاعدة البيانات أو بجسر Laravel مباشرة.
- جسر المتجر `https://alalamia.shop/ai-agent-bridge.php` خاص بـ Windows، ولا يستخدمه Android مباشرة.
- لا يوضع أي Secret أو مفتاح إدارة داخل APK.
- `http://127.0.0.1:4711` عنوان محلي داخل Windows فقط، وليس عنوان Android.
- عنوان Windows المحلي القابل للاكتشاف وعنوان Backend الخارجي HTTPS ما زالا **TBD** ولم يتم اعتماد قيم لهما.

## الحالة الحالية

واجهات Windows الحالية تستخدم `Authorization: Bearer <session-token>` المرتبط بموظفي Windows. لا توجد حاليًا API لتسجيل Android أو إصدار اعتماد جهاز أو مزامنة Android.

واجهات الأجهزة المخططة، وليست منفذة بعد:

- `POST /api/v1/android/devices/register`
- `POST /api/v1/android/devices/{id}/renew`
- `GET /api/v1/android/devices/{id}`
- `POST /api/v1/android/devices/{id}/heartbeat`
- `POST /api/v1/android/devices/{id}/revoke`
- `GET /api/v1/android/sync`
- `POST /api/v1/android/sync/ack`

لن يبدأ تنفيذ الاتصال التلقائي أو بناء APK قابل للاستخدام قبل اعتماد العناوين وسياسة تسجيل الجهاز وتنفيذ الطرف المقابل في Windows.

## بوابات التكامل

يجب اختبار التسجيل الأول، الاعتماد والتجديد والإبطال، المحادثات والرسائل، المزامنة، إعادة الاتصال، WebSocket/WSS، التحويل المحلي/الخارجي، وتعطيل الجهاز. لا يُعتبر التكامل مكتملًا عند نجاح Android منفردًا.
