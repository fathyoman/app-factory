#!/usr/bin/env bash
# Gemini TTS على JVM عادي: نفس الكلاس اللي التليفون بيشغّله، مقاس.
# الحالة التالتة (نداء حقيقي) بتحتاج GEMINI_API_KEY في البيئة، ومابيطبعش المفتاح ولا بيلمسه غير هنا.
#
#   qa/gemini-voice/run.sh
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT
$JAVAC -nowarn -encoding UTF-8 -d "$OUT" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/speech/GeminiVoice.java" \
  $(find "$ROOT/qa/gemini-voice/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }
$JAVA -Dstdout.encoding=UTF-8 -cp "$OUT" qa.geminivoice.GeminiVoiceCheck
