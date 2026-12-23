#!/usr/bin/env sh
# Nova Desktop Agent - run / stop / status helper for Linux.
set -eu
cd "$(dirname "$0")"
PY=""
for candidate in python3 python; do
  if command -v "$candidate" >/dev/null 2>&1; then PY="$candidate"; break; fi
done
if [ -z "$PY" ]; then
  echo "محتاج Python 3 على الجهاز (python3). ثبّته: sudo apt install python3"
  exit 1
fi
exec "$PY" ./nova_desktop.py "${1:-start}" "${2:-}"
