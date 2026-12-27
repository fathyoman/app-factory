#!/usr/bin/env bash
# Build Nova the way CI builds it, on this machine.
#
# build-native.yml is the only place the APK is really built, and that makes every change to the
# voice or the build a CI round trip: you cannot tell a broken change from a slow runner. This
# script does the same file work the workflow does, in the same order, and then runs Gradle.
#
# What it mirrors (see .github/workflows/build-native.yml):
#   1. read nova.versionCodeOffset from gradle.properties
#   2. copy the web content into app/src/main/assets/www
#   3. substitute __NOVA_VC__, __APP_NAME__, __PACKAGE_NAME__, versionCode
#   4. put the native libs, the sherpa java api and the TTS sources in place
#   5. prepare the icon
#   6. assembleRelease (with the keystore if one is given, otherwise debug-signed)
#
# Usage:
#   tools/build-local.sh                # file steps only, prints what it would build
#   tools/build-local.sh --full         # file steps and gradle assembleRelease
#   tools/build-local.sh --check        # file steps, then verify the invariants
#
# Anything this script cannot do (a keystore, the Android SDK, the model downloads) says so
# instead of pretending the build passed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

MODE="files"
case "${1:-}" in
  --full) MODE="full" ;;
  --check) MODE="check" ;;
  "") ;;
  *) echo "unknown argument: $1" >&2; exit 2 ;;
esac

say() { printf '%s\n' "$*"; }
fail() { printf 'FAIL: %s\n' "$*" >&2; exit 1; }

# 1. the offset that keeps every build's versionCode unique
OFF="$(sed -n 's/^nova.versionCodeOffset=//p' gradle.properties)"
[ -n "$OFF" ] || fail "nova.versionCodeOffset is missing from gradle.properties"
# CI passes GITHUB_RUN_NUMBER. Locally the default is the last release tag plus one: `date +%s`
# gave a versionCode in the billions, and every build after it was refused as a downgrade.
if [ -n "${NOVA_RUN_NUMBER:-}" ]; then
  RUN_NUMBER="$NOVA_RUN_NUMBER"
else
  LAST_TAG="$(git describe --tags --match 'nova-*' --abbrev=0 2>/dev/null || true)"
  if [ -n "$LAST_TAG" ]; then
    LAST_NUM="${LAST_TAG##*[!0-9]}"
    RUN_NUMBER=$(( LAST_NUM + 1 ))
    say "run number: $LAST_TAG -> $RUN_NUMBER (pass NOVA_RUN_NUMBER to choose it)"
  else
    RUN_NUMBER=1
    say "run number: no nova-* tag, starting at 1"
  fi
fi
VC=$((RUN_NUMBER + OFF))
say "versionCode will be $VC (run number $RUN_NUMBER + offset $OFF)"

# The substitutions below edit tracked files. CI does this on a throwaway checkout; here the files
# are restored on exit, whatever happens, so running this script never leaves the repo modified.
BACKUP="$(mktemp -d)"
cp app/build.gradle "$BACKUP/app.build.gradle"
cp app/src/main/AndroidManifest.xml "$BACKUP/AndroidManifest.xml"
restore() {
  cp "$BACKUP/app.build.gradle" app/build.gradle 2>/dev/null || true
  cp "$BACKUP/AndroidManifest.xml" app/src/main/AndroidManifest.xml 2>/dev/null || true
  rm -rf "$BACKUP"
}
trap restore EXIT INT TERM

APP_NAME="${NOVA_APP_NAME:-Nova}"
PACKAGE_NAME="${NOVA_PACKAGE:-com.fathyoman.aiagent}"
CONTENT_DIR="${NOVA_CONTENT_DIR:-ai-agent}"

[ -d "$CONTENT_DIR" ] || fail "content dir not found: $CONTENT_DIR"

# 2. the web content
mkdir -p app/src/main/assets/www
cp -r "$CONTENT_DIR/." app/src/main/assets/www/
say "content: $CONTENT_DIR -> app/src/main/assets/www"

# 3. the placeholders. CI substitutes these and nothing else; doing it here too means a local
#    build and a CI build differ in nothing but the signing key.
if [ -f ota/nova-shell.html ] && [ -f "$CONTENT_DIR/index.html" ]; then
  sed "s/__NOVA_VC__/$VC/" ota/nova-shell.html > app/src/main/assets/www/index.html
  say "shell: ota/nova-shell.html -> www/index.html with vc=$VC"
fi
sed -i "s/__APP_NAME__/$APP_NAME/" app/src/main/AndroidManifest.xml
sed -i "s/__PACKAGE_NAME__/$PACKAGE_NAME/" app/build.gradle
sed -i "s/versionCode 1/versionCode $VC/" app/build.gradle
grep -q "versionCode $VC" app/build.gradle || fail "versionCode was not substituted in app/build.gradle"
say "placeholders: app name '$APP_NAME', package '$PACKAGE_NAME', versionCode $VC"

# 4. native pieces. The CI downloads sherpa-onnx v1.12.14 and the TTS model; here we only place
#    what is already in the repo, and say what is missing.
mkdir -p app/src/main/jniLibs app/src/main/assets app/src/main/java/com/k2fsa/sherpa/onnx
for f in native-tts/NativeTts.java native-tts/MicQuiet.java; do
  [ -f "$f" ] && cp "$f" "app/src/main/java/com/builder/htmlapp/$(basename "$f")" && say "native: $f"
done
SO_DIR="${NOVA_SHERPA_SO:-}"
if [ -n "$SO_DIR" ] && [ -d "$SO_DIR" ]; then
  cp "$SO_DIR"/*.so app/src/main/jniLibs/arm64-v8a/ 2>/dev/null || true
  say "native libs: $SO_DIR -> jniLibs/arm64-v8a"
else
  say "native libs: NOVA_SHERPA_SO not set, skipping the .so copy (CI downloads sherpa-onnx v1.12.14)"
fi

# 5. the icon
if [ -f "$CONTENT_DIR/icon.png" ]; then
  mkdir -p app/src/main/res/drawable
  cp "$CONTENT_DIR/icon.png" app/src/main/res/drawable/app_icon.png
  say "icon: $CONTENT_DIR/icon.png"
fi

# 6. the build
if [ "$MODE" = "files" ]; then
  say ""
  say "file steps done. Gradle not run (pass --full to build, --check to verify the invariants)."
  exit 0
fi

if [ "$MODE" = "check" ]; then
  node --test ai-agent/build-invariants.test.mjs
  exit $?
fi

[ -x ./gradlew ] || fail "no ./gradlew in this repo (the wrapper is not committed); CI uses gradle 8.7 from setup-gradle"
if [ -n "${ANDROID_HOME:-}" ] || [ -n "${ANDROID_SDK_ROOT:-}" ]; then
  say "gradle: assembleRelease"
  ./gradlew --no-daemon assembleRelease
  say "APK: app/build/outputs/apk/release/"
else
  fail "ANDROID_HOME is not set, so gradle cannot build the APK here. Run this on a machine with the Android SDK, or in CI."
fi
