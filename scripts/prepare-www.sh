#!/usr/bin/env bash
# Prepare app/src/main/assets/www exactly the way the build does.
#
# CI and the release build used to disagree: ci-test.yml copied ai-agent/ as-is, while
# build-native.yml also wrote index.html from ota/nova-shell.html with the version code
# substituted, and the unit tests were run without -Dnova.currentVersionCode. A test could
# therefore pass on a layout that never ships.
#
# This script is the one place that layout is produced. Both workflows call it.
#
# Usage: scripts/prepare-www.sh <versionCode> [contentDir]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VC="${1:-}"
CONTENT_DIR="${2:-ai-agent}"
[ -n "$VC" ] || { echo "usage: scripts/prepare-www.sh <versionCode> [contentDir]" >&2; exit 2; }
[ -d "$CONTENT_DIR" ] || { echo "content dir not found: $CONTENT_DIR" >&2; exit 2; }

WWW="app/src/main/assets/www"
rm -rf "$WWW"
mkdir -p "$WWW"
cp -r "$CONTENT_DIR/." "$WWW/"

# Test files are not part of what the phone runs. They were being copied with the content, so the
# shipped APK carried 254 *.test.mjs files (1,454,016 bytes of 64,286,879). They go out here, and
# the check below fails the build if any survive, so the exclusion cannot rot silently.
find "$WWW" -type f \( -name '*.test.mjs' -o -name '*.test.cjs' -o -name '*.spec.mjs' \) -delete
LEFT=$(find "$WWW" -type f \( -name '*.test.mjs' -o -name '*.test.cjs' -o -name '*.spec.mjs' \) | wc -l)
if [ "$LEFT" -ne 0 ]; then
  echo "test files still inside the shipped content: $LEFT" >&2
  exit 1
fi

# The app runs the shell at index.html, and the real page sits beside it as app.html. Both are
# part of the layout a test must see, not something only the release build does.
if [ "$CONTENT_DIR" = "ai-agent" ] && [ -f ota/nova-shell.html ]; then
  mv "$WWW/index.html" "$WWW/app.html"
  sed "s/__NOVA_VC__/$VC/" ota/nova-shell.html > "$WWW/index.html"
  echo "shell: app.html + ota/nova-shell.html -> index.html (vc=$VC)"
  # The page carries the version it was built with, so the shell can tell a stored page from
  # the one this APK ships. A stored page without the stamp cannot prove it is current.
  printf '<!--NOVA-BUILD vc=%s-->\n' "$VC" | cat - "$WWW/app.html" > "$WWW/app.html.stamp"
  mv "$WWW/app.html.stamp" "$WWW/app.html"
else
  echo "warning: no shell for $CONTENT_DIR; the page ships as index.html" >&2
fi

# The placeholders the manifest and the gradle file are written with.
APP_NAME="${NOVA_APP_NAME:-Nova}"
PACKAGE_NAME="${NOVA_PACKAGE:-com.fathyoman.aiagent}"
sed -i "s/__APP_NAME__/$APP_NAME/" app/src/main/AndroidManifest.xml
sed -i "s/__PACKAGE_NAME__/$PACKAGE_NAME/" app/build.gradle

mkdir -p app/src/main/res/drawable
if [ -f "$CONTENT_DIR/icon.png" ]; then
  cp "$CONTENT_DIR/icon.png" app/src/main/res/drawable/app_icon.png
fi

# What the tests need to know about the layout they are testing.
echo "prepared: vc=$VC package=$PACKAGE_NAME www=$(find "$WWW" -type f | wc -l) files"
