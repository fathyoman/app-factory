#!/usr/bin/env bash
# Desktop checks for native-tts/KemetonePost.java: rumble out, no clipping, no new jumps, tone works.
#   qa/kemetone-post/run.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$TMP/out" \
  "$ROOT/native-tts/KemetonePost.java" \
  $(find "$ROOT/qa/kemetone-post/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out" com.builder.htmlapp.KemetonePostCheck
