#!/usr/bin/env bash
# فحص العزل: إيه اللي اتغيّر في الصفحة بين حزمة منشورة وصفحة الريبو — ولازم كله يبقى في نطاق الإصلاح.
# الاستخدام: scripts/bundle-scope-check.sh path/to/bundle.zip [ai-agent/index.html]
set -euo pipefail
ZIP="${1:?usage: bundle-scope-check.sh <bundle.zip> [page.html]}"
PAGE="${2:-ai-agent/index.html}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
unzip -o -q "$ZIP" -d "$TMP"
SHIPPED="$(ls "$TMP"/*.html | head -1)"
[ -n "$SHIPPED" ] || { echo "FATAL: مفيش صفحة في الحزمة"; exit 2; }
python3 - "$SHIPPED" "$TMP/shipped.html" <<'PY'
import re, sys
src = open(sys.argv[1], encoding='utf-8').read()
src = re.sub(r'^<!--NOVA-BUILD vc=\d+-->\n', '', src)
src = re.sub(r'<!--NOVA-OTA \{[^}]*\}-->\n?', '', src)
open(sys.argv[2], 'w', encoding='utf-8').write(src)
PY
python3 - "$PAGE" "$TMP/repo.html" <<'PY'
import re, sys
src = open(sys.argv[1], encoding='utf-8').read()
src = re.sub(r'^<!--NOVA-BUILD vc=\d+-->\n', '', src)
open(sys.argv[2], 'w', encoding='utf-8').write(src)
PY
echo "== الفروق بين الحزمة المنشورة وصفحة الريبو:"
if diff -q "$TMP/shipped.html" "$TMP/repo.html" >/dev/null; then
  echo "مفيش فروق."
else
  diff -u "$TMP/shipped.html" "$TMP/repo.html" | grep -E '^[+-]' | grep -vE '^(\+\+\+|---)' | cut -c1-160
  echo
  echo "راجع كل سطر فوق: لو أي حاجة بره نطاق الإصلاح، مت publishش."
fi
