#!/usr/bin/env bash
# Compile KemetoneVoice.java against Android's org.json (checked JSONException), which is what the
# release build does. The desktop jar lets an unreported exception through; this does not.
#   qa/kemetone-voice/strict-json.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
if ! $JAVAC -nowarn -encoding UTF-8 -d "$TMP/out" \
    $(find "$ROOT/qa/android-strict-json" -name '*.java') \
    "$ROOT/native-tts/KemetoneVoice.java" 2>"$TMP/err"; then
  echo "FAIL: KemetoneVoice does not compile against Android's checked org.json"
  head -20 "$TMP/err"
  exit 1
fi
echo "OK: KemetoneVoice compiles against Android's org.json (checked JSONException)"
