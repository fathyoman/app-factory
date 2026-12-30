#!/usr/bin/env bash
# نفس الجملة بصوتين مصريين، عشان تتسمع جنب بعض: KemeTone int8 و tiny-voca.
# بينزّل الموديلين (125 ميجا + 27 ميجا) وonnxruntime، ويطبع الأرقام، ويكتب ٣ WAV.
#
#   qa/voice-ab/run.sh [out-dir]
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT_DIR=${1:-/tmp}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT

fetch() {
  curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors --retry-max-time 600 -o "$1" "$2"
}
fetch_maven() {
  fetch "$1" "https://repo1.maven.org/maven2/$2" || fetch "$1" "https://repo.maven.apache.org/maven2/$2"
}

KEM_BASE="https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx/resolve/main"
TV_BASE="https://huggingface.co/oddadmix/tiny-voca-neural-egyptian-code-switching/resolve/608ae27657690b44f18559a44f68b743e7c5604e"
TV_SHA=f3099dc042bfb9c66d0f61802c23e11c0f601102c618a751deb3dee4e8716a64
TV_BYTES=27285164

ORT="$TMP/ort.jar"
fetch_maven "$ORT" "com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar" \
  || { echo "FAIL: could not fetch onnxruntime"; exit 1; }
JSON=$(ls "$ROOT"/qa/kemetone-voice/lib/*.jar 2>/dev/null | head -1)
if [ -z "$JSON" ]; then
  JSON="$TMP/json.jar"
  fetch_maven "$JSON" "org/json/json/20240303/json-20240303.jar" || { echo "FAIL: could not fetch org.json"; exit 1; }
fi

mkdir -p "$TMP/kem"
for f in config.json voice.npy encoder_qdq.onnx dec_head_q.onnx dec_gen_q.onnx; do
  fetch "$TMP/kem/$f" "$KEM_BASE/$f" || { echo "FAIL: could not fetch kemetone $f"; exit 1; }
done

fetch "$TMP/tiny-voca.onnx" "$TV_BASE/tiny-voca-neural-egyptian-fp32.onnx" \
  || { echo "FAIL: could not fetch tiny-voca"; exit 1; }
SIZE=$(wc -c < "$TMP/tiny-voca.onnx" | tr -d ' ')
GOT=$(sha256sum "$TMP/tiny-voca.onnx" | cut -d' ' -f1)
[ "$SIZE" = "$TV_BYTES" ] || { echo "FAIL: tiny-voca is $SIZE bytes, pinned $TV_BYTES"; exit 1; }
[ "$GOT" = "$TV_SHA" ] || { echo "FAIL: tiny-voca sha256 $GOT, pinned $TV_SHA"; exit 1; }
echo "PASS: tiny-voca on disk is the pinned one ($SIZE bytes, sha256 ${GOT:0:8}…)"

$JAVAC -nowarn -encoding UTF-8 -cp "$ORT:$JSON" -d "$TMP/out" \
  "$ROOT/native-tts/KemetoneVoice.java" "$ROOT/native-tts/KemetoneNumbers.java" \
  "$ROOT/native-tts/KemetoneG2P.java" "$ROOT/native-tts/KemetoneArabicTashkeel.java" \
  "$ROOT/native-tts/KemetoneSpeechText.java" "$ROOT/native-tts/KemetoneEngine.java" \
  "$ROOT/native-tts/KemetonePost.java" "$ROOT/native-tts/TinyVocaOrt.java" \
  $(find "$ROOT/qa/voice-ab/src" -name '*.java') || { echo "FAIL: did not compile"; exit 1; }

$JAVA -Dstdout.encoding=UTF-8 -cp "$TMP/out:$ORT:$JSON" qa.voiceab.VoiceAb \
  "$TMP/kem" "$TMP/tiny-voca.onnx" "$OUT_DIR"
