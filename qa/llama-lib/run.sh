#!/usr/bin/env bash
# Tests for scripts/verify-llama-lib.sh: the gate has to fail on every way a bad engine can reach
# the APK, not just pass on a good file.
#
#   qa/llama-lib/run.sh
#
# The good input is the binary in the tree; the bad inputs are built here (missing, empty, not an
# ELF, wrong architecture, stale, wrong provenance).
set -u
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
V="$ROOT/scripts/verify-llama-lib.sh"
GOOD="$ROOT/app/src/main/jniLibs/arm64-v8a/libnova_llama.so"
PIN=616c931e4b6ea7dc8d3f59e2e056d056ffcbd8af
TMP=$(mktemp -d) || exit 2
trap 'rm -rf "$TMP"' EXIT
export ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-$(ls -d /tmp/android-ndk-* 2>/dev/null | tail -1)}

pass=0; fail=0
ok()  { echo "PASS: $*"; pass=$((pass+1)); }
bad() { echo "FAIL: $*"; fail=$((fail+1)); }

run() { bash "$V" "$@" > "$TMP/out" 2>&1; echo $?; }

# 1) the real binary passes, with provenance checked against the pin
[ -f "$GOOD" ] || { echo "FAIL: no binary to test with: $GOOD"; exit 1; }
if [ "$(run --so "$GOOD" --pin "$PIN")" = "0" ]; then ok "the shipped binary passes"; else bad "the shipped binary does not pass"; cat "$TMP/out"; fi
grep -q '"jniExports":4' "$TMP/out" && ok "the manifest reports the 4 JNI exports" || bad "manifest has no jniExports"

# 1b) the tree comes from the source archive, not the API with its 60-requests-an-hour quota.
# Run 216 failed the release at this step with "HTTP Error 403: rate limit exceeded", so the source
# is asserted here and not only described in a comment.
grep -q 'source=codeload' "$TMP/out" && ok "the tree is read from the source archive, not the rate-limited API" || bad "the tree is still read from api.github.com (rate limited per IP)"

# 1c) no token anywhere in the check: the repository builds without credentials.
if grep -qiE 'authorization|GITHUB_TOKEN|GH_TOKEN|--token' "$ROOT/scripts/llama-provenance.py"; then
  bad "the provenance check uses a token, but this repository builds without credentials"
else
  ok "the provenance check uses no token"
fi

# 2) missing file
if [ "$(run --so "$TMP/nothing.so" --pin "$PIN")" != "0" ]; then ok "a missing file fails"; else bad "a missing file passed"; fi
grep -q "FAIL: missing" "$TMP/out" && ok "and it says the file is missing" || bad "missing-file message is wrong"

# 3) empty / truncated file
: > "$TMP/empty.so"
if [ "$(run --so "$TMP/empty.so" --pin "$PIN")" != "0" ]; then ok "an empty file fails"; else bad "an empty file passed"; fi

# 4) not an ELF
echo "this is not a shared object" > "$TMP/text.so"
if [ "$(run --so "$TMP/text.so" --pin "$PIN")" != "0" ]; then ok "a non-ELF file fails"; else bad "a non-ELF file passed"; fi
grep -q "not an ELF" "$TMP/out" && ok "and it says so" || bad "non-ELF message is wrong"

# 5) wrong architecture: a well-formed ELF64 header that says x86-64 while the file is asked as arm64
python3 - "$TMP/x86.so" <<'PY'
import struct, sys
# ELF64 header: magic, class=2, data=1, version=1, osabi=0, then e_type=3 (DYN), e_machine=0x3e (x86-64)
h = b'\x7fELF' + bytes([2, 1, 1, 0]) + b'\x00' * 8
h += struct.pack('<HHI', 3, 0x3e, 1)          # type, machine, version
h += struct.pack('<QQQ', 0, 0, 0)             # entry, phoff, shoff
h += struct.pack('<IHHHHHH', 0, 64, 56, 0, 64, 0, 0)
open(sys.argv[1], 'wb').write(h + b'\x00' * 2000000)
PY
if [ "$(run --so "$TMP/x86.so" --pin "$PIN" --no-provenance)" != "0" ]; then ok "an x86-64 file is refused for arm64-v8a"; else bad "an x86-64 file passed as arm64"; fi
grep -q "architecture" "$TMP/out" && ok "and it names the architecture" || bad "architecture message is wrong"

# 6) stale: a good binary older than the build start
touch -d '2020-01-01 00:00:00' "$TMP/old.so" 2>/dev/null || cp "$GOOD" "$TMP/old.so"
cp "$GOOD" "$TMP/old.so"
touch -d '2020-01-01 00:00:00' "$TMP/old.so"
NOW=$(date +%s)
if [ "$(run --so "$TMP/old.so" --pin "$PIN" --since "$NOW")" != "0" ]; then ok "a stale binary fails"; else bad "a stale binary passed"; fi
grep -q "stale" "$TMP/out" && ok "and it says the binary is stale" || bad "stale message is wrong"

# 7) wrong provenance: the real binary against a commit that cannot contain its source paths
if [ "$(run --so "$GOOD" --pin 0000000000000000000000000000000000000000)" != "0" ]; then
  ok "a pin that does not match the binary fails"
else
  bad "a wrong pin passed the provenance check"
fi

echo "---- $pass passed, $fail failed"
[ "$fail" -eq 0 ] || exit 1
echo "ALL OK"
