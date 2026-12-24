// بوابة الـAPK: مفيش تسطيب قبل فحص، والفحص اللي مش قادر يتأكد بيرفض.
//
// البند: «بوابة فحص الـAPK قبل التسطيب» — التطبيق بيقرا الملف (توقيع/نسخة/الصفحة اللي جواه)،
// والصفحة بتقارن الصفحة الجديدة باللي شغالة، وكارت تلات أزرار: أطبّق / مش دلوقتي / تقرير كامل.
//
// التشغيل: node --test ai-agent/apk-gate.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grabAsync(name) {
  const start = page.indexOf('async function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

const install = grabAsync('nvUpInstall');
const gate = grabAsync('nvApkGate');

test('the gate runs before the install, and a refusal returns', () => {
  const gateAt = install.indexOf('nvApkGate(ab)');
  const installAt = install.indexOf('Android.installApk(');
  assert.ok(gateAt > 0 && installAt > gateAt, 'الفحص مش قبل التسطيب');
  const between = install.slice(gateAt, installAt);
  assert.ok(between.includes('!g||!g.ok'), 'مفيش رفض بعد الفحص');
  assert.ok(between.includes('return;'), 'الرفض مابيرجعش قبل التسطيب');
});

test('the gate itself refuses when the bridge is missing or the file is unreadable', () => {
  assert.ok(gate.includes('جسر الفحص مش موجود'), 'غياب الجسر مش رفض');
  assert.ok(gate.includes('st.error'), 'خطأ قراية الملف مش رفض');
  assert.ok(gate.includes('مفيش صفحة جوه الملف'), 'ملف من غير صفحة بيعدّي');
  assert.ok(gate.includes('التوقيع مختلف'), 'اختلاف التوقيع مش رفض');
  assert.ok(gate.includes('مش أحدث'), 'نسخة أقدم/مساوية بتعدّي');
  assert.ok(gate.includes('nvBundleCheck('), 'مفيش فحص ميكانيكي للصفحة');
});

test('the card has the three buttons, and report never installs', () => {
  const card = page.slice(page.indexOf('function nvApkCard('), page.indexOf('async function nvApkGate('));
  for (const b of ['أطبّق', 'مش دلوقتي', 'تقرير كامل']) {
    assert.ok(card.includes(b), 'الزرار مش موجود: ' + b);
  }
  const after = install.slice(install.indexOf('nvApkCard('));
  assert.ok(after.includes("pick==='report'") && after.indexOf("pick==='report'") < after.indexOf('Android.installApk('),
    'زرار التقرير ممكن يوصّل للتسطيب');
  assert.ok(after.includes("pick!=='apply'"), '«مش دلوقتي» مش بيمنع التسطيب');
});

test('the report goes to Telegram, and falls back to a copy box', () => {
  const rep = page.slice(page.indexOf('function nvApkReport('), page.indexOf('async function nvApkGate('));
  assert.ok(rep.includes('NovaTg.send'), 'التقرير مش بيتبعت لتليجرام');
  assert.ok(rep.includes('انسخ التقرير'), 'مفيش بديل لما الإرسال يفشل');
});

test('the path that installs without the page seeing the file is skipped when the gate exists', () => {
  assert.ok(install.includes('Android.updateApkNative&&!(window.NovaApk&&NovaApk.stage)'),
    'المسار اللي بيتسطّب من غير فحص لسه شغال');
});

test('a card that throws refuses instead of proceeding', () => {
  const at = install.indexOf('nvApkCard(');
  assert.ok(at > 0, 'الكارت مش موجود');
  const tail = install.slice(at);
  assert.ok(/catch\s*\(e\)\s*\{[\s\S]{0,200}pick\s*=\s*'later'/.test(tail), 'الاستثناء بيرجع للتطبيق');
  assert.ok(!/catch\s*\(e\)\s*\{\s*pick\s*=\s*'apply'/.test(tail), 'لسه فيه مسار بيكمّل بعد فشل الكارت');
});
