# libnova_llama.so — the on-device engine

**The release build now builds this file from the pinned source** (`build-native.yml`, step
"On-device llama engine"), and fails the build unless the result passes `scripts/verify-llama-lib.sh`
and the APK carries the same bytes. The copy in this folder is a convenience for local builds and
tests; it is no longer the source of truth for what ships.

The release ships **arm64-v8a only**. There is no x86_64 engine in the APK, so emulators and x86
devices have no on-device model and fall back to the network or the phone's own path.

- file: `arm64-v8a/libnova_llama.so`
- bytes: 5,084,648 (stripped with `llvm-strip --strip-unneeded`)
- sha256: `b1c1bf8e312641e1e83f766f2036d1d69adad9ebdb1a71d4ba34701cd95035a5`
- llama.cpp pin: `616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af`
- NDK: r27c (`android-ndk-r27c`), toolchain `build/cmake/android.toolchain.cmake`
- ABI: arm64-v8a only, `ANDROID_PLATFORM=android-24`, `CMAKE_BUILD_TYPE=Release`
- LOAD segment alignment: `0x4000` (16 KB, required by Android 15 on 16 KB-page devices)

## The gate

`scripts/verify-llama-lib.sh` refuses a file that is missing, too small, not an ELF, the wrong
architecture, not 16 KB aligned, carrying unresolved llama/ggml symbols, missing a JNI export, older
than the build that asked for it, or built from a tree that does not match the pin. The last one is
`scripts/llama-provenance.py`: every `/tmp/llama.cpp/...` path baked into the binary must exist at the
pinned commit. `qa/llama-lib/run.sh` exercises every failure mode.

## How it was built

```sh
curl -L -o /tmp/llama.tar.gz \
  https://github.com/ggml-org/llama.cpp/archive/616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af.tar.gz
mkdir -p /tmp/llama.cpp && tar xzf /tmp/llama.tar.gz -C /tmp/llama.cpp --strip-components=1

NDK=/path/to/android-ndk-r27c
cmake -S app/src/main/cpp-llama -B /tmp/lnb-arm64-v8a \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 \
  -DCMAKE_BUILD_TYPE=Release -DLLAMA_DIR=/tmp/llama.cpp
cmake --build /tmp/lnb-arm64-v8a -j8 --target nova_llama
cp /tmp/lnb-arm64-v8a/libnova_llama.so app/src/main/jniLibs/arm64-v8a/
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
  app/src/main/jniLibs/arm64-v8a/libnova_llama.so
```

A tarball at the pin is used instead of `scripts/build-llama-android.sh`'s `git clone` because the
sandbox refuses to add a git remote. The cmake flags are the script's, unchanged.

## Why `llama_jni.c` no longer sets `use_mmap` / `use_mlock`

At this pin those fields are gone from `llama_model_params`; loading is `enum llama_load_mode`
and mlock is a capability query. The shim sets `mp.load_mode = LLAMA_LOAD_MODE_MMAP`, which keeps
the intent: file-backed and evictable, never copied into anonymous memory, never mlock.

## Checks before trusting this file

```sh
llvm-readelf -l libnova_llama.so | awk '/LOAD/{print $NF}' | sort -u   # expect 0x4000
nm -D --undefined-only libnova_llama.so | grep -cE ' (llama_|ggml_)'    # expect 0
nm -D --defined-only  libnova_llama.so | grep -c Java_com_builder_htmlapp  # expect 4
scripts/verify-llama-lib.sh --so libnova_llama.so --pin 616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af
```
