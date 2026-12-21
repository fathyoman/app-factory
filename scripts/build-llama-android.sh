#!/usr/bin/env bash
# Builds libnova_llama.so (JNI shim + llama.cpp + ggml) for the ABIs Nova ships.
# llama.cpp is cloned at the scout-pinned commit; nothing is committed and no model is stored here.
set -euo pipefail

PIN=616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af
SRC=${LLAMA_SRC:-/tmp/llama.cpp}
SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | tail -1)}

echo "llama.cpp pin: $PIN"
echo "ndk: $NDK"

if [ ! -d "$SRC/.git" ]; then
  git clone --filter=blob:none https://github.com/ggml-org/llama.cpp "$SRC"
fi
git -C "$SRC" checkout -q "$PIN"
echo "checked out: $(git -C "$SRC" rev-parse HEAD)"
head -2 "$SRC/LICENSE"

# The release ships arm64-v8a only; the debug workflow asks for x86_64 as well for the emulator.
ABIS=${ABIS:-"arm64-v8a x86_64"}
echo "abis: $ABIS"
for abi in $ABIS; do
  cmake -S app/src/main/cpp-llama -B "/tmp/lnb-$abi" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-24 \
    -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR="$SRC" \
    -DCMAKE_SHARED_LINKER_FLAGS="${NOVA_SHARED_LDFLAGS:-}" \
    > "/tmp/lnc-$abi.log" 2>&1 || { echo "cmake $abi failed"; tail -30 "/tmp/lnc-$abi.log"; exit 1; }
  cmake --build "/tmp/lnb-$abi" -j4 --target nova_llama > "/tmp/lnb-$abi.log" 2>&1 \
    || { echo "build $abi failed"; grep -E 'error|Error' "/tmp/lnb-$abi.log" | head -20; tail -15 "/tmp/lnb-$abi.log"; exit 1; }
  mkdir -p "app/src/main/jniLibs/$abi"
  cp "/tmp/lnb-$abi/libnova_llama.so" "app/src/main/jniLibs/$abi/"
  so="app/src/main/jniLibs/$abi/libnova_llama.so"
  STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
  if [ -x "$STRIP" ]; then "$STRIP" --strip-unneeded "$so"; else echo "WARN: llvm-strip not found, library left unstripped"; fi
  size=$(stat -c %s "$so")
  und=$(nm -D --undefined-only "$so" 2>/dev/null | grep -cE ' (llama_|ggml_)' || true)
  exp=$(nm -D --defined-only "$so" 2>/dev/null | grep -cE ' (llama_|ggml_)' || true)
  echo "--- $abi: $size bytes, unresolved llama/ggml symbols: $und, exported llama/ggml symbols: $exp"
  if [ "$size" -lt 1000000 ]; then echo "ERROR: $abi libnova_llama.so is too small, llama is not linked in"; exit 1; fi
  if [ "$und" -ne 0 ]; then echo "ERROR: $abi has unresolved llama/ggml symbols"; exit 1; fi
done
# Free the multi-GB clone and build trees; the emulator step needs the disk for the AVD.
df -h / | tail -1
for abi in $ABIS; do rm -rf "/tmp/lnb-$abi" "/tmp/lnc-$abi.log"; done
rm -rf "$SRC"
df -h / | tail -1
# Libraries are stripped; run by build-debug.yml before the APK build.
