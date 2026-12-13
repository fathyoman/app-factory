#!/usr/bin/env bash
# Builds the llama.cpp shared libraries Nova ships, for each ABI in $ABIS:
#   libnova_llama.so               the JNI shim (app/src/main/cpp-llama/llama_jni.c)
#   libllama.so libggml.so libggml-base.so
#   libggml-cpu-android_armv8*.so  one CPU kernel set per Arm generation (arm64, GGML_CPU_ALL_VARIANTS)
#   libggml-vulkan.so              the GPU backend, loaded only when the app allows the GPU
#   libc++_shared.so               copied from the NDK
# llama.cpp is cloned at the scout-pinned commit; nothing is committed and no model is stored here.
#
# NOVA_VULKAN=OFF builds the old CPU-only library for comparison (single libggml-cpu.so, no Vulkan).
set -euo pipefail

PIN=616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af
SRC=${LLAMA_SRC:-/tmp/llama.cpp}
SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | tail -1)}
VULKAN=${NOVA_VULKAN:-ON}
ABIS=${ABIS:-"arm64-v8a x86_64"}

echo "llama.cpp pin: $PIN"
echo "ndk: $NDK"
echo "vulkan: $VULKAN"

case "$(uname -s)" in
  Darwin) NDK_HOST=darwin-x86_64 ;;
  *)      NDK_HOST=linux-x86_64 ;;
esac
TOOLS="$NDK/toolchains/llvm/prebuilt/$NDK_HOST/bin"
STRIP="$TOOLS/llvm-strip"
READELF="$TOOLS/llvm-readelf"

if [ ! -d "$SRC/.git" ]; then
  git clone --filter=blob:none https://github.com/ggml-org/llama.cpp "$SRC"
fi
git -C "$SRC" checkout -q "$PIN"
echo "checked out: $(git -C "$SRC" rev-parse HEAD)"
head -2 "$SRC/LICENSE"

for abi in $ABIS; do
  # android-28, not the app minSdk 21: the Vulkan backend module needs vkGetPhysicalDeviceFeatures2,
  # which libvulkan.so only exports from API 28. The library the app loads first (libnova_llama.so)
  # never links libvulkan, so a device below 9 still loads it and runs on the CPU; only
  # libggml-vulkan.so fails to dlopen and the shim falls back.
  cmake -S app/src/main/cpp-llama -B "/tmp/lnb-$abi" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR="$SRC" -DNOVA_VULKAN="$VULKAN" \
    > "/tmp/lnc-$abi.log" 2>&1 || { echo "cmake $abi failed"; tail -40 "/tmp/lnc-$abi.log"; exit 1; }
  cmake --build "/tmp/lnb-$abi" -j4 > "/tmp/lnb-$abi.log" 2>&1 \
    || { echo "build $abi failed"; grep -E 'error|Error' "/tmp/lnb-$abi.log" | head -20; tail -20 "/tmp/lnb-$abi.log"; exit 1; }

  # JNI_OUT lets CI build into a staging directory and copy into jniLibs only after the whole
  # build succeeded, so a half-built tree can never be packaged as if it were fresh.
  dest="${JNI_OUT:-app/src/main/jniLibs}/$abi"
  rm -rf "$dest"
  mkdir -p "$dest"
  # Every module the JNI shim may dlopen, plus the shared llama/ggml libraries it links against.
  find "/tmp/lnb-$abi" -maxdepth 3 -name '*.so' -exec cp {} "$dest/" \;
  # The NDK keeps libc++_shared.so under the target triple (aarch64-linux-android), never under
  # the ABI name (arm64-v8a); the copy used to fail there and take the whole native step with it.
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android ;;
    armeabi-v7a) triple=armv7a-linux-androideabi ;;
    x86_64)      triple=x86_64-linux-android ;;
    x86)         triple=i686-linux-android ;;
    *)           triple="$abi" ;;
  esac
  syslib="$NDK/toolchains/llvm/prebuilt/$NDK_HOST/sysroot/usr/lib/$triple"
  cxx=""
  for cand in "$syslib/libc++_shared.so" "$syslib"/2*/libc++_shared.so; do
    if [ -f "$cand" ]; then cxx="$cand"; break; fi
  done
  if [ -z "$cxx" ]; then
    echo "libc++_shared.so not found under $syslib"
    ls "$syslib" 2>/dev/null | head -20
    exit 1
  fi
  cp "$cxx" "$dest/"

  for so in "$dest"/*.so; do
    if [ -x "$STRIP" ]; then "$STRIP" --strip-unneeded "$so"; else echo "WARN: llvm-strip not found, $so left unstripped"; fi
  done
  vulkan=no; [ -f "$dest/libggml-vulkan.so" ] && vulkan=yes
  echo "nova-libs $abi jni=$(sha256sum "$dest/libnova_llama.so" | cut -d" " -f1) vulkan=$vulkan"

  echo "--- $abi"
  ls -l "$dest" | awk 'NR>1 {printf "    %10d  %s\n", $5, $9}'

  # libnova_llama.so links the shared llama/ggml libraries: its llama_* symbols are meant to be
  # undefined here and resolved from libllama.so at load time, so check the DT_NEEDED list instead.
  need=$("$READELF" -d "$dest/libnova_llama.so" | grep NEEDED | grep -cE 'libllama\.so|libggml\.so' || true)
  size=$(stat -c %s "$dest/libnova_llama.so" 2>/dev/null || stat -f %z "$dest/libnova_llama.so")
  echo "    libnova_llama.so $size bytes, DT_NEEDED on libllama/libggml: $need"
  if [ "$size" -lt 50000 ]; then echo "ERROR: $abi libnova_llama.so is too small"; exit 1; fi
  if [ "$need" -lt 2 ]; then echo "ERROR: $abi libnova_llama.so does not link the shared llama/ggml libraries"; exit 1; fi

  if [ "$VULKAN" = "ON" ] && [ "$abi" = "arm64-v8a" ]; then
    # llama_jni.c hardcodes these module names (load order best first). A llama.cpp that renames
    # a variant must fail here, not at runtime on the phone.
    for mod in libggml-vulkan.so libggml-cpu-android_armv8.0_1.so libggml-cpu-android_armv8.2_1.so \
               libggml-cpu-android_armv8.2_2.so libggml-cpu-android_armv8.6_1.so; do
      if [ ! -f "$dest/$mod" ]; then echo "ERROR: $abi is missing $mod (llama_jni.c loads it by name)"; exit 1; fi
    done
    vk=$("$READELF" -d "$dest/libggml-vulkan.so" | grep -c NEEDED || true)
    echo "    libggml-vulkan.so present, DT_NEEDED entries: $vk"
  fi
done

# Free the multi-GB clone and build trees; the emulator step needs the disk for the AVD.
df -h / | tail -1
rm -rf "$SRC" /tmp/lnb-* /tmp/lnc-*.log
df -h / | tail -1
# Libraries are stripped; run by build-debug.yml before the APK build.
