# عقد استقبال إشعارات WhatsApp المحلي

## النطاق

تستقبل `AlalamiaNotificationListenerService` إشعارات الحزمتين فقط:

- `com.whatsapp` بمصدر `whatsapp`.
- `com.whatsapp.w4b` بمصدر `whatsapp_business`.

لا تُحفظ إشعارات التطبيقات الأخرى، ولا تُستخدم Accessibility لاستخراج نص الرسائل أو قراءة النوافذ أو الكتابة أو الإرسال. تظل Accessibility مراقبة foreground محدودة فقط، مع `canRetrieveWindowContent=false`.

## البيانات

يحفظ الطابور المحلي المشفر: `notificationId`, `fingerprint`, `source`, `packageName`, `sender/title`, `text` إن توفر، `arrivalTime`, `groupKey`, `isMessage`, و`previewAvailable`. الإشعار بلا معاينة لا يُرفض بسبب غياب النص، لكنه لا يُعتبر دليلًا على اكتمال محتوى الرسالة.

يستخدم fingerprint ثابتًا لإزالة التكرار، ويحافظ الطابور على ترتيب الوصول ويُفرغ فقط بعد تأكيد Backend قبول دفعة `whatsappNotifications`. الفشل أو انقطاع الاتصال يترك الطابور محليًا لإعادة المحاولة.

## الاختبارات

- Desktop: `node --test tests/services.test.js tests/core.test.js` — PASS، 31/31.
- Android JVM: BLOCKED محليًا لعدم توفر Android SDK؛ Workflow CI مطلوب.
- جهاز Android فعلي، فتح WhatsApp/Business، الإشعار المجمع، إعادة التشغيل، وتعطيل صلاحية Notification Listener: BLOCKED حتى تتوفر بيئة جهاز ودليل تشغيل فعلي.

الوصول إلى محادثة العميل لا يُنشئ عميلًا من اسم إشعار فقط؛ يلزم معرف عميل/هاتف موثوق قبل إدخال الرسالة في مخزن المحادثات الحالي.
