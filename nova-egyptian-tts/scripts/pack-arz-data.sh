#!/usr/bin/env bash
# Packs the espeak-ng-data the Egyptian voice needs into one asset zip.
#
#   scripts/pack-arz-data.sh <espeak-ng-data dir> [out.zip]
#
# Only what phonemising Arabic needs: the compiled phoneme tables, the intonation table, the arz
# dictionary (the bulk of it), the arz voice file, and en_dict for the English words that appear in
# the middle of Egyptian speech. Everything else in a full espeak-ng-data (dozens of other languages)
# stays out.
set -euo pipefail
SRC=${1:-}
OUT=${2:-nova-egyptian-tts/src/main/assets/arz-esp.zip}
OUT=$(realpath -m "$OUT")
if [ -z "$SRC" ] || [ ! -d "$SRC" ]; then echo "usage: $0 <espeak-ng-data> [out.zip]"; exit 1; fi

STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
mkdir -p "$STAGE/espeak-ng-data/lang/sem"
for f in phondata phontab phonindex intonations en_dict arz_dict; do
  [ -f "$SRC/$f" ] || { echo "ERROR: $SRC/$f is missing"; exit 1; }
  cp "$SRC/$f" "$STAGE/espeak-ng-data/$f"
done
[ -f "$SRC/lang/sem/arz" ] || { echo "ERROR: $SRC/lang/sem/arz is missing"; exit 1; }
cp "$SRC/lang/sem/arz" "$STAGE/espeak-ng-data/lang/sem/arz"

mkdir -p "$(dirname "$OUT")"
rm -f "$OUT"
(cd "$STAGE" && zip -q -9 -r "$OUT" espeak-ng-data)
echo "wrote $OUT: $(stat -c %s "$OUT") bytes, sha256 $(sha256sum "$OUT" | cut -d' ' -f1)"
echo "unpacked: $(du -sh "$STAGE/espeak-ng-data" | cut -f1)"
