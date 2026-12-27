#!/usr/bin/env bash
# يثبت pre-push hook بيشغّل scripts/push-barrier.mjs قبل ما الدفعة تطلع.
# السبب: الحاجز اللي في الـCI بعدي — بيشتغل بعد ما الكوميت بقى على main، فأسوأ حاجة يعملها
# يعلّي الصوت. الـhook بيخلي نفس الفحص قبلي، والـCI يفضل شبكة أمان تحته.
# الملف نفسه متسجّل في .githooks/pre-push — السكربت ده بيثبّته بس، مش بيكتبه من جديد.
# التشغيل مرة واحدة في النسخة: bash scripts/install-hooks.sh
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

if [ ! -f .githooks/pre-push ]; then
  echo "مش لاقي .githooks/pre-push — الفرع مش ساحب الملف. اعمل pull الأول."
  exit 1
fi
chmod +x .githooks/pre-push

if [ -f .git/hooks/pre-push ]; then
  echo "تحذير: فيه .git/hooks/pre-push موجود — مش هلمسه. الحاجز بيشتغل من .githooks عن طريق core.hooksPath."
fi

git config core.hooksPath .githooks
echo "تمام: core.hooksPath = .githooks · الـhook جاهز ويشتغل قبل كل دفع."
echo "التوكن: GITHUB_TOKEN، أو gh auth login — الـhook بيقرا gh لوحده."
# البيئة ممكن تفرض -c core.hooksPath=/dev/null على سطر الأوامر، وأي -c بعده بيكسب.
# السطر ده بيرجّع المسار الأمين من غير ما تلمس أي إعداد:
echo "لو الـhook ماشتغلش (بيئة بتفرض core.hooksPath=/dev/null)، ادفع بالشكل ده:"
echo "  git -c core.hooksPath=.githooks push origin HEAD"
