#!/usr/bin/env bash
# Nova Desktop Agent - start/stop/status helper for Linux.
set -euo pipefail
cd "$(dirname "$0")"
exec node ./nova-desktop.mjs "${1:-start}" "${@:2}"
