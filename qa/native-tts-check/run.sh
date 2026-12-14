#!/usr/bin/env bash
# Desktop checks for native-tts/NativeTts.java. No phone, no Android SDK, no sherpa runtime:
# the stubs in ./stub stand in for the platform and the engine, and only the counters are real.
#
#   qa/native-tts-check/run.sh            (needs javac + java 17 or newer on PATH, or JAVAC/JAVA set)
set -u
ROOT=${1:-$(cd "$(dirname "$0")/../.." && pwd)}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT

$JAVAC -nowarn -encoding UTF-8 -d "$OUT" $(find "$ROOT/qa/native-tts-check/stub" -name '*.java') \
    "$ROOT/native-tts/NativeTts.java" \
    $(find "$ROOT/qa/native-tts-check/src" -name '*.java') || {
  echo "FAIL: the tree did not compile against the stubs"; exit 1; }

$JAVA -cp "$OUT" com.builder.htmlapp.NativeTtsCheck
