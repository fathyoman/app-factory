/* «جرّب تحميل المحرك»: الزرار اللي بيحوّل NOT_LOADED من شك إلى قياس.
 *
 * المحرك بيتحمّل أول ما حد يطلب رد محلي، فحالة NOT_LOADED لوحدها مش دليل عطل. الزرار بيبدأ تحميل
 * حقيقي في التطبيق (Android.loadTest) وبيقرا statusJson كل ثانية عشر ثواني، وبيعرض الموديل
 * والحالة والرام والسبب. التست هنا بيقيس المنطق ده من غير جهاز: تايمر مزيّف وجسر مزيّف.
 *
 * Run: node --test ai-agent/nova-brain-loadtest.test.mjs [page.html]
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const pagePath = process.argv[2] || new URL('./index.html', import.meta.url).pathname;
const html = readFileSync(pagePath, 'utf8');

function between(first, last) {
  const start = html.indexOf(first);
  const end = html.indexOf(last, start + first.length);
  assert.ok(start >= 0 && end > start, 'Missing page hook: ' + first);
  return html.slice(start, end);
}

function world({ android, status }) {
  const notes = {};
  const timers = [];
  const ctx = {
    console: { log() {} },
    JSON, String, Number, Date,
    document: { getElementById: (id) => (notes[id] = notes[id] || { id, textContent: '', style: {} }) },
    setInterval: (fn) => { timers.push(fn); return timers.length; },
    clearInterval: () => {},
    Android: android,
    NovaBrain: status ? { statusJson: status } : undefined
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(between('function brainB(){', '/* «متختار»'), ctx);
  vm.runInContext(between('function brainLoadTest(){', 'async function brainProve(){'), ctx);
  return { ctx, notes, tick: () => timers.forEach((f) => f()) };
}

test('الزرار موجود في شاشة الدماغ وبينادي الدالة', () => {
  assert.ok(html.includes('id="brainLoadBtn"'), 'الزرار مش موجود');
  assert.ok(html.includes('onclick="brainLoadTest()"'), 'الزرار مش بينادي الدالة');
  assert.ok(html.includes('id="brainLoadNote"'), 'مفيش خانة نتيجة');
});

test('نسخة قديمة مفيهاش الجسر: بتقول محتاج تحديث ومابتنهارش', () => {
  const w = world({ android: {}, status: () => '{}' });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /محتاج تحديث التطبيق/);
});

test('بيبدأ التحميل وبيعرض الرام والنتيجة لما توصل READY', () => {
  let state = { engine: 'LOADING', tier: '4b' };
  const w = world({
    android: { loadTest: () => JSON.stringify({ started: true, tier: '4b', needRamMb: 5722, availRamMb: 1993, ramFits: false, state: 'NOT_LOADED' }) },
    status: () => JSON.stringify(state)
  });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /5722/, 'الرام المطلوبة مش معروضة');
  assert.match(w.notes.brainLoadNote.textContent, /1993/, 'الرام المتاحة مش معروضة');
  assert.match(w.notes.brainLoadNote.textContent, /مش كافية/, 'حكم الرام مش معروض');
  state = { engine: 'READY', tier: '4b' };
  w.tick();
  assert.match(w.notes.brainLoadNote.textContent, /اتحمّل فعلًا/, 'النتيجة الناجحة مش معروضة');
});

test('فشل التحميل بيوري السبب اللي المحرك سجّله', () => {
  const w = world({
    android: { loadTest: () => JSON.stringify({ started: true, tier: '4b', needRamMb: 5722, availRamMb: 1993, ramFits: false }) },
    status: () => JSON.stringify({ engine: 'ERROR', tier: '4b', lastError: 'out of memory while loading (pss=1800000kB)' })
  });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /out of memory/, 'السبب مش معروض');
});

test('المحرك شغال بالفعل: مابيبدأش تحميل تاني', () => {
  const w = world({
    android: { loadTest: () => JSON.stringify({ started: false, state: 'READY', tier: '0.6b', needRamMb: 858, availRamMb: 1993, ramFits: true }) },
    status: () => JSON.stringify({ engine: 'READY', tier: '0.6b' })
  });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /شغال بالفعل/);
});
