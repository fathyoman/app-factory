#!/usr/bin/env node
/**
 * «الشحن مشروط بـCI أخضر على نفس الكوميت» — النسخة الوحيدة اللي كل مسارات النشر بتستخدمها.
 *
 * الدرس (٢٧ ديسمبر): الفحص القديم في build-nova-web كان بياخد **أي** run ناجح في القايمة.
 * الـAPI بيرجّع الأحدث الأول، فوجود run قديم أخضر جنب أحدث run أحمر كان بيسمح بالنشر.
 * القاعدة هنا: **الأحدث هو الحكم**. لو الأحدث مش مكتمل أو مش ناجح = رفض.
 *
 * الاستخدام:
 *   node scripts/ci-green-check.mjs --sha <sha> [--workflow ci-test.yml] [--repo owner/name]
 * بيرجع ٠ لما الأحدث أخضر، و١ لما لأ (ويطبع السبب).
 */
import { execFileSync } from 'node:child_process';

/** الحكم من قايمة runs بترتيب الـAPI (الأحدث الأول). دوال خالصة عشان تتقاس بتست. */
export function newestRunVerdict(runs) {
  if (!Array.isArray(runs) || runs.length === 0) {
    return { ok: false, why: 'مفيش أي تشغيل لـci-test على الكوميت ده — مفيش دليل إنه اتفحص' };
  }
  const newest = runs[0];
  const status = newest.status || 'unknown';
  const conclusion = newest.conclusion || 'none';
  if (status !== 'completed') {
    return { ok: false, why: `أحدث تشغيل لسه ${status} — مفيش نتيجة، والشحن مش هيستنى ولا يخمّن`, newest };
  }
  if (conclusion !== 'success') {
    return { ok: false, why: `أحدث تشغيل على الكوميت نتيجته ${conclusion} — الكوميت مش أخضر`, newest };
  }
  return { ok: true, why: `أحدث تشغيل أخضر (run ${newest.run_number ?? newest.id})`, newest };
}

function api(path, token) {
  const out = execFileSync('curl', ['-sS', '-H', `Authorization: Bearer ${token}`,
    '-H', 'Accept: application/vnd.github+json', `https://api.github.com${path}`], { encoding: 'utf8' });
  return JSON.parse(out);
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const arg = (n) => { const i = process.argv.indexOf('--' + n); return i >= 0 ? process.argv[i + 1] : ''; };
  const sha = arg('sha') || process.env.SHA;
  const wf = arg('workflow') || 'ci-test.yml';
  const repo = arg('repo') || process.env.GITHUB_REPOSITORY;
  const token = arg('token') || process.env.GH_TOKEN || process.env.GITHUB_TOKEN;
  if (!sha || !repo || !token) {
    console.error('لازم --sha و--repo وتوكن (GH_TOKEN/GITHUB_TOKEN). مفيش تحقق = مفيش شحن.');
    process.exit(1);
  }
  let runs;
  try {
    runs = api(`/repos/${repo}/actions/workflows/${wf}/runs?head_sha=${sha}&per_page=20`, token).workflow_runs || [];
  } catch (e) {
    console.error('مش قادر أجيب تشغيلات ' + wf + ' على ' + sha.slice(0, 7) + ': ' + String(e.message || e));
    process.exit(1);   // فشل مغلق: الشبكة مش سبب للنشر
  }
  const v = newestRunVerdict(runs);
  if (!v.ok) {
    console.error('FATAL: ' + v.why + ' — مفيش نشر من الكوميت ' + sha.slice(0, 7) + '.');
    for (const r of runs.slice(0, 5)) console.error(`  run ${r.run_number}: ${r.status}/${r.conclusion}`);
    process.exit(1);
  }
  console.log('CI: ' + v.why + ' على ' + sha.slice(0, 7) + ' — ' + (v.newest.html_url || ''));
}
