#!/usr/bin/env bash
# Desktop checks for native-tts/KemetoneProof.java: the phone's voice proof has to prove itself.
#   qa/kemetone-proof/run.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$TMP/out" \
  "$ROOT/native-tts/KemetoneVoice.java" \
  $(find "$ROOT/qa/android-strict-json" -name '*.java') \
  "$ROOT/native-tts/KemetoneProof.java" \
  $(find "$ROOT/qa/kemetone-proof/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out" com.builder.htmlapp.KemetoneProofCheck
