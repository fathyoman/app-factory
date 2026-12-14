#!/usr/bin/env bash
# Desktop checks for native-tts/NativeTts.java. No phone, no Android SDK, no sherpa runtime:
# the stubs in ./stub stand in for the platform and the engine, and only the counters are real.
#
#   qa/native-tts-check/run.sh [repo-root]
#   qa/native-tts-check/run.sh [repo-root] /path/to/sherpa-onnx-supertonic-3-tts-int8-*.tar.bz2
#
# The second form also unpacks a real voice package with the same reader the app uses and checks
# every file against the pins in NativeTts. Needs javac + java 17 or newer on PATH, or JAVAC/JAVA set.
set -u
ROOT=${1:-$(cd "$(dirname "$0")/../.." && pwd)}
PKG=${2:-}
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
OUT=$(mktemp -d) || exit 2
FIX=$(mktemp) || exit 2
trap 'rm -rf "$OUT" "$FIX"' EXIT

# A small bz2 tar for the reader: a directory, a file, a name that only fits in the ustar prefix
# field, and an entry that tries to climb out of the staging directory.
python3 - "$FIX" <<'PY' || exit 2
import bz2, sys

def hdr(name, size, typeflag=b'0', prefix=b''):
    h = bytearray(512)
    h[0:len(name)] = name
    h[100:108] = b'0000644\x00'
    h[108:116] = b'0000000\x00'
    h[116:124] = b'0000000\x00'
    h[124:136] = ('%011o' % size).encode() + b'\x00'
    h[136:148] = b'00000000000\x00'
    h[148:156] = b' ' * 8
    h[156:157] = typeflag
    h[257:263] = b'ustar\x00'
    h[263:265] = b'00'
    if prefix:
        h[345:345 + len(prefix)] = prefix
    chk = sum(h) & 0o777777
    h[148:156] = ('%06o' % chk).encode() + b'\x00 '
    return bytes(h)

def entry(name, data, typeflag=b'0', prefix=b''):
    return hdr(name, len(data), typeflag, prefix) + data + b'\x00' * ((512 - len(data) % 512) % 512)

tar = entry(b'pkg/', b'', b'5')
tar += entry(b'pkg/hello.txt', b'hello\n')
tar += entry(b'deep.txt', b'nested\n', b'0', b'pkg/' + b'x' * 80)
tar += entry(b'../escape.txt', b'evil\n')
tar += b'\x00' * 1024
open(sys.argv[1], 'wb').write(bz2.compress(tar))
PY

$JAVAC -nowarn -encoding UTF-8 -d "$OUT" \
    $(find "$ROOT/native-tts/third_party/java" -name '*.java') \
    $(find "$ROOT/qa/native-tts-check/stub" -name '*.java') \
    "$ROOT/native-tts/NativeTts.java" \
    $(find "$ROOT/qa/native-tts-check/src" -name '*.java') || {
  echo "FAIL: the tree did not compile against the stubs"; exit 1; }

$JAVA -cp "$OUT" com.builder.htmlapp.NativeTtsCheck "$FIX" || exit 1

if [ -n "$PKG" ]; then
  $JAVA -cp "$OUT" com.builder.htmlapp.PackageCheck "$PKG" || exit 1
fi
