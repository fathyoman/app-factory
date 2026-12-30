#!/usr/bin/env bash
# Desktop checks for native-tts/KemetoneDiacritizer.java: the fallback still diacritizes, the
# model path is honest, and — when the model is on disk — coverage and time are measured.
#   KEMETONE_DIAC_DIR=/path/to/diac qa/kemetone-diacritizer/run.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$TMP/out" \
  "$ROOT/native-tts/KemetoneArabicTashkeel.java" \
  "$ROOT/native-tts/KemetoneDownload.java" \
  "$ROOT/native-tts/KemetoneDiacritizer.java" \
  $(find "$ROOT/qa/kemetone-diacritizer/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out" com.builder.htmlapp.KemetoneDiacritizerCheck
