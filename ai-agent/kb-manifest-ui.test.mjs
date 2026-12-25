import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const bridge = readFileSync(
  new URL('../app/src/main/java/com/builder/htmlapp/knowledge/KnowledgeBridge.kt', import.meta.url),
  'utf8',
);

/* بوابة الجودة/الأب (٢٥ ديسمبر): زرار «نزّل المكتبة الكبيرة» كان بيقول «مفيش مانيفست متسجل»
   ومفيش أي واجهة تحدد المصدر. الاختبارات دي بتتأكد إن الصفحة بتختار الملف وتتحقق منه فعلاً. */

test('the settings row can pick a manifest file and save a link', () => {
  assert.ok(page.includes('id="kbBigPick"'), 'مفيش زرار اختيار ملف');
  assert.ok(page.includes('اختار ملف المانيفست'), 'الزرار مش مكتوب');
  assert.ok(page.includes('id="kbBigFile"'), 'مفيش منتقي ملفات');
  assert.ok(page.includes('accept=".json,application/json"'), 'المنتقي مش محدد للنوع');
  assert.ok(page.includes('id="kbBigUrl"'), 'مفيش خانة لينك');
  assert.ok(page.includes('kbBigSaveLink()'), 'مفيش حفظ للينك');
});

test('the picked file is validated by the bridge, not by the page', () => {
  assert.ok(page.includes('NovaKnowledge.setPartsManifest(text)'), 'الصفحة مابتبعتش المانيفست للجسر');
  const body = bridge.slice(bridge.indexOf('fun setPartsManifest('), bridge.indexOf('fun setPartsSource('));
  assert.ok(body.includes('PartsManifest.describe('), 'الجسر مش بيستخدم نفس القارئ');
  assert.ok(body.includes('partsMeta.writeText(text)'), 'المانيفست مش بيتحفظ');
});

test('the download reads the saved manifest before any network', () => {
  const run = bridge.slice(bridge.indexOf('private fun runParts()'), bridge.indexOf('private fun onWifi()'));
  const local = run.indexOf('if (partsMeta.isFile)');
  const net = run.indexOf('URL(partsSourceUrl())');
  assert.ok(local > 0, 'مفيش قراءة للمانيفست المحفوظ');
  assert.ok(net > local, 'الشبكة بتيجي قبل الملف المحفوظ');
  assert.ok(run.includes('مفيش مانيفست أجزاء متسجل'), 'مفيش رسالة واضحة لما مفيش مانيفست');
});

test('the status line shows parts, sizes and the file date', () => {
  assert.ok(page.includes('المانيفست اتحفظ: '), 'مفيش سطر حالة بعد الحفظ');
  assert.ok(page.includes("' جزء · '"), 'عدد الأجزاء مش معروض');
  assert.ok(page.includes('ميجا مضغوط'), 'الحجم مش معروض');
  assert.ok(page.includes('تاريخ الملف'), 'تاريخ الملف مش معروض');
});

test('a refused manifest says why', () => {
  assert.ok(page.includes('الملف مرفوض: '), 'مفيش رسالة رفض');
  assert.ok(page.includes('v.why'), 'السبب مش بيتعرض');
});
