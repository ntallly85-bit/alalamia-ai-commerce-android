# حالة مشروع Android

## ما تم إنشاؤه

- مشروع Android Studio/Gradle أولي داخل `app/`.
- `CredentialStore` يستخدم Android Keystore لتشفير credential، ولا يخزن القيمة كنص عادي.
- `ConnectionManager` يختبر `/health`، يفضل العنوان المحلي، يمنع HTTP الخارجي، ويطبق محاولات محدودة.
- `DeviceApiClient` لمسارات التسجيل والمصادقة وHeartbeat، مع FCM اختياري محدود بتسجيل وحذف Token فقط.
- شاشة أولية تعرض حالة الانتظار ولا تحتوي عنوان Backend ثابتًا.
- إعداد Release مع R8/ProGuard، دون أسرار أو مفاتيح داخل المستودع.

## غير متحقق بعد

- تم تنفيذ `assembleDebug` بنجاح باستخدام Gradle 8.11.1 وAndroid SDK Platform 35 وBuild Tools 35.0.0 وJDK 17.
- لا يوجد عنوان Windows محلي معتمد أو عنوان HTTPS خارجي.
- لم يتم اختبار جهاز Android فعليًا.
- لم يتم إنشاء APK Release أو توقيعه بمفتاح توزيع.
- تم إنشاء `app/build/outputs/apk/debug/app-debug.apk` وتحقق توقيعه عبر APK Signature Scheme v2؛ هذا Debug APK وليس إصدار توزيع موقّعًا.
- فحص APK لم يجد مؤشرات أسرار Firebase؛ SHA-256: `cb34238f109e8c04f1cb5195400a61b5dc3d3ce81cfb40bda89048daad93db94`.
- WebSocket والواجهات الكاملة للمزامنة والرسائل لم تُربط بعد داخل واجهة التطبيق.

لا يجوز اعتبار التطبيق جاهزًا للتوزيع قبل تثبيت SDK، اعتماد العناوين، اختبار جهاز حقيقي، وفحص APK بحثًا عن الأسرار.
