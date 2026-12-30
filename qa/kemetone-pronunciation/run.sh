#!/usr/bin/env bash
# كام كلمة من الكلام اللي التطبيق بيقراه فعلًا مغطاة باللكسيكون المصري، وكام لأ.
#   qa/kemetone-pronunciation/run.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$OUT" \
  "$ROOT/native-tts/KemetoneArabicTashkeel.java" \
  $(find "$ROOT/qa/kemetone-pronunciation/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$OUT" com.builder.htmlapp.LexiconCoverage \
  "$ROOT/qa/kemetone-pronunciation/sentences.txt"
