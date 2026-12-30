#!/usr/bin/env bash
# Builds the phone helper. Signed with the same key as the launcher of this build.
set -euo pipefail
cd "$(dirname "$0")"; B=../build; O=$B/phone; rm -rf $O; mkdir -p $O/c
"$ANDROID_BUILD_TOOLS/aapt2" compile --dir res -o $O/res.zip
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --min-sdk-version 29 --target-sdk-version 31 --rename-manifest-package com.malibudrive.phone3 --manifest AndroidManifest.xml -o $O/u.apk $O/res.zip
javac -nowarn -source 8 -target 8 -classpath "$ANDROID_JAR" -d $O/c $(find java -name '*.java') ../app/src/main/java/com/malibudrive/launcher/SongWire.java
"$ANDROID_BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 29 --output $O $(find $O/c -name '*.class')
(cd $O && zip -q u.apk classes.dex)
"$ANDROID_BUILD_TOOLS/zipalign" -f 4 $O/u.apk $O/a.apk
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks $B/private/test-signing.jks --ks-key-alias malibu-drive-test --ks-pass file:$B/private/signing-password.txt --out $B/Malibu_Song_Helper.apk $O/a.apk
"$ANDROID_BUILD_TOOLS/apksigner" verify $B/Malibu_Song_Helper.apk && echo "Built the phone helper"
