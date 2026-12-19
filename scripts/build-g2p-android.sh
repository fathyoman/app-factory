#!/usr/bin/env bash
# Builds libnova_g2p.so: the JNI shim that phonemises Arabic through the espeak-ng that is
# already linked inside sherpa-onnx. One small C++ file, no third-party source, no model.
#
#   scripts/build-g2p-android.sh
#
# Needs the Android NDK (ANDROID_NDK_HOME, or a ndk/* under ANDROID_HOME).
set -euo pipefail

SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | tail -1)}
if [ -z "${NDK:-}" ] || [ ! -d "$NDK" ]; then
  echo "ERROR: no Android NDK found (set ANDROID_NDK_HOME)"; exit 1
fi
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
CXX="$TC/aarch64-linux-android24-clang++"
STRIP="$TC/llvm-strip"
NM="$TC/llvm-nm"
echo "ndk: $NDK"

for abi in arm64-v8a x86_64; do
  case "$abi" in
    arm64-v8a) CXX="$TC/aarch64-linux-android24-clang++" ;;
    x86_64)    CXX="$TC/x86_64-linux-android24-clang++" ;;
  esac
  out="app/src/main/jniLibs/$abi/libnova_g2p.so"
  mkdir -p "app/src/main/jniLibs/$abi"
  "$CXX" -std=c++17 -O2 -fPIC -shared -fvisibility=hidden \
    -o "$out" native-tts/espeak_phon.cpp -ldl || { echo "ERROR: $abi build failed"; exit 1; }
  if [ -x "$STRIP" ]; then "$STRIP" --strip-unneeded "$out"; fi
  size=$(stat -c %s "$out")
  jni=$("$NM" -D --defined-only "$out" | grep -c "Java_com_builder_htmlapp_NativeG2P_" || true)
  echo "--- $abi: $size bytes, exported JNI entry points: $jni"
  if [ "$size" -lt 4000 ]; then echo "ERROR: $abi libnova_g2p.so is too small"; exit 1; fi
  if [ "$jni" -lt 2 ]; then echo "ERROR: $abi is missing the JNI entry points"; exit 1; fi
done
echo "OK: libnova_g2p.so built for arm64-v8a and x86_64"
