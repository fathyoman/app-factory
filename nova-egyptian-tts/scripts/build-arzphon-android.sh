#!/usr/bin/env bash
# Build the module's own Egyptian eSpeak JNI library. Requires Android NDK + cmake + host cmake/zip.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WORK="${WORK:-/tmp/nova-egyptian-tts-arz}"
SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | tail -1)}
[ -n "${NDK:-}" ] && [ -d "$NDK" ] || { echo "ERROR: set ANDROID_NDK_HOME"; exit 1; }
read -r SRC DATA < <(WORK="$WORK" bash "$HERE/fetch-arz-espeak.sh" | tail -1)
mkdir -p "$HERE/src/main/assets"
bash "$HERE/pack-arz-data.sh" "$DATA" "$HERE/src/main/assets/arz-esp.zip"
for abi in "${@:-arm64-v8a x86_64}"; do
  B="$WORK/$abi"
  mkdir -p "$B"
  cmake -S "$SRC" -B "$B" -DCMAKE_BUILD_TYPE=Release -DUSE_LIBPCAUDIO=OFF -DUSE_LIBSONIC=OFF \
    -DUSE_MBROLA=OFF -DUSE_ASYNC=OFF -DUSE_SPEECHPLAYER=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    -DBUILD_SHARED_LIBS=OFF -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-24
  cmake --build "$B" -j "$(nproc)" --target espeak-ng speechPlayer ucd
  TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
  case "$abi" in arm64-v8a) CXX="$TC/aarch64-linux-android24-clang++";; x86_64) CXX="$TC/x86_64-linux-android24-clang++";; *) echo "Unsupported ABI: $abi"; exit 1;; esac
  OUT="$HERE/src/main/jniLibs/$abi/libarzphon.so"
  mkdir -p "$(dirname "$OUT")"
  "$CXX" -std=c++17 -O2 -fPIC -shared -fvisibility=hidden -static-libstdc++ \
    -Wl,-z,max-page-size=16384 -Wl,--gc-sections -I "$SRC/src/include" \
    -o "$OUT" "$HERE/src/main/cpp/espeak_arz.cpp" "$B/src/libespeak-ng/libespeak-ng.a" \
    "$B/src/speechPlayer/libspeechPlayer.a" "$B/src/ucd-tools/libucd.a" -lm
  "$TC/llvm-strip" --strip-unneeded "$OUT"
  test "$(stat -c %s "$OUT")" -gt 200000
  test "$("$TC/llvm-nm" -D --defined-only "$OUT" | grep -c 'Java_com_nova_egyptian_tts_ArzPhon_')" -ge 2
done
echo "OK: libarzphon.so + arz-esp.zip generated for the requested ABI(s)."
