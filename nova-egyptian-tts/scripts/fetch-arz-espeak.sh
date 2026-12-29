#!/usr/bin/env bash
# The pinned espeak-ng fork, on disk, with its data compiled for the host.
#
#   scripts/fetch-arz-espeak.sh            -> prints one line: "<source dir> <espeak-ng-data dir>"
#
# One place for the pin: the sha256 below, checked before anything is extracted, and used by both the
# Android build and the desktop proof. The tar has no top folder, so it is extracted as-is; doing
# otherwise once made the source look incomplete.
set -euo pipefail
TAR_SHA=d6d1c6444acd0263b2aebcebf87fe516e3a8708fed012af8607ecb8044e9030f
TAR_URL=https://huggingface.co/oddadmix/tiny-voca-neural-egyptian-code-switching/resolve/608ae27657690b44f18559a44f68b743e7c5604e/espeak-ng-arz.tar.gz
WORK=${WORK:-/tmp/arzphon-build}
SRC=${ESPEAK_SRC:-$WORK/src}
TAR=${ESPEAK_TAR:-$WORK/espeak-ng-arz.tar.gz}
DATA=$WORK/host/espeak-ng-data

if [ ! -d "$SRC/src/libespeak-ng" ]; then
  if [ ! -f "$TAR" ]; then
    echo "fetching the pinned tar" >&2
    mkdir -p "$(dirname "$TAR")"
    curl -fL --retry 6 --retry-delay 5 --retry-all-errors -o "$TAR" "$TAR_URL"
  fi
  GOT=$(sha256sum "$TAR" | cut -d' ' -f1)
  if [ "$GOT" != "$TAR_SHA" ]; then
    echo "ERROR: espeak-ng-arz.tar.gz sha256 is $GOT, expected $TAR_SHA" >&2; exit 1
  fi
  echo "tar sha256 ok: $GOT" >&2
  mkdir -p "$SRC"
  tar xzf "$TAR" -C "$SRC"
fi
[ -f "$SRC/CMakeLists.txt" ] || { echo "ERROR: $SRC has no CMakeLists.txt" >&2; exit 1; }

if [ ! -f "$DATA/arz_dict" ]; then
  echo "building the host data (compiled data is architecture independent)" >&2
  cmake -S "$SRC" -B "$WORK/host" -DCMAKE_BUILD_TYPE=Release \
    -DUSE_LIBPCAUDIO=OFF -DUSE_LIBSONIC=OFF -DUSE_MBROLA=OFF -DUSE_ASYNC=OFF \
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF \
    -DCMAKE_INSTALL_PREFIX="$WORK/host-install" > "$WORK/host-configure.log" 2>&1
  cmake --build "$WORK/host" -j "$(nproc)" --target espeak-ng-bin > "$WORK/host-build.log" 2>&1
  cmake --build "$WORK/host" --target data >> "$WORK/host-build.log" 2>&1
  cmake --build "$WORK/host" -j "$(nproc)" --target espeak-ng speechPlayer ucd >> "$WORK/host-build.log" 2>&1
fi
[ -f "$DATA/arz_dict" ] || { echo "ERROR: the host data has no arz_dict" >&2; exit 1; }
echo "$SRC $DATA"
