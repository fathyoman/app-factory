#!/usr/bin/env bash
# Verify a built libnova_llama.so before it is allowed into an APK.
#
# The release APK used to ship a committed binary that no release step had built, so "the engine is
# in the APK" was true while "the engine matches the pinned source" was unproven. This script is the
# gate. It fails on a missing, empty, wrong-architecture, stale, or non-matching file, and prints a
# manifest line so the build log carries the provenance of what shipped.
#
#   scripts/verify-llama-lib.sh --so PATH [--pin SHA] [--since EPOCH] [--abi arm64-v8a] [--no-provenance]
#
# Exit 0 only when every check passes; each failure prints one line starting with FAIL:.
set -u

SO=""
PIN=""
SINCE=""
ABI="arm64-v8a"
PROVENANCE=1
MIN_SIZE=${MIN_SIZE:-1000000}
# 6: nativeThreadReport added with the decode/batch thread split (#204)
JNI_EXPORTS=${JNI_EXPORTS:-6}
HERE=$(cd "$(dirname "$0")" && pwd)

while [ $# -gt 0 ]; do
  case "$1" in
    --so) SO=$2; shift 2 ;;
    --pin) PIN=$2; shift 2 ;;
    --since) SINCE=$2; shift 2 ;;
    --abi) ABI=$2; shift 2 ;;
    --no-provenance) PROVENANCE=0; shift ;;
    *) echo "unknown argument: $1"; exit 2 ;;
  esac
done

[ -n "$SO" ] || { echo "FAIL: no --so given"; exit 2; }

NDK_BIN=""
for cand in "${ANDROID_NDK_HOME:-}/toolchains/llvm/prebuilt/linux-x86_64/bin" \
            "${ANDROID_NDK_ROOT:-}/toolchains/llvm/prebuilt/linux-x86_64/bin" \
            $(ls -d "${ANDROID_HOME:-/usr/local/lib/android/sdk}"/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin 2>/dev/null | tail -1); do
  [ -d "$cand" ] && { NDK_BIN=$cand; break; }
done
pick() { if [ -n "$NDK_BIN" ] && [ -x "$NDK_BIN/$1" ]; then echo "$NDK_BIN/$1"; else echo "$2"; fi; }
READELF=$(pick llvm-readelf readelf)
NM=$(pick llvm-nm nm)
STRINGS=$(pick llvm-strings strings)

fail=0
bad() { echo "FAIL: $*"; fail=1; }

if [ ! -f "$SO" ]; then
  bad "missing: $SO"
  echo "RESULT: FAILED"
  exit 1
fi
size=$(stat -c %s "$SO")
[ "$size" -ge "$MIN_SIZE" ] || bad "too small ($size bytes, expected at least $MIN_SIZE): llama is not linked in"

if ! head -c 4 "$SO" | od -An -tx1 | tr -d ' \n' | grep -q '^7f454c46$'; then
  bad "not an ELF file"
else
  machine=$($READELF -h "$SO" 2>/dev/null | sed -n 's/.*Machine:[[:space:]]*//p' | head -1)
  case "$ABI:$machine" in
    arm64-v8a:AArch64*) : ;;
    x86_64:Advanced\ Micro\ Devices\ X86-64) : ;;
    *) bad "architecture is '$machine', expected $ABI" ;;
  esac
  aligns=$($READELF -l "$SO" 2>/dev/null | awk '/LOAD/{print $NF}' | sort -u | tr '\n' ' ')
  case "$aligns" in
    *0x4000*) : ;;
    *) bad "LOAD segments are not 16 KB aligned (got: $aligns)" ;;
  esac
fi

und=$($NM -D --undefined-only "$SO" 2>/dev/null | grep -cE ' (llama_|ggml_)')
[ "$und" -eq 0 ] || bad "$und unresolved llama/ggml symbols"

jni=$($NM -D --defined-only "$SO" 2>/dev/null | grep -c 'Java_com_builder_htmlapp_engine_LlamaNative_')
[ "$jni" -eq "$JNI_EXPORTS" ] || bad "$jni JNI exports, expected $JNI_EXPORTS"

if [ -n "$SINCE" ]; then
  mtime=$(stat -c %Y "$SO")
  [ "$mtime" -ge "$SINCE" ] || bad "file is older than this build (mtime $mtime < $SINCE): a stale binary was left in jniLibs"
fi

if [ "$PROVENANCE" = "1" ]; then
  if [ -z "$PIN" ]; then
    bad "no --pin given: provenance cannot be checked"
  else
    prov=$(python3 "$HERE/llama-provenance.py" "$SO" "$PIN" "$STRINGS" 2>&1)
    case "$prov" in
      OK*) echo "OK: ${prov#OK } llama.cpp source paths all exist at $PIN" ;;
      MISMATCH*) bad "provenance: $prov (the binary came from a different tree)" ;;
      *) bad "provenance check could not run: $prov" ;;
    esac
  fi
fi

if [ "$fail" -ne 0 ]; then
  echo "RESULT: FAILED"
  exit 1
fi

sha=$(sha256sum "$SO" | cut -d' ' -f1)
buildid=$($READELF -n "$SO" 2>/dev/null | sed -n 's/.*Build ID:[[:space:]]*//p' | head -1)
echo "OK: $SO"
echo "MANIFEST {\"so\":\"$SO\",\"abi\":\"$ABI\",\"bytes\":$size,\"sha256\":\"$sha\",\"buildId\":\"$buildid\",\"pin\":\"$PIN\",\"jniExports\":$jni,\"undefinedLlama\":$und}"
echo "RESULT: PASSED"
