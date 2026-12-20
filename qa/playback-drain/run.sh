#!/usr/bin/env bash
# Desktop checks for native-tts/PlaybackDrain.java: the wait that stops the last words being cut.
#   qa/playback-drain/run.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$TMP/out" \
  "$ROOT/native-tts/PlaybackDrain.java" \
  $(find "$ROOT/qa/playback-drain/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out" com.builder.htmlapp.PlaybackDrainCheck
