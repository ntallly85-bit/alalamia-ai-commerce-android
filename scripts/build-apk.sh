#!/usr/bin/env bash
# بناء APK بأمر واحد: يتحقق من JDK/SDK، يكتب local.properties، ثم يشغّل الاختبارات والفحص والبناء.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

BACKEND_BASE_URL=""
BACKEND_EXTERNAL_URL=""
VERSION_CODE="1"
VERSION_NAME="0.1.0"
VARIANT="debug"

usage() {
  cat <<'USAGE'
الاستخدام: scripts/build-apk.sh [خيارات]

  --base-url <url>        عنوان Backend داخل الشبكة المحلية (http مسموح في debug)
  --external-url <https>  بوابة HTTPS للوصول من خارج الشبكة
  --version-code <n>      versionCode (افتراضي 1)
  --version-name <x.y.z>  versionName (افتراضي 0.1.0)
  --release               بناء release (يتطلب عنوان https)
  -h, --help              هذه الرسالة
USAGE
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --base-url) BACKEND_BASE_URL="${2:-}"; shift 2 ;;
    --external-url) BACKEND_EXTERNAL_URL="${2:-}"; shift 2 ;;
    --version-code) VERSION_CODE="${2:-1}"; shift 2 ;;
    --version-name) VERSION_NAME="${2:-0.1.0}"; shift 2 ;;
    --release) VARIANT="release"; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "خيار غير معروف: $1" >&2; usage; exit 2 ;;
  esac
done

if ! command -v java >/dev/null 2>&1; then
  echo "JDK غير موجود. ثبّت JDK 17 أو اضبط JAVA_HOME." >&2
  exit 1
fi
JAVA_MAJOR="$(java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)"
if [[ -z "$JAVA_MAJOR" || "$JAVA_MAJOR" -lt 17 ]]; then
  echo "يلزم JDK 17 أو أحدث (الحالي: ${JAVA_MAJOR:-غير معروف})." >&2
  exit 1
fi

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_DIR" && -f local.properties ]]; then
  SDK_DIR="$(sed -n 's/^sdk\.dir=//p' local.properties | head -1)"
fi
if [[ -z "$SDK_DIR" || ! -d "$SDK_DIR" ]]; then
  echo "Android SDK غير موجود. اضبط ANDROID_HOME أو اكتب sdk.dir في local.properties." >&2
  exit 1
fi
if [[ ! -f local.properties ]]; then
  echo "sdk.dir=$SDK_DIR" > local.properties
fi
if [[ ! -d "$SDK_DIR/platforms/android-35" ]]; then
  echo "حزمة platforms;android-35 مفقودة: sdkmanager --install \"platforms;android-35\" \"build-tools;35.0.0\"" >&2
  exit 1
fi

ARGS=(-PbackendBaseUrl="$BACKEND_BASE_URL" -PbackendExternalUrl="$BACKEND_EXTERNAL_URL"
      -PversionCode="$VERSION_CODE" -PversionName="$VERSION_NAME" --no-daemon)

chmod +x gradlew
if [[ "$VARIANT" == "release" ]]; then
  ./gradlew testDebugUnitTest lintDebug assembleRelease "${ARGS[@]}"
  APK="$(ls app/build/outputs/apk/release/*.apk | head -1)"
else
  ./gradlew testDebugUnitTest lintDebug assembleDebug "${ARGS[@]}"
  APK="app/build/outputs/apk/debug/app-debug.apk"
fi

echo
echo "APK: $ROOT/$APK"
ls -lh "$APK"
sha256sum "$APK" | tee "$APK.sha256"
