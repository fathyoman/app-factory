#!/usr/bin/env bash
# Read a real page image with the app's own reader, outside Android.
#
# It compiles the three Kotlin files the app ships (WaraqaGray, WaraqaBidi, WaraqaEngine) together
# with PageRun.kt, using the desktop ONNX Runtime at the same version the app depends on
# (onnxruntime-android 1.20.0), so a page that reads here reads on the phone.
#
# Usage: qa/waraqa/run-page.sh <page.png> [out.txt]
#
# Needs java on PATH and network on the first run only (it caches the jars under qa/waraqa/.cache).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
[ $# -ge 1 ] || { echo "usage: qa/waraqa/run-page.sh <page.png> [out.txt]" >&2; exit 2; }
PAGE="$1"
OUT="${2:-}"

CACHE="$ROOT/qa/waraqa/.cache"
mkdir -p "$CACHE"
M=https://repo1.maven.org/maven2
KT=1.9.22
ORT=1.20.0
get() {
  local url="$1" out="$2"
  [ -f "$out" ] || curl -fsSL --retry 3 -o "$out" "$url"
}
get "$M/org/jetbrains/kotlin/kotlin-compiler-embeddable/$KT/kotlin-compiler-embeddable-$KT.jar" "$CACHE/kotlinc.jar"
get "$M/org/jetbrains/kotlin/kotlin-stdlib/$KT/kotlin-stdlib-$KT.jar" "$CACHE/kotlin-stdlib.jar"
get "$M/org/jetbrains/kotlin/kotlin-script-runtime/$KT/kotlin-script-runtime-$KT.jar" "$CACHE/kotlin-script-runtime.jar"
get "$M/org/jetbrains/kotlin/kotlin-reflect/$KT/kotlin-reflect-$KT.jar" "$CACHE/kotlin-reflect.jar"
get "$M/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.6.4/kotlinx-coroutines-core-jvm-1.6.4.jar" "$CACHE/coroutines.jar"
get "$M/org/jetbrains/intellij/deps/trove4j/1.0.20200330/trove4j-1.0.20200330.jar" "$CACHE/trove.jar"
get "$M/com/microsoft/onnxruntime/onnxruntime/$ORT/onnxruntime-$ORT.jar" "$CACHE/onnxruntime.jar"
get "$M/org/jetbrains/annotations/13.0/annotations-13.0.jar" "$CACHE/annotations.jar"

mkdir -p "$CACHE/out"
java -cp "$CACHE/kotlinc.jar:$CACHE/kotlin-stdlib.jar:$CACHE/kotlin-script-runtime.jar:$CACHE/kotlin-reflect.jar:$CACHE/coroutines.jar:$CACHE/trove.jar:$CACHE/annotations.jar" \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -jvm-target 1.8 \
  -classpath "$CACHE/kotlin-stdlib.jar:$CACHE/onnxruntime.jar" \
  -d "$CACHE/out" \
  app/src/main/java/com/builder/htmlapp/ocr/WaraqaGray.kt \
  app/src/main/java/com/builder/htmlapp/ocr/WaraqaBidi.kt \
  app/src/main/java/com/builder/htmlapp/ocr/WaraqaEngine.kt \
  qa/waraqa/PageRun.kt

java -cp "$CACHE/out:$CACHE/kotlin-stdlib.jar:$CACHE/onnxruntime.jar" \
  com.builder.htmlapp.ocr.PageRunKt "$PAGE" ${OUT:+"$OUT"}
