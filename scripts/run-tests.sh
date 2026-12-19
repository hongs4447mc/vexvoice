#!/usr/bin/env bash
# Runs the VexVoice tests. Works from ANY working directory (paths are resolved from this script).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$ROOT/build/test-classes"
rm -rf "$OUT"; mkdir -p "$OUT"
CP="$ROOT/libs/voicechat.jar"
javac --release 21 -Xlint:-options -cp "$CP" -d "$OUT" $(find "$ROOT/src/main/java" "$ROOT/src/test/java" -name '*.java')
java -cp "$OUT:$CP" com.hongs.vexvoice.DispatcherTests
java -cp "$OUT:$CP" com.hongs.vexvoice.TargetTests
if [ -n "${OLD_JAR:-}" ]; then
  java -cp "$OUT:$CP" -Dold.jar="$OLD_JAR" com.hongs.vexvoice.RegressionTests
fi
