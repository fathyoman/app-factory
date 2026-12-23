#!/usr/bin/env bash
# لا كوميت إلا وتستاته خضرا.
# الدرس (22 ديسمبر): الكوميت 3f00de5 عدّى وأنا شايف 2 fail في نفس الشيل، فالـCI طلع أحمر.
# من دلوقتي: التستات والـself-map الأول، والكوميت بعديهم.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ $# -lt 1 ]; then echo "usage: scripts/commit-if-green.sh \"رسالة الكوميت\""; exit 2; fi
node scripts/gen-selfmap.mjs >/dev/null
# الملفات المتولّدة بتتحط في نفس الكوميت. من غير السطرين دول، النسخة القديمة اللي كانت متسجّلة
# قبل التوليد هي اللي بتتكوميت، والفحص بيبقى أخضر والـCI بيطلع أحمر (حصل في 35f6c47).
git add ai-agent/selfmap.json SELF.md
if ! node scripts/gen-selfmap.mjs --check >/dev/null 2>&1; then
  echo "FATAL: self-map مش مطابق للكود — شغّل node scripts/gen-selfmap.mjs"; exit 2
fi
if ! node --test $(ls ai-agent/*.test.mjs | grep -v 'diag-states.test.mjs') > /tmp/nv-tests.log 2>&1; then
  echo "FATAL: التستات وقعت — الكوميت اتلغى. آخر ٢٠ سطر:"
  tail -20 /tmp/nv-tests.log
  exit 1
fi
# الشكل اللي node بيطبعه بيتغيّر مع نسخته (# tests/pass/fail مرة، و# skipped/todo/duration_ms مرة).
# من غير `|| true` الـgrep بيرجع 1 و`set -e` بيوقف قبل الكوميت — وده بيخلّي الكوميت يختفي بصمت.
grep -E "^# (tests|pass|fail)" /tmp/nv-tests.log || tail -3 /tmp/nv-tests.log
git commit -m "$1"
