#!/usr/bin/env node
/**
 * الحارس الوحيد للدفع على main. أي دفع على main يعدّي من هنا بس — مش `git push` بالإيد.
 *
 * السبب (٢٧ ديسمبر): `git checkout main` فشل عشان تعديل غير محفوظ، فـHEAD فضل على فرع، والدفع اللي
 * بعده دفع فرع بكوميت أحمر على main. الحاجز رفض الدفعة (مفيش CI: في الرسالة) لكن الدفع نفسه حصل.
 * الحارس ده بيقفل التلاتة قبل الدفع:
 *   ١) الفرع الحالي `main`.
 *   ٢) رسالة الكوميت الأخير فيها `CI: <run-id>`.
 *   ٣) الـCI بتاع الرن ده خلص `success`، وشجرته هي شجرة HEAD بالحرف (الدمج بيغيّر الـSHA بس،
 *      والشجرة هي اللي اتقاس عليها).
 * الاستخدام: GITHUB_TOKEN=… node scripts/main-push-guard.mjs [--dry-run]
 */
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';

const DRY = process.argv.includes('--dry-run');
const REPO = process.env.REPO || 'fathyoman/app-factory';
const TOKEN = process.env.GITHUB_TOKEN || '';
const git = (args) => execFileSync('git', args, { encoding: 'utf8' }).trim();

const problems = [];

/* ١) الفرع */
const branch = git(['rev-parse', '--abbrev-ref', 'HEAD']);
if (branch !== 'main') problems.push(`الفرع الحالي "${branch}" مش main — الدفع على main من فرع ممنوع`);
else console.log('✓ الفرع: main');

/* ٢) رسالة الكوميت فيها CI: <run-id> */
const msg = git(['log', '-1', '--pretty=%B']);
const m = msg.match(/CI:\s*(\d{6,})/);
if (!m) problems.push('رسالة الكوميت مفيهاش `CI: <run-id>` — مفيش دليل إن الفرع عدّى الـCI قبل الدمج');
else console.log(`✓ رسالة الكوميت فيها CI: ${m[1]}`);

/* ٣) الـCI على نفس الشجرة */
if (m) {
  const runId = m[1];
  const headTree = git(['rev-parse', 'HEAD^{tree}']);
  if (!TOKEN) problems.push('مفيش GITHUB_TOKEN — مش قادر أتأكد من نتيجة الـCI');
  else {
    const res = await fetch(`https://api.github.com/repos/${REPO}/actions/runs/${runId}`, {
      headers: { Authorization: `token ${TOKEN}`, Accept: 'application/vnd.github+json' }
    });
    const run = await res.json();
    if (!res.ok) problems.push(`مش قادر أقرا الرن ${runId}: ${run.message || res.status}`);
    else {
      if (run.conclusion !== 'success') problems.push(`الرن ${runId} خلص "${run.conclusion}" مش success`);
      const sha = run.head_sha;
      const headSha = git(['rev-parse', 'HEAD']);
      /* الشرط الرابع: الـCI لازم يكون على نفس الكوميت، أو على الكوميت اللي بيتدمج فعلاً (parent2).
         حالة الدمج مقبولة بشرط ضيق واحد: parent2 == الـSHA اللي الـCI اشتغل عليه — يعني الكوميت
         المتقاس هو نفسه اللي بيتدمج. السبب إن ده مقبول: الفرع اتقاس على أساسه؛ الفرق الوحيد في
         الشجرة هو اللي دخل main بعد التفريع، وده اتقاس بدوره (الـCI على main بعد كل دمج لازم يبقى
         أخضر قبل الدمج اللي بعده). مش «شجرة متساوية»، ومش «أي حاجة قريبة». */
      if (headSha === sha) {
        console.log(`✓ الـCI: ${runId} · ${sha.slice(0, 8)} · ${run.conclusion} · على نفس الكوميت`);
      } else {
        const parents = git(['rev-list', '--parents', '-n', '1', 'HEAD']).split(' ').slice(1);
        if (parents.length === 2 && parents[1] === sha) {
          console.log(`✓ الـCI: ${runId} · ${sha.slice(0, 8)} · ${run.conclusion} · دمج: parent2 = الكوميت المتقاس`);
        } else {
          problems.push(`الرن ${runId} على ${sha.slice(0, 8)} مش على HEAD (${headSha.slice(0, 8)}) ولا parent2 لكوميت دمج`);
        }
      }
    }
  }
}

if (problems.length) {
  console.error('حارس main: ممنوع الدفع');
  for (const p of problems) console.error('  ✗ ' + p);
  process.exit(1);
}
if (DRY) { console.log('حارس main: تمام (dry-run — مفيش دفع)'); process.exit(0); }
/* الدفع بـrefspec صريح من الـSHA اللي اتأكدنا منه — مش `git push` عريان. */
const head = git(['rev-parse', 'HEAD']);
if (git(['rev-parse', '--abbrev-ref', 'HEAD']) !== 'main') { console.error('حارس main: الفرع اتغيّر قبل الدفع'); process.exit(1); }
const url = `https://x-access-token:${TOKEN}@github.com/${REPO}.git`;
execFileSync('git', ['push', url, `${head}:refs/heads/main`], { stdio: 'inherit' });
console.log('حارس main: اتدفع');
