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
