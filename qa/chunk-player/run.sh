#!/usr/bin/env bash
# The Google/Gemini chunk player, before and after the fix, on the JVM.
#   qa/chunk-player/run.sh [device-buffer-ms] [out-dir]
#
# Compiles the real ChunkPlayer (app/src/main/java/.../speech/ChunkPlayer.java) with a fake
# MediaPlayer that models the one documented behaviour that matters here: onCompletion means the
# last sample reached the output, and the device still holds a buffer that stop()/release() throws
# away. The old lifecycle is transcribed from the code that shipped; the new one is the real class.
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
BUFFER=${1:-40}
OUT=${2:-$(mktemp -d)}
mkdir -p "$OUT"
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$TMP/out" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/speech/ChunkPlayer.java" \
  $(find "$ROOT/qa/chunk-player/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out" com.builder.htmlapp.qa.ChunkPlayerHarness "$BUFFER" "$OUT"
