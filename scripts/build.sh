#!/usr/bin/env bash
# Builds VexVoice-Commander-<version>.jar into ./dist (no Gradle needed). Needs JDK 21 and libs/voicechat.jar.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="$(grep -o '"version": *"[^"]*"' "$ROOT/src/main/resources/fabric.mod.json" | head -1 | sed 's/.*"\([^"]*\)"$/\1/')"
OUT="$ROOT/build/jar-classes"; DIST="$ROOT/dist"
rm -rf "$OUT"; mkdir -p "$OUT" "$DIST"
javac --release 21 -Xlint:-options -cp "$ROOT/libs/voicechat.jar" -d "$OUT" $(find "$ROOT/src/main/java" -name '*.java')
cp "$ROOT"/src/main/resources/* "$OUT"/
jar --create --file "$DIST/VexVoice-Commander-$VERSION.jar" -C "$OUT" .
echo "Built $DIST/VexVoice-Commander-$VERSION.jar"
