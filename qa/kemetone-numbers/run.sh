#!/usr/bin/env bash
# Desktop checks for native-tts/KemetoneNumbers.java (digits and dates -> spoken Egyptian Arabic).
#
#   qa/kemetone-numbers/run.sh
set -u
ROOT=${1:-$(cd "$(dirname "$0")/../.." && pwd)}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT

$JAVAC -nowarn -encoding UTF-8 -d "$OUT" \
    "$ROOT/native-tts/KemetoneNumbers.java" \
    $(find "$ROOT/qa/kemetone-numbers/src" -name '*.java') || {
  echo "FAIL: did not compile"; exit 1; }

$JAVA -cp "$OUT" com.builder.htmlapp.KemetoneNumbersCheck
