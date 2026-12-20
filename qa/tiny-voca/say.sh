#!/usr/bin/env bash
# جملة كاملة من النص لـWAV، بالموديل المصري المثبّت.
#
# الخط: espeak-arz (نص ← IPA) → نفس قواعد التنضيف/التوكنز/الأرقام اللي في التطبيق → الـgraph → WAV.
# محتاج espeak-ng مبني من espeak-ng-arz.tar.gz (الـtar مفيهوش فولدر أب: فك من الروت وابني).
#
# الاستخدام: say.sh "الجملة" out.wav [voice] [espeak-ng]
set -e
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
TEXT=$1
OUT=$2
VOICE=${3:-1}
ESPEAK_NG=${4:-${ESPEAK_NG:-/tmp/espeak2/build/src/espeak-ng}}
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT

[ -x "$ESPEAK_NG" ] || { echo "FAIL: no espeak-ng at $ESPEAK_NG (build espeak-ng-arz.tar.gz first)"; exit 2; }
# espeak needs its compiled data next to the binary: build/espeak-ng-data, which
# `cmake --build build --target data` produces.
export ESPEAK_DATA_PATH=${ESPEAK_DATA_PATH:-$(cd "$(dirname "$ESPEAK_NG")/.." && pwd)}

MODEL="${MODEL_CACHE:-/tmp/tiny-voca.onnx}"
if [ ! -f "$MODEL" ]; then
  MODEL="$TMP/model.onnx"
  curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors -o "$MODEL" \
    "https://huggingface.co/oddadmix/tiny-voca-neural-egyptian-code-switching/resolve/608ae27657690b44f18559a44f68b743e7c5604e/tiny-voca-neural-egyptian-fp32.onnx" \
    || { echo "FAIL: could not fetch the model"; exit 1; }
fi
ORT="$TMP/ort.jar"
curl -fsSL --retry 6 --retry-delay 5 --retry-all-errors -o "$ORT" \
  "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar" \
  || { echo "FAIL: could not fetch onnxruntime"; exit 1; }

python3 "$ROOT/qa/tiny-voca/ipa2ids.py" "$ESPEAK_NG" "$TEXT" "$TMP/ids.txt"

$JAVAC -nowarn -encoding UTF-8 -cp "$ORT" -d "$TMP/out" \
  "$ROOT/native-tts/TinyVocaOrt.java" "$ROOT/qa/tiny-voca/src/TinyVocaSay.java" \
  || { echo "FAIL: did not compile"; exit 1; }
$JAVA -cp "$TMP/out:$ORT" qa.tinyvoca.TinyVocaSay "$MODEL" "$TMP/ids.txt" "$OUT" "$VOICE"
