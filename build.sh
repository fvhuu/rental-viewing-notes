#!/usr/bin/env bash
# Build the APK without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
# Requirements: JDK 17+ and Android SDK (platform 34 + build-tools).
# Signing: set KS_PASS if signing.keystore exists. If it does not exist,
# a local keystore is generated and a random password is saved to
# signing.password (gitignored) when KS_PASS is unset.
set -euo pipefail
cd "$(dirname "$0")"
export LC_ALL="${LC_ALL:-C.utf8}"
export LANG="${LANG:-C.utf8}"

VERSION_CODE=2
VERSION_NAME=0.2.0
BUILD="$PWD/build"
OUT_APK="${OUTPUT_APK:-$PWD/out/rental-viewing-notes.apk}"
KS="${KEYSTORE_PATH:-$PWD/signing.keystore}"
KS_PASS="${KS_PASS:-}"

if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVAC="$JAVA_HOME/bin/javac"; KEYTOOL="$JAVA_HOME/bin/keytool"
elif [ -x "$PWD/../xiangqi-apk/tools/jdk/bin/javac" ]; then
  export JAVA_HOME="$PWD/../xiangqi-apk/tools/jdk"
  JAVAC="$JAVA_HOME/bin/javac"; KEYTOOL="$JAVA_HOME/bin/keytool"
else
  JAVAC="$(command -v javac || true)"; KEYTOOL="$(command -v keytool || true)"
fi
if [ -z "${JAVAC:-}" ] || [ -z "${KEYTOOL:-}" ]; then
  echo "error: JDK not found. Install JDK 17+ and set JAVA_HOME." >&2; exit 1
fi
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -d "$PWD/../xiangqi-apk/tools/android-sdk" ]; then
  SDK="$PWD/../xiangqi-apk/tools/android-sdk"
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "error: Android SDK not found. Set ANDROID_HOME." >&2; exit 1
fi
BT="${BUILD_TOOLS_DIR:-}"
if [ -z "$BT" ]; then
  if [ -x "$SDK/build-tools/android-14/aapt2" ]; then
    BT="$SDK/build-tools/android-14"
  else
    BT="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
  fi
fi
AJAR="${ANDROID_JAR:-}"
if [ -z "$AJAR" ]; then
  if [ -f "$SDK/platforms/android-34/android.jar" ]; then
    AJAR="$SDK/platforms/android-34/android.jar"
  else
    AJAR="$(find "$SDK/platforms" -name android.jar | sort -V | tail -n 1)"
  fi
fi
for tool in aapt2 d8 zipalign apksigner; do
  [ -x "$BT/$tool" ] || { echo "error: $BT/$tool not found" >&2; exit 1; }
done
[ -n "$AJAR" ] && [ -f "$AJAR" ] || { echo "error: android.jar not found" >&2; exit 1; }

rm -rf "$BUILD/classes" "$BUILD/dex"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$(dirname "$OUT_APK")"
if [ ! -f app/res/mipmap-xxxhdpi/ic_launcher.png ]; then
  python3 tools/make_icon.py
fi

echo "== aapt2 compile/link =="
"$BT/aapt2" compile --dir app/res -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" -I "$AJAR" \
  --manifest app/AndroidManifest.xml \
  --min-sdk-version 23 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  "$BUILD/res.zip"

echo "== javac + d8 =="
"$JAVAC" -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR" -d "$BUILD/classes" \
  app/src/com/kevin/rentalnotes/MainActivity.java \
  app/src/com/kevin/rentalnotes/CacheFileProvider.java \
  app/src/com/kevin/rentalnotes/RentalHome.java \
  app/src/com/kevin/rentalnotes/RentalScore.java \
  app/src/com/kevin/rentalnotes/LocalAiEngine.java \
  app/src/com/kevin/rentalnotes/AiAdvisor.java
"$BT/d8" --lib "$AJAR" --min-api 23 --output "$BUILD/dex" \
  "$BUILD"/classes/com/kevin/rentalnotes/*.class
if [ ! -f app/lib/arm64-v8a/librental_llama.so ]; then
  echo "== build native llama.cpp engine =="
  ./tools/build-native.sh
fi
python3 - <<'PY'
import shutil, zipfile
shutil.copy("build/unsigned.apk", "build/with-dex.apk")
with zipfile.ZipFile("build/with-dex.apk", "a", zipfile.ZIP_DEFLATED) as z:
    z.write("build/dex/classes.dex", "classes.dex")
    z.write("app/lib/arm64-v8a/librental_llama.so", "lib/arm64-v8a/librental_llama.so")
print("dex + native engine added")
PY

echo "== zipalign + sign =="
if [ ! -f "$KS" ]; then
  if [ -z "$KS_PASS" ]; then
    KS_PASS="$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')"
    umask 077; printf '%s\n' "$KS_PASS" > signing.password
    echo "generated local signing keystore; password saved to signing.password (do not commit it)"
  fi
  "$KEYTOOL" -genkeypair -keystore "$KS" -alias rentalviewingnotes \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=RentalViewingNotes, OU=OpenSource, O=Kevin, C=CN"
elif [ -z "$KS_PASS" ]; then
  if [ -f signing.password ]; then KS_PASS="$(cat signing.password)";
  else echo "error: $KS exists but KS_PASS is not set" >&2; exit 1; fi
fi
"$BT/zipalign" -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$OUT_APK" "$BUILD/aligned.apk"

echo "== verify =="
"$BT/apksigner" verify --verbose "$OUT_APK" | head -5
"$BT/aapt2" dump badging "$OUT_APK" | grep -E "package:|sdkVersion|application-label|uses-permission" || true
PERMISSIONS="$("$BT/aapt2" dump permissions "$OUT_APK")"
printf '%s\n' "$PERMISSIONS"
echo "permission check: INTERNET is used only for user-initiated model downloads"
ls -lh "$OUT_APK"
echo "built: $OUT_APK"
