#!/usr/bin/env bash
# Real-audio before/after for the KemeTone voice chain, on the model's own render of one sentence.
# Downloads the three graphs (about 125 MB) and ONNX Runtime's JVM package, then measures:
# spectrum per band, duration, level, clipping, pitch, the cost of the stretch, and the dead air at
# a mid-sentence join. Every number comes from samples in memory; nothing is claimed about a phone.
#
#   qa/kemetone-voice-measure/run.sh [out-dir]
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT_DIR=${1:-/tmp}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2

fetch() {
  curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors --retry-max-time 240 -o "$1" "$2"
}

fetch_maven() {
  fetch "$1" "https://repo1.maven.org/maven2/$2" || fetch "$1" "https://repo.maven.apache.org/maven2/$2"
}

trap 'rm -rf "$TMP"' EXIT

BASE="https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx/resolve/main"
ORT="$TMP/ort.jar"
fetch_maven "$ORT" "com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar" \
  || { echo "FAIL: could not fetch onnxruntime"; exit 1; }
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
  "$ROOT/native-tts/KemetonePost.java" \
  $(find "$ROOT/qa/kemetone-voice-measure/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }

$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out:$ORT:$JSON" com.builder.htmlapp.VoiceMeasure \
  "$TMP" "$TMP/config.json" "$TMP/voice.npy" "$OUT_DIR"
