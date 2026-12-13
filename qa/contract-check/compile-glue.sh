#!/usr/bin/env bash
# يترجم ملفات الأندرويد (SqliteTimeline / Glue / Bridge) على stubs مكتوبة بإيدينا،
# عشان الأخطاء النحوية والنوعية تظهر هنا مش في CI. ده مش بديل عن بناء APK.
set -euo pipefail
: "${JAVA_HOME:=/tmp/jdk}"; export JAVA_HOME
PATH="$JAVA_HOME/bin:/tmp/kc/kotlinc/bin:$PATH"
SRC=app/src/main/java/com/builder/htmlapp/engine/contract
OUT=$(mktemp -d)
kotlinc -nowarn -d "$OUT" \
  "$SRC/ToolResult.kt" "$SRC/Timeline.kt" "$SRC/HandleRegistry.kt" "$SRC/ResultVerifier.kt" "$SRC/Checkers.kt" "$SRC/ForegroundLog.kt" "$SRC/TimelineRetention.kt" "$SRC/NovaPump.kt" \
  "$SRC/SqliteTimeline.kt" "$SRC/NovaContractGlue.kt" "$SRC/NovaContractBridge.kt" \
  $(find qa/contract-check/android-stub -name '*.kt') 2>&1 | sed 's/^/  /'
echo "GLUE COMPILE OK"
