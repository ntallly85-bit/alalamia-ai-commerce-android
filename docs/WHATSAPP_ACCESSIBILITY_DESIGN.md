
## مزامنة الحالة مع Desktop

تُرسل حالة الخدمة عبر `POST /api/v1/android/devices/heartbeat` ضمن جلسة Android المصادق عليها. البيانات المرسلة محدودة إلى `whatsappAccessibilityEnabled` و`whatsappAccessibilityPackage`، ولا تتضمن رسالة أو نص نافذة أو عقدة واجهة. يقبل Backend التفعيل فقط عندما تكون الحزمة `com.whatsapp.w4b`، ويعرض الحالة في جدول أجهزة Android الحالي داخل Desktop.

هذا المسار لا يثبت أن WhatsApp مفتوح أو أن المستخدم أرسل رسالة؛ إنه يثبت فقط حالة تفعيل خدمة Android المعلنة من إعدادات النظام مع آخر وقت نبض.

## فصل الأدلة

اختبار سياسة الوحدة وBackend يمكن تنفيذه محليًا/في CI. أما التفعيل اليدوي وفتح WhatsApp Business وفتح WhatsApp العادي وتجاهل التطبيقات الأخرى فتحتاج جهاز Android أو محاكيًا مع دليل تشغيل، ولذلك تبقى `BLOCKED` حتى توفيره.
