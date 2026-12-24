// واجهة الذاكرة: الحالة بتقرا من الجسر، والمسح بعد تأكيد، والفحص الذاتي بأرقام.
//
// اللي بيتأكد هنا: إن الشاشة مابتقولش كلام من عندها (بتقرا status)، وإن المسح مش بيحصل من غير
// تأكيد ولا من أي مسار تلقائي، وإن نتيجة الفحص الذاتي بتتعرض بأرقامها. اللي مش هنا: الجسر نفسه
// (ده بيتفحص على الجهاز).
//
// التشغيل: node --test ai-agent/memory-layer-ui.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function body(name, nextName) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  const end = nextName ? page.indexOf('function ' + nextName + '(', start) : start + 3000;
  return page.slice(start, end);
}

test('the line comes from the bridge, and says so when the bridge is missing', () => {
  const fn = body('nvMemLayerLine', 'nvMemLayerFacts');
  assert.ok(fn.includes('NovaMemory.status'), 'الحالة مش بتقرا من الجسر');
  assert.ok(fn.includes('مش موجودة في النسخة دي'), 'غياب الجسر مش بيتقال');
  assert.ok(fn.includes('backend') && fn.includes('vecs'), 'الأرقام مش من الـstatus');
});

test('the facts list reads the store and renders key and value', () => {
  const fn = body('nvMemLayerFacts', 'nvMemLayerRender');
  assert.ok(fn.includes('factActive'), 'الحقائق مش بتتقرا');
  assert.ok(fn.includes("f.k") && fn.includes("f.v"), 'المفتاح والقيمة مش بيتعرضوا');
});

test('clearing the memory asks first, and nothing else calls clearBrain', () => {
  const fn = body('nvMemLayerClear', 'memRender');
  const ask = fn.indexOf('confirmCard(');
  const clear = fn.indexOf('clearBrain()');
  assert.ok(ask > 0 && clear > ask, 'المسح بيحصل قبل السؤال');
  const all = page.split('clearBrain(').length - 1;
  assert.equal(all, 1, 'clearBrain بيتنادى من مكان تاني غير الشاشة: ' + all);
  assert.ok(page.indexOf('clearBrain(') > page.indexOf('function nvMemLayerClear('), 'النداء بره دالة المسح');
});

test('the self test refuses without a model and shows the numbers with it', () => {
  const fn = body('nvMemLayerSelfTest', 'nvMemLayerClear');
  assert.ok(fn.includes('selfTest'), 'الفحص مش بينادي الجسر');
  assert.ok(fn.includes('r.top1') && fn.includes('r.recall3'), 'الأرقام مش بتتعرض');
  assert.ok(fn.includes('Number(r.top1)<0'), 'غياب الموديل مش بيترفض');
});

test('the download reports real progress from the bridge', () => {
  const fn = body('nvMemLayerInstall', 'nvMemLayerSelfTest');
  assert.ok(fn.includes('embedInstall'), 'التنزيل مش بيبدأ');
  assert.ok(fn.includes('embedProgress'), 'التقدم مش بيتقرا من الجسر');
});

test('the memory page draws the layer when it opens', () => {
  const open = page.slice(page.indexOf('async function openMemory('), page.indexOf('function closeMemory('));
  assert.ok(open.includes('nvMemLayerRender()'), 'الشاشة مابترسمش الطبقة لما تفتح');
});

test('a failed download is shown with its reason, not as a stuck 0%', () => {
  const fn = body('nvMemLayerInstall', 'nvMemLayerSelfTest');
  assert.ok(fn.includes('embedState'), 'الصفحة مابتقراش حالة التنزيل');
  assert.ok(fn.includes('st.error'), 'خطأ التنزيل مش بيتقرا');
  assert.ok(fn.includes('التنزيل وقف'), 'مفيش رسالة فشل');
  const line = body('nvMemLayerLine', 'nvMemLayerFacts');
  assert.ok(line.includes('emb.error'), 'سطر الحالة مابيقولش آخر خطأ');
});
