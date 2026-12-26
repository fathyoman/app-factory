#!/usr/bin/env bash
# Fetch waraqa's two ONNX models into the APK's assets, with the checksums the reader was measured
# against. They are 19 MB together and are never committed (see .gitignore), the same way the other
# models in this app are fetched by the build instead of living in git.
#
# Usage: scripts/fetch-waraqa-model.sh [destDir]      (default: app/src/main/assets/waraqa)
#
# Source: https://huggingface.co/ieasybooks-org/waraqa - Apache-2.0, see NOTICES.md.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="${1:-$ROOT/app/src/main/assets/waraqa}"
BASE="https://huggingface.co/ieasybooks-org/waraqa/resolve/main"
mkdir -p "$DEST"

fetch() {
  local url="$1" out="$2" sha="$3"
  if [ -f "$out" ] && echo "$sha  $out" | sha256sum -c - >/dev/null 2>&1; then
    echo "already there: $out"
    return
  fi
  echo "downloading $url"
  curl -fsSL --retry 3 -o "$out.part" "$url"
  echo "$sha  $out.part" | sha256sum -c -
  mv "$out.part" "$out"
}

# reader: waraqa v1, int8-dynamic, 223-character alphabet, line height 64
fetch "$BASE/models/v1-int8.onnx" "$DEST/v1-int8.onnx" \
  37acb6288f5d557b0dbf16cbd864baa7aedd6cd10e630fbf8f4f2b5ce5b9f8a6
# line finder: PP-OCRv5 mobile DBNet detector
fetch "$BASE/book/lines.onnx" "$DEST/lines.onnx" \
  6e58ad7b36ebe196f8dfabc26bb5a47e2dde247d8aba0c084149a00ef67af85e

ls -l "$DEST"
