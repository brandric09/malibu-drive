#!/usr/bin/env bash
set -euo pipefail

# Supply Android platform android.jar and official Android build-tools directory.
# This test build is for an Android 8.0+ device and targets the user's
# Android 11 head unit. It does not change firmware or install to a device.
: "${ANDROID_JAR:?Set ANDROID_JAR to the Android 11 platform android.jar}"
: "${ANDROID_BUILD_TOOLS:?Set ANDROID_BUILD_TOOLS to the Android build-tools directory}"
ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/build"
SRC="$ROOT/app/src/main"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/private"
rm -rf "$OUT/classes" "$OUT/dex"
mkdir -p "$OUT/classes" "$OUT/dex"

"$ANDROID_BUILD_TOOLS/aapt2" compile --dir "$SRC/res" -o "$OUT/resources.zip"
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" -A "$SRC/assets" --manifest "$SRC/AndroidManifest.xml" \
    --rename-manifest-package com.malibudrive.home15 \
    --min-sdk-version 26 --target-sdk-version 30 --java "$OUT/generated" \
    -o "$OUT/base.apk" "$OUT/resources.zip"

mapfile -t SOURCES < <(find "$SRC/java" "$OUT/generated" -name '*.java' -print)
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 \
    -classpath "$ANDROID_JAR" \
    -d "$OUT/classes" "${SOURCES[@]}"
mapfile -t CLASSES < <(find "$OUT/classes" -name '*.class' -print)
"$ANDROID_BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" "${CLASSES[@]}"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -u "$OUT/unsigned.apk" classes.dex)
"$ANDROID_BUILD_TOOLS/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [[ ! -f "$OUT/private/test-signing.jks" ]]; then
    umask 077
    openssl rand -hex 24 > "$OUT/private/signing-password.txt"
    keytool -genkeypair -keystore "$OUT/private/test-signing.jks" -alias malibu-drive-test \
        -keyalg RSA -keysize 3072 -validity 3650 \
        -dname "CN=Malibu Drive Test, OU=Personal test build" \
        -storepass:file "$OUT/private/signing-password.txt" \
        -keypass:file "$OUT/private/signing-password.txt" -noprompt >/dev/null 2>&1
fi
"$ANDROID_BUILD_TOOLS/apksigner" sign \
    --ks "$OUT/private/test-signing.jks" --ks-key-alias malibu-drive-test \
    --ks-pass "file:$OUT/private/signing-password.txt" \
    --out "$OUT/Malibu_Drive_TEST.apk" "$OUT/aligned.apk"
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose "$OUT/Malibu_Drive_TEST.apk"
"$ANDROID_BUILD_TOOLS/zipalign" -c 4 "$OUT/Malibu_Drive_TEST.apk"
echo "Built $OUT/Malibu_Drive_TEST.apk"
