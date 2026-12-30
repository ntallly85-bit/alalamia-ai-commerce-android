# بناء APK

## المتطلبات
- JDK 17 أو أحدث (`java -version`).
- Android SDK يحوي `platforms;android-35` و`build-tools;35.0.0`.
  - اضبط `ANDROID_HOME`، أو اكتب `sdk.dir=<path>` في `local.properties` (مستثنى من git).
- Gradle Wrapper مضمّن (8.10.2)؛ لا حاجة لتثبيت Gradle.

## أمر واحد
```bash
scripts/build-apk.sh --base-url http://192.168.1.50:4711
```

- يشغّل `testDebugUnitTest` و`lintDebug` و`assembleDebug`، ثم يطبع مسار الـAPK وSHA-256.
- الناتج: `app/build/outputs/apk/debug/app-debug.apk`.

## الخيارات
| الخيار | المعنى |
|---|---|
| `--base-url <url>` | عنوان Backend داخل الشبكة المحلية؛ يُخبز في APK. لا تستخدم `127.0.0.1` (يشير للهاتف). |
| `--external-url <https>` | بوابة HTTPS للوصول من خارج الشبكة؛ HTTPS إلزامي. |
| `--version-code <n>` / `--version-name <x.y.z>` | رقم/اسم الإصدار. |
| `--release` | بناء release؛ يتطلب عنوان HTTPS وإلا يفشل البناء. |

## التوقيع
- إن وُجد `release.keystore` و`ANDROID_KEYSTORE_PASSWORD` يُستخدم مفتاح ثابت، فتبقى هوية الجهاز ومفاتيح Keystore مستقرة بين البنّاءات.
- بدونه يُوقّع debug بمفتاح تصحيح مؤقت، ويعامل أندرويد كل بناء كجهاز جديد.

## في CI
`.github/workflows/android-build.yml` يستدعي نفس السكربت بعد تثبيت SDK واستعادة keystore من الأسرار، ويرفع `app-debug-apk` مع أدلة SHA-256.
