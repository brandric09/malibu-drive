#!/usr/bin/env bash
# Builds the stand-in app for the emulator check. Reuses the throwaway test key.
set -euo pipefail
cd "$(dirname "$0")"; B=../../build; O=$B/fakecar; rm -rf $O; mkdir -p $O/c
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml -o $O/u.apk
javac -nowarn -source 8 -target 8 -classpath "$ANDROID_JAR" -d $O/c $(find java -name '*.java')
"$ANDROID_BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 --output $O $(find $O/c -name '*.class')
(cd $O && zip -q u.apk classes.dex)
"$ANDROID_BUILD_TOOLS/zipalign" -f 4 $O/u.apk $O/a.apk
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks $B/private/test-signing.jks --ks-key-alias malibu-drive-test --ks-pass file:$B/private/signing-password.txt --out $O/fakecar.apk $O/a.apk
# The same stub under the launcher's old package name, to test removing it.
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --rename-manifest-package com.malibudrive.launcher --manifest AndroidManifest.xml -o $O/u2.apk
(cd $O && zip -q u2.apk classes.dex)
"$ANDROID_BUILD_TOOLS/zipalign" -f 4 $O/u2.apk $O/a2.apk
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks $B/private/test-signing.jks --ks-key-alias malibu-drive-test --ks-pass file:$B/private/signing-password.txt --out $O/old.apk $O/a2.apk
# The same stub under the Open Headunit's package name, sharing nothing.
"$ANDROID_BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --rename-manifest-package com.andrerinas.headunitrevived --manifest AndroidManifest.xml -o $O/u3.apk
(cd $O && zip -q u3.apk classes.dex)
"$ANDROID_BUILD_TOOLS/zipalign" -f 4 $O/u3.apk $O/a3.apk
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks $B/private/test-signing.jks --ks-key-alias malibu-drive-test --ks-pass file:$B/private/signing-password.txt --out $O/hu.apk $O/a3.apk
