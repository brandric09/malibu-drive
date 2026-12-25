#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT="$ROOT/build/logic-tests"
rm -rf "$OUT"
mkdir -p "$OUT"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$OUT" \
    "$ROOT/app/src/main/java/com/malibudrive/launcher/ThemeSchedule.java" \
    "$ROOT/app/src/main/java/com/malibudrive/launcher/ObdCodes.java" \
    "$ROOT/app/src/main/java/com/malibudrive/launcher/AppMatcher.java" \
    "$ROOT/tests/LogicTests.java"
java -cp "$OUT" LogicTests
python3 "$ROOT/tests/manifest_check.py"
