#!/usr/bin/env bash
# Compile the app's recogniser (NawahAsr + features + chunker) with the JVM stubs, then run a probe.
# Usage: bash qa/asr/build.sh [args-to-PageRun...]
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
C="$ROOT/qa/waraqa/.cache"
export JAVA_HOME="${JAVA_HOME:-/downloads/nova/opt/jdk-17.0.21.1+2}"
JAVA="$JAVA_HOME/bin/java"
M=https://repo1.maven.org/maven2
[ -f "$C/json.jar" ] || curl -fsSL -o "$C/json.jar" "$M/org/json/json/20240303/json-20240303.jar"
[ -f "$C/onnxruntime.jar" ] || curl -fsSL -o "$C/onnxruntime.jar" "$M/com/microsoft/onnxruntime/onnxruntime/1.20.0/onnxruntime-1.20.0.jar"

KC="$C/kotlinc.jar:$C/kotlin-stdlib.jar:$C/kotlin-script-runtime.jar:$C/kotlin-reflect.jar:$C/coroutines.jar:$C/trove.jar:$C/annotations.jar"
CP="$C/kotlin-stdlib.jar:$C/onnxruntime.jar:$C/json.jar"
SRC="app/src/main/java/com/builder/htmlapp/share/NawahAsr.kt
app/src/main/java/com/builder/htmlapp/engine/asr/AsrFeatures.kt
app/src/main/java/com/builder/htmlapp/engine/asr/AsrChunker.kt
app/src/main/java/com/builder/htmlapp/engine/asr/AsrPin.kt
app/src/main/java/com/builder/htmlapp/engine/asr/AsrWindowResult.kt
qa/asr/AndroidStub.kt
qa/asr/AsrStub.kt
qa/asr/InstallStub.kt
qa/asr/AsrRun.kt"

"$JAVA" -cp "$KC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 \
  -classpath "$CP" -d /tmp/asrout $SRC

"$JAVA" -Xmx1200m -Dfile.encoding=UTF-8 -cp "/tmp/asrout:$CP" \
  com.builder.htmlapp.share.AsrRunKt "${1:-/downloads/asr-clips}" "${2:-/downloads/asr-model}"
