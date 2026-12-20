#!/usr/bin/env bash
# The Egyptian phonemiser, proven on the host: the same four espeak calls Android makes, against a
# host build of the pinned fork, with the exact IPA it must print.
#
#   qa/arz/run.sh
#
# No NDK, no phone, no APK. This is the check that says the shim answers with arz and not with the
# MSA voice that sherpa-onnx carries.
set -euo pipefail
cd "$(dirname "$0")/../.."
WORK=${WORK:-/tmp/arzphon-build}
read -r SRC DATA <<< "$(WORK="$WORK" bash scripts/fetch-arz-espeak.sh | tail -1)"
echo "source: $SRC"
echo "data:   $DATA"

BUILD=$WORK/host
cmake --build "$BUILD" -j "$(nproc)" --target espeak-ng speechPlayer ucd > "$WORK/host-lib.log" 2>&1
for a in "$BUILD/src/libespeak-ng/libespeak-ng.a" "$BUILD/src/speechPlayer/libspeechPlayer.a" "$BUILD/src/ucd-tools/libucd.a"; do
  [ -f "$a" ] || { echo "ERROR: $a was not built"; exit 1; }
done

OUT=$WORK/arz_phon_test
g++ -std=c++17 -O2 -o "$OUT" qa/arz/arz_phon_test.cpp native-tts/espeak_arz.cpp \
  -I "$SRC/src/include" \
  "$BUILD/src/libespeak-ng/libespeak-ng.a" "$BUILD/src/speechPlayer/libspeechPlayer.a" \
  "$BUILD/src/ucd-tools/libucd.a" -lm -lpthread
ESPEAK_DATA_PATH=$DATA "$OUT" "$DATA"
