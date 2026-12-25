#!/usr/bin/env bash
# Robolectric UI tests (needs network for Maven). Uses ANDROID_JAR to compile.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; cd "$ROOT"
OUT="$ROOT/build/ui"; rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/aar"
mvn -q -B -f tests/robo-pom.xml dependency:build-classpath -Dmdep.outputFile="$OUT/cp.txt"
CP=""
for f in $(tr ':' ' ' < "$OUT/cp.txt"); do
  if [[ $f == *.aar ]]; then j="$OUT/aar/$(basename "$f" .aar).jar"; unzip -p "$f" classes.jar > "$j"; f="$j"; fi
  CP="$CP:$f"
done
javac -nowarn -d "$OUT/classes" -cp "$ANDROID_JAR$CP" app/src/main/java/com/malibudrive/launcher/*.java tests/LauncherUiTest.java tests/LauncherRenderTest.java
java -cp "$OUT/classes$CP:$ANDROID_JAR" org.junit.runner.JUnitCore com.malibudrive.launcher.LauncherUiTest com.malibudrive.launcher.LauncherRenderTest
