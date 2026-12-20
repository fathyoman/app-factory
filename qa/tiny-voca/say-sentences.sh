#!/usr/bin/env bash
# The five sentences from Fathy's order, end to end, to WAV files.
#
#   qa/tiny-voca/say-sentences.sh [out dir]
#
# Needs: the pinned fork built on the host (scripts/fetch-arz-espeak.sh), the pinned model
# (MODEL_CACHE, default /tmp/tiny-voca.onnx), the onnxruntime jar (ORT_JAR) and kotlinc (KOTLINC).
# The IPA comes from the fork itself, so the samples are what the app will say.
set -euo pipefail
cd "$(dirname "$0")/../.."
OUT=${1:-/downloads}
WORK=${WORK:-/tmp/arzphon-build}
KOTLINC=${KOTLINC:-kotlinc}
ORT_JAR=${ORT_JAR:-/tmp/ort.jar}
MODEL_CACHE=${MODEL_CACHE:-/tmp/tiny-voca.onnx}
VOICE=${VOICE:-arzcs_female}

read -r SRC DATA <<< "$(WORK="$WORK" bash scripts/fetch-arz-espeak.sh | tail -1)"
ESPEAK=$WORK/host/src/espeak-ng
[ -x "$ESPEAK" ] || { echo "ERROR: no host espeak-ng at $ESPEAK"; exit 1; }
[ -f "$ORT_JAR" ] || { echo "ERROR: no onnxruntime jar at $ORT_JAR"; exit 1; }
[ -f "$MODEL_CACHE" ] || { echo "ERROR: no model at $MODEL_CACHE"; exit 1; }

PAIRS=$(mktemp)
CLS=$(mktemp -d)
trap 'rm -rf "$CLS"; rm -f "$PAIRS"' EXIT
export ESPEAK_DATA_PATH=$DATA
while IFS= read -r s; do
  [ -z "$s" ] && continue
  ipa=$("$ESPEAK" -v arz -q --ipa "$s" | tr '\n' ' ' | sed 's/  */ /g; s/ *$//')
  printf '%s\t%s\n' "$s" "$ipa" >> "$PAIRS"
done < qa/tiny-voca/sentences.txt

javac -nowarn -encoding UTF-8 -cp "$ORT_JAR" -d "$CLS" native-tts/TinyVocaOrt.java
"$KOTLINC" -nowarn -cp "$ORT_JAR:$CLS" -d "$CLS/kt" \
  app/src/main/java/com/builder/htmlapp/engine/tts/*.kt qa/tiny-voca/SaySentences.kt
STDLIB="$(dirname "$(command -v "$KOTLINC")")/../lib/kotlin-stdlib.jar"
java -cp "$CLS/kt:$CLS:$ORT_JAR:$STDLIB" SaySentencesKt "$PAIRS" "$OUT" "$VOICE"
