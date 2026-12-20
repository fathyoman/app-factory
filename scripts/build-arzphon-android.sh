#!/usr/bin/env bash
# Builds libarzphon.so: the Egyptian voice's phonemiser, from the espeak-ng fork that has the arz
# voice, linked statically into one small shared library per ABI.
#
#   scripts/build-arzphon-android.sh [abi ...]        (default: arm64-v8a x86_64)
#
# The source is a pinned tar, checked by sha256 before anything is extracted. It has no top folder:
# extracting it with --strip-components is what made it look incomplete once, so it is not done here.
#
# The espeak-ng-data it needs is built on the host (the compiled data is architecture independent)
# and is packed separately by scripts/pack-arz-data.sh.
#
# Needs the Android NDK (ANDROID_NDK_HOME, or an ndk/* under ANDROID_HOME).
set -euo pipefail

WORK=${WORK:-/tmp/arzphon-build}

ABIS=("$@")
if [ ${#ABIS[@]} -eq 0 ]; then ABIS=(arm64-v8a x86_64); fi

SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | tail -1)}
if [ -z "${NDK:-}" ] || [ ! -d "$NDK" ]; then
  echo "ERROR: no Android NDK found (set ANDROID_NDK_HOME)"; exit 1
fi
echo "ndk: $NDK"

# source and data, from the one script that holds the pin
read -r SRC DATA <<< "$(bash scripts/fetch-arz-espeak.sh | tail -1)"
echo "source: $SRC"
echo "data: $(du -sh "$DATA" | cut -f1)"

CMAKE_COMMON=(-DCMAKE_BUILD_TYPE=Release -DUSE_LIBPCAUDIO=OFF -DUSE_LIBSONIC=OFF
              -DUSE_MBROLA=OFF -DUSE_ASYNC=OFF -DUSE_SPEECHPLAYER=OFF
              -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF)

# ── one shared library per ABI ────────────────────────────────────────────────
for abi in "${ABIS[@]}"; do
  B=$WORK/$abi
  if [ ! -f "$B/src/libespeak-ng/libespeak-ng.a" ]; then
    cmake -S "$SRC" -B "$B" "${CMAKE_COMMON[@]}" \
      -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
      -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-24 > "$B-configure.log" 2>&1
    cmake --build "$B" -j "$(nproc)" --target espeak-ng speechPlayer ucd > "$B-build.log" 2>&1
  fi
  TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
  case "$abi" in
    arm64-v8a) CXX="$TC/aarch64-linux-android24-clang++" ;;
    x86_64)    CXX="$TC/x86_64-linux-android24-clang++" ;;
    *) echo "ERROR: unsupported abi $abi"; exit 1 ;;
  esac
  out="app/src/main/jniLibs/$abi/libarzphon.so"
  mkdir -p "app/src/main/jniLibs/$abi"
  # -static-libstdc++: the APK does not ship libc++_shared.so, so a NEEDED entry for it would make
  # System.loadLibrary fail on the phone with a message that says nothing about the cause.
  "$CXX" -std=c++17 -O2 -fPIC -shared -fvisibility=hidden -static-libstdc++ \
    -Wl,-z,max-page-size=16384 -Wl,--gc-sections \
    -I "$SRC/src/include" \
    -o "$out" native-tts/espeak_arz.cpp \
    "$B/src/libespeak-ng/libespeak-ng.a" "$B/src/speechPlayer/libspeechPlayer.a" \
    "$B/src/ucd-tools/libucd.a" -lm -Wl,-z,max-page-size=16384 \
    || { echo "ERROR: $abi link failed"; exit 1; }
  "$TC/llvm-strip" --strip-unneeded "$out"
  size=$(stat -c %s "$out")
  jni=$("$TC/llvm-nm" -D --defined-only "$out" | grep -c "Java_com_builder_htmlapp_ArzPhon_" || true)
  undef=$("$TC/llvm-nm" -D -u "$out" | grep -c -E "espeak_|speechPlayer_" || true)
  echo "--- $abi: $size bytes, JNI entry points: $jni, undefined espeak symbols: $undef"
  if [ "$size" -lt 200000 ]; then echo "ERROR: $abi libarzphon.so is too small ($size)"; exit 1; fi
  if [ "$jni" -lt 2 ]; then echo "ERROR: $abi is missing the JNI entry points"; exit 1; fi
  if [ "$undef" -ne 0 ]; then echo "ERROR: $abi leaves espeak symbols undefined"; exit 1; fi
  if "$TC/llvm-readelf" -d "$out" | grep -q "libc++_shared"; then
    echo "ERROR: $abi needs libc++_shared.so, which the APK does not carry"; exit 1
  fi
done
echo "OK: libarzphon.so built for: ${ABIS[*]}"
