#!/bin/bash
# 构建 verifier-app（无需 Gradle/网络），使用 AOSP 自带工具链并 platform 签名
set -e

AOSP=${AOSP:-/root/aosp}
SRC=${SRC:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/verifier-app}
WORK=${WORK:-/root/verifier-build}
OUT_APK=${OUT_APK:-/root/verifier-app.apk}

ANDROID_JAR=${ANDROID_JAR:-$AOSP/prebuilts/sdk/34/public/android.jar}
AAPT2=${AAPT2:-$AOSP/out/host/linux-x86/bin/aapt2}
D8=${D8:-$AOSP/out/host/linux-x86/bin/d8}
ZIPALIGN=${ZIPALIGN:-$AOSP/out/host/linux-x86/bin/zipalign}
JAVAC=${JAVAC:-$AOSP/prebuilts/jdk/jdk17/linux-x86/bin/javac}
APKSIGNER_JAR=${APKSIGNER_JAR:-$AOSP/prebuilts/sdk/tools/linux/lib/apksigner.jar}
SIGN_KEY=${SIGN_KEY:-$AOSP/build/target/product/security/platform.pk8}
SIGN_CERT=${SIGN_CERT:-$AOSP/build/target/product/security/platform.x509.pem}

rm -rf "$WORK"
mkdir -p "$WORK/gen" "$WORK/classes" "$WORK/dex"

echo "=== aapt2 compile/link ==="
cd "$SRC/app/src/main"
"$AAPT2" compile --dir res -o "$WORK/res.zip"
"$AAPT2" link -o "$WORK/base.apk" \
    -I "$ANDROID_JAR" \
    --manifest AndroidManifest.xml \
    --java "$WORK/gen" \
    --min-sdk-version 29 --target-sdk-version 34 \
    --version-code 1 --version-name 1.0.0 \
    "$WORK/res.zip"

echo "=== javac ==="
"$JAVAC" -encoding UTF-8 --release 17 \
    -classpath "$ANDROID_JAR" \
    -d "$WORK/classes" \
    $(find java "$WORK/gen" -name '*.java')

echo "=== d8 ==="
"$D8" --lib "$ANDROID_JAR" --min-api 29 \
    --output "$WORK/dex" $(find "$WORK/classes" -name '*.class')

echo "=== package + sign ==="
cd "$WORK/dex"
zip -q "$WORK/base.apk" classes.dex
cd "$SRC"
"$ZIPALIGN" -f 4 "$WORK/base.apk" "$WORK/aligned.apk"
java -jar "$APKSIGNER_JAR" sign \
    --key "$SIGN_KEY" --cert "$SIGN_CERT" \
    --out "$OUT_APK" "$WORK/aligned.apk"

echo "APK: $OUT_APK"
