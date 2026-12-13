#!/usr/bin/env bash
# Off-device checks for the tool result contract and the verifier.
# Pure Kotlin: needs kotlinc and a JDK on PATH (or KOTLINC / JAVA_HOME / KOTLIN_RUNTIME set). No Android SDK.
set -u
ROOT=${1:-$(cd "$(dirname "$0")/../.." && pwd)}
# A downloaded toolchain wins when it exists, so the script runs on a bare box too.
[ -x /tmp/kc/kotlinc/bin/kotlinc ] && export PATH="/tmp/kc/kotlinc/bin:$PATH"
[ -x /tmp/jdk/bin/java ] && export JAVA_HOME="${JAVA_HOME:-/tmp/jdk}" && export PATH="$JAVA_HOME/bin:$PATH"
KOTLIN_RUNTIME=${KOTLIN_RUNTIME:-$(dirname "$(command -v kotlinc 2>/dev/null || echo /tmp/kc/kotlinc/bin/kotlinc)")/../lib/kotlin-stdlib.jar}
KOTLINC=${KOTLINC:-kotlinc}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
trap 'rm -rf "$OUT"' EXIT

$KOTLINC -nowarn -jvm-target 1.8 -d "$OUT" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/ToolResult.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/HandleRegistry.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/Timeline.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/ResultVerifier.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/Checkers.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/ForegroundLog.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/TimelineRetention.kt" \
  "$ROOT/app/src/main/java/com/builder/htmlapp/engine/contract/NovaPump.kt" \
  "$ROOT/qa/contract-check/src/ContractCheck.kt" || { echo "FAIL: kotlinc rejected the tree"; exit 1; }

$JAVA -cp "$OUT:${KOTLIN_RUNTIME:-}" ContractCheckKt
