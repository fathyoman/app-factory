#!/usr/bin/env bash
# هل الـadapter بيشغّل الـgraph الحقيقي؟
#
# بينزّل موديل tiny-voca المثبّت (27,285,164 بايت، sha256 f3099dc0…6a64) وonnxruntime، ويترجم
# native-tts/TinyVocaOrt.java مع الفحص، ويقيس: عيّنات راجعة، مش صمت، ونفس العيّنات في تشغيل تاني
# (الـgraph مفيهاش عشوائية)، والصوتين مختلفين.
#
# اللي الملف ده مابيثبتوش: إن الكلام مفهوم — ده محتاج الـfront end بتاع espeak-arz.
#
# التشغيل: qa/tiny-voca/run.sh
set -e
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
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
# الاختبار ده محتاج تنزيل من النت. لو التنزيل فشل بسبب الشبكة أو حد المعدّل (429/5xx/مفيش اتصال)،
# بنتخطى بصراحة بدل ما نفشّل البيلد: الفشل هنا مش عيب في الكود، ومفيش حاجة اتأكدت في الشغلانة دي.
# لكن 404 معناها إن الرابط أو الإصدار المثبّت اتشال — ده عطل حقيقي ولازم يوقف.
skip_or_fail() {
  local what=$1 url=$2 code
  code=$(curl -sS -o /dev/null -w '%{http_code}' -I "$url" 2>/dev/null) || code=000
  [ -n "$code" ] || code=000
  case "$code" in
    429|5??|000)
      echo "SKIP: $what could not be downloaded (HTTP $code: network or rate limit)."
      echo "SKIP: nothing about the code was checked in this job — this is not a pass."
      exit 0
      ;;
  esac
  echo "FAIL: could not fetch $what (HTTP $code)"; exit 1
}

MODEL_SHA=f3099dc042bfb9c66d0f61802c23e11c0f601102c618a751deb3dee4e8716a64
MODEL_BYTES=27285164
BASE="https://huggingface.co/oddadmix/tiny-voca-neural-egyptian-code-switching/resolve/608ae27657690b44f18559a44f68b743e7c5604e"

# لو TINY_VOCA_CACHE متظبّط (الـCI بيظبّطه بـactions/cache)، الموديل بيتحفظ هناك ويترجع من غير نت.
# الفحص على الحجم والبصمة بيحصل في الحالتين — الكاش بيلغي التنزيل، مش بيتخطى التحقق.
if [ -n "${TINY_VOCA_CACHE:-}" ]; then
  mkdir -p "$TINY_VOCA_CACHE" || exit 2
  MODEL="$TINY_VOCA_CACHE/tiny-voca.onnx"
else
  MODEL="$TMP/tiny-voca.onnx"
fi

have_model() {
  [ -f "$MODEL" ] || return 1
  [ "$(wc -c < "$MODEL" | tr -d ' ')" = "$MODEL_BYTES" ] || return 1
  [ "$(sha256sum "$MODEL" | cut -d' ' -f1)" = "$MODEL_SHA" ]
}

if have_model; then
  echo "PASS: the model came from the cache ($MODEL_BYTES bytes, sha256 ${MODEL_SHA:0:8}…)"
else
  rm -f "$MODEL"
  fetch "$MODEL" "$BASE/tiny-voca-neural-egyptian-fp32.onnx" || skip_or_fail "the model" "$BASE/tiny-voca-neural-egyptian-fp32.onnx"
fi

SIZE=$(wc -c < "$MODEL" | tr -d ' ')
if [ "$SIZE" != "$MODEL_BYTES" ]; then echo "FAIL: model is $SIZE bytes, pinned $MODEL_BYTES"; exit 1; fi
GOT=$(sha256sum "$MODEL" | cut -d' ' -f1)
if [ "$GOT" != "$MODEL_SHA" ]; then echo "FAIL: model sha256 $GOT, pinned $MODEL_SHA"; exit 1; fi
echo "PASS: the model on disk is the pinned one ($SIZE bytes, sha256 ${GOT:0:8}…)"

ORT="$TMP/ort.jar"
fetch_maven "$ORT" "com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar" \
  || skip_or_fail "onnxruntime" "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar"

$JAVAC -nowarn -encoding UTF-8 -cp "$ORT" -d "$TMP/out" \
  "$ROOT/native-tts/TinyVocaOrt.java" \
  "$ROOT/qa/tiny-voca/src/TinyVocaCheck.java" || { echo "FAIL: did not compile"; exit 1; }

$JAVA -cp "$TMP/out:$ORT" qa.tinyvoca.TinyVocaCheck "$MODEL"
