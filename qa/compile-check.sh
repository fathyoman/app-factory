#!/usr/bin/env bash
# Compile the brain and book code with kotlinc before a patch is called verified.
# git apply --check clean says nothing about compiling: unseen-split-580fac00 applied cleanly and
# was rejected by kotlinc because walk() already had a val all. This is the step that catches that.
# Usage: qa/compile-check.sh [repo-root]   (needs kotlinc and javac on PATH, or KOTLINC/JAVAC set)
set -u
ROOT=${1:-$(cd "$(dirname "$0")/.." && pwd)}
KOTLINC=${KOTLINC:-kotlinc}
JAVAC=${JAVAC:-javac}
OUT=$(mktemp -d) || exit 2
STUB=$(mktemp -d) || exit 2
LOG=$(mktemp) || exit 2
trap 'rm -rf "$OUT" "$STUB" "$LOG"' EXIT

if ! $JAVAC -nowarn -d "$STUB" $(find "$ROOT/qa/jvm-stub" -name '*.java'); then
  echo "FAIL: the desktop stubs did not compile"
  exit 2
fi

FILES="app/src/main/java/com/builder/htmlapp/brain/BrainWalk.kt
app/src/main/java/com/builder/htmlapp/sufi/NawahSufiIndex.kt
app/src/main/java/com/builder/htmlapp/sufi/SufiScan.kt"
ABS=""
for f in $FILES; do ABS="$ABS $ROOT/$f"; done

$KOTLINC -nowarn -cp "$STUB" -d "$OUT" $ABS >"$LOG" 2>&1
if grep -q "error:" "$LOG"; then
  echo "FAIL: kotlinc rejected the tree"
  grep "error:" "$LOG" | head -20
  exit 1
fi
echo "OK: kotlinc compiled $(echo $FILES | wc -w) files, no errors"
