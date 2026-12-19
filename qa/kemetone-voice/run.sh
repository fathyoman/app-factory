#!/usr/bin/env bash
# Desktop checks for native-tts/KemetoneVoice.java (token ids, style rows, 510-token chunking).
# Needs the model's two text-side files: config.json and voice.npy from the KemeTone ONNX build.
#
#   qa/kemetone-voice/run.sh <config.json> <voice.npy>
#
# With no arguments it downloads them from the published build (small: 3.5 KB + 0.5 MB).
set -u
ROOT=${1:-}
if [ -z "$ROOT" ]; then ROOT=$(cd "$(dirname "$0")/../.." && pwd); else ROOT=$(cd "$ROOT" && pwd); fi
CONFIG=${2:-}
VOICE=${3:-}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2

# A mirror answers 429 or 5xx when it is busy, and one such answer turned a green build red for no
# reason in the code. Every fetch retries with a delay before it is allowed to fail.
fetch() {
  curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors --retry-max-time 240 -o "$1" "$2"
}

trap 'rm -rf "$TMP"' EXIT

if [ -z "$CONFIG" ] || [ -z "$VOICE" ]; then
  BASE="https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx/resolve/main"
  CONFIG="$TMP/config.json"; VOICE="$TMP/voice.npy"
  fetch "$CONFIG" "$BASE/config.json" || { echo "FAIL: could not fetch config.json"; exit 1; }
  fetch "$VOICE" "$BASE/voice.npy" || { echo "FAIL: could not fetch voice.npy"; exit 1; }
fi

# org.json is on Android but not on a bare JVM, and repo1.maven.org answers 429 to a busy runner:
# the jar is in the tree (qa/kemetone-voice/lib/json-20240303.jar, 78_332 B, sha256 3cf6cd68…14ed)
# so this check never depends on a mirror being in a good mood. The download stays as a fallback.
JSON=$(ls "$ROOT"/qa/kemetone-voice/lib/*.jar 2>/dev/null | head -1)
if [ -z "$JSON" ]; then
  JSON="$TMP/json.jar"
  fetch "$JSON" "https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar" \
    || { echo "FAIL: could not fetch org.json for the JVM check"; exit 1; }
fi

$JAVAC -nowarn -encoding UTF-8 -cp "$JSON" -d "$TMP/out" \
    "$ROOT/native-tts/KemetoneVoice.java" \
    $(find "$ROOT/qa/kemetone-voice/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }

$JAVA -cp "$TMP/out:$JSON" com.builder.htmlapp.KemetoneVoiceCheck "$CONFIG" "$VOICE"
