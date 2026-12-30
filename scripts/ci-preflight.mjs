#!/usr/bin/env node
/* الفحوصات الرخيصة اللي الـCI بيشغّلها، في أمر واحد، بنفس الترتيب.
 *
 * السبب (٣٠ ديسمبر): خطوتين في ci-test وقعوا في يوم واحد — «Self-map matches the code» ونداء
 * بوابة الحارس — وكل مرة كانت وقفة كاملة بعد ما الشغل خلص. الملفات دي مشتقة من الكود،
 * فالمفروض تتشغّل قبل الدفع، مش بعد ما الـCI يقولها.
 *
 * اللي بيتشغّل: نفس الأوامر اللي في .github/workflows/ci-test.yml، مش نسخة تانية منها.
 * الأول اللي بيفشل بيوقف الباقي، وبيطبع الأمر اللي تقدر تشغّله لوحده.
 *
 *   node scripts/ci-preflight.mjs
 *   node scripts/ci-preflight.mjs --list      # يعرض الأوامر وبس
 */
import { execFileSync } from 'node:child_process';

const CHECKS = [
  {
    name: 'self-map مطابق للكود',
    why: 'تعديل في الصفحة من غير gen-selfmap بيسقّط خطوة الـCI',
    fix: 'node scripts/gen-selfmap.mjs ثم ادفع ai-agent/selfmap.json و SELF.md مع التعديل',
    cmd: ['node', ['scripts/gen-selfmap.mjs', '--check']]
  },
  {
    name: 'الفحص الثابت',
    why: 'اسم بلا تعريف، وسائط غلط، ملف بلا مستدعي',
    fix: 'صلّح اللي الخطوة طبعته',
    cmd: ['node', ['scripts/static-check.mjs', '.']]
  },
  {
    name: 'جرد مداخل التنزيل',
    why: 'مدخل تنزيل جديد مش في الجرد',
    fix: 'ضيف المدخل في الجرد اللي السكربت بيقوله',
    cmd: ['node', ['scripts/download-entrypoints.mjs', '.']]
  },
  {
    name: 'تستات الحارس',
    why: 'قواعد الحارس نفسها',
    fix: 'node tools/code-guardian/guardian.test.mjs',
    cmd: ['node', ['tools/code-guardian/guardian.test.mjs']]
  },
  {
    name: 'بوابة الحارس على fixtures',
    why: 'قرار البوابة وحدوده',
    fix: 'node tools/code-guardian/gate.test.mjs',
    cmd: ['node', ['tools/code-guardian/gate.test.mjs']]
  },
  {
    name: 'بوابة الحارس على الشجرة',
    why: 'تعديل على ملف محمي من غير إذن',
    fix: 'رجّع الملف، أو سجّل إذن في tools/code-guardian/authorizations/',
    cmd: ['node', ['tools/code-guardian/guardian.mjs', 'gate']]
  }
];

if (process.argv.includes('--list')) {
  for (const c of CHECKS) process.stdout.write(c.cmd[0] + ' ' + c.cmd[1].join(' ') + '\n');
  process.exit(0);
}

let failed = 0;
for (const [index, check] of CHECKS.entries()) {
  process.stdout.write(`\n[${index + 1}/${CHECKS.length}] ${check.name}\n`);
  try {
    execFileSync(check.cmd[0], check.cmd[1], { stdio: 'inherit' });
  } catch (error) {
    failed = index + 1;
    process.stderr.write(`\n✗ وقف عند: ${check.name} (${check.why})\n`);
    process.stderr.write(`  الأمر: ${check.cmd[0]} ${check.cmd[1].join(' ')}\n`);
    process.stderr.write(`  الإصلاح: ${check.fix}\n`);
    process.stderr.write(`  رمز الخروج: ${error.status}\n`);
    break;
  }
}

if (failed) {
  process.stderr.write(`\n${failed - 1} من ${CHECKS.length} عدّوا. الـCI هيفشل على نفس الخطوة.\n`);
  process.exit(1);
}
process.stdout.write(`\nكل الفحوصات الرخيصة عدّت (${CHECKS.length}).\n`);
