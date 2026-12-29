#!/usr/bin/env bash
# Runs the three KemeTone ONNX graphs through native-tts/KemetoneEngine.java on a desktop JVM.
# Needs the model files (downloaded on demand here) and ONNX Runtime's JVM package.
#
#   qa/kemetone-engine/run.sh [out.wav]
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT_WAV=${1:-/tmp/kemetone-engine-check.wav}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2

# A mirror answers 429 or 5xx when it is busy, and one such answer turned a green build red for no
# reason in the code. Every fetch retries with a delay before it is allowed to fail.
fetch() {
  curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors --retry-max-time 240 -o "$1" "$2"
}

# Maven Central has more than one name, and a rate limit on one is not a failure of the build.
fetch_maven() {
  fetch "$1" "https://repo1.maven.org/maven2/$2" || fetch "$1" "https://repo.maven.apache.org/maven2/$2"
}

trap 'rm -rf "$TMP"' EXIT

BASE="https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx/resolve/main"
ORT="$TMP/ort.jar"
JSON="$TMP/json.jar"
fetch_maven "$ORT" "com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar" \
  || { echo "FAIL: could not fetch onnxruntime"; exit 1; }
# org.json is already in the tree; only fetch it when it is not.
JSON=$(ls "$ROOT"/qa/kemetone-voice/lib/*.jar 2>/dev/null | head -1)
if [ -z "$JSON" ]; then
  JSON="$TMP/json.jar"
  fetch_maven "$JSON" "org/json/json/20240303/json-20240303.jar" || { echo "FAIL: could not fetch org.json"; exit 1; }
fi
for f in config.json voice.npy encoder_qdq.onnx dec_head_q.onnx dec_gen_q.onnx; do
  fetch "$TMP/$f" "$BASE/$f" || { echo "FAIL: could not fetch $f"; exit 1; }
done

$JAVAC -nowarn -encoding UTF-8 -cp "$ORT:$JSON" -d "$TMP/out" \
  "$ROOT/native-tts/KemetoneVoice.java" "$ROOT/native-tts/KemetoneNumbers.java" \
  "$ROOT/native-tts/KemetoneG2P.java" "$ROOT/native-tts/KemetoneArabicTashkeel.java" \
  "$ROOT/native-tts/KemetoneSpeechText.java" "$ROOT/native-tts/KemetoneEngine.java" \
  $(find "$ROOT/qa/kemetone-engine/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }

$JAVA -cp "$TMP/out:$ORT:$JSON" com.builder.htmlapp.KemetoneEngineCheck "$TMP" "$TMP/config.json" "$TMP/voice.npy" "$OUT_WAV"
