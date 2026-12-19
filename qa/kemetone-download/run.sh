#!/usr/bin/env bash
# Desktop checks for native-tts/KemetoneDownload.java against a local HTTP server:
# resume from a .part file, checksum rejection, and the .complete marker.
#
#   qa/kemetone-download/run.sh
set -u
ROOT=${1:-$(cd "$(dirname "$0")/../.." && pwd)}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT

$JAVAC -nowarn -encoding UTF-8 -d "$OUT" \
    "$ROOT/native-tts/KemetoneDownload.java" \
    $(find "$ROOT/qa/kemetone-download/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }

$JAVA -cp "$OUT" com.builder.htmlapp.KemetoneDownloadCheck
