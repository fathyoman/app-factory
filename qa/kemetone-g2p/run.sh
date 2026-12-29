#!/usr/bin/env bash
# Desktop checks for native-tts/KemetoneG2P.java. No phone, no Android SDK, no espeak:
# the phonemiser is injected with the strings espeak-ng really emitted on Nova's espeak-ng-data.
#
#   qa/kemetone-g2p/run.sh            (needs javac + java 17 or newer on PATH, or JAVAC/JAVA set)
set -u
ROOT=${1:-$(cd "$(dirname "$0")/../.." && pwd)}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT

$JAVAC -nowarn -encoding UTF-8 -d "$OUT" \
    "$ROOT/native-tts/KemetoneG2P.java" "$ROOT/native-tts/KemetoneArabicTashkeel.java" "$ROOT/native-tts/KemetoneSpeechText.java" \
    $(find "$ROOT/qa/kemetone-g2p/src" -name '*.java') || {
  echo "FAIL: the G2P did not compile"; exit 1; }

$JAVA -cp "$OUT" com.builder.htmlapp.KemetoneG2PCheck "$ROOT"
